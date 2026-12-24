package com.music.bitchord.ui.player.layouts.speaker

import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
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
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.data.settings.SpeakerAppearance
import com.music.bitchord.ui.player.PlayerPlatform
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.layouts.common.LayoutArtwork
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor

// Length of the song change: the screen goes dark, the cone draws in, then the new song lands with a kick.
internal const val SWAP_MS = 820f

private const val MAX_SWAP_STEP_MS = 34f

/** The longest a song change waits for smooth frames before it starts anyway. */
private const val MAX_SWAP_WAIT_NS = 250_000_000L

// After this long without hearing the music, the cone falls back to the steady beat. Shorter gaps are only the audio
// that was already queued when the player opened, or a seek; a made-up beat there would fight the real one.
private const val UNHEARD_NS = 3_000_000_000L

private const val JOLT_NS = 90_000_000f

/**
 * The Speaker layout's driver, drawn in place of [VinylDisc] with the same contract. While [spin] is on, the cone
 * kicks with the bass of what is playing (or a steady beat when that can't be heard). The cover shows on a small
 * screen in its centre. When it becomes the [current] speaker on a song change ([dropElevation] raised), that
 * screen switches off, the cone draws in, and the new song lands with a kick as the screen comes back on.
 */
@Composable
internal fun SpeakerDriver(
    artwork: Any?,
    trackKey: String,
    palette: Color,
    spin: Boolean,
    modifier: Modifier,
    labelPlacement: ((LayoutCoordinates, () -> Float) -> Unit)?,
    coverAlpha: () -> Float,
    mountTopInset: Int,
    maxDiscBottom: Float?,
    landscape: Boolean,
    dropElevation: () -> Float,
    whole: Boolean,
    current: Boolean,
    /** A look to show instead of the saved one (the appearance page's preview, and Android TV). */
    appearance: SpeakerAppearance? = null,
    /** Centre the speaker in its box (the appearance page's preview). */
    centered: Boolean = false,
    /** The colour the background is showing, so the speaker changes with it. Null: [palette] as it is. */
    tone: (() -> Color)? = null,
) {
    val savedLook by PlayerSettings.speakerAppearance.collectAsStateWithLifecycle()
    val reduced by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
    val look = appearance ?: savedLook
    val foreground = com.music.bitchord.ui.rememberIsForeground()
    // Read while drawing, so a colour change redraws the speaker without recomposing it.
    val latestPalette by rememberUpdatedState(palette)
    val latestTone by rememberUpdatedState(tone)
    val shownTone: () -> Color = { latestTone?.invoke() ?: latestPalette }
    val shownColors = remember(look) { derivedStateOf { speakerColors(look, shownTone()) } }
    val motion = remember(trackKey) { SpeakerMotion() }
    // The old song's cover, shown switching off; decided when this one becomes the current speaker.
    val swapFrom = remember(trackKey, current) {
        val memory = SpeakerDeckMemory
        if (current && !reduced && memory.trackKey != null && memory.trackKey != trackKey && dropElevation() > 0.3f) {
            SwapStart(memory.artwork)
        } else {
            null
        }
    }
    val swapT = remember(trackKey, current) { mutableFloatStateOf(if (swapFrom != null) 0f else 1f) }
    val swapping by remember(trackKey, current) { derivedStateOf { swapT.floatValue < 1f } }
    val oldScreenOn by remember(trackKey, current) { derivedStateOf { swapT.floatValue < SpeakerSwap.OFF } }
    val latestSpin by rememberUpdatedState(spin)

    if (current && !centered) {
        DisposableEffect(Unit) {
            speakerColorHold.enter()
            onDispose { speakerColorHold.leave() }
        }
    }
    LaunchedEffect(trackKey, current, swapFrom) {
        if (swapFrom == null) {
            if (current && !centered) speakerColorHold.show(trackKey)
            return@LaunchedEffect
        }
        motion.poke.intValue++
        // A song change can stall the first frames while the new track loads. Give them a moment to flow again, but no
        // longer than that: the title has already changed, and the cover must not trail behind it.
        var last = withFrameNanos { it }
        val waitUntil = last + MAX_SWAP_WAIT_NS
        var smooth = 0
        while (smooth < 3 && last < waitUntil) {
            val now = withFrameNanos { it }
            smooth = if (now - last < 50_000_000L) smooth + 1 else 0
            last = now
        }
        var t = 0f
        var landed = false
        try {
            while (t < 1f) {
                val now = withFrameNanos { it }
                val stepMs = ((now - last) / 1_000_000f).coerceIn(0f, MAX_SWAP_STEP_MS)
                last = now
                t = (t + stepMs / SWAP_MS).coerceAtMost(1f)
                swapT.floatValue = t
                SpeakerStage.glow.floatValue = SpeakerSwap(t).glow
                // The screen is coming back on: the new song's colours come in with it.
                if (t >= SpeakerSwap.ON_FROM) speakerColorHold.show(trackKey)
                if (!landed && t >= SpeakerSwap.LANDS) {
                    landed = true
                    motion.spring.kick(SpeakerSwap.KICK)
                    motion.joltStart = now
                    motion.ripples.emit(now, 1f)
                    motion.ripples.emit(now + 90_000_000L, 0.8f)
                }
            }
        } finally {
            swapT.floatValue = 1f
            SpeakerStage.glow.floatValue = 1f
        }
    }

    val motionAllowed = look.moveWithMusic && !reduced
    val listening = spin && motionAllowed && current && foreground
    if (listening) {
        DisposableEffect(Unit) {
            PlayerPlatform.host.setVisualizerActive(true)
            onDispose { PlayerPlatform.host.setVisualizerActive(false) }
        }
    }
    // The cone's clock. It runs while the music moves the cone, and wakes for a song change or a tap; once the cone
    // has rung out and nothing else is going on, it stops.
    LaunchedEffect(spin, motionAllowed, reduced, foreground, current, trackKey, motion.poke.intValue) {
        if (!foreground || reduced) {
            motion.spring.reset()
            motion.follower.reset()
            motion.excursion.floatValue = 0f
            motion.screen.floatValue = 0f
            if (current) SpeakerStage.jolt.floatValue = 0f
            return@LaunchedEffect
        }
        var previous = withInfiniteAnimationFrameNanos { it }
        var lastHeard = previous
        var seconds = 0f
        try {
            while (true) {
                val now = withInfiniteAnimationFrameNanos { it }
                val dt = ((now - previous) / 1e9f).coerceIn(0f, 0.05f)
                previous = now
                seconds += dt
                val swap = SpeakerSwap(swapT.floatValue)
                val playing = latestSpin && motionAllowed
                var rest = swap.anticipation
                if (playing) rest += speakerBreath(seconds) * swap.powerDown
                if (playing && swap.powerDown > 0.5f) {
                    val bass = if (current) PlayerPlatform.host.readVisualizerBass() else -1f
                    val kick = if (bass >= 0f) {
                        lastHeard = now
                        val k = motion.beat.feed(bass, dt)
                        rest += motion.beat.sway * swap.powerDown
                        k
                    } else if (now - lastHeard > UNHEARD_NS && speakerFallbackBeat(seconds - dt, seconds)) {
                        speakerFallbackKick(seconds)
                    } else 0f
                    if (kick > 0f) {
                        motion.spring.kick(kick * swap.powerDown)
                        if (kick >= 0.6f) motion.ripples.emit(now, kick)
                    }
                }
                motion.spring.step(dt, rest)
                motion.follower.step(dt, motion.spring.pos)
                motion.show()
                val jolt = if (motion.joltStart == 0L) 0f else exp(-(now - motion.joltStart) / JOLT_NS).let { if (it < 0.01f) 0f else it }
                if (current) SpeakerStage.jolt.floatValue = jolt
                val ringing = motion.ripples.alive(now)
                if (ringing) motion.rippleTick.longValue = now
                if (!playing && motion.spring.settled && motion.follower.settled && !ringing && jolt == 0f && swapT.floatValue >= 1f) {
                    motion.excursion.floatValue = 0f
                    motion.screen.floatValue = 0f
                    break
                }
            }
        } finally {
            // Leaving mid-kick must not leave the cabinet (and the arc drawn over it) out of place.
            if (current) SpeakerStage.jolt.floatValue = 0f
        }
    }

    // Taps on the cone come from the seek arc's layer above it; only the speaker on show answers them.
    LaunchedEffect(current, reduced, motion) {
        if (!current) return@LaunchedEffect
        var first = true
        snapshotFlow { SpeakerStage.punch.value }.collect { punch ->
            if (first) {
                first = false
                return@collect
            }
            if (punch == null) return@collect
            if (reduced) {
                motion.flash.snapTo(1f)
                motion.flash.animateTo(0f, tween(150))
                return@collect
            }
            val now = withFrameNanos { it }
            motion.spring.kick(1.2f * punch.strength)
            motion.ripples.emit(now, punch.strength, punch.x, punch.y)
            motion.rippleTick.longValue = now
            motion.poke.intValue++
        }
    }

    if (current && !swapping) SideEffect {
        SpeakerDeckMemory.trackKey = trackKey
        SpeakerDeckMemory.artwork = artwork
    }

    val excursion: () -> Float = { motion.excursion.floatValue }
    val screenPush: () -> Float = { motion.screen.floatValue }
    val jolted: () -> Float = { if (current) SpeakerStage.jolt.floatValue else 0f }
    val density = LocalDensity.current
    val glowColor: () -> Color = { lerp(shownTone().takeUnless { it == Color.Unspecified } ?: Color.White, Color.White, 0.25f) }
    BoxWithConstraints(modifier) {
        val area = with(density) { Size(maxWidth.toPx(), maxHeight.toPx()) }
        // The same object until the layout changes, so the pictures below are not drawn again for nothing.
        val g = remember(area, mountTopInset, maxDiscBottom, landscape, whole, centered, look.fullSpeaker) {
            SpeakerGeometry(area, mountTopInset, maxDiscBottom, landscape, whole, centered, look.fullSpeaker)
        }
        SideEffect {
            motion.coneRadius = g.coneRadius
            motion.capRadius = g.capRadius
        }
        fun joltLayer(pivot: Offset) = Modifier.graphicsLayer {
            val j = jolted()
            if (j > 0f && size.width > 0f && size.height > 0f) {
                transformOrigin = TransformOrigin(pivot.x / size.width, pivot.y / size.height)
                scaleX = 1f + 0.012f * j
                scaleY = 1f + 0.012f * j
                translationY = 2.dp.toPx() * j
            } else {
                scaleX = 1f
                scaleY = 1f
                translationY = 0f
            }
        }
        if (g.radius > 0f) {
            if (!centered) {
                Box(
                    Modifier.fillMaxSize().then(joltLayer(g.center)).drawWithCache {
                        val shadow = speakerShadow(g)
                        onDrawBehind { drawCircle(shadow, g.radius * 1.22f, g.center + Offset(g.radius * 0.06f, g.radius * 0.24f)) }
                    },
                )
            }
            // Kept as a picture, with a pixel to spare for its soft edge: it is a lot to draw and it never moves.
            val left = floor(g.center.x - g.radius).toInt() - 1
            val top = floor(g.center.y - g.radius).toInt() - 1
            val middle = g.center - Offset(left.toFloat(), top.toFloat())
            Box(
                Modifier
                    .squareAt(left, top, ceil(g.radius * 2f).toInt() + 3)
                    .then(joltLayer(middle))
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithCache {
                        val grain = SpeakerGrain.brush()
                        onDrawBehind { drawSpeakerFrame(g, middle, shownColors.value, grain) }
                    },
            )
        }
        Box(
            Modifier.fillMaxSize().then(joltLayer(g.center)).drawWithCache {
                val frame = SpeakerGeometry(size, mountTopInset, maxDiscBottom, landscape, whole, centered, look.fullSpeaker)
                val light = SurroundLight(frame.center)
                val grain = SpeakerGrain.brush()
                onDrawBehind {
                    if (frame.radius <= 0f) return@onDrawBehind
                    val glow = SpeakerStage.glow.floatValue.takeIf { current } ?: 1f
                    drawSpeakerSurround(frame, shownColors.value, light, grain, excursion(), glow)
                }
            },
        )
        if (g.radius > 0f && g.capRadius >= 1f) {
            val coneR = with(density) { g.coneRadius.toDp() }
            val capR = with(density) { g.capRadius.toDp() }
            val coneLeft = with(density) { (g.center.x - g.coneRadius).toDp() }
            val coneTop = with(density) { (g.center.y - g.coneRadius).toDp() }
            Box(
                Modifier
                    .offset(x = coneLeft, y = coneTop)
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .requiredSize(coneR * 2)
                    .graphicsLayer {
                        val s = (1f + CONE_TRAVEL * excursion()) * (1f + 0.012f * jolted())
                        scaleX = s
                        scaleY = s
                        translationY = 2.dp.toPx() * jolted()
                    },
            ) {
                // Kept as a picture that the layer above stretches, so its ridges and finish are not drawn again as it moves.
                Box(
                    Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
                        if (size.minDimension <= 0f) return@drawWithCache onDrawBehind {}
                        val texture = ConeTexture(size, look.finish, density.density)
                        val grain = SpeakerGrain.brush()
                        onDrawBehind { drawSpeakerCone(texture, shownColors.value, look.finish, grain, density.density) }
                    },
                )
                // Rings of air across the cone, and a little more light on it as it pushes out.
                Box(
                    Modifier.fillMaxSize().drawWithCache {
                        if (size.minDimension <= 0f) return@drawWithCache onDrawBehind {}
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val rc = size.minDimension / 2f
                        val cap = rc * SPEAKER_CAP_FRACTION / SPEAKER_CONE_FRACTION * BEZEL
                        val clip = Path().apply { addOval(Rect(c, rc)) }
                        val sheen = lobes(c, floatArrayOf(LIGHT - 5f, AWAY - 5f), 0.16f)
                        // Drawn in, the cone is deeper, so it darkens toward its centre and along its edge.
                        val depth = Brush.radialGradient(
                            cap / rc to Color.Black, 0.8f to Color.Black.copy(alpha = 0.25f), 1f to Color.Black.copy(alpha = 0.6f),
                            center = c, radius = rc,
                        )
                        onDrawBehind {
                            val push = excursion()
                            if (push > 0.02f) drawCircle(sheen, rc, c, alpha = push.coerceAtMost(1f))
                            if (push < -0.02f) drawCircle(depth, rc, c, alpha = (-0.7f * push).coerceAtMost(0.5f))
                            val now = motion.rippleTick.longValue
                            val ripples = motion.ripples
                            if (now == 0L || !ripples.alive(now)) return@onDrawBehind
                            for (i in ripples.start.indices) {
                                val start = ripples.start[i]
                                if (start == 0L) continue
                                val age = (now - start).toFloat() / RIPPLE_NS
                                if (age < 0f || age >= 1f) continue
                                if (ripples.x[i] == 0f && ripples.y[i] == 0f) {
                                    // Ends just inside the rim, so it needs no clip.
                                    drawRipple(c, cap + (rc - cap - 3.dp.toPx()) * age, age, ripples.strength[i])
                                } else {
                                    val at = c + Offset(ripples.x[i], ripples.y[i]) * rc
                                    clipPath(clip) { drawRipple(at, 4.dp.toPx() + rc * 0.8f * age, age, ripples.strength[i]) }
                                }
                            }
                        }
                    },
                )
                // The screen in the centre: bezel and glow, the cover, then the glass.
                val screenLift: Modifier = Modifier.graphicsLayer {
                    // Inside the cone's own layer: take the cone's scale out and put the screen's, a moment behind, in.
                    val s = (1f + (CONE_TRAVEL + SCREEN_TRAVEL) * screenPush()) / (1f + CONE_TRAVEL * excursion())
                    scaleX = s
                    scaleY = s
                }
                val lit: () -> Float = {
                    val t = swapT.floatValue
                    if (t >= 1f) 1f else SpeakerSwap(t).let { if (t < SpeakerSwap.OFF) it.screenOld else it.screenNew }
                }
                Box(
                    Modifier.align(Alignment.Center).requiredSize(capR * 2 * SCREEN_BOX).then(screenLift).drawWithCache {
                        if (size.minDimension <= 0f) return@drawWithCache onDrawBehind {}
                        val light = BezelLight(Offset(size.width / 2f, size.height / 2f), size.minDimension / 2f / SCREEN_BOX)
                        onDrawBehind { drawScreenBezel(light, screenPush(), lit() * coverAlpha(), glowColor()) }
                    },
                )
                Box(
                    Modifier.align(Alignment.Center).requiredSize(capR * 2)
                        .then(
                            if (labelPlacement == null) Modifier else Modifier.onGloballyPositioned { labelPlacement(it, FlatCap) },
                        )
                        .then(screenLift)
                        .graphicsLayer { alpha = coverAlpha() }
                        .clip(CircleShape)
                        .drawWithCache {
                            onDrawWithContent {
                                drawContent()
                                val t = swapT.floatValue
                                val on = if (t >= 1f) 1f else SpeakerSwap(t).screenNew
                                if (on < 1f) drawRect(Color.Black.copy(alpha = 1f - on))
                            }
                        },
                ) { LayoutArtwork(artwork, Modifier.fillMaxSize()) }
                // The old song's cover, on top until its screen has gone dark.
                if (swapping && oldScreenOn && swapFrom != null) {
                    Box(
                        Modifier.align(Alignment.Center).requiredSize(capR * 2).then(screenLift).clip(CircleShape).drawWithCache {
                            onDrawWithContent {
                                drawContent()
                                drawRect(Color.Black.copy(alpha = 1f - SpeakerSwap(swapT.floatValue).screenOld))
                            }
                        },
                    ) { LayoutArtwork(swapFrom.artwork, Modifier.fillMaxSize()) }
                }
                Box(
                    Modifier.align(Alignment.Center).requiredSize(capR * 2).then(screenLift).clip(CircleShape).drawWithCache {
                        if (size.minDimension <= 0f) return@drawWithCache onDrawBehind {}
                        val glass = ScreenGlass(size, density.density)
                        onDrawBehind {
                            val c = glass.center
                            val r = glass.radius
                            drawCircle(glass.grid, r, c)
                            drawCircle(glass.vignette, r, c)
                            // The reflection slides a little as the screen moves toward the light.
                            val shift = 4.dp.toPx() * screenPush()
                            translate(-shift, -shift) { drawCircle(glass.reflection, r * 1.2f, c) }
                            drawCircle(glass.rimLight, r, c)
                            val glint = c - Offset(r * 0.48f, r * 0.52f) - Offset(shift, shift)
                            val bright = (0.55f + 0.25f * screenPush().coerceIn(0f, 1f) + 0.45f * motion.flash.value).coerceAtMost(1f)
                            translate(glint.x, glint.y) { drawCircle(glass.glint, r * 0.12f, Offset.Zero, alpha = bright) }
                            val flash = motion.flash.value
                            if (flash > 0f) drawCircle(Color.White.copy(alpha = 0.18f * flash), r, c)
                        }
                    },
                )
            }
        }
    }
}

/** A square [side] pixels across, [left] and [top] pixels into its parent whichever way the language reads. */
private fun Modifier.squareAt(left: Int, top: Int, side: Int): Modifier = layout { measurable, constraints ->
    val placed = measurable.measure(Constraints.fixed(side, side))
    layout(constraints.maxWidth, constraints.maxHeight) { placed.place(left, top) }
}

private class SwapStart(val artwork: Any?)

// The screen does not turn, so the cover flying to the mini player leaves it upright.
private val FlatCap: () -> Float = { 0f }

/** A small speaker in [appearance]'s colours and finish, for the appearance page's finish tiles. */
@Composable
internal fun SpeakerFinishSwatch(appearance: SpeakerAppearance, palette: Color, modifier: Modifier) {
    val colors = remember(appearance, palette) { speakerColors(appearance, palette) }
    val density = LocalDensity.current.density
    Box(
        modifier.drawWithCache {
            val g = SpeakerGeometry(size, centered = true)
            if (g.radius <= 0f || g.capRadius <= 0f) return@drawWithCache onDrawBehind {}
            val grain = SpeakerGrain.brush()
            val light = SurroundLight(g.center)
            val coneSize = Size(g.coneRadius * 2f, g.coneRadius * 2f)
            val texture = ConeTexture(coneSize, appearance.finish, density * 0.5f)
            val bezel = BezelLight(g.center, g.capRadius)
            onDrawBehind {
                drawSpeakerFrame(g, g.center, colors, grain)
                drawSpeakerSurround(g, colors, light, grain, 0f)
                translate(g.center.x - g.coneRadius, g.center.y - g.coneRadius) {
                    drawSpeakerCone(texture, colors, appearance.finish, grain, density * 0.5f)
                }
                drawScreenBezel(bezel, 0f, 0f, Color.White)
                drawCircle(Brush.linearGradient(listOf(Color(0xFF23242C), Color(0xFF0A0A0D)), g.center - Offset(g.capRadius, g.capRadius), g.center + Offset(g.capRadius, g.capRadius)), g.capRadius, g.center)
            }
        },
    )
}
