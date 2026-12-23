/*
 * Vinyl (black) and Poster skin concepts inspired by Mochy Music by @realidkroo
 * (https://github.com/realidkroo/Mochy-Music, GPL-3.0).
 * Licensed under the GNU General Public License v3.0 (see LICENSE and NOTICE).
 */
package com.music.bitchord.ui.player.layouts.poster

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

internal val POSTER_SEEK_FOOTER = 38.dp
private const val POSTER_START_PEEK_MS = 3_000L
private const val POSTER_RELEASE_HOLD_MS = 1_400L

@Composable
internal fun rememberPosterRimExpand(
    seeking: Boolean,
    isPlaying: Boolean,
    trackKey: String?,
    enabled: Boolean,
    reduced: Boolean,
): Float {
    val expand = remember { Animatable(0f) }
    var wasSeeking by remember { mutableStateOf(false) }
    var lastPeekTrack by remember { mutableStateOf<String?>(null) }
    var wasPlaying by remember { mutableStateOf(false) }

    LaunchedEffect(seeking, reduced) {
        if (seeking) {
            wasSeeking = true
            if (reduced) expand.snapTo(1f) else expand.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 340f))
        } else if (wasSeeking) {
            wasSeeking = false
            if (reduced) {
                expand.snapTo(0f)
            } else {
                delay(POSTER_RELEASE_HOLD_MS)
                expand.animateTo(0f, spring(dampingRatio = 0.88f, stiffness = 420f))
            }
        }
    }

    LaunchedEffect(trackKey, isPlaying, enabled, reduced) {
        if (!enabled || reduced || trackKey == null) {
            wasPlaying = isPlaying
            return@LaunchedEffect
        }
        val started = isPlaying && (!wasPlaying || trackKey != lastPeekTrack)
        wasPlaying = isPlaying
        if (started && !seeking) {
            lastPeekTrack = trackKey
            expand.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 340f))
            delay(POSTER_START_PEEK_MS)
            if (!seeking) {
                expand.animateTo(0f, spring(dampingRatio = 0.88f, stiffness = 420f))
            }
        }
    }

    return expand.value
}

private fun posterRimPoint(size: Size, fraction: Float, curveHeight: Float) =
    Offset(size.width * fraction, size.height * 0.95f - curveHeight * 0.33f * fraction * fraction)

internal fun Path.addPosterMask(bounds: Size, footer: Float, fraction: Float, referenceHeight: Float? = null) {
    val size = Size(bounds.width, (bounds.height - footer).coerceAtLeast(1f))
    val curveHeight = (referenceHeight ?: size.height).coerceAtMost(size.height)
    fun y(target: Float) = bounds.height + (target - bounds.height) * fraction
    val left = y(posterRimPoint(size, 0f, curveHeight).y)
    moveTo(0f, left)
    cubicTo(size.width / 3f, left, size.width * 2f / 3f, y(size.height * 0.95f - curveHeight * 0.11f),
        size.width, y(posterRimPoint(size, 1f, curveHeight).y))
    lineTo(size.width, 0f)
    lineTo(0f, 0f)
    close()
}

internal class PosterArc(size: Size, inward: Float, horizontalInset: Float, curveHeight: Float) {
    private val points = Array(49) { index ->
        val x = horizontalInset + (size.width - horizontalInset * 2f) * index / 48f
        posterRimPoint(size, x / size.width.coerceAtLeast(1f), curveHeight) - Offset(0f, inward)
    }
    private val distance = FloatArray(points.size).apply {
        for (i in 1 until this.size) this[i] = this[i - 1] + (points[i] - points[i - 1]).getDistance()
    }
    val length get() = distance.last()
    val path = Path().apply {
        moveTo(points.first().x, points.first().y)
        for (point in points.drop(1)) lineTo(point.x, point.y)
    }

    fun project(position: Offset): Pair<Float, Float> {
        var best = Float.POSITIVE_INFINITY
        var at = 0f
        for (i in 1 until points.size) {
            val delta = position - points[i - 1]
            val edge = points[i] - points[i - 1]
            val t = ((delta.x * edge.x + delta.y * edge.y) /
                (edge.x * edge.x + edge.y * edge.y).coerceAtLeast(1f)).coerceIn(0f, 1f)
            val miss = (delta - edge * t).getDistanceSquared()
            if (miss < best) {
                best = miss
                at = distance[i - 1] + (distance[i] - distance[i - 1]) * t
            }
        }
        return at / length.coerceAtLeast(1f) to best
    }
}

private fun posterSidewaysRimPoint(size: Size, fraction: Float): Offset =
    Offset(size.width * 0.90f - size.width * 0.24f * fraction * fraction, size.height * fraction)

internal fun Path.addPosterSidewaysMask(bounds: Size, gutter: Float, leftBleed: Float = 0f) {
    val cover = Size((bounds.width - gutter - leftBleed).coerceAtLeast(1f), bounds.height)
    val top = leftBleed + posterSidewaysRimPoint(cover, 0f).x
    moveTo(0f, 0f)
    lineTo(top, 0f)
    cubicTo(
        top,
        cover.height / 3f,
        top - cover.width * 0.08f,
        cover.height * 2f / 3f,
        leftBleed + posterSidewaysRimPoint(cover, 1f).x,
        cover.height,
    )
    lineTo(0f, cover.height)
    close()
}

internal class PosterSidewaysArc(size: Size, outward: Float, verticalInset: Float) {
    private val points = Array(49) { index ->
        val y = (size.height - verticalInset) - (size.height - verticalInset * 2f) * index / 48f
        posterSidewaysRimPoint(size, y / size.height.coerceAtLeast(1f)) + Offset(outward, 0f)
    }
    private val distance = FloatArray(points.size).apply {
        for (i in 1 until this.size) this[i] = this[i - 1] + (points[i] - points[i - 1]).getDistance()
    }
    val length get() = distance.last()
    val path = Path().apply {
        moveTo(points.first().x, points.first().y)
        for (point in points.drop(1)) lineTo(point.x, point.y)
    }

    fun project(position: Offset): Pair<Float, Float> {
        var best = Float.POSITIVE_INFINITY
        var at = 0f
        for (i in 1 until points.size) {
            val delta = position - points[i - 1]
            val edge = points[i] - points[i - 1]
            val t = ((delta.x * edge.x + delta.y * edge.y) /
                (edge.x * edge.x + edge.y * edge.y).coerceAtLeast(1f)).coerceIn(0f, 1f)
            val miss = (delta - edge * t).getDistanceSquared()
            if (miss < best) {
                best = miss
                at = distance[i - 1] + (distance[i] - distance[i - 1]) * t
            }
        }
        return at / length.coerceAtLeast(1f) to best
    }
}

internal const val POSTER_RIM_REST_DP = 4.2f
internal const val POSTER_RIM_EXPAND_DP = 2.8f
internal const val POSTER_RIM_TOUCH_TOLERANCE_DP = 30f

internal fun posterTimeLabelPosition(
    preferred: Offset,
    bounds: Size,
    labelWidth: Int,
    labelHeight: Int,
    margin: Float,
): Offset {
    val horizontalMargin = margin.coerceAtMost(((bounds.width - labelWidth) / 2).coerceAtLeast(0f))
    val verticalMargin = margin.coerceAtMost(((bounds.height - labelHeight) / 2).coerceAtLeast(0f))
    return Offset(
        preferred.x.coerceIn(horizontalMargin, (bounds.width - labelWidth - horizontalMargin).coerceAtLeast(horizontalMargin)),
        preferred.y.coerceIn(verticalMargin, (bounds.height - labelHeight - verticalMargin).coerceAtLeast(verticalMargin)),
    )
}
