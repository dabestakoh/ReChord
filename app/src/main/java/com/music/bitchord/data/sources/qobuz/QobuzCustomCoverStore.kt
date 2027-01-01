package com.music.bitchord.data.sources.qobuz

import android.content.Context
import com.music.bitchord.data.NormalizedJpeg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Stores on-device custom cover overrides for Qobuz playlists, albums, and Favorite Tracks,
 * scoped per Qobuz account (`"$accountKey::$itemKey"`) so switching accounts never leaks covers.
 */
object QobuzCustomCoverStore {
    private const val INDEX_FILE = "qobuz_custom_covers.json"
    private const val ART_DIR = "qobuz_custom_art"

    private val lock = Any()
    @Volatile
    private var hydrated = false
    private val paths = LinkedHashMap<String, String>()

    private val _covers = MutableStateFlow<Map<String, String>>(emptyMap())
    val covers: StateFlow<Map<String, String>> = _covers.asStateFlow()

    fun compositeKey(accountKey: String, itemKey: String): String = "$accountKey::$itemKey"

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

    fun coverUrlFor(context: Context, accountKey: String, itemKey: String): String? {
        if (accountKey.isBlank() || itemKey.isBlank()) return null
        ensureHydrated(context)
        val key = compositeKey(accountKey, itemKey)
        val path = synchronized(lock) { paths[key] } ?: return null
        return if (File(path).isFile) {
            "file://$path"
        } else {
            synchronized(lock) {
                if (paths.remove(key) != null) {
                    persistLocked(context.applicationContext ?: context)
                    publishLocked()
                }
            }
            null
        }
    }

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

        if (jpeg == null) {
            val oldPath = synchronized(lock) {
                val removed = paths.remove(key)
                if (removed != null) {
                    persistLocked(appContext)
                    publishLocked()
                }
                removed
            }
            oldPath?.let { runCatching { File(it).delete() } }
            return@withContext null
        }

        val dir = File(appContext.filesDir, ART_DIR).apply { mkdirs() }
        val hash = sha256Hex(key).take(24)
        val outFile = File(dir, "qobuz_${hash}_${System.currentTimeMillis()}.jpg")
        val wrote = runCatching {
            outFile.writeBytes(jpeg.bytes)
            outFile.isFile && outFile.length() > 0L
        }.getOrDefault(false)
        if (!wrote) {
            runCatching { outFile.delete() }
            return@withContext null
        }

        val oldPath = synchronized(lock) {
            val previous = paths.put(key, outFile.absolutePath)
            persistLocked(appContext)
            publishLocked()
            previous
        }
        if (oldPath != null && oldPath != outFile.absolutePath) {
            runCatching { File(oldPath).delete() }
        }
        "file://${outFile.absolutePath}"
    }

    internal fun resetForTesting() {
        synchronized(lock) {
            hydrated = false
            paths.clear()
            _covers.value = emptyMap()
        }
    }

    private fun persistLocked(appContext: Context) {
        runCatching {
            val json = JSONObject()
            paths.forEach { (k, v) -> json.put(k, v) }
            val indexFile = File(appContext.filesDir, INDEX_FILE)
            val tmp = File(appContext.filesDir, "$INDEX_FILE.tmp")
            tmp.writeText(json.toString())
            if (!tmp.renameTo(indexFile)) {
                indexFile.writeText(json.toString())
                tmp.delete()
            }
        }
    }

    private fun publishLocked() {
        _covers.value = paths.mapValues { (_, path) -> "file://$path" }
    }

    private fun sha256Hex(input: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
