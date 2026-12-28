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
}
