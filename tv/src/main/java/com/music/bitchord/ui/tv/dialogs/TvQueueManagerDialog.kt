package com.music.bitchord.ui.tv.dialogs

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.data.model.Song
import com.music.bitchord.ui.tv.components.TvArtwork
import com.music.bitchord.ui.tv.components.TvButton
import com.music.bitchord.ui.tv.components.TvDialog
import com.music.bitchord.ui.tv.components.TvDialogButton
import com.music.bitchord.ui.tv.components.tvClick
import com.music.bitchord.ui.tv.components.tvGlassSurface
import com.music.bitchord.ui.tv.components.tvLift
import com.music.bitchord.ui.tv.components.tvPlatter
import com.music.bitchord.ui.tv.player.boundsForUpcoming
import com.music.bitchord.ui.tv.player.nextFocusAfterRemove
import com.music.bitchord.ui.tv.player.upcomingCount
import com.music.bitchord.ui.tv.theme.TvGlass
import com.music.bitchord.ui.tv.theme.TvType

/**
 * D-pad-friendly queue manager for TV Now Playing.
 * Separates Now Playing from Up Next and exposes Play, Move Up, Move Down,
 * Remove, and Clear Upcoming without interrupting the active track.
 */
@Composable
fun TvQueueManagerDialog(
    queue: List<Song>,
    currentIndex: Int,
    onJump: (Int) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    onRemove: (index: Int, song: Song) -> Unit,
    onClearUpcoming: () -> Unit,
    onDismiss: () -> Unit,
) {
    val safeCurrent = currentIndex.coerceIn(-1, queue.lastIndex)
    val nowPlaying = queue.getOrNull(safeCurrent)
    val upcomingStart = safeCurrent + 1
    val upcoming = remember(queue, upcomingStart) {
        if (upcomingStart in queue.indices) queue.subList(upcomingStart, queue.size) else emptyList()
    }
    val remainingUpcoming = upcomingCount(queue.size, safeCurrent)

    val closeFocus = remember { FocusRequester() }
    val rowRequesters = remember { mutableMapOf<Int, FocusRequester>() }
    var pendingFocusIndex by remember { mutableStateOf<Int?>(null) }
    var focusClosePending by remember { mutableStateOf(false) }

    LaunchedEffect(queue.size, pendingFocusIndex, focusClosePending) {
        when {
            focusClosePending -> {
                focusClosePending = false
                runCatching { closeFocus.requestFocus() }
            }
            pendingFocusIndex != null -> {
                val target = pendingFocusIndex
                pendingFocusIndex = null
                val req = target?.let { rowRequesters[it] }
                if (req != null) {
                    runCatching { req.requestFocus() }
                } else {
                    runCatching { closeFocus.requestFocus() }
                }
            }
        }
    }

    val keyedUpcoming = remember(upcoming) {
        val seen = HashMap<String, Int>()
        val used = HashSet<String>()
        upcoming.mapIndexed { offset, song ->
            val occ = seen.getOrDefault(song.videoId, 0).also { seen[song.videoId] = it + 1 }
            val base = song.queueEntryId ?: "${song.videoId}#$occ"
            var key = base
            var rep = 1
            while (!used.add(key)) key = "$base~${rep++}"
            Triple(upcomingStart + offset, key, song)
        }
    }

    TvDialog(
        title = "Manage Queue",
        message = if (remainingUpcoming == 0) {
            "Nothing queued after this song."
        } else {
            "$remainingUpcoming upcoming ${if (remainingUpcoming == 1) "song" else "songs"}"
        },
        width = 740.dp,
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (nowPlaying != null) {
                Text(
                    text = "NOW PLAYING",
                    style = TvType.Caption.copy(fontWeight = FontWeight.W600),
                    color = TvGlass.TextSecondary,
                    modifier = Modifier.padding(start = 8.dp, bottom = 6.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .tvGlassSurface(shape = RoundedCornerShape(12.dp), elevated = false, allowBlur = false)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TvArtwork(
                        url = nowPlaying.thumbnailUrl,
                        modifier = Modifier.size(44.dp),
                        shape = RoundedCornerShape(8.dp),
                        px = 160,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = nowPlaying.title,
                            style = TvType.Body.copy(fontWeight = FontWeight.W600),
                            color = TvGlass.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = nowPlaying.artist,
                            style = TvType.Caption,
                            color = TvGlass.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "UP NEXT",
                    style = TvType.Caption.copy(fontWeight = FontWeight.W600),
                    color = TvGlass.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                if (remainingUpcoming > 0) {
                    TvButton(
                        text = "Clear Upcoming",
                        icon = Icons.Rounded.Delete,
                        destructive = true,
                        onClick = {
                            onClearUpcoming()
                            focusClosePending = true
                        },
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))

            if (keyedUpcoming.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 185.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    itemsIndexed(
                        items = keyedUpcoming,
                        key = { _, entry -> entry.second },
                    ) { _, entry ->
                        val (queueIndex, _, song) = entry
                        val bounds = boundsForUpcoming(queueIndex, safeCurrent, queue.size)
                        val rowRequester = rowRequesters.getOrPut(queueIndex) { FocusRequester() }
                        TvQueueRow(
                            song = song,
                            positionLabel = "${queueIndex - safeCurrent}",
                            canMoveUp = bounds.canMoveUp,
                            canMoveDown = bounds.canMoveDown,
                            canRemove = bounds.canRemove,
                            playFocusRequester = rowRequester,
                            onPlay = { onJump(queueIndex) },
                            onMoveUp = {
                                onMove(queueIndex, queueIndex - 1)
                                pendingFocusIndex = queueIndex - 1
                            },
                            onMoveDown = {
                                onMove(queueIndex, queueIndex + 1)
                                pendingFocusIndex = queueIndex + 1
                            },
                            onRemove = {
                                val next = nextFocusAfterRemove(queueIndex, safeCurrent, queue.size)
                                onRemove(queueIndex, song)
                                if (next == null) {
                                    focusClosePending = true
                                } else {
                                    pendingFocusIndex = next
                                }
                            },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                TvDialogButton(
                    text = "Done",
                    onClick = onDismiss,
                    initialFocus = remainingUpcoming == 0,
                    modifier = Modifier
                        .width(200.dp)
                        .focusRequester(closeFocus),
                )
            }
        }
    }
}

@Composable
private fun TvQueueRow(
    song: Song,
    positionLabel: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canRemove: Boolean,
    playFocusRequester: FocusRequester,
    onPlay: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvGlassSurface(shape = RoundedCornerShape(12.dp), elevated = false, allowBlur = false)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = positionLabel,
            style = TvType.Caption.copy(fontSize = 12.sp, fontWeight = FontWeight.W600),
            color = TvGlass.TextSecondary,
            modifier = Modifier.width(22.dp),
        )
        TvArtwork(
            url = song.thumbnailUrl,
            modifier = Modifier.size(38.dp),
            shape = RoundedCornerShape(7.dp),
            px = 160,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = TvType.Body.copy(fontSize = 14.sp, fontWeight = FontWeight.W600),
                color = TvGlass.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = song.artist,
                style = TvType.Caption,
                color = TvGlass.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TvQueueActionIcon(
            icon = Icons.Rounded.PlayArrow,
            contentDescription = "Play ${song.title}",
            enabled = true,
            modifier = Modifier.focusRequester(playFocusRequester),
            onClick = onPlay,
        )
        TvQueueActionIcon(
            icon = Icons.Rounded.KeyboardArrowUp,
            contentDescription = "Move up",
            enabled = canMoveUp,
            onClick = onMoveUp,
        )
        TvQueueActionIcon(
            icon = Icons.Rounded.KeyboardArrowDown,
            contentDescription = "Move down",
            enabled = canMoveDown,
            onClick = onMoveDown,
        )
        TvQueueActionIcon(
            icon = Icons.Rounded.Close,
            contentDescription = "Remove",
            enabled = canRemove,
            destructive = true,
            onClick = onRemove,
        )
    }
}

@Composable
private fun TvQueueActionIcon(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val tint = when {
        !enabled -> TvGlass.TextTertiary
        destructive && focused -> TvGlass.Destructive
        focused -> TvGlass.OnPlatter
        destructive -> TvGlass.Destructive.copy(alpha = 0.85f)
        else -> TvGlass.TextPrimary
    }
    Box(
        modifier = modifier
            .size(34.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.35f }
            .tvLift(interaction, CircleShape, focusedScale = 1.12f, elevation = 6.dp)
            .tvPlatter(interaction, resting = Color.White.copy(alpha = 0.08f))
            .tvClick(interaction, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(18.dp),
        )
    }
}
