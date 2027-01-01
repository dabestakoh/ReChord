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
import com.music.bitchord.ui.components.chrome.LocalStartRailClearance
import com.music.bitchord.ui.components.chrome.endSafeInsets
import com.music.bitchord.ui.components.chrome.horizontalSafeInsets
import com.music.bitchord.ui.components.chrome.startSafeInsets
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
import com.music.bitchord.ui.components.AppAmbientBackdrop
import com.music.bitchord.ui.components.AppAmbientBackdropState
import com.music.bitchord.ui.components.LocalReleaseAmbientBackdrop
import com.music.bitchord.ui.components.dialogs.DownloadManagerPage
import com.music.bitchord.ui.components.rememberAppAmbientBackdropState
import com.music.bitchord.ui.theme.ArtworkPalette
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import androidx.compose.runtime.Stable

@OptIn(ExperimentalMaterial3Api::class)
@Stable
internal data class AppPageChromeHost(
    val shell: AppShellState,
    val viewModel: MainViewModel,
    val actions: AppPlaybackActions,
    val player: PlayerReads,
    val controller: MediaController?,
    val windowWidth: Dp,
    val windowHeight: Dp,
    val startRailClearance: Dp = 0.dp,
    val appBackdrop: LayerBackdrop,
    val reduceDynamicBlur: Boolean,
    val glassActive: Boolean,
    val glassSamplesBackdrop: Boolean,
    val reducePlayerMotion: Boolean,
    val artworkMotion: Boolean,
    val localOnly: Boolean,
    val listPadding: PaddingValues,
)

@Stable
internal data class AppPageAuthAndLabels(
    val signedIn: Boolean,
    val account: Account?,
    val exploreLabel: String,
    val historyLabel: String,
    val replayLabel: String,
    val searchLabel: String,
)

@Stable
internal data class AppPageDetailNav(
    val visibleEntry: RouteEntry?,
    val detail: DetailPage?,
    val detailStack: List<DetailPage>,
    val detailActiveShelf: HomeShelf?,
    val localRootPage: DetailPage?,
    val activeLocalPage: DetailPage?,
    val detailSongSorts: Map<String, SongSort>,
    val folderSortOf: (String) -> LocalMusicSort,
    val folderViewTypeOf: (String) -> LibraryViewType,
)

@OptIn(ExperimentalMaterial3Api::class)
@Stable
internal data class AppPageLibraryActions(
    val refreshing: Set<MainViewModel.Feed>,
    val pullStates: AppPullRefreshStates,
    val importLocalPlaylist: () -> Unit,
    val launchMediaPermission: () -> Unit,
)

@Stable
internal data class AppPageReplayHost(
    val replay: ReplayState,
    val setReplayPeriod: (ReplayPeriod) -> Unit,
    val replayCards: List<ReplayHeroCard>,
    val replayYearBadge: ReplayYearBadge?,
    val replayListState: LazyListState,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppPageHost(
    chrome: AppPageChromeHost,
    auth: AppPageAuthAndLabels,
    nav: AppPageDetailNav,
    library: AppPageLibraryActions,
    replayHost: AppPageReplayHost,
) {
    val shell = chrome.shell
    val viewModel = chrome.viewModel
    val navigator = viewModel.navigator
    LaunchedEffect(nav.visibleEntry?.id, nav.detail?.browseId, nav.detailActiveShelf, shell.selectedTab) {
        GlassMotion.nav.moved()
    }
    val homeSectionOrder by AppSettings.homeSectionOrder.collectAsStateWithLifecycle()
    LaunchedEffect(homeSectionOrder) {
        val previous = shell.lastHomeSectionOrder
        shell.lastHomeSectionOrder = homeSectionOrder
        if (shouldResetHomeScroll(previous, homeSectionOrder)) {
            shell.homeListState.scrollToItem(0, 0)
        }
    }
    val stackDepth = navigator.entries.count { it.route !is AppRoute.ArtistShelf } + nav.detailStack.size
    val target = when {
        nav.visibleEntry != null -> AppDestination.Route(nav.visibleEntry, depth = stackDepth)
        nav.detail != null -> AppDestination.Release(nav.detail.browseId, depth = stackDepth)
        else -> AppDestination.Tab(shell.selectedTab)
    }
    val ambientArtworkUrl = chrome.player.song?.let { song ->
        rememberRemoteArtworkUrl(song)
            ?: song.localAlbumArtwork?.takeIf(String::isNotBlank)
            ?: song.thumbnailUrl
    }
    // Hoisted once above AnimatedContent so route pushes never reset artwork color extraction
    // or flash; each non-Release page paints opaque background + this live palette so horizontal
    // slide transitions never ghost outgoing content underneath.
    val backdropState = rememberAppAmbientBackdropState(ambientArtworkUrl)
    AnimatedContent(
        targetState = target,
        contentKey = { it.key },
        transitionSpec = { pageTransitionSpec(chrome.reducePlayerMotion) },
        modifier = mainContentModifier(
            artworkScroll = shell.artworkScroll,
            reduceDynamicBlur = chrome.reduceDynamicBlur,
            hazeState = shell.hazeState,
            glassActive = chrome.glassActive,
            glassSamplesBackdrop = chrome.glassSamplesBackdrop,
            appBackdrop = chrome.appBackdrop,
            navBarScroll = shell.navBarScroll,
            coveredByPlayer = { shell.showNowPlaying && shell.playerDock.openFraction() >= 0.99f },
        ),
        label = "content",
    ) { destination ->
        val key = destination.key
        val pageRoute = (destination as? AppDestination.Route)?.entry?.route
        val live = when {
            destination is AppDestination.Release ->
                nav.detailStack.lastOrNull()?.takeIf { it.browseId == destination.browseId }
            (destination as? AppDestination.Tab)?.index == TAB_LOCAL ->
                nav.localRootPage
            else -> null
        }
        val held = remember(key) { mutableStateOf(live) }
        if (live != null) held.value = live
        val page = held.value
        val pageDetailListState = if ((destination as? AppDestination.Tab)?.index == TAB_LOCAL) {
            shell.localTabListState
        } else {
            remember(key) {
                shell.detailListStates.getOrPut(key) { LazyListState() }
            }
        }
        val nonShelfRouteCount = navigator.entries.count { it.route !is AppRoute.ArtistShelf }
        val shelfEntry = matchingArtistShelfEntry(
            destination = destination.withDepthOf(target),
            visibleEntry = navigator.visibleEntry(nav.detailStack.size),
            nonShelfRouteCount = nonShelfRouteCount,
        )
        val destinationActiveShelf = (shelfEntry?.route as? AppRoute.ArtistShelf)?.shelf
        val shelfKey = shelfEntry?.let { AppDestination.Route(it).key }.orEmpty()
        val pageShelfGridState = remember(shelfKey) {
            if (shelfKey.isEmpty()) null else shell.artistShelfGridStates.getOrPut(shelfKey) { LazyGridState() }
        }
        val pageShelfListState = remember(shelfKey) {
            if (shelfKey.isEmpty()) null else shell.artistShelfListStates.getOrPut(shelfKey) { LazyListState() }
        }
        PageDestinationSlot(
            barsMotion = chrome.artworkMotion && transition.targetState == EnterExitState.Visible,
            destination = destination,
            pageRoute = pageRoute,
            key = key,
            startRailClearance = chrome.startRailClearance,
            backdropState = backdropState,
            pageKeysSeen = shell.pageKeysSeen,
            pageStates = shell.pageStates,
        ) {
            when {
                pageRoute != null -> AppRoutePage(
                    pageRoute = pageRoute,
                    shell = shell,
                    viewModel = viewModel,
                    actions = chrome.actions,
                    player = chrome.player,
                    windowWidth = chrome.windowWidth,
                    windowHeight = chrome.windowHeight,
                    signedIn = auth.signedIn,
                    account = auth.account,
                    refreshing = library.refreshing,
                    pullStates = library.pullStates,
                    listPadding = chrome.listPadding,
                    replay = replayHost.replay,
                    setReplayPeriod = replayHost.setReplayPeriod,
                    replayListState = replayHost.replayListState,
                    historyLabel = auth.historyLabel,
                    replayLabel = auth.replayLabel,
                )
                page != null -> AppReleaseDetailPage(
                    page = page,
                    shell = shell,
                    viewModel = viewModel,
                    actions = chrome.actions,
                    player = chrome.player,
                    controller = chrome.controller,
                    windowWidth = chrome.windowWidth,
                    windowHeight = chrome.windowHeight,
                    signedIn = auth.signedIn,
                    activeLocalPage = nav.activeLocalPage,
                    detailActiveShelf = destinationActiveShelf,
                    pageDetailListState = pageDetailListState,
                    artistShelfGridState = pageShelfGridState,
                    artistShelfListState = pageShelfListState,
                    detailSongSorts = nav.detailSongSorts,
                    folderSortOf = nav.folderSortOf,
                    folderViewTypeOf = nav.folderViewTypeOf,
                    importLocalPlaylist = library.importLocalPlaylist,
                    launchMediaPermission = library.launchMediaPermission,
                    pullStates = library.pullStates,
                    listPadding = chrome.listPadding,
                )
                else -> AppTabPage(
                    tabIndex = (destination as? AppDestination.Tab)?.index ?: shell.selectedTab,
                    shell = shell,
                    viewModel = viewModel,
                    actions = chrome.actions,
                    player = chrome.player,
                    windowHeight = chrome.windowHeight,
                    localOnly = chrome.localOnly,
                    signedIn = auth.signedIn,
                    account = auth.account,
                    refreshing = library.refreshing,
                    homePull = library.pullStates.home,
                    libraryPull = library.pullStates.library,
                    listPadding = chrome.listPadding,
                    artworkMotion = chrome.artworkMotion,
                    replay = replayHost.replay,
                    replayCards = replayHost.replayCards,
                    replayYearBadge = replayHost.replayYearBadge,
                    exploreLabel = auth.exploreLabel,
                    searchLabel = auth.searchLabel,
                )
            }
        }
    }
}

/**
 * The page switcher keeps the destination a page was first shown as, and with
 * it that depth. Another tab can hold the same page at another depth, so the
 * page on screen takes its depth from [target]; one on its way out keeps its own.
 */
internal fun AppDestination.withDepthOf(target: AppDestination): AppDestination =
    if (this == target) target else this

internal fun matchingArtistShelfEntry(
    destination: AppDestination,
    visibleEntry: com.music.bitchord.ui.navigation.RouteEntry?,
    nonShelfRouteCount: Int = 0,
): com.music.bitchord.ui.navigation.RouteEntry? {
    val release = destination as? AppDestination.Release ?: return null
    val shelfRoute = visibleEntry?.route as? AppRoute.ArtistShelf ?: return null
    val expectedDepth = nonShelfRouteCount + visibleEntry.detailDepth
    return visibleEntry.takeIf { shelfRoute.browseId == release.browseId && release.depth == expectedDepth }
}

internal fun mainContentModifier(
    artworkScroll: NestedScrollConnection,
    reduceDynamicBlur: Boolean,
    hazeState: HazeState,
    glassActive: Boolean,
    glassSamplesBackdrop: Boolean,
    appBackdrop: LayerBackdrop,
    navBarScroll: NestedScrollConnection,
    coveredByPlayer: () -> Boolean = { false },
): Modifier = Modifier
    .clipToBounds()
    .nestedScroll(artworkScroll)
    .then(if (reduceDynamicBlur) Modifier else Modifier.hazeSource(hazeState))
    .then(
        if (glassActive) {
            Modifier
                .then(
                    if (glassSamplesBackdrop) {
                        Modifier.layerBackdrop(
                            backdrop = appBackdrop,
                            frozen = { GLASS_BACKDROP_FROZEN() || coveredByPlayer() },
                        )
                    } else {
                        Modifier
                    },
                )
                .nestedScroll(navBarScroll)
        } else {
            Modifier
        },
    )

@Composable
internal fun PageDestinationSlot(
    barsMotion: Boolean,
    destination: AppDestination,
    pageRoute: AppRoute?,
    key: String,
    startRailClearance: Dp = 0.dp,
    backdropState: AppAmbientBackdropState,
    pageKeysSeen: MutableSet<String>,
    pageStates: SaveableStateHolder,
    pageContent: @Composable () -> Unit,
) {
    val managesOwnHorizontalInsets = destination is AppDestination.Release ||
        (destination as? AppDestination.Tab)?.index == TAB_LOCAL
    val insetMod = if (managesOwnHorizontalInsets && pageRoute !is AppRoute.LibraryShowAll) {
        Modifier.fillMaxSize()
    } else if (startRailClearance > 0.dp) {
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(startSafeInsets)
            .padding(start = startRailClearance)
            .windowInsetsPadding(endSafeInsets)
    } else {
        Modifier.fillMaxSize().windowInsetsPadding(horizontalSafeInsets)
    }
    CompositionLocalProvider(
        LocalPlayingBarsMotion provides barsMotion,
        LocalStartRailClearance provides startRailClearance,
        LocalReleaseAmbientBackdrop provides if (destination is AppDestination.Release) backdropState else null,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            if (destination !is AppDestination.Release) {
                AppAmbientBackdrop(state = backdropState)
            }
            Box(insetMod) {
                if (destination is AppDestination.Tab) {
                    pageContent()
                } else {
                    pageKeysSeen += key
                    pageStates.SaveableStateProvider(key, pageContent)
                }
            }
        }
    }
}

private val GLASS_BACKDROP_FROZEN: () -> Boolean = {
    GlassMotion.nav.frozen() || GlassMotion.scroll.frozen()
}

internal fun AnimatedContentTransitionScope<AppDestination>.pageTransitionSpec(
    reduceAnimation: Boolean,
): ContentTransform {
    val initial = initialState
    val target = targetState
    if (initial is AppDestination.Tab && target is AppDestination.Tab) {
        if (reduceAnimation) {
            val forward = target.index >= initial.index
            return ContentTransform(
                targetContentEnter = slideInHorizontally(tween(150, easing = FastOutSlowInEasing)) {
                    if (forward) it / 5 else -it / 5
                },
                initialContentExit = slideOutHorizontally(tween(150, easing = FastOutSlowInEasing)) {
                    if (forward) -it / 5 else it / 5
                },
                targetContentZIndex = 1f,
            )
        }
        return ContentTransform(
            targetContentEnter = fadeIn(tween(140, easing = FastOutSlowInEasing)),
            initialContentExit = fadeOut(tween(110, easing = FastOutSlowInEasing)),
            targetContentZIndex = 1f,
        )
    }
    val isPush = target.depth >= initial.depth
    if (reduceAnimation) {
        return if (isPush) {
            ContentTransform(
                targetContentEnter = slideInHorizontally(tween(160, easing = FastOutSlowInEasing)) { it },
                initialContentExit = slideOutHorizontally(tween(160, easing = FastOutSlowInEasing)) { -it / 4 },
                targetContentZIndex = 1f,
            )
        } else {
            ContentTransform(
                targetContentEnter = slideInHorizontally(tween(160, easing = FastOutSlowInEasing)) { -it / 4 },
                initialContentExit = slideOutHorizontally(tween(160, easing = FastOutSlowInEasing)) { it },
                targetContentZIndex = 0f,
            )
        }
    }
    return if (isPush) {
        ContentTransform(
            targetContentEnter = fadeIn(tween(150, easing = FastOutSlowInEasing)),
            initialContentExit = ExitTransition.KeepUntilTransitionsFinished,
            targetContentZIndex = 1f,
        )
    } else {
        ContentTransform(
            targetContentEnter = EnterTransition.None,
            initialContentExit = fadeOut(tween(140, easing = FastOutSlowInEasing)),
            targetContentZIndex = 0f,
        )
    }
}
