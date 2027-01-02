package com.music.bitchord.ui.app

import android.content.Intent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import com.music.bitchord.ui.icons.rounded.CloudOff
import com.music.bitchord.ui.icons.rounded.History
import com.music.bitchord.ui.icons.rounded.IosShare
import com.music.bitchord.ui.icons.rounded.LibraryMusic
import com.music.bitchord.ui.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import com.music.bitchord.ui.icons.rounded.Reorder
import com.music.bitchord.ui.icons.rounded.Sort
import com.music.bitchord.ui.icons.rounded.Upgrade
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import com.music.bitchord.ui.components.glass.ReChordChromeMode
import com.music.bitchord.ui.components.glass.resolveReChordChromeMode
import com.music.bitchord.ui.components.glass.resolveSideBySideChrome
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.session.MediaController
import com.music.bitchord.R
import com.music.bitchord.data.AppUpdateChecker
import com.music.bitchord.data.local.LocalAlphabet
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.listentogether.ServerConnectionState
import com.music.bitchord.data.model.Account
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.DetailPage
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.MoodGenre
import com.music.bitchord.data.model.UiState
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.SongSort
import com.music.bitchord.playback.PlayerReads
import com.music.bitchord.sharedui.resources.Res as SharedRes
import com.music.bitchord.sharedui.resources.search_addons_hint
import com.music.bitchord.sharedui.resources.search_hint
import com.music.bitchord.sharedui.resources.search_library_hint
import com.music.bitchord.ui.MainViewModel
import com.music.bitchord.ui.SearchSource
import com.music.bitchord.ui.components.chrome.BottomFadeScrim
import com.music.bitchord.extension.ExtensionPages
import com.music.bitchord.ui.extension.ExtensionSlot
import com.rechord.extension.UiSlot
import com.music.bitchord.ui.components.chrome.BottomTab
import com.music.bitchord.ui.components.dialogs.BrowseTarget
import com.music.bitchord.ui.components.FLOATING_BAR_MAX_WIDTH
import com.music.bitchord.ui.components.chrome.FloatingBarsTapGuard
import com.music.bitchord.ui.components.chrome.FloatingBottomBar
import com.music.bitchord.ui.components.chrome.FrostedTopBar
import com.music.bitchord.ui.components.chrome.GlassNavBar
import com.music.bitchord.ui.components.chrome.LANDSCAPE_RAIL_WIDTH
import com.music.bitchord.ui.components.chrome.LandscapeNavRail
import com.music.bitchord.ui.components.chrome.MiniPlayer
import com.music.bitchord.ui.components.chrome.NAV_BAR_LIFT
import com.music.bitchord.ui.components.QueueActionNoticeHost
import com.music.bitchord.ui.components.SearchField
import com.music.bitchord.ui.components.chrome.TopBarAccountButton
import com.music.bitchord.ui.components.chrome.TopBarMiniPlayer
import com.music.bitchord.ui.components.dialogs.TopBarDownloadButton
import com.music.bitchord.ui.components.chrome.TopFadeBlur
import com.music.bitchord.ui.components.chrome.floatingBarInsets
import com.music.bitchord.ui.components.chrome.horizontalSafeInsets
import com.music.bitchord.ui.components.chrome.topBarContentPadding
import com.music.bitchord.ui.components.menuAnchor
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics
import com.music.bitchord.ui.icons.BitChordIcons
import com.music.bitchord.ui.navigation.AppRoute
import com.music.bitchord.ui.player.controls.PlayerDock
import com.music.bitchord.ui.player.automix.rememberMiniAutoMixArtwork
import com.music.bitchord.ui.screens.detail.sortedForDetail
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BoxScope.AppTopChromeBar(
    shell: AppShellState,
    viewModel: MainViewModel,
    actions: AppPlaybackActions,
    player: PlayerReads,
    controller: MediaController?,
    windowWidth: Dp,
    windowHeight: Dp,
    nowPlayingLayout: NowPlayingLayout,
    activeDock: PlayerDock?,
    reducePlayerMotion: Boolean,
    route: AppRoute?,
    detail: DetailPage?,
    activeLocalPage: DetailPage?,
    detailActiveShelf: HomeShelf?,
    selectedMoodGenre: MoodGenre?,
    isDetailVisible: Boolean,
    isLocalDetail: Boolean,
    isLocalArtistDetail: Boolean,
    isReleaseDetail: Boolean,
    chromePageColor: Color,
    reduceDynamicBlur: Boolean,
    glassActive: Boolean,
    progressiveBlur: Boolean,
    localOnly: Boolean,
    signedIn: Boolean,
    account: Account?,
    tabs: List<BottomTab>,
    selectedBarIndex: Int,
    exploreLabel: String,
    scrolled: Boolean,
    replayScrolled: Boolean,
    detailScrolled: Boolean,
    isPullRefreshing: Boolean,
    currentPull: PullToRefreshState?,
    songSort: SongSort,
) {
    val updateNotice by viewModel.updateAvailable.collectAsStateWithLifecycle()
    val artistListState = detail
        ?.takeIf { isDetailVisible && (it.type == BrowseType.ARTIST || isLocalArtistDetail) }
        ?.let { shell.detailListStates.getOrPut(it.browseId) { LazyListState() } }
    val homeHeadingVisible = route == null && detail == null && shell.selectedTab == TAB_HOME
    val headerListState = artistListState ?: shell.homeListState.takeIf { homeHeadingVisible }
    val fadeStart = if (artistListState != null) TOP_FADE_START else 0f
    val fadeRamp = if (artistListState != null) TOP_FADE_RAMP else 1f
    val topFadeAlpha by remember(headerListState, fadeStart, fadeRamp) {
        derivedStateOf {
            val list = headerListState ?: return@derivedStateOf 1f
            if (list.firstVisibleItemIndex > 0) return@derivedStateOf 1f
            val header = list.layoutInfo.visibleItemsInfo
                .firstOrNull { it.index == 0 }?.size?.toFloat()
                ?: return@derivedStateOf 0f
            ((list.firstVisibleItemScrollOffset - header * fadeStart) /
                (header * fadeRamp)).coerceIn(0f, 1f)
        }
    }
    if (shouldShowTopChromeFade(shell.reorderTarget != null)) {
        if (reduceDynamicBlur || !glassActive || !progressiveBlur) {
            BottomFadeScrim(
                pageColor = chromePageColor,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .rotate(180f)
                    .graphicsLayer { alpha = topFadeAlpha },
            )
        } else {
            TopFadeBlur(
                hazeState = shell.hazeState,
                pageColor = chromePageColor,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer { alpha = topFadeAlpha },
            )
        }
    }

    if (shell.reorderTarget == null) {
        val chromeMode = resolveChromeMode(windowWidth, windowHeight)
        val railActive = chromeMode.usesLeftRail
        val awaitingPartyStart by ListenTogether.awaitingStart.collectAsStateWithLifecycle()
        val playPauseBusy by remember(player, awaitingPartyStart) {
            derivedStateOf { player.isLoading || awaitingPartyStart }
        }
        val partyControlsLocked by remember {
            ListenTogether.state.map { it.controlsLocked }.distinctUntilChanged()
        }.collectAsStateWithLifecycle(initialValue = remember { ListenTogether.state.value.controlsLocked })
        val controlsLocked = partyControlsLocked && !localOnly
        val miniArtwork = if (
            railActive && (nowPlayingLayout == NowPlayingLayout.DEFAULT || nowPlayingLayout == NowPlayingLayout.POSTER)
        ) {
            rememberMiniAutoMixArtwork(player.song, player.queue, player.queueIndex, dock = activeDock)
        } else {
            null
        }
        val onExpand: () -> Unit = if (reducePlayerMotion) {
            { shell.showNowPlaying = true }
        } else {
            shell.playerSheetMotion::open
        }
        val currentSong = player.song
        var lastTopMiniSong by remember { mutableStateOf(currentSong) }
        if (currentSong != null) lastTopMiniSong = currentSong
        val displayedTopSong = currentSong ?: lastTopMiniSong
        val title = resolveTopBarTitle(
            route = route,
            detail = detail,
            detailActiveShelf = detailActiveShelf,
            selectedMoodGenre = selectedMoodGenre,
            tabs = tabs,
            selectedBarIndex = selectedBarIndex,
            exploreLabel = exploreLabel,
        )
        FrostedTopBar(
            title = title,
            transparentBackdrop = true,
            artworkPageChrome = true,
            backButtonHazeState = shell.hazeState,
            trailingTitle = if (detail != null && detailActiveShelf != null) detail.title else null,
            scrolled = {
                when {
                    route == AppRoute.Replay -> replayScrolled
                    route == AppRoute.Explore -> selectedMoodGenre != null || scrolled
                    route == AppRoute.Radio -> scrolled
                    route != null -> true
                    detail != null && detailActiveShelf != null -> true
                    detail != null -> detailScrolled
                    selectedMoodGenre != null -> true
                    else -> scrolled || shell.selectedTab == TAB_SEARCH
                }
            },
            refreshing = isPullRefreshing,
            pullFraction = { currentPull?.distanceFraction ?: 0f },
            onBack = when {
                route != null || detail != null || selectedMoodGenre != null -> actions::goBack
                else -> null
            },
            modifier = Modifier.align(Alignment.TopCenter),
            leading = if (route == null && detail == null &&
                selectedMoodGenre == null && shell.selectedTab == TAB_HOME
            ) {
                {
                    Icon(
                        painter = painterResource(R.drawable.ic_logo),
                        contentDescription = "ReChord",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(26.dp),
                    )
                }
            } else null,
            accessory = if (
                shell.selectedTab == TAB_SEARCH && route == null && detail == null && selectedMoodGenre == null
            ) {
                { TopBarSearchAccessory(shell = shell, viewModel = viewModel, localOnly = localOnly) }
            } else null,
            centerContent = if (railActive) {
                {
                    displayedTopSong?.let { topSong ->
                        TopBarMiniPlayer(
                            song = topSong,
                            isPlaying = player.isPlaying,
                            isLoading = playPauseBusy,
                            animationsActive = !shell.showNowPlaying,
                            hazeState = shell.hazeState,
                            onPlayPause = actions::togglePlayPause,
                            onNext = { controller?.seekToNextMediaItem() },
                            onPrevious = { controller?.seekToPrevious() },
                            onExpand = onExpand,
                            controlsLocked = controlsLocked,
                            onBlockedControl = actions::showHostOnlyNotice,
                            dock = activeDock,
                            autoMixArtwork = miniArtwork,
                            position = player.position,
                            durationMs = player.durationMs,
                        )
                    }
                }
            } else null,
            centerVisible = railActive && currentSong != null,
            leadingRailWidth = if (railActive) LANDSCAPE_RAIL_WIDTH else 0.dp,
            actions = {
                AppTopBarActions(
                    shell = shell,
                    viewModel = viewModel,
                    actions = actions,
                    route = route,
                    detail = detail,
                    activeLocalPage = activeLocalPage,
                    detailActiveShelf = detailActiveShelf,
                    isLocalDetail = isLocalDetail,
                    isLocalArtistDetail = isLocalArtistDetail,
                    isReleaseDetail = isReleaseDetail,
                    localOnly = localOnly,
                    signedIn = signedIn,
                    account = account,
                    updateNotice = updateNotice,
                    songSort = songSort,
                )
            },
        )
    }
}

@Composable
private fun resolveTopBarTitle(
    route: AppRoute?,
    detail: DetailPage?,
    detailActiveShelf: HomeShelf?,
    selectedMoodGenre: MoodGenre?,
    tabs: List<BottomTab>,
    selectedBarIndex: Int,
    exploreLabel: String,
): String = when (route) {
    AppRoute.Spotify -> stringResource(R.string.spotify)
    AppRoute.Downloads -> stringResource(R.string.downloads)
    AppRoute.Explore -> selectedMoodGenre?.title ?: exploreLabel
    AppRoute.Radio -> stringResource(R.string.radio)
    AppRoute.Discord -> "Discord"
    AppRoute.History -> stringResource(R.string.history)
    is AppRoute.LibraryShowAll -> route.shelf.title
    is AppRoute.ArtistShelf -> route.shelf.title
    AppRoute.Moods -> stringResource(R.string.find_your_mood)
    AppRoute.AccountScrobbling -> stringResource(R.string.account_scrobbling)
    AppRoute.Sources -> stringResource(R.string.sources)
    AppRoute.ListenTogether -> stringResource(R.string.listen_together)
    AppRoute.WearOs -> stringResource(R.string.wear_os_page_title)
    AppRoute.TvCompanion -> stringResource(R.string.tv_companion_page_title)
    AppRoute.DriveBackup -> stringResource(R.string.drive_backup_title)
    AppRoute.DriveDevices -> stringResource(R.string.drive_devices_title)
    AppRoute.Equalizer -> stringResource(R.string.equalizer)
    AppRoute.Settings -> stringResource(R.string.settings)
    is AppRoute.SettingsSection -> stringResource(route.category.title)
    is AppRoute.SettingsChoice -> stringResource(route.choice.title)
    is AppRoute.LayoutAppearance -> stringResource(R.string.appearance)
    AppRoute.EqualizerPresets -> stringResource(R.string.equalizer_preset)
    AppRoute.Extensions -> stringResource(R.string.extensions)
    is AppRoute.ExtensionPage -> ExtensionPages.find(route.extensionId, route.pageId)?.title.orEmpty()
    AppRoute.Replay -> stringResource(R.string.replay)
    null -> when {
        detail != null && detailActiveShelf != null -> detailActiveShelf.title
        detail != null -> detail.title
        selectedMoodGenre != null -> selectedMoodGenre.title
        else -> tabs[selectedBarIndex].let {
            if (it.label == "Play") stringResource(R.string.listen_now) else it.label
        }
    }
}

@Composable
private fun TopBarSearchAccessory(
    shell: AppShellState,
    viewModel: MainViewModel,
    localOnly: Boolean,
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val searchSource by viewModel.searchSource.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(shell.searchFocusRequested) {
        if (shell.searchFocusRequested) {
            shell.searchFieldFocus.requestFocus()
            keyboard?.show()
            shell.searchFocusRequested = false
        }
    }
    SearchField(
        query = query,
        onQueryChange = viewModel::onQueryChange,
        onSubmit = viewModel::submitSearch,
        focusRequester = shell.searchFieldFocus,
        placeholder = org.jetbrains.compose.resources.stringResource(
            if (localOnly || searchSource == SearchSource.LIBRARY) {
                SharedRes.string.search_library_hint
            } else if (searchSource == SearchSource.ADDONS) {
                SharedRes.string.search_addons_hint
            } else {
                SharedRes.string.search_hint
            },
        ),
    )
}

/**
 * Single source of truth for top-bar button visibility. Profile stays visible
 * whenever fewer than 3 other action buttons occupy the pill.
 */
internal data class DetailTopBarFlags(
    val showSearch: Boolean = false,
    val showSort: Boolean = false,
    val showMore: Boolean = false,
    val showShare: Boolean = false,
    val showHistory: Boolean = false,
    val showLibraryViewToggle: Boolean = false,
    val showUpdate: Boolean = false,
) {
    val nonProfileActionCount: Int
        get() = (if (showSearch) 1 else 0) +
            (if (showSort) 1 else 0) +
            (if (showMore) 1 else 0) +
            (if (showShare) 1 else 0) +
            (if (showHistory) 1 else 0) +
            (if (showLibraryViewToggle) 1 else 0) +
            (if (showUpdate) 1 else 0)

    val showProfile: Boolean
        get() = nonProfileActionCount < 3
}

internal fun resolveDetailTopBarFlags(
    isLibraryShowAll: Boolean,
    libraryShowAllHasItems: Boolean,
    hasActiveArtistShelf: Boolean,
    activeArtistShelfHasItems: Boolean,
    isReleaseDetail: Boolean,
    isLocalDetail: Boolean,
    isLocalArtistDetail: Boolean,
    hasActiveLocalPage: Boolean,
    releaseHasSongs: Boolean,
    isOnlineArtistChannel: Boolean,
    showLibraryHistory: Boolean,
    showHomeUpdate: Boolean,
    isPlaylistDetail: Boolean = false,
    showLibraryViewToggle: Boolean = false,
): DetailTopBarFlags {
    if (isLibraryShowAll) {
        return DetailTopBarFlags(
            showSearch = libraryShowAllHasItems,
            showSort = libraryShowAllHasItems,
        )
    }
    if (hasActiveArtistShelf) {
        return DetailTopBarFlags(
            showSearch = activeArtistShelfHasItems,
            showSort = activeArtistShelfHasItems || isLocalArtistDetail,
        )
    }
    val showDetailActions = (isReleaseDetail || isLocalDetail || isLocalArtistDetail) && hasActiveLocalPage
    val threeSlotReleaseBar = (isReleaseDetail || isLocalArtistDetail) && hasActiveLocalPage
    return DetailTopBarFlags(
        showSearch = showDetailActions && releaseHasSongs,
        showSort = showDetailActions,
        showMore = (threeSlotReleaseBar && (releaseHasSongs || isPlaylistDetail)) || isOnlineArtistChannel,
        showShare = false,
        showHistory = showLibraryHistory,
        showLibraryViewToggle = showLibraryViewToggle,
        showUpdate = showHomeUpdate,
    )
}

@Composable
private fun AppTopBarActions(
    shell: AppShellState,
    viewModel: MainViewModel,
    actions: AppPlaybackActions,
    route: AppRoute?,
    detail: DetailPage?,
    activeLocalPage: DetailPage?,
    detailActiveShelf: HomeShelf?,
    isLocalDetail: Boolean,
    isLocalArtistDetail: Boolean,
    isReleaseDetail: Boolean,
    localOnly: Boolean,
    signedIn: Boolean,
    account: Account?,
    updateNotice: AppUpdateChecker.UpdateInfo?,
    songSort: SongSort,
) {
    val context = LocalContext.current
    val navigator = viewModel.navigator
    if (route == AppRoute.ListenTogether) {
        ListenTogetherPingIndicator()
    }
    val inSettings = route != null && AppRoute.Settings in navigator
    val libraryShelfRoute = route as? AppRoute.LibraryShowAll
    val liveLibraryShowAllItems = if (libraryShelfRoute != null) {
        val libraryState by viewModel.library.collectAsStateWithLifecycle()
        val liveShelf = (libraryState as? UiState.Success)?.data?.shelves
            ?.firstOrNull { it.title == libraryShelfRoute.shelf.title }
        when {
            liveShelf != null -> liveShelf.items
            libraryShelfRoute.shelf.title == YtMusicRepository.PLAYLISTS_SHELF && libraryState is UiState.Success ->
                emptyList()
            else -> libraryShelfRoute.shelf.items
        }
    } else {
        emptyList()
    }
    val releaseSongs = (activeLocalPage?.songs as? UiState.Success)?.data.orEmpty()
    val flags = resolveDetailTopBarFlags(
        isLibraryShowAll = libraryShelfRoute != null,
        libraryShowAllHasItems = liveLibraryShowAllItems.isNotEmpty(),
        hasActiveArtistShelf = detailActiveShelf != null,
        activeArtistShelfHasItems = detailActiveShelf?.items?.isNotEmpty() == true ||
            (detailActiveShelf?.moreBrowseId == com.music.bitchord.ui.screens.detail.ARTIST_ALL_SONGS_SHELF_ID && releaseSongs.isNotEmpty()),
        isReleaseDetail = isReleaseDetail,
        isLocalDetail = isLocalDetail,
        isLocalArtistDetail = isLocalArtistDetail,
        hasActiveLocalPage = activeLocalPage != null,
        releaseHasSongs = releaseSongs.isNotEmpty(),
        isOnlineArtistChannel = detail != null && !isLocalDetail && detail.type == BrowseType.ARTIST &&
            detailActiveShelf == null && detail.browseId.startsWith("UC"),
        showLibraryHistory = !localOnly && route == null && detail == null && shell.selectedTab == TAB_LIBRARY,
        showLibraryViewToggle = route == null && detail == null && shell.selectedTab == TAB_LIBRARY,
        showHomeUpdate = route == null && detail == null && shell.selectedTab == TAB_HOME && updateNotice != null,
        isPlaylistDetail = detail != null && detail.type == BrowseType.PLAYLIST && detail.songs !is UiState.Loading,
    )
    if (flags.showUpdate) {
        updateNotice?.let { update ->
            IconButton(onClick = { shell.showUpdateDialog = true }) {
                Icon(
                    Icons.Rounded.Upgrade,
                    contentDescription = stringResource(R.string.update_available, update.version),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
    if (!inSettings) {
        if (flags.showLibraryViewToggle) {
            val libraryViewType by AppSettings.libraryViewType.collectAsStateWithLifecycle()
            val isGrid = libraryViewType == com.music.bitchord.data.settings.LibraryViewType.GRID
            IconButton(
                onClick = {
                    val next = if (isGrid) com.music.bitchord.data.settings.LibraryViewType.LIST
                    else com.music.bitchord.data.settings.LibraryViewType.GRID
                    AppSettings.setLibraryViewType(next)
                },
            ) {
                Icon(
                    if (isGrid) BitChordIcons.ListView else BitChordIcons.GridView,
                    contentDescription = stringResource(
                        if (isGrid) R.string.switch_to_list_view else R.string.switch_to_grid_view,
                    ),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        if (flags.showHistory) {
            IconButton(
                onClick = {
                    navigator.push(AppRoute.History)
                    viewModel.loadHistory()
                },
            ) {
                Icon(
                    Icons.Rounded.History,
                    contentDescription = stringResource(R.string.listening_history),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        if (flags.showSearch) {
            IconButton(onClick = { shell.detailSearching = !shell.detailSearching }) {
                Icon(
                    if (shell.detailSearching) Icons.Rounded.Close else BitChordIcons.Search,
                    contentDescription = stringResource(
                        if (shell.detailSearching) R.string.close_search else R.string.search_this_list,
                    ),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        if (flags.showSort) {
            when {
                libraryShelfRoute != null -> {
                    IconButton(onClick = { shell.chromeModals.librarySortMenuOpen = true }) {
                        Icon(
                            Icons.Rounded.Sort,
                            contentDescription = stringResource(R.string.sort_library),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                detailActiveShelf != null -> {
                    IconButton(onClick = { shell.songSortMenuOpen = true }) {
                        Icon(
                            Icons.Rounded.Sort,
                            contentDescription = stringResource(R.string.sort_library),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                else -> {
                    val localHasSorts = if (isLocalDetail && activeLocalPage != null) {
                        val localMusicLayout by AppSettings.localMusicLayout.collectAsStateWithLifecycle()
                        val id = activeLocalPage.browseId
                        val isHub = id == "local:all" && localMusicLayout == com.music.bitchord.data.settings.LocalMusicLayout.HUB
                        val activeTab = com.music.bitchord.ui.screens.local.LocalFolderTab.fromCategoryBrowseId(id)
                            ?: shell.localFolderStates[id]?.tab
                            ?: com.music.bitchord.ui.screens.local.LocalFolderTab.SONGS
                        !isHub && activeTab.sortOptions.isNotEmpty()
                    } else {
                        true
                    }
                    IconButton(
                        onClick = { if (isLocalDetail) shell.folderMenuOpen = true else shell.songSortMenuOpen = true },
                    ) {
                        Icon(
                            if (localHasSorts) Icons.Rounded.Sort else Icons.Rounded.MoreVert,
                            contentDescription = stringResource(
                                if (!localHasSorts) R.string.more
                                else if (isLocalDetail) R.string.sort_music
                                else R.string.sort_songs,
                            ),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
        if (detail != null &&
            detail.type == BrowseType.PLAYLIST &&
            releaseSongs.size > 1 &&
            !shell.detailSearching &&
            shell.reorderTarget == null
        ) {
            val context = androidx.compose.ui.platform.LocalContext.current
            val userPlaylists by viewModel.playlists.collectAsStateWithLifecycle()
            val signedIn by viewModel.signedIn.collectAsStateWithLifecycle()
            val ownedPlaylist = userPlaylists.firstOrNull {
                it.browseId == detail.browseId || it.playlistId == detail.browseId
            }
            val importEditable = com.music.bitchord.data.spotify.LocalPlaylistStore.playlists.value
                .firstOrNull { it.browseId == detail.browseId }
            val reorderTarget = BrowseTarget(
                browseId = detail.browseId,
                title = detail.title,
                subtitle = detail.subtitle,
                thumbnailUrl = detail.thumbnailUrl,
                type = detail.type,
                songs = releaseSongs,
                fromCard = false,
                downloadId = actions.downloadIdFor(detail.browseId),
            )
            val reorderAction = buildBrowseReorderAction(
                playlist = ownedPlaylist,
                target = reorderTarget,
                importEditable = importEditable,
                signedIn = signedIn,
                detail = detail,
                context = context,
                shell = shell,
                viewModel = viewModel,
            )
            if (reorderAction != null) {
                IconButton(onClick = reorderAction) {
                    Icon(
                        Icons.Rounded.Reorder,
                        contentDescription = stringResource(R.string.reorder_songs),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        if (flags.showMore && detail != null) {
            val locale = LocalConfiguration.current.locales[0]
            IconButton(
                modifier = Modifier.menuAnchor(),
                onClick = {
                    val newestFirst = com.music.bitchord.data.playlist.isNewestFirstPlaylist(detail.browseId)
                    shell.openBrowseMenu(
                        BrowseTarget(
                            browseId = detail.browseId,
                            title = detail.title,
                            subtitle = detail.subtitle,
                            thumbnailUrl = detail.thumbnailUrl,
                            type = detail.type,
                            songs = releaseSongs.sortedForDetail(
                                sort = songSort,
                                alphabet = LocalAlphabet(locale, ignoreThe = false),
                                defaultDateOrderNewestFirst = newestFirst,
                            ).map { song ->
                                if (detail.type == BrowseType.ALBUM) {
                                    song.copy(albumName = song.albumName ?: detail.title)
                                } else {
                                    song
                                }
                            },
                            fromCard = false,
                            downloadId = actions.downloadIdFor(detail.browseId),
                        ),
                    )
                },
            ) {
                Icon(
                    Icons.Rounded.MoreHoriz,
                    contentDescription = stringResource(R.string.more),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        if (flags.showShare && detail != null) {
            IconButton(
                onClick = {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(
                            Intent.EXTRA_TEXT,
                            "https://music.youtube.com/channel/${detail.browseId}",
                        )
                    }
                    context.startActivity(Intent.createChooser(sendIntent, detail.title))
                },
            ) {
                Icon(
                    Icons.Rounded.IosShare,
                    contentDescription = stringResource(R.string.share),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        if (route != AppRoute.Downloads) {
            TopBarDownloadButton(onClick = { navigator.push(AppRoute.Downloads) })
        }
        if (flags.showProfile) {
            TopBarAccountButton(
                account = account,
                onClick = {
                    if (signedIn) {
                        viewModel.loadChannels()
                        shell.chromeModals.showAccountSelector = true
                    } else navigator.push(AppRoute.Settings)
                },
                onSwipeProfile = { forward -> viewModel.stepProfile(forward) },
            )
        }
    }
}

@Composable
private fun ListenTogetherPingIndicator() {
    val partyServerStatus by ListenTogether.serverConnectionState.collectAsStateWithLifecycle()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 8.dp),
    ) {
        when (val state = partyServerStatus) {
            is ServerConnectionState.CustomFallback -> {
                Icon(
                    Icons.Rounded.CloudOff,
                    contentDescription = stringResource(
                        R.string.listen_together_top_bar_fallback,
                        stringResource(R.string.listen_together_ping, state.latencyMs),
                    ),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.listen_together_ping, state.latencyMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                )
            }
            is ServerConnectionState.CustomOnline -> {
                Text(
                    text = stringResource(R.string.listen_together_ping, state.latencyMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
            is ServerConnectionState.DefaultOnline -> {
                Text(
                    text = stringResource(R.string.listen_together_ping, state.latencyMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
            ServerConnectionState.Checking -> {
                Text(
                    text = stringResource(R.string.listen_together_server_checking),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            ServerConnectionState.Offline -> {
                Text(
                    text = stringResource(R.string.listen_together_server_offline_dash),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun BoxScope.AppBottomChromeBars(
    shell: AppShellState,
    actions: AppPlaybackActions,
    player: PlayerReads,
    controller: MediaController?,
    windowWidth: Dp,
    windowHeight: Dp,
    chromePageColor: Color,
    glassActive: Boolean,
    nowPlayingLayout: NowPlayingLayout,
    activeDock: PlayerDock?,
    reducePlayerMotion: Boolean,
    localOnly: Boolean,
    tabs: List<BottomTab>,
    selectedBarIndex: Int,
    route: AppRoute?,
    detail: DetailPage?,
    selectedMoodGenre: MoodGenre?,
    currentListState: LazyListState,
) {
    val haptics = rememberHaptics()
    val scrollScope = rememberCoroutineScope()
    var scrollJob by remember { mutableStateOf<Job?>(null) }
    val onActiveTabTap: () -> Unit = fun() {
        if (route != null || detail != null || selectedMoodGenre != null) return
        if (shell.selectedTab == TAB_SEARCH) return
        haptics.play(Haptic.Select)
        scrollJob?.cancel()
        scrollJob = scrollScope.launch {
            if (shell.selectedTab == TAB_LIBRARY && shell.libraryStartPaneScrollState.value > 0) {
                launch {
                    shell.libraryStartPaneScrollState.animateScrollTo(
                        value = 0,
                        animationSpec = tween(SCROLL_TO_TOP_DURATION_MS, easing = FastOutSlowInEasing),
                    )
                }
            }
            currentListState.scrollToTopEased()
        }
    }

    val chromeMode = resolveChromeMode(windowWidth, windowHeight)
    if (chromeMode.usesLeftRail) {
        LaunchedEffect(Unit) {
            shell.floatingBarsHeight.intValue = 0
        }
        if (shell.reorderTarget == null) {
            LandscapeNavRail(
                tabs = tabs,
                selectedIndex = selectedBarIndex,
                onTabSelected = actions::onTabSelected,
                hazeState = shell.hazeState,
                onActiveTabTap = onActiveTabTap,
                modifier = Modifier.align(Alignment.CenterStart),
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(floatingBarInsets)
                .windowInsetsPadding(horizontalSafeInsets)
                .widthIn(max = 420.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Isolated {
                QueueActionNoticeHost(shell.queueNotice)
            }
        }
        return
    }

    val awaitingPartyStart by ListenTogether.awaitingStart.collectAsStateWithLifecycle()
    val playPauseBusy by remember(player, awaitingPartyStart) {
        derivedStateOf { player.isLoading || awaitingPartyStart }
    }
    val partyControlsLocked by remember {
        ListenTogether.state.map { it.controlsLocked }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember { ListenTogether.state.value.controlsLocked })
    val controlsLocked = partyControlsLocked && !localOnly
    BottomFadeScrim(
        withMiniPlayer = player.song != null,
        sideBySide = landscapeChrome(windowWidth, windowHeight),
        pageColor = chromePageColor,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .widthIn(max = bottomScrimMaxWidth(windowWidth, windowHeight)),
    )

    FloatingBarsTapGuard(
        barsHeight = { shell.floatingBarsHeight.intValue },
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .widthIn(max = bottomScrimMaxWidth(windowWidth, windowHeight)),
    )

    val miniArtwork = if (nowPlayingLayout == NowPlayingLayout.DEFAULT || nowPlayingLayout == NowPlayingLayout.POSTER) {
        rememberMiniAutoMixArtwork(player.song, player.queue, player.queueIndex, dock = activeDock)
    } else {
        null
    }
    val onExpand: () -> Unit = if (reducePlayerMotion) {
        { shell.showNowPlaying = true }
    } else {
        shell.playerSheetMotion::open
    }
    if (glassActive && !landscapeChrome(windowWidth, windowHeight)) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(horizontalSafeInsets)
                .widthIn(max = FLOATING_BAR_MAX_WIDTH)
                .fillMaxWidth()
                .onSizeChanged { shell.floatingBarsHeight.intValue = it.height },
        ) {
            Isolated {
                QueueActionNoticeHost(shell.queueNotice)
                ExtensionSlot(UiSlot.BOTTOM_BAR) {
                    GlassNavBar(
                        tabs = tabs,
                        selectedIndex = selectedBarIndex,
                        onTabSelected = actions::onTabSelected,
                        scrollConnection = shell.navBarScroll,
                        song = player.song,
                        isPlaying = player.isPlaying,
                        isLoading = playPauseBusy,
                        animationsActive = !shell.showNowPlaying,
                        onPlayPause = actions::togglePlayPause,
                        onNext = { controller?.seekToNextMediaItem() },
                        onPrevious = { controller?.seekToPrevious() },
                        onExpand = onExpand,
                        controlsLocked = controlsLocked,
                        onBlockedControl = actions::showHostOnlyNotice,
                        dock = activeDock,
                        pull = shell.playerSheetMotion.takeIf { !reducePlayerMotion },
                        modifier = Modifier.fillMaxWidth(),
                        onActiveTabTap = onActiveTabTap,
                        autoMixArtwork = miniArtwork,
                        position = player.position,
                        durationMs = player.durationMs,
                    )
                }
            }
        }
    } else {
        val sideBySideChrome = landscapeChrome(windowWidth, windowHeight) && player.song != null
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(horizontalSafeInsets)
                .widthIn(max = chromeMaxWidth(sideBySideChrome, windowWidth))
                .fillMaxWidth()
                .onSizeChanged { shell.floatingBarsHeight.intValue = it.height },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Isolated {
                QueueActionNoticeHost(shell.queueNotice)
                ExtensionSlot(UiSlot.BOTTOM_BAR) {
                    if (sideBySideChrome) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            FloatingBottomBar(
                                tabs = tabs,
                                selectedIndex = selectedBarIndex,
                                hazeState = shell.hazeState,
                                onTabSelected = actions::onTabSelected,
                                onActiveTabTap = onActiveTabTap,
                                modifier = Modifier.weight(if (tabs.size >= 5) 1.18f else 1.08f),
                            )
                            player.song?.let { song ->
                                MiniPlayer(
                                    song = song,
                                    isPlaying = player.isPlaying,
                                    isLoading = playPauseBusy,
                                    animationsActive = !shell.showNowPlaying,
                                    hazeState = shell.hazeState,
                                    onPlayPause = actions::togglePlayPause,
                                    onNext = { controller?.seekToNextMediaItem() },
                                    onPrevious = { controller?.seekToPrevious() },
                                    onExpand = onExpand,
                                    controlsLocked = controlsLocked,
                                    onBlockedControl = actions::showHostOnlyNotice,
                                    dock = activeDock,
                                    pull = shell.playerSheetMotion.takeIf { !reducePlayerMotion },
                                    modifier = Modifier
                                        .weight(if (tabs.size >= 5) 0.82f else 0.92f)
                                        .windowInsetsPadding(floatingBarInsets)
                                        .padding(bottom = NAV_BAR_LIFT),
                                    autoMixArtwork = miniArtwork,
                                    position = player.position,
                                    durationMs = player.durationMs,
                                )
                            }
                        }
                    } else {
                        player.song?.let { song ->
                            MiniPlayer(
                                song = song,
                                isPlaying = player.isPlaying,
                                isLoading = playPauseBusy,
                                animationsActive = !shell.showNowPlaying,
                                hazeState = shell.hazeState,
                                onPlayPause = actions::togglePlayPause,
                                onNext = { controller?.seekToNextMediaItem() },
                                onPrevious = { controller?.seekToPrevious() },
                                onExpand = onExpand,
                                controlsLocked = controlsLocked,
                                onBlockedControl = actions::showHostOnlyNotice,
                                dock = activeDock,
                                pull = shell.playerSheetMotion.takeIf { !reducePlayerMotion },
                                modifier = Modifier.fillMaxWidth(),
                                autoMixArtwork = miniArtwork,
                                position = player.position,
                                durationMs = player.durationMs,
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        FloatingBottomBar(
                            tabs = tabs,
                            selectedIndex = selectedBarIndex,
                            hazeState = shell.hazeState,
                            onTabSelected = actions::onTabSelected,
                            onActiveTabTap = onActiveTabTap,
                        )
                    }
                }
            }
        }
    }
}

internal fun buildBottomTabs(
    localOnly: Boolean,
    homeLabel: String,
    libraryLabel: String,
    localMusicLabel: String,
    searchLabel: String,
): List<BottomTab> = if (localOnly) {
    listOf(
        BottomTab(localMusicLabel, Icons.Rounded.LibraryMusic),
        BottomTab(libraryLabel, BitChordIcons.TabLibrary),
        BottomTab(searchLabel, BitChordIcons.TabSearch),
    )
} else {
    listOf(
        BottomTab(homeLabel, BitChordIcons.Home),
        BottomTab(libraryLabel, BitChordIcons.TabLibrary),
        BottomTab(localMusicLabel, Icons.Rounded.LibraryMusic),
        BottomTab(searchLabel, BitChordIcons.TabSearch),
    )
}

internal suspend fun LazyListState.scrollToTopEased() {
    val firstIndex = this.firstVisibleItemIndex
    val scrollOffset = this.firstVisibleItemScrollOffset
    if (firstIndex == 0 && scrollOffset == 0) return

    val visibleItems = this.layoutInfo.visibleItemsInfo
    if (visibleItems.isEmpty()) return

    val avgHeight: Float = visibleItems.sumOf { it.size }.toFloat() / visibleItems.size
    val estimatedDistance: Float = avgHeight * firstIndex + scrollOffset

    if (firstIndex > FAR_LIST_THRESHOLD) {
        val targetIndex = firstIndex - FAR_LIST_THRESHOLD.coerceAtMost(firstIndex)
        this.scrollToItem(targetIndex)
        delay(16L)
        val remainingOffset: Float = this.firstVisibleItemScrollOffset.toFloat() +
            visibleItems.getOrNull(0)?.size?.toFloat().orZero()
        if (remainingOffset > 0) {
            this.animateScrollBy(
                value = -remainingOffset,
                animationSpec = tween(SCROLL_TO_TOP_DURATION_MS, easing = FastOutSlowInEasing),
            )
        }
    } else {
        if (estimatedDistance > 0) {
            this.animateScrollBy(
                value = -estimatedDistance,
                animationSpec = tween(SCROLL_TO_TOP_DURATION_MS, easing = FastOutSlowInEasing),
            )
        }
    }
    if (this.firstVisibleItemIndex != 0 || this.firstVisibleItemScrollOffset != 0) {
        this.animateScrollToItem(0)
    }
}

private fun Float?.orZero(): Float = this ?: 0f

/** Resolves whether chrome uses portrait stacked bars, unfolded-Fold side-by-side bars, or left rail + top MiniPlayer. */
internal fun resolveChromeMode(width: Dp, height: Dp): ReChordChromeMode =
    resolveReChordChromeMode(width.value, height.value)

/** Computes bottom content clearance matching the active [ReChordChromeMode]. */
internal fun computeListBottomPadding(
    chromeMode: ReChordChromeMode,
    hasSong: Boolean,
    navBarBottom: Dp,
): Dp = when (chromeMode) {
    ReChordChromeMode.BOTTOM_STACKED -> if (hasSong) 210.dp else 140.dp
    ReChordChromeMode.BOTTOM_SIDE_BY_SIDE -> navBarBottom + 112.dp
    ReChordChromeMode.LEFT_RAIL_TOP_MINIPLAYER -> navBarBottom + 16.dp
}

/** Composes page list padding outside `BitChordApp` to keep `MainActivity.kt` under its register budget. */
@Composable
internal fun rememberAppListPadding(
    chromeMode: ReChordChromeMode,
    hasSong: Boolean,
): PaddingValues {
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return PaddingValues(
        top = topBarContentPadding(),
        bottom = computeListBottomPadding(
            chromeMode = chromeMode,
            hasSong = hasSong,
            navBarBottom = navBarBottom,
        ),
    )
}

/** Landscape & unfolded foldable windows put the menu and Now Playing side by side (or in rail + top bar). */
internal fun landscapeChrome(width: Dp, height: Dp): Boolean =
    resolveSideBySideChrome(width.value, height.value)

/** Bar row width, leaving free edge strips for the A–Z rail when side by side. */
internal fun chromeMaxWidth(sideBySide: Boolean, width: Dp): Dp =
    if (sideBySide) 880.dp.coerceAtMost(width - 96.dp) else FLOATING_BAR_MAX_WIDTH

/** Caps the bottom fade scrim and tap guard to the bar row in landscape so the A–Z rail stays un-faded and tappable. */
internal fun bottomScrimMaxWidth(width: Dp, height: Dp): Dp =
    if (landscapeChrome(width, height)) 880.dp.coerceAtMost(width - 96.dp) else Dp.Unspecified

/** -1 signals landscape side-by-side mode so the A–Z rail aligns level with the bottom edge of the Now Playing pill. */
internal fun railBarsPx(width: Dp, height: Dp, measured: Int): Int =
    if (landscapeChrome(width, height)) -1 else measured

/** Hides the top chrome fade blur while [ReorderPlaylistPage] renders its own top bar inside the haze source. */
internal fun shouldShowTopChromeFade(reorderActive: Boolean): Boolean = !reorderActive
