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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.session.MediaController
import com.music.bitchord.R
import com.music.bitchord.auth.DiscordOAuthFlow
import com.music.bitchord.auth.WebSessionMode
import com.music.bitchord.data.local.LocalGroups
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
import com.music.bitchord.ui.screens.settings.SettingsAdaptiveHost
import com.music.bitchord.ui.screens.settings.SettingsChoicePage
import com.music.bitchord.ui.screens.settings.SettingsChoiceKind
import com.music.bitchord.ui.screens.integrations.SourcesScreen
import com.music.bitchord.ui.screens.integrations.QobuzLibraryScreen
import com.music.bitchord.ui.screens.integrations.SpotifyLibraryScreen
import com.music.bitchord.ui.screens.ExtensionPageHost
import com.music.bitchord.ui.screens.ExtensionsScreen
import com.music.bitchord.ui.screens.settings.WearOsScreen
import com.music.bitchord.ui.screens.libraryDeviceItems
import com.music.bitchord.ui.screens.libraryFavoriteLocalArtistItems
import com.music.bitchord.ui.screens.libraryLinks
import com.music.bitchord.ui.screens.local.rememberLocalFolderConfig
import com.music.bitchord.ui.screens.detail.detailSortKey
import com.music.bitchord.ui.screens.detail.songSortForBrowseId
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
internal fun AppRoutePage(
    pageRoute: AppRoute,
    shell: AppShellState,
    viewModel: MainViewModel,
    actions: AppPlaybackActions,
    player: PlayerReads,
    windowWidth: Dp,
    windowHeight: Dp,
    signedIn: Boolean,
    account: Account?,
    refreshing: Set<MainViewModel.Feed>,
    pullStates: AppPullRefreshStates,
    listPadding: PaddingValues,
    replay: ReplayState,
    setReplayPeriod: (ReplayPeriod) -> Unit,
    replayListState: LazyListState,
    historyLabel: String,
    replayLabel: String,
) {
    when {
        pageRoute == AppRoute.History -> {
            val historyState by viewModel.history.collectAsStateWithLifecycle()
            HistoryScreen(
                state = historyState,
                listState = shell.historyListState,
                currentSong = player.song,
                isPlaying = player.isPlaying,
                onSongClick = { songs, index ->
                    actions.playFrom(songs, index, QueueSource(historyLabel, PlaybackSourceType.HISTORY))
                },
                onSongLongPress = { song ->
                    shell.menuFromHistory = true
                    shell.openSongMenu(song)
                },
                onSongSwipe = actions::onSongSwipe,
                onRetry = viewModel::loadHistory,
                refreshing = MainViewModel.Feed.HISTORY in refreshing,
                onRefresh = { viewModel.refresh(MainViewModel.Feed.HISTORY) },
                pullState = pullStates.history,
                contentPadding = listPadding,
                floatingBarsHeightPx = { railBarsPx(windowWidth, windowHeight, shell.floatingBarsHeight.intValue) },
                trackSelectionHost = actions.trackSelectionHost(),
            )
        }
        pageRoute is AppRoute.LibraryShowAll -> {
            val context = LocalContext.current
            val libraryState by viewModel.library.collectAsStateWithLifecycle()
            val appMode by AppSettings.appMode.collectAsStateWithLifecycle()
            val localOnlyMode = appMode == com.music.bitchord.data.settings.AppMode.LOCAL_ONLY
            val routeShelf = pageRoute.shelf
            val shelf = remember(routeShelf, libraryState) {
                val liveLibraryShelf = (libraryState as? UiState.Success)?.data?.shelves
                    ?.firstOrNull { it.title == routeShelf.title }
                when {
                    liveLibraryShelf != null -> liveLibraryShelf
                    routeShelf.title == YtMusicRepository.PLAYLISTS_SHELF && libraryState is UiState.Success ->
                        HomeShelf(routeShelf.title, emptyList())
                    else -> routeShelf
                }
            }
            val libraryShelfSorts by AppSettings.libraryShelfSorts.collectAsStateWithLifecycle()
            val libraryShelfViewTypes by AppSettings.libraryShelfViewTypes.collectAsStateWithLifecycle()
            val shelfQuery = androidx.compose.runtime.saveable.rememberSaveable(shelf.title) {
                androidx.compose.runtime.mutableStateOf("")
            }
            androidx.compose.runtime.LaunchedEffect(shell.detailSearching) {
                if (!shell.detailSearching && shelfQuery.value.isNotEmpty()) shelfQuery.value = ""
            }
            if (shell.detailSearching) {
                androidx.activity.compose.BackHandler { shell.detailSearching = false }
            }
            LibraryGridPage(
                shelf = shelf,
                gridState = shell.libraryShowAllGridState,
                onItemClick = actions::onLibraryItemClick,
                onItemLongPress = actions::onBrowseLongPress,
                onNewPlaylist = if (shelf.title == YtMusicRepository.PLAYLISTS_SHELF) {
                    {
                        when {
                            signedIn -> shell.creatingPlaylist = true
                            localOnlyMode -> shell.creatingOfflinePlaylist = true
                            else -> {
                                Toast.makeText(context, R.string.sign_in_youtube_music, Toast.LENGTH_SHORT).show()
                                shell.webSession = WebSessionMode.SIGN_IN
                            }
                        }
                    }
                } else {
                    null
                },
                sortOverride = libraryShelfSorts[shelf.title.trim()],
                viewTypeOverride = libraryShelfViewTypes[shelf.title.trim()],
                searching = shell.detailSearching,
                query = shelfQuery.value,
                onQueryChange = { shelfQuery.value = it },
                onCloseSearch = { shell.detailSearching = false },
                contentPadding = listPadding,
            )
        }
        pageRoute == AppRoute.Moods -> MoodGridPage(
            gridState = shell.moodsGridState,
            onClick = actions::playMood,
            contentPadding = listPadding,
        )
        pageRoute == AppRoute.Explore -> ExploreRoutePage(
            shell = shell,
            viewModel = viewModel,
            actions = actions,
            refreshing = MainViewModel.Feed.EXPLORE in refreshing,
            moodGenreRefreshing = MainViewModel.Feed.MOOD_GENRE in refreshing,
            explorePull = pullStates.explore,
            moodGenrePull = pullStates.moodGenre,
            listPadding = listPadding,
        )
        pageRoute == AppRoute.Radio -> RadioRoutePage(
            viewModel = viewModel,
            signedIn = signedIn,
            account = account,
            listState = shell.chromeModals.radioListState,
            refreshing = MainViewModel.Feed.MIXES in refreshing,
            pullState = pullStates.mixes,
            onItemLongPress = actions::onShelfLongPress,
            onSignIn = { shell.webSession = WebSessionMode.SIGN_IN },
            contentPadding = listPadding,
        )
        pageRoute == AppRoute.Replay -> ReplayScreen(
            state = replay,
            holder = account?.name.orEmpty(),
            onPeriodChange = setReplayPeriod,
            onOpenStory = { shell.replayStory = it },
            onPlaySong = { song ->
                actions.playRadio(song, QueueSource(replayLabel, PlaybackSourceType.REPLAY))
            },
            onOpenArtist = { id, name -> actions.openByName(id, name, null, BrowseType.ARTIST) },
            onOpenAlbum = { id, title, artist, art -> actions.openByName(id, title, artist, BrowseType.ALBUM, art) },
            onShare = {
                shell.replaySharePage = null
                shell.showReplayShare = true
            },
            onOpenReceipt = {
                replay.summary?.takeUnless { it.isEmpty }?.let { summary ->
                    shell.receiptSource = com.music.bitchord.ui.receipt.ReceiptSource.Replay(
                        summary = summary,
                        holder = account?.name.orEmpty(),
                    )
                }
            },
            contentPadding = listPadding,
            listState = replayListState,
            landingPage = shell.replayLandingPage,
        )
        isSettingsOrIntegrationRoute(pageRoute) -> {
            val selectedChannelName by viewModel.selectedChannelName.collectAsStateWithLifecycle()
            SettingsAndIntegrationRoute(
                pageRoute = pageRoute,
                viewModel = viewModel,
                chromeModals = shell.chromeModals,
                player = player,
                windowWidth = windowWidth,
                windowHeight = windowHeight,
                signedIn = signedIn,
                account = account,
                selectedChannelName = selectedChannelName,
                activeJamInviteCode = shell.activeJamInviteCode,
                activeJamInviteServer = shell.activeJamInviteServer,
                onClearJamInvite = {
                    shell.activeJamInviteCode = null
                    shell.activeJamInviteServer = null
                },
                onSignIn = {
                    viewModel.navigator.clear()
                    shell.webSession = WebSessionMode.SIGN_IN
                },
                onOpenReplay = {
                    shell.replayLandingPage = ReplayStoryPage.INTRO
                    viewModel.navigator.push(AppRoute.Replay)
                },
                spotifyPull = pullStates.spotify,
                spotifyRefreshing = pullStates.spotifyRefreshing,
                onTriggerSpotifyPull = pullStates.onTriggerSpotifyPull,
                onNotice = shell::showQueueNotice,
                contentPadding = listPadding,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExploreRoutePage(
    shell: AppShellState,
    viewModel: MainViewModel,
    actions: AppPlaybackActions,
    refreshing: Boolean,
    moodGenreRefreshing: Boolean,
    explorePull: PullToRefreshState,
    moodGenrePull: PullToRefreshState,
    listPadding: PaddingValues,
) {
    val exploreState by viewModel.explore.collectAsStateWithLifecycle()
    val exploreReleases by viewModel.exploreReleases.collectAsStateWithLifecycle()
    val moodGenreShelves by viewModel.moodGenreShelves.collectAsStateWithLifecycle()
    // Straight from the view model: this page is still drawn while it fades out,
    // when Explore is no longer on the stack of the tab on screen.
    val selectedMoodGenre by viewModel.selectedMoodGenre.collectAsStateWithLifecycle()
    selectedMoodGenre?.let { category ->
        MoodGenrePlaylistsScreen(
            title = category.title,
            state = moodGenreShelves,
            listState = shell.moodGenreListState,
            onItemClick = { item ->
                item.videoId?.let { videoId ->
                    actions.playRadio(
                        Song(
                            videoId = videoId,
                            title = item.title,
                            artist = InnertubeParser.artistFromSubtitle(item.subtitle),
                            thumbnailUrl = item.thumbnailUrl,
                            isVideo = item.isVideo,
                        ),
                        QueueSource(category.title, PlaybackSourceType.EXPLORE, category.browseId),
                    )
                } ?: item.browseId?.let { browseId ->
                    viewModel.openDetail(
                        browseId = browseId,
                        title = item.title,
                        subtitle = item.subtitle,
                        thumbnailUrl = item.thumbnailUrl,
                    )
                }
            },
            onRetry = { viewModel.openMoodGenre(category) },
            refreshing = moodGenreRefreshing,
            onRefresh = { viewModel.refresh(MainViewModel.Feed.MOOD_GENRE) },
            pullState = moodGenrePull,
            contentPadding = listPadding,
        )
    } ?: ExploreScreen(
        state = exploreState,
        newReleases = exploreReleases,
        onReleaseClick = { release ->
            release.browseId?.let { viewModel.openDetail(it, release.title, release.subtitle, release.thumbnailUrl) }
        },
        listState = shell.exploreListState,
        onCategoryClick = viewModel::openMoodGenre,
        onRetry = viewModel::loadExplore,
        refreshing = refreshing,
        onRefresh = { viewModel.refresh(MainViewModel.Feed.EXPLORE) },
        pullState = explorePull,
        contentPadding = listPadding,
    )
}

internal fun isSettingsOrIntegrationRoute(route: AppRoute?): Boolean = when (route) {
    AppRoute.Spotify,
    AppRoute.Qobuz,
    AppRoute.Discord,
    AppRoute.AccountScrobbling,
    AppRoute.Sources,
    AppRoute.Downloads,
    AppRoute.WearOs,
    AppRoute.DriveBackup,
    AppRoute.DriveDevices,
    AppRoute.ListenTogether,
    AppRoute.Equalizer,
    AppRoute.EqualizerPresets,
    AppRoute.Extensions,
    is AppRoute.ExtensionPage,
    AppRoute.Settings,
    is AppRoute.SettingsChoice,
    is AppRoute.SettingsSection,
    -> true
    else -> false
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsAndIntegrationRoute(
    pageRoute: AppRoute,
    viewModel: MainViewModel,
    chromeModals: AppChromeModals,
    player: PlayerReads,
    windowWidth: Dp,
    windowHeight: Dp,
    signedIn: Boolean,
    account: Account?,
    selectedChannelName: String?,
    activeJamInviteCode: String?,
    activeJamInviteServer: String?,
    onClearJamInvite: () -> Unit,
    onSignIn: () -> Unit,
    onOpenReplay: () -> Unit,
    spotifyPull: PullToRefreshState,
    spotifyRefreshing: Boolean,
    onTriggerSpotifyPull: () -> Unit,
    onNotice: (String) -> Unit,
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current
    val navigator = viewModel.navigator
    with(chromeModals) {
        when (pageRoute) {
            AppRoute.Spotify -> SpotifyLibraryScreen(
                onOpenPlaylist = { playlist ->
                    val accountKey = SpotifySnapshotCache.accountKey(AppSettings.spotifySpdcToken.value)
                    val customCover = com.music.bitchord.data.spotify.SpotifyCustomCoverStore
                        .coverUrlFor(context, accountKey, playlist.id)
                    viewModel.openDetail(
                        browseId = SPOTIFY_PAGE_PREFIX + playlist.id,
                        title = playlist.name,
                        subtitle = playlist.owner ?: context.getString(R.string.spotify),
                        thumbnailUrl = customCover ?: playlist.imageUrl,
                        type = BrowseType.PLAYLIST,
                    )
                },
                onOpenSyncedPlaylist = { browseId, title ->
                    viewModel.openDetail(
                        browseId = browseId,
                        title = title,
                        subtitle = context.getString(R.string.spotify),
                        thumbnailUrl = com.music.bitchord.data.spotify.SpotifyCustomCoverStore.LIKED_SONGS_FALLBACK_COVER,
                        type = BrowseType.PLAYLIST,
                    )
                },
                onSyncCompleted = { viewModel.loadLibrary() },
                onCoverReset = { browseId, fallbackUrl ->
                    viewModel.updateOfflinePlaylistCoverInOpenPages(browseId, fallbackUrl)
                },
                onNotice = onNotice,
                onOpenLogin = { showSpotifyLogin = true },
                onOpenTokenSetup = { showSpotifyCanvasAuth = true },
                refreshing = spotifyRefreshing,
                onRefresh = { folderUri ->
                    val cookie = AppSettings.spotifySpdcToken.value
                    if (cookie.isNotBlank()) {
                        onTriggerSpotifyPull()
                        if (folderUri.isNullOrBlank()) {
                            com.music.bitchord.data.spotify.SpotifySnapshotCache.ensureMenuLoaded(
                                context,
                                cookie,
                                force = true,
                            )
                        } else {
                            com.music.bitchord.data.spotify.SpotifySnapshotCache.ensureFolderLoaded(
                                context,
                                cookie,
                                folderUri,
                                force = true,
                            )
                        }
                    }
                },
                pullState = spotifyPull,
                contentPadding = contentPadding,
            )
            AppRoute.Qobuz -> {
                val qobuzMenuState by com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache.menuState
                    .collectAsStateWithLifecycle()
                QobuzLibraryScreen(
                    onOpenItem = { item ->
                        val accountKey = com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache.currentAccountKey()
                        val customCover = com.music.bitchord.data.sources.qobuz.QobuzCustomCoverStore
                            .coverUrlFor(context, accountKey, item.id)
                        viewModel.openDetail(
                            browseId = com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache.browseIdFor(item),
                            title = if (item.isFavoriteTracks) {
                                context.getString(R.string.qobuz_favorites_playlist_title)
                            } else {
                                item.name
                            },
                            subtitle = item.subtitle ?: context.getString(R.string.qobuz),
                            thumbnailUrl = customCover ?: item.imageUrl,
                            type = if (item.isAlbum) BrowseType.ALBUM else BrowseType.PLAYLIST,
                        )
                    },
                    onOpenSyncedPlaylist = { browseId, title ->
                        viewModel.openDetail(
                            browseId = browseId,
                            title = title,
                            subtitle = context.getString(R.string.qobuz),
                            thumbnailUrl = null,
                            type = BrowseType.PLAYLIST,
                        )
                    },
                    onSyncCompleted = { viewModel.loadLibrary() },
                    onCoverReset = { browseId, fallbackUrl ->
                        viewModel.updateOfflinePlaylistCoverInOpenPages(browseId, fallbackUrl)
                    },
                    onNotice = onNotice,
                    onOpenLogin = { showQobuzAccount = true },
                    refreshing = qobuzMenuState.refreshing,
                    onRefresh = {
                        com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache.ensureMenuLoaded(
                            context,
                            forceRefresh = true,
                        )
                    },
                    pullState = spotifyPull,
                    contentPadding = contentPadding,
                )
            }
            AppRoute.Discord -> DiscordScreen(
                song = player.song,
                positionMs = player.position.positionMs,
                durationMs = player.durationMs,
                onOpenLogin = { DiscordOAuthFlow.startLogin(context) },
                onOpenDialog = { discordDialog = it },
                contentPadding = contentPadding,
            )
            AppRoute.AccountScrobbling -> AccountAndScrobblingScreen(
                signedIn = signedIn,
                account = account,
                channelName = selectedChannelName,
                onSignIn = onSignIn,
                onSwitchChannel = {
                    viewModel.loadChannels()
                    showAccountSelector = true
                },
                onSignOut = { viewModel.signOut() },
                onOpenListenBrainzLogin = { showListenBrainzLogin = true },
                onOpenDiscord = { navigator.push(AppRoute.Discord) },
                onOpenSpotify = { navigator.push(AppRoute.Spotify) },
                onOpenQobuz = { navigator.push(AppRoute.Qobuz) },
                contentPadding = contentPadding,
            )
            AppRoute.Sources -> SourcesScreen(
                contentPadding = contentPadding,
                onEditSource = { editingSource = it },
                onImportSources = { importingSources = true },
                onChooseSourceQuality = { choosingSourceQuality = it },
                onOpenQobuzAccount = { showQobuzAccount = true },
                onEditWebDav = { showWebDavEditor = true },
                onEditSmb = { showSmbEditor = true },
                onEditJellyfin = { showJellyfinEditor = true },
                onEditSubsonic = { showSubsonicEditor = true },
                onConfirmJioSaavn = { confirmJioSaavn = true },
            )
            AppRoute.Downloads -> DownloadManagerPage(
                onCleared = { navigator.pop() },
                contentPadding = contentPadding,
            )
            AppRoute.WearOs -> WearOsScreen(contentPadding = contentPadding)
            AppRoute.DriveBackup -> DriveBackupScreen(
                contentPadding = contentPadding,
                onOpenDevices = { navigator.push(AppRoute.DriveDevices) },
                onConfirmDisconnect = { driveAlerts.disconnect = true },
                onConfirmRemove = { driveAlerts.remove = it },
                onRename = { driveAlerts.renaming = it },
            )
            AppRoute.DriveDevices -> DriveDevicesScreen(
                contentPadding = contentPadding,
                onConfirmRestore = { driveAlerts.restore = it },
                onDone = { navigator.pop() },
            )
            AppRoute.ListenTogether -> ListenTogetherScreen(
                signedIn = signedIn,
                inviteCode = activeJamInviteCode,
                inviteServer = activeJamInviteServer,
                onInviteHandled = onClearJamInvite,
                onSignIn = onSignIn,
                contentPadding = contentPadding,
                onEditServer = { editingPartyServer = true },
            )
            AppRoute.Equalizer -> EqualizerScreen(
                contentPadding = contentPadding,
                onOpenPresets = { navigator.push(AppRoute.EqualizerPresets) },
            )
            AppRoute.EqualizerPresets -> EqualizerPresetPage(
                onChosen = { navigator.pop() },
                contentPadding = contentPadding,
            )
            AppRoute.Extensions -> ExtensionsScreen(
                alerts = extensionAlerts,
                onOpenPage = { extension, page -> navigator.push(AppRoute.ExtensionPage(extension, page)) },
                contentPadding = contentPadding,
            )
            is AppRoute.ExtensionPage -> ExtensionPageHost(
                extensionId = pageRoute.extensionId,
                pageId = pageRoute.pageId,
                contentPadding = contentPadding,
                onGone = { if (navigator.visibleRoute() == pageRoute) navigator.pop() },
            )
            is AppRoute.SettingsChoice -> SettingsChoicePage(
                choice = pageRoute.choice,
                windowWidth = windowWidth,
                windowHeight = windowHeight,
                onChosen = { navigator.pop() },
                contentPadding = contentPadding,
                currentArtwork = rememberRemoteArtworkUrl(player.song),
                onOpenChoice = { navigator.push(AppRoute.SettingsChoice(it)) },
                onSpotifyCanvasAuth = { showSpotifyCanvasAuth = true },
            )
            AppRoute.Settings, is AppRoute.SettingsSection -> SettingsAdaptiveHost(
                section = (pageRoute as? AppRoute.SettingsSection)?.category,
                onOpenSection = { navigator.push(AppRoute.SettingsSection(it)) },
                onOpenChoice = { navigator.push(AppRoute.SettingsChoice(it)) },
                windowWidth = windowWidth,
                signedIn = signedIn,
                account = account,
                onSignIn = onSignIn,
                onSignOut = { viewModel.signOut() },
                onAccountScrobbling = { navigator.push(AppRoute.AccountScrobbling) },
                onEqualizer = { navigator.push(AppRoute.Equalizer) },
                onOpenReplay = onOpenReplay,
                onDriveBackup = { navigator.push(AppRoute.DriveBackup) },
                onLyricsSources = { showLyricsSources = true },
                onTranslationLanguage = { showTranslationLanguage = true },
                onSources = { navigator.push(AppRoute.Sources) },
                onListenTogether = { navigator.push(AppRoute.ListenTogether) },
                onWearOs = { navigator.push(AppRoute.WearOs) },
                onExtensions = { navigator.push(AppRoute.Extensions) },
                onSpotifyCanvasAuth = { showSpotifyCanvasAuth = true },
                onAppLanguage = { navigator.push(AppRoute.SettingsChoice(SettingsChoiceKind.APP_LANGUAGE)) },
                onEditSignatureApi = { editingSignatureApi = true },
                onOpenAudioPipeline = { showAudioPipeline = true },
                onConfirmJioSaavn = { confirmJioSaavn = true },
                contentPadding = contentPadding,
            )
            else -> Unit
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RadioRoutePage(
    viewModel: MainViewModel,
    signedIn: Boolean,
    account: Account?,
    listState: LazyListState,
    refreshing: Boolean,
    pullState: PullToRefreshState,
    onItemLongPress: (ShelfItem) -> Unit,
    onSignIn: () -> Unit,
    contentPadding: PaddingValues,
) {
    val mixesState by viewModel.mixes.collectAsStateWithLifecycle()
    LaunchedEffect(signedIn, account) {
        viewModel.onMixesShown()
    }
    MixesScreen(
        title = stringResource(R.string.radio),
        state = mixesState,
        signedIn = signedIn,
        listState = listState,
        onItemClick = { item ->
            item.browseId?.let { browseId ->
                viewModel.openDetail(
                    browseId = browseId,
                    title = item.title,
                    subtitle = item.subtitle,
                    thumbnailUrl = item.thumbnailUrl,
                )
            }
        },
        onItemLongPress = onItemLongPress,
        onRetry = viewModel::loadMixes,
        onSignIn = onSignIn,
        refreshing = refreshing,
        onRefresh = { viewModel.refresh(MainViewModel.Feed.MIXES) },
        pullState = pullState,
        contentPadding = contentPadding,
    )
}
