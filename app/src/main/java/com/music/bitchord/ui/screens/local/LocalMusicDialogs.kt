package com.music.bitchord.ui.screens.local

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.music.bitchord.ui.components.glass.ReChordGlassAlertDialog
import com.music.bitchord.ui.components.glass.ReChordTextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.ArtworkSearchRepository
import com.music.bitchord.data.local.LocalArtwork
import com.music.bitchord.data.local.LocalDuplicateDetector
import com.music.bitchord.data.local.LocalGroups
import com.music.bitchord.data.local.LocalLibraryIndex
import com.music.bitchord.data.local.LocalMediaRepository
import com.music.bitchord.data.local.LocalStorageVolumes
import com.music.bitchord.data.playlists.OfflinePlaylists
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.UserPlaylist
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.LocalMusicScanMode
import com.music.bitchord.data.settings.LocalScanFolder
import com.music.bitchord.ui.MainViewModel
import com.music.bitchord.ui.components.dialogs.ArtworkEditRequest
import com.music.bitchord.ui.components.dialogs.ArtworkPickerDialog
import com.music.bitchord.ui.components.dialogs.SpotifyCoverTarget
import com.music.bitchord.ui.components.local.LocalDeleteFromDeviceDialog
import com.music.bitchord.ui.components.local.LocalDuplicateSongsDialog
import com.music.bitchord.ui.components.local.LocalTagEditorDialog
import com.music.bitchord.ui.theme.AccentRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@androidx.compose.runtime.Immutable
internal data class DuplicateDialogSelectionState(
    val savedToken: String = "",
    val checkedKeys: Set<String> = emptySet(),
    val userUncheckedKeys: Set<String> = emptySet(),
    val seenKeys: Set<String> = emptySet(),
    val confirmArmed: Boolean = false,
)

/**
 * Side-effects and modal dialog request bus for Local Music management, kept
 * outside `BitChordApp` to keep `MainActivityKt.BitChordApp` under the 64 KB
 * JVM method bytecode limit.
 */
internal object LocalMusicDialogRequests {
    val editTagsTarget = MutableStateFlow<Song?>(null)
    val batchEditTagsTarget = MutableStateFlow<com.music.bitchord.ui.components.local.BatchTagEditRequest?>(null)
    val saveLyricsTarget = MutableStateFlow<Song?>(null)
    val songTagsUpdated = MutableSharedFlow<Song>(extraBufferCapacity = 4)
    val artworkTarget = MutableStateFlow<ArtworkEditRequest?>(null)
    val playlistCoverTarget = MutableStateFlow<String?>(null)
    val deleteDeviceTargets = MutableStateFlow<List<Song>>(emptyList())
    val duplicateGroupsTarget = MutableStateFlow<List<LocalDuplicateDetector.DuplicateGroup>>(emptyList())
    /** Kept in memory (not Bundle `rememberSaveable`) so 2,000+ duplicate URIs never hit Binder 1 MB `TransactionTooLargeException` while still surviving rotation. */
    val duplicateSelectionState = MutableStateFlow(DuplicateDialogSelectionState())
    /** Survives Activity recreation while Android's `MediaStore.createDeleteRequest` system prompt is open. */
    val pendingDuplicateSystemDelete = MutableStateFlow<Pair<List<Song>, List<Pair<Song, Song>>>?>(null)
    val customizeHubCategories = MutableStateFlow(false)

    fun dismissDuplicateDialog() {
        val shownKeys = duplicateGroupsTarget.value
            .flatMap { it.allCopies }
            .mapTo(HashSet()) { LocalLibraryIndex.songStableKey(it) }
        LocalLibraryIndex.dropPendingDuplicateAlertsCoveredBy(shownKeys)
        duplicateGroupsTarget.value = emptyList()
        duplicateSelectionState.value = DuplicateDialogSelectionState()
        pendingDuplicateSystemDelete.value = null
    }

    fun openSongArtwork(song: Song) {
        val query = listOfNotNull(
            song.artist.takeIf { it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true) },
            song.albumName?.takeIf { it.isNotBlank() } ?: song.title.takeIf { it.isNotBlank() },
        ).joinToString(" ")
        artworkTarget.value = ArtworkEditRequest(
            songs = listOf(song),
            title = song.title,
            subtitle = song.artist,
            initialQuery = query,
            currentCoverUrl = song.thumbnailUrl,
            albumMode = false,
        )
    }

    fun openAlbumArtwork(
        title: String,
        subtitle: String,
        songs: List<Song>,
        currentCoverUrl: String?,
    ) {
        if (songs.isEmpty()) return
        val artist = subtitle.takeIf { it.isNotBlank() }
            ?: songs.firstNotNullOfOrNull { it.localAlbumArtist?.takeIf(String::isNotBlank) }
            ?: songs.firstOrNull()?.artist.orEmpty()
        val query = listOfNotNull(
            artist.takeIf { it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true) },
            title.takeIf { it.isNotBlank() },
        ).joinToString(" ")
        artworkTarget.value = ArtworkEditRequest(
            songs = songs,
            title = title,
            subtitle = artist,
            initialQuery = query,
            currentCoverUrl = currentCoverUrl ?: LocalArtwork.albumCover(songs),
            albumMode = true,
        )
    }

    fun openAlbumTagEditor(
        title: String,
        subtitle: String,
        songs: List<Song>,
    ) {
        if (songs.isEmpty()) return
        batchEditTagsTarget.value = com.music.bitchord.ui.components.local.BatchTagEditRequest(
            title = title,
            subtitle = subtitle,
            songs = songs,
        )
    }

    fun openOnlinePlaylistArtwork(
        playlist: UserPlaylist,
        currentCoverUrl: String?,
    ) {
        artworkTarget.value = ArtworkEditRequest(
            songs = emptyList(),
            title = playlist.title,
            subtitle = playlist.subtitle.orEmpty(),
            initialQuery = playlist.title,
            currentCoverUrl = currentCoverUrl ?: playlist.thumbnailUrl,
            albumMode = false,
            onlinePlaylist = playlist,
            centerCropSquare = true,
        )
    }

    fun openSpotifyArtwork(
        accountKey: String,
        itemKey: String,
        title: String,
        subtitle: String,
        currentCoverUrl: String?,
        detailBrowseId: String? = null,
    ) {
        if (accountKey.isBlank() || itemKey.isBlank()) return
        artworkTarget.value = ArtworkEditRequest(
            songs = emptyList(),
            title = title,
            subtitle = subtitle,
            initialQuery = title,
            currentCoverUrl = currentCoverUrl,
            albumMode = false,
            spotifyCoverTarget = SpotifyCoverTarget(
                accountKey = accountKey,
                itemKey = itemKey,
                detailBrowseId = detailBrowseId,
            ),
            centerCropSquare = true,
        )
    }

    fun openQobuzArtwork(
        accountKey: String,
        itemKey: String,
        title: String,
        subtitle: String,
        currentCoverUrl: String?,
        detailBrowseId: String? = null,
    ) {
        if (accountKey.isBlank() || itemKey.isBlank()) return
        artworkTarget.value = ArtworkEditRequest(
            songs = emptyList(),
            title = title,
            subtitle = subtitle,
            initialQuery = title,
            currentCoverUrl = currentCoverUrl,
            albumMode = false,
            qobuzCoverTarget = com.music.bitchord.ui.components.dialogs.QobuzCoverTarget(
                accountKey = accountKey,
                itemKey = itemKey,
                detailBrowseId = detailBrowseId,
            ),
            centerCropSquare = true,
        )
    }
}

@Composable
internal fun LocalMusicEffectsAndDialogs(
    viewModel: MainViewModel,
    topDetailBrowseId: String?,
    showFolderPicker: Boolean,
    showClearConfirm: Boolean,
    onDismissFolderPicker: () -> Unit,
    onDismissClearConfirm: () -> Unit,
    onRequestStorageForScan: (LocalMusicScanMode, List<LocalScanFolder>, List<LocalScanFolder>) -> Unit,
    onSongsDeleted: (List<Song>) -> Unit = {},
    onSongTagsUpdated: (Song) -> Unit = {},
    onBatchTagsUpdated: (List<Song>) -> Unit = {},
    onArtworkUpdated: (List<Song>) -> Unit = {},
    onNotice: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val localMusicFolderUri by AppSettings.localMusicFolderUri.collectAsStateWithLifecycle()
    val localMusicScanMode by AppSettings.localMusicScanMode.collectAsStateWithLifecycle()
    val localMusicFolders by AppSettings.localMusicFolders.collectAsStateWithLifecycle()
    val localMusicExcludedFolders by AppSettings.localMusicExcludedFolders.collectAsStateWithLifecycle()
    val localLegacyScanMode by AppSettings.localLegacyScanMode.collectAsStateWithLifecycle()
    val localMusicMinDurationSec by AppSettings.localMusicMinDurationSec.collectAsStateWithLifecycle()
    val filterNonMusicAudio by AppSettings.filterNonMusicAudio.collectAsStateWithLifecycle()
    val localMusicRespectNomedia by AppSettings.localMusicRespectNomedia.collectAsStateWithLifecycle()
    val editTagsTarget by LocalMusicDialogRequests.editTagsTarget.collectAsStateWithLifecycle()
    val batchEditTagsTarget by LocalMusicDialogRequests.batchEditTagsTarget.collectAsStateWithLifecycle()
    val saveLyricsTarget by LocalMusicDialogRequests.saveLyricsTarget.collectAsStateWithLifecycle()
    val artworkTarget by LocalMusicDialogRequests.artworkTarget.collectAsStateWithLifecycle()
    val playlistCoverTarget by LocalMusicDialogRequests.playlistCoverTarget.collectAsStateWithLifecycle()
    val deleteDeviceTargets by LocalMusicDialogRequests.deleteDeviceTargets.collectAsStateWithLifecycle()
    val duplicateGroupsTarget by LocalMusicDialogRequests.duplicateGroupsTarget.collectAsStateWithLifecycle()
    val pendingDuplicateAlert by LocalLibraryIndex.pendingDuplicateAlert.collectAsStateWithLifecycle()
    val showCustomizeHub by LocalMusicDialogRequests.customizeHubCategories.collectAsStateWithLifecycle()
    val localHubHidden by AppSettings.localHubHiddenCategories.collectAsStateWithLifecycle()

    var pendingPlaylistCoverId by rememberSaveable { mutableStateOf<String?>(null) }
    fun applyPickedPlaylistCover(uri: android.net.Uri?) {
        val browseId = pendingPlaylistCoverId
        pendingPlaylistCoverId = null
        if (uri == null || browseId == null) return
        scope.launch {
            val normalized = ArtworkSearchRepository.decodeAndNormalizeJpeg(context, uri)
            if (normalized == null) {
                onNotice(context.getString(R.string.artwork_update_failed))
                return@launch
            }
            val newUrl = withContext(Dispatchers.IO) {
                OfflinePlaylists.setCustomCover(context, browseId, normalized)
            }
            if (newUrl != null) {
                viewModel.updateOfflinePlaylistCoverInOpenPages(browseId, newUrl)
                onNotice(context.getString(R.string.artwork_updated))
            } else {
                onNotice(context.getString(R.string.artwork_update_failed))
            }
        }
    }
    val playlistPhotoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
        onResult = ::applyPickedPlaylistCover,
    )
    val playlistFallbackPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
        onResult = ::applyPickedPlaylistCover,
    )
    LaunchedEffect(playlistCoverTarget) {
        val browseId = playlistCoverTarget ?: return@LaunchedEffect
        LocalMusicDialogRequests.playlistCoverTarget.value = null
        pendingPlaylistCoverId = browseId
        runCatching {
            playlistPhotoPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        }.onFailure {
            runCatching { playlistFallbackPicker.launch("image/*") }.onFailure {
                pendingPlaylistCoverId = null
                onNotice(context.getString(R.string.artwork_update_failed))
            }
        }
    }

    val currentOnSongTagsUpdated by rememberUpdatedState(onSongTagsUpdated)
    LaunchedEffect(Unit) {
        LocalMusicDialogRequests.songTagsUpdated.collect { currentOnSongTagsUpdated(it) }
    }
    LaunchedEffect(Unit) {
        LocalStorageVolumes.volumeChanges(context).collect {
            delay(1_000)
            viewModel.refreshLocalLibraryIfConfigured()
        }
    }
    val currentShowFolderPicker by rememberUpdatedState(showFolderPicker)
    val currentShowClearConfirm by rememberUpdatedState(showClearConfirm)
    LaunchedEffect(Unit) {
        LocalLibraryIndex.scanCompletions.collect { result ->
            val msg = when {
                result.added == 0 && result.removed == 0 ->
                    context.getString(R.string.local_scan_up_to_date, result.total)
                result.added > 0 && result.removed == 0 ->
                    context.getString(R.string.local_scan_added, result.added, result.total)
                result.added == 0 && result.removed > 0 ->
                    context.getString(R.string.local_scan_removed, result.removed, result.total)
                else ->
                    context.getString(R.string.local_scan_updated, result.added, result.removed, result.total)
            }
            onNotice(msg)
            if (result.duplicateGroups.isNotEmpty()) {
                val noOtherLocalDialogOpen =
                    LocalMusicDialogRequests.deleteDeviceTargets.value.isEmpty() &&
                        LocalMusicDialogRequests.duplicateGroupsTarget.value.isEmpty() &&
                        LocalMusicDialogRequests.editTagsTarget.value == null &&
                        LocalMusicDialogRequests.batchEditTagsTarget.value == null &&
                        LocalMusicDialogRequests.saveLyricsTarget.value == null &&
                        LocalMusicDialogRequests.artworkTarget.value == null &&
                        LocalMusicDialogRequests.playlistCoverTarget.value == null &&
                        !LocalMusicDialogRequests.customizeHubCategories.value &&
                        !currentShowFolderPicker &&
                        !currentShowClearConfirm
                if (noOtherLocalDialogOpen) {
                    LocalLibraryIndex.consumePendingDuplicateAlert()
                    LocalMusicDialogRequests.duplicateSelectionState.value = DuplicateDialogSelectionState()
                    LocalMusicDialogRequests.duplicateGroupsTarget.value = result.duplicateGroups
                } else {
                    LocalLibraryIndex.emitDuplicateAlert(result.duplicateGroups)
                }
            }
        }
    }
    val canShowQueuedDuplicateAlert = deleteDeviceTargets.isEmpty() &&
        duplicateGroupsTarget.isEmpty() &&
        editTagsTarget == null &&
        batchEditTagsTarget == null &&
        saveLyricsTarget == null &&
        artworkTarget == null &&
        playlistCoverTarget == null &&
        !showCustomizeHub &&
        !showFolderPicker &&
        !showClearConfirm
    LaunchedEffect(pendingDuplicateAlert, canShowQueuedDuplicateAlert) {
        if (pendingDuplicateAlert.isNotEmpty() && canShowQueuedDuplicateAlert) {
            val dismissed = AppSettings.localDismissedDuplicateSignatures.value
            val nonDismissed = pendingDuplicateAlert.filterNot { it.signature in dismissed }
            LocalLibraryIndex.consumePendingDuplicateAlert()
            if (nonDismissed.isNotEmpty()) {
                LocalMusicDialogRequests.duplicateSelectionState.value = DuplicateDialogSelectionState()
                LocalMusicDialogRequests.duplicateGroupsTarget.value = nonDismissed
            }
        }
    }
    LaunchedEffect(
        localMusicFolderUri,
        localMusicScanMode,
        localMusicFolders,
        localMusicExcludedFolders,
        localLegacyScanMode,
        localMusicMinDurationSec,
        filterNonMusicAudio,
        localMusicRespectNomedia,
    ) {
        if (localMusicScanMode != LocalMusicScanMode.NOT_CONFIGURED) {
            viewModel.refreshLocalLibraryIfConfigured()
        }
        if (topDetailBrowseId == "local:all" || LocalGroups.folderOf(topDetailBrowseId) == "local:all") {
            viewModel.reloadLocalDetail(topDetailBrowseId!!)
        }
    }
    LaunchedEffect(topDetailBrowseId) {
        if (topDetailBrowseId == "local:all" && localMusicScanMode != LocalMusicScanMode.NOT_CONFIGURED) {
            viewModel.refreshLocalLibraryIfConfigured()
        }
    }
    if (showFolderPicker) {
        LocalFolderPickerDialog(
            initialMode = localMusicScanMode,
            initialFolders = localMusicFolders,
            initialExcludedFolders = localMusicExcludedFolders,
            onConfirm = { mode, folders, excluded ->
                onDismissFolderPicker()
                // Request audio/storage permission immediately for ALL_FOLDERS or any
                // SPECIFIC_FOLDERS scan when not granted yet so scanning starts right away.
                val needsPermission = !LocalMediaRepository.hasStoragePermission(context) && (
                    mode == LocalMusicScanMode.ALL_FOLDERS ||
                        folders.any { !it.isTreeUri } ||
                        folders.any { it.isTreeUri }
                    )
                if (needsPermission) {
                    onRequestStorageForScan(mode, folders, excluded)
                } else {
                    viewModel.startLocalScanFolders(mode, folders, excluded)
                }
            },
            onDismiss = onDismissFolderPicker,
        )
    }
    if (showClearConfirm) {
        ReChordGlassAlertDialog(
            onDismissRequest = onDismissClearConfirm,
            titleContentColor = scheme.onSurface,
            textContentColor = scheme.onSurfaceVariant,
            title = { Text(stringResource(R.string.local_clear_library_confirm_title)) },
            text = { Text(stringResource(R.string.local_clear_library_confirm_message)) },
            confirmButton = {
                ReChordTextButton(
                    text = stringResource(R.string.local_clear_library),
                    onClick = {
                        onDismissClearConfirm()
                        LocalMusicDialogRequests.dismissDuplicateDialog()
                        viewModel.clearLocalLibrary()
                    },
                    destructive = true,
                    contentColor = AccentRed,
                )
            },
            dismissButton = {
                ReChordTextButton(
                    text = stringResource(R.string.cancel),
                    onClick = onDismissClearConfirm,
                    contentColor = scheme.onSurface,
                )
            },
        )
    }
    editTagsTarget?.let { target ->
        LocalTagEditorDialog(
            song = target,
            onSaved = onSongTagsUpdated,
            onChangeArtwork = { LocalMusicDialogRequests.openSongArtwork(target) },
            onDismiss = { LocalMusicDialogRequests.editTagsTarget.value = null },
        )
    }
    batchEditTagsTarget?.let { req ->
        com.music.bitchord.ui.components.local.LocalBatchTagEditorDialog(
            request = req,
            onSaved = { updated, notice ->
                onBatchTagsUpdated(updated)
                onNotice(notice)
            },
            onDismiss = { LocalMusicDialogRequests.batchEditTagsTarget.value = null },
        )
    }
    saveLyricsTarget?.let { target ->
        com.music.bitchord.ui.components.dialogs.SaveLocalLyricsDialog(
            song = target,
            onDismiss = { LocalMusicDialogRequests.saveLyricsTarget.value = null },
            onNotice = onNotice,
        )
    }
    artworkTarget?.let { req ->
        ArtworkPickerDialog(
            request = req,
            onApplied = { updated ->
                onArtworkUpdated(updated)
            },
            onSaveOnlinePlaylist = { playlist, jpeg ->
                viewModel.setOnlinePlaylistCover(playlist, jpeg.bytes) { result ->
                    val msg = when {
                        result.isSuccess -> context.getString(R.string.artwork_updated)
                        result.exceptionOrNull() is com.music.bitchord.data.innertube.Innertube.PlaylistEditRefusedException ->
                            context.getString(R.string.playlist_cover_upload_refused)
                        else -> context.getString(R.string.artwork_update_failed)
                    }
                    onNotice(msg)
                }
            },
            onSaveSpotifyCover = { target, jpeg ->
                scope.launch {
                    val cookie = AppSettings.spotifySpdcToken.value
                    val currentAccount = com.music.bitchord.data.spotify.SpotifySnapshotCache.accountKey(cookie)
                    if (cookie.isBlank() || currentAccount != target.accountKey) {
                        onNotice(context.getString(R.string.artwork_update_failed))
                        return@launch
                    }
                    val savedUrl = com.music.bitchord.data.spotify.SpotifyCustomCoverStore.setCover(
                        context,
                        target.accountKey,
                        target.itemKey,
                        jpeg,
                    )
                    if (savedUrl != null) {
                        target.detailBrowseId?.let { browseId ->
                            viewModel.updateOfflinePlaylistCoverInOpenPages(browseId, savedUrl)
                        }
                        onNotice(context.getString(R.string.artwork_updated))
                    } else {
                        onNotice(context.getString(R.string.artwork_update_failed))
                    }
                }
            },
            onSaveQobuzCover = { target, jpeg ->
                scope.launch {
                    val currentAccount = com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache.currentAccountKey()
                    if (currentAccount.isBlank() || currentAccount != target.accountKey) {
                        onNotice(context.getString(R.string.artwork_update_failed))
                        return@launch
                    }
                    val savedUrl = com.music.bitchord.data.sources.qobuz.QobuzCustomCoverStore.setCover(
                        context,
                        target.accountKey,
                        target.itemKey,
                        jpeg,
                    )
                    if (savedUrl != null) {
                        target.detailBrowseId?.let { browseId ->
                            viewModel.updateOfflinePlaylistCoverInOpenPages(browseId, savedUrl)
                        }
                        onNotice(context.getString(R.string.artwork_updated))
                    } else {
                        onNotice(context.getString(R.string.artwork_update_failed))
                    }
                }
            },
            onDismiss = { LocalMusicDialogRequests.artworkTarget.value = null },
        )
    }
    if (deleteDeviceTargets.isNotEmpty()) {
        LocalDeleteFromDeviceDialog(
            songs = deleteDeviceTargets,
            onDeleted = onSongsDeleted,
            onDismiss = { LocalMusicDialogRequests.deleteDeviceTargets.value = emptyList() },
        )
    } else if (duplicateGroupsTarget.isNotEmpty()) {
        LocalDuplicateSongsDialog(
            groups = duplicateGroupsTarget,
            actionScope = scope,
            onIgnoreGroups = { signatures ->
                AppSettings.dismissLocalDuplicateSignatures(signatures)
            },
            onDeleted = onSongsDeleted,
            onDismiss = LocalMusicDialogRequests::dismissDuplicateDialog,
        )
    }
    if (showCustomizeHub) {
        LocalHubCustomizeDialog(
            hiddenCategories = localHubHidden,
            onToggle = { tabName, visible -> AppSettings.setLocalHubCategoryVisible(tabName, visible) },
            onReset = AppSettings::resetLocalHubCategories,
            onDismiss = { LocalMusicDialogRequests.customizeHubCategories.value = false },
        )
    }
}
