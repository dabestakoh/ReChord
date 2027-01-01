/*
 * Vinyl (black) and Poster skin concepts inspired by Mochy Music by @realidkroo
 * (https://github.com/realidkroo/Mochy-Music, GPL-3.0).
 * Licensed under the GNU General Public License v3.0 (see LICENSE and NOTICE).
 */
package com.music.bitchord.ui.player.layouts.poster

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.music.bitchord.ui.player.layouts.common.LayoutCredits
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.common.LayoutTrackSwipe
import com.music.bitchord.ui.player.layouts.common.LayoutTransport
import com.music.bitchord.ui.player.layouts.common.LayoutVideo
import com.music.bitchord.ui.player.layouts.common.PlaybackOrigin
import com.music.bitchord.ui.player.layouts.common.PortraitControls
import com.music.bitchord.ui.player.layouts.common.PortraitMeasures
import com.music.bitchord.ui.player.layouts.common.PortraitPanes
import com.music.bitchord.ui.player.layouts.common.PortraitSizes
import com.music.bitchord.ui.player.layouts.common.StatusScrim
import com.music.bitchord.ui.player.layouts.common.floatingControlsShown
import com.music.bitchord.ui.player.layouts.common.floatsWithControls
import com.music.bitchord.ui.player.layouts.common.rememberControlsReveal
import com.music.bitchord.ui.player.layouts.common.swipeIdentity
import com.music.bitchord.ui.player.layouts.common.titleOpacity
import com.music.bitchord.ui.player.layouts.common.trackSwipeAndHold
import com.music.bitchord.ui.theme.stableStatusBarInsets

/** The cover across the top, the lyrics under its rim, and the buttons in a rail down the right. */
@Composable
internal fun BoxWithConstraintsScope.PosterPortrait(
    args: LayoutPlayerArgs,
    poster: PosterState,
    transport: LayoutTransport,
    measures: PortraitMeasures,
    onTitlePlaced: (LayoutCoordinates) -> Unit,
) {
    val sizes = PortraitSizes(maxHeight)
    val reveal = rememberControlsReveal(args)
    val artworkLimit = with(LocalDensity.current) { (maxHeight - measures.controls.toDp()).coerceAtLeast(1.dp) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            PortraitPanes(args, clip = true) { active ->
                PosterStage(args, poster, sizes, artworkLimit, active)
                if (!args.showingVideo) {
                    // Fades with the cover as the queue is dragged in.
                    Box(Modifier.graphicsLayer { alpha = 1f - (args.queuePreview?.invoke() ?: 0f) }) {
                        StatusScrim(args.statusScrimAlpha)
                    }
                }
            }
            PortraitControls(
                args, transport, sizes, measures, reveal,
                caption = args.song,
                stageBehind = false,
                captionModifier = Modifier.onGloballyPositioned(onTitlePlaced),
                blendCredits = !args.reduceAnimation,
            ) { PosterTitleRow(args, poster.swipe, transport, sizes, onTitlePlaced) }
        }
        if (!sizes.compact && floatingControlsShown(args, reveal)) {
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 14.dp).floatsWithControls(reveal, measures),
            ) {
                transport.Rotate()
                transport.Stack()
            }
        }
    }
}

/** The sizes of the cover, its rim and the seek bar under it, for a stage [height] tall. */
private class PosterProportions(height: Dp, width: Dp, compact: Boolean, fontScale: Float) {
    /** The height the rim's curve is drawn for. */
    val curveHeight: Dp = (height * (if (compact) 0.59f else 0.57f) - POSTER_SEEK_FOOTER).coerceAtLeast(1.dp)

    private val lyricsRoom = minOf(height * 0.50f, maxOf(112.dp * fontScale, height * 0.30f))
    val coverHeight: Dp =
        (minOf(height - lyricsRoom, width * 1.22f + POSTER_SEEK_FOOTER) - POSTER_SEEK_FOOTER).coerceAtLeast(1.dp)

    /**
     * Room under the cover for the seek bar. The rim is lowest at the left: this leaves its gap, the seek touch
     * radius or the time's height, and a little clearance above the text.
     */
    val seekFooter: Dp =
        (9.dp + maxOf(23.dp, 16.dp * fontScale) + 4.dp - coverHeight * 0.05f).coerceAtLeast(8.dp)
}

@Composable
private fun PosterStage(
    args: LayoutPlayerArgs,
    poster: PosterState,
    sizes: PortraitSizes,
    artworkLimit: Dp,
    active: Boolean,
) {
    val swipe = poster.swipe
    val density = LocalDensity.current
    val fontScale = density.fontScale
    var seekExpand by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = 1f - (args.queuePreview?.invoke() ?: 0f) },
    ) {
        val stageHeight = minOf(maxHeight, artworkLimit)
        val proportions = PosterProportions(stageHeight, maxWidth, sizes.compact, fontScale)
        val nextCoverBottomPx = with(density) { (proportions.coverHeight - 8.dp).coerceAtLeast(0.dp).toPx() }
        if (active) {
            SideEffect {
                poster.rim.curveHeight = proportions.curveHeight
                poster.rim.seekFooter = proportions.seekFooter
            }
        }
        Column(
            Modifier.fillMaxWidth().height(stageHeight).trackSwipeAndHold(
                args, swipe, POSTER_STRIDE,
                maxDoubleTapY = { nextCoverBottomPx },
            ),
        ) {
            val coverArea = Modifier.fillMaxWidth().height(proportions.coverHeight + proportions.seekFooter)
            if (args.showingVideo) {
                LayoutVideo(
                    args, swipe,
                    coverArea.windowInsetsPadding(stableStatusBarInsets())
                        .padding(start = 12.dp, end = 12.dp, top = 34.dp, bottom = 4.dp),
                )
            } else {
                PosterArtwork(
                    artwork = null,
                    shown = args.shown,
                    modifier = coverArea.onGloballyPositioned { if (active) poster.anchor.reportArtwork(it) },
                    onScrub = args.scrubWhen(active),
                    onFinish = args.onScrubFinished,
                    onCancel = args.onScrubCanceled,
                    durationMs = args.durationMs,
                    reduced = args.reduceAnimation,
                    curveHeight = proportions.curveHeight,
                    seekFooter = proportions.seekFooter,
                    onSeekExpand = { seekExpand = it },
                    trackKey = args.song.swipeIdentity,
                    isPlaying = args.isPlaying,
                    visualizer = poster.visualizerOn,
                    visualizerLevels = { poster.visualizer.bands },
                    visualizerTick = { poster.visualizer.tick },
                    transitionWindow = poster.autoMix.transitionWindow,
                    mixPulse = poster.autoMix.mixPulse,
                ) { PosterCovers(args, poster, front = active) }
            }
            Box(
                Modifier.fillMaxWidth().weight(1f)
                    .padding(start = 20.dp, end = if (sizes.compact) 20.dp else 72.dp)
                    .graphicsLayer {
                        alpha = swipe.titleOpacity(args.song)
                        translationY = seekExpand * 14.dp.toPx()
                    },
            ) { if (active) key(args.song.swipeIdentity) { args.lyrics() } }
        }
    }
}

@Composable
private fun PosterTitleRow(
    args: LayoutPlayerArgs,
    swipe: LayoutTrackSwipe,
    transport: LayoutTransport,
    sizes: PortraitSizes,
    onTitlePlaced: (LayoutCoordinates) -> Unit,
) {
    // The rail stands beside the title, so the row need only be as tall as the text.
    val height = if (sizes.compact) sizes.transportHeight else maxOf(86.dp, 75.dp * LocalDensity.current.fontScale)
    Row(
        Modifier.fillMaxWidth().height(height).padding(start = 20.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            Modifier.weight(1f).align(Alignment.Bottom).padding(bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().onGloballyPositioned(onTitlePlaced)
                    .graphicsLayer { alpha = if (args.onMainPane) swipe.titleOpacity(args.song) else 1f },
            ) { LayoutCredits(args.song, args.onOpenAlbum, args.onOpenArtist, blendSongs = !args.reduceAnimation) }
            if (args.onMainPane) PlaybackOrigin(args)
        }
        if (sizes.compact) transport.CompactStacks() else Spacer(Modifier.width(52.dp))
    }
}
