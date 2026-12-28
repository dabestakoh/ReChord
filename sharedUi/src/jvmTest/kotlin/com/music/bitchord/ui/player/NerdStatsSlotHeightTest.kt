package com.music.bitchord.ui.player

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class NerdStatsSlotHeightTest {

    @Test
    fun reservedSlotMatchesTheLabelLineHeight() {
        assertEquals(16f, nerdStatsSlotHeightDp(lineHeightSp = 16f, fontScale = 1f).value, 0.001f)
    }

    @Test
    fun reservedSlotScalesWithFontScale() {
        assertEquals(20.8f, nerdStatsSlotHeightDp(lineHeightSp = 16f, fontScale = 1.3f).value, 0.001f)
    }

    @Test
    fun missingLineHeightFallsBackToDefaultSlot() {
        assertEquals(16.dp, nerdStatsSlotHeightDp(lineHeightSp = 0f, fontScale = 1f))
        assertEquals(16.dp, nerdStatsSlotHeightDp(lineHeightSp = -1f, fontScale = 1.3f))
    }
}
