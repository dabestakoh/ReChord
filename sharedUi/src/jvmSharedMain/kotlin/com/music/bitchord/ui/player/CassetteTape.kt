package com.music.bitchord.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.data.model.Song
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// Shares of a reel's radius: the album-art hub, the bare tape core, and a full pack of tape.
internal const val REEL_HUB_FRACTION = 0.34f
internal const val REEL_CORE_FRACTION = 0.38f
internal const val REEL_FULL_FRACTION = 0.93f

// A full reel turns at this rate; an emptier one turns faster, as the tape keeps a constant speed.
private const val REEL_BASE_DEG_PER_SEC = 34f

// One full turn of a reel by hand seeks through this share of the song.
internal const val REEL_SEEK_PER_TURN = 0.5f

// Length of the reload played when a new song's reels go on the deck.
private const val RELOAD_MS = 2000

// Where a new supply reel slides in from, as shares of the stage width (the take-up mirrors it).
private const val NEW_FROM_X = 0.85f
private const val NEW_FROM_Y = 0.08f

/**
 * Pure layout of the Cassette layout's two tape reels. Portrait sets them on a diagonal, both cropped
 * by the screen edges like the Vinyl layout's record: the supply reel (album art hub) top right, the
 * take-up reel lower left (clear of the player's side buttons), and a guide roller between them that
 * the tape runs around. Landscape and previews set them side by side, whole.
 */
internal class ReelsGeometry(
    val size: Size,
    landscape: Boolean = false,
    maxBottom: Float? = null,
    wholeReels: Boolean = false,
) {
    val radius: Float
    val supply: Offset
    val takeUp: Offset

    /** True when the reels sit side by side (landscape and previews) rather than on a diagonal. */
    val sideBySide: Boolean = landscape || wholeReels

    init {
        if (sideBySide) {
            // Side by side with a clear gap; the roller sits centred below, so the tape runs in a V.
            val r = minOf(size.height * 0.33f, size.width * 0.195f)
            radius = r
            val y = size.height / 2f - r * 0.24f
            supply = Offset(size.width / 2f - r * 1.24f, y)
            takeUp = Offset(size.width / 2f + r * 1.24f, y)
        } else {
            val w = size.width
            val bottom = (maxBottom?.takeIf { it > 0f } ?: (size.height * 0.62f)).coerceAtMost(size.height)
            var r = w * 0.40f
            var s: Offset
            var t: Offset
            while (true) {
                s = Offset(w * 0.80f, r)
                t = Offset(w * 0.18f, bottom - r)
                if ((t - s).getDistance() >= r * 2.04f || r <= w * 0.18f) break
                r *= 0.97f
            }
            radius = r
            supply = s
            takeUp = t
        }
    }

    val hubRadius: Float get() = radius * REEL_HUB_FRACTION

    /** Which way the supply reel sits from the take-up reel: 1 to the right (portrait), -1 to the left. */
    val supplySide: Float get() = if (supply.x > takeUp.x) 1f else -1f

    /** The roller the tape runs around between the reels: off the line joining them, toward the open corner. */
    val guide: Offset get() {
        if (sideBySide) return Offset((supply.x + takeUp.x) / 2f, supply.y + radius * 1.22f)
        val d = takeUp - supply
        val len = d.getDistance().coerceAtLeast(1f)
        val mid = (supply + takeUp) / 2f
        val side = if (abs(d.y) < 1f) Offset(0f, 1f) else Offset(-d.y / len, d.x / len) * supplySide
        val push = if (abs(d.y) < 1f) radius * 0.55f else radius * 0.35f
        return mid + side * push
    }
    val guideRadius: Float get() = radius * 0.055f

    /**
     * The point the tape leaving the [supplyReel] (or take-up) reel bends away from: in a V it leaves
     * each pack from underneath, on a diagonal from the far side of the other reel.
     */
    fun tapeAwayFrom(supplyReel: Boolean): Offset {
        val own = if (supplyReel) supply else takeUp
        if (sideBySide) return own - Offset(0f, radius * 4f)
        return if (supplyReel) takeUp else supply
    }

    fun supplyPack(progress: Float): Float = radius * reelPackFraction(progress)
    fun takeUpPack(progress: Float): Float = radius * reelPackFraction(1f - progress)

    /** The square the album art fills, at the supply reel's centre. */
    val art: Rect get() = Rect(supply, hubRadius)

    /** Where the seek time is shown: on the supply reel's flange, just below the hub. */
    val timeAnchor: Offset get() = supply + Offset(0f, hubRadius * 1.42f)

    /** The reel whose turning ring [point] lands on, if any. */
    fun reelAt(point: Offset, tolerance: Float): Offset? = listOf(supply, takeUp).firstOrNull {
        val d = (point - it).getDistance()
        d >= hubRadius * 0.9f && d <= radius + tolerance
    }
}

/** Clockwise angle, in degrees, of [point] around [center]. */
internal fun angleAround(center: Offset, point: Offset): Float =
    atan2(point.y - center.y, point.x - center.x) * 180f / PI.toFloat()

/**
 * Where tape wound on a pack of [radius] around [center] leaves it to run straight to [toward].
 * Of the two tangent points, the one farther from [awayFrom] is used, so the tape wraps the
 * outside of the reel.
 */
internal fun tangentPoint(center: Offset, radius: Float, toward: Offset, awayFrom: Offset): Offset {
    val d = toward - center
    val dist = d.getDistance()
    if (dist <= radius) return toward
    val a = atan2(d.y, d.x)
    val b = acos((radius / dist).coerceIn(-1f, 1f))
    val p1 = center + Offset(cos(a + b) * radius, sin(a + b) * radius)
    val p2 = center + Offset(cos(a - b) * radius, sin(a - b) * radius)
    return if ((p1 - awayFrom).getDistance() >= (p2 - awayFrom).getDistance()) p1 else p2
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

/** Where each beat of the reload stands at [t] (0 to 1 across [RELOAD_MS]). */
internal class ReloadBeats(t: Float) {
    /** Old reels lifting off and away: 0 seated, 1 gone. */
    val out: Float = easeInOut(((t - 0f) / 0.28f).coerceIn(0f, 1f))

    /** New reels arriving and settling on the spindles: 0 away, 1 seated (overshoots a little). */
    val into: Float = easeOutBack(((t - 0.24f) / 0.40f).coerceIn(0f, 1f))

    /** Tape threaded from the supply reel, round the roller, onto the take-up reel: 0 none, 1 all. */
    val thread: Float = easeInOut(((t - 0.62f) / 0.32f).coerceIn(0f, 1f))

    val oldVisible: Boolean get() = out < 1f
    val newAlpha: Float get() = (((into - 0f) * 3f)).coerceIn(0f, 1f)
}

// Side by side (landscape), the reels never cross the controls beside them: the old pair lifts straight
// up and the new pair rises from below. On the diagonal they leave and arrive past their own edges.

/** Where the outgoing supply reel lifts off to. */
private fun oldSupplyAway(g: ReelsGeometry) =
    if (g.sideBySide) Offset(0f, -g.size.height * 1.15f)
    else Offset(g.supplySide * g.size.width * 0.30f, -g.size.width * 0.95f)

/** Where the outgoing take-up reel lifts off to. */
private fun oldTakeUpAway(g: ReelsGeometry) =
    if (g.sideBySide) Offset(0f, -g.size.height * 1.15f)
    else Offset(-g.supplySide * g.size.width * 0.80f, -g.size.width * 0.20f)

/** Where a new supply reel slides in from. */
private fun newSupplyAway(g: ReelsGeometry) =
    if (g.sideBySide) Offset(0f, g.size.height * 1.15f)
    else Offset(g.supplySide * g.size.width * NEW_FROM_X, g.size.width * NEW_FROM_Y)

/** Where a new take-up reel slides in from. */
private fun newTakeUpAway(g: ReelsGeometry) =
    if (g.sideBySide) Offset(0f, g.size.height * 1.15f)
    else Offset(-g.supplySide * g.size.width * NEW_FROM_X, g.size.width * 0.12f)

private fun easeInOut(x: Float): Float = if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f

private fun easeOutBack(x: Float): Float {
    if (x <= 0f) return 0f
    val c1 = 1.4f
    val c3 = c1 + 1f
    val y = x - 1f
    return 1f + c3 * y * y * y + c1 * y * y
}

/**
 * Keeps the player's background in step with the Cassette reload: the old song's colour stays while the
 * old reels are on the deck and fades to the new one as the new reels slide in.
 */
internal object CassetteReloadBackdrop {
    private var lastTone: Color = Color.Unspecified
    private var fromTone: Color = Color.Unspecified
    private var active = false
    private var blend by mutableFloatStateOf(1f)

    fun begin() {
        if (active || lastTone == Color.Unspecified) return
        fromTone = lastTone
        active = true
        blend = 0f
    }

    fun update(into: Float) {
        if (active) blend = into.coerceIn(0f, 1f)
    }

    fun end() {
        active = false
        blend = 1f
    }

    /** Draws the background for [tone], held at the outgoing song's colour while a reload plays. */
    fun DrawScope.draw(tone: Color, brush: (Color) -> Brush) {
        val b = blend
        if (!active) {
            lastTone = tone
            drawRect(brush(tone))
            return
        }
        drawRect(brush(fromTone))
        if (b > 0f) drawRect(brush(tone), alpha = b)
    }
}

/** The album art of the reel set last seen playing, so the next reload can lift it off the deck. */
private object CassetteDeckMemory {
    var artwork: Any? = null
}

private class ReelState {
    var supplyAngle by mutableFloatStateOf(0f)
    var takeUpAngle by mutableFloatStateOf(0f)
}

private val tapeDark = Color(0xFF17100B)
private val tapeMid = Color(0xFF3A2619)
private val metalLight = Color(0xFFE9EBEF)
private val metalMid = Color(0xFFA9AEB6)
private val metalDark = Color(0xFF5E636B)

/** A reel's flange: a disc with three cut-out windows between [inner] and [outer]. */
private fun flangePath(center: Offset, radius: Float, inner: Float, outer: Float): Path {
    val disc = Path().apply { addOval(Rect(center, radius)) }
    val windows = Path()
    val sweep = 78f
    for (i in 0 until 3) {
        val start = i * 120f - 90f - sweep / 2f
        windows.arcTo(Rect(center, outer), start, sweep, forceMoveTo = true)
        windows.arcTo(Rect(center, inner), start + sweep, -sweep, forceMoveTo = false)
        windows.close()
    }
    return Path.combine(PathOperation.Difference, disc, windows)
}

/** Everything one reel needs to draw, built once per size and colour. */
private class ReelArt(center: Offset, val radius: Float, tint: Color, density: Float) {
    val c = center
    val flange = flangePath(center, radius, radius * 0.43f, radius * 0.87f)
    val windows = Path.combine(PathOperation.Difference, Path().apply { addOval(Rect(center, radius)) }, flange)
    val brushed = Brush.sweepGradient(
        0f to lerp(metalMid, tint, 0.14f), 0.08f to lerp(metalLight, tint, 0.10f), 0.18f to metalDark,
        0.32f to lerp(metalMid, tint, 0.14f), 0.46f to lerp(metalLight, tint, 0.10f), 0.58f to metalDark,
        0.70f to lerp(metalMid, tint, 0.14f), 0.83f to lerp(metalLight, tint, 0.10f), 0.93f to metalDark,
        1f to lerp(metalMid, tint, 0.14f),
        center = center,
    )
    val dome = Brush.radialGradient(
        0f to Color.White.copy(alpha = 0.18f), 0.6f to Color.Transparent,
        center = center + Offset(-radius * 0.35f, -radius * 0.45f), radius = radius * 1.3f,
    )
    val tapeSheen = Brush.sweepGradient(
        0f to Color.Transparent, 0.10f to Color(0x40FFE2C4), 0.17f to Color.Transparent,
        0.55f to Color.Transparent, 0.62f to Color(0x2EFFE2C4), 0.69f to Color.Transparent,
        1f to Color.Transparent,
        center = center,
    )
    val tapeBody = Brush.radialGradient(0f to tapeMid, 0.7f to Color(0xFF24170F), 1f to tapeDark, center = center, radius = radius)
    val shadow = Brush.radialGradient(
        0.80f to Color.Black.copy(alpha = 0.55f), 1f to Color.Transparent,
        center = center + Offset(0f, radius * 0.04f), radius = radius * 1.10f,
    )
    val hubRing = Brush.sweepGradient(
        0f to metalMid, 0.15f to metalLight, 0.35f to metalDark, 0.6f to metalLight, 0.85f to metalDark, 1f to metalMid,
        center = center,
    )
    val ring = 0.6f * density
    val rim = 1.2f * density
    val ringStep = 2.4f * density
}

/** Draws one reel: shadow, wound tape of radius [pack], the turning flange and the hub fittings. */
private fun DrawScope.drawReel(art: ReelArt, pack: Float, angle: Float, blankHub: Boolean) {
    val c = art.c
    val r = art.radius
    val hub = r * REEL_HUB_FRACTION
    drawCircle(art.shadow, r * 1.10f, c + Offset(0f, r * 0.04f))
    drawCircle(Color(0xFF0B0B0D), r, c)
    drawCircle(art.tapeBody, pack, c)
    var rr = hub * 1.08f
    var k = 0
    while (rr < pack) {
        drawCircle(Color.White.copy(alpha = if (k % 3 == 0) 0.045f else 0.02f), rr, c, style = Stroke(art.ring))
        rr += art.ringStep
        k++
    }
    drawCircle(art.tapeSheen, pack, c)
    drawCircle(Color(0x33FFE2C4), pack, c, style = Stroke(art.ring))
    drawPath(art.windows, Color.Black.copy(alpha = 0.18f))
    rotate(angle, c) {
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

/** The metal ring and turning spindle over a hub (drawn above the album art on the supply reel). */
private fun DrawScope.drawHubFittings(art: ReelArt, angle: Float) {
    val c = art.c
    val hub = art.radius * REEL_HUB_FRACTION
    drawCircle(
        Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.22f), 0.45f to Color.Transparent,
            start = c + Offset(-hub, -hub), end = c + Offset(hub, hub),
        ),
        hub, c,
    )
    drawCircle(art.hubRing, hub * 1.03f, c, style = Stroke(hub * 0.09f))
    drawCircle(Color.Black.copy(alpha = 0.5f), hub * 0.2f, c)
    drawCircle(
        Brush.radialGradient(0f to metalLight, 0.7f to metalMid, 1f to metalDark, center = c + Offset(-hub * 0.04f, -hub * 0.04f), radius = hub * 0.2f),
        hub * 0.17f, c,
    )
    rotate(angle, c) {
        for (i in 0 until 3) {
            rotate(i * 120f, c) {
                drawLine(metalDark, c, c + Offset(0f, -hub * 0.17f), strokeWidth = hub * 0.05f, cap = StrokeCap.Round)
            }
        }
    }
    drawCircle(Color(0xFF111215), hub * 0.05f, c)
}

/** The tape from the supply pack, round the guide roller, to the take-up pack; [threaded] of it shown. */
private fun DrawScope.drawTapePath(g: ReelsGeometry, supplyPack: Float, takeUpPack: Float, threaded: Float) {
    if (threaded <= 0f) return
    val a = tangentPoint(g.supply, supplyPack, g.guide, g.tapeAwayFrom(supplyReel = true))
    val b = tangentPoint(g.takeUp, takeUpPack, g.guide, g.tapeAwayFrom(supplyReel = false))
    val first = (g.guide - a).getDistance()
    val second = (b - g.guide).getDistance()
    var left = (first + second) * threaded.coerceIn(0f, 1f)
    val width = 3.dp.toPx()
    val gloss = Color(0x55FFE2C4)
    val firstEnd = if (left >= first) g.guide else a + (g.guide - a) * (left / first.coerceAtLeast(1f))
    drawLine(tapeDark, a, firstEnd, strokeWidth = width)
    drawLine(gloss, a, firstEnd, strokeWidth = width * 0.25f)
    left -= first
    if (left > 0f) {
        val secondEnd = if (left >= second) b else g.guide + (b - g.guide) * (left / second.coerceAtLeast(1f))
        drawLine(tapeDark, g.guide, secondEnd, strokeWidth = width)
        drawLine(gloss, g.guide, secondEnd, strokeWidth = width * 0.25f)
    }
    // Guide roller, polished steel.
    val gr = g.guideRadius
    drawCircle(Color.Black.copy(alpha = 0.4f), gr * 1.25f, g.guide + Offset(0f, gr * 0.3f))
    drawCircle(
        Brush.radialGradient(0f to metalLight, 0.6f to metalMid, 1f to metalDark, center = g.guide + Offset(-gr * 0.3f, -gr * 0.3f), radius = gr * 1.2f),
        gr, g.guide,
    )
    drawCircle(Color(0xFF1A1B1F), gr * 0.3f, g.guide)
}

/**
 * The Cassette layout's pair of tape reels, drawn in place of [VinylDisc] with the same contract:
 * [spin] turns them, [coastOnPause] lets them run down on pause, and [labelPlacement] reports the
 * album-art hub for the player's cover moves. When [current] turns true during a track change
 * ([dropElevation] raised), the old reels come off, the new ones go on, and the tape is threaded.
 */
@Composable
internal fun CassetteTape(
    song: Song,
    artwork: Any?,
    trackKey: String,
    palette: Color,
    spin: Boolean,
    shown: () -> Float,
    seeking: () -> Boolean,
    modifier: Modifier,
    labelPlacement: ((LayoutCoordinates, () -> Float) -> Unit)?,
    coastOnPause: Boolean,
    coverAlpha: () -> Float,
    mountTopInset: Int,
    maxDiscBottom: Float?,
    landscape: Boolean,
    dropElevation: () -> Float,
    wholeTape: Boolean,
    current: Boolean,
) {
    val foreground = com.music.bitchord.ui.rememberIsForeground()
    val reels = remember(trackKey) { ReelState() }
    val previousArtwork = remember(trackKey) { CassetteDeckMemory.artwork }
    val spinRate = remember(trackKey) { Animatable(if (spin) 1f else 0f) }
    // 1 while a reload is still to play, running down to 0 as it plays; 0 when the reels are seated.
    val reload = remember(trackKey) {
        val starting = current && dropElevation() > 0.3f
        if (starting) CassetteReloadBackdrop.begin()
        Animatable(if (starting) 1f else 0f)
    }
    val latestSeeking by rememberUpdatedState(seeking)
    val latestShown by rememberUpdatedState(shown)
    val latestElevation by rememberUpdatedState(dropElevation)
    val scrubbing by remember { derivedStateOf { latestSeeking() } }
    LaunchedEffect(current, trackKey) {
        if (current && (reload.value > 0f || latestElevation() > 0.3f)) {
            CassetteReloadBackdrop.begin()
            reload.snapTo(1f)
            // A song change can stall the first frames while the new track loads; start the clock
            // only once frames flow again, so the whole reload is seen instead of jumping to its end.
            var last = withFrameNanos { it }
            var smooth = 0
            while (smooth < 3) {
                val now = withFrameNanos { it }
                smooth = if (now - last < 50_000_000L) smooth + 1 else 0
                last = now
            }
            try {
                reload.animateTo(0f, tween(RELOAD_MS, easing = LinearEasing)) {
                    CassetteReloadBackdrop.update(ReloadBeats(1f - value).into)
                }
            } finally {
                CassetteReloadBackdrop.end()
            }
        } else if (!current) {
            reload.snapTo(0f)
        }
    }
    val seated = reload.value <= 0f
    if (current && seated) SideEffect { CassetteDeckMemory.artwork = artwork }
    LaunchedEffect(spin, coastOnPause, foreground, trackKey, seated) {
        when {
            spin && seated && foreground -> spinRate.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
            spin && seated -> spinRate.snapTo(1f)
            foreground && coastOnPause -> spinRate.animateTo(0f, tween(900, easing = FastOutSlowInEasing))
            else -> spinRate.snapTo(0f)
        }
    }
    LaunchedEffect(spin, coastOnPause, scrubbing, foreground, trackKey) {
        if (!foreground || (!spin && !coastOnPause && !scrubbing)) return@LaunchedEffect
        var previousFrame = withInfiniteAnimationFrameNanos { it }
        var previousShown = latestShown()
        while (spin || scrubbing || spinRate.value > 0f) {
            val frame = withInfiniteAnimationFrameNanos { it }
            val seconds = ((frame - previousFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
            previousFrame = frame
            val progress = latestShown()
            val base = REEL_BASE_DEG_PER_SEC * spinRate.value * seconds
            // While seeking by hand the reels follow the finger exactly.
            val scrub = (progress - previousShown) * 360f / REEL_SEEK_PER_TURN
            previousShown = progress
            val supplyTurn = if (scrubbing) scrub else base * reelSpinRatio(reelPackFraction(progress))
            val takeUpTurn = if (scrubbing) scrub else base * reelSpinRatio(reelPackFraction(1f - progress))
            reels.supplyAngle = (reels.supplyAngle + supplyTurn) % 360f
            reels.takeUpAngle = (reels.takeUpAngle + takeUpTurn) % 360f
        }
    }

    val tint = remember(palette) { if (palette == Color.Unspecified) Color.Gray else palette }
    val density = LocalDensity.current
    val artAngle = remember(reels) { { reels.supplyAngle } }

    BoxWithConstraints(modifier) {
        val geometry = with(density) {
            ReelsGeometry(Size(maxWidth.toPx(), maxHeight.toPx()), landscape, maxDiscBottom, wholeTape)
        }
        Box(Modifier.fillMaxSize().drawWithCache {
            val g = ReelsGeometry(size, landscape, maxDiscBottom, wholeTape)
            val supplyArt = ReelArt(g.supply, g.radius, tint, density.density)
            val takeUpArt = ReelArt(g.takeUp, g.radius, tint, density.density)
            // During a reload the old reels lift up and away; the new ones slide in from the sides.
            val oldSupplyAway = oldSupplyAway(g)
            val oldTakeUpAway = oldTakeUpAway(g)
            val supplyAway = newSupplyAway(g)
            val takeUpAway = newTakeUpAway(g)
            onDrawBehind {
                val beats = ReloadBeats(1f - reload.value)
                val progress = shown()
                if (beats.oldVisible && reload.value > 0f) {
                    // The old song's reels: supply run down to its core, take-up full.
                    val o = beats.out
                    withTransform({
                        translate(oldSupplyAway.x * o, oldSupplyAway.y * o)
                        scale(1f - 0.08f * o, 1f - 0.08f * o, g.supply)
                    }) { drawReel(supplyArt, g.supplyPack(1f), -40f * o, blankHub = previousArtwork == null) }
                    withTransform({
                        translate(oldTakeUpAway.x * o, oldTakeUpAway.y * o)
                        scale(1f - 0.08f * o, 1f - 0.08f * o, g.takeUp)
                    }) { drawReel(takeUpArt, g.takeUpPack(1f), -40f * o, blankHub = true) }
                }
                if (reload.value <= 0f || beats.into > 0f) {
                    val k = if (reload.value <= 0f) 1f else beats.into
                    val away = 1f - k
                    val s = 1f + 0.06f * away
                    drawTapePath(g, g.supplyPack(progress), g.takeUpPack(progress), if (reload.value <= 0f) 1f else beats.thread)
                    withTransform({
                        translate(takeUpAway.x * away, takeUpAway.y * away)
                        scale(s, s, g.takeUp)
                    }) { drawReel(takeUpArt, g.takeUpPack(progress), reels.takeUpAngle - 90f * away, blankHub = true) }
                    withTransform({
                        translate(supplyAway.x * away, supplyAway.y * away)
                        scale(s, s, g.supply)
                    }) { drawReel(supplyArt, g.supplyPack(progress), reels.supplyAngle - 90f * away, blankHub = false) }
                }
            }
        })
        val art = geometry.art
        if (previousArtwork != null && reload.value > 0f && ReloadBeats(1f - reload.value).oldVisible) {
            // The outgoing reel's album art, lifting off with its reel.
            with(density) {
                Box(
                    Modifier
                        .offset(x = art.left.toDp(), y = art.top.toDp())
                        .wrapContentSize(Alignment.TopStart, unbounded = true)
                        .requiredSize(art.width.toDp())
                        .graphicsLayer {
                            val o = ReloadBeats(1f - reload.value).out
                            val away = oldSupplyAway(geometry)
                            translationX = away.x * o
                            translationY = away.y * o
                            scaleX = 1f - 0.08f * o
                            scaleY = 1f - 0.08f * o
                            rotationZ = -40f * o
                        }
                        .clip(CircleShape),
                ) {
                    LayoutArtwork(previousArtwork, Modifier.fillMaxSize())
                }
            }
        }
        with(density) {
            Box(
                Modifier
                    .offset(x = art.left.toDp(), y = art.top.toDp())
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .requiredSize(art.width.toDp())
                    .then(
                        if (labelPlacement == null) Modifier
                        else Modifier.onGloballyPositioned { labelPlacement(it, artAngle) },
                    )
                    .graphicsLayer {
                        val beats = ReloadBeats(1f - reload.value)
                        val k = if (reload.value <= 0f) 1f else beats.into
                        val away = 1f - k
                        val from = newSupplyAway(geometry)
                        translationX = from.x * away
                        translationY = from.y * away
                        val s = 1f + 0.06f * away
                        scaleX = s
                        scaleY = s
                        rotationZ = reels.supplyAngle - 90f * away
                        alpha = coverAlpha() * if (reload.value <= 0f) 1f else beats.newAlpha
                    }
                    .clip(CircleShape),
            ) {
                LayoutArtwork(artwork, Modifier.fillMaxSize())
            }
        }
        Box(Modifier.fillMaxSize().drawWithCache {
            val g = ReelsGeometry(size, landscape, maxDiscBottom, wholeTape)
            val supplyArt = ReelArt(g.supply, g.radius, tint, density.density)
            val supplyAway = newSupplyAway(g)
            val oldAway = oldSupplyAway(g)
            onDrawBehind {
                val beats = ReloadBeats(1f - reload.value)
                if (reload.value > 0f && beats.oldVisible && previousArtwork != null) {
                    val o = beats.out
                    withTransform({
                        translate(oldAway.x * o, oldAway.y * o)
                        scale(1f - 0.08f * o, 1f - 0.08f * o, g.supply)
                    }) { drawHubFittings(supplyArt, -40f * o) }
                }
                val k = if (reload.value <= 0f) 1f else beats.into
                if (k <= 0f) return@onDrawBehind
                val away = 1f - k
                val s = 1f + 0.06f * away
                withTransform({
                    translate(supplyAway.x * away, supplyAway.y * away)
                    scale(s, s, g.supply)
                }) { drawHubFittings(supplyArt, reels.supplyAngle - 90f * away) }
            }
        })
    }
}

/**
 * The Cassette layout's stand-in for [VinylTonearm]: grab either reel and turn it to wind the tape
 * forward or back, with the time shown under the album art. The reels count as "seated" (so they may
 * turn) once the track-change animation has landed them.
 */
@Composable
internal fun CassetteScrubber(
    shown: () -> Float,
    onScrub: ((Float) -> Unit)?,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
    onSeeking: (Boolean) -> Unit,
    reduced: Boolean,
    modifier: Modifier,
    durationMs: Long,
    mountTopInset: Int,
    maxDiscBottom: Float?,
    landscape: Boolean,
    recordLanded: Boolean,
    onNeedleSeated: (Boolean) -> Unit,
    wholeTape: Boolean,
) {
    val reportSeated by rememberUpdatedState(onNeedleSeated)
    LaunchedEffect(recordLanded, reduced) { reportSeated(recordLanded || reduced) }
    var seeking by remember { mutableStateOf(false) }
    val timeAlpha by animateFloatAsState(
        if (seeking) 1f else 0f,
        animationSpec = if (reduced) snap() else tween(200),
        label = "reelSeekTime",
    )
    val measurer = rememberTextMeasurer()
    val timeStyle = MaterialTheme.typography.labelLarge.copy(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        shadow = Shadow(Color.Black.copy(alpha = 0.7f), blurRadius = 8f),
    )
    val gesture = Modifier.seekArtwork(
        shown, onScrub, onFinish, onCancel, claimDown = true,
        accepts = { bounds, down, tolerance, _ ->
            ReelsGeometry(bounds, landscape, maxDiscBottom, wholeTape).reelAt(down, tolerance) != null
        },
        // Turning a reel: the finger moves around its centre rather than toward or away from it.
        along = { bounds, down, delta ->
            val c = ReelsGeometry(bounds, landscape, maxDiscBottom, wholeTape).reelAt(down, Float.MAX_VALUE)
            if (c == null) false else {
                val radial = down - c
                val length = radial.getDistance().coerceAtLeast(1f)
                val out = (delta.x * radial.x + delta.y * radial.y) / length
                val around = (delta.y * radial.x - delta.x * radial.y) / length
                abs(around) >= abs(out)
            }
        },
        fraction = { bounds, down, current, initial ->
            val c = ReelsGeometry(bounds, landscape, maxDiscBottom, wholeTape).reelAt(down, Float.MAX_VALUE)
            if (c == null) initial
            else initial + shortestTurn(angleAround(c, down), angleAround(c, current)) / 360f * REEL_SEEK_PER_TURN
        },
        onDragging = { seeking = it; onSeeking(it) },
    )
    Box(modifier.then(gesture).drawWithCache {
        val g = ReelsGeometry(size, landscape, maxDiscBottom, wholeTape)
        onDrawBehind {
            if (timeAlpha <= 0.01f || durationMs <= 0L) return@onDrawBehind
            val label = measurer.measure(formatTime((durationMs * shown()).toLong()), timeStyle)
            val at = g.timeAnchor - Offset(label.size.width / 2f, label.size.height / 2f)
            drawText(label, Color.White.copy(alpha = timeAlpha), topLeft = at)
        }
    })
}
