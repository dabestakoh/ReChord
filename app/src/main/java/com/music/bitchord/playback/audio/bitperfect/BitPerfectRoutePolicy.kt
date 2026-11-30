package com.music.bitchord.playback.audio.bitperfect

import com.music.bitchord.data.settings.BitPerfectMode

/** Immutable inputs to route selection, captured before probing or claiming a device. */
internal class BitPerfectRoutePolicy {
    data class UsbAttachment(
        val deviceId: Int,
        val deviceName: String,
        val permitted: Boolean,
        val fixedApproved: Boolean,
    )

    data class Snapshot(
        val mode: BitPerfectMode,
        val convert: Boolean,
        val usb: UsbSettings,
    )

    data class UsbSettings(val attachment: UsbAttachment?, val softwareVolume: Boolean)

    data class Candidate(
        val attachment: String,
        val transport: BitPerfectDriver,
        val sampleRate: Int,
        val channels: Int,
        val bits: Int,
        val convert: Boolean,
    )

    private val rejectedFormats = LinkedHashSet<Candidate>()
    private var usbSettings: UsbSettings? = null
    @Volatile var usbRevision = 0L
        private set

    fun isEligible(candidate: Candidate): Boolean = candidate !in rejectedFormats

    fun recordFailure(candidate: Candidate, kind: FailureKind) {
        if (kind != FailureKind.FORMAT_REJECTED) return
        rejectedFormats.remove(candidate)
        rejectedFormats.add(candidate)
        if (rejectedFormats.size > MAX_REJECTIONS) rejectedFormats.remove(rejectedFormats.first())
    }

    fun updateUsb(settings: UsbSettings) {
        if (usbSettings == settings) return
        usbSettings = settings
        invalidateUsb()
    }

    fun invalidateUsb() {
        usbRevision++
        rejectedFormats.removeAll { it.transport == BitPerfectDriver.USB_DIRECT }
    }

    companion object {
        private const val MAX_REJECTIONS = 128

        fun volumeMode(
            hardwareAvailable: Boolean,
            softwareEnabled: Boolean,
            fixedApproved: Boolean,
        ): UsbVolumeMode? = when {
            hardwareAvailable -> UsbVolumeMode.HARDWARE
            softwareEnabled -> UsbVolumeMode.SOFTWARE
            fixedApproved -> UsbVolumeMode.FIXED
            else -> null
        }
    }
}
