package com.music.bitchord.ui.screens.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSectionDragMathTest {
    private val uniformOrder = listOf("a", "b", "c", "d")
    private val uniformHeights = mapOf("a" to 100f, "b" to 100f, "c" to 100f, "d" to 100f)

    @Test
    fun swapDownOccursPastThresholdAndUpdatesSlotShift() {
        val step = stepVariableHeightDrag(
            order = uniformOrder,
            draggedKey = "a",
            startIndex = 0,
            currentTotalDrag = 0f,
            currentSlotShift = 0f,
            deltaY = 61f,
            heights = uniformHeights,
        )
        assertEquals(listOf("b", "a", "c", "d"), step.order)
        assertEquals(61f, step.totalDrag, 0.001f)
        assertEquals(100f, step.slotShift, 0.001f)
        assertTrue(step.swapped)
    }

    @Test
    fun swapUpOccursPastNegativeThresholdAndUpdatesSlotShift() {
        val step = stepVariableHeightDrag(
            order = uniformOrder,
            draggedKey = "c",
            startIndex = 2,
            currentTotalDrag = 0f,
            currentSlotShift = 0f,
            deltaY = -61f,
            heights = uniformHeights,
        )
        assertEquals(listOf("a", "c", "b", "d"), step.order)
        assertEquals(-61f, step.totalDrag, 0.001f)
        assertEquals(-100f, step.slotShift, 0.001f)
        assertTrue(step.swapped)
    }

    @Test
    fun dragUnderThresholdDoesNotSwap() {
        val step = stepVariableHeightDrag(
            order = uniformOrder,
            draggedKey = "a",
            startIndex = 0,
            currentTotalDrag = 0f,
            currentSlotShift = 0f,
            deltaY = 55f,
            heights = uniformHeights,
        )
        assertEquals(uniformOrder, step.order)
        assertEquals(55f, step.totalDrag, 0.001f)
        assertEquals(0f, step.slotShift, 0.001f)
        assertFalse(step.swapped)
    }

    @Test
    fun fastMultiRowDeltaJumpsMultipleSlotsInOneStep() {
        val step = stepVariableHeightDrag(
            order = uniformOrder,
            draggedKey = "a",
            startIndex = 0,
            currentTotalDrag = 0f,
            currentSlotShift = 0f,
            deltaY = 270f,
            heights = uniformHeights,
        )
        assertEquals(listOf("b", "c", "d", "a"), step.order)
        assertEquals(270f, step.totalDrag, 0.001f)
        assertEquals(300f, step.slotShift, 0.001f)
        assertTrue(step.swapped)
    }

    @Test
    fun variableHeightShortcutsBlockUsesNeighborHeightForSwapAndShift() {
        val order = listOf("recents", "shortcuts", "moods")
        val heights = mapOf("recents" to 52f, "shortcuts" to 160f, "moods" to 52f)

        // Normal row crossing the tall expanded Shortcuts block does not swap at 60% of 52px.
        val notYet = stepVariableHeightDrag(
            order = order,
            draggedKey = "recents",
            startIndex = 0,
            currentTotalDrag = 0f,
            currentSlotShift = 0f,
            deltaY = 60f,
            heights = heights,
        )
        assertEquals(order, notYet.order)
        assertFalse(notYet.swapped)

        // Swaps once past 60% of 160px (96px), shifting slotShift by the full 160px block.
        val crossed = stepVariableHeightDrag(
            order = order,
            draggedKey = "recents",
            startIndex = 0,
            currentTotalDrag = 60f,
            currentSlotShift = 0f,
            deltaY = 40f,
            heights = heights,
        )
        assertEquals(listOf("shortcuts", "recents", "moods"), crossed.order)
        assertEquals(160f, crossed.slotShift, 0.001f)
        assertTrue(crossed.swapped)

        // Dragging the tall Shortcuts block past a 52px row swaps past 60% of 52px (31.2px).
        val blockMoved = stepVariableHeightDrag(
            order = order,
            draggedKey = "shortcuts",
            startIndex = 1,
            currentTotalDrag = 0f,
            currentSlotShift = 0f,
            deltaY = 32f,
            heights = heights,
        )
        assertEquals(listOf("recents", "moods", "shortcuts"), blockMoved.order)
        assertEquals(52f, blockMoved.slotShift, 0.001f)
        assertTrue(blockMoved.swapped)
    }

    @Test
    fun clampsTravelAtTopAndBottomBounds() {
        val topClamped = stepVariableHeightDrag(
            order = uniformOrder,
            draggedKey = "a",
            startIndex = 0,
            currentTotalDrag = 0f,
            currentSlotShift = 0f,
            deltaY = -200f,
            heights = uniformHeights,
        )
        assertEquals(uniformOrder, topClamped.order)
        assertEquals(0f, topClamped.totalDrag, 0.001f)
        assertFalse(topClamped.swapped)

        val bottomClamped = stepVariableHeightDrag(
            order = uniformOrder,
            draggedKey = "d",
            startIndex = 3,
            currentTotalDrag = 0f,
            currentSlotShift = 0f,
            deltaY = 500f,
            heights = uniformHeights,
        )
        assertEquals(uniformOrder, bottomClamped.order)
        assertEquals(0f, bottomClamped.totalDrag, 0.001f)
        assertFalse(bottomClamped.swapped)
    }
}
