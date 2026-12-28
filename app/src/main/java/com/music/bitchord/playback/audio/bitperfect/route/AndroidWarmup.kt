package com.music.bitchord.playback.audio.bitperfect.route

import com.music.bitchord.data.settings.BitPerfectMode
import com.music.bitchord.playback.audio.bitperfect.BitPerfectDriver
import com.music.bitchord.playback.audio.bitperfect.BitPerfectOutput

/**
 * A USB DAC is listed by Android a moment before its outputs are all offered: right after Direct
 * USB lets go of it, or after a plug (Android's own USB audio waits up to 2.5 s for a newly
 * attached device). In that moment the mixer profiles and the Direct PCM probe can answer "none"
 * for an output that is about to work, so a plan with nothing in it is not yet an answer.
 * [waits] says to hold the stream and plan again; the window is short and ends by itself, after
 * which the plan stands and normal output takes the track exactly as before.
 */
internal object AndroidWarmup {
    const val WINDOW_MS = 2_500L

    /** The pause between two plans while waiting, so the probes are not asked on every tick. */
    const val POLL_MS = 100L

    /**
     * [sinceChangeMs] is the time since the DAC was released by Direct USB or attached, null when
     * neither happened. Only a plan with no output at all waits: any candidate is played at once.
     * When [knownUnsupported] is true, Android already listed this plugged DAC with zero
     * bit-perfect mixer and Direct PCM profiles, so repeating the 2.5 s wait adds only silence.
     */
    fun waits(
        mode: BitPerfectMode,
        usbAttached: Boolean,
        planHasOutput: Boolean,
        sinceChangeMs: Long?,
        knownUnsupported: Boolean = false,
    ): Boolean =
        !knownUnsupported &&
            (mode == BitPerfectMode.USB_DIRECT || mode == BitPerfectMode.USB_ANDROID) &&
            usbAttached && !planHasOutput && sinceChangeMs != null && sinceChangeMs in 0 until WINDOW_MS

    /** The more recent of the two moments. */
    fun sinceChange(sinceReleaseMs: Long?, sinceAttachMs: Long?): Long? =
        listOfNotNull(sinceReleaseMs, sinceAttachMs).minOrNull()

    /**
     * The pauses before Direct PCM is asked for again when Android answered with its mixer: 1.5 s
     * in all, as each one is silence the listener hears. Null when they are used up.
     */
    fun mixerRetryDelayMs(attempt: Int): Long? = MIXER_RETRY_MS.getOrNull(attempt)

    private val MIXER_RETRY_MS = longArrayOf(100L, 200L, 400L, 800L)

    /** The same limit on the clock: each question can itself take half a second to be answered. */
    val MIXER_RETRY_BUDGET_MS = MIXER_RETRY_MS.sum()
}

/**
 * Rates for which Android kept answering with its mixer however long it was given. A USB DAC
 * keeps them until it leaves. An internal DAC never leaves, so there [expiresAfterMs] ends them.
 */
internal class MixerOnlyRates(
    private val expiresAfterMs: Long? = null,
    private val clock: () -> Long = { 0L },
) {
    private val markedAtMs = HashMap<Int, Long>()

    @Synchronized
    fun mark(rate: Int) {
        markedAtMs[rate] = clock()
    }

    @Synchronized
    operator fun contains(rate: Int): Boolean {
        val markedAt = markedAtMs[rate] ?: return false
        if (expiresAfterMs == null || clock() - markedAt < expiresAfterMs) return true
        markedAtMs.remove(rate)
        return false
    }

    /** Forgets [rate], or every rate once something that decides the answer has changed. */
    @Synchronized
    fun clear(rate: Int? = null) {
        if (rate == null) markedAtMs.clear() else markedAtMs.remove(rate)
    }
}

/**
 * Asks again for an exact Direct PCM output that Android answered with its mixer, which it does
 * while the DAC is still held by whatever played last. One per sink and kind of DAC; what waiting
 * did not change is remembered in [mixerOnly].
 */
internal class MixerAnswerRetry(
    private val mixerOnly: MixerOnlyRates,
    private val clock: () -> Long = { 0L },
) {
    private var firstAnswerAtMs = 0L

    /** The rate the repeats were spent on: a stream waits for one rate, not for its whole ladder. */
    private var waitedRate: Int? = null

    /** Repeats asked for since the last answer. */
    @Volatile
    var attempts = 0
        private set

    /** The last [next] used up the repeats without an exact answer. */
    @Volatile
    var exhausted = false
        private set

    /**
     * How long to wait before asking again for [rate], or null to take the answer as it is.
     * [sinceChangeMs] is the time since anything let go of the DAC or it was attached: without
     * such a moment nearby there is nothing to wait for. [rateListed] is false when Android lists
     * the DAC's rates and this is not one of them, so its mixer has to resample. [hasAlternative]
     * is true when another output is known to play instead: then one question is enough.
     */
    fun next(rate: Int, sinceChangeMs: Long?, rateListed: Boolean, hasAlternative: Boolean = false): Long? {
        exhausted = false
        if (!rateListed || hasAlternative || rate in mixerOnly) return null
        if (attempts > 0 && rate != waitedRate) return null
        if (attempts == 0 && (sinceChangeMs == null || sinceChangeMs !in 0..AndroidWarmup.WINDOW_MS)) return null
        if (attempts == 0) firstAnswerAtMs = clock()
        val delay = AndroidWarmup.mixerRetryDelayMs(attempts)
            ?.takeIf { clock() - firstAnswerAtMs < AndroidWarmup.MIXER_RETRY_BUDGET_MS }
        if (delay == null) {
            exhausted = true
            mixerOnly.mark(rate)
            return null
        }
        waitedRate = rate
        attempts++
        return delay
    }

    /** Direct PCM opened exactly at [rate]. True when it took a repeat to get there. */
    fun opened(rate: Int): Boolean {
        // Another depth can open where this one only ever got the mixer: that is no reason to wait again.
        if (rate == waitedRate && rate in mixerOnly) return false
        mixerOnly.clear(rate)
        return attempts > 0 && rate == waitedRate
    }

    fun reset() {
        attempts = 0
        exhausted = false
        waitedRate = null
    }

    companion object {
        /**
         * Whether a failed open is Android's mixer standing in for an exact output it does offer,
         * on an internal DAC ([wired]) or on a USB DAC that is still attached.
         */
        fun mayRepeat(
            driver: BitPerfectDriver,
            wired: Boolean,
            code: String?,
            awaitsHandback: Boolean,
            usbAttached: Boolean,
        ): Boolean = !awaitsHandback && driver == BitPerfectDriver.DIRECT_PCM &&
            code == BitPerfectOutput.DIRECT_ROUTED_TO_MIXER && (wired || usbAttached)
    }
}

/**
 * When a USB DAC was last seen newly attached. The first look only records what is already there,
 * so a DAC present at start-up opens no window; a later change of device does.
 */
internal class UsbArrival {
    private var synced = false
    private var last: Int? = null
    private var unsupportedDeviceId: Int? = null

    /** What waiting for an exact output did not change on this attachment. */
    val mixerOnly = MixerOnlyRates()

    @Volatile
    var seenAtMs: Long? = null
        private set

    @Synchronized
    fun look(deviceId: Int?, nowMs: Long) {
        if (synced && deviceId != last) {
            seenAtMs = if (deviceId != null) nowMs else null
            unsupportedDeviceId = null
            mixerOnly.clear()
        }
        last = deviceId
        synced = true
    }

    /** The DAC is gone for good: no window is left to wait in. */
    @Synchronized
    fun clear() {
        seenAtMs = null
    }

    /** Physical USB detach: forgets both the active window and [deviceId] so a re-attach opens a fresh window. */
    @Synchronized
    fun onDetached(deviceId: Int) {
        seenAtMs = null
        if (last == deviceId) last = null
        if (unsupportedDeviceId == deviceId) unsupportedDeviceId = null
        mixerOnly.clear()
    }

    /** Records that Android listed [deviceId] with zero bit-perfect mixer and Direct PCM support. */
    @Synchronized
    fun markAndroidUnsupported(deviceId: Int) {
        unsupportedDeviceId = deviceId
    }

    /** Clears the unsupported marker when Android offers an exclusive output for the DAC. */
    @Synchronized
    fun clearAndroidUnsupported(deviceId: Int? = null) {
        if (deviceId == null || unsupportedDeviceId == deviceId) unsupportedDeviceId = null
    }

    /** Whether [deviceId] already proved to have no Android exclusive outputs during this attachment. */
    @Synchronized
    fun isAndroidUnsupported(deviceId: Int?): Boolean =
        deviceId != null && unsupportedDeviceId == deviceId
}
