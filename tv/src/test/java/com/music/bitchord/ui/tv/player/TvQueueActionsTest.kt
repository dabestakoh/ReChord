package com.music.bitchord.ui.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvQueueActionsTest {

    @Test
    fun upcomingCountHandlesEmptyAndBoundaries() {
        assertEquals(0, upcomingCount(queueSize = 0, currentIndex = 0))
        assertEquals(0, upcomingCount(queueSize = 1, currentIndex = 0))
        assertEquals(3, upcomingCount(queueSize = 5, currentIndex = 1))
        assertEquals(0, upcomingCount(queueSize = 3, currentIndex = 2))
    }

    @Test
    fun currentAndPlayedTracksCannotBeMutated() {
        val played = boundsForUpcoming(index = 0, currentIndex = 2, queueSize = 6)
        assertFalse(played.canMoveUp)
        assertFalse(played.canMoveDown)
        assertFalse(played.canRemove)

        val current = boundsForUpcoming(index = 2, currentIndex = 2, queueSize = 6)
        assertFalse(current.canMoveUp)
        assertFalse(current.canMoveDown)
        assertFalse(current.canRemove)
    }

    @Test
    fun upcomingBoundaryMovesAreClamped() {
        val first = boundsForUpcoming(index = 2, currentIndex = 1, queueSize = 5)
        assertFalse(first.canMoveUp)
        assertTrue(first.canMoveDown)
        assertTrue(first.canRemove)

        val middle = boundsForUpcoming(index = 3, currentIndex = 1, queueSize = 5)
        assertTrue(middle.canMoveUp)
        assertTrue(middle.canMoveDown)
        assertTrue(middle.canRemove)

        val last = boundsForUpcoming(index = 4, currentIndex = 1, queueSize = 5)
        assertTrue(last.canMoveUp)
        assertFalse(last.canMoveDown)
        assertTrue(last.canRemove)
    }

    @Test
    fun singleUpcomingItemCannotMoveButCanBeRemoved() {
        val only = boundsForUpcoming(index = 1, currentIndex = 0, queueSize = 2)
        assertFalse(only.canMoveUp)
        assertFalse(only.canMoveDown)
        assertTrue(only.canRemove)
    }

    @Test
    fun nextFocusAfterRemoveSelectsSafeFallback() {
        // Removing middle upcoming keeps same index (next item slides in)
        assertEquals(2, nextFocusAfterRemove(removedIndex = 2, currentIndex = 0, oldSize = 4))
        // Removing last upcoming moves focus to previous remaining upcoming row
        assertEquals(2, nextFocusAfterRemove(removedIndex = 3, currentIndex = 0, oldSize = 4))
        // Removing the only upcoming item returns null so Close receives focus
        assertNull(nextFocusAfterRemove(removedIndex = 1, currentIndex = 0, oldSize = 2))
    }
}
