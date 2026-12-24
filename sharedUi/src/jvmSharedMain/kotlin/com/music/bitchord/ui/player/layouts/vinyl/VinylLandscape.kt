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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalDensity
import com.music.bitchord.ui.player.layouts.common.LAYOUT_HANDLE_HEIGHT
import com.music.bitchord.ui.player.layouts.common.LandscapeControls
import com.music.bitchord.ui.player.layouts.common.LandscapeSizes
import com.music.bitchord.ui.player.layouts.common.LandscapeSplit
import com.music.bitchord.ui.player.layouts.common.LandscapeStageVideo
import com.music.bitchord.ui.player.layouts.common.LandscapeTitle
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.common.LayoutTransport
import com.music.bitchord.ui.player.layouts.common.swipeIdentity
import com.music.bitchord.ui.player.layouts.common.titleOpacity
import com.music.bitchord.ui.player.layouts.common.trackSwipeAndHold

/** The record on one side; the title, lyrics line and controls on the other. */
@Composable
internal fun BoxWithConstraintsScope.VinylLandscape(
    args: LayoutPlayerArgs,
    turntable: Turntable,
    transport: LayoutTransport,
) {
    val swipe = turntable.swipe
    val sizes = LandscapeSizes(maxWidth, maxHeight)
    val travel = with(LocalDensity.current) { (maxWidth * 1.06f).toPx() }
    LandscapeSplit(
        args, sizes,
        controlsTop = LAYOUT_HANDLE_HEIGHT,
        stage = {
            if (args.showingVideo) {
                LandscapeStageVideo(args, swipe, RECORD_STRIDE)
            } else {
                Box(Modifier.fillMaxSize().trackSwipeAndHold(args, swipe, RECORD_STRIDE)) {
                    VinylStage(
                        args, turntable,
                        front = args.onMainPane,
                        turning = true,
                        topInset = 0,
                        recordFloor = null,
                        travel = { travel },
                    )
                }
            }
        },
    ) { active ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(sizes.spacing),
            ) {
                LandscapeTitle(args, sizes, args.song) { swipe.titleOpacity(args.song) }
                Box(
                    Modifier.fillMaxWidth().graphicsLayer { alpha = swipe.titleOpacity(args.song) },
                    contentAlignment = Alignment.CenterStart,
                ) { if (active) key(args.song.swipeIdentity) { args.lyrics() } }
                LandscapeControls(args, sizes, transport)
            }
        }
    }
}
