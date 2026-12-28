package com.music.bitchord

import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.ui.navigation.AppNavigator
import com.music.bitchord.ui.navigation.AppRoute
import com.music.bitchord.ui.navigation.ReleasePages
import com.music.bitchord.ui.navigation.SearchTap
import com.music.bitchord.ui.navigation.searchTapFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The app's one back stack, with a list standing in for the view model's
 * release pages.
 *
 * The cases are the ones the old per-page flags got wrong: a page opened from
 * a route has to come back to that route, and a route opened over a page has
 * to come back to that page, however deep the two are interleaved.
 */
class AppNavigatorTest {
    private val releases = mutableListOf<String>()
    private lateinit var navigator: AppNavigator

    @Before
    fun setUp() {
        navigator = AppNavigator(
            detailDepth = { releases.size },
            popDetail = {
                if (releases.isEmpty()) {
                    false
                } else {
                    releases.removeAt(releases.lastIndex)
                    navigator.onDetailStackShrunk(releases.size)
                    true
                }
            },
            clearDetails = {
                releases.clear()
                navigator.onDetailStackShrunk(0)
            },
        )
    }

    @Test
    fun backUnwindsAPlaylistOpenedFromSpotifyUnderSettings() {
        navigator.push(AppRoute.Settings)
        navigator.push(AppRoute.AccountScrobbling)
        navigator.push(AppRoute.Spotify)
        releases += "spotify:playlist"
        releases += "artist"
        assertNull(navigator.visibleEntry())

        assertTrue(navigator.pop())
        assertEquals(listOf("spotify:playlist"), releases)
        assertNull(navigator.visibleRoute())
        assertTrue(navigator.pop())
        assertEquals(AppRoute.Spotify, navigator.visibleRoute())
        assertTrue(navigator.pop())
        assertEquals(AppRoute.AccountScrobbling, navigator.visibleRoute())
        assertTrue(navigator.pop())
        assertEquals(AppRoute.Settings, navigator.visibleRoute())
        assertTrue(navigator.pop())
        assertNull(navigator.visibleRoute())
        assertFalse(navigator.pop())
    }

    @Test
    fun settingsOverAReleaseComesBackToIt() {
        releases += "album"
        navigator.push(AppRoute.Settings)
        assertEquals(AppRoute.Settings, navigator.visibleRoute())
        // Already on screen: a second tap on the account button stays put.
        navigator.push(AppRoute.Settings)
        assertEquals(1, navigator.entries.size)

        assertTrue(navigator.pop())
        assertNull(navigator.visibleRoute())
        assertEquals(listOf("album"), releases)
        assertTrue(navigator.pop())
        assertTrue(releases.isEmpty())
    }

    @Test
    fun aReleaseRemovedUnderARouteDoesNotHideTheNextOne() {
        releases += "playlist"
        navigator.push(AppRoute.History)
        // Deleted from under the route, not popped.
        releases.clear()
        navigator.onDetailStackShrunk(0)

        releases += "album"
        assertNull(navigator.visibleRoute())
        assertTrue(navigator.pop())
        assertEquals(AppRoute.History, navigator.visibleRoute())
    }

    @Test
    fun pushAllStartsFromWhicheverRouteIsShowing() {
        navigator.push(AppRoute.Settings)
        navigator.pushAll(AppRoute.Settings, AppRoute.ListenTogether)
        assertEquals(listOf(AppRoute.Settings, AppRoute.ListenTogether), navigator.entries.map { it.route })
        navigator.pushAll(AppRoute.Settings, AppRoute.ListenTogether)
        assertEquals(2, navigator.entries.size)
    }

    @Test
    fun clearAndResetLeaveNothingBehind() {
        navigator.push(AppRoute.Spotify)
        releases += "spotify:playlist"
        navigator.clear()
        assertTrue(navigator.entries.isEmpty())
        assertTrue(releases.isEmpty())
        assertFalse(navigator.pop())

        releases += "album"
        navigator.reset(AppRoute.Settings, AppRoute.ListenTogether)
        assertTrue(releases.isEmpty())
        assertEquals(AppRoute.ListenTogether, navigator.visibleRoute())
    }

    @Test
    fun showAllIsARouteLikeAnyOther() {
        navigator.push(AppRoute.LibraryShowAll(HomeShelf("Playlists", emptyList())))
        assertTrue(navigator.visibleRoute() is AppRoute.LibraryShowAll)
        releases += "playlist"
        assertTrue(navigator.pop())
        assertTrue(navigator.visibleRoute() is AppRoute.LibraryShowAll)
    }

    /** A navigator over real [ReleasePages], wired as the view model wires it. */
    private class Tabs {
        val pages = ReleasePages<String> { it }
        val navigator: AppNavigator = AppNavigator(
            detailDepth = { pages.open.value.size },
            popDetail = { pages.pop().also { shrunk() } },
            clearDetails = { pages.clear(); shrunk() },
            parkDetails = pages::park,
            restoreDetails = pages::restore,
            dropParkedDetails = { tab -> if (tab == null) pages.dropAllParked() else pages.dropParked(tab) },
        )
        val open get() = pages.open.value

        private fun shrunk() = navigator.onDetailStackShrunk(pages.open.value.size)
    }

    @Test
    fun aTabComesBackAsItWasLeft() = with(Tabs()) {
        pages.push("artist")
        navigator.push(AppRoute.History)
        pages.push("album")

        assertEquals(LIBRARY, navigator.switchTab(HOME, LIBRARY))
        assertTrue(open.isEmpty())
        assertTrue(navigator.entries.isEmpty())
        assertFalse(navigator.pop())
        pages.push("playlist")

        navigator.switchTab(LIBRARY, HOME)
        assertEquals(listOf("artist", "album"), open)
        assertNull(navigator.visibleRoute())
        assertTrue(navigator.pop())
        assertEquals(AppRoute.History, navigator.visibleRoute())
        assertTrue(navigator.pop())
        assertEquals(listOf("artist"), open)

        navigator.switchTab(HOME, LIBRARY)
        assertEquals(listOf("playlist"), open)
    }

    @Test
    fun aParkedRouteKeepsItsIdentity() = with(Tabs()) {
        navigator.push(AppRoute.Replay)
        val id = navigator.entries.single().id
        navigator.switchTab(HOME, LIBRARY)
        assertEquals(listOf(id), navigator.allEntries.map { it.id })
        assertFalse(AppRoute.Replay in navigator)
        navigator.switchTab(LIBRARY, HOME)
        assertEquals(id, navigator.entries.single().id)
    }

    @Test
    fun settingsAndWhatItOpenedCloseWithTheTab() = with(Tabs()) {
        pages.push("album")
        navigator.push(AppRoute.Settings)
        navigator.push(AppRoute.Spotify)
        pages.push("spotify:playlist")

        navigator.switchTab(HOME, LIBRARY)
        navigator.switchTab(LIBRARY, HOME)
        assertEquals(listOf("album"), open)
        assertTrue(navigator.entries.isEmpty())
    }

    @Test
    fun freshEmptiesOnlyTheTabItOpens() = with(Tabs()) {
        navigator.push(AppRoute.Explore)
        pages.push("album")
        navigator.switchTab(HOME, SEARCH)
        pages.push("artist")

        navigator.switchTab(SEARCH, HOME, fresh = true)
        assertTrue(open.isEmpty())
        assertTrue(navigator.entries.isEmpty())
        navigator.switchTab(HOME, SEARCH)
        assertEquals(listOf("artist"), open)
    }

    @Test
    fun tappingTheSameTabAgainClearsItAlone() = with(Tabs()) {
        pages.push("album")
        navigator.switchTab(HOME, LIBRARY)
        pages.push("playlist")
        navigator.push(AppRoute.History)

        assertEquals(LIBRARY, navigator.switchTab(LIBRARY, LIBRARY, fresh = true))
        assertTrue(open.isEmpty())
        assertTrue(navigator.entries.isEmpty())
        navigator.switchTab(LIBRARY, HOME)
        assertEquals(listOf("album"), open)
    }

    @Test
    fun forgettingTrailsLeavesWhatIsOnScreenUntilItIsLeft() = with(Tabs()) {
        pages.push("album")
        navigator.push(AppRoute.History)
        navigator.switchTab(HOME, LIBRARY)
        pages.push("playlist")

        navigator.forgetTrails()
        assertEquals(listOf("playlist"), open)
        navigator.switchTab(LIBRARY, HOME)
        assertTrue(open.isEmpty())
        assertTrue(navigator.entries.isEmpty())
        // The page the last listener had open is not come back to either.
        navigator.switchTab(HOME, LIBRARY)
        assertTrue(open.isEmpty())
    }

    @Test
    fun trailsAreKeptAgainOnceTheOldPagesAreClosed() = with(Tabs()) {
        pages.push("playlist")
        navigator.forgetTrails()
        assertTrue(navigator.pop())
        pages.push("album")

        navigator.switchTab(LIBRARY, HOME)
        navigator.switchTab(HOME, LIBRARY)
        assertEquals(listOf("album"), open)
    }

    @Test
    fun whatIsOpenedAfterTheChangeIsKeptWithoutTheOldPagesBeneathIt() = with(Tabs()) {
        navigator.push(AppRoute.History)
        pages.push("old album")
        navigator.forgetTrails()
        pages.push("artist")
        navigator.push(AppRoute.Replay)
        pages.push("album")

        navigator.switchTab(HOME, LIBRARY)
        navigator.switchTab(LIBRARY, HOME)
        assertEquals(listOf("artist", "album"), open)
        assertEquals(listOf<AppRoute>(AppRoute.Replay), navigator.entries.map { it.route })

        // Back steps through what is left in the order it was opened.
        assertNull(navigator.visibleRoute())
        assertTrue(navigator.pop())
        assertEquals(AppRoute.Replay, navigator.visibleRoute())
        assertTrue(navigator.pop())
        assertNull(navigator.visibleRoute())
        assertEquals(listOf("artist"), open)
        assertTrue(navigator.pop())
        assertFalse(navigator.pop())
    }

    @Test
    fun anOldPageClosedOrDeletedIsNotCountedAgainstTheNewOnes() = with(Tabs()) {
        pages.push("old playlist")
        pages.push("old album")
        navigator.forgetTrails()
        assertTrue(navigator.pop())
        pages.push("artist")
        navigator.push(AppRoute.History)
        pages.push("album")
        pages.remove("old playlist", navigator::onPageRemoved)

        navigator.switchTab(HOME, LIBRARY)
        navigator.switchTab(LIBRARY, HOME)
        assertEquals(listOf("artist", "album"), open)
        assertTrue(navigator.pop())
        assertEquals(AppRoute.History, navigator.visibleRoute())
    }

    @Test
    fun settingsOpenDuringTheChangeStillClosesWithTheTab() = with(Tabs()) {
        pages.push("old album")
        navigator.push(AppRoute.Settings)
        navigator.forgetTrails()
        assertEquals(AppRoute.Settings, navigator.visibleRoute())
        navigator.push(AppRoute.Spotify)
        pages.push("spotify:playlist")

        navigator.switchTab(HOME, LIBRARY)
        navigator.switchTab(LIBRARY, HOME)
        assertTrue(open.isEmpty())
        assertTrue(navigator.entries.isEmpty())
    }

    @Test
    fun aPageDeletedBeneathARouteLeavesTheAlbumOverItOnTop() = with(Tabs()) {
        pages.push("playlist")
        navigator.push(AppRoute.History)
        pages.push("album")
        navigator.switchTab(HOME, LIBRARY)
        pages.remove("playlist", navigator::onPageRemoved)

        navigator.switchTab(LIBRARY, HOME)
        assertEquals(listOf("album"), open)
        assertNull(navigator.visibleRoute())
        assertTrue(navigator.pop())
        assertEquals(AppRoute.History, navigator.visibleRoute())

        // The same on the tab that is on screen.
        navigator.clear()
        pages.push("playlist")
        navigator.push(AppRoute.History)
        pages.push("album")
        pages.remove("playlist", navigator::onPageRemoved)
        assertNull(navigator.visibleRoute())
        assertTrue(navigator.pop())
        assertEquals(AppRoute.History, navigator.visibleRoute())
    }

    @Test
    fun searchKeepsItsResultsUntilTappedAgainOnThem() {
        // Arriving from another tab.
        assertEquals(SearchTap.FOCUS, searchTapFor(false, wasAtRoot = true, landsAtRoot = true, queryBlank = true))
        assertEquals(SearchTap.KEEP, searchTapFor(false, wasAtRoot = false, landsAtRoot = true, queryBlank = false))
        assertEquals(SearchTap.KEEP, searchTapFor(false, wasAtRoot = true, landsAtRoot = false, queryBlank = true))
        // Tapped while already there.
        assertEquals(SearchTap.KEEP, searchTapFor(true, wasAtRoot = false, landsAtRoot = true, queryBlank = false))
        assertEquals(SearchTap.CLEAR_AND_FOCUS, searchTapFor(true, wasAtRoot = true, landsAtRoot = true, queryBlank = false))
        assertEquals(SearchTap.CLEAR_AND_FOCUS, searchTapFor(true, wasAtRoot = true, landsAtRoot = true, queryBlank = true))
    }

    private companion object {
        const val HOME = 0
        const val LIBRARY = 1
        const val SEARCH = 3
    }
}
