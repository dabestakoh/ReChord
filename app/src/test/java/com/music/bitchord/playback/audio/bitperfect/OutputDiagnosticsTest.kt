package com.music.bitchord.playback.audio.bitperfect

import com.music.bitchord.playback.audio.bitperfect.usb.UsbDescriptors
import com.music.bitchord.playback.audio.bitperfect.usb.UsbDescriptors.Alternate
import com.music.bitchord.playback.audio.bitperfect.usb.UsbDescriptors.ClockSelector
import com.music.bitchord.playback.audio.bitperfect.usb.UsbDescriptors.Device
import com.music.bitchord.playback.audio.bitperfect.usb.UsbDescriptors.Endpoint
import com.music.bitchord.playback.audio.bitperfect.usb.UsbHealth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputDiagnosticsTest {
    @Test
    fun nativeMessageSplitsReasonFromAttempts() {
        val (reason, attempts) = OutputDiagnostics.splitNative("USB startup timed out | c0:44100/24/alt1=USB error@set-rate;")
        assertEquals("USB startup timed out", reason)
        assertEquals("c0:44100/24/alt1=USB error@set-rate;", attempts)
        assertEquals("USB rate not offered" to null, OutputDiagnostics.splitNative("USB rate not offered"))
    }

    @Test
    fun sanitizeKeepsFixedCodesAndBoundsLength() {
        assertEquals("a1:b;c", OutputDiagnostics.sanitize("a1:b;c\n?#<>"))
        assertFalse(OutputDiagnostics.sanitize("user@example <tag> \u0000 é").contains("<"))
        assertEquals(10, OutputDiagnostics.sanitize("a".repeat(100), 10).length)
    }

    @Test
    fun openFailureLineNamesCodeKindAndAttempts() {
        val cause = IllegalStateException("usb_x | c0:96000/24/alt2=USB clock rate could not be verified@clock-valid;")
        val error = BitPerfectTransportException("unsupported", cause, FailureKind.IO, awaitsHandback = true)
        val line = OutputDiagnostics.openFailureLine(BitPerfectDriver.USB_DIRECT, 96_000, 24, false, error)
        assertTrue(line.contains("USB_DIRECT 96000Hz/24bit convert=no"))
        assertTrue(line.contains("code=unsupported, kind=IO, awaitsHandback=yes"))
        assertTrue(line.contains("attempts=c0:96000/24/alt2=USB clock rate could not be verified@clock-valid;"))
    }

    @Test
    fun fallbackNoteUsesFirstFaultOrErrorClass() {
        val fault = FaultNote(1_000, "USB_DIRECT", "IO", "USB worker failed")
        val error = BitPerfectTransportException("x", kind = FailureKind.IO)
        assertEquals(
            "fell back to normal output 640 ms after the first fault: driver=USB_DIRECT, kind=IO, code=USB worker failed",
            fallbackNote(fault, error, 1_640),
        )
        assertTrue(fallbackNote(null, error, 5).contains("kind=IO"))
    }

    @Test
    fun cleanHealthNeedsNoLineAndAHealDoes() {
        assertFalse(UsbHealth.of(IntArray(9)).needsLine)
        val health = UsbHealth.of(intArrayOf(1, 5, 240, 0, 3, 1, 1, 0, 0))
        assertTrue(health.needsLine)
        assertEquals(
            "USB self-heal: recoveries=1, reason=clock_looked_off, took=240ms, clockReady=no, " +
                "rateCheck=wrong, layoutShift=1, reprogrammed=1",
            health.line(),
        )
    }

    @Test
    fun speedRatioShowsADacPlayingAtAnotherSpeed() {
        assertEquals(1.0, UsbHealth.speedRatio(192_000, 4_000_000_000L, 48_000), 1e-9)
        assertEquals(0.5, UsbHealth.speedRatio(96_000, 4_000_000_000L, 48_000), 1e-9)
        assertEquals(1.0, UsbHealth.speedRatio(0, 0, 48_000), 0.0)
    }

    @Test
    fun healthReadsFeedbackCounters() {
        val health = UsbHealth.of(intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 7, 1923))
        assertEquals(7, health.feedbackOff)
        assertEquals(1923, health.feedbackRatioMilli)
        assertFalse(health.needsLine)
    }

    @Test
    fun snapshotIsEmptyUntilAnOpenHappens() {
        OutputDiagnostics.resetForTest()
        assertEquals("", OutputDiagnostics.snapshot())
        OutputDiagnostics.noteOpened(BitPerfectDriver.USB_DIRECT, "USB_DIRECT usb=1234:abcd")
        assertTrue(OutputDiagnostics.snapshot().contains("opens: USB_DIRECT 1"))
        assertTrue(OutputDiagnostics.snapshot().contains("last open: USB_DIRECT usb=1234:abcd"))
        OutputDiagnostics.resetForTest()
    }

    @Test
    fun deviceSummaryIsBoundedAndHasNoNames() {
        val data = Endpoint(address = 0x01, attributes = 0x05, maxPacket = 392, interval = 1)
        val feedback = Endpoint(address = 0x81, attributes = 0x11, maxPacket = 4, interval = 4)
        val alternates = (1..10).map {
            Alternate(
                alternate = it, uac2 = true, clock = 5, channels = 2, bits = 24, subslot = 3, pcm = true,
                endpoints = listOf(data, feedback), selectors = listOf(ClockSelector(7, 2, false)), multiplied = it == 1,
            )
        }
        val summary = Device(vendor = 0x152a, product = 0x8750, alternates = alternates).summary()
        assertTrue(summary.startsWith("usb=152a:8750 uac2 10 alts a1[24/3 2ch ep1 sync1 pkt392 int1 fb81/4 clk5 sel7:2 mul]"))
        assertTrue(summary.contains("+2 more"))
        assertTrue(summary.length <= 600)
        assertEquals("0001", UsbDescriptors.hex4(1))
    }
}
