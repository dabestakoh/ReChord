package com.music.bitchord.playback.audio.bitperfect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BitPerfectRoutePolicyTest {
    @Test fun volumePolicyRequiresAnApprovedWayToControlOrBypassVolume() {
        assertEquals(UsbVolumeMode.HARDWARE, BitPerfectRoutePolicy.volumeMode(true, true, true))
        assertEquals(UsbVolumeMode.SOFTWARE, BitPerfectRoutePolicy.volumeMode(false, true, true))
        assertEquals(UsbVolumeMode.FIXED, BitPerfectRoutePolicy.volumeMode(false, false, true))
        assertNull(BitPerfectRoutePolicy.volumeMode(false, false, false))
    }

    @Test fun transientFailureDoesNotSuppressFutureAttempts() {
        val policy = BitPerfectRoutePolicy()
        val candidate = usbCandidate()
        policy.recordFailure(candidate, FailureKind.TIMEOUT)
        assertTrue(policy.isEligible(candidate))
        policy.recordFailure(candidate, FailureKind.FORMAT_REJECTED)
        assertFalse(policy.isEligible(candidate))
        assertTrue(policy.isEligible(candidate.copy(bits = 24)))
        assertTrue(policy.isEligible(candidate.copy(attachment = "other attachment")))
        assertTrue(policy.isEligible(candidate.copy(transport = BitPerfectDriver.ANDROID_MIXER)))
    }

    @Test fun usbInvalidationPreservesOtherRouteRejections() {
        val policy = BitPerfectRoutePolicy()
        val direct = usbCandidate()
        val mixer = direct.copy(transport = BitPerfectDriver.ANDROID_MIXER)
        policy.recordFailure(direct, FailureKind.FORMAT_REJECTED)
        policy.recordFailure(mixer, FailureKind.FORMAT_REJECTED)
        policy.invalidateUsb()
        assertTrue(policy.isEligible(direct))
        assertFalse(policy.isEligible(mixer))
    }

    @Test fun policyChangesRevokeThePreviousUsbRevision() {
        val policy = BitPerfectRoutePolicy()
        val attachment = BitPerfectRoutePolicy.UsbAttachment(1, "DAC", permitted = true, fixedApproved = false)
        val software = BitPerfectRoutePolicy.UsbSettings(attachment, softwareVolume = true)
        policy.updateUsb(software)
        val initialRevision = policy.usbRevision
        policy.updateUsb(software.copy())
        assertEquals(initialRevision, policy.usbRevision)
        for (change in listOf(
            software.copy(softwareVolume = false),
            software.copy(attachment = attachment.copy(fixedApproved = true)),
            software.copy(attachment = attachment.copy(permitted = false)),
            software.copy(attachment = null),
        )) {
            val previousRevision = policy.usbRevision
            policy.recordFailure(usbCandidate(), FailureKind.FORMAT_REJECTED)
            policy.updateUsb(change)
            assertTrue(policy.usbRevision > previousRevision)
            assertTrue(policy.isEligible(usbCandidate()))
        }
    }

    @Test fun rejectionCacheEvictsTheOldestFormat() {
        val policy = BitPerfectRoutePolicy()
        val first = usbCandidate()
        policy.recordFailure(first, FailureKind.FORMAT_REJECTED)
        for (offset in 1..128) {
            policy.recordFailure(first.copy(sampleRate = first.sampleRate + offset), FailureKind.FORMAT_REJECTED)
        }
        assertTrue(policy.isEligible(first))
        assertFalse(policy.isEligible(first.copy(sampleRate = first.sampleRate + 128)))
    }

    private fun usbCandidate() = BitPerfectRoutePolicy.Candidate(
        "USB attachment", BitPerfectDriver.USB_DIRECT, 48_000, 2, 32, false,
    )
}
