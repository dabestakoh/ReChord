package com.music.bitchord.data

import com.music.bitchord.data.model.HomeSections
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class HomeSectionsTest {
    @Test
    fun homePromotesRecentsAndQuickPicksAndHidesOnlyTheDefaultShelves() {
        val titles = listOf("Albums", "Top songs", "Quick picks", "Trending", "Recents", "Trending community playlists")
        val items = listOf(ShelfItem("One", "", null, "1", null), ShelfItem("Two", "", null, "2", null))
        val feed = titles.map { HomeShelf(it, items) }
        assertEquals(
            listOf("Recents", "Quick picks", "Albums", "Trending community playlists"),
            HomeSections.arrange(feed, emptyMap()).map { it.title },
        )
        val overrides = mapOf(HomeSections.RECENTS to false, HomeSections.TRENDING to true)
        assertEquals(
            listOf("Quick picks", "Albums", "Trending", "Trending community playlists"),
            HomeSections.arrange(feed, overrides).map { it.title },
        )
    }

    @Test
    fun homeFiltersRetiredShelvesAndOrdersDiscoveryBeforeLibrary() {
        val titles = listOf(
            "From the community", "Listen again", "TOMORROW X TOGETHER - PERFECT STORM",
            "Albums & singles", "Music videos", "New music videos", "Fresh finds, old favorites",
            "Your daily discover", "Mixed for you", "From your library",
        )
        val feed = titles.map { HomeShelf(it, emptyList()) }
        assertEquals(
            listOf("Mixed for you", "Your daily discover", "Fresh finds, old favorites", "Listen again", "From your library", "From the community"),
            HomeSections.arrange(feed, emptyMap()).map { it.title },
        )
    }

    @Test
    fun localizedKnownShelvesAndBrowseEndpointsKeepTheirVisibilityId() {
        assertEquals(HomeSections.QUICK_PICKS, HomeSections.key(HomeShelf("Lựa chọn nhanh", emptyList())))
        val shelf = HomeShelf("Albums", emptyList(), moreBrowseId = "browse")
        val hidden = mapOf(HomeSections.key(shelf) to false)
        assertFalse(HomeSections.visible(HomeSections.key(shelf.copy(title = "Álbumes")), hidden))
    }

    @Test
    fun homeFiltersSpecificArtistsAndAlbumsAndKeepsDynamicCategories() {
        val tracks = listOf(
            ShelfItem("First track", "Avril Lavigne", null, "1", null, albumTitle = "Let Go"),
            ShelfItem("Second track", "Avril Lavigne", null, "2", null, albumTitle = "Let Go"),
        )
        val artist = HomeShelf("Avril Lavigne", tracks)
        val channel = HomeShelf("Skate Avenue PH", tracks, subjectBrowseId = "UCchannel")
        val album = HomeShelf("Let Go", tracks)
        val linkedAlbum = HomeShelf("Under My Skin", tracks, subjectBrowseId = "MPREb_album")
        val categories = listOf("Forgotten Favorites", "Featured Playlist", "Mixed for You", "A new general shelf")
        val general = categories.map { HomeShelf(it, tracks) }
        val feed = listOf(artist, channel, album, linkedAlbum) + general

        assertEquals(
            listOf("Mixed for You", "Forgotten Favorites", "Featured Playlist", "A new general shelf"),
            HomeSections.arrange(feed, emptyMap()).map { it.title },
        )
        assertFalse(HomeSections.retainLegacyLabel("feed:avril lavigne", "Avril Lavigne"))
        assertEquals(true, HomeSections.retainLegacyLabel("feed:featured playlist", "Featured Playlist"))
    }

    @Test
    fun radioShortcutSitsBelowExploreAndHonorsVisibilityOverrides() {
        val exploreIdx = HomeSections.shelves.indexOf(HomeSections.EXPLORE)
        val radioIdx = HomeSections.shelves.indexOf(HomeSections.RADIO)
        assertEquals(exploreIdx + 1, radioIdx)
        assertEquals(true, HomeSections.visible(HomeSections.RADIO, emptyMap()))
        assertFalse(HomeSections.visible(HomeSections.RADIO, mapOf(HomeSections.RADIO to false)))
    }

    @Test
    fun normalizeOrderDeduplicatesDropsUnknownAndAppendsMissingDefaults() {
        val saved = listOf(HomeSections.SPEED_DIAL, "stale-key", HomeSections.SPEED_DIAL, HomeSections.QUICK_PICKS)
        val normalized = HomeSections.normalizeOrder(saved)
        assertEquals(HomeSections.SPEED_DIAL, normalized[0])
        assertEquals(HomeSections.QUICK_PICKS, normalized[1])
        assertEquals(HomeSections.DEFAULT_ORDER.size, normalized.size)
        assertEquals(HomeSections.DEFAULT_ORDER.toSet(), normalized.toSet())
    }

    @Test
    fun moreFeedsMasterToggleHidesUnpinnedDynamicShelvesWithoutHidingPinned() {
        val overrides = mapOf(HomeSections.MORE_FEEDS to false)
        assertFalse(HomeSections.visible("feed:some random carousel", overrides))
        assertFalse(HomeSections.visible(HomeSections.LISTEN_AGAIN, overrides))
        assertEquals(true, HomeSections.visible(HomeSections.RECENTS, overrides))
        assertEquals(true, HomeSections.visible(HomeSections.QUICK_PICKS, overrides))
        // Explicit per-shelf override wins over master toggle.
        assertEquals(true, HomeSections.visible("feed:some random carousel", overrides + ("feed:some random carousel" to true)))
    }

    @Test
    fun recurringEditorialTitlesNormalizeWithoutVolatileMoreParams() {
        val shelf = HomeShelf("Your daily discover", emptyList(), moreBrowseId = "FEmusic_discover", moreParams = "volatile-123")
        assertEquals(HomeSections.DAILY_DISCOVER, HomeSections.key(shelf))
        assertEquals(
            HomeSections.DAILY_DISCOVER,
            HomeSections.key(shelf.copy(moreParams = "volatile-999")),
        )
        assertEquals(
            HomeSections.SPEED_DIAL,
            HomeSections.YTM_CLASSIC_ORDER.first(),
        )
    }
}
