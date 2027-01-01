package com.music.bitchord.data.local

import android.content.Context
import android.util.Log
import com.music.bitchord.data.model.Song
import java.io.BufferedInputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import uniffi.rechord_core.FfiLocalIndexMeta
import uniffi.rechord_core.FfiLocalRejectedRecord
import uniffi.rechord_core.FfiLocalTrackRecord
import com.music.bitchord.data.ReChordStoreBridge
import com.music.bitchord.data.playlists.PlaylistFileParser

@Serializable
internal data class LocalIndexCachedEntry(
    val song: Song,
    val lastModifiedMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val coverSignature: String = "",
    val artworkRevisionVersion: Int = 0,
    val tagSchemaVersion: Int = 0,
)

@Serializable
internal data class LocalIndexFileRevision(val modifiedMs: Long, val sizeBytes: Long)

@Serializable
internal data class LocalIndexSavedV2(
    val source: String,
    val mediaStoreSignature: String? = null,
    val entries: List<LocalIndexCachedEntry> = emptyList(),
    val rejectedFiles: Map<String, LocalIndexFileRevision> = emptyMap(),
    val cueSignature: String = "",
    val cueExpansion: PlaylistFileParser.CueExpansionPlan? = null,
) {
    fun publishedSongs(): List<Song> {
        val raw = entries.map { it.song }
        return cueExpansion?.applyTo(raw) ?: raw
    }
}

@Serializable
internal data class LocalIndexSavedV1(
    val source: String,
    val songs: List<Song>,
)

/**
 * Unified Rust SQLite persistence (sole write owner) for the Local Music index.
 *
 * Writes per-track rows directly into normalized `local_tracks` / `local_tracks_fts` /
 * `local_index_meta` / `local_rejected_files` tables in one atomic SQLite transaction
 * (never allocating a monolithic JSON string for large libraries), with read-only
 * one-time upgrade import of legacy v1/v2 JSON index files and legacy `kv_blobs`.
 */
internal object LocalLibraryStore {
    private const val INDEX_V2_NAME = "local-music-index-v2.json"
    private const val INDEX_V1_NAME = "local-music-index-v1.json"
    private const val KV_NAMESPACE = "local_library_index"
    private const val KV_KEY_V2 = "v2"
    private val json = Json { ignoreUnknownKeys = true }

    private fun legacyFileV2(context: Context) = File(context.filesDir, INDEX_V2_NAME)
    private fun legacyFileV1(context: Context) = File(context.filesDir, INDEX_V1_NAME)

    fun hasPersistedNonEmptyIndex(context: Context): Boolean = runCatching {
        ReChordStoreBridge.awaitMigrationOffMainThread()
        val store = ReChordStoreBridge.store(context)
        if (store != null) {
            if (runCatching { store.countAllLocalTracks() > 0L }.getOrDefault(false)) {
                return@runCatching true
            }
            val legacyBlob = runCatching { store.getKvBlob(KV_NAMESPACE, KV_KEY_V2) }.getOrNull()
            if (!legacyBlob.isNullOrBlank() && legacyBlob.contains("\"videoId\"")) {
                return@runCatching true
            }
        }
        fileHasIndexedEntries(legacyFileV2(context)) ||
            fileHasIndexedEntries(legacyFileV1(context))
    }.getOrDefault(false)

    fun hasSqlTracksForSource(context: Context, sourceKey: String): Boolean = runCatching {
        val store = ReChordStoreBridge.store(context) ?: return@runCatching false
        store.countLocalTracks(sourceKey) > 0L
    }.getOrDefault(false)

    /** Sub-millisecond SQLite FTS5 search over indexed local tracks returning full songs. */
    fun searchLocalTracksFts(
        context: Context,
        sourceKey: String,
        query: String,
        limit: Int = 200,
    ): List<Song>? {
        val store = ReChordStoreBridge.store(context) ?: return null
        val rows = runCatching {
            store.searchLocalTracksFts(sourceKey, query, limit.toLong())
        }.getOrNull() ?: return null
        return rows.mapNotNull { raw ->
            runCatching { json.decodeFromString(Song.serializer(), raw) }.getOrNull()
        }
    }

    /** Sub-millisecond SQLite FTS5 search returning only `stable_key` strings (zero JSON decode). */
    fun searchLocalTracksFtsKeys(
        context: Context,
        sourceKey: String,
        query: String,
        limit: Int = 500,
    ): List<String>? {
        val store = ReChordStoreBridge.store(context) ?: return null
        return runCatching {
            store.searchLocalTracksFtsKeys(sourceKey, query, limit.toLong())
        }.getOrNull()
    }

    private const val PARALLEL_DECODE_THRESHOLD = 500

    private fun decodeTracks(
        tracks: List<FfiLocalTrackRecord>,
    ): List<LocalIndexCachedEntry> {
        fun decodeOne(rec: FfiLocalTrackRecord): LocalIndexCachedEntry? {
            val song = runCatching {
                json.decodeFromString(Song.serializer(), rec.songJson)
            }.getOrNull() ?: return null
            return LocalIndexCachedEntry(
                song = song,
                lastModifiedMs = rec.lastModifiedMs,
                sizeBytes = rec.sizeBytes,
                coverSignature = rec.coverSignature,
                artworkRevisionVersion = rec.artworkRevision,
                tagSchemaVersion = rec.tagSchemaVersion,
            )
        }
        if (tracks.size <= PARALLEL_DECODE_THRESHOLD) {
            return tracks.mapNotNull(::decodeOne)
        }
        val workers = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
        val chunkSize = (tracks.size + workers - 1) / workers
        val chunks = tracks.chunked(chunkSize)
        return runBlocking(Dispatchers.Default) {
            chunks.map { chunk ->
                async { chunk.mapNotNull(::decodeOne) }
            }.awaitAll().flatten()
        }
    }

    private fun fileHasIndexedEntries(file: File): Boolean {
        if (!file.isFile || file.length() == 0L) return false
        val needle = "\"videoId\"".toByteArray(Charsets.UTF_8)
        file.inputStream().buffered(8 * 1024).use { input ->
            var matched = 0
            while (true) {
                val b = input.read()
                if (b == -1) return false
                if (b.toByte() == needle[matched]) {
                    matched++
                    if (matched == needle.size) return true
                } else {
                    matched = if (b.toByte() == needle[0]) 1 else 0
                }
            }
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    fun readFromDisk(context: Context, currentSourceKey: () -> String): LocalIndexSavedV2? {
        ReChordStoreBridge.awaitMigrationOffMainThread()
        val store = ReChordStoreBridge.store(context)

        if (store != null) {
            // Primary path: normalized SQLite tables (zero monolithic JSON string allocation).
            val normalized = runCatching {
                val snap = store.loadLocalLibrary() ?: return@runCatching null
                val entries = decodeTracks(snap.tracks)
                val rejected = LinkedHashMap<String, LocalIndexFileRevision>(snap.rejected.size)
                for (r in snap.rejected) {
                    rejected[r.fileKey] = LocalIndexFileRevision(
                        modifiedMs = r.modifiedMs,
                        sizeBytes = r.sizeBytes,
                    )
                }
                val cueExpansion = snap.meta.cueExpansionJson?.let { rawCue ->
                    runCatching {
                        json.decodeFromString(PlaylistFileParser.CueExpansionPlan.serializer(), rawCue)
                    }.getOrNull()
                }
                LocalIndexSavedV2(
                    source = snap.meta.sourceKey,
                    mediaStoreSignature = snap.meta.mediaStoreSignature,
                    entries = entries,
                    rejectedFiles = rejected,
                    cueSignature = snap.meta.cueSignature,
                    cueExpansion = cueExpansion,
                )
            }.onFailure { e ->
                Log.w("LocalLibraryStore", "Failed to load normalized local index from SQLite: ${e::class.simpleName}")
            }.getOrNull()
            if (normalized != null) return normalized

            // One-time read-only fallback for legacy kv_blobs migrated from v1.33.0 JSON.
            val fromLegacyBlob = runCatching {
                val raw = store.getKvBlob(KV_NAMESPACE, KV_KEY_V2) ?: return@runCatching null
                json.decodeFromString(LocalIndexSavedV2.serializer(), raw)
            }.onFailure { e ->
                Log.w("LocalLibraryStore", "Failed to read legacy local index blob: ${e::class.simpleName}")
            }.getOrNull()
            if (fromLegacyBlob != null) return fromLegacyBlob
        }

        // One-time read-only fallback if cold-start read races ahead of background legacy JSON migration.
        val v2File = legacyFileV2(context)
        if (v2File.isFile) {
            val v2 = runCatching {
                v2File.inputStream().use { input ->
                    BufferedInputStream(input, 16 * 1024).use { buffered ->
                        json.decodeFromStream(LocalIndexSavedV2.serializer(), buffered)
                    }
                }
            }.onFailure { e ->
                if (e !is java.io.FileNotFoundException) {
                    Log.w("LocalLibraryStore", "Failed to read legacy local index v2: ${e::class.simpleName}")
                }
            }.getOrNull()
            if (v2 != null) return v2
        }

        // One-time read-only upgrade import from legacy v1 cache.
        val v1File = legacyFileV1(context)
        if (v1File.isFile) {
            val v1 = runCatching {
                v1File.inputStream().use { input ->
                    BufferedInputStream(input, 16 * 1024).use { buffered ->
                        json.decodeFromStream(LocalIndexSavedV1.serializer(), buffered)
                    }
                }
            }.getOrNull()
            if (v1 != null) {
                return LocalIndexSavedV2(
                    source = currentSourceKey(),
                    entries = v1.songs.map { song ->
                        LocalIndexCachedEntry(
                            song = song,
                            lastModifiedMs = (song.localDateModifiedSeconds ?: 0L) * 1_000L,
                        )
                    },
                )
            }
        }
        return null
    }

    fun writeToDisk(
        context: Context,
        saved: LocalIndexSavedV2,
        canCommit: () -> Boolean,
        commitUnderLock: (commit: () -> Unit) -> Boolean,
    ): Boolean {
        if (!canCommit()) return false
        val store = ReChordStoreBridge.store(context) ?: return false
        return try {
            val meta = FfiLocalIndexMeta(
                sourceKey = saved.source,
                mediaStoreSignature = saved.mediaStoreSignature,
                cueSignature = saved.cueSignature,
                cueExpansionJson = saved.cueExpansion?.let {
                    json.encodeToString(PlaylistFileParser.CueExpansionPlan.serializer(), it)
                },
                updatedAtMs = System.currentTimeMillis(),
            )
            val tracks = saved.entries.map { entry -> toFfiTrackRecord(saved.source, entry) }
            val rejected = saved.rejectedFiles.entries.map { (k, rev) ->
                FfiLocalRejectedRecord(
                    fileKey = k,
                    modifiedMs = rev.modifiedMs,
                    sizeBytes = rev.sizeBytes,
                )
            }
            val committed = commitUnderLock {
                // Single atomic SQLite transaction replaces meta, tracks, FTS5, and rejected files.
                store.replaceLocalLibrary(meta, tracks, rejected)
            }
            if (!committed) return false
            // Retire any legacy monolithic kv_blob and legacy v2/v1 JSON files once committed.
            runCatching { store.deleteKvBlob(KV_NAMESPACE, KV_KEY_V2) }
            runCatching { legacyFileV2(context).delete() }
            runCatching { legacyFileV1(context).delete() }
            true
        } catch (e: Throwable) {
            Log.w("LocalLibraryIndex", "Could not save Local Music index to SQLite", e)
            false
        }
    }

    /**
     * Incrementally upserts only newly parsed/changed tracks and rejected files during a scan
     * checkpoint, avoiding O(N^2) full-table delete + re-encode + re-insert on large libraries.
     */
    fun upsertDeltaToDisk(
        context: Context,
        sourceKey: String,
        deltaEntries: List<LocalIndexCachedEntry>,
        deltaRejected: Map<String, LocalIndexFileRevision>,
        canCommit: () -> Boolean,
        commitUnderLock: (commit: () -> Unit) -> Boolean,
    ): Boolean {
        if (!canCommit()) return false
        if (deltaEntries.isEmpty() && deltaRejected.isEmpty()) return true
        val store = ReChordStoreBridge.store(context) ?: return false
        return try {
            val meta = FfiLocalIndexMeta(
                sourceKey = sourceKey,
                mediaStoreSignature = null,
                cueSignature = "",
                cueExpansionJson = null,
                updatedAtMs = System.currentTimeMillis(),
            )
            val tracks = deltaEntries.map { entry -> toFfiTrackRecord(sourceKey, entry) }
            val rejected = deltaRejected.entries.map { (k, rev) ->
                FfiLocalRejectedRecord(
                    fileKey = k,
                    modifiedMs = rev.modifiedMs,
                    sizeBytes = rev.sizeBytes,
                )
            }
            commitUnderLock {
                store.upsertLocalTracksBatch(meta, tracks, rejected)
            }
        } catch (e: Throwable) {
            Log.w("LocalLibraryIndex", "Could not checkpoint delta local tracks to SQLite", e)
            false
        }
    }

    private fun toFfiTrackRecord(sourceKey: String, entry: LocalIndexCachedEntry): FfiLocalTrackRecord {
        val s = entry.song
        return FfiLocalTrackRecord(
            stableKey = LocalLibraryIndex.songStableKey(s),
            sourceKey = sourceKey,
            title = s.title,
            artist = s.artist,
            album = s.albumName.orEmpty(),
            albumArtist = s.localAlbumArtist.orEmpty(),
            genre = s.localGenre.orEmpty(),
            year = s.normalizedYear(),
            releaseDateKey = s.normalizedReleaseDateKey(),
            durationMs = (parseDurationSeconds(s.durationText) ?: 0) * 1000L,
            sampleRateHz = s.normalizedSampleRateHz(),
            bitsPerSample = s.normalizedBitsPerSample(),
            dateAddedSec = s.normalizedDateAddedSeconds(),
            lastModifiedMs = entry.lastModifiedMs,
            sizeBytes = entry.sizeBytes,
            folderPath = s.normalizedFolderPath().orEmpty(),
            coverSignature = entry.coverSignature,
            artworkRevision = entry.artworkRevisionVersion,
            tagSchemaVersion = entry.tagSchemaVersion,
            songJson = json.encodeToString(Song.serializer(), s),
        )
    }

    fun deleteFiles(context: Context) {
        runCatching {
            val store = ReChordStoreBridge.store(context)
            store?.clearKvNamespace(KV_NAMESPACE)
            store?.clearLocalLibrary(null)
        }
        runCatching { legacyFileV2(context).delete() }
        runCatching { File(context.filesDir, "$INDEX_V2_NAME.bak").delete() }
        runCatching { legacyFileV1(context).delete() }
    }
}
