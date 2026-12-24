/*
 * Vinyl (black) and Poster skin concepts inspired by Mochy Music by @realidkroo
 * (https://github.com/realidkroo/Mochy-Music, GPL-3.0).
 * Licensed under the GNU General Public License v3.0 (see LICENSE and NOTICE).
 */
package com.music.bitchord.ui.player.layouts.poster

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.music.bitchord.ui.player.PlayerPlatform
import kotlin.math.exp

/**
 * Pre-computed `(x, y, nx, ny)` anchors for every curved rim visualizer bar,
 * built once per size inside `drawWithCache` so per-frame drawing makes zero
 * native `PathMeasure` JNI calls and zero allocations.
 */
internal class RimBarAnchors(val count: Int, val data: FloatArray)

internal fun buildRimBarAnchors(measure: PathMeasure, count: Int, outwardSign: Float): RimBarAnchors? {
    val totalLen = measure.length
    if (totalLen <= 1f || count <= 0) return null
    val pad = totalLen * 0.03f
    val span = (totalLen - pad * 2f).coerceAtLeast(1f)
    val data = FloatArray(count * 4)
    for (i in 0 until count) {
        val dist = pad + span * (i + 0.5f) / count
        val pt = measure.getPosition(dist)
        val tan = measure.getTangent(dist)
        val base = i * 4
        data[base] = pt.x
        data[base + 1] = pt.y
        data[base + 2] = -tan.y * outwardSign
        data[base + 3] = tan.x * outwardSign
    }
    return RimBarAnchors(count, data)
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCurvedRimVisualizer(
    anchors: RimBarAnchors?,
    levels: FloatArray,
    color: Color,
    expandAmount: Float,
    maxBarPx: Float,
    baseOffsetPx: Float,
    barStrokePx: Float,
) {
    if (anchors == null || levels.isEmpty()) return
    val count = minOf(anchors.count, levels.size)
    val data = anchors.data
    val push = baseOffsetPx + expandAmount * 6.dp.toPx()
    val minLen = 2.dp.toPx()
    for (i in 0 until count) {
        val level = levels[i].coerceIn(0f, 1f)
        if (level <= 0.005f) continue
        val base = i * 4
        val px = data[base]
        val py = data[base + 1]
        val nx = data[base + 2]
        val ny = data[base + 3]
        val sx = px + nx * push
        val sy = py + ny * push
        val len = minLen + level * maxBarPx
        drawLine(
            color = color.copy(alpha = (0.28f + level * 0.44f).coerceIn(0f, 0.78f)),
            start = Offset(sx, sy),
            end = Offset(sx + nx * len, sy + ny * len),
            strokeWidth = barStrokePx,
            cap = StrokeCap.Round,
        )
    }
}

internal const val POSTER_RIM_VISUALIZER_OFFSET_DP = 6.5f

private const val VISUALIZER_BANDS = 24

/** The shortest time between two steps: about 60 a second, whatever the display runs at. */
private const val VISUALIZER_STEP_NS = 14_000_000L

/** The levels of the bars along the cover's rim, easing toward what is being heard. */
internal class PosterVisualizerLevels {
    val bands = FloatArray(VISUALIZER_BANDS)
    private val heard = FloatArray(VISUALIZER_BANDS)

    /** Changes with every step, so whatever draws the [bands] knows to draw again. */
    var tick by mutableLongStateOf(0L)
        private set

    fun clear() {
        bands.fill(0f)
        tick++
    }

    /** Moves the bars on by [seconds]; returns the tallest. */
    fun step(now: Long, seconds: Float, listening: Boolean): Float {
        val hasSound = listening && PlayerPlatform.host.readVisualizerSpectrum(heard)
        val attack = 1f - exp(-seconds * 28f)
        val decay = 1f - exp(-seconds * 11f)
        var tallest = 0f
        for (i in bands.indices) {
            val target = if (hasSound) heard[i] else 0f
            val level = bands[i]
            val next = level + (target - level) * if (target > level) attack else decay
            bands[i] = if (next < 0.003f) 0f else next
            tallest = maxOf(tallest, bands[i])
        }
        tick = now
        return tallest
    }
}

/** Runs the visualizer while [active], listening to the song only while it plays. */
@Composable
internal fun rememberPosterVisualizer(active: Boolean, isPlaying: Boolean, reduced: Boolean): PosterVisualizerLevels {
    val levels = remember { PosterVisualizerLevels() }
    if (active && isPlaying && !reduced) {
        DisposableEffect(Unit) {
            PlayerPlatform.host.setVisualizerActive(true)
            onDispose { PlayerPlatform.host.setVisualizerActive(false) }
        }
    }
    LaunchedEffect(active, isPlaying, reduced) {
        if (!active || reduced) {
            levels.clear()
            return@LaunchedEffect
        }
        var last = 0L
        while (true) {
            val now = withFrameNanos { it }
            if (last != 0L && now - last < VISUALIZER_STEP_NS) continue
            val seconds = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceIn(0.001f, 0.08f)
            last = now
            val tallest = levels.step(now, seconds, listening = isPlaying)
            // Paused, the bars sink to nothing and the loop has no more to do.
            if (!isPlaying && tallest == 0f) break
        }
    }
    return levels
}
