package com.music.bitchord.ui.player.layouts

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.poster.PosterLayout
import com.music.bitchord.ui.player.layouts.speaker.SpeakerLayout
import com.music.bitchord.ui.player.layouts.speaker.SpeakerSwap
import com.music.bitchord.ui.player.layouts.speaker.speakerColorHold
import com.music.bitchord.ui.player.layouts.tapedeck.TapeDeckLayout
import com.music.bitchord.ui.player.layouts.tapedeck.TapeDeckReloadBackdrop
import com.music.bitchord.ui.player.layouts.tapedeck.trimTapeDeckCaches
import com.music.bitchord.ui.player.layouts.vinyl.VinylLayout

/**
 * Shows [layout]. This file is the only place that knows every layout: each one is a folder of its own that
 * can be read, changed or removed without touching the others. The Default layout is drawn by the player itself.
 */
@Composable
internal fun NowPlayingLayoutHost(layout: NowPlayingLayout, args: LayoutPlayerArgs) {
    when (layout) {
        NowPlayingLayout.DEFAULT -> Unit
        NowPlayingLayout.VINYL -> VinylLayout(args)
        NowPlayingLayout.POSTER -> PosterLayout(args)
        NowPlayingLayout.TAPE_DECK -> TapeDeckLayout(args)
        NowPlayingLayout.SPEAKER -> SpeakerLayout(args)
    }
}

/** The colour of the player's text and buttons in [layout], on the way to [target], that of song [songKey]. */
internal fun layoutAccent(layout: NowPlayingLayout, target: Color, songKey: String): Color =
    // Both of these keep the old song's colour until their own song change is ready for the new one.
    if (layout == NowPlayingLayout.SPEAKER) speakerColorHold.ink(target, songKey)
    else TapeDeckReloadBackdrop.accent(target, songKey, tapeDeck = layout == NowPlayingLayout.TAPE_DECK)

/** How long [layout] takes to change that colour, in milliseconds. */
internal fun layoutAccentMs(layout: NowPlayingLayout): Int =
    if (layout == NowPlayingLayout.SPEAKER) SpeakerSwap.COLOR_MS else 240

/** Whether [layout] shows its lyrics as one line under the title, rather than as a large block. */
internal fun showsLyricsLine(layout: NowPlayingLayout): Boolean = layout != NowPlayingLayout.POSTER

/** Frees what the layouts keep drawn for later, when memory runs low. */
internal fun trimLayoutCaches() = trimTapeDeckCaches()
