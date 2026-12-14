package com.music.bitchord.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.data.model.Song
import kotlin.math.abs
import kotlin.math.sqrt

// A compact cassette is 100.4 x 63.8 mm.
private const val TAPE_ASPECT = 1.574f

// Reel sizes as fractions of the tape's width: the bare hub, and a reel holding the whole tape.
internal const val CASSETTE_HUB_FRACTION = 0.058f
internal const val CASSETTE_PACK_FRACTION = 0.168f

// A full reel turns at this rate; an emptier one turns faster, as the tape keeps a constant speed.
private const val REEL_BASE_DEG_PER_SEC = 52f

// Extra turn while scrubbing, per whole song dragged, for a full reel.
private const val SCRUB_DEG_PER_PROGRESS = 5400f

// The portrait tape is this much wider than the stage, so it runs off both sides like the record.
private const val PORTRAIT_WIDTH_FRACTION = 1.30f

// Gap between the status bar and the tape's top edge in portrait, as a share of the stage width,
// so the label clears the player's header.
private const val PORTRAIT_TOP_GAP = 0.025f

/**
 * Pure layout of the Cassette layout's tape on a stage of [size], mirroring [RecordGeometry]:
 * portrait runs a giant tape off the left and right edges just under the status bar (it shrinks to
 * keep its bottom above the controls); landscape centres a large tape;
 * [wholeTape] keeps all of it visible for previews.
 */
internal class CassetteGeometry(
    val size: Size,
    mountTopInset: Int = 0,
    landscape: Boolean = false,
    maxBottom: Float? = null,
    wholeTape: Boolean = false,
) {
    val width: Float
    val height: Float
    val left: Float
    val top: Float

    init {
        when {
            wholeTape -> {
                width = minOf(size.width * 0.92f, size.height * 0.9f * TAPE_ASPECT)
                height = width / TAPE_ASPECT
                left = (size.width - width) / 2f
                top = (size.height - height) / 2f
            }
            landscape -> {
                var w = size.height * 0.98f * TAPE_ASPECT
                if (w > size.width * 1.2f) w = size.width * 1.2f
                width = w
                height = w / TAPE_ASPECT
                left = (size.width - width) / 2f
                top = (size.height - height) / 2f
            }
            else -> {
                val bottomLimit = (maxBottom?.takeIf { it > 0f } ?: (size.height * 0.89f))
                top = mountTopInset + size.width * PORTRAIT_TOP_GAP
                var h = size.width * PORTRAIT_WIDTH_FRACTION / TAPE_ASPECT
                // Room for the whole tape, its shadow included, above the controls.
                val room = (bottomLimit - top) / 1.04f
                if (h > room) h = maxOf(room, size.width * 0.5f / TAPE_ASPECT)
                height = h
                width = h * TAPE_ASPECT
                left = (size.width - width) / 2f
            }
        }
    }

    fun x(fraction: Float): Float = left + width * fraction
    fun y(fraction: Float): Float = top + height * fraction

    val shell: Rect get() = Rect(left, top, left + width, top + height)
    val corner: Float get() = width * 0.035f

    /** The paper label, with its coloured title stripe across the top. */
    val label: Rect get() = Rect(x(0.055f), y(0.075f), x(0.945f), y(0.66f))
    val stripe: Rect get() = Rect(label.left, label.top, label.right, y(0.30f))

    /** The see-through window both reels show through. */
    val window: Rect get() = Rect(x(0.255f), y(0.36f), x(0.745f), y(0.585f))

    val leftReel: Offset get() = Offset(x(0.29f), y(0.4725f))
    val rightReel: Offset get() = Offset(x(0.71f), y(0.4725f))
    val hubRadius: Float get() = width * CASSETTE_HUB_FRACTION
    val packRadius: Float get() = width * CASSETTE_PACK_FRACTION

    /** The album art square at the visible left end of the stripe. */
    val art: Rect get() {
        val side = stripe.height * 0.78f
        val artLeft = maxOf(x(0.085f), 0f) + width * 0.03f
        val artTop = stripe.top + (stripe.height - side) / 2f
        return Rect(artLeft, artTop, artLeft + side, artTop + side)
    }

    /** Where the title and artist are printed: right of the art, inside the stripe and the screen. */
    val text: Rect get() {
        val textLeft = art.right + width * 0.03f
        val textRight = minOf(x(0.83f), size.width - width * 0.03f)
        return Rect(textLeft, stripe.top, maxOf(textLeft, textRight), stripe.bottom)
    }

    /** The lower plate where the tape runs past the heads. */
    val headPlate: Path get() = Path().apply {
        moveTo(x(0.215f), y(0.70f))
        lineTo(x(0.785f), y(0.70f))
        lineTo(x(0.83f), y(1f))
        lineTo(x(0.17f), y(1f))
        close()
    }

    /** Where the scrub time is shown: on the label, just under the window. */
    val timeAnchor: Offset get() = Offset(window.center.x, (window.bottom + y(0.66f)) / 2f)

    /** Pack radii, in pixels, of the supply (left) and take-up (right) reels at [progress]. */
    fun packRadii(progress: Float): Pair<Float, Float> {
        val (l, r) = cassettePackFractions(progress)
        return packRadius * l to packRadius * r
    }
}

/**
 * Pack radii of the left and right reels as fractions of a full reel, at [progress] through the
 * song. The tape's area is conserved: the left reel starts full and ends bare, the right does the
 * opposite, and at every point the two packs hold the whole tape between them.
 */
internal fun cassettePackFractions(progress: Float): Pair<Float, Float> {
    val p = progress.coerceIn(0f, 1f)
    val hub = CASSETTE_HUB_FRACTION / CASSETTE_PACK_FRACTION
    val hub2 = hub * hub
    val span = 1f - hub2
    return sqrt(hub2 + span * (1f - p)) to sqrt(hub2 + span * p)
}

/** How fast a reel with a pack of [packFraction] turns, relative to a full reel. */
internal fun cassetteSpinRatio(packFraction: Float): Float {
    val hub = CASSETTE_HUB_FRACTION / CASSETTE_PACK_FRACTION
    return 1f / packFraction.coerceIn(hub, 1f)
}

private class ReelAngles {
    var left by mutableFloatStateOf(0f)
    var right by mutableFloatStateOf(0f)
}

private val tapeBrown = Color(0xFF6A4A34)
private val tapeRing = Color(0xFF3A281C)
private val hubLight = Color(0xFFDCDCE0)
private val hubDark = Color(0xFF101013)

/**
 * The Cassette layout's tape, drawn in place of [VinylDisc] with the same contract: [spin] turns
 * the reels, [coastOnPause] lets them run down on pause, [dropElevation] lifts the tape out of
 * the deck during a track change, and [labelPlacement] reports the album art for the player's
 * cover transitions.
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
) {
    val foreground = com.music.bitchord.ui.rememberIsForeground()
    val angles = remember(trackKey) { ReelAngles() }
    val spinRate = remember(trackKey) { Animatable(if (spin) 1f else 0f) }
    val latestSeeking by rememberUpdatedState(seeking)
    val latestShown by rememberUpdatedState(shown)
    val scrubbing by remember { derivedStateOf { latestSeeking() } }
    LaunchedEffect(spin, coastOnPause, foreground, trackKey) {
        when {
            spin && foreground -> spinRate.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
            spin -> spinRate.snapTo(1f)
            foreground && coastOnPause -> spinRate.animateTo(0f, tween(420))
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
            val (leftPack, rightPack) = cassettePackFractions(progress)
            val turn = REEL_BASE_DEG_PER_SEC * spinRate.value * seconds
            val scrub = if (scrubbing) (progress - previousShown) * SCRUB_DEG_PER_PROGRESS else 0f
            previousShown = progress
            angles.left = (angles.left + (turn + scrub) * cassetteSpinRatio(leftPack)) % 360f
            angles.right = (angles.right + (turn + scrub) * cassetteSpinRatio(rightPack)) % 360f
        }
    }

    val shellBase = remember(palette) {
        val smoke = Color(0xFF17171B)
        if (palette == Color.Unspecified) smoke else lerp(smoke, palette, 0.18f)
    }
    val stripeColor = remember(palette) {
        if (palette == Color.Unspecified) Color(0xFF3A3A42) else lerp(palette, Color(0xFF17171B), 0.22f)
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val artAngle = remember { { 0f } }

    BoxWithConstraints(modifier) {
        val geometry = with(density) {
            CassetteGeometry(Size(maxWidth.toPx(), maxHeight.toPx()), mountTopInset, landscape, maxDiscBottom, wholeTape)
        }
        // Shadow under the tape: tight when seated, softer and lower while it is lifted.
        Box(Modifier.fillMaxSize().drawWithCache {
            val g = CassetteGeometry(size, mountTopInset, landscape, maxDiscBottom, wholeTape)
            onDrawBehind {
                val elev = dropElevation().coerceIn(0f, 1f)
                val spread = g.width * (0.008f + 0.03f * elev)
                drawRoundRect(
                    Color.Black.copy(alpha = 0.45f - 0.15f * elev),
                    topLeft = Offset(g.left - spread * 0.5f, g.top + g.height * (0.012f + 0.04f * elev)),
                    size = Size(g.width + spread, g.height + spread),
                    cornerRadius = CornerRadius(g.corner * 1.4f),
                )
            }
        })
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val elev = dropElevation().coerceIn(0f, 1f)
                if (elev > 0.0005f) {
                    translationY = -elev * 30.dp.toPx()
                    val s = 1f + elev * 0.04f
                    scaleX = s
                    scaleY = s
                }
            },
        ) {
            Box(Modifier.fillMaxSize().drawWithCache {
                val g = CassetteGeometry(size, mountTopInset, landscape, maxDiscBottom, wholeTape)
                val sheen = Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.07f),
                    0.45f to Color.Transparent,
                    1f to Color.White.copy(alpha = 0.03f),
                    start = Offset(g.left, g.top),
                    end = Offset(g.left + g.width, g.top + g.height),
                )
                val labelColor = lerp(shellBase, Color.White, 0.09f)
                val windowShape = RoundRect(g.window, CornerRadius(g.window.height / 2f))
                val windowClip = Path().apply { addRoundRect(windowShape) }
                val glare = Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.10f),
                    0.35f to Color.Transparent,
                    start = g.window.topLeft,
                    end = Offset(g.window.left + g.window.width * 0.6f, g.window.bottom),
                )
                val headPlate = g.headPlate
                val edge = 1.dp.toPx()
                onDrawBehind {
                    val corner = CornerRadius(g.corner)
                    drawRoundRect(shellBase, g.shell.topLeft, g.shell.size, corner)
                    drawRoundRect(Color.White.copy(alpha = 0.08f), g.shell.topLeft, g.shell.size, corner, style = Stroke(edge))
                    drawRoundRect(labelColor, g.label.topLeft, g.label.size, CornerRadius(g.corner * 0.6f))
                    drawRoundRect(stripeColor, g.stripe.topLeft, g.stripe.size, CornerRadius(g.corner * 0.6f))
                    drawRect(stripeColor, Offset(g.stripe.left, g.stripe.center.y), Size(g.stripe.width, g.stripe.height / 2f))
                    // Window: the reels show through dark tinted plastic.
                    val pill = CornerRadius(g.window.height / 2f)
                    drawRoundRect(Color(0xFF0A0A0C), g.window.topLeft, g.window.size, pill)
                    val (leftPack, rightPack) = g.packRadii(shown())
                    clipPath(windowClip) {
                        drawReel(g.leftReel, leftPack, g.hubRadius, angles.left)
                        drawReel(g.rightReel, rightPack, g.hubRadius, angles.right)
                    }
                    drawPath(windowClip, glare)
                    drawRoundRect(Color.White.copy(alpha = 0.12f), g.window.topLeft, g.window.size, pill, style = Stroke(edge))
                    // Head plate, capstan holes and the tape running across the bottom.
                    drawPath(headPlate, lerp(shellBase, Color.Black, 0.25f))
                    drawCircle(hubDark, g.width * 0.022f, Offset(g.x(0.315f), g.y(0.86f)))
                    drawCircle(hubDark, g.width * 0.022f, Offset(g.x(0.685f), g.y(0.86f)))
                    drawRect(hubDark, Offset(g.x(0.47f), g.y(0.84f)), Size(g.width * 0.06f, g.height * 0.04f))
                    drawLine(tapeBrown, Offset(g.x(0.23f), g.y(0.955f)), Offset(g.x(0.77f), g.y(0.955f)), strokeWidth = g.height * 0.018f)
                    for ((fx, fy) in SCREWS) drawScrew(Offset(g.x(fx), g.y(fy)), g.width * 0.012f)
                    drawRoundRect(sheen, g.shell.topLeft, g.shell.size, corner)
                }
            })
            val art = geometry.art
            val text = geometry.text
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
                        .graphicsLayer { alpha = coverAlpha() },
                ) {
                    LayoutArtwork(artwork, Modifier.fillMaxSize().clip(RoundedCornerShape(art.width.toDp() * 0.12f)))
                }
                Column(
                    Modifier
                        .offset(x = text.left.toDp(), y = text.top.toDp())
                        .wrapContentSize(Alignment.TopStart, unbounded = true)
                        .requiredSize(text.width.toDp(), text.height.toDp()),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                ) {
                    val titleSize = (text.height * 0.24f).toDp().toSp()
                    Text(
                        song.title,
                        color = Color.White,
                        fontSize = titleSize,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        song.artist,
                        color = Color.White.copy(alpha = 0.66f),
                        fontSize = (text.height * 0.18f).toDp().toSp(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

// Four corner screws and the one between the reels, as fractions of the tape.
private val SCREWS = listOf(
    0.045f to 0.07f,
    0.955f to 0.07f,
    0.045f to 0.93f,
    0.955f to 0.93f,
    0.5f to 0.78f,
)

private fun DrawScope.drawScrew(at: Offset, radius: Float) {
    drawCircle(Color(0xFF4A4A52), radius, at)
    drawLine(Color(0xFF1A1A1E), at - Offset(radius * 0.7f, 0f), at + Offset(radius * 0.7f, 0f), strokeWidth = radius * 0.35f)
    drawLine(Color(0xFF1A1A1E), at - Offset(0f, radius * 0.7f), at + Offset(0f, radius * 0.7f), strokeWidth = radius * 0.35f)
}

private fun DrawScope.drawReel(center: Offset, pack: Float, hub: Float, angle: Float) {
    // Wound tape, with a faint edge so the pack reads as a disc of tape.
    if (pack > hub * 1.01f) {
        drawCircle(tapeBrown, pack, center)
        // Faint winding rings between the hub and the edge of the pack.
        val ring = Stroke(maxOf(1f, hub * 0.025f))
        var r = hub * 1.25f
        while (r < pack * 0.97f) {
            drawCircle(tapeRing.copy(alpha = 0.55f), r, center, style = ring)
            r += hub * 0.22f
        }
        drawCircle(Color.White.copy(alpha = 0.18f), pack, center, style = Stroke(pack * 0.02f))
    }
    // Hub with six drive teeth; the teeth make the turning visible.
    drawCircle(hubLight, hub, center)
    drawCircle(hubDark, hub * 0.56f, center)
    rotate(angle, center) {
        for (i in 0 until 6) {
            rotate(i * 60f, center) {
                drawRect(
                    hubLight,
                    topLeft = Offset(center.x - hub * 0.08f, center.y - hub * 0.56f),
                    size = Size(hub * 0.16f, hub * 0.2f),
                )
            }
        }
    }
    drawCircle(Color.Black.copy(alpha = 0.18f), hub, center, style = Stroke(hub * 0.06f))
}

/**
 * The Cassette layout's stand-in for [VinylTonearm]: dragging sideways across the tape window
 * fast-forwards or rewinds, with the time shown on the label, and the tape counts as "seated"
 * (so its reels may turn) once the track-change animation has landed it.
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
        label = "cassetteSeekTime",
    )
    val measurer = rememberTextMeasurer()
    val timeStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    val gesture = Modifier.seekArtwork(
        shown, onScrub, onFinish, onCancel, claimDown = true,
        accepts = { bounds, down, tolerance, _ ->
            CassetteGeometry(bounds, mountTopInset, landscape, maxDiscBottom, wholeTape).window.inflate(tolerance).contains(down)
        },
        along = { _, _, delta -> abs(delta.x) >= abs(delta.y) },
        fraction = { bounds, down, current, initial ->
            val g = CassetteGeometry(bounds, mountTopInset, landscape, maxDiscBottom, wholeTape)
            initial + (current.x - down.x) / (g.window.width * 2.2f).coerceAtLeast(1f)
        },
        onDragging = { seeking = it; onSeeking(it) },
    )
    Box(modifier.then(gesture).drawWithCache {
        val g = CassetteGeometry(size, mountTopInset, landscape, maxDiscBottom, wholeTape)
        onDrawBehind {
            if (timeAlpha <= 0.01f || durationMs <= 0L) return@onDrawBehind
            val label = measurer.measure(formatTime((durationMs * shown()).toLong()), timeStyle)
            val at = g.timeAnchor - Offset(label.size.width / 2f, label.size.height / 2f)
            drawText(label, Color.White.copy(alpha = timeAlpha), topLeft = at)
        }
    })
}
