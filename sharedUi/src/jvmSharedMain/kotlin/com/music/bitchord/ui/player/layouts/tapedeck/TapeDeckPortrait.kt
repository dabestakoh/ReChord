package com.music.bitchord.ui.player.layouts.tapedeck

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.music.bitchord.ui.player.layouts.common.LayoutCredits
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.common.LayoutTransport
import com.music.bitchord.ui.player.layouts.common.PlaybackOrigin
import com.music.bitchord.ui.player.layouts.common.PortraitControls
import com.music.bitchord.ui.player.layouts.common.PortraitMeasures
import com.music.bitchord.ui.player.layouts.common.PortraitPanes
import com.music.bitchord.ui.player.layouts.common.PortraitSizes
import com.music.bitchord.ui.player.layouts.common.PortraitStageVideo
import com.music.bitchord.ui.player.layouts.common.StageFloor
import com.music.bitchord.ui.player.layouts.common.StageFloorMemory
import com.music.bitchord.ui.player.layouts.common.StatusScrim
import com.music.bitchord.ui.player.layouts.common.floatingControlsShown
import com.music.bitchord.ui.player.layouts.common.floatsWithControls
import com.music.bitchord.ui.player.layouts.common.rememberControlsReveal
import com.music.bitchord.ui.player.layouts.common.rememberStageFloor
import com.music.bitchord.ui.player.layouts.common.rememberStagePresence
import com.music.bitchord.ui.player.layouts.common.titleOpacity
import com.music.bitchord.ui.player.layouts.common.trackSwipeAndHold
import com.music.bitchord.ui.theme.stableStatusBarInsets

/** The reels across the top, behind the controls; the title and a column of buttons under them. */
@Composable
internal fun BoxWithConstraintsScope.TapeDeckPortrait(
    args: LayoutPlayerArgs,
    deck: ReelDeck,
    caption: ReelCaption,
    transport: LayoutTransport,
    floors: StageFloorMemory,
    measures: PortraitMeasures,
) {
    val swipe = deck.swipe
    val sizes = PortraitSizes(maxHeight)
    val reveal = rememberControlsReveal(args)
    val floor = rememberStageFloor(floors, maxWidth, maxHeight)
    val density = LocalDensity.current
    val topInset = if (args.preview) 0 else stableStatusBarInsets().getTop(density)
    val front = args.onMainPane && !args.showingVideo
    val presence = rememberStagePresence(front, args.reduceAnimation)

    Box(Modifier.fillMaxSize().onGloballyPositioned(floor::reportStage)) {
        if (presence.visible) {
            Box(
                Modifier.fillMaxSize()
                    .then(
                        if (front) Modifier.trackSwipeAndHold(
                            args, swipe, REEL_STRIDE, floor.touchLimit,
                        )
                        else Modifier.clearAndSetSemantics {},
                    )
                    .then(presence.modifier(args.queuePreview)),
            ) {
                ReelStage(args, deck, front = front, turning = front, topInset = topInset, reelFloor = floor.bottom)
                StatusScrim(args.statusScrimAlpha)
            }
        }
        Column(Modifier.fillMaxSize()) {
            PortraitPanes(args, clip = false) {
                if (args.showingVideo) PortraitStageVideo(args, swipe, sizes, REEL_STRIDE)
                else Spacer(Modifier.fillMaxSize())
            }
            PortraitControls(
                args, transport, sizes, measures, reveal,
                caption = caption.song,
                stageBehind = front && args.queuePreview == null,
            ) { TapeDeckTitleRow(args, caption, transport, sizes, floor) }
        }
        if (!sizes.compact && args.canRotate && floatingControlsShown(args, reveal)) {
            Box(
                // The reels are never mirrored, so what stands clear of them isn't either.
                Modifier.align(AbsoluteAlignment.BottomRight).absolutePadding(right = 14.dp)
                    .floatsWithControls(reveal, measures, above = sizes.transportHeight),
            ) { transport.Rotate() }
        }
    }
}

@Composable
private fun TapeDeckTitleRow(
    args: LayoutPlayerArgs,
    caption: ReelCaption,
    transport: LayoutTransport,
    sizes: PortraitSizes,
    floor: StageFloor,
) {
    val clearance = with(LocalDensity.current) { 8.dp.toPx() }
    Row(
        Modifier.fillMaxWidth().height(sizes.transportHeight).absolutePadding(left = 20.dp, right = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Absolute.spacedBy(10.dp),
    ) {
        Column(
            Modifier.weight(1f).align(Alignment.Bottom).padding(bottom = 10.dp)
                .onGloballyPositioned { floor.reportTitle(it, clearance) },
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier.fillMaxWidth()
                    .graphicsLayer { alpha = if (args.onMainPane) caption.titleOpacity() else 1f },
            ) { LayoutCredits(caption.song, args.onOpenAlbum, args.onOpenArtist) }
            if (args.onMainPane) PlaybackOrigin(args)
            // Kept in every pane, so the title never moves.
            Box(
                Modifier.fillMaxWidth().height(32.dp).clipToBounds()
                    .graphicsLayer { alpha = caption.lineOpacity() },
                contentAlignment = Alignment.CenterStart,
            ) { if (args.onMainPane) args.lyrics() }
        }
        if (sizes.compact) transport.CompactStacks() else transport.Stack()
    }
}
