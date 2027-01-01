package com.music.bitchord.data.lyrics

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.music.bitchord.data.DebugLog as Log
import com.music.bitchord.data.remote.EmbeddedArt
import com.music.bitchord.data.remote.EmbeddedArt.toFfiRangeReader
import com.music.bitchord.rust.ReChordNative
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import com.music.bitchord.data.lyrics.format.withBackgroundVocals
import com.music.bitchord.data.lyrics.providers.LrcLib

/**
 * The lyrics already sitting inside a downloaded or local audio file.
 *
 * Container binary parsing (MP4/M4A, FLAC, ID3v2, Matroska/WebM, Ogg Vorbis/Opus)
 * runs exclusively in Rust (`rechord-tags::lyrics`) as the sole source of truth,
 * preferring `BITCHORD_LYRICS` (enhanced A2 word-timed LRC) over standard lyrics tags.
 *
 * Offline HLS/DASH packages (`playlist.m3u8`) check their sibling `lyrics.lrc`
 * directly; local audio files prefer embedded tags and fall back to `<basename>.lrc` (skipping `#cue:`).
 */
object EmbeddedLyrics {

    private const val TAG = "BitChord"
    private const val MAX_TAG_BYTES = 8 * 1024 * 1024

    /**
     * The lyrics inside [uriString], or null when it has none worth showing.
     *
     * Touches the filesystem, so it runs on [Dispatchers.IO] regardless of
     * where it is called from.
     */
    suspend fun forUri(context: Context, uriString: String): List<LyricLine>? =
        withContext(Dispatchers.IO) {
            val raw = runCatching { read(context, Uri.parse(uriString)) }
                .onFailure { Log.d(TAG, "no embedded lyrics in $uriString: ${it.message}") }
                .getOrNull()
                ?: return@withContext null
            linesOf(raw)?.withBackgroundVocals()
        }

    /**
     * [raw] as lines: LRC where it is stamped, else the words as plain,
     * unsynced lines. Null when there is nothing to show.
     */
    internal fun linesOf(raw: String): List<LyricLine>? {
        val synced = LrcLib.parseLrc(raw).takeIf { lines -> lines.any { it.text.isNotBlank() } }
        if (synced != null) return synced
        return raw.lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() && !LRC_ID_TAG.matches(it) }
            .map { LyricLine(0L, it) }.toList().ifEmpty { null }
    }

    /**
     * Whether [lines] carry timing. Only timed lyrics from the file end the
     * lookup; plain ones remain a fallback a network source may still beat.
     */
    fun isSynced(lines: List<LyricLine>): Boolean = lines.any { it.timeMs > 0L }

    /** The raw LRC text for the file, preferring this app's word-timed field. */
    internal fun read(context: Context, uri: Uri): String? {
        val filePath = uri.path.takeIf { uri.scheme == "file" }
        if (filePath?.endsWith(".m3u8", ignoreCase = true) == true) return sidecar(filePath)
        if (filePath != null) {
            val file = File(filePath).takeIf { it.isFile && it.canRead() }
            val embedded = file?.let {
                runCatching { ReChordNative.extractEmbeddedLyricsFromPath(it.path) }
                    .getOrNull()?.takeIf { text -> text.isNotBlank() }
            }
            return pickPreferred(embedded, sidecar(filePath))
        }
        openContentSeekableReader(context, uri)?.let { reader ->
            return try {
                fromReader(reader)
            } finally {
                runCatching { reader.close() }
            }
        }
        return runCatching {
            open(context, uri)?.use { fromBytes(it.readAtMost(MAX_TAG_BYTES)) }
        }.getOrNull()
    }

    /**
     * Picks between [embedded] tags and a sibling `.lrc` [sidecar]: synced embedded
     * lyrics always win (preserving word-synced A2 tags over plain `.lrc` files), while
     * a synced `.lrc` sidecar still beats unsynced embedded text.
     */
    internal fun pickPreferred(embedded: String?, sidecar: String?): String? {
        if (embedded == null) return sidecar
        if (sidecar == null) return embedded
        val embeddedSynced = linesOf(embedded)?.let(::isSynced) == true
        if (embeddedSynced) return embedded
        val sidecarSynced = linesOf(sidecar)?.let(::isSynced) == true
        return if (sidecarSynced) sidecar else embedded
    }

    /** The `lyrics.lrc` or `<basename>.lrc` sidecar next to [path], skipping `#cue:` virtual tracks. */
    internal fun sidecar(path: String?): String? {
        if (path == null || path.contains("#cue:", ignoreCase = true)) return null
        val source = File(path)
        val parent = source.parentFile ?: return null
        val candidates = if (source.name.endsWith(".m3u8", ignoreCase = true)) {
            listOf(File(parent, "lyrics.lrc"))
        } else {
            val base = source.name.substringBeforeLast('.', source.name)
            listOf(File(parent, "$base.lrc"))
        }
        for (file in candidates) {
            if (!file.isFile || file.length() !in 1..MAX_TAG_BYTES.toLong()) continue
            val text = runCatching { file.readText() }
                .onFailure { Log.d(TAG, "could not read $file: ${it.message}") }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
            if (text != null) return text
        }
        return null
    }

    /** Seek-backed extraction via Rust (`rechord-tags::lyrics`). */
    internal fun fromReader(reader: EmbeddedArt.Reader): String? = runCatching {
        ReChordNative.extractEmbeddedLyrics(reader.toFfiRangeReader())
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** In-memory byte-slice extraction via Rust (`rechord-tags::lyrics`). */
    internal fun fromBytes(head: ByteArray): String? =
        ReChordNative.extractEmbeddedLyricsFromBytes(head)?.takeIf { it.isNotBlank() }

    private fun openContentSeekableReader(context: Context, uri: Uri): EmbeddedArt.Reader? {
        if (uri.scheme == "file") return null
        var pfd: ParcelFileDescriptor? = null
        var fis: FileInputStream? = null
        return try {
            pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
            fis = FileInputStream(pfd.fileDescriptor)
            val channel = fis.channel
            val sz = runCatching { channel.size() }.getOrDefault(-1L)
            if (sz <= 0L) {
                runCatching { fis.close() }
                runCatching { pfd.close() }
                return null
            }
            val ownedPfd = pfd
            val ownedFis = fis
            object : EmbeddedArt.Reader {
                override val size: Long = sz
                override fun read(offset: Long, length: Int): ByteArray {
                    if (offset < 0L || length <= 0 || offset >= size) return ByteArray(0)
                    val want = minOf(length.toLong(), size - offset).toInt()
                    val buf = ByteBuffer.allocate(want)
                    var pos = offset
                    while (buf.hasRemaining()) {
                        val n = channel.read(buf, pos)
                        if (n <= 0) break
                        pos += n
                    }
                    val filled = buf.position()
                    if (filled <= 0) return ByteArray(0)
                    return if (filled == want) buf.array() else buf.array().copyOf(filled)
                }

                override fun close() {
                    runCatching { ownedFis.close() }
                    runCatching { ownedPfd.close() }
                }
            }
        } catch (_: Throwable) {
            runCatching { fis?.close() }
            runCatching { pfd?.close() }
            null
        }
    }

    private fun open(context: Context, uri: Uri): InputStream? =
        runCatching {
            if (uri.scheme == "file") {
                uri.path?.let { File(it).takeIf(File::exists)?.inputStream() }
            } else {
                context.contentResolver.openInputStream(uri)
            }
        }.getOrNull()

    private fun InputStream.readAtMost(max: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(max, 1 shl 16))
        val buffer = ByteArray(1 shl 16)
        var total = 0
        while (total < max) {
            val read = read(buffer, 0, minOf(buffer.size, max - total))
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    private val LRC_ID_TAG = Regex("""\[[A-Za-z#]+:[^\]]*]""")
}
