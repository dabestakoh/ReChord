package com.music.bitchord.ui.app

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.session.MediaController
import com.music.bitchord.R
import com.music.bitchord.auth.DiscordOAuthFlow
import com.music.bitchord.auth.WebSessionMode
import com.music.bitchord.ui.components.glass.resolveReChordWindowClass
import com.music.bitchord.data.local.LocalGroups
import com.music.bitchord.data.local.LocalLibraryIndex
import com.music.bitchord.data.model.selectSpeedDialSongs
import com.music.bitchord.data.stats.ListeningStats
import com.music.bitchord.data.playlists.OfflinePlaylists
import com.music.bitchord.data.playlists.PlaylistSnapshotCache
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.innertube.InnertubeParser
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.model.Account
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.DetailPage
import com.music.bitchord.data.model.EntityType
import com.music.bitchord.data.model.HomeSections
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.PlaybackSourceType
import com.music.bitchord.data.model.SearchHistoryEntity
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.TopPick
import com.music.bitchord.data.model.TopPickKind
import com.music.bitchord.data.model.TrackMutationTarget
import com.music.bitchord.data.model.UiState
import com.music.bitchord.data.model.UserPlaylist
import com.music.bitchord.data.model.isMatchPending
import com.music.bitchord.data.model.isUnresolvedSpotify
import com.music.bitchord.data.model.resolveMutationTarget
import com.music.bitchord.data.model.withoutVideos
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.LibraryViewType
import com.music.bitchord.data.settings.LocalMusicScanMode
import com.music.bitchord.data.settings.LocalMusicSort
import com.music.bitchord.data.settings.SongSort
import com.music.bitchord.data.sources.SourceRegistry
import com.music.bitchord.data.spotify.LocalPlaylist
import com.music.bitchord.data.spotify.LocalPlaylistStore
import com.music.bitchord.data.spotify.SPOTIFY_PAGE_PREFIX
import com.music.bitchord.data.spotify.SpotifySnapshotCache
import com.music.bitchord.data.stats.ReplayPeriod
import com.music.bitchord.download.Downloads
import com.music.bitchord.download.SavedCollection
import com.music.bitchord.inPageOrder
import com.music.bitchord.playback.PlayerReads
import com.music.bitchord.playback.queue.QueueShuffle
import com.music.bitchord.playback.QueueSource
import com.music.bitchord.playback.cast.CastController
import com.music.bitchord.playback.contextEntryKey
import com.music.bitchord.playback.syncPlaylistQueueReorder
import com.music.bitchord.ui.MainViewModel
import com.music.bitchord.ui.SearchSource
import com.music.bitchord.ui.components.dialogs.BrowseTarget
import com.music.bitchord.ui.components.chrome.GlassMotion
import com.music.bitchord.ui.components.LocalPlayingBarsMotion
import com.music.bitchord.ui.components.LocalSongPicking
import com.music.bitchord.ui.components.PAGE_GUTTER
import com.music.bitchord.ui.components.ReorderPlaylistPage
import com.music.bitchord.ui.components.backdrop.backdrops.LayerBackdrop
import com.music.bitchord.ui.components.backdrop.backdrops.layerBackdrop
import com.music.bitchord.ui.components.chrome.horizontalSafeInsets
import com.music.bitchord.ui.components.rememberRemoteArtworkUrl
import com.music.bitchord.ui.components.chrome.topBarHeight
import com.music.bitchord.ui.navigation.AppDestination
import com.music.bitchord.ui.navigation.AppRoute
import com.music.bitchord.ui.navigation.RouteEntry
import com.music.bitchord.ui.replay.ReplayHeroCard
import com.music.bitchord.ui.replay.ReplayState
import com.music.bitchord.ui.replay.ReplayStoryPage
import com.music.bitchord.ui.replay.ReplayScreen
import com.music.bitchord.ui.screens.integrations.AccountAndScrobblingScreen
import com.music.bitchord.ui.screens.detail.DetailScreen
import com.music.bitchord.ui.screens.detail.DetailTrackSelectionBar
import com.music.bitchord.ui.screens.integrations.DiscordScreen
import com.music.bitchord.ui.screens.integrations.DriveBackupScreen
import com.music.bitchord.ui.screens.integrations.DriveDevicesScreen
import com.music.bitchord.ui.screens.EqualizerPresetPage
import com.music.bitchord.ui.screens.EqualizerScreen
import com.music.bitchord.ui.screens.ExploreScreen
import com.music.bitchord.ui.screens.HistoryScreen
import com.music.bitchord.ui.screens.HomeScreen
import com.music.bitchord.ui.screens.LibraryGridPage
import com.music.bitchord.ui.screens.LibraryReplayEntry
import com.music.bitchord.ui.screens.LibraryScreen
import com.music.bitchord.ui.screens.ListenTogetherScreen
import com.music.bitchord.ui.screens.local.LocalFolderHostCallbacks
import com.music.bitchord.ui.screens.MixesScreen
import com.music.bitchord.ui.screens.MoodGenrePlaylistsScreen
import com.music.bitchord.ui.screens.MoodGridPage
import com.music.bitchord.ui.screens.ReplayYearBadge
import com.music.bitchord.ui.screens.SearchElsewhere
import com.music.bitchord.ui.screens.SearchScreen
import com.music.bitchord.ui.screens.settings.SegmentedControl
import com.music.bitchord.ui.screens.settings.SettingsChoicePage
import com.music.bitchord.ui.screens.settings.SettingsChoiceKind
import com.music.bitchord.ui.screens.settings.SettingsScreen
import com.music.bitchord.ui.screens.integrations.SourcesScreen
import com.music.bitchord.ui.screens.integrations.SpotifyLibraryScreen
import com.music.bitchord.ui.screens.settings.WearOsScreen
import com.music.bitchord.ui.screens.libraryDeviceItems
import com.music.bitchord.ui.screens.libraryFavoriteLocalArtistItems
import com.music.bitchord.ui.screens.libraryLinks
import com.music.bitchord.ui.screens.local.rememberLocalFolderConfig
import com.music.bitchord.ui.screens.detail.detailSortKey
import com.music.bitchord.ui.screens.detail.songSortForBrowseId
import com.music.bitchord.ui.components.rememberRemoteArtworkUrl
import com.music.bitchord.ui.components.dialogs.DownloadManagerPage
import com.music.bitchord.ui.theme.ArtworkPalette
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import androidx.compose.runtime.Stable

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppTabPage(
    tabIndex: Int,
    shell: AppShellState,
    viewModel: MainViewModel,
    actions: AppPlaybackActions,
    player: PlayerReads,
    windowHeight: Dp,
    localOnly: Boolean,
    signedIn: Boolean,
    account: Account?,
    refreshing: Set<MainViewModel.Feed>,
    homePull: PullToRefreshState,
    libraryPull: PullToRefreshState,
    listPadding: PaddingValues,
    artworkMotion: Boolean,
    replay: ReplayState,
    replayCards: List<ReplayHeroCard>,
    replayYearBadge: ReplayYearBadge?,
    exploreLabel: String,
    searchLabel: String,
) {
    when (tabIndex) {
        TAB_HOME -> HomeTabContent(
            shell = shell,
            viewModel = viewModel,
            actions = actions,
            player = player,
            windowHeight = windowHeight,
            localOnly = localOnly,
            signedIn = signedIn,
            account = account,
            refreshing = MainViewModel.Feed.HOME in refreshing,
            homePull = homePull,
            listPadding = listPadding,
            artworkMotion = artworkMotion,
            replayYearBadge = replayYearBadge,
            exploreLabel = exploreLabel,
        )
        TAB_SEARCH -> SearchTabContent(
            shell = shell,
            viewModel = viewModel,
            actions = actions,
            player = player,
            localOnly = localOnly,
            listPadding = listPadding,
            searchLabel = searchLabel,
        )
        else -> LibraryTabContent(
            shell = shell,
            viewModel = viewModel,
            actions = actions,
            player = player,
            localOnly = localOnly,
            signedIn = signedIn,
            account = account,
            refreshing = MainViewModel.Feed.LIBRARY in refreshing,
            libraryPull = libraryPull,
            listPadding = listPadding,
            replay = replay,
            replayCards = replayCards,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeTabContent(
    shell: AppShellState,
    viewModel: MainViewModel,
    actions: AppPlaybackActions,
    player: PlayerReads,
    windowHeight: Dp,
    localOnly: Boolean,
    signedIn: Boolean,
    account: Account?,
    refreshing: Boolean,
    homePull: PullToRefreshState,
    listPadding: PaddingValues,
    artworkMotion: Boolean,
    replayYearBadge: ReplayYearBadge?,
    exploreLabel: String,
) {
    val homeState by viewModel.home.collectAsStateWithLifecycle()
    val topPicks by viewModel.topPicks.collectAsStateWithLifecycle()
    val hideHomeVideos by AppSettings.hideHomeVideos.collectAsStateWithLifecycle()
    val homeSections by AppSettings.homeSectionOverrides.collectAsStateWithLifecycle()
    val homeSectionOrder by AppSettings.homeSectionOrder.collectAsStateWithLifecycle()
    val visibleHomeState = remember(homeState, hideHomeVideos, homeSections) {
        val loaded = homeState as? UiState.Success
        if (loaded == null) {
            homeState
        } else {
            val source = if (hideHomeVideos) loaded.data.withoutVideos() else loaded.data
            UiState.Success(HomeSections.arrange(source, homeSections))
        }
    }
    val homeLoadingMore by viewModel.homeLoadingMore.collectAsStateWithLifecycle()
    val homeRecentlyPlayedLoading by viewModel.homeRecentlyPlayedLoading.collectAsStateWithLifecycle()
    val topPicksLoading by viewModel.topPicksLoading.collectAsStateWithLifecycle()
    val pinnedSpeedDial by AppSettings.pinnedSpeedDial.collectAsStateWithLifecycle()
    val statsChanges by ListeningStats.changes.collectAsStateWithLifecycle()
    val localSongs by LocalLibraryIndex.songs.collectAsStateWithLifecycle()
    val flowLoadingMood by actions.flowLoadingMood.collectAsStateWithLifecycle()
    val topPlayedSongs by produceState(
        initialValue = shell.cachedTopPlayedSongs,
        key1 = statsChanges,
        key2 = player.song?.videoId,
    ) {
        val loaded = try {
            ListeningStats.summary(ReplayPeriod.ALL_TIME).songs.map { it.song }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        shell.cachedTopPlayedSongs = loaded
        value = loaded
    }
    LaunchedEffect(homeState is UiState.Loading) {
        if (homeState is UiState.Loading) shell.homeRevealedSignedIn = null
    }
    val recentHomeSongs = remember(visibleHomeState) {
        (visibleHomeState as? UiState.Success)?.data
            .orEmpty()
            .firstOrNull { HomeSections.key(it) == HomeSections.RECENTS }
            ?.items
            .orEmpty()
            .mapNotNull(actions::shelfSong)
    }
    val speedDialSongs = remember(pinnedSpeedDial, topPlayedSongs, recentHomeSongs, localSongs, localOnly) {
        selectSpeedDialSongs(
            pinned = pinnedSpeedDial,
            topPlayed = topPlayedSongs,
            recentSongs = recentHomeSongs,
            localSongs = localSongs,
            localOnly = localOnly,
            limit = AppSettings.MAX_PINNED_SPEED_DIAL,
        )
    }
    val pinnedSpeedDialSet = remember(pinnedSpeedDial) { pinnedSpeedDial.mapTo(HashSet()) { it.videoId } }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isLandscape = resolveReChordWindowClass(
        maxWidthDp = configuration.screenWidthDp.toFloat(),
        maxHeightDp = configuration.screenHeightDp.toFloat(),
    ).useLandscapeDensity
    val speedDialLabel = stringResource(R.string.home_speed_dial)
    val navigator = viewModel.navigator

    val selection = shell.trackSelection
    val selectionHost = remember(actions) { actions.trackSelectionHost(backClears = true) }
    CompositionLocalProvider(LocalSongPicking provides selection) {
        HomeScreen(
            state = visibleHomeState,
            listState = shell.homeListState,
            currentSong = player.song,
            isPlaying = player.isPlaying,
            title = stringResource(R.string.listen_now),
            signedIn = signedIn,
            onSignIn = { shell.webSession = WebSessionMode.SIGN_IN },
            onItemClick = { item, shelfTitle ->
                val song = actions.shelfSong(item)
                val browseId = item.browseId
                when {
                    song != null -> actions.playRadio(song, QueueSource(shelfTitle, PlaybackSourceType.HOME))
                    browseId != null -> viewModel.openDetail(
                        browseId = browseId,
                        title = item.title,
                        subtitle = item.subtitle,
                        thumbnailUrl = item.thumbnailUrl,
                    )
                }
            },
            onItemLongPress = actions::onShelfLongPress,
            onRetry = viewModel::loadHome,
            refreshing = refreshing,
            onRefresh = { viewModel.refresh(MainViewModel.Feed.HOME) },
            pullState = homePull,
            contentPadding = PaddingValues(
                top = listPadding.calculateTopPadding() + if (selection.active) 60.dp else 0.dp,
                bottom = listPadding.calculateBottomPadding(),
            ),
            onLoadMore = viewModel::loadMoreHome,
            loadingMore = homeLoadingMore,
            recentlyPlayedLoading = homeRecentlyPlayedLoading && HomeSections.visible(HomeSections.RECENTS, homeSections),
            topPicks = topPicks,
            topPicksLoading = topPicksLoading,
            listenerName = account?.name,
            homeSections = homeSections,
            homeSectionOrder = homeSectionOrder,
            initiallyRevealed = shouldStartHomeRevealed(
                revealedSignedIn = shell.homeRevealedSignedIn,
                currentSignedIn = signedIn,
                isFeedSuccess = visibleHomeState is UiState.Success,
            ),
            onRevealed = { shell.homeRevealedSignedIn = signedIn },
            featuredHeightLimit = minOf(
                windowHeight * 0.56f,
                (windowHeight - listPadding.calculateTopPadding() -
                    listPadding.calculateBottomPadding() - 100.dp).coerceAtLeast(140.dp),
            ),
            onTopPickClick = { pick, label ->
                if (pick.kind == TopPickKind.CONTINUE_LISTENING) {
                    if (player.isPlaying) shell.showNowPlaying = true else actions.togglePlayPause()
                } else {
                    actions.openTopPick(pick, label)
                }
            },
            onMoodClick = if (HomeSections.visible(HomeSections.MOODS, homeSections)) actions::playMood else null,
            onMoodsShowAll = { navigator.push(AppRoute.Moods) },
            exploreTitle = exploreLabel,
            onExploreClick = {
                viewModel.closeMoodGenre()
                navigator.push(AppRoute.Explore)
                viewModel.onExploreShown()
            },
            radioTitle = stringResource(R.string.radio),
            onRadioClick = {
                navigator.push(AppRoute.Radio)
                viewModel.onMixesShown()
            },
            artworkMotion = artworkMotion,
            replayYear = replayYearBadge,
            onTopPickLongPress = { pick ->
                shell.featuredHeldPick = pick.takeIf {
                    pick.kind == TopPickKind.CONTINUE_LISTENING && player.song != null
                }
                handleTopPickLongPress(pick, player.song, shell::openSongMenu, shell::openBrowseMenu)
            },
            speedDialSongs = speedDialSongs,
            pinnedSpeedDialIds = pinnedSpeedDialSet,
            onSpeedDialClick = { song ->
                if (song.isDirectFilePlayback) {
                    actions.playFrom(listOf(song), 0, QueueSource(speedDialLabel, PlaybackSourceType.HOME))
                } else {
                    actions.playRadio(song, QueueSource(speedDialLabel, PlaybackSourceType.HOME))
                }
            },
            onSpeedDialPinToggle = { song ->
                val wasPinned = AppSettings.pinnedSpeedDial.value.any { it.videoId == song.videoId }
                val nowPinned = AppSettings.togglePinnedSpeedDial(song, localOnly = localOnly)
                if (!wasPinned && !nowPinned) {
                    Toast.makeText(context, R.string.speed_dial_pin_limit, Toast.LENGTH_SHORT).show()
                }
            },
            onSpeedDialPlayNext = actions::playNext,
            onSpeedDialMore = shell::openSongMenu,
            onFlowPlay = actions::startFlow,
            flowLoadingMood = flowLoadingMood,
            isLandscape = isLandscape,
            onContinuePlayPause = actions::togglePlayPause,
        )
    }
    if (selection.active) {
        // Home is shelves rather than one list, so there is nothing for Select all to take.
        DetailTrackSelectionBar(
            state = selection,
            host = selectionHost,
            songs = emptyList(),
            modifier = Modifier.padding(top = listPadding.calculateTopPadding(), start = PAGE_GUTTER, end = PAGE_GUTTER),
        )
    }
}

@Composable
private fun SearchTabContent(
    shell: AppShellState,
    viewModel: MainViewModel,
    actions: AppPlaybackActions,
    player: PlayerReads,
    localOnly: Boolean,
    listPadding: PaddingValues,
    searchLabel: String,
) {
    val context = LocalContext.current
    val signedIn by viewModel.signedIn.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val searchSource by viewModel.searchSource.collectAsStateWithLifecycle()
    val libraryResults by viewModel.libraryResults.collectAsStateWithLifecycle()
    val addonResults by viewModel.addonResults.collectAsStateWithLifecycle()
    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
    val searchSuggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val typeaheadResults by viewModel.typeaheadResults.collectAsStateWithLifecycle()
    val addonHistory by viewModel.addonSearchHistory.collectAsStateWithLifecycle()
    val searchLoadingMore by viewModel.searchLoadingMore.collectAsStateWithLifecycle()
    val addonCeiling = AppSettings.ceilingFor(
        wifi = AppSettings.audioQualityWifi.collectAsStateWithLifecycle().value,
        cellular = AppSettings.audioQualityCellular.collectAsStateWithLifecycle().value,
        metered = AppSettings.meteredConnection.collectAsStateWithLifecycle().value,
        override = AppSettings.streamCeilingOverride.collectAsStateWithLifecycle().value,
    )
    val searchSelection = shell.trackSelection
    val searchSelectionHost = remember(actions) { actions.trackSelectionHost() }

    SearchScreen(
        query = query,
        onQueryChange = viewModel::onQueryChange,
        filter = filter,
        currentSong = player.song,
        isPlaying = player.isPlaying,
        onFilterChange = viewModel::onFilterChange,
        results = results,
        loadingMore = searchLoadingMore,
        onLoadMore = viewModel::loadMoreSearchResults,
        listState = shell.searchListState,
        focusRequested = shell.searchFocusRequested,
        onFocusHandled = { shell.searchFocusRequested = false },
        onSongClick = { songs, index ->
            songs.getOrNull(index)?.let { song ->
                viewModel.recordEntity(
                    SearchHistoryEntity(
                        id = song.videoId,
                        title = song.title,
                        subtitle = song.artist.ifEmpty { "" },
                        artworkUrl = song.thumbnailUrl,
                        entityType = EntityType.TRACK,
                        isVideo = song.isVideo,
                    ),
                )
                actions.playRadio(song, QueueSource(searchLabel, PlaybackSourceType.SEARCH))
            }
        },
        onSongLongPress = shell::openSongMenu,
        onSongSwipe = actions::onSongSwipe,
        onTopResultPlay = { song ->
            viewModel.recordEntity(
                SearchHistoryEntity(
                    id = song.videoId,
                    title = song.title,
                    subtitle = song.artist.ifEmpty { "" },
                    artworkUrl = song.thumbnailUrl,
                    entityType = EntityType.TRACK,
                    isVideo = song.isVideo,
                ),
            )
            actions.playRadio(song, QueueSource(searchLabel, PlaybackSourceType.SEARCH))
        },
        onTopResultPlaylist = { song ->
            viewModel.recordEntity(
                SearchHistoryEntity(
                    id = song.videoId,
                    title = song.title,
                    subtitle = song.artist.ifEmpty { "" },
                    artworkUrl = song.thumbnailUrl,
                    entityType = EntityType.TRACK,
                    isVideo = song.isVideo,
                ),
            )
            when (song.resolveMutationTarget(signedIn = signedIn, localOnlyMode = localOnly)) {
                TrackMutationTarget.OFFLINE -> shell.offlinePlaylistTarget = listOf(song)
                TrackMutationTarget.YOUTUBE -> {
                    viewModel.loadPlaylists()
                    shell.playlistTarget = song
                }
                TrackMutationTarget.NONE -> if (!signedIn && !localOnly) {
                    Toast.makeText(context, R.string.sign_in_youtube_music, Toast.LENGTH_SHORT).show()
                    shell.webSession = WebSessionMode.SIGN_IN
                }
            }
        },
        onBrowseClick = { item ->
            viewModel.recordEntity(
                SearchHistoryEntity(
                    id = item.browseId ?: "",
                    title = item.title,
                    subtitle = item.subtitle.ifBlank { "" },
                    artworkUrl = item.thumbnailUrl,
                    entityType = when (item.type) {
                        BrowseType.ALBUM -> EntityType.ALBUM
                        BrowseType.ARTIST -> EntityType.ARTIST
                        BrowseType.PLAYLIST -> EntityType.PLAYLIST
                        BrowseType.OTHER -> EntityType.OTHER
                    },
                ),
            )
            viewModel.openDetail(
                browseId = item.browseId,
                title = item.title,
                subtitle = item.subtitle,
                thumbnailUrl = item.thumbnailUrl,
                type = item.type,
            )
        },
        onBrowseLongPress = { item ->
            if (item.type != BrowseType.ARTIST) {
                shell.openBrowseMenu(
                    BrowseTarget(
                        browseId = item.browseId,
                        title = item.title,
                        subtitle = item.subtitle,
                        thumbnailUrl = item.thumbnailUrl,
                        type = item.type,
                        downloadId = actions.downloadIdFor(item.browseId),
                    ),
                )
            }
        },
        history = searchHistory,
        suggestions = searchSuggestions,
        typeaheadResults = typeaheadResults,
        onSubmit = viewModel::submitSearch,
        onSuggestionClick = viewModel::searchFor,
        onHistoryClick = { entity ->
            when (entity.entityType) {
                EntityType.TRACK -> actions.playRadio(
                    Song(
                        videoId = entity.id,
                        title = entity.title,
                        artist = entity.subtitle,
                        thumbnailUrl = entity.artworkUrl,
                        isVideo = entity.isVideo,
                    ),
                    QueueSource(entity.title, PlaybackSourceType.SEARCH),
                )
                EntityType.ALBUM, EntityType.ARTIST, EntityType.PLAYLIST, EntityType.OTHER -> {
                    viewModel.openDetail(
                        browseId = entity.id,
                        title = entity.title,
                        subtitle = entity.subtitle,
                        thumbnailUrl = entity.artworkUrl,
                    )
                }
            }
        },
        onHistoryRemove = viewModel::removeSearch,
        onHistoryClear = viewModel::clearSearchHistory,
        onTypeaheadLongPress = shell::openSongMenu,
        contentPadding = listPadding,
        topPadding = topBarHeight() + 4.dp,
        showField = false,
        sourceSwitcher = if (localOnly) null else {
            {
                SegmentedControl(
                    options = listOf(
                        stringResource(R.string.search_source_youtube),
                        stringResource(R.string.library),
                        stringResource(R.string.search_source_addons),
                    ),
                    selectedIndex = searchSource.ordinal,
                    onSelect = { index -> actions.onSearchSourceChange(SearchSource.entries[index]) },
                )
            }
        },
        searchElsewhere = searchElsewhere(localOnly, searchSource, actions::onSearchSourceChange),
        searchingLibrary = localOnly || searchSource == SearchSource.LIBRARY,
        libraryResults = libraryResults,
        searchingAddons = !localOnly && searchSource == SearchSource.ADDONS,
        addonResults = addonResults,
        isBlocked = { song ->
            val configId = SourceRegistry.parseTrackKey(song.videoId)?.first
            !SourceRegistry.permitsForPlayback(configId, addonCeiling)
        },
        onBlockedSongClick = { song -> shell.chromeModals.blockedAddonSong = song },
        addonHistory = addonHistory,
        onAddonHistoryClick = { term ->
            viewModel.onQueryChange(term)
            viewModel.submitSearch()
        },
        onAddonHistoryRemove = viewModel::removeAddonSearch,
        onAddonHistoryClear = viewModel::clearAddonSearchHistory,
        onLibrarySongClick = { songs, index ->
            if (searchSource == SearchSource.ADDONS) {
                songs.getOrNull(index)?.let { song ->
                    actions.playRadio(
                        song,
                        QueueSource(
                            context.getString(R.string.search_source_addons),
                            PlaybackSourceType.SEARCH,
                            "addons:search",
                        ),
                    )
                }
            } else {
                actions.playFrom(
                    songs,
                    index,
                    QueueSource(
                        context.getString(R.string.local_music),
                        PlaybackSourceType.BROWSE,
                        "local:all",
                    ),
                )
            }
        },
        selectingSongs = searchSelection.active,
        selectedSongIds = searchSelection.selectedIds,
        onStartSelectSong = searchSelection::start,
        onToggleSelectSong = searchSelection::toggle,
        selectionBar = { visibleSongs ->
            com.music.bitchord.ui.screens.detail.DetailTrackSelectionBar(
                state = searchSelection,
                host = searchSelectionHost,
                songs = visibleSongs,
                modifier = Modifier.padding(
                    start = com.music.bitchord.ui.components.PAGE_GUTTER,
                    end = com.music.bitchord.ui.components.PAGE_GUTTER,
                    bottom = 6.dp,
                ),
            )
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryTabContent(
    shell: AppShellState,
    viewModel: MainViewModel,
    actions: AppPlaybackActions,
    player: PlayerReads,
    localOnly: Boolean,
    signedIn: Boolean,
    account: Account?,
    refreshing: Boolean,
    libraryPull: PullToRefreshState,
    listPadding: PaddingValues,
    replay: ReplayState,
    replayCards: List<ReplayHeroCard>,
) {
    val savedDownloads by Downloads.saved.collectAsStateWithLifecycle()
    val savedCollections by Downloads.collections.collectAsStateWithLifecycle()
    val downloadedReleases = remember(savedCollections, savedDownloads) { Downloads.savedReleases() }
    val localPlaylists by LocalPlaylistStore.playlists.collectAsStateWithLifecycle()
    val localPlaylistItems = localPlaylistShelfItems(localPlaylists)
    val context = LocalContext.current
    val libraryState by viewModel.library.collectAsStateWithLifecycle()
    val favoriteLocalArtists by AppSettings.favoriteLocalArtists.collectAsStateWithLifecycle()
    val localSongs by com.music.bitchord.data.local.LocalLibraryIndex.songs.collectAsStateWithLifecycle()
    val favoriteLocalArtistItems = libraryFavoriteLocalArtistItems(favoriteLocalArtists, localSongs)
    val navigator = viewModel.navigator
    LibraryScreen(
        signedIn = signedIn,
        state = libraryState,
        listState = shell.libraryListState,
        onShelfItemClick = actions::onLibraryItemClick,
        onShelfItemLongPress = actions::onBrowseLongPress,
        onNewPlaylist = {
            when {
                signedIn -> shell.creatingPlaylist = true
                localOnly -> shell.creatingOfflinePlaylist = true
                else -> {
                    Toast.makeText(context, R.string.sign_in_youtube_music, Toast.LENGTH_SHORT).show()
                    shell.webSession = WebSessionMode.SIGN_IN
                }
            }
        },
        onImportSpotifyPlaylist = { shell.showSpotifyImportDialog = true },
        onShowAll = { shelf ->
            navigator.push(AppRoute.LibraryShowAll(shelf))
            shell.libraryShowAllGridState.requestScrollToItem(0)
        },
        replay = {
            LibraryReplayEntry(
                cards = replayCards,
                loading = replay.loading,
                holder = account?.name.orEmpty(),
                memberSince = replay.memberSince,
                onOpenReplay = { page ->
                    shell.replayLandingPage = page
                    navigator.push(AppRoute.Replay)
                },
                localOnly = localOnly,
            )
        },
        onSignIn = { shell.webSession = WebSessionMode.SIGN_IN },
        onRetry = viewModel::loadLibrary,
        refreshing = refreshing,
        onRefresh = { viewModel.refresh(MainViewModel.Feed.LIBRARY) },
        pullState = libraryPull,
        contentPadding = listPadding,
        links = libraryLinks(localOnly = localOnly),
        deviceItems = libraryDeviceItems(downloadedReleases) + localPlaylistItems,
        favoriteLocalArtists = favoriteLocalArtistItems,
        localOnly = localOnly,
        currentSongArtworkUrl = player.song?.let { song ->
            rememberRemoteArtworkUrl(song)
                ?: song.localAlbumArtwork?.takeIf(String::isNotBlank)
                ?: song.thumbnailUrl
        },
        startPaneScrollState = shell.libraryStartPaneScrollState,
    )
}

/** Builds a BrowseTarget for a Home Featured card (`RELATED_SONG` or `ARTIST_AND_SIMILAR`). */
internal fun featuredBrowseTarget(pick: TopPick): BrowseTarget = BrowseTarget(
    browseId = null,
    title = pick.title,
    subtitle = pick.artistName ?: pick.subtitle,
    thumbnailUrl = pick.images.firstOrNull(),
    type = BrowseType.PLAYLIST,
    songs = pick.recommendations,
    fromCard = true,
    featuredPick = pick,
)

/** Builds a BrowseTarget for a Home Featured `LATEST_RELEASE` album card. */
internal fun featuredLatestReleaseTarget(pick: TopPick): BrowseTarget = BrowseTarget(
    browseId = pick.browseId,
    title = pick.title,
    subtitle = pick.artistName ?: pick.subtitle,
    thumbnailUrl = pick.images.firstOrNull(),
    type = BrowseType.ALBUM,
    fromCard = true,
    featuredPick = pick,
)

internal fun handleTopPickLongPress(
    pick: TopPick,
    currentSong: Song?,
    openSongMenu: (Song) -> Unit,
    openBrowseMenu: (BrowseTarget) -> Unit,
) {
    when (pick.kind) {
        TopPickKind.CONTINUE_LISTENING -> currentSong?.let(openSongMenu)
        TopPickKind.LATEST_RELEASE -> pick.browseId?.let {
            openBrowseMenu(featuredLatestReleaseTarget(pick))
        }
        TopPickKind.RELATED_SONG,
        TopPickKind.ARTIST_AND_SIMILAR,
        TopPickKind.REDISCOVER_LIKED -> {
            if (pick.recommendations.isNotEmpty()) {
                openBrowseMenu(featuredBrowseTarget(pick))
            }
        }
        else -> Unit
    }
}

/** Where a search that found nothing here can be tried instead; nowhere in Local only. */
@Composable
private fun searchElsewhere(
    localOnly: Boolean,
    source: SearchSource,
    onSourceChange: (SearchSource) -> Unit,
): SearchElsewhere? {
    if (localOnly) return null
    val other = if (source == SearchSource.YOUTUBE) SearchSource.LIBRARY else SearchSource.YOUTUBE
    val name = stringResource(if (other == SearchSource.LIBRARY) R.string.library else R.string.search_source_youtube)
    return SearchElsewhere(stringResource(R.string.search_in_source, name)) { onSourceChange(other) }
}
