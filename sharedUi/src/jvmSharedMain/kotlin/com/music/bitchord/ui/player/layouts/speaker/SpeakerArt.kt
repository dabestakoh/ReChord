package com.music.bitchord.ui.player.layouts.speaker

import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.settings.SpeakerAppearance
import com.music.bitchord.data.settings.SpeakerColorMode
import com.music.bitchord.data.settings.SpeakerConeFinish
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private const val SPEAKER_RIDGES = 14

// The screen's bezel, as a share of the screen's radius.
internal const val BEZEL = 1.08f

// The box the screen is laid out in, wide enough for its shadow and the glow it throws on the cone.
internal const val SCREEN_BOX = 1.6f

// Light falls from the top left. Angles in a sweep gradient's terms: 0 at 3 o'clock, turning clockwise.
internal const val LIGHT = 225f

internal const val AWAY = 45f

// Screws round the frame, in degrees clockwise from 12 o'clock.
internal val SPEAKER_SCREWS = floatArrayOf(-10f, 35f, 80f, 125f, 170f, 215f, 260f, 305f)

/** The colours of the speaker's parts. */
internal class SpeakerColors(
    val frameLight: Color,
    val frameDark: Color,
    val surround: Color,
    val cone: Color,
    val coneDeep: Color,
    val screw: Color,
)

internal fun speakerColors(appearance: SpeakerAppearance, palette: Color): SpeakerColors {
    val usablePalette = palette.takeUnless { it == Color.Unspecified || it == Color.White } ?: Color(0xFF5E5F70)
    val tone = when (appearance.colorMode) {
        SpeakerColorMode.GRAPHITE -> Color(0xFF5E5F70)
        SpeakerColorMode.ALBUM -> lerp(Color(0xFF3A3B48), usablePalette, 0.6f)
        SpeakerColorMode.CUSTOM -> Color(appearance.customColor)
    }
    val cone = when (appearance.finish) {
        SpeakerConeFinish.ALUMINUM -> lerp(Color(0xFFA9ABB6), tone, 0.35f)
        SpeakerConeFinish.WOVEN -> lerp(Color(0xFF3C3D48), tone, 0.55f)
        SpeakerConeFinish.PAPER -> tone
    }
    return SpeakerColors(
        frameLight = lerp(Color(0xFF3B3C4A), tone, 0.22f),
        frameDark = lerp(Color(0xFF1C1D25), tone, 0.10f),
        surround = lerp(Color(0xFF17181F), tone, 0.10f),
        cone = cone,
        coneDeep = lerp(cone, Color(0xFF15161C), 0.45f),
        screw = Color(0xFF8E909C),
    )
}

/** Fine grain shared by every speaker: brushed metal, paper and rubber all take a little of it. */
internal object SpeakerGrain {
    val bitmap: ImageBitmap by lazy {
        val size = 128
        val image = ImageBitmap(size, size)
        val canvas = Canvas(image)
        val random = Random(7)
        val paint = Paint().apply { strokeWidth = 1f; strokeCap = StrokeCap.Square }
        for (level in 0 until 4) {
            val light = level % 2 == 0
            val points = List(size * size / 9) { Offset(random.nextInt(size) + 0.5f, random.nextInt(size) + 0.5f) }
            paint.color = (if (light) Color.White else Color.Black).copy(alpha = 0.25f + level * 0.18f)
            canvas.drawPoints(PointMode.Points, points, paint)
        }
        image
    }

    fun brush(): Brush = ShaderBrush(ImageShader(bitmap, TileMode.Repeated, TileMode.Repeated))
}

private const val TILE_CELLS = 8

/** The side, in whole pixels, of a tile holding [cells] repeats of a pattern [step] pixels apart, so its edges meet. */
internal fun tileSide(step: Float, cells: Int = TILE_CELLS): Int = (step * cells).roundToInt().coerceAtLeast(cells)

/** Fine patterns as small repeating tiles: as paths they would be hundreds of lines, worked out again at every size. */
private object SpeakerTiles {
    /** The woven cone's threads, light over dark. */
    fun weave(density: Float): Brush = tile(4f * density) { canvas, paint, side, step ->
        fun threads(shift: Float) = Path().apply {
            for (k in -TILE_CELLS - 1..2 * TILE_CELLS + 1) {
                val d = k * step + shift
                moveTo(d - step, -step); lineTo(d + side + step, side + step)
                moveTo(d + step, -step); lineTo(d - side - step, side + step)
            }
        }
        paint.color = Color.Black.copy(alpha = 0.16f)
        paint.strokeWidth = 1.4f * density
        canvas.drawPath(threads(step / 2f), paint)
        paint.color = Color.White.copy(alpha = 0.08f)
        paint.strokeWidth = 0.9f * density
        canvas.drawPath(threads(0f), paint)
    }

    /** The screen's pixel grid. */
    fun pixels(density: Float): Brush = tile(2f * density) { canvas, paint, side, step ->
        val grid = Path().apply {
            for (k in 0..TILE_CELLS) {
                moveTo(k * step, -1f); lineTo(k * step, side + 1f)
                moveTo(-1f, k * step); lineTo(side + 1f, k * step)
            }
        }
        paint.color = Color.Black.copy(alpha = 0.07f)
        paint.strokeWidth = 0.6f
        canvas.drawPath(grid, paint)
    }

    private fun tile(step: Float, draw: (Canvas, Paint, side: Float, step: Float) -> Unit): Brush {
        val side = tileSide(step)
        val image = ImageBitmap(side, side)
        draw(Canvas(image), Paint().apply { style = PaintingStyle.Stroke }, side.toFloat(), side / TILE_CELLS.toFloat())
        return ShaderBrush(ImageShader(image, TileMode.Repeated, TileMode.Repeated))
    }
}

/** One ring of air [radius] from [at], fading out as its [age] goes from 0 to 1. */
internal fun DrawScope.drawRipple(at: Offset, radius: Float, age: Float, strength: Float) {
    val fade = 1f - age
    drawCircle(Color.White.copy(alpha = 0.26f * strength * fade), radius, at, style = Stroke(2.5.dp.toPx() * (1f - age * 0.5f)))
    drawCircle(
        Color.Black.copy(alpha = 0.18f * strength * fade),
        radius + 2.dp.toPx(), at, style = Stroke(2.dp.toPx() * (1f - age * 0.5f)),
    )
}

/** A sweep gradient around [center] that is lit toward [toward] (and dark opposite), [light] and [dark] strong. */
private fun bevel(center: Offset, light: Float, dark: Float, toward: Float = LIGHT): Brush {
    val stops = Array(37) { i ->
        val angle = i * 10f
        val v = cos((angle - toward) / 180f * PI.toFloat())
        i / 36f to if (v >= 0f) Color.White.copy(alpha = light * v) else Color.Black.copy(alpha = dark * -v)
    }
    return Brush.sweepGradient(*stops, center = center)
}

/** Soft highlights (or shadows, with a dark [tint]) at [peaks] (sweep angles) round [center], as light catches a cone or brushed metal. */
internal fun lobes(center: Offset, peaks: FloatArray, alpha: Float, width: Float = 38f, tint: Color = Color.White): Brush {
    val stops = Array(73) { i ->
        val angle = i * 5f
        var v = 0f
        for (p in peaks) {
            var d = abs(angle - p) % 360f
            if (d > 180f) d = 360f - d
            v = max(v, 1f - d / width)
        }
        i / 72f to tint.copy(alpha = alpha * easeInOut(v))
    }
    return Brush.sweepGradient(*stops, center = center)
}

/** The shadow the speaker throws on the background. */
internal fun speakerShadow(g: SpeakerGeometry): Brush = Brush.radialGradient(
    0.70f to Color.Black.copy(alpha = 0.6f), 0.88f to Color.Black.copy(alpha = 0.25f), 1f to Color.Transparent,
    center = g.center + Offset(g.radius * 0.06f, g.radius * 0.24f), radius = g.radius * 1.22f,
)

/** The frame, gasket and screws round [c]: everything of the speaker that does not move. */
internal fun DrawScope.drawSpeakerFrame(g: SpeakerGeometry, c: Offset, colors: SpeakerColors, grain: Brush) {
    val r = g.radius
    // A cast metal frame, brushed in rings, catching the light on two sides.
    drawCircle(Brush.linearGradient(listOf(colors.frameLight, colors.frameDark), c - Offset(r, r), c + Offset(r, r)), r, c)
    drawCircle(lobes(c, floatArrayOf(LIGHT, AWAY), 0.08f, 50f), r, c)
    drawCircle(grain, r, c, alpha = 0.07f)
    // The raised outer lip and the step down into the gasket.
    drawCircle(bevel(c, 0.26f, 0.5f), r * 0.985f, c, style = Stroke(r * 0.028f))
    drawCircle(bevel(c, 0.16f, 0.4f, toward = AWAY), r * 0.905f, c, style = Stroke(r * 0.02f))
    drawCircle(
        Brush.radialGradient(
            0.94f to Color.Transparent, 0.975f to Color.Black.copy(alpha = 0.65f), 1f to Color.Transparent,
            center = c, radius = r * 0.905f,
        ),
        r * 0.905f, c,
    )
    for (screw in SPEAKER_SCREWS) {
        val angle = screw + g.screwTurn
        drawScrew(c + (g.pointAt(angle, r * SPEAKER_SCREW_FRACTION) - g.center), r * 0.024f, angle, colors)
    }
}

/** What [drawSpeakerSurround] reuses from draw to draw: the light and the shade along the roll. */
internal class SurroundLight(center: Offset) {
    val crest = lobes(center, floatArrayOf(LIGHT), 0.22f, 95f)
    val shade = lobes(center, floatArrayOf(AWAY), 0.17f, 95f, Color.Black)
}

/**
 * The rubber surround: a roll glued to the frame outside and to the cone inside. With the cone at [push] its inner
 * edge goes along, so the roll narrows and its crest leans toward the cone on a push, and widens and leans back on a
 * pull. [glow] is how much light the rings have.
 */
internal fun DrawScope.drawSpeakerSurround(
    g: SpeakerGeometry,
    colors: SpeakerColors,
    light: SurroundLight,
    grain: Brush,
    push: Float,
    glow: Float = 1f,
) {
    val c = g.center
    val outer = SPEAKER_SURROUND_OUTER * g.radius
    val rim = g.coneRadius * (1f + CONE_TRAVEL * push)
    // Tucked a little under the cone, so no gap shows along its edge.
    val inner = rim - g.radius * 0.01f
    val width = outer - inner
    val mid = (inner + outer) / 2f
    val f0 = inner / outer
    val crestAt = surroundCrest(push)
    val rubber = lerp(colors.surround, Color.White, (0.10f + 0.07f * push * glow).coerceIn(0.03f, 0.2f))
    drawCircle(
        Brush.radialGradient(
            0f to colors.surround, f0 to lerp(colors.surround, Color.Black, 0.4f), f0 + (1f - f0) * crestAt to rubber,
            1f to lerp(colors.surround, Color.Black, 0.5f),
            center = c, radius = outer,
        ),
        mid, c, style = Stroke(width),
    )
    drawCircle(grain, mid, c, alpha = 0.05f, style = Stroke(width))
    // Each is a few soft strokes, widest and faintest first, that fade out along the roll rather than stop.
    val crest = inner + width * crestAt
    val room = 2f * min(crest - inner, outer - crest)
    val lit = (0.5f + 0.5f * push * glow).coerceIn(0.2f, 1f)
    for (share in floatArrayOf(0.5f, 0.3f, 0.14f)) {
        drawCircle(light.crest, crest, c, alpha = lit, style = Stroke(room * share))
        drawCircle(light.shade, crest, c, style = Stroke(room * share * 1.4f))
    }
    // The cone's shadow on the rubber, longer the further it stands out; drawn in, the whole roll falls into shade.
    if (push > 0f) {
        val fall = Offset(0.02f, 0.03f) * (g.radius * push)
        drawCircle(
            Brush.radialGradient(
                0.9f to Color.Black.copy(alpha = (0.55f * push).coerceAtMost(0.6f)), 1f to Color.Transparent,
                center = c + fall, radius = rim * 1.09f,
            ),
            mid, c, style = Stroke(width),
        )
    } else if (push < 0f) {
        drawCircle(Color.Black.copy(alpha = (-0.4f * push).coerceAtMost(0.4f)), mid, c, style = Stroke(width))
    }
}

/** Where the surround's crest sits across its width with the cone at [push]: 0 at the cone, 1 at the frame. */
internal fun surroundCrest(push: Float): Float = (0.5f - 0.17f * push).coerceIn(0.25f, 0.65f)

/** A cross-head screw at [at], [sr] across, set into the frame. */
private fun DrawScope.drawScrew(at: Offset, sr: Float, angle: Float, colors: SpeakerColors) {
    drawCircle(Color.Black.copy(alpha = 0.45f), sr * 1.18f, at + Offset(sr * 0.25f, sr * 0.35f))
    drawCircle(
        Brush.radialGradient(
            listOf(Color.White.copy(alpha = 0.95f), colors.screw, Color(0xFF34353D)),
            at - Offset(sr * 0.45f, sr * 0.45f), sr * 1.6f,
        ),
        sr, at,
    )
    // The cross slot, turned a little differently on every screw, with its lower edges catching the light.
    val turn = (angle * 1.7f + 20f) / 180f * PI.toFloat()
    for (k in 0 until 2) {
        val a = turn + k * PI.toFloat() / 2f
        val d = Offset(cos(a), sin(a)) * (sr * 0.62f)
        drawLine(Color(0xFF1B1C22), at - d, at + d, sr * 0.24f, StrokeCap.Round)
        drawLine(Color.White.copy(alpha = 0.25f), at - d + Offset(0f, sr * 0.14f), at + d + Offset(0f, sr * 0.14f), sr * 0.06f)
    }
}

/** What [drawSpeakerCone] reuses from draw to draw: its texture paths and brushes. */
internal class ConeTexture(size: Size, finish: SpeakerConeFinish, density: Float) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val radius = size.minDimension / 2f
    val clip = Path().apply { addOval(Rect(center, radius)) }
    val weave: Brush? = if (finish == SpeakerConeFinish.WOVEN) SpeakerTiles.weave(density) else null
    val fibresLight: Path?
    val fibresDark: Path?
    val sheen = lobes(
        center,
        if (finish == SpeakerConeFinish.ALUMINUM) floatArrayOf(LIGHT, AWAY, LIGHT - 90f, AWAY - 90f) else floatArrayOf(LIGHT - 5f, AWAY - 5f),
        if (finish == SpeakerConeFinish.ALUMINUM) 0.3f else 0.16f,
    )

    init {
        if (finish == SpeakerConeFinish.PAPER) {
            val random = Random(11)
            val cap = radius * SPEAKER_CAP_FRACTION / SPEAKER_CONE_FRACTION * BEZEL
            val light = Path()
            val dark = Path()
            repeat(220) { i ->
                val a = random.nextFloat() * 2f * PI.toFloat()
                val from = cap + random.nextFloat() * (radius - cap) * 0.92f
                val length = (6f + random.nextFloat() * 12f) * density
                val dir = Offset(cos(a), sin(a))
                val start = center + dir * from
                val end = center + dir * min(from + length, radius * 0.98f)
                val path = if (i % 2 == 0) light else dark
                path.moveTo(start.x, start.y)
                path.lineTo(end.x, end.y)
            }
            fibresLight = light
            fibresDark = dark
        } else {
            fibresLight = null
            fibresDark = null
        }
    }
}

/** The cone, with its ridges, its finish and the shadows the surround and the screen throw on it. */
internal fun DrawScope.drawSpeakerCone(
    t: ConeTexture,
    colors: SpeakerColors,
    finish: SpeakerConeFinish,
    grain: Brush,
    density: Float,
) {
    val c = t.center
    val rc = t.radius
    val capR = rc * SPEAKER_CAP_FRACTION / SPEAKER_CONE_FRACTION
    val capShare = SPEAKER_CAP_FRACTION / SPEAKER_CONE_FRACTION
    drawCircle(
        Brush.radialGradient(0f to colors.coneDeep, capShare to colors.coneDeep, 1f to colors.cone, center = c, radius = rc),
        rc, c,
    )
    // The cone dips toward its centre, so it darkens there.
    drawCircle(
        Brush.radialGradient(
            capShare to Color.Black.copy(alpha = 0.38f), (capShare + 0.3f).coerceAtMost(1f) to Color.Transparent,
            center = c, radius = rc,
        ),
        rc, c,
    )
    clipPath(t.clip) {
        when (finish) {
            SpeakerConeFinish.PAPER -> {
                drawCircle(grain, rc, c, alpha = 0.10f)
                t.fibresLight?.let { drawPath(it, Color.White.copy(alpha = 0.06f), style = Stroke(0.6f * density)) }
                t.fibresDark?.let { drawPath(it, Color.Black.copy(alpha = 0.10f), style = Stroke(0.6f * density)) }
            }
            SpeakerConeFinish.WOVEN -> {
                t.weave?.let { drawCircle(it, rc, c) }
                drawCircle(grain, rc, c, alpha = 0.05f)
            }
            SpeakerConeFinish.ALUMINUM -> {
                var ring = capR
                var light = true
                while (ring < rc) {
                    drawCircle((if (light) Color.White else Color.Black).copy(alpha = 0.05f), ring, c, style = Stroke(1f))
                    ring += 2f * density
                    light = !light
                }
            }
        }
    }
    // Raised ridges: lit on their upper left, shaded on their lower right.
    val step = (rc - capR) / (SPEAKER_RIDGES + 1)
    val o = Offset(0.8f, 0.8f) * density
    for (i in 1..SPEAKER_RIDGES) {
        val ring = capR + step * i
        drawCircle(Color.Black.copy(alpha = 0.22f), ring, c + o, style = Stroke(step * 0.2f))
        drawCircle(Color.White.copy(alpha = 0.10f), ring, c - o, style = Stroke(step * 0.2f))
    }
    drawCircle(t.sheen, rc, c)
    // The surround throws a shadow on the cone's lower right edge.
    drawCircle(
        Brush.radialGradient(
            0.86f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.5f),
            center = c + Offset(rc * 0.04f, rc * 0.06f), radius = rc,
        ),
        rc, c,
    )
    drawCircle(Brush.radialGradient(0.92f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.35f), center = c, radius = rc), rc, c)
}

/** What [drawScreenBezel] reuses from draw to draw, for a screen [cap] across at [center]. */
internal class BezelLight(val center: Offset, val cap: Float) {
    val bezel = cap * BEZEL
    val body = Brush.linearGradient(
        listOf(Color(0xFF3A3B44), Color(0xFF0C0C10)), center - Offset(bezel, bezel), center + Offset(bezel, bezel),
    )
    val lip = bevel(center, 0.55f, 0.55f)
    val seat = bevel(center, 0.22f, 0.6f, toward = AWAY)

    /** Drawn round the origin and moved into place, as it slides with the screen. */
    val shadow = Brush.radialGradient(
        0.78f to Color.Black.copy(alpha = 0.5f), 1f to Color.Transparent, center = Offset.Zero, radius = bezel * 1.18f,
    )
    private var glowColor = Color.Unspecified
    private var glowBrush: Brush? = null

    fun glow(color: Color): Brush = glowBrush?.takeIf { glowColor == color } ?: Brush.radialGradient(
        (1f / 1.6f) to color.copy(alpha = 0.2f), 1f to Color.Transparent, center = center, radius = bezel * 1.6f,
    ).also {
        glowColor = color
        glowBrush = it
    }
}

/** The screen's bezel and the shadow and glow it throws on the cone. */
internal fun DrawScope.drawScreenBezel(light: BezelLight, push: Float, lit: Float, glowColor: Color) {
    val c = light.center
    val cap = light.cap
    val bezel = light.bezel
    // The screen's own light on the cone round it.
    if (lit > 0f) drawCircle(light.glow(glowColor), bezel * 1.6f, c, alpha = lit.coerceAtMost(1f))
    // Its shadow, longer as the screen pushes out toward the light.
    val lift = cap * (0.07f + 0.08f * push.coerceIn(-0.8f, 1.5f))
    translate(c.x + lift, c.y + lift * 1.2f) { drawCircle(light.shadow, bezel * 1.18f, Offset.Zero) }
    drawCircle(light.body, bezel, c)
    // A thin chrome lip, and the glass set down into the bezel.
    drawCircle(light.lip, bezel, c, style = Stroke(bezel * 0.03f))
    drawCircle(light.seat, cap * 1.005f, c, style = Stroke(cap * 0.03f))
}

/** The glass over the screen: a fine pixel grid, a dark edge, a curved reflection and a glint. */
internal class ScreenGlass(size: Size, density: Float) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val radius = size.minDimension / 2f
    val grid = SpeakerTiles.pixels(density)
    val vignette = Brush.radialGradient(0.62f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.42f), center = center, radius = radius)
    val reflection = Brush.linearGradient(
        0f to Color.White.copy(alpha = 0.2f), 0.42f to Color.White.copy(alpha = 0.05f), 0.43f to Color.Transparent,
        start = center - Offset(radius, radius), end = center + Offset(radius, radius),
    )
    /** Light bouncing up the glass's lower right edge. */
    val rimLight = Brush.radialGradient(
        0.86f to Color.Transparent, 1f to Color.White.copy(alpha = 0.14f),
        center = center + Offset(radius * 0.06f, radius * 0.06f), radius = radius,
    )

    /** Drawn round the origin and moved into place, as it slides with the screen. */
    val glint = Brush.radialGradient(listOf(Color.White, Color.Transparent), Offset.Zero, radius * 0.12f)
}
