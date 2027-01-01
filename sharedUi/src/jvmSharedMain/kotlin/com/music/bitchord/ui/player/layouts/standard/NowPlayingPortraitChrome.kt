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
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import com.music.bitchord.ui.effects.LocalGraphicsEffects
import com.music.bitchord.ui.player.controls.NowPlayingVisualizer
import com.music.bitchord.ui.player.controls.isNowPlayingVisualizerAllowed
import com.music.bitchord.ui.player.layouts.NowPlayingLayoutHost
import com.music.bitchord.ui.player.layouts.common.LayoutAutoMixHost
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.common.openLayoutOnHold
import com.music.bitchord.ui.player.layouts.common.swipeIdentity
import com.music.bitchord.ui.player.layouts.layoutAccent
import com.music.bitchord.ui.player.layouts.layoutAccentMs
import com.music.bitchord.ui.player.layouts.layoutBlendsSongs
import com.music.bitchord.ui.player.layouts.common.SlidingPlayerDeck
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
import com.music.bitchord.ui.player.ART_BOX_TOP_PAD
import com.music.bitchord.ui.player.NowPlayingArgs
import com.music.bitchord.ui.player.NowPlayingMediaState
import com.music.bitchord.ui.player.NowPlayingModals
import com.music.bitchord.ui.player.NowPlayingPanelState
import com.music.bitchord.ui.player.NowPlayingPrefs
import com.music.bitchord.ui.player.PLAYER_MAX_WIDTH
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.THUMB_SIZE
import com.music.bitchord.ui.player.controls.ArtistCreditsMarquee
import com.music.bitchord.ui.player.controls.CircleGlyph
import com.music.bitchord.ui.player.controls.GlassDiscPair
import com.music.bitchord.ui.player.controls.LocalPlayerAccent
import com.music.bitchord.ui.player.controls.MARQUEE_ARTIST_STAGGER_MS
import com.music.bitchord.ui.player.controls.MarqueeText
import com.music.bitchord.ui.player.controls.NerdAndAutomixStats
import com.music.bitchord.ui.player.controls.PlaybackQualityLabel
import com.music.bitchord.ui.player.controls.PlayerScrubber
import com.music.bitchord.ui.player.controls.SlidingSongInfo
import com.music.bitchord.ui.player.controls.TransportRow
import com.music.bitchord.ui.player.controls.opensPage
import com.music.bitchord.ui.player.lyrics.CurrentLyricStrip
import com.music.bitchord.ui.player.lyrics.LyricsPanel
import com.music.bitchord.ui.player.lyrics.LyricsPickBar
import com.music.bitchord.ui.player.lyrics.LyricsStatusWithChange
import com.music.bitchord.ui.player.lyrics.LyricsTranslationMotion
import com.music.bitchord.ui.player.lyrics.RomanizationToggleButton
import com.music.bitchord.ui.player.lyrics.TranslationToggleButton
import com.music.bitchord.ui.player.panels.InlineQueue
import com.music.bitchord.ui.player.panels.artistCredits

@Composable
internal fun PortraitCollapsedHeader(
    args: NowPlayingArgs,
    prefs: NowPlayingPrefs,
    media: NowPlayingMediaState,
    panel: NowPlayingPanelState,
    hero: NowPlayingHeroAndDockState,
    currentTitleTop: () -> Dp,
    titleStart: () -> Dp,
) = with(args) {
    with(prefs) {
        with(media) {
            with(panel) {
                with(hero) {
                    val density = LocalDensity.current
                        // ---- Title + menu (collapsed header only) ----
                        // While the player is open the same credits live in the bottom
                        // deck (see SlidingPlayerDeck); here they belong to the header
                        // over the lyrics/queue, next to the collapsed thumbnail. For
                        // Spotify's compact Canvas state the deck can stand down while
                        // the title stays at the bottom, so this row still carries it.
                        WhileShown({
                            collapsePastHalf ||
                                (spotifyCanvasPresentation && (!spotifyCanvasControlsOpen || !playerDeckSettledOpen))
                        }) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    val collapseIn = ((p() - 0.5f) * 2f).coerceIn(0f, 1f)
                                    val canvasIn = if (spotifyCanvasPresentation) {
                                        (1f - playerDeckReveal.value).coerceIn(0f, 1f)
                                    } else {
                                        0f
                                    }
                                    alpha = maxOf(collapseIn, canvasIn)
                                }
                                // Collapsed, this row shares the header with the sleeve
                                // rather than sitting under it, and the two are not the
                                // same height — centring the credits in the taller of
                                // the two boxes left them riding low against the
                                // artwork they belong to. Only as it collapses: opened
                                // out, the row is below the sleeve and owns its band.
                                // Read the animated value during placement. The Dp
                                // overload would recompose and remeasure this whole
                                // weighted player region on every animation frame.
                                .offset {
                                    IntOffset(
                                        x = 0,
                                        y = (
                                            currentTitleTop() -
                                                lerp(0.dp, (portraitHeaderHeight - THUMB_SIZE) / 2, p())
                                        ).roundToPx(),
                                    )
                                }
                                // What `.padding(start = titleStart)` laid out, asked at
                                // measure time instead of composition.
                                .layout { measurable, constraints ->
                                    val start = titleStart().roundToPx()
                                    val placeable = measurable.measure(constraints.offset(horizontal = -start))
                                    layout(
                                        constraints.constrainWidth(placeable.width + start),
                                        constraints.constrainHeight(placeable.height),
                                    ) { placeable.placeRelative(start, 0) }
                                }
                                .height(portraitHeaderHeight)
                                // Where the dismiss band ends — see its top on the
                                // artwork above. Taken from the row rather than added up
                                // from the sleeve so the gap between the two is inside
                                // the band as well: it is a gap in one block, not a seam
                                // between two, and a finger should not be able to find it.
                                .onGloballyPositioned {
                                    if (spotifyCanvasPresentation && p() < 0.5f) {
                                        dismissBandBottom = it.boundsInRoot().bottom + with(density) { portraitOriginHeight.toPx() }
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                Modifier
                                    .weight(1f)
                                    // Scaling the already measured type is a draw-only
                                    // operation. Animating fontSize forced both marquee
                                    // texts through shaping and measurement every frame.
                                    .graphicsLayer {
                                        val scale = 1f - 0.2f * p()
                                        scaleX = scale
                                        scaleY = scale
                                        transformOrigin = TransformOrigin(0f, 0.5f)
                                    },
                            ) {

                                // Only while these credits are the screen. Collapsed into
                                // a header over the queue or the lyrics they are a label
                                // on a list, and a label that crawls pulls the eye off
                                // whatever is being read below it.
                                //
                                // Asked inside each sliding block's content, so the
                                // switch recomposes the two lines and not the box
                                // round the whole sleeve — and asked of the panels
                                // first, so a collapse a tap asked for stops the crawl
                                // with the tap, instead of a frame into the movement.
                                val scrolls = {
                                    !(lyricsOpen || queueOpen || queueDragging) && !collapsePastSettling
                                }
                                SlidingSongInfo(
                                    song = song,
                                    transition = infoTransition,
                                    modifier = Modifier,
                                ) { infoSong ->
                                    val song = infoSong
                                    var titleOverflowing by remember { mutableStateOf(false) }
                                    val scrolling = scrolls()
                                    val artistColor = LocalPlayerAccent.current.copy(alpha = 0.72f)
                                    Column {
                                        MarqueeText(
                                            text = song.title,
                                            style = MaterialTheme.typography.titleLarge.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 20.sp,
                                                shadow = Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, 1f), 4f),
                                            ),
                                            color = LocalPlayerAccent.current,
                                            enabled = scrolling,
                                            // Before the title, in the artist line's
                                            // colour.
                                            leading = if (song.isExplicit == true) {
                                                { ExplicitBadge(color = artistColor) }
                                            } else {
                                                null
                                            },
                                            onOverflowChange = { titleOverflowing = it },
                                            // Only the tracks YouTube hands us a browse id for
                                            // lead anywhere; the rest stay plain text.
                                            modifier = Modifier.opensPage(song.albumId, onOpenAlbum),
                                        )
                                        ArtistCreditsMarquee(
                                            text = song.artist,
                                            credits = remember(song.artist, song.artists, song.artistId) {
                                                artistCredits(song.artist, song.artists, song.artistId)
                                            },
                                            style = MaterialTheme.typography.titleLarge.copy(
                                                fontWeight = FontWeight.W500,
                                                fontSize = 20.sp,
                                                shadow = Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, 1f), 4f),
                                            ),
                                            color = artistColor,
                                            enabled = scrolling,
                                            // A title that's also scrolling gets to go first —
                                            // starting together reads as clutter, so the artist
                                            // waits a beat before it joins in.
                                            startDelayMillis = if (titleOverflowing) MARQUEE_ARTIST_STAGGER_MS else 0L,
                                            onOpenArtist = onOpenArtist,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            // Beside the credits rather than down in the toggle row:
                            // liking is about *this song*, and the row below is about
                            // how the queue plays. Guests get nothing to tap, since
                            // there's no account to record it against — except on a
                            // local file or a finished download, whose star is the
                            // device's own Liked playlist and needs no account.
                            // One frost behind both discs — see [GlassDiscPair].
                            GlassDiscPair(
                                hazeState = playerHaze,
                                overlayOpen = { overlayOpen.value },
                            ) {
                                if (canLike) {
                                    val liked = likeStatus == LikeStatus.LIKE
                                    CircleGlyph(
                                        icon = if (liked) BitChordIcons.HeartFilled else BitChordIcons.Heart,
                                        contentDescription = stringResource(
                                            if (liked) Res.string.remove_from_liked else Res.string.like,
                                        ),
                                        onClick = onToggleLike,
                                        active = liked,
                                        haptic = if (liked) Haptic.ToggleOff else Haptic.ToggleOn,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                // While the lyrics are up the menu glyph becomes the share
                                // entry: the same pick mode a long-press on a line opens,
                                // only on phones where a card can actually be made. While
                                // picking it is the way back out again — the bar below
                                // already holds Share.
                                // Only once the sleeve has fully collapsed: the moment it starts
                                // coming back the glyph is the menu again.
                                // And only while the half player under the lyrics is tucked
                                // away: with it up, the screen is the player again and the
                                // glyph is its menu. A pick in progress keeps its Close
                                // whichever way the controls are.
                                val lyricsShareGlyphVisible = lyricsOpen && collapseDone && lyricsShareEnabled &&
                                    !lyrics.isNullOrEmpty() && (!lyricsControlsOpen || lyricPicker.picking)
                                CircleGlyph(
                                    icon = when {
                                        showRevertCue -> Icons.AutoMirrored.Rounded.Undo
                                        lyricsShareGlyphVisible && lyricPicker.picking -> Icons.Rounded.Close
                                        lyricsShareGlyphVisible -> Icons.Rounded.IosShare
                                        else -> Icons.Rounded.MoreHoriz
                                    },
                                    contentDescription = stringResource(
                                        when {
                                            showRevertCue -> Res.string.more
                                            lyricsShareGlyphVisible && lyricPicker.picking -> Res.string.cancel
                                            lyricsShareGlyphVisible -> Res.string.share
                                            else -> Res.string.more
                                        },
                                    ),
                                    onClick = when {
                                        showRevertCue -> onOpenMenu
                                        lyricsShareGlyphVisible && lyricPicker.picking -> lyricPicker.cancel
                                        lyricsShareGlyphVisible -> lyricPicker.beginPicking
                                        else -> onOpenMenu
                                    },
                                    haptic = if (lyricsShareGlyphVisible && !showRevertCue) {
                                        Haptic.Select
                                    } else {
                                        Haptic.Tap
                                    },
                                    modifier = Modifier.menuAnchor(),
                                )
                            }
                        }
                        }

                        // [lyricsOpen] asked first: a close has already hidden the
                }
            }
        }
    }
}

@Composable
internal fun BoxScope.PortraitLyricsAndQueue(
    args: NowPlayingArgs,
    prefs: NowPlayingPrefs,
    modals: NowPlayingModals,
    media: NowPlayingMediaState,
    panel: NowPlayingPanelState,
    hero: NowPlayingHeroAndDockState,
    queueHostHeight: Dp,
    boxMaxHeight: Dp,
) = with(args) {
    with(prefs) {
        with(modals) {
            with(media) {
                with(panel) {
                    with(hero) {
                        val density = LocalDensity.current
                        // header — which is its first frame of moving.
                        val lyricsPanelVisible = lyricsOpen && collapseDone
                        if (lyricsPanelVisible || playerPrewarmStage >= 2) {
                                LyricsTranslationMotion(
                                    trigger = lyricsTranslation.transition,
                                    reduceMotion = lyricsTranslation.reduceMotion,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(top = portraitHeaderHeight)
                                        // Keep the prepared list measured but completely
                                        // outside hit-testing/drawing until it is needed.
                                        .offset {
                                            if (lyricsPanelVisible) IntOffset.Zero else IntOffset(100_000, 0)
                                        }
                                        // Arrives after the sleeve has finished collapsing
                                        // into the header rather than during — see
                                        // [collapseDone]. Fading lyrics in over a sleeve
                                        // still mid-collapse doubled the same movement in
                                        // two places on screen at once, and composing them
                                        // there was what made the collapse stutter.
                                        .graphicsLayer { alpha = if (lyricsPanelVisible) panelFade.value else 0f }
                                        // Above the mesh, so the share bar frosts the words
                                        // under it and not just the backdrop.
                                        .then(if (!frostOff) Modifier.hazeSource(queueHaze, zIndex = 1f) else Modifier),
                                ) { particleProgress ->
                                    LyricsPanel(
                                        lines = lyricsTranslation.primaryLines,
                                        subTracks = lyricsTranslation.subTracks,
                                        trackKey = song.videoId,
                                        playhead = lyricsPlayhead,
                                        looking = !lyricsUnavailable,
                                        isPlaying = isPlaying && position.advancing,
                                        active = lyricsPanelVisible,
                                        onSeekToLine = seekToLyric,
                                        controlsOpen = lyricsControlsOpen,
                                        onRevealControls = { lyricsControlsOpen = true },
                                        onHideControls = { lyricsControlsOpen = false },
                                        translationProgress = particleProgress,
                                        onScrollingChange = { lyricsScrolling = it },
                                        canPick = lyricsShareEnabled,
                                        picking = lyricPicker.picking,
                                        picked = lyricPicker.picks,
                                        onPickLine = lyricPicker.pick,
                                        onTogglePick = lyricPicker.toggle,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }

                            // Floated over the foot of the lyrics rather than placed in
                            // the controls below them. In the controls it was a row of
                            // layout like any other, and the bottom block is measured at
                            // its natural height — so the button's 34dp came straight
                            // off the panel above it and the lyrics lost a line. Drawn
                            // here it costs the panel nothing and still reads as sitting
                            // on top of the half player, because that is where it is.
                            //
                            // Arrives and leaves on the controls' own fade: the panel is
                            // for reading, and a control parked over the words when
                            // nobody asked for the controls is one more thing between
                            // the reader and them.
                            val translateShown = lyricsPanelVisible && lyricsControlsOpen
                            val translateFade by animateFloatAsState(
                                targetValue = if (translateShown) 1f else 0f,
                                animationSpec = tween(if (translateShown) 220 else 160),
                                label = "translateFade",
                            )
                            if (translateFade > 0.01f && !lyricPicker.picking) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .graphicsLayer { alpha = translateFade },
                                ) {
                                    RomanizationToggleButton(
                                        state = lyricsTranslation.romanizationState,
                                        showingRomanization = lyricsTranslation.showingRomanization,
                                        enabled = translateShown && !lyrics.isNullOrEmpty(),
                                        onClick = lyricsTranslation.toggleRomanization,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .graphicsLayer { alpha = translateFade },
                                ) {
                                    TranslationToggleButton(
                                        state = lyricsTranslation.translationState,
                                        showingTranslation = lyricsTranslation.showingTranslation,
                                        // Not tappable on the way out: a disc at 20%
                                        // opacity is on its way to gone, not a target.
                                        enabled = translateShown && !lyrics.isNullOrEmpty(),
                                        onClick = lyricsTranslation.toggleTranslation,
                                    )
                                }
                            }
                            // The bar arrives and leaves without a transition of its own:
                            // it is an instruction over the words, and one that has to
                            // be legible the instant it is on. Anything that animated
                            // would be over the reader's first pick anyway.
                            if (lyricPicker.picking) {
                                LyricsPickBar(
                                    shareEnabled = lyricPicker.picks.isNotEmpty() &&
                                        !lyricPicker.overBudget,
                                    onCancel = lyricPicker.cancel,
                                    onShare = lyricPicker.share,
                                    hazeState = queueHaze,
                                    modifier = Modifier.align(Alignment.BottomCenter),
                                )
                            }
                        }

                        // Toggles and the queue arrive after the sleeve has finished
                        // travelling, and leave before it starts coming back.
                        // Held back until the sleeve has settled, exactly as the lyric
                        // sheet above is — except while a finger is actually dragging
                        // the queue in. A drag is direct manipulation: the queue has to
                        // be under the finger the whole way for the gesture to mean
                        // anything, and the person doing it is setting the pace, so
                        // there is no animation of ours for the composition to trip up.
                        //
                        // Gone with [queueOpen], as the lyrics are with theirs, rather
                        // than a frame later when the sleeve first moves: listening
                        // for that frame was a recomposition on it.
                        val queueContentHeight = (queueHostHeight - ART_BOX_TOP_PAD - 18.dp)
                            .coerceAtLeast(0.dp)
                        val queueDeckInset = (queueContentHeight - boxMaxHeight).coerceAtLeast(0.dp)
                        val queuePanelVisible = !lyricsOpen &&
                            (queueDragging || (queueOpen && queueShowing && collapseDone))
                        if (queuePanelVisible || playerPrewarmStage >= 3 || queuePaneMounted) {
                            // Retain the list's state even if it was opened before prewarm.
                            SideEffect { queuePaneMounted = true }
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .layout { measurable, constraints ->
                                        val height = queueContentHeight.roundToPx()
                                        val placeable = measurable.measure(
                                            constraints.copy(minHeight = height, maxHeight = height),
                                        )
                                        // Keep the parent's allocation for deck placement, but
                                        // never resize the queue's measured viewport mid-fling.
                                        layout(placeable.width, constraints.maxHeight) {
                                            placeable.placeRelative(0, 0)
                                        }
                                    }
                                    .padding(top = portraitHeaderHeight)
                                    .offset {
                                        if (queuePanelVisible) IntOffset.Zero else IntOffset(100_000, 0)
                                    }
                                    .graphicsLayer {
                                        alpha = if (!queuePanelVisible) {
                                            0f
                                        } else if (queueDragging) {
                                            ((queueSlide.floatValue - 0.45f) / 0.55f).coerceIn(0f, 1f)
                                        } else {
                                            panelFade.value
                                        }
                                        translationY = if (queuePanelVisible) {
                                            (1f - queueSlide.floatValue) * 26.dp.toPx()
                                        } else {
                                            0f
                                        }
                                    },
                            ) {
                                InlineQueue(
                                    queue = queue,
                                    currentIndex = queueIndex,
                                    autoplayEnabled = autoplayEnabled,
                                    autoplayMode = autoplayMode,
                                    onAutoplayModeChange = onAutoplayModeChange,
                                    controlsLocked = controlsLocked,
                                    hazeState = queueHaze,
                                    onJumpTo = onJumpTo,
                                    onRemove = onRemoveFromQueue,
                                    onMove = onMoveInQueue,
                                    onClear = onClearQueue,
                                    onClearAppend = onClearAppendQueue,
                                    onSongMenu = onQueueSongMenu,
                                    onScrollingChange = { queueScrolling = it },
                                    onSwipeToQueue = onQueueSwipeToQueue,
                                    gesturesEnabled = queuePanelVisible && queueOpen && !queueDragging,
                                    scrollAnchor = queueScrollAnchor,
                                    undoNotice = queueUndoNotice,
                                    selection = queueSelection,
                                    onBulkAction = onQueueBulkAction,
                                    onRemoveSelected = onQueueRemoveEntries,
                                    onDragActiveChange = onQueueDragActiveChange,
                                    onAddAllToPlaylist = onQueueAddAllToPlaylist,
                                    playerDeckInset = queueDeckInset,
                                    collapsePlayerOnScroll = true,
                                    onRevealPlayer = { if (!queueSelection.active) queueControlsOpen = true },
                                    onHidePlayer = { queueControlsOpen = false },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PortraitSlidingDeck(
    args: NowPlayingArgs,
    prefs: NowPlayingPrefs,
    modals: NowPlayingModals,
    media: NowPlayingMediaState,
    panel: NowPlayingPanelState,
    hero: NowPlayingHeroAndDockState,
    spreadState: PortraitControlSpreadState,
    appliedSpreadPx: Int,
    captureControlSpread: Boolean,
    versionSwitching: Boolean,
    playerActions: @Composable (Boolean) -> Unit,
) = with(args) {
    with(prefs) {
        with(modals) {
            with(media) {
                with(panel) {
                    with(hero) {
                    val density = LocalDensity.current
                    // ---- Bottom: lyric strip, scrubber, transport, volume, toggles ----
                    // One block, measured at its natural height and pinned to the foot
                    // of the player. Whatever is left over above it is the artwork's,
                    // which is what keeps this row of controls in the same place on
                    // every screen instead of being shoved off the bottom of a tall one.
                    SlidingPlayerDeck(
                        // A pick owns the screen: the transport is hidden for as long
                        // as it is on, and a scroll that would reveal it is refused
                        // (see [LyricsPanel]'s bottom-half tap), so nothing brings the
                        // player back under somebody choosing lines.
                        visible = !lyricPicker.picking &&
                            (!lyricsOpen || lyricsControlsOpen) &&
                            (!queueOpen || (queueControlsOpen && !queueSelection.active)) &&
                            (!spotifyCanvasPresentation || spotifyCanvasControlsOpen || mixing),
                        reveal = playerDeckReveal,
                        // Back to the main player from lyrics or the queue with the
                        // deck stood down: the sleeve is about to come back out, so
                        // the deck has to hold its full height from the first frame.
                        // Asked when the deck is shown rather than read here — [p]
                        // read in this scope recomposes the whole player with it.
                        fadeIn = { !lyricsOpen && !queueOpen && p() > 0f },
                    ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .measureDeckBaseHeight(
                                appliedSpreadPx = appliedSpreadPx,
                                enabled = captureControlSpread,
                                state = spreadState,
                            )
                            .onSizeChanged { size ->
                                if (spotifyCanvasPresentation) {
                                    val measuredHeight = with(density) { size.height.toDp() }
                                    if (measuredHeight != spotifyCanvasDeckHeight) {
                                        spotifyCanvasDeckHeight = measuredHeight
                                    }
                                }
                            },
                    ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = PLAYER_MAX_WIDTH)
                            .fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                    // Title, artist, like/menu, stats and "Playing from" belong with
                    // the controls while the player is open, rather than between the
                    // cover and the deck. Faded with the collapse and removed once the
                    // sleeve has settled into the header for the lyrics or the queue —
                    // the header carries the same credits from there, and removing the
                    // block only then keeps the box above it the size the collapse
                    // animation was computed against.
                    DefaultDeckCreditsSection(deckCreditsCall)
                    // Current lyric, one line, directly above the scrubber. It stays in
                    // the layout — and stays fully visible — whether or not the queue
                    // is open: dropping it would shorten this block and the controls
                    // under it would jump the moment the queue started sliding in, and
                    // fading it away behind the queue left this the one place in the
                    // player where the current line simply vanished.
                    //
                    // Switched off in Settings it goes entirely, rather than sitting
                    // there saying no lyrics were found: none were looked for. It is
                    // accompanied by a dedicated lyrics button in the bottom row. Its
                    // one-line slot remains, invisibly, so opening lyrics cannot grow
                    // the half-player merely to make room for the source label.
                    // One fixed slot for whichever line fills it. They were each
                    // left to their own height — the sung line a 20sp box, the
                    // loading, "not available", status and blank lines titleMedium's
                    // 24sp, taller again in Devanagari or Thai — so every track change
                    // (sung line → loading line) grew the deck and shrank the sleeve.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(lyricSlotHeight)
                            .then(if (lyricsStyle != LyricsStyle.DEFAULT) Modifier.clipToBounds() else Modifier),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                    if (!lyricsOpen && syncedLyricsEnabled && !hideLyricsPreview) {
                        CurrentLyricStrip(
                            lines = lyricsTranslation.displayedLyrics,
                            trackKey = song.videoId,
                            playhead = lyricsPlayhead,
                            isPlaying = isPlaying && position.advancing,
                            lyricsUnavailable = lyricsUnavailable,
                            loadingText = lyricsLoadingText,
                            // Still visible over the queue, so still a valid way in:
                            // opens the same full lyrics panel it always has, closing
                            // the queue behind it the same way the "Up next" glyph
                            // closes lyrics behind the queue.
                            onClick = openLyrics,
                        )
                    }
                    if (!lyricsOpen && !syncedLyricsEnabled) {
                        Text(
                            text = "\u00A0",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            modifier = Modifier
                                .fillMaxWidth()
                                .offset(y = 6.dp)
                                .padding(vertical = 4.dp),
                        )
                    }
                    if (lyricsOpen) {
                        LyricsStatusWithChange(
                            status = lyricsTranslation.status,
                            onStatusClick = { showLyricsProviders = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .offset(y = 6.dp)
                                .padding(vertical = 4.dp),
                        )
                    }
                    }
                    val showLiveVisualizer = !layoutPreview &&
                        !spotifyCanvasPresentation &&
                        !videoMode &&
                        isNowPlayingVisualizerAllowed(
                            audioVisualizerEnabled = LocalGraphicsEffects.current.audioVisualizer,
                            reduceAnimation = reduceAnimation,
                            lyricsOpen = lyricsOpen,
                            queueOpen = queueOpen,
                            containerHeightDp = windowHeight.value,
                        )
                    AnimatedVisibility(
                        visible = showLiveVisualizer,
                        enter = expandVertically(tween(180)) + fadeIn(tween(180)),
                        exit = shrinkVertically(tween(150)) + fadeOut(tween(150)),
                    ) {
                        NowPlayingVisualizer(
                            isPlaying = isPlaying && position.advancing && !overlayOpen.value && !dockMoving,
                            reduceAnimation = reduceAnimation,
                            visible = true,
                            tint = resolvedAccent ?: accentTarget,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp),
                        )
                    }
                    val transitionWindow by PlayerSettings.smartTransitionWindow.collectAsStateWithLifecycle()
                    PlayerScrubber(
                        shown = shown,
                        durationMs = durationMs,
                        loading = versionSwitching,
                        mixing = mixing && !scrub.scrubbing,
                        // Hidden while scrubbing: the planner is still describing
                        // where the transition *would* be, and a marker sitting under
                        // a finger that is moving the playhead invites reading it as
                        // a drag target.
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
                    if (showNerdStats) {
                        Spacer(Modifier.height(if (compactPortrait) 2.dp else 4.dp))
                        NerdAndAutomixStats(
                            song = song,
                            modifier = Modifier.fillMaxWidth(),
                            reserveSpace = true,
                        )
                    }

                    val transport: @Composable () -> Unit = {
                        TransportRow(
                            compact = compactPortrait,
                            isPlaying = isPlaying,
                            isLoading = isLoading || audioVersionSwitching,
                            previousEnabled = !controlsLocked &&
                                (hasPrevious || pastRestartPoint),
                            nextEnabled = !controlsLocked && hasNext,
                            onPrevious = onPrevious,
                            onPlayPause = onPlayPause,
                            onNext = onNext,
                            animationsActive = !lyricPicker.picking &&
                                (!lyricsOpen || lyricsControlsOpen) &&
                                (!queueOpen || queueControlsOpen) &&
                                (!spotifyCanvasPresentation || spotifyCanvasControlsOpen || mixing),
                            trackId = song.videoId,
                            durationMs = durationMs,
                            currentPositionMs = { (shown() * durationMs).toLong() },
                            controlsLocked = controlsLocked,
                            onBlockedControl = onBlockedControl,
                            onSeek = onSeek,
                        )
                    }
                    PortraitTransportAndVolumeSection(
                        hideVolumeBar = hideVolumeBar,
                        transportTopGap = transportTopGap,
                        transportBottomGap = transportBottomGap,
                        volumeBottomGap = volumeBottomGap,
                        spreadPx = appliedSpreadPx,
                        transport = transport,
                        volumeValue = { volume.level.value },
                        onVolumeChange = onVolumeChange,
                        onVolumeChangeFinished = onVolumeChangeFinished,
                    )

                    playerActions(false)
                    Spacer(Modifier.height(deckBottomPadding))
                    }
                    }
                    }
                }
            }
        }
    }
}
}
