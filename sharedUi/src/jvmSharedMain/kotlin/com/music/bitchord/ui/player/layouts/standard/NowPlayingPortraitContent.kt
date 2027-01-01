package com.music.bitchord.ui.player.layouts.standard

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.Constraints
import com.music.bitchord.ui.effects.castsColoredShadows
import com.music.bitchord.ui.effects.effectShadow
import com.music.bitchord.ui.effects.resolveColoredShadowColor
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
import com.music.bitchord.ui.player.controls.LocalPlayerSeekSession
import com.music.bitchord.ui.player.controls.BottomSeekToast
import com.music.bitchord.ui.player.controls.doubleTapArtworkSeek
import com.music.bitchord.ui.player.controls.rememberPlayerSeekSession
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
import androidx.compose.ui.graphics.DefaultShadowColor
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
import com.music.bitchord.ui.player.ART_BOX_TOP_PAD
import com.music.bitchord.ui.player.BANNER_FOOT_DROP
import com.music.bitchord.ui.player.CANVAS_FRAME_CAPTURE_PX
import com.music.bitchord.ui.player.CONTROL_GAP_SPREAD_MAX
import com.music.bitchord.ui.player.CanvasArtworkPlayer
import com.music.bitchord.ui.player.NowPlayingArgs
import com.music.bitchord.ui.player.NowPlayingMediaState
import com.music.bitchord.ui.player.NowPlayingModals
import com.music.bitchord.ui.player.NowPlayingPanelState
import com.music.bitchord.ui.player.NowPlayingPrefs
import com.music.bitchord.ui.player.PLAYER_GUTTER
import com.music.bitchord.ui.player.PLAYER_MAX_WIDTH
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.THUMB_SIZE
import com.music.bitchord.ui.player.automix.AutoMixGestureCover
import com.music.bitchord.ui.player.automix.AutoMixIncomingStill
import com.music.bitchord.ui.player.automix.AutoMixPlayerCover
import com.music.bitchord.ui.player.automix.CanvasPresentationHost
import com.music.bitchord.ui.player.automix.baseUnderCanvas
import com.music.bitchord.ui.player.computePortraitExpandedLayout
import com.music.bitchord.ui.player.controls.BestPartPill
import com.music.bitchord.ui.player.controls.LocalPlayerChrome
import com.music.bitchord.ui.player.controls.additiveChrome
import com.music.bitchord.ui.player.controls.chromeWhite
import com.music.bitchord.ui.player.finiteScale
import com.music.bitchord.ui.player.fitNativeAspectBox
import com.music.bitchord.ui.player.lyrics.toggleSpotifyCanvasControlsOnTap
import com.music.bitchord.ui.player.panels.InlineVideoSurfaceContent
import com.music.bitchord.ui.player.panels.computeVideoBoxSize
import com.music.bitchord.ui.player.sleeveFootCounterScale
import com.music.bitchord.ui.player.sleeveFootHold
import com.music.bitchord.ui.player.sleeveFootShare

@Composable
@OptIn(ExperimentalHazeApi::class, ExperimentalHazeMaterialsApi::class)
internal fun NowPlayingPortraitBranch(
    args: NowPlayingArgs,
    prefs: NowPlayingPrefs,
    modals: NowPlayingModals,
    media: NowPlayingMediaState,
    panel: NowPlayingPanelState,
    hero: NowPlayingHeroAndDockState,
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
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .onSizeChanged { playerBounds = it }
                                .then(dockHost)
                                .background(Color.Black),
                        ) {
                            NowPlayingPortraitBackdropAndHero(args, prefs, media, panel, hero)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (layoutPreview) {
                                Modifier
                            } else {
                                Modifier
                                    .windowInsetsPadding(stableStatusBarInsets())
                                    .navigationBarsPadding()
                                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                            },
                        )
                        // Observe unclaimed taps across the whole Canvas. Buttons and
                        // the compact metadata row consume their own taps first; empty
                        // video above or below them toggles the lower deck either way.
                        .toggleSpotifyCanvasControlsOnTap(
                            enabled = !layoutPreview && spotifyCanvasPresentation && !mixing,
                            onToggle = { spotifyCanvasControlsOpen = !spotifyCanvasControlsOpen },
                        )
                        .then(skipSwipeGesture),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // The only strip that passes drags through to the sheet, so the
                    // player closes from the handle and the space around it — not from
                    // a stray downward swipe on the artwork or the controls.
                    //
                    // Drawn above the column under it, and the status-bar scrim with
                    // it: the full-bleed sleeve lives in that column and runs up behind
                    // both, and the handle, the caption and the scrim all belong on
                    // top of the artwork. The scrim reaches up past the strip's own
                    // top to the screen's, the band it always covered.
                    val playerSubviewOpen = lyricsOpen || queueOpen || lyricsOffsetOpen ||
                        showAudioPipeline || showCast || showAudioOutput || showVideoQuality || showLyricsProviders ||
                        lyricsShare != null
                    val topGradientAlpha = if (playerSubviewOpen) {
                        maxOf(artworkStatusScrimAlpha, SUBVIEW_STATUS_SCRIM_MIN_ALPHA)
                    } else {
                        artworkStatusScrimAlpha
                    }
                    val topScrimSteps = 8
                    val topScrimColors = remember(topGradientAlpha) {
                        List(topScrimSteps) { index ->
                            val progress = index / (topScrimSteps - 1).toFloat()
                            val factor = (1f - progress).toDouble().pow(1.5).toFloat()
                            Color.Black.copy(alpha = topGradientAlpha * factor)
                        }
                    }
                    val topScrimBrush = remember(topScrimColors) {
                        Brush.verticalGradient(topScrimColors)
                    }
                    Box(
                        modifier = Modifier
                            .zIndex(1f)
                            .fillMaxWidth()
                            .height(topStrip)
                            .then(layoutHold)
                            .drawBehind {
                                // Translated rather than offset: the gradient is laid
                                // out from the canvas origin, not from the rect's.
                                val above = statusBarTop.toPx()
                                translate(top = -above) {
                                    drawRect(
                                        brush = topScrimBrush,
                                        size = Size(size.width, size.height + above),
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .width(38.dp)
                                .height(5.dp)
                                .graphicsLayer { alpha = spotifyChromeAlpha }
                                .effectShadow(2.dp, RoundedCornerShape(3.dp), clip = false)
                                .clip(RoundedCornerShape(3.dp))
                                .additiveChrome(LocalPlayerChrome.current)
                                .background(chromeWhite(0.70f)),
                        )
                    }

                    // The queue measures against this host, not the shrinking space
                    // above SlidingPlayerDeck. The deck still lays out and animates normally.
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val queueHostHeight = maxHeight
                        val queueHostHeightPx = constraints.maxHeight
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            // Swallow vertical drags before the sheet can read them as
                            // "dismiss me". Children that scroll consume first, so the
                            // lists are unaffected. This sits outside the side padding
                            // on purpose: inside it, the two gutters were left as bare
                            // sheet, and a swipe that strayed into one closed the whole
                            // player instead of scrolling the lyrics or the queue.
                            //
                            // With one hole in it, and where that hole is depends on
                            // which screen of the player is up:
                            //
                            //  * The main player — the artwork-and-credits block. Down is
                            //    left unconsumed for the sheet to dismiss with, so the
                            //    player closes from the picture as well as from the
                            //    handle; up is taken here and drags the queue in.
                            //  * The queue or the lyrics — the header those panels sit
                            //    below, and nothing else. Down closes the player, up does
                            //    nothing: there is no sleeve left to pull away from.
                            //
                            // The header is worked out from the state rather than read
                            // off the sleeve, which is the whole point of doing it here:
                            // the sleeve is still on its way for [QUEUE_TRAVEL_MS] after
                            // the queue opens, and a hole that waited for it spent that
                            // half second lying across a list the finger was already
                            // scrolling.
                            .then(playerPanelGestures)
                            .padding(horizontal = PLAYER_GUTTER),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                    // ---- Top and centre: artwork, then the credits ----
                    // Everything that changes between the artwork and the queue lives
                    // in this one weighted box, so the controls below it never move.
                    // The loading state the scrubber wears for the length of a version
                    // switch — see [ThinSlider.loading]. The flag is the alignment
                    // half (fetch + measure); [audioVersionSwitching] is the resolve.
                    // Both named here, so there is no frame of the switch with nothing
                    // on screen saying the player is still working.
                    val versionAligning by PlayerSettings.versionAlignmentInProgress.collectAsStateWithLifecycle()
                    val versionSwitching = versionAligning || audioVersionSwitching
                    // Height the artwork block turns out not to need, spent by the
                    // controls at the foot of the screen. Computed from the outer
                    // host height minus the deck's spread-free base height so it
                    // never feeds back through the inner BoxWithConstraints.
                    val maxSpreadPx = with(density) { (CONTROL_GAP_SPREAD_MAX * 2).roundToPx() }
                    val spreadState = remember(compactPortrait, layoutPreview) {
                        PortraitControlSpreadState(
                            if (compactPortrait || layoutPreview) 0 else lastControlSpreadPx.coerceAtMost(maxSpreadPx),
                        )
                    }
                    val controlDeckIsMeasured = !spotifyCanvasPresentation || playerDeckSettledOpen
                    val captureControlSpread = !compactPortrait && !lyricsOpen && !queueOpen &&
                        !queueDragging && collapseAtRest && controlDeckIsMeasured
                    val appliedSpreadPx = if (compactPortrait) 0 else spreadState.evenSpreadPx
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(max = PLAYER_MAX_WIDTH)
                            .fillMaxWidth()
                            .padding(top = ART_BOX_TOP_PAD, bottom = artBoxBottomPadding)
                            .then(
                                if (compactPortrait && !heroMode && videoPresentation) {
                                    Modifier.clipToBounds()
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        if (spotifyCanvasPresentation && playerDeckSettledOpen &&
                            maxHeight != spotifyCanvasExpandedTopHeight
                        ) {
                            SideEffect { spotifyCanvasExpandedTopHeight = maxHeight }
                        }
                        val roomy = with(density) {
                            val artPadPx = ART_BOX_TOP_PAD.roundToPx() + artBoxBottomPadding.roundToPx()
                            computeRoomyHeightPx(
                                queueHostHeightPx = queueHostHeightPx,
                                baseDeckHeightPx = if (controlDeckIsMeasured) spreadState.baseDeckHeightPx else 0,
                                artBoxVerticalPadPx = artPadPx,
                                fallbackMaxHeightPx = constraints.maxHeight,
                                fallbackSpreadPx = appliedSpreadPx,
                            ).toDp()
                        }
                        val portraitExpandedHeaderHeight = portraitHeaderHeight + portraitOriginHeight
                        val framedLift = if (!heroMode && !videoPresentation) {
                            if (layoutPreview) {
                                // Preview has no status bar above the drag handle, so keep the
                                // framed cover clear of the centered pill (bottom ~18.5dp).
                                ART_BOX_TOP_PAD + 6.dp
                            } else {
                                (topStrip + ART_BOX_TOP_PAD - 4.dp).coerceAtLeast(0.dp)
                            }
                        } else {
                            0.dp
                        }
                        val maxArtWidth = if (!heroMode && !videoPresentation) {
                            minOf(maxWidth + 36.dp, PLAYER_MAX_WIDTH)
                        } else {
                            maxWidth
                        }
                        // The expanded credits (title/artist, like/menu, "Playing from")
                        // now live in the bottom deck, so the artwork gets the whole box
                        // above it rather than reserving a header row under the sleeve.
                        // The collapsed header still uses [portraitExpandedHeaderHeight]
                        // for Spotify's compact title placement below.
                        val expandedLayout = computePortraitExpandedLayout(
                            maxHeight = maxHeight,
                            roomy = roomy,
                            maxArtWidth = maxArtWidth,
                            artTitleGap = artTitleGap,
                            expandedHeaderHeight = 0.dp,
                            topLift = framedLift,
                        )
                        val fullArt = expandedLayout.fullArt
                        val slack = expandedLayout.slack
                        // Handed to the two gaps around the transport row instead, which
                        // is where a tall screen should be doing its breathing.
                        //
                        // Derived from [queueHostHeightPx] minus the deck's spread-free
                        // [PortraitControlSpreadState.baseDeckHeightPx], and floored to
                        // even integer pixels, so the grant settles in a single pass
                        // without feeding back through [maxHeight].
                        //
                        // Retained while Lyrics/Queue/collapse/compact Spotify Canvas
                        // are active so controls never jump when a panel slides in.
                        if (captureControlSpread) {
                            val targetSpreadPx = computeTargetControlSpreadPx(
                                slackPx = with(density) { slack.toPx() },
                                maxSpreadPx = maxSpreadPx,
                            )
                            if (targetSpreadPx != spreadState.spreadPx) {
                                SideEffect {
                                    spreadState.spreadPx = targetSpreadPx
                                    if (!layoutPreview) lastControlSpreadPx = targetSpreadPx
                                }
                            }
                        }
                        // Functions of the collapse, called at placement and measure
                        // — see [p]. Composition never reads them.
                        fun artSize(): Dp = lerp(fullArt, THUMB_SIZE, p())
                        fun artTop(): Dp = lerp(expandedLayout.artTop, 0.dp, p())
                        // Expanded and height-bound, the sleeve is narrower than the
                        // player and has to be centred in it; collapsed, it belongs
                        // hard against the left edge with the credits beside it.
                        fun artStart(): Dp = lerp((maxWidth - fullArt) / 2, 0.dp, p())
                        fun regularTitleTop(): Dp = lerp(expandedLayout.titleTop, 0.dp, p())
                        // Once Spotify's control deck has left, keep the only remaining
                        // player chrome against the bottom edge instead of stranding it
                        // where the artwork's title normally sits near mid-screen.
                        val spotifyTitleRange = if (spotifyCanvasPresentation) {
                            val expandedTopHeight = spotifyCanvasExpandedTopHeight
                                .takeIf { it > 0.dp }
                                ?: maxHeight
                            val expandedTitleTop = expandedTopHeight
                            val collapsedTitleTop = (
                                expandedTopHeight + spotifyCanvasDeckHeight - portraitHeaderHeight
                            ).coerceAtLeast(0.dp)
                            collapsedTitleTop to expandedTitleTop
                        } else {
                            null
                        }
                        fun currentTitleTop(): Dp = spotifyTitleRange?.let { (collapsedTitleTop, expandedTitleTop) ->
                            // Read in the placement lambda below. This invalidates only
                            // placement, not composition or measurement, and keeps the
                            // credits on the deck's exact reveal frame without double-counting
                            // live [maxHeight] changes while [SlidingPlayerDeck] animates.
                            lerp(lerp(collapsedTitleTop, expandedTitleTop, playerDeckReveal.value), 0.dp, p())
                        } ?: regularTitleTop()
                        // Collapsed, the thumbnail is a music video's own shape at
                        // the header's height, as every list shows one — see
                        // [trackArtSize] — and the credits start past it.
                        val thumbWidth = if (videoMode && !squareVideo) THUMB_SIZE * (16f / 9f) else THUMB_SIZE
                        fun titleStart(): Dp = lerp(0.dp, thumbWidth + 12.dp, p())

                        // How far down the *screen* the sleeve's bottom edge sits, which
                        // is where the full-bleed banner has to stop for the credits
                        // below it not to move when it appears. Everything between the
                        // screen's top and this box's own top is fixed padding, so it
                        // can simply be added back up rather than measured.
                        val bannerBottom = statusBarTop + topStrip + ART_BOX_TOP_PAD +
                            expandedLayout.titleTop - artTitleGap / 2
                        // Extend the full-bleed banner through the credits block (Title,
                        // Artist, and Playing-from line) so the smootherstep dissolve starts
                        // just above the title and reaches 0% opacity right before the lyrics
                        // text — the hard bottom edge of the artwork is never visible.
                        val bannerEnd = if (heroMode && !videoPresentation && !spotifyCanvasPresentation) {
                            bannerBottom + portraitHeaderHeight + portraitOriginHeight
                        } else {
                            bannerBottom
                        }
                        val bannerSettled = (!lyricsOpen && !queueOpen && !queueDragging && collapseAtRest &&
                            (!spotifyCanvasPresentation || playerDeckSettledOpen)) || heroHeight == 0.dp
                        if (bannerSettled && bannerEnd != heroHeight) {
                            SideEffect { heroHeight = bannerEnd }
                        }

                        // Where the sleeve is drawn, as a function of the collapse — see
                        // [p] — in this box's own pixels. Called at measure, placement
                        // and draw; composition never reads it.
                        //
                        // Three rects rather than two. The card is the square sleeve
                        // ([artStart], [artTop], [artSize]); the banner is the
                        // full-bleed artwork — the player's whole width, up behind the
                        // status bar, down to [heroHeight]; the thumbnail is the header.
                        // [heroT] carries the expanded sleeve from the card to the
                        // banner, and the collapse carries either one down to the
                        // thumbnail. One layer the whole way: opening the queue or the
                        // lyrics shrinks the full-bleed artwork itself into the header,
                        // instead of dissolving it over a second, card-sized copy that
                        // shrinks underneath.
                        //
                        // The banner is placed off this box's own edges: above it is
                        // fixed padding (see [bannerBottom]), and either side the
                        // gutter, which the two widths give back between them.
                        val bannerTopPx = with(density) {
                            -(statusBarTop.roundToPx() + topStrip.roundToPx() + ART_BOX_TOP_PAD.roundToPx())
                        }
                        val boxWidthPx = constraints.maxWidth
                        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                        val square = with(density) {
                            val side = fullArt.roundToPx()
                            val start = ((maxWidth - fullArt) / 2).roundToPx()
                            val left = if (rtl) boxWidthPx - start - side else start
                            val x = ((playerBounds.width - boxWidthPx) / 2f).roundToInt() + left
                            val y = expandedLayout.artTop.roundToPx() - bannerTopPx
                            Rect(Offset(x.toFloat(), y.toFloat()), Size(side.toFloat(), side.toFloat()))
                        }
                        if (square != expandedSquare) SideEffect { expandedSquare = square }
                        // The sleeve's rects are in left-to-right pixels, but
                        // [artStart] is an inset from the start edge, as the card's
                        // slot and the title row take it. Right to left, the card and
                        // the header thumbnail are measured in from the right.
                        fun fromStart(start: Float, width: Float): Float =
                            if (rtl) boxWidthPx - start - width else start
                        // How far the expanded sleeve is the banner rather than the
                        // card. Zero until there is a banner to be, which is to say
                        // until [heroHeight] and the player's width have been measured.
                        fun bannerShare(): Float = if (heroHeight > 0.dp && playerBounds.width > 0) {
                            autoMixStaticSleeveShare(fullBleedArt, heroT.value, heroIncomingStill != null)
                        } else 0f
                        // How much of the banner is on screen: its share, given up as
                        // the sleeve collapses — the same movement as the collapse
                        // rather than a fade chained after it.
                        fun bannerShown(): Float = bannerShare() * (1f - p())
                        // The card's paused shrink, let go of as it collapses.
                        // None for a music video: a video doesn't breathe.
                        fun cardScale(): Float = if (videoMode) 1f else artScale + (1f - artScale) * p()
                        fun inlineVideoRect(): Rect = with(density) {
                            val side = artSize().toPx()
                            val top = artTop().toPx()
                            if (squareVideo) {
                                return@with Rect(Offset(fromStart(artStart().toPx(), side), top), Size(side, side))
                            }
                            val fitted = computeVideoBoxSize(
                                maxWidth = boxWidthPx.toFloat(),
                                maxHeight = side,
                                videoAspect = videoAspectState.value,
                                square = false,
                            )
                            Rect(
                                Offset((boxWidthPx - fitted.width) / 2f, top + (side - fitted.height) / 2f),
                                Size(fitted.width, fitted.height),
                            )
                        }
                        fun cardRect(): Rect = with(density) {
                            val side = artSize().roundToPx().toFloat()
                            val square = Rect(
                                offset = Offset(
                                    fromStart(artStart().roundToPx().toFloat(), side),
                                    artTop().roundToPx().toFloat(),
                                ),
                                size = Size(side, side),
                            )
                            val useNativeAspect = nativeAspectArt && !heroMode && !videoMode && !spotifyCanvasPresentation
                            if (!useNativeAspect && (!videoMode || squareVideo)) return@with square
                            val expandedRect = if (useNativeAspect) {
                                val maxArtW = minOf(boxWidthPx.toFloat(), maxArtWidth.toPx())
                                val availH = expandedLayout.artAreaHeight.toPx()
                                val fitted = fitNativeAspectBox(maxArtW, availH, art.nativeAspect)
                                Rect(
                                    offset = Offset(
                                        (boxWidthPx - fitted.width) / 2f,
                                        expandedLayout.artAreaTop.toPx() + (availH - fitted.height) / 2f,
                                    ),
                                    size = fitted,
                                )
                            } else {
                                inlineVideoRect()
                            }
                            val thumbW = thumbWidth.roundToPx().toFloat()
                            val thumbH = THUMB_SIZE.roundToPx().toFloat()
                            val thumb = Rect(Offset(fromStart(0f, thumbW), 0f), Size(thumbW, thumbH))
                            lerp(expandedRect, thumb, p())
                        }
                        fun sleeveRect(): Rect {
                            val card = cardRect()
                            val share = bannerShare()
                            if (share == 0f) return card
                            val banner = with(density) {
                                Rect(
                                    offset = Offset(-(playerBounds.width - boxWidthPx) / 2f, bannerTopPx.toFloat()),
                                    // A portrait clip's still is as tall as the clip
                                    // is, from the same top edge.
                                    size = Size(
                                        playerBounds.width.toFloat(),
                                        sleeveStillBottomPx().takeIf { it > 0f } ?: heroHeight.roundToPx().toFloat(),
                                    ),
                                )
                            }
                            val thumbSide = with(density) { THUMB_SIZE.roundToPx().toFloat() }
                            val thumb = Rect(Offset(fromStart(0f, thumbSide), 0f), Size(thumbSide, thumbSide))
                            return lerp(card, lerp(banner, thumb, p()), share)
                        }
                        // The box's left edge in the player — the gutter, which the two
                        // widths give back between them.
                        val boxLeftPx = ((playerBounds.width - boxWidthPx) / 2f).roundToInt()
                        // The mini player's cover in this box's own pixels, this frame,
                        // or null when the player isn't docking. The box sits a fixed
                        // padding below the player's top (see [bannerBottom]), and the
                        // player wherever the sheet has put it this frame.
                        fun miniInBox(): Rect? {
                            if (dock == null || !docking()) return null
                            val mini = dock.miniArtOnScreen() ?: return null
                            val anchor = dockFrame.anchor ?: return null
                            val offset = dock.offset() ?: return null
                            dockFrame.offset = offset.toInt().toFloat()
                            return mini.translate(
                                -(anchor.x + boxLeftPx),
                                -(anchor.y + dockFrame.offset - bannerTopPx),
                            )
                        }
                        // How much of the sheet's own travel the artwork rides on its
                        // way between the player and the cover.
                        //
                        // Riding all of it — blending from the cover to where the sleeve
                        // sits on the moving sheet — sent the cover past its mark: that
                        // end of the blend is off the bottom of the screen as the sheet
                        // goes, and for the last stretch it dragged the artwork a good
                        // twenty pixels below the bar before it climbed back. Riding
                        // none of it leaves the artwork standing still under a finger
                        // dragging the player down. This much is the most it can ride and
                        // still never pass the cover — it lands tangentially, its speed
                        // run down to nothing exactly on the cover — and on the way it
                        // still follows the finger most of the way.
                        //
                        // Worked out off the sleeve, once a frame, and shared with the
                        // tile inside it so the two travel together.
                        fun dockRide(sleeve: Rect, mini: Rect): Float {
                            val travel = dock?.sheetTravel ?: return 0f
                            if (travel <= 0f) return 0f
                            // The cover's distance below where the sleeve sits with the
                            // sheet fully open, as a share of the sheet's travel.
                            return ((mini.top + dockFrame.offset - sleeve.top) / travel).coerceIn(0f, 1f)
                        }
                        // A rect of the sleeve's, carried as far towards the cover as
                        // the sheet has gone.
                        fun towardsDock(rect: Rect, mini: Rect?): Rect {
                            if (mini == null) return rect
                            val unridden = dockFrame.offset * (1f - dockFrame.ride)
                            return lerp(mini, rect.translate(0f, -unridden), dockT())
                        }
                        // The banner's dissolve, firmed up into the cover's hard edge as
                        // it docks.
                        fun sleeveShown(): Float = bannerShown() * dockT()
                        fun sleeveCorner(): Dp {
                            val corner = 8.dp * (1f - sleeveShown())
                            val t = dockT()
                            return if (dock == null || t >= 1f) corner else lerp(dock.miniArtCorner(), corner, t)
                        }

                        // The sleeve proper — card, banner and thumbnail in turn, see
                        // [sleeveRect]. Separate from the slot below, which keeps the
                        // card's place for the stats line and the gestures: a banner
                        // is not where the stats sit, nor where a drag should start.
                        Box(
                            modifier = Modifier
                                // Measured and placed at layout time rather than in
                                // composition, so the collapse costs a layout pass and
                                // not a recomposition per frame. Reports no height and
                                // only the box's width: the banner is wider than this
                                // box, and a child measured past its constraints gets
                                // re-centred on them. The width is so a right-to-left
                                // layout still places this at the box's left edge — a
                                // zero-wide node lands on its right, and the rect below,
                                // in left-to-right pixels, would start from there.
                                .layout { measurable, constraints ->
                                    // Stashed for the tile inside, which is measured
                                    // within this, and for the player's own draw.
                                    val mini = miniInBox()
                                    val open = sleeveRect()
                                    if (mini != null) dockFrame.ride = dockRide(open, mini)
                                    val rect = towardsDock(open, mini)
                                    dockFrame.miniInBox = mini
                                    dockFrame.sleeve = rect
                                    val placeable = measurable.measure(
                                        Constraints.fixed(rect.width.roundToInt(), rect.height.roundToInt()),
                                    )
                                    layout(constraints.maxWidth, 0) {
                                        val x = rect.left.roundToInt()
                                        val y = rect.top.roundToInt()
                                        dockFrame.portalLeft = (boxLeftPx + x).toFloat()
                                        dockFrame.portalScale = 1f
                                        dockFrame.portalTop = (y - bannerTopPx).toFloat()
                                        placeable.place(x, y)
                                    }
                                }
                                // While it docks the sleeve is drawn by the player
                                // itself, over everything and outside the player's
                                // fade, rather than here among the things fading
                                // around it. The same node, laid out right here: only
                                // where its pixels land changes.
                                .drawWithContent {
                                    if (docking()) {
                                        sleeveLayer.record { this@drawWithContent.drawContent() }
                                    } else {
                                        drawContent()
                                    }
                                }
                                .graphicsLayer {
                                    // The paused shrink and the swipe nudge belong to
                                    // the full card alone. A banner shrinking or sliding
                                    // would open bare backdrop down the screen's edges,
                                    // and the mini player's cover does neither.
                                    val share = bannerShare()
                                    val idle = cardScale()
                                    val t = dockT()
                                    val open = idle + (1f - idle) * share
                                    val scale = (if (t >= 1f) open else 1f + (open - 1f) * t).finiteScale()
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = (swipeSettle.value * (1f - p()) * (1f - share) * t).finiteScale(0f)
                                }
                                // Haze must observe the drawable layer itself, the
                                // banner included — a source on the surrounding layout
                                // only captured its mesh backdrop.
                                .hazeSource(playerHaze)
                                .graphicsLayer {
                                    // Hands its opacity to a full-bleed clip as the clip
                                    // takes over, and takes it straight back if there
                                    // is no clip mounted to hand it to. The clip is gone
                                    // by the collapse's half, so the sleeve is whole
                                    // again by the time it unmounts.
                                    // Whole while the clip's still is standing in for it.
                                    alpha = (
                                        if (gesturePair != null || stillTakesOver()) 1f
                                        else if (canvasRetiring) canvasRetire.value
                                        else if (staticHeroUnderlay != null) 0f
                                        else if (heroMode && pair?.liveOutgoing == true) 1f
                                        else if ((heroMode || incomingFullWindow) && pair?.liveIncoming == true) 1f - pair.standbyOpacity()
                                        else if (staticCanvasMix) 1f
                                        else if (heroClip != null) 1f - canvasCover.floatValue
                                        else 1f
                                        ) *
                                        // A music video has no square sleeve: its
                                        // picture box stands in, still frame first.
                                        // The sleeve is only the collapsed header's
                                        // thumbnail, and what flies to the mini player.
                                        (if (!videoMode || docking()) 1f else (p() * 2f - 1f).coerceIn(0f, 1f))
                                }
                                .then(
                                    run {
                                        val coloredShadows = castsColoredShadows
                                        val coverGlow = resolveColoredShadowColor(
                                            tint = resolvedAccent ?: accentTarget,
                                            enabled = coloredShadows,
                                        )
                                        Modifier.graphicsLayer {
                                            val shown = sleeveShown()
                                            // A drop shadow grounds a photo; on the flat
                                            // placeholder tile it has nothing to sit behind, so
                                            // it just reads as a second, darker square ringing
                                            // the first. Only cast it once there's actually art,
                                            // and only as a card: the banner has no edge to cast
                                            // one from, so it comes in over the second half of a
                                            // collapse, once the dissolve has all but gone. Let
                                            // go of on the way to the mini player, whose cover
                                            // sits flat in its bar.
                                            val hasTint = coverGlow != DefaultShadowColor
                                            val baseElevation = if (hasTint) 18.dp else 10.dp
                                            shadowElevation = if (castsShadows && coverLoaded()) {
                                                baseElevation.toPx() * (1f - 2f * shown).coerceAtLeast(0f) * dockT()
                                            } else {
                                                0f
                                            }
                                            ambientShadowColor = coverGlow
                                            spotShadowColor = coverGlow
                                            shape = dockFrame.cornerShape(sleeveCorner())
                                            // What `.shadow` did: it clips only when it casts.
                                            clip = coverLoaded()
                                        }
                                    },
                                )
                                .graphicsLayer {
                                    // Clipped a second time, as `.shadow` and then
                                    // `.clip` always did: a card's anti-aliased corners
                                    // come out as they did before the banner moved in.
                                    shape = dockFrame.cornerShape(sleeveCorner())
                                    clip = true
                                    // The mask below erases part of what this layer
                                    // drew, which it can only do in a buffer of its own.
                                    compositingStrategy = if (sleeveShown() > 0f) {
                                        CompositingStrategy.Offscreen
                                    } else {
                                        CompositingStrategy.Auto
                                    }
                                }
                                // The banner dissolves into the backdrop where the
                                // card's bottom edge would have been, and firms back
                                // up into that edge as it collapses.
                                .artworkBottomFade(::sleeveShown, stillFadeFraction),
                        ) {
                            // Empty state lives on this tile, not the AsyncImage: a
                            // background *and* a painter both trying to fill the same
                            // clipped shape is what read as two overlapping squares
                            // whenever there was nothing to paint. One layer, one square.
                            //
                            // Kept at the card's place and size however much of the
                            // banner the sleeve is standing in for: a placeholder is a
                            // card or it is nothing, and blown out to the banner it
                            // would only tint the top third of the screen. Under the
                            // cover, which hides it the moment there is one.
                            Box(
                                modifier = Modifier
                                    // As wide as the sleeve, for the same reason the
                                    // sleeve is as wide as its box: right to left.
                                    .layout { measurable, constraints ->
                                        val card = towardsDock(cardRect(), dockFrame.miniInBox)
                                        val sleeve = dockFrame.sleeve
                                        val placeable = measurable.measure(
                                            Constraints.fixed(card.width.roundToInt(), card.height.roundToInt()),
                                        )
                                        layout(constraints.maxWidth, 0) {
                                            placeable.place(
                                                (card.left - sleeve.left).roundToInt(),
                                                (card.top - sleeve.top).roundToInt(),
                                            )
                                        }
                                    }
                                    .graphicsLayer {
                                        // The card's own shrink and nudge, where the
                                        // sleeve around it is not taking them.
                                        val share = bannerShare()
                                        val idle = cardScale()
                                        val t = dockT()
                                        val scale = (if (t >= 1f) {
                                            idle / (idle + (1f - idle) * share)
                                        } else {
                                            (1f + (idle - 1f) * t) / (1f + (idle + (1f - idle) * share - 1f) * t)
                                        }).finiteScale()
                                        scaleX = scale
                                        scaleY = scale
                                        translationX = (swipeSettle.value * (1f - p()) * share * t).finiteScale(0f)
                                        // Its own corners only once it is smaller than
                                        // the sleeve; as the whole card it takes the
                                        // sleeve's clip, as it always did.
                                        shape = TileShape
                                        clip = share > 0f
                                    }
                                    .drawWithContent {
                                        // A live hero is behind this sleeve. AutoMix makes the
                                        // sleeve visible again for the incoming still, not its
                                        // square empty-state tile over the outgoing video.
                                        if (!heroMode || pair?.liveOutgoing != true || stillTakesOver() || gesturePair != null) {
                                            drawRect(Color.Black.copy(alpha = 0.18f))
                                            drawContent()
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!coverLoaded() && (!canvasRendered || gesturePair != null)) {
                                    Icon(
                                        imageVector = BitChordIcons.MusicNote,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.35f),
                                        modifier = Modifier
                                            .size(40.dp)
                                            .graphicsLayer {
                                                val scale = (1f - 0.5f * p()).finiteScale()
                                                scaleX = scale
                                                scaleY = scale
                                            },
                                    )
                                }
                            }
                            if (gesturePair != null) {
                                AutoMixGestureCover(art, autoMixFrames, gesturePair) {
                                    gesturePair.gestureOutgoing?.image ?: still()?.takeIf { CanvasStills.fresh }?.image
                                }
                            } else if (heroIncomingStill != null && pair != null) {
                                AutoMixIncomingStill(
                                    heroIncomingStill, pair::reveal, pair.generation, polish = !stillMoving,
                                )
                            } else {
                                val portraitSwipeOffset = if (!videoPresentation && !heroMode && !docking()) {
                                    defaultCoverSwipe.swipe.artworkOffset(song)
                                } else 0f
                                DefaultSwipeNeighborCovers(defaultCoverSwipe, portraitSwipeOffset)
                                AutoMixPlayerCover(
                                // Decode at the sleeve's *expanded* size, always.
                                // Coil otherwise sizes the decode to however large
                                // this is when the request goes out — and changing
                                // track from the queue does that while the sleeve is
                                // collapsed to a thumbnail, leaving a thumbnail-sized
                                // bitmap to be blown back up when the queue closes.
                                // Skipping tracks with the transport keeps it sharp
                                // only because the sleeve happens to be full size at
                                // that moment.
                                //
                                // Asked for at the source's own size rather than the
                                // sleeve's: the banner is taller than the card is
                                // wide, and the one bitmap has to serve both shapes
                                // with nothing to upscale between them.
                                art = art,
                                frames = autoMixFrames.baseUnderCanvas(pair),
                                alignment = if (heroMode) Alignment.TopCenter else Alignment.Center,
                                // TextureView-backed canvas frames can arrive
                                // before Coil has decoded the sleeve. Alpha alone
                                // doesn't hide this layer for that window: a
                                // TextureView composites through its own hardware
                                // layer, and on some devices that layer wins the
                                // stacking order against a sibling Compose layer
                                // even when that layer's alpha is zero — so the
                                // still image's empty placeholder still shows
                                // through, above a perfectly healthy animated
                                // cover. Skipping the draw call outright leaves
                                // nothing there to composite, in the wrong order
                                // or otherwise; the request stays mounted so
                                // loading still finishes in the background and
                                // [PlayerArtwork.loaded] still flips the moment it does.
                                modifier = Modifier
                                    .fillMaxSize()
                                    .onSizeChanged { defaultCoverSwipe.artworkWidthPx = it.width.toFloat() }
                                    .graphicsLayer {
                                        val o = if (!videoPresentation && !heroMode && !docking()) {
                                            defaultCoverSwipe.swipe.artworkOffset(song)
                                        } else 0f
                                        translationX = o * size.width
                                    }
                                    .drawWithContent {
                                        if (heroMode && pair?.liveOutgoing == true && !stillTakesOver()) return@drawWithContent
                                        if (staticCanvasMix) {
                                            drawContent()
                                            return@drawWithContent
                                        }
                                        val frame = still()
                                        if (frame == null) {
                                            if (coverLoaded() || !canvasRendered) drawContent()
                                        } else if (
                                            // The clip's still in place of the cover —
                                            // see [stillTakesOver] — and, for the reason
                                            // above, drawn only while it can be seen.
                                            stillTakesOver() || !canvasRendered ||
                                            (heroMode && canvasCover.floatValue < 1f)
                                        ) {
                                            if (canvas?.source == CanvasSource.APPLE && stillTakesOver() && coverLoaded()) {
                                                drawContent()
                                                drawCropped(frame.image, alpha = clipTransitionAlpha(), alignTop = heroMode)
                                            } else {
                                                drawCropped(frame.image, alignTop = heroMode)
                                            }
                                        }
                                    },
                                )
                            }

                            // Where the clip plays when it can't have the banner:
                            // inside the same clip as the still art, taking the
                            // sleeve's corners, shadow and paused shrink for free.
                            if (!heroMode) {
                                // Keep the standby in its original slot while the queue moves.
                                // Do not remount an outgoing decoder past the ordinary cutoff.
                                WhileShown({ !collapsePastHalf || (gestureArtwork && !collapseDone && pair?.incomingClip != null) }) {
                                    CanvasPresentationHost(canvas.takeUnless { collapsePastHalf }, pair?.incomingClip.takeUnless { incomingFullWindow }) { clip, standby ->
                                        val stillStart = remember(clip.url) { if (standby) null else stillAtMount() }
                                        CanvasArtworkPlayer(
                                            canvas = clip,
                                            isPlaying = isPlaying,
                                            // Pause as soon as the panels ask for the collapse.
                                            pausedForTransition = lyricsOpen || queueOpen || queueDragging ||
                                                collapseStarted || dockMoving || overlayOpen.value ||
                                                (standby && pair?.started != true) || (!standby && freezeOutgoingCanvas),
                                            presentationAlpha = {
                                                if (gesturePair != null || stillTakesOver()) 0f
                                                else if (standby) 1f
                                                else if (staticCanvasMix) {
                                                    if (clip.url == retiringCanvas?.url) retiringCanvasAlpha() else 0f
                                                }
                                                else if (incomingFullWindow) 1f - (pair?.standbyOpacity() ?: 0f)
                                                else if (clip.source == CanvasSource.APPLE && coverLoaded()) clipTransitionAlpha()
                                                else 1f
                                            },
                                            startPositionMs = stillStart?.positionMs ?: 0L,
                                            revealInstantly = standby || stillStart != null,
                                            captureStill = if (standby) captureStandby(clip) else !staticCanvasMix && stillMoving,
                                            onStillCaptured = { image, position ->
                                                if (standby) retainGestureStill(clip, true, image, position)
                                                else onStillCaptured(image, position)
                                            },
                                            onResumed = { if (standby) pair?.gestureIncoming = null else onClipResumed() },
                                            onRenderedChanged = {
                                                if (standby) pair?.reportIncoming(it) else {
                                                    canvasSurfaceRendered = it
                                                    pair?.reportOutgoing(it)
                                                }
                                            },
                                            nowPlaying = true,
                                            organicReveal = if (standby) pair?.standbyReveal(!stillMoving) else null,
                                            frameCapturePx = if (!standby && canvasOwnsAmbient && tintsOffClip) {
                                                CANVAS_FRAME_CAPTURE_PX
                                            } else 0,
                                            onFrameCaptured = {
                                                if (!standby && canvasOwnsAmbient && !lyricsOpen && !queueOpen) {
                                                    canvasFrame = it
                                                }
                                            },
                                            refreshFrameEveryMs = if (
                                                standby || !canvasOwnsAmbient || lyricsOpen || queueOpen || dockMoving
                                            ) null else meshRefreshMs,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    val incoming = autoMixFrames?.incoming
                                    if (gesturePair == null && incoming != null && pair?.liveOutgoing == true && !pair.liveIncoming) {
                                        AutoMixIncomingStill(incoming, pair::reveal, pair.generation)
                                    }
                                }
                            }
                        }

                        // The card's slot: where the sleeve sits as a card, whether or
                        // not it is being drawn as one. Holds the stats line and takes
                        // the gestures, both of which belong to the card's place even
                        // while the artwork runs full bleed around it.
                        Box(
                            modifier = Modifier
                                // The lambda overload deliberately: the Dp one reads
                                // its arguments at composition, so an animated offset
                                // recomposes and re-measures this Box once per frame.
                                // Read at placement instead, the same movement costs a
                                // placement pass.
                                .offset { IntOffset(0, artTop().roundToPx()) }
                                // Measure at the exact expanded/collapsed sleeve side
                                // (which may exceed [maxWidth] by 28dp in framed mode)
                                // while reporting [constraints.maxWidth] so Compose never
                                // double-centres an oversized child.
                                .layout { measurable, constraints ->
                                    val side = artSize().roundToPx().coerceAtLeast(0)
                                    val placeable = measurable.measure(Constraints.fixed(side, side))
                                    layout(constraints.maxWidth, placeable.height) {
                                        placeable.placeRelative(artStart().roundToPx(), 0)
                                    }
                                }
                                // Where the dismiss band starts. Read here, above the
                                // paused shrink below, so the band covers the sleeve's
                                // slot rather than the 86% of it that is drawn while
                                // paused — the ring of backdrop the shrink opens up is
                                // still the artwork as far as a finger is concerned, and
                                // a band that breathed with the shrink would hand it
                                // back and forth on every play and pause.
                                .onGloballyPositioned { dismissBandTop = it.boundsInRoot().top }
                                .graphicsLayer {
                                    // The paused shrink and the swipe nudge only make
                                    // sense on the full sleeve.
                                    val idle = cardScale().finiteScale()
                                    scaleX = idle
                                    scaleY = idle
                                    translationX = (swipeSettle.value * (1f - p())).finiteScale(0f)
                                }
                                // Collapsed, the sleeve is the way back: tapping the
                                // thumbnail puts the queue or the lyrics away again.
                                // Expanded, long-pressing opens the layout/skin selector.
                                .then(
                                    if (queueOpen || lyricsOpen) {
                                        Modifier.clickable {
                                            queueOpen = false
                                            closeLyrics()
                                        }
                                    } else {
                                        layoutHold.doubleTapArtworkSeek(
                                            enabled = !layoutPreview && !videoMode && durationMs > 0L,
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
                            contentAlignment = Alignment.Center,
                        ) {
                            // The Best Part pill sits on the sleeve's bottom centre;
                            // stats for nerds now overlay the artwork foot (see below)
                            // without taking any of the space above the deck.
                            if (!videoMode) {
                                WhileShown({ !collapsePastHalf }) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(horizontal = 10.dp, vertical = 8.dp)
                                            .graphicsLayer {
                                                alpha = (1f - p() * 2f).coerceIn(0f, 1f) * spotifyChromeAlpha
                                                val drop = BANNER_FOOT_DROP.toPx() * if (spotifyCanvasPresentation) {
                                                    1f - p()
                                                } else {
                                                    bannerShown()
                                                }
                                                val share = sleeveFootShare(bannerShown(), spotifyCanvasPresentation, compactPortrait)
                                                val scale = cardScale()
                                                val laidOutFromCentre = artSize().toPx() / 2f - 8.dp.toPx() - size.height / 2f + drop
                                                translationY = (drop + sleeveFootHold(laidOutFromCentre, scale, share)).finiteScale(0f)
                                                val counter = sleeveFootCounterScale(scale, share).finiteScale()
                                                scaleX = counter
                                                scaleY = counter
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        BestPartPill(song, position, playerHaze, onSeek, overlayOpen = { overlayOpen.value })
                                    }
                                }
                            }
                        }

                        // Fit the picture inside both axes of the sleeve area.
                        if (videoPresentation) {
                            WhileShown({ !collapsePastHalf && !docking() }) {
                                Box(
                                    modifier = Modifier
                                        .offset {
                                            val bounds = inlineVideoRect()
                                            IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt())
                                        }
                                        .layout { measurable, _ ->
                                            val bounds = inlineVideoRect()
                                            val width = bounds.width.roundToInt().coerceAtLeast(1)
                                            val height = bounds.height.roundToInt().coerceAtLeast(1)
                                            val placeable = measurable.measure(Constraints.fixed(width, height))
                                            layout(width, height) { placeable.placeRelative(0, 0) }
                                        }
                                        .graphicsLayer {
                                            alpha = (1f - p() * 2f).coerceIn(0f, 1f)
                                            translationX = (swipeSettle.value * (1f - p())).finiteScale(0f)
                                        }
                                        .then(
                                            if (!lyricsOpen && !queueOpen) {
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
                                            } else Modifier,
                                        ),
                                ) {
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
                                        modifier = Modifier.clip(RoundedCornerShape(10.dp)),
                                        statusAlignment = Alignment.Center,
                                    )
                                }
                            }
                        }
                            PortraitCollapsedHeader(
                                args = args,
                                prefs = prefs,
                                media = media,
                                panel = panel,
                                hero = hero,
                                currentTitleTop = ::currentTitleTop,
                                titleStart = ::titleStart,
                            )
                            PortraitLyricsAndQueue(
                                args = args,
                                prefs = prefs,
                                modals = modals,
                                media = media,
                                panel = panel,
                                hero = hero,
                                queueHostHeight = queueHostHeight,
                                boxMaxHeight = maxHeight,
                            )
                        }
                        PortraitSlidingDeck(
                            args = args,
                            prefs = prefs,
                            modals = modals,
                            media = media,
                            panel = panel,
                            hero = hero,
                            spreadState = spreadState,
                            appliedSpreadPx = appliedSpreadPx,
                            captureControlSpread = captureControlSpread,
                            versionSwitching = versionSwitching,
                            playerActions = playerActions,
                        )
                    }
                    }
                    }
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
