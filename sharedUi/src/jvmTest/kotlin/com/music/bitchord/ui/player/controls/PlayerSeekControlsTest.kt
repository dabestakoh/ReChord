package com.music.bitchord.ui.player.controls

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class PlayerSeekControlsTest {

    @Test
    fun relativeSeekClampsAndGuardsUnknownDuration() {
        assertNull(computeRelativeSeekTarget(currentMs = 15_000L, deltaMs = 10_000L, durationMs = 0L))
        assertNull(computeRelativeSeekTarget(currentMs = 15_000L, deltaMs = 10_000L, durationMs = -1L))
        assertNull(computeRelativeSeekTarget(currentMs = 15_000L, deltaMs = 0L, durationMs = 120_000L))
        assertEquals(0L, computeRelativeSeekTarget(currentMs = 4_000L, deltaMs = -10_000L, durationMs = 120_000L))
        assertEquals(120_000L, computeRelativeSeekTarget(currentMs = 115_000L, deltaMs = 10_000L, durationMs = 120_000L))
        assertEquals(25_000L, computeRelativeSeekTarget(currentMs = 15_000L, deltaMs = 10_000L, durationMs = 120_000L))
    }

    @Test
    fun classifyArtworkSeekSideRespectsDeadZone() {
        assertEquals(-1, classifyArtworkSeekSide(x = 0f, width = 1000f))
        assertEquals(-1, classifyArtworkSeekSide(x = 449f, width = 1000f))
        assertEquals(0, classifyArtworkSeekSide(x = 450f, width = 1000f))
        assertEquals(0, classifyArtworkSeekSide(x = 500f, width = 1000f))
        assertEquals(0, classifyArtworkSeekSide(x = 550f, width = 1000f))
        assertEquals(1, classifyArtworkSeekSide(x = 551f, width = 1000f))
        assertEquals(1, classifyArtworkSeekSide(x = 1000f, width = 1000f))
        assertEquals(0, classifyArtworkSeekSide(x = 100f, width = 0f))
    }

    @Test
    fun chainTrackerAccumulatesRespectsDirectionWindowAndTrackChange() {
        val tracker = SeekChainTracker(windowMs = 850L)

        // First jump forward by 10s
        val first = tracker.step("a", currentPositionMs = 30_000L, durationMs = 180_000L, direction = 1, incrementSeconds = 10, nowMs = 1_000L)
        assertNotNull(first)
        assertEquals(40_000L, first.targetMs)
        assertEquals(10, first.accumulatedSeconds)
        assertTrue(first.changedPosition)

        // Rapid second tap chains off previous target (40s -> 50s, badge 20s) even if player tick lags at 30s
        val second = tracker.step("a", currentPositionMs = 30_000L, durationMs = 180_000L, direction = 1, incrementSeconds = 10, nowMs = 1_400L)
        assertNotNull(second)
        assertEquals(50_000L, second.targetMs)
        assertEquals(20, second.accumulatedSeconds)
        assertTrue(second.changedPosition)

        // Reversing direction resets accumulation
        val reversed = tracker.step("a", currentPositionMs = 50_000L, durationMs = 180_000L, direction = -1, incrementSeconds = 5, nowMs = 1_600L)
        assertNotNull(reversed)
        assertEquals(45_000L, reversed.targetMs)
        assertEquals(5, reversed.accumulatedSeconds)

        // Expired window starts fresh from current position
        val fresh = tracker.step("a", currentPositionMs = 80_000L, durationMs = 180_000L, direction = -1, incrementSeconds = 5, nowMs = 3_000L)
        assertNotNull(fresh)
        assertEquals(75_000L, fresh.targetMs)
        assertEquals(5, fresh.accumulatedSeconds)

        // Track change resets accumulation
        val otherTrack = tracker.step("b", currentPositionMs = 20_000L, durationMs = 180_000L, direction = -1, incrementSeconds = 5, nowMs = 3_100L)
        assertNotNull(otherTrack)
        assertEquals(15_000L, otherTrack.targetMs)
        assertEquals(5, otherTrack.accumulatedSeconds)

        // At 0ms seeking back reports changedPosition = false so hold loop stops
        val atStart = tracker.step("b", currentPositionMs = 0L, durationMs = 180_000L, direction = -1, incrementSeconds = 15, nowMs = 5_000L)
        assertNotNull(atStart)
        assertEquals(0L, atStart.targetMs)
        assertFalse(atStart.changedPosition)
    }

    @Test
    fun chainTrackerHandlesCustomIntervalsAndLiveStreams() {
        val tracker = SeekChainTracker()
        assertNull(tracker.step("live", currentPositionMs = 5_000L, durationMs = 0L, direction = 1, incrementSeconds = 1, nowMs = 100L))
        val oneSec = tracker.step("t", currentPositionMs = 10_000L, durationMs = 60_000L, direction = 1, incrementSeconds = 1, nowMs = 100L)
        assertEquals(11_000L, oneSec?.targetMs)
        val twentySec = tracker.step("t", currentPositionMs = 10_000L, durationMs = 60_000L, direction = 1, incrementSeconds = 20, nowMs = 2_000L)
        assertEquals(30_000L, twentySec?.targetMs)
        assertEquals(20, twentySec?.accumulatedSeconds)
    }

    @Test
    fun feedbackStateClearPreservesLabelForExitFade() {
        val state = PlayerSeekFeedbackState()
        state.show(direction = -1, seconds = 20)
        assertTrue(state.visible)
        assertEquals(-1, state.direction)
        assertEquals(20, state.accumulatedSeconds)

        state.clear()
        assertFalse(state.visible)
        assertEquals(-1, state.direction)
        assertEquals(20, state.accumulatedSeconds)

        state.show(direction = 1, seconds = 10)
        assertTrue(state.visible)
        assertEquals(1, state.direction)
        assertEquals(10, state.accumulatedSeconds)
    }
}
