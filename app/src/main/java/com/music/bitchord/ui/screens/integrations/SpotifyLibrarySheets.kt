package com.music.bitchord.ui.screens.integrations

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.music.bitchord.R
import com.music.bitchord.data.model.ROW_ART_PX
import com.music.bitchord.data.spotify.SpotifyLikedSyncCoordinator
import com.music.bitchord.data.spotify.SpotifyPlaylist
import com.music.bitchord.ui.components.glass.IosSwitch
import com.music.bitchord.ui.components.glass.ReChordGlassButton
import com.music.bitchord.ui.components.glass.ReChordGlassModalBottomSheet
import com.music.bitchord.ui.components.glass.ReChordPrimaryButton
import com.music.bitchord.ui.graphics.rememberCompactArtworkRequest
import com.music.bitchord.ui.icons.BitChordIcons
import com.music.bitchord.ui.icons.SfIcons
import com.music.bitchord.ui.icons.rounded.Image
import com.music.bitchord.ui.icons.rounded.RestartAlt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpotifyLikedSyncSheet(
    state: SpotifyLikedSyncCoordinator.SyncUiState,
    autoSyncEnabled: Boolean,
    wifiOnly: Boolean,
    onDismiss: () -> Unit,
    onSyncNow: () -> Unit,
    onCancel: () -> Unit,
    onOpenSynced: (String) -> Unit,
    onReconnect: () -> Unit,
    onToggleAutoSync: (Boolean) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
) {
    var showUnmatchedList by remember { mutableStateOf(false) }

    val statusLine = when (val phase = state.phase) {
        is SpotifyLikedSyncCoordinator.SyncPhase.Matching ->
            stringResource(R.string.spotify_liked_sync_matching)
        is SpotifyLikedSyncCoordinator.SyncPhase.Syncing ->
            stringResource(R.string.spotify_liked_sync_progress, phase.done, phase.total)
        is SpotifyLikedSyncCoordinator.SyncPhase.Reordering ->
            stringResource(R.string.spotify_liked_sync_reordering)
        is SpotifyLikedSyncCoordinator.SyncPhase.Idle -> when {
            state.authExpired -> stringResource(R.string.spotify_liked_sync_auth_expired)
            !state.error.isNullOrBlank() -> state.error
            state.lastAdded != null && state.lastRemoved != null -> {
                val unmatched = state.lastUnmatched ?: 0
                if (unmatched > 0) {
                    stringResource(
                        R.string.spotify_liked_sync_summary_unmatched,
                        state.lastAdded,
                        state.lastRemoved,
                        unmatched,
                    )
                } else {
                    stringResource(
                        R.string.spotify_liked_sync_summary,
                        state.lastAdded,
                        state.lastRemoved,
                    )
                }
            }
            else -> stringResource(R.string.spotify_liked_sync_subtitle)
        }
    }

    ReChordGlassModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.spotify_liked_sync_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = statusLine,
                style = MaterialTheme.typography.bodyMedium,
                color = when {
                    state.isRunning -> MaterialTheme.colorScheme.primary
                    state.authExpired || !state.error.isNullOrBlank() -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            state.partialNote?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }

            if (state.isRunning) {
                ReChordGlassButton(
                    text = stringResource(R.string.spotify_liked_sync_cancel),
                    onClick = onCancel,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (state.authExpired) {
                ReChordPrimaryButton(
                    text = stringResource(R.string.spotify_liked_sync_reconnect),
                    onClick = onReconnect,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                ReChordPrimaryButton(
                    text = stringResource(R.string.spotify_liked_sync_now),
                    onClick = onSyncNow,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val browseId = state.linkedBrowseId
            val totalUnmatched = state.lastUnmatched ?: 0
            val hasSecondaryActions = (!browseId.isNullOrBlank() && !state.isRunning) ||
                (totalUnmatched > 0 && state.unmatchedTracks.isNotEmpty())
            if (hasSecondaryActions) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!browseId.isNullOrBlank() && !state.isRunning) {
                        ReChordGlassButton(
                            text = stringResource(R.string.spotify_liked_sync_open_playlist),
                            onClick = { onOpenSynced(browseId) },
                        )
                    }
                    if (totalUnmatched > 0 && state.unmatchedTracks.isNotEmpty()) {
                        ReChordGlassButton(
                            text = stringResource(R.string.spotify_unmatched_title, totalUnmatched),
                            onClick = { showUnmatchedList = !showUnmatchedList },
                        )
                    }
                }
            }

            AnimatedVisibility(visible = showUnmatchedList && state.unmatchedTracks.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    state.unmatchedTracks.forEach { track ->
                        Text(
                            text = if (track.artist.isNotBlank()) "${track.title} — ${track.artist}" else track.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val extra = (state.lastUnmatched ?: 0) - state.unmatchedTracks.size
                    if (extra > 0) {
                        Text(
                            text = stringResource(R.string.spotify_unmatched_more, extra),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.spotify_liked_sync_auto),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                IosSwitch(checked = autoSyncEnabled, onCheckedChange = onToggleAutoSync)
            }
            if (autoSyncEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.spotify_liked_sync_wifi_only),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    IosSwitch(checked = wifiOnly, onCheckedChange = onToggleWifiOnly)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpotifyItemActionsSheet(
    item: SpotifyPlaylist,
    folderCovers: List<String>,
    customCoverUrl: String?,
    isLiked: Boolean,
    isPinned: Boolean,
    onDismiss: () -> Unit,
    onOpenSync: (() -> Unit)?,
    onTogglePin: (() -> Unit)?,
    onChangeCover: () -> Unit,
    onResetCover: (() -> Unit)?,
) {
    val subtitle = if (item.isFolder) {
        item.itemCount?.let { stringResource(R.string.spotify_folder_item_count, it) }
            ?: stringResource(R.string.spotify_folder_label)
    } else {
        item.owner.orEmpty()
    }

    ReChordGlassModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (item.isFolder) {
                    FolderArtwork(
                        covers = folderCovers,
                        cornerRadius = 10.dp,
                        iconSize = 26.dp,
                        customCoverUrl = customCoverUrl,
                        modifier = Modifier.size(52.dp),
                    )
                } else {
                    AsyncImage(
                        model = rememberCompactArtworkRequest(customCoverUrl ?: item.imageUrl, ROW_ART_PX),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(10.dp)),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (isLiked && onOpenSync != null) {
                SpotifySheetActionRow(
                    icon = SfIcons.Cached,
                    label = stringResource(R.string.spotify_liked_sync_title),
                    onClick = onOpenSync,
                )
            }
            if (onTogglePin != null) {
                SpotifySheetActionRow(
                    icon = BitChordIcons.Pin,
                    label = stringResource(
                        if (isPinned) R.string.spotify_unpin_item else R.string.spotify_pin_item,
                    ),
                    onClick = onTogglePin,
                )
            }
            SpotifySheetActionRow(
                icon = Icons.Rounded.Image,
                label = stringResource(R.string.change_cover),
                onClick = onChangeCover,
            )
            if (onResetCover != null) {
                SpotifySheetActionRow(
                    icon = Icons.Rounded.RestartAlt,
                    label = stringResource(R.string.reset_cover),
                    onClick = onResetCover,
                )
            }
        }
    }
}

@Composable
private fun SpotifySheetActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
