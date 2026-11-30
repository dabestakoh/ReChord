package com.music.bitchord.playback.audio.bitperfect.route

import com.music.bitchord.playback.audio.bitperfect.BitPerfectDriver
import com.music.bitchord.playback.audio.bitperfect.FailureKind

/**
 * Failures learned while the process runs, per candidate. Those that will not
 * expire are also handed to [onLasting], which may save them per DAC.
 *
 * A rejected format stays blocked until the device or a routing setting
 * changes. A stalled output gets one more chance after [STALL_RETRY_MS] and
 * then stays blocked the same way, so a broken one does not keep interrupting.
 * Anything else is retried after [TRANSIENT_MS].
 */
internal class RouteMemory(
    private val onLasting: (RouteCandidate, SkipReason) -> Unit = { _, _ -> },
    private val clock: () -> Long,
) {
    data class UsbAttachment(
        val deviceId: Int,
        val deviceName: String,
        val permitted: Boolean,
        val fixedApproved: Boolean,
    )

    data class UsbSettings(val attachment: UsbAttachment?, val softwareVolume: Boolean)

    private data class Entry(val reason: SkipReason, val expiresAtMs: Long)

    private val entries = LinkedHashMap<RouteCandidate, Entry>()
    private val stalled = HashSet<RouteCandidate>()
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
        val expiresAt = when (reason) {
            SkipReason.FAILED -> clock() + TRANSIENT_MS
            SkipReason.STALLED -> if (stalled.add(candidate)) clock() + STALL_RETRY_MS else Long.MAX_VALUE
            else -> Long.MAX_VALUE
        }
        entries.remove(candidate)
        entries[candidate] = Entry(reason, expiresAt)
        if (entries.size > MAX_ENTRIES) entries.remove(entries.keys.first())
        if (expiresAt == Long.MAX_VALUE) onLasting(candidate, reason)
    }

    @Synchronized
    fun invalidate(predicate: (RouteCandidate) -> Boolean) {
        entries.keys.removeAll(predicate)
        stalled.removeAll(predicate)
    }

    @Synchronized
    fun clear() {
        entries.clear()
        stalled.clear()
    }

    /** True when the settings differ from the last ones seen. */
    @Synchronized
    fun updateUsb(settings: UsbSettings): Boolean {
        if (usbSettings == settings) return false
        usbSettings = settings
        invalidateUsb()
        return true
    }

    @Synchronized
    fun invalidateUsb() {
        usbRevision++
        invalidate { it.driver == BitPerfectDriver.USB_DIRECT }
    }

    companion object {
        const val TRANSIENT_MS = 30_000L
        const val STALL_RETRY_MS = 5 * 60_000L
        private const val MAX_ENTRIES = 128

        fun reasonFor(kind: FailureKind): SkipReason = when (kind) {
            FailureKind.FORMAT_REJECTED -> SkipReason.UNSUPPORTED
            FailureKind.TIMEOUT -> SkipReason.STALLED
            FailureKind.ROUTE_CHANGED, FailureKind.IO, FailureKind.PROTOCOL -> SkipReason.FAILED
        }
    }
}
