package com.music.bitchord.ui.player.layouts.speaker

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.data.settings.SpeakerAppearance
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics
import com.music.bitchord.ui.player.controls.LocalPlayerAccent
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.controls.formatTime
import com.music.bitchord.ui.player.layouts.common.seekArtwork
import com.music.bitchord.ui.player.uptimeMillis
import kotlin.math.PI
import kotlin.math.sin

/**
 * The Speaker layout's seek arc, drawn in place of the tonearm: a track round the frame with the song's progress
 * and a knob. Dragging along it seeks, and while it does the time shows beside its end (or under the whole speaker). It also lies
 * over the speaker, so it hears taps on the cone and passes them on as punches.
 */
@Composable
internal fun SpeakerScrubber(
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
    whole: Boolean,
    /** A look to follow instead of the saved one (Android TV keeps its own). */
    appearance: SpeakerAppearance? = null,
) {
    val reportSeated by rememberUpdatedState(onNeedleSeated)
    LaunchedEffect(recordLanded, reduced) { reportSeated(recordLanded || reduced) }
    val savedLook by PlayerSettings.speakerAppearance.collectAsStateWithLifecycle()
    val full = (appearance ?: savedLook).fullSpeaker
    var seeking by remember { mutableStateOf(false) }
    val knobGrow by animateFloatAsState(
        if (seeking) 1f else 0f,
        animationSpec = if (reduced) snap() else tween(180),
        label = "speakerKnob",
    )
    // The time shows only while seeking, as on the other deck layouts.
    val timeAlpha by animateFloatAsState(
        if (seeking) 1f else 0f,
        animationSpec = if (reduced) snap() else tween(180),
        label = "speakerSeekTime",
    )
    val accent = LocalPlayerAccent.current
    val arcColor = remember(accent) { lerp(lerp(Color(0xFFC9C6F2), accent, 0.35f), Color.White, 0.2f) }
    val measurer = rememberTextMeasurer()
    val haptics = rememberHaptics()
    val timeStyle = MaterialTheme.typography.labelLarge.copy(
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 6f),
    )
    val gesture = Modifier.seekArtwork(
        shown, onScrub, onFinish, onCancel, claimDown = true,
        accepts = { bounds, down, tolerance, _ ->
            SpeakerGeometry(bounds, mountTopInset, maxDiscBottom, landscape, whole, full = full).onArc(down, tolerance * 1.25f)
        },
        along = { _, _, _ -> true },
        fraction = { bounds, _, current, _ ->
            SpeakerGeometry(bounds, mountTopInset, maxDiscBottom, landscape, whole, full = full).progressAt(current)
        },
        onDragging = { seeking = it; onSeeking(it) },
    )
    val doubleTapSeekEnabled by PlayerSettings.doubleTapArtworkToSeek.collectAsStateWithLifecycle()
    val latestDoubleTapEnabled by rememberUpdatedState(doubleTapSeekEnabled)
    // A tap on the cone punches it. Nothing is claimed until the finger lifts, so swipes and seeks pass through.
    val punch = Modifier.pointerInput(mountTopInset, maxDiscBottom, landscape, whole, full) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val g = SpeakerGeometry(
                Size(size.width.toFloat(), size.height.toFloat()), mountTopInset, maxDiscBottom, landscape, whole, full = full,
            )
            val strength = g.punchAt(down.position)
            if (strength <= 0f) return@awaitEachGesture
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                if (change.isConsumed) return@awaitEachGesture
                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) return@awaitEachGesture
                if (!change.pressed) {
                    if (change.uptimeMillis - down.uptimeMillis > 500L) return@awaitEachGesture
                    // Leave the tap unconsumed when double-tap seek is on so left/right double-taps still seek.
                    if (!latestDoubleTapEnabled) change.consume()
                    haptics.play(if (strength > 0.85f) Haptic.Slam else Haptic.Tap)
                    val d = down.position - g.center
                    SpeakerStage.punch.value = SpeakerPunch(d.x / g.coneRadius, d.y / g.coneRadius, strength)
                    return@awaitEachGesture
                }
            }
        }
    }
    Box(
        modifier.then(gesture).then(punch).graphicsLayer {
            // Moves with the cabinet as a new song lands.
            val j = SpeakerStage.jolt.floatValue
            translationY = 2.dp.toPx() * j
        }.drawBehind {
            val g = SpeakerGeometry(size, mountTopInset, maxDiscBottom, landscape, whole, full = full)
            if (g.radius <= 0f) return@drawBehind
            val glow = SpeakerStage.glow.floatValue
            val r = g.arcRadius
            val topLeft = g.center - Offset(r, r)
            val box = Size(r * 2f, r * 2f)
            val start = g.arc.start - 90f
            val sweep = g.arc.sweep
            drawArc(
                Color.Black.copy(alpha = 0.5f), start, sweep, useCenter = false, topLeft = topLeft, size = box,
                style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round),
            )
            val progress = shown().coerceIn(0f, 1f)
            if (progress > 0f) {
                drawArc(
                    arcColor.copy(alpha = 0.25f * glow), start, sweep * progress, useCenter = false, topLeft = topLeft,
                    size = box, style = Stroke(8.dp.toPx(), cap = StrokeCap.Round),
                )
                drawArc(
                    arcColor.copy(alpha = glow.coerceAtLeast(0.5f)), start, sweep * progress, useCenter = false,
                    topLeft = topLeft, size = box, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round),
                )
            }
            val knob = g.knob(progress)
            drawCircle(Color.Black.copy(alpha = 0.35f), (7.dp + 3.dp * knobGrow).toPx(), knob + Offset(0f, 1.dp.toPx()))
            drawCircle(lerp(arcColor, Color.White, 0.5f), (6.dp + 3.dp * knobGrow).toPx(), knob)
            if (durationMs > 0L && timeAlpha > 0.01f) {
                val elapsed = formatTime((durationMs * progress).toLong())
                val pad = Offset(8.dp.toPx(), 3.dp.toPx())
                val both = measurer.measure("$elapsed / ${formatTime(durationMs)}", timeStyle)
                val at: Offset
                val label = if (full) {
                    // In the gap at the bottom of the ring, like the readout under a knob.
                    // The gap's width: the chord between the arc's two ends, less the pill's sides and a held knob at each end.
                    val room = 2f * r * sin((180f + g.arc.start) / 180f * PI.toFloat()) - 2f * (pad.x + 9.dp.toPx())
                    val chosen = both.takeIf { it.size.width <= room } ?: measurer.measure(elapsed, timeStyle)
                    val bottom = g.pointAt(180f, r)
                    at = Offset(bottom.x - chosen.size.width / 2f, bottom.y - chosen.size.height / 2f)
                    chosen
                } else {
                    val end = g.pointAt(g.arc.end, r)
                    val left = end.x + 14.dp.toPx()
                    val room = size.width - left - 8.dp.toPx()
                    // Where both times don't fit beside the arc (a narrow pane, large text, long songs), show only the elapsed one.
                    val chosen = both.takeIf { it.size.width <= room } ?: measurer.measure(elapsed, timeStyle)
                    at = Offset(
                        left.coerceAtMost(size.width - chosen.size.width - pad.x - 4.dp.toPx()),
                        (end.y - chosen.size.height / 2f).coerceIn(pad.y, (size.height - chosen.size.height - pad.y).coerceAtLeast(pad.y)),
                    )
                    chosen
                }
                // Over a light cone or colour, the time sits on a dark pill so it stays readable.
                val pill = Size(label.size.width + pad.x * 2f, label.size.height + pad.y * 2f)
                drawRoundRect(
                    Color.Black.copy(alpha = 0.6f * timeAlpha), at - pad, pill,
                    androidx.compose.ui.geometry.CornerRadius(pill.height / 2f),
                )
                drawText(label, Color.White.copy(alpha = 0.95f * timeAlpha), topLeft = at)
            }
        },
    )
}
