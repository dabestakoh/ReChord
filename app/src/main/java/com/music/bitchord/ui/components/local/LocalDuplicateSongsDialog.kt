package com.music.bitchord.ui.components.local

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.local.LocalDuplicateDetector
import com.music.bitchord.data.local.LocalFileOps
import com.music.bitchord.data.local.LocalLibraryIndex
import com.music.bitchord.data.local.LocalSafSupport
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.local.normalizedAlbum
import com.music.bitchord.data.local.normalizedFileSizeBytes
import com.music.bitchord.data.local.normalizedFilename
import com.music.bitchord.data.local.normalizedFolderPath
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.ui.screens.local.DuplicateDialogSelectionState
import com.music.bitchord.ui.screens.local.LocalMusicDialogRequests
import com.music.bitchord.ui.theme.AccentRed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.music.bitchord.ui.components.chrome.GLASS_EDGE_COLOR
import com.music.bitchord.ui.components.chrome.GLASS_EDGE_WIDTH
import com.music.bitchord.ui.components.chrome.LocalLiquidGlassEnabled
import com.music.bitchord.ui.components.chrome.isGlassSupported
import com.music.bitchord.ui.components.chrome.liquidGlassRim
import com.music.bitchord.ui.theme.skinCorner

@Immutable
private data class DuplicateCopyUiModel(
    val song: Song,
    val stableKey: String,
    val isRecommendedKeep: Boolean,
    val qualityAndSizeLine: String,
    val albumName: String?,
    val locationLine: String,
)

@Immutable
private data class DuplicateGroupUiModel(
    val signature: String,
    val headerLine: String,
    val copies: List<DuplicateCopyUiModel>,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalDuplicateSongsDialog(
    groups: List<LocalDuplicateDetector.DuplicateGroup>,
    actionScope: CoroutineScope,
    onIgnoreGroups: (List<String>) -> Unit,
    onDeleted: (List<Song>) -> Unit,
    onDismiss: () -> Unit,
) {
    if (groups.isEmpty()) return
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scheme = MaterialTheme.colorScheme
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val useGlass = LocalLiquidGlassEnabled.current && isGlassSupported() && !reduceDynamicBlur

    var deleting by remember { mutableStateOf(false) }
    var showAllFilesPrompt by remember { mutableStateOf(false) }
    val pendingSystemDelete by LocalMusicDialogRequests.pendingDuplicateSystemDelete.collectAsStateWithLifecycle()
    val selectionState by LocalMusicDialogRequests.duplicateSelectionState.collectAsStateWithLifecycle()

    // Register launcher unconditionally above any early return so system delete results
    // always complete cleanup even if background index updates arrive while OS sheet is open.
    val deletePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val pending = LocalMusicDialogRequests.pendingDuplicateSystemDelete.value
        LocalMusicDialogRequests.pendingDuplicateSystemDelete.value = null
        val confirmed = pending?.first.orEmpty()
        val replacements = pending?.second.orEmpty()
        if (result.resultCode == Activity.RESULT_OK && confirmed.isNotEmpty()) {
            deleting = true
            actionScope.launch {
                try {
                    LocalFileOps.finishDeleteAfterSystemConfirm(appContext, confirmed, replacements)
                    Toast.makeText(appContext, R.string.local_delete_done, Toast.LENGTH_SHORT).show()
                    onDeleted(confirmed)
                } finally {
                    deleting = false
                    onDismiss()
                }
            }
        } else {
            deleting = false
        }
    }

    val liveLibrarySongs by LocalLibraryIndex.songs.collectAsStateWithLifecycle()
    val filteredLiveGroups = remember(groups, liveLibrarySongs) {
        if (liveLibrarySongs.isEmpty()) groups
        else LocalDuplicateDetector.filterLiveGroups(groups, liveLibrarySongs)
    }

    val isDeleteInFlight = deleting || pendingSystemDelete != null
    // Hold the last non-empty group list while an in-flight delete updates LocalLibraryIndex.songs,
    // preventing premature dialog teardown before cleanup/queue sync finishes.
    var lastNonEmptyGroups by remember { mutableStateOf(groups) }
    if (filteredLiveGroups.isNotEmpty()) {
        lastNonEmptyGroups = filteredLiveGroups
    }
    val liveGroups = if (filteredLiveGroups.isEmpty() && isDeleteInFlight) {
        lastNonEmptyGroups
    } else {
        filteredLiveGroups
    }

    LaunchedEffect(filteredLiveGroups.isEmpty(), liveLibrarySongs.isNotEmpty(), isDeleteInFlight) {
        if (!isDeleteInFlight && liveLibrarySongs.isNotEmpty() && filteredLiveGroups.isEmpty()) {
            onDismiss()
        }
    }
    if (liveGroups.isEmpty()) return

    val uiGroups = remember(liveGroups) {
        liveGroups.map { group ->
            val keepKey = LocalLibraryIndex.songStableKey(group.recommendedKeep)
            val header = if (group.artist.isNotBlank()) {
                "${group.title} — ${group.artist}"
            } else {
                group.title
            }
            val copies = group.allCopies.map { song ->
                val key = LocalLibraryIndex.songStableKey(song)
                val specs = LocalDuplicateDetector.formatSpecsLabel(song)
                val sizeBytes = song.normalizedFileSizeBytes() ?: 0L
                val qualityAndSize = buildList {
                    add(specs)
                    if (sizeBytes > 0L) add(formatCompactSize(sizeBytes))
                    song.durationText?.takeIf { it.isNotBlank() }?.let(::add)
                }.joinToString(" · ")
                val folderTail = song.normalizedFolderPath()
                    ?.substringAfterLast('/')
                    ?.takeIf { it.isNotBlank() }
                val fileName = song.normalizedFilename()
                val loc = if (folderTail != null && folderTail != fileName) {
                    "$folderTail / $fileName"
                } else {
                    fileName
                }
                DuplicateCopyUiModel(
                    song = song,
                    stableKey = key,
                    isRecommendedKeep = key == keepKey,
                    qualityAndSizeLine = qualityAndSize,
                    albumName = song.normalizedAlbum(),
                    locationLine = loc,
                )
            }
            DuplicateGroupUiModel(
                signature = group.signature,
                headerLine = header,
                copies = copies,
            )
        }
    }

    val groupsToken = remember(liveGroups) { liveGroups.joinToString("|") { it.signature } }
    val currentLiveKeys = remember(liveGroups) {
        liveGroups.flatMap { g -> g.allCopies.map(LocalLibraryIndex::songStableKey) }.toSet()
    }

    LaunchedEffect(groupsToken, isDeleteInFlight) {
        if (!isDeleteInFlight && selectionState.savedToken != groupsToken) {
            LocalMusicDialogRequests.duplicateSelectionState.update { cur ->
                if (cur.savedToken == groupsToken) {
                    cur
                } else {
                    val nextChecked = LocalDuplicateDetector.reconcileCheckedKeys(
                        groups = liveGroups,
                        previousCheckedKeys = cur.checkedKeys,
                        userUncheckedKeys = cur.userUncheckedKeys,
                        hadPriorState = cur.savedToken.isNotEmpty(),
                        previouslySeenKeys = cur.seenKeys,
                    ).toSet()
                    cur.copy(
                        savedToken = groupsToken,
                        checkedKeys = nextChecked,
                        seenKeys = cur.seenKeys + currentLiveKeys,
                        confirmArmed = false,
                    )
                }
            }
        }
    }

    val effectiveCheckedSet = remember(selectionState, groupsToken, liveGroups) {
        if (selectionState.savedToken == groupsToken) {
            selectionState.checkedKeys
        } else {
            LocalDuplicateDetector.reconcileCheckedKeys(
                groups = liveGroups,
                previousCheckedKeys = selectionState.checkedKeys,
                userUncheckedKeys = selectionState.userUncheckedKeys,
                hadPriorState = selectionState.savedToken.isNotEmpty(),
                previouslySeenKeys = selectionState.seenKeys,
            ).toHashSet()
        }
    }
    val confirmDirectDeleteArmed = selectionState.savedToken == groupsToken && selectionState.confirmArmed

    val deletionPlan = remember(liveGroups, effectiveCheckedSet) {
        LocalDuplicateDetector.planDeletion(liveGroups, effectiveCheckedSet)
    }
    val selectedSongs = deletionPlan.songsToDelete
    val affectedSongCount = remember(uiGroups, effectiveCheckedSet) {
        val active = uiGroups.count { g -> g.copies.any { it.stableKey in effectiveCheckedSet } }
        if (active > 0) active else uiGroups.size
    }
    val selectedBytes = remember(selectedSongs) { LocalFileOps.estimateTotalBytes(selectedSongs) }
    val selectedSizeText = remember(selectedBytes) { formatCompactSize(selectedBytes) }

    fun startDelete() {
        val currentPlan = LocalDuplicateDetector.planDeletion(liveGroups, effectiveCheckedSet)
        if (currentPlan.songsToDelete.isEmpty()) return
        LocalMusicDialogRequests.pendingDuplicateSystemDelete.value = null
        deleting = true
        actionScope.launch {
            when (
                val res = LocalFileOps.deleteFromDevice(
                    context = appContext,
                    songs = currentPlan.songsToDelete,
                    survivorReplacements = currentPlan.survivorReplacements,
                )
            ) {
                is LocalFileOps.DeleteResult.Deleted -> {
                    try {
                        Toast.makeText(appContext, R.string.local_delete_done, Toast.LENGTH_SHORT).show()
                        onDeleted(res.songs)
                    } finally {
                        deleting = false
                        onDismiss()
                    }
                }
                is LocalFileOps.DeleteResult.NeedsSystemConfirm -> {
                    LocalMusicDialogRequests.pendingDuplicateSystemDelete.value =
                        res.songs to currentPlan.survivorReplacements
                    val launched = runCatching {
                        deletePermissionLauncher.launch(
                            IntentSenderRequest.Builder(res.pendingIntent.intentSender).build(),
                        )
                    }.isSuccess
                    if (!launched) {
                        LocalMusicDialogRequests.pendingDuplicateSystemDelete.value = null
                        Toast.makeText(appContext, R.string.local_delete_failed, Toast.LENGTH_SHORT).show()
                    }
                    // System sheet covers the window while active; clear local `deleting` so if the
                    // Activity is swiped from Recents and reopened while PlaybackService stays alive,
                    // controls are never stuck disabled.
                    deleting = false
                }
                is LocalFileOps.DeleteResult.Failed -> {
                    deleting = false
                    Toast.makeText(appContext, R.string.local_delete_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    if (showAllFilesPrompt) {
        LocalAllFilesAccessPromptDialog(
            onOpenSettings = {
                showAllFilesPrompt = false
                AppSettings.markLocalAllFilesPromptShown()
                LocalFileOps.allFilesSettingsIntent(context)?.let { runCatching { context.startActivity(it) } }
            },
            onContinueWithPrompt = {
                showAllFilesPrompt = false
                AppSettings.markLocalAllFilesPromptShown()
                startDelete()
            },
            onDismiss = { showAllFilesPrompt = false },
        )
    }

    Dialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            val isLandscape = maxWidth >= 560.dp && maxHeight < maxWidth
            val dialogWidth = if (isLandscape) (maxWidth * 0.92f).coerceAtMost(640.dp) else maxWidth.coerceAtMost(480.dp)
            val dialogMaxHeight = (maxHeight * 0.94f).coerceAtMost(if (isLandscape) 520.dp else 700.dp)
            val dialogShape = skinCorner(24.dp)

            Surface(
                modifier = Modifier
                    .width(dialogWidth)
                    .heightIn(max = dialogMaxHeight)
                    .then(if (useGlass) Modifier.liquidGlassRim(dialogShape) else Modifier),
                shape = dialogShape,
                color = if (useGlass) scheme.surface.copy(alpha = 0.86f) else scheme.surface,
                contentColor = scheme.onSurface,
                border = if (useGlass) {
                    BorderStroke(GLASS_EDGE_WIDTH, GLASS_EDGE_COLOR)
                } else {
                    BorderStroke(1.dp, scheme.outline)
                },
                tonalElevation = 0.dp,
            ) {
                Column(modifier = Modifier.padding(if (isLandscape) 12.dp else 16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.local_duplicates_found_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(2.dp))
                            val subtitleText = if (selectedBytes > 0L) {
                                stringResource(
                                    R.string.local_duplicates_found_subtitle_with_size,
                                    selectedSongs.size,
                                    affectedSongCount,
                                    selectedSizeText,
                                )
                            } else {
                                stringResource(
                                    R.string.local_duplicates_found_subtitle,
                                    selectedSongs.size,
                                    affectedSongCount,
                                )
                            }
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        IconButton(
                            onClick = { if (!deleting) onDismiss() },
                            enabled = !deleting,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cancel),
                                tint = scheme.onSurface,
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = scheme.outline.copy(alpha = 0.6f))
                    Spacer(Modifier.height(8.dp))

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        contentPadding = PaddingValues(vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(uiGroups, key = { it.signature }) { group ->
                            val allCopiesSelected = group.copies.all { it.stableKey in effectiveCheckedSet }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(skinCorner(14.dp))
                                    .background(scheme.onSurface.copy(alpha = 0.04f))
                                    .padding(vertical = 8.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = group.headerLine,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (allCopiesSelected) {
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.local_duplicates_all_selected_warning),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = AccentRed,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }

                                Spacer(Modifier.height(4.dp))

                                group.copies.forEach { copy ->
                                    val isChecked = copy.stableKey in effectiveCheckedSet
                                    fun toggleCopy() {
                                        if (deleting) return
                                        LocalMusicDialogRequests.duplicateSelectionState.update { cur ->
                                            val baseChecked = if (cur.savedToken == groupsToken) {
                                                cur.checkedKeys
                                            } else {
                                                effectiveCheckedSet
                                            }
                                            if (copy.stableKey in baseChecked) {
                                                DuplicateDialogSelectionState(
                                                    savedToken = groupsToken,
                                                    checkedKeys = baseChecked - copy.stableKey,
                                                    userUncheckedKeys = cur.userUncheckedKeys + copy.stableKey,
                                                    seenKeys = cur.seenKeys + currentLiveKeys,
                                                    confirmArmed = false,
                                                )
                                            } else {
                                                DuplicateDialogSelectionState(
                                                    savedToken = groupsToken,
                                                    checkedKeys = baseChecked + copy.stableKey,
                                                    userUncheckedKeys = cur.userUncheckedKeys - copy.stableKey,
                                                    seenKeys = cur.seenKeys + currentLiveKeys,
                                                    confirmArmed = false,
                                                )
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = !deleting) { toggleCopy() }
                                            .padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Checkbox(
                                            checked = isChecked,
                                            onCheckedChange = { toggleCopy() },
                                            enabled = !deleting,
                                            colors = CheckboxDefaults.colors(
                                                checkedColor = AccentRed,
                                                checkmarkColor = scheme.surface,
                                                uncheckedColor = scheme.onSurfaceVariant,
                                            ),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                if (copy.isRecommendedKeep) {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(skinCorner(6.dp))
                                                            .background(scheme.primary.copy(alpha = 0.14f))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                                    ) {
                                                        Text(
                                                            text = stringResource(R.string.local_duplicates_best_badge),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = scheme.primary,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = copy.qualityAndSizeLine,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.Medium,
                                                    color = scheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (!copy.albumName.isNullOrBlank()) {
                                                Text(
                                                    text = copy.albumName,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = scheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Text(
                                                text = copy.locationLine,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = scheme.onSurfaceVariant.copy(alpha = 0.8f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(if (isLandscape) 8.dp else 12.dp))

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        TextButton(
                            onClick = {
                                onIgnoreGroups(uiGroups.map { it.signature })
                                onDismiss()
                            },
                            enabled = !deleting,
                            colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurfaceVariant),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.local_duplicates_ignore),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        TextButton(
                            onClick = onDismiss,
                            enabled = !deleting,
                            colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurface),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.local_duplicates_later),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Button(
                            onClick = {
                                if (selectedSongs.isEmpty()) return@Button
                                val hasAllFiles = LocalFileOps.hasAllFilesAccess()
                                val hasDirectSafDelete = selectedSongs.any { LocalSafSupport.isSafDocumentUri(it.localUri) }
                                val needsInAppConfirmTap = hasAllFiles || hasDirectSafDelete
                                if (!hasAllFiles &&
                                    !hasDirectSafDelete &&
                                    !AppSettings.localAllFilesPromptShown.value &&
                                    LocalFileOps.allFilesSettingsIntent(context) != null
                                ) {
                                    showAllFilesPrompt = true
                                } else if (needsInAppConfirmTap && !confirmDirectDeleteArmed) {
                                    LocalMusicDialogRequests.duplicateSelectionState.update { cur ->
                                        DuplicateDialogSelectionState(
                                            savedToken = groupsToken,
                                            checkedKeys = effectiveCheckedSet,
                                            userUncheckedKeys = cur.userUncheckedKeys,
                                            seenKeys = cur.seenKeys + currentLiveKeys,
                                            confirmArmed = true,
                                        )
                                    }
                                } else {
                                    LocalMusicDialogRequests.duplicateSelectionState.update { cur ->
                                        cur.copy(confirmArmed = false)
                                    }
                                    startDelete()
                                }
                            },
                            enabled = !deleting && selectedSongs.isNotEmpty(),
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentRed,
                                contentColor = Color.White,
                            ),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            if (deleting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White,
                                )
                            } else {
                                val buttonLabel = if (confirmDirectDeleteArmed) {
                                    stringResource(R.string.local_duplicates_confirm_delete_count, selectedSongs.size)
                                } else {
                                    stringResource(R.string.local_duplicates_delete_count, selectedSongs.size)
                                }
                                Text(
                                    text = buttonLabel,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
