package com.music.bitchord.ui.player.layouts.tapedeck

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.cos
import kotlin.math.sin

// Just short of a full turn, which an arc would treat as none at all.
private const val WRAP_DEGREES = 359f

/** Cached brushes, paths, and scratch buffers for the fixed deck parts and tape strip at one size. */
internal class RollerArt(val center: Offset, val radius: Float) {
    val brush: Brush = Brush.radialGradient(
        0f to metalLight, 0.6f to metalMid, 1f to metalDark,
        center = center + Offset(-radius * 0.3f, -radius * 0.3f),
        radius = (radius * 1.2f).coerceAtLeast(1f),
    )
}

internal class DeckArt(val g: ReelsGeometry) {
    private val u = g.partUnit.coerceAtLeast(1f)
    val headSteel: Brush = Brush.horizontalGradient(
        0f to metalMid, 0.35f to metalLight, 0.7f to metalMid, 1f to metalDark,
        startX = -0.17f * u, endX = 0.17f * u,
    )
    val shade: Brush = SolidColor(Color.Black.copy(alpha = 0.4f))
    val shieldPlate: Brush = Brush.verticalGradient(
        0f to Color(0xFF17181B), 1f to Color(0xFF2A2C31),
        startY = 0f, endY = (0.12f * u).coerceAtLeast(1f),
    )
    val foamPad: Brush = Brush.verticalGradient(
        0f to Color(0xFFE9DDBF), 1f to Color(0xFFB9A67F),
        startY = 0f, endY = (0.07f * u).coerceAtLeast(1f),
    )
    val headCan: Brush = Brush.verticalGradient(
        0f to metalMid, 0.6f to metalDark, 1f to Color(0xFF26272B),
        startY = -0.17f * u, endY = -0.02f * u,
    )
    val headFace: Brush = Brush.horizontalGradient(
        0f to metalMid, 0.5f to Color.White, 1f to metalMid,
        startX = -0.1f * u, endX = 0.1f * u,
    )
    val spring: Path = Path().apply {
        moveTo(-0.145f * u, 0.095f * u)
        quadraticTo(0f, 0.055f * u, 0.145f * u, 0.095f * u)
    }
    val springStroke: Stroke = Stroke(0.016f * u, cap = StrokeCap.Round)

    val sensorBody: Brush = Brush.verticalGradient(
        0f to Color(0xFF45474E), 1f to Color(0xFF17181B),
        startY = -0.14f * u, endY = 0.09f * u,
    )
    val sensorLamp: Offset = Offset(0f, -0.095f * u)
    val sensorGlow: Brush = Brush.radialGradient(
        0f to Color(0x9959F08A), 1f to Color.Transparent,
        center = sensorLamp, radius = (0.07f * u).coerceAtLeast(1f),
    )

    val rollers: List<RollerArt> = g.rollers.map { RollerArt(it, g.rollerRadius) }
    val guide: RollerArt? = if (!g.hasTransport) RollerArt(g.guide, g.guideRadius) else null
    val pinchRubber: Brush? = g.pinch?.let { p ->
        val r = g.pinchRadius
        Brush.radialGradient(
            0f to Color(0xFF3A3B40), 0.7f to Color(0xFF18181B), 1f to Color(0xFF0B0B0D),
            center = p + Offset(-r * 0.3f, -r * 0.3f), radius = (r * 1.2f).coerceAtLeast(1f),
        )
    }
    val pinchHub: RollerArt? = g.pinch?.let { RollerArt(it, g.pinchRadius * 0.38f) }
    val capstan: RollerArt? = g.capstan?.let { RollerArt(it, g.capstanRadius) }

    val wholeTapePath: Path = Path()
    val segmentTapePath: Path = Path()
    val tapeMeasure: PathMeasure = PathMeasure()
    val tapeWidth: Float = g.radius * TAPE_THICKNESS
    val tapeShadowStroke: Stroke = Stroke(tapeWidth * 1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val tapeMainStroke: Stroke = Stroke(tapeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val glint: Float = g.radius * 0.22f
    val gap: Float = g.radius * 0.33f
    private val dashIntervals: FloatArray = floatArrayOf(glint.coerceAtLeast(1f), gap.coerceAtLeast(1f))
    private val glintStrokes = arrayOfNulls<Stroke>(64)

    fun glintStroke(phase: Float): Stroke {
        val slot = ((phase / (glint + gap) * glintStrokes.size).toInt()).coerceIn(0, glintStrokes.lastIndex)
        glintStrokes[slot]?.let { return it }
        return Stroke(
            tapeWidth * 0.4f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
            pathEffect = PathEffect.dashPathEffect(dashIntervals, (slot + 0.5f) * (glint + gap) / glintStrokes.size),
        ).also {
            glintStrokes[slot] = it
        }
    }
}

/**
 * Populates [out] with the seated tape as one unbroken line: the outermost turn of the supply pack,
 * over the deck's rollers (and through the landscape transport), and on round the outermost turn of
 * the take-up pack.
 */
private fun fillTapePath(out: Path, g: ReelsGeometry, supplyPack: Float, takeUpPack: Float) {
    out.reset()
    val nodes = g.tapeNodes
    val start = packTangent(g.supply, supplyPack, nodes.first().center, leaving = true)
    val end = packTangent(g.takeUp, takeUpPack, nodes.last().center, leaving = false)
    out.arcTo(Rect(g.supply, supplyPack), angleAround(g.supply, start) + WRAP_DEGREES, -WRAP_DEGREES, forceMoveTo = true)
    out.lineTo(start.x, start.y)
    var previous = start
    for (i in nodes.indices) {
        val node = nodes[i]
        val next = nodes.getOrNull(i + 1)?.center ?: end
        val c = node.center
        if (node.radius < 0.5f) {
            out.lineTo(c.x, c.y)
            previous = c
            continue
        }
        // Wrap the outside of the roller: the side away from the corner the tape turns through.
        val toPrevious = (previous - c).let { it / it.getDistance().coerceAtLeast(0.001f) }
        val toNext = (next - c).let { it / it.getDistance().coerceAtLeast(0.001f) }
        val inside = c + (toPrevious + toNext) * (g.radius * 4f)
        val entry = tangentPoint(c, node.radius, previous, inside)
        val exit = tangentPoint(c, node.radius, next, inside)
        out.lineTo(entry.x, entry.y)
        val from = angleAround(c, entry)
        out.arcTo(Rect(c, node.radius), from, shortestTurn(from, angleAround(c, exit)), false)
        previous = exit
    }
    out.lineTo(end.x, end.y)
    out.arcTo(Rect(g.takeUp, takeUpPack), angleAround(g.takeUp, end), -WRAP_DEGREES, forceMoveTo = false)
}

/**
 * Draws the tape between [from] and [to] (shares of the way from the supply reel to the take-up reel), so
 * it can be drawn off one reel and onto the other; its turns round the packs go with whichever end is
 * still joined. [travel] is how far it has run, in reel radii: soft glints on the tape move with it.
 */
internal fun DrawScope.drawTape(
    deck: DeckArt,
    supplyPack: Float,
    takeUpPack: Float,
    from: Float,
    to: Float,
    travel: Float,
    colors: ReelColors,
) {
    val g = deck.g
    if (g.radius <= 1f || to - from <= 0.001f) return
    val width = deck.tapeWidth
    val supplyTurn = (supplyPack - width / 2f).coerceAtLeast(0.5f)
    val takeUpTurn = (takeUpPack - width / 2f).coerceAtLeast(0.5f)
    fillTapePath(deck.wholeTapePath, g, supplyTurn, takeUpTurn)
    val path: Path
    val startAt: Float
    if (from <= 0f && to >= 1f) {
        path = deck.wholeTapePath
        startAt = 0f
    } else {
        val measure = deck.tapeMeasure
        measure.setPath(deck.wholeTapePath, false)
        val supplyWrap = supplyTurn * WRAP_DEGREES / DEGREES
        val between = (measure.length - supplyWrap - takeUpTurn * WRAP_DEGREES / DEGREES).coerceAtLeast(0f)
        startAt = if (from <= 0f) 0f else supplyWrap + between * from
        val endAt = if (to >= 1f) measure.length else supplyWrap + between * to
        deck.segmentTapePath.reset()
        measure.getSegment(startAt, endAt.coerceAtLeast(startAt), deck.segmentTapePath, true)
        path = deck.segmentTapePath
    }
    drawPath(path, Color.Black.copy(alpha = 0.45f), style = deck.tapeShadowStroke)
    drawPath(path, colors.tapeLight, style = deck.tapeMainStroke)
    val period = deck.glint + deck.gap
    if (period > 0.5f && deck.glint >= 1f && deck.gap >= 1f) {
        val phase = (startAt - travel * g.radius).mod(period)
        drawPath(path, Color(0x66FFE2C4), style = deck.glintStroke(phase))
    }
}

/** A polished steel roller turned by [angle] degrees, with a dark axle and three marks. */
private fun DrawScope.drawSteelRoller(roller: RollerArt, angle: Float = 0f) {
    val c = roller.center
    val r = roller.radius
    if (r <= 0f) return
    drawCircle(Color.Black.copy(alpha = 0.4f), r * 1.25f, c + Offset(0f, r * 0.3f))
    drawCircle(roller.brush, r, c)
    for (i in 0 until 3) {
        val a = (angle + i * 120f) / DEGREES
        drawCircle(metalDark, r * 0.13f, c + Offset(cos(a), sin(a)) * (r * 0.64f))
    }
    drawCircle(Color(0xFF1A1B1F), r * 0.3f, c)
}

/** Draws [block] with the tape running left to right through the origin at [along] the run, the pad side down. */
private inline fun DrawScope.onRun(g: ReelsGeometry, along: Float, crossinline block: DrawScope.() -> Unit) {
    val run = g.run
    val at = run.at(along)
    withTransform({
        translate(at.x, at.y)
        rotate(angleAround(run.from, run.to), Offset.Zero)
        scale(1f, run.padSide, Offset.Zero)
    }) { block() }
}

/**
 * The tape head with, across the tape from it, the foam pad that presses the tape on: a pale felt block on
 * a bronze leaf spring, inside the magnetic shield's bent metal plate.
 */
private fun DrawScope.drawHeadAndPad(deck: DeckArt) {
    val u = deck.g.partUnit
    if (u <= 0f) return
    fun box(l: Float, t: Float, w: Float, h: Float, brush: Brush, corner: Float) =
        drawRoundRect(brush, Offset(l * u, t * u), Size(w * u, h * u), CornerRadius(corner * u))

    // The shield: a plate along the back with an arm up each side of the pad.
    box(-0.175f, 0.03f, 0.35f, 0.115f, deck.shade, 0.02f)
    box(-0.17f, 0.035f, 0.34f, 0.09f, deck.shieldPlate, 0.015f)
    box(-0.17f, 0.105f, 0.34f, 0.025f, deck.headSteel, 0.01f)
    box(-0.17f, 0.03f, 0.022f, 0.1f, deck.headSteel, 0.008f)
    box(0.148f, 0.03f, 0.022f, 0.1f, deck.headSteel, 0.008f)

    // The leaf spring, bowed toward the tape under the pad.
    drawPath(deck.spring, Color(0xFFC98B4A), style = deck.springStroke)

    // The foam pad, with its open pores.
    box(-0.075f, 0f, 0.15f, 0.07f, deck.foamPad, 0.014f)
    for (i in 0 until 12) {
        val x = -0.062f + (i % 6) * 0.025f + (i / 6) * 0.008f
        val y = 0.03f + (i / 6) * 0.02f + (i % 2) * 0.006f
        drawCircle(Color(0xFF8C7A56).copy(alpha = 0.75f), 0.0055f * u, Offset(x * u, y * u))
    }

    // The head: its can, polished face, and the gap that reads the tape.
    box(-0.135f, -0.165f, 0.27f, 0.17f, deck.shade, 0.03f)
    box(-0.13f, -0.17f, 0.26f, 0.15f, deck.headCan, 0.025f)
    box(-0.1f, -0.055f, 0.2f, 0.055f, deck.headFace, 0.02f)
    drawLine(Color(0xFF1A1B1F), Offset(0f, -0.055f * u), Offset.Zero, strokeWidth = (0.01f * u).coerceAtLeast(1f))
    drawCircle(metalLight, 0.016f * u, Offset(-0.085f * u, -0.125f * u))
    drawCircle(Color(0xFF3A3C42), 0.007f * u, Offset(-0.085f * u, -0.125f * u))
    drawCircle(metalLight, 0.016f * u, Offset(0.085f * u, -0.125f * u))
    drawCircle(Color(0xFF3A3C42), 0.007f * u, Offset(0.085f * u, -0.125f * u))
}

/** The optical tape sensor: a dark fork round the tape, its lamp on one side and its eye on the other. */
private fun DrawScope.drawTapeSensor(deck: DeckArt, tape: Boolean) {
    val u = deck.g.partUnit
    if (u <= 0f) return
    val w = 0.13f * u
    val corner = CornerRadius(0.018f * u)
    drawRoundRect(Color.Black.copy(alpha = 0.4f), Offset(-w * 0.54f, -0.135f * u), Size(w * 1.08f, 0.235f * u), corner)
    drawRoundRect(deck.sensorBody, Offset(-w / 2f, -0.14f * u), Size(w, 0.11f * u), corner)
    drawRoundRect(deck.sensorBody, Offset(-w / 2f, 0.03f * u), Size(w, 0.06f * u), corner)
    // The beam's lens on each side of the tape.
    drawCircle(Color(0xFF7A2B2B), 0.014f * u, Offset(0f, -0.036f * u))
    drawCircle(Color(0xFF7A2B2B), 0.014f * u, Offset(0f, 0.036f * u))
    if (tape) drawCircle(deck.sensorGlow, 0.07f * u, deck.sensorLamp)
    drawCircle(if (tape) Color(0xFF7CF7A3) else Color(0xFF2B4A35), 0.02f * u, deck.sensorLamp)
}

/**
 * The deck's fixed parts, which stay put while reels come and go: portrait's three rollers, or the
 * landscape transport's guide rollers, capstan and rubber pinch roller, and on both the sensor, head, foam
 * pad and magnetic shield. The rollers turn with the tape that has run over them ([travel], in reel
 * radii), and the sensor's light is on while there is tape in it ([tapeInSensor]).
 */
internal fun DrawScope.drawDeck(deck: DeckArt, travel: Float, tapeInSensor: Boolean) {
    val g = deck.g
    if (g.radius <= 1f) return
    fun turned(r: Float) = (travel * g.radius / r.coerceAtLeast(0.5f) * DEGREES) % 360f
    onRun(g, g.headAlong) { drawHeadAndPad(deck) }
    onRun(g, g.sensorAlong) { drawTapeSensor(deck, tapeInSensor) }
    val rollerAngle = -turned(g.rollerRadius)
    for (i in deck.rollers.indices) drawSteelRoller(deck.rollers[i], rollerAngle)
    if (!g.hasTransport) {
        // The tape runs over its other side, so it turns the other way.
        deck.guide?.let { drawSteelRoller(it, turned(g.guideRadius)) }
        return
    }
    val pinchCenter = g.pinch
    val pinchRubber = deck.pinchRubber
    val pinchHub = deck.pinchHub
    if (pinchCenter != null && pinchRubber != null && pinchHub != null && g.pinchRadius > 0f) {
        val r = g.pinchRadius
        drawCircle(Color.Black.copy(alpha = 0.4f), r * 1.15f, pinchCenter + Offset(0f, r * 0.25f))
        drawCircle(pinchRubber, r, pinchCenter)
        drawSteelRoller(pinchHub, turned(r))
    }
    deck.capstan?.let { drawSteelRoller(it) }
}
