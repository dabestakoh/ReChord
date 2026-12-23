package com.music.bitchord.ui.player.layouts

import androidx.compose.ui.graphics.Color
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.ui.player.PlayerPane
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.speaker.speakerMoves
import com.music.bitchord.ui.player.layouts.tapedeck.reelsTurn
import com.music.bitchord.ui.player.layouts.vinyl.recordTurns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutBehaviourTest {
    private fun song(id: String) = Song(videoId = id, title = id, artist = "Artist", thumbnailUrl = null, fromAutoplay = false)

    private fun args(
        isPlaying: Boolean = false,
        playRequested: Boolean = isPlaying,
        canSeek: Boolean = true,
        previous: Song? = null,
        next: Song? = null,
    ) = LayoutPlayerArgs(
        song = song("now"), previousSong = previous, nextSong = next, durationMs = 1000L, artwork = null,
        isPlaying = isPlaying, playRequested = playRequested, isLoading = false, liked = false,
        previousEnabled = true, nextEnabled = true, onFavorite = {}, onPrevious = {}, onPlayPause = {},
        onNext = {}, onMenu = {}, canSeek = canSeek, shown = { 0f }, onScrub = {}, onScrubFinished = {},
        onScrubCanceled = {}, reduceAnimation = false, coverAccent = Color.Red, statusScrimAlpha = 0f,
        pane = PlayerPane.Main, lyricsPane = {}, queuePane = {}, lyrics = {}, volume = null, quality = {},
        actions = {}, onOpenPicker = null,
    )

    @Test
    fun theReelsOnlyTurnWhileTheSongIsHeard() {
        assertTrue(reelsTurn(args(isPlaying = true)))
        assertFalse("Buffering, or past the last song", reelsTurn(args(isPlaying = false, playRequested = true)))
    }

    @Test
    fun aRecordAndASpeakerKeepGoingWhilePlayIsPressed() {
        val buffering = args(isPlaying = false, playRequested = true)
        assertTrue(recordTurns(buffering))
        assertTrue(speakerMoves(buffering))
        assertFalse(recordTurns(args(isPlaying = false)))
    }

    @Test
    fun onlyThePosterShowsItsLyricsLarge() {
        val large = NowPlayingLayout.entries.filterNot(::showsLyricsLine)
        assertEquals(listOf(NowPlayingLayout.POSTER), large)
    }

    @Test
    fun theArtworkSeeksOnlyWhenItMay() {
        assertNotNull(args().scrubWhen(active = true))
        assertNull("Another pane is open", args().scrubWhen(active = false))
        assertNull("Seeking is not allowed", args(canSeek = false).scrubWhen(active = true))
    }

    @Test
    fun neighboursSitEitherSideOfTheSong() {
        assertEquals(listOf(0), args().tracks().map { it.first })
        val all = args(previous = song("before"), next = song("after")).tracks()
        assertEquals(listOf(-1 to "before", 0 to "now", 1 to "after"), all.map { (slot, song) -> slot to song.videoId })
    }
}
