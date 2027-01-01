package com.music.bitchord.ui.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvSleepTimerFormatTest {

    @Test
    fun inactiveTimerProducesNullLabel() {
        val state = buildSleepTimerViewState(
            deadlineMs = null,
            selectedMinutes = null,
            afterTrack = false,
            nowElapsedMs = 1_000L,
        )
        assertFalse(state.isActive)
        assertNull(state.label)
        assertNull(state.remainingMs)
    }

    @Test
    fun afterTrackFormatsCompactAndFull() {
        assertEquals("End", formatSleepRemaining(null, afterTrack = true, compact = true))
        assertEquals("End of song", formatSleepRemaining(null, afterTrack = true, compact = false))
        val state = buildSleepTimerViewState(null, 15, afterTrack = true, nowElapsedMs = 0L)
        assertTrue(state.isActive)
        assertTrue(state.afterTrack)
        assertNull(state.selectedMinutes)
        assertEquals("End", state.label)
    }

    @Test
    fun formatsMinutesSecondsAndHoursMinutes() {
        assertEquals("14:52", formatSleepRemaining(892_000L, afterTrack = false))
        assertEquals("0:05", formatSleepRemaining(4_200L, afterTrack = false))
        assertEquals("0:00", formatSleepRemaining(0L, afterTrack = false))
        assertEquals("0:00", formatSleepRemaining(-5_000L, afterTrack = false))
        assertEquals("1h 05m", formatSleepRemaining(3_900_000L, afterTrack = false))
    }

    @Test
    fun buildStateClampsPastDeadlineToZero() {
        val state = buildSleepTimerViewState(
            deadlineMs = 10_000L,
            selectedMinutes = 30,
            afterTrack = false,
            nowElapsedMs = 15_000L,
        )
        assertTrue(state.isActive)
        assertEquals(30, state.selectedMinutes)
        assertEquals(0L, state.remainingMs)
        assertEquals("0:00", state.label)
    }
}
