package com.music.bitchord.playback.audio.bitperfect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaVolumeTest {
    /** A phone's media volume, which may refuse to move to some steps. */
    private class Phone(var index: Int, private val takes: (Int) -> Boolean = { true }) {
        val asked = mutableListOf<Int>()
        fun set(value: Int) {
            asked += value
            if (takes(value)) index = value
        }
    }

    private val request = MediaVolumeRequest()

    private fun attempt(phone: Phone, target: Int, targetsDac: Boolean = true) =
        request.attempt("dac", targetsDac, target, 90, { phone.index }, phone::set)

    @Test
    fun theListenersLevelIsSetEvenWhenThatRaisesIt() {
        val phone = Phone(60)
        request.arm("dac")
        assertEquals(MediaVolumeRequest.Outcome.Applied, attempt(phone, 150))
        assertEquals(150, phone.index)
        assertEquals(listOf(150), phone.asked)
    }

    @Test
    fun aRefusedLevelIsFollowedByTheDefaultOnceAndNeverAThirdRequest() {
        val phone = Phone(150) { false }
        request.arm("dac")
        assertEquals(MediaVolumeRequest.Outcome.Refused(150), attempt(phone, 120))
        repeat(100) {
            request.arm("dac")
            assertEquals(MediaVolumeRequest.Outcome.NotDue, attempt(phone, 120))
        }
        assertEquals(listOf(120, 90), phone.asked)
    }

    @Test
    fun theDefaultStandsInForALevelThatThrowsOrDoesNotTake() {
        val phone = Phone(150) { it == 90 }
        request.arm("dac")
        assertEquals(MediaVolumeRequest.Outcome.Applied, attempt(phone, 120))
        assertEquals(90, phone.index)

        request.clear()
        request.arm("dac")
        var now = 150
        val outcome = request.attempt("dac", true, 120, 90, { now }, set = {
            if (it == 120) throw SecurityException() else now = it
        })
        assertEquals(MediaVolumeRequest.Outcome.Applied, outcome)
        assertEquals(90, now)
    }

    @Test
    fun theRequestWaitsForTheDacAndIsDueAgainAfterItLeaves() {
        val phone = Phone(150)
        request.arm("dac")
        assertEquals(MediaVolumeRequest.Outcome.NotTargeted, attempt(phone, 90, targetsDac = false))
        assertFalse(request.isSettled("dac"))
        assertTrue(phone.asked.isEmpty())
        attempt(phone, 90)
        assertTrue(request.isSettled("dac"))
        request.arm("dac")
        assertFalse(request.pending)
        request.clear()
        request.arm("dac")
        assertTrue(request.pending)
    }

    @Test
    fun anUncertainDacIsOnlyEverLowered() {
        val quiet = Phone(20)
        request.arm("dac")
        assertEquals(
            MediaVolumeRequest.Outcome.Applied,
            request.attempt("dac", true, 150, 90, { quiet.index }, quiet::set, mayRaise = false),
        )
        assertTrue(quiet.asked.isEmpty())

        request.clear()
        request.arm("dac")
        val loud = Phone(150)
        request.attempt("dac", true, 90, 90, { loud.index }, loud::set, mayRaise = false)
        assertEquals(90, loud.index)
    }

    @Test
    fun theReductionHoldsAboveTheDefaultAndLetsGoAtIt() {
        val guard = MediaVolumeGuard { current, target -> target.toFloat() / current }
        guard.engage(current = 90, defaultIndex = 90)
        assertFalse(guard.engaged)
        guard.engage(current = 150, defaultIndex = 90)
        assertEquals(0.6f, guard.gain)
        assertFalse(guard.onVolume(120))
        assertEquals(0.75f, guard.gain)
        assertTrue(guard.onVolume(90))
        assertEquals(1f, guard.gain)
        assertFalse(guard.onVolume(150))
        assertEquals(1f, guard.gain)
    }

    @Test
    fun theLoudnessHeldIsTheTargetStepWhileReducing() {
        val guard = MediaVolumeGuard { current, target -> target.toFloat() / current }
        assertEquals(null, guard.targetIndex)
        guard.engage(current = 150, defaultIndex = 90)
        assertEquals(90, guard.targetIndex)
        guard.release()
        assertEquals(null, guard.targetIndex)
    }

    @Test
    fun theReductionFollowsAndroidsDecibelsElseTheAppsCurve() {
        assertEquals(0.1f, MediaVolumeGuard.gainFor(150, 90, 150, currentDb = 0f, targetDb = -20f), 1e-6f)
        val curve = MediaVolumeGuard.gainFor(150, 90, 150, currentDb = null, targetDb = null)
        assertEquals(BitPerfectPcm.softwareGain(0.6f).toFloat(), curve, 1e-4f)
        // Decibels that say nothing are not trusted.
        assertEquals(curve, MediaVolumeGuard.gainFor(150, 90, 150, 0f, 0f))
        assertEquals(curve, MediaVolumeGuard.gainFor(150, 90, 150, 0f, Float.NEGATIVE_INFINITY * 1f))
    }
}
