package com.music.bitchord.ui.tv.player

import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import com.music.bitchord.ui.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.media3.common.Player
import com.music.bitchord.data.NerdStats
import com.music.bitchord.data.canvas.CanvasArtwork
import com.music.bitchord.data.canvas.CanvasRepository
import com.music.bitchord.data.canvas.CanvasSource
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.model.AutoplayMode
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.SpeakerAppearance
import com.music.bitchord.data.settings.SpectrumAppearance
import com.music.bitchord.data.settings.TapeDeckAppearance
import com.music.bitchord.data.settings.TvSettings
import com.music.bitchord.data.settings.VinylAppearance
import com.music.bitchord.playback.PlaybackPosition
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.ic_dolby_atmos
import com.music.bitchord.sharedui.resources.ic_player_next
import com.music.bitchord.sharedui.resources.ic_player_pause
import com.music.bitchord.sharedui.resources.ic_player_play
import com.music.bitchord.sharedui.resources.ic_player_previous
import com.music.bitchord.ui.icons.BitChordIcons
import com.music.bitchord.data.settings.TvPlayerStyle
import com.music.bitchord.ui.player.automix.ArtworkMeshBackdrop
import com.music.bitchord.ui.player.CanvasArtworkPlayer
import com.music.bitchord.ui.player.lyrics.LyricsSubTrack
import com.music.bitchord.ui.player.lyrics.SyncedLyricsPanel
import com.music.bitchord.ui.player.TvPosterArtworkPanel
import com.music.bitchord.ui.player.TvPosterInteractiveLyricsPanel
import com.music.bitchord.ui.player.TvSpeakerStage
import com.music.bitchord.ui.player.TvSpectrumStage
import com.music.bitchord.ui.player.TvTapeDeckStage
import com.music.bitchord.ui.player.TvVinylTurntableStage
import com.music.bitchord.ui.player.automix.rememberArtworkMesh
import com.music.bitchord.ui.tv.components.TvActivityIndicator
import com.music.bitchord.ui.tv.components.TvArtwork
import com.music.bitchord.ui.tv.components.TvButton
import com.music.bitchord.ui.tv.components.TvRow
import com.music.bitchord.ui.tv.components.TvLockup
import com.music.bitchord.ui.tv.components.tvClick
import com.music.bitchord.ui.tv.components.tvInitialFocus
import com.music.bitchord.ui.tv.components.tvLift
import com.music.bitchord.ui.tv.components.tvPlatter
import com.music.bitchord.ui.tv.theme.TvGlass
import com.music.bitchord.ui.tv.theme.TvType
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource
import java.util.Locale

@Composable
private fun rememberTvCanvasArtwork(
    song: Song,
    allowed: Boolean,
    allowBehindLyrics: Boolean,
    extraAllowed: Boolean = true,
    filterDisabledSpotify: Boolean = false,
): CanvasArtwork? {
    val canvasEnabled by AppSettings.animatedCanvas.collectAsState()
    val canvasOverCellular by AppSettings.canvasOverCellular.collectAsState()
    val meteredConnection by AppSettings.meteredConnection.collectAsState()
    val lyricsCanvasEnabled by TvSettings.tvLyricsCanvasEnabled.collectAsState()
    val disableSpotifyCanvas by AppSettings.disableSpotifyCanvas.collectAsState()
    val effectiveAllowed = canvasEnabled &&
        (meteredConnection != true || canvasOverCellular) &&
        extraAllowed &&
        (allowed || (allowBehindLyrics && lyricsCanvasEnabled))
    var canvas by remember(song.videoId) { mutableStateOf<CanvasArtwork?>(null) }
    LaunchedEffect(song.videoId, effectiveAllowed, disableSpotifyCanvas) {
        canvas = null
        canvas = if (effectiveAllowed) CanvasRepository.canvasFor(song) else null
    }
    if (!effectiveAllowed) return null
    return if (filterDisabledSpotify) {
        canvas?.takeIf { !disableSpotifyCanvas || it.source != CanvasSource.SPOTIFY }
    } else {
        canvas
    }
}

/**
 * The cover, and the lyrics beside it when the song has them. Without lyrics the
 * cover sits centred and a little larger; it glides to the left as lyrics arrive.
 * The move is a single layer transform, so it costs no layout.
 */
@Composable
internal fun TvNowPlayingStage(
    song: Song,
    isPlaying: Boolean,
    position: PlaybackPosition,
    lyrics: List<LyricLine>,
    subTracks: List<LyricsSubTrack>,
    showLyrics: Boolean,
    lyricsLoading: Boolean,
    interactiveLyrics: Boolean,
    accent: Color,
    controlsVisible: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    // While the transport is up the lyrics fade out above it rather than run under it.
    val underControls by animateFloatAsState(if (controlsVisible) 1f else 0f, tween(320), label = "lyricsFade")
    val canvas = rememberTvCanvasArtwork(song = song, allowed = !showLyrics, allowBehindLyrics = true, filterDisabledSpotify = true)
    val side by animateFloatAsState(if (showLyrics) 1f else 0f, tween(520), label = "artToSide")

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val centredSize = (maxHeight * 0.62f).coerceAtMost(320.dp)
        val sideSize = (maxHeight * 0.54f).coerceAtMost(272.dp)
        val sideStart = 51.dp
        val lift = 21.dp // sit a little above centre, clear of the transport
        val centredX = (maxWidth - centredSize) / 2
        val centredY = (maxHeight - centredSize) / 2 - lift
        val sideY = (maxHeight - sideSize) / 2 - lift
        val shape = RoundedCornerShape(11.dp)

        Box(
            modifier = Modifier
                .offset(x = centredX, y = centredY)
                .size(centredSize)
                .graphicsLayer {
                    val scale = lerp(1f, sideSize / centredSize, side)
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                    translationX = lerp(0f, (sideStart - centredX).toPx(), side)
                    translationY = lerp(0f, (sideY - centredY).toPx(), side)
                    shadowElevation = 29.dp.toPx()
                    this.shape = shape
                    clip = true
                },
        ) {
            TvArtwork(url = song.thumbnailUrl, px = 720, shape = RectangleShape, modifier = Modifier.fillMaxSize())
            canvas?.let {
                    CanvasArtworkPlayer(canvas = it, isPlaying = isPlaying, modifier = Modifier.fillMaxSize())
            }
        }

        // With the transport away, the song is named under the cover: the title and
        // artist the transport carries, riding the same glide to the side.
        val captionShown by animateFloatAsState(if (controlsVisible) 0f else 1f, tween(320), label = "captionFade")
        if (captionShown > 0f) {
            val captionGap = 14.dp
            val sideCaptionY = sideY + sideSize + captionGap
            Column(
                modifier = Modifier
                    .offset(x = centredX, y = centredY + centredSize + captionGap)
                    .width(centredSize)
                    .graphicsLayer {
                        val scale = lerp(1f, sideSize / centredSize, side)
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = scale
                        scaleY = scale
                        translationX = lerp(0f, (sideStart - centredX).toPx(), side)
                        translationY = lerp(0f, (sideCaptionY - (centredY + centredSize + captionGap)).toPx(), side)
                        alpha = captionShown
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = song.title,
                    style = TvType.Title.copy(fontSize = 19.sp, lineHeight = 24.sp),
                    color = TvGlass.TextPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (song.artist.isNotBlank()) {
                    Text(
                        text = song.artist,
                        style = TvType.Body.copy(fontWeight = FontWeight.W400, fontSize = 14.sp),
                        color = TvGlass.TextSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (showLyrics || side > 0f) {
            TvLyricsPane(
                song = song,
                lyrics = lyrics,
                subTracks = subTracks,
                position = position,
                lyricsLoading = lyricsLoading,
                isPlaying = isPlaying,
                interactiveLyrics = interactiveLyrics,
                accent = accent,
                underControls = underControls,
                onSeek = onSeek,
                modifier = Modifier
                    .padding(
                        start = sideStart + sideSize + 51.dp,
                        end = 38.dp,
                        top = if (interactiveLyrics) 36.dp else 0.dp,
                        bottom = if (interactiveLyrics) 44.dp else 0.dp,
                    )
                    .fillMaxHeight()
                    .graphicsLayer { alpha = side },
            )
        }
    }
}

/**
 * Spinning vinyl turntable stage for TV landscape Now Playing.
 * Supports both Full Disc and Cropped framing plus Normal or Interactive lyrics on the right.
 */
@Composable
internal fun TvVinylNowPlayingStage(
    song: Song,
    isPlaying: Boolean,
    position: PlaybackPosition,
    durationMs: Long,
    scrubTargetMs: Long?,
    lyrics: List<LyricLine>,
    subTracks: List<LyricsSubTrack>,
    showLyrics: Boolean,
    lyricsLoading: Boolean,
    interactiveLyrics: Boolean,
    fullDisc: Boolean,
    vinylAppearance: VinylAppearance,
    accent: Color,
    reduceMotion: Boolean,
    reduceBlur: Boolean,
    controlsVisible: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val underControls by animateFloatAsState(if (controlsVisible) 1f else 0f, tween(320), label = "vinylLyricsFade")
    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(
                start = if (fullDisc) 28.dp else 0.dp,
                end = 44.dp,
                top = 20.dp,
                bottom = 20.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvVinylTurntableStage(
            artworkUrl = song.thumbnailUrl,
            trackKey = song.videoId,
            albumKey = song.albumId ?: song.videoId,
            style = vinylAppearance,
            palette = accent,
            isPlaying = isPlaying,
            position = position,
            durationMs = durationMs,
            scrubTargetMs = scrubTargetMs,
            fullDisc = fullDisc,
            reduceMotion = reduceMotion,
            reduceBlur = reduceBlur,
            modifier = Modifier
                .weight(0.50f)
                .fillMaxHeight(),
        )
        Box(
            modifier = Modifier
                .weight(0.50f)
                .fillMaxHeight()
                .padding(
                    start = 24.dp,
                    top = if (interactiveLyrics) 16.dp else 8.dp,
                    bottom = if (interactiveLyrics) 24.dp else 8.dp,
                ),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (showLyrics) {
                TvLyricsPane(
                    song = song,
                    lyrics = lyrics,
                    subTracks = subTracks,
                    position = position,
                    lyricsLoading = lyricsLoading,
                    isPlaying = isPlaying,
                    interactiveLyrics = interactiveLyrics,
                    accent = accent,
                    underControls = underControls,
                    onSeek = onSeek,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                TvStageTitleColumn(
                    song = song,
                    controlsVisible = controlsVisible,
                    modifier = Modifier.fillMaxWidth().padding(end = 16.dp),
                )
            }
        }
    }
}

/**
 * Reel-to-reel Tape Deck stage for TV landscape Now Playing.
 * Supports Whole (Staggered or Level) and Cropped framings plus Normal or Interactive lyrics on the right.
 */
@Composable
internal fun TvTapeDeckNowPlayingStage(
    song: Song,
    isPlaying: Boolean,
    position: PlaybackPosition,
    durationMs: Long,
    scrubTargetMs: Long?,
    lyrics: List<LyricLine>,
    subTracks: List<LyricsSubTrack>,
    showLyrics: Boolean,
    lyricsLoading: Boolean,
    interactiveLyrics: Boolean,
    wholeReels: Boolean,
    reelsLevel: Boolean,
    tapeDeckAppearance: TapeDeckAppearance,
    accent: Color,
    reduceMotion: Boolean,
    controlsVisible: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    TvDeckNowPlayingStage(
        song = song,
        isPlaying = isPlaying,
        position = position,
        lyrics = lyrics,
        subTracks = subTracks,
        showLyrics = showLyrics,
        lyricsLoading = lyricsLoading,
        interactiveLyrics = interactiveLyrics,
        whole = wholeReels,
        accent = accent,
        controlsVisible = controlsVisible,
        onSeek = onSeek,
        modifier = modifier,
    ) { deckModifier ->
        TvTapeDeckStage(
            song = song,
            artworkUrl = song.thumbnailUrl,
            style = tapeDeckAppearance,
            palette = accent,
            isPlaying = isPlaying,
            position = position,
            durationMs = durationMs,
            scrubTargetMs = scrubTargetMs,
            wholeReels = wholeReels,
            reelsLevel = reelsLevel,
            reduceMotion = reduceMotion,
            modifier = deckModifier,
        )
    }
}

/**
 * Speaker stage for TV landscape Now Playing: the whole speaker or a close-up, plus Normal or Interactive lyrics on
 * the right.
 */
@Composable
internal fun TvSpeakerNowPlayingStage(
    song: Song,
    isPlaying: Boolean,
    position: PlaybackPosition,
    durationMs: Long,
    scrubTargetMs: Long?,
    lyrics: List<LyricLine>,
    subTracks: List<LyricsSubTrack>,
    showLyrics: Boolean,
    lyricsLoading: Boolean,
    interactiveLyrics: Boolean,
    speakerAppearance: SpeakerAppearance,
    accent: Color,
    reduceMotion: Boolean,
    controlsVisible: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    TvDeckNowPlayingStage(
        song = song,
        isPlaying = isPlaying,
        position = position,
        lyrics = lyrics,
        subTracks = subTracks,
        showLyrics = showLyrics,
        lyricsLoading = lyricsLoading,
        interactiveLyrics = interactiveLyrics,
        whole = speakerAppearance.fullSpeaker,
        accent = accent,
        controlsVisible = controlsVisible,
        onSeek = onSeek,
        modifier = modifier,
    ) { deckModifier ->
        TvSpeakerStage(
            song = song,
            artworkUrl = song.thumbnailUrl,
            style = speakerAppearance,
            palette = accent,
            isPlaying = isPlaying,
            position = position,
            durationMs = durationMs,
            scrubTargetMs = scrubTargetMs,
            reduceMotion = reduceMotion,
            modifier = deckModifier,
        )
    }
}

/**
 * Graphic Spectrum visualizer stage for TV landscape Now Playing: framed Hero Cover with a width-matched
 * 24-band OLED spectrum strip underneath, plus Normal or Interactive lyrics on the right.
 */
@Composable
internal fun TvSpectrumNowPlayingStage(
    song: Song,
    isPlaying: Boolean,
    position: PlaybackPosition,
    lyrics: List<LyricLine>,
    subTracks: List<LyricsSubTrack>,
    showLyrics: Boolean,
    lyricsLoading: Boolean,
    interactiveLyrics: Boolean,
    spectrumAppearance: SpectrumAppearance,
    accent: Color,
    reduceMotion: Boolean,
    controlsVisible: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    TvDeckNowPlayingStage(
        song = song,
        isPlaying = isPlaying,
        position = position,
        lyrics = lyrics,
        subTracks = subTracks,
        showLyrics = showLyrics,
        lyricsLoading = lyricsLoading,
        interactiveLyrics = interactiveLyrics,
        whole = true,
        accent = accent,
        controlsVisible = controlsVisible,
        onSeek = onSeek,
        modifier = modifier,
    ) { deckModifier ->
        val context = androidx.compose.ui.platform.LocalContext.current
        val tvScheme = androidx.tv.material3.MaterialTheme.colorScheme
        val (matPrimary, matTertiary) = remember(context, tvScheme.primary, tvScheme.secondary) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                val dyn = androidx.compose.material3.dynamicDarkColorScheme(context)
                dyn.primary to dyn.tertiary
            } else {
                tvScheme.primary to tvScheme.secondary
            }
        }
        TvSpectrumStage(
            song = song,
            artworkUrl = song.thumbnailUrl,
            style = spectrumAppearance,
            palette = accent,
            isPlaying = isPlaying,
            reduceMotion = reduceMotion,
            materialPrimary = matPrimary,
            materialTertiary = matTertiary,
            modifier = deckModifier,
        )
    }
}

/** The page Tape Deck and Speaker share: the [deck] on the left, lyrics or the title on the right. */
@Composable
private fun TvDeckNowPlayingStage(
    song: Song,
    isPlaying: Boolean,
    position: PlaybackPosition,
    lyrics: List<LyricLine>,
    subTracks: List<LyricsSubTrack>,
    showLyrics: Boolean,
    lyricsLoading: Boolean,
    interactiveLyrics: Boolean,
    /** All of the deck is shown, with a margin; otherwise it runs off the screen's edges. */
    whole: Boolean,
    accent: Color,
    controlsVisible: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier,
    deck: @Composable (Modifier) -> Unit,
) {
    val underControls by animateFloatAsState(if (controlsVisible) 1f else 0f, tween(320), label = "deckLyricsFade")
    Box(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (whole) 24.dp else 0.dp,
                    end = 44.dp,
                    top = if (whole) 20.dp else 0.dp,
                    bottom = if (whole) 20.dp else 0.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            deck(
                Modifier
                    .weight(0.50f)
                    .fillMaxHeight(),
            )
            Box(
                modifier = Modifier
                    .weight(0.50f)
                    .fillMaxHeight()
                    .padding(
                        start = 24.dp,
                        top = when {
                            !whole && interactiveLyrics -> 36.dp
                            !whole -> 28.dp
                            interactiveLyrics -> 16.dp
                            else -> 8.dp
                        },
                        bottom = when {
                            !whole && interactiveLyrics -> 44.dp
                            !whole -> 28.dp
                            interactiveLyrics -> 24.dp
                            else -> 8.dp
                        },
                    ),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (showLyrics) {
                    TvLyricsPane(
                        song = song,
                        lyrics = lyrics,
                        subTracks = subTracks,
                        position = position,
                        lyricsLoading = lyricsLoading,
                        isPlaying = isPlaying,
                        interactiveLyrics = interactiveLyrics,
                        accent = accent,
                        underControls = underControls,
                        onSeek = onSeek,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    TvStageTitleColumn(
                        song = song,
                        controlsVisible = controlsVisible,
                        modifier = Modifier.fillMaxWidth().padding(end = 16.dp),
                    )
                }
            }
        }
        // Subtle bottom contrast scrim only while TvTransport is visible so title, artist,
        // codec info, and seekbar stay legible over a bright deck without dimming
        // the deck when controls auto-hide.
        if (underControls > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.50f to Color.Transparent,
                                0.76f to Color.Black.copy(alpha = 0.58f * underControls),
                                1f to Color.Black.copy(alpha = 0.86f * underControls),
                            ),
                        )
                    },
            )
        }
    }
}

/**
 * Curved-edge Poster stage for TV landscape Now Playing.
 * Renders the curved artwork (with optional Motion Artwork / Spotify Canvas clipped inside),
 * thicker curved progress rim, live rim visualizer, and Normal or Interactive lyrics on the right.
 */
@Composable
internal fun TvPosterNowPlayingStage(
    song: Song,
    isPlaying: Boolean,
    position: PlaybackPosition,
    durationMs: Long,
    scrubTargetMs: Long?,
    lyrics: List<LyricLine>,
    subTracks: List<LyricsSubTrack>,
    showLyrics: Boolean,
    lyricsHidden: Boolean,
    lyricsLoading: Boolean,
    interactiveLyrics: Boolean,
    visualizerEnabled: Boolean,
    posterAnimatedArtwork: Boolean,
    accent: Color,
    reduceMotion: Boolean,
    controlsVisible: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val underControls by animateFloatAsState(if (controlsVisible) 1f else 0f, tween(320), label = "posterLyricsFade")
    val lyricsPaneVisible = showLyrics || (interactiveLyrics && !lyricsHidden)
    val activeCanvas = rememberTvCanvasArtwork(
        song = song,
        allowed = !lyricsPaneVisible,
        allowBehindLyrics = true,
        extraAllowed = posterAnimatedArtwork && !reduceMotion,
        filterDisabledSpotify = true,
    )

    Row(
        modifier = modifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvPosterArtworkPanel(
            artworkUrl = song.thumbnailUrl,
            trackKey = song.videoId,
            posterCanvas = activeCanvas,
            accent = accent,
            isPlaying = isPlaying,
            position = position,
            durationMs = durationMs,
            scrubTargetMs = scrubTargetMs,
            visualizerEnabled = visualizerEnabled,
            reduceMotion = reduceMotion,
            modifier = Modifier
                .weight(0.48f)
                .fillMaxHeight(),
        )
        Box(
            modifier = Modifier
                .weight(0.52f)
                .fillMaxHeight()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End))
                .padding(
                    start = 18.dp,
                    end = 44.dp,
                    top = if (interactiveLyrics) 36.dp else 28.dp,
                    bottom = if (interactiveLyrics) 44.dp else 28.dp,
                ),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (lyricsPaneVisible) {
                TvLyricsPane(
                    song = song,
                    lyrics = lyrics,
                    subTracks = subTracks,
                    position = position,
                    lyricsLoading = lyricsLoading,
                    isPlaying = isPlaying,
                    interactiveLyrics = interactiveLyrics,
                    accent = accent,
                    underControls = underControls,
                    onSeek = onSeek,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                TvStageTitleColumn(
                    song = song,
                    controlsVisible = controlsVisible,
                    modifier = Modifier.fillMaxWidth().padding(end = 16.dp),
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Transport
// ─────────────────────────────────────────────────────────────────────────────

