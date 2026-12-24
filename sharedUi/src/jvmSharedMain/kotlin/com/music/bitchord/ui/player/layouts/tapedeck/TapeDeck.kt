package com.music.bitchord.ui.player.layouts.tapedeck

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.ReelCover
import com.music.bitchord.data.settings.TapeDeckAppearance
import com.music.bitchord.ui.player.PlayerSettings

// A pack this much smaller than the bare core is hidden under the hub: a reel with no tape on it.
private const val BARE_REEL = 0.12f

// A full reel turns at this rate; an emptier one turns faster, as the tape keeps a constant speed.
private const val REEL_BASE_DEG_PER_SEC = 34f

// Length of the reload played when a new song's reels go on the deck.
private const val RELOAD_MS = 2400f

// The most one frame may move the reload on, so a slow frame cannot skip part of it.
private const val MAX_RELOAD_STEP_MS = 34f

/**
 * The Tape Deck layout's pair of tape reels, drawn in place of [VinylDisc] with the same contract:
 * [spin] turns them, [coastOnPause] lets them run down on pause, and [labelPlacement] reports the
 * album-art hub for the player's cover moves. When [current] turns true during a track change
 * ([dropElevation] raised), the rest of the old tape winds on and runs off, its reels leave, the new ones go on, and their tape is threaded over the rollers.
 */
@Composable
internal fun TapeDeck(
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
    current: Boolean,
    /** A look to show instead of the saved one (the appearance editor's preview or TV). */
    appearance: TapeDeckAppearance? = null,
    /** Whole reels instead of the saved "Show whole reels" choice (the appearance editor's preview or TV). */
    wholeOverride: Boolean? = null,
    /** Level reels instead of the saved "Reels level" choice (TV). */
    levelOverride: Boolean? = null,
    /** Explicitly enable/disable live reload memory (defaults to `current && appearance == null`). */
    activeDeckOverride: Boolean? = null,
) {
    val savedLook by PlayerSettings.tapeDeckAppearance.collectAsStateWithLifecycle()
    val savedWhole by PlayerSettings.tapeDeckWholeReels.collectAsStateWithLifecycle()
    val savedLevel by PlayerSettings.tapeDeckReelsLevel.collectAsStateWithLifecycle()
    val reduceAnimation by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
    val look = appearance ?: savedLook
    val whole = wholeOverride ?: savedWhole
    val level = levelOverride ?: savedLevel
    val foreground = com.music.bitchord.ui.rememberIsForeground()
    val activeDeck = activeDeckOverride ?: (current && appearance == null)
    val reels = remember(trackKey) { ReelState() }
    val previousArtwork = remember(trackKey, activeDeck) { TapeDeckMemory.artwork }
    val cover = look.cover
    val previousPalette = remember(trackKey, activeDeck) { TapeDeckMemory.palette }
    val previousReels = remember(trackKey, activeDeck) { TapeDeckMemory.reels ?: ReelState() }
    val start = remember(trackKey, activeDeck) { ReloadStart.after(TapeDeckMemory.running, previousReels.progress) }
    // 1 while a reload is still to play, running down to 0 as it plays; 0 when the reels are seated.
    // Decided again when this pair becomes the current one, so it never shows seated before its reload.
    val reload = remember(trackKey, activeDeck) {
        val starting = activeDeck && !reduceAnimation && foreground && dropElevation() > 0.3f
        Animatable(if (starting) 1f - start.t else 0f)
    }
    val spinRate = remember(trackKey) { Animatable(if (spin && reload.value <= 0f) 1f else 0f) }
    // How much of the old song's remaining tape has been wound on, which happens before the reload's beats.
    val windOn = remember(trackKey, activeDeck) { mutableFloatStateOf(start.wound) }
    var reloadedKey by remember { mutableStateOf<String?>(null) }
    val latestSeeking by rememberUpdatedState(seeking)
    val latestShown by rememberUpdatedState(shown)
    val latestElevation by rememberUpdatedState(dropElevation)
    val latestArtwork by rememberUpdatedState(artwork)
    val latestPalette by rememberUpdatedState(palette)
    val latestSong by rememberUpdatedState(song)
    val scrubbing by remember { derivedStateOf { latestSeeking() } }
    LaunchedEffect(activeDeck, trackKey, foreground, reduceAnimation) {
        if (!activeDeck) {
            // Skipped away from but still mounted: coming straight back is a change of song like any other.
            reloadedKey = null
            reload.snapTo(0f)
            return@LaunchedEffect
        }
        if (reduceAnimation || !foreground) {
            if (reload.value > 0f) reload.snapTo(0f)
            reloadedKey = trackKey
            TapeDeckMemory.seat(latestArtwork, latestPalette, reels)
            TapeDeckReloadBackdrop.seat(trackKey, latestSong)
            return@LaunchedEffect
        }
        if (reloadedKey != trackKey && (reload.value > 0f || latestElevation() > 0.3f)) {
            reloadedKey = trackKey
            val token = TapeDeckReloadBackdrop.begin(trackKey, start.t)
            var finished = false
            fun record(t: Float) {
                TapeDeckMemory.running = ReloadStart(t, start.windFrom, windOn.floatValue, start.arrival)
            }
            try {
                windOn.floatValue = start.wound
                reload.snapTo(1f - start.t)
                var promoted = false
                // A song change can stall the first frames while the new track loads; start the clock
                // once frames flow again, bounded to at most 6 frames / 180 ms so <20fps devices never hang.
                var last = withFrameNanos { it }
                val settleDeadlineNs = last + 180_000_000L
                var smooth = 0
                var waited = 0
                while (smooth < 2 && waited < 6 && last < settleDeadlineNs) {
                    val now = withFrameNanos { it }
                    smooth = if (now - last < 50_000_000L) smooth + 1 else 0
                    last = now
                    waited++
                }
                // Step the reload frame by frame with a cap on each step, so a stalled frame slows it
                // down rather than skipping a beat (such as the old reels lifting off) entirely.
                var t = start.t
                var previous = withFrameNanos { it }
                val windMs = start.windMillis
                while (windMs > 0f && windOn.floatValue < 1f) {
                    val now = withFrameNanos { it }
                    val stepMs = ((now - previous) / 1_000_000f).coerceIn(0f, MAX_RELOAD_STEP_MS)
                    previous = now
                    windOn.floatValue = (windOn.floatValue + stepMs / windMs).coerceAtMost(1f)
                    record(t)
                }
                if (start.threaded) windOn.floatValue = 1f
                while (t < 1f) {
                    val now = withFrameNanos { it }
                    val stepMs = ((now - previous) / 1_000_000f).coerceIn(0f, MAX_RELOAD_STEP_MS)
                    previous = now
                    t = (t + stepMs / RELOAD_MS).coerceAtMost(1f)
                    reload.snapTo(1f - t)
                    val beats = ReloadBeats(t)
                    TapeDeckReloadBackdrop.update(t, beats.into, token)
                    if (!promoted && t >= CAPTION_SWAP) {
                        // Old reels have left and the new title is now on screen: promote this song
                        // so a rapid skip during the second half of the reload never flashes back.
                        promoted = true
                        reels.progress = latestShown()
                        TapeDeckMemory.hold(latestArtwork, latestPalette, reels)
                        TapeDeckReloadBackdrop.seat(trackKey, latestSong)
                    }
                    record(t)
                }
                TapeDeckMemory.running = null
                // Seat the new song before the reload ends, so its title shows without a frame of the old one.
                TapeDeckReloadBackdrop.seat(trackKey, latestSong)
                finished = true
            } finally {
                if (finished) TapeDeckReloadBackdrop.end(token) else TapeDeckReloadBackdrop.cancel(token)
            }
        } else {
            reloadedKey = trackKey
            // Nothing to play, so never leave the reels waiting part way through a reload.
            if (reload.value > 0f) reload.snapTo(0f)
        }
    }
    DisposableEffect(activeDeck) {
        if (activeDeck) TapeDeckReloadBackdrop.reelsShown()
        onDispose { if (activeDeck) TapeDeckReloadBackdrop.reelsHidden() }
    }
    val seated by remember(reload) { derivedStateOf { reload.value <= 0f } }
    if (activeDeck && seated) SideEffect {
        TapeDeckMemory.seat(artwork, palette, reels)
        TapeDeckReloadBackdrop.seat(trackKey, song)
    }
    LaunchedEffect(spin, coastOnPause, foreground, trackKey, seated) {
        when {
            !seated -> spinRate.snapTo(0f)
            spin && foreground -> spinRate.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
            spin -> spinRate.snapTo(1f)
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
    val oldColors = remember(look, previousPalette) { reelColors(look, previousPalette) }
    val wound = rememberWoundTape(colors)
    val density = LocalDensity.current
    val artAngle = remember(reels) { { reels.supplyAngle } }

    val showOutgoingArt by remember(reload, previousArtwork) {
        derivedStateOf { previousArtwork != null && reload.value > 0f && ReloadBeats(1f - reload.value).oldVisible }
    }

    BoxWithConstraints(modifier, contentAlignment = AbsoluteAlignment.TopLeft) {
        val geometry = with(density) {
            ReelsGeometry(Size(maxWidth.toPx(), maxHeight.toPx()), landscape, maxDiscBottom, whole, level)
        }
        Box(Modifier.fillMaxSize().drawWithCache {
            val g = ReelsGeometry(size, landscape, maxDiscBottom, whole, level)
            val deck = DeckArt(g)
            val supplyArt = ReelArt(g.supply, g.radius, colors, density.density, wound)
            val takeUpArt = ReelArt(g.takeUp, g.radius, colors, density.density, wound)
            val oldSupplyArt = ReelArt(g.supply, g.radius, oldColors, density.density, wound)
            val oldTakeUpArt = ReelArt(g.takeUp, g.radius, oldColors, density.density, wound)
            val oldSupplyAway = oldSupplyAway(g)
            val oldTakeUpAway = oldTakeUpAway(g)
            val supplyAway = newSupplyAway(g)
            val takeUpAway = newTakeUpAway(g)
            onDrawBehind {
                if (g.radius <= 1f) return@onDrawBehind
                val beats = ReloadBeats(1f - reload.value)
                val progress = shown()
                val reloading = reload.value > 0f
                if (activeDeck && !reloading) reels.progress = progress
                // While threading, the tape moves by however much has been drawn off or onto a reel.
                val threadLeft = if (start.threaded) 1f else start.threadLeft(beats)
                val threaded = g.tapeLength * when {
                    !reloading -> 0f
                    beats.into > 0f -> beats.thread - 1f
                    start.threaded -> beats.unthread
                    else -> threadLeft - 1f
                }
                val wind = WindOn(start.windFrom, windOn.floatValue)
                val travel = reels.travel + threaded + if (reloading && beats.into <= 0f) wind.length else 0f
                val tapeInSensor = when {
                    !reloading -> true
                    beats.into > 0f -> beats.thread > g.sensorShare
                    start.threaded -> beats.unthread < g.sensorShare
                    else -> threadLeft > g.sensorShare
                }
                drawDeck(deck, travel, tapeInSensor)
                if (reloading && beats.oldVisible) {
                    // The old song's reels, from how they were last seen: the rest of the tape winds on, then they leave.
                    val shrink = start.scale(beats)
                    val supplyAt = start.place(supplyAway, oldSupplyAway, beats)
                    val takeUpAt = start.place(takeUpAway, oldTakeUpAway, beats)
                    // Each reel is drawn in two halves with the loose tape between them, so the tape is seen
                    // joining the pack inside the reel instead of stopping at its rim.
                    fun supplyMoved(block: DrawScope.() -> Unit) = withTransform({
                        translate(supplyAt.x, supplyAt.y)
                        scale(shrink, shrink, g.supply)
                    }) { block() }
                    fun takeUpMoved(block: DrawScope.() -> Unit) = withTransform({
                        translate(takeUpAt.x, takeUpAt.y)
                        scale(shrink, shrink, g.takeUp)
                    }) { block() }
                    val supplyPack = g.supplyPack(wind.progress) * if (start.threaded) 1f - BARE_REEL * beats.unthread else 1f
                    val takeUpPack = g.takeUpPack(wind.progress) * (1f - BARE_REEL * (1f - threadLeft))
                    val supplyAngle = oldSupplyAngle(g, beats, previousReels, wind, start)
                    val takeUpAngle = oldTakeUpAngle(g, beats, previousReels, wind, start)
                    supplyMoved { drawReelBase(oldSupplyArt, supplyPack, supplyAngle, onto = false) }
                    takeUpMoved { drawReelBase(oldTakeUpArt, takeUpPack, takeUpAngle, onto = true) }
                    drawTape(deck, supplyPack, takeUpPack, if (start.threaded) beats.unthread else 0f, threadLeft, travel, oldColors)
                    supplyMoved { drawReelFront(oldSupplyArt, supplyAngle, blankHub = previousArtwork == null, cover) }
                    takeUpMoved { drawReelFront(oldTakeUpArt, takeUpAngle, blankHub = cover == ReelCover.CENTER || previousArtwork == null, cover) }
                }
                if (!reloading || beats.into > 0f) {
                    // The new pair lands first; its tape is then drawn along the rollers to the take-up reel.
                    val away = if (reloading) 1f - beats.into else 0f
                    val s = 1f + 0.06f * away
                    fun supplyMoved(block: DrawScope.() -> Unit) = withTransform({
                        translate(supplyAway.x * away, supplyAway.y * away)
                        scale(s, s, g.supply)
                    }) { block() }
                    fun takeUpMoved(block: DrawScope.() -> Unit) = withTransform({
                        translate(takeUpAway.x * away, takeUpAway.y * away)
                        scale(s, s, g.takeUp)
                    }) { block() }
                    val supplyAngle = reels.supplyAngle + if (reloading) newSupplyTurn(g, beats, progress) else 0f
                    // Bare until the tape reaches it.
                    val takeUpPack = g.takeUpPack(progress) * if (reloading) 1f - BARE_REEL * (1f - beats.thread) else 1f
                    val takeUpAngle = reels.takeUpAngle + rollDegrees(takeUpAway, g.radius) * away
                    takeUpMoved { drawReelBase(takeUpArt, takeUpPack, takeUpAngle, onto = true) }
                    supplyMoved { drawReelBase(supplyArt, g.supplyPack(progress), supplyAngle, onto = false) }
                    drawTape(deck, g.supplyPack(progress), takeUpPack, 0f, if (reloading) beats.thread else 1f, travel, colors)
                    takeUpMoved { drawReelFront(takeUpArt, takeUpAngle, blankHub = cover == ReelCover.CENTER, cover) }
                    supplyMoved { drawReelFront(supplyArt, supplyAngle, blankHub = false, cover) }
                }
            }
        })
        val coverRadius = geometry.coverRadius(cover)
        if (showOutgoingArt) {
            // The outgoing reels' album art, lifting off with its reels.
            fun GraphicsLayerScope.leave(from: Offset, away: Offset, angle: (ReloadBeats) -> Float) {
                val beats = ReloadBeats(1f - reload.value)
                val at = start.place(from, away, beats)
                translationX = at.x
                translationY = at.y
                scaleX = start.scale(beats)
                scaleY = start.scale(beats)
                rotationZ = angle(beats)
            }
            ReelCoverArt(previousArtwork, geometry.supply, coverRadius, cover, oldColors.coverInk) {
                leave(newSupplyAway(geometry), oldSupplyAway(geometry)) { oldSupplyAngle(geometry, it, previousReels, WindOn(start.windFrom, windOn.floatValue), start) }
            }
            if (cover != ReelCover.CENTER) ReelCoverArt(previousArtwork, geometry.takeUp, coverRadius, cover, oldColors.coverInk) {
                leave(newTakeUpAway(geometry), oldTakeUpAway(geometry)) { oldTakeUpAngle(geometry, it, previousReels, WindOn(start.windFrom, windOn.floatValue), start) }
            }
        }
        fun GraphicsLayerScope.arrive(from: Offset, angle: (ReloadBeats, Float) -> Float) {
            val beats = ReloadBeats(1f - reload.value)
            val seatedNow = reload.value <= 0f
            val away = if (seatedNow) 0f else 1f - beats.into
            translationX = from.x * away
            translationY = from.y * away
            scaleX = 1f + 0.06f * away
            scaleY = 1f + 0.06f * away
            rotationZ = angle(beats, away)
            alpha = if (seatedNow || beats.into > 0f) 1f else 0f
        }
        if (cover != ReelCover.CENTER) ReelCoverArt(artwork, geometry.takeUp, coverRadius, cover, colors.coverInk) {
            arrive(newTakeUpAway(geometry)) { _, away ->
                reels.takeUpAngle + rollDegrees(newTakeUpAway(geometry), geometry.radius) * away
            }
        }
        ReelCoverArt(
            artwork, geometry.supply, coverRadius, cover, colors.coverInk,
            if (labelPlacement == null) Modifier else Modifier.onGloballyPositioned { labelPlacement(it, artAngle) },
        ) {
            arrive(newSupplyAway(geometry)) { beats, _ ->
                reels.supplyAngle + if (reload.value <= 0f) 0f else newSupplyTurn(geometry, beats, shown())
            }
            alpha *= coverAlpha()
        }
        Box(Modifier.fillMaxSize().drawWithCache {
            val g = ReelsGeometry(size, landscape, maxDiscBottom, whole, level)
            val supplyArt = ReelArt(g.supply, g.radius, colors, density.density, wound)
            val takeUpArt = ReelArt(g.takeUp, g.radius, colors, density.density, wound)
            val supplyAway = newSupplyAway(g)
            val takeUpAway = newTakeUpAway(g)
            val oldSupplyArt = ReelArt(g.supply, g.radius, oldColors, density.density, wound)
            val oldTakeUpArt = ReelArt(g.takeUp, g.radius, oldColors, density.density, wound)
            val oldAway = oldSupplyAway(g)
            val oldTakeUpAway = oldTakeUpAway(g)
            onDrawBehind {
                if (g.radius <= 1f) return@onDrawBehind
                val beats = ReloadBeats(1f - reload.value)
                if (reload.value > 0f && beats.oldVisible && previousArtwork != null) {
                    val wind = WindOn(start.windFrom, windOn.floatValue)
                    val shrink = start.scale(beats)
                    val supplyAt = start.place(supplyAway, oldAway, beats)
                    val takeUpAt = start.place(takeUpAway, oldTakeUpAway, beats)
                    withTransform({
                        translate(supplyAt.x, supplyAt.y)
                        scale(shrink, shrink, g.supply)
                    }) { drawHubFittings(oldSupplyArt, oldSupplyAngle(g, beats, previousReels, wind, start), cover) }
                    if (cover != ReelCover.CENTER) withTransform({
                        translate(takeUpAt.x, takeUpAt.y)
                        scale(shrink, shrink, g.takeUp)
                    }) { drawHubFittings(oldTakeUpArt, oldTakeUpAngle(g, beats, previousReels, wind, start), cover) }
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
                    drawHubFittings(supplyArt, reels.supplyAngle + turn, cover)
                }
                if (cover != ReelCover.CENTER) withTransform({
                    translate(takeUpAway.x * away, takeUpAway.y * away)
                    scale(s, s, g.takeUp)
                }) { drawHubFittings(takeUpArt, reels.takeUpAngle + rollDegrees(takeUpAway, g.radius) * away, cover) }
            }
        })
    }
}
