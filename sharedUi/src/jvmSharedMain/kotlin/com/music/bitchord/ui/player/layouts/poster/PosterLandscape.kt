/*
 * Vinyl (black) and Poster skin concepts inspired by Mochy Music by @realidkroo
 * (https://github.com/realidkroo/Mochy-Music, GPL-3.0).
 * Licensed under the GNU General Public License v3.0 (see LICENSE and NOTICE).
 */
package com.music.bitchord.ui.player.layouts.poster

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.music.bitchord.ui.player.layouts.common.LandscapeControls
import com.music.bitchord.ui.player.layouts.common.LandscapeSizes
import com.music.bitchord.ui.player.layouts.common.LandscapeSplit
import com.music.bitchord.ui.player.layouts.common.LandscapeStageVideo
import com.music.bitchord.ui.player.layouts.common.LandscapeTitle
import com.music.bitchord.ui.player.layouts.common.LayoutInsets
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.common.LayoutTransport
import com.music.bitchord.ui.player.layouts.common.swipeIdentity
import com.music.bitchord.ui.player.layouts.common.titleOpacity
import com.music.bitchord.ui.player.layouts.common.trackSwipeAndHold

/** The cover down one side with its rim upright; the title, large lyrics and controls on the other. */
@Composable
internal fun BoxWithConstraintsScope.PosterLandscape(
    args: LayoutPlayerArgs,
    poster: PosterState,
    transport: LayoutTransport,
    insets: LayoutInsets,
    onTitlePlaced: (LayoutCoordinates) -> Unit,
) {
    val swipe = poster.swipe
    val sizes = LandscapeSizes(maxWidth, maxHeight)
    var seekExpand by remember { mutableFloatStateOf(0f) }
    LandscapeSplit(
        args, sizes,
        controlsTop = 24.dp,
        stage = {
            if (args.showingVideo) LandscapeStageVideo(args, swipe, POSTER_STRIDE)
            else PosterSideStage(args, poster, insets) { seekExpand = it }
        },
    ) { active ->
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(sizes.spacing)) {
            LandscapeTitle(
                args, sizes, args.song, Modifier.onGloballyPositioned(onTitlePlaced),
                blendCredits = !args.reduceAnimation,
            ) {
                swipe.titleOpacity(args.song)
            }
            // The lyrics move over for the seek bar as it widens.
            val seekRoom = if (args.showingVideo) 0.dp
            else (seekExpand.coerceAtLeast(0f) * if (sizes.narrow) 6f else 10f).dp
            Box(
                Modifier.fillMaxWidth().weight(1f).clipToBounds().padding(start = seekRoom)
                    .graphicsLayer { alpha = swipe.titleOpacity(args.song) },
                contentAlignment = Alignment.CenterStart,
            ) { if (active) key(args.song.swipeIdentity) { args.lyrics() } }
            LandscapeControls(args, sizes, transport)
        }
    }
}

@Composable
private fun PosterSideStage(
    args: LayoutPlayerArgs,
    poster: PosterState,
    insets: LayoutInsets,
    onSeekExpand: (Float) -> Unit,
) {
    val direction = LocalLayoutDirection.current
    val leftBleed = if (args.preview || direction == LayoutDirection.Rtl) 0
    else insets.leftOutside(LocalDensity.current, direction)
    if (args.onMainPane && poster.rim.leftBleed != leftBleed) {
        SideEffect { poster.rim.leftBleed = leftBleed }
    }
    Box(
        Modifier.fillMaxSize().trackSwipeAndHold(args, poster.swipe, POSTER_STRIDE),
    ) {
        PosterArtworkSideways(
            shown = args.shown,
            modifier = Modifier.fillMaxSize()
                .onGloballyPositioned { if (args.onMainPane) poster.anchor.reportArtwork(it) },
            leftBleed = leftBleed,
            onScrub = args.scrubWhen(args.onMainPane),
            onFinish = args.onScrubFinished,
            onCancel = args.onScrubCanceled,
            durationMs = args.durationMs,
            reduced = args.reduceAnimation,
            trackKey = args.song.swipeIdentity,
            isPlaying = args.isPlaying,
            onSeekExpand = onSeekExpand,
            visualizer = poster.visualizerOn,
            visualizerLevels = { poster.visualizer.bands },
            visualizerTick = { poster.visualizer.tick },
            transitionWindow = poster.autoMix.transitionWindow,
            mixPulse = poster.autoMix.mixPulse,
        ) { PosterCovers(args, poster, front = args.onMainPane) }
    }
}
