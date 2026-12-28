package com.music.bitchord

import com.music.bitchord.data.model.QueueTier
import com.music.bitchord.playback.queue.resolveQueueMovePlayNext
import com.music.bitchord.ui.app.canMoveQueueEntryToPlayNext
import com.music.bitchord.ui.components.moveItemToTop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueuePlayNextActionTest {

    @Test
    fun canMoveQueueEntryToPlayNextGuardsInvalidAndNoOpRows() {
        assertFalse(canMoveQueueEntryToPlayNext(false, false, 3, 0, QueueTier.CONTEXT))
        assertFalse(canMoveQueueEntryToPlayNext(true, true, 3, 0, QueueTier.CONTEXT))
        assertFalse(canMoveQueueEntryToPlayNext(true, false, -1, 0, QueueTier.CONTEXT))
        assertFalse(canMoveQueueEntryToPlayNext(true, false, 2, 2, QueueTier.CONTEXT))
        assertFalse(canMoveQueueEntryToPlayNext(true, false, 3, 2, QueueTier.USER_QUEUE))
    }

    @Test
    fun canMoveQueueEntryToPlayNextAllowsUpcomingAndHistoryRows() {
        assertTrue(canMoveQueueEntryToPlayNext(true, false, 3, 2, QueueTier.CONTEXT))
        assertTrue(canMoveQueueEntryToPlayNext(true, false, 4, 2, QueueTier.USER_QUEUE))
        assertTrue(canMoveQueueEntryToPlayNext(true, false, 5, 2, QueueTier.APPEND_QUEUE))
        assertTrue(canMoveQueueEntryToPlayNext(true, false, 6, 2, QueueTier.AUTOPLAY))
        assertTrue(canMoveQueueEntryToPlayNext(true, false, 0, 2, QueueTier.CONTEXT))
    }

    @Test
    fun resolveQueueMovePlayNextHonorsExplicitFlagAndFallsBackToSwipeSetting() {
        assertTrue(resolveQueueMovePlayNext(hasExplicitFlag = true, explicitPlayNext = true, swipeToPlayNextSetting = false))
        assertFalse(resolveQueueMovePlayNext(hasExplicitFlag = true, explicitPlayNext = false, swipeToPlayNextSetting = true))
        assertTrue(resolveQueueMovePlayNext(hasExplicitFlag = false, explicitPlayNext = false, swipeToPlayNextSetting = true))
        assertFalse(resolveQueueMovePlayNext(hasExplicitFlag = false, explicitPlayNext = true, swipeToPlayNextSetting = false))
    }

    @Test
    fun moveItemToTopMovesSelectedRowToFrontWithoutDroppingOthers() {
        val list = mutableListOf("A", "B", "C", "D")
        assertFalse(moveItemToTop(list, 0))
        assertFalse(moveItemToTop(list, -1))
        assertFalse(moveItemToTop(list, 4))
        assertTrue(moveItemToTop(list, 3))
        assertEquals(listOf("D", "A", "B", "C"), list)
    }
}
