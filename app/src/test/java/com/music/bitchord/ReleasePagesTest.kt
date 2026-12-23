package com.music.bitchord

import com.music.bitchord.ui.navigation.ReleasePages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pages set aside under a tab have to stay as live as the ones on screen. */
class ReleasePagesTest {
    private data class Page(val id: String, val rows: Int = 0)

    private val pages = ReleasePages<Page> { it.id }

    private fun open() = pages.open.value.map { it.id }

    @Test
    fun aParkedTrailComesBackInOrder() {
        pages.push(Page("artist"))
        pages.push(Page("album"))
        pages.park(HOME, keep = 2)
        assertTrue(open().isEmpty())
        assertEquals(setOf("artist", "album"), pages.ids())

        pages.restore(HOME)
        assertEquals(listOf("artist", "album"), open())
        pages.restore(HOME)
        assertTrue(open().isEmpty())
    }

    @Test
    fun parkingKeepsOnlyTheLowestPages() {
        pages.push(Page("artist"))
        pages.push(Page("under settings"))
        pages.park(HOME, keep = 1)
        pages.restore(HOME)
        assertEquals(listOf("artist"), open())
    }

    @Test
    fun aListingThatLandsReachesAParkedPage() {
        pages.push(Page("album"))
        pages.park(HOME, keep = 1)
        pages.push(Page("album"))
        pages.edit { if (it.id == "album") it.copy(rows = 12) else it }
        assertEquals(12, pages.open.value.single().rows)

        pages.restore(HOME)
        assertEquals(12, pages.open.value.single().rows)
    }

    @Test
    fun lookupsPreferTheOpenTrailThenAParkedOne() {
        pages.push(Page("album", rows = 1))
        pages.push(Page("album", rows = 2))
        pages.park(HOME, keep = 2)
        assertEquals(1, pages.first("album")?.rows)
        assertEquals(2, pages.last("album")?.rows)

        pages.push(Page("album", rows = 3))
        assertEquals(3, pages.first("album")?.rows)
        assertEquals(3, pages.last("album")?.rows)
        assertNull(pages.first("artist"))
        assertFalse("artist" in pages)
    }

    @Test
    fun replaceLastTouchesOnlyTheCopyLastAnswersWith() {
        pages.push(Page("album", rows = 1))
        pages.push(Page("album", rows = 2))
        pages.park(HOME, keep = 2)
        pages.replaceLast("album", Page("album", rows = 9))
        pages.restore(HOME)
        assertEquals(listOf(1, 9), pages.open.value.map { it.rows })
    }

    @Test
    fun removingSaysWhereEveryCopyWasHighestFirst() {
        listOf("playlist", "artist", "playlist").forEach { pages.push(Page(it)) }
        pages.park(HOME, keep = 3)
        listOf("artist", "playlist").forEach { pages.push(Page(it)) }

        val removed = mutableListOf<Pair<Int?, Int>>()
        pages.remove("playlist") { tab, index -> removed += tab to index }

        assertEquals(listOf(null to 1, HOME to 2, HOME to 0), removed)
        assertEquals(listOf("artist"), open())
        pages.restore(HOME)
        assertEquals(listOf("artist"), open())
    }

    @Test
    fun droppedTrailsAreGone() {
        pages.push(Page("album"))
        pages.park(HOME, keep = 1)
        pages.push(Page("playlist"))
        pages.park(LIBRARY, keep = 1)

        pages.dropParked(HOME)
        assertEquals(setOf("playlist"), pages.ids())
        pages.dropAllParked()
        assertTrue(pages.ids().isEmpty())
        assertFalse(pages.pop())
    }

    private companion object {
        const val HOME = 0
        const val LIBRARY = 1
    }
}
