package com.music.bitchord.playback.audio.bitperfect

import com.music.bitchord.data.AppDiagnostics
import com.music.bitchord.playback.audio.bitperfect.route.RouteSkip

/**
 * What the exported log says about the exclusive outputs. Everything here is written only when
 * something goes wrong, or built at export from in-memory counters; a clean playback adds nothing.
 * Text is fixed codes and numbers: no device names, serials, paths or exception messages.
 */
internal object OutputDiagnostics {
    private const val MAX_ATTEMPTS = 480
    private val allowed = Regex("[^A-Za-z0-9_@:;/=. |-]")
    private val opens = HashMap<String, Int>()
    private val failures = HashMap<String, Int>()
    private val passedOver = HashSet<String>()
    private var lastOpen: String? = null
    private var lastPassedOver: String? = null

    init {
        AppDiagnostics.setSnapshot(::snapshot)
    }

    /** Keeps only characters a fixed code can hold, and bounds the length. */
    fun sanitize(text: String, max: Int = MAX_ATTEMPTS): String = allowed.replace(text, "").take(max)

    /** Native errors read `<reason>` or `<reason> | <attempts>`. */
    fun splitNative(message: String?): Pair<String, String?> {
        val text = message.orEmpty()
        val at = text.indexOf(" | ")
        return if (at < 0) text to null else text.substring(0, at) to sanitize(text.substring(at + 3))
    }

    fun openFailureLine(
        driver: BitPerfectDriver,
        rate: Int,
        bits: Int,
        convert: Boolean,
        error: BitPerfectTransportException,
    ): String {
        val attempts = splitNative(error.cause?.message).second
        return "open failed: ${driver.name} ${rate}Hz/${bits}bit convert=${if (convert) "yes" else "no"}, " +
            "code=${sanitize(error.message.orEmpty(), 64)}, kind=${error.kind.name}, " +
            "awaitsHandback=${if (error.awaitsHandback) "yes" else "no"}" +
            (attempts?.let { ", attempts=$it" } ?: "")
    }

    fun passedOverLine(driver: BitPerfectDriver, skip: RouteSkip, rate: Int, bits: Int): String =
        "not using ${skip.driver.name}: ${skip.reason.name}" + (skip.bits?.let { " at ${it}bit" } ?: "") +
            ", ${driver.name} opened instead at ${rate}Hz/${bits}bit"

    @Synchronized
    fun recordOpenFailure(line: String, error: BitPerfectTransportException, driver: BitPerfectDriver) {
        failures.merge("${driver.name}:${sanitize(error.message.orEmpty(), 64)}", 1, Int::plus)
        AppDiagnostics.recordUsb(line)
    }

    /**
     * Once per (driver, reason, rate, bits) for the process: never per track. [detail] is built only
     * for the line that is actually written.
     */
    fun recordPassedOver(driver: BitPerfectDriver, skip: RouteSkip, rate: Int, bits: Int, detail: () -> String = { "" }) {
        val line = passedOverLine(driver, skip, rate, bits)
        synchronized(this) {
            lastPassedOver = line
            if (!passedOver.add(line)) return
        }
        val extra = runCatching(detail).getOrDefault("")
        AppDiagnostics.recordUsb(if (extra.isEmpty()) line else "$line | $extra")
    }

    /**
     * What Android offered for a USB output, as numbers only: the bit-perfect mixer's `rate/bits`
     * profiles, the output's encodings in bits, its audio profiles (`bits@rates`), the Direct PCM
     * depths accepted at the track's rate and the depth opened.
     */
    fun androidUsbDetail(
        usbIds: String?,
        mixerStatus: String,
        mixer: List<String>?,
        encodings: List<String>,
        profiles: List<String>,
        directDepths: Collection<Int>,
        opened: Int?,
        rateListed: String,
        volume: String,
        guardEngaged: Boolean,
    ): String = ("android usb" + (usbIds?.let { " usb=$it" } ?: "") +
        ", mixer=$mixerStatus" + (mixer?.takeIf { it.isNotEmpty() }?.take(8)?.joinToString(",", "[", "]") ?: "") +
        ", encodings=" + encodings.joinToString(",", "[", "]") +
        ", profiles=" + profiles.take(8).joinToString(";", "[", "]") +
        ", directDepths=" + directDepths.sorted().joinToString(",", "[", "]") +
        ", opened=" + (opened?.toString() ?: "none") +
        ", rateListed=$rateListed, volume=$volume" +
        ", mediaGuard=" + (if (guardEngaged) "engaged" else "off")).take(900)

    /** An Android encoding as bits or a name; unknown codes keep their number. */
    fun encodingName(encoding: Int): String = when (encoding) {
        android.media.AudioFormat.ENCODING_PCM_8BIT -> "8"
        android.media.AudioFormat.ENCODING_PCM_16BIT -> "16"
        android.media.AudioFormat.ENCODING_PCM_FLOAT -> "float"
        21 -> "24"
        22 -> "32"
        else -> "x$encoding"
    }

    /** Whether to write an AudioTrack underrun line: the first one, then each growth of [step] or more. */
    fun shouldReportUnderruns(count: Int, reported: Int, step: Int = 5): Boolean =
        count >= 1 && (reported == 0 || count - reported >= step)

    fun audioTrackUnderrunLine(driver: String, rate: Int, bits: Int, count: Int, sinceOpenMs: Long): String =
        "AudioTrack underruns: $count on $driver ${rate}Hz/${bits}bit, ${sinceOpenMs} ms after open"

    fun slowStartLine(driver: String, totalMs: Long, openToPlayMs: Long, playToAudioMs: Long, leadInMs: Long): String =
        "slow start: $driver took $totalMs ms from open to first audio " +
            "(open to play $openToPlayMs ms, play to audio $playToAudioMs ms, lead-in silence $leadInMs ms)"

    @Synchronized
    fun noteOpened(driver: BitPerfectDriver, summary: String) {
        opens.merge(driver.name, 1, Int::plus)
        lastOpen = summary
    }

    /** One-line state of the last open, built from what the sink knows. */
    fun openSummary(
        driver: BitPerfectDriver,
        usbIds: String?,
        sourceRate: Int,
        sourceBits: Int,
        outRate: Int,
        container: Int,
        validBits: Int,
        converted: Boolean,
        volume: UsbVolumeMode?,
    ): String = "${driver.name}" + (usbIds?.let { " usb=$it" } ?: "") +
        ", source ${sourceRate}Hz/${sourceBits}bit -> ${outRate}Hz ${validBits}/${container} bits, " +
        "converted=${if (converted) "yes" else "no"}" + (volume?.let { ", volume=${it.name}" } ?: "")

    @Synchronized
    internal fun snapshot(): String {
        if (opens.isEmpty() && failures.isEmpty()) return ""
        return buildString {
            append("opens: ").append(opens.entries.sortedBy { it.key }.joinToString(", ") { "${it.key} ${it.value}" })
            if (failures.isNotEmpty()) {
                append("\nopen failures: ").append(
                    failures.entries.sortedBy { it.key }.joinToString(", ") { "${it.key} x${it.value}" },
                )
            }
            lastOpen?.let { append("\nlast open: ").append(it) }
            lastPassedOver?.let { append("\nlast passed over: ").append(it) }
        }
    }

    @Synchronized
    internal fun resetForTest() {
        opens.clear()
        failures.clear()
        passedOver.clear()
        lastOpen = null
        lastPassedOver = null
    }
}
