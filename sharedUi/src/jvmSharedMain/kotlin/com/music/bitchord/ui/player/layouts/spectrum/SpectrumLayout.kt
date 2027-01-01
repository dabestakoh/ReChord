package com.music.bitchord.ui.player.layouts.spectrum

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.data.settings.SpectrumAppearance
import com.music.bitchord.data.settings.SpectrumColorMode
import com.music.bitchord.data.settings.SpectrumStyle
import com.music.bitchord.ui.effects.coloredArtworkShadow
import com.music.bitchord.ui.effects.rememberFramePacer
import com.music.bitchord.ui.player.PLAYER_GUTTER
import com.music.bitchord.ui.player.PLAYER_MAX_WIDTH
import com.music.bitchord.ui.player.PlayerPlatform
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.controls.LocalPlayerAccent
import com.music.bitchord.ui.player.controls.ThinSlider
import com.music.bitchord.ui.player.controls.doubleTapArtworkSeek
import com.music.bitchord.ui.player.controls.formatTime
import com.music.bitchord.ui.player.controls.rememberPlayerOpenSettled
import com.music.bitchord.ui.player.layouts.common.BACKDROP_BASE
import com.music.bitchord.ui.player.layouts.common.LANDSCAPE_COMPACT_HEIGHT
import com.music.bitchord.ui.player.layouts.common.LandscapeControls
import com.music.bitchord.ui.player.layouts.common.LandscapeSizes
import com.music.bitchord.ui.player.layouts.common.LandscapeStageVideo
import com.music.bitchord.ui.player.layouts.common.LandscapeTitle
import com.music.bitchord.ui.player.layouts.common.LayoutArtwork
import com.music.bitchord.ui.player.layouts.common.LayoutCredits
import com.music.bitchord.ui.player.layouts.common.LayoutDockAnchor
import com.music.bitchord.ui.player.layouts.common.LayoutDockCover
import com.music.bitchord.ui.player.layouts.common.LayoutFrame
import com.music.bitchord.ui.player.layouts.common.LayoutInsets
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.common.LayoutThemeBackdrop
import com.music.bitchord.ui.player.layouts.common.LayoutTrackSwipe
import com.music.bitchord.ui.player.layouts.common.NeighborCovers
import com.music.bitchord.ui.player.layouts.common.PANE_COVER_CORNER
import com.music.bitchord.ui.player.layouts.common.PlaybackOrigin
import com.music.bitchord.ui.player.layouts.common.PlayerPane
import com.music.bitchord.ui.player.layouts.common.PortraitControls
import com.music.bitchord.ui.player.layouts.common.PortraitMeasures
import com.music.bitchord.ui.player.layouts.common.PortraitPanes
import com.music.bitchord.ui.player.layouts.common.PortraitSizes
import com.music.bitchord.ui.player.layouts.common.PortraitStageVideo
import com.music.bitchord.ui.player.layouts.common.backdropTint
import com.music.bitchord.ui.player.layouts.common.landscapeFooterBottomPadding
import com.music.bitchord.ui.player.layouts.common.rememberBackdropTone
import com.music.bitchord.ui.player.layouts.common.rememberControlsReveal
import com.music.bitchord.ui.player.layouts.common.rememberLayoutDockAnchor
import com.music.bitchord.ui.player.layouts.common.rememberLayoutInsets
import com.music.bitchord.ui.player.layouts.common.rememberLayoutTrackSwipe
import com.music.bitchord.ui.player.layouts.common.rememberLayoutTransport
import com.music.bitchord.ui.player.layouts.common.rememberNeighborCovers
import com.music.bitchord.ui.player.layouts.common.rememberSliding
import com.music.bitchord.ui.player.layouts.common.roundDockCover
import com.music.bitchord.ui.player.layouts.common.swipeIdentity
import com.music.bitchord.ui.player.layouts.common.titleOpacity
import com.music.bitchord.ui.player.layouts.common.trackSwipeAndHold
import com.music.bitchord.ui.theme.stableStatusBarInsets

internal const val SPECTRUM_BANDS = 24
internal const val SPECTRUM_MAX_FPS = 60
private const val SPECTRUM_HOLD_FRAMES = 14
private const val SPECTRUM_PREVIEW_FLOOR = 0.06f
internal const val SPECTRUM_SWIPE_STRIDE = 1f
private val SPECTRUM_ART_CORNER = 20.dp

/** Stylized static curve shown in Layout Picker previews and when Reduce Animation is enabled. */
internal val SPECTRUM_PREVIEW_LEVELS = floatArrayOf(
    0.42f, 0.58f, 0.78f, 0.90f, 0.84f, 0.68f,
    0.55f, 0.64f, 0.74f, 0.62f, 0.50f, 0.44f,
    0.52f, 0.66f, 0.72f, 0.58f, 0.46f, 0.38f,
    0.48f, 0.56f, 0.44f, 0.32f, 0.24f, 0.16f,
)

private val FREQUENCY_LABELS = listOf("60", "250", "1k", "4k", "14k")

/** Pure state holding preallocated 24-band smoothing + peak-hold buffers (zero per-frame heap allocs). */
internal class SpectrumMeterState(
    val levels: FloatArray = FloatArray(SPECTRUM_BANDS),
    val peaks: FloatArray = FloatArray(SPECTRUM_BANDS),
) {
    private val raw = FloatArray(SPECTRUM_BANDS)
    private val holdTimers = IntArray(SPECTRUM_BANDS)
    var tick by mutableLongStateOf(0L)
        private set

    fun seedPreview() {
        for (i in 0 until SPECTRUM_BANDS) {
            levels[i] = SPECTRUM_PREVIEW_LEVELS[i]
            peaks[i] = (SPECTRUM_PREVIEW_LEVELS[i] + 0.06f).coerceAtMost(1f)
            holdTimers[i] = SPECTRUM_HOLD_FRAMES
        }
        tick++
    }

    fun step(nowNs: Long, dtSeconds: Float, listening: Boolean): Boolean {
        val hasAudio = listening && PlayerPlatform.host.readVisualizerSpectrum(raw)
        var anyEnergy = false
        val attack = (dtSeconds * 26f).coerceIn(0.15f, 1f)
        val decay = (dtSeconds * 4.8f).coerceIn(0.03f, 0.35f)
        val peakFall = (dtSeconds * 0.45f).coerceIn(0.005f, 0.08f)
        for (i in 0 until SPECTRUM_BANDS) {
            val target = if (hasAudio) raw[i].coerceIn(0f, 1f) else 0f
            val cur = levels[i]
            val next = if (target > cur) {
                cur + (target - cur) * attack
            } else {
                (cur - (cur - target) * decay).coerceAtLeast(0f)
            }
            levels[i] = if (next < 0.005f) 0f else next
            if (levels[i] >= peaks[i]) {
                peaks[i] = levels[i]
                holdTimers[i] = SPECTRUM_HOLD_FRAMES
            } else if (holdTimers[i] > 0) {
                holdTimers[i]--
            } else {
                peaks[i] = (peaks[i] - peakFall).coerceAtLeast(levels[i])
            }
            if (levels[i] > 0f || peaks[i] > 0.005f) anyEnergy = true
        }
        tick = nowNs
        return anyEnergy
    }
}

/** Resolves base + peak accent pair for [appearance]. */
@Composable
internal fun resolveSpectrumColors(
    appearance: SpectrumAppearance,
    coverPalette: Color,
    coverAccent: Color,
): Pair<Color, Color> = when (appearance.colorMode) {
    SpectrumColorMode.MONOCHROME -> {
        val ink = LocalPlayerAccent.current
        ink.copy(alpha = 0.90f) to ink.copy(alpha = 0.52f)
    }
    SpectrumColorMode.ALBUM_ART -> {
        val base = if (coverPalette != Color.Unspecified) coverPalette else coverAccent
        val hi = lerp(base, Color.White, 0.35f)
        hi to lerp(base, Color(0xFF1A1A22), 0.15f)
    }
    SpectrumColorMode.MATERIAL_YOU -> {
        val primary = MaterialTheme.colorScheme.primary
        val tertiary = MaterialTheme.colorScheme.tertiary
        primary to tertiary
    }
    SpectrumColorMode.CUSTOM -> {
        val c = Color(appearance.customColor)
        lerp(c, Color.White, 0.28f) to c
    }
}

/** Dedicated Now Playing layout with a hero framed cover and a sleek live 24-band OLED spectrum strip. */
@Composable
internal fun SpectrumLayout(args: LayoutPlayerArgs) {
    val appearance by PlayerSettings.spectrumAppearance.collectAsStateWithLifecycle()
    val swipe = rememberLayoutTrackSwipe(
        args.song, args.previousSong, args.nextSong,
        animate = args.onMainPane && !args.reduceAnimation,
        lift = false,
    )
    val showsNeighbors by swipe.rememberSliding(args.song)
    val covers = rememberNeighborCovers(args, rememberPlayerOpenSettled(args.dock))
    val anchor = rememberLayoutDockAnchor(args)
    val tone = rememberBackdropTone(covers.tone, args, swipe, changeMs = 260)
    val transport = rememberLayoutTransport(args, swipe)
    val measures = remember { PortraitMeasures() }
    val reveal = rememberControlsReveal(args)

    val activeLive = !args.preview && !args.reduceAnimation && args.isPlaying && args.onMainPane &&
        !(args.showingVideo && !args.landscape)
    if (activeLive) {
        DisposableEffect(Unit) {
            PlayerPlatform.host.setVisualizerActive(true)
            onDispose { PlayerPlatform.host.setVisualizerActive(false) }
        }
    }

    val meter = remember { SpectrumMeterState() }
    if (args.preview || args.reduceAnimation) {
        LaunchedEffect(args.preview, args.reduceAnimation) { meter.seedPreview() }
    } else {
        val pacer = rememberFramePacer(SPECTRUM_MAX_FPS)
        LaunchedEffect(activeLive, pacer) {
            var lastNs = 0L
            while (true) {
                val now = pacer.awaitFrame()
                val dt = if (lastNs == 0L) 0.016f else ((now - lastNs) / 1e9f).coerceIn(0.001f, 0.08f)
                lastNs = now
                val alive = meter.step(now, dt, listening = activeLive)
                if (!activeLive && !alive) break
            }
        }
    }

    val (topColor, bottomColor) = resolveSpectrumColors(appearance, args.coverPalette, args.coverAccent)

    val landscapeInsets = remember { LayoutInsets(WindowInsets(0, 0, 0, 0)) }
    val defaultInsets = rememberLayoutInsets()
    LayoutFrame(
        args = args,
        anchor = anchor,
        cover = covers.model(0),
        backdrop = Modifier.drawWithCache {
            val shade = Brush.verticalGradient(
                listOf(lerp(BACKDROP_BASE, backdropTint(tone.value), 0.34f), BACKDROP_BASE),
            )
            onDrawBehind { drawRect(shade) }
        },
        dockCover = {
            LayoutDockCover(anchor, covers.model(0), args.song.videoId) { dock ->
                roundDockCover(
                    dock,
                    corner = if (args.onMainPane) SPECTRUM_ART_CORNER else PANE_COVER_CORNER,
                    opacity = 1f - anchor.coverAlpha(),
                )
            }
        },
        insets = if (args.landscape) landscapeInsets else defaultInsets,
        behind = { LayoutThemeBackdrop(args, swipe, covers, showsNeighbors = showsNeighbors) },
    ) {
        if (args.landscape) {
            SpectrumLandscape(
                args = args,
                covers = covers,
                swipe = swipe,
                anchor = anchor,
                showsNeighbors = showsNeighbors,
                transport = transport,
                meter = meter,
                appearance = appearance,
                topColor = topColor,
                bottomColor = bottomColor,
            )
        } else {
            val sizes = PortraitSizes(maxHeight)
            Column(Modifier.fillMaxSize()) {
                PortraitPanes(args = args, clip = true) { active ->
                    if (args.showingVideo) {
                        PortraitStageVideo(args, swipe, sizes, SPECTRUM_SWIPE_STRIDE)
                    } else {
                        BoxWithConstraints(
                            Modifier
                                .fillMaxSize()
                                .then(if (args.preview) Modifier else Modifier.windowInsetsPadding(stableStatusBarInsets()))
                                .padding(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = if (args.preview) 16.dp else 14.dp,
                                    bottom = 4.dp,
                                )
                                .trackSwipeAndHold(args, swipe, SPECTRUM_SWIPE_STRIDE, includeDoubleTap = false)
                                .graphicsLayer { alpha = 1f - (args.queuePreview?.invoke() ?: 0f) },
                            contentAlignment = Alignment.Center,
                        ) {
                            val meterHeight = when {
                                maxHeight < 220.dp -> 46.dp
                                sizes.compact -> 56.dp
                                maxHeight < 340.dp -> 60.dp
                                else -> 66.dp
                            }
                            val gap = if (sizes.compact || maxHeight < 280.dp) 8.dp else 10.dp
                            val maxArtWidth = minOf(maxWidth, PLAYER_MAX_WIDTH)
                            val artSize = minOf(maxArtWidth, (maxHeight - meterHeight - gap).coerceAtLeast(64.dp))
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
                            ) {
                                SpectrumArtworkDeck(
                                    args = args,
                                    covers = covers,
                                    swipe = swipe,
                                    anchor = anchor,
                                    showsNeighbors = showsNeighbors,
                                    front = active,
                                    modifier = Modifier.size(artSize),
                                )
                                SpectrumMeterStage(
                                    meter = meter,
                                    appearance = appearance,
                                    topColor = topColor,
                                    bottomColor = bottomColor,
                                    showLabels = artSize >= 210.dp,
                                    modifier = Modifier.width(artSize).height(meterHeight),
                                )
                            }
                        }
                    }
                }
                PortraitControls(
                    args = args,
                    transport = transport,
                    sizes = sizes,
                    measures = measures,
                    reveal = reveal,
                    caption = args.song,
                    stageBehind = false,
                    showBestPartInFooter = args.showingVideo,
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .graphicsLayer { alpha = if (args.onMainPane) swipe.titleOpacity(args.song) else 1f },
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                LayoutCredits(args.song, args.onOpenAlbum, args.onOpenArtist)
                                PlaybackOrigin(args)
                            }
                            if (!sizes.compact && args.canRotate && args.onMainPane) {
                                transport.Rotate()
                            }
                        }
                        if (!args.preview && !sizes.compact && args.onMainPane) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 24.dp, max = 48.dp)
                                    .clipToBounds()
                                    .graphicsLayer { alpha = swipe.titleOpacity(args.song) },
                                contentAlignment = Alignment.CenterStart,
                            ) { args.lyrics() }
                        }
                        SpectrumProgressRow(args)
                        transport.SpreadRow()
                    }
                }
            }
        }
    }
}

@Composable
internal fun SpectrumArtworkDeck(
    args: LayoutPlayerArgs,
    covers: NeighborCovers,
    swipe: LayoutTrackSwipe,
    anchor: LayoutDockAnchor,
    showsNeighbors: Boolean,
    front: Boolean,
    modifier: Modifier = Modifier,
) {
    val song = args.song
    val tracks = remember(song, args.previousSong, args.nextSong) { args.tracks() }
    val tint = if (args.coverPalette != Color.Unspecified) args.coverPalette else args.coverAccent
    val seekAction = args.onSeek
    val seekOverlay = if (!args.preview && seekAction != null && !args.showingVideo) {
        Modifier.doubleTapArtworkSeek(
            enabled = args.canSeek && args.durationMs > 0L,
            trackId = song.videoId,
            durationMs = args.durationMs,
            currentPositionMs = { (args.shown() * args.durationMs).toLong() },
            controlsLocked = args.controlsLocked,
            onBlockedControl = args.onBlockedControl,
            onSeek = seekAction,
            reduceAnimation = args.reduceAnimation,
        )
    } else Modifier
    Box(
        modifier = modifier
            .coloredArtworkShadow(
                tint = tint,
                elevation = if (args.preview) 8.dp else 18.dp,
                shape = RoundedCornerShape(SPECTRUM_ART_CORNER),
                clip = true,
            )
            .then(seekOverlay)
            .onGloballyPositioned { if (front) anchor.reportArtwork(it) },
    ) {
        for ((slot, track) in tracks) {
            val current = slot == 0
            if (!current && !showsNeighbors) continue
            key(track.swipeIdentity) {
                LayoutArtwork(
                    artwork = covers.model(slot),
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = (slot + swipe.artworkOffset(song)) * size.width
                            if (current && front) alpha = anchor.coverAlpha()
                        },
                    trackId = if (current) song.videoId else null,
                )
            }
        }
        if (!args.preview && !args.showingVideo && args.onMainPane && front) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .graphicsLayer { alpha = (anchor.coverAlpha() * swipe.titleOpacity(song)).coerceIn(0f, 1f) },
                contentAlignment = Alignment.Center,
            ) {
                args.bestPart()
            }
        }
    }
}

@Composable
internal fun SpectrumProgressRow(args: LayoutPlayerArgs) {
    val progress = args.shown().coerceIn(0f, 1f)
    val accent = LocalPlayerAccent.current
    val showTotal by PlayerSettings.showTotalDuration.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth()) {
        ThinSlider(
            value = progress,
            onValueChange = {
                if (args.controlsLocked) {
                    args.onBlockedControl()
                } else if (args.canSeek) {
                    args.onScrub(it)
                }
            },
            onValueChangeFinished = {
                if (!args.controlsLocked) args.onScrubFinished()
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val elapsedMs = (args.durationMs * progress).toLong()
            Text(
                text = formatTime(elapsedMs),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = accent.copy(alpha = 0.65f),
            )
            val rightText = if (showTotal) {
                formatTime(args.durationMs)
            } else {
                "-${formatTime((args.durationMs - elapsedMs).coerceAtLeast(0L))}"
            }
            Text(
                text = rightText,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = accent.copy(alpha = 0.65f),
            )
        }
    }
}

@Composable
internal fun SpectrumMeterStage(
    meter: SpectrumMeterState,
    appearance: SpectrumAppearance,
    topColor: Color,
    bottomColor: Color,
    showLabels: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.Bottom) {
        SpectrumCanvas(
            meter = meter,
            appearance = appearance,
            topColor = topColor,
            bottomColor = bottomColor,
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
        if (showLabels) {
            Spacer(Modifier.height(4.dp))
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    for (hz in FREQUENCY_LABELS) {
                        Text(
                            text = hz,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = LocalPlayerAccent.current.copy(alpha = 0.44f),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SpectrumCanvas(
    meter: SpectrumMeterState,
    appearance: SpectrumAppearance,
    topColor: Color,
    bottomColor: Color,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val count = SPECTRUM_BANDS
            val slotW = w / count
            val gapPx = (slotW * 0.24f).coerceIn(1.5.dp.toPx(), 4.dp.toPx())
            val barW = (slotW - gapPx).coerceAtLeast(2.dp.toPx())
            val barRadius = CornerRadius(barW * 0.42f, barW * 0.42f)
            val peakH = 2.5.dp.toPx()
            val peakRadius = CornerRadius(peakH * 0.5f, peakH * 0.5f)
            val floorH = 2.5.dp.toPx()
            val axisStroke = 1.dp.toPx()
            val segGap = 2.5.dp.toPx()
            val minSegH = 3.dp.toPx()
            val segCount = ((h + segGap) / (minSegH + segGap)).toInt().coerceIn(4, 12)
            val segH = ((h - segGap * (segCount - 1)) / segCount).coerceAtLeast(1.5.dp.toPx())
            val segCorner = CornerRadius(segH * 0.34f, segH * 0.34f)
            val barBrush = Brush.verticalGradient(listOf(topColor, bottomColor))
            val mirrorBrush = Brush.verticalGradient(listOf(topColor, bottomColor, topColor))
            val peakColor = lerp(topColor, Color.White, 0.28f).copy(alpha = 0.95f)
            val baseGlow = bottomColor.copy(alpha = 0.16f)
            val axisColor = bottomColor.copy(alpha = 0.14f)
            val mirrorCapColor = peakColor.copy(alpha = 0.88f)
            val segActiveColors = Array(segCount) { s ->
                val t = s.toFloat() / (segCount - 1).coerceAtLeast(1)
                lerp(bottomColor, topColor, t)
            }
            val segTipColors = Array(segCount) { s ->
                lerp(segActiveColors[s], Color.White, 0.16f)
            }
            val segGhostColors = Array(segCount) { s ->
                val t = s.toFloat() / (segCount - 1).coerceAtLeast(1)
                bottomColor.copy(alpha = 0.045f * (1f - t * 0.65f))
            }

            onDrawBehind {
                @Suppress("UNUSED_VARIABLE")
                val tick = meter.tick
                if (w <= 0f || h < 12.dp.toPx()) return@onDrawBehind

                if (appearance.style == SpectrumStyle.MIRROR) {
                    val halfH = h * 0.5f
                    drawLine(
                        color = axisColor,
                        start = Offset(0f, halfH),
                        end = Offset(w, halfH),
                        strokeWidth = axisStroke,
                    )
                }

                for (i in 0 until count) {
                    val rawLevel = meter.levels[i].coerceIn(0f, 1f)
                    val level = if (rawLevel < 1e-4f) SPECTRUM_PREVIEW_FLOOR * 0.35f else rawLevel
                    val peak = meter.peaks[i].coerceIn(level, 1f)
                    val x = i * slotW + gapPx * 0.5f

                    when (appearance.style) {
                        SpectrumStyle.BARS -> {
                            val barH = (h * level).coerceIn(floorH, h)
                            val top = h - barH
                            drawRoundRect(
                                color = baseGlow,
                                topLeft = Offset(x, h - floorH),
                                size = Size(barW, floorH),
                                cornerRadius = peakRadius,
                            )
                            drawRoundRect(
                                brush = barBrush,
                                topLeft = Offset(x, top),
                                size = Size(barW, barH),
                                cornerRadius = barRadius,
                            )
                            if (appearance.showPeakHold && peak > 0.04f) {
                                val peakY = (h - h * peak - peakH).coerceIn(0f, h - peakH)
                                drawRoundRect(
                                    color = peakColor,
                                    topLeft = Offset(x, peakY),
                                    size = Size(barW, peakH),
                                    cornerRadius = peakRadius,
                                )
                            }
                        }
                        SpectrumStyle.LED_SEGMENTS -> {
                            val lit = (level * segCount).toInt().coerceIn(1, segCount)
                            val peakIdx = (peak * segCount).toInt().coerceIn(0, segCount - 1)
                            for (s in 0 until segCount) {
                                val y = h - (s + 1) * segH - s * segGap
                                val color = when {
                                    s == lit - 1 && lit > 1 -> segTipColors[s]
                                    s < lit -> segActiveColors[s]
                                    appearance.showPeakHold && s == peakIdx && peak > 0.04f -> peakColor
                                    else -> segGhostColors[s]
                                }
                                drawRoundRect(
                                    color = color,
                                    topLeft = Offset(x, y),
                                    size = Size(barW, segH),
                                    cornerRadius = segCorner,
                                )
                            }
                        }
                        SpectrumStyle.MIRROR -> {
                            val halfH = h * 0.5f
                            val armH = (halfH * level).coerceIn(floorH * 0.5f, halfH)
                            drawRoundRect(
                                brush = mirrorBrush,
                                topLeft = Offset(x, halfH - armH),
                                size = Size(barW, armH * 2f),
                                cornerRadius = barRadius,
                            )
                            if (appearance.showPeakHold && peak > 0.06f) {
                                val pOff = (halfH * peak).coerceIn(floorH, halfH - peakH)
                                drawRoundRect(
                                    color = mirrorCapColor,
                                    topLeft = Offset(x, halfH - pOff - peakH),
                                    size = Size(barW, peakH),
                                    cornerRadius = peakRadius,
                                )
                                drawRoundRect(
                                    color = mirrorCapColor,
                                    topLeft = Offset(x, halfH + pOff),
                                    size = Size(barW, peakH),
                                    cornerRadius = peakRadius,
                                )
                            }
                        }
                    }
                }
            }
        },
    )
}
