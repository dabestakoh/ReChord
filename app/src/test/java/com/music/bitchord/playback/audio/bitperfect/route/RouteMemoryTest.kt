package com.music.bitchord.playback.audio.bitperfect.route

import com.music.bitchord.playback.audio.bitperfect.BitPerfectDriver
import com.music.bitchord.playback.audio.bitperfect.FailureKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteMemoryTest {
    private var now = 0L
    private val memory = RouteMemory { now }
    private val usb = candidate(BitPerfectDriver.USB_DIRECT)
    private val mixer = candidate(BitPerfectDriver.ANDROID_MIXER)

    private val exact = RouteCandidate(BitPerfectDriver.DIRECT_PCM, "wired:dac", 44_100, 2, 24, convert = false)
    private val converted = RouteCandidate(BitPerfectDriver.DIRECT_PCM, "wired:dac", 88_200, 2, 24, convert = true)

    @Test fun aSettledRefusalOutlivesTheStreamAndIsCheckedAgainLessOftenEachTime() {
        assertNull(memory.settle(emptyList(), converted))
        assertEquals(RouteMemory.STALL_RETRY_MS, memory.settle(listOf(exact), converted))
        memory.newStream()
        assertEquals(SkipReason.FAILED, memory.blocked(exact))
        assertNull("still tried when nothing else is left", memory.blocked(exact, ignoreTransient = true))
        assertNull(memory.blocked(converted))
        now = RouteMemory.STALL_RETRY_MS
        assertNull(memory.blocked(exact))
        assertTrue(memory.wasSettled(exact))
        assertEquals(RouteMemory.SETTLED_LONG_MS, memory.settle(listOf(exact), converted))
        now += RouteMemory.SETTLED_LONG_MS - 1
        assertEquals(SkipReason.FAILED, memory.blocked(exact))
    }

    @Test fun aSettledRefusalEndsWithWhatItRestedOn() {
        fun ended(because: String, change: () -> Unit) {
            memory.settle(listOf(exact), converted)
            change()
            assertTrue(because, !memory.wasSettled(exact))
            assertNull(because, memory.blocked(exact))
            memory.clear()
        }
        ended("the output that worked failed") { memory.record(converted, FailureKind.IO) }
        ended("it opened after all") { memory.forget(exact) }
        ended("the jack changed") { memory.invalidate { it.attachment.startsWith(RouteMemory.WIRED_ATTACHMENT) } }
        ended("a setting changed") { memory.clear() }
    }

    @Test fun transientFailureExpires() {
        memory.record(usb, FailureKind.IO)
        assertEquals(SkipReason.FAILED, memory.blocked(usb))
        now = RouteMemory.TRANSIENT_MS
        assertNull(memory.blocked(usb))
    }

    @Test fun stalledOutputGetsOneMoreChance() {
        memory.record(mixer, FailureKind.TIMEOUT)
        now = RouteMemory.STALL_RETRY_MS - 1
        assertEquals(SkipReason.STALLED, memory.blocked(mixer))
        now = RouteMemory.STALL_RETRY_MS
        assertNull(memory.blocked(mixer))
        memory.record(mixer, FailureKind.TIMEOUT)
        now = Long.MAX_VALUE / 2
        assertEquals(SkipReason.STALLED, memory.blocked(mixer))
        memory.invalidate { it == mixer }
        memory.record(mixer, FailureKind.TIMEOUT)
        now += RouteMemory.STALL_RETRY_MS
        assertNull(memory.blocked(mixer))
    }

    @Test fun directUsbIsTriedAgainOnEveryTrackUntilThreeInARowFailed() {
        repeat(RouteMemory.DIRECT_FAILED_STREAMS - 1) {
            // Several faults in one stream count once.
            memory.record(usb, FailureKind.TIMEOUT)
            memory.record(usb, FailureKind.IO)
            assertEquals(SkipReason.FAILED, memory.blocked(usb))
            memory.newStream()
            assertNull(memory.blocked(usb))
        }
        memory.record(usb, FailureKind.IO)
        memory.newStream()
        assertEquals(SkipReason.STALLED, memory.blocked(usb))
        // Never for good, however often it fails.
        repeat(5) {
            now += RouteMemory.STALL_RETRY_MS
            assertNull(memory.blocked(usb))
            memory.record(usb, FailureKind.TIMEOUT)
            memory.newStream()
            assertEquals(SkipReason.STALLED, memory.blocked(usb))
        }
    }

    @Test fun steadyPlaybackClearsTheCountOfFailedTracks() {
        repeat(5) {
            memory.record(usb, FailureKind.IO)
            memory.newStream()
            assertNull(memory.blocked(usb))
            memory.noteDirectUsbPlayed()
        }
    }

    @Test fun repeatedStallAndRejectionLastUntilInvalidated() {
        val pcm = candidate(BitPerfectDriver.DIRECT_PCM)
        memory.record(pcm, FailureKind.TIMEOUT)
        memory.record(pcm, FailureKind.TIMEOUT)
        memory.record(mixer, FailureKind.FORMAT_REJECTED)
        now = Long.MAX_VALUE / 2
        assertEquals(SkipReason.STALLED, memory.blocked(pcm))
        assertEquals(SkipReason.UNSUPPORTED, memory.blocked(mixer))
        assertNull(memory.blocked(pcm.copy(bits = 24)))
        assertNull(memory.blocked(pcm.copy(attachment = "other attachment")))
        memory.clear()
        assertNull(memory.blocked(pcm))
        assertNull(memory.blocked(mixer))
    }

    @Test fun usbInvalidationPreservesOtherRoutes() {
        memory.record(usb, FailureKind.TIMEOUT)
        memory.record(mixer, FailureKind.TIMEOUT)
        memory.invalidateUsb()
        assertNull(memory.blocked(usb))
        assertEquals(SkipReason.STALLED, memory.blocked(mixer))
    }

    @Test fun usbSettingsChangesRevokeTheRevisionAndForgetDirectUsb() {
        val attachment = RouteMemory.UsbAttachment(1, "DAC", permitted = true, fixedApproved = false)
        val software = RouteMemory.UsbSettings(attachment, softwareVolume = true)
        memory.updateUsb(software)
        val initial = memory.usbRevision
        memory.updateUsb(software.copy())
        assertEquals(initial, memory.usbRevision)
        for (change in listOf(
            software.copy(softwareVolume = false),
            software.copy(attachment = attachment.copy(fixedApproved = true)),
            software.copy(attachment = attachment.copy(permitted = false)),
            software.copy(attachment = null),
        )) {
            val previous = memory.usbRevision
            memory.record(usb, FailureKind.TIMEOUT)
            memory.updateUsb(change)
            assertTrue(memory.usbRevision > previous)
            assertNull(memory.blocked(usb))
        }
    }

    @Test fun oldestEntryIsEvicted() {
        memory.record(mixer, FailureKind.TIMEOUT)
        for (offset in 1..128) memory.record(mixer.copy(sampleRate = mixer.sampleRate + offset), FailureKind.TIMEOUT)
        assertNull(memory.blocked(mixer))
        assertEquals(SkipReason.STALLED, memory.blocked(mixer.copy(sampleRate = mixer.sampleRate + 128)))
    }

    @Test fun aNewStreamForgetsWhatOnlyFailedInPassingButNotARejectedFormat() {
        val rejected = candidate(BitPerfectDriver.DIRECT_PCM)
        memory.record(usb, FailureKind.IO)
        memory.record(mixer, FailureKind.TIMEOUT)
        memory.record(rejected, FailureKind.FORMAT_REJECTED)
        memory.newStream()
        assertNull(memory.blocked(usb))
        assertEquals(SkipReason.STALLED, memory.blocked(mixer))
        assertEquals(SkipReason.UNSUPPORTED, memory.blocked(rejected))
    }

    @Test fun theOneTryPerTrackIgnoresOnlyBlocksThatWillExpire() {
        val rejected = candidate(BitPerfectDriver.DIRECT_PCM)
        memory.record(usb, FailureKind.IO)
        memory.record(mixer, FailureKind.TIMEOUT)
        memory.record(rejected, FailureKind.FORMAT_REJECTED)
        assertNull(memory.blocked(usb, ignoreTransient = true))
        assertNull(memory.blocked(mixer, ignoreTransient = true))
        assertEquals(SkipReason.UNSUPPORTED, memory.blocked(rejected, ignoreTransient = true))
    }

    @Test fun anOpenedCandidateIsForgotten() {
        memory.record(mixer, FailureKind.TIMEOUT)
        memory.forget(mixer)
        assertNull(memory.blocked(mixer))
    }

    @Test fun aReattachedDacDropsItsAndroidSideEntriesToo() {
        val direct = candidate(BitPerfectDriver.DIRECT_PCM).copy(attachment = RouteMemory.ANDROID_ATTACHMENT + "7")
        val wired = candidate(BitPerfectDriver.DIRECT_PCM).copy(attachment = "wired:jack")
        memory.record(direct, FailureKind.FORMAT_REJECTED)
        memory.record(wired, FailureKind.FORMAT_REJECTED)
        memory.record(usb, FailureKind.FORMAT_REJECTED)
        val before = memory.usbRevision
        memory.invalidateUsb()
        assertEquals(before + 1, memory.usbRevision)
        assertNull(memory.blocked(direct))
        assertNull(memory.blocked(usb))
        assertEquals(SkipReason.UNSUPPORTED, memory.blocked(wired))
    }

    @Test fun theLogSaysWhatAboutTheDacChanged() {
        val a = RouteMemory.UsbAttachment(4, "dac", permitted = false, fixedApproved = false)
        memory.updateUsb(RouteMemory.UsbSettings(a, softwareVolume = false))
        assertEquals("first seen", memory.lastUsbChange)
        memory.updateUsb(RouteMemory.UsbSettings(a.copy(permitted = true), softwareVolume = false))
        assertEquals("permission false->true", memory.lastUsbChange)
        memory.updateUsb(RouteMemory.UsbSettings(a.copy(permitted = true), softwareVolume = true))
        assertEquals("software volume false->true", memory.lastUsbChange)
        memory.updateUsb(RouteMemory.UsbSettings(null, softwareVolume = true))
        assertEquals("DAC detached", memory.lastUsbChange)
    }

    private fun candidate(driver: BitPerfectDriver) = RouteCandidate(driver, "attachment", 48_000, 2, 32, false)
}
