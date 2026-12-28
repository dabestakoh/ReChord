package com.music.bitchord.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.music.bitchord.data.model.SPOTIFY_MISSING_PREFIX
import com.music.bitchord.data.model.SPOTIFY_PENDING_PREFIX
import com.music.bitchord.data.model.Song
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Durable per-account local custom track order for playlists that cannot be
 * reordered server-side (live Spotify login playlists and public/non-owned
 * online YouTube Music playlists).
 *
 * Stored in `filesDir/playlist_order` (separate from `cacheDir`) so Android
 * cache eviction never erases the user's manual order.
 */
object CustomPlaylistOrderStore {
    private const val TAG = "CustomPlaylistOrderStore"
    private const val DIR_NAME = "playlist_order"
    private const val SCHEMA = 1

    private val lock = Any()
    // Empty list sentinel means "checked disk, no custom order saved".
    private val memory = ConcurrentHashMap<String, List<String>>()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    private data class StoredPlaylistOrder(
        val schema: Int = SCHEMA,
        val trackKeys: List<String> = emptyList(),
    )

    /**
     * Stable identifier for [song] within a playlist.
     *
     * Spotify tracks change `videoId` when transitioning from pending (`sp:`) or
     * missing (`sp-miss:`) to a matched YouTube Music ID, while their
     * `setVideoId` (`sp:<index>:<spotifyId>`) always carries the permanent
     * Spotify track ID. Using `"sp:<spotifyId>"` keeps custom order intact
     * across matches and retries.
     */
    fun trackOrderKey(song: Song): String {
        val setId = song.setVideoId
        if (!setId.isNullOrBlank()) {
            if (setId.startsWith(SPOTIFY_PENDING_PREFIX)) {
                val spotifyId = setId.substringAfterLast(':')
                if (spotifyId.isNotBlank()) return "$SPOTIFY_PENDING_PREFIX$spotifyId"
            }
            return setId
        }
        val vid = song.videoId
        return when {
            vid.startsWith(SPOTIFY_MISSING_PREFIX) ->
                "$SPOTIFY_PENDING_PREFIX${vid.removePrefix(SPOTIFY_MISSING_PREFIX)}"
            vid.startsWith(SPOTIFY_PENDING_PREFIX) -> vid
            else -> vid
        }
    }

    /**
     * Pure ordering helper: reorders [songs] to match [savedKeys], preserving
     * duplicates, dropping removed tracks, and appending newly added tracks at
     * the end in their natural order.
     */
    fun applyCustomOrder(songs: List<Song>, savedKeys: List<String>): List<Song> {
        if (songs.size <= 1 || savedKeys.isEmpty()) return songs
        val buckets = LinkedHashMap<String, ArrayDeque<Song>>(songs.size)
        for (song in songs) {
            val key = trackOrderKey(song)
            buckets.getOrPut(key) { ArrayDeque() }.addLast(song)
        }
        val ordered = ArrayList<Song>(songs.size)
        for (key in savedKeys) {
            val queue = buckets[key] ?: continue
            if (queue.isNotEmpty()) {
                ordered.add(queue.removeFirst())
            }
        }
        for (queue in buckets.values) {
            while (queue.isNotEmpty()) {
                ordered.add(queue.removeFirst())
            }
        }
        return ordered
    }

    fun read(context: Context, listener: String, browseId: String): List<String>? {
        val cacheKey = cacheKey(listener, browseId)
        memory[cacheKey]?.let { return it.takeIf(List<String>::isNotEmpty) }
        return synchronized(lock) {
            memory[cacheKey]?.let { return@synchronized it.takeIf(List<String>::isNotEmpty) }
            val file = fileFor(context, cacheKey)
            if (!file.exists()) {
                memory[cacheKey] = emptyList()
                return@synchronized null
            }
            val parsed = runCatching {
                val bytes = AtomicFile(file).readFully()
                val stored = json.decodeFromString<StoredPlaylistOrder>(bytes.decodeToString())
                if (stored.schema == SCHEMA) stored.trackKeys.filter(String::isNotBlank) else emptyList()
            }.onFailure {
                Log.w(TAG, "Failed to read custom playlist order", it)
            }.getOrDefault(emptyList())
            memory[cacheKey] = parsed
            parsed.takeIf(List<String>::isNotEmpty)
        }
    }

    fun hasCustomOrder(context: Context, listener: String, browseId: String): Boolean =
        !read(context, listener, browseId).isNullOrEmpty()

    fun save(context: Context, listener: String, browseId: String, songs: List<Song>): Boolean {
        val keys = songs.map(::trackOrderKey).filter(String::isNotBlank)
        val cacheKey = cacheKey(listener, browseId)
        return synchronized(lock) {
            if (keys.isEmpty()) {
                clearLocked(context, cacheKey)
                return@synchronized true
            }
            val file = fileFor(context, cacheKey)
            val atomic = AtomicFile(file)
            var stream: java.io.FileOutputStream? = null
            try {
                file.parentFile?.mkdirs()
                stream = atomic.startWrite()
                val payload = json.encodeToString(StoredPlaylistOrder(SCHEMA, keys))
                stream.write(payload.encodeToByteArray())
                atomic.finishWrite(stream)
                memory[cacheKey] = keys
                true
            } catch (t: Throwable) {
                if (stream != null) atomic.failWrite(stream)
                Log.w(TAG, "Failed to save custom playlist order", t)
                false
            }
        }
    }

    fun clear(context: Context, listener: String, browseId: String) {
        val cacheKey = cacheKey(listener, browseId)
        synchronized(lock) {
            clearLocked(context, cacheKey)
        }
    }

    fun apply(context: Context, listener: String, browseId: String, songs: List<Song>): List<Song> {
        val custom = read(context, listener, browseId) ?: return songs
        return applyCustomOrder(songs, custom)
    }

    private fun clearLocked(context: Context, cacheKey: String) {
        memory[cacheKey] = emptyList()
        val file = fileFor(context, cacheKey)
        if (file.exists()) {
            runCatching { AtomicFile(file).delete() }
                .onFailure { Log.w(TAG, "Failed to delete custom playlist order", it) }
        }
    }

    private fun cacheKey(listener: String, browseId: String): String = "$listener|$browseId"

    private fun fileFor(context: Context, cacheKey: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(cacheKey.encodeToByteArray())
        val hex = digest.joinToString("") { "%02x".format(it) }
        return File(File(context.filesDir, DIR_NAME), "$hex.json")
    }
}
