package com.music.bitchord.ui.player.controls

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.seek_back_seconds
import com.music.bitchord.sharedui.resources.seek_forward_seconds
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.uptimeMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

internal const val SEEK_FEEDBACK_HOLD_MS = 850L
internal const val SEEK_HOLD_REPEAT_MS = 350L
internal const val DOUBLE_TAP_LEFT_BOUND = 0.45f
internal const val DOUBLE_TAP_RIGHT_BOUND = 0.55f
internal const val MAX_QUICK_TAP_MS = 260L

private val SEEK_PILL_FILL = Color(0xEB141418)
private val SEEK_PILL_RIM = Color.White.copy(alpha = 0.22f)
private val SEEK_PILL_PAD_H = 16.dp
private val SEEK_PILL_PAD_V = 8.dp
private val SEEK_PILL_RIM_WIDTH = 0.75.dp

/** Result of one relative seek step, including the accumulated badge seconds for chained taps/holds. */
internal data class SeekStepResult(
    val targetMs: Long,
    val direction: Int,
    val accumulatedSeconds: Int,
    val changedPosition: Boolean,
)

/**
 * Computes a clamped absolute seek position for a relative jump.
 * Returns `null` when duration is unknown/non-positive (live stream or still loading) or delta is zero.
 */
internal fun computeRelativeSeekTarget(
    currentMs: Long,
    deltaMs: Long,
    durationMs: Long,
): Long? {
    if (durationMs <= 0L || deltaMs == 0L) return null
    val base = currentMs.coerceIn(0L, durationMs)
    return (base + deltaMs).coerceIn(0L, durationMs)
}

/**
 * Physical left/right classification for artwork double-tap seek:
 * `-1` for left (< 45%), `+1` for right (> 55%), `0` for center dead zone.
 * Physical left/right is preserved intentionally even in RTL locales to match timeline direction.
 */
internal fun classifyArtworkSeekSide(x: Float, width: Float): Int {
    if (width <= 0f) return 0
    return when {
        x < width * DOUBLE_TAP_LEFT_BOUND -> -1
        x > width * DOUBLE_TAP_RIGHT_BOUND -> 1
        else -> 0
    }
}

/**
 * Pure state machine that chains rapid double-taps or continuous hold repeats
 * off the last computed target position instead of lagging behind player position ticks.
 */
internal class SeekChainTracker(private val windowMs: Long = SEEK_FEEDBACK_HOLD_MS) {
    private var lastTrackId: String? = null
    private var lastDirection: Int = 0
    private var lastEventAtMs: Long = Long.MIN_VALUE
    private var lastTargetMs: Long? = null
    private var accumulatedSeconds: Int = 0

    fun step(
        trackId: String,
        currentPositionMs: Long,
        durationMs: Long,
        direction: Int,
        incrementSeconds: Int,
        nowMs: Long,
    ): SeekStepResult? {
        if (durationMs <= 0L || direction == 0 || incrementSeconds <= 0) return null
        val stepSign = if (direction < 0) -1 else 1
        val continuing = lastTrackId == trackId &&
            lastDirection == stepSign &&
            lastTargetMs != null &&
            lastEventAtMs != Long.MIN_VALUE &&
            nowMs >= lastEventAtMs &&
            nowMs - lastEventAtMs <= windowMs
        val baseMs = if (continuing) lastTargetMs!! else currentPositionMs
        val deltaMs = stepSign * incrementSeconds * 1_000L
        val targetMs = computeRelativeSeekTarget(baseMs, deltaMs, durationMs) ?: return null
        val changed = targetMs != baseMs.coerceIn(0L, durationMs)
        val totalSeconds = if (continuing) {
            if (changed) accumulatedSeconds + incrementSeconds else accumulatedSeconds
        } else {
            incrementSeconds
        }
        lastTrackId = trackId
        lastDirection = stepSign
        lastEventAtMs = nowMs
        lastTargetMs = targetMs
        accumulatedSeconds = totalSeconds
        return SeekStepResult(
            targetMs = targetMs,
            direction = stepSign,
            accumulatedSeconds = totalSeconds,
            changedPosition = changed,
        )
    }

    fun reset() {
        lastTrackId = null
        lastDirection = 0
        lastEventAtMs = Long.MIN_VALUE
        lastTargetMs = null
        accumulatedSeconds = 0
    }
}

@Stable
internal class PlayerSeekFeedbackState {
    var direction by mutableIntStateOf(0)
        private set
    var accumulatedSeconds by mutableIntStateOf(0)
        private set
    var generation by mutableIntStateOf(0)
        private set
    var visible by mutableStateOf(false)
        private set

    fun show(direction: Int, seconds: Int) {
        this.direction = if (direction < 0) -1 else 1
        this.accumulatedSeconds = seconds
        this.generation++
        this.visible = true
    }

    fun clear() {
        visible = false
    }
}

@Stable
internal class PlayerSeekSession(
    val tracker: SeekChainTracker,
    val feedback: PlayerSeekFeedbackState,
)

/** Shared per-player seek session so hold-Previous/Next and double-tap artwork drive one unified popup. */
internal val LocalPlayerSeekSession = compositionLocalOf<PlayerSeekSession?> { null }

@Composable
internal fun rememberPlayerSeekSession(trackId: String): PlayerSeekSession {
    val tracker = remember { SeekChainTracker() }
    val feedback = rememberPlayerSeekFeedback(trackId, tracker)
    return remember(tracker, feedback) { PlayerSeekSession(tracker, feedback) }
}

@Composable
internal fun formatSeekFeedbackLabel(direction: Int, accumulatedSeconds: Int): String = when {
    accumulatedSeconds <= 0 || direction == 0 -> ""
    direction < 0 -> "« ${stringResource(Res.string.seek_back_seconds, accumulatedSeconds)}"
    else -> "${stringResource(Res.string.seek_forward_seconds, accumulatedSeconds)} »"
}

@Composable
internal fun rememberPlayerSeekFeedback(
    trackId: String,
    tracker: SeekChainTracker,
): PlayerSeekFeedbackState {
    val state = remember { PlayerSeekFeedbackState() }
    LaunchedEffect(trackId) {
        tracker.reset()
        state.clear()
    }
    LaunchedEffect(state.generation, state.visible) {
        if (!state.visible) return@LaunchedEffect
        delay(SEEK_FEEDBACK_HOLD_MS)
        tracker.reset()
        state.clear()
    }
    return state
}

/**
 * Uniform bottom-center seek toast pill shown across all Now Playing skins, panels, and orientations.
 */
@Composable
internal fun BottomSeekToast(
    feedback: PlayerSeekFeedbackState,
    reduceAnimation: Boolean,
    modifier: Modifier = Modifier,
) {
    val enter = if (reduceAnimation) fadeIn(snap()) else fadeIn(tween(120)) + slideInVertically(tween(140)) { it / 3 }
    val exit = if (reduceAnimation) fadeOut(snap()) else fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 3 }
    AnimatedVisibility(
        visible = feedback.visible && feedback.accumulatedSeconds > 0 && feedback.direction != 0,
        enter = enter,
        exit = exit,
        modifier = modifier,
    ) {
        val text = formatSeekFeedbackLabel(feedback.direction, feedback.accumulatedSeconds)
        Box(
            modifier = Modifier
                .background(SEEK_PILL_FILL, RoundedCornerShape(999.dp))
                .border(SEEK_PILL_RIM_WIDTH, SEEK_PILL_RIM, RoundedCornerShape(999.dp))
                .padding(horizontal = SEEK_PILL_PAD_H, vertical = SEEK_PILL_PAD_V),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    lineHeight = 16.sp,
                ),
                color = Color.White,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Replaces plain `.clickable` on transport skip buttons:
 * - Short tap fires [onTap] if [tapEnabled] (or [onBlockedControl] if [controlsLocked]).
 * - Long hold steps backward/forward repeatedly every [SEEK_HOLD_REPEAT_MS] via [onHoldSeekStep]
 *   and suppresses [onTap] on release so holding never skips a track.
 * - Preserves [PressInteraction] events so existing press scale/circle animations keep working.
 */
internal fun Modifier.transportTapOrHoldSeek(
    trackId: String,
    tapEnabled: Boolean,
    seekEnabled: Boolean,
    controlsLocked: Boolean,
    onBlockedControl: () -> Unit,
    direction: Int,
    interactionSource: MutableInteractionSource,
    onTap: () -> Unit,
    onHoldSeekStep: () -> Boolean,
    onHoldStateChanged: (Boolean) -> Unit = {},
): Modifier = composed {
    val latestTapEnabled by rememberUpdatedState(tapEnabled)
    val latestSeekEnabled by rememberUpdatedState(seekEnabled)
    val latestLocked by rememberUpdatedState(controlsLocked)
    val latestBlocked by rememberUpdatedState(onBlockedControl)
    val latestOnTap by rememberUpdatedState(onTap)
    val latestHoldStep by rememberUpdatedState(onHoldSeekStep)
    val latestHoldState by rememberUpdatedState(onHoldStateChanged)
    val scope = rememberCoroutineScope()

    Modifier
        .semantics(mergeDescendants = true) {
            role = Role.Button
            if (!tapEnabled && !controlsLocked) disabled()
            onClick {
                when {
                    controlsLocked -> { onBlockedControl(); true }
                    tapEnabled -> { onTap(); true }
                    else -> false
                }
            }
        }
        .focusable(enabled = tapEnabled || seekEnabled || controlsLocked, interactionSource = interactionSource)
        .onKeyEvent { event ->
            when (event.key) {
                Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.Spacebar -> {
                    if (!controlsLocked && !tapEnabled) return@onKeyEvent false
                    if (event.type == KeyEventType.KeyUp) {
                        if (controlsLocked) onBlockedControl() else onTap()
                    }
                    true
                }
                else -> false
            }
        }
        .pointerInput(trackId, direction, interactionSource) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = true)
                if (!latestTapEnabled && !latestSeekEnabled && !latestLocked) return@awaitEachGesture
                val press = PressInteraction.Press(down.position)
                scope.launch { interactionSource.emit(press) }
                val maxMove = viewConfiguration.touchSlop * 2f
                val holdTimeoutMs = viewConfiguration.longPressTimeoutMillis
                var released = false
                var cancelled = false
                var holding = false

                try {
                    // Phase 1: wait up to longPressTimeoutMillis for lift, cancel, or leaving slop.
                    val startResult = withTimeoutOrNull(holdTimeoutMs) {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || change.isConsumed) {
                                cancelled = true
                                return@withTimeoutOrNull true
                            }
                            if ((change.position - down.position).getDistance() > maxMove) {
                                cancelled = true
                                return@withTimeoutOrNull true
                            }
                            if (!change.pressed) {
                                change.consume()
                                released = true
                                return@withTimeoutOrNull true
                            }
                        }
                    }

                    if (startResult == null && !cancelled && !released) {
                        // Phase 2: long-press reached -> enter hold-to-seek loop.
                        if (latestLocked) {
                            latestBlocked()
                            waitForReleaseOrCancel(down.id, consumeMoves = true)
                        } else if (latestSeekEnabled) {
                            holding = true
                            latestHoldState(true)
                            var keepRepeating = latestHoldStep()
                            var lifted = false
                            while (keepRepeating && !lifted) {
                                lifted = withTimeoutOrNull(SEEK_HOLD_REPEAT_MS) {
                                    waitForReleaseOrCancel(down.id, consumeMoves = true)
                                } != null
                                if (!lifted) keepRepeating = latestHoldStep()
                            }
                            if (!lifted) waitForReleaseOrCancel(down.id, consumeMoves = true)
                        } else {
                            // Track duration unknown / live stream: wait for release without accidental skip.
                            waitForReleaseOrCancel(down.id, consumeMoves = true)
                        }
                    } else if (released && !cancelled) {
                        if (latestLocked) {
                            latestBlocked()
                        } else if (latestTapEnabled) {
                            latestOnTap()
                        }
                    }
                } finally {
                    if (holding) latestHoldState(false)
                    scope.launch {
                        if (cancelled) interactionSource.emit(PressInteraction.Cancel(press))
                        else interactionSource.emit(PressInteraction.Release(press))
                    }
                }
            }
        }
}

private suspend fun AwaitPointerEventScope.waitForReleaseOrCancel(
    pointerId: PointerId,
    consumeMoves: Boolean = false,
) {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Main)
        val change = event.changes.firstOrNull { it.id == pointerId } ?: return
        if (!change.pressed) {
            change.consume()
            return
        }
        if (consumeMoves) change.consume()
    }
}

/**
 * Adds YouTube-style left/right double-tap artwork seek with rapid-tap chaining.
 * Feeds the shared [LocalPlayerSeekSession] so [BottomSeekToast] renders uniformly across all skins.
 *
 * Uses `requireUnconsumed = true` and short-tap duration guards so horizontal swipe-to-skip,
 * long-press layout picker, clickable buttons (e.g., Best Part pill, Poster lyrics),
 * Vinyl tonearm drags, and Speaker arc drags remain completely unaffected.
 */
@Composable
internal fun Modifier.doubleTapArtworkSeek(
    enabled: Boolean,
    trackId: String,
    durationMs: Long,
    currentPositionMs: () -> Long,
    controlsLocked: Boolean,
    onBlockedControl: () -> Unit,
    onSeek: (Long) -> Unit,
    reduceAnimation: Boolean,
    maxStartY: () -> Float = { Float.POSITIVE_INFINITY },
    consumeDoubleTap: Boolean = true,
    useSharedSession: Boolean = true,
    externalFeedback: PlayerSeekFeedbackState? = null,
    externalTracker: SeekChainTracker? = null,
): Modifier {
    val seekSeconds by PlayerSettings.seekIncrementSeconds.collectAsStateWithLifecycle()
    val settingEnabled by PlayerSettings.doubleTapArtworkToSeek.collectAsStateWithLifecycle()
    val effectiveEnabled = enabled && settingEnabled
    val haptics = rememberHaptics()
    val shared = if (useSharedSession) LocalPlayerSeekSession.current else null
    val tracker = externalTracker ?: shared?.tracker ?: remember { SeekChainTracker() }
    val feedback = externalFeedback ?: shared?.feedback ?: rememberPlayerSeekFeedback(trackId, tracker)

    val latestEnabled by rememberUpdatedState(effectiveEnabled)
    val latestConsumeDoubleTap by rememberUpdatedState(consumeDoubleTap)
    val latestTrackId by rememberUpdatedState(trackId)
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestPositionMs by rememberUpdatedState(currentPositionMs)
    val latestLocked by rememberUpdatedState(controlsLocked)
    val latestBlocked by rememberUpdatedState(onBlockedControl)
    val latestOnSeek by rememberUpdatedState(onSeek)
    val latestSeekSeconds by rememberUpdatedState(seekSeconds)
    val latestMaxStartY by rememberUpdatedState(maxStartY)

    val gesture = if (!effectiveEnabled) {
        Modifier
    } else {
        Modifier.pointerInput(trackId) {
            var pendingSide = 0
            var pendingUpMs = Long.MIN_VALUE
            var chainingSide = 0
            var lastChainAtMs = Long.MIN_VALUE
            val doubleTapTimeoutMs = viewConfiguration.doubleTapTimeoutMillis
            val maxMove = viewConfiguration.touchSlop

            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = true)
                val limitY = latestMaxStartY()
                if (!latestEnabled || down.position.y > limitY) return@awaitEachGesture
                val downSide = classifyArtworkSeekSide(down.position.x, size.width.toFloat())
                if (downSide == 0) {
                    pendingSide = 0
                    chainingSide = 0
                    return@awaitEachGesture
                }
                var moved = false
                var consumed = false
                var upChange: androidx.compose.ui.input.pointer.PointerInputChange? = null
                var upTimeMs = down.uptimeMillis
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                    if (change.isConsumed) {
                        consumed = true
                        return@awaitEachGesture
                    }
                    if ((change.position - down.position).getDistance() > maxMove) {
                        moved = true
                        return@awaitEachGesture
                    }
                    if (!change.pressed) {
                        upChange = change
                        upTimeMs = change.uptimeMillis
                        break
                    }
                }
                if (moved || consumed || upTimeMs - down.uptimeMillis > MAX_QUICK_TAP_MS) return@awaitEachGesture
                val isChainTap = chainingSide == downSide &&
                    lastChainAtMs != Long.MIN_VALUE &&
                    upTimeMs - lastChainAtMs <= SEEK_FEEDBACK_HOLD_MS
                val isDoubleTap = pendingSide == downSide &&
                    pendingUpMs != Long.MIN_VALUE &&
                    down.uptimeMillis - pendingUpMs <= doubleTapTimeoutMs

                if (isChainTap || isDoubleTap) {
                    if (isChainTap || (isDoubleTap && latestConsumeDoubleTap)) {
                        upChange?.consume()
                    }
                    if (latestLocked) {
                        latestBlocked()
                        pendingSide = 0
                        chainingSide = 0
                        return@awaitEachGesture
                    }
                    val step = tracker.step(
                        trackId = latestTrackId,
                        currentPositionMs = latestPositionMs(),
                        durationMs = latestDurationMs,
                        direction = downSide,
                        incrementSeconds = latestSeekSeconds,
                        nowMs = upTimeMs,
                    )
                    if (step != null) {
                        chainingSide = downSide
                        lastChainAtMs = upTimeMs
                        pendingSide = 0
                        pendingUpMs = Long.MIN_VALUE
                        haptics.play(Haptic.Tap)
                        latestOnSeek(step.targetMs)
                        feedback.show(step.direction, step.accumulatedSeconds)
                    }
                } else {
                    pendingSide = downSide
                    pendingUpMs = upTimeMs
                    chainingSide = 0
                    lastChainAtMs = Long.MIN_VALUE
                }
            }
        }
    }

    return this.then(gesture)
}

/**
 * Helper to execute one step of hold-to-seek for transport buttons, updating [feedback] and triggering [haptic].
 * Returns `true` when the caller should continue repeating while held.
 */
internal fun performHoldSeekStep(
    tracker: SeekChainTracker,
    feedback: PlayerSeekFeedbackState,
    trackId: String,
    currentPositionMs: Long,
    durationMs: Long,
    direction: Int,
    incrementSeconds: Int,
    onSeek: (Long) -> Unit,
    onHaptic: () -> Unit,
): Boolean {
    val step = tracker.step(
        trackId = trackId,
        currentPositionMs = currentPositionMs,
        durationMs = durationMs,
        direction = direction,
        incrementSeconds = incrementSeconds,
        nowMs = uptimeMillis(),
    ) ?: return false
    if (step.changedPosition) {
        onHaptic()
        onSeek(step.targetMs)
    }
    feedback.show(step.direction, step.accumulatedSeconds)
    return step.changedPosition
}

/**
 * Reads `seekIncrementSeconds` safely for non-Composable callers (e.g. hardware key events / tests).
 */
internal fun safeSeekIncrementMs(): Long = runCatching {
    PlayerSettings.seekIncrementSeconds.value.coerceIn(1, 20) * 1_000L
}.getOrDefault(10_000L)
