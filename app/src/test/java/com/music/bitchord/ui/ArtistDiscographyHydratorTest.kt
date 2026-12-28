package com.music.bitchord.ui

import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.DetailPage
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.UiState
import com.music.bitchord.ui.navigation.ReleasePages
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** An artist's full song list has to arrive whichever tab its page is under. */
@OptIn(ExperimentalCoroutinesApi::class)
class ArtistDiscographyHydratorTest {
    private val pages = ReleasePages<DetailPage> { it.browseId }
    private val answer = CompletableDeferred<List<Song>>()
    private var cancelled = false

    private fun song(id: String) = Song(videoId = id, title = id, artist = "Artist", thumbnailUrl = null)

    private fun artist() = DetailPage(
        browseId = ARTIST,
        title = "Artist",
        subtitle = "",
        thumbnailUrl = null,
        songs = UiState.Success(listOf(song("top"))),
        type = BrowseType.ARTIST,
        sections = listOf(HomeShelf("Albums", listOf(ShelfItem("Album", "", null, null, "MPREb_album")))),
    )

    private fun songsOnPage() = (pages.first(ARTIST)?.songs as? UiState.Success)?.data?.map { it.videoId }

    private fun hydrating(check: (ArtistDiscographyHydrator) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val hydrator = ArtistDiscographyHydrator(backgroundScope, pages) { _, _, _ ->
            try {
                answer.await()
            } finally {
                cancelled = !answer.isCompleted
            }
        }
        pages.push(artist())
        hydrator.loadAll(ARTIST)
        assertEquals(setOf(ARTIST), hydrator.loading.value)
        check(hydrator)
    }

    @Test
    fun aLoadLandsOnAPageWaitingUnderAnotherTab() = hydrating { hydrator ->
        pages.park(HOME, from = 0, until = 1)
        answer.complete(listOf(song("top"), song("deep cut")))

        assertFalse(cancelled)
        assertTrue(hydrator.loading.value.isEmpty())
        assertEquals(listOf("top", "deep cut"), songsOnPage())
    }

    @Test
    fun aLoadStopsOnceNoTabHoldsThePage() = hydrating { hydrator ->
        pages.push(artist())
        pages.pop()
        assertFalse(cancelled)

        pages.park(HOME, from = 0, until = 1)
        pages.dropAllParked()
        assertTrue(cancelled)
        assertTrue(hydrator.loading.value.isEmpty())
    }

    private companion object {
        const val ARTIST = "UCartist"
        const val HOME = 0
    }
}
