/*
 * Vinyl (black) skin concept inspired by Mochy Music by @realidkroo
 * (https://github.com/realidkroo/Mochy-Music, GPL-3.0).
 * Licensed under the GNU General Public License v3.0 (see LICENSE and NOTICE).
 */
package com.music.bitchord.ui.player.layouts.vinyl

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.data.settings.VinylAppearance
import com.music.bitchord.data.settings.VinylFinish
import com.music.bitchord.ui.player.LocalPlayerAccent
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.layouts.common.LayoutArtwork
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Keep the latest phases on the UI thread when the player leaves composition for Appearance.
private val lastRecordPhases = object : LinkedHashMap<String, Float>(8, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Float>?): Boolean = size > 8
}

@Composable
internal fun VinylArtwork(
    artwork: Any?,
    isPlaying: Boolean,
    shown: () -> Float,
    modifier: Modifier,
    onScrub: ((Float) -> Unit)? = null,
    onFinish: () -> Unit = {},
    onCancel: () -> Unit = {},
    trackKey: String = "",
    palette: Color = LocalPlayerAccent.current,
    appearance: VinylAppearance? = null,
    moving: () -> Float = { 0f },
    showArm: Boolean = true,
    landscape: Boolean = false,
    wholeDisc: Boolean = landscape,
) {
    val saved by PlayerSettings.vinylAppearance.collectAsStateWithLifecycle()
    val style = appearance ?: saved
    val reduced by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
    val blurReduced by PlayerSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    var seeking by remember { mutableStateOf(false) }
    Box(modifier) {
        VinylDisc(
            artwork, trackKey, style, palette, isPlaying && !reduced, shown, { seeking }, Modifier.fillMaxSize(),
            landscape = landscape,
            wholeDisc = wholeDisc,
        )
        if (showArm) {
            VinylTonearm(
                shown, onScrub, onFinish, onCancel, { seeking = it }, reduced, blurReduced, moving,
                Modifier.fillMaxSize(),
                landscape = landscape,
                wholeDisc = wholeDisc,
            )
        }
    }
}

private const val VINYL_SPIN_DEG_PER_SEC = 28f

@Composable
internal fun VinylDisc(
    artwork: Any?,
    trackKey: String,
    style: VinylAppearance,
    palette: Color,
    spin: Boolean,
    shown: () -> Float,
    seeking: () -> Boolean,
    modifier: Modifier,
    albumKey: String = trackKey,
    labelPlacement: ((LayoutCoordinates, () -> Float) -> Unit)? = null,
    coastOnPause: Boolean = false,
    coverAlpha: () -> Float = { 1f },
    mountTopInset: Int = 0,
    maxDiscBottom: Float? = null,
    landscape: Boolean = false,
    dropElevation: () -> Float = { 0f },
    wholeDisc: Boolean = false,
) {
    var rotation by remember(trackKey) { mutableFloatStateOf(lastRecordPhases[trackKey] ?: 0f) }
    val foreground = com.music.bitchord.ui.rememberIsForeground()
    val coverAngle: () -> Float = remember(trackKey) { { rotation } }
    val spinRate = remember(trackKey) { Animatable(if (spin) VINYL_SPIN_DEG_PER_SEC else 0f) }
    DisposableEffect(trackKey) {
        onDispose { lastRecordPhases[trackKey] = rotation }
    }
    LaunchedEffect(spin, coastOnPause, foreground, trackKey) {
        when {
            spin && foreground -> spinRate.animateTo(VINYL_SPIN_DEG_PER_SEC, tween(260, easing = FastOutSlowInEasing))
            spin -> spinRate.snapTo(VINYL_SPIN_DEG_PER_SEC)
            foreground && coastOnPause -> spinRate.animateTo(0f, tween(230))
            else -> spinRate.snapTo(0f)
        }
    }
    LaunchedEffect(spin, coastOnPause, foreground, trackKey) {
        if (!foreground || (!spin && !coastOnPause)) return@LaunchedEffect
        var previousFrame = withInfiniteAnimationFrameNanos { it }
        while (spin || spinRate.value > 0f) {
            val frame = withInfiniteAnimationFrameNanos { it }
            val seconds = ((frame - previousFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
            previousFrame = frame
            rotation = (rotation + spinRate.value * seconds) % 360f
        }
    }
    val picture = style.finish == VinylFinish.PICTURE_DISC
    val staticPlatter = style.finish.isRadiallySymmetric()
    val colors = resolveVinylColors(style, palette)
    val base = colors.base
    val tint = colors.tint
    val darkTint = colors.darkTint
    val accentColor = colors.accent
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Lock the pattern seed per track so async metadata backfills never regenerate the wax pattern.
    val stableSeed = remember(trackKey) { albumKey }

    // Flatten textured/patterned wax into a single 640x640 ImageBitmap off the UI thread so
    // rotating a textured vinyl draws 1 single GPU quad (zero vector DisplayList replay!).
    val waxKey = remember(style.finish, stableSeed, base, tint, darkTint, accentColor, picture && artwork != null) {
        if (staticPlatter || (picture && artwork != null)) null else WaxBitmapKey(
            finish = style.finish,
            albumKey = stableSeed,
            baseValue = base.value,
            tintValue = tint.value,
            darkTintValue = darkTint.value,
            accentValue = accentColor.value,
            hasArtwork = picture && artwork != null,
        )
    }
    val cachedNow = waxKey?.let { getCachedWaxBitmap(it) }
    var bakedWax by remember(trackKey) { mutableStateOf(cachedNow) }
    if (cachedNow != null && bakedWax !== cachedNow) {
        bakedWax = cachedNow
    }
    LaunchedEffect(waxKey) {
        val key = waxKey ?: return@LaunchedEffect
        val existing = getCachedWaxBitmap(key)
        if (existing != null) {
            bakedWax = existing
            return@LaunchedEffect
        }
        bakedWax = withContext(Dispatchers.Default) {
            bakeVinylWaxBitmap(key, base, tint, darkTint, accentColor)
        }
    }

    BoxWithConstraints(modifier) {
        val geometry = with(density) {
            RecordGeometry(Size(maxWidth.toPx(), maxHeight.toPx()), mountTopInset, maxDiscBottom, landscape, wholeDisc)
        }
        val radius = with(density) { geometry.radius.toDp() }
        val left = with(density) { (geometry.center.x - geometry.radius).toDp() }
        val top = with(density) { (geometry.center.y - geometry.radius).toDp() }
        val at = Modifier.offset(x = left, y = top)
            .wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(radius * 2)
        val label = radius * 0.516f
        // Soft drop shadow behind the disc: dynamically softens, widens, and offsets while the
        // vinyl is dropping down onto the platter, then tightens right underneath as it lands.
        Box(Modifier.fillMaxSize().drawWithCache {
            val g = RecordGeometry(size, mountTopInset, maxDiscBottom, landscape, wholeDisc)
            val baseShadowAt = g.center + Offset(g.radius * 0.024f, g.radius * 0.057f)
            val baseOuter = (g.radius * 1.16f).coerceAtLeast(1f)
            val restShadow = Brush.radialGradient(
                0.84f to Color.Black.copy(alpha = 0.70f),
                0.93f to Color.Black.copy(alpha = 0.19f), 1f to Color.Transparent,
                center = baseShadowAt, radius = baseOuter,
            )
            onDrawBehind {
                if (g.radius <= 0f) return@onDrawBehind
                val elev = dropElevation().coerceIn(0f, 1f)
                if (elev <= 0.001f) {
                    drawCircle(restShadow, baseOuter, baseShadowAt)
                } else {
                    val shiftX = g.radius * 0.042f * elev
                    val shiftY = g.radius * 0.075f * elev
                    val scaleFactor = 1f + 0.09f * elev
                    val shadowAlpha = (1f - 0.32f * elev).coerceIn(0.45f, 1f)
                    translate(shiftX, shiftY) {
                        scale(scaleFactor, scaleFactor, pivot = baseShadowAt) {
                            drawCircle(restShadow, baseOuter, baseShadowAt, alpha = shadowAlpha)
                        }
                    }
                }
            }
        })
        // Single unbounded disc-sized container (2*radius x 2*radius) holds the drop-in transform
        // directly (always 100% solid alpha so the drop shadow behind it never bleeds through).
        Box(
            at.graphicsLayer {
                val elev = dropElevation().coerceIn(0f, 1f)
                if (elev > 0.0005f) {
                    translationY = -elev * 36.dp.toPx()
                    val s = 1f + elev * 0.05f
                    scaleX = s
                    scaleY = s
                }
            },
        ) {
            val pictureCover = picture && artwork != null
            if (pictureCover) {
                Box(
                    Modifier.fillMaxSize().then(
                        if (labelPlacement == null) Modifier else Modifier.onGloballyPositioned {
                            labelPlacement(it, coverAngle)
                        },
                    ),
                ) {
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        rotationZ = rotation
                        alpha = coverAlpha()
                    }) {
                        LayoutArtwork(artwork, Modifier.fillMaxSize().clip(CircleShape))
                    }
                }
            }
            if (staticPlatter) {
                // Radially symmetric finishes: wax + grooves flattened into ONE static Offscreen layer.
                Box(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                    Box(Modifier.fillMaxSize().drawWithCache {
                        val r = size.minDimension / 2f
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val cache = buildVinylWaxCache(style.finish, stableSeed, r, center, base, tint, darkTint, accentColor)
                        val grooveCache = buildGrooveOverlayCache(center, r.coerceAtLeast(1f), 1.2.dp.toPx(), 2.2.dp.toPx())
                        val gapStrokePx = 1.dp.toPx()
                        val sheenStrokePx = 1.3.dp.toPx()
                        val finish = style.finish
                        val hasArt = artwork != null
                        val discClip = Path().apply {
                            if (r > 0f) addOval(Rect(center - Offset(r, r), Size(r * 2f, r * 2f)))
                        }
                        onDrawBehind {
                            if (r <= 0f) return@onDrawBehind
                            clipPath(discClip) {
                                drawVinylWax(finish, r, center, base, tint, darkTint, accentColor, hasArt, cache)
                            }
                            drawGrooveOverlay(center, r, false, grooveCache, gapStrokePx, sheenStrokePx)
                        }
                    })
                }
            } else {
                // Patterned/textured finishes: rotate ONE flat 640x640 ImageBitmap quad!
                if (!pictureCover) {
                    Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = rotation }) {
                        Canvas(Modifier.fillMaxSize()) {
                            val bmp = bakedWax
                            if (bmp != null) {
                                drawImage(
                                    image = bmp,
                                    dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)),
                                )
                            } else {
                                val r = size.minDimension / 2f
                                if (r > 0f) drawCircle(base, r, Offset(size.width / 2f, size.height / 2f))
                            }
                        }
                    }
                }
                // Static grooves in ONE disc-sized Offscreen layer above the rotating flat wax image.
                Box(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                    Box(Modifier.fillMaxSize().drawWithCache {
                        val r = size.minDimension / 2f
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val grooveCache = buildGrooveOverlayCache(center, r.coerceAtLeast(1f), 1.2.dp.toPx(), 2.2.dp.toPx())
                        val gapStrokePx = 1.dp.toPx()
                        val sheenStrokePx = 1.3.dp.toPx()
                        val isPicture = pictureCover
                        onDrawBehind {
                            if (r <= 0f) return@onDrawBehind
                            drawGrooveOverlay(center, r, isPicture, grooveCache, gapStrokePx, sheenStrokePx)
                        }
                    })
                }
            }
            if (!pictureCover) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(label * 2)
                        .then(
                            if (labelPlacement == null) Modifier else Modifier.onGloballyPositioned {
                                labelPlacement(it, coverAngle)
                            },
                        ),
                ) {
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        rotationZ = rotation
                        alpha = coverAlpha()
                    }) {
                        LayoutArtwork(artwork, Modifier.fillMaxSize().clip(CircleShape))
                    }
                    Canvas(Modifier.fillMaxSize()) {
                        val lr = size.minDimension / 2f
                        val lc = Offset(size.width / 2f, size.height / 2f)
                        drawCircle(Color.Black.copy(alpha = 0.28f), lr - 0.8f, lc, style = Stroke(1.6f))
                        drawCircle(Color.White.copy(alpha = 0.14f), lr * 0.94f, lc, style = Stroke(1f))
                    }
                }
            }
        }
        // Lightweight dynamic needle-tip highlight arc (decoupled from the static groove layer so
        // 500ms progress ticks never invalidate or redraw the vinyl grooves).
        Box(Modifier.fillMaxSize().drawWithCache {
            val g = RecordGeometry(size, mountTopInset, maxDiscBottom, landscape, wholeDisc)
            val c = g.center
            val idleLight = Brush.sweepGradient(
                0f to Color.Transparent, 0.034f to Color.White.copy(alpha = 0.16f),
                0.073f to Color.Transparent, 1f to Color.Transparent, center = c,
            )
            val seekingLight = Brush.sweepGradient(
                0f to Color.Transparent, 0.034f to Color.White.copy(alpha = 0.43f),
                0.073f to Color.Transparent, 1f to Color.Transparent, center = c,
            )
            val idleStroke = Stroke(1.dp.toPx())
            val seekingStroke = Stroke(2.dp.toPx())
            onDrawBehind {
                if (g.radius <= 0f) return@onDrawBehind
                if (dropElevation() > 0.05f) return@onDrawBehind
                val p = shown().coerceIn(0f, 1f)
                val tip = g.tip(p)
                val activeRadius = (tip - c).getDistance()
                val tipAngle = degrees(atan2(tip.y - c.y, tip.x - c.x))
                val isSeeking = seeking()
                val light = if (isSeeking) seekingLight else idleLight
                rotate(tipAngle - 12f, c) {
                    drawArc(light, 0f, 26f, false, c - Offset(activeRadius, activeRadius),
                        Size(activeRadius * 2, activeRadius * 2), style = if (isSeeking) seekingStroke else idleStroke)
                }
            }
        })
    }
}

/** Mini circular vinyl preview used in the revamped Vinyl Appearance Studio. */
@Composable
internal fun VinylFinishSwatch(
    appearance: VinylAppearance,
    palette: Color,
    artwork: Any?,
    modifier: Modifier = Modifier,
) {
    val colors = resolveVinylColors(appearance, palette)
    val picture = appearance.finish == VinylFinish.PICTURE_DISC && artwork != null
    Box(modifier.graphicsLayer { shape = CircleShape; clip = true }, contentAlignment = Alignment.Center) {
        if (picture) {
            LayoutArtwork(artwork, Modifier.fillMaxSize())
        }
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            if (r <= 0f) return@Canvas
            val wax = buildVinylWaxCache(
                appearance.finish,
                "swatch",
                r,
                c,
                colors.base,
                colors.tint,
                colors.darkTint,
                colors.accent,
            )
            drawVinylWax(appearance.finish, r, c, colors.base, colors.tint, colors.darkTint, colors.accent, picture, wax)
            val grooves = buildGrooveOverlayCache(c, r, 1.8f, 3.5f)
            drawGrooveOverlay(c, r, picture, grooves)
            if (!picture) {
                val labelR = r * 0.42f
                drawCircle(lerp(palette, Color(0xFF2B2D33), 0.35f), labelR, c)
                drawCircle(Color.Black.copy(alpha = 0.3f), labelR, c, style = Stroke(1f))
            }
        }
    }
}
