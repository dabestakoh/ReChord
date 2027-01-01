package com.music.bitchord.ui.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Remembers the disk-backed preview cache shared by both layout pickers. */
@Composable
fun rememberLayoutPreviewCache(): LayoutPreviewCache {
    val context = LocalContext.current.applicationContext
    return remember(context) { LayoutPreviewDiskCache.of(context) }
}

internal class LayoutPreviewDiskCache(context: Context) : LayoutPreviewCache {
    private val directory = File(context.cacheDir, DIR_NAME)
    private val memory = object : LruCache<String, ImageBitmap>(MEMORY_BUDGET_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width * value.height * 4).coerceAtLeast(1)
    }
    private val latest = ConcurrentHashMap<String, String>()
    private val _changes = MutableStateFlow(0L)
    override val changes: StateFlow<Long> = _changes.asStateFlow()

    override fun memory(key: String): ImageBitmap? = memory.get(key)

    override fun memoryLatest(slot: String): ImageBitmap? = latest[slot]?.let(memory::get)

    override suspend fun load(key: String): ImageBitmap? = withContext(Dispatchers.IO) {
        val file = fileFor(key)
        if (!file.isFile) return@withContext null
        decode(file)?.let { bitmap ->
            val image = bitmap.asImageBitmap()
            memory.put(key, image)
            image
        }
    }

    override suspend fun loadLatest(slot: String): ImageBitmap? = withContext(Dispatchers.IO) {
        val key = latest[slot] ?: readPointer(slot) ?: return@withContext null
        val file = fileFor(key)
        if (!file.isFile) return@withContext null
        decode(file)?.let { bitmap ->
            val image = bitmap.asImageBitmap()
            memory.put(key, image)
            rememberLatest(slot, key)
            image
        }
    }

    override suspend fun preloadSlots(slots: List<String>) {
        val missing = slots.distinct().filter { memoryLatest(it) == null }
        if (missing.isEmpty()) return
        val loadedAny = withContext(Dispatchers.IO) {
            coroutineScope {
                missing.map { slot ->
                    async { loadLatest(slot) != null }
                }.awaitAll().any { it }
            }
        }
        if (loadedAny) _changes.update { it + 1 }
    }

    override suspend fun store(key: String, slot: String, image: ImageBitmap) {
        val scaled = withContext(Dispatchers.Default) { downscale(image) }
        memory.put(key, scaled)
        rememberLatest(slot, key)
        _changes.update { it + 1 }
        withContext(Dispatchers.IO) {
            directory.mkdirs()
            val target = fileFor(key)
            val temp = File(directory, "${target.name}.tmp")
            try {
                val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
                val written = FileOutputStream(temp).use { out ->
                    scaled.asAndroidBitmap().compress(format, WEBP_QUALITY, out)
                }
                if (!written) {
                    temp.delete()
                    return@withContext
                }
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                writePointer(slot, key)
                trim()
            } catch (e: CancellationException) {
                temp.delete()
                throw e
            } catch (_: Throwable) {
                temp.delete()
            }
        }
    }

    private fun decode(file: File): Bitmap? {
        val options = BitmapFactory.Options()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            options.inPreferredConfig = Bitmap.Config.HARDWARE
        }
        return runCatching { BitmapFactory.decodeFile(file.absolutePath, options) }.getOrNull()
            ?: runCatching {
                BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options())
            }.getOrNull()
    }

    private fun downscale(image: ImageBitmap): ImageBitmap {
        val source = image.asAndroidBitmap()
        val config = source.config
        val software = if (config == Bitmap.Config.HARDWARE) {
            runCatching { source.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return image
        } else {
            source
        }
        if (software.width <= MAX_SAVED_WIDTH_PX) return software.asImageBitmap()
        val ratio = MAX_SAVED_WIDTH_PX.toFloat() / software.width
        val height = (software.height * ratio).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(software, MAX_SAVED_WIDTH_PX, height, true)
        return scaled.asImageBitmap()
    }

    private fun rememberLatest(slot: String, key: String) {
        latest[slot] = key
        if (latest.size <= MAX_SLOTS) return
        val iterator = latest.keys.iterator()
        while (latest.size > MAX_SLOTS && iterator.hasNext()) {
            val candidate = iterator.next()
            if (candidate != slot) latest.remove(candidate)
        }
    }

    private fun fileFor(key: String): File = File(directory, "${hash(key)}.webp")

    private fun pointerFor(slot: String): File = File(directory, "${hash(slot)}.last")

    private fun readPointer(slot: String): String? = runCatching {
        pointerFor(slot).takeIf(File::isFile)?.readText()?.trim()?.takeIf(String::isNotEmpty)
    }.getOrNull()

    private fun writePointer(slot: String, key: String) {
        val target = pointerFor(slot)
        val temp = File(directory, "${target.name}.tmp")
        runCatching {
            temp.writeText(key)
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        }.onFailure { temp.delete() }
    }

    private fun trim() {
        val entries = directory.listFiles()?.filter(File::isFile) ?: return
        val images = entries.filter { it.name.endsWith(".webp") }
            .sortedByDescending(File::lastModified)
        var bytes = 0L
        images.forEachIndexed { index, file ->
            bytes += file.length()
            if (index >= MAX_FILES || bytes > MAX_DISK_BYTES) file.delete()
        }
        entries.filter { it.name.endsWith(".last") }
            .sortedByDescending(File::lastModified)
            .drop(MAX_SLOTS)
            .forEach(File::delete)
        val staleBefore = System.currentTimeMillis() - STALE_TEMP_MS
        entries.filter { it.name.endsWith(".tmp") && it.lastModified() < staleBefore }
            .forEach(File::delete)
    }

    private fun hash(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return buildString(digest.size * 2) {
            digest.forEach { byte ->
                val v = byte.toInt() and 0xff
                append(HEX[v ushr 4])
                append(HEX[v and 0x0f])
            }
        }
    }

    companion object {
        @Volatile private var instance: LayoutPreviewDiskCache? = null
        private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun of(context: Context): LayoutPreviewDiskCache = instance ?: synchronized(this) {
            instance ?: LayoutPreviewDiskCache(context).also { instance = it }
        }

        /** Drops in-memory preview bitmaps under memory pressure; disk cache stays intact. */
        fun trimMemory() {
            instance?.let { cache ->
                cache.memory.evictAll()
                cache.latest.clear()
            }
        }

        /** Clears both in-memory and disk layout previews (Settings → Clear image cache). */
        fun clearAllAsync(context: Context) {
            val dir = File(context.applicationContext.cacheDir, DIR_NAME)
            instance?.let { cache ->
                cache.memory.evictAll()
                cache.latest.clear()
            }
            cleanupScope.launch {
                runCatching { dir.deleteRecursively() }
                instance?.let { cache ->
                    cache.memory.evictAll()
                    cache.latest.clear()
                    cache._changes.update { it + 1 }
                }
            }
        }

        const val DIR_NAME = "theme"
        const val MEMORY_BUDGET_BYTES = 20 * 1024 * 1024
        const val MAX_SAVED_WIDTH_PX = 540
        const val WEBP_QUALITY = 82
        const val MAX_FILES = 120
        const val MAX_SLOTS = 240
        const val STALE_TEMP_MS = 10 * 60 * 1000L
        const val MAX_DISK_BYTES = 16L * 1024 * 1024
        const val HEX = "0123456789abcdef"
    }
}
