package com.music.bitchord.data

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import com.music.bitchord.BuildConfig
import com.music.bitchord.playback.AudioRouting
import com.music.bitchord.playback.diagnostics.PlaybackTimeline
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.lang.ref.WeakReference
import java.net.URI
import java.net.URL
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal enum class DiagnosticOutputOption(val wireLabel: String) {
    HEADPHONE_JACK("Headphone Jack"),
    USB_DAC("USB DAC"),
    BLUETOOTH("Bluetooth"),
    PHONE_SPEAKER("Phone Speaker"),
    OTHER("Others"),
}

internal enum class DiagnosticCategory(val wireLabel: String, val wireKey: String) {
    PLAYBACK_AUDIO("Playback / Audio", "playback_audio"),
    USB_DAC("USB DAC", "usb_dac"),
    STREAMING_SOURCES("Streaming / Sources", "streaming_sources"),
    DOWNLOADS_LOCAL("Downloads / Local", "downloads_local"),
    CRASH_UI("Crash / UI", "crash_ui"),
    OTHER("Other", "other"),
}

internal data class DiagnosticUserReport(
    val phoneModel: String,
    val androidVersion: String,
    val outputUsed: DiagnosticOutputOption,
    val otherOutput: String = "",
    val category: DiagnosticCategory = DiagnosticCategory.OTHER,
    val description: String = "",
    val reporter: String = "",
)

@Immutable
internal data class DiagnosticAttachment(
    val id: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val stagedPath: String,
)

internal sealed interface DiagnosticAttachmentStageResult {
    data class Added(val attachment: DiagnosticAttachment) : DiagnosticAttachmentStageResult
    data object TooMany : DiagnosticAttachmentStageResult
    data object TooLarge : DiagnosticAttachmentStageResult
    data object Unsupported : DiagnosticAttachmentStageResult
    data object Corrupted : DiagnosticAttachmentStageResult
}

internal sealed interface DiagnosticSubmitResult {
    data class Success(val referenceId: String) : DiagnosticSubmitResult

    enum class FailureKind {
        OFFLINE,
        RATE_LIMITED,
        TOO_LARGE,
        UNAVAILABLE,
        INVALID_REQUEST,
        SERVER_ERROR,
    }

    data class Failure(val kind: FailureKind, val httpStatus: Int? = null) : DiagnosticSubmitResult
}

internal sealed interface DiagnosticSubmitUiState {
    data object Idle : DiagnosticSubmitUiState
    data object Sending : DiagnosticSubmitUiState
    data class Sent(val referenceId: String) : DiagnosticSubmitUiState
    data class Failed(val kind: DiagnosticSubmitResult.FailureKind) : DiagnosticSubmitUiState
}

/**
 * Single owner for staging diagnostic .txt files for Android's Share sheet and submitting
 * structured diagnostic reports to the configured relay worker.
 */
internal object DiagnosticLogSharer {
    private const val SHARED_DIAGNOSTICS_SUBDIR = "shared/diagnostics"
    private const val STAGED_ATTACHMENTS_SUBDIR = "shared/diagnostics/attachments"
    private const val STAGED_SOURCE_PREFIX = "src_"
    private const val STAGED_SHARE_TTL_MS = 10 * 60 * 1000L
    private const val MAX_STAGED_SHARE_FILES = 5
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val MEDIA_CONNECT_TIMEOUT_MS = 15_000
    private const val MEDIA_READ_TIMEOUT_MS = 35_000
    private const val MAX_RESPONSE_BYTES = 8 * 1024

    internal const val MAX_PHONE_MODEL_CHARS = 120
    internal const val MAX_ANDROID_VERSION_CHARS = 80
    internal const val MAX_OTHER_OUTPUT_CHARS = 120
    internal const val MAX_REPORTER_CHARS = 80
    internal const val MAX_DESCRIPTION_CHARS = 1_000
    internal const val MAX_REPORT_UTF8_BYTES = 245_000
    internal const val MAX_ATTACHMENTS = 3
    internal const val MAX_TOTAL_ATTACHMENT_BYTES = 7_864_320L // 7.5 MiB (leaves headroom for log + multipart under Discord 10 MB cap)
    private const val MAX_SOURCE_IMAGE_BYTES = 50L * 1024L * 1024L
    private const val MAX_IMAGE_DIMENSION_PX = 1_920
    private const val MAX_SINGLE_IMAGE_BYTES = 1_500_000L
    private val ALLOWED_VIDEO_MIMES = setOf("video/mp4", "video/webm")
    internal val ALLOWED_ATTACHMENT_MIMES = setOf(
        "image/jpeg",
        "image/png",
        "image/webp",
        "video/mp4",
        "video/webm",
    )

    private val submitMutex = Mutex()
    private val submitScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _submitUiState = MutableStateFlow<DiagnosticSubmitUiState>(DiagnosticSubmitUiState.Idle)
    val submitUiState: StateFlow<DiagnosticSubmitUiState> = _submitUiState.asStateFlow()

    private val fileStampFormat = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT)
        .withZone(ZoneOffset.UTC)
    private val json = Json { ignoreUnknownKeys = true }

    fun startSubmission(
        context: Context,
        userReport: DiagnosticUserReport,
        attachments: List<DiagnosticAttachment> = emptyList(),
        baseUrl: String = BuildConfig.DIAGNOSTICS_API_URL,
    ) {
        if (_submitUiState.value is DiagnosticSubmitUiState.Sending) return
        if (!isReadyToSend(userReport)) return
        val appContext = context.applicationContext
        val snapshotAttachments = attachments.toList()
        _submitUiState.value = DiagnosticSubmitUiState.Sending
        submitScope.launch {
            val result = submitDiagnosticReport(
                context = appContext,
                userReport = userReport,
                attachments = snapshotAttachments,
                baseUrl = baseUrl,
            )
            _submitUiState.value = when (result) {
                is DiagnosticSubmitResult.Success -> DiagnosticSubmitUiState.Sent(result.referenceId)
                is DiagnosticSubmitResult.Failure -> DiagnosticSubmitUiState.Failed(result.kind)
            }
        }
    }

    fun formatAttachmentSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe == 0L -> "0 KB"
            safe < 1024L * 1024L -> "${((safe + 512L) / 1024L).coerceAtLeast(1L)} KB"
            else -> String.format(Locale.US, "%.1f MB", safe.toDouble() / (1024.0 * 1024.0))
        }
    }

    suspend fun stageAttachment(
        context: Context,
        uri: Uri,
        existing: List<DiagnosticAttachment>,
    ): DiagnosticAttachmentStageResult {
        if (existing.size >= MAX_ATTACHMENTS) return DiagnosticAttachmentStageResult.TooMany
        val remainingBytes = MAX_TOTAL_ATTACHMENT_BYTES - existing.sumOf { it.sizeBytes }
        if (remainingBytes <= 0L) return DiagnosticAttachmentStageResult.TooLarge
        val appContext = context.applicationContext
        return withContext(Dispatchers.IO) {
            val resolver = appContext.contentResolver
            val rawName = queryDisplayName(resolver, uri)
            val rawMime = runCatching { resolver.getType(uri) }.getOrNull()
            val mimeType = resolveAttachmentMime(rawMime, rawName)
                ?: return@withContext DiagnosticAttachmentStageResult.Unsupported
            val dir = File(appContext.cacheDir, STAGED_ATTACHMENTS_SUBDIR).apply { mkdirs() }
            if (mimeType.startsWith("image/")) {
                stageCompressedImage(resolver, uri, rawName, dir, remainingBytes)
            } else if (mimeType in ALLOWED_VIDEO_MIMES) {
                stageBoundedVideo(resolver, uri, mimeType, rawName, dir, remainingBytes)
            } else {
                DiagnosticAttachmentStageResult.Unsupported
            }
        }
    }

    fun deleteStagedAttachment(attachment: DiagnosticAttachment) {
        runCatching { File(attachment.stagedPath).delete() }
    }

    fun deleteStagedAttachments(attachments: List<DiagnosticAttachment>) {
        attachments.forEach(::deleteStagedAttachment)
    }

    internal fun resolveAttachmentMime(rawMime: String?, displayName: String?): String? {
        val normalized = rawMime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (normalized.startsWith("image/")) return normalized
        if (normalized in ALLOWED_VIDEO_MIMES) return normalized
        val ext = displayName?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "heic", "heif" -> "image/heic"
            "mp4", "m4v" -> "video/mp4"
            "webm" -> "video/webm"
            else -> null
        }
    }

    private fun queryDisplayName(resolver: android.content.ContentResolver, uri: Uri): String? =
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()

    private fun pruneStaleAttachmentTemps(dir: File, nowMs: Long = System.currentTimeMillis()) {
        runCatching {
            val cutoff = nowMs - STAGED_SHARE_TTL_MS
            dir.listFiles { file ->
                file.isFile && file.name.startsWith(STAGED_SOURCE_PREFIX) && file.lastModified() < cutoff
            }?.forEach { runCatching { it.delete() } }
        }
    }

    /**
     * Copies [uri] into [destFile] in a single bounded pass.
     *
     * When [AssetFileDescriptor.getStartOffset] is 0, reads directly from the underlying OS
     * [java.io.FileDescriptor] so a stale MediaStore `_size` / declared length does not truncate
     * the stream early. Returns copied byte count (> 0), -1L if [maxBytes] was exceeded, or -2L
     * on read failure.
     */
    private fun copyUriToBoundedFile(
        resolver: android.content.ContentResolver,
        uri: Uri,
        destFile: File,
        maxBytes: Long,
    ): Long {
        val afd = runCatching { resolver.openAssetFileDescriptor(uri, "r") }.getOrNull()
        if (afd != null) {
            return runCatching {
                afd.use { descriptor ->
                    val knownSize = if (descriptor.startOffset == 0L) {
                        descriptor.parcelFileDescriptor.statSize
                    } else {
                        descriptor.declaredLength
                    }
                    if (knownSize > maxBytes) return@use -1L
                    val input: InputStream = if (descriptor.startOffset == 0L) {
                        FileInputStream(descriptor.fileDescriptor)
                    } else {
                        descriptor.createInputStream()
                    }
                    input.use { stream ->
                        copyStreamToBoundedFile(stream, destFile, maxBytes)
                    }
                }
            }.getOrDefault(-2L)
        }
        return runCatching {
            val input = resolver.openInputStream(uri) ?: return@runCatching -2L
            input.use { stream ->
                copyStreamToBoundedFile(stream, destFile, maxBytes)
            }
        }.getOrDefault(-2L)
    }

    private fun copyStreamToBoundedFile(
        stream: InputStream,
        destFile: File,
        maxBytes: Long,
    ): Long {
        return destFile.outputStream().use { out ->
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val n = stream.read(buf)
                if (n <= 0) break
                total += n
                if (total > maxBytes) {
                    return@use -1L
                }
                out.write(buf, 0, n)
            }
            total
        }
    }

    private fun stageCompressedImage(
        resolver: android.content.ContentResolver,
        uri: Uri,
        rawName: String?,
        dir: File,
        remainingBytes: Long,
    ): DiagnosticAttachmentStageResult {
        pruneStaleAttachmentTemps(dir)
        val id = UUID.randomUUID().toString().take(8)
        val tempSource = File(dir, "$STAGED_SOURCE_PREFIX$id.tmp")
        var decoded: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            val copiedBytes = copyUriToBoundedFile(resolver, uri, tempSource, MAX_SOURCE_IMAGE_BYTES)
            if (copiedBytes == -1L) return DiagnosticAttachmentStageResult.TooLarge
            if (copiedBytes <= 0L) return DiagnosticAttachmentStageResult.Corrupted
            val recognizedContainer = isRecognizedImageContainer(tempSource)
            if (recognizedContainer && !hasCompleteImageContainer(tempSource)) {
                return DiagnosticAttachmentStageResult.Corrupted
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                decoded = try {
                    val source = ImageDecoder.createSource(tempSource)
                    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        decoder.isMutableRequired = false
                        // Reject truncated/corrupt images strictly instead of filling undecoded rows black.
                        decoder.setOnPartialImageListener { false }
                        val w = info.size.width
                        val h = info.size.height
                        val longest = maxOf(w, h)
                        if (longest > MAX_IMAGE_DIMENSION_PX) {
                            val scale = MAX_IMAGE_DIMENSION_PX.toFloat() / longest.toFloat()
                            decoder.setTargetSize(
                                (w * scale).roundToInt().coerceAtLeast(1),
                                (h * scale).roundToInt().coerceAtLeast(1),
                            )
                        }
                    }
                } catch (_: ImageDecoder.DecodeException) {
                    return if (recognizedContainer) {
                        DiagnosticAttachmentStageResult.Corrupted
                    } else {
                        DiagnosticAttachmentStageResult.Unsupported
                    }
                }
                scaled = decoded
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(tempSource.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    return if (recognizedContainer) {
                        DiagnosticAttachmentStageResult.Corrupted
                    } else {
                        DiagnosticAttachmentStageResult.Unsupported
                    }
                }
                var sample = 1
                while (
                    (bounds.outWidth / sample) > MAX_IMAGE_DIMENSION_PX * 2 ||
                    (bounds.outHeight / sample) > MAX_IMAGE_DIMENSION_PX * 2
                ) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bmp = BitmapFactory.decodeFile(tempSource.absolutePath, decodeOpts)
                    ?: return if (recognizedContainer) {
                        DiagnosticAttachmentStageResult.Corrupted
                    } else {
                        DiagnosticAttachmentStageResult.Unsupported
                    }
                decoded = bmp
                val maxDim = maxOf(bmp.width, bmp.height)
                scaled = if (maxDim > MAX_IMAGE_DIMENSION_PX) {
                    val ratio = MAX_IMAGE_DIMENSION_PX.toFloat() / maxDim.toFloat()
                    val targetW = (bmp.width * ratio).roundToInt().coerceAtLeast(1)
                    val targetH = (bmp.height * ratio).roundToInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(bmp, targetW, targetH, true)
                } else {
                    bmp
                }
            }

            val outputBitmap = scaled ?: return DiagnosticAttachmentStageResult.Corrupted
            val byteLimit = minOf(MAX_SINGLE_IMAGE_BYTES, remainingBytes)
            val staged = File(dir, "att_$id.jpg")
            var finalSize = -1L
            var sawInvalidEncode = false
            for (quality in intArrayOf(82, 68, 52)) {
                staged.outputStream().use { out ->
                    if (!outputBitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
                        runCatching { staged.delete() }
                        return DiagnosticAttachmentStageResult.Corrupted
                    }
                }
                val size = staged.length()
                if (!isCompleteJpegFile(staged)) {
                    sawInvalidEncode = true
                    continue
                }
                if (size in 1..byteLimit) {
                    finalSize = size
                    break
                }
            }
            if (finalSize <= 0L) {
                runCatching { staged.delete() }
                return if (sawInvalidEncode) {
                    DiagnosticAttachmentStageResult.Corrupted
                } else {
                    DiagnosticAttachmentStageResult.TooLarge
                }
            }
            val cleanStem = cleanSingleLine(
                rawName?.substringBeforeLast('.')?.ifBlank { null } ?: "screenshot-$id",
                48,
            ).ifEmpty { "screenshot-$id" }
            DiagnosticAttachmentStageResult.Added(
                DiagnosticAttachment(
                    id = id,
                    displayName = "$cleanStem.jpg",
                    mimeType = "image/jpeg",
                    sizeBytes = finalSize,
                    stagedPath = staged.absolutePath,
                ),
            )
        } catch (_: Throwable) {
            DiagnosticAttachmentStageResult.Corrupted
        } finally {
            runCatching { tempSource.delete() }
            if (scaled != null && scaled !== decoded) scaled.recycle()
            decoded?.recycle()
        }
    }

    private fun stageBoundedVideo(
        resolver: android.content.ContentResolver,
        uri: Uri,
        mimeType: String,
        rawName: String?,
        dir: File,
        remainingBytes: Long,
    ): DiagnosticAttachmentStageResult {
        pruneStaleAttachmentTemps(dir)
        val id = UUID.randomUUID().toString().take(8)
        val ext = if (mimeType == "video/webm") "webm" else "mp4"
        val staged = File(dir, "att_$id.$ext")
        val copyResult = copyUriToBoundedFile(resolver, uri, staged, remainingBytes)

        if (copyResult == -1L) {
            runCatching { staged.delete() }
            return DiagnosticAttachmentStageResult.TooLarge
        }
        if (copyResult <= 0L) {
            runCatching { staged.delete() }
            return DiagnosticAttachmentStageResult.Corrupted
        }
        if (!hasValidVideoContainer(staged, mimeType)) {
            runCatching { staged.delete() }
            return DiagnosticAttachmentStageResult.Corrupted
        }
        val cleanStem = cleanSingleLine(
            rawName?.substringBeforeLast('.')?.ifBlank { null } ?: "clip-$id",
            48,
        ).ifEmpty { "clip-$id" }
        return DiagnosticAttachmentStageResult.Added(
            DiagnosticAttachment(
                id = id,
                displayName = "$cleanStem.$ext",
                mimeType = mimeType,
                sizeBytes = copyResult,
                stagedPath = staged.absolutePath,
            ),
        )
    }

    private fun isRecognizedImageContainer(file: File): Boolean {
        val len = file.length()
        if (!file.isFile || len < 4L) return false
        val head = readFileSlice(file, 0L, minOf(len, 16L).toInt()) ?: return false
        return (head.size >= 8 && matchesAt(head, 0, PNG_SIGNATURE)) ||
            (head.size >= 2 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte()) ||
            (head.size >= 12 && matchesAsciiAt(head, 0, "RIFF") && matchesAsciiAt(head, 8, "WEBP"))
    }

    /**
     * Checks container-level completeness for PNG, JPEG, and WebP so truncated files fail closed
     * even before decoding (including on API 26-27 where [ImageDecoder] is unavailable).
     * Unknown containers (such as HEIC/HEIF) return true so the platform decoder decides.
     */
    internal fun hasCompleteImageContainer(file: File): Boolean {
        val len = file.length()
        if (!file.isFile || len < 4L) return false
        val head = readFileSlice(file, 0L, minOf(len, 16L).toInt()) ?: return false

        // PNG: walk chunks by declared length until IEND so trailing vendor metadata is allowed
        // while any truncated IDAT or missing IEND fails.
        if (head.size >= 8 && matchesAt(head, 0, PNG_SIGNATURE)) {
            return hasCompletePngChunks(file, len)
        }

        // JPEG: walk marker segments past EXIF/APPn (skipping embedded thumbnail FF D9 markers)
        // to SOS (FF DA), then require EOI (FF D9) after SOS (supports Motion Photos).
        if (head.size >= 2 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte()) {
            return hasCompleteJpegStream(file, len)
        }

        // WebP: RIFF <uint32 LE payload size> WEBP, total length >= 8 + payload size.
        if (head.size >= 12 &&
            matchesAsciiAt(head, 0, "RIFF") &&
            matchesAsciiAt(head, 8, "WEBP")
        ) {
            val riffPayloadSize = readUInt32LE(head, 4)
            return riffPayloadSize >= 4L && len >= 8L + riffPayloadSize
        }

        return true
    }

    private fun hasCompletePngChunks(file: File, fileLen: Long): Boolean = runCatching {
        if (fileLen < 24L) return@runCatching false
        RandomAccessFile(file, "r").use { raf ->
            var offset = 8L
            val header = ByteArray(8)
            while (offset + 12L <= fileLen) {
                raf.seek(offset)
                if (readFullyCount(raf, header) != 8) return@use false
                val chunkLen = readUInt32BE(header, 0)
                val chunkEnd = offset + 12L + chunkLen
                if (chunkEnd < offset || chunkEnd > fileLen) return@use false
                if (matchesAsciiAt(header, 4, "IEND")) {
                    return@use chunkLen == 0L
                }
                offset = chunkEnd
            }
            false
        }
    }.getOrDefault(false)

    private fun hasCompleteJpegStream(file: File, fileLen: Long): Boolean = runCatching {
        if (fileLen < 4L) return@runCatching false
        val sosOffset = RandomAccessFile(file, "r").use { raf ->
            raf.seek(2L)
            var segments = 0
            while (raf.filePointer < fileLen && segments < 2_048) {
                var b = raf.read()
                while (b != 0xFF) {
                    if (b < 0) return@use -1L
                    b = raf.read()
                }
                while (b == 0xFF) {
                    b = raf.read()
                    if (b < 0) return@use -1L
                }
                if (b == 0x00) continue
                if (b == 0xDA) {
                    // Reached Start of Scan (past all APPn / EXIF thumbnails).
                    val lenHi = raf.read()
                    val lenLo = raf.read()
                    if (lenHi < 0 || lenLo < 0) return@use -1L
                    val sosHeaderLen = (lenHi shl 8) or lenLo
                    if (sosHeaderLen < 2) return@use -1L
                    val scanStart = raf.filePointer + (sosHeaderLen - 2).toLong()
                    return@use if (scanStart <= fileLen) scanStart else -1L
                }
                if (b == 0xD9) return@use -1L // EOI before any SOS scan.
                if (b == 0x01 || b in 0xD0..0xD8) {
                    segments += 1
                    continue
                }
                val lenHi = raf.read()
                val lenLo = raf.read()
                if (lenHi < 0 || lenLo < 0) return@use -1L
                val segLen = (lenHi shl 8) or lenLo
                if (segLen < 2) return@use -1L
                val nextPos = raf.filePointer + (segLen - 2).toLong()
                if (nextPos > fileLen) return@use -1L
                raf.seek(nextPos)
                segments += 1
            }
            -1L
        }
        if (sosOffset < 0L) return@runCatching false
        fileContainsSequenceAfter(file, startOffset = sosOffset, needle = JPEG_EOI_BYTES)
    }.getOrDefault(false)

    internal fun isCompleteJpegFile(file: File): Boolean {
        val len = file.length()
        if (!file.isFile || len < 4L) return false
        val head = readFileSlice(file, 0L, 2) ?: return false
        val tail = readFileSlice(file, len - 2L, 2) ?: return false
        return head[0] == 0xFF.toByte() &&
            head[1] == 0xD8.toByte() &&
            tail[0] == 0xFF.toByte() &&
            tail[1] == 0xD9.toByte()
    }

    /**
     * Verifies video container integrity:
     * - MP4: walks top-level ISO BMFF boxes to confirm `ftyp` and `moov` exist and no box extends past EOF.
     * - WebM: verifies EBML header magic (`1A 45 DF A3`).
     */
    internal fun hasValidVideoContainer(file: File, mimeType: String): Boolean {
        val len = file.length()
        if (!file.isFile || len < 4L) return false
        return when (mimeType) {
            "video/webm" -> {
                val head = readFileSlice(file, 0L, 4) ?: return false
                head.size >= 4 && matchesAt(head, 0, WEBM_EBML_HEADER)
            }
            "video/mp4" -> hasCompleteMp4Boxes(file, len)
            else -> false
        }
    }

    private fun hasCompleteMp4Boxes(file: File, fileLen: Long): Boolean = runCatching {
        if (fileLen < 16L) return@runCatching false
        RandomAccessFile(file, "r").use { raf ->
            var offset = 0L
            var hasFtyp = false
            var hasMoov = false
            var boxesWalked = 0
            val header = ByteArray(8)
            val extLen = ByteArray(8)
            while (offset < fileLen && boxesWalked < 4_096) {
                if (offset + 8L > fileLen) return@use false
                raf.seek(offset)
                if (readFullyCount(raf, header) != 8) return@use false
                val rawSize = readUInt32BE(header, 0)
                val boxSize = when (rawSize) {
                    0L -> fileLen - offset
                    1L -> {
                        if (offset + 16L > fileLen) return@use false
                        if (readFullyCount(raf, extLen) != 8) return@use false
                        readUInt64BE(extLen, 0)
                    }
                    else -> rawSize
                }
                val minHeader = if (rawSize == 1L) 16L else 8L
                if (boxSize < minHeader || boxSize > fileLen - offset) return@use false
                if (matchesAsciiAt(header, 4, "ftyp")) hasFtyp = true
                if (matchesAsciiAt(header, 4, "moov")) hasMoov = true
                offset += boxSize
                boxesWalked += 1
            }
            hasFtyp && hasMoov && offset == fileLen
        }
    }.getOrDefault(false)

    private fun readFullyCount(raf: RandomAccessFile, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = raf.read(buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun readUInt64BE(data: ByteArray, offset: Int): Long {
        val hi = readUInt32BE(data, offset)
        val lo = readUInt32BE(data, offset + 4)
        if (hi > Int.MAX_VALUE.toLong()) return -1L
        return (hi shl 32) or lo
    }

    private fun readFileSlice(file: File, offset: Long, length: Int): ByteArray? = runCatching {
        if (length <= 0) return@runCatching ByteArray(0)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(offset)
            val buf = ByteArray(length)
            var total = 0
            while (total < length) {
                val n = raf.read(buf, total, length - total)
                if (n <= 0) break
                total += n
            }
            if (total == length) buf else buf.copyOf(total)
        }
    }.getOrNull()

    private fun fileContainsSequenceAfter(file: File, startOffset: Long, needle: ByteArray): Boolean {
        if (needle.size != 2) return false
        return runCatching {
            file.inputStream().use { input ->
                var skipped = 0L
                while (skipped < startOffset) {
                    val s = input.skip(startOffset - skipped)
                    if (s <= 0L) {
                        if (input.read() < 0) return@use false
                        skipped += 1L
                    } else {
                        skipped += s
                    }
                }
                val buf = ByteArray(8 * 1024)
                var prev = 0.toByte()
                var hasPrev = false
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    if (hasPrev && prev == needle[0] && buf[0] == needle[1]) return@use true
                    for (i in 0 until n - 1) {
                        if (buf[i] == needle[0] && buf[i + 1] == needle[1]) return@use true
                    }
                    prev = buf[n - 1]
                    hasPrev = true
                }
                false
            }
        }.getOrDefault(false)
    }

    private fun matchesAt(data: ByteArray, offset: Int, expected: ByteArray): Boolean {
        if (offset < 0 || offset + expected.size > data.size) return false
        for (i in expected.indices) {
            if (data[offset + i] != expected[i]) return false
        }
        return true
    }

    private fun matchesAsciiAt(data: ByteArray, offset: Int, ascii: String): Boolean {
        if (offset < 0 || offset + ascii.length > data.size) return false
        for (i in ascii.indices) {
            if (data[offset + i] != ascii[i].code.toByte()) return false
        }
        return true
    }

    private fun readUInt32LE(data: ByteArray, offset: Int): Long =
        (data[offset].toLong() and 0xFFL) or
            ((data[offset + 1].toLong() and 0xFFL) shl 8) or
            ((data[offset + 2].toLong() and 0xFFL) shl 16) or
            ((data[offset + 3].toLong() and 0xFFL) shl 24)

    private fun readUInt32BE(data: ByteArray, offset: Int): Long =
        ((data[offset].toLong() and 0xFFL) shl 24) or
            ((data[offset + 1].toLong() and 0xFFL) shl 16) or
            ((data[offset + 2].toLong() and 0xFFL) shl 8) or
            (data[offset + 3].toLong() and 0xFFL)

    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )
    private val JPEG_EOI_BYTES = byteArrayOf(0xFF.toByte(), 0xD9.toByte())
    private val WEBM_EBML_HEADER = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())

    fun clearSubmitError() {
        if (_submitUiState.value is DiagnosticSubmitUiState.Failed) {
            _submitUiState.value = DiagnosticSubmitUiState.Idle
        }
    }

    fun resetSubmitState() {
        if (_submitUiState.value !is DiagnosticSubmitUiState.Sending) {
            _submitUiState.value = DiagnosticSubmitUiState.Idle
        }
    }

    fun canSubmitToDeveloper(rawBaseUrl: String = BuildConfig.DIAGNOSTICS_API_URL): Boolean =
        httpsBaseUrl(rawBaseUrl) != null

    fun defaultPhoneModel(): String = formatPhoneModel(Build.MANUFACTURER, Build.MODEL)

    fun defaultAndroidVersion(): String = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"

    internal fun formatPhoneModel(manufacturer: String?, model: String?): String {
        val mfr = cleanSingleLine(manufacturer.orEmpty(), MAX_PHONE_MODEL_CHARS)
        val mdl = cleanSingleLine(model.orEmpty(), MAX_PHONE_MODEL_CHARS)
        val combined = when {
            mfr.isEmpty() -> mdl
            mdl.isEmpty() -> mfr
            mdl.startsWith(mfr, ignoreCase = true) -> mdl
            else -> "$mfr $mdl"
        }
        return combined.take(MAX_PHONE_MODEL_CHARS)
    }

    fun detectActiveOutput(context: Context): Pair<DiagnosticOutputOption, String> {
        val kind = runCatching {
            val manager = context.getSystemService(AudioManager::class.java) ?: return@runCatching null
            AudioRouting.outputs(manager).firstOrNull { it.isActive }?.kind
        }.getOrNull()
        return when (kind) {
            AudioRouting.Kind.WIRED -> DiagnosticOutputOption.HEADPHONE_JACK to ""
            AudioRouting.Kind.USB -> DiagnosticOutputOption.USB_DAC to ""
            AudioRouting.Kind.BLUETOOTH -> DiagnosticOutputOption.BLUETOOTH to ""
            AudioRouting.Kind.PHONE -> DiagnosticOutputOption.PHONE_SPEAKER to ""
            AudioRouting.Kind.HDMI -> DiagnosticOutputOption.OTHER to "HDMI"
            AudioRouting.Kind.OTHER -> DiagnosticOutputOption.OTHER to ""
            null -> DiagnosticOutputOption.PHONE_SPEAKER to ""
        }
    }

    fun resolvedOutputLabel(option: DiagnosticOutputOption, otherOutput: String): String {
        if (option != DiagnosticOutputOption.OTHER) return option.wireLabel
        val detail = cleanSingleLine(otherOutput, MAX_OTHER_OUTPUT_CHARS)
        return if (detail.isNotEmpty()) "Others: $detail" else option.wireLabel
    }

    fun isReadyToSend(userReport: DiagnosticUserReport): Boolean {
        if (userReport.description.trim().isEmpty()) return false
        if (userReport.outputUsed == DiagnosticOutputOption.OTHER && userReport.otherOutput.trim().isEmpty()) {
            return false
        }
        return true
    }

    fun formatUserReportHeader(userReport: DiagnosticUserReport): String {
        val reporter = redactSensitive(cleanSingleLine(userReport.reporter, MAX_REPORTER_CHARS))
            .ifEmpty { "Anonymous" }
        val phoneModel = redactSensitive(cleanSingleLine(userReport.phoneModel, MAX_PHONE_MODEL_CHARS))
            .ifEmpty { "Not specified" }
        val androidVersion = redactSensitive(cleanSingleLine(userReport.androidVersion, MAX_ANDROID_VERSION_CHARS))
            .ifEmpty { "Not specified" }
        val output = redactSensitive(resolvedOutputLabel(userReport.outputUsed, userReport.otherOutput))
        val description = redactSensitive(cleanMultiLine(userReport.description, MAX_DESCRIPTION_CHARS))
            .ifEmpty { "(none)" }
            .lines()
            .joinToString("\n") { "  $it" }
        return buildString {
            appendLine("=== User Report ===")
            appendLine("Reporter: $reporter")
            appendLine("Category: ${userReport.category.wireLabel}")
            appendLine("Phone Model: $phoneModel")
            appendLine("Android Version: $androidVersion")
            appendLine("Output Used: $output")
            appendLine("Description:")
            appendLine(description)
            append("===================")
        }
    }

    fun diagnosticFileName(nowMs: Long = System.currentTimeMillis()): String =
        "rechord-diagnostics-${fileStampFormat.format(Instant.ofEpochMilli(nowMs))}.txt"

    suspend fun buildFullReport(
        context: Context,
        userReport: DiagnosticUserReport? = null,
    ): String {
        val appContext = context.applicationContext
        // PlaybackTimeline.noteStatus() reads ExoPlayer properties and must run on the Main thread.
        withContext(Dispatchers.Main.immediate) {
            runCatching { PlaybackTimeline.shared.noteStatus() }
        }
        return withContext(Dispatchers.IO) {
            val header = userReport?.let(::formatUserReportHeader)
            runCatching {
                AppDiagnostics.fullReport(appContext, userReportHeader = header)
            }.getOrElse {
                redactSensitive(
                    listOfNotNull(
                        header,
                        runCatching { AppDiagnostics.report(appContext) }.getOrNull(),
                    ).joinToString("\n\n"),
                )
            }
        }
    }

    suspend fun shareDiagnosticLog(
        context: Context,
        chooserTitle: String,
        userReport: DiagnosticUserReport? = null,
        attachments: List<DiagnosticAttachment> = emptyList(),
        prebuiltReport: String? = null,
    ): Result<Unit> {
        val appContext = context.applicationContext
        val activityRef = WeakReference(findActivity(context))
        val stagedUriResult = withContext(Dispatchers.IO) {
            runCatching {
                val reportText = prebuiltReport ?: buildFullReport(appContext, userReport)
                val dir = File(appContext.cacheDir, SHARED_DIAGNOSTICS_SUBDIR).apply { mkdirs() }
                val now = System.currentTimeMillis()
                val existing = dir.listFiles()
                    ?.filter { it.isFile }
                    ?.sortedByDescending { it.lastModified() }
                    .orEmpty()
                existing.forEachIndexed { index, old ->
                    if (index >= MAX_STAGED_SHARE_FILES - 1 || now - old.lastModified() > STAGED_SHARE_TTL_MS) {
                        runCatching { old.delete() }
                    }
                }
                val fileName = diagnosticFileName(now)
                val staged = File(dir, fileName)
                staged.writeText(reportText, Charsets.UTF_8)
                val authority = "${appContext.packageName}.fileprovider"
                val reportUri = FileProvider.getUriForFile(appContext, authority, staged)
                val attachmentUris = attachments.mapNotNull { item ->
                    val file = File(item.stagedPath)
                    if (!file.isFile || file.length() <= 0L) return@mapNotNull null
                    runCatching { FileProvider.getUriForFile(appContext, authority, file) }.getOrNull()
                }
                Triple(fileName, reportUri, attachmentUris)
            }
        }
        val (fileName, reportUri, attachmentUris) = stagedUriResult.getOrElse { return Result.failure(it) }
        return withContext(Dispatchers.Main) {
            runCatching {
                val targetContext: Context = activityRef.get()
                    ?.takeUnless { it.isFinishing || it.isDestroyed }
                    ?: appContext
                val sendIntent = if (attachmentUris.isEmpty()) {
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, reportUri)
                        putExtra(Intent.EXTRA_SUBJECT, fileName)
                        clipData = ClipData.newUri(appContext.contentResolver, fileName, reportUri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                } else {
                    val allUris = ArrayList<Uri>(1 + attachmentUris.size).apply {
                        add(reportUri)
                        addAll(attachmentUris)
                    }
                    Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                        type = "*/*"
                        putParcelableArrayListExtra(Intent.EXTRA_STREAM, allUris)
                        putExtra(Intent.EXTRA_SUBJECT, fileName)
                        val clip = ClipData.newUri(appContext.contentResolver, fileName, reportUri)
                        attachmentUris.forEach { extra -> clip.addItem(ClipData.Item(extra)) }
                        clipData = clip
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
                val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
                    if (targetContext !is Activity) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                targetContext.startActivity(chooser)
            }
        }
    }

    suspend fun submitDiagnosticReport(
        context: Context,
        userReport: DiagnosticUserReport,
        attachments: List<DiagnosticAttachment> = emptyList(),
        prebuiltReport: String? = null,
        baseUrl: String = BuildConfig.DIAGNOSTICS_API_URL,
    ): DiagnosticSubmitResult = submitMutex.withLock {
        val validatedBase = httpsBaseUrl(baseUrl)
            ?: return@withLock DiagnosticSubmitResult.Failure(DiagnosticSubmitResult.FailureKind.UNAVAILABLE)
        if (!isReadyToSend(userReport)) {
            return@withLock DiagnosticSubmitResult.Failure(DiagnosticSubmitResult.FailureKind.INVALID_REQUEST)
        }
        val appContext = context.applicationContext
        withContext(Dispatchers.IO) {
            val reportText = runCatching {
                prebuiltReport ?: buildFullReport(appContext, userReport)
            }.getOrElse {
                return@withContext DiagnosticSubmitResult.Failure(DiagnosticSubmitResult.FailureKind.SERVER_ERROR)
            }
            val validAttachments = attachments.take(MAX_ATTACHMENTS).mapNotNull { item ->
                val file = File(item.stagedPath)
                if (!file.isFile || file.length() <= 0L || item.mimeType !in ALLOWED_ATTACHMENT_MIMES) {
                    null
                } else {
                    item to file
                }
            }
            if (validAttachments.sumOf { (_, file) -> file.length() } > MAX_TOTAL_ATTACHMENT_BYTES) {
                return@withContext DiagnosticSubmitResult.Failure(DiagnosticSubmitResult.FailureKind.TOO_LARGE)
            }
            if (validAttachments.isEmpty()) {
                val payload = runCatching {
                    buildSubmitPayload(
                        userReport = userReport,
                        reportText = reportText,
                        appVersion = BuildConfig.VERSION_NAME,
                        buildType = BuildConfig.BUILD_TYPE,
                        buildNumber = BuildConfig.BUILD_NUMBER,
                        androidSdk = Build.VERSION.SDK_INT,
                    )
                }.getOrElse {
                    return@withContext DiagnosticSubmitResult.Failure(DiagnosticSubmitResult.FailureKind.SERVER_ERROR)
                }
                postJsonPayload(validatedBase, payload)
            } else {
                val metadataBytes = buildMetadataJson(
                    userReport = userReport,
                    appVersion = BuildConfig.VERSION_NAME,
                    buildType = BuildConfig.BUILD_TYPE,
                    buildNumber = BuildConfig.BUILD_NUMBER,
                    androidSdk = Build.VERSION.SDK_INT,
                )
                val reportBytes = capUtf8Bytes(redactSensitive(reportText), MAX_REPORT_UTF8_BYTES)
                    .toByteArray(Charsets.UTF_8)
                postMultipartPayload(
                    baseUrl = validatedBase,
                    metadataBytes = metadataBytes,
                    reportBytes = reportBytes,
                    attachments = validAttachments,
                )
            }
        }
    }

    internal fun buildMetadataJson(
        userReport: DiagnosticUserReport,
        appVersion: String,
        buildType: String,
        buildNumber: String,
        androidSdk: Int,
    ): ByteArray {
        val safePhoneModel = redactSensitive(cleanSingleLine(userReport.phoneModel, MAX_PHONE_MODEL_CHARS))
        val safeAndroidVersion = redactSensitive(cleanSingleLine(userReport.androidVersion, MAX_ANDROID_VERSION_CHARS))
        val safeOutputUsed = redactSensitive(resolvedOutputLabel(userReport.outputUsed, userReport.otherOutput))
        val safeReporter = redactSensitive(cleanSingleLine(userReport.reporter, MAX_REPORTER_CHARS))
        val safeDescription = redactSensitive(cleanMultiLine(userReport.description, MAX_DESCRIPTION_CHARS))

        val payload = buildJsonObject {
            put("phoneModel", safePhoneModel)
            put("androidVersion", safeAndroidVersion)
            put("outputUsed", safeOutputUsed)
            put("category", userReport.category.wireLabel)
            put("categoryKey", userReport.category.wireKey)
            put("reporter", safeReporter)
            put("description", safeDescription)
            put("appVersion", cleanSingleLine(appVersion, 64))
            put("buildType", cleanSingleLine(buildType, 32))
            put("buildNumber", cleanSingleLine(buildNumber, 32))
            put("androidSdk", androidSdk)
        }
        return payload.toString().toByteArray(Charsets.UTF_8)
    }

    internal fun buildSubmitPayload(
        userReport: DiagnosticUserReport,
        reportText: String,
        appVersion: String,
        buildType: String,
        buildNumber: String,
        androidSdk: Int,
    ): ByteArray {
        val safePhoneModel = redactSensitive(cleanSingleLine(userReport.phoneModel, MAX_PHONE_MODEL_CHARS))
        val safeAndroidVersion = redactSensitive(cleanSingleLine(userReport.androidVersion, MAX_ANDROID_VERSION_CHARS))
        val safeOutputUsed = redactSensitive(resolvedOutputLabel(userReport.outputUsed, userReport.otherOutput))
        val safeReporter = redactSensitive(cleanSingleLine(userReport.reporter, MAX_REPORTER_CHARS))
        val safeDescription = redactSensitive(cleanMultiLine(userReport.description, MAX_DESCRIPTION_CHARS))
        val cappedReport = capUtf8Bytes(redactSensitive(reportText), MAX_REPORT_UTF8_BYTES)

        val payload = buildJsonObject {
            put("phoneModel", safePhoneModel)
            put("androidVersion", safeAndroidVersion)
            put("outputUsed", safeOutputUsed)
            put("category", userReport.category.wireLabel)
            put("categoryKey", userReport.category.wireKey)
            put("reporter", safeReporter)
            put("description", safeDescription)
            put("appVersion", cleanSingleLine(appVersion, 64))
            put("buildType", cleanSingleLine(buildType, 32))
            put("buildNumber", cleanSingleLine(buildNumber, 32))
            put("androidSdk", androidSdk)
            put("report", cappedReport)
        }
        return payload.toString().toByteArray(Charsets.UTF_8)
    }

    internal fun computeMultipartLength(
        boundary: String,
        metadataBytes: ByteArray,
        reportBytes: ByteArray,
        attachments: List<Pair<DiagnosticAttachment, File>>,
    ): Long {
        var total = 0L
        val crlf = 2L
        total += multipartHeader("metadata", null, "application/json; charset=utf-8", boundary).size +
            metadataBytes.size + crlf
        total += multipartHeader("report", "rechord-diagnostics.txt", "text/plain; charset=utf-8", boundary).size +
            reportBytes.size + crlf
        attachments.forEachIndexed { index, (meta, file) ->
            val safeFileName = safeMultipartFileName(index, meta.mimeType)
            total += multipartHeader("attachment", safeFileName, meta.mimeType, boundary).size +
                file.length() + crlf
        }
        total += "--$boundary--\r\n".toByteArray(Charsets.UTF_8).size
        return total
    }

    internal fun writeMultipartBody(
        out: OutputStream,
        boundary: String,
        metadataBytes: ByteArray,
        reportBytes: ByteArray,
        attachments: List<Pair<DiagnosticAttachment, File>>,
    ) {
        val crlf = "\r\n".toByteArray(Charsets.UTF_8)
        out.write(multipartHeader("metadata", null, "application/json; charset=utf-8", boundary))
        out.write(metadataBytes)
        out.write(crlf)

        out.write(multipartHeader("report", "rechord-diagnostics.txt", "text/plain; charset=utf-8", boundary))
        out.write(reportBytes)
        out.write(crlf)

        val buf = ByteArray(16 * 1024)
        attachments.forEachIndexed { index, (meta, file) ->
            val safeFileName = safeMultipartFileName(index, meta.mimeType)
            out.write(multipartHeader("attachment", safeFileName, meta.mimeType, boundary))
            file.inputStream().use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
            }
            out.write(crlf)
        }
        out.write("--$boundary--\r\n".toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun multipartHeader(
        name: String,
        fileName: String?,
        contentType: String,
        boundary: String,
    ): ByteArray {
        val disposition = if (fileName != null) {
            "Content-Disposition: form-data; name=\"$name\"; filename=\"$fileName\""
        } else {
            "Content-Disposition: form-data; name=\"$name\""
        }
        return "--$boundary\r\n$disposition\r\nContent-Type: $contentType\r\n\r\n".toByteArray(Charsets.UTF_8)
    }

    private fun safeMultipartFileName(index: Int, mimeType: String): String {
        val ext = when (mimeType) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            else -> "jpg"
        }
        return "attachment-${index + 1}.$ext"
    }

    internal fun parseSubmitResponse(httpStatus: Int, responseBody: String): DiagnosticSubmitResult {
        if (httpStatus in 200..299) {
            val refId = runCatching {
                json.parseToJsonElement(responseBody)
                    .jsonObject["referenceId"]
                    ?.jsonPrimitive
                    ?.contentOrNull
                    ?.trim()
            }.getOrNull()
            return if (!refId.isNullOrEmpty()) {
                DiagnosticSubmitResult.Success(refId)
            } else {
                DiagnosticSubmitResult.Failure(DiagnosticSubmitResult.FailureKind.SERVER_ERROR, httpStatus)
            }
        }
        val kind = when (httpStatus) {
            400, 422 -> DiagnosticSubmitResult.FailureKind.INVALID_REQUEST
            413 -> DiagnosticSubmitResult.FailureKind.TOO_LARGE
            429 -> DiagnosticSubmitResult.FailureKind.RATE_LIMITED
            503 -> DiagnosticSubmitResult.FailureKind.UNAVAILABLE
            else -> DiagnosticSubmitResult.FailureKind.SERVER_ERROR
        }
        return DiagnosticSubmitResult.Failure(kind, httpStatus)
    }

    internal fun capUtf8Bytes(text: String, maxBytes: Int): String {
        if (maxBytes <= 0) return ""
        val rawBytes = text.toByteArray(Charsets.UTF_8)
        if (rawBytes.size <= maxBytes) return text
        val suffix = "\n...(truncated)"
        val suffixBytes = suffix.toByteArray(Charsets.UTF_8).size
        val targetBytes = (maxBytes - suffixBytes).coerceAtLeast(0)
        if (targetBytes == 0) return ""
        val out = StringBuilder(minOf(text.length, targetBytes))
        var usedBytes = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val charCount = Character.charCount(cp)
            val utf8Len = when {
                cp <= 0x7F -> 1
                cp <= 0x7FF -> 2
                cp <= 0xFFFF -> 3
                else -> 4
            }
            if (usedBytes + utf8Len > targetBytes) break
            out.appendCodePoint(cp)
            usedBytes += utf8Len
            i += charCount
        }
        return out.append(suffix).toString()
    }

    private fun postJsonPayload(baseUrl: URL, payload: ByteArray): DiagnosticSubmitResult {
        return try {
            val endpoint = URL(baseUrl.toString().trimEnd('/') + "/api/diagnostics/submit")
            val connection = endpoint.openConnection() as HttpsURLConnection
            try {
                connection.requestMethod = "POST"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("User-Agent", "ReChord/${BuildConfig.VERSION_NAME}")
                connection.setFixedLengthStreamingMode(payload.size)
                connection.outputStream.use { it.write(payload) }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.use { readBoundedUtf8(it, MAX_RESPONSE_BYTES) }.orEmpty()
                parseSubmitResponse(status, body)
            } finally {
                connection.disconnect()
            }
        } catch (_: IOException) {
            DiagnosticSubmitResult.Failure(DiagnosticSubmitResult.FailureKind.OFFLINE)
        } catch (_: Throwable) {
            DiagnosticSubmitResult.Failure(DiagnosticSubmitResult.FailureKind.SERVER_ERROR)
        }
    }

    private fun postMultipartPayload(
        baseUrl: URL,
        metadataBytes: ByteArray,
        reportBytes: ByteArray,
        attachments: List<Pair<DiagnosticAttachment, File>>,
    ): DiagnosticSubmitResult {
        return try {
            val boundary = "ReChordDiag-${UUID.randomUUID().toString().replace("-", "")}"
            val contentLength = computeMultipartLength(boundary, metadataBytes, reportBytes, attachments)
            val endpoint = URL(baseUrl.toString().trimEnd('/') + "/api/diagnostics/submit")
            val connection = endpoint.openConnection() as HttpsURLConnection
            try {
                connection.requestMethod = "POST"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = MEDIA_CONNECT_TIMEOUT_MS
                connection.readTimeout = MEDIA_READ_TIMEOUT_MS
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("User-Agent", "ReChord/${BuildConfig.VERSION_NAME}")
                connection.setFixedLengthStreamingMode(contentLength)
                connection.outputStream.use { out ->
                    writeMultipartBody(out, boundary, metadataBytes, reportBytes, attachments)
                }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.use { readBoundedUtf8(it, MAX_RESPONSE_BYTES) }.orEmpty()
                parseSubmitResponse(status, body)
            } finally {
                connection.disconnect()
            }
        } catch (_: IOException) {
            DiagnosticSubmitResult.Failure(DiagnosticSubmitResult.FailureKind.OFFLINE)
        } catch (_: Throwable) {
            DiagnosticSubmitResult.Failure(DiagnosticSubmitResult.FailureKind.SERVER_ERROR)
        }
    }

    private fun readBoundedUtf8(stream: InputStream, maxBytes: Int): String {
        val buffer = ByteArray(1024)
        val out = ByteArrayOutputStream()
        var total = 0
        while (total < maxBytes) {
            val n = stream.read(buffer, 0, minOf(buffer.size, maxBytes - total))
            if (n <= 0) break
            out.write(buffer, 0, n)
            total += n
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun httpsBaseUrl(raw: String): URL? = runCatching {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return@runCatching null
        val uri = URI(trimmed)
        require(
            uri.scheme.equals("https", ignoreCase = true) &&
                !uri.host.isNullOrBlank() &&
                uri.userInfo == null &&
                uri.query == null &&
                uri.fragment == null,
        )
        uri.toURL()
    }.getOrNull()

    private fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return current as? Activity
    }

    private fun cleanSingleLine(value: String, maxChars: Int): String =
        value
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .filter { it >= ' ' }
            .trim()
            .take(maxChars)

    private fun cleanMultiLine(value: String, maxChars: Int): String =
        value
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .filter { it == '\n' || it >= ' ' }
            .trim()
            .take(maxChars)
}
