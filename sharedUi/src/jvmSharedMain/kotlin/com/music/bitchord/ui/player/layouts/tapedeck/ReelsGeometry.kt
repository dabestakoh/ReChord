package com.music.bitchord.ui.player.layouts.tapedeck

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.music.bitchord.data.settings.ReelCover
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// Shares of a reel's radius: the album-art hub, the bare tape core, and a full pack of tape.
internal const val REEL_HUB_FRACTION = 0.34f

internal const val REEL_CORE_FRACTION = 0.455f
internal const val REEL_FULL_FRACTION = 0.93f

// The flange's windows run between these; the metal outside them is the rim, which a big cover leaves bare.
internal const val WINDOW_INNER_FRACTION = 0.43f

internal const val WINDOW_OUTER_FRACTION = 0.95f

// One full turn of a reel by hand seeks through this share of the song.
internal const val REEL_SEEK_PER_TURN = 0.5f

// Degrees in one radian.
internal const val DEGREES = 180f / PI.toFloat()

/** How the Tape Deck layout's two reels are placed. */
internal enum class ReelLayout {
    /** Portrait: big reels on a diagonal, cropped by the screen edges. */
    PORTRAIT,
    /** Landscape: big reels on a diagonal, cropped by the stage's edges. */
    CROPPED,
    /** Landscape, "Whole reels": both whole, the supply reel up left and the take-up reel down right. */
    STAGGERED,
    /** Landscape, "Whole reels" lined up: both whole, level with each other. */
    LEVEL,
}

/** A stop on the tape's path between the reels: a roller of [radius] it wraps round, or a point it passes (0). */
internal class TapeNode(val center: Offset, val radius: Float)

/**
 * The straight run of tape, [from] to [to], that passes the head and the sensor. [padSide] is 1 when the
 * foam pad presses on the clockwise side of the tape's direction, -1 on the other; the head faces it.
 */
internal class DeckRun(val from: Offset, val to: Offset, val padSide: Float) {
    /** The point a share [along] the run and [across] pixels from the tape, toward the pad. */
    fun at(along: Float, across: Float = 0f): Offset {
        val d = to - from
        val len = d.getDistance().coerceAtLeast(1f)
        return from + d * along + Offset(-d.y / len, d.x / len) * (padSide * across)
    }
}

/**
 * Pure layout of the Tape Deck layout's two tape reels and the deck parts the tape runs through. In
 * portrait the supply reel (album art hub) sits top right and the take-up reel lower left, cropped by
 * the screen edges and clear of the player's side buttons, and the tape runs over two rollers in the
 * open corner with a guide roller tensioning it between them; the whole-reels choices apply only in
 * landscape. In landscape the tape runs through a small transport below the reels, ending at the capstan
 * with its pinch roller. In both, one straight [run] passes the tape sensor and then the head, which a
 * foam pad in a magnetic shield presses the tape against.
 */
internal class ReelsGeometry(
    val size: Size,
    landscape: Boolean = false,
    maxBottom: Float? = null,
    wholeReels: Boolean = false,
    levelReels: Boolean = false,
) {
    val layout: ReelLayout = when {
        !landscape -> ReelLayout.PORTRAIT
        !wholeReels -> ReelLayout.CROPPED
        levelReels -> ReelLayout.LEVEL
        else -> ReelLayout.STAGGERED
    }
    val radius: Float
    val supply: Offset
    val takeUp: Offset
    val hubRadius: Float
    /** Which way the supply reel sits from the take-up reel: 1 to the right (portrait), -1 to the left. */
    val supplySide: Float
    /** True when the tape runs through the landscape transport (rollers, head and capstan). */
    val hasTransport: Boolean = layout != ReelLayout.PORTRAIT
    /** Portrait's guide roller, which presses the tape in between the two outer [rollers]. */
    val guide: Offset
    val guideRadius: Float
    /** The transport's guide rollers' radius. */
    val rollerRadius: Float
    val capstanRadius: Float
    val pinchRadius: Float
    /** What the head, pad, shield and sensor are measured in; smaller in portrait or compact stages. */
    val partUnit: Float
    /** The rollers where the tape turns: portrait's outer pair, or where it enters and leaves the level run. */
    val rollers: List<Offset>
    /** Where the tape passes between the capstan (on the reels' side) and the pinch roller. */
    val capstanGap: Offset?
    val capstan: Offset?
    val pinch: Offset?
    /** The straight run of tape the sensor and the head sit on. */
    val run: DeckRun
    /** Where the sensor and the head sit, as shares of [run]. */
    val sensorAlong: Float = if (hasTransport) 0.26f else 0.2f
    val headAlong: Float = 0.62f
    /** The stops on the tape's path, from the supply reel to the take-up reel. */
    val tapeNodes: List<TapeNode>

    init {
        val w = size.width.coerceAtLeast(0f)
        val h = size.height.coerceAtLeast(0f)
        val bottom = if (landscape) h
        else (maxBottom?.takeIf { it > 0f } ?: (h * 0.62f)).coerceAtMost(h)
        when (layout) {
            ReelLayout.LEVEL -> {
                // Side by side with a clear gap; the transport runs underneath them.
                val r = minOf(bottom * 0.33f, w * 0.195f).coerceAtLeast(0f)
                radius = r
                val y = bottom / 2f - r * 0.24f
                supply = Offset(w / 2f - r * 1.24f, y)
                takeUp = Offset(w / 2f + r * 1.24f, y)
            }
            ReelLayout.STAGGERED -> {
                // Whole, on a gentle diagonal like the cropped look, with room for the transport below
                // the supply reel.
                val r = minOf(bottom * 0.29f, w * 0.225f).coerceAtLeast(0f)
                radius = r
                supply = Offset(w / 2f - r, bottom / 2f - r * 0.65f)
                takeUp = Offset(w / 2f + r, bottom / 2f + r * 0.65f)
            }
            ReelLayout.CROPPED -> {
                // On a diagonal inside the stage: the supply reel off the top left corner, the take-up
                // reel off the bottom, and neither past the stage's right edge into the controls.
                val s = Offset(w * 0.18f, bottom * 0.30f)
                val t = Offset(w * 0.62f, bottom * 0.72f)
                radius = minOf((t - s).getDistance() / 2.04f, w - t.x - w * 0.02f).coerceAtLeast(0f)
                supply = s
                takeUp = t
            }
            ReelLayout.PORTRAIT -> {
                var r = minOf(w * 0.40f, bottom * 0.5f)
                var s: Offset
                var t: Offset
                while (true) {
                    s = Offset(w * 0.80f, r)
                    t = Offset(w * 0.18f, bottom - r)
                    if ((t - s).getDistance() >= r * 2.04f || r <= w * 0.18f) break
                    r *= 0.97f
                }
                radius = r.coerceAtLeast(0f)
                supply = s
                takeUp = t
            }
        }
        hubRadius = radius * REEL_HUB_FRACTION
        supplySide = if (supply.x > takeUp.x) 1f else -1f

        when (layout) {
            ReelLayout.PORTRAIT -> {
                partUnit = radius * 0.72f
                rollerRadius = radius * 0.06f
                guideRadius = radius * 0.055f
                capstanRadius = 0f
                pinchRadius = 0f
                guide = beside(0f, 0.78f)
                rollers = listOf(beside(-0.75f, 1.07f), beside(0.5f, 0.95f))
                capstanGap = null
                capstan = null
                pinch = null
                // Portrait: the tape crosses from the first roller's corner side to the guide's reel side.
                val d = guide - rollers[0]
                val len = d.getDistance().coerceAtLeast(1f)
                val u = d / len
                val corner = Offset(-u.y, u.x) * supplySide
                val lean = ((rollerRadius + guideRadius) / len).coerceIn(0f, 1f)
                val v = u * lean + corner * sqrt((1f - lean * lean).coerceAtLeast(0f))
                run = DeckRun(rollers[0] + v * rollerRadius, guide - v * guideRadius, -supplySide)
                tapeNodes = listOf(
                    TapeNode(rollers[0], rollerRadius),
                    TapeNode(guide, guideRadius),
                    TapeNode(rollers[1], rollerRadius),
                )
            }
            ReelLayout.LEVEL -> {
                partUnit = radius
                rollerRadius = radius * 0.06f
                guideRadius = radius * 0.055f
                capstanRadius = radius * 0.032f
                pinchRadius = radius * 0.075f
                guide = Offset.Zero
                val runY = supply.y + radius * 1.3f + rollerRadius
                rollers = listOf(Offset(supply.x, runY - rollerRadius), Offset(takeUp.x, runY - rollerRadius))
                val gap = Offset((supply.x + takeUp.x) / 2f + radius * 0.4f, runY)
                capstanGap = gap
                capstan = gap - Offset(0f, capstanRadius)
                pinch = gap + Offset(0f, pinchRadius)
                run = DeckRun(Offset(supply.x, runY), gap, 1f)
                tapeNodes = listOf(
                    TapeNode(rollers[0], rollerRadius),
                    TapeNode(gap, 0f),
                    TapeNode(rollers[1], rollerRadius),
                )
            }
            ReelLayout.STAGGERED -> {
                partUnit = radius
                rollerRadius = radius * 0.06f
                guideRadius = radius * 0.055f
                capstanRadius = radius * 0.032f
                pinchRadius = radius * 0.075f
                guide = Offset.Zero
                val cornerY = maxOf(takeUp.y, supply.y + radius * 1.2f + rollerRadius)
                val runY = cornerY + rollerRadius
                val firstRoller = Offset(supply.x - radius * 0.5f, cornerY)
                rollers = listOf(firstRoller)
                val gap = Offset(takeUp.x - radius * 1.12f, runY)
                capstanGap = gap
                capstan = gap - Offset(0f, capstanRadius)
                pinch = gap + Offset(0f, pinchRadius)
                run = DeckRun(firstRoller + Offset(0f, rollerRadius), gap, 1f)
                tapeNodes = listOf(TapeNode(firstRoller, rollerRadius), TapeNode(gap, 0f))
            }
            ReelLayout.CROPPED -> {
                // Keep the left roller inside x >= 0 on narrow 45%-width landscape stages (560-640dp DAPs/phones)
                // and scale the transport unit when the run between the left margin and take-up reel is compact.
                val leftRollerX = maxOf(supply.x - radius * 0.5f, radius * 0.08f)
                val capstanGapX = takeUp.x - radius * 1.12f
                val runLen = (capstanGapX - leftRollerX).coerceAtLeast(0f)
                val verticalSupplyRoom = (bottom - supply.y - radius).coerceAtLeast(0f) / 0.44f
                val verticalTakeUpRoom = (bottom - takeUp.y).coerceAtLeast(0f) / 0.22f
                val u = minOf(radius, runLen * 0.95f, verticalSupplyRoom, verticalTakeUpRoom).coerceAtLeast(0f)
                partUnit = u
                rollerRadius = u * 0.06f
                guideRadius = radius * 0.055f
                capstanRadius = u * 0.032f
                pinchRadius = u * 0.075f
                guide = Offset.Zero
                val cornerY = maxOf(takeUp.y, supply.y + radius + u * 0.22f)
                val runY = cornerY + rollerRadius
                val firstRoller = Offset(leftRollerX, cornerY)
                rollers = listOf(firstRoller)
                val gap = Offset(capstanGapX, runY)
                capstanGap = gap
                capstan = gap - Offset(0f, capstanRadius)
                pinch = gap + Offset(0f, pinchRadius)
                run = DeckRun(Offset(leftRollerX, runY), gap, 1f)
                tapeNodes = listOf(TapeNode(firstRoller, rollerRadius), TapeNode(gap, 0f))
            }
        }
    }

    /** A point [along] the line joining the reels and [out] from it toward the open corner, in radii from its middle. */
    private fun beside(along: Float, out: Float): Offset {
        val d = takeUp - supply
        val len = d.getDistance().coerceAtLeast(1f)
        return (supply + takeUp) / 2f + d * (along * radius / len) +
            Offset(-d.y / len, d.x / len) * (supplySide * out * radius)
    }

    /** About how much tape lies between the reels, in radii; used to turn the reels as it winds on or off. */
    val tapeLength: Float = (listOf(supply) + tapeNodes.map { it.center } + takeUp)
        .zipWithNext { a, b -> (b - a).getDistance() }.sum() / radius.coerceAtLeast(1f)

    /** About how far along the whole tape path the sensor sits (0 to 1), so it can tell when tape is there. */
    val sensorShare: Float = ((rollers[0] - supply).getDistance() + (run.to - run.from).getDistance() * sensorAlong) /
        (tapeLength * radius).coerceAtLeast(1f)

    fun supplyPack(progress: Float): Float = radius * reelPackFraction(progress)
    fun takeUpPack(progress: Float): Float = radius * reelPackFraction(1f - progress)

    // Landscape's reload travel: far enough that both reels clear the screen, not just the stage, which
    // the system bars can inset by up to about a fifth of its height.
    val exitTravel: Float get() = maxOf(supply.y, takeUp.y) + radius * 1.15f + size.height * 0.2f
    val entryTravel: Float get() = size.height * 1.2f - minOf(supply.y, takeUp.y) + radius * 1.15f

    /** The radius of the album cover on a reel in the [cover] style. */
    fun coverRadius(cover: ReelCover): Float =
        if (cover == ReelCover.CENTER) hubRadius else radius * WINDOW_OUTER_FRACTION

    /** Where the seek time is shown: on the supply reel's flange, just below the hub. */
    val timeAnchor: Offset get() = supply + Offset(0f, hubRadius * 1.42f)

    /** The reel whose turning ring [point] lands on, if any: the nearer one when [tolerance] takes in both. */
    fun reelAt(point: Offset, tolerance: Float): Offset? = if (radius <= 0f) null else listOf(supply, takeUp).filter {
        val d = (point - it).getDistance()
        d >= hubRadius * 0.9f && d <= radius + tolerance
    }.minByOrNull { (point - it).getDistance() }
}

/** Clockwise angle, in degrees, of [point] around [center]. */
internal fun angleAround(center: Offset, point: Offset): Float =
    atan2(point.y - center.y, point.x - center.x) * 180f / PI.toFloat()

/**
 * Where a line from [toward] touches the circle of [radius] around [center]. Of the two such points,
 * the one farther from [awayFrom] is used.
 */
internal fun tangentPoint(center: Offset, radius: Float, toward: Offset, awayFrom: Offset): Offset {
    val (p1, p2) = tangentPoints(center, radius, toward) ?: return toward
    return if ((p1 - awayFrom).getDistance() >= (p2 - awayFrom).getDistance()) p1 else p2
}

/** Both points where lines from [toward] touch the circle, or null when [toward] is inside it. */
private fun tangentPoints(center: Offset, radius: Float, toward: Offset): Pair<Offset, Offset>? {
    val d = toward - center
    val dist = d.getDistance()
    if (dist <= radius) return null
    val a = atan2(d.y, d.x)
    val b = acos((radius / dist).coerceIn(-1f, 1f))
    return Pair(
        center + Offset(cos(a + b) * radius, sin(a + b) * radius),
        center + Offset(cos(a - b) * radius, sin(a - b) * radius),
    )
}

/**
 * Where tape on a pack turning counter-clockwise (as both reels do while playing) meets it: where it
 * leaves for [other] when [leaving], or where it arrives from [other]. The tape therefore always moves
 * the same way as the reel's edge it is wound on.
 */
internal fun packTangent(center: Offset, radius: Float, other: Offset, leaving: Boolean): Offset {
    val (p1, p2) = tangentPoints(center, radius, other) ?: return other
    fun agrees(p: Offset): Boolean {
        val out = p - center
        val travel = if (leaving) other - p else p - other
        // The edge's counter-clockwise direction at p is (out.y, -out.x).
        return out.y * travel.x - out.x * travel.y > 0f
    }
    return if (agrees(p1)) p1 else p2
}

/**
 * Radius of the wound tape, as a share of the reel's radius, at [progress]. The tape's area changes
 * steadily, so a supply pack thins slowly at first and quickly near the end, like a real reel.
 */
internal fun reelPackFraction(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    val core2 = REEL_CORE_FRACTION * REEL_CORE_FRACTION
    val full2 = REEL_FULL_FRACTION * REEL_FULL_FRACTION
    return sqrt(core2 + (full2 - core2) * (1f - p))
}

/** How fast a reel with a pack of [packFraction] turns, relative to a full reel. */
internal fun reelSpinRatio(packFraction: Float): Float =
    REEL_FULL_FRACTION / packFraction.coerceIn(REEL_CORE_FRACTION, REEL_FULL_FRACTION)

/** Change in angle from [from] to [to] degrees, taking the short way round. */
internal fun shortestTurn(from: Float, to: Float): Float {
    var d = (to - from) % 360f
    if (d > 180f) d -= 360f
    if (d < -180f) d += 360f
    return d
}

/**
 * What of a landscape stage of [size] its reels may draw on: up to the controls on one side, but past the
 * other three edges, since the stage stops at the system bars and camera cutout and the screen does not.
 */
internal fun landscapeReelBounds(size: Size, controlsOnLeft: Boolean): Rect = Rect(
    left = if (controlsOnLeft) 0f else -size.width,
    top = -size.height,
    right = if (controlsOnLeft) size.width * 2f else size.width,
    bottom = size.height * 2f,
)

/** Clips the landscape reels to [landscapeReelBounds], so the screen's own edges are what crop them. */
@Composable
internal fun Modifier.clipLandscapeReels(): Modifier {
    val controlsOnLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    return drawWithContent {
        val bounds = landscapeReelBounds(size, controlsOnLeft)
        clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom) { this@drawWithContent.drawContent() }
    }
}
