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
import com.music.bitchord.ui.theme.LocalReChordAccent
import com.music.bitchord.ui.tv.theme.LocalTvColors
import com.music.bitchord.data.settings.TvPlayerStyle
import com.music.bitchord.ui.player.automix.ArtworkMeshBackdrop
import com.music.bitchord.ui.player.CanvasArtworkPlayer
import com.music.bitchord.ui.player.lyrics.LyricsSubTrack
import com.music.bitchord.ui.player.lyrics.SyncedLyricsPanel
import com.music.bitchord.ui.player.TvPosterArtworkPanel
import com.music.bitchord.ui.player.TvPosterInteractiveLyricsPanel
import com.music.bitchord.ui.player.TvSpeakerStage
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


// ─────────────────────────────────────────────────────────────────────────────
// Backdrop
// ─────────────────────────────────────────────────────────────────────────────

/**
 * The artwork's colours, smeared into the phone's moving mesh, darkened a touch
 * so white type always reads over it — the active TV theme under [TvPlayerStyle.APP_THEME],
 * or plain black under [TvPlayerStyle.AMOLED].
 */
@Composable
fun TvPlayerBackground(
    artworkUrl: String?,
    style: TvPlayerStyle,
    layout: NowPlayingLayout = NowPlayingLayout.DEFAULT,
    accent: Color = Color(0xFF424652),
    modifier: Modifier = Modifier,
) {
    if (style == TvPlayerStyle.AMOLED) {
        Box(modifier = modifier.fillMaxSize().background(Color.Black))
        return
    }
    if (style == TvPlayerStyle.APP_THEME) {
        val palette = LocalTvColors.current
        val themeAccent = LocalReChordAccent.current
        val washTint = if (themeAccent != Color.Unspecified) themeAccent else palette.accentRed
        Box(
            modifier = modifier
                .fillMaxSize()
                .drawBehind {
                    if (!palette.tintsCanvas) {
                        drawRect(Color.Black)
                        return@drawBehind
                    }
                    drawRect(Brush.verticalGradient(listOf(palette.canvasTop, palette.canvasBottom)))
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                washTint.copy(alpha = 0.28f),
                                washTint.copy(alpha = 0.08f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.28f, size.height * 0.44f),
                            radius = (size.maxDimension * 0.85f).coerceAtLeast(1f),
                        ),
                    )
                },
        )
        return
    }
    if (layout != NowPlayingLayout.DEFAULT) {
        val palette = LocalTvColors.current
        val tint = if (accent == Color.Unspecified) palette.accentRed else accent
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(palette.background)
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                tint.copy(alpha = 0.36f),
                                tint.copy(alpha = 0.14f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.28f, size.height * 0.48f),
                            radius = (size.maxDimension * 0.85f).coerceAtLeast(1f),
                        ),
                    )
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.65f to Color.Black.copy(alpha = 0.16f),
                            1f to Color.Black.copy(alpha = 0.42f),
                        ),
                    )
                },
        )
        return
    }
    val mesh = rememberArtworkMesh(imageUrl = artworkUrl)
    Box(modifier = modifier.fillMaxSize()) {
        ArtworkMeshBackdrop(
            mesh = mesh,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.22f)),
        )
    }
}

/**
 * Shared right-side lyrics pane usable on Default, Vinyl, and Poster TV layouts.
 * Switches cleanly between classic scrolling lyrics and large interactive Poster lyrics.
 */
@Composable
internal fun TvLyricsPane(
    song: Song,
    lyrics: List<LyricLine>,
    subTracks: List<LyricsSubTrack>,
    position: PlaybackPosition,
    lyricsLoading: Boolean,
    isPlaying: Boolean,
    interactiveLyrics: Boolean,
    accent: Color,
    underControls: Float,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (interactiveLyrics) {
        // Keep Interactive Lyrics completely above TvTransport without slicing the bottom
        // through a DstIn alpha fade: smoothly scale into the clear upper area when controls rise.
        BoxWithConstraints(modifier = modifier.clipToBounds()) {
            val clearFraction = ((maxHeight - 144.dp) / maxHeight.coerceAtLeast(1.dp)).coerceIn(0.55f, 0.82f)
            val interactiveScale = lerp(1f, clearFraction, underControls.coerceIn(0f, 1f))
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = interactiveScale
                        scaleY = interactiveScale
                        transformOrigin = TransformOrigin(0f, 0f)
                    },
            ) {
                TvPosterInteractiveLyricsPanel(
                    lines = lyrics,
                    title = song.title,
                    trackKey = song.videoId,
                    position = position,
                    isPlaying = isPlaying,
                    accent = accent,
                    subTracks = subTracks,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        return
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                compositingStrategy = if (underControls > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            }
            .drawWithContent {
                drawContent()
                if (underControls > 0f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Black,
                            0.56f to Color.Black,
                            0.74f to Color.Black.copy(alpha = 1f - underControls),
                            1f to Color.Black.copy(alpha = 1f - underControls),
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
            },
    ) {
        val density = LocalDensity.current
        val lyricDensity = remember(density) {
            Density(density = density.density, fontScale = density.fontScale * LYRIC_FONT_SCALE)
        }
        CompositionLocalProvider(LocalDensity provides lyricDensity) {
            SyncedLyricsPanel(
                lines = lyrics,
                trackKey = song.videoId,
                position = position,
                looking = lyricsLoading,
                isPlaying = isPlaying,
                onSeekToLine = onSeek,
                subTracks = subTracks,
                centerFocus = true,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
internal fun TvStageTitleColumn(
    song: Song,
    controlsVisible: Boolean,
    modifier: Modifier = Modifier,
) {
    val captionAlpha by animateFloatAsState(if (controlsVisible) 0f else 1f, tween(280), label = "skinCaption")
    Column(
        modifier = modifier.graphicsLayer { alpha = captionAlpha },
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = song.title,
            style = TvType.Title.copy(fontSize = 30.sp, lineHeight = 36.sp),
            color = TvGlass.TextPrimary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (song.artist.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = song.artist,
                style = TvType.Headline.copy(fontWeight = FontWeight.W500),
                color = TvGlass.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val album = song.albumName?.takeIf { it.isNotBlank() }
        if (album != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = album,
                style = TvType.Body,
                color = TvGlass.TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Stage: artwork and lyrics
// ─────────────────────────────────────────────────────────────────────────────


internal const val LYRIC_FONT_SCALE = 0.8f


/** What plays after this song, with the queue's Shuffle, Repeat and Autoplay. */
@Composable
internal fun TvUpNext(
    queue: List<Song>,
    currentIndex: Int,
    shuffle: Boolean,
    repeatMode: Int,
    autoplay: Boolean,
    autoplayMode: AutoplayMode,
    firstCardFocus: FocusRequester,
    onJump: (Int) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleAutoplay: () -> Unit,
    onToggleAutoplayMode: () -> Unit,
    onManageQueue: () -> Unit = {},
) {
    val upcoming = remember(queue, currentIndex) { queue.drop(currentIndex + 1) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Up Next",
                style = TvType.Headline,
                color = TvGlass.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvTransportButton(
                    icon = BitChordIcons.Shuffle,
                    contentDescription = "Shuffle",
                    active = shuffle,
                    size = 32.dp,
                    onClick = onToggleShuffle,
                )
                TvTransportButton(
                    icon = if (repeatMode == Player.REPEAT_MODE_ONE) null else BitChordIcons.Repeat,
                    contentDescription = when (repeatMode) {
                        Player.REPEAT_MODE_ONE -> "Repeat One"
                        Player.REPEAT_MODE_ALL -> "Repeat All"
                        else -> "Repeat Off"
                    },
                    active = repeatMode != Player.REPEAT_MODE_OFF,
                    badge = if (repeatMode == Player.REPEAT_MODE_ONE) "1" else null,
                    size = 32.dp,
                    onClick = onCycleRepeat,
                )
                TvTransportButton(
                    icon = BitChordIcons.Infinity,
                    contentDescription = "Autoplay",
                    active = autoplay,
                    size = 32.dp,
                    onClick = onToggleAutoplay,
                )
                if (autoplay) {
                    TvAutoplayModePill(
                        mode = autoplayMode,
                        onClick = onToggleAutoplayMode,
                    )
                }
                if (upcoming.isNotEmpty()) {
                    TvButton(
                        text = "Manage Queue",
                        onClick = onManageQueue,
                    )
                }
            }
        }
        if (upcoming.isEmpty()) {
            Text(
                text = if (autoplay) "Similar music will play when this song ends." else "Nothing is queued after this song.",
                style = TvType.Callout,
                color = TvGlass.TextSecondary,
                modifier = Modifier
                    .padding(vertical = 21.dp)
                    .focusRequester(firstCardFocus)
                    .focusable(),
            )
        } else {
            val keyed = remember(upcoming) {
                val seen = HashMap<String, Int>()
                val usedKeys = HashSet<String>()
                upcoming.mapIndexed { idx, song ->
                    val occ = seen.getOrDefault(song.videoId, 0).also { seen[song.videoId] = it + 1 }
                    val base = song.queueEntryId ?: "${song.videoId}#$occ"
                    var key = base
                    var repeat = 1
                    while (!usedKeys.add(key)) key = "$base~${repeat++}"
                    Triple(idx, key, song)
                }
            }
            TvRow(
                items = keyed,
                key = { it.second },
                leading = 0.dp,
                trailing = 19.dp,
                spacing = 16.dp,
                top = 13.dp,
                bottom = 5.dp,
            ) { i, entry ->
                TvLockup(
                    title = entry.third.title,
                    subtitle = entry.third.artist,
                    artworkUrl = entry.third.thumbnailUrl,
                    width = 99.dp,
                    onClick = { onJump(currentIndex + 1 + i) },
                    modifier = if (i == 0) Modifier.focusRequester(firstCardFocus) else Modifier,
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Feedback
// ─────────────────────────────────────────────────────────────────────────────

internal enum class TvFlash { Play, Pause, Next, Previous }

@Composable
private fun TvAutoplayModePill(
    mode: AutoplayMode,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val label = if (mode == AutoplayMode.FAMILIAR) "Familiar" else "Discovery"
    Box(
        modifier = Modifier
            .height(32.dp)
            .tvLift(interaction, CircleShape, focusedScale = 1.06f, elevation = 10.dp)
            .tvPlatter(interaction, resting = TvGlass.FillSelected)
            .tvClick(interaction, onClick = onClick)
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = TvType.Caption.copy(fontSize = 12.sp, fontWeight = FontWeight.W600),
            color = if (focused) TvGlass.OnPlatter else TvGlass.TextPrimary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The glyph that answers a remote press while the transport is hidden — play,
 * pause, next, previous — in the phone's own transport icons. Shows, holds, fades.
 */
@Composable
internal fun TvFlashGlyph(flash: TvFlash?, tick: Int, modifier: Modifier = Modifier) {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(tick) {
        if (tick == 0) return@LaunchedEffect
        alpha.snapTo(1f)
        delay(420)
        alpha.animateTo(0f, tween(360))
    }
    val shown = flash ?: return
    Box(
        modifier = modifier
            .size(94.dp)
            .graphicsLayer {
                this.alpha = alpha.value
                val s = 0.92f + 0.08f * alpha.value
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.34f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(
                when (shown) {
                    TvFlash.Play -> Res.drawable.ic_player_play
                    TvFlash.Pause -> Res.drawable.ic_player_pause
                    TvFlash.Next -> Res.drawable.ic_player_next
                    TvFlash.Previous -> Res.drawable.ic_player_previous
                },
            ),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(40.dp),
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Nothing playing
// ─────────────────────────────────────────────────────────────────────────────

@Composable
internal fun TvNothingPlaying(onBrowse: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(38.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = BitChordIcons.MusicNote,
            contentDescription = null,
            tint = TvGlass.TextTertiary,
            modifier = Modifier.size(58.dp),
        )
        Spacer(modifier = Modifier.height(19.dp))
        Text(text = "Not Playing", style = TvType.Title, color = TvGlass.TextPrimary)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Choose something from Home, Explore or your Library.",
            style = TvType.Callout,
            color = TvGlass.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 384.dp),
        )
        Spacer(modifier = Modifier.height(21.dp))
        TvButton(text = "Browse Music", onClick = onBrowse, modifier = Modifier.width(208.dp).tvInitialFocus())
    }
}
