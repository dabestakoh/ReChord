/*
 * Vinyl (black) and Poster skin concepts inspired by Mochy Music by @realidkroo
 * (https://github.com/realidkroo/Mochy-Music, GPL-3.0).
 * Licensed under the GNU General Public License v3.0 (see LICENSE and NOTICE).
 */
package com.music.bitchord.ui.player.layouts.vinyl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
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
import com.music.bitchord.ui.player.layouts.common.LayoutTrackSwipe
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

/** The record across the top, sliding behind the controls; the title and a column of buttons under it. */
@Composable
internal fun BoxWithConstraintsScope.VinylPortrait(
    args: LayoutPlayerArgs,
    turntable: Turntable,
    transport: LayoutTransport,
    floors: StageFloorMemory,
    measures: PortraitMeasures,
) {
    val swipe = turntable.swipe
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
                            args, swipe, RECORD_STRIDE, floor.touchLimit,
                        )
                        else Modifier.clearAndSetSemantics {},
                    )
                    .then(presence.modifier(args.queuePreview)),
            ) {
                VinylStage(
                    args, turntable,
                    front = front,
                    turning = front,
                    topInset = topInset,
                    recordFloor = floor.bottom,
                    travel = { size.width * RECORD_STRIDE },
                )
                StatusScrim(args.statusScrimAlpha)
            }
        }
        Column(Modifier.fillMaxSize()) {
            PortraitPanes(args, clip = false) {
                if (args.showingVideo) PortraitStageVideo(args, swipe, sizes, RECORD_STRIDE)
                else Spacer(Modifier.fillMaxSize())
            }
            PortraitControls(
                args, transport, sizes, measures, reveal,
                caption = args.song,
                stageBehind = front && args.queuePreview == null,
            ) { VinylTitleRow(args, swipe, transport, sizes, floor) }
        }
        if (!sizes.compact && args.canRotate && floatingControlsShown(args, reveal)) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(end = 14.dp)
                    .floatsWithControls(reveal, measures, above = sizes.transportHeight),
            ) { transport.Rotate() }
        }
    }
}

@Composable
private fun VinylTitleRow(
    args: LayoutPlayerArgs,
    swipe: LayoutTrackSwipe,
    transport: LayoutTransport,
    sizes: PortraitSizes,
    floor: StageFloor,
) {
    val clearance = with(LocalDensity.current) { 8.dp.toPx() }
    Row(
        Modifier.fillMaxWidth().height(sizes.transportHeight).padding(start = 20.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            Modifier.weight(1f).align(Alignment.Bottom).padding(bottom = 10.dp)
                .onGloballyPositioned { floor.reportTitle(it, clearance) },
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier.fillMaxWidth()
                    .graphicsLayer { alpha = if (args.onMainPane) swipe.titleOpacity(args.song) else 1f },
            ) { LayoutCredits(args.song, args.onOpenAlbum, args.onOpenArtist) }
            if (args.onMainPane) PlaybackOrigin(args)
            // Kept in every pane, so the title never moves.
            Box(
                Modifier.fillMaxWidth().height(32.dp).clipToBounds()
                    .graphicsLayer { alpha = swipe.titleOpacity(args.song) },
                contentAlignment = Alignment.CenterStart,
            ) { if (args.onMainPane) args.lyrics() }
        }
        if (sizes.compact) transport.CompactStacks() else transport.Stack()
    }
}
