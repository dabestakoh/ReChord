package com.music.bitchord.ui.player

import androidx.compose.ui.unit.dp
import com.music.bitchord.data.settings.SeekbarStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekbarStyleTest {

    @Test
    fun capsuleKeepsTheExistingHeights() {
        assertEquals(7.dp, seekbarTrackHeight(SeekbarStyle.CAPSULE, dragging = false, idleHeight = 7.dp, activeHeight = 12.dp))
        assertEquals(12.dp, seekbarTrackHeight(SeekbarStyle.CAPSULE, dragging = true, idleHeight = 7.dp, activeHeight = 12.dp))
        assertEquals(0.dp, seekbarThumbRadius(SeekbarStyle.CAPSULE, dragging = false))
    }

    @Test
    fun boldTrackIsThickerAtRest() {
        val bold = seekbarTrackHeight(SeekbarStyle.BOLD, dragging = false, idleHeight = 7.dp, activeHeight = 12.dp)
        val capsule = seekbarTrackHeight(SeekbarStyle.CAPSULE, dragging = false, idleHeight = 7.dp, activeHeight = 12.dp)
        assertTrue(bold > capsule)
    }

    @Test
    fun classicDrawsThinTrackWithAThumb() {
        val track = seekbarTrackHeight(SeekbarStyle.CLASSIC, dragging = false, idleHeight = 7.dp, activeHeight = 12.dp)
        assertEquals(4.dp, track)
        assertEquals(6.dp, seekbarThumbRadius(SeekbarStyle.CLASSIC, dragging = false))
        assertEquals(8.dp, seekbarThumbRadius(SeekbarStyle.CLASSIC, dragging = true))
    }

    @Test
    fun boldUsesActiveHeightWhileDraggingAndHasNoThumb() {
        assertEquals(
            12.dp,
            seekbarTrackHeight(SeekbarStyle.BOLD, dragging = true, idleHeight = 7.dp, activeHeight = 12.dp),
        )
        assertEquals(0.dp, seekbarThumbRadius(SeekbarStyle.BOLD, dragging = false))
        assertEquals(0.dp, seekbarThumbRadius(SeekbarStyle.BOLD, dragging = true))
    }

    @Test
    fun classicTrackThickensWhileDragging() {
        assertEquals(
            6.dp,
            seekbarTrackHeight(SeekbarStyle.CLASSIC, dragging = true, idleHeight = 7.dp, activeHeight = 12.dp),
        )
    }

    @Test
    fun capsuleHonorsCustomIdleAndActiveHeights() {
        assertEquals(
            11.dp,
            seekbarTrackHeight(SeekbarStyle.CAPSULE, dragging = false, idleHeight = 11.dp, activeHeight = 18.dp),
        )
        assertEquals(
            18.dp,
            seekbarTrackHeight(SeekbarStyle.CAPSULE, dragging = true, idleHeight = 11.dp, activeHeight = 18.dp),
        )
    }

    @Test
    fun classicTapFractionAccountsForThumbInset() {
        assertEquals(0f, seekbarFractionForX(x = 8f, width = 208f, inset = 8f), 0.0001f)
        assertEquals(0.5f, seekbarFractionForX(x = 104f, width = 208f, inset = 8f), 0.0001f)
        assertEquals(1f, seekbarFractionForX(x = 200f, width = 208f, inset = 8f), 0.0001f)
        assertEquals(0f, seekbarFractionForX(x = 0f, width = 208f, inset = 8f), 0.0001f)
        assertEquals(1f, seekbarFractionForX(x = 500f, width = 208f, inset = 8f), 0.0001f)
    }

    @Test
    fun seekbarTapFractionGuardsZeroUsableWidth() {
        assertEquals(0f, seekbarFractionForX(x = 50f, width = 16f, inset = 8f), 0.0001f)
        assertEquals(0f, seekbarFractionForX(x = 50f, width = 0f, inset = 0f), 0.0001f)
    }
}
