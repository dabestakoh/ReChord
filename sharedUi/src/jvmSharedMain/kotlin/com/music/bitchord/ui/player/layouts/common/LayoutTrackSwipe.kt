package com.music.bitchord.ui.player.layouts.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import com.music.bitchord.data.model.Song
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics
import com.music.bitchord.ui.player.controls.doubleTapArtworkSeek
import com.music.bitchord.ui.player.uptimeMillis
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Stable
internal class LayoutTrackSwipe(private val scope: CoroutineScope) {
    var offset by mutableFloatStateOf(0f)
        private set
    var isDragging by mutableStateOf(false)
        private set
    var incomingDrop by mutableFloatStateOf(0f)
        private set
    var outgoingLift by mutableFloatStateOf(0f)
        private set
    var isButtonSwapping by mutableStateOf(false)
        private set
    var landed by mutableStateOf(true)
        private set

    private var job: Job? = null
    private var awaitingId by mutableStateOf<String?>(null)
    private var requestedTrack by mutableStateOf<String?>(null)
    private var requestedDirection by mutableFloatStateOf(0f)
    private var lastCommittedSwipeId by mutableStateOf<String?>(null)

    // A new song seen in composition, before [update] starts its motion. Not state: [update] clears it
    // in the same pass, together with the state that readers of the elevation observe.
    private var arrivingId: String? = null

    /** Marks [trackId] as arriving, so its first frame is already lifted however the change was made. */
    fun markArriving(trackId: String) {
        arrivingId = trackId
    }

    fun isSwipeCommittedPending(trackId: String): Boolean =
        awaitingId == trackId || lastCommittedSwipeId == trackId

    fun consumeLastTrackSwipeCommitted(trackId: String): Boolean {
        if (lastCommittedSwipeId != trackId) return false
        lastCommittedSwipeId = null
        return true
    }

    // The promoted cover may already be composed before the swipe's SideEffect settles the offset.
    fun artworkOffset(currentTrack: Song): Float = when {
        currentTrack.swipeIdentity == awaitingId -> 0f
        currentTrack.swipeIdentity == requestedTrack && requestedDirection != 0f -> -requestedDirection
        else -> offset
    }

    /**
     * How far the current song's artwork is lifted (0 to 1). Worked out rather than stored, so that a song which
     * has only just become the current one is already lifted on its first frame.
     */
    fun currentDropElevation(currentTrack: Song): Float = when {
        currentTrack.swipeIdentity == arrivingId -> 1f
        currentTrack.swipeIdentity == awaitingId -> 1f
        currentTrack.swipeIdentity == requestedTrack && requestedDirection != 0f -> 1f
        isButtonSwapping -> 1f
        else -> maxOf(incomingDrop, (kotlin.math.abs(offset) * 1.6f).coerceIn(0f, 1f))
    }

    /** The same for a neighbour: lifting off as a button changes the song, and held up throughout a swipe. */
    fun neighborDropElevation(currentTrack: Song): Float = when {
        currentTrack.swipeIdentity == requestedTrack && requestedDirection != 0f -> 0f
        isButtonSwapping -> outgoingLift
        else -> 1f
    }

    /** Whether the current song's artwork is in place: centred, set down and not being dragged. */
    fun hasLanded(currentTrack: Song): Boolean = when {
        currentTrack.swipeIdentity == awaitingId -> false
        currentTrack.swipeIdentity == requestedTrack && requestedDirection != 0f -> false
        isDragging || isButtonSwapping -> false
        else -> landed && incomingDrop <= 0.001f && kotlin.math.abs(offset) <= 0.001f
    }

    fun start() {
        job?.cancel()
        awaitingId = null
        requestedTrack = null
        isButtonSwapping = false
        outgoingLift = 0f
        isDragging = true
        landed = false
    }

    fun expectTrack(target: Song?, direction: Float) {
        requestedTrack = target?.swipeIdentity
        requestedDirection = direction
    }

    fun drag(delta: Float, canPrevious: Boolean, canNext: Boolean) {
        val target = offset + delta
        val hasNeighbor = if (target < 0f) canNext else canPrevious
        offset = if (hasNeighbor) target.coerceIn(-1f, 1f) else {
            (offset + delta * 0.21f).coerceIn(-0.17f, 0.17f)
        }
    }

    fun end(target: Float, speed: Float, next: Song?, reduced: Boolean, skip: () -> Unit) {
        job?.cancel()
        awaitingId = next?.swipeIdentity
        job = scope.launch {
            if (reduced) offset = 0f else settle(target, speed)
            if (next != null) {
                skip()
                // Previous may restart the current song, or the playback queue can
                // change during the gesture. Recover if the intended item does not arrive.
                delay(1000)
                awaitingId = null
                isDragging = false
                settle(0f, 0f)
                incomingDrop = 0f
                landed = true
            } else {
                isDragging = false
                incomingDrop = 0f
                landed = true
            }
        }
    }

    fun update(song: Song, direction: Float, animate: Boolean, lift: Boolean) {
        job?.cancel()
        arrivingId = null
        val committed = awaitingId == song.swipeIdentity
        lastCommittedSwipeId = if (committed) song.swipeIdentity else null
        val motionDirection = if (requestedTrack == song.swipeIdentity) requestedDirection else direction
        awaitingId = null
        requestedTrack = null
        isDragging = false
        if (!animate) {
            offset = 0f
            incomingDrop = 0f
            outgoingLift = 0f
            isButtonSwapping = false
            landed = true
            return
        }
        if (!lift) {
            incomingDrop = 0f
            outgoingLift = 0f
            isButtonSwapping = false
            landed = true
            if (motionDirection == 0f || committed) {
                offset = 0f
                return
            }
            offset = -motionDirection
            job = scope.launch { settle(0f, 0f) }
            return
        }
        if (committed) {
            // The swipe has already brought the artwork to the centre, lifted: set it straight down.
            offset = 0f
            isButtonSwapping = false
            outgoingLift = 0f
            incomingDrop = 1f
            landed = false
            job = scope.launch {
                Animatable(1f).animateTo(0f, spring(dampingRatio = 0.86f, stiffness = 360f)) {
                    incomingDrop = value
                }
                incomingDrop = 0f
                landed = true
            }
            return
        }
        if (motionDirection == 0f) {
            // Chosen from the queue, search or another device: with nowhere to slide from, it is just set down.
            offset = 0f
            isButtonSwapping = false
            outgoingLift = 0f
            incomingDrop = 1f
            landed = false
            job = scope.launch {
                delay(70L)
                Animatable(1f).animateTo(0f, spring(dampingRatio = 0.86f, stiffness = 360f)) {
                    incomingDrop = value
                }
                incomingDrop = 0f
                landed = true
            }
            return
        }
        // Next, Previous or the song ending. The new song is already the current one, so it starts a full step
        // aside: that leaves the outgoing artwork in the centre while it is lifted out.
        offset = -motionDirection
        isButtonSwapping = true
        outgoingLift = 0f
        incomingDrop = 1f
        landed = false
        job = scope.launch {
            // Lift the old one out,
            Animatable(0f).animateTo(1f, tween(90, easing = FastOutSlowInEasing)) {
                outgoingLift = value
            }
            outgoingLift = 1f
            // slide both across,
            Animatable(offset).animateTo(0f, tween(230, easing = FastOutSlowInEasing)) {
                offset = value
            }
            offset = 0f
            isButtonSwapping = false
            outgoingLift = 0f
            // then set the new one down.
            Animatable(1f).animateTo(0f, spring(dampingRatio = 0.86f, stiffness = 360f)) {
                incomingDrop = value
            }
            incomingDrop = 0f
            landed = true
        }
    }

    private suspend fun settle(target: Float, velocity: Float) {
        Animatable(offset).animateTo(
            target,
            spring(dampingRatio = 0.92f, stiffness = 460f, visibilityThreshold = 0.001f),
            initialVelocity = velocity.coerceIn(-4f, 4f),
        ) { offset = value }
        offset = target
    }
}

internal val Song.swipeIdentity: String get() = queueEntryId ?: videoId

@Composable
internal fun rememberLayoutTrackSwipe(
    song: Song,
    previous: Song?,
    next: Song?,
    animate: Boolean,
    /** The artwork is lifted out and set down as songs change, rather than only sliding. */
    lift: Boolean,
): LayoutTrackSwipe {
    val scope = rememberCoroutineScope()
    val swipe = remember { LayoutTrackSwipe(scope) }
    var last by remember { mutableStateOf(song) }
    var oldNext by remember { mutableStateOf(next) }
    var oldPrevious by remember { mutableStateOf(previous) }
    // Covers changes no button or swipe announced: a song ending, a headset or notification control.
    if (animate && lift && last.swipeIdentity != song.swipeIdentity) swipe.markArriving(song.swipeIdentity)
    SideEffect {
        if (last.swipeIdentity != song.swipeIdentity) {
            val direction = when (song.swipeIdentity) {
                oldNext?.swipeIdentity -> -1f
                oldPrevious?.swipeIdentity -> 1f
                else -> when (song.videoId) {
                    oldNext?.videoId -> -1f
                    oldPrevious?.videoId -> 1f
                    else -> 0f
                }
            }
            swipe.update(song, direction, animate, lift)
        }
        last = song
        oldNext = next
        oldPrevious = previous
    }
    return swipe
}

@Composable
internal fun Modifier.layoutTrackGesture(
    swipe: LayoutTrackSwipe,
    previous: Song?,
    next: Song?,
    artworkStride: Float,
    reduced: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    controlsLocked: Boolean = false,
    onBlockedControl: () -> Unit = {},
    maxStartY: () -> Float = { Float.POSITIVE_INFINITY },
): Modifier {
    val haptics = rememberHaptics()
    val latestPrevious by rememberUpdatedState(previous)
    val latestNext by rememberUpdatedState(next)
    val latestPreviousAction by rememberUpdatedState(onPrevious)
    val latestNextAction by rememberUpdatedState(onNext)
    val locked by rememberUpdatedState(controlsLocked)
    val blocked by rememberUpdatedState(onBlockedControl)
    val latestMaxStartY by rememberUpdatedState(maxStartY)
    return pointerInput(swipe, reduced, artworkStride) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            if (down.position.y > latestMaxStartY()) return@awaitEachGesture
            val width = size.width.coerceAtLeast(1).toFloat()
            val stride = width * artworkStride
            val velocity = VelocityTracker()
            velocity.addPosition(down.uptimeMillis, down.position)
            var travelled = 0f
            fun move(change: PointerInputChange, delta: Float) {
                velocity.addPosition(change.uptimeMillis, change.position)
                travelled += delta / stride
                if (!reduced) swipe.drag(delta / stride, latestPrevious != null, latestNext != null)
                change.consume()
            }
            val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { change, delta ->
                swipe.start()
                move(change, delta)
            } ?: return@awaitEachGesture
            val released = horizontalDrag(slop.id) { change -> move(change, change.positionChange().x) }
            val speed = velocity.calculateVelocity().x / stride
            val direction = when {
                !released -> 0f
                (travelled < -0.40f || speed < -1.0f) && latestNext != null -> -1f
                (travelled > 0.40f || speed > 1.0f) && latestPrevious != null -> 1f
                else -> 0f
            }
            if (direction != 0f && locked) {
                blocked()
                swipe.end(0f, speed, null, reduced) {}
                return@awaitEachGesture
            }
            val target = when (direction) {
                -1f -> latestNext
                1f -> latestPrevious
                else -> null
            }
            swipe.end(direction, speed, target, reduced) {
                if (direction < 0f) {
                    haptics.play(Haptic.SkipNext)
                    latestNextAction()
                } else {
                    haptics.play(Haptic.SkipPrevious)
                    latestPreviousAction()
                }
            }
        }
    }
}

/** The swipe between songs, the double-tap seek, and the hold that opens the layout picker. */
@Composable
internal fun Modifier.trackSwipeAndHold(
    args: LayoutPlayerArgs,
    swipe: LayoutTrackSwipe,
    stride: Float,
    maxStartY: () -> Float = { Float.POSITIVE_INFINITY },
    maxDoubleTapY: () -> Float = maxStartY,
    includeDoubleTap: Boolean = true,
): Modifier {
    val swiped = if (args.preview) this else layoutTrackGesture(
        swipe, args.previousSong, args.nextSong, stride, args.reduceAnimation, args.onSwipePrevious, args.onNext,
        args.controlsLocked, args.onBlockedControl, maxStartY,
    )
    val seekAction = args.onSeek
    val seeked = if (!includeDoubleTap || args.preview || seekAction == null) swiped else swiped.doubleTapArtworkSeek(
        enabled = args.canSeek && args.durationMs > 0L,
        trackId = args.song.videoId,
        durationMs = args.durationMs,
        currentPositionMs = { (args.shown() * args.durationMs).toLong() },
        controlsLocked = args.controlsLocked,
        onBlockedControl = args.onBlockedControl,
        onSeek = seekAction,
        reduceAnimation = args.reduceAnimation,
        maxStartY = maxDoubleTapY,
    )
    return seeked.openLayoutOnHold(args.onOpenPicker, maxStartY)
}

/** Whether a swipe has neighbouring artwork in view. Derived, so a drag does not recompose the player each frame. */
@Composable
internal fun LayoutTrackSwipe.rememberSliding(song: Song): State<Boolean> =
    remember(this, song) { derivedStateOf { abs(artworkOffset(song)) > 0.001f } }

/** Whether the song's artwork has come to rest in place after a change. */
@Composable
internal fun LayoutTrackSwipe.rememberLanded(song: Song, reduced: Boolean): State<Boolean> =
    remember(this, song, reduced) { derivedStateOf { reduced || hasLanded(song) } }

/** The title's opacity while it goes with artwork sliding off to one side. */
internal fun LayoutTrackSwipe.titleOpacity(song: Song): Float =
    (1f - abs(artworkOffset(song)) * 3.5f).coerceIn(0f, 1f)
