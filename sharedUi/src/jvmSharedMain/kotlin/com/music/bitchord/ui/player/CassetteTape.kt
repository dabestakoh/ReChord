package com.music.bitchord.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeJoin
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.CassetteAppearance
import com.music.bitchord.data.settings.ReelColorMode
import com.music.bitchord.data.settings.ReelFinish
import com.music.bitchord.data.settings.TapeColor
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
private const val RELOAD_MS = 2400f

// The most one frame may move the reload on, so a slow frame cannot skip part of it.
private const val MAX_RELOAD_STEP_MS = 34f

// Degrees in one radian.
private const val DEGREES = 180f / PI.toFloat()

// Where portrait's new supply reel slides in from, as shares of the stage width (the take-up mirrors it).
private const val NEW_FROM_X = 0.85f

/** Reload time at which the old title has faded out (the old reels have left) and the new one starts in. */
private const val CAPTION_SWAP = 0.40f

/** Share of the reload the new title takes to fade in, matching the new reels' arrival. */
private const val CAPTION_FADE_IN = 0.3f
private const val NEW_FROM_Y = 0.08f

/** How the Cassette layout's two reels are placed. */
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
 * Pure layout of the Cassette layout's two tape reels and the deck parts the tape runs through. In
 * portrait the supply reel (album art hub) sits top right and the take-up reel lower left, cropped by
 * the screen edges and clear of the player's side buttons, and the tape runs over two rollers in the
 * open corner with a guide roller tensioning it between them; the whole-reels choices apply only in landscape. In landscape the tape runs through a small transport
 * below the reels, as on a real deck: guide rollers, a tape head, and the capstan with its pinch roller.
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

    init {
        val w = size.width
        val bottom = if (landscape) size.height
        else (maxBottom?.takeIf { it > 0f } ?: (size.height * 0.62f)).coerceAtMost(size.height)
        when (layout) {
            ReelLayout.LEVEL -> {
                // Side by side with a clear gap; the transport runs underneath them.
                val r = minOf(bottom * 0.33f, w * 0.195f)
                radius = r
                val y = bottom / 2f - r * 0.24f
                supply = Offset(w / 2f - r * 1.24f, y)
                takeUp = Offset(w / 2f + r * 1.24f, y)
            }
            ReelLayout.STAGGERED -> {
                // Whole, on a gentle diagonal like the cropped look, with room for the transport below
                // the supply reel.
                val r = minOf(bottom * 0.29f, w * 0.225f)
                radius = r
                supply = Offset(w / 2f - r, bottom / 2f - r * 0.65f)
                takeUp = Offset(w / 2f + r, bottom / 2f + r * 0.65f)
            }
            ReelLayout.CROPPED -> {
                // On a diagonal inside the stage: the supply reel off the top left corner, the take-up
                // reel off the bottom, and neither past the stage's right edge into the controls.
                val s = Offset(w * 0.18f, bottom * 0.30f)
                val t = Offset(w * 0.62f, bottom * 0.72f)
                radius = minOf((t - s).getDistance() / 2.04f, w - t.x - w * 0.02f)
                supply = s
                takeUp = t
            }
            ReelLayout.PORTRAIT -> {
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
    }

    val hubRadius: Float get() = radius * REEL_HUB_FRACTION

    /** Which way the supply reel sits from the take-up reel: 1 to the right (portrait), -1 to the left. */
    val supplySide: Float get() = if (supply.x > takeUp.x) 1f else -1f

    /** True when the tape runs through the landscape transport (rollers, head and capstan). */
    val hasTransport: Boolean get() = layout != ReelLayout.PORTRAIT

    /** A point [along] the line joining the reels and [out] from it toward the open corner, in radii from its middle. */
    private fun beside(along: Float, out: Float): Offset {
        val d = takeUp - supply
        val len = d.getDistance().coerceAtLeast(1f)
        return (supply + takeUp) / 2f + d * (along * radius / len) +
            Offset(-d.y / len, d.x / len) * (supplySide * out * radius)
    }

    /** Portrait's guide roller, which presses the tape in between the two outer [rollers]. */
    val guide: Offset get() = beside(0f, 0.72f)
    val guideRadius: Float get() = radius * 0.055f

    /** The transport's guide rollers' radius. */
    val rollerRadius: Float get() = radius * 0.06f
    val capstanRadius: Float get() = radius * 0.032f
    val pinchRadius: Float get() = radius * 0.075f

    /** Height of the level run of tape through the transport, below the reels. */
    private val run: Float get() = when (layout) {
        ReelLayout.LEVEL -> supply.y + radius * 1.3f + rollerRadius
        else -> cornerY + rollerRadius
    }

    /** On a diagonal, the corner roller's height: level with the take-up reel, but always clear below the supply reel. */
    private val cornerY: Float get() = maxOf(takeUp.y, supply.y + radius * 1.2f + rollerRadius)

    /** The rollers where the tape turns: portrait's outer pair, or where it enters and leaves the level run. */
    val rollers: List<Offset> get() = when (layout) {
        ReelLayout.PORTRAIT -> listOf(beside(-0.5f, 0.95f), beside(0.5f, 0.95f))
        ReelLayout.LEVEL -> listOf(Offset(supply.x, run - rollerRadius), Offset(takeUp.x, run - rollerRadius))
        else -> listOf(Offset(supply.x, cornerY))
    }

    /** Where the tape passes between the capstan (on the reels' side) and the pinch roller. */
    val capstanGap: Offset? get() = when (layout) {
        ReelLayout.PORTRAIT -> null
        ReelLayout.LEVEL -> Offset((supply.x + takeUp.x) / 2f + radius * 0.4f, run)
        else -> Offset(takeUp.x - radius * 1.12f, run)
    }
    val capstan: Offset? get() = capstanGap?.let { it - Offset(0f, capstanRadius) }
    val pinch: Offset? get() = capstanGap?.let { it + Offset(0f, pinchRadius) }

    /** The tape head, its face resting on the level run between the first roller and the capstan. */
    val head: Rect? get() {
        val k = capstanGap ?: return null
        val from = rollers.first().x + rollerRadius
        val cx = if (layout == ReelLayout.LEVEL) (supply.x + takeUp.x) / 2f - radius * 0.35f else (from + k.x - capstanRadius) / 2f
        val hw = radius * 0.09f
        val hh = radius * 0.1f
        return Rect(cx - hw, run - hh, cx + hw, run)
    }

    /** The stops on the tape's path, from the supply reel to the take-up reel. */
    val tapeNodes: List<TapeNode> get() = when (layout) {
        ReelLayout.PORTRAIT -> listOf(
            TapeNode(rollers[0], rollerRadius),
            TapeNode(guide, guideRadius),
            TapeNode(rollers[1], rollerRadius),
        )
        ReelLayout.LEVEL -> listOf(
            TapeNode(rollers[0], rollerRadius),
            TapeNode(capstanGap!!, 0f),
            TapeNode(rollers[1], rollerRadius),
        )
        else -> listOf(TapeNode(rollers[0], rollerRadius), TapeNode(capstanGap!!, 0f))
    }

    /** About how much tape lies between the reels, in radii; used to turn the reels as it winds on or off. */
    val tapeLength: Float = (listOf(supply) + tapeNodes.map { it.center } + takeUp)
        .zipWithNext { a, b -> (b - a).getDistance() }.sum() / radius.coerceAtLeast(1f)

    fun supplyPack(progress: Float): Float = radius * reelPackFraction(progress)
    fun takeUpPack(progress: Float): Float = radius * reelPackFraction(1f - progress)

    // Landscape's reload travel: far enough that both reels clear the screen, not just the stage, which
    // the system bars can inset by up to about a fifth of its height.
    val exitTravel: Float get() = maxOf(supply.y, takeUp.y) + radius * 1.15f + size.height * 0.2f
    val entryTravel: Float get() = size.height * 1.2f - minOf(supply.y, takeUp.y) + radius * 1.15f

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

/** Where each beat of the reload stands at [t] (0 to 1 across [RELOAD_MS]). */
internal class ReloadBeats(t: Float) {
    /** The old tape's tail running off the supply reel and onto the take-up reel: 0 still joined, 1 wound on. */
    val unthread: Float = easeInOut((t / 0.17f).coerceIn(0f, 1f))

    /** Old reels leaving the deck: 0 seated, 1 gone. */
    val out: Float = easeInOut(((t - 0.15f) / 0.25f).coerceIn(0f, 1f))

    /** New reels arriving and settling on the spindles: 0 away, 1 seated (overshoots a little). */
    val into: Float = easeOutBack(((t - 0.33f) / 0.31f).coerceIn(0f, 1f))

    /** The new tape's end being drawn from the supply reel along the rollers to the take-up reel: 0 to 1. */
    val thread: Float = easeInOut(((t - 0.59f) / 0.36f).coerceIn(0f, 1f))

    val oldVisible: Boolean get() = out < 1f
}

// In portrait the reels leave and arrive past the screen's sides. In landscape the controls fill the
// right half, so the pair travels together: the old one up past the top, the new one up from below.

/** Where the outgoing supply reel leaves to. */
internal fun oldSupplyAway(g: ReelsGeometry) = if (g.hasTransport) Offset(0f, -g.exitTravel)
else Offset(g.supplySide * g.size.width * 0.30f, -g.size.width * 0.95f)

/** Where the outgoing take-up reel leaves to. */
internal fun oldTakeUpAway(g: ReelsGeometry) = if (g.hasTransport) Offset(0f, -g.exitTravel)
else Offset(-g.supplySide * g.size.width * 0.80f, -g.size.width * 0.20f)

/** Where a new supply reel arrives from. */
internal fun newSupplyAway(g: ReelsGeometry) = if (g.hasTransport) Offset(0f, g.entryTravel)
else Offset(g.supplySide * g.size.width * NEW_FROM_X, g.size.width * NEW_FROM_Y)

/** Where a new take-up reel arrives from. */
internal fun newTakeUpAway(g: ReelsGeometry) = if (g.hasTransport) Offset(0f, g.entryTravel)
else Offset(-g.supplySide * g.size.width * NEW_FROM_X, g.size.width * 0.12f)

private fun easeInOut(x: Float): Float = if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f

private fun easeOutBack(x: Float): Float {
    if (x <= 0f) return 0f
    val c1 = 0.6f
    val c3 = c1 + 1f
    val y = x - 1f
    return 1f + c3 * y * y * y + c1 * y * y
}

/**
 * Keeps the player's background and song title in step with the Cassette reload: the old song's colour
 * and title stay while the old reels are on the deck (including while the new song loads), the title
 * fades as those reels leave, and the new colour and title come in as the new reels slide in.
 */
internal object CassetteReloadBackdrop {
    private var lastTone: Color = Color.Unspecified
    private var fromTone: Color = Color.Unspecified
    private var active = false
    private var blend by mutableFloatStateOf(1f)

    /** How far the running reload has got (0 to 1); -1 when none is playing. */
    private var reloadT by mutableFloatStateOf(-1f)

    /** True once the running reload has passed the point where the new song's title takes over. */
    private var captionSwapped by mutableStateOf(false)

    /** The song whose reels are seated on the deck; only its colour and title are held for the next reload. */
    var seatedKey by mutableStateOf<String?>(null)
        private set
    private var seatedSong by mutableStateOf<Song?>(null)

    /** Current reel pairs on screen. With none (the portrait queue covers them) nothing is held back. */
    private var reelsInView by mutableIntStateOf(0)

    fun reelsShown() { reelsInView++ }
    fun reelsHidden() { reelsInView-- }

    /** True when the title and colour for [key] have no reload to wait for. */
    private fun settled(key: String): Boolean = reelsInView <= 0 || seatedSong == null || key == seatedKey

    /** Records [song] (keyed [key]) as the one whose reels now sit on the deck. */
    fun seat(key: String, song: Song) {
        if (seatedKey != key) seatedKey = key
        if (seatedSong != song) seatedSong = song
    }

    fun begin() {
        reloadT = 0f
        captionSwapped = false
        if (active || lastTone == Color.Unspecified) return
        fromTone = lastTone
        active = true
        blend = 0f
    }

    fun update(t: Float, into: Float) {
        reloadT = t
        if (t >= CAPTION_SWAP && !captionSwapped) captionSwapped = true
        if (active) blend = into.coerceIn(0f, 1f)
    }

    fun end() {
        active = false
        blend = 1f
        reloadT = -1f
        captionSwapped = false
    }

    /** The song whose title and artist to show for [current]: the seated one until the reload swaps them. */
    fun captionSong(current: Song, cassette: Boolean): Song {
        if (!cassette) return current
        val held = seatedSong ?: return current
        if (settled(current.swipeIdentity) || captionSwapped) return current
        return held
    }

    /**
     * Opacity of the line under the title (the lyrics preview), which always belongs to the current
     * song [key]: hidden while the seated song's title is still held, so the two never mismatch.
     */
    fun lineAlpha(key: String, cassette: Boolean): Float =
        if (!cassette || settled(key) || captionSwapped) 1f else 0f

    /**
     * Opacity of the title for [key] (the current song): the held title fades as the old reels leave,
     * and the new one fades in as the new reels arrive.
     */
    fun captionAlpha(key: String, cassette: Boolean): Float {
        if (!cassette || settled(key)) return 1f
        val t = reloadT
        return when {
            t < 0f -> 1f
            t < CAPTION_SWAP -> 1f - ReloadBeats(t).out
            else -> ((t - CAPTION_SWAP) / CAPTION_FADE_IN).coerceIn(0f, 1f)
        }
    }

    /**
     * Draws the background for [tone] (the colour of song [key]), held at the outgoing song's colour
     * until the new song's reels arrive.
     */
    fun DrawScope.draw(tone: Color, key: String, brush: (Color) -> Brush) {
        val b = blend
        if (!active) {
            if (settled(key) || lastTone == Color.Unspecified) {
                lastTone = tone
                drawRect(brush(tone))
            } else {
                // The song changed but its reels are not on the deck yet: keep the old colour.
                drawRect(brush(lastTone))
            }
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

    /** How much tape has run through the deck, in reel radii; moves the tape's glints and turns the rollers. */
    var travel by mutableFloatStateOf(0f)
}

private val tapeDark = Color(0xFF17100B)
private val metalLight = Color(0xFFE9EBEF)
private val metalMid = Color(0xFFA9AEB6)
private val metalDark = Color(0xFF5E636B)

/** The colours one look of reel is drawn in. */
internal class ReelColors(
    val light: Color,
    val mid: Color,
    val dark: Color,
    val tapeMid: Color,
    val tapeEdge: Color,
    /** How strongly the brushed grain shows: chrome high, smoked plastic low. */
    val grain: Float,
)

/** The colours for [appearance], tinted by the album's [palette] when it asks for that. */
internal fun reelColors(appearance: CassetteAppearance, palette: Color): ReelColors {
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
    fun tinted(c: Color, amount: Float) = if (tint == null) c else lerp(c, tint.copy(alpha = c.alpha), amount)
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
        grain = when (appearance.finish) {
            ReelFinish.CHROME -> 1.25f
            ReelFinish.SMOKED -> 0.6f
            else -> 1f
        },
    )
}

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
private class ReelArt(center: Offset, val radius: Float, val colors: ReelColors, density: Float) {
    val c = center
    val flange = flangePath(center, radius, radius * 0.43f, radius * 0.87f)
    val windows = Path.combine(PathOperation.Difference, Path().apply { addOval(Rect(center, radius)) }, flange)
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
        center = center + Offset(-radius * 0.35f, -radius * 0.45f), radius = radius * 1.3f,
    )
    val tapeSheen = Brush.sweepGradient(
        0f to Color.Transparent, 0.10f to Color(0x40FFE2C4), 0.17f to Color.Transparent,
        0.55f to Color.Transparent, 0.62f to Color(0x2EFFE2C4), 0.69f to Color.Transparent,
        1f to Color.Transparent,
        center = center,
    )
    val tapeBody = Brush.radialGradient(
        0f to colors.tapeMid, 0.7f to lerp(colors.tapeMid, colors.tapeEdge, 0.55f), 1f to colors.tapeEdge,
        center = center, radius = radius,
    )
    val shadow = Brush.radialGradient(
        0.80f to Color.Black.copy(alpha = 0.55f), 1f to Color.Transparent,
        center = center + Offset(0f, radius * 0.04f), radius = radius * 1.10f,
    )
    val hubRing = Brush.sweepGradient(
        0f to colors.mid.copy(alpha = 1f), 0.15f to colors.light.copy(alpha = 1f), 0.35f to colors.dark.copy(alpha = 1f),
        0.6f to colors.light.copy(alpha = 1f), 0.85f to colors.dark.copy(alpha = 1f), 1f to colors.mid.copy(alpha = 1f),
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

/** A small still reel in [appearance], for the appearance page's finish tiles. */
@Composable
internal fun ReelFinishSwatch(appearance: CassetteAppearance, palette: Color, modifier: Modifier) {
    val density = LocalDensity.current
    val colors = remember(appearance, palette) { reelColors(appearance, palette) }
    Box(modifier.drawWithCache {
        val r = size.minDimension / 2f
        val art = ReelArt(Offset(size.width / 2f, size.height / 2f), r, colors, density.density)
        onDrawBehind { drawReel(art, r * 0.62f, 0f, blankHub = true) }
    })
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

/**
 * The seated tape's path, from the supply pack over the deck's rollers (and through the landscape
 * transport) to the take-up pack.
 */
private fun tapePath(g: ReelsGeometry, supplyPack: Float, takeUpPack: Float): Path {
    val nodes = g.tapeNodes
    val start = packTangent(g.supply, supplyPack, nodes.first().center, leaving = true)
    val end = packTangent(g.takeUp, takeUpPack, nodes.last().center, leaving = false)
    val path = Path().apply { moveTo(start.x, start.y) }
    var previous = start
    for ((i, node) in nodes.withIndex()) {
        val next = nodes.getOrNull(i + 1)?.center ?: end
        val c = node.center
        if (node.radius < 0.5f) {
            path.lineTo(c.x, c.y)
            previous = c
            continue
        }
        // Wrap the outside of the roller: the side away from the corner the tape turns through.
        val toPrevious = (previous - c).let { it / it.getDistance().coerceAtLeast(0.001f) }
        val toNext = (next - c).let { it / it.getDistance().coerceAtLeast(0.001f) }
        val inside = c + (toPrevious + toNext) * (g.radius * 4f)
        val entry = tangentPoint(c, node.radius, previous, inside)
        val exit = tangentPoint(c, node.radius, next, inside)
        path.lineTo(entry.x, entry.y)
        val from = angleAround(c, entry)
        path.arcTo(Rect(c, node.radius), from, shortestTurn(from, angleAround(c, exit)), false)
        previous = exit
    }
    path.lineTo(end.x, end.y)
    return path
}

/**
 * Draws the part of the tape between [from] and [to] (shares of its path, supply reel first), so it
 * can be drawn off one reel and onto the other. [travel] is how far it has run, in reel radii: soft
 * glints on the tape move with it.
 */
private fun DrawScope.drawTape(
    g: ReelsGeometry,
    supplyPack: Float,
    takeUpPack: Float,
    from: Float,
    to: Float,
    travel: Float,
    colors: ReelColors,
) {
    if (to - from <= 0.001f) return
    val whole = tapePath(g, supplyPack, takeUpPack)
    val path: Path
    val startAt: Float
    if (from <= 0f && to >= 1f) {
        path = whole
        startAt = 0f
    } else {
        val measure = PathMeasure().apply { setPath(whole, false) }
        startAt = measure.length * from
        path = Path().also { measure.getSegment(startAt, measure.length * to, it, true) }
    }
    val width = 3.dp.toPx()
    drawPath(path, Color.Black.copy(alpha = 0.45f), style = Stroke(width * 1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, lerp(colors.tapeMid, Color(0xFFB08A68), 0.35f), style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    val glint = g.radius * 0.22f
    val gap = g.radius * 0.33f
    val phase = (startAt - travel * g.radius).mod(glint + gap)
    drawPath(
        path, Color(0x66FFE2C4),
        style = Stroke(width * 0.4f, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(glint, gap), phase)),
    )
}

/** A polished steel roller of radius [r] at [c], turned by [angle] degrees, with a dark axle and three marks. */
private fun DrawScope.drawSteelRoller(c: Offset, r: Float, angle: Float = 0f) {
    drawCircle(Color.Black.copy(alpha = 0.4f), r * 1.25f, c + Offset(0f, r * 0.3f))
    drawCircle(
        Brush.radialGradient(0f to metalLight, 0.6f to metalMid, 1f to metalDark, center = c + Offset(-r * 0.3f, -r * 0.3f), radius = r * 1.2f),
        r, c,
    )
    for (i in 0 until 3) {
        val a = (angle + i * 120f) / DEGREES
        drawCircle(metalDark, r * 0.13f, c + Offset(cos(a), sin(a)) * (r * 0.64f))
    }
    drawCircle(Color(0xFF1A1B1F), r * 0.3f, c)
}

/**
 * The deck's fixed parts, which stay put while reels come and go: portrait's three rollers, or the
 * landscape transport's guide rollers, tape head, capstan and rubber pinch roller. The rollers turn
 * with the tape that has run over them ([travel], in reel radii).
 */
private fun DrawScope.drawDeck(g: ReelsGeometry, travel: Float) {
    fun turned(r: Float) = (travel * g.radius / r * DEGREES) % 360f
    for (c in g.rollers) drawSteelRoller(c, g.rollerRadius, -turned(g.rollerRadius))
    if (!g.hasTransport) {
        // The tape runs over its other side, so it turns the other way.
        drawSteelRoller(g.guide, g.guideRadius, turned(g.guideRadius))
        return
    }
    g.head?.let { h ->
        val corner = CornerRadius(h.width * 0.18f)
        drawRoundRect(Color.Black.copy(alpha = 0.35f), h.topLeft + Offset(0f, h.height * 0.12f), h.size, corner)
        drawRoundRect(
            Brush.verticalGradient(0f to metalMid, 0.55f to metalDark, 1f to Color(0xFF26272B), startY = h.top, endY = h.bottom),
            h.topLeft, h.size, corner,
        )
        // The polished face the tape runs across, and the head's gap.
        val face = h.height * 0.28f
        drawRoundRect(
            Brush.horizontalGradient(0f to metalMid, 0.5f to metalLight, 1f to metalMid, startX = h.left, endX = h.right),
            Offset(h.left + h.width * 0.12f, h.bottom - face), Size(h.width * 0.76f, face), CornerRadius(face * 0.4f),
        )
        drawLine(Color(0xFF1A1B1F), Offset(h.center.x, h.bottom - face), Offset(h.center.x, h.bottom), strokeWidth = (h.width * 0.03f).coerceAtLeast(1f))
        drawCircle(metalLight.copy(alpha = 0.7f), h.width * 0.07f, Offset(h.center.x, h.top + h.height * 0.3f))
    }
    g.pinch?.let { p ->
        val r = g.pinchRadius
        drawCircle(Color.Black.copy(alpha = 0.4f), r * 1.15f, p + Offset(0f, r * 0.25f))
        drawCircle(
            Brush.radialGradient(0f to Color(0xFF3A3B40), 0.7f to Color(0xFF18181B), 1f to Color(0xFF0B0B0D), center = p + Offset(-r * 0.3f, -r * 0.3f), radius = r * 1.2f),
            r, p,
        )
        drawSteelRoller(p, r * 0.38f, turned(r))
    }
    g.capstan?.let { drawSteelRoller(it, g.capstanRadius) }
}

/** How far a reel of [radius] turns, in degrees, rolling along [travel]. */
private fun rollDegrees(travel: Offset, radius: Float): Float =
    (travel.x - travel.y * 0.35f) / radius.coerceAtLeast(1f) * DEGREES

/** How far the seated reels still have to turn, in degrees, while [length] radii of tape wind on or off a [pack]. */
private fun windDegrees(g: ReelsGeometry, length: Float, pack: Float): Float =
    length * g.radius / pack.coerceAtLeast(1f) * DEGREES

/** The outgoing supply reel's angle at [beats]: spun by the tape's tail running off, then rolling away. */
private fun oldSupplyAngle(g: ReelsGeometry, beats: ReloadBeats): Float =
    -windDegrees(g, g.tapeLength * beats.unthread, g.supplyPack(1f)) + rollDegrees(oldSupplyAway(g), g.radius) * beats.out

/** The outgoing take-up reel's angle at [beats]: winding the tail on, then rolling away. */
private fun oldTakeUpAngle(g: ReelsGeometry, beats: ReloadBeats): Float =
    -windDegrees(g, g.tapeLength * beats.unthread, g.takeUpPack(1f)) + rollDegrees(oldTakeUpAway(g), g.radius) * beats.out

/** Extra turn of the incoming supply reel at [beats]: rolling in, then paying out the tape as it is threaded. */
private fun newSupplyTurn(g: ReelsGeometry, beats: ReloadBeats, progress: Float): Float =
    windDegrees(g, g.tapeLength * (1f - beats.thread), g.supplyPack(progress)) + rollDegrees(newSupplyAway(g), g.radius) * (1f - beats.into)

/**
 * The Cassette layout's pair of tape reels, drawn in place of [VinylDisc] with the same contract:
 * [spin] turns them, [coastOnPause] lets them run down on pause, and [labelPlacement] reports the
 * album-art hub for the player's cover moves. When [current] turns true during a track change
 * ([dropElevation] raised), the old tape runs off, its reels leave, the new ones go on, and their tape is threaded over the rollers.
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
    /** A look to show instead of the saved one (the appearance editor's preview). */
    appearance: CassetteAppearance? = null,
    /** Whole reels instead of the saved "Show whole reels" choice (the appearance editor's preview). */
    wholeOverride: Boolean? = null,
) {
    val savedLook by PlayerSettings.cassetteAppearance.collectAsStateWithLifecycle()
    val savedWhole by PlayerSettings.cassetteWholeReels.collectAsStateWithLifecycle()
    val level by PlayerSettings.cassetteReelsLevel.collectAsStateWithLifecycle()
    val look = appearance ?: savedLook
    val whole = wholeOverride ?: savedWhole
    val foreground = com.music.bitchord.ui.rememberIsForeground()
    val reels = remember(trackKey) { ReelState() }
    val previousArtwork = remember(trackKey, current) { CassetteDeckMemory.artwork }
    val spinRate = remember(trackKey) { Animatable(if (spin) 1f else 0f) }
    // 1 while a reload is still to play, running down to 0 as it plays; 0 when the reels are seated.
    // Decided again when this pair becomes the current one, so it never shows seated before its reload.
    val reload = remember(trackKey, current) {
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
                // Step the reload frame by frame with a cap on each step, so a stalled frame slows it
                // down rather than skipping a beat (such as the old reels lifting off) entirely.
                var t = 0f
                var previous = withFrameNanos { it }
                while (t < 1f) {
                    val now = withFrameNanos { it }
                    val stepMs = ((now - previous) / 1_000_000f).coerceIn(0f, MAX_RELOAD_STEP_MS)
                    previous = now
                    t = (t + stepMs / RELOAD_MS).coerceAtMost(1f)
                    reload.snapTo(1f - t)
                    CassetteReloadBackdrop.update(t, ReloadBeats(t).into)
                }
                // Seat the new song before the reload ends, so its title shows without a frame of the old one.
                CassetteReloadBackdrop.seat(trackKey, song)
            } finally {
                CassetteReloadBackdrop.end()
            }
        } else if (!current) {
            reload.snapTo(0f)
        }
    }
    DisposableEffect(current) {
        if (current) CassetteReloadBackdrop.reelsShown()
        onDispose { if (current) CassetteReloadBackdrop.reelsHidden() }
    }
    val seated = reload.value <= 0f
    if (current && seated) SideEffect {
        CassetteDeckMemory.artwork = artwork
        CassetteReloadBackdrop.seat(trackKey, song)
    }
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
            // Both reels turn counter-clockwise going forward, the way the tape is wound.
            reels.supplyAngle = (reels.supplyAngle - supplyTurn) % 360f
            reels.takeUpAngle = (reels.takeUpAngle - takeUpTurn) % 360f
            reels.travel += (if (scrubbing) scrub * 0.7f else base * REEL_FULL_FRACTION) / DEGREES
        }
    }

    val colors = remember(look, palette) { reelColors(look, palette) }
    val density = LocalDensity.current
    val artAngle = remember(reels) { { reels.supplyAngle } }

    BoxWithConstraints(modifier) {
        val geometry = with(density) {
            ReelsGeometry(Size(maxWidth.toPx(), maxHeight.toPx()), landscape, maxDiscBottom, whole, level)
        }
        Box(Modifier.fillMaxSize().drawWithCache {
            val g = ReelsGeometry(size, landscape, maxDiscBottom, whole, level)
            val supplyArt = ReelArt(g.supply, g.radius, colors, density.density)
            val takeUpArt = ReelArt(g.takeUp, g.radius, colors, density.density)
            val oldSupplyAway = oldSupplyAway(g)
            val oldTakeUpAway = oldTakeUpAway(g)
            val supplyAway = newSupplyAway(g)
            val takeUpAway = newTakeUpAway(g)
            onDrawBehind {
                val beats = ReloadBeats(1f - reload.value)
                val progress = shown()
                val reloading = reload.value > 0f
                // While threading, the tape moves by however much has been drawn off or onto a reel.
                val threaded = g.tapeLength * if (!reloading) 0f else if (beats.into > 0f) beats.thread - 1f else beats.unthread
                val travel = reels.travel + threaded
                drawDeck(g, travel)
                if (reloading && beats.oldVisible) {
                    // The old song's reels, played through: supply down to its core, take-up full.
                    val o = beats.out
                    val shrink = 1f - 0.08f * o
                    drawTape(g, g.supplyPack(1f), g.takeUpPack(1f), beats.unthread, 1f, travel, colors)
                    withTransform({
                        translate(oldSupplyAway.x * o, oldSupplyAway.y * o)
                        scale(shrink, shrink, g.supply)
                    }) { drawReel(supplyArt, g.supplyPack(1f), oldSupplyAngle(g, beats), blankHub = previousArtwork == null) }
                    withTransform({
                        translate(oldTakeUpAway.x * o, oldTakeUpAway.y * o)
                        scale(shrink, shrink, g.takeUp)
                    }) { drawReel(takeUpArt, g.takeUpPack(1f), oldTakeUpAngle(g, beats), blankHub = true) }
                }
                if (!reloading || beats.into > 0f) {
                    // The new pair lands first; its tape is then drawn along the rollers to the take-up reel.
                    val away = if (reloading) 1f - beats.into else 0f
                    val s = 1f + 0.06f * away
                    drawTape(g, g.supplyPack(progress), g.takeUpPack(progress), 0f, if (reloading) beats.thread else 1f, travel, colors)
                    withTransform({
                        translate(takeUpAway.x * away, takeUpAway.y * away)
                        scale(s, s, g.takeUp)
                    }) { drawReel(takeUpArt, g.takeUpPack(progress), reels.takeUpAngle + rollDegrees(takeUpAway, g.radius) * away, blankHub = true) }
                    withTransform({
                        translate(supplyAway.x * away, supplyAway.y * away)
                        scale(s, s, g.supply)
                    }) {
                        val turn = if (reloading) newSupplyTurn(g, beats, progress) else 0f
                        drawReel(supplyArt, g.supplyPack(progress), reels.supplyAngle + turn, blankHub = false)
                    }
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
                            val beats = ReloadBeats(1f - reload.value)
                            val o = beats.out
                            val away = oldSupplyAway(geometry)
                            translationX = away.x * o
                            translationY = away.y * o
                            scaleX = 1f - 0.08f * o
                            scaleY = 1f - 0.08f * o
                            rotationZ = oldSupplyAngle(geometry, beats)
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
                        rotationZ = reels.supplyAngle + if (reload.value <= 0f) 0f else newSupplyTurn(geometry, beats, shown())
                        alpha = coverAlpha() * if (reload.value <= 0f || beats.into > 0f) 1f else 0f
                    }
                    .clip(CircleShape),
            ) {
                LayoutArtwork(artwork, Modifier.fillMaxSize())
            }
        }
        Box(Modifier.fillMaxSize().drawWithCache {
            val g = ReelsGeometry(size, landscape, maxDiscBottom, whole, level)
            val supplyArt = ReelArt(g.supply, g.radius, colors, density.density)
            val supplyAway = newSupplyAway(g)
            val oldAway = oldSupplyAway(g)
            onDrawBehind {
                val beats = ReloadBeats(1f - reload.value)
                if (reload.value > 0f && beats.oldVisible && previousArtwork != null) {
                    val o = beats.out
                    withTransform({
                        translate(oldAway.x * o, oldAway.y * o)
                        scale(1f - 0.08f * o, 1f - 0.08f * o, g.supply)
                    }) { drawHubFittings(supplyArt, oldSupplyAngle(g, beats)) }
                }
                val k = if (reload.value <= 0f) 1f else beats.into
                if (k <= 0f) return@onDrawBehind
                val away = 1f - k
                val s = 1f + 0.06f * away
                withTransform({
                    translate(supplyAway.x * away, supplyAway.y * away)
                    scale(s, s, g.supply)
                }) {
                    val turn = if (reload.value <= 0f) 0f else newSupplyTurn(g, beats, shown())
                    drawHubFittings(supplyArt, reels.supplyAngle + turn)
                }
            }
        })
    }
}

/**
 * The Cassette layout's stand-in for [VinylTonearm]: grab either reel and turn it to wind the tape
 * forward (counter-clockwise, the way the reels play) or back, with the time shown under the album art. The reels count as "seated" (so they may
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
    val whole by PlayerSettings.cassetteWholeReels.collectAsStateWithLifecycle()
    val level by PlayerSettings.cassetteReelsLevel.collectAsStateWithLifecycle()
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
            ReelsGeometry(bounds, landscape, maxDiscBottom, whole, level).reelAt(down, tolerance) != null
        },
        // Turning a reel: the finger moves around its centre rather than toward or away from it.
        along = { bounds, down, delta ->
            val c = ReelsGeometry(bounds, landscape, maxDiscBottom, whole, level).reelAt(down, Float.MAX_VALUE)
            if (c == null) false else {
                val radial = down - c
                val length = radial.getDistance().coerceAtLeast(1f)
                val out = (delta.x * radial.x + delta.y * radial.y) / length
                val around = (delta.y * radial.x - delta.x * radial.y) / length
                abs(around) >= abs(out)
            }
        },
        fraction = { bounds, down, current, initial ->
            val c = ReelsGeometry(bounds, landscape, maxDiscBottom, whole, level).reelAt(down, Float.MAX_VALUE)
            if (c == null) initial
            else initial - shortestTurn(angleAround(c, down), angleAround(c, current)) / 360f * REEL_SEEK_PER_TURN
        },
        onDragging = { seeking = it; onSeeking(it) },
    )
    Box(modifier.then(gesture).drawWithCache {
        val g = ReelsGeometry(size, landscape, maxDiscBottom, whole, level)
        onDrawBehind {
            if (timeAlpha <= 0.01f || durationMs <= 0L) return@onDrawBehind
            val label = measurer.measure(formatTime((durationMs * shown()).toLong()), timeStyle)
            val at = g.timeAnchor - Offset(label.size.width / 2f, label.size.height / 2f)
            drawText(label, Color.White.copy(alpha = timeAlpha), topLeft = at)
        }
    })
}
