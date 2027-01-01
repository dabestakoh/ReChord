package com.music.bitchord.ui.tv.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.stats.ListeningStats
import com.music.bitchord.data.stats.ReplayPeriod
import com.music.bitchord.data.stats.ReplaySummary
import com.music.bitchord.ui.icons.rounded.MoreHoriz
import androidx.compose.material.icons.Icons
import com.music.bitchord.ui.tv.components.TvArtwork
import com.music.bitchord.ui.tv.components.TvEmptyState
import com.music.bitchord.ui.tv.components.TvListRow
import com.music.bitchord.ui.tv.components.TvLockup
import com.music.bitchord.ui.tv.components.TvRow
import com.music.bitchord.ui.tv.components.TvSegmented
import com.music.bitchord.ui.tv.components.tvClick
import com.music.bitchord.ui.tv.components.tvGlassSurface
import com.music.bitchord.ui.tv.components.tvLift
import com.music.bitchord.ui.tv.components.tvPlatter
import com.music.bitchord.ui.tv.theme.TvGlass
import com.music.bitchord.ui.tv.theme.TvType
import kotlinx.coroutines.CancellationException

/**
 * Selectable Replay periods for TV Library matching `data-model.md` (`TvReplayPeriodOption`).
 */
enum class TvReplayPeriodOption(val label: String, val period: ReplayPeriod) {
    MONTH("This Month", ReplayPeriod.THIS_MONTH),
    YEAR("This Year", ReplayPeriod.THIS_YEAR),
    ALL_TIME("All Time", ReplayPeriod.ALL_TIME),
}

internal fun formatListeningDuration(totalMs: Long): String {
    val totalMinutes = (totalMs.coerceAtLeast(0L) / 60_000L)
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0L && minutes > 0L -> "${hours}h %02dm".format(minutes)
        hours > 0L -> "${hours}h"
        else -> "${minutes}m"
    }
}

/**
 * Big-screen Replay / Stats pane backed directly by Rust Core [ListeningStats.summary].
 * Keyed on [activeProfileId] so switching profiles refreshes stats immediately.
 */
@Composable
fun TvReplayPane(
    activeProfileId: String?,
    playingId: String?,
    onPlay: (List<Song>, Int) -> Unit,
    onSongMenu: (Song) -> Unit,
    onNavigateToDetail: (browseId: String, title: String, subtitle: String, thumbnailUrl: String?, type: BrowseType) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedOrdinal by rememberSaveable { mutableStateOf(TvReplayPeriodOption.MONTH.ordinal) }
    val selectedOption = TvReplayPeriodOption.entries.getOrElse(selectedOrdinal) { TvReplayPeriodOption.MONTH }
    var summary by remember { mutableStateOf<ReplaySummary?>(null) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(selectedOption, activeProfileId) {
        loading = true
        summary = try {
            ListeningStats.summary(selectedOption.period)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        loading = false
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 24.dp, top = 8.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item(key = "replay-period") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Replay",
                    style = TvType.Title,
                    color = TvGlass.TextPrimary,
                )
                TvSegmented(
                    options = TvReplayPeriodOption.entries.map { it.label },
                    selectedIndex = selectedOption.ordinal,
                    onSelect = { selectedOrdinal = it },
                )
            }
        }

        when {
            loading -> item(key = "replay-loading") {
                TvPaneLoading()
            }
            summary == null || summary?.totalPlays == 0 -> item(key = "replay-empty") {
                TvEmptyState(
                    title = "No Replay Stats Yet",
                    message = "Listen to songs on this TV to see your top tracks, artists, and albums.",
                )
            }
            else -> {
                val stats = summary ?: return@LazyColumn
                item(key = "replay-metrics") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TvReplayMetricCard(
                            label = "Listening Time",
                            value = formatListeningDuration(stats.totalMs),
                            modifier = Modifier.weight(1f),
                        )
                        TvReplayMetricCard(
                            label = "Total Plays",
                            value = stats.totalPlays.toString(),
                            modifier = Modifier.weight(1f),
                        )
                        TvReplayMetricCard(
                            label = "Artists",
                            value = stats.distinctArtists.toString(),
                            modifier = Modifier.weight(1f),
                        )
                        TvReplayMetricCard(
                            label = "Songs",
                            value = stats.distinctSongs.toString(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (stats.songs.isNotEmpty()) {
                    val topSongs = stats.songs.take(10)
                    val playableList = topSongs.map { it.song }
                    item(key = "replay-songs-header") {
                        Text(
                            text = "Top Songs",
                            style = TvType.Headline,
                            color = TvGlass.TextPrimary,
                        )
                    }
                    itemsIndexed(
                        items = topSongs,
                        key = { idx, ranked -> "replay-song:${ranked.song.videoId}:$idx" },
                    ) { idx, ranked ->
                        val isCurrent = ranked.song.videoId == playingId
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TvListRow(
                                title = if (isCurrent) "${ranked.song.title}  •  Playing" else ranked.song.title,
                                subtitle = "${ranked.song.artist}  •  ${ranked.plays} ${if (ranked.plays == 1) "play" else "plays"}  •  ${formatListeningDuration(ranked.ms)}",
                                value = "#${idx + 1}",
                                leading = {
                                    TvArtwork(
                                        url = ranked.song.thumbnailUrl,
                                        modifier = Modifier.size(38.dp),
                                        shape = RoundedCornerShape(7.dp),
                                        px = 160,
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                onClick = { onPlay(playableList, idx) },
                            )
                            val menuInteraction = remember { MutableInteractionSource() }
                            val menuFocused by menuInteraction.collectIsFocusedAsState()
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .tvLift(menuInteraction, CircleShape, focusedScale = 1.12f, elevation = 8.dp)
                                    .tvPlatter(menuInteraction, resting = Color.White.copy(alpha = 0.08f))
                                    .tvClick(menuInteraction, onClick = { onSongMenu(ranked.song) }),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreHoriz,
                                    contentDescription = "Song actions for ${ranked.song.title}",
                                    tint = if (menuFocused) TvGlass.OnPlatter else TvGlass.TextPrimary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                if (stats.artists.isNotEmpty()) {
                    item(key = "replay-artists") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Top Artists",
                                style = TvType.Headline,
                                color = TvGlass.TextPrimary,
                            )
                            TvRow(
                                items = stats.artists.take(12),
                                key = { entry -> "replay-artist:${entry.browseId ?: entry.title}" },
                                leading = 0.dp,
                                trailing = 16.dp,
                                spacing = 16.dp,
                            ) { _, artist ->
                                val detailId = artist.browseId
                                TvLockup(
                                    title = artist.title,
                                    subtitle = "${artist.plays} ${if (artist.plays == 1) "play" else "plays"}",
                                    artworkUrl = artist.artworkUrl,
                                    width = 124.dp,
                                    circle = true,
                                    onClick = {
                                        if (!detailId.isNullOrBlank()) {
                                            onNavigateToDetail(
                                                detailId,
                                                artist.title,
                                                artist.subtitle.orEmpty(),
                                                artist.artworkUrl,
                                                BrowseType.ARTIST,
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                if (stats.albums.isNotEmpty()) {
                    item(key = "replay-albums") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Top Albums",
                                style = TvType.Headline,
                                color = TvGlass.TextPrimary,
                            )
                            TvRow(
                                items = stats.albums.take(12),
                                key = { entry -> "replay-album:${entry.browseId ?: entry.title}" },
                                leading = 0.dp,
                                trailing = 16.dp,
                                spacing = 16.dp,
                            ) { _, album ->
                                val detailId = album.browseId
                                TvLockup(
                                    title = album.title,
                                    subtitle = album.subtitle ?: "${album.plays} ${if (album.plays == 1) "play" else "plays"}",
                                    artworkUrl = album.artworkUrl,
                                    width = 124.dp,
                                    onClick = {
                                        if (!detailId.isNullOrBlank()) {
                                            onNavigateToDetail(
                                                detailId,
                                                album.title,
                                                album.subtitle.orEmpty(),
                                                album.artworkUrl,
                                                BrowseType.ALBUM,
                                            )
                                        }
                                    },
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
private fun TvReplayMetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .tvGlassSurface(shape = RoundedCornerShape(14.dp), elevated = false, allowBlur = false)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = value,
            style = TvType.Title.copy(fontSize = 24.sp, fontWeight = FontWeight.W700),
            color = TvGlass.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label,
            style = TvType.Caption,
            color = TvGlass.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
