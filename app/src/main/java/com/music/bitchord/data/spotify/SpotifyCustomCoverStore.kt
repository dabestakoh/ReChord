package com.music.bitchord.data.spotify

import android.content.Context
import com.music.bitchord.data.NormalizedJpeg
import com.music.bitchord.data.local.LocalArtwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Stores on-device custom cover overrides for Spotify playlists and folders,
 * scoped per Spotify account (`"$accountKey::$itemKey"`) so switching accounts
 * never leaks artwork (e.g. for `"liked"`).
 */
object SpotifyCustomCoverStore {
    const val LIKED_SONGS_FALLBACK_COVER = "https://misc.scdn.co/liked-songs/liked-songs-640.png"
    private const val INDEX_FILE = "spotify_custom_covers.json"
    private const val ART_DIR = "custom_art"

    private val lock = Any()
    @Volatile
    private var hydrated = false
    private val paths = LinkedHashMap<String, String>()

    private val _covers = MutableStateFlow<Map<String, String>>(emptyMap())
    val covers: StateFlow<Map<String, String>> = _covers.asStateFlow()

    fun compositeKey(accountKey: String, itemKey: String): String = "$accountKey::$itemKey"

    /** Hydrates the in-memory index from disk once (safe to call from any thread). */
    fun ensureHydrated(context: Context) {
        if (hydrated) return
        val appContext = context.applicationContext ?: context
        synchronized(lock) {
            if (hydrated) return
            paths.clear()
            val indexFile = File(appContext.filesDir, INDEX_FILE)
            if (indexFile.isFile) {
                runCatching {
                    val json = JSONObject(indexFile.readText())
                    val keys = json.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val path = json.optString(key)
                        if (path.isNotBlank() && File(path).isFile) {
                            paths[key] = path
                        }
                    }
                }
            }
            hydrated = true
            publishLocked()
        }
    }

    /** Returns `"file://<path>"` if a valid custom cover exists for this account + item. */
    fun coverUrlFor(context: Context, accountKey: String, itemKey: String): String? {
        if (accountKey.isBlank() || itemKey.isBlank()) return null
        ensureHydrated(context)
        val key = compositeKey(accountKey, itemKey)
        val path = synchronized(lock) { paths[key] } ?: return null
        return if (File(path).isFile) "file://$path" else {
            synchronized(lock) {
                if (paths.remove(key) != null) {
                    persistLocked(context.applicationContext ?: context)
                    publishLocked()
                }
            }
            null
        }
    }

    /**
     * Saves a normalized JPEG as the custom cover for [accountKey] + [itemKey],
     * or clears the override when [jpeg] is `null`.
     * Returns `"file://<newPath>"` on save, or `null` on reset / write failure.
     */
    suspend fun setCover(
        context: Context,
        accountKey: String,
        itemKey: String,
        jpeg: NormalizedJpeg?,
    ): String? = withContext(Dispatchers.IO) {
        if (accountKey.isBlank() || itemKey.isBlank()) return@withContext null
        val appContext = context.applicationContext ?: context
        ensureHydrated(appContext)
        val key = compositeKey(accountKey, itemKey)
        val newPath = if (jpeg != null && jpeg.bytes.isNotEmpty()) {
            val dir = File(appContext.filesDir, ART_DIR).apply { mkdirs() }
            val hash = shortHash(key)
            val out = File(dir, "spotify_${hash}_${System.currentTimeMillis()}.jpg")
            runCatching {
                out.writeBytes(jpeg.bytes)
                out.absolutePath
            }.getOrNull() ?: return@withContext null
        } else {
            null
        }

        val oldPath = synchronized(lock) {
            val prev = paths[key]
            if (newPath != null) {
                paths[key] = newPath
            } else {
                paths.remove(key)
            }
            persistLocked(appContext)
            publishLocked()
            prev
        }

        if (!oldPath.isNullOrBlank() && oldPath != newPath) {
            runCatching { File(oldPath).delete() }
            runCatching { LocalArtwork.invalidateCoversFor(appContext, listOf("file://$oldPath")) }
        }
        newPath?.let { "file://$it" }
    }

    /** Resolves Spotify's original cover URL for [playlistId] so resetting a cover restores artwork immediately. */
    suspend fun resolveFallbackSpotifyCoverUrl(
        context: Context,
        cookie: String,
        playlistId: String,
    ): String? {
        if (playlistId == SpotifyLibrary.LIKED_ID) return LIKED_SONGS_FALLBACK_COVER
        val account = SpotifySnapshotCache.accountKey(cookie)
        val root = SpotifySnapshotCache.menuState.value
        if (root.accountKey == account) {
            root.playlists.firstOrNull { !it.isFolder && it.id == playlistId }
                ?.imageUrl?.takeIf(String::isNotBlank)?.let { return it }
        }
        SpotifySnapshotCache.folderStates.value.values.forEach { menu ->
            if (menu.accountKey == account) {
                menu.playlists.firstOrNull { !it.isFolder && it.id == playlistId }
                    ?.imageUrl?.takeIf(String::isNotBlank)?.let { return it }
            }
        }
        return SpotifySnapshotCache.readPlaylist(context, cookie, playlistId)
            ?.coverUrl?.takeIf(String::isNotBlank)
    }

    /** Test-only reset of in-memory state. */
    internal fun resetForTests() {
        synchronized(lock) {
            hydrated = false
            paths.clear()
            _covers.value = emptyMap()
        }
    }

    private fun publishLocked() {
        _covers.value = paths.mapValues { (_, path) -> "file://$path" }
    }

    private fun persistLocked(appContext: Context) {
        val json = JSONObject()
        paths.forEach { (k, v) -> json.put(k, v) }
        val target = File(appContext.filesDir, INDEX_FILE)
        val tmp = File(appContext.filesDir, "$INDEX_FILE.tmp")
        runCatching {
            tmp.writeText(json.toString())
            if (!tmp.renameTo(target)) {
                target.writeText(json.toString())
                tmp.delete()
            }
        }
    }

    private fun shortHash(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }
}
