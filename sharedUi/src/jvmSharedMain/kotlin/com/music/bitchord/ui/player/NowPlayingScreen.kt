package com.music.bitchord.ui.player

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
import androidx.compose.foundation.layout.BoxScope
import com.music.bitchord.ui.haptics.Haptics
import com.music.bitchord.ui.player.controls.FrostedPlayerFrame
import com.music.bitchord.ui.player.controls.LocalPlayerAccent
import com.music.bitchord.ui.player.controls.LocalPlayerDock
import com.music.bitchord.ui.player.controls.PlayerAccentMemory
import com.music.bitchord.ui.player.controls.rememberPlayerOpenSettled
import com.music.bitchord.ui.player.layouts.standard.NowPlayingActionFooter
import com.music.bitchord.ui.player.layouts.standard.NowPlayingAlternateLayoutContent
import com.music.bitchord.ui.player.layouts.standard.NowPlayingBackHandlers
import com.music.bitchord.ui.player.layouts.standard.NowPlayingEmbeddedLyrics
import com.music.bitchord.ui.player.layouts.standard.NowPlayingEmbeddedQueue
import com.music.bitchord.ui.player.layouts.standard.NowPlayingFullscreenVideoContent
import com.music.bitchord.ui.player.layouts.standard.NowPlayingLandscapeBranch
import com.music.bitchord.ui.player.layouts.standard.NowPlayingOverlays
import com.music.bitchord.ui.player.layouts.standard.NowPlayingPortraitBranch
import com.music.bitchord.ui.player.layouts.standard.rememberNowPlayingHeroAndDockState
import com.music.bitchord.ui.player.panels.QueueBulkAction

/**
 * Apple Music's Now Playing, closely: artwork that shrinks when paused, a
 * hairline scrubber with elapsed / remaining either side, oversized transport
 * glyphs, a volume capsule flanked by speaker icons, and lyrics / AirPlay /
 * queue along the bottom.
 */
@Composable
@OptIn(ExperimentalHazeApi::class, ExperimentalHazeMaterialsApi::class)
fun NowPlayingScreen(
    song: Song,
    /** Who selected this track in the active Listen Together session. */
    playedBy: String? = null,
    isPlaying: Boolean,
    isLoading: Boolean,
    /**
     * The playhead, read only where it is drawn — never here. Passed as the
     * object rather than its value because a value read at this level is a
     * read in this function's own scope, and it ticks twice a second: the whole
     * player recomposed with it. See [PlaybackPosition].
     */
    position: PlaybackPosition,
    durationMs: Long,
    /** A version switch (video vs audio-only), triggered from the player's
     * menu, is fetching and measuring the target cut. */
    audioVersionSwitching: Boolean,
    /** The player has just swapped this item to a higher-quality source. */
    qualityUpgraded: Boolean,
    queue: List<Song>,
    queueIndex: Int,
    hasPrevious: Boolean,
    hasNext: Boolean,
    repeatMode: Int,
    shuffleEnabled: Boolean,
    autoplayEnabled: Boolean,
    autoplayMode: com.music.bitchord.data.model.AutoplayMode = com.music.bitchord.data.model.AutoplayMode.FAMILIAR,
    onAutoplayModeChange: ((com.music.bitchord.data.model.AutoplayMode) -> Unit)? = null,
    signedIn: Boolean,
    accountName: String?,
    likeStatus: LikeStatus,
    canLike: Boolean = signedIn || song.localUri != null,
    onToggleLike: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSwipePrevious: () -> Unit = onPrevious,
    /** The live transport decision, including the receiver's position when casting. */
    previousRestarts: () -> Boolean = { false },
    /** Read at dispatch so automatic advance cannot turn one swipe into two skips. */
    currentPlaybackSong: () -> Song? = { null },
    /**
     * A control the host has taken away was reached for anyway.
     *
     * The buttons are gone while a party is locked, but a swipe has no button
     * to remove — so the gesture answers instead of silently doing nothing.
     */
    onBlockedControl: () -> Unit,
    onSeek: (Long) -> Unit,
    /**
     * Seek to a fraction of the track, for the scrubber.
     *
     * Separate from [onSeek] because the scrubber is the one caller that knows
     * *where along the bar* it wants to go rather than a time. Converting that
     * here would use this screen's cached duration, which lags a track change by
     * however long the session takes to report the new one — long enough to drop
     * the handle on a bar still scaled to the previous song and seek to the
     * wrong fraction of the current one. The conversion belongs wherever the
     * freshest duration is.
     */
    onSeekFraction: (Float) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleAutoplay: () -> Unit,
    onJumpTo: (Int) -> Unit,
    onRemoveFromQueue: (Int) -> Unit,
    onMoveInQueue: (Int, Int) -> Unit,
    /**
     * A queue row started or stopped being dragged.
     *
     * Lets the caller tell a jam's party sync that a reorder is in progress, so
     * it can hold its publish until the row is dropped instead of sending one
     * for every neighbour the drag crosses. See [PartySync.beginQueueDrag].
     */
    onQueueDragActiveChange: (Boolean) -> Unit = {},
    onClearQueue: () -> Unit,
    onClearAppendQueue: (() -> Unit)? = null,
    onQueueSongMenu: (Int, Song) -> Unit = { _, _ -> },
    onQueueSwipeToQueue: suspend (Int, Song) -> Boolean = { _, _ -> false },
    queueUndoNotice: @Composable (HazeState) -> Unit = {},
    onQueueBulkAction: suspend (List<Song>, QueueBulkAction) -> Boolean = { _, _ -> false },
    onQueueRemoveEntries: suspend (List<QueueEntryIdentity>) -> Boolean = { false },
    onQueueAddAllToPlaylist: (List<Song>) -> Unit = {},
    queueSelectTarget: Pair<Int, Song>? = null,
    onConsumeQueueSelect: () -> Unit = {},
    onOpenMenu: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    /**
     * Opens an artist's page. [browseId] is null for anyone but the lead credit:
     * a track carries a channel id for its main artist and nothing for the rest,
     * so the host resolves those by [name].
     */
    onOpenArtist: (browseId: String?, name: String) -> Unit,
    /** Return to the queue-level page named by the caption above the player. */
    onOpenPlaybackSource: () -> Unit,
    /**
     * Open Listen Together, from the party half of the output capsule.
     *
     * The player does not decide whether it has to get out of the way first:
     * the settings page it opens is drawn under the player sheet, and closing
     * the sheet is the caller's business.
     */
    onListenTogether: () -> Unit,
    lyrics: List<LyricLine>?,
    lyricsSource: LyricsSource?,
    lyricsProviderStates: Map<LyricsSource, LyricsProviderState>,
    onSelectLyricsProvider: (LyricsSource) -> Unit,
    lyricsUnavailable: Boolean,
    lyricsOffsetOpen: Boolean,
    onDismissLyricsOffset: () -> Unit,
    /** The width of the window the player is in — see [fullBleedArtworkAvailable]. */
    windowWidth: Dp,
    /**
     * The window's height, alongside [windowWidth] — needed for exactly one
     * thing: telling a portrait window apart from a landscape one, in
     * [landscapePlayerAvailable]. Width alone can't; a big tablet's portrait
     * width comfortably clears a phone's landscape width.
     */
    windowHeight: Dp,
    /**
     * Whether the host's ⋯ menu is up over the player. Like the player's own
     * drawers it pauses a canvas — see [overlayOpen]. Asked rather than
     * passed: as a value, every open and close of the menu re-ran all of this
     * screen, on the very frame the menu starts to grow.
     */
    menuOpen: () -> Boolean = { false },
    /**
     * Whether a full-screen Spotify Canvas is the player's picture. It keeps
     * playing under the host's ⋯ menu, so that menu blurs the player live
     * rather than a still of it.
     */
    onLiveCanvasChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    companionVideoId: String? = null,
    layout: NowPlayingLayout = NowPlayingLayout.DEFAULT,
    onOpenLayoutPicker: (() -> Unit)? = null,
    onToggleRotate: (() -> Unit)? = null,
    fullVideoMode: Boolean = false,
    fullVideoSearching: Boolean = false,
    onExitVideoMode: () -> Unit = {},
    layoutPreview: Boolean = false,
    previewHideVolume: Boolean? = null,
    previewFullBleedArtwork: Boolean? = null,
    previewNativeAspectArtwork: Boolean? = null,
    previewPlayerTheme: PlayerTheme? = null,
    previewSeekbarStyle: SeekbarStyle? = null,
    previewArtworkUrl: String? = null,
    previewArtPx: Int? = null,
    wantsPlayback: Boolean = isPlaying,
) {
    // Skins own different artwork/canvas geometry and state, so start a fresh
    // composition for the chosen layout instead of reusing the previous skin's state.
    NowPlayingScreenLayout(
        NowPlayingArgs(
            song = song,
            playedBy = playedBy,
            isPlaying = isPlaying,
            isLoading = isLoading,
            position = position,
            durationMs = durationMs,
            audioVersionSwitching = audioVersionSwitching,
            qualityUpgraded = qualityUpgraded,
            queue = queue,
            queueIndex = queueIndex,
            hasPrevious = hasPrevious,
            hasNext = hasNext,
            repeatMode = repeatMode,
            shuffleEnabled = shuffleEnabled,
            autoplayEnabled = autoplayEnabled,
            autoplayMode = autoplayMode,
            onAutoplayModeChange = onAutoplayModeChange,
            signedIn = signedIn,
            accountName = accountName,
            likeStatus = likeStatus,
            canLike = canLike,
            onToggleLike = onToggleLike,
            onPlayPause = onPlayPause,
            onNext = onNext,
            onPrevious = onPrevious,
            onSwipePrevious = onSwipePrevious,
            previousRestarts = previousRestarts,
            currentPlaybackSong = currentPlaybackSong,
            onBlockedControl = onBlockedControl,
            onSeek = onSeek,
            onSeekFraction = onSeekFraction,
            onToggleShuffle = onToggleShuffle,
            onCycleRepeat = onCycleRepeat,
            onToggleAutoplay = onToggleAutoplay,
            onJumpTo = onJumpTo,
            onRemoveFromQueue = onRemoveFromQueue,
            onMoveInQueue = onMoveInQueue,
            onQueueDragActiveChange = onQueueDragActiveChange,
            onClearQueue = onClearQueue,
            onClearAppendQueue = onClearAppendQueue,
            onQueueSongMenu = onQueueSongMenu,
            onQueueSwipeToQueue = onQueueSwipeToQueue,
            queueUndoNotice = queueUndoNotice,
            onQueueBulkAction = onQueueBulkAction,
            onQueueRemoveEntries = onQueueRemoveEntries,
            onQueueAddAllToPlaylist = onQueueAddAllToPlaylist,
            queueSelectTarget = queueSelectTarget,
            onConsumeQueueSelect = onConsumeQueueSelect,
            onOpenMenu = onOpenMenu,
            onOpenAlbum = onOpenAlbum,
            onOpenArtist = onOpenArtist,
            onOpenPlaybackSource = onOpenPlaybackSource,
            onListenTogether = onListenTogether,
            lyrics = lyrics,
            lyricsSource = lyricsSource,
            lyricsProviderStates = lyricsProviderStates,
            onSelectLyricsProvider = onSelectLyricsProvider,
            lyricsUnavailable = lyricsUnavailable,
            lyricsOffsetOpen = lyricsOffsetOpen,
            onDismissLyricsOffset = onDismissLyricsOffset,
            windowWidth = windowWidth,
            windowHeight = windowHeight,
            menuOpen = menuOpen,
            onLiveCanvasChanged = onLiveCanvasChanged,
            modifier = modifier,
            companionVideoId = companionVideoId,
            layout = layout,
            onOpenLayoutPicker = onOpenLayoutPicker,
            onToggleRotate = onToggleRotate,
            fullVideoMode = fullVideoMode,
            fullVideoSearching = fullVideoSearching,
            onExitVideoMode = onExitVideoMode,
            layoutPreview = layoutPreview,
            previewHideVolume = previewHideVolume,
            previewFullBleedArtwork = previewFullBleedArtwork,
            previewNativeAspectArtwork = previewNativeAspectArtwork,
            previewPlayerTheme = previewPlayerTheme,
            previewSeekbarStyle = previewSeekbarStyle,
            previewArtworkUrl = previewArtworkUrl,
            previewArtPx = previewArtPx,
            wantsPlayback = wantsPlayback,
        ),
    )
}

@Composable
private fun NowPlayingScreenLayout(args: NowPlayingArgs) {
    key(args.layout) { NowPlayingScreenBody(args) }
}

@Composable
@OptIn(ExperimentalHazeApi::class, ExperimentalHazeMaterialsApi::class)
private fun NowPlayingScreenBody(args: NowPlayingArgs): Unit = with(args) {
    val prefs = rememberNowPlayingPrefs(args)
    val modals = remember { NowPlayingModals() }
    val density = LocalDensity.current
    val computedArtPx = remember(windowWidth, density.density) { playerArtPx(windowWidth.value, density.density) }
    val artPx = previewArtPx ?: computedArtPx
    val haptics = rememberHaptics()

    val remoteArtworkUrl = rememberRemoteArtworkUrl(song)
    val presentation = rememberPlayerArtworkPresentation(
        song.swipeIdentity,
        previewArtworkUrl ?: remoteArtworkUrl,
        artPx,
        layoutPreview,
    )
    val remoteArt = presentation.url
    val art = presentation.art
    val artworkAnalysis = presentation.analysis
    val resolvedAccent = artworkAnalysis.accent
    val accentTarget = when {
        resolvedAccent != null -> resolvedAccent
        artworkAnalysis.unavailable -> Color.White
        else -> PlayerAccentMemory.lastResolved
    }
    val trackAccent by animateColorAsState(
        targetValue = if (layoutPreview) accentTarget else layoutAccent(layout, accentTarget, song.swipeIdentity),
        animationSpec = tween(
            layoutAccentMs(
                layout,
                mixing = !prefs.reduceAnimation &&
                    (prefs.mixing || PlayerPlatform.host.autoMixVisualState?.value?.mixActive == true),
            ),
            easing = FastOutSlowInEasing,
        ),
        label = "trackArtworkAccent",
    )
    LaunchedEffect(accentTarget, artworkAnalysis.unavailable, resolvedAccent) {
        if (!layoutPreview && (resolvedAccent != null || artworkAnalysis.unavailable)) {
            PlayerAccentMemory.lastResolved = accentTarget
        }
    }
    val artTopLuminance = artworkAnalysis.topBandLuminance
    val artworkStatusScrimAlpha = topBandScrimAlpha(artTopLuminance)

    val dock = LocalPlayerDock.current.takeUnless { layoutPreview }
    val openSettled = rememberPlayerOpenSettled(dock)

    if (!layoutPreview) StatusBarIcons(dark = false)
    if (!layoutPreview) HideStatusBar(prefs.hideStatusBar && openSettled)

    val media = rememberNowPlayingMediaState(args, prefs, modals, remoteArt)
    val panel = rememberNowPlayingPanelState(args, prefs, modals, media, haptics, remoteArt)
    NowPlayingBackHandlers(args, prefs, modals, media, panel)
    val hero = rememberNowPlayingHeroAndDockState(
        args = args,
        prefs = prefs,
        modals = modals,
        media = media,
        panel = panel,
        artPx = artPx,
        remoteArt = remoteArt,
        art = art,
        resolvedAccent = resolvedAccent,
        accentTarget = accentTarget,
        artworkStatusScrimAlpha = artworkStatusScrimAlpha,
        dock = dock,
        openSettled = openSettled,
        haptics = haptics,
    )

    val playerActions: @Composable (Boolean) -> Unit = { compactToFit ->
        NowPlayingActionFooter(args, prefs, media, panel, compactToFit)
    }
    val playerOverlays: @Composable () -> Unit = {
        NowPlayingOverlays(args, modals, media, panel)
    }

    val reportLiveCanvas by rememberUpdatedState(onLiveCanvasChanged)
    LaunchedEffect(hero.spotifyCanvasPresentation) { reportLiveCanvas(hero.spotifyCanvasPresentation) }
    DisposableEffect(Unit) { onDispose { reportLiveCanvas(false) } }
    val frost = if (prefs.frostOff) null else PlayerPlatform.host.rememberPlayerFrost()
    val plainInk = prefs.disableBlendEffects
    CompositionLocalProvider(LocalPlayerAccent provides if (plainInk) Color.White else trackAccent) {
        FrostedPlayerFrame(
            modifier = modifier,
            chrome = !plainInk && !media.videoFullscreen,
            softened = !hero.spotifyCanvasPresentation &&
                (prefs.playerTheme == PlayerTheme.DEFAULT ||
                    prefs.playerTheme == PlayerTheme.LEGACY ||
                    prefs.playerTheme == PlayerTheme.SOLID ||
                    prefs.playerTheme == PlayerTheme.APP_THEME),
            frost = frost,
            live = hero.spotifyCanvasPresentation,
            overlayOpen = { panel.overlayOpen.value && !panel.currentMenuOpen() },
            overlays = playerOverlays,
        ) {
            val embeddedLyrics: @Composable (Boolean, (Boolean) -> Unit) -> Unit = { active, onScroll ->
                NowPlayingEmbeddedLyrics(args, prefs, modals, media, panel, active, onScroll)
            }
            val embeddedQueue: @Composable (Boolean, (Boolean) -> Unit) -> Unit = { active, onScroll ->
                NowPlayingEmbeddedQueue(args, prefs, media, panel, active, onScroll)
            }
            when {
                media.videoFullscreen -> NowPlayingFullscreenVideoContent(args, prefs, modals, media, hero)
                media.alternateLayout -> NowPlayingAlternateLayoutContent(
                    args, prefs, modals, media, panel, hero, embeddedLyrics, embeddedQueue, playerActions,
                )
                prefs.sideways -> NowPlayingLandscapeBranch(
                    args, prefs, modals, media, panel, hero, embeddedLyrics, embeddedQueue, playerActions,
                )
                else -> NowPlayingPortraitBranch(
                    args, prefs, modals, media, panel, hero, playerActions,
                )
            }
        }
    }
}