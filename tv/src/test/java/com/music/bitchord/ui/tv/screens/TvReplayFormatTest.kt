package com.music.bitchord.ui.tv.screens

import com.music.bitchord.data.stats.ReplayPeriod
import org.junit.Assert.assertEquals
import org.junit.Test

class TvReplayFormatTest {

    @Test
    fun durationFormattingHandlesZeroMinutesAndHours() {
        assertEquals("0m", formatListeningDuration(0L))
        assertEquals("0m", formatListeningDuration(-10_000L))
        assertEquals("1m", formatListeningDuration(60_000L))
        assertEquals("45m", formatListeningDuration(45 * 60_000L))
        assertEquals("1h", formatListeningDuration(60 * 60_000L))
        assertEquals("2h 05m", formatListeningDuration(125 * 60_000L))
        assertEquals("12h 34m", formatListeningDuration((12 * 60 + 34) * 60_000L))
    }

    @Test
    fun periodOptionsMapToExpectedReplayPeriods() {
        assertEquals(ReplayPeriod.THIS_MONTH, TvReplayPeriodOption.MONTH.period)
        assertEquals(ReplayPeriod.THIS_YEAR, TvReplayPeriodOption.YEAR.period)
        assertEquals(ReplayPeriod.ALL_TIME, TvReplayPeriodOption.ALL_TIME.period)
        assertEquals(listOf("This Month", "This Year", "All Time"), TvReplayPeriodOption.entries.map { it.label })
    }
}
