package com.music.bitchord.ui.player.layouts.speaker

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// Shares of the speaker's frame radius, measured on the mockup.
internal const val SPEAKER_SCREW_FRACTION = 0.962f

internal const val SPEAKER_ARC_FRACTION = 0.915f
private const val SPEAKER_GASKET_FRACTION = 0.885f
internal const val SPEAKER_SURROUND_OUTER = 0.86f
internal const val SPEAKER_CONE_FRACTION = 0.72f
internal const val SPEAKER_CAP_FRACTION = 0.33f

/** The seek arc's ends, in degrees clockwise from 12 o'clock. */
internal class SpeakerArc(val start: Float, val end: Float) {
    val sweep get() = end - start

    fun angle(progress: Float): Float = start + progress.coerceIn(0f, 1f) * sweep

    /** The progress at [angle], held to the arc's ends: a touch in the gap belongs to the nearer end. */
    fun progress(angle: Float): Float {
        val gapMiddle = (end + start + 360f) / 2f
        var a = angle
        while (a >= gapMiddle) a -= 360f
        while (a < gapMiddle - 360f) a += 360f
        return ((a - start) / sweep).coerceIn(0f, 1f)
    }
}

/** The close-up's arc: through the right-hand side that is always on screen. It starts later to clear the pull handle. */
internal val SPEAKER_CROPPED_ARC = SpeakerArc(20f, 165f)

// The room the player's pull handle takes at the top centre in portrait, with the seek knob beside it: how far it
// reaches either side of the middle and below the status bar, as shares of the width (sized for the narrowest screens).
private const val HANDLE_REACH = 0.105f

private const val HANDLE_DEPTH = 0.09f

// How far below the status bar a touch is still the handle's, as a share of the width.
private const val HANDLE_TOUCH = 0.05f

/** The whole speaker's arc: round it like a volume knob, with its gap at the bottom for the time. */
internal val SPEAKER_FULL_ARC = SpeakerArc(-140f, 140f)

private const val CLOSE_UP_WIDTH = 0.703f
private const val CLOSE_UP_HEIGHT = 0.446f
private const val WHOLE_WIDTH = 0.405f

/** The close-up's radius; [whole] keeps all of the speaker on screen. [floor] is the lowest it may reach. */
private fun closeUpRadius(size: Size, floor: Float?, landscape: Boolean, whole: Boolean): Float {
    if (landscape) {
        return if (whole) min(size.height * 0.48f, size.width * WHOLE_WIDTH)
        else min(size.height * 0.56f, size.width * 0.62f)
    }
    val widest = min(size.width * (if (whole) WHOLE_WIDTH else CLOSE_UP_WIDTH), size.height * CLOSE_UP_HEIGHT)
    return if (floor != null && floor > 0f) min(widest, floor / 2f) else widest
}

/** The close-up's centre: as far left as still leaves its rim within reach of the top right corner. */
private fun closeUpCenter(size: Size, radius: Float, topInset: Int, landscape: Boolean, whole: Boolean): Offset {
    val y = if (landscape) size.height * 0.50f else radius
    if (whole) return Offset(radius + size.width * 0.025f, y)
    val margin = topInset + radius / CLOSE_UP_WIDTH * 0.088f
    val corner = if (landscape) {
        Offset(size.width * 0.89f, maxOf(size.height * 0.14f, margin).coerceAtMost(size.height * 0.35f))
    } else {
        Offset(size.width * 0.895f, maxOf(size.width * 0.125f, margin).coerceAtMost(radius * 1.6f))
    }
    val reach = (radius * if (landscape) 1.24f else 1.39f).coerceAtLeast(1f) + radius * 0.565f - radius * 0.02f
    val down = y - corner.y
    val across = sqrt((reach * reach - down * down).coerceAtLeast(0f))
    return Offset(maxOf(size.width * if (landscape) 0.16f else 0.163f, corner.x - across), y)
}

/**
 * Pure layout of the Speaker layout's driver. The close-up runs off the left edge of the
 * screen, leaving the right-hand side of the seek arc in reach. [full] fits all of it on screen instead; [centered] puts it in the middle of its
 * box (the appearance page's preview).
 */
internal class SpeakerGeometry(
    size: Size,
    mountTopInset: Int = 0,
    maxDiscBottom: Float? = null,
    landscape: Boolean = false,
    whole: Boolean = false,
    centered: Boolean = false,
    full: Boolean = false,
) {
    val radius: Float
    val center: Offset
    val arc: SpeakerArc

    /** The player's pull handle, whose touches are never the arc's; null where it is not above the speaker. */
    private val handle: Rect? = if (centered || landscape) null else Rect(
        size.width * (0.5f - HANDLE_REACH), 0f, size.width * (0.5f + HANDLE_REACH), mountTopInset + size.width * HANDLE_TOUCH,
    )

    /** Turns the frame so no screw sits under the time (the whole speaker) or the pull handle (the close-up). */
    val screwTurn: Float

    init {
        when {
            centered -> {
                radius = size.minDimension * 0.46f
                center = Offset(size.width / 2f, size.height / 2f)
            }
            full && !landscape -> {
                val top = mountTopInset + size.width * 0.05f
                val bottom = maxDiscBottom?.takeIf { it > 0f } ?: (size.height * 0.62f)
                radius = min(size.width * 0.44f, (bottom - top) / 2f).coerceAtLeast(0f)
                center = Offset(size.width / 2f, top + radius)
            }
            else -> {
                radius = closeUpRadius(size, maxDiscBottom, landscape, whole || full)
                center = closeUpCenter(size, radius, mountTopInset, landscape, whole || full)
            }
        }
        val start = if (centered || full || landscape) SPEAKER_CROPPED_ARC.start else startClearOfHandle(size, mountTopInset)
        arc = when {
            full && !centered -> SPEAKER_FULL_ARC
            start > SPEAKER_CROPPED_ARC.start -> SpeakerArc(start, SPEAKER_CROPPED_ARC.end)
            else -> SPEAKER_CROPPED_ARC
        }
        screwTurn = when {
            centered -> 0f
            full -> -12.5f
            landscape -> 0f
            // Puts the handle midway between two screws, wherever the screen's shape has it on the frame.
            else -> {
                val under = angleOf(Offset(size.width / 2f, mountTopInset + size.width * HANDLE_TOUCH / 2f)) - 12.5f
                under - 45f * floor(under / 45f + 0.5f)
            }
        }
    }

    /** Where the close-up's arc can start without running under the player's pull handle. */
    private fun startClearOfHandle(size: Size, topInset: Int): Float {
        var start = SPEAKER_CROPPED_ARC.start
        for (angle in SPEAKER_CROPPED_ARC.start.toInt()..70) {
            val at = pointAt(angle.toFloat(), arcRadius)
            val under = abs(at.x - size.width / 2f) < size.width * HANDLE_REACH && at.y < topInset + size.width * HANDLE_DEPTH
            if (under) start = angle + 1f
        }
        return start
    }

    val arcRadius get() = radius * SPEAKER_ARC_FRACTION
    val coneRadius get() = radius * SPEAKER_CONE_FRACTION
    val capRadius get() = radius * SPEAKER_CAP_FRACTION

    /** The point [distance] from the centre at [angle] degrees clockwise from 12 o'clock. */
    fun pointAt(angle: Float, distance: Float): Offset {
        val rad = angle / 180f * PI.toFloat()
        return Offset(center.x + sin(rad) * distance, center.y - cos(rad) * distance)
    }

    fun knob(progress: Float): Offset = pointAt(arc.angle(progress), arcRadius)

    /** The angle of [point] in degrees clockwise from 12 o'clock, from -180 to 180. */
    fun angleOf(point: Offset): Float =
        atan2(point.x - center.x, -(point.y - center.y)) * 180f / PI.toFloat()

    fun progressAt(point: Offset): Float = arc.progress(angleOf(point))

    /** Whether [point] is on the seek arc, within [tolerance] of it. */
    fun onArc(point: Offset, tolerance: Float): Boolean {
        if (handle?.contains(point) == true) return false
        val d = point - center
        val distance = sqrt(d.x * d.x + d.y * d.y)
        if (abs(distance - arcRadius) > tolerance) return false
        val angle = angleOf(point)
        return angle >= arc.start - 12f && angle <= arc.end + 12f
    }

    /** How hard a tap at [point] hits the cone: hardest on the screen, softer toward the rim; 0 off the cone. */
    fun punchAt(point: Offset): Float {
        val d = (point - center).getDistance()
        if (radius <= 0f || d > coneRadius) return 0f
        return 1f - 0.45f * easeInOut((d - capRadius) / (coneRadius - capRadius))
    }
}
