package com.music.bitchord.playback.output

import com.music.bitchord.data.settings.BitPerfectMode

/** What each kind of output change asks for. */
internal object OutputTriggerPolicy {
    /**
     * Whether a USB-only device change is Direct USB claiming or releasing the
     * kernel interface, which only needs the route applied again. Physical USB
     * attach, detach and permissions are reported by USB itself.
     */
    fun foldsUsbHandoff(onlyUsb: Boolean, mode: BitPerfectMode, handbackRecent: Boolean): Boolean =
        onlyUsb && (mode == BitPerfectMode.USB_DIRECT || handbackRecent)

    /** Whether outputs coming or going can change what the exclusive output may use. */
    fun rebuildsForDevices(mode: BitPerfectMode, anyExclusiveCapable: Boolean): Boolean =
        mode != BitPerfectMode.OFF && anyExclusiveCapable

    /** Android dropping the output of a DAC that Direct USB holds changes nothing. */
    fun ignoresRemoval(directHeld: Boolean, onlyUsb: Boolean): Boolean = directHeld && onlyUsb

    /** A pick that keeps the held DAC needs no change. */
    fun appliesPick(directHeld: Boolean, targetsDirect: Boolean): Boolean = !(directHeld && targetsDirect)

    /** Whether a new pick or connection needs new players, not just a new route. */
    fun rebuildsForSelection(mode: BitPerfectMode): Boolean = mode != BitPerfectMode.OFF
}
