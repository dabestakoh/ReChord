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
import com.music.bitchord.ui.effects.LocalGraphicsEffects
import com.music.bitchord.ui.player.controls.BottomSeekToast
import com.music.bitchord.ui.player.controls.LocalPlayerSeekSession
import com.music.bitchord.ui.player.controls.NowPlayingVisualizer
import com.music.bitchord.ui.player.controls.doubleTapArtworkSeek
import com.music.bitchord.ui.player.controls.isNowPlayingVisualizerAllowed
import com.music.bitchord.ui.player.controls.rememberPlayerSeekSession
import com.music.bitchord.ui.player.layouts.NowPlayingLayoutHost
import com.music.bitchord.ui.player.layouts.common.LayoutAutoMixHost
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.common.openLayoutOnHold
import com.music.bitchord.ui.player.layouts.common.swipeIdentity
import com.music.bitchord.ui.player.layouts.layoutAccent
import com.music.bitchord.ui.player.layouts.layoutAccentMs
import com.music.bitchord.ui.player.layouts.layoutBlendsSongs
import com.music.bitchord.ui.player.layouts.common.PlayerPane
import com.music.bitchord.ui.player.lyrics.LocalPosterTitleTarget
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
import com.music.bitchord.ui.haptics.Haptics
import com.music.bitchord.ui.player.ARTWORK_DRAG_SHRINK_SCALE
import com.music.bitchord.ui.player.ARTWORK_EXPANDED_SCALE
import com.music.bitchord.ui.player.ARTWORK_PAUSE_SHRINK_SCALE
import com.music.bitchord.ui.player.ARTWORK_SCALE_DURATION_MS
import com.music.bitchord.ui.player.ArtworkScaleEasing
import com.music.bitchord.ui.player.NowPlayingArgs
import com.music.bitchord.ui.player.NowPlayingMediaState
import com.music.bitchord.ui.player.NowPlayingModals
import com.music.bitchord.ui.player.NowPlayingPanelState
import com.music.bitchord.ui.player.NowPlayingPrefs
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.controls.BestPartPill
import com.music.bitchord.ui.player.controls.NerdAndAutomixStats
import com.music.bitchord.ui.player.controls.PlaybackQualityLabel
import com.music.bitchord.ui.player.controls.PlayerScrubber
import com.music.bitchord.ui.player.controls.TransportRow
import com.music.bitchord.ui.player.controls.VolumeRow
import com.music.bitchord.ui.player.controls.playbackOriginText
import com.music.bitchord.ui.player.lyrics.CurrentLyricStrip
import com.music.bitchord.ui.player.panels.FullscreenVideoPlayer
import com.music.bitchord.ui.player.panels.InlineVideoSurfaceContent
import com.music.bitchord.ui.player.panels.MAX_VIDEO_CONTAINER_ASPECT
import com.music.bitchord.ui.player.panels.MIN_VIDEO_CONTAINER_ASPECT

@Composable
internal fun NowPlayingFullscreenVideoContent(
    args: NowPlayingArgs,
    prefs: NowPlayingPrefs,
    modals: NowPlayingModals,
    media: NowPlayingMediaState,
    hero: NowPlayingHeroAndDockState,
) = with(args) {
    with(prefs) {
        with(modals) {
            with(media) {
                with(hero) {
            val versionAligning by PlayerSettings.versionAlignmentInProgress.collectAsStateWithLifecycle()
            val transitionWindow by PlayerSettings.smartTransitionWindow.collectAsStateWithLifecycle()
            val seekSession = rememberPlayerSeekSession(song.videoId)
            CompositionLocalProvider(LocalPlayerSeekSession provides seekSession) {
            Box(modifier = Modifier.fillMaxSize().then(dockHost)) {
                FullscreenVideoPlayer(
                    song = song,
                    pictureId = pictureId.takeIf { videoMode },
                    status = videoStatus,
                    showArtworkUntilReady = fullVideoMode,
                    isPlaying = isPlaying,
                    artRequest = art.request,
                    rendered = videoRendered,
                    onRenderedChanged = { videoRendered = it },
                    onExitFullscreen = {
                        exitFullscreen()
                        if (fullVideoMode) onExitVideoMode()
                    },
                    onOpenQuality = { showVideoQuality = true },
                    durationMs = durationMs,
                    currentPositionMs = { (shown() * durationMs).toLong() },
                    controlsLocked = controlsLocked,
                    onBlockedControl = onBlockedControl,
                    onSeek = onSeek,
                    reduceAnimation = reduceAnimation,
                    scrubber = {
                        PlayerScrubber(
                            shown = shown,
                            durationMs = durationMs,
                            loading = versionAligning || audioVersionSwitching,
                            mixing = mixing && !scrub.scrubbing,
                            transitionWindow = transitionWindow
                                ?.takeIf { !scrub.scrubbing && it.end > it.start }
                                ?.let { it.start..it.end },
                            onScrub = onScrub,
                            onScrubFinished = onScrubFinished,
                            previewSeekbarStyle = previewSeekbarStyle,
                        ) {
                            PlaybackQualityLabel(
                                song = song,
                                isLoading = isLoading,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(horizontal = 8.dp),
                            )
                        }
                    },
                    transport = {
                        TransportRow(
                            isPlaying = isPlaying,
                            isLoading = isLoading || audioVersionSwitching,
                            previousEnabled = !controlsLocked && (hasPrevious || pastRestartPoint),
                            nextEnabled = !controlsLocked && hasNext,
                            onPrevious = onPrevious,
                            onPlayPause = onPlayPause,
                            onNext = onNext,
                            compact = true,
                            trackId = song.videoId,
                            durationMs = durationMs,
                            currentPositionMs = { (shown() * durationMs).toLong() },
                            controlsLocked = controlsLocked,
                            onBlockedControl = onBlockedControl,
                            onSeek = onSeek,
                        )
                    },
                )
                BottomSeekToast(
                    feedback = seekSession.feedback,
                    reduceAnimation = reduceAnimation,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 16.dp),
                )
            }
            }
                }
            }
        }
    }
}

@Composable
internal fun NowPlayingAlternateLayoutContent(
    args: NowPlayingArgs,
    prefs: NowPlayingPrefs,
    modals: NowPlayingModals,
    media: NowPlayingMediaState,
    panel: NowPlayingPanelState,
    hero: NowPlayingHeroAndDockState,
    embeddedLyrics: @Composable (Boolean, (Boolean) -> Unit) -> Unit,
    embeddedQueue: @Composable (Boolean, (Boolean) -> Unit) -> Unit,
    playerActions: @Composable (Boolean) -> Unit,
) = with(args) {
    with(prefs) {
        with(modals) {
            with(media) {
                with(panel) {
                    with(hero) {
            val seekSession = if (layoutPreview) null else rememberPlayerSeekSession(song.videoId)
            CompositionLocalProvider(LocalPlayerSeekSession provides seekSession) {
            Box(Modifier.fillMaxSize().then(dockHost)) {
                LayoutAutoMixHost(
                    enabled = layoutBlendsSongs(layout),
                    coverEntry = coverEntry,
                    art = art,
                    artworkGate = artworkGate,
                    ambient = ambient,
                    canvasPair = pair,
                    staticCanvasMix = staticCanvasMix,
                    freezeOutgoingCanvas = freezeOutgoingCanvas,
                    retiringCanvasUrl = retiringCanvas?.url,
                    retiringCanvasAlpha = retiringCanvasAlpha,
                    canvasRenderedState = canvasRenderedState,
                ) {
                    NowPlayingLayoutHost(
                        layout,
                        LayoutPlayerArgs(
                            song = song,
                            previousSong = queue.getOrNull(queueIndex - 1).takeIf { queueIndex > 0 && hasPrevious },
                            nextSong = queue.getOrNull(queueIndex + 1).takeIf { queueIndex >= 0 && hasNext },
                            durationMs = durationMs,
                            artwork = art.request.takeIf { remoteArt != null },
                            artworkUrl = remoteArt,
                            artPx = artPx,
                            theme = playerTheme,
                            movingCover = canvas.takeIf { layout == NowPlayingLayout.POSTER && posterAnimatedArtwork && !reduceAnimation },
                            isPlaying = isPlaying,
                            isLoading = isLoading || audioVersionSwitching,
                            liked = likeStatus == LikeStatus.LIKE,
                            canLike = canLike,
                            previousEnabled = !controlsLocked && (hasPrevious || pastRestartPoint),
                            nextEnabled = !controlsLocked && hasNext,
                            canSeek = durationMs > 0L && !controlsLocked,
                            onSeek = onSeek,
                            shown = shown,
                            onScrub = onScrub,
                            onScrubFinished = onScrubFinished,
                            onScrubCanceled = scrub::cancel,
                            onFavorite = onToggleLike,
                            onPrevious = onPrevious,
                            onSwipePrevious = onSwipePrevious,
                            onPlayPause = onPlayPause,
                            onNext = onNext,
                            onMenu = onOpenMenu,
                            onOpenPicker = openLayoutPicker,
                            reduceAnimation = reduceAnimation,
                            coverAccent = accentTarget,
                            coverPalette = resolvedAccent ?: Color.Unspecified,
                            statusScrimAlpha = artworkStatusScrimAlpha,
                            pane = when {
                                lyricsOpen -> PlayerPane.Lyrics
                                queueOpen -> PlayerPane.Queue
                                else -> PlayerPane.Main
                            },
                            lyricsPane = { active -> embeddedLyrics(active) { lyricsScrolling = it } },
                            queuePane = { active -> embeddedQueue(active) { queueScrolling = it } },
                            controlsVisible = !lyricPicker.picking &&
                                (!lyricsOpen || lyricsControlsOpen) &&
                                (!queueOpen || (queueControlsOpen && !queueSelection.active)),
                            controlsReveal = playerDeckReveal,
                            controlsLocked = controlsLocked,
                            onBlockedControl = onBlockedControl,
                            panelGestures = playerPanelGestures,
                            onArtworkBand = { bounds ->
                                dismissBandTop = bounds.top
                                dismissBandBottom = bounds.bottom
                            },
                            queuePreview = if (queueDragging) ({ queueSlide.floatValue }) else null,
                            onDismissPane = { queueSelection.clear(); queueOpen = false; closeLyrics() },
                            playbackOrigin = if (hideSongStatus) null else playbackOriginText(song, playedBy),
                            onOpenPlaybackOrigin = openPlaybackOrigin,
                            onOpenAlbum = onOpenAlbum,
                            onOpenArtist = onOpenArtist,
                            playRequested = wantsPlayback,
                            dock = dock,
                            lyrics = {
                                key(song.videoId) {
                                    if (layout == NowPlayingLayout.POSTER) {
                                        PosterLyricsSlot(
                                            spotlightLines = lyricsTranslation.primaryLines
                                                .takeIf { syncedLyricsEnabled }.orEmpty(),
                                            spotlightSubTracks = lyricsTranslation.subTracks
                                                .takeIf { syncedLyricsEnabled }.orEmpty(),
                                            displayedLines = lyricsTranslation.displayedLyrics,
                                            syncedLyricsEnabled = syncedLyricsEnabled,
                                            hideLyricsPreview = hideLyricsPreview,
                                            title = song.title,
                                            trackKey = song.videoId,
                                            playhead = lyricsPlayhead,
                                            isPlaying = isPlaying && position.advancing,
                                            lyricsUnavailable = lyricsUnavailable,
                                            loadingText = lyricsLoadingText,
                                            onOpenLyrics = openLyrics,
                                            titleTargetCoords = LocalPosterTitleTarget.current,
                                            landscape = sideways,
                                        )
                                    } else if (syncedLyricsEnabled && !hideLyricsPreview) {
                                        CurrentLyricStrip(
                                            lines = lyricsTranslation.displayedLyrics,
                                            trackKey = song.videoId,
                                            playhead = lyricsPlayhead,
                                            isPlaying = isPlaying && position.advancing,
                                            lyricsUnavailable = lyricsUnavailable,
                                            loadingText = lyricsLoadingText,
                                            onClick = openLyrics,
                                            verticalNudge = 0.dp,
                                        )
                                    }
                                }
                            },
                            volume = if (hideVolumeBar) null else {
                                { VolumeRow({ volume.level.value }, onVolumeChange, onVolumeChangeFinished) }
                            },
                            quality = { PlaybackQualityLabel(song = song, isLoading = isLoading, reserveSpace = true) },
                            bestPart = { BestPartPill(song, position, null, onSeek, overlayOpen = { overlayOpen.value }) },
                            actions = playerActions,
                            landscape = sideways,
                            onToggleRotate = onToggleRotate,
                            videoAspect = videoAspectState.value,
                            videoSquare = squareVideo,
                            video = if (videoPresentation) {
                                {
                                    InlineVideoSurfaceContent(
                                        pictureId = pictureId,
                                        videoMode = videoMode,
                                        videoRendered = videoRendered,
                                        fullVideoSearching = fullVideoSearching,
                                        squareVideo = squareVideo,
                                        videoStatus = videoStatus,
                                        showCornerControls = true,
                                        onRenderedChanged = { videoRendered = it },
                                        onToggleFullscreen = enterFullscreen,
                                        onOpenQuality = { showVideoQuality = true },
                                        onToggleAspectRatio = toggleVideoAspect,
                                    )
                                }
                            } else null,
                        ),
                    )
                }
            }
            }
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalHazeApi::class, ExperimentalHazeMaterialsApi::class)
internal fun NowPlayingLandscapeBranch(
    args: NowPlayingArgs,
    prefs: NowPlayingPrefs,
    modals: NowPlayingModals,
    media: NowPlayingMediaState,
    panel: NowPlayingPanelState,
    hero: NowPlayingHeroAndDockState,
    embeddedLyrics: @Composable (Boolean, (Boolean) -> Unit) -> Unit,
    embeddedQueue: @Composable (Boolean, (Boolean) -> Unit) -> Unit,
    playerActions: @Composable (Boolean) -> Unit,
) = with(args) {
    with(prefs) {
        with(modals) {
            with(media) {
                with(panel) {
                    with(hero) {
                        val density = LocalDensity.current
                        val seekSession = if (layoutPreview) null else rememberPlayerSeekSession(song.videoId)
                        CompositionLocalProvider(LocalPlayerSeekSession provides seekSession) {
            val landscapeFullBleed = fullBleedArt && !videoPresentation
            // Paused always wins outright over a scrub in progress — see
            // [ARTWORK_PAUSE_SHRINK_SCALE]. Keep video and full-bleed modes unscaled.
            val landscapeArtScale by animateFloatAsState(
                targetValue = when {
                    videoPresentation || landscapeFullBleed || layoutPreview -> ARTWORK_EXPANDED_SCALE
                    !isPlaying -> ARTWORK_PAUSE_SHRINK_SCALE
                    scrub.scrubbing -> ARTWORK_DRAG_SHRINK_SCALE
                    else -> ARTWORK_EXPANDED_SCALE
                },
                animationSpec = tween(durationMillis = ARTWORK_SCALE_DURATION_MS, easing = ArtworkScaleEasing),
                label = "landscapeArtworkScale",
            )
            val versionAligning by PlayerSettings.versionAlignmentInProgress.collectAsStateWithLifecycle()
            val transitionWindow by PlayerSettings.smartTransitionWindow.collectAsStateWithLifecycle()
            val panelOpen = lyricsOpen || queueOpen

            // Where the sleeve is drawn this frame on its way to or from the mini
            // player's cover, or null when it can't be worked out.
            //
            // Unlike the portrait sleeve, this one keeps its layout and is carried:
            // it is square and so is the cover, so a move and a scale take it the
            // whole way, with nothing about the picture's crop to re-lay out. It
            // rides as much of the sheet's travel as it can without passing the
            // cover — the same share, for the same reason, as the portrait
            // sleeve's `dockRide`.
            fun landscapeDockPose(): LandscapeDockPose? {
                if (dock == null) return null
                val anchor = dockFrame.anchor ?: return null
                val host = dockFrame.host?.takeIf { it.isAttached } ?: return null
                val sleeve = dockFrame.landscapeArt?.takeIf { it.isAttached } ?: return null
                val offset = (dock.offset() ?: return null).toInt().toFloat()
                if (sleeve.size.width <= 0) return null
                val open = Rect(
                    offset = anchor + host.localPositionOf(sleeve, Offset.Zero),
                    size = Size(sleeve.size.width.toFloat(), sleeve.size.height.toFloat()),
                )
                val rect = dock.artworkInFlight(open) ?: return null
                // In the player's own pixels, where it sits this frame.
                return LandscapeDockPose(
                    left = rect.left - anchor.x,
                    top = rect.top - anchor.y - offset,
                    scale = rect.width / open.width,
                )
            }
            // The sleeve's corner as laid out, rounding off into the cover's as it
            // lands. Laid out at full size and drawn scaled, so asked for as the
            // radius that comes out right once it has been scaled.
            val landscapeArtShape: () -> Shape = {
                val targetCorner = if (landscapeFullBleed) 0.dp else LANDSCAPE_ART_CORNER
                val t = dockT()
                if (dock == null || t >= 1f) {
                    dockFrame.cornerShape(targetCorner)
                } else {
                    val scale = landscapeDockPose()?.scale?.takeIf { it > 0f } ?: 1f
                    dockFrame.cornerShape(lerp(dock.miniArtCorner(), targetCorner, t) / scale)
                }
            }

            Box(modifier = Modifier.fillMaxSize().then(dockHost)) {
                LandscapePlayerLayout(
                    pane = when {
                        lyricsOpen -> PlayerPane.Lyrics
                        queueOpen -> PlayerPane.Queue
                        else -> PlayerPane.Main
                    },
                    artworkAspect = when {
                        videoPresentation -> if (squareVideo) 1f else videoAspectState.value.coerceIn(MIN_VIDEO_CONTAINER_ASPECT, MAX_VIDEO_CONTAINER_ASPECT)
                        nativeAspectArt && !landscapeFullBleed -> art.nativeAspect
                        else -> 1f
                    },
                    fullBleed = landscapeFullBleed,
                    layoutPreview = layoutPreview,
                    handleModifier = layoutHold,
                    background = { backgroundModifier ->
                        // The whole screen is the sheets' frost source: there is
                        // no full-bleed banner here to be it instead.
                        LandscapeThemedBackdrop(
                            playerTheme = playerTheme,
                            artPx = artPx,
                            ambient = ambient,
                            entry = coverEntry,
                            trackKey = song.videoId,
                            imageUrl = remoteArt,
                            canvasFrame = { canvasFrame.takeIf { canvasOwnsAmbient } },
                            canvasKey = ambientCanvasKey,
                            fullArtworkBlurContent = fullArtworkBlurContent,
                            isPlaying = isPlaying,
                            paused = dockMoving || overlayOpen.value || layoutPreview || panelOpen,
                            reduceAnimation = reduceAnimation,
                            modifier = backgroundModifier
                                .recordBackdrop(backdropLayer)
                                .then(
                                    if (frostOff) Modifier else Modifier
                                        .hazeSource(playerHaze)
                                        .hazeSource(queueHaze, zIndex = -1f),
                                ),
                        )
                    },
                    artwork = { artworkModifier ->
                        LandscapeArtwork(
                            art = art,
                            autoMixFrames = autoMixFrames,
                            artLoaded = coverLoaded(),
                            canvas = canvas,
                            canvasPair = pair,
                            canvasRendered = canvasRendered,
                            isPlaying = isPlaying,
                            onCanvasRenderedChange = { canvasSurfaceRendered = it },
                            hideCanvas = staticCanvasMix,
                            hiddenCanvasAlpha = { if (canvasRetiring) retiringCanvasAlpha() else 0f },
                            freezeCanvas = freezeOutgoingCanvas,
                            transitionAlpha = dockFade,
                            transitionStill = { still()?.image },
                            transitionStillVisible = { dockMoving && stillTakesOver() },
                            captureStill = dockMoving,
                            onStillCaptured = onStillCaptured,
                            onClipResumed = onClipResumed,
                            // A clip decoding behind a player on its way to the
                            // bar is work nobody sees — see [dockMoving].
                            pausedForTransition = dockMoving || overlayOpen.value,
                            sleeveShape = landscapeArtShape,
                            // Let go of on the way to the mini player, whose
                            // cover sits flat in its bar.
                            shadowFraction = dockT,
                            videoRendered = videoRendered && videoMode,
                            video = if (videoPresentation) {
                                {
                                    WhileShown({ !docking() }) {
                                        InlineVideoSurfaceContent(
                                            pictureId = pictureId,
                                            videoMode = videoMode,
                                            videoRendered = videoRendered,
                                            fullVideoSearching = fullVideoSearching,
                                            squareVideo = squareVideo,
                                            videoStatus = videoStatus,
                                            showCornerControls = !panelOpen,
                                            onRenderedChanged = { videoRendered = it },
                                            onToggleFullscreen = enterFullscreen,
                                            onOpenQuality = { showVideoQuality = true },
                                            onToggleAspectRatio = toggleVideoAspect,
                                        )
                                    }
                                }
                            } else null,
                            coverOffsetFraction = if (!videoPresentation) ({ if (docking()) 0f else defaultCoverSwipe.swipe.artworkOffset(song) }) else null,
                            prevCover = defaultCoverSwipe.previousRequest ?: defaultCoverSwipe.previousArt,
                            nextCover = defaultCoverSwipe.nextRequest ?: defaultCoverSwipe.nextArt,
                            prevKey = defaultCoverSwipe.previousSong?.swipeIdentity,
                            nextKey = defaultCoverSwipe.nextSong?.swipeIdentity,
                            fullBleed = landscapeFullBleed,
                            shadowTint = resolvedAccent ?: accentTarget,
                            modifier = artworkModifier
                                .onSizeChanged { defaultCoverSwipe.artworkWidthPx = it.width.toFloat() }
                                .then(
                                    if (dock != null) {
                                        Modifier.onGloballyPositioned { dockFrame.landscapeArt = it }
                                    } else {
                                        Modifier
                                    },
                                )
                                // While it docks the sleeve is drawn by the player
                                // itself, over everything and outside the player's
                                // fade — see [dockHost] — at the place and size
                                // [landscapeDockPose] gives it.
                                .drawWithContent {
                                    val pose = if (docking()) landscapeDockPose() else null
                                    if (pose != null) {
                                        dockFrame.portalLeft = pose.left
                                        dockFrame.portalTop = pose.top
                                        dockFrame.portalScale = pose.scale
                                        sleeveLayer.record { this@drawWithContent.drawContent() }
                                    } else {
                                        if (docking()) {
                                            // Nowhere to fly to this frame: the
                                            // portal draws nothing rather than a
                                            // stale copy.
                                            dockFrame.portalScale = 0f
                                        }
                                        drawContent()
                                    }
                                }
                                .then(skipSwipeGesture)
                                .graphicsLayer {
                                    // The paused shrink and the swipe nudge are
                                    // let go of on the way, as the portrait
                                    // sleeve's are: the cover does neither.
                                    val t = dockT()
                                    val scale = if (t >= 1f) landscapeArtScale else 1f + (landscapeArtScale - 1f) * t
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = if (t >= 1f) swipeSettle.value else swipeSettle.value * t
                                }
                                // With a panel up the sleeve is the way back to
                                // the player, as the portrait thumbnail is.
                                .then(
                                    if (panelOpen) {
                                        Modifier
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                            ) {
                                                queueOpen = false
                                                closeLyrics()
                                            }
                                    } else {
                                        layoutHold.doubleTapArtworkSeek(
                                            enabled = !layoutPreview && durationMs > 0L,
                                            trackId = song.videoId,
                                            durationMs = durationMs,
                                            currentPositionMs = { (shown() * durationMs).toLong() },
                                            controlsLocked = controlsLocked,
                                            onBlockedControl = onBlockedControl,
                                            onSeek = onSeek,
                                            reduceAnimation = reduceAnimation,
                                        )
                                    },
                                ),
                        ) {
                            // Only the Best Part pill overlaps the artwork; Stats
                            // for Nerds + Automix live cleanly at the bottom of the
                            // right pane so they never cover the sleeve.
                            if (!landscapeFullBleed) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                        // Faded with the player rather than flown with
                                        // the sleeve: the cover in the bar has none.
                                        .graphicsLayer { alpha = if (panelOpen) 0f else dockFade() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BestPartPill(song, position, playerHaze, onSeek, overlayOpen = { overlayOpen.value })
                                }
                            }
                        }
                    },
                    actions = { compactToFit -> playerActions(compactToFit) },
                    leftFooterOverlay = if (landscapeFullBleed) {
                        {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer { alpha = if (panelOpen) 0f else dockFade() },
                                contentAlignment = Alignment.Center,
                            ) {
                                BestPartPill(song, position, playerHaze, onSeek, overlayOpen = { overlayOpen.value })
                            }
                        }
                    } else null,
                    mainPane = { compact ->
                        LandscapeMainPane(
                            compact = compact,
                            caption = if (hideSongStatus) null else playbackOriginText(song, playedBy),
                            onOpenCaption = openPlaybackOrigin,
                            credits = {
                                LandscapeCredits(
                                    song = song,
                                    infoTransition = infoTransition,
                                    signedIn = signedIn,
                                    likeStatus = likeStatus,
                                    canLike = canLike,
                                    showRevertCue = showRevertCue,
                                    onToggleLike = onToggleLike,
                                    onOpenMenu = onOpenMenu,
                                    onOpenAlbum = onOpenAlbum,
                                    onOpenArtist = onOpenArtist,
                                    hazeState = playerHaze,
                                    overlayOpen = { overlayOpen.value },
                                )
                            },
                            lyricStrip = if (syncedLyricsEnabled && !hideLyricsPreview) {
                                {
                                    CurrentLyricStrip(
                                        lines = lyricsTranslation.displayedLyrics,
                                        trackKey = song.videoId,
                                        playhead = lyricsPlayhead,
                                        isPlaying = isPlaying && position.advancing,
                                        lyricsUnavailable = lyricsUnavailable,
                                        loadingText = lyricsLoadingText,
                                        onClick = openLyrics,
                                    )
                                }
                            } else {
                                null
                            },
                            lyricSlotHeight = lyricSlotHeight,
                            clipLyricSlot = lyricsStyle != LyricsStyle.DEFAULT,
                            originHeight = portraitOriginHeight.coerceAtLeast(18.dp),
                            visualizer = if (
                                !compact &&
                                !layoutPreview &&
                                !videoMode &&
                                isNowPlayingVisualizerAllowed(
                                    audioVisualizerEnabled = LocalGraphicsEffects.current.audioVisualizer,
                                    reduceAnimation = reduceAnimation,
                                    lyricsOpen = lyricsOpen,
                                    queueOpen = queueOpen,
                                    containerHeightDp = windowHeight.value,
                                )
                            ) {
                                {
                                    NowPlayingVisualizer(
                                        isPlaying = isPlaying && position.advancing && !overlayOpen.value && !dockMoving,
                                        reduceAnimation = reduceAnimation,
                                        visible = true,
                                        tint = resolvedAccent ?: accentTarget,
                                    )
                                }
                            } else {
                                null
                            },
                            scrubber = {
                                PlayerScrubber(
                                    shown = shown,
                                    durationMs = durationMs,
                                    loading = versionAligning || audioVersionSwitching,
                                    mixing = mixing && !scrub.scrubbing,
                                    transitionWindow = transitionWindow
                                        ?.takeIf { !scrub.scrubbing && it.end > it.start }
                                        ?.let { it.start..it.end },
                                    onScrub = onScrub,
                                    onScrubFinished = onScrubFinished,
                                    previewSeekbarStyle = previewSeekbarStyle,
                                ) {
                                    PlaybackQualityLabel(
                                        song = song,
                                        isLoading = isLoading,
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .padding(horizontal = 8.dp),
                                    )
                                }
                            },
                            transport = {
                                TransportRow(
                                    isPlaying = isPlaying,
                                    isLoading = isLoading || audioVersionSwitching,
                                    previousEnabled = !controlsLocked &&
                                        (hasPrevious || pastRestartPoint),
                                    nextEnabled = !controlsLocked && hasNext,
                                    onPrevious = onPrevious,
                                    onPlayPause = onPlayPause,
                                    onNext = onNext,
                                    compact = compact,
                                    animationsActive = !panelOpen,
                                    trackId = song.videoId,
                                    durationMs = durationMs,
                                    currentPositionMs = { (shown() * durationMs).toLong() },
                                    controlsLocked = controlsLocked,
                                    onBlockedControl = onBlockedControl,
                                    onSeek = onSeek,
                                )
                            },
                            volume = if (hideVolumeBar) {
                                null
                            } else {
                                {
                                    VolumeRow(
                                        value = { volume.level.value },
                                        onValueChange = onVolumeChange,
                                        onValueChangeFinished = onVolumeChangeFinished,
                                    )
                                }
                            },
                            nerdStats = if (showNerdStats) {
                                {
                                    NerdAndAutomixStats(
                                        song = song,
                                        modifier = Modifier.fillMaxWidth(),
                                        reserveSpace = true,
                                    )
                                }
                            } else {
                                null
                            },
                        )
                    },
                    lyricsPane = { embeddedLyrics(true) {} },
                    queuePane = { embeddedQueue(true) {} },
                )
                if (seekSession != null) {
                    BottomSeekToast(
                        feedback = seekSession.feedback,
                        reduceAnimation = reduceAnimation,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 16.dp),
                    )
                }
            }
                        }
                    }
                }
            }
        }
    }
}