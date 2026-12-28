package com.music.bitchord

import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.ui.viewmodel.filterBlockedHomeShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BlockedHomeShelfFilterTest {

    @Test
    fun emptyBlockedSetReturnsShelfUnchanged() {
        val shelf = HomeShelf(
            title = "Quick picks",
            items = listOf(ShelfItem("Track 1", "Artist A", null, "v1", null)),
        )
        assertEquals(shelf, filterBlockedHomeShelf(shelf, emptySet()))
    }

    @Test
    fun filtersBlockedArtistTracksCollabsAndArtistCards() {
        val keep = ShelfItem("Good Song", "Good Artist • 1M plays", null, "v1", null)
        val blockedTrack = ShelfItem("Bad Song", "Blocked Artist • 2M plays", null, "v2", null)
        val blockedCollab = ShelfItem("Collab", "Good Artist & Blocked Artist", null, "v3", null)
        val blockedArtistCard = ShelfItem("Blocked Artist", "1.2M subscribers", null, null, "UC12345")
        val keepArtistCard = ShelfItem("Good Artist", "500K subscribers", null, null, "UC99999")
        val playlistCard = ShelfItem("My Mix", "Good Artist, Blocked Artist", null, null, "VLPL12345")
        val compoundTrack = ShelfItem("Sound of Silence", "Simon & Garfunkel • 5M plays", null, "v4", null)

        val shelf = HomeShelf(
            title = "Quick picks",
            items = listOf(keep, blockedTrack, blockedCollab, blockedArtistCard, keepArtistCard, playlistCard, compoundTrack),
        )
        val filtered = filterBlockedHomeShelf(shelf, setOf("blocked artist", "simon garfunkel"))!!
        assertEquals(listOf("Good Song", "Good Artist", "My Mix"), filtered.items.map { it.title })
    }

    @Test
    fun dropsShelfWhenAllItemsBlockedOrSubjectArtistBlocked() {
        val allBlocked = HomeShelf(
            title = "More from Blocked Artist",
            items = listOf(ShelfItem("Song 1", "Blocked Artist", null, "v1", null)),
        )
        assertNull(filterBlockedHomeShelf(allBlocked, setOf("blocked artist")))

        val subjectShelf = HomeShelf(
            title = "Blocked Artist",
            items = listOf(ShelfItem("Related", "Other Artist", null, "v2", null)),
            subjectBrowseId = "UC12345",
        )
        assertNull(filterBlockedHomeShelf(subjectShelf, setOf("blocked artist")))
    }
}
