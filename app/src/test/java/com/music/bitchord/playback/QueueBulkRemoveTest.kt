package com.music.bitchord.playback

import com.music.bitchord.data.model.QueueEntryIdentity
import com.music.bitchord.data.model.QueueTier
import com.music.bitchord.playback.queue.QueueRemovalCandidate
import com.music.bitchord.playback.queue.resolveQueueEntryIndices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueBulkRemoveTest {

    private fun candidate(
        id: String,
        entryId: String? = "e_$id",
        tier: QueueTier = QueueTier.CONTEXT,
        canonicalIndex: Int? = null,
        cycleId: Long? = null,
    ) = QueueRemovalCandidate(
        mediaId = id,
        queueEntryId = entryId,
        queueTier = tier,
        canonicalIndex = canonicalIndex,
        contextCycleId = cycleId,
    )

    @Test
    fun flatContextQueueResolvesUpcomingContextSelections() {
        val items = listOf(
            candidate("now", tier = QueueTier.CONTEXT),
            candidate("c1", tier = QueueTier.CONTEXT),
            candidate("c2", tier = QueueTier.CONTEXT),
            candidate("c3", tier = QueueTier.CONTEXT),
        )
        val identities = listOf(
            QueueEntryIdentity("c3", "e_c3", 0),
            QueueEntryIdentity("c1", "e_c1", 0),
        )

        val resolved = resolveQueueEntryIndices(
            items = items,
            currentIndex = 0,
            identities = identities,
            window = null,
        )

        assertEquals(listOf(1, 3), resolved)
    }

    @Test
    fun flatQueueResolvesMixedTiersIncludingHistoryAndAutoplay() {
        val items = listOf(
            candidate("hist", tier = QueueTier.CONTEXT),
            candidate("now", tier = QueueTier.CONTEXT),
            candidate("user", tier = QueueTier.USER_QUEUE),
            candidate("ctx", tier = QueueTier.CONTEXT),
            candidate("append", tier = QueueTier.APPEND_QUEUE),
            candidate("auto", tier = QueueTier.AUTOPLAY),
        )
        val identities = listOf(
            QueueEntryIdentity("hist", "e_hist", 0),
            QueueEntryIdentity("user", "e_user", 0),
            QueueEntryIdentity("ctx", "e_ctx", 0),
            QueueEntryIdentity("append", "e_append", 0),
            QueueEntryIdentity("auto", "e_auto", 0),
        )

        val resolved = resolveQueueEntryIndices(
            items = items,
            currentIndex = 1,
            identities = identities,
            window = null,
        )

        assertEquals(listOf(0, 2, 3, 4, 5), resolved)
    }

    @Test
    fun boundedContextExcludesValidUpcomingContextAndSkipsUnexcludableRows() {
        val window = QueueWindow(canonicalSize = 4, shuffleSeed = 1L).startAt(canonicalIndex = 0, shuffle = false)
        val cycle = window.cycleId
        val items = listOf(
            candidate("now", tier = QueueTier.CONTEXT, canonicalIndex = 0, cycleId = cycle),
            candidate("valid1", tier = QueueTier.CONTEXT, canonicalIndex = 1, cycleId = cycle),
            candidate("missingMeta", tier = QueueTier.CONTEXT, canonicalIndex = null, cycleId = null),
            candidate("staleCycle", tier = QueueTier.CONTEXT, canonicalIndex = 2, cycleId = cycle - 1L),
            candidate("valid3", tier = QueueTier.CONTEXT, canonicalIndex = 3, cycleId = cycle),
            candidate("user", tier = QueueTier.USER_QUEUE),
        )
        val identities = listOf(
            QueueEntryIdentity("valid1", "e_valid1", 0),
            QueueEntryIdentity("missingMeta", "e_missingMeta", 0),
            QueueEntryIdentity("staleCycle", "e_staleCycle", 0),
            QueueEntryIdentity("valid3", "e_valid3", 0),
            QueueEntryIdentity("user", "e_user", 0),
        )

        val resolved = resolveQueueEntryIndices(
            items = items,
            currentIndex = 0,
            identities = identities,
            window = window,
        )

        assertEquals(listOf(1, 4, 5), resolved)
        val upcomingCanonical = window.upcoming(count = 10).map { it.canonicalIndex }
        assertFalse(1 in upcomingCanonical)
        assertFalse(3 in upcomingCanonical)
        assertTrue(2 in upcomingCanonical)
    }

    @Test
    fun duplicateMediaIdsMatchOccurrenceAndDeduplicateRequests() {
        val items = listOf(
            candidate("now", entryId = null, tier = QueueTier.CONTEXT),
            candidate("dup", entryId = null, tier = QueueTier.CONTEXT),
            candidate("dup", entryId = null, tier = QueueTier.CONTEXT),
        )
        val identities = listOf(
            QueueEntryIdentity("dup", null, 1),
            QueueEntryIdentity("dup", null, 1),
        )

        val resolved = resolveQueueEntryIndices(
            items = items,
            currentIndex = 0,
            identities = identities,
            window = null,
        )

        assertEquals(listOf(2), resolved)
    }
}
