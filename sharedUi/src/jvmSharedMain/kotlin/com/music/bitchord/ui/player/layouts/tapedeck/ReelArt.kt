package com.music.bitchord.ui.player.layouts.tapedeck

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.music.bitchord.data.settings.ReelColorMode
import com.music.bitchord.data.settings.ReelCover
import com.music.bitchord.data.settings.ReelFinish
import com.music.bitchord.data.settings.TapeColor
import com.music.bitchord.data.settings.TapeDeckAppearance
import java.lang.ref.WeakReference
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// How many layers of tape a full pack shows, and so how thick the tape is, as a share of a reel's radius.
// The loose tape is drawn exactly this thick, so it and the wound layers are one and the same strip.
private const val WOUND_LAYERS = 28

internal const val TAPE_THICKNESS = (REEL_FULL_FRACTION - REEL_CORE_FRACTION) / WOUND_LAYERS

/** Fine machined rings across a reel whose face is filled by a cover. */
private const val TURNED_RINGS = 44

private val tapeDark = Color(0xFF17100B)
internal val metalLight = Color(0xFFE9EBEF)
internal val metalMid = Color(0xFFA9AEB6)
internal val metalDark = Color(0xFF5E636B)

/** The colours one look of reel is drawn in. */
internal class ReelColors(
    val light: Color,
    val mid: Color,
    val dark: Color,
    val tapeMid: Color,
    val tapeEdge: Color,
    /** The tape where light catches it: the loose strand and the edges of its wound layers. */
    val tapeLight: Color,
    /** How strongly the brushed grain shows: chrome high, smoked plastic low. */
    val grain: Float,
    /** How much of a cover filling the reel hides the finish under it: the rest shows through, as on printed metal. */
    val coverInk: Float,
)

/** [tint] as bright as [finish]: a metal or plastic dyed that colour keeps its own highlights and shadows. */
internal fun dyed(finish: Color, tint: Color): Color {
    fun Color.brightness() = 0.299f * red + 0.587f * green + 0.114f * blue
    val k = finish.brightness() / tint.brightness().coerceAtLeast(0.05f)
    return Color(
        (tint.red * k).coerceIn(0f, 1f), (tint.green * k).coerceIn(0f, 1f), (tint.blue * k).coerceIn(0f, 1f), finish.alpha,
    )
}

/** The colours for [appearance], tinted by the album's [palette] when it asks for that. */
internal fun reelColors(appearance: TapeDeckAppearance, palette: Color): ReelColors {
    val (light, mid, dark) = when (appearance.finish) {
        ReelFinish.ALUMINUM -> Triple(metalLight, metalMid, metalDark)
        ReelFinish.BLACK -> Triple(Color(0xFF6A6E75), Color(0xFF2C2E33), Color(0xFF0F1012))
        ReelFinish.GOLD -> Triple(Color(0xFFF6E7B8), Color(0xFFC9A45C), Color(0xFF6B5126))
        ReelFinish.CHROME -> Triple(Color(0xFFFFFFFF), Color(0xFFC4C9D1), Color(0xFF34383F))
        ReelFinish.SMOKED -> Triple(Color(0x99C9CED6), Color(0x80687079), Color(0xB3181A1E))
    }
    val tint = when (appearance.colorMode) {
        ReelColorMode.NATURAL -> null
        ReelColorMode.ALBUM -> palette.takeUnless { it == Color.Unspecified }
        ReelColorMode.CUSTOM -> Color(appearance.customColor)
    }
    fun tinted(c: Color, amount: Float) = when {
        tint == null -> c
        appearance.colorMode == ReelColorMode.ALBUM -> lerp(c, dyed(c, tint), amount + 0.2f)
        else -> lerp(c, tint.copy(alpha = c.alpha), amount)
    }
    val (tapeMid, tapeEdge) = when (appearance.tape) {
        TapeColor.BROWN -> Color(0xFF3A2619) to tapeDark
        TapeColor.BLACK -> Color(0xFF26262A) to Color(0xFF09090B)
    }
    return ReelColors(
        light = tinted(light, 0.30f),
        mid = tinted(mid, 0.50f),
        dark = tinted(dark, 0.45f),
        tapeMid = tapeMid,
        tapeEdge = tapeEdge,
        tapeLight = if (appearance.tape == TapeColor.BLACK) Color(0xFF6C6D76) else Color(0xFF8F6646),
        grain = when (appearance.finish) {
            ReelFinish.CHROME -> 1.25f
            ReelFinish.SMOKED -> 0.6f
            else -> 1f
        },
        coverInk = when (appearance.finish) {
            ReelFinish.ALUMINUM -> 0.80f
            ReelFinish.BLACK -> 0.56f
            ReelFinish.GOLD -> 0.74f
            ReelFinish.CHROME -> 0.76f
            ReelFinish.SMOKED -> 0.58f
        },
    )
}

/** A reel's flange: a disc with three cut-out windows between [inner] and [outer]. */
internal fun flangePath(center: Offset, radius: Float, inner: Float, outer: Float): Path {
    val disc = Path().apply { addOval(Rect(center, radius)) }
    return Path.combine(PathOperation.Difference, disc, flangeWindows(center, inner, outer, 84f))
}

internal fun flangeWindows(center: Offset, inner: Float, outer: Float, sweep: Float): Path {
    val windows = Path()
    for (i in 0 until 3) {
        val start = i * 120f - 90f - sweep / 2f
        windows.arcTo(Rect(center, outer), start, sweep, forceMoveTo = true)
        windows.arcTo(Rect(center, inner), start + sweep, -sweep, forceMoveTo = false)
        windows.close()
    }
    return windows
}

// The wound tape's picture: its size in pixels.
private const val WOUND_PX = 1024

/**
 * A full pack of wound tape, painted once and then only turned and cropped, so its many layers cost
 * nothing per frame. The layers sit at fixed distances from the core: as a reel empties its outer ones
 * come off, rather than the pack shrinking. Uneven light along each layer, a few pale joins and faint
 * streaks across them make its turning visible.
 */
private fun woundTape(colors: ReelColors): ImageBitmap {
    val image = ImageBitmap(WOUND_PX, WOUND_PX)
    val half = WOUND_PX / 2f
    val c = Offset(half, half)
    val core = half * REEL_CORE_FRACTION
    val layer = half * TAPE_THICKNESS
    val random = Random(11)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(WOUND_PX.toFloat(), WOUND_PX.toFloat())) {
        drawCircle(colors.tapeMid, half, c)
        fun arc(radius: Float, start: Float, sweep: Float, color: Color, width: Float) = drawArc(
            color, start, sweep, false, c - Offset(radius, radius), Size(radius * 2f, radius * 2f), style = Stroke(width),
        )
        // A few layers past full, so the pack's edge is never cut short.
        for (i in 0 until WOUND_LAYERS + 4) {
            val at = core + (i + 0.5f) * layer
            val tone = random.nextFloat()
            drawCircle(lerp(colors.tapeEdge, colors.tapeLight, 0.28f + 0.45f * tone), at, c, style = Stroke(layer))
            repeat(3) {
                val light = random.nextFloat() < 0.55f
                arc(
                    at, random.nextFloat() * 360f, 35f + random.nextFloat() * 75f,
                    if (light) colors.tapeLight.copy(alpha = 0.30f) else colors.tapeEdge.copy(alpha = 0.38f), layer,
                )
            }
            if (i % 9 == 4) arc(at, random.nextFloat() * 360f, 16f, lerp(colors.tapeLight, Color.White, 0.35f).copy(alpha = 0.7f), layer * 0.7f)
        }
        for (i in 0 until 5) {
            drawArc(
                colors.tapeLight.copy(alpha = 0.10f), i * 72f + random.nextFloat() * 40f, 9f + random.nextFloat() * 8f, true,
                Offset.Zero, size,
            )
        }
        // The gap between one turn of the tape and the next is a single spiral, as on a real reel.
        val spiral = Path()
        val steps = (WOUND_LAYERS + 4) * 72
        for (i in 0..steps) {
            val a = -i * 5f / DEGREES
            val radius = core + i / 72f * layer
            val x = half + cos(a) * radius
            val y = half + sin(a) * radius
            if (i == 0) spiral.moveTo(x, y) else spiral.lineTo(x, y)
        }
        drawPath(spiral, Color.Black.copy(alpha = 0.55f), style = Stroke(layer * 0.28f))
    }
    return image
}

/** Everything one reel needs to draw, built once per size and colour; [wound] is the picture from [woundTape]. */
internal class ReelArt(center: Offset, val radius: Float, val colors: ReelColors, density: Float, wound: ImageBitmap?) {
    val c = center
    private val safeR = radius.coerceAtLeast(1f)
    private val safeHub = (safeR * REEL_HUB_FRACTION).coerceAtLeast(1f)
    val flange = if (radius <= 0f) Path() else flangePath(center, radius, radius * WINDOW_INNER_FRACTION, radius * WINDOW_OUTER_FRACTION)
    val windows = if (radius <= 0f) Path() else Path.combine(PathOperation.Difference, Path().apply { addOval(Rect(center, radius)) }, flange)
    val brushed = colors.let { k ->
        val hi = lerp(k.mid, k.light, k.grain.coerceAtMost(1f))
        val lo = lerp(k.mid, k.dark, (k.grain * 0.9f).coerceAtMost(1f))
        Brush.sweepGradient(
            0f to k.mid, 0.08f to hi, 0.18f to lo,
            0.32f to k.mid, 0.46f to hi, 0.58f to lo,
            0.70f to k.mid, 0.83f to hi, 0.93f to lo,
            1f to k.mid,
            center = center,
        )
    }
    val dome = Brush.radialGradient(
        0f to Color.White.copy(alpha = 0.18f), 0.6f to Color.Transparent,
        center = center + Offset(-safeR * 0.35f, -safeR * 0.45f), radius = (safeR * 1.3f).coerceAtLeast(1f),
    )
    val tapeSheen = Brush.sweepGradient(
        0f to Color.Transparent, 0.10f to Color(0x40FFE2C4), 0.17f to Color.Transparent,
        0.55f to Color.Transparent, 0.62f to Color(0x2EFFE2C4), 0.69f to Color.Transparent,
        1f to Color.Transparent,
        center = center,
    )
    val tape = if (wound == null) SolidColor(colors.tapeMid) else ShaderBrush(ImageShader(wound))
    val shadow = Brush.radialGradient(
        0.80f to Color.Black.copy(alpha = 0.55f), 1f to Color.Transparent,
        center = center + Offset(0f, safeR * 0.04f), radius = (safeR * 1.10f).coerceAtLeast(1f),
    )
    val hubRing = Brush.sweepGradient(
        0f to colors.mid.copy(alpha = 1f), 0.15f to colors.light.copy(alpha = 1f), 0.35f to colors.dark.copy(alpha = 1f),
        0.6f to colors.light.copy(alpha = 1f), 0.85f to colors.dark.copy(alpha = 1f), 1f to colors.mid.copy(alpha = 1f),
        center = center,
    )
    val hubGloss = Brush.linearGradient(
        0f to Color.White.copy(alpha = 0.22f), 0.45f to Color.Transparent,
        start = center + Offset(-safeHub, -safeHub), end = center + Offset(safeHub, safeHub),
    )
    val spindleBrush = Brush.radialGradient(
        0f to metalLight, 0.7f to metalMid, 1f to metalDark,
        center = center + Offset(-safeHub * 0.04f, -safeHub * 0.04f), radius = (safeHub * 0.2f).coerceAtLeast(1f),
    )
    // The finish's own highlights and shadows, where [brushed] has them, to fall across a cover as well.
    val coverLight = colors.let { k ->
        val hi = k.light.copy(alpha = 0.34f * k.grain)
        val lo = k.dark.copy(alpha = 0.46f * k.grain)
        val none = k.mid.copy(alpha = 0f)
        Brush.sweepGradient(
            0f to none, 0.08f to hi, 0.18f to lo,
            0.32f to none, 0.46f to hi, 0.58f to lo,
            0.70f to none, 0.83f to hi, 0.93f to lo,
            1f to none,
            center = center,
        )
    }
    // The fine rings a lathe leaves, running on from the cover into the rim.
    val turned = Brush.radialGradient(
        *Array(TURNED_RINGS * 2) { i ->
            val strength = (0.05f + 0.05f * ((i * 7) % 5) / 4f) * colors.grain
            i / (TURNED_RINGS * 2f - 1f) to (if (i % 2 == 0) Color.White else Color.Black).copy(alpha = strength)
        },
        center = center, radius = safeR,
    )
    val coverGloss = Brush.linearGradient(
        0f to Color.White.copy(alpha = 0.20f), 0.42f to Color.Transparent, 0.72f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.22f),
        start = center - Offset(safeR, safeR) * 0.7f, end = center + Offset(safeR, safeR) * 0.7f,
    )
    val ring = 0.6f * density
    val rim = 1.2f * density
}

/**
 * Draws a reel up to its wound tape of radius [pack]: what lies behind the loose tape joining it. Tape
 * winds [onto] the take-up reel in the opposite sense to the way it comes off the supply reel, so there
 * the picture is mirrored and its layers are seen growing outward instead of coming off.
 */
internal fun DrawScope.drawReelBase(art: ReelArt, pack: Float, angle: Float, onto: Boolean) {
    val c = art.c
    val r = art.radius
    if (r <= 0f || pack <= 0f) return
    drawCircle(art.shadow, r * 1.10f, c + Offset(0f, r * 0.04f))
    drawCircle(Color(0xFF0B0B0D), r, c)
    // The pack throws a soft shadow on the reel's back, so it reads as a thick roll.
    drawCircle(Color.Black.copy(alpha = 0.6f), pack + art.rim * 2f, c + Offset(0f, art.rim))
    val half = WOUND_PX / 2f
    withTransform({
        translate(c.x, c.y)
        rotate(angle, Offset.Zero)
        scale(r / half, if (onto) -r / half else r / half, Offset.Zero)
        translate(-half, -half)
    }) { drawCircle(art.tape, pack * half / r, Offset(half, half)) }
    // The light stays put while the tape turns under it.
    drawCircle(art.tapeSheen, pack, c)
    // The outermost turn, in the loose tape's own colour and thickness: the loose tape is its other end.
    val tape = r * TAPE_THICKNESS
    drawCircle(Color.Black.copy(alpha = 0.45f), pack - tape / 2f, c, style = Stroke(tape * 1.5f))
    drawCircle(art.colors.tapeLight, pack - tape / 2f, c, style = Stroke(tape))
}

/**
 * Draws the front of a reel, over its tape: the turning flange, its edge and a bare hub when [blankHub]. A
 * full [cover] lies on a solid flange without windows, so no tape shows through it.
 */
internal fun DrawScope.drawReelFront(art: ReelArt, angle: Float, blankHub: Boolean, cover: ReelCover = ReelCover.CENTER) {
    val c = art.c
    val r = art.radius
    if (r <= 0f) return
    val hub = r * REEL_HUB_FRACTION
    if (cover == ReelCover.FULL) {
        drawCircle(Color(0xFF0B0B0D), r, c)
        drawCircle(art.brushed, r, c)
        drawCircle(art.dome, r, c)
    } else rotate(angle, c) {
        clipPath(art.flange) {
            rotate(-angle, c) {
                drawCircle(art.brushed, r, c)
                drawCircle(art.dome, r, c)
            }
        }
        drawPath(art.windows, Color.White.copy(alpha = 0.22f), style = Stroke(art.rim))
    }
    drawCircle(Color.White.copy(alpha = 0.35f), r - art.rim / 2f, c, style = Stroke(art.rim))
    drawCircle(Color.Black.copy(alpha = 0.35f), r * 0.985f, c, style = Stroke(art.rim))
    if (blankHub) {
        // A reel without a cover: a plain brushed hub with a darker centre.
        drawCircle(art.brushed, hub, c)
        drawCircle(Color.Black.copy(alpha = 0.35f), hub * 0.62f, c)
    }
}

/** The last wound-tape picture made, shared by every reel on screen and freed once none uses it. */
internal object WoundTapeCache {
    private var key: Color? = null
    private var image = WeakReference<ImageBitmap>(null)

    @Synchronized
    fun ready(colors: ReelColors): ImageBitmap? = image.get()?.takeIf { key == colors.tapeMid }

    @Synchronized
    fun get(colors: ReelColors): ImageBitmap =
        ready(colors) ?: woundTape(colors).also { key = colors.tapeMid; image = WeakReference(it) }

    @Synchronized
    fun clear() {
        key = null
        image = WeakReference(null)
    }
}

/** The wound-tape picture for [colors], painted off the main thread; null for the moment before it is ready. */
@Composable
internal fun rememberWoundTape(colors: ReelColors): ImageBitmap? {
    val image = remember(colors.tapeMid) { mutableStateOf(WoundTapeCache.ready(colors)) }
    LaunchedEffect(image) {
        if (image.value == null) image.value = withContext(Dispatchers.Default) { WoundTapeCache.get(colors) }
    }
    return image.value
}

/** A small still reel in [appearance], for the appearance page's finish tiles. */
@Composable
internal fun ReelFinishSwatch(appearance: TapeDeckAppearance, palette: Color, modifier: Modifier) {
    val density = LocalDensity.current
    val colors = remember(appearance, palette) { reelColors(appearance, palette) }
    val wound = rememberWoundTape(colors)
    Box(modifier.drawWithCache {
        val r = size.minDimension / 2f
        val art = ReelArt(Offset(size.width / 2f, size.height / 2f), r, colors, density.density, wound)
        onDrawBehind {
            if (r <= 0f) return@onDrawBehind
            drawReelBase(art, r * 0.62f, 0f, onto = false)
            drawReelFront(art, 0f, blankHub = true)
        }
    })
}

/** The metal ring and turning spindle over a hub (drawn above the album art on the supply reel). */
internal fun DrawScope.drawHubFittings(art: ReelArt, angle: Float, cover: ReelCover) {
    if (art.radius <= 0f) return
    if (cover != ReelCover.CENTER) {
        drawCoverFinish(art, angle, cover)
        drawSpindle(art, angle)
        return
    }
    val c = art.c
    val hub = art.radius * REEL_HUB_FRACTION
    drawCircle(art.hubGloss, hub, c)
    drawCircle(art.hubRing, hub * 1.03f, c, style = Stroke(hub * 0.09f))
    drawSpindle(art, angle)
}

/**
 * The finish over a cover that fills a reel, so the two read as one piece: its light, which stays put as the
 * cover turns, its grain, and the machined edges of the windows. All of it runs on over the rim.
 */
private fun DrawScope.drawCoverFinish(art: ReelArt, angle: Float, cover: ReelCover) {
    val c = art.c
    val r = art.radius
    fun finish() {
        drawCircle(art.coverLight, r, c)
        drawCircle(art.turned, r, c)
        drawCircle(art.coverGloss, r, c)
    }
    if (cover == ReelCover.FULL) finish() else rotate(angle, c) {
        clipPath(art.flange) { rotate(-angle, c) { finish() } }
        drawPath(art.windows, art.colors.dark.copy(alpha = 0.5f), style = Stroke(art.rim * 1.6f))
        drawPath(art.windows, art.colors.light.copy(alpha = 0.45f), style = Stroke(art.rim * 0.7f))
    }
}

/** The turning spindle at the middle of a reel. */
private fun DrawScope.drawSpindle(art: ReelArt, angle: Float) {
    val c = art.c
    val hub = art.radius * REEL_HUB_FRACTION
    if (hub <= 0f) return
    drawCircle(Color.Black.copy(alpha = 0.5f), hub * 0.2f, c)
    drawCircle(art.spindleBrush, hub * 0.17f, c)
    rotate(angle, c) {
        for (i in 0 until 3) {
            rotate(i * 120f, c) {
                drawLine(metalDark, c, c + Offset(0f, -hub * 0.17f), strokeWidth = hub * 0.05f, cap = StrokeCap.Round)
            }
        }
    }
    drawCircle(Color(0xFF111215), hub * 0.05f, c)
}
