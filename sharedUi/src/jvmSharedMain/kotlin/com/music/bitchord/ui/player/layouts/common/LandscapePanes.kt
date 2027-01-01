package com.music.bitchord.ui.player.layouts.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.model.Song
import com.music.bitchord.ui.player.controls.SleeveNerdStats
import com.music.bitchord.ui.theme.stableStatusBarInsets

/** Sizes that depend on the shape of the landscape player. */
internal class LandscapeSizes(val width: Dp, height: Dp) {
    val compactCover: Boolean = width < 460.dp
    val narrow: Boolean = width < 680.dp
    val short: Boolean = height < 420.dp
    val spacing: Dp = if (short || compactCover) 2.dp else 4.dp
    val stageWidth: Dp = width * when {
        compactCover -> 0.42f
        narrow -> 0.45f
        else -> 0.50f
    }
}

/**
 * The landscape player in two halves: the layout's [stage] on one side; on the other its [main] pane, or the
 * lyrics or queue, above the actions. [controlsTop] leaves room over the second half for the drag handle.
 */
@Composable
internal fun LandscapeSplit(
    args: LayoutPlayerArgs,
    sizes: LandscapeSizes,
    controlsTop: Dp,
    stageModifier: Modifier = Modifier,
    stage: @Composable () -> Unit,
    main: @Composable (active: Boolean) -> Unit,
) {
    Row(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .width(sizes.stageWidth)
                .fillMaxHeight()
                .then(if (args.showingVideo) Modifier.clipToBounds() else stageModifier)
                .onGloballyPositioned { if (args.onMainPane) args.onArtworkBand(it.boundsInRoot()) },
            contentAlignment = Alignment.Center,
        ) { stage() }
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(
                    if (args.preview) Modifier
                    else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.union(stableStatusBarInsets())),
                )
                .padding(
                    start = when {
                        sizes.compactCover -> 6.dp
                        sizes.narrow -> 8.dp
                        else -> 14.dp
                    },
                    end = when {
                        sizes.compactCover -> 8.dp
                        sizes.narrow -> 10.dp
                        else -> 18.dp
                    },
                ),
        ) {
            Column(
                Modifier.fillMaxSize().padding(top = controlsTop, bottom = landscapeFooterBottomPadding(maxHeight)),
                verticalArrangement = Arrangement.spacedBy(sizes.spacing),
            ) {
                LandscapePanes(args, Modifier.weight(1f).fillMaxWidth(), main)
                args.actions(true)
            }
        }
    }
}

@Composable
private fun LandscapePanes(args: LayoutPlayerArgs, modifier: Modifier, main: @Composable (active: Boolean) -> Unit) {
    AnimatedContent(
        targetState = args.pane,
        modifier = modifier,
        transitionSpec = {
            if (args.reduceAnimation) {
                fadeIn(snap()) togetherWith fadeOut(snap())
            } else {
                fadeIn(tween(150, delayMillis = 40)) togetherWith fadeOut(tween(90))
            }
        },
        label = "layoutLandscapePane",
    ) { shownPane ->
        val active = shownPane == args.pane
        when (shownPane) {
            PlayerPane.Main -> main(active)
            PlayerPane.Lyrics, PlayerPane.Queue -> Box(Modifier.fillMaxSize().clipToBounds()) {
                if (shownPane == PlayerPane.Lyrics) args.lyricsPane(active) else args.queuePane(active)
            }
        }
    }
}

/** The title and artist of [caption], shown at [opacity], over where the song is being played from. */
@Composable
internal fun LandscapeTitle(
    args: LayoutPlayerArgs,
    sizes: LandscapeSizes,
    caption: Song,
    captionModifier: Modifier = Modifier,
    blendCredits: Boolean = false,
    opacity: () -> Float,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(sizes.spacing)) {
        Box(Modifier.fillMaxWidth().then(captionModifier).graphicsLayer { alpha = opacity() }) {
            LayoutCredits(caption, args.onOpenAlbum, args.onOpenArtist, blendCredits)
        }
        PlaybackOrigin(args)
    }
}

/** The buttons, stats, volume and quality of the landscape main pane. */
@Composable
internal fun LandscapeControls(
    args: LayoutPlayerArgs,
    sizes: LandscapeSizes,
    transport: LayoutTransport,
    showBestPart: Boolean = true,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(sizes.spacing)) {
        transport.FittedRow(Modifier.fillMaxWidth().padding(vertical = if (sizes.short) 0.dp else 2.dp))
        LandscapeStatus(args, showBestPart = showBestPart)
    }
}

/** What is under those buttons in any layout: the stats, volume and quality, for a column to space out. */
@Composable
internal fun LandscapeStatus(args: LayoutPlayerArgs, showBestPart: Boolean = true) {
    if (!args.preview) {
        SleeveNerdStats(
            args.song,
            Modifier.fillMaxWidth(),
            reserveSpace = false,
            bestPart = if (showBestPart) args.bestPart else ({}),
        )
    }
    args.volume?.invoke()
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { args.quality() }
}
