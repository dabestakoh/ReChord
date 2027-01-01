package com.music.bitchord.ui.screens.integrations

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.bitchord.R
import com.music.bitchord.data.model.ROW_ART_PX
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.LibraryViewType
import com.music.bitchord.data.settings.setSpotifyLikedSyncAutoEnabled
import com.music.bitchord.data.settings.setSpotifyLikedSyncWifiOnly
import com.music.bitchord.data.settings.setSpotifySort
import com.music.bitchord.data.settings.setSpotifyViewType
import com.music.bitchord.data.settings.toggleSpotifyPinnedItem
import com.music.bitchord.data.spotify.SPOTIFY_PAGE_PREFIX
import com.music.bitchord.data.spotify.SpotifyCustomCoverStore
import com.music.bitchord.data.spotify.SpotifyFilter
import com.music.bitchord.data.spotify.SpotifyLibrary
import com.music.bitchord.data.spotify.SpotifyLikedSyncCoordinator
import com.music.bitchord.data.spotify.SpotifyLikedSyncStore
import com.music.bitchord.data.spotify.SpotifyLikedSyncWorker
import com.music.bitchord.data.spotify.SpotifyPlaylist
import com.music.bitchord.data.spotify.SpotifySnapshotCache
import com.music.bitchord.data.spotify.SpotifySort
import com.music.bitchord.data.spotify.applySpotifyFilterAndSort
import com.music.bitchord.data.spotify.inferSpotifySelfIdentity
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.spotify_logo
import com.music.bitchord.ui.components.LIBRARY_GRID_SPACING
import com.music.bitchord.ui.components.PAGE_GUTTER
import com.music.bitchord.ui.components.PullToRefresh
import com.music.bitchord.ui.components.filterPlaylists
import com.music.bitchord.ui.components.glass.IosSwitch
import com.music.bitchord.ui.components.glass.ReChordGlassButton
import com.music.bitchord.ui.components.glass.ReChordGlassDropdownMenu
import com.music.bitchord.ui.components.glass.ReChordGlassModalBottomSheet
import com.music.bitchord.ui.components.glass.ReChordPrimaryButton
import com.music.bitchord.ui.components.libraryGrid
import com.music.bitchord.ui.graphics.rememberCompactArtworkRequest
import com.music.bitchord.ui.icons.BitChordIcons
import com.music.bitchord.ui.icons.SfIcons
import com.music.bitchord.ui.icons.rounded.ChevronRight
import com.music.bitchord.ui.icons.rounded.Folder
import com.music.bitchord.ui.icons.rounded.Image
import com.music.bitchord.ui.icons.rounded.RestartAlt
import com.music.bitchord.ui.icons.rounded.Sort
import com.music.bitchord.ui.screens.local.LocalMusicDialogRequests
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource

private data class DisplaySpotifyItem(
    val item: SpotifyPlaylist,
    val folderBadgeName: String? = null,
)

/**
 * The signed-in Spotify account's library: native playlist folders with 2x2
 * collage artwork, high-contrast filter pills, sort selector, Grid/List toggle,
 * cross-folder search, long-press pinning, and quick Liked Songs mirror sync.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotifyLibraryScreen(
    onOpenPlaylist: (SpotifyPlaylist) -> Unit,
    onOpenLogin: () -> Unit,
    onOpenTokenSetup: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    refreshing: Boolean = false,
    onRefresh: ((folderUri: String?) -> Unit)? = null,
    pullState: PullToRefreshState? = null,
    onOpenSyncedPlaylist: ((browseId: String, title: String) -> Unit)? = null,
    onSyncCompleted: (() -> Unit)? = null,
    onNotice: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val cookie by AppSettings.spotifySpdcToken.collectAsStateWithLifecycle()
    val autoSyncEnabled by AppSettings.spotifyLikedSyncAutoEnabled.collectAsStateWithLifecycle()
    val autoSyncWifiOnly by AppSettings.spotifyLikedSyncWifiOnly.collectAsStateWithLifecycle()
    val viewType by AppSettings.spotifyViewType.collectAsStateWithLifecycle()
    val sortMode by AppSettings.spotifySort.collectAsStateWithLifecycle()
    val pinnedItems by AppSettings.spotifyPinnedItems.collectAsStateWithLifecycle()
    val syncState by SpotifyLikedSyncCoordinator.state.collectAsStateWithLifecycle()
    val rootMenu by SpotifySnapshotCache.menuState.collectAsStateWithLifecycle()
    val folderMenus by SpotifySnapshotCache.folderStates.collectAsStateWithLifecycle()
    val recentOpenedAt by SpotifySnapshotCache.recentOpenedAt.collectAsStateWithLifecycle()
    val customCovers by SpotifyCustomCoverStore.covers.collectAsStateWithLifecycle()

    val currentAccount = remember(cookie) { SpotifySnapshotCache.accountKey(cookie) }
    var folderStack by remember(currentAccount) { mutableStateOf<List<SpotifyPlaylist>>(emptyList()) }
    var activeFilter by remember(currentAccount) { mutableStateOf(SpotifyFilter.ALL) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var showSyncSheet by remember { mutableStateOf(false) }
    var actionTarget by remember(currentAccount) { mutableStateOf<SpotifyPlaylist?>(null) }
    var searchOpen by remember(currentAccount) { mutableStateOf(false) }
    var searchQuery by remember(currentAccount) { mutableStateOf("") }

    val activeFolder = folderStack.lastOrNull()
    val activeFolderUri = activeFolder?.folderUri

    // Back button priority: close search -> step out of folder -> exit screen.
    BackHandler(enabled = searchOpen || folderStack.isNotEmpty()) {
        if (searchOpen) {
            searchOpen = false
            searchQuery = ""
        } else {
            folderStack = folderStack.dropLast(1)
        }
    }

    LaunchedEffect(cookie) {
        SpotifySnapshotCache.ensureMenuLoaded(context, cookie)
        SpotifyLikedSyncCoordinator.hydrateForAccount(context, cookie)
        SpotifyCustomCoverStore.ensureHydrated(context)
    }

    val folderStatePresent = activeFolderUri != null && folderMenus.containsKey(activeFolderUri)
    LaunchedEffect(cookie, activeFolderUri, folderStatePresent) {
        if (cookie.isNotBlank() && !activeFolderUri.isNullOrBlank()) {
            SpotifySnapshotCache.ensureFolderLoaded(context, cookie, activeFolderUri)
        }
    }

    // Preload root folders when cross-folder search opens at root so unopened folders are searchable.
    LaunchedEffect(cookie, searchOpen, activeFolderUri, rootMenu.playlists) {
        if (cookie.isNotBlank() && searchOpen && activeFolderUri == null) {
            rootMenu.playlists
                .asSequence()
                .filter { it.isFolder && !it.folderUri.isNullOrBlank() }
                .forEach { folder ->
                    SpotifySnapshotCache.ensureFolderLoaded(context, cookie, folder.folderUri!!)
                }
        }
    }

    val activeMenu = if (activeFolderUri != null) {
        folderMenus[activeFolderUri] ?: SpotifySnapshotCache.MenuUiState(
            accountKey = currentAccount,
            loading = true,
        )
    } else {
        rootMenu
    }
    val matchingMenu = activeMenu.accountKey == currentAccount && currentAccount.isNotEmpty()
    val rawItems = if (matchingMenu) activeMenu.playlists else emptyList()
    val loading = (matchingMenu && activeMenu.loading || !matchingMenu && cookie.isNotBlank()) && rawItems.isEmpty()
    val error = if (matchingMenu) activeMenu.error else null

    val rootItems = if (rootMenu.accountKey == currentAccount) rootMenu.playlists else emptyList()
    val folderNamesByUri = remember(rootItems, folderMenus) {
        buildMap {
            rootItems.filter { it.isFolder && !it.folderUri.isNullOrBlank() }
                .forEach { put(it.folderUri!!, it.name) }
            folderMenus.values.forEach { menu ->
                menu.playlists.filter { it.isFolder && !it.folderUri.isNullOrBlank() }
                    .forEach { put(it.folderUri!!, it.name) }
            }
        }
    }
    val folderCoversByUri = remember(folderMenus, currentAccount) {
        buildMap<String, List<String>> {
            folderMenus.forEach { (uri, menu) ->
                if (menu.accountKey == currentAccount) {
                    val covers = menu.playlists
                        .asSequence()
                        .filter { !it.isFolder }
                        .mapNotNull { it.imageUrl?.takeIf(String::isNotBlank) }
                        .distinct()
                        .take(4)
                        .toList()
                    if (covers.isNotEmpty()) put(uri, covers)
                }
            }
        }
    }

    val (selfOwnerUri, selfOwnerName) = remember(rootItems) {
        inferSpotifySelfIdentity(rootItems)
    }
    val hasFoldersHere = remember(rawItems) { rawItems.any { it.isFolder } }

    val displayedItems = remember(
        rawItems,
        activeFilter,
        sortMode,
        selfOwnerUri,
        selfOwnerName,
        recentOpenedAt,
        pinnedItems,
        searchOpen,
        searchQuery,
        folderMenus,
        folderNamesByUri,
        activeFolderUri,
    ) {
        val base = applySpotifyFilterAndSort(
            items = rawItems,
            filter = activeFilter,
            sort = sortMode,
            selfOwnerUri = selfOwnerUri,
            selfOwnerName = selfOwnerName,
            recentOpenedAtMs = recentOpenedAt,
            pinnedKeys = pinnedItems,
        )
        if (!searchOpen || searchQuery.isBlank()) {
            base.map { DisplaySpotifyItem(it) }
        } else {
            val matchedHere = filterPlaylists(base, searchQuery) { it.name }
                .map { DisplaySpotifyItem(it) }
            val seenKeys = matchedHere.mapTo(HashSet()) { it.item.folderUri ?: it.item.id }
            val extraFromFolders = if (activeFolderUri == null) {
                buildList {
                    folderMenus.forEach { (uri, menu) ->
                        if (menu.accountKey != currentAccount) return@forEach
                        val folderName = folderNamesByUri[uri]
                        val folderFiltered = applySpotifyFilterAndSort(
                            items = menu.playlists,
                            filter = activeFilter,
                            sort = sortMode,
                            selfOwnerUri = selfOwnerUri,
                            selfOwnerName = selfOwnerName,
                            recentOpenedAtMs = recentOpenedAt,
                        )
                        filterPlaylists(folderFiltered, searchQuery) { it.name }.forEach { match ->
                            val key = match.folderUri ?: match.id
                            if (seenKeys.add(key)) {
                                add(DisplaySpotifyItem(match, folderBadgeName = folderName))
                            }
                        }
                    }
                }
            } else {
                emptyList()
            }
            matchedHere + extraFromFolders
        }
    }

    val isGrid = viewType == LibraryViewType.GRID
    val layoutDirection = LocalLayoutDirection.current

    val listContent: @Composable () -> Unit = {
        BoxWithConstraints(modifier.fillMaxSize()) {
            val grid = libraryGrid(maxWidth - PAGE_GUTTER * 2)
            val useGrid = isGrid && cookie.isNotBlank()
            val spanCount = if (useGrid) grid.columns else 1
            val itemHorizontalGutter = if (useGrid) 0.dp else PAGE_GUTTER
            val gridContentPadding = if (useGrid) {
                PaddingValues(
                    start = contentPadding.calculateStartPadding(layoutDirection) + PAGE_GUTTER,
                    top = contentPadding.calculateTopPadding(),
                    end = contentPadding.calculateEndPadding(layoutDirection) + PAGE_GUTTER,
                    bottom = contentPadding.calculateBottomPadding(),
                )
            } else {
                contentPadding
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(spanCount),
                modifier = Modifier.fillMaxSize(),
                contentPadding = gridContentPadding,
                horizontalArrangement = Arrangement.spacedBy(if (useGrid) LIBRARY_GRID_SPACING else 0.dp),
            ) {
                item(span = { GridItemSpan(spanCount) }, key = "spotify_header") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = itemHorizontalGutter,
                                end = if (useGrid) 0.dp else 8.dp,
                                top = 8.dp,
                                bottom = 6.dp,
                            ),
                    ) {
                        if (activeFolder != null) {
                            IconButton(onClick = { folderStack = folderStack.dropLast(1) }) {
                                Icon(
                                    imageVector = SfIcons.ArrowBack,
                                    contentDescription = stringResource(R.string.back),
                                    tint = MaterialTheme.colorScheme.onBackground,
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = activeFolder.name,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                activeFolder.itemCount?.let { count ->
                                    Text(
                                        text = stringResource(R.string.spotify_folder_item_count, count),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        } else {
                            Icon(
                                painter = painterResource(Res.drawable.spotify_logo),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(28.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.spotify),
                                style = MaterialTheme.typography.headlineLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        if (cookie.isNotBlank()) {
                            if (activeFolder == null) {
                                IconButton(
                                    onClick = { showSyncSheet = true },
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (syncState.isRunning) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = SfIcons.Cached,
                                                contentDescription = stringResource(R.string.spotify_liked_sync_title),
                                                tint = MaterialTheme.colorScheme.onBackground,
                                            )
                                            if (syncState.authExpired || !syncState.error.isNullOrBlank()) {
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .size(7.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.error),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            IconButton(
                                onClick = {
                                    if (searchOpen) {
                                        searchOpen = false
                                        searchQuery = ""
                                    } else {
                                        searchOpen = true
                                    }
                                },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    imageVector = if (searchOpen) SfIcons.Close else BitChordIcons.Search,
                                    contentDescription = stringResource(R.string.spotify_search_placeholder),
                                    tint = if (searchOpen) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onBackground
                                    },
                                )
                            }
                            Box {
                                IconButton(
                                    onClick = { sortMenuExpanded = true },
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Sort,
                                        contentDescription = stringResource(R.string.spotify_sort_custom),
                                        tint = MaterialTheme.colorScheme.onBackground,
                                    )
                                }
                                ReChordGlassDropdownMenu(
                                    expanded = sortMenuExpanded,
                                    onDismissRequest = { sortMenuExpanded = false },
                                ) {
                                    SpotifySort.entries.forEach { option ->
                                        val label = when (option) {
                                            SpotifySort.SPOTIFY_ORDER -> stringResource(R.string.spotify_sort_custom)
                                            SpotifySort.ALPHABETICAL -> stringResource(R.string.spotify_sort_alphabetical)
                                            SpotifySort.RECENT -> stringResource(R.string.spotify_sort_recent)
                                        }
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = if (option == sortMode) "✓ $label" else label,
                                                    color = if (option == sortMode) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    },
                                                )
                                            },
                                            onClick = {
                                                sortMenuExpanded = false
                                                AppSettings.setSpotifySort(option)
                                            },
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = {
                                    val next = if (isGrid) LibraryViewType.LIST else LibraryViewType.GRID
                                    AppSettings.setSpotifyViewType(next)
                                },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    imageVector = if (isGrid) BitChordIcons.ListView else BitChordIcons.GridView,
                                    contentDescription = stringResource(
                                        if (isGrid) R.string.switch_to_list_view else R.string.switch_to_grid_view,
                                    ),
                                    tint = MaterialTheme.colorScheme.onBackground,
                                )
                            }
                        }
                    }
                }

                if (cookie.isBlank()) {
                    item(span = { GridItemSpan(spanCount) }, key = "spotify_signed_out") {
                        Column(Modifier.padding(horizontal = PAGE_GUTTER)) {
                            Text(
                                text = stringResource(R.string.spotify_connect_subtitle),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(16.dp))
                            ReChordPrimaryButton(
                                text = stringResource(R.string.spotify_sign_in),
                                onClick = onOpenLogin,
                            )
                            Spacer(Modifier.height(8.dp))
                            ReChordGlassButton(
                                text = stringResource(R.string.spotify_use_spdc_token),
                                onClick = onOpenTokenSetup,
                            )
                        }
                    }
                } else {
                    if (searchOpen) {
                        item(span = { GridItemSpan(spanCount) }, key = "spotify_search_bar") {
                            SpotifySearchBar(
                                query = searchQuery,
                                onQueryChange = { searchQuery = it },
                                onClear = { searchQuery = "" },
                                horizontalPadding = itemHorizontalGutter,
                            )
                        }
                    }

                    item(span = { GridItemSpan(spanCount) }, key = "spotify_filter_pills") {
                        SpotifyFilterPillRow(
                            selected = activeFilter,
                            showFoldersChip = hasFoldersHere || activeFilter == SpotifyFilter.FOLDERS,
                            onSelect = { activeFilter = it },
                            horizontalPadding = itemHorizontalGutter,
                        )
                    }

                    if (loading) {
                        item(span = { GridItemSpan(spanCount) }, key = "spotify_loading") {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                    }
                    error?.let { message ->
                        item(span = { GridItemSpan(spanCount) }, key = "spotify_error") {
                            Text(
                                text = message,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = itemHorizontalGutter, vertical = 8.dp),
                            )
                        }
                    }

                    if (!loading && displayedItems.isEmpty() && error == null) {
                        item(span = { GridItemSpan(spanCount) }, key = "spotify_empty") {
                            Text(
                                text = stringResource(
                                    if (activeFolder != null && rawItems.isEmpty()) {
                                        R.string.spotify_folder_empty
                                    } else {
                                        R.string.spotify_filter_empty
                                    },
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = itemHorizontalGutter, vertical = 24.dp),
                            )
                        }
                    }

                    items(
                        items = displayedItems,
                        key = { entry -> entry.item.folderUri ?: entry.item.id },
                    ) { entry ->
                        val item = entry.item
                        val itemKey = item.folderUri ?: item.id
                        val isPinned = item.id != SpotifyLibrary.LIKED_ID && itemKey in pinnedItems
                        val folderCovers = item.folderUri?.let { folderCoversByUri[it] }.orEmpty()
                        val customCoverUrl = customCovers[SpotifyCustomCoverStore.compositeKey(currentAccount, itemKey)]
                        val onTap: () -> Unit = {
                            SpotifySnapshotCache.recordOpened(itemKey)
                            if (item.isFolder && !item.folderUri.isNullOrBlank()) {
                                searchOpen = false
                                searchQuery = ""
                                activeFilter = SpotifyFilter.ALL
                                folderStack = folderStack + item
                            } else {
                                onOpenPlaylist(item)
                            }
                        }
                        val onLongPress: () -> Unit = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            actionTarget = item
                        }
                        if (useGrid) {
                            SpotifyGridCard(
                                item = item,
                                folderBadgeName = entry.folderBadgeName,
                                folderCovers = folderCovers,
                                customCoverUrl = customCoverUrl,
                                isPinned = isPinned,
                                onClick = onTap,
                                onLongClick = onLongPress,
                            )
                        } else {
                            SpotifyListRow(
                                item = item,
                                folderBadgeName = entry.folderBadgeName,
                                folderCovers = folderCovers,
                                customCoverUrl = customCoverUrl,
                                isPinned = isPinned,
                                onClick = onTap,
                                onLongClick = onLongPress,
                            )
                        }
                    }
                }
            }
        }
    }

    if (cookie.isNotBlank() && onRefresh != null && pullState != null) {
        PullToRefresh(
            refreshing = refreshing,
            onRefresh = { onRefresh(activeFolderUri) },
            state = pullState,
            modifier = Modifier.fillMaxSize(),
            content = listContent,
        )
    } else {
        listContent()
    }

    if (showSyncSheet && cookie.isNotBlank()) {
        SpotifyLikedSyncSheet(
            state = syncState,
            autoSyncEnabled = autoSyncEnabled,
            wifiOnly = autoSyncWifiOnly,
            onDismiss = { showSyncSheet = false },
            onSyncNow = {
                SpotifyLikedSyncCoordinator.startSync(context) { _, _ ->
                    onSyncCompleted?.invoke()
                }
            },
            onCancel = { SpotifyLikedSyncCoordinator.cancelSync() },
            onOpenSynced = { browseId ->
                showSyncSheet = false
                onOpenSyncedPlaylist?.invoke(
                    browseId,
                    SpotifyLikedSyncStore.DEFAULT_PLAYLIST_TITLE,
                )
            },
            onReconnect = {
                showSyncSheet = false
                onOpenLogin()
            },
            onToggleAutoSync = { enabled ->
                AppSettings.setSpotifyLikedSyncAutoEnabled(enabled)
                SpotifyLikedSyncWorker.schedule(context, enabled, autoSyncWifiOnly)
            },
            onToggleWifiOnly = { wifi ->
                AppSettings.setSpotifyLikedSyncWifiOnly(wifi)
                if (autoSyncEnabled) {
                    SpotifyLikedSyncWorker.schedule(context, true, wifi)
                }
            },
        )
    }

    actionTarget?.let { target ->
        val itemKey = target.folderUri ?: target.id
        val isLiked = target.id == SpotifyLibrary.LIKED_ID
        val isPinned = !isLiked && itemKey in pinnedItems
        val customCoverUrl = customCovers[SpotifyCustomCoverStore.compositeKey(currentAccount, itemKey)]
        val folderCovers = target.folderUri?.let { folderCoversByUri[it] }.orEmpty()
        SpotifyItemActionsSheet(
            item = target,
            folderCovers = folderCovers,
            customCoverUrl = customCoverUrl,
            isLiked = isLiked,
            isPinned = isPinned,
            onDismiss = { actionTarget = null },
            onOpenSync = if (isLiked) {
                {
                    actionTarget = null
                    showSyncSheet = true
                }
            } else null,
            onTogglePin = if (!isLiked) {
                {
                    actionTarget = null
                    AppSettings.toggleSpotifyPinnedItem(itemKey)
                }
            } else null,
            onChangeCover = {
                actionTarget = null
                LocalMusicDialogRequests.openSpotifyArtwork(
                    accountKey = currentAccount,
                    itemKey = itemKey,
                    title = target.name,
                    subtitle = target.owner.orEmpty(),
                    currentCoverUrl = customCoverUrl ?: if (target.isFolder) folderCovers.firstOrNull() else target.imageUrl,
                    detailBrowseId = if (target.isFolder) null else SPOTIFY_PAGE_PREFIX + target.id,
                )
            },
            onResetCover = if (customCoverUrl != null) {
                {
                    actionTarget = null
                    scope.launch {
                        SpotifyCustomCoverStore.setCover(context, currentAccount, itemKey, null)
                        onNotice?.invoke(context.getString(R.string.artwork_reset_done))
                    }
                }
            } else null,
        )
    }
}

@Composable
private fun SpotifySearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    horizontalPadding: Dp = PAGE_GUTTER,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onBackground.copy(alpha = 0.16f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = BitChordIcons.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.spotify_search_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onBackground,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                Icon(
                    imageVector = SfIcons.Close,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onClear),
                )
            }
        }
    }
}

@Composable
private fun SpotifyFilterPillRow(
    selected: SpotifyFilter,
    showFoldersChip: Boolean,
    onSelect: (SpotifyFilter) -> Unit,
    horizontalPadding: Dp = PAGE_GUTTER,
) {
    val chips = remember(showFoldersChip) {
        buildList {
            add(SpotifyFilter.ALL)
            add(SpotifyFilter.PLAYLISTS)
            if (showFoldersChip) add(SpotifyFilter.FOLDERS)
            add(SpotifyFilter.BY_YOU)
            add(SpotifyFilter.BY_SPOTIFY)
        }
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(chips, key = { it.name }) { chip ->
            val isSelected = chip == selected
            val label = when (chip) {
                SpotifyFilter.ALL -> stringResource(R.string.spotify_filter_all)
                SpotifyFilter.PLAYLISTS -> stringResource(R.string.spotify_filter_playlists)
                SpotifyFilter.FOLDERS -> stringResource(R.string.spotify_filter_folders)
                SpotifyFilter.BY_YOU -> stringResource(R.string.spotify_filter_by_you)
                SpotifyFilter.BY_SPOTIFY -> stringResource(R.string.spotify_filter_by_spotify)
            }
            // High-contrast lavender/primary pill matching ReChord's Home FLOW chips.
            Surface(
                shape = CircleShape,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                } else {
                    MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f)
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.90f)
                    } else {
                        MaterialTheme.colorScheme.onBackground.copy(alpha = 0.16f)
                    },
                ),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { onSelect(if (isSelected) SpotifyFilter.ALL else chip) },
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun FolderArtwork(
    covers: List<String>,
    cornerRadius: Dp,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    customCoverUrl: String? = null,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center,
    ) {
        when {
            !customCoverUrl.isNullOrBlank() -> {
                AsyncImage(
                    model = rememberCompactArtworkRequest(customCoverUrl, ROW_ART_PX * 2),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                FolderCornerBadge(Modifier.align(Alignment.BottomEnd))
            }
            covers.isEmpty() -> {
                Icon(
                    imageVector = Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(iconSize),
                )
            }
            covers.size == 1 -> {
                AsyncImage(
                    model = rememberCompactArtworkRequest(covers[0], ROW_ART_PX * 2),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                FolderCornerBadge(Modifier.align(Alignment.BottomEnd))
            }
            else -> {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        CollageTile(covers.getOrNull(0), Modifier.weight(1f).fillMaxSize())
                        CollageTile(covers.getOrNull(1), Modifier.weight(1f).fillMaxSize())
                    }
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        CollageTile(covers.getOrNull(2), Modifier.weight(1f).fillMaxSize())
                        CollageTile(covers.getOrNull(3), Modifier.weight(1f).fillMaxSize())
                    }
                }
                FolderCornerBadge(Modifier.align(Alignment.BottomEnd))
            }
        }
    }
}

@Composable
private fun CollageTile(url: String?, modifier: Modifier) {
    if (!url.isNullOrBlank()) {
        AsyncImage(
            model = rememberCompactArtworkRequest(url, ROW_ART_PX),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(modifier.background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.06f)))
    }
}

@Composable
private fun FolderCornerBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(4.dp)
            .size(18.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.80f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Folder,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(11.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpotifyListRow(
    item: SpotifyPlaylist,
    folderBadgeName: String?,
    folderCovers: List<String>,
    customCoverUrl: String?,
    isPinned: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val baseSubtitle = if (item.isFolder) {
        item.itemCount?.let { stringResource(R.string.spotify_folder_item_count, it) }
            ?: stringResource(R.string.spotify_folder_label)
    } else {
        item.owner.orEmpty()
    }
    val subtitle = if (!folderBadgeName.isNullOrBlank()) {
        stringResource(R.string.spotify_search_in_folder, folderBadgeName)
    } else {
        baseSubtitle
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = PAGE_GUTTER, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (item.isFolder) {
            FolderArtwork(
                covers = folderCovers,
                cornerRadius = 8.dp,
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
                    .clip(RoundedCornerShape(8.dp)),
            )
        }
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isPinned) {
                    Icon(
                        imageVector = BitChordIcons.Pin,
                        contentDescription = stringResource(R.string.spotify_pin_item),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (item.isFolder) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpotifyGridCard(
    item: SpotifyPlaylist,
    folderBadgeName: String?,
    folderCovers: List<String>,
    customCoverUrl: String?,
    isPinned: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val baseSubtitle = if (item.isFolder) {
        item.itemCount?.let { stringResource(R.string.spotify_folder_item_count, it) }
            ?: stringResource(R.string.spotify_folder_label)
    } else {
        item.owner.orEmpty()
    }
    val subtitle = if (!folderBadgeName.isNullOrBlank()) {
        stringResource(R.string.spotify_search_in_folder, folderBadgeName)
    } else {
        baseSubtitle
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
            if (item.isFolder) {
                FolderArtwork(
                    covers = folderCovers,
                    cornerRadius = 12.dp,
                    iconSize = 44.dp,
                    customCoverUrl = customCoverUrl,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                AsyncImage(
                    model = rememberCompactArtworkRequest(customCoverUrl ?: item.imageUrl, ROW_ART_PX * 2),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp)),
                )
            }
            if (isPinned) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.82f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = BitChordIcons.Pin,
                        contentDescription = stringResource(R.string.spotify_pin_item),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = item.name,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpotifyLikedSyncSheet(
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
private fun SpotifyItemActionsSheet(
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
