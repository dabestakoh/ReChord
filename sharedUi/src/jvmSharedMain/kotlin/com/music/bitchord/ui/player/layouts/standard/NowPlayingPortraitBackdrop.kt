package com.music.bitchord.ui.player.layouts.standard

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.Constraints
import com.music.bitchord.ui.graphics.FADE_CURVE_STOPS
import com.music.bitchord.ui.graphics.smootherStep
import com.music.bitchord.playback.PlaybackPosition
import com.music.bitchord.sharedui.resources.*

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import com.music.bitchord.ui.player.layouts.NowPlayingLayoutHost
import com.music.bitchord.ui.player.layouts.common.AppThemePlayerBackdrop
import com.music.bitchord.ui.player.layouts.common.LayoutAutoMixHost
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.common.ThemeBackdropKind
import com.music.bitchord.ui.player.layouts.common.openLayoutOnHold
import com.music.bitchord.ui.player.layouts.common.resolveThemeBackdropKind
import com.music.bitchord.ui.player.layouts.common.swipeIdentity
import com.music.bitchord.ui.player.layouts.layoutAccent
import com.music.bitchord.ui.player.layouts.layoutAccentMs
import com.music.bitchord.ui.player.layouts.layoutBlendsSongs
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.draw.alpha
import kotlinx.coroutines.delay
import kotlin.math.abs
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import com.music.bitchord.ui.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import com.music.bitchord.ui.icons.rounded.IosShare
import com.music.bitchord.ui.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import com.music.bitchord.ui.components.ExplicitBadge
import com.music.bitchord.ui.components.VideoThumbnails
import com.music.bitchord.ui.components.menuAnchor
import com.music.bitchord.ui.theme.HideStatusBar
import com.music.bitchord.ui.theme.StatusBarIcons
import com.music.bitchord.ui.theme.stableStatusBarInsets
import com.music.bitchord.ui.theme.rememberArtworkTopBandLuminance
import com.music.bitchord.ui.theme.topBandScrimAlpha
import com.music.bitchord.ui.LyricsProviderState
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics
import com.music.bitchord.ui.icons.BitChordIcons
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.data.canvas.CanvasArtwork
import com.music.bitchord.data.canvas.CanvasSource
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.lyrics.LyricsSource
import com.music.bitchord.data.settings.LastPlayerScreen
import com.music.bitchord.data.settings.LyricsStyle
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.data.settings.SeekbarStyle
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.data.model.PlaybackSourceType
import com.music.bitchord.data.model.playerArtPx
import com.music.bitchord.data.model.PLAYER_ART_PX
import com.music.bitchord.data.model.QueueEntryIdentity
import com.music.bitchord.data.model.Song
import com.music.bitchord.playback.BACK_RESTARTS_AFTER_MS
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import com.music.bitchord.ui.components.optimizedHazeEffect
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.BoxScope
import com.music.bitchord.ui.effects.LocalGraphicsEffects
import com.music.bitchord.ui.haptics.Haptics
import com.music.bitchord.ui.player.CANVAS_FRAME_CAPTURE_PX
import com.music.bitchord.ui.player.CanvasArtworkPlayer
import com.music.bitchord.ui.player.CanvasContentMode
import com.music.bitchord.ui.player.NowPlayingArgs
import com.music.bitchord.ui.player.NowPlayingMediaState
import com.music.bitchord.ui.player.NowPlayingPanelState
import com.music.bitchord.ui.player.NowPlayingPrefs
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.SPOTIFY_CANVAS_CONTROLS_ANIMATION_MS
import com.music.bitchord.ui.player.SPOTIFY_DECK_TOP_FADE_FRACTION
import com.music.bitchord.ui.player.automix.CanvasPresentationHost
import com.music.bitchord.ui.player.automix.DecodedCover
import com.music.bitchord.ui.player.automix.outgoingArtworkTailAlpha
import com.music.bitchord.ui.player.automix.sharesHeroRevealFootprint
import com.music.bitchord.ui.player.playerDeckSlideIn
import com.music.bitchord.ui.player.playerDeckSlideOut
import com.music.bitchord.ui.player.finiteScale
import com.music.bitchord.ui.player.renderEffectBlurSupported

@Composable
@OptIn(ExperimentalHazeApi::class, ExperimentalHazeMaterialsApi::class)
internal fun BoxScope.NowPlayingPortraitBackdropAndHero(
    args: NowPlayingArgs,
    prefs: NowPlayingPrefs,
    media: NowPlayingMediaState,
    panel: NowPlayingPanelState,
    hero: NowPlayingHeroAndDockState,
) = with(args) {
    with(prefs) {
        with(media) {
            with(panel) {
                with(hero) {
                    val density = LocalDensity.current
                // Three themes, one rule between them: a full-screen Spotify Canvas
                // is its own backdrop until a panel opens.
                //
                // Simple: the blurred still cover the lyrics and queue use, under the
                // main player as well — square or portrait clip, or still art. The
                // banner and the clip each feather their own bottom edge into it.
                // It is one image blurred once per song off the main thread, so
                // nothing here is re-blurred while the player opens, closes or
                // collapses, or while a clip plays over it.
                //
                // Legacy mesh is the whole backdrop on every page, so the lyrics and
                // queue panels must not crossfade the blurred artwork over it.
                //
                // Default: the artwork's own mesh under the main player, with the
                // blurred cover fading in over it for the lyrics and queue, which
                // have no sleeve for a mesh to carry on from.
                val legacyMeshBackdrop = !spotifyCanvasPresentation &&
                    playerTheme == PlayerTheme.LEGACY
                val appThemeBackdrop = !spotifyCanvasPresentation &&
                    playerTheme == PlayerTheme.APP_THEME
                val artworkMeshBackdrop = playerTheme == PlayerTheme.DEFAULT || playerTheme == PlayerTheme.SOLID
                val fullArtworkBackdropAlpha by animateFloatAsState(
                    targetValue = if (
                        !legacyMeshBackdrop &&
                        !appThemeBackdrop &&
                        blurAvailable &&
                        (!spotifyCanvasPresentation || lyricsOpen || queueOpen) &&
                        (!artworkMeshBackdrop || lyricsOpen || queueOpen)
                    ) 1f else 0f,
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                    label = "fullArtworkBackdropCrossfade",
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .recordBackdrop(backdropLayer)
                        .then(if (frostOff) Modifier else Modifier.hazeSource(playerHaze, zIndex = -1f)),
                ) {
                    if (appThemeBackdrop) {
                        AppThemePlayerBackdrop(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(if (!frostOff) Modifier.hazeSource(queueHaze, zIndex = -1f) else Modifier),
                        )
                    }
                    if (legacyMeshBackdrop) {
                        val kind = resolveThemeBackdropKind(
                            playerTheme,
                            LocalGraphicsEffects.current.auroraBackdrop,
                            reduceAnimation,
                        )
                        if (kind == ThemeBackdropKind.AURORA) {
                            PlayerAuroraBackdrop(
                                imageUrl = remoteArt,
                                canvasFrame = { canvasFrame.takeIf { canvasOwnsAmbient } },
                                canvasKey = ambientCanvasKey,
                                isPlaying = isPlaying,
                                paused = lyricsOpen || queueOpen || spotifyCanvasPresentation ||
                                    dockMoving || overlayOpen.value || layoutPreview,
                                reduceAnimation = reduceAnimation,
                                ambient = ambient,
                                modifier = if (!frostOff) Modifier.hazeSource(queueHaze, zIndex = -1f) else Modifier,
                                alpha = { 1f - fullArtworkBackdropAlpha },
                            )
                        } else {
                            LegacyMeshBackdrop(
                                ambient = ambient,
                                entry = coverEntry,
                                imageUrl = remoteArt,
                                canvasFrame = { canvasFrame.takeIf { canvasOwnsAmbient } },
                                canvasKey = ambientCanvasKey,
                                trackKey = song.videoId,
                                modifier = Modifier
                                    .then(if (!frostOff) Modifier.hazeSource(queueHaze, zIndex = -1f) else Modifier)
                                    .graphicsLayer { alpha = 1f - fullArtworkBackdropAlpha },
                            )
                        }
                    }
                    if (artworkMeshBackdrop) {
                        PlayerMeshBackdrop(
                            artPx = artPx,
                            ambient = ambient,
                            entry = coverEntry,
                            trackKey = song.videoId,
                            imageUrl = remoteArt,
                            canvasFrame = { canvasFrame.takeIf { canvasOwnsAmbient } },
                            canvasKey = ambientCanvasKey,
                            modifier = if (!frostOff) Modifier.hazeSource(queueHaze, zIndex = -1f) else Modifier,
                            seamTarget = {
                                val stillBottom = stillBottomPx()
                                when {
                                    clipPortrait -> clipBottom
                                    stillBottom > 0f -> with(density) { stillBottom.toDp() }
                                    heroMode -> heroHeight
                                    else -> 0.dp
                                }
                            },
                            alpha = {
                                if (spotifyCanvasPresentation || fullArtworkBackdropAlpha >= 1f) 0f else 1f
                            },
                        )
                    }
                    fullArtworkBlurContent(
                        Modifier
                            .then(if (!frostOff) Modifier.hazeSource(queueHaze, zIndex = -1f) else Modifier)
                            .graphicsLayer { alpha = fullArtworkBackdropAlpha },
                    )
                }

                // Mount once, behind the controls. A known portrait aspect changes the
                // invisible view to full-player bounds before its first frame is shown.
                if ((heroMode && heroHeight > 0.dp) || incomingFullWindow || clipFullscreen) {
                    val standbyClip = pair?.incomingClip?.takeIf { !(lyricsOpen || queueOpen) || !collapseDone }
                    val matchedLiveHero = pair?.liveOutgoing == true && pair.liveIncoming &&
                        sharesHeroRevealFootprint(clipFullscreen, incomingFullWindow, canvasAspect, pair.incomingAspect)
                    if (staticHeroUnderlay != null && pair != null) {
                        val frame = if (heroMode) Modifier.fillMaxWidth().height(heroHeight) else Modifier.layout { measurable, constraints ->
                            val rect = expandedSquare
                            val placeable = measurable.measure(Constraints.fixed(rect.width.roundToInt(), rect.height.roundToInt()))
                            layout(constraints.maxWidth, 0) { placeable.place(rect.left.roundToInt(), rect.top.roundToInt()) }
                        }
                        DecodedCover(
                            staticHeroUnderlay,
                            frame
                                .graphicsLayer {
                                    alpha = outgoingArtworkTailAlpha(pair.standbyOpacity())
                                    if (heroMode) {
                                        compositingStrategy = CompositingStrategy.Offscreen
                                    } else {
                                        val safeScale = artScale.finiteScale()
                                        scaleX = safeScale
                                        scaleY = safeScale
                                        translationX = swipeSettle.value.finiteScale(0f)
                                        shadowElevation = if (castsShadows) 10.dp.toPx() else 0f
                                        shape = TileShape
                                        clip = true
                                    }
                                }
                                .then(if (heroMode) Modifier.artworkBottomFade({ 1f }, activeHeroFadeFraction) else Modifier)
                                .hazeSource(playerHaze),
                            alignment = if (heroMode) Alignment.TopCenter else Alignment.Center,
                        )
                    }
                    CanvasPresentationHost(heroClipMounted, standbyClip) { clip, standby ->
                        val stillStart = remember(clip.url) { if (standby) null else stillAtMount() }
                        var slotAspect by remember { mutableFloatStateOf(0f) }
                        val fullscreen = fullCanvasWindow && clip.source == CanvasSource.SPOTIFY
                        val portrait = !fullscreen && slotAspect > 0f && slotAspect < 1f
                        val clipFade = if (portrait) portraitFade(slotAspect) else PortraitCanvasFade(0f, 0f, false)

                        CanvasArtworkPlayer(
                            canvas = clip,
                            isPlaying = isPlaying,
                            // Paused for the whole collapse into the queue/lyrics panel
                            // and back, not just once it hands off to the still frame at
                            // p >= 0.5 — see [CanvasArtworkPlayer.pausedForTransition].
                            // And for the whole trip to or from the mini player.
                            //
                            // The panels asked first: a collapse a tap asked for is
                            // paused from the tap, and this screen doesn't then listen
                            // for the sleeve's first frame of movement as well.
                            //
                            // Not for the drawers, popups and ⋯ menu over a
                            // full-screen Spotify Canvas, though: that is the whole
                            // screen, and keeps playing under them, blurred live.
                            pausedForTransition = lyricsOpen || queueOpen || queueDragging ||
                                collapseStarted || dockMoving || (overlayOpen.value && !fullscreen) ||
                                (standby && pair?.started != true) || (!standby && freezeOutgoingCanvas),
                            // Spotify's 9:16 Canvas is the phone background, so it
                            // covers every edge. Other providers retain the contained
                            // portrait treatment introduced for motion cover art.
                            contentMode = if (fullscreen) {
                                CanvasContentMode.CROP
                            } else {
                                CanvasContentMode.FIT_PORTRAIT
                            },
                            alignPortraitTop = portrait,
                            onAspectRatioChanged = {
                                slotAspect = it
                                if (standby) pair?.incomingAspect = it else canvasAspect = it
                            },
                            portraitRevealBounds = playerBounds,
                            // Gone by the half, where [heroClip] lets it go — and the
                            // still sleeve collapsing over it takes exactly the cover
                            // this gives up, so the two never leave a gap or a pop
                            // between them.
                            // And with the rest of the player as it docks: a
                            // TextureView doesn't reliably take the fade from a
                            // Compose layer around it.
                            //
                            // Out of sight altogether while its still stands in for it.
                            presentationAlpha = {
                                if (gesturePair != null || stillTakesOver()) 0f
                                else if (standby) clipTransitionAlpha()
                                else if (staticCanvasMix) {
                                    if (clip.url == retiringCanvas?.url) retiringCanvasAlpha() * clipTransitionAlpha() else 0f
                                }
                                else if (matchedLiveHero && !pair.sharesClip && !fullscreen) {
                                    // A shared, translucent bottom edge would otherwise show
                                    // the outgoing clip until the exact promotion frame.
                                    outgoingArtworkTailAlpha(pair.reveal()) * clipTransitionAlpha()
                                }
                                else if (pair?.liveOutgoing == true && !pair.liveIncoming && autoMixFrames?.incoming != null && !stillMoving) {
                                    outgoingArtworkTailAlpha(pair.reveal()) * clipTransitionAlpha()
                                }
                                else if (pair != null && !pair.sharesClip && (portrait || fullscreen) &&
                                    pair.incomingClip?.source != CanvasSource.SPOTIFY &&
                                    (pair.liveIncoming || autoMixFrames?.incoming != null)
                                ) (1f - pair.reveal()) * clipTransitionAlpha()
                                else clipTransitionAlpha()
                            },
                            // A full-screen Spotify Canvas holds its frame for a beat
                            // once the player has come all the way up, rather than
                            // setting off with the end of the movement.
                            resumeDelayMs = if (!standby && fullscreen) SPOTIFY_CANVAS_RESUME_DELAY_MS else 0L,
                            startPositionMs = stillStart?.positionMs ?: 0L,
                            revealInstantly = standby || stillStart != null,
                            captureStill = if (standby) captureStandby(clip) else
                                !staticCanvasMix && stillMoving && (!fullscreen || (gesturePair != null && gesturePair.gestureOutgoing == null)),
                            onStillCaptured = { image, position ->
                                if (standby || fullscreen) retainGestureStill(clip, standby, image, position)
                                else onStillCaptured(image, position)
                            },
                            onResumed = {
                                if (standby) pair?.gestureIncoming = null
                                else if (fullscreen) pair?.gestureOutgoing = null
                                else onClipResumed()
                            },
                            onRenderedChanged = {
                                if (standby) pair?.reportIncoming(it) else {
                                    canvasSurfaceRendered = it
                                    pair?.reportOutgoing(it)
                                }
                            },
                            nowPlaying = true,
                            organicReveal = if (standby) {
                                pair?.standbyReveal(staticHeroUnderlay != null || (matchedLiveHero && !stillMoving))
                            } else if (fullBleedArt && heroIncomingStill != null && !stillMoving && gesturePair == null) {
                                pair?.outgoingStillBannerReveal(
                                    autoMixFrames,
                                    IntSize(playerBounds.width, with(density) { heroHeight.roundToPx() }),
                                    activeHeroFadeFraction(),
                                    clipTransitionAlpha,
                                )
                            } else null,
                            // Frames only for a mesh that will use them.
                            frameCapturePx = if (!standby && canvasOwnsAmbient && tintsOffClip && !fullscreen) {
                                CANVAS_FRAME_CAPTURE_PX
                            } else {
                                0
                            },
                            onFrameCaptured = {
                                if (!standby && canvasOwnsAmbient && !fullscreen &&
                                    !lyricsOpen && !queueOpen && !queueDragging
                                ) canvasFrame = it
                            },
                            // The full-screen Spotify video has no mesh to re-tint.
                            // Keeping this null also removes the old three-second GPU
                            // readback cadence from this provider alone.
                            refreshFrameEveryMs = if (
                                standby || !canvasOwnsAmbient || fullscreen || lyricsOpen || queueOpen ||
                                queueDragging || dockMoving
                            ) {
                                null
                            } else {
                                meshRefreshMs
                            },
                            onCoverChanged = { if (!standby) canvasCover.floatValue = it },
                            bottomFade = when {
                                fullscreen -> 0f
                                portrait -> clipFade.fadeFraction
                                else -> activeHeroFadeFraction()
                            },
                            bottomFadeEndPx = if (portrait) clipFade.fadeEndPx else null,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .then(
                                    if (fullscreen || portrait) Modifier.fillMaxSize()
                                    else Modifier.fillMaxWidth().height(heroHeight),
                                )
                                .hazeSource(playerHaze),
                        )
                    }
                }


                if ((artworkMeshBackdrop || appThemeBackdrop) && clipPortrait && canvasAspect < PORTRAIT_SCRIM_MAX_ASPECT) {
                    // A clip tall enough to run on under the controls stays visible
                    // through them; a plain scrim protects text and touch targets
                    // without erasing the video. A 3:4 cover has stopped by then.
                    Box(
                        Modifier.matchParentSize()
                            .graphicsLayer {
                                alpha = canvasCover.floatValue * (1f - 2f * p()).coerceIn(0f, 1f) * dockFade()
                            }
                            .background(PortraitClipScrim),
                    )
                }

                // Spotify Canvas keeps its pixels sharp across the whole phone. Pure
                // glass blur belongs only under the temporary lower control deck,
                // above the video. When the deck slides away this layer leaves with
                // it as well.
                AnimatedVisibility(
                    visible = spotifyCanvasPresentation && spotifyCanvasControlsOpen,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.56f),
                    enter = fadeIn(tween(SPOTIFY_CANVAS_CONTROLS_ANIMATION_MS)) + playerDeckSlideIn(),
                    exit = fadeOut(tween(SPOTIFY_CANVAS_CONTROLS_ANIMATION_MS)) + playerDeckSlideOut(),
                ) {
                    // Subscribe only while Spotify's glass layer exists. Static art and
                    // non-Spotify motion covers do not observe this new state at all.
                    val reduceDynamicBlur by PlayerSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                // Flat, too, while a drawer or the ⋯ menu is up: those
                                // blur the playing Canvas live themselves, and the
                                // deck's glass under them would be a second live blur
                                // of the same video for a deck nobody can see.
                                if (reduceDynamicBlur || !renderEffectBlurSupported || overlayOpen.value) {
                                    // A real backdrop RenderEffect is unavailable on
                                    // older Android versions and intentionally skipped
                                    // when dynamic blur is reduced. Retain the deck's
                                    // contrast without paying for a fake blur path,
                                    // while keeping the same progressive top edge as
                                    // the live glass surface.
                                    Modifier.background(
                                        Brush.verticalGradient(
                                            0.00f to Color.Transparent,
                                            SPOTIFY_DECK_TOP_FADE_FRACTION to Color.Black.copy(alpha = 0.40f),
                                            1.00f to Color.Black.copy(alpha = 0.40f),
                                        ),
                                    )
                                } else {
                                    Modifier.optimizedHazeEffect(
                                        state = playerHaze,
                                        // Do not use HazeMaterials with Transparent:
                                        // that preset treats transparent RGB as black
                                        // and replaces its alpha with a dark 0.8 tint.
                                        style = HazeStyle(
                                            backgroundColor = Color.Transparent,
                                            tints = emptyList(),
                                            // Canvas stays sharp above the deck; the
                                            // lower glass needs stronger separation
                                            // from a moving video than static artwork.
                                            blurRadius = 48.dp,
                                            noiseFactor = 0f,
                                            fallbackTint = HazeTint(Color.Transparent),
                                        ),
                                    ) {
                                        // This is a continuously changing video, so a
                                        // full third-resolution backdrop is still more
                                        // detail than a 48dp blur can preserve. At 18%
                                        // this processes roughly 30% of the pixels used
                                        // by optimizedHazeEffect's normal 33% path.
                                        inputScale = HazeInputScale.Fixed(0.18f)
                                        canDrawArea = { true }
                                        mask = Brush.verticalGradient(
                                            0.00f to Color.Transparent,
                                            SPOTIFY_DECK_TOP_FADE_FRACTION to Color.Black,
                                            1.00f to Color.Black,
                                        )
                                    }
                                },
                            ),
                    )
                }

                // While the control deck is up, the whole Canvas sits under a flat 50%
                // dim so the buttons and text read against any clip. It fades out as
                // the deck collapses to the full-screen video, and back in with the
                // deck, on the deck's own timing. Alpha is read in the draw phase, so
                // the fade never recomposes the player. Drawn above the glass deck, not
                // under it: the deck's blur samples the video layer itself, so a dim
                // beneath it never reached the glass and the deck stayed bright.
                val spotifyCanvasDim = animateFloatAsState(
                    targetValue = if (spotifyCanvasPresentation && spotifyCanvasControlsOpen) 0.5f else 0f,
                    animationSpec = tween(SPOTIFY_CANVAS_CONTROLS_ANIMATION_MS),
                    label = "spotifyCanvasDim",
                )
                val spotifyCanvasDimShowing by remember { derivedStateOf { spotifyCanvasDim.value > 0f } }
                if (spotifyCanvasPresentation || spotifyCanvasDimShowing) {
                    Box(
                        Modifier.matchParentSize()
                            .graphicsLayer { alpha = spotifyCanvasDim.value }
                            .background(Color.Black),
                    )
                }
                }
            }
        }
    }
}