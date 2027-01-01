package com.music.bitchord.ui.player.layouts.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import com.music.bitchord.ui.icons.rounded.MoreHoriz
import com.music.bitchord.ui.icons.rounded.ScreenRotation
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.data.model.Song
import com.music.bitchord.sharedui.resources.*
import com.music.bitchord.ui.components.menuAnchor
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.Haptics
import com.music.bitchord.ui.haptics.rememberHaptics
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.controls.LocalPlayerAccent
import com.music.bitchord.ui.player.controls.LocalPlayerSeekSession
import com.music.bitchord.ui.player.controls.PlayerSeekFeedbackState
import com.music.bitchord.ui.player.controls.SeekChainTracker
import com.music.bitchord.ui.player.controls.performHoldSeekStep
import com.music.bitchord.ui.player.controls.rememberPlayerSeekFeedback
import com.music.bitchord.ui.player.controls.transportTapOrHoldSeek
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The nudges and pops the transport buttons make, kept for as long as the player is open. */
internal class TransportMotion {
    val likePop = Animatable(1f)
    val previousNudge = Animatable(0f)
    val nextNudge = Animatable(0f)
}

/**
 * The player's buttons, ready to be placed one by one or with the arrangements below.
 *
 * [canAct] is false while the title on screen is not yet the current song's, when Like and More wait.
 * [likedShown] is the like state to draw, for a layout that holds the title through a song change.
 * [announceSkips] is false while the artwork must not slide to the next song, as when a mix blends the two.
 */
internal class LayoutTransport(
    private val args: LayoutPlayerArgs,
    private val swipe: LayoutTrackSwipe,
    private val motion: TransportMotion,
    private val haptics: Haptics,
    private val scope: CoroutineScope,
    private val canAct: () -> Boolean,
    private val likedShown: @Composable () -> Boolean,
    private val announceSkips: Boolean,
    private val seekTracker: SeekChainTracker,
    private val seekFeedback: PlayerSeekFeedbackState,
    private val seekSeconds: Int,
) {
    val canRotate: Boolean get() = args.canRotate

    @Composable
    fun More() {
        PlaybackPill(
            Icons.Rounded.MoreHoriz, stringResource(Res.string.more), Modifier.menuAnchor(),
            reduced = args.reduceAnimation,
            onClick = { if (canAct()) args.onMenu() },
        )
    }

    @Composable
    fun Like() {
        val liked = likedShown()
        PlaybackPill(
            icon = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            description = stringResource(if (liked) Res.string.remove_from_liked else Res.string.like),
            enabled = args.canLike,
            reduced = args.reduceAnimation,
            extraScale = motion.likePop.value,
            onClick = {
                if (canAct()) {
                    haptics.play(Haptic.Tap)
                    args.onFavorite()
                }
            },
        )
    }

    private fun holdSeek(direction: Int): Boolean {
        val seek = args.onSeek ?: return false
        return performHoldSeekStep(
            tracker = seekTracker,
            feedback = seekFeedback,
            trackId = args.song.videoId,
            currentPositionMs = (args.shown() * args.durationMs).toLong(),
            durationMs = args.durationMs,
            direction = direction,
            incrementSeconds = seekSeconds,
            onSeek = seek,
            onHaptic = { haptics.play(Haptic.Tap) },
        )
    }

    @Composable
    fun Previous() {
        PlaybackPill(
            Res.drawable.ic_player_previous, stringResource(Res.string.widget_previous), args.previousEnabled,
            reduced = args.reduceAnimation,
            extraOffsetX = motion.previousNudge.value.dp,
            trackId = args.song.videoId,
            holdSeekDirection = if (!args.preview && args.onSeek != null) -1 else 0,
            seekEnabled = args.canSeek && args.onSeek != null && args.durationMs > 0L && !args.controlsLocked,
            controlsLocked = args.controlsLocked,
            onBlockedControl = args.onBlockedControl,
            onHoldSeekStep = { holdSeek(-1) },
        ) {
            skip(motion.previousNudge, args.previousSong, 1f)
            haptics.play(Haptic.SkipPrevious)
            args.onPrevious()
        }
    }

    @Composable
    fun Next() {
        PlaybackPill(
            Res.drawable.ic_player_next, stringResource(Res.string.widget_next), args.nextEnabled,
            reduced = args.reduceAnimation,
            extraOffsetX = motion.nextNudge.value.dp,
            trackId = args.song.videoId,
            holdSeekDirection = if (!args.preview && args.onSeek != null) 1 else 0,
            seekEnabled = args.canSeek && args.onSeek != null && args.durationMs > 0L && !args.controlsLocked,
            controlsLocked = args.controlsLocked,
            onBlockedControl = args.onBlockedControl,
            onHoldSeekStep = { holdSeek(1) },
        ) {
            skip(motion.nextNudge, args.nextSong, -1f)
            haptics.play(Haptic.SkipNext)
            args.onNext()
        }
    }

    /** Nudges a skip button the way it points, and tells the artwork which way [target] will arrive. */
    private fun skip(nudge: Animatable<Float, AnimationVector1D>, target: Song?, direction: Float) {
        if (args.reduceAnimation) return
        scope.launch {
            nudge.animateTo(-4.5f * direction, spring(dampingRatio = 0.5f, stiffness = 900f))
            nudge.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 460f))
        }
        if (announceSkips) swipe.expectTrack(target, direction)
    }

    @Composable
    fun PlayPause() {
        if (args.isLoading) {
            val pillWidth = LocalPlaybackPillWidth.current
            Box(Modifier.size(pillWidth, playbackPillHeight(pillWidth)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(21.dp), color = LocalPlayerAccent.current, strokeWidth = 2.dp)
            }
            return
        }
        PlaybackPill(
            if (args.isPlaying) Res.drawable.ic_player_pause else Res.drawable.ic_player_play,
            stringResource(if (args.isPlaying) Res.string.pause else Res.string.play),
            true,
            reduced = args.reduceAnimation,
        ) {
            haptics.play(if (args.isPlaying) Haptic.Pause else Haptic.Resume)
            args.onPlayPause()
        }
    }

    /** The rotate button, or nothing where the player can't be rotated. */
    @Composable
    fun Rotate() {
        val rotate = args.onToggleRotate
        if (!canRotate || rotate == null) return
        PlaybackPill(
            icon = Icons.Rounded.ScreenRotation,
            description = stringResource(Res.string.rotate_player),
            reduced = args.reduceAnimation,
            onClick = { haptics.play(Haptic.Tap); rotate() },
        )
    }

    /** All five buttons, one under the other. */
    @Composable
    fun Stack() {
        Column { More(); Like(); Previous(); PlayPause(); Next() }
    }

    /** The buttons in two short columns, for a player too low for [Stack]. */
    @Composable
    fun CompactStacks() {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Column { More(); Like(); Previous() }
            Column(Modifier.align(Alignment.Bottom)) { Rotate(); PlayPause(); Next() }
        }
    }

    /** The buttons side by side, narrowed to fit. */
    @Composable
    fun FittedRow(modifier: Modifier) {
        AdaptivePlaybackPillRow(buttonCount = if (canRotate) 6 else 5, modifier = modifier) {
            Like(); Previous(); PlayPause(); Next(); More(); Rotate()
        }
    }

    /** The buttons spread across the width, above an open pane. */
    @Composable
    fun SpreadRow() {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Like(); Previous(); PlayPause(); Next(); More()
        }
    }
}

@Composable
internal fun rememberLayoutTransport(
    args: LayoutPlayerArgs,
    swipe: LayoutTrackSwipe,
    canAct: () -> Boolean = { true },
    likedShown: @Composable () -> Boolean = { args.liked },
    announceSkips: Boolean = true,
): LayoutTransport {
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val motion = remember { TransportMotion() }
    val sharedSeek = LocalPlayerSeekSession.current
    val seekTracker = sharedSeek?.tracker ?: remember { SeekChainTracker() }
    val seekFeedback = sharedSeek?.feedback ?: rememberPlayerSeekFeedback(args.song.videoId, seekTracker)
    val seekSeconds by PlayerSettings.seekIncrementSeconds.collectAsStateWithLifecycle()
    var wasLiked by remember(args.song.swipeIdentity) { mutableStateOf(args.liked) }
    LaunchedEffect(args.liked) {
        if (args.liked && !wasLiked && !args.reduceAnimation) {
            motion.likePop.snapTo(0.82f)
            motion.likePop.animateTo(1.22f, spring(dampingRatio = 0.42f, stiffness = 700f))
            motion.likePop.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 420f))
        }
        wasLiked = args.liked
    }
    return LayoutTransport(
        args, swipe, motion, haptics, scope, canAct, likedShown, announceSkips,
        seekTracker, seekFeedback, seekSeconds,
    )
}

private val LocalPlaybackPillWidth = compositionLocalOf { 52.dp }

private fun playbackPillHeight(width: Dp): Dp = (width * 0.92f).coerceIn(32.dp, 48.dp)

@Composable
private fun AdaptivePlaybackPillRow(
    buttonCount: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier) {
        val count = buttonCount.coerceAtLeast(1)
        val gap = if (maxWidth < 290.dp) 2.dp else 4.dp
        val pillWidth = ((maxWidth - gap * (count - 1)) / count).coerceIn(28.dp, 52.dp)
        CompositionLocalProvider(LocalPlaybackPillWidth provides pillWidth) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                content()
            }
        }
    }
}

@Composable
private fun PlaybackPill(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    reduced: Boolean = false,
    extraScale: Float = 1f,
    extraOffsetX: Dp = 0.dp,
    onClick: () -> Unit,
) {
    val pillW = LocalPlaybackPillWidth.current
    val iconSize = when {
        pillW < 36.dp -> 16.dp
        pillW < 44.dp -> 20.dp
        else -> 23.dp
    }
    PlaybackPillFrame(onClick, enabled, modifier, reduced = reduced, extraScale = extraScale, extraOffsetX = extraOffsetX) {
        Icon(
            icon,
            description,
            tint = LocalPlayerAccent.current.copy(alpha = if (enabled) 1f else 0.32f),
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
private fun PlaybackPill(
    icon: DrawableResource,
    description: String,
    enabled: Boolean,
    reduced: Boolean = false,
    extraScale: Float = 1f,
    extraOffsetX: Dp = 0.dp,
    trackId: String = "",
    holdSeekDirection: Int = 0,
    seekEnabled: Boolean = false,
    controlsLocked: Boolean = false,
    onBlockedControl: () -> Unit = {},
    onHoldSeekStep: () -> Boolean = { false },
    onClick: () -> Unit,
) {
    val pillW = LocalPlaybackPillWidth.current
    val iconSize = when {
        pillW < 36.dp -> 15.dp
        pillW < 44.dp -> 19.dp
        else -> 22.dp
    }
    PlaybackPillFrame(
        onClick = onClick,
        enabled = enabled,
        reduced = reduced,
        extraScale = extraScale,
        extraOffsetX = extraOffsetX,
        trackId = trackId,
        holdSeekDirection = holdSeekDirection,
        seekEnabled = seekEnabled,
        controlsLocked = controlsLocked,
        onBlockedControl = onBlockedControl,
        onHoldSeekStep = onHoldSeekStep,
    ) {
        Icon(
            painterResource(icon), description, modifier = Modifier.size(iconSize),
            tint = LocalPlayerAccent.current.copy(alpha = if (enabled) 1f else 0.32f),
        )
    }
}

@Composable
private fun PlaybackPillFrame(
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    reduced: Boolean = false,
    extraScale: Float = 1f,
    extraOffsetX: Dp = 0.dp,
    trackId: String = "",
    holdSeekDirection: Int = 0,
    seekEnabled: Boolean = false,
    controlsLocked: Boolean = false,
    onBlockedControl: () -> Unit = {},
    onHoldSeekStep: () -> Boolean = { false },
    icon: @Composable () -> Unit,
) {
    val pillW = LocalPlaybackPillWidth.current
    val pillH = playbackPillHeight(pillW)
    val capsuleW = if (pillW < 36.dp) (pillW - 3.dp).coerceAtLeast(25.dp) else (pillW - 6.dp).coerceAtLeast(32.dp)
    val capsuleH = if (pillW < 36.dp) (pillH - 4.dp).coerceAtLeast(25.dp) else (pillH - 9.dp).coerceAtLeast(31.dp)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && (enabled || seekEnabled)) 0.84f else 1f,
        animationSpec = if (reduced) snap() else spring(dampingRatio = 0.54f, stiffness = 720f),
        label = "pillPressScale",
    )
    val content: @Composable () -> Unit = {
        Box(
            Modifier
                .size(capsuleW, capsuleH)
                .graphicsLayer {
                    val s = pressScale * extraScale
                    scaleX = s
                    scaleY = s
                    translationX = extraOffsetX.toPx()
                }
                .background(LocalPlayerAccent.current.copy(alpha = 0.13f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { icon() }
    }
    if (holdSeekDirection != 0) {
        Box(
            modifier = modifier
                .size(pillW, pillH)
                .transportTapOrHoldSeek(
                    trackId = trackId,
                    tapEnabled = enabled,
                    seekEnabled = seekEnabled,
                    controlsLocked = controlsLocked,
                    onBlockedControl = onBlockedControl,
                    direction = holdSeekDirection,
                    interactionSource = interaction,
                    onTap = onClick,
                    onHoldSeekStep = onHoldSeekStep,
                ),
            contentAlignment = Alignment.Center,
        ) { content() }
    } else {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            interactionSource = interaction,
            modifier = modifier.size(pillW, pillH),
        ) { content() }
    }
}
