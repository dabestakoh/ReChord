/*
 * Vinyl (black) skin concept inspired by Mochy Music by @realidkroo
 * (https://github.com/realidkroo/Mochy-Music, GPL-3.0).
 * Licensed under the GNU General Public License v3.0 (see LICENSE and NOTICE).
 */
package com.music.bitchord.ui.player.layouts.vinyl

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.music.bitchord.ui.player.formatTime
import com.music.bitchord.ui.player.layouts.common.artworkSeekControls
import com.music.bitchord.ui.player.layouts.common.seekArtwork
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private class TonearmPose(var progress: Float, var lift: Float = 0f)

@Composable
internal fun VinylTonearm(
    shown: () -> Float,
    onScrub: ((Float) -> Unit)?,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
    onSeeking: (Boolean) -> Unit,
    reduced: Boolean,
    blurReduced: Boolean,
    moving: () -> Float,
    modifier: Modifier,
    durationMs: Long = 0L,
    trackKey: String? = null,
    mountTopInset: Int = 0,
    maxDiscBottom: Float? = null,
    isPlaying: Boolean = true,
    landscape: Boolean = false,
    recordLanded: Boolean = true,
    onNeedleSeated: (Boolean) -> Unit = {},
    wholeDisc: Boolean = false,
) {
    val measurer = rememberTextMeasurer()
    val timeStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
    var seeking by remember { mutableStateOf(false) }
    val lift by animateFloatAsState(
        if (seeking) 1f else 0f, animationSpec = if (reduced) snap() else spring(), label = "tonearmLift",
    )
    val pauseLift by animateFloatAsState(
        if (!isPlaying && !seeking) 0.42f else 0f,
        animationSpec = if (reduced) snap() else spring(dampingRatio = 0.84f, stiffness = 420f),
        label = "tonearmPauseLift",
    )
    val seekArcAlpha by animateFloatAsState(
        if (seeking) 1f else 0f, animationSpec = if (reduced) snap() else tween(220), label = "tonearmSeekArc",
    )
    val peekAlpha = remember { Animatable(0f) }
    LaunchedEffect(trackKey, durationMs > 0L, reduced, onScrub != null) {
        if (reduced || durationMs <= 0L || onScrub == null || trackKey == null) {
            peekAlpha.snapTo(0f)
            return@LaunchedEffect
        }
        peekAlpha.animateTo(1f, tween(260))
        delay(3_000L)
        peekAlpha.animateTo(0f, tween(520))
    }
    val lastDrawn = remember { TonearmPose(shown()) }
    val start = remember { TonearmPose(shown()) }
    val trip = remember { Animatable(if (recordLanded || reduced) 1f else 0.2f) }
    val duration by rememberUpdatedState(durationMs)
    val reportSeated by rememberUpdatedState(onNeedleSeated)
    var traveling by remember { mutableStateOf(!recordLanded && !reduced) }
    val restEdge = -0.08f
    LaunchedEffect(recordLanded, seeking, reduced) {
        if (reduced || seeking) {
            traveling = false
            trip.snapTo(1f)
            reportSeated(true)
        } else if (!recordLanded) {
            reportSeated(false)
            if (trip.value > 0.2f) {
                start.progress = lastDrawn.progress
                start.lift = lastDrawn.lift
                trip.snapTo(0f)
                traveling = true
                // Lift needle and clear to outer resting edge immediately.
                trip.animateTo(0.2f, tween(80, easing = LinearEasing))
            } else {
                traveling = true
            }
        } else if (traveling || trip.value < 1f) {
            // Record just landed on the platter: finish clearing if mid-lift, then glide to groove & lower needle.
            if (trip.value < 0.2f) {
                val remMs = (((0.2f - trip.value) / 0.2f) * 70f).roundToInt().coerceAtLeast(16)
                trip.animateTo(0.2f, tween(remMs, easing = LinearEasing))
            }
            withTimeoutOrNull(250) { snapshotFlow { duration }.first { it > 0L } }
            trip.animateTo(0.8f, tween(180, easing = FastOutSlowInEasing))
            trip.animateTo(1f, tween(85, easing = LinearEasing))
            traveling = false
            reportSeated(true)
        } else {
            reportSeated(true)
        }
    }
    val armPosition: () -> Float = {
        when {
            seeking || reduced -> shown()
            traveling -> {
                val p = trip.value
                when {
                    p < 0.2f -> {
                        val clearT = (p / 0.2f).coerceIn(0f, 1f)
                        start.progress + (restEdge - start.progress) * clearT
                    }
                    p < 0.8f -> {
                        val glideT = ((p - 0.2f) / 0.6f).coerceIn(0f, 1f)
                        restEdge + (shown() - restEdge) * glideT
                    }
                    else -> shown()
                }
            }
            !recordLanded -> lastDrawn.progress
            else -> shown()
        }
    }
    val gesture = Modifier.seekArtwork(
        armPosition, onScrub, onFinish, onCancel, claimDown = true,
        accepts = { bounds, down, tolerance, fraction ->
            val g = RecordGeometry(bounds, mountTopInset, maxDiscBottom, landscape, wholeDisc)
            val tip = g.tip(fraction)
            val armDir = tip - g.pivot
            // Restrict seek touch hitbox strictly to the headshell + stylus tip
            // (0.84f..1.0f) with a ~40dp halo across all Vinyl layouts so
            // disc track-swipes and upper shaft touches never misfire.
            val headStart = g.pivot + armDir * 0.84f
            val head = tip - headStart
            val delta = down - headStart
            val headLenSq = (head.x * head.x + head.y * head.y).coerceAtLeast(1f)
            val projection = ((head.x * delta.x + head.y * delta.y) / headLenSq).coerceIn(0f, 1f)
            val hitRadius = minOf(tolerance * 1.75f, g.radius * 0.28f).coerceAtLeast(tolerance * 1.5f)
            (delta - head * projection).getDistance() <= hitRadius
        },
        along = { _, _, _ -> true },
        fraction = { bounds, down, current, initial ->
            val g = RecordGeometry(bounds, mountTopInset, maxDiscBottom, landscape, wholeDisc)
            val before = down - g.pivot
            val after = current - g.pivot
            val change = atan2(after.y, after.x) - atan2(before.y, before.x)
            g.fraction(g.angle(initial) + atan2(sin(change), cos(change)))
        },
        onDragging = { seeking = it; onSeeking(it) },
    )
    Box(modifier) {
        // Static plinth mount, cue lever, and gimbal base: cached brushes with zero offscreen GPU texture,
        // smooth machined shading with zero harsh stroke outlines.
        Box(Modifier.fillMaxSize().drawWithCache {
            val g = RecordGeometry(size, mountTopInset, maxDiscBottom, landscape, wholeDisc)
            val u = g.unit
            val mountSize = Size(u * 0.148f, u * 0.248f)
            val mount = g.pivot - Offset(mountSize.width * 0.5f, mountSize.height * 0.34f)
            val round = CornerRadius(mountSize.width * 0.46f)
            val cueBase = g.pivot + Offset(u * 0.044f, u * 0.095f)
            val mountFill = Brush.verticalGradient(
                listOf(Color(0xFF353A43), Color(0xFF1A1D24), Color(0xFF0E1015)),
                mount.y,
                mount.y + mountSize.height,
            )
            val outerRingFill = Brush.radialGradient(
                listOf(Color(0xFFDCE3EC), Color(0xFF9EA6B2), Color(0xFF535A66)),
                center = g.pivot - Offset(u * 0.014f, u * 0.016f),
                radius = (u * 0.066f).coerceAtLeast(1f),
            )
            val bearingWellFill = Brush.radialGradient(
                listOf(Color(0xFF1F232B), Color(0xFF0D0F14)),
                center = g.pivot + Offset(u * 0.008f, u * 0.008f),
                radius = (u * 0.048f).coerceAtLeast(1f),
            )
            val innerCapFill = Brush.radialGradient(
                listOf(Color(0xFFC8D0DA), Color(0xFF7B8390), Color(0xFF3B404A)),
                center = g.pivot - Offset(u * 0.010f, u * 0.010f),
                radius = (u * 0.042f).coerceAtLeast(1f),
            )
            onDrawBehind {
                if (g.radius <= 1f) return@onDrawBehind
                for (i in 1..4) {
                    val spread = i * u * 0.003f
                    drawRoundRect(
                        Color.Black.copy(alpha = 0.07f),
                        mount + Offset(u * 0.011f - spread, u * 0.017f - spread),
                        Size(mountSize.width + spread * 2f, mountSize.height + spread * 2f),
                        round,
                    )
                }
                drawRoundRect(mountFill, mount, mountSize, round)
                drawLine(Color(0xFFB6BFC9), cueBase, cueBase + Offset(u * 0.022f, u * 0.014f), u * 0.0055f, StrokeCap.Round)
                drawCircle(Color(0xFFE3E8F0), u * 0.0065f, cueBase + Offset(u * 0.024f, u * 0.015f))
                drawCircle(outerRingFill, u * 0.058f, g.pivot)
                drawCircle(bearingWellFill, u * 0.047f, g.pivot)
                drawCircle(innerCapFill, u * 0.039f, g.pivot)
            }
        })
        Canvas(Modifier.fillMaxSize().then(gesture).artworkSeekControls(shown, durationMs, onScrub, onFinish)) {
            val g = RecordGeometry(size, mountTopInset, maxDiscBottom, landscape, wholeDisc)
            if (g.radius <= 1f) return@Canvas
            val u = g.unit
            val phase = trip.value
            val travelLift = when {
                seeking || reduced -> 0f
                traveling && phase < 0.2f -> start.lift + (1f - start.lift) * (phase / 0.2f)
                traveling -> ((1f - phase) / 0.2f).coerceIn(0f, 1f)
                !recordLanded -> lastDrawn.lift
                else -> 0f
            }
            val raised = if (reduced) 0f else maxOf(lift, travelLift, pauseLift)
            val arm = armPosition()
            lastDrawn.progress = arm
            lastDrawn.lift = raised
            val swing = degrees(g.angle(arm))
            val dim = if (blurReduced) 0.20f else 0.28f
            val shift = u * (0.014f + 0.018f * raised)
            // Soft, zero-blur layered shadow (no half-screen GPU BlurEffect buffer).
            val shadowPasses = if (blurReduced) 1 else 3
            val passAlpha = ((dim - raised * 0.06f).coerceIn(0.10f, 0.30f)) / shadowPasses
            for (i in 0 until shadowPasses) {
                val spread = u * i * (0.0035f + 0.002f * raised)
                val p = g.pivot + Offset(shift + spread, shift * 1.45f + spread * 0.85f)
                rotate(swing, p) {
                    drawArm(p, g.reach, u, Color.Black.copy(alpha = passAlpha))
                }
            }
            rotate(swing, g.pivot) {
                val liftScale = 1f + raised * 0.022f
                scale(liftScale, liftScale, g.pivot) { drawArm(g.pivot, g.reach, u, null) }
            }
            val arcAlpha = maxOf(seekArcAlpha, peekAlpha.value).coerceIn(0f, 1f)
            if (arcAlpha > 0.01f) {
                val center = g.pivot
                val reach = g.reach * 1.045f
                val from = degrees(g.angle(0f))
                val sweep = degrees(g.angle(1f)) - from
                val top = center - Offset(reach, reach)
                val ink = Color.White.copy(alpha = 0.65f * arcAlpha)
                drawArc(ink.copy(alpha = 0.33f * arcAlpha), from, sweep, false, top, Size(reach * 2, reach * 2), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                drawArc(ink, from, swing - from, false, top, Size(reach * 2, reach * 2), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                if (seeking && durationMs > 0L) {
                    val tip = g.tip(shown())
                    val label = measurer.measure(formatTime((durationMs * shown()).toLong()), timeStyle)
                    val at = Offset(
                        (tip.x + 10.dp.toPx()).coerceIn(7.dp.toPx(), (size.width - label.size.width - 7.dp.toPx()).coerceAtLeast(7.dp.toPx())),
                        (tip.y + 14.dp.toPx()).coerceIn(4.dp.toPx(), (size.height - label.size.height - 4.dp.toPx()).coerceAtLeast(4.dp.toPx())),
                    )
                    drawRoundRect(Color.Black.copy(alpha = 0.77f), at - Offset(4.dp.toPx(), 2.dp.toPx()),
                        Size(label.size.width + 8.dp.toPx(), label.size.height + 4.dp.toPx()), CornerRadius(5.dp.toPx()))
                    drawText(label, Color.White, topLeft = at)
                }
            }
        }
    }
}

private fun DrawScope.drawArm(pivot: Offset, length: Float, unit: Float, shadow: Color?) {
    val tip = pivot + Offset(length, 0f)
    val bend = 13f
    val radians = bend * (PI / 180).toFloat()
    val headLength = unit * 0.096f
    val socket = polar(tip, -unit * 0.128f, radians)
    val tangent = polar(socket, -unit * 0.047f, radians)
    val shaftWidth = unit * 0.020f
    val shaftAt = pivot.y - unit * 0.045f

    // Rear counterweight stub in brushed silver (smooth cylindrical gradient, zero outline borders).
    val stubEnd = pivot.x - unit * 0.125f
    val stubBrush = if (shadow != null) {
        Brush.linearGradient(listOf(shadow, shadow))
    } else {
        Brush.verticalGradient(
            0f to Color(0xFF9EA6B2),
            0.28f to Color(0xFFF2F6FA),
            0.55f to Color(0xFFC2CAD4),
            1f to Color(0xFF6B737E),
            startY = shaftAt - shaftWidth * 0.45f,
            endY = shaftAt + shaftWidth * 0.45f,
        )
    }
    drawLine(
        stubBrush,
        Offset(stubEnd, shaftAt),
        Offset(pivot.x, shaftAt),
        shaftWidth * 0.85f,
        StrokeCap.Round,
    )

    // Machined brushed-silver cylindrical counterweight (no outer white box outline).
    val cwWidth = unit * 0.068f
    val cwHeight = unit * 0.052f
    val cwPos = Offset(pivot.x - unit * 0.118f, shaftAt - cwHeight * 0.5f)
    val cwCorner = CornerRadius(unit * 0.012f)
    drawRoundRect(
        shadow?.let { Brush.linearGradient(listOf(it, it)) } ?: Brush.verticalGradient(
            0f to Color(0xFFB8C0CA),
            0.22f to Color(0xFFF3F6FA),
            0.52f to Color(0xFFB4BCC7),
            0.84f to Color(0xFF6E7682),
            1f to Color(0xFF8C94A0),
            startY = cwPos.y,
            endY = cwPos.y + cwHeight,
        ),
        cwPos,
        Size(cwWidth, cwHeight),
        cwCorner,
    )
    if (shadow == null) {
        // Subtle matte-black tracking-force calibration ring on front of counterweight.
        val dialX = cwPos.x + cwWidth * 0.72f
        drawRect(
            Brush.verticalGradient(
                listOf(Color(0xFF2D3139), Color(0xFF14171D), Color(0xFF22262E)),
                startY = cwPos.y,
                endY = cwPos.y + cwHeight,
            ),
            Offset(dialX, cwPos.y + cwHeight * 0.02f),
            Size(cwWidth * 0.18f, cwHeight * 0.96f),
        )
        drawLine(
            Color.White.copy(alpha = 0.72f),
            Offset(dialX + cwWidth * 0.09f, cwPos.y + cwHeight * 0.24f),
            Offset(dialX + cwWidth * 0.09f, cwPos.y + cwHeight * 0.46f),
            unit * 0.0020f,
            StrokeCap.Round,
        )
    }

    // Seamless brushed-silver cylindrical arm tube (continuous metallic gradient, zero stacked stripe borders).
    val tube = Path().apply {
        moveTo(pivot.x, shaftAt)
        lineTo(tangent.x - unit * 0.02f, shaftAt)
        quadraticTo(tangent.x, shaftAt, socket.x, socket.y)
    }
    val tubeStroke = Stroke(shaftWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
    if (shadow != null) {
        drawPath(tube, shadow, style = tubeStroke)
    } else {
        val tubeTop = minOf(shaftAt, socket.y) - shaftWidth * 0.55f
        val tubeBottom = maxOf(shaftAt, socket.y) + shaftWidth * 0.55f
        val silverTubeBrush = Brush.verticalGradient(
            0f to Color(0xFF9AA2AE),
            0.26f to Color(0xFFF6F9FC),
            0.52f to Color(0xFFC9D1DC),
            0.84f to Color(0xFF7B8390),
            1f to Color(0xFF9AA2AE),
            startY = shaftAt - shaftWidth * 0.5f,
            endY = shaftAt + shaftWidth * 0.5f,
            tileMode = TileMode.Clamp,
        )
        drawPath(tube, silverTubeBrush, style = tubeStroke)
        // Soft specular sheen along the upper curvature of the bend.
        if (tubeBottom > tubeTop) {
            drawPath(
                tube,
                Color.White.copy(alpha = 0.34f),
                style = Stroke(shaftWidth * 0.22f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }

    // Machined brushed-silver gimbal yoke & recessed dark pivot screw (zero rectangular white outline).
    val bearing = Size(unit * 0.104f, unit * 0.084f)
    val bearingAt = pivot - Offset(bearing.width * 0.5f, bearing.height * 0.64f)
    drawRoundRect(
        shadow?.let { Brush.linearGradient(listOf(it, it)) } ?: Brush.verticalGradient(
            0f to Color(0xFFCCD4DE),
            0.26f to Color(0xFFF0F4F9),
            0.60f to Color(0xFFA2AAB6),
            1f to Color(0xFF636B77),
            startY = bearingAt.y,
            endY = bearingAt.y + bearing.height,
        ),
        bearingAt,
        bearing,
        CornerRadius(unit * 0.020f),
    )
    if (shadow == null) {
        drawCircle(Color(0xFF565E6A), unit * 0.012f, pivot - Offset(unit * 0.017f, unit * 0.009f))
        drawCircle(Color(0xFF1F232B), unit * 0.0065f, pivot - Offset(unit * 0.017f, unit * 0.009f))
        drawCircle(Color(0xFF6E7682), unit * 0.0085f, pivot + Offset(unit * 0.022f, -unit * 0.009f))
        drawCircle(Color(0xFFE4EBF3), unit * 0.0038f, pivot + Offset(unit * 0.021f, -unit * 0.010f))
    }

    rotate(bend, tip) {
        // Brushed-silver locking collar joining the silver arm tube to the matte-black headshell.
        val collarAt = tip - Offset(unit * 0.138f, unit * 0.015f)
        val collarSize = Size(unit * 0.040f, unit * 0.030f)
        drawRoundRect(
            shadow?.let { Brush.linearGradient(listOf(it, it)) } ?: Brush.verticalGradient(
                0f to Color(0xFFAEB6C2),
                0.28f to Color(0xFFF0F4F9),
                0.62f to Color(0xFF9EA6B2),
                1f to Color(0xFF666E7A),
                startY = collarAt.y,
                endY = collarAt.y + collarSize.height,
            ),
            collarAt, collarSize, CornerRadius(unit * 0.005f),
        )
        if (shadow == null) {
            for (k in 0..2) {
                val rx = collarAt.x + unit * (0.009f + k * 0.009f)
                drawRect(
                    Color.Black.copy(alpha = 0.14f),
                    Offset(rx, collarAt.y + unit * 0.002f),
                    Size(unit * 0.0025f, collarSize.height - unit * 0.004f),
                )
            }
        }

        val left = tip - Offset(unit * 0.109f, unit * 0.024f)
        val height = unit * 0.048f
        val nose = left + Offset(headLength, height * 0.14f)

        // Sleek curved metallic finger lift (clean gradient, zero dark outline border).
        val liftPath = Path().apply {
            moveTo(left.x + headLength * 0.56f, left.y + height * 0.85f)
            quadraticTo(
                left.x + headLength * 0.78f,
                left.y + height * 1.48f,
                left.x + headLength * 1.12f,
                left.y + height * 1.38f,
            )
        }
        val liftStroke = Stroke(unit * 0.0068f, cap = StrokeCap.Round)
        if (shadow != null) {
            drawPath(liftPath, shadow, style = liftStroke)
        } else {
            drawPath(
                liftPath,
                Brush.linearGradient(
                    listOf(Color(0xFF9EA6B2), Color(0xFFECF1F7), Color(0xFFB5BDC8)),
                    start = Offset(left.x + headLength * 0.56f, left.y + height * 0.85f),
                    end = Offset(left.x + headLength * 1.12f, left.y + height * 1.38f),
                ),
                style = liftStroke,
            )
        }

        val shell = Path().apply {
            moveTo(left.x + unit * 0.01f, left.y)
            lineTo(nose.x - unit * 0.012f, left.y)
            quadraticTo(nose.x, left.y, nose.x, nose.y)
            lineTo(nose.x, left.y + height * 0.78f)
            quadraticTo(nose.x, left.y + height, nose.x - unit * 0.014f, left.y + height)
            lineTo(left.x + unit * 0.01f, left.y + height * 0.83f)
            quadraticTo(left.x, left.y + height * 0.8f, left.x, left.y + height * 0.65f)
            lineTo(left.x, left.y + height * 0.24f)
            quadraticTo(left.x, left.y, left.x + unit * 0.01f, left.y)
            close()
        }
        // Fine silver cantilever + diamond stylus tip glint at the groove contact point.
        drawLine(
            shadow ?: Color(0xFFD5DCE5), tip - Offset(unit * 0.024f, -unit * 0.005f), tip,
            unit * 0.0046f, StrokeCap.Round,
        )
        if (shadow == null) {
            drawCircle(Color(0xFFF8FAFC), unit * 0.0036f, tip)
        }
        // Matte-black cartridge body beneath the headshell.
        drawRoundRect(
            shadow ?: Color(0xFF0E1014), tip - Offset(unit * 0.075f, unit * 0.014f),
            Size(unit * 0.064f, unit * 0.033f), CornerRadius(unit * 0.005f),
        )
        // Satin matte-black headshell with soft overhead light sheen and ZERO perimeter stroke border.
        if (shadow != null) {
            drawPath(shell, shadow)
        } else {
            drawPath(
                shell,
                Brush.verticalGradient(
                    0f to Color(0xFF2D3139),
                    0.26f to Color(0xFF1C1F25),
                    0.72f to Color(0xFF111317),
                    1f to Color(0xFF0A0B0E),
                    startY = left.y,
                    endY = left.y + height,
                ),
            )
            // Subtle machined silver cartridge mounting screws recessed on top of the black headshell.
            for (row in listOf(0.32f, 0.64f)) {
                val fastener = left + Offset(headLength * 0.44f, height * row)
                drawCircle(Color(0xFF9EA6B2), unit * 0.0038f, fastener)
                drawCircle(Color(0xFF23272F), unit * 0.0018f, fastener)
            }
        }
    }
}
