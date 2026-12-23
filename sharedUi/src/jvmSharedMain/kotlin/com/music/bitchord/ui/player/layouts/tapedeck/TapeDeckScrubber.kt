package com.music.bitchord.ui.player.layouts.tapedeck

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.formatTime
import com.music.bitchord.ui.player.layouts.common.artworkSeekControls
import com.music.bitchord.ui.player.layouts.common.seekArtwork
import kotlin.math.abs

// A drag this many times wider than it is tall is a swipe to another track, wherever on a reel it starts.
private const val SWIPE_SLOPE = 1.3f

/**
 * Whether a drag of [delta] from a touch [radial] away from a reel's centre turns the reel. Above and below
 * the hub a sideways drag runs along the reel too, so one that is mostly sideways is left to skip the track.
 */
internal fun turnsReel(radial: Offset, delta: Offset): Boolean {
    if (abs(delta.x) > abs(delta.y) * SWIPE_SLOPE) return false
    val length = radial.getDistance().coerceAtLeast(1f)
    val out = (delta.x * radial.x + delta.y * radial.y) / length
    val around = (delta.y * radial.x - delta.x * radial.y) / length
    return abs(around) > abs(out) * 1.15f
}

/**
 * Tracks continuous multi-revolution reel scrubbing by accumulating incremental frame-to-frame
 * angular deltas instead of comparing against the initial touch angle (which wraps at 180 degrees).
 */
internal class ReelScrubState {
    private var active = false
    private var centerX = 0f
    private var centerY = 0f
    private var previousAngle = 0f
    var progress: Float = 0f
        private set

    fun start(reelCenter: Offset, down: Offset, initialProgress: Float) {
        active = true
        centerX = reelCenter.x
        centerY = reelCenter.y
        previousAngle = angleAround(reelCenter, down)
        progress = initialProgress.coerceIn(0f, 1f)
    }

    fun update(current: Offset): Float {
        if (!active) return progress
        val angle = angleAround(Offset(centerX, centerY), current)
        val delta = shortestTurn(previousAngle, angle)
        previousAngle = angle
        progress = (progress - delta / 360f * REEL_SEEK_PER_TURN).coerceIn(0f, 1f)
        return progress
    }
}

/**
 * The Tape Deck layout's stand-in for [VinylTonearm]: grab either reel and turn it to wind the tape
 * forward (counter-clockwise, the way the reels play) or back, with the time shown under the album art. The reels count as "seated" (so they may
 * turn) once the track-change animation has landed them.
 */
@Composable
internal fun TapeDeckScrubber(
    shown: () -> Float,
    onScrub: ((Float) -> Unit)?,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
    onSeeking: (Boolean) -> Unit,
    reduced: Boolean,
    modifier: Modifier,
    durationMs: Long,
    mountTopInset: Int,
    maxDiscBottom: Float?,
    landscape: Boolean,
    recordLanded: Boolean,
    onNeedleSeated: (Boolean) -> Unit,
) {
    val whole by PlayerSettings.tapeDeckWholeReels.collectAsStateWithLifecycle()
    val level by PlayerSettings.tapeDeckReelsLevel.collectAsStateWithLifecycle()
    val reportSeated by rememberUpdatedState(onNeedleSeated)
    LaunchedEffect(recordLanded, reduced) { reportSeated(recordLanded || reduced) }
    var seeking by remember { mutableStateOf(false) }
    val scrubState = remember { ReelScrubState() }
    val timeAlpha by animateFloatAsState(
        if (seeking) 1f else 0f,
        animationSpec = if (reduced) snap() else tween(200),
        label = "reelSeekTime",
    )
    val measurer = rememberTextMeasurer()
    val timeStyle = MaterialTheme.typography.labelLarge.copy(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        shadow = Shadow(Color.Black.copy(alpha = 0.7f), blurRadius = 8f),
    )
    val gesture = Modifier.seekArtwork(
        shown, onScrub, onFinish, onCancel, claimDown = false,
        accepts = { bounds, down, _, initial ->
            val reel = ReelsGeometry(bounds, landscape, maxDiscBottom, whole, level).reelAt(down, 0f)
            if (reel != null) {
                scrubState.start(reel, down, initial)
                true
            } else {
                false
            }
        },
        // Turning a reel: the finger moves tangentially around its centre, letting radial/horizontal
        // track swipes and stationary long-presses pass through unconsumed.
        along = { bounds, down, delta ->
            val c = ReelsGeometry(bounds, landscape, maxDiscBottom, whole, level).reelAt(down, 0f)
            c != null && turnsReel(down - c, delta)
        },
        fraction = { _, _, current, _ -> scrubState.update(current) },
        onDragging = { seeking = it; onSeeking(it) },
    )
    Box(
        modifier
            .then(gesture)
            .artworkSeekControls(shown, durationMs, onScrub, onFinish)
            .drawWithCache {
                val g = ReelsGeometry(size, landscape, maxDiscBottom, whole, level)
                onDrawBehind {
                    if (g.radius <= 1f || timeAlpha <= 0.01f || durationMs <= 0L) return@onDrawBehind
                    val label = measurer.measure(formatTime((durationMs * shown().coerceIn(0f, 1f)).toLong()), timeStyle)
                    val pad = Offset(10.dp.toPx(), 4.dp.toPx())
                    val margin = 6.dp.toPx()
                    val minX = pad.x + margin
                    val maxX = (size.width - label.size.width - pad.x - margin).coerceAtLeast(minX)
                    val minY = mountTopInset + pad.y + margin
                    val bottomLimit = (maxDiscBottom?.takeIf { it > 0f } ?: size.height).coerceAtMost(size.height)
                    val maxY = (bottomLimit - label.size.height - pad.y - margin).coerceAtLeast(minY)
                    val raw = g.timeAnchor - Offset(label.size.width / 2f, label.size.height / 2f)
                    val at = Offset(raw.x.coerceIn(minX, maxX), raw.y.coerceIn(minY, maxY))
                    val pill = Size(label.size.width + pad.x * 2f, label.size.height + pad.y * 2f)
                    drawRoundRect(Color.Black.copy(alpha = 0.68f * timeAlpha), at - pad, pill, CornerRadius(pill.height / 2f))
                    drawText(label, Color.White.copy(alpha = timeAlpha), topLeft = at)
                }
            },
    )
}
