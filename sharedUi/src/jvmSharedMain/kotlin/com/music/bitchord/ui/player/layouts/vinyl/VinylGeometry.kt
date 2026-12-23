/*
 * Vinyl (black) skin concept inspired by Mochy Music by @realidkroo
 * (https://github.com/realidkroo/Mochy-Music, GPL-3.0).
 * Licensed under the GNU General Public License v3.0 (see LICENSE and NOTICE).
 */
package com.music.bitchord.ui.player.layouts.vinyl

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private const val RECORD_WIDTH_FRACTION = 0.703f
private const val RECORD_HEIGHT_FRACTION = 0.446f

internal class RecordGeometry(
    size: Size,
    mountTopInset: Int = 0,
    maxDiscBottom: Float? = null,
    landscape: Boolean = false,
    /** Keeps all of a portrait disc and its arm on screen, for previews. */
    wholeDisc: Boolean = false,
) {
    private val beside = (landscape && wholeDisc) || (!landscape && wholeDisc)
    val radius = if (landscape) {
        if (wholeDisc) minOf(size.height * 0.48f, size.width * 0.405f)
        else minOf(size.height * 0.56f, size.width * 0.62f)
    } else {
        val widthFraction = if (wholeDisc) 0.405f else RECORD_WIDTH_FRACTION
        val base = minOf(size.width * widthFraction, size.height * RECORD_HEIGHT_FRACTION)
        if (maxDiscBottom != null && maxDiscBottom > 0f) minOf(base, maxDiscBottom / 2f) else base
    }
    val unit = radius / RECORD_WIDTH_FRACTION
    val reach = (radius * if (landscape || wholeDisc) 1.24f else 1.39f).coerceAtLeast(1f)
    val outer = radius * 0.952f
    val inner = radius * 0.565f
    val center: Offset
    val pivot: Offset

    init {
        if (beside) {
            center = Offset(radius + size.width * 0.025f, if (landscape) size.height * 0.50f else radius)
            pivot = Offset(
                (center.x + radius * 1.11f).coerceAtMost(size.width - unit * 0.09f),
                (center.y - radius * 0.62f).coerceAtLeast(unit * 0.13f),
            )
        } else if (landscape) {
            // Portrait-style cropped close-up disc in landscape with the natural
            // 1.24x tonearm reach anchored in the top-right corner of the vinyl pane.
            pivot = Offset(
                size.width * 0.89f,
                maxOf(size.height * 0.14f, mountTopInset + unit * 0.088f).coerceAtMost(size.height * 0.35f),
            )
            val centerY = size.height * 0.50f
            val vertical = centerY - pivot.y
            val maxDistance = (reach + inner - radius * 0.02f).coerceAtLeast(0f)
            val maxHorizontal = sqrt((maxDistance * maxDistance - vertical * vertical).coerceAtLeast(0f))
            center = Offset(maxOf(size.width * 0.16f, pivot.x - maxHorizontal), centerY)
        } else {
            pivot = Offset(
                size.width * 0.895f,
                maxOf(size.width * 0.125f, mountTopInset + unit * 0.088f).coerceAtMost(radius * 1.6f),
            )
            val vertical = radius - pivot.y
            val maxDistance = (reach + inner - radius * 0.02f).coerceAtLeast(0f)
            val maxHorizontal = sqrt((maxDistance * maxDistance - vertical * vertical).coerceAtLeast(0f))
            center = Offset(maxOf(size.width * 0.163f, pivot.x - maxHorizontal), radius)
        }
    }

    private val distance = (center - pivot).getDistance()
    private val towardCenter = atan2(center.y - pivot.y, center.x - pivot.x)

    fun angle(progress: Float): Float {
        val groove = outer + (inner - outer) * progress.coerceIn(-0.10f, 1f)
        val cosine = (reach * reach + distance * distance - groove * groove) /
            (2f * reach * distance).coerceAtLeast(1f)
        return towardCenter - acos(cosine.coerceIn(-1f, 1f))
    }

    fun tip(progress: Float): Offset = polar(pivot, reach, angle(progress))

    fun fraction(angle: Float): Float {
        val point = polar(pivot, reach, angle.coerceIn(angle(0f), angle(1f)))
        return ((outer - (point - center).getDistance()) / (outer - inner).coerceAtLeast(1f)).coerceIn(0f, 1f)
    }
}

internal fun polar(center: Offset, radius: Float, radians: Float): Offset =
    center + Offset(cos(radians) * radius, sin(radians) * radius)

internal fun degrees(radians: Float) = radians * (180f / PI.toFloat())
