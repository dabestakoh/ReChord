package com.music.bitchord.ui.screens.integrations

import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.bitchord.R
import com.music.bitchord.auth.QobuzAuth
import com.music.bitchord.data.settings.LibraryViewType
import com.music.bitchord.data.sources.qobuz.QobuzCustomCoverStore
import com.music.bitchord.data.sources.qobuz.QobuzFavoritesSyncCoordinator
import com.music.bitchord.data.sources.qobuz.QobuzFavoritesSyncWorker
import com.music.bitchord.data.sources.qobuz.QobuzFilter
import com.music.bitchord.data.sources.qobuz.QobuzLibraryItem
import com.music.bitchord.data.sources.qobuz.QobuzLibraryPrefs
import com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache
import com.music.bitchord.data.sources.qobuz.QobuzSort
import com.music.bitchord.data.sources.qobuz.applyQobuzFilterAndSort
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.qobuz_logo
import com.music.bitchord.ui.components.LIBRARY_GRID_SPACING
import com.music.bitchord.ui.components.PAGE_GUTTER
import com.music.bitchord.ui.components.PullToRefresh
import com.music.bitchord.ui.components.glass.IosSwitch
import com.music.bitchord.ui.components.glass.ReChordGlassButton
import com.music.bitchord.ui.components.glass.ReChordGlassDropdownMenu
import com.music.bitchord.ui.components.glass.ReChordGlassModalBottomSheet
import com.music.bitchord.ui.components.glass.ReChordGlassTextField
import com.music.bitchord.ui.components.glass.ReChordPrimaryButton
import com.music.bitchord.ui.components.libraryGrid
import com.music.bitchord.ui.icons.BitChordIcons
import com.music.bitchord.ui.icons.SfIcons
import com.music.bitchord.ui.icons.rounded.Sort
import com.music.bitchord.ui.screens.local.LocalMusicDialogRequests
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QobuzLibraryScreen(
    onOpenItem: (QobuzLibraryItem) -> Unit,
    onOpenSyncedPlaylist: (browseId: String, title: String) -> Unit,
    onSyncCompleted: () -> Unit,
    onCoverReset: (browseId: String, fallbackUrl: String?) -> Unit,
    onNotice: (String) -> Unit,
    onOpenLogin: () -> Unit,
    refreshing: Boolean,
    onRefresh: (() -> Unit)?,
    pullState: PullToRefreshState?,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    val accountState by QobuzAuth.state.collectAsStateWithLifecycle()
    val menuState by QobuzSnapshotCache.menuState.collectAsStateWithLifecycle()
    val recentOpenedAt by QobuzSnapshotCache.recentOpenedAt.collectAsStateWithLifecycle()
    val syncState by QobuzFavoritesSyncCoordinator.state.collectAsStateWithLifecycle()
    val customCovers by QobuzCustomCoverStore.covers.collectAsStateWithLifecycle()

    val viewType by QobuzLibraryPrefs.viewType.collectAsStateWithLifecycle()
    val sortMode by QobuzLibraryPrefs.sort.collectAsStateWithLifecycle()
    val pinnedItems by QobuzLibraryPrefs.pinnedItems.collectAsStateWithLifecycle()
    val autoSyncEnabled by QobuzLibraryPrefs.autoSyncEnabled.collectAsStateWithLifecycle()
    val wifiOnly by QobuzLibraryPrefs.wifiOnly.collectAsStateWithLifecycle()

    var activeFilter by rememberSaveable { mutableStateOf(QobuzFilter.ALL) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var showSyncSheet by remember { mutableStateOf(false) }
    var actionTarget by remember { mutableStateOf<QobuzLibraryItem?>(null) }

    val currentAccount = remember(accountState.isSignedIn, accountState.userId, accountState.authRevision) {
        QobuzSnapshotCache.currentAccountKey()
    }

    LaunchedEffect(accountState.isSignedIn, accountState.userId, accountState.authRevision) {
        QobuzLibraryPrefs.ensureHydrated(context)
        QobuzCustomCoverStore.ensureHydrated(context)
        if (accountState.isSignedIn) {
            QobuzSnapshotCache.ensureMenuLoaded(context, forceRefresh = false)
            QobuzFavoritesSyncCoordinator.hydrateForCurrentAccount(context)
        }
    }

    val rawItems = if (accountState.isSignedIn && menuState.accountKey == currentAccount) {
        menuState.items
    } else {
        emptyList()
    }
    val loading = accountState.isSignedIn && menuState.loading && rawItems.isEmpty()
    val error = if (accountState.isSignedIn) menuState.error else null

    val displayedItems = remember(
        rawItems,
        activeFilter,
        sortMode,
        recentOpenedAt,
        pinnedItems,
        searchOpen,
        searchQuery,
    ) {
        applyQobuzFilterAndSort(
            items = rawItems,
            filter = activeFilter,
            sort = sortMode,
            recentOpenedAtMs = recentOpenedAt,
            pinnedKeys = pinnedItems,
            searchQuery = if (searchOpen) searchQuery else "",
        )
    }

    val isGrid = viewType == LibraryViewType.GRID
    val layoutDirection = LocalLayoutDirection.current

    val listContent: @Composable () -> Unit = {
        BoxWithConstraints(modifier.fillMaxSize()) {
            val grid = libraryGrid(maxWidth - PAGE_GUTTER * 2)
            val useGrid = isGrid && accountState.isSignedIn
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
                item(span = { GridItemSpan(spanCount) }, key = "qobuz_header") {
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
                        Icon(
                            painter = painterResource(Res.drawable.qobuz_logo),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.qobuz),
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )

                        if (accountState.isSignedIn) {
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
                                            contentDescription = stringResource(R.string.qobuz_favorites_sync_title),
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
                                    contentDescription = stringResource(R.string.qobuz_search_placeholder),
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
                                        contentDescription = stringResource(R.string.qobuz_sort_custom),
                                        tint = MaterialTheme.colorScheme.onBackground,
                                    )
                                }
                                ReChordGlassDropdownMenu(
                                    expanded = sortMenuExpanded,
                                    onDismissRequest = { sortMenuExpanded = false },
                                ) {
                                    QobuzSort.entries.forEach { option ->
                                        val label = when (option) {
                                            QobuzSort.QOBUZ_ORDER -> stringResource(R.string.qobuz_sort_custom)
                                            QobuzSort.ALPHABETICAL -> stringResource(R.string.qobuz_sort_alphabetical)
                                            QobuzSort.RECENT -> stringResource(R.string.qobuz_sort_recent)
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
                                                QobuzLibraryPrefs.setSort(context, option)
                                            },
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = {
                                    val next = if (isGrid) LibraryViewType.LIST else LibraryViewType.GRID
                                    QobuzLibraryPrefs.setViewType(context, next)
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

                if (!accountState.isSignedIn) {
                    item(span = { GridItemSpan(spanCount) }, key = "qobuz_signed_out") {
                        Column(Modifier.padding(horizontal = PAGE_GUTTER, vertical = 12.dp)) {
                            Text(
                                text = stringResource(R.string.qobuz_connect_subtitle),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(16.dp))
                            ReChordPrimaryButton(
                                text = stringResource(R.string.qobuz_sign_in),
                                onClick = onOpenLogin,
                            )
                        }
                    }
                } else {
                    if (searchOpen) {
                        item(span = { GridItemSpan(spanCount) }, key = "qobuz_search_bar") {
                            ReChordGlassTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = stringResource(R.string.qobuz_search_placeholder),
                                singleLine = true,
                                trailingIcon = if (searchQuery.isNotEmpty()) {
                                    {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(
                                                imageVector = SfIcons.Close,
                                                contentDescription = stringResource(R.string.clear),
                                            )
                                        }
                                    }
                                } else {
                                    null
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = itemHorizontalGutter, vertical = 6.dp),
                            )
                        }
                    }

                    item(span = { GridItemSpan(spanCount) }, key = "qobuz_filter_pills") {
                        QobuzFilterPillRow(
                            selected = activeFilter,
                            onSelect = { activeFilter = it },
                            horizontalPadding = itemHorizontalGutter,
                        )
                    }

                    if (loading) {
                        item(span = { GridItemSpan(spanCount) }, key = "qobuz_loading") {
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
                        item(span = { GridItemSpan(spanCount) }, key = "qobuz_error") {
                            Text(
                                text = message,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = itemHorizontalGutter, vertical = 8.dp),
                            )
                        }
                    }

                    if (!loading && displayedItems.isEmpty() && error == null) {
                        item(span = { GridItemSpan(spanCount) }, key = "qobuz_empty") {
                            Text(
                                text = stringResource(R.string.qobuz_filter_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = itemHorizontalGutter, vertical = 24.dp),
                            )
                        }
                    }

                    items(
                        items = displayedItems,
                        key = { "${it.kind.name}:${it.id}" },
                    ) { item ->
                        val isPinned = !item.isFavoriteTracks && item.id in pinnedItems
                        val customCoverUrl = customCovers[QobuzCustomCoverStore.compositeKey(currentAccount, item.id)]
                        val onTap: () -> Unit = {
                            QobuzSnapshotCache.recordOpened(context, item.id)
                            onOpenItem(item)
                        }
                        val onLongPress: () -> Unit = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            actionTarget = item
                        }
                        if (useGrid) {
                            QobuzGridCard(
                                item = item,
                                customCoverUrl = customCoverUrl,
                                isPinned = isPinned,
                                onClick = onTap,
                                onLongClick = onLongPress,
                            )
                        } else {
                            QobuzListRow(
                                item = item,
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

    if (accountState.isSignedIn && onRefresh != null && pullState != null) {
        PullToRefresh(
            refreshing = refreshing,
            onRefresh = onRefresh,
            state = pullState,
            modifier = Modifier.fillMaxSize(),
            content = listContent,
        )
    } else {
        listContent()
    }

    if (showSyncSheet && accountState.isSignedIn) {
        QobuzFavoritesSyncSheet(
            syncState = syncState,
            autoSyncEnabled = autoSyncEnabled,
            wifiOnly = wifiOnly,
            onToggleAutoSync = { enabled ->
                QobuzLibraryPrefs.setAutoSyncEnabled(context, enabled)
                QobuzFavoritesSyncWorker.syncSchedule(context)
            },
            onToggleWifiOnly = { onlyWifi ->
                QobuzLibraryPrefs.setWifiOnly(context, onlyWifi)
                QobuzFavoritesSyncWorker.syncSchedule(context)
            },
            onSyncNow = {
                QobuzFavoritesSyncCoordinator.startSync(context) { _, _ ->
                    onSyncCompleted()
                }
            },
            onOpenSyncedPlaylist = { browseId ->
                showSyncSheet = false
                onOpenSyncedPlaylist(browseId, context.getString(R.string.qobuz_favorites_playlist_title))
            },
            onReconnect = {
                showSyncSheet = false
                onOpenLogin()
            },
            onDismiss = { showSyncSheet = false },
        )
    }

    actionTarget?.let { target ->
        val isPinned = !target.isFavoriteTracks && target.id in pinnedItems
        val hasCustomCover = customCovers.containsKey(QobuzCustomCoverStore.compositeKey(currentAccount, target.id))
        QobuzItemActionSheet(
            item = target,
            isPinned = isPinned,
            hasCustomCover = hasCustomCover,
            onTogglePin = {
                QobuzLibraryPrefs.togglePinned(context, target.id)
                actionTarget = null
            },
            onChangeCover = {
                actionTarget = null
                LocalMusicDialogRequests.openQobuzArtwork(
                    accountKey = currentAccount,
                    itemKey = target.id,
                    title = target.name,
                    subtitle = target.subtitle ?: context.getString(R.string.qobuz),
                    currentCoverUrl = customCovers[QobuzCustomCoverStore.compositeKey(currentAccount, target.id)]
                        ?: target.imageUrl,
                    detailBrowseId = QobuzSnapshotCache.browseIdFor(target),
                )
            },
            onResetCover = {
                actionTarget = null
                scope.launch {
                    QobuzCustomCoverStore.setCover(context, currentAccount, target.id, null)
                    onCoverReset(QobuzSnapshotCache.browseIdFor(target), target.imageUrl)
                    onNotice(context.getString(R.string.artwork_reset_done))
                }
            },
            onDismiss = { actionTarget = null },
        )
    }
}

@Composable
private fun QobuzFilterPillRow(
    selected: QobuzFilter,
    onSelect: (QobuzFilter) -> Unit,
    horizontalPadding: Dp,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = horizontalPadding, vertical = 6.dp),
    ) {
        QobuzFilter.entries.forEach { filter ->
            val label = when (filter) {
                QobuzFilter.ALL -> stringResource(R.string.qobuz_filter_all)
                QobuzFilter.PLAYLISTS -> stringResource(R.string.qobuz_filter_playlists)
                QobuzFilter.ALBUMS -> stringResource(R.string.qobuz_filter_albums)
                QobuzFilter.BY_YOU -> stringResource(R.string.qobuz_filter_by_you)
                QobuzFilter.FOLLOWED -> stringResource(R.string.qobuz_filter_followed)
            }
            val isSelected = filter == selected
            val bg = if (isSelected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            } else {
                MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f)
            }
            val border = if (isSelected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
            } else {
                MaterialTheme.colorScheme.onBackground.copy(alpha = 0.14f)
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(bg)
                    .border(1.dp, border, CircleShape)
                    .clickable { onSelect(filter) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QobuzGridCard(
    item: QobuzLibraryItem,
    customCoverUrl: String?,
    isPinned: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val cover = customCoverUrl ?: item.imageUrl
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            QobuzArtworkTile(item = item, coverUrl = cover, modifier = Modifier.fillMaxSize())
            if (isPinned) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(4.dp),
                ) {
                    Icon(
                        imageVector = BitChordIcons.Pin,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (item.isFavoriteTracks) stringResource(R.string.qobuz_favorites_playlist_title) else item.name,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val sub = buildQobuzItemSubtitle(item)
        if (!sub.isNullOrBlank()) {
            Text(
                text = sub,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QobuzListRow(
    item: QobuzLibraryItem,
    customCoverUrl: String?,
    isPinned: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val cover = customCoverUrl ?: item.imageUrl
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = PAGE_GUTTER, vertical = 8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            QobuzArtworkTile(item = item, coverUrl = cover, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isPinned) {
                    Icon(
                        imageVector = BitChordIcons.Pin,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .size(14.dp)
                            .padding(end = 4.dp),
                    )
                }
                Text(
                    text = if (item.isFavoriteTracks) stringResource(R.string.qobuz_favorites_playlist_title) else item.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val sub = buildQobuzItemSubtitle(item)
            if (!sub.isNullOrBlank()) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun QobuzArtworkTile(
    item: QobuzLibraryItem,
    coverUrl: String?,
    modifier: Modifier = Modifier,
) {
    if (!coverUrl.isNullOrBlank()) {
        AsyncImage(
            model = coverUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else if (item.isFavoriteTracks) {
        Box(
            modifier = modifier.background(
                Brush.linearGradient(
                    listOf(Color(0xFF1F6FEB), Color(0xFF79C0FF)),
                ),
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = SfIcons.HeartFill,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(36.dp),
            )
        }
    } else {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = SfIcons.Album,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
private fun buildQobuzItemSubtitle(item: QobuzLibraryItem): String? {
    if (item.isFavoriteTracks) return stringResource(R.string.qobuz_favorite_tracks_subtitle)
    val parts = buildList {
        if (item.isAlbum) add(stringResource(R.string.album))
        item.subtitle?.takeIf { it.isNotBlank() }?.let(::add)
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QobuzItemActionSheet(
    item: QobuzLibraryItem,
    isPinned: Boolean,
    hasCustomCover: Boolean,
    onTogglePin: () -> Unit,
    onChangeCover: () -> Unit,
    onResetCover: () -> Unit,
    onDismiss: () -> Unit,
) {
    ReChordGlassModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text(
                text = if (item.isFavoriteTracks) stringResource(R.string.qobuz_favorites_playlist_title) else item.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(12.dp))
            if (!item.isFavoriteTracks) {
                QobuzSheetActionRow(
                    label = stringResource(if (isPinned) R.string.qobuz_unpin else R.string.qobuz_pin),
                    onClick = onTogglePin,
                )
            }
            QobuzSheetActionRow(
                label = stringResource(R.string.change_cover),
                onClick = onChangeCover,
            )
            if (hasCustomCover) {
                QobuzSheetActionRow(
                    label = stringResource(R.string.reset_cover),
                    onClick = onResetCover,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun QobuzSheetActionRow(
    label: String,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QobuzFavoritesSyncSheet(
    syncState: QobuzFavoritesSyncCoordinator.SyncUiState,
    autoSyncEnabled: Boolean,
    wifiOnly: Boolean,
    onToggleAutoSync: (Boolean) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onOpenSyncedPlaylist: (String) -> Unit,
    onReconnect: () -> Unit,
    onDismiss: () -> Unit,
) {
    ReChordGlassModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text(
                text = stringResource(R.string.qobuz_favorites_sync_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.qobuz_favorites_sync_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))

            val statusText = when (val phase = syncState.phase) {
                is QobuzFavoritesSyncCoordinator.SyncPhase.Fetching ->
                    stringResource(R.string.qobuz_favorites_sync_fetching)
                is QobuzFavoritesSyncCoordinator.SyncPhase.Matching ->
                    stringResource(R.string.qobuz_favorites_sync_matching, phase.done, phase.total)
                is QobuzFavoritesSyncCoordinator.SyncPhase.Syncing ->
                    stringResource(R.string.qobuz_favorites_sync_saving, phase.done, phase.total)
                QobuzFavoritesSyncCoordinator.SyncPhase.Idle -> {
                    if (syncState.lastSyncedAtMs > 0L) {
                        val rel = DateUtils.getRelativeTimeSpanString(syncState.lastSyncedAtMs).toString()
                        stringResource(R.string.qobuz_favorites_sync_last_synced, rel)
                    } else {
                        null
                    }
                }
            }
            if (!statusText.isNullOrBlank()) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(8.dp))
            }

            syncState.error?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(8.dp))
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (syncState.authExpired) {
                    ReChordPrimaryButton(
                        text = stringResource(R.string.qobuz_sign_in),
                        onClick = onReconnect,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    ReChordPrimaryButton(
                        text = stringResource(R.string.qobuz_favorites_sync_now),
                        onClick = onSyncNow,
                        enabled = !syncState.isRunning,
                        modifier = Modifier.weight(1f),
                    )
                }
                syncState.linkedBrowseId?.let { browseId ->
                    ReChordGlassButton(
                        text = stringResource(R.string.qobuz_favorites_open_playlist),
                        onClick = { onOpenSyncedPlaylist(browseId) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.qobuz_favorites_auto_sync),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.qobuz_favorites_auto_sync_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IosSwitch(
                    checked = autoSyncEnabled,
                    onCheckedChange = onToggleAutoSync,
                )
            }

            if (autoSyncEnabled) {
                Spacer(Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.qobuz_favorites_wifi_only),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IosSwitch(
                        checked = wifiOnly,
                        onCheckedChange = onToggleWifiOnly,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
