package com.music.bitchord.playback.audio.bitperfect.route

import com.music.bitchord.playback.audio.bitperfect.BitPerfectDriver
import com.music.bitchord.playback.audio.bitperfect.FailureKind

/**
 * Failures learned while the process runs, per candidate. Nothing is written to
 * disk, so no learned failure outlives a restart.
 *
 * A rejected format and a stalled output stay blocked until the device or a
 * routing setting changes; anything else is retried after [TRANSIENT_MS].
 */
internal class RouteMemory(private val clock: () -> Long) {
    data class UsbAttachment(
        val deviceId: Int,
        val deviceName: String,
        val permitted: Boolean,
        val fixedApproved: Boolean,
    )

    data class UsbSettings(val attachment: UsbAttachment?, val softwareVolume: Boolean)

    private data class Entry(val reason: SkipReason, val expiresAtMs: Long)

    private val entries = LinkedHashMap<RouteCandidate, Entry>()
    private var usbSettings: UsbSettings? = null

    /** Moves whenever an open Direct USB session may no longer match its settings. */
    @Volatile var usbRevision = 0L
        private set

    @Synchronized
    fun blocked(candidate: RouteCandidate): SkipReason? {
        val entry = entries[candidate] ?: return null
        if (clock() < entry.expiresAtMs) return entry.reason
        entries.remove(candidate)
        return null
    }

    @Synchronized
    fun record(candidate: RouteCandidate, kind: FailureKind) {
        val reason = reasonFor(kind)
        val expiresAt = if (reason == SkipReason.FAILED) clock() + TRANSIENT_MS else Long.MAX_VALUE
        entries.remove(candidate)
        entries[candidate] = Entry(reason, expiresAt)
        if (entries.size > MAX_ENTRIES) entries.remove(entries.keys.first())
    }

    @Synchronized
    fun invalidate(predicate: (RouteCandidate) -> Boolean) {
        entries.keys.removeAll(predicate)
    }

    @Synchronized
    fun clear() = entries.clear()

    @Synchronized
    fun updateUsb(settings: UsbSettings) {
        if (usbSettings == settings) return
        usbSettings = settings
        invalidateUsb()
    }

    @Synchronized
    fun invalidateUsb() {
        usbRevision++
        invalidate { it.driver == BitPerfectDriver.USB_DIRECT }
    }

    companion object {
        const val TRANSIENT_MS = 30_000L
        private const val MAX_ENTRIES = 128

        fun reasonFor(kind: FailureKind): SkipReason = when (kind) {
            FailureKind.FORMAT_REJECTED -> SkipReason.UNSUPPORTED
            FailureKind.TIMEOUT -> SkipReason.STALLED
            FailureKind.ROUTE_CHANGED, FailureKind.IO, FailureKind.PROTOCOL -> SkipReason.FAILED
        }
    }
}
