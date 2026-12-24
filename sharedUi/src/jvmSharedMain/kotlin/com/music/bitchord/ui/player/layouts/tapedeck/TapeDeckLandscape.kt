package com.music.bitchord.ui.player.layouts.tapedeck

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

/** The reels on one side; the title, lyrics line and controls on the other. */
@Composable
internal fun BoxWithConstraintsScope.TapeDeckLandscape(
    args: LayoutPlayerArgs,
    deck: ReelDeck,
    caption: ReelCaption,
    transport: LayoutTransport,
) {
    val swipe = deck.swipe
    val sizes = LandscapeSizes(maxWidth, maxHeight)
    LandscapeSplit(
        args, sizes,
        controlsTop = LAYOUT_HANDLE_HEIGHT,
        stageModifier = Modifier.clipLandscapeReels(),
        stage = {
            if (args.showingVideo) {
                LandscapeStageVideo(args, swipe, REEL_STRIDE)
            } else {
                Box(Modifier.fillMaxSize().trackSwipeAndHold(args, swipe, REEL_STRIDE)) {
                    ReelStage(args, deck, front = args.onMainPane, turning = true, topInset = 0, reelFloor = null)
                }
            }
        },
    ) { active ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(sizes.spacing),
            ) {
                LandscapeTitle(args, sizes, caption.song, opacity = caption::titleOpacity)
                Box(
                    Modifier.fillMaxWidth().graphicsLayer { alpha = caption.lineOpacity() },
                    contentAlignment = Alignment.CenterStart,
                ) { if (active) key(args.song.swipeIdentity) { args.lyrics() } }
                LandscapeControls(args, sizes, transport)
            }
        }
    }
}
