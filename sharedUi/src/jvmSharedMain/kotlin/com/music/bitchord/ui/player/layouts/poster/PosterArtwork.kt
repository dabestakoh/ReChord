/*
 * Vinyl (black) and Poster skin concepts inspired by Mochy Music by @realidkroo
 * (https://github.com/realidkroo/Mochy-Music, GPL-3.0).
 * Licensed under the GNU General Public License v3.0 (see LICENSE and NOTICE).
 */
package com.music.bitchord.ui.player.layouts.poster

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.ui.player.controls.LocalPlayerAccent
import com.music.bitchord.ui.player.controls.MixPulse
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.controls.formatTime
import com.music.bitchord.ui.player.layouts.common.LayoutArtwork
import com.music.bitchord.ui.player.layouts.common.artworkSeekControls
import com.music.bitchord.ui.player.layouts.common.seekArtwork
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2

@Composable
internal fun PosterArtwork(
    artwork: Any?,
    shown: () -> Float,
    modifier: Modifier,
    onScrub: ((Float) -> Unit)? = null,
    onFinish: () -> Unit = {},
    onCancel: () -> Unit = {},
    durationMs: Long = 0L,
    reduced: Boolean = true,
    curveHeight: Dp? = null,
    seekFooter: Dp = POSTER_SEEK_FOOTER,
    onSeekExpand: (Float) -> Unit = {},
    trackKey: String? = null,
    isPlaying: Boolean = false,
    visualizer: Boolean = false,
    visualizerLevels: (() -> FloatArray)? = null,
    visualizerTick: (() -> Long)? = null,
    transitionWindow: ClosedFloatingPointRange<Float>? = null,
    mixPulse: MixPulse? = null,
    coverLayers: (@Composable () -> Unit)? = null,
) {
    val accent = LocalPlayerAccent.current
    val ink = if (accent.luminance() < 0.33f) lerp(accent, Color.White, 0.48f) else lerp(accent, Color.White, 0.25f)
    val timeColor = accent.copy(alpha = 0.65f)
    val showTotalDuration by PlayerSettings.showTotalDuration.collectAsStateWithLifecycle()
    val measurer = rememberTextMeasurer()
    val timeStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
    val endpointLabel = if (durationMs > 0L) {
        val sample = if (showTotalDuration) formatTime(durationMs) else "-${formatTime(durationMs)}"
        measurer.measure(sample, timeStyle)
    } else null
    var seeking by remember { mutableStateOf(false) }
    val activeWindow = transitionWindow.takeIf { !seeking && durationMs > 0L }
    var shownWindow by remember(trackKey) { mutableStateOf(activeWindow) }
    LaunchedEffect(activeWindow) {
        if (activeWindow != null) shownWindow = activeWindow
    }
    val windowAlphaState = animateFloatAsState(
        targetValue = if (activeWindow != null) 1f else 0f,
        animationSpec = tween(durationMillis = POSTER_WINDOW_FADE_MS, easing = FastOutSlowInEasing),
        label = "posterTransitionWindowAlpha",
    )
    val density = androidx.compose.ui.platform.LocalDensity.current
    val gap = with(density) { 9.dp.toPx() }
    val footer = with(density) { seekFooter.toPx() }
    val referenceHeight = with(density) { curveHeight?.toPx() }
    fun coverSize(size: Size) = Size(size.width, (size.height - footer).coerceAtLeast(1f))
    fun seekArc(size: Size): PosterArc {
        val inset = if (endpointLabel == null) size.width * 0.047f else {
            (endpointLabel.size.width + gap * 1.7f).coerceAtMost(size.width * 0.25f)
        }
        val cover = coverSize(size)
        return PosterArc(cover, -gap, inset, minOf(referenceHeight ?: cover.height, cover.height))
    }
    val expanded = rememberPosterRimExpand(
        seeking = seeking,
        isPlaying = isPlaying,
        trackKey = trackKey,
        enabled = onScrub != null && durationMs > 0L,
        reduced = reduced,
    )
    SideEffect { onSeekExpand(expanded) }
    val mask = remember(footer, referenceHeight) {
        androidx.compose.foundation.shape.GenericShape { bounds, _ -> addPosterMask(bounds, footer, 1f, referenceHeight) }
    }
    Box(modifier.clipToBounds()) {
        Box(Modifier.fillMaxSize().clip(mask)) {
            if (coverLayers == null) LayoutArtwork(artwork, Modifier.fillMaxSize()) else coverLayers()
        }
        val rimGesture = Modifier.seekArtwork(
            shown, onScrub, onFinish, onCancel,
            accepts = { size, down, tolerance, _ ->
                seekArc(size).project(down).second <= tolerance * tolerance
            },
            along = { size, down, motion ->
                val height = coverSize(size).height
                val slope = -0.66f * minOf(referenceHeight ?: height, height) * down.x / (size.width * size.width)
                abs(motion.y - slope * motion.x) < abs(motion.x) * 1.3f
            },
            fraction = { size, _, current, _ ->
                seekArc(size).project(current).first
            },
            onDragging = { seeking = it },
            touchToleranceDp = POSTER_RIM_TOUCH_TOLERANCE_DP,
        )
        if (visualizer && visualizerLevels != null) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {}.drawWithCache {
                    val arc = seekArc(size)
                    val measure = PathMeasure().apply { setPath(arc.path, false) }
                    val anchors = buildRimBarAnchors(measure, visualizerLevels().size, outwardSign = 1f)
                    val maxBarPx = 24.dp.toPx()
                    val baseOffsetPx = POSTER_RIM_VISUALIZER_OFFSET_DP.dp.toPx()
                    val barStrokePx = 3.dp.toPx()
                    onDrawBehind {
                        visualizerTick?.invoke()
                        drawCurvedRimVisualizer(
                            anchors = anchors,
                            levels = visualizerLevels(),
                            color = ink,
                            expandAmount = expanded.coerceIn(0f, 1f),
                            maxBarPx = maxBarPx,
                            baseOffsetPx = baseOffsetPx,
                            barStrokePx = barStrokePx,
                        )
                    }
                },
            )
        }
        Box(Modifier.fillMaxSize().then(rimGesture)
            .artworkSeekControls(shown, durationMs, onScrub, onFinish).drawWithCache {
            val arc = seekArc(size)
            val measure = PathMeasure().apply { setPath(arc.path, false) }
            val played = Path()
            val marker = Path()
            var cachedElapsedSec = -1L
            var cachedDurationSec = -1L
            var cachedShowTotal = showTotalDuration
            var cachedElapsedLayout: TextLayoutResult? = null
            var cachedEndLayout: TextLayoutResult? = null
            val drawEndpoint: androidx.compose.ui.graphics.drawscope.DrawScope.(Float, TextLayoutResult) -> Unit =
                { at, label ->
                    val point = measure.getPosition(at)
                    val tangent = measure.getTangent(at)
                    val angle = (atan2(tangent.y, tangent.x) * 180f / PI).toFloat()
                    val x = if (at == 0f) point.x - label.size.width - gap else point.x + gap
                    val topLeft = Offset(x, point.y - label.size.height / 2f)
                    rotate(angle, pivot = point) {
                        drawText(label, color = timeColor, topLeft = topLeft)
                    }
                }
            onDrawBehind {
                val amount = expanded.coerceIn(0f, 1f)
                val progress = shown().coerceIn(0f, 1f)
                val width = (POSTER_RIM_REST_DP + POSTER_RIM_EXPAND_DP * amount).dp.toPx()
                drawPath(arc.path, ink.copy(alpha = 0.59f), style = Stroke(width, cap = StrokeCap.Round))
                drawPosterTransitionWindow(
                    measure = measure,
                    markerPath = marker,
                    window = shownWindow,
                    windowAlpha = windowAlphaState.value,
                    ink = ink,
                    strokeWidth = width,
                )
                val cover = if (seeking) 0f else mixPulse?.cover ?: 0f
                val effectiveProgress = progress + (1f - progress) * cover
                val playedAlpha = if (seeking) 1f else mixPulse?.alpha(1f) ?: 1f
                played.reset()
                if (measure.getSegment(0f, measure.length * effectiveProgress, played, true)) {
                    drawPath(played, ink.copy(alpha = playedAlpha), style = Stroke(width, cap = StrokeCap.Round))
                }
                if (endpointLabel != null && measure.length > 0f) {
                    val elapsedMs = (durationMs * progress).toLong()
                    val elapsedSec = elapsedMs / 1000L
                    val durationSec = durationMs / 1000L
                    if (elapsedSec != cachedElapsedSec ||
                        durationSec != cachedDurationSec ||
                        showTotalDuration != cachedShowTotal ||
                        cachedElapsedLayout == null ||
                        cachedEndLayout == null
                    ) {
                        cachedElapsedSec = elapsedSec
                        cachedDurationSec = durationSec
                        cachedShowTotal = showTotalDuration
                        cachedElapsedLayout = measurer.measure(formatTime(elapsedSec * 1000L), timeStyle)
                        cachedEndLayout = if (showTotalDuration) {
                            endpointLabel
                        } else {
                            val remainingSec = ((durationMs - elapsedSec * 1000L).coerceAtLeast(0L)) / 1000L
                            measurer.measure("-${formatTime(remainingSec * 1000L)}", timeStyle)
                        }
                    }
                    cachedElapsedLayout?.let { drawEndpoint(0f, it) }
                    cachedEndLayout?.let { drawEndpoint(measure.length, it) }
                }
            }
        })
    }
}

@Composable
internal fun PosterArtworkSideways(
    shown: () -> Float,
    modifier: Modifier,
    leftBleed: Int,
    onScrub: ((Float) -> Unit)? = null,
    onFinish: () -> Unit = {},
    onCancel: () -> Unit = {},
    durationMs: Long = 0L,
    reduced: Boolean = true,
    trackKey: String? = null,
    isPlaying: Boolean = false,
    onSeekExpand: (Float) -> Unit = {},
    visualizer: Boolean = false,
    visualizerLevels: (() -> FloatArray)? = null,
    visualizerTick: (() -> Long)? = null,
    transitionWindow: ClosedFloatingPointRange<Float>? = null,
    mixPulse: MixPulse? = null,
    coverLayers: @Composable () -> Unit,
) {
    val accent = LocalPlayerAccent.current
    val ink = if (accent.luminance() < 0.33f) lerp(accent, Color.White, 0.48f) else lerp(accent, Color.White, 0.25f)
    val timeColor = accent.copy(alpha = 0.72f)
    val showTotalDuration by PlayerSettings.showTotalDuration.collectAsStateWithLifecycle()
    val measurer = rememberTextMeasurer()
    val timeStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 10.sp)
    val endpointLabel = if (durationMs > 0L) {
        val sample = if (showTotalDuration) formatTime(durationMs) else "-${formatTime(durationMs)}"
        measurer.measure(sample, timeStyle)
    } else null
    var seeking by remember { mutableStateOf(false) }
    val activeWindow = transitionWindow.takeIf { !seeking && durationMs > 0L }
    var shownWindow by remember(trackKey) { mutableStateOf(activeWindow) }
    LaunchedEffect(activeWindow) {
        if (activeWindow != null) shownWindow = activeWindow
    }
    val windowAlphaState = animateFloatAsState(
        targetValue = if (activeWindow != null) 1f else 0f,
        animationSpec = tween(durationMillis = POSTER_WINDOW_FADE_MS, easing = FastOutSlowInEasing),
        label = "posterSidewaysTransitionWindowAlpha",
    )
    val density = androidx.compose.ui.platform.LocalDensity.current
    val gap = with(density) { 9.dp.toPx() }
    val gutter = with(density) { 42.dp.toPx() }
    val labelMargin = with(density) { 4.dp.toPx() }
    val labelGap = gap * 0.55f
    fun seekArc(size: Size): PosterSidewaysArc {
        val cover = Size((size.width - gutter).coerceAtLeast(1f), size.height)
        val originalInset = (endpointLabel?.let { it.size.height + gap * 2.2f } ?: (cover.height * 0.08f))
            .coerceAtLeast(18f).coerceAtMost(cover.height * 0.22f)
        val labelClearance = (endpointLabel?.size?.height ?: 0) + labelMargin + labelGap
        val inset = maxOf(originalInset, labelClearance).coerceAtMost(cover.height * 0.45f)
        return PosterSidewaysArc(cover, gap, inset)
    }
    val expanded = rememberPosterRimExpand(
        seeking = seeking,
        isPlaying = isPlaying,
        trackKey = trackKey,
        enabled = onScrub != null && durationMs > 0L,
        reduced = reduced,
    )
    SideEffect { onSeekExpand(expanded) }
    val mask = remember(gutter, leftBleed) {
        androidx.compose.foundation.shape.GenericShape { bounds, _ ->
            addPosterSidewaysMask(bounds, gutter, leftBleed.toFloat())
        }
    }
    Box(modifier) {
        // The cover widens into the left inset while the seek arc and its hit target
        // keep the original pane's coordinate system.
        Box(
            Modifier.fillMaxSize()
                .layout { measurable, constraints ->
                    val width = constraints.maxWidth
                    val height = constraints.maxHeight
                    val cover = measurable.measure(Constraints.fixed(width + leftBleed, height))
                    layout(width, height) { cover.place(-leftBleed, 0) }
                }
                .clip(mask),
        ) { coverLayers() }
        val rimGesture = Modifier.seekArtwork(
            shown, onScrub, onFinish, onCancel,
            accepts = { size, down, tolerance, _ ->
                seekArc(size).project(down).second <= tolerance * tolerance
            },
            along = { _, _, motion -> abs(motion.y) >= abs(motion.x) * 0.6f },
            fraction = { size, _, current, _ ->
                seekArc(size).project(current).first
            },
            onDragging = { seeking = it },
            touchToleranceDp = POSTER_RIM_TOUCH_TOLERANCE_DP,
        )
        if (visualizer && visualizerLevels != null) {
            Box(
                Modifier.fillMaxSize().clipToBounds().graphicsLayer {}.drawWithCache {
                    val arc = seekArc(size)
                    val measure = PathMeasure().apply { setPath(arc.path, false) }
                    val anchors = buildRimBarAnchors(measure, visualizerLevels().size, outwardSign = 1f)
                    val maxBarPx = 20.dp.toPx()
                    val baseOffsetPx = POSTER_RIM_VISUALIZER_OFFSET_DP.dp.toPx()
                    val barStrokePx = 2.8.dp.toPx()
                    onDrawBehind {
                        visualizerTick?.invoke()
                        drawCurvedRimVisualizer(
                            anchors = anchors,
                            levels = visualizerLevels(),
                            color = ink,
                            expandAmount = expanded.coerceIn(0f, 1f),
                            maxBarPx = maxBarPx,
                            baseOffsetPx = baseOffsetPx,
                            barStrokePx = barStrokePx,
                        )
                    }
                },
            )
        }
        Box(
            Modifier.fillMaxSize().clipToBounds().then(rimGesture)
                .artworkSeekControls(shown, durationMs, onScrub, onFinish)
                .drawWithCache {
                    val arc = seekArc(size)
                    val measure = PathMeasure().apply { setPath(arc.path, false) }
                    val played = Path()
                    val marker = Path()
                    onDrawBehind {
                        val amount = expanded.coerceIn(0f, 1f)
                        val progress = shown().coerceIn(0f, 1f)
                        val width = (POSTER_RIM_REST_DP + POSTER_RIM_EXPAND_DP * amount).dp.toPx()
                        drawPath(arc.path, ink.copy(alpha = 0.59f), style = Stroke(width, cap = StrokeCap.Round))
                        drawPosterTransitionWindow(
                            measure = measure,
                            markerPath = marker,
                            window = shownWindow,
                            windowAlpha = windowAlphaState.value,
                            ink = ink,
                            strokeWidth = width,
                        )
                        val cover = if (seeking) 0f else mixPulse?.cover ?: 0f
                        val effectiveProgress = progress + (1f - progress) * cover
                        val playedAlpha = if (seeking) 1f else mixPulse?.alpha(1f) ?: 1f
                        played.reset()
                        if (measure.getSegment(0f, measure.length * effectiveProgress, played, true)) {
                            drawPath(played, ink.copy(alpha = playedAlpha), style = Stroke(width, cap = StrokeCap.Round))
                        }
                        if (endpointLabel != null && measure.length > 0f) {
                            val elapsedMs = (durationMs * progress).toLong()
                            val elapsed = measurer.measure(formatTime(elapsedMs), timeStyle)
                            val endLabel = if (showTotalDuration) {
                                endpointLabel
                            } else {
                                measurer.measure("-${formatTime((durationMs - elapsedMs).coerceAtLeast(0L))}", timeStyle)
                            }
                            val botPt = measure.getPosition(0f)
                            val topPt = measure.getPosition(measure.length)
                            val bottomPosition = posterTimeLabelPosition(
                                Offset(botPt.x + gap * 0.35f, botPt.y + labelGap),
                                size, elapsed.size.width, elapsed.size.height, labelMargin,
                            )
                            val topPosition = posterTimeLabelPosition(
                                Offset(topPt.x + gap * 0.35f, topPt.y - endLabel.size.height - labelGap),
                                size, endLabel.size.width, endLabel.size.height, labelMargin,
                            )
                            drawText(elapsed, color = timeColor, topLeft = bottomPosition)
                            drawText(endLabel, color = timeColor, topLeft = topPosition)
                        }
                    }
                },
        )
    }
}
