package com.music.bitchord.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import com.music.bitchord.data.model.Song
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Local file management operations (All-Files access check, MediaStore URI lookup,
 * and permanent deletion from device storage with scoped-storage fallback).
 */
object LocalFileOps {

    sealed class DeleteResult {
        data class Deleted(val songs: List<Song>) : DeleteResult()
        data class NeedsSystemConfirm(val pendingIntent: PendingIntent, val songs: List<Song>) : DeleteResult()
        data class Failed(val message: String) : DeleteResult()
    }

    /** True if the app can directly modify/delete local files without per-action system prompts. */
    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        } else {
            true
        }

    fun allFilesSettingsIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val intent = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
        return intent.takeIf { it.resolveActivity(context.packageManager) != null }
    }

    /** Resolves a MediaStore `content://media/external/audio/media/<id>` URI for [song] when available. */
    fun resolveMediaStoreUri(context: Context, song: Song): Uri? {
        val raw = song.localUri
        if (!raw.isNullOrBlank() && raw.startsWith("content://media/")) {
            return runCatching { Uri.parse(raw) }.getOrNull()
        }
        val path = song.localPath?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Media._ID),
                "${MediaStore.Audio.Media.DATA} = ?",
                arrayOf(path),
                null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    val id = c.getLong(0)
                    android.content.ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                } else null
            }
        }.getOrNull()
    }

    fun createWriteRequestIntent(context: Context, uri: Uri): PendingIntent? =
        createWriteRequestIntent(context, listOf(uri))

    fun createWriteRequestIntent(context: Context, uris: Collection<Uri>): PendingIntent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val distinct = uris.distinct()
        if (distinct.isEmpty()) return null
        return runCatching {
            MediaStore.createWriteRequest(context.contentResolver, distinct)
        }.getOrNull()
    }

    /** Total size in bytes for displaying in the delete confirmation dialog. */
    fun estimateTotalBytes(songs: List<Song>): Long = songs.sumOf { song ->
        song.localFileSizeBytes?.takeIf { it > 0L }
            ?: song.localPath?.let(::File)?.takeIf { it.exists() }?.length()
            ?: 0L
    }

    internal fun filterDeletableSongs(
        songs: List<Song>,
        survivorReplacements: List<Pair<Song, Song>>,
        isSurvivorPresent: (Song) -> Boolean,
    ): List<Song> {
        val survivorByDeletedKey = if (survivorReplacements.isEmpty()) {
            emptyMap()
        } else {
            survivorReplacements.associate { (del, surv) ->
                LocalLibraryIndex.songStableKey(del) to surv
            }
        }
        return songs.filter { song ->
            song.clipStartMs == null &&
                song.clipEndMs == null &&
                survivorByDeletedKey[LocalLibraryIndex.songStableKey(song)]
                    ?.let(isSurvivorPresent) != false
        }
    }

    /**
     * Permanently deletes [songs] from device storage.
     * - If All-Files access is granted (or API <= 29), deletes directly and cleans up MediaStore.
     * - Otherwise on API 30+, returns a single [PendingIntent] from `MediaStore.createDeleteRequest`
     *   so the user approves the entire batch in one system prompt.
     * - Also supports SAF document URIs via `DocumentsContract.deleteDocument`.
     */
    suspend fun deleteFromDevice(
        context: Context,
        songs: List<Song>,
        survivorReplacements: List<Pair<Song, Song>> = emptyList(),
    ): DeleteResult = withContext(Dispatchers.IO) {
        if (songs.isEmpty()) return@withContext DeleteResult.Deleted(emptyList())
        val appContext = context.applicationContext
        // Split .cue tracks share one container file (e.g. SideA.flac); never delete the
        // underlying multi-track audio file when deleting an individual split track.
        // Also guard duplicate deletions: if a track has a designated unchecked survivor that
        // was deleted externally while the dialog was open, refuse to delete the last real copy.
        val deletable = filterDeletableSongs(songs, survivorReplacements) { surv ->
            isSongPhysicallyPresent(appContext, surv)
        }
        if (deletable.isEmpty()) {
            return@withContext DeleteResult.Failed("Target files cannot be deleted safely")
        }

        if (hasAllFilesAccess()) {
            val deleted = ArrayList<Song>(deletable.size)
            val resolvedMediaUris = ArrayList<String>(deletable.size)
            for (song in deletable) {
                val (ok, mediaUriStr) = deleteSingleDirectly(appContext, song)
                if (ok) {
                    deleted.add(song)
                    if (mediaUriStr != null) resolvedMediaUris.add(mediaUriStr)
                }
            }
            if (deleted.isNotEmpty()) {
                cleanupAfterDelete(appContext, deleted, resolvedMediaUris, survivorReplacements)
                return@withContext DeleteResult.Deleted(deleted)
            }
        }

        // Scoped storage (API 30+ without All-Files access): try SAF first, else batch MediaStore.createDeleteRequest
        val safSongs = deletable.filter { LocalSafSupport.isSafDocumentUri(it.localUri) }
        val deletedSaf = ArrayList<Song>()
        for (song in safSongs) {
            val ok = runCatching {
                DocumentsContract.deleteDocument(appContext.contentResolver, Uri.parse(song.localUri!!))
            }.getOrDefault(false)
            if (ok) deletedSaf.add(song)
        }
        val remaining = deletable - deletedSaf.toSet()
        if (remaining.isEmpty()) {
            cleanupAfterDelete(appContext, deletedSaf, survivorReplacements = survivorReplacements)
            return@withContext DeleteResult.Deleted(deletedSaf)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val mediaUris = remaining.mapNotNull { resolveMediaStoreUri(appContext, it) }
            if (mediaUris.isNotEmpty()) {
                if (deletedSaf.isNotEmpty()) {
                    cleanupAfterDelete(appContext, deletedSaf, survivorReplacements = survivorReplacements)
                }
                val pi = runCatching {
                    MediaStore.createDeleteRequest(appContext.contentResolver, mediaUris)
                }.getOrNull()
                if (pi != null) {
                    return@withContext DeleteResult.NeedsSystemConfirm(pi, remaining)
                }
            }
        }

        if (deletedSaf.isNotEmpty()) {
            cleanupAfterDelete(appContext, deletedSaf, survivorReplacements = survivorReplacements)
            return@withContext DeleteResult.Deleted(deletedSaf)
        }
        DeleteResult.Failed("Permission denied")
    }

    /** Called after the user approves the system `createDeleteRequest` dialog. */
    suspend fun finishDeleteAfterSystemConfirm(
        context: Context,
        songs: List<Song>,
        survivorReplacements: List<Pair<Song, Song>> = emptyList(),
    ) = withContext(Dispatchers.IO) {
        cleanupAfterDelete(context.applicationContext, songs, survivorReplacements = survivorReplacements)
    }

    private fun deleteSingleDirectly(context: Context, song: Song): Pair<Boolean, String?> {
        var removed = false
        val mediaUri = resolveMediaStoreUri(context, song)
        val file = song.localPath?.let(::File)
        if (file != null && file.exists()) {
            removed = runCatching { file.delete() }.getOrDefault(false)
        }
        if (mediaUri != null) {
            val rows = runCatching { context.contentResolver.delete(mediaUri, null, null) }.getOrDefault(0)
            if (rows > 0) removed = true
        }
        if (!removed && song.localUri?.startsWith("content://") == true) {
            removed = runCatching {
                DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(song.localUri!!))
            }.getOrDefault(false)
        }
        return removed to mediaUri?.toString()
    }

    private fun isSongPhysicallyPresent(context: Context, song: Song): Boolean {
        val rawUri = song.localUri?.takeIf { it.isNotBlank() }
        val isSaf = LocalSafSupport.isSafDocumentUri(rawUri)
        val path = song.localPath?.takeIf { it.isNotBlank() }
        if (path != null) {
            val fileExists = File(path).exists()
            if (fileExists) return true
            // When we have direct filesystem visibility on a non-SAF path, a missing file on disk
            // is authoritative even if MediaStore still holds a stale database row.
            if (!isSaf && hasAllFilesAccess()) return false
        }
        if (rawUri == null) return false
        if (rawUri.startsWith("file://")) {
            val file = runCatching { Uri.parse(rawUri).path?.let(::File) }.getOrNull()
            return file?.exists() == true
        }
        if (rawUri.startsWith("content://")) {
            val uri = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return false
            // Opening a read-only descriptor verifies the backing file actually exists on storage
            // (throws FileNotFoundException on stale MediaStore rows) and works across SAF providers.
            val fdPresent = runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            }.getOrDefault(false)
            if (fdPresent) return true
            if (isSaf) {
                return runCatching {
                    context.contentResolver.query(
                        uri,
                        arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                        null,
                        null,
                        null,
                    )?.use { it.moveToFirst() } == true
                }.getOrDefault(false)
            }
        }
        return false
    }

    private suspend fun cleanupAfterDelete(
        context: Context,
        deleted: List<Song>,
        extraUris: Collection<String> = emptyList(),
        survivorReplacements: List<Pair<Song, Song>> = emptyList(),
    ) = withContext(NonCancellable) {
        if (survivorReplacements.isNotEmpty() && deleted.isNotEmpty()) {
            val deletedKeys = deleted.mapTo(HashSet(deleted.size)) { LocalLibraryIndex.songStableKey(it) }
            val activeReplacements = survivorReplacements.filter { (del, _) ->
                LocalLibraryIndex.songStableKey(del) in deletedKeys
            }
            if (activeReplacements.isNotEmpty()) {
                OfflinePlaylists.migrateSongsToSurvivors(activeReplacements)
            }
        }
        LocalLibraryCoordinator.onLocalSongsDeleted(
            context = context,
            deleted = deleted,
            notifyDownloads = true,
            extraUris = extraUris,
        )
    }
}
