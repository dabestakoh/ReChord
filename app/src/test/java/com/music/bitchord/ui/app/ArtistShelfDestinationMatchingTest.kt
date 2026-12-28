package com.music.bitchord.ui.app

import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.ui.navigation.AppDestination
import com.music.bitchord.ui.navigation.AppRoute
import com.music.bitchord.ui.navigation.RouteEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArtistShelfDestinationMatchingTest {

    @Test
    fun matchingArtistShelfEntry_returnsEntryOnlyForMatchingArtistRelease() {
        val albumsShelf = HomeShelf(title = "Albums", items = emptyList())
        val entry = RouteEntry(
            id = 42L,
            route = AppRoute.ArtistShelf(browseId = "local:artist:daft", shelf = albumsShelf),
            detailDepth = 1,
        )

        // Entering Artist slot matches its own ArtistShelf entry.
        assertEquals(
            entry,
            matchingArtistShelfEntry(
                destination = AppDestination.Release(browseId = "local:artist:daft", depth = 1),
                visibleEntry = entry,
            ),
        )

        // Exiting Album slot during Back transition must NOT attach to the Artist's LazyGridState.
        assertNull(
            matchingArtistShelfEntry(
                destination = AppDestination.Release(browseId = "local:album:ram", depth = 2),
                visibleEntry = entry,
            ),
        )

        // Same Artist at a different stack depth (Artist -> Album -> Artist) must NOT share state.
        assertNull(
            matchingArtistShelfEntry(
                destination = AppDestination.Release(browseId = "local:artist:daft", depth = 3),
                visibleEntry = entry,
            ),
        )

        // Non-Release destinations never match an ArtistShelf.
        assertNull(
            matchingArtistShelfEntry(
                destination = AppDestination.Tab(index = 0),
                visibleEntry = entry,
            ),
        )
    }

    @Test
    fun anArtistOpenDeeperInAnotherTabStillShowsItsShelfOnThisOne() {
        val entry = RouteEntry(
            id = 42L,
            route = AppRoute.ArtistShelf("artist", HomeShelf(title = "Albums", items = emptyList())),
            detailDepth = 1,
        )
        val shownAs = AppDestination.Release(browseId = "artist", depth = 2)
        val target = AppDestination.Release(browseId = "artist", depth = 1)

        assertEquals(entry, matchingArtistShelfEntry(shownAs.withDepthOf(target), entry))

        val leaving = AppDestination.Release(browseId = "album", depth = 2)
        assertEquals(2, leaving.withDepthOf(target).depth)
        assertNull(matchingArtistShelfEntry(leaving.withDepthOf(target), entry))
    }
}
