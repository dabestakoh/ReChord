package com.music.bitchord.playback.audio.bitperfect.route

import com.music.bitchord.data.settings.BitPerfectMode
import com.music.bitchord.playback.audio.AudioPathPlanner
import com.music.bitchord.playback.audio.bitperfect.BitPerfectDriver
import com.music.bitchord.playback.audio.bitperfect.UsbVolumeMode

/**
 * One output worth trying. [sampleRate] and [bits] are the wire format for
 * Direct PCM; the other drivers negotiate their own from the stream's.
 */
internal data class RouteCandidate(
    val driver: BitPerfectDriver,
    val attachment: String,
    val sampleRate: Int,
    val channels: Int,
    val bits: Int,
    val convert: Boolean,
)

internal enum class SkipReason { PERMISSION_NEEDED, VOLUME_APPROVAL_NEEDED, UNSUPPORTED, STALLED, FAILED }

/** Why a preferred output is not the one playing. [bits] is set when only that depth was skipped. */
internal data class RouteSkip(val driver: BitPerfectDriver, val reason: SkipReason, val bits: Int? = null)

internal sealed interface RouteStep {
    data class Try(val candidate: RouteCandidate) : RouteStep
    data class Skip(val skip: RouteSkip) : RouteStep
}

/** Steps in priority order. Normal output is the implicit last resort after all of them. */
internal data class RoutePlan(val mode: BitPerfectMode, val steps: List<RouteStep>) {
    val candidates: List<RouteCandidate> = steps.mapNotNull { (it as? RouteStep.Try)?.candidate }
    val skipped: List<RouteSkip> = steps.mapNotNull { (it as? RouteStep.Skip)?.skip }
}

/**
 * The single place that decides which outputs a stream may use, and in what
 * order. See `docs/BITPERFECT-ROUTING.md` for the matrix it implements.
 */
internal object OutputRoutePlanner {

    fun plan(
        inputs: RoutingInputs,
        blocked: (RouteCandidate) -> SkipReason? = { null },
    ): RoutePlan {
        val (settings, device, format) = inputs
        val mode = AudioPathPlanner.resolveEffectiveBitPerfectMode(
            configuredMode = settings.mode,
            wiredHiResDriver = settings.wiredDriver,
            selectedOutputKind = device.selectedOutputKind,
            preferUsbDac = settings.preferUsbDac,
            hasUsbDirectDevice = device.usbDirect != null,
            hasAndroidUsbDevice = device.androidUsb != null && device.sdkInt >= ANDROID_MIXER_SDK,
            hasWiredHiResDevice = device.wired != null,
            hasBluetoothOutput = device.hasBluetooth,
            sdkInt = device.sdkInt,
        )
        val steps = Steps(blocked)
        if (format.channels in 1..2 && format.sampleRate > 0 && format.sourceBits > 0) {
            when (mode) {
                BitPerfectMode.OFF -> Unit
                BitPerfectMode.USB_DIRECT -> {
                    device.usbDirect?.let { steps.usbDirect(it, format, settings.convert) }
                    // A fallback from the user's chosen driver never resamples.
                    device.androidUsb?.let { steps.androidUsb(it, device.sdkInt, format, mixerConvert = false) }
                }
                BitPerfectMode.USB_ANDROID -> device.androidUsb?.let {
                    steps.androidUsb(it, device.sdkInt, format, mixerConvert = settings.convert)
                }
                BitPerfectMode.DAP_EXCLUSIVE -> device.wired?.let {
                    steps.wired(it, device.sdkInt, format, settings.convert)
                }
            }
        }
        return RoutePlan(mode, steps.list)
    }

    /**
     * Whether [plan] shows that nothing exclusive is left for this device. Only
     * a stereo stream says anything about that; any other keeps [previous].
     */
    fun exhausted(plan: RoutePlan, channels: Int, previous: Boolean): Boolean =
        if (channels != 2) previous else plan.mode != BitPerfectMode.OFF && plan.candidates.isEmpty()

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

    /**
     * Every supported depth that holds the source, narrowest first, then (only
     * with [convert]) the narrower ones, widest first. [preferred] reorders.
     */
    fun directDepthLadder(
        sourceBits: Int,
        supported: Set<Int>,
        convert: Boolean,
        preferred: List<Int>? = null,
    ): List<Int> {
        val lossless = supported.filter { it >= sourceBits }.sorted()
        val narrower = if (convert) supported.filter { it < sourceBits }.sortedDescending() else emptyList()
        val ladder = lossless + narrower
        if (preferred == null) return ladder
        return ladder.sortedBy { bits -> preferred.indexOf(bits).takeIf { it >= 0 } ?: preferred.size }
    }

    private class Steps(private val blocked: (RouteCandidate) -> SkipReason?) {
        val list = mutableListOf<RouteStep>()

        fun skip(driver: BitPerfectDriver, reason: SkipReason, bits: Int? = null) {
            list += RouteStep.Skip(RouteSkip(driver, reason, bits))
        }

        fun offer(candidate: RouteCandidate) {
            val reason = blocked(candidate)
            if (reason == null) {
                list += RouteStep.Try(candidate)
            } else {
                skip(candidate.driver, reason, candidate.bits.takeIf { candidate.driver == BitPerfectDriver.DIRECT_PCM })
            }
        }

        fun usbDirect(usb: UsbDirectSnapshot, format: StreamFormat, convert: Boolean) {
            val driver = BitPerfectDriver.USB_DIRECT
            when {
                !usb.permitted -> skip(driver, SkipReason.PERMISSION_NEEDED)
                !usb.formatSupported -> skip(driver, SkipReason.UNSUPPORTED)
                usb.volumeMode == null -> skip(driver, SkipReason.VOLUME_APPROVAL_NEEDED)
                else -> offer(candidate(driver, usb.attachment, format, convert))
            }
        }

        fun androidUsb(usb: AndroidUsbSnapshot, sdkInt: Int, format: StreamFormat, mixerConvert: Boolean) {
            if (sdkInt >= ANDROID_MIXER_SDK) {
                val driver = BitPerfectDriver.ANDROID_MIXER
                if (if (mixerConvert) usb.mixerConverted else usb.mixerExact) {
                    offer(candidate(driver, usb.attachment, format, mixerConvert))
                } else {
                    skip(driver, SkipReason.UNSUPPORTED)
                }
            }
            if (sdkInt >= DIRECT_PCM_SDK) {
                directPcm(usb.attachment, usb.directDepths, usb.profile, format, convert = false)
            }
        }

        fun wired(wired: WiredSnapshot, sdkInt: Int, format: StreamFormat, convert: Boolean) {
            if (sdkInt >= AAUDIO_SDK) {
                val driver = BitPerfectDriver.AAUDIO_EXCLUSIVE
                if (wired.aaudioExclusive == false) {
                    skip(driver, SkipReason.UNSUPPORTED)
                } else {
                    offer(candidate(driver, wired.attachment, format, convert))
                }
            }
            if (sdkInt >= DIRECT_PCM_SDK) {
                directPcm(wired.attachment, wired.directDepths, wired.profile, format, convert)
            }
        }

        private fun directPcm(
            attachment: String,
            depthsByRate: Map<Int, Set<Int>>,
            profile: DeviceProfile,
            format: StreamFormat,
            convert: Boolean,
        ) {
            val driver = BitPerfectDriver.DIRECT_PCM
            val rates = if (convert) depthsByRate.keys.toList() else listOf(format.sampleRate)
            var any = false
            for (rate in rates) {
                val ladder = directDepthLadder(
                    format.sourceBits, depthsByRate[rate].orEmpty(), convert, profile.depthOrder,
                )
                for (bits in ladder) {
                    any = true
                    offer(RouteCandidate(driver, attachment, rate, format.channels, bits, convert))
                }
            }
            if (!any) skip(driver, SkipReason.UNSUPPORTED)
        }

        private fun candidate(driver: BitPerfectDriver, attachment: String, format: StreamFormat, convert: Boolean) =
            RouteCandidate(driver, attachment, format.sampleRate, format.channels, format.sourceBits, convert)
    }

    private const val AAUDIO_SDK = 27
    private const val DIRECT_PCM_SDK = 29
    private const val ANDROID_MIXER_SDK = 34
}
