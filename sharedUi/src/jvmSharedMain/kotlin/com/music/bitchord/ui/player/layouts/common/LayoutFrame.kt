package com.music.bitchord.ui.player.layouts.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.onConsumedWindowInsetsChanged
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.music.bitchord.ui.player.controls.LocalPlayerSeekSession
import com.music.bitchord.ui.player.controls.BottomSeekToast
import com.music.bitchord.ui.player.controls.rememberPlayerSeekSession
import com.music.bitchord.ui.player.panels.AlternateVideoStage
import com.music.bitchord.ui.player.playerHandleTop
import com.music.bitchord.ui.theme.stableStatusBarInsets

/** The strip at the top of the player holding its drag handle. */
internal val LAYOUT_HANDLE_HEIGHT = 44.dp

/** The system bars and camera cutout the player keeps clear of, less any its parents already keep clear of. */
internal class LayoutInsets(val edges: WindowInsets) {
    var consumedOutside by mutableStateOf(WindowInsets(0, 0, 0, 0))

    /** How far the screen goes on past the player's left edge, for artwork that reaches the edge itself. */
    fun leftOutside(density: Density, direction: LayoutDirection): Int =
        (edges.getLeft(density, direction) - consumedOutside.getLeft(density, direction)).coerceAtLeast(0)
}

@Composable
internal fun rememberLayoutInsets(): LayoutInsets {
    val edges = WindowInsets.navigationBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
    return remember(edges) { LayoutInsets(edges) }
}

/**
 * The outside of every layout: its [backdrop], the safe area its [content] is placed in, the drag handle,
 * and the cover on its way to or from the mini player ([dockCover]). [behind] lies between the first two.
 */
@Composable
internal fun LayoutFrame(
    args: LayoutPlayerArgs,
    anchor: LayoutDockAnchor,
    cover: Any?,
    backdrop: Modifier,
    dockCover: @Composable () -> Unit,
    insets: LayoutInsets = rememberLayoutInsets(),
    behind: @Composable () -> Unit = {},
    content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
    val seekSession = if (args.preview) null else (LocalPlayerSeekSession.current ?: rememberPlayerSeekSession(args.song.videoId))
    CompositionLocalProvider(LocalPlayerSeekSession provides seekSession) {
        Box(args.modifier.fillMaxSize().onGloballyPositioned(anchor::reportRoot)) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val open = args.dock?.openFraction() ?: 1f
                    alpha = ((open - 0.18f) / 0.82f).coerceIn(0f, 1f)
                }.then(backdrop),
            ) {
                behind()
                Column(
                    Modifier.fillMaxSize().then(
                        if (args.preview) Modifier else Modifier
                            .onConsumedWindowInsetsChanged { insets.consumedOutside = it }
                            .windowInsetsPadding(insets.edges),
                    ),
                ) {
                    BoxWithConstraints(Modifier.fillMaxSize().then(args.panelGestures), content = content)
                }
                PullHandle(args, anchor, cover)
                if (seekSession != null) {
                    BottomSeekToast(
                        feedback = seekSession.feedback,
                        reduceAnimation = args.reduceAnimation,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 16.dp),
                    )
                }
            }
            dockCover()
        }
    }
}

/** The drag handle, and beside it the small cover that leads back from the portrait lyrics. */
@Composable
private fun BoxScope.PullHandle(args: LayoutPlayerArgs, anchor: LayoutDockAnchor, cover: Any?) {
    val panel by animateFloatAsState(
        if (args.onMainPane) 0f else 1f,
        animationSpec = if (args.reduceAnimation) snap() else tween(280),
        label = "layoutHandlePosition",
    )
    Box(
        Modifier
            .then(if (args.landscape) Modifier.align(Alignment.TopCenter).width(96.dp) else Modifier.fillMaxWidth())
            .then(if (args.preview) Modifier else Modifier.windowInsetsPadding(stableStatusBarInsets()))
            .height(LAYOUT_HANDLE_HEIGHT)
            .openLayoutOnHold(args.onOpenPicker),
    ) {
        Box(
            Modifier.align(Alignment.TopCenter)
                .offset { IntOffset(0, playerHandleTop(panel).roundToPx()) }
                .size(32.dp, 3.5.dp)
                .background(Color.White.copy(alpha = 0.26f), RoundedCornerShape(100)),
        )
        if (!args.landscape && args.pane == PlayerPane.Lyrics) {
            LayoutArtwork(
                cover,
                Modifier.align(Alignment.CenterStart).padding(start = 18.dp)
                    .size(36.dp).onGloballyPositioned(anchor::reportArtwork).clip(RoundedCornerShape(PANE_COVER_CORNER))
                    .clickable(onClick = args.onDismissPane).graphicsLayer { alpha = anchor.coverAlpha() },
                trackId = args.song.videoId,
                allowAutoMix = false,
            )
        }
    }
}

/** The music video in the artwork's place, with its own scrubber. */
@Composable
internal fun LayoutVideo(
    args: LayoutPlayerArgs,
    swipe: LayoutTrackSwipe,
    modifier: Modifier,
    videoModifier: Modifier = Modifier,
) {
    val video = args.video ?: return
    AlternateVideoStage(
        videoAspect = args.videoAspect,
        videoSquare = args.videoSquare,
        shown = args.shown,
        durationMs = args.durationMs,
        canSeek = args.canSeek,
        controlsLocked = args.controlsLocked,
        onScrub = args.onScrub,
        onScrubFinished = args.onScrubFinished,
        onBlockedControl = args.onBlockedControl,
        video = video,
        videoModifier = videoModifier,
        swipeOffset = { swipe.artworkOffset(args.song) },
        modifier = modifier,
    )
}

/** [LayoutVideo] across the whole portrait stage, clear of the handle and of a rotate button under it. */
@Composable
internal fun PortraitStageVideo(args: LayoutPlayerArgs, swipe: LayoutTrackSwipe, sizes: PortraitSizes, stride: Float) {
    LayoutVideo(
        args, swipe,
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(stableStatusBarInsets())
            .padding(
                start = 12.dp,
                end = 12.dp,
                top = 34.dp,
                bottom = if (args.canRotate && !sizes.compact) 56.dp else 8.dp,
            )
            .graphicsLayer { alpha = 1f - (args.queuePreview?.invoke() ?: 0f) },
        videoModifier = Modifier.trackSwipeAndHold(args, swipe, stride),
    )
}

/** [LayoutVideo] across the landscape stage. */
@Composable
internal fun LandscapeStageVideo(args: LayoutPlayerArgs, swipe: LayoutTrackSwipe, stride: Float) {
    LayoutVideo(
        args, swipe,
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
        videoModifier = Modifier.trackSwipeAndHold(args, swipe, stride),
    )
}
