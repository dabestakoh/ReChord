package com.music.bitchord.ui.player.layouts.spectrum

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
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.settings.SpectrumAppearance
import com.music.bitchord.ui.player.PLAYER_GUTTER
import com.music.bitchord.ui.player.layouts.common.LANDSCAPE_COMPACT_HEIGHT
import com.music.bitchord.ui.player.layouts.common.LandscapeControls
import com.music.bitchord.ui.player.layouts.common.LandscapeSizes
import com.music.bitchord.ui.player.layouts.common.LandscapeStageVideo
import com.music.bitchord.ui.player.layouts.common.LandscapeTitle
import com.music.bitchord.ui.player.layouts.common.LayoutDockAnchor
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.common.LayoutTrackSwipe
import com.music.bitchord.ui.player.layouts.common.LayoutTransport
import com.music.bitchord.ui.player.layouts.common.NeighborCovers
import com.music.bitchord.ui.player.layouts.common.PlayerPane
import com.music.bitchord.ui.player.layouts.common.landscapeFooterBottomPadding
import com.music.bitchord.ui.player.layouts.common.titleOpacity
import com.music.bitchord.ui.player.layouts.common.trackSwipeAndHold
import com.music.bitchord.ui.theme.stableStatusBarInsets

@Composable
internal fun SpectrumLandscape(
    args: LayoutPlayerArgs,
    covers: NeighborCovers,
    swipe: LayoutTrackSwipe,
    anchor: LayoutDockAnchor,
    showsNeighbors: Boolean,
    transport: LayoutTransport,
    meter: SpectrumMeterState,
    appearance: SpectrumAppearance,
    topColor: Color,
    bottomColor: Color,
) {
    val liveInsets = if (args.preview) null else WindowInsets.safeDrawing.union(stableStatusBarInsets()).asPaddingValues()
    val layoutDir = LocalLayoutDirection.current
    val visibleTop = liveInsets?.calculateTopPadding() ?: 0.dp
    val safeBottom = liveInsets?.calculateBottomPadding() ?: 0.dp
    val safeStart = liveInsets?.calculateStartPadding(layoutDir) ?: 0.dp
    val safeEnd = liveInsets?.calculateEndPadding(layoutDir) ?: 0.dp
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val safeHeight = (maxHeight - visibleTop - safeBottom).coerceAtLeast(0.dp)
        val compact = safeHeight < LANDSCAPE_COMPACT_HEIGHT
        val compactCover = maxWidth < 460.dp
        val gutter = when {
            compactCover -> 10.dp
            compact -> 20.dp
            else -> PLAYER_GUTTER
        }
        val footerBottom = landscapeFooterBottomPadding(safeHeight)
        val rowWidth = minOf(maxWidth, 1100.dp)
        val leftWeight = when {
            compactCover -> 0.42f
            compact && rowWidth > safeHeight * 1.9f -> 0.45f
            else -> 0.5f
        }
        val leftStartPad = maxOf(safeStart, when { compactCover -> 8.dp; compact -> 10.dp; else -> 18.dp })
        val leftEndPad = when { compactCover -> 6.dp; compact -> 8.dp; else -> 14.dp }
        val leftPad = Modifier.padding(
            top = maxOf(visibleTop, if (compact) 10.dp else 16.dp),
            start = leftStartPad,
            end = leftEndPad,
            bottom = safeBottom + if (compact) 6.dp else 14.dp,
        )
        val sizes = LandscapeSizes(rowWidth, safeHeight)
        Row(Modifier.widthIn(max = 1100.dp).fillMaxSize()) {
            Box(
                Modifier
                    .weight(leftWeight)
                    .fillMaxHeight()
                    .onGloballyPositioned { if (args.onMainPane) args.onArtworkBand(it.boundsInRoot()) },
            ) {
                if (args.showingVideo) {
                    Box(Modifier.fillMaxSize().clipToBounds().then(leftPad)) {
                        LandscapeStageVideo(args, swipe, SPECTRUM_SWIPE_STRIDE)
                    }
                } else {
                    BoxWithConstraints(
                        Modifier
                            .fillMaxSize()
                            .then(leftPad)
                            .trackSwipeAndHold(args, swipe, SPECTRUM_SWIPE_STRIDE, includeDoubleTap = false),
                        contentAlignment = Alignment.Center,
                    ) {
                        val artSize = minOf(maxWidth, maxHeight).coerceAtLeast(80.dp)
                        SpectrumArtworkDeck(
                            args = args,
                            covers = covers,
                            swipe = swipe,
                            anchor = anchor,
                            showsNeighbors = showsNeighbors,
                            front = args.onMainPane,
                            modifier = Modifier.size(artSize),
                        )
                    }
                }
            }
            Column(
                Modifier
                    .weight(1f - leftWeight)
                    .fillMaxHeight()
                    .padding(top = visibleTop + 20.dp, end = safeEnd, bottom = safeBottom + footerBottom)
                    .padding(horizontal = gutter),
                verticalArrangement = Arrangement.spacedBy(sizes.spacing),
            ) {
                AnimatedContent(
                    targetState = args.pane,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = {
                        if (args.reduceAnimation) fadeIn(snap()) togetherWith fadeOut(snap())
                        else fadeIn(tween(150, delayMillis = 40)) togetherWith fadeOut(tween(90))
                    },
                    label = "spectrumLandscapePane",
                ) { shownPane ->
                    val active = shownPane == args.pane
                    when (shownPane) {
                        PlayerPane.Main -> Column(
                            Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(if (sizes.short) 4.dp else 8.dp, Alignment.CenterVertically),
                        ) {
                            LandscapeTitle(args, sizes, args.song) { swipe.titleOpacity(args.song) }
                            SpectrumMeterStage(
                                meter = meter,
                                appearance = appearance,
                                topColor = topColor,
                                bottomColor = bottomColor,
                                showLabels = !sizes.short,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f, fill = false)
                                    .heightIn(
                                        min = if (sizes.short) 44.dp else 56.dp,
                                        max = if (sizes.short) 64.dp else 86.dp,
                                    ),
                            )
                            SpectrumProgressRow(args)
                            LandscapeControls(args, sizes, transport, showBestPart = args.showingVideo)
                        }
                        PlayerPane.Lyrics, PlayerPane.Queue -> Box(Modifier.fillMaxSize().clipToBounds()) {
                            if (shownPane == PlayerPane.Lyrics) args.lyricsPane(active) else args.queuePane(active)
                        }
                    }
                }
                args.actions(true)
            }
        }
    }
}
