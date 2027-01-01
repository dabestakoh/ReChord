package com.music.bitchord.ui.player

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.Constraints
import com.music.bitchord.ui.effects.LocalGraphicsEffects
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
import com.music.bitchord.ui.player.layouts.common.LayoutAutoMixHost
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.common.openLayoutOnHold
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.music.bitchord.ui.player.automix.AutoMixArtworkGate
import com.music.bitchord.ui.player.automix.AutoMixCanvasPair
import com.music.bitchord.ui.player.automix.AutoMixCanvasTracks
import com.music.bitchord.ui.player.automix.RememberDisplayedAutoMixCanvas
import com.music.bitchord.ui.player.automix.autoMixArtworkGate
import com.music.bitchord.ui.player.automix.coverOccurrence
import com.music.bitchord.ui.player.automix.nowPlayingRendition
import com.music.bitchord.ui.player.automix.rememberAutoMixCanvasPair
import com.music.bitchord.ui.player.controls.rememberControlsLocked
import com.music.bitchord.ui.player.layouts.standard.AUTOMIX_CANVAS_RETIRE_MS
import com.music.bitchord.ui.player.layouts.standard.MESH_REFRESH_MS
import com.music.bitchord.ui.player.lyrics.LyricPlayhead
import com.music.bitchord.ui.player.lyrics.adjustedLyricsSeekTarget
import com.music.bitchord.ui.player.lyrics.effectiveLyricsOffsetMs
import com.music.bitchord.ui.player.lyrics.rememberLyricPlayhead
import com.music.bitchord.ui.player.panels.QueueBulkAction
import com.music.bitchord.ui.player.panels.QueueSelectionState

internal class NowPlayingArgs(
    val song: Song,
    val playedBy: String?,
    val isPlaying: Boolean,
    val isLoading: Boolean,
    val position: PlaybackPosition,
    val durationMs: Long,
    val audioVersionSwitching: Boolean,
    val qualityUpgraded: Boolean,
    val queue: List<Song>,
    val queueIndex: Int,
    val hasPrevious: Boolean,
    val hasNext: Boolean,
    val repeatMode: Int,
    val shuffleEnabled: Boolean,
    val autoplayEnabled: Boolean,
    val autoplayMode: com.music.bitchord.data.model.AutoplayMode,
    val onAutoplayModeChange: ((com.music.bitchord.data.model.AutoplayMode) -> Unit)?,
    val signedIn: Boolean,
    val accountName: String?,
    val likeStatus: LikeStatus,
    val canLike: Boolean,
    val onToggleLike: () -> Unit,
    val onPlayPause: () -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
    val onSwipePrevious: () -> Unit,
    val previousRestarts: () -> Boolean,
    val currentPlaybackSong: () -> Song?,
    val onBlockedControl: () -> Unit,
    val onSeek: (Long) -> Unit,
    val onSeekFraction: (Float) -> Unit,
    val onToggleShuffle: () -> Unit,
    val onCycleRepeat: () -> Unit,
    val onToggleAutoplay: () -> Unit,
    val onJumpTo: (Int) -> Unit,
    val onRemoveFromQueue: (Int) -> Unit,
    val onMoveInQueue: (Int, Int) -> Unit,
    val onQueueDragActiveChange: (Boolean) -> Unit,
    val onClearQueue: () -> Unit,
    val onClearAppendQueue: (() -> Unit)?,
    val onQueueSongMenu: (Int, Song) -> Unit,
    val onQueueSwipeToQueue: suspend (Int, Song) -> Boolean,
    val queueUndoNotice: @Composable (HazeState) -> Unit,
    val onQueueBulkAction: suspend (List<Song>, QueueBulkAction) -> Boolean,
    val onQueueRemoveEntries: suspend (List<QueueEntryIdentity>) -> Boolean,
    val onQueueAddAllToPlaylist: (List<Song>) -> Unit,
    val queueSelectTarget: Pair<Int, Song>?,
    val onConsumeQueueSelect: () -> Unit,
    val onOpenMenu: () -> Unit,
    val onOpenAlbum: (String) -> Unit,
    val onOpenArtist: (browseId: String?, name: String) -> Unit,
    val onOpenPlaybackSource: () -> Unit,
    val onListenTogether: () -> Unit,
    val lyrics: List<LyricLine>?,
    val lyricsSource: LyricsSource?,
    val lyricsProviderStates: Map<LyricsSource, LyricsProviderState>,
    val onSelectLyricsProvider: (LyricsSource) -> Unit,
    val lyricsUnavailable: Boolean,
    val lyricsOffsetOpen: Boolean,
    val onDismissLyricsOffset: () -> Unit,
    val windowWidth: Dp,
    val windowHeight: Dp,
    val menuOpen: () -> Boolean,
    val onLiveCanvasChanged: (Boolean) -> Unit,
    val modifier: Modifier,
    val companionVideoId: String?,
    val layout: NowPlayingLayout,
    val onOpenLayoutPicker: (() -> Unit)?,
    val onToggleRotate: (() -> Unit)?,
    val fullVideoMode: Boolean,
    val fullVideoSearching: Boolean,
    val onExitVideoMode: () -> Unit,
    val layoutPreview: Boolean,
    val previewHideVolume: Boolean?,
    val previewFullBleedArtwork: Boolean?,
    val previewNativeAspectArtwork: Boolean?,
    val previewPlayerTheme: PlayerTheme?,
    val previewSeekbarStyle: SeekbarStyle?,
    val previewArtworkUrl: String?,
    val previewArtPx: Int?,
    val wantsPlayback: Boolean,
)

internal class NowPlayingModals {
    var showAudioPipeline by mutableStateOf(false)
    var showCast by mutableStateOf(false)
    var showAudioOutput by mutableStateOf(false)
    var showVideoQuality by mutableStateOf(false)
    var showLyricsProviders by mutableStateOf(false)
    var showListenTogetherMembers by mutableStateOf(false)
}

internal class NowPlayingPrefs(
    val hideStatusBar: Boolean,
    val syncedLyricsEnabled: Boolean,
    val hideLyricsPreview: Boolean,
    val lyricsOffsetMs: Int,
    val lyricsStyle: LyricsStyle,
    val reduceAnimation: Boolean,
    val hideVolumeBar: Boolean,
    val disableBlendEffects: Boolean,
    val castsShadows: Boolean,
    val lyricSlotHeight: Dp,
    val hideSongStatus: Boolean,
    val showNerdStats: Boolean,
    val spotifyCanvasAutoHide: Boolean,
    val mixing: Boolean,
    val sideways: Boolean,
    val compactPortrait: Boolean,
    val heroFadeFraction: Float,
    val artTitleGap: Dp,
    val artBoxBottomPadding: Dp,
    val deckBottomPadding: Dp,
    val transportTopGap: Dp,
    val transportBottomGap: Dp,
    val volumeBottomGap: Dp,
    val portraitHeaderHeight: Dp,
    val portraitOriginHeight: Dp,
    val fullBleedArt: Boolean,
    val nativeAspectArt: Boolean,
    val playerTheme: PlayerTheme,
    val posterAnimatedArtwork: Boolean,
    val frostOff: Boolean,
)

@Composable
internal fun rememberNowPlayingPrefs(args: NowPlayingArgs): NowPlayingPrefs {
    val density = LocalDensity.current
    val hideStatusBar by PlayerSettings.hideStatusBar.collectAsStateWithLifecycle()
    val syncedLyricsEnabled by PlayerSettings.syncedLyrics.collectAsStateWithLifecycle()
    val hideLyricsPreview by PlayerSettings.hideLyricsPreview.collectAsStateWithLifecycle()
    val perSongOffset by remember(args.song.videoId) {
        PlayerSettings.perSongLyricsOffsets.map { it[args.song.videoId] ?: 0 }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(args.song.videoId) { PlayerSettings.perSongLyricsOffsets.value[args.song.videoId] ?: 0 })
    val globalLyricsOffset by PlayerSettings.lyricsOffsetMs.collectAsStateWithLifecycle()
    val lyricsStyle by PlayerSettings.lyricsStyle.collectAsStateWithLifecycle()
    val reduceAnimation by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
    val savedHideVolumeBar by PlayerSettings.hideVolumeBarFor(args.layout).collectAsStateWithLifecycle()
    val disableBlendEffects by PlayerSettings.disableBlendEffects.collectAsStateWithLifecycle()
    val hideSongStatus by PlayerSettings.hideSongStatus.collectAsStateWithLifecycle()
    val showNerdStats by PlayerSettings.showNerdStats.collectAsStateWithLifecycle()
    val spotifyCanvasAutoHide by PlayerSettings.spotifyCanvasAutoHide.collectAsStateWithLifecycle()
    val mixing by PlayerSettings.smartMixInProgress.collectAsStateWithLifecycle()
    val savedFullBleed by PlayerSettings.fullBleedArtwork.collectAsStateWithLifecycle()
    val savedNativeAspect by PlayerSettings.nativeAspectArtwork.collectAsStateWithLifecycle()
    val savedPlayerTheme by PlayerSettings.playerThemeFor(args.layout).collectAsStateWithLifecycle()
    val posterAnimatedArtwork = if (args.layout == NowPlayingLayout.POSTER) {
        PlayerSettings.posterAnimatedArtwork.collectAsStateWithLifecycle().value
    } else {
        false
    }
    val frostOff by PlayerSettings.reduceDynamicBlur.collectAsStateWithLifecycle()

    val lyricSlotHeight = with(density) {
        MaterialTheme.typography.titleMedium.lineHeight.takeIf { it.isSp }?.toDp() ?: 24.dp
    } + 8.dp
    val sideways = landscapePlayerAvailable(args.windowWidth, args.windowHeight)
    val compactPortrait = !sideways && args.windowHeight < 680.dp
    val portraitHeaderHeight = with(density) {
        val lineHeight = MaterialTheme.typography.titleLarge.lineHeight
        maxOf(HEADER_HEIGHT, (lineHeight.takeIf { it.isSp }?.toDp() ?: 28.dp) * 2)
    }
    val nerdLineHeight = with(density) {
        MaterialTheme.typography.labelSmall.lineHeight.takeIf { it.isSp }?.toDp() ?: 16.dp
    }
    val artTitleGap = if (compactPortrait) 8.dp else 12.dp
    val portraitOriginHeight = if (hideSongStatus) 0.dp else maxOf(18.dp, nerdLineHeight + 2.dp)

    return NowPlayingPrefs(
        hideStatusBar = hideStatusBar,
        syncedLyricsEnabled = syncedLyricsEnabled,
        hideLyricsPreview = hideLyricsPreview,
        lyricsOffsetMs = effectiveLyricsOffsetMs(globalLyricsOffset, perSongOffset),
        lyricsStyle = lyricsStyle,
        reduceAnimation = reduceAnimation,
        hideVolumeBar = args.previewHideVolume ?: savedHideVolumeBar,
        disableBlendEffects = disableBlendEffects,
        castsShadows = LocalGraphicsEffects.current.shadows,
        lyricSlotHeight = lyricSlotHeight,
        hideSongStatus = hideSongStatus,
        showNerdStats = showNerdStats,
        spotifyCanvasAutoHide = spotifyCanvasAutoHide,
        mixing = mixing,
        sideways = sideways,
        compactPortrait = compactPortrait,
        heroFadeFraction = if (compactPortrait) COMPACT_HERO_FADE_FRACTION else HERO_FADE_FRACTION,
        artTitleGap = artTitleGap,
        artBoxBottomPadding = if (compactPortrait) 2.dp else 4.dp,
        deckBottomPadding = if (compactPortrait) 4.dp else 8.dp,
        transportTopGap = if (compactPortrait) 2.dp else 4.dp,
        transportBottomGap = if (compactPortrait) 2.dp else 6.dp,
        volumeBottomGap = if (compactPortrait) 1.dp else 2.dp,
        portraitHeaderHeight = portraitHeaderHeight,
        portraitOriginHeight = portraitOriginHeight,
        fullBleedArt = args.previewFullBleedArtwork ?: savedFullBleed,
        nativeAspectArt = args.previewNativeAspectArtwork ?: savedNativeAspect,
        playerTheme = args.previewPlayerTheme ?: savedPlayerTheme,
        posterAnimatedArtwork = posterAnimatedArtwork,
        frostOff = frostOff,
    )
}

internal class NowPlayingMediaState(
    val playerHaze: HazeState,
    val queueHaze: HazeState,
    val openAudioOutput: () -> Unit,
    val controlsLocked: Boolean,
    val openListenTogetherMembers: () -> Unit,
    val lyricsPlayhead: LyricPlayhead,
    val seekToLyric: (Long) -> Unit,
    val alternateLayout: Boolean,
    val pictureId: String,
    val videoAllowed: Boolean,
    val videoMode: Boolean,
    val videoPresentation: Boolean,
    val squareVideo: Boolean,
    val toggleVideoAspect: () -> Unit,
    val fullCanvasWindow: Boolean,
    val sessionCanvas: CanvasArtwork?,
    val coverEntry: QueueEntryIdentity?,
    val videoRenderedState: androidx.compose.runtime.MutableState<Boolean>,
    val videoAspectState: State<Float>,
    val artworkGate: AutoMixArtworkGate,
    val canvasPair: AutoMixCanvasPair,
    val pair: AutoMixCanvasTracks?,
    val promotedCanvas: AutoMixCanvasTracks?,
    val retiringCanvas: CanvasArtwork?,
    val canvasRetire: Animatable<Float, AnimationVector1D>,
    val canvasRetiring: Boolean,
    val retiringCanvasAlpha: () -> Float,
    val canvas: CanvasArtwork?,
    val staticCanvasMix: Boolean,
    val freezeOutgoingCanvas: Boolean,
    val incomingFullWindow: Boolean,
    val fullscreenInPlace: Boolean,
    val fullscreenRequested: Boolean,
    val videoFullscreen: Boolean,
    val enterFullscreen: () -> Unit,
    val exitFullscreen: () -> Unit,
    val videoStatus: String?,
    val canvasAspectState: MutableFloatState,
    val canvasRenderedState: androidx.compose.runtime.MutableState<Boolean>,
    val canvasRendered: Boolean,
    val canvasFrameState: androidx.compose.runtime.MutableState<ImageBitmap?>,
    val canvasOwnsAmbient: Boolean,
    val ambientCanvasKey: Triple<QueueEntryIdentity?, String?, String>?,
    val spotifyCanvasControlsOpenState: androidx.compose.runtime.MutableState<Boolean>,
    val spotifyCanvasDeckHeightState: androidx.compose.runtime.MutableState<Dp>,
    val spotifyCanvasExpandedTopHeightState: androidx.compose.runtime.MutableState<Dp>,
    val canvasCover: MutableFloatState,
    val tintsOffClip: Boolean,
    val meshRefreshMs: Long?,
    val scrub: PlayerScrub,
    val shown: () -> Float,
    val pastRestartPoint: Boolean,
    val restoredPlayerScreen: LastPlayerScreen,
    val queueOpenState: androidx.compose.runtime.MutableState<Boolean>,
    val queueSelection: QueueSelectionState,
    val lyricsOpenState: androidx.compose.runtime.MutableState<Boolean>,
    val queueSlide: MutableFloatState,
    val playerPrewarmStageState: androidx.compose.runtime.MutableIntState,
) {
    var videoRendered by videoRenderedState
    var canvasAspect by canvasAspectState
    var canvasSurfaceRendered by canvasRenderedState
    var canvasFrame by canvasFrameState
    var spotifyCanvasControlsOpen by spotifyCanvasControlsOpenState
    var spotifyCanvasDeckHeight by spotifyCanvasDeckHeightState
    var spotifyCanvasExpandedTopHeight by spotifyCanvasExpandedTopHeightState
    var queueOpen by queueOpenState
    var lyricsOpen by lyricsOpenState
    var playerPrewarmStage by playerPrewarmStageState
}

@Composable
internal fun rememberNowPlayingMediaState(
    args: NowPlayingArgs,
    prefs: NowPlayingPrefs,
    modals: NowPlayingModals,
    remoteArt: String?,
): NowPlayingMediaState = with(args) {
    with(prefs) {
        val playerHaze = remember { HazeState() }
        val queueHaze = remember { HazeState() }
        val openAudioOutput = rememberOutputPicker { modals.showAudioOutput = true }
        val controlsLocked = rememberControlsLocked()
        val openListenTogetherMembers: () -> Unit = { modals.showListenTogetherMembers = true }
        val lyricsPlayhead = rememberLyricPlayhead(position, song.videoId)
        val seekToLyric: (Long) -> Unit = { lineTimeMs ->
            onSeek(adjustedLyricsSeekTarget(lineTimeMs, lyricsOffsetMs))
        }
        val alternateLayout = layout != NowPlayingLayout.DEFAULT
        val pictureId = companionVideoId ?: song.videoId
        val videoAllowed = !layoutPreview
        val videoMode = videoAllowed && (companionVideoId != null || showsMusicVideo(song))
        val videoPresentation = videoAllowed && (videoMode || fullVideoMode)
        val videoSquareAspect by PlayerPlatform.host.musicVideoSquareAspect.collectAsStateWithLifecycle()
        val squareVideo = videoMode && videoSquareAspect
        val toggleVideoAspect: () -> Unit = {
            PlayerPlatform.host.setMusicVideoSquareAspect(!videoSquareAspect)
        }
        val fullCanvasWindow = playerFillsWindow(windowWidth)
        val posterCanvasAllowed = layout == NowPlayingLayout.POSTER &&
            posterAnimatedArtwork &&
            !reduceAnimation &&
            !layoutPreview &&
            !videoPresentation
        val sessionCanvas = if (!layoutPreview && (!alternateLayout || posterCanvasAllowed) && !videoPresentation) {
            rememberCanvasArtwork(song)?.nowPlayingRendition(fullCanvasWindow && !alternateLayout)
        } else null
        val coverEntry = remember(song.videoId, song.queueEntryId, queue, queueIndex) {
            coverOccurrence(song, queue, queueIndex)
        }
        val videoRenderedState = remember(pictureId) { mutableStateOf(false) }
        val videoAspectState = PlayerPlatform.host.musicVideoAspect.collectAsStateWithLifecycle()
        var fullscreenRequested by remember(song.swipeIdentity) { mutableStateOf(false) }
        val baseArtworkGate = autoMixArtworkGate()
        val autoMixSkinSupported = !alternateLayout || layout == NowPlayingLayout.POSTER
        val artworkGate = if (autoMixSkinSupported && !videoPresentation && !layoutPreview) {
            baseArtworkGate
        } else {
            AutoMixArtworkGate(enabled = false)
        }
        val canvasArtworkGate = if (!alternateLayout || posterCanvasAllowed) {
            artworkGate
        } else {
            AutoMixArtworkGate(enabled = false)
        }
        val canvasPair = rememberAutoMixCanvasPair(
            coverEntry, queue, isPlaying, sideways,
            fullWindow = fullCanvasWindow && !alternateLayout,
            fullBleed = fullBleedArt,
            artworkGate = canvasArtworkGate,
        )
        val pair = canvasPair.visual?.takeIf { canvasArtworkGate.allows(it.generation) && it.contains(coverEntry) }
        val promotedCanvas = canvasPair.promoted?.takeIf {
            it.incoming == coverEntry && !videoPresentation && (!alternateLayout || posterCanvasAllowed)
        }
        val retiringCanvas = pair?.retiringClip?.takeIf { pair.started }
        val canvasRetire = remember { Animatable(0f) }
        LaunchedEffect(retiringCanvas?.url) {
            canvasRetire.snapTo(0f)
            if (retiringCanvas != null) {
                canvasRetire.animateTo(1f, tween(AUTOMIX_CANVAS_RETIRE_MS, easing = FastOutSlowInEasing))
            }
        }
        val canvasRetired by remember { derivedStateOf { canvasRetire.value >= 1f } }
        val canvasRetiring = retiringCanvas != null && !canvasRetired
        val retiringCanvasAlpha: () -> Float = { 1f - canvasRetire.value }
        val canvas = if (pair?.started == true) {
            pair.pinnedClip ?: retiringCanvas.takeIf { canvasRetiring }
        } else promotedCanvas?.incomingClip ?: sessionCanvas
        val staticCanvasMix = pair?.started == true && !pair.liveOutgoing
        val freezeOutgoingCanvas = pair?.liveOutgoing == true && pair.freezeOutgoing
        val incomingFullWindow = !sideways && fullCanvasWindow && pair?.incomingClip?.source == CanvasSource.SPOTIFY
        val fullscreenInPlace = videoFullscreenInPlace(windowWidth, windowHeight)
        var inPlaceFullscreen by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(fullscreenInPlace, videoPresentation) {
            if (!fullscreenInPlace || !videoPresentation) inPlaceFullscreen = false
        }
        val videoFullscreen = videoPresentation && if (fullscreenInPlace) inPlaceFullscreen else fullscreenRequested
        val enterFullscreen = {
            if (fullscreenInPlace) inPlaceFullscreen = true else fullscreenRequested = true
        }
        val exitFullscreen = {
            if (fullscreenInPlace) inPlaceFullscreen = false else fullscreenRequested = false
        }
        val videoStatus = if (fullVideoMode && !videoMode) stringResource(
            if (fullVideoSearching) Res.string.video_searching else Res.string.video_missing,
        ) else null
        val canvasAspectState = remember(canvas?.url) { mutableFloatStateOf(promotedCanvas?.incomingAspect ?: 0f) }
        val canvasRenderedState = remember(canvas?.url) { mutableStateOf(promotedCanvas?.incomingReady == true) }
        val canvasRendered = canvasRenderedState.value && !staticCanvasMix
        RememberDisplayedAutoMixCanvas(canvasPair, coverEntry, canvas, canvasRendered)
        val canvasFrameState = remember(coverEntry, remoteArt, canvas?.url) { mutableStateOf<ImageBitmap?>(null) }
        val canvasOwnsAmbient = !alternateLayout && pair?.started != true
        val ambientCanvasKey = canvas?.url?.takeIf { canvasOwnsAmbient }?.let { Triple(coverEntry, remoteArt, it) }
        val spotifyCanvasControlsOpenState = remember(canvas?.url) { mutableStateOf(true) }
        val spotifyCanvasDeckHeightState = remember(canvas?.url) { mutableStateOf(0.dp) }
        val spotifyCanvasExpandedTopHeightState = remember(canvas?.url) { mutableStateOf(0.dp) }
        val canvasCover = remember(canvas?.url) { mutableFloatStateOf(if (promotedCanvas?.incomingReady == true) 1f else 0f) }
        val tintsOffClip = playerTheme != PlayerTheme.SIMPLE && playerTheme != PlayerTheme.APP_THEME
        val meshRefreshMs = MESH_REFRESH_MS.takeIf { tintsOffClip }
        val scrub = rememberPlayerScrub(song.videoId, position, durationMs)
        val shown: () -> Float = { scrub.shown(position.positionMs, durationMs) }
        val pastRestartPoint by remember(position) {
            derivedStateOf { position.positionMs > BACK_RESTARTS_AFTER_MS }
        }
        val restoredPlayerScreen = remember { PlayerSettings.lastPlayerScreen.value }
        val queueOpenState = remember {
            mutableStateOf(restoredPlayerScreen == LastPlayerScreen.QUEUE)
        }
        val queueSelection = remember { QueueSelectionState() }
        LaunchedEffect(queueOpenState.value, controlsLocked) {
            if (!queueOpenState.value || controlsLocked) queueSelection.clear()
        }
        val lyricsOpenState = remember {
            mutableStateOf(restoredPlayerScreen == LastPlayerScreen.LYRICS)
        }
        val queueSlide = remember { mutableFloatStateOf(0f) }
        val playerPrewarmStageState = remember(song.videoId) { mutableIntStateOf(0) }
        LaunchedEffect(song.videoId, alternateLayout, layoutPreview) {
            if (alternateLayout || layoutPreview) return@LaunchedEffect
            delay(600)
            playerPrewarmStageState.intValue = 1
            delay(650)
            playerPrewarmStageState.intValue = 2
            delay(650)
            playerPrewarmStageState.intValue = 3
        }
        NowPlayingMediaState(
            playerHaze = playerHaze,
            queueHaze = queueHaze,
            openAudioOutput = openAudioOutput,
            controlsLocked = controlsLocked,
            openListenTogetherMembers = openListenTogetherMembers,
            lyricsPlayhead = lyricsPlayhead,
            seekToLyric = seekToLyric,
            alternateLayout = alternateLayout,
            pictureId = pictureId,
            videoAllowed = videoAllowed,
            videoMode = videoMode,
            videoPresentation = videoPresentation,
            squareVideo = squareVideo,
            toggleVideoAspect = toggleVideoAspect,
            fullCanvasWindow = fullCanvasWindow,
            sessionCanvas = sessionCanvas,
            coverEntry = coverEntry,
            videoRenderedState = videoRenderedState,
            videoAspectState = videoAspectState,
            artworkGate = artworkGate,
            canvasPair = canvasPair,
            pair = pair,
            promotedCanvas = promotedCanvas,
            retiringCanvas = retiringCanvas,
            canvasRetire = canvasRetire,
            canvasRetiring = canvasRetiring,
            retiringCanvasAlpha = retiringCanvasAlpha,
            canvas = canvas,
            staticCanvasMix = staticCanvasMix,
            freezeOutgoingCanvas = freezeOutgoingCanvas,
            incomingFullWindow = incomingFullWindow,
            fullscreenInPlace = fullscreenInPlace,
            fullscreenRequested = fullscreenRequested,
            videoFullscreen = videoFullscreen,
            enterFullscreen = enterFullscreen,
            exitFullscreen = exitFullscreen,
            videoStatus = videoStatus,
            canvasAspectState = canvasAspectState,
            canvasRenderedState = canvasRenderedState,
            canvasRendered = canvasRendered,
            canvasFrameState = canvasFrameState,
            canvasOwnsAmbient = canvasOwnsAmbient,
            ambientCanvasKey = ambientCanvasKey,
            spotifyCanvasControlsOpenState = spotifyCanvasControlsOpenState,
            spotifyCanvasDeckHeightState = spotifyCanvasDeckHeightState,
            spotifyCanvasExpandedTopHeightState = spotifyCanvasExpandedTopHeightState,
            canvasCover = canvasCover,
            tintsOffClip = tintsOffClip,
            meshRefreshMs = meshRefreshMs,
            scrub = scrub,
            shown = shown,
            pastRestartPoint = pastRestartPoint,
            restoredPlayerScreen = restoredPlayerScreen,
            queueOpenState = queueOpenState,
            queueSelection = queueSelection,
            lyricsOpenState = lyricsOpenState,
            queueSlide = queueSlide,
            playerPrewarmStageState = playerPrewarmStageState,
        )
    }
}

