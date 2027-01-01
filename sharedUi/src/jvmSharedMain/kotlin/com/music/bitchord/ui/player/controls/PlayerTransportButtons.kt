package com.music.bitchord.ui.player.controls

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.isSpecified
import com.music.bitchord.data.model.ArtistCredit
import com.music.bitchord.data.model.CreditSegment
import com.music.bitchord.data.model.creditSegments
import com.music.bitchord.sharedui.resources.*

import org.jetbrains.compose.resources.DrawableResource
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.draw.alpha
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import com.music.bitchord.ui.icons.automirrored.rounded.VolumeDown
import com.music.bitchord.ui.icons.automirrored.rounded.VolumeUp
import com.music.bitchord.ui.icons.rounded.Cast
import com.music.bitchord.ui.icons.rounded.CastConnected
import com.music.bitchord.ui.icons.rounded.DirectionsCar
import com.music.bitchord.ui.icons.rounded.Headphones
import com.music.bitchord.ui.icons.rounded.Tv
import com.music.bitchord.ui.icons.rounded.Watch
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.vectorResource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.playback.AutoMixVisualPhase
import com.music.bitchord.playback.PlaybackPosition
import com.music.bitchord.ui.components.LINE_FADE
import com.music.bitchord.ui.components.MenuFrostDark
import com.music.bitchord.ui.components.liveMenuFrost
import com.music.bitchord.ui.graphics.fadingEdges
import com.music.bitchord.ui.extension.ExtensionSlot
import com.rechord.extension.UiSlot
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics
import com.music.bitchord.ui.icons.BitChordIcons
import dev.chrisbanes.haze.HazeState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.data.NerdStats
import com.music.bitchord.data.listentogether.PartyMember
import com.music.bitchord.data.settings.TrackAnalysisState
import com.music.bitchord.data.settings.AudioQuality
import com.music.bitchord.data.settings.SeekbarStyle
import com.music.bitchord.data.model.Song
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import com.music.bitchord.ui.player.PlayerPlatform
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.layouts.standard.ExpandedPlayPauseGlyph
import com.music.bitchord.ui.player.layouts.standard.ExpandedPlayPauseMotion
import com.music.bitchord.ui.player.layouts.standard.expandedPlayPausePressCircle
import com.music.bitchord.ui.player.layouts.standard.rememberExpandedPlayPauseMotion

/**
 * Previous, play/pause, next.
 *
 * [compact] is the landscape player on a phone, where the portrait player's
 * 100dp play target is a third of the window's height on its own.
 */
@Composable
internal fun TransportRow(
    isPlaying: Boolean,
    /** While the stream resolves and buffers, the play glyph would be a lie. */
    isLoading: Boolean,
    /**
     * Lit whenever back has something to do — a track to step to, or enough
     * elapsed to restart this one. Faded and inert, not removed, while a party
     * host holds the controls: the transport keeps its shape either way.
     */
    previousEnabled: Boolean,
    nextEnabled: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    compact: Boolean = false,
    animationsActive: Boolean = true,
    trackId: String = "",
    durationMs: Long = 0L,
    currentPositionMs: () -> Long = { 0L },
    controlsLocked: Boolean = false,
    onBlockedControl: () -> Unit = {},
    onSeek: ((Long) -> Unit)? = null,
) {
    val playSize = if (compact) 58.dp else 74.dp
    val playTouch = if (compact) 76.dp else 92.dp
    val skipSize = if (compact) 44.dp else PLAYER_SKIP_ICON_SIZE
    val reduceAnimation by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
    val seekSeconds by PlayerSettings.seekIncrementSeconds.collectAsStateWithLifecycle()
    val sharedSeek = LocalPlayerSeekSession.current
    val seekTracker = sharedSeek?.tracker ?: remember { SeekChainTracker() }
    val seekFeedback = sharedSeek?.feedback ?: rememberPlayerSeekFeedback(trackId, seekTracker)
    val haptics = rememberHaptics()
    val seekEnabled = onSeek != null && durationMs > 0L && !controlsLocked
    val performHoldSeek: (Int) -> Boolean = { dir ->
        if (onSeek == null) false
        else performHoldSeekStep(
            tracker = seekTracker,
            feedback = seekFeedback,
            trackId = trackId,
            currentPositionMs = currentPositionMs(),
            durationMs = durationMs,
            direction = dir,
            incrementSeconds = seekSeconds,
            onSeek = onSeek,
            onHaptic = { haptics.play(Haptic.Tap) },
        )
    }
    val previousMotion = rememberPlayerSkipMotion(active = animationsActive, reduceMotion = reduceAnimation)
    val nextMotion = rememberPlayerSkipMotion(active = animationsActive, reduceMotion = reduceAnimation)
    val playVector = vectorResource(Res.drawable.ic_player_play)
    val pauseVector = vectorResource(Res.drawable.ic_player_pause)
    val playPauseMotion = rememberExpandedPlayPauseMotion(
        isPlaying = isPlaying,
        active = animationsActive && !isLoading && playVector.root.size > 0 && pauseVector.root.size > 0,
        reduceMotion = reduceAnimation,
    )
    ExtensionSlot(UiSlot.PLAYER_TRANSPORT) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TransportGlyph(
                icon = Res.drawable.ic_player_previous,
                contentDescription = stringResource(Res.string.widget_previous),
                size = skipSize,
                touchSize = PLAYER_SKIP_TOUCH_SIZE,
                heightScale = PLAYER_SKIP_HEIGHT_SCALE,
                onClick = onPrevious,
                enabled = previousEnabled,
                haptic = Haptic.SkipPrevious,
                skipMotion = previousMotion,
                skipPrevious = true,
                trackId = trackId,
                holdSeekDirection = if (onSeek != null) -1 else 0,
                seekEnabled = seekEnabled,
                controlsLocked = controlsLocked,
                onBlockedControl = onBlockedControl,
                onHoldSeekStep = { performHoldSeek(-1) },
            )
            if (isLoading) {
                Box(Modifier.size(playTouch), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        color = LocalPlayerAccent.current,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(if (compact) 30.dp else 38.dp),
                    )
                }
            } else {
                TransportGlyph(
                    icon = if (isPlaying) Res.drawable.ic_player_pause else Res.drawable.ic_player_play,
                    contentDescription = stringResource(if (isPlaying) Res.string.pause else Res.string.play),
                    size = playSize,
                    touchSize = playTouch,
                    onClick = onPlayPause,
                    haptic = if (isPlaying) Haptic.Pause else Haptic.Resume,
                    playPauseMotion = playPauseMotion,
                )
            }
            TransportGlyph(
                icon = Res.drawable.ic_player_next,
                contentDescription = stringResource(Res.string.widget_next),
                size = skipSize,
                touchSize = PLAYER_SKIP_TOUCH_SIZE,
                heightScale = PLAYER_SKIP_HEIGHT_SCALE,
                onClick = onNext,
                enabled = nextEnabled,
                haptic = Haptic.SkipNext,
                skipMotion = nextMotion,
                trackId = trackId,
                holdSeekDirection = if (onSeek != null) 1 else 0,
                seekEnabled = seekEnabled,
                controlsLocked = controlsLocked,
                onBlockedControl = onBlockedControl,
                onHoldSeekStep = { performHoldSeek(1) },
            )
        }
    }
}

/** ThinSlider's fixed touch target at the volume bar's size: 10dp + 22dp. */
internal val VOLUME_ROW_HEIGHT = 32.dp

/** The volume bar between its two speaker glyphs. */
@Composable
internal fun VolumeRow(
    /**
     * Read inside the row, so the level's tween recomposes the row alone rather
     * than the whole player around it.
     */
    value: () -> Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    val chrome = LocalPlayerChrome.current
    ExtensionSlot(UiSlot.PLAYER_VOLUME) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.VolumeDown,
                contentDescription = null,
                tint = LocalPlayerAccent.current.copy(alpha = 0.65f),
                modifier = Modifier.size(20.dp).vibrantChrome(chrome),
            )
            Spacer(Modifier.width(10.dp))
            ThinSlider(
                value = value(),
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                idleHeight = 6.dp,
                activeHeight = 10.dp,
                dragOnly = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            Icon(
                Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = null,
                tint = LocalPlayerAccent.current.copy(alpha = 0.65f),
                modifier = Modifier.size(20.dp).vibrantChrome(chrome),
            )
        }
    }
}


/** How much more of the ink [CircleGlyph]'s disc takes than its plain white — 0.45 at rest, 0.85 lit. */
private const val CIRCLE_DISC_DODGE_GAIN = 2.5f

/**
 * Translucent circular button used for the track menu and the like control.
 *
 * [active] brightens the disc rather than only the glyph: this sits on album
 * artwork of any colour, and a white icon on a white-ish sleeve has no tint
 * change left to make. The filled star carries the state as a shape too —
 * see [BitChordIcons.StarFilled].
 */
@Composable
internal fun CircleGlyph(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    active: Boolean = false,
    haptic: Haptic = Haptic.Tap,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val discAlpha by animateFloatAsState(
        targetValue = if (active) 0.34f else 0.18f,
        label = "glyphDisc",
    )
    val chrome = LocalPlayerChrome.current
    Box(
        modifier = modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.play(haptic)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        // The disc carries the blend, dodged as the bottom row's glyphs are, and
        // the glyph sits on it in plain white. The ink is mixed in at a few times
        // the plain disc's strength: a dodge laid on this thinly is next to nothing.
        Box(
            Modifier
                .matchParentSize()
                .vibrantChrome(chrome)
                .background(discFill(chrome, discAlpha)),
        )
        Box(Modifier.matchParentSize().glassRim(CircleShape))
        Crossfade(
            targetState = icon,
            animationSpec = tween(durationMillis = 180),
            label = "playerMenuGlyph",
        ) { glyph ->
            Icon(
                imageVector = glyph,
                contentDescription = contentDescription,
                tint = LocalPlayerAccent.current,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

private const val CIRCLE_DISC_ALPHA = 0.18f

internal fun discFill(chrome: Boolean, alpha: Float = CIRCLE_DISC_ALPHA): Color =
    if (chrome) {
        VibrantChromeInk.copy(alpha = (alpha * CIRCLE_DISC_DODGE_GAIN).coerceAtMost(1f))
    } else {
        Color.White.copy(alpha = alpha)
    }

@Composable
internal fun rememberAutoMixFrostHold(): () -> Boolean {
    val feed = PlayerPlatform.host.autoMixVisualState ?: return { false }
    val visual = feed.collectAsStateWithLifecycle()
    val hold = remember(visual) {
        derivedStateOf { visual.value?.let { it.mixActive || it.phase == AutoMixVisualPhase.ARMED } == true }
    }
    return { hold.value }
}

internal fun Modifier.glassFrost(hazeState: HazeState?, flat: Boolean): Modifier =
    if (flat || hazeState == null) {
        background(MenuFrostDark.copy(alpha = GLASS_FLAT_ALPHA))
    } else {
        liveMenuFrost(hazeState, MenuFrostDark, alpha = GLASS_SLAB_ALPHA)
    }

@Composable
internal fun GlassDiscPair(
    hazeState: HazeState?,
    overlayOpen: () -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val reduceDynamicBlur by PlayerSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val autoMixHold = rememberAutoMixFrostHold()
    Box(modifier) {
        Box(
            Modifier
                .matchParentSize()
                .clip(DiscPairShape)
                .glassFrost(hazeState, flat = reduceDynamicBlur || overlayOpen() || autoMixHold()),
        )
        Row(verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

private val DiscPairShape = GenericShape { size, _ ->
    val d = size.height
    addOval(Rect(0f, 0f, d, d))
    if (size.width >= d * 1.5f) addOval(Rect(size.width - d, 0f, size.width, d))
}

internal fun Modifier.glassRim(shape: Shape): Modifier = border(
    width = 1.dp,
    brush = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.42f),
        1f to Color.White.copy(alpha = 0.14f),
    ),
    shape = shape,
)

/**
 * Transport / bottom glyphs. The circular clip belongs on the touch target,
 * never on the [Icon] — clipping the icon itself shaves the corners off wide
 * glyphs like fast-forward and the queue list.
 */
@Composable
private fun TransportGlyph(
    icon: DrawableResource,
    contentDescription: String,
    size: androidx.compose.ui.unit.Dp,
    touchSize: androidx.compose.ui.unit.Dp = size,
    onClick: () -> Unit,
    enabled: Boolean = true,
    haptic: Haptic = Haptic.Tap,
    /** Vertical squash of the glyph alone; its width and touch box are untouched. */
    heightScale: Float = 1f,
    skipMotion: PlayerSkipMotion? = null,
    skipPrevious: Boolean = false,
    playPauseMotion: ExpandedPlayPauseMotion? = null,
    trackId: String = "",
    holdSeekDirection: Int = 0,
    seekEnabled: Boolean = false,
    controlsLocked: Boolean = false,
    onBlockedControl: () -> Unit = {},
    onHoldSeekStep: () -> Boolean = { false },
) {
    val haptics = rememberHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    val alpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.3f,
        label = "transportAlpha",
    )
    val glyphTint = LocalPlayerAccent.current.copy(alpha = alpha)
    val tapGesture = if (holdSeekDirection != 0) {
        Modifier.transportTapOrHoldSeek(
            trackId = trackId,
            tapEnabled = enabled,
            seekEnabled = seekEnabled,
            controlsLocked = controlsLocked,
            onBlockedControl = onBlockedControl,
            direction = holdSeekDirection,
            interactionSource = interactionSource,
            onTap = {
                haptics.play(haptic)
                skipMotion?.onTap()
                playPauseMotion?.onTap()
                onClick()
            },
            onHoldSeekStep = onHoldSeekStep,
        )
    } else {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
        ) {
            haptics.play(haptic)
            skipMotion?.onTap()
            playPauseMotion?.onTap()
            onClick()
        }
    }
    Box(
        modifier = Modifier
            .size(touchSize)
            .then(
                if (skipMotion != null) Modifier.playerSkipPressCircle(
                    motion = skipMotion,
                    interactionSource = interactionSource,
                    enabled = enabled,
                    tint = glyphTint,
                    glyphSize = size,
                    diameter = PLAYER_PRESS_CIRCLE_DIAMETER,
                ) else if (playPauseMotion != null) Modifier.expandedPlayPausePressCircle(
                    motion = playPauseMotion,
                    interactionSource = interactionSource,
                    tint = glyphTint,
                    glyphSize = size,
                    diameter = PLAYER_PRESS_CIRCLE_DIAMETER,
                ) else Modifier,
            )
            .then(tapGesture),
        contentAlignment = Alignment.Center,
    ) {
        if (skipMotion != null) {
            PlayerSkipGlyph(
                motion = skipMotion,
                contentDescription = contentDescription,
                tint = glyphTint,
                modifier = Modifier
                    .size(size)
                    .then(if (heightScale != 1f) Modifier.graphicsLayer { scaleY = heightScale } else Modifier),
                previous = skipPrevious,
            )
        } else if (playPauseMotion != null) {
            ExpandedPlayPauseGlyph(
                motion = playPauseMotion,
                interactionSource = interactionSource,
                playPainter = painterResource(Res.drawable.ic_player_play),
                pausePainter = painterResource(Res.drawable.ic_player_pause),
                contentDescription = contentDescription,
                tint = glyphTint,
                modifier = Modifier.size(size),
            )
        } else {
            Icon(
                painter = painterResource(icon),
                contentDescription = contentDescription,
                tint = glyphTint,
                modifier = Modifier
                    .size(size)
                    .then(if (heightScale != 1f) Modifier.graphicsLayer { scaleY = heightScale } else Modifier),
            )
        }
    }
}

private val PLAYER_PRESS_CIRCLE_DIAMETER = 60.dp

/** The skip glyphs' width, and their touch box, beside the larger play button. */
private val PLAYER_SKIP_ICON_SIZE = 53.dp
private val PLAYER_SKIP_TOUCH_SIZE = 53.dp

/**
 * The skip glyphs are drawn a little flatter than they are wide, so the pair
 * reads lower and longer next to the play button without losing any width.
 */
private const val PLAYER_SKIP_HEIGHT_SCALE = 0.85f

