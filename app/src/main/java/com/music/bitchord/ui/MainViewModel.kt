package com.music.bitchord.ui

import android.app.Application
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.music.bitchord.R
import com.music.bitchord.auth.AuthStore
import com.music.bitchord.auth.SignedIn
import com.music.bitchord.auth.GoogleAccountSession
import com.music.bitchord.auth.YouTubeProfile
import com.music.bitchord.auth.profileId
import com.music.bitchord.auth.sessionId
import com.music.bitchord.auth.adjacentProfile
import com.music.bitchord.data.AppUpdateChecker
import com.music.bitchord.data.playlists.LibrarySnapshotCache
import com.music.bitchord.data.local.LocalMediaRepository
import com.music.bitchord.data.LikeState
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.playlists.LikedOrderStore
import com.music.bitchord.data.playlists.OnlineLikeCoordinator
import com.music.bitchord.data.playlists.PlaylistMembershipIndex
import com.music.bitchord.data.playlists.PlaylistMutationCoordinator
import com.music.bitchord.data.playlists.PlaylistSnapshotCache
import com.music.bitchord.data.model.hasYouTubeIdentity
import com.music.bitchord.data.model.isYouTubeVideoId
import com.music.bitchord.data.playlist.PlaylistInsertPosition
import com.music.bitchord.data.playlist.PlaylistMetadata
import com.music.bitchord.data.playlist.dedupeSongsByVideoId
import com.music.bitchord.data.playlist.isNewestFirstPlaylist
import com.music.bitchord.data.playlist.playlistEntryKey
import com.music.bitchord.data.playlist.preservePlaylistAddedOrder
import com.music.bitchord.data.playlist.removePlaylistEntry
import com.music.bitchord.playback.SessionTasteFeedback
import com.music.bitchord.data.TopPicks
import com.music.bitchord.data.stats.ArtistFacts
import com.music.bitchord.data.AppleArtistPhotos
import com.music.bitchord.data.model.ArtistRef
import com.music.bitchord.data.model.TopPick
import com.music.bitchord.data.model.TopPickKind
import com.music.bitchord.data.stats.ListeningStats
import com.music.bitchord.data.stats.ReplayPeriod
import android.util.Log
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlin.coroutines.cancellation.CancellationException
import com.music.bitchord.data.model.SPOTIFY_MISSING_PREFIX
import com.music.bitchord.data.model.SPOTIFY_PENDING_PREFIX
import com.music.bitchord.data.spotify.SPOTIFY_PAGE_PREFIX
import com.music.bitchord.data.spotify.SpotifyImporter
import com.music.bitchord.data.spotify.SpotifyLibrary
import com.music.bitchord.data.spotify.SpotifyTrack
import com.music.bitchord.data.lyrics.EmbeddedLyrics
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.lyrics.LyricsRepository
import com.music.bitchord.data.lyrics.LyricsSource
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.ui.navigation.AppNavigator
import com.music.bitchord.ui.navigation.ReleasePages
import com.music.bitchord.data.innertube.Innertube
import com.music.bitchord.data.innertube.PlaybackTracker
import com.music.bitchord.data.innertube.StreamResolver
import com.music.bitchord.auth.CapturedSession
import com.music.bitchord.auth.WebSessionMode
import com.music.bitchord.auth.BrowserSession
import com.music.bitchord.data.model.Account
import com.music.bitchord.data.model.AccountChannel
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.DetailPage
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.KeyedMix
import com.music.bitchord.data.model.withoutRepeatsOf
import com.music.bitchord.data.model.LibraryPage
import com.music.bitchord.data.model.LibraryState
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.data.model.MoodGenre
import com.music.bitchord.data.model.MoodGenreSection
import com.music.bitchord.data.model.PlaylistPrivacy
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.SongMenu
import com.music.bitchord.data.model.SubscriptionState
import com.music.bitchord.data.model.UiState
import com.music.bitchord.data.model.UserPlaylist
import com.music.bitchord.data.model.SearchHistoryEntity
import com.music.bitchord.data.model.EntityType
import com.music.bitchord.data.settings.SearchHistory
import com.music.bitchord.download.Downloads
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.music.bitchord.data.sources.AddonSource
import com.music.bitchord.data.sources.SourceKind
import com.music.bitchord.data.sources.SourceRegistry
import com.music.bitchord.data.sources.SourceResolver
import com.music.bitchord.data.sources.TrackMatcher
import com.music.bitchord.playback.cache.AudioCache
import com.music.bitchord.playback.queue.BoundedContextRequests
import com.music.bitchord.playback.resolve.DirectSourceGate
import com.music.bitchord.playback.contextEntryKey
import com.music.bitchord.playback.resolve.StreamChoice
import com.music.bitchord.ui.screens.CACHE_FOLDER_BROWSE_ID
import com.music.bitchord.data.local.LocalGroup
import com.music.bitchord.data.local.LocalGroups
import com.music.bitchord.data.playlists.OfflinePlaylists
import com.music.bitchord.data.local.matchesSearch
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import com.music.bitchord.ui.viewmodel.AccountSessionViewModelDelegate
import com.music.bitchord.ui.viewmodel.FeedViewModelDelegate
import com.music.bitchord.ui.viewmodel.LocalLibraryViewModelDelegate
import com.music.bitchord.ui.viewmodel.LyricsViewModelDelegate
import com.music.bitchord.ui.viewmodel.PlaylistManagementViewModelDelegate
import com.music.bitchord.ui.viewmodel.SearchViewModelDelegate

/** What the Search tab searches: YouTube Music, or the Local Music folder on this device. */
enum class SearchSource { YOUTUBE, LIBRARY, ADDONS }

class MainViewModel(app: Application) : AndroidViewModel(app) {

    internal val authStore = AuthStore(app)

    // Process-wide, so the playback service offers Like on the same tracks.
    internal val _signedIn = SignedIn.state(app)
    val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    // Shared state holders owned by MainViewModel and observed by internal delegates.
    // Declared ahead of all delegates so none receive an uninitialized reference.
    internal val _history = MutableStateFlow<UiState<List<Song>>>(UiState.Loading)
    val history: StateFlow<UiState<List<Song>>> = _history.asStateFlow()

    internal val _refreshingDetailIds = MutableStateFlow<Set<String>>(emptySet())
    val refreshingDetailIds: StateFlow<Set<String>> = _refreshingDetailIds.asStateFlow()

    internal val _library = MutableStateFlow<UiState<LibraryPage>>(UiState.Loading)
    val library: StateFlow<UiState<LibraryPage>> = _library.asStateFlow()

    /**
     * Album / artist / playlist pages, as a stack — opening an artist from an
     * album page and pressing back returns to the album, not to search. The
     * stacks of the tabs not on screen are held beside it, and every load and
     * edit below reaches them too — see [ReleasePages].
     */
    internal val releasePages = ReleasePages<DetailPage> { it.browseId }
    val detailStack: StateFlow<List<DetailPage>> = releasePages.open

    /**
     * The open track menu's account state, or null while it is still being
     * fetched. Only one menu can be open at a time, so one slot is enough.
     */
    internal val _songMenu = MutableStateFlow<SongMenu?>(null)
    val songMenu: StateFlow<SongMenu?> = _songMenu.asStateFlow()

    internal var songMenuJob: Job? = null

    /** In-flight liked-library continuation sync — see [syncLikedMusic]. */
    internal var likedSyncJob: Job? = null

    /** The account's own playlists, for the picker and the library tab. */
    internal val _playlists = MutableStateFlow<List<UserPlaylist>>(emptyList())
    val playlists: StateFlow<List<UserPlaylist>> = _playlists.asStateFlow()

    internal val _playlistsLoading = MutableStateFlow(false)
    val playlistsLoading: StateFlow<Boolean> = _playlistsLoading.asStateFlow()

    /**
     * Which playlists in this account's library the account actually made, by
     * browse id — see [com.music.bitchord.data.innertube.InnertubeParser.parsePlaylistOwned].
     */
    internal val _playlistOwned = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val playlistOwned: StateFlow<Map<String, Boolean>> = _playlistOwned.asStateFlow()

    /**
     * Picker playlist list that hides playlists already confirmed non-owned
     * (`_playlistOwned[browseId] == false`), while keeping uninspected playlists
     * permissive so newly created or unvisited owned playlists are never hidden.
     */
    val editablePickerPlaylists: StateFlow<List<UserPlaylist>> =
        combine(_playlists, _playlistOwned) { list, owned ->
            list.filter { owned[it.browseId] != false }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // ---- Internal feature delegates -----------------------------------------

    internal val accountDelegate: AccountSessionViewModelDelegate = AccountSessionViewModelDelegate(
        authStore = authStore,
        scope = viewModelScope,
        signedInState = _signedIn,
        libraryState = _library,
        historyState = _history,
        playlistsState = _playlists,
        playlistsLoadingState = _playlistsLoading,
        playlistOwnedState = _playlistOwned,
        songMenuState = _songMenu,
        cancelLikedSync = { likedSyncJob?.cancel() },
        clearOwnershipInFlight = { playlistManagementDelegate.clearOwnershipInFlight() },
        resetFeedsForListenerChange = { clearExplore -> feedDelegate.resetForListenerChange(clearExplore) },
        forgetTrails = { navigator.forgetTrails() },
        reloadFeedsAndLibraryForAccount = {
            feedDelegate.reloadExploreIfRequested()
            feedDelegate.loadHome()
            loadLibrary()
            loadPlaylists()
        },
        loadHomeAfterSignOut = { feedDelegate.loadHome() },
    )

    internal val localDelegate: LocalLibraryViewModelDelegate = LocalLibraryViewModelDelegate(
        app = app,
        scope = viewModelScope,
        releasePages = releasePages,
        onLibrarySongsCleared = { searchDelegate.clearLibrarySongs() },
        onIndexedLocalSongsUpdated = { songs -> searchDelegate.onIndexedLocalSongsUpdated(songs) },
        text = ::text,
    )

    internal val searchDelegate: SearchViewModelDelegate = SearchViewModelDelegate(
        app = app,
        scope = viewModelScope,
        signedIn = signedIn,
        indexedOrFetchLocalMusic = localDelegate::indexedOrFetchLocalMusic,
        text = ::text,
        friendlyError = { it.friendly() },
    )

    private val lyricsDelegate: LyricsViewModelDelegate = LyricsViewModelDelegate(
        app = app,
        scope = viewModelScope,
    )

    internal val feedDelegate: FeedViewModelDelegate = FeedViewModelDelegate(
        app = app,
        scope = viewModelScope,
        signedIn = signedIn,
        listenerKey = accountDelegate::listenerKey,
        playlistCacheListener = accountDelegate::playlistCacheListener,
        playlistsProvider = { _playlists.value },
        libraryProvider = { _library.value },
        fetchLibrary = ::fetchLibrary,
        fetchHistory = { identity -> fetchHistoryInPlace(identity, forceRefresh = true) },
        text = ::text,
        friendlyError = { it.friendly() },
    )

    internal val playlistManagementDelegate: PlaylistManagementViewModelDelegate = PlaylistManagementViewModelDelegate(
        app = app,
        scope = viewModelScope,
        signedIn = signedIn,
        libraryState = _library,
        releasePages = releasePages,
        playlistsState = _playlists,
        playlistOwnedState = _playlistOwned,
        playlistCacheListener = accountDelegate::playlistCacheListener,
        requireSignIn = { requireSignIn() },
        markLibraryStale = { libraryStale = true },
        setPlaylistTitle = { p, t -> setPlaylistTitle(p, t) },
        syncPlaylistPresentation = { id, t, c, d -> syncPlaylistPresentation(id, t, c, d) },
        editPlaylistShelf = { edit -> editPlaylistShelf(edit) },
        showPlaylistEditFailure = { showPlaylistEditFailure() },
        closeDetailsFor = ::closeDetailsFor,
        applyLocalPlaylistAdds = { browseId, items, prepend -> applyLocalPlaylistAdds(browseId, items, prepend) },
    )

    // ---- Delegated public StateFlows ----------------------------------------

    val home: StateFlow<UiState<List<HomeShelf>>> = feedDelegate.home
    val homeLoadingMore: StateFlow<Boolean> = feedDelegate.homeLoadingMore
    val homeRecentlyPlayedLoading: StateFlow<Boolean> = feedDelegate.homeRecentlyPlayedLoading
    val topPicks: StateFlow<List<TopPick>?> = feedDelegate.topPicks
    val topPicksLoading: StateFlow<Boolean> = feedDelegate.topPicksLoading
    val explore: StateFlow<UiState<List<MoodGenreSection>>> = feedDelegate.explore
    val exploreReleases: StateFlow<List<ShelfItem>> = feedDelegate.exploreReleases
    val mixes: StateFlow<UiState<List<KeyedMix>>> = feedDelegate.mixes
    val selectedMoodGenre: StateFlow<MoodGenre?> = feedDelegate.selectedMoodGenre
    val moodGenreShelves: StateFlow<UiState<List<HomeShelf>>> = feedDelegate.moodGenreShelves
    val refreshing: StateFlow<Set<Feed>> = feedDelegate.refreshing

    val query: StateFlow<String> = searchDelegate.query
    val results: StateFlow<UiState<List<SearchResult>>?> = searchDelegate.results
    val filter: StateFlow<SearchFilter> = searchDelegate.filter
    val searchLoadingMore: StateFlow<Boolean> = searchDelegate.searchLoadingMore
    val searchScrollReset: StateFlow<Int> = searchDelegate.searchScrollReset
    val suggestions: StateFlow<List<String>> = searchDelegate.suggestions
    val typeaheadResults: StateFlow<List<SearchResult>> = searchDelegate.typeaheadResults
    val searchSource: StateFlow<SearchSource> = searchDelegate.searchSource
    val addonResults: StateFlow<UiState<List<Song>>?> = searchDelegate.addonResults
    val addonSearchHistory: StateFlow<List<String>> = searchDelegate.addonSearchHistory
    val libraryResults: StateFlow<UiState<List<Song>>?> = searchDelegate.libraryResults
    val searchHistory: StateFlow<List<SearchHistoryEntity>> = searchDelegate.searchHistory

    fun removeAddonSearch(query: String) = searchDelegate.removeAddonSearch(query)
    fun clearAddonSearchHistory() = searchDelegate.clearAddonSearchHistory()

    val lyrics: StateFlow<List<LyricLine>?> = lyricsDelegate.lyrics
    val lyricsSource: StateFlow<LyricsSource?> = lyricsDelegate.lyricsSource
    val lyricsChecked: StateFlow<Boolean> = lyricsDelegate.lyricsChecked
    val lyricsProviderStates: StateFlow<Map<LyricsSource, LyricsProviderState>> = lyricsDelegate.lyricsProviderStates

    fun lyricsForVideoAlignment(videoId: String): List<LyricLine> =
        lyricsDelegate.lyricsForVideoAlignment(videoId)

    fun loadLyrics(
        videoId: String,
        title: String,
        artist: String,
        durationMs: Long,
        album: String? = null,
        localUri: String? = null,
    ) = lyricsDelegate.loadLyrics(videoId, title, artist, durationMs, album, localUri)

    fun selectLyricsProvider(source: LyricsSource) = lyricsDelegate.selectLyricsProvider(source)

    val account: StateFlow<Account?> = accountDelegate.account
    val channels: StateFlow<List<AccountChannel>> = accountDelegate.channels
    val channelsLoading: StateFlow<Boolean> = accountDelegate.channelsLoading
    val selectedChannelKey: StateFlow<String?> = accountDelegate.selectedChannelKey
    val selectedChannelName: StateFlow<String?> = accountDelegate.selectedChannelName
    val googleAccounts: StateFlow<List<GoogleAccountSession>> = accountDelegate.googleAccounts
    val activeAccountId: StateFlow<String?> = accountDelegate.activeAccountId
    val activeProfileId: StateFlow<String?> = accountDelegate.activeProfileId
    val accountSwitching: StateFlow<Boolean> = accountDelegate.accountSwitching

    val localRootPage: StateFlow<DetailPage> = localDelegate.localRootPage

    /**
     * The app's back stack: the routes pushed over the tabs, interleaved with
     * [detailStack]. Held here so it survives a configuration change along
     * with the release pages it is ordered against.
     */
    val navigator = AppNavigator(
        detailDepth = { releasePages.open.value.size },
        popDetail = ::closeDetail,
        clearDetails = ::clearDetail,
        parkDetails = releasePages::park,
        restoreDetails = releasePages::restore,
        dropParkedDetails = { tab ->
            if (tab == null) releasePages.dropAllParked() else releasePages.dropParked(tab)
        },
    )

    /** Every release page held, on screen or under another tab. */
    val heldPageIds: StateFlow<Set<String>> = releasePages.heldIds

    /** UI-side continuation fetches that can be handed to the playback service. */
    internal val fillInJobs = mutableMapOf<String, Job>()

    internal val _releaseLibrary = MutableStateFlow<Map<String, LibraryState>>(emptyMap())

    /**
     * Library state of releases that are only a card on some page — the artist
     * page's top release — keyed by browse id. They have no page of their own on
     * the stack to carry it, so it is read off the release and kept here.
     */
    val releaseLibrary: StateFlow<Map<String, LibraryState>> = _releaseLibrary.asStateFlow()

    /** Reads whether the release [browseId] is saved, once; a no-op if already known. */
    fun loadReleaseLibrary(browseId: String) {
        if (browseId in _releaseLibrary.value) return
        viewModelScope.launch {
            YtMusicRepository.releaseLibraryState(browseId).getOrNull()?.let { state ->
                _releaseLibrary.value += (browseId to state)
            }
        }
    }

    /** Saves the release [browseId] to the library or takes it out, as [toggleLibrary] does for a page. */
    fun toggleReleaseLibrary(browseId: String) {
        if (!requireSignIn()) return
        viewModelScope.launch {
            val current = _releaseLibrary.value[browseId]
                ?: YtMusicRepository.releaseLibraryState(browseId).getOrNull()
                ?: return@launch
            val target = !current.saved
            _releaseLibrary.value += (browseId to current.copy(saved = target))
            if (YtMusicRepository.setSaved(current.playlistId, target).isSuccess) {
                libraryStale = true
            } else {
                _releaseLibrary.value += (browseId to current)
            }
        }
    }


    /** Set once per launch if GitHub has a release newer than this build. */
    val updateAvailable: StateFlow<AppUpdateChecker.UpdateInfo?> = AppUpdateChecker.available

    // ---- Ratings, library and playlists -------------------------------------

    /**
     * Ratings this session has set, which win over whatever the library feed
     * last said.
     *
     * Kept apart from the library rather than folded into it because the two
     * answer different questions: Liked Music is what YouTube knew when the
     * page was fetched, and this is what the user has done since. Layering
     * them ([likeStatuses]) means a tap shows immediately without the library
     * having to be re-fetched, and a later refresh can't undo it.
     */
    /** Every rating known for this account: the library's, then this session's. */
    val likeStatuses: StateFlow<Map<String, LikeStatus>> =
        combine(_library, LikeState.overrides) { library, overrides ->
            val liked = (library as? UiState.Success)?.data?.likedSongs
                ?.associate { it.videoId to LikeStatus.LIKE }
                .orEmpty()
            liked + overrides
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun likeStatusOf(videoId: String): LikeStatus =
        likeStatuses.value[videoId] ?: LikeStatus.INDIFFERENT


    fun setLike(videoId: String, status: LikeStatus, song: Song? = null) = setLikeImpl(videoId, status, song)

    fun toggleLike(videoId: String, song: Song? = null) = setLike(
        videoId,
        if (likeStatusOf(videoId) == LikeStatus.LIKE) LikeStatus.INDIFFERENT else LikeStatus.LIKE,
        song,
    )

    fun toggleDislike(videoId: String): LikeStatus? = toggleDislikeImpl(videoId)

    fun toggleLibrary(browseId: String) = playlistManagementDelegate.toggleLibrary(browseId)

    fun toggleLocalArtistFavorite(browseId: String) = localDelegate.toggleFavoriteArtist(browseId)

    fun toggleSubscription(browseId: String) = toggleSubscriptionImpl(browseId)

    fun loadSongMenu(videoId: String?) = loadSongMenuImpl(videoId)

    fun loadPlaylists() = loadPlaylistsImpl()

    fun onlineDuplicatePlaylistIds(
        playlists: List<UserPlaylist>,
        songs: Collection<Song>,
    ): Set<String> = playlistManagementDelegate.onlineDuplicatePlaylistIds(playlists, songs)

    fun addToPlaylists(
        playlists: List<UserPlaylist>,
        song: Song,
        allowDuplicates: Boolean = false,
        onResult: (added: Int, alreadyThere: Int, failed: Int) -> Unit = { _, _, _ -> },
    ) = addToPlaylistsImpl(playlists, song, allowDuplicates, onResult)

    fun addSongsToPlaylists(
        playlists: List<UserPlaylist>,
        songs: List<Song>,
        allowDuplicates: Boolean = false,
        onResult: (added: Int, alreadyThere: Int, failed: Int) -> Unit = { _, _, _ -> },
    ) = addSongsToPlaylistsImpl(playlists, songs, allowDuplicates, onResult)

    internal suspend fun knownPlaylistSongs(browseId: String): List<Song> =
        playlistManagementDelegate.knownPlaylistSongs(browseId)


    fun createPlaylist(
        title: String,
        privacy: PlaylistPrivacy,
        song: Song? = null,
        onResult: (Boolean) -> Unit = {},
    ) = createPlaylistImpl(title, privacy, song, onResult)

    fun createPlaylist(
        title: String,
        privacy: PlaylistPrivacy,
        songs: List<Song>,
        onResult: (added: Int, alreadyThere: Int, failed: Int) -> Unit,
    ) = createPlaylistImpl(title, privacy, songs, onResult)

    fun createPlaylistWithVideoIds(
        title: String,
        privacy: PlaylistPrivacy,
        videoIds: List<String>,
        songs: List<Song> = emptyList(),
        forceLocal: Boolean = false,
        coverUrl: String? = null,
        onResult: ((browseId: String?, title: String, savedLocally: Boolean) -> Unit)? = null,
    ) = createPlaylistWithVideoIdsImpl(title, privacy, videoIds, songs, forceLocal, coverUrl, onResult)

    fun removeFromPlaylist(
        browseId: String,
        song: Song,
        onRemoved: (resolvedSetVideoId: String?) -> Unit = {},
    ) = removeFromPlaylistImpl(browseId, song, onRemoved)

    fun addSuggestedSong(browseId: String, song: Song) = addSuggestedSongImpl(browseId, song)


    fun renamePlaylist(playlist: UserPlaylist, title: String) =
        playlistManagementDelegate.renamePlaylist(playlist, title)

    fun setOnlinePlaylistCover(
        playlist: UserPlaylist,
        jpegBytes: ByteArray,
        onResult: (Result<String?>) -> Unit = {},
    ) = playlistManagementDelegate.setOnlinePlaylistCover(playlist, jpegBytes, onResult)

    internal fun applyLikedOrderIfNeeded(
        browseId: String,
        listener: String?,
        songs: List<Song>,
    ): List<Song> = playlistManagementDelegate.applyLikedOrderIfNeeded(browseId, listener, songs)

    fun hasCustomLikedOrder(): Boolean = playlistManagementDelegate.hasCustomLikedOrder()
    fun hasCustomPlaylistOrder(browseId: String): Boolean = playlistManagementDelegate.hasCustomPlaylistOrder(browseId)
    fun saveCustomPlaylistOrder(browseId: String, reordered: List<Song>, onResult: (Boolean) -> Unit = {}) =
        playlistManagementDelegate.saveCustomPlaylistOrder(browseId, reordered, onResult)
    fun resetCustomPlaylistOrder(browseId: String, onOrderRestored: (List<Song>) -> Unit = {}, onResult: (Boolean) -> Unit = {}) =
        playlistManagementDelegate.resetCustomPlaylistOrder(browseId, onOrderRestored, onResult)
    fun retrySpotifyTrackMatch(browseId: String, song: Song, onResult: (Result<Song?>) -> Unit = {}) =
        playlistManagementDelegate.retrySpotifyTrackMatch(browseId, song, onResult)

    fun loadPlaylistEntries(playlist: UserPlaylist, onResult: (Result<List<Song>>) -> Unit) =
        playlistManagementDelegate.loadPlaylistEntries(playlist, onResult)

    fun reorderPlaylist(
        playlist: UserPlaylist,
        original: List<Song>,
        reordered: List<Song>,
        onResult: (Boolean) -> Unit = {},
    ) = playlistManagementDelegate.reorderPlaylist(playlist, original, reordered, onResult)

    fun resetLikedOrder(
        onOrderRestored: (List<Song>) -> Unit = {},
        onResult: (Boolean) -> Unit = {},
    ) = playlistManagementDelegate.resetLikedOrder(onOrderRestored = onOrderRestored, onResult = onResult)

    fun updateOfflinePlaylistCoverInOpenPages(browseId: String, coverUrl: String?) =
        localDelegate.updateOfflinePlaylistCoverInOpenPages(browseId, coverUrl)

    /** Refreshes open detail pages (Downloads, Offline Playlists, Local pages) after a tag or artwork edit. */
    fun onLocalSongMetadataUpdated(updated: Song, includeArtwork: Boolean = false) =
        localDelegate.onLocalSongMetadataUpdated(updated, includeArtwork = includeArtwork)

    /** Batch-refreshes open detail pages after one or more local tag/artwork edits. */
    fun onLocalSongsMetadataUpdated(updatedSongs: Collection<Song>, includeArtwork: Boolean = false) =
        localDelegate.onLocalSongsMetadataUpdated(updatedSongs, includeArtwork = includeArtwork)

    fun deletePlaylist(playlist: UserPlaylist, onDeleted: () -> Unit = {}) =
        playlistManagementDelegate.deletePlaylist(playlist, onDeleted)

    fun removeSavedPlaylist(browseId: String, onRemoved: () -> Unit = {}) =
        playlistManagementDelegate.removeSavedPlaylist(browseId, onRemoved)

    fun editablePlaylist(browseId: String?): UserPlaylist? =
        playlistManagementDelegate.editablePlaylist(browseId)

    fun resolvePlaylistOwnership(browseId: String?, force: Boolean = false) =
        playlistManagementDelegate.resolvePlaylistOwnership(browseId, force)

    internal fun setPlaylistOwned(browseId: String, owned: Boolean) =
        playlistManagementDelegate.setPlaylistOwned(browseId, owned)


    /**
     * Guards every account write. All of them are signed-in-only, and the UI
     * hides them for guests — this is the backstop for a session that expired
     * between the menu opening and the tap, surfacing a clear sign-in notice.
     */
    internal fun requireSignIn(notify: Boolean = true): Boolean {
        if (_signedIn.value) return true
        if (notify) {
            Toast.makeText(getApplication(), R.string.sign_in_youtube_music, Toast.LENGTH_SHORT).show()
        }
        return false
    }

    /**
     * Whether the library needs re-fetching. Set by every write above and
     * acted on when the tab is next opened, for the same reason [homeStale]
     * exists: rearranging a page under whoever is reading it is worse than
     * showing it a moment out of date.
     */
    internal var libraryStale = false

    /** Call when the library tab becomes visible. */
    fun onLibraryShown() {
        if (AppSettings.appMode.value == com.music.bitchord.data.settings.AppMode.LOCAL_ONLY) return
        loadPlaylists()
        if (!libraryStale) return
        libraryStale = false
        if (_library.value is UiState.Success) refresh(Feed.LIBRARY)
    }

    init {
        viewModelScope.launch {
            OnlineLikeCoordinator.events.collect { event ->
                applyConfirmedLikeEvent(event)
            }
        }
        viewModelScope.launch {
            com.music.bitchord.data.spotify.SpotifySnapshotCache.updates.collect { update ->
                val cookie = AppSettings.spotifySpdcToken.value
                if (update.accountKey != com.music.bitchord.data.spotify.SpotifySnapshotCache.accountKey(cookie)) {
                    return@collect
                }
                releasePages.edit { page ->
                    if (page.browseId != update.browseId || page.type != BrowseType.PLAYLIST) {
                        page
                    } else {
                        val existing = (page.songs as? UiState.Success)?.data
                        val nextSongs = when {
                            update.error != null && existing.isNullOrEmpty() ->
                                UiState.Error(update.error)
                            update.complete && update.songs.isEmpty() && existing.isNullOrEmpty() ->
                                UiState.Error(text(R.string.spotify_empty_tracks))
                            update.songs.isNotEmpty() -> UiState.Success(
                                playlistManagementDelegate.applyLikedOrderIfNeeded(
                                    update.browseId,
                                    playlistCacheListener(),
                                    update.songs,
                                ),
                            )
                            else -> page.songs
                        }
                        val spotifyCustomCover = com.music.bitchord.data.spotify.SpotifyCustomCoverStore.coverUrlFor(
                            getApplication(),
                            update.accountKey,
                            update.browseId.removePrefix(SPOTIFY_PAGE_PREFIX),
                        )
                        val nextArt = spotifyCustomCover
                            ?: update.coverUrl?.takeIf(String::isNotBlank)
                            ?: page.thumbnailUrl
                        val nextTitle = update.title?.takeIf(String::isNotBlank) ?: page.title
                        val nextSub = update.subtitle?.takeIf(String::isNotBlank) ?: page.subtitle
                        if (nextSongs == page.songs && nextArt == page.thumbnailUrl &&
                            nextTitle == page.title && nextSub == page.subtitle
                        ) {
                            page
                        } else {
                            page.copy(
                                title = nextTitle,
                                subtitle = nextSub,
                                thumbnailUrl = nextArt,
                                songs = nextSongs,
                            )
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            combine(_playlists, AppSettings.appMode) { list, mode ->
                if (mode == com.music.bitchord.data.settings.AppMode.LOCAL_ONLY) {
                    Triple(mode, null as String?, emptyList<String>())
                } else {
                    Triple(mode, playlistCacheListener(), list.map { it.browseId })
                }
            }
                .distinctUntilChanged()
                .collect { (mode, listener, browseIds) ->
                    if (mode == com.music.bitchord.data.settings.AppMode.LOCAL_ONLY) {
                        PlaylistMembershipIndex.clearOnline()
                    } else {
                        PlaylistMembershipIndex.onOnlinePlaylistsChanged(getApplication(), listener, browseIds)
                    }
                }
        }
        viewModelScope.launch {
            PlaylistSnapshotCache.updates.collect { update ->
                if (update.listener != playlistCacheListener()) return@collect
                PlaylistMembershipIndex.onOnlinePlaylistSongsUpdated(
                    listener = update.listener,
                    browseId = update.browseId,
                    songs = update.songs,
                )
                update.owned?.let { setPlaylistOwned(update.browseId, it) }
                val presentedSongs = applyLikedOrderIfNeeded(update.browseId, update.listener, update.songs)
                if (update.browseId == YtMusicRepository.LIKED_MUSIC) {
                    if (update.isExternalSync &&
                        (update.addedVideoIds.isNotEmpty() || update.removedVideoIds.isNotEmpty())
                    ) {
                        val externalAdded = update.addedVideoIds.filterNot(OnlineLikeCoordinator::hasPendingMutation).toSet()
                        val externalRemoved = update.removedVideoIds.filterNot(OnlineLikeCoordinator::hasPendingMutation).toSet()
                        LikeState.applyExternalLikedDelta(externalAdded, externalRemoved)
                    }
                    if (update.complete) {
                        val library = (_library.value as? UiState.Success)?.data
                        if (library != null) {
                            val updatedLiked = presentedSongs.take(100)
                            if (library.likedSongs != updatedLiked) {
                                _library.value = UiState.Success(library.copy(likedSongs = updatedLiked))
                            }
                        }
                    }
                }
                if (update.complete) {
                    syncPlaylistPresentation(
                        browseId = update.browseId,
                        title = update.title,
                        subtitle = update.subtitle,
                        thumbnailUrl = update.thumbnailUrl,
                    )
                }
                releasePages.edit { page ->
                    if (page.browseId != update.browseId || page.type != BrowseType.PLAYLIST) {
                        page
                    } else {
                        val existing = (page.songs as? UiState.Success)?.data.orEmpty()
                        if (!update.complete && existing.size > presentedSongs.size) page
                        else {
                            // YouTube Music can change a playlist's collage
                            // after a song is removed. The snapshot already
                            // saves the new URL; it must also reach the page.
                            // Missing server metadata is never a reason to
                            // erase a valid cover or title.
                            val art = if (update.complete) {
                                update.thumbnailUrl?.takeIf(String::isNotBlank) ?: page.thumbnailUrl
                            } else page.thumbnailUrl
                            val title = if (update.complete) {
                                update.title?.takeIf(String::isNotBlank) ?: page.title
                            } else page.title
                            val subtitle = if (update.complete) {
                                update.subtitle?.takeIf(String::isNotBlank) ?: page.subtitle
                            } else page.subtitle
                            val library = if (update.complete) {
                                update.library ?: page.library
                            } else page.library
                            if (update.complete && page.continuation == null &&
                                existing == presentedSongs && art == page.thumbnailUrl &&
                                title == page.title && subtitle == page.subtitle &&
                                library == page.library) page
                            else page.copy(
                                songs = if (presentedSongs.isEmpty()) UiState.Error(text(R.string.no_tracks_here))
                                    else UiState.Success(presentedSongs.withArtwork(art)),
                                continuation = update.continuation,
                                thumbnailUrl = art,
                                title = title,
                                subtitle = subtitle,
                                library = library,
                            )
                        }
                    }
                }
            }
        }
        loadHome()
        // Explore waits for its tab (see [onExploreShown]). Stagger secondary
        // launch loads after frame 1 so Home gets uncontested CPU and
        // network sockets during cold start.
        if (_signedIn.value) {
            accountDelegate.loadAccount()
        }
        viewModelScope.launch {
            kotlinx.coroutines.delay(800)
            PlaylistSnapshotCache.schedule(app)
            if (_signedIn.value) {
                loadLibrary()
                loadPlaylists()
            }
        }
        viewModelScope.launch {
            kotlinx.coroutines.delay(1500)
            searchDelegate.ensurePipelinesStarted()
        }
        // Resume or roll back an account switch that died mid-flight.
        accountDelegate.recoverPendingAccountTransition()
        viewModelScope.launch {
            AppSettings.appMode.drop(1).collect { mode ->
                // What the other tabs were left on belongs to the mode being left.
                navigator.forgetTrails()
                if (mode == com.music.bitchord.data.settings.AppMode.ONLINE_AND_LOCAL) {
                    feedDelegate.loadHomeIfNotSuccess()
                    if (_signedIn.value) {
                        if (account.value == null) accountDelegate.loadAccount()
                        if (_library.value !is UiState.Success) loadLibrary()
                        loadPlaylists()
                    }
                }
            }
        }
        viewModelScope.launch {
            // drop(1): the current value is just the count so far, not a play.
            PlaybackTracker.registeredPlays.drop(1).collect {
                feedDelegate.onPlayRegistered()
            }
        }
        viewModelScope.launch {
            BoundedContextRequests.snapshot.collect { snapshot ->
                snapshot?.let { applyBoundedContextSnapshot(it) }
            }
        }
        localDelegate.ensureObserversStarted()
        viewModelScope.launch {
            kotlinx.coroutines.delay(2500)
            // A leftover APK only means "Install Now" for the session that
            // downloaded it — see AppUpdateChecker.clearCache.
            AppUpdateChecker.clearCache(getApplication())
            AppUpdateChecker.check()
        }
    }

    /**
     * Whether a play has been registered since the home feed was last fetched.
     *
     * The feed leads with listening history, so it's out of date the moment a
     * track starts — but re-fetching there would rearrange the page under
     * whoever is reading it, and the tab is usually in the background anyway.
     * It's re-fetched when the tab is next opened instead.
     */
    /** Call when the home tab becomes visible. */
    fun onHomeShown() = feedDelegate.onHomeShown()

    /** Dismisses a Featured card ("Not interested") and cools down its seed/artist. */
    fun dismissTopPick(pick: TopPick) = feedDelegate.dismissTopPick(pick)

    /** Permanently blocks/unblocks an artist from algorithmic recommendations. */
    fun toggleBlockArtist(artistName: String): Boolean = feedDelegate.toggleBlockArtist(artistName)

    /**
     * A feed that can be pulled down to refresh. Tracked per feed rather than
     * as one flag: a pull on Library while Home is still refreshing in the
     * background shouldn't leave the wrong tab showing a loader.
     */
    enum class Feed { HOME, EXPLORE, MOOD_GENRE, LIBRARY, MIXES, HISTORY }

    fun refresh(feed: Feed) = feedDelegate.refresh(feed)

    fun loadMixes() = feedDelegate.loadMixes()

    fun onMixesShown() = feedDelegate.onMixesShown()

    fun loadExplore() = feedDelegate.loadExplore()

    /** Call when the Explore tab becomes visible; loads it the first time. */
    fun onExploreShown() = feedDelegate.onExploreShown()

    fun openMoodGenre(item: MoodGenre) = feedDelegate.openMoodGenre(item)

    fun closeMoodGenre(): Boolean = feedDelegate.closeMoodGenre()

    /** Closes every release page over the tab on screen. */
    fun clearDetail() {
        releasePages.clear()
        navigator.onDetailStackShrunk(0)
    }

    fun loadHome() = feedDelegate.loadHome()

    fun refreshTopPicksIfStale() = feedDelegate.refreshTopPicksIfStale()

    suspend fun topPickQueue(pick: TopPick): Result<List<Song>> = feedDelegate.topPickQueue(pick)

    fun loadMoreHome() = feedDelegate.loadMoreHome()

    fun loadLibrary() {
        if (AppSettings.appMode.value == com.music.bitchord.data.settings.AppMode.LOCAL_ONLY) return
        if (!_signedIn.value) return
        val identity = listenerKey()
        if (_library.value !is UiState.Success) {
            _library.value = UiState.Loading
        }
        viewModelScope.launch {
            if (_library.value !is UiState.Success) {
                val cached = LibrarySnapshotCache.read(getApplication(), identity)
                if (cached != null && identity == listenerKey() && _library.value !is UiState.Success) {
                    _library.value = UiState.Success(cached)
                }
            }
            fetchLibrary(identity)
        }
    }

    private suspend fun fetchLibrary(identity: String?) {
        val next = YtMusicRepository.library().fold(
            onSuccess = { page ->
                // Liked Music is published with just its first page on the tab;
                // the rest of the collection is synced into LikeState here, in
                // this ViewModel's scope, so it is cancelled with the screen and
                // a liked track past the first page still reads as liked.
                page.likedContinuation?.let { token -> syncLikedMusic(identity, token) }
                val listener = playlistCacheListener()
                val reconciledLiked = PlaylistSnapshotCache.reconcileSongs(
                    listener = listener,
                    browseId = YtMusicRepository.LIKED_MUSIC,
                    serverSongs = page.likedSongs,
                    serverIsComplete = page.likedContinuation == null,
                )
                val presentedLiked = applyLikedOrderIfNeeded(
                    YtMusicRepository.LIKED_MUSIC,
                    listener,
                    reconciledLiked,
                )
                val reconciledShelves = LibrarySnapshotCache.reconcileLibraryShelves(
                    listener = listener,
                    serverShelves = page.shelves,
                    localPlaylists = _playlists.value,
                    existingLibrary = (_library.value as? UiState.Success)?.data,
                )
                if (listener != null) {
                    val shelfBrowseIds = reconciledShelves
                        .firstOrNull { it.title == YtMusicRepository.PLAYLISTS_SHELF }
                        ?.items?.mapNotNull { it.browseId }.orEmpty()
                    if (shelfBrowseIds.isNotEmpty()) {
                        val cachedOwned = PlaylistSnapshotCache.cachedOwnershipMap(
                            getApplication(),
                            listener,
                            shelfBrowseIds,
                        )
                        if (cachedOwned.isNotEmpty() && identity == listenerKey()) {
                            _playlistOwned.update { current -> cachedOwned + current }
                        }
                    }
                }
                val adjusted = page.copy(
                    shelves = reconciledShelves,
                    likedSongs = presentedLiked,
                    likedContinuation = null,
                )
                if (identity == listenerKey()) {
                    LibrarySnapshotCache.sync(getApplication(), identity, adjusted)
                }
                if (adjusted.isEmpty) UiState.Error(text(R.string.library_empty)) else UiState.Success(adjusted)
            },
            onFailure = { err ->
                (_library.value as? UiState.Success)?.takeIf { identity == listenerKey() }
                    ?: LibrarySnapshotCache.read(getApplication(), identity)?.let { UiState.Success(it) }
                    ?: UiState.Error(err.friendly())
            },
        )
        if (identity == listenerKey()) _library.value = next
    }

    /**
     * Follows Liked Music's continuation chain to exhaustion, seeding each
     * page's ids into [LikeState] so every liked track reads as liked.
     *
     * Scoped to [viewModelScope] — a re-fetch of the library cancels and
     * replaces it, and it dies with the screen. It only ever seeds ids, never
     * retaining the full songs for pages already behind the tab.
     *
     * [identity] is the listener this token belongs to, checked before every
     * page: [LikeState] is a single shared map, not scoped per account, so a
     * sync still in flight when the listener switches must stop rather than
     * go on seeding the old account's likes into the new one's session.
     */
    private fun syncLikedMusic(identity: String?, token: String) {
        likedSyncJob?.cancel()
        likedSyncJob = viewModelScope.launch {
            YtMusicRepository.syncLikedMusic(token) { next ->
                if (identity != listenerKey()) null else YtMusicRepository.moreSongs(next).getOrNull()
            }
        }
    }

    /**
     * The account's listening history.
     *
     * Loaded on each visit rather than cached: it is a page whose whole subject
     * is what happened most recently, and one that opened showing the state it
     * was in last time would be answering a different question. Guests get the
     * signed-out message straight away, since there is no account to have a
     * history on.
     */
    fun loadHistory() {
        if (!_signedIn.value) {
            _history.value = UiState.Error(text(R.string.history_sign_in_required))
            return
        }
        val identity = listenerKey()
        _history.value = UiState.Loading
        viewModelScope.launch {
            fetchHistoryInPlace(identity)
        }
    }

    internal suspend fun fetchHistoryInPlace(
        identity: String? = listenerKey(),
        forceRefresh: Boolean = false,
    ) {
        if (!_signedIn.value) {
            _history.value = UiState.Error(text(R.string.history_sign_in_required))
            return
        }
        if (forceRefresh) YtMusicRepository.invalidateHistoryCache()
        val next = YtMusicRepository.history().fold(
            onSuccess = { songs ->
                if (songs.isEmpty()) UiState.Error(text(R.string.history_empty))
                else UiState.Success(songs)
            },
            onFailure = { failure ->
                // Preserve existing visible tracks if a manual pull-to-refresh fails offline.
                (_history.value as? UiState.Success) ?: UiState.Error(failure.friendly())
            },
        )
        if (identity == listenerKey()) _history.value = next
    }

    /** Removes a track from the account's listening history via its feedback token. Optimistically removes it from the in-memory list on success; leaves the list untouched on failure. */
    fun removeFromHistory(token: String, onSuccess: () -> Unit = {}, onFailure: (Throwable) -> Unit = {}) {
        viewModelScope.launch {
            YtMusicRepository.removeFromHistory(token).onSuccess {
                // Optimistically remove only the first entry whose feedbackToken matches, so the list updates immediately without a loading flash
                val current = _history.value
                if (current is UiState.Success) {
                    _history.value = current.copy(data = current.data.filterNot { it.feedbackToken == token })
                }
                // Invalidate the in-memory history cache so the next load fetches fresh data from YouTube
                YtMusicRepository.invalidateHistoryCache()
                onSuccess()
            }.onFailure {
                // Keep the existing history list untouched — do NOT replace it with an error
                Log.w("BitChord", "removeFromHistory failed: ${it.message}")
                onFailure(it)
            }
        }
    }

    fun recordEntity(entity: SearchHistoryEntity) = searchDelegate.recordEntity(entity)

    fun recordSearch() = searchDelegate.recordSearch()

    fun searchFor(term: String) = searchDelegate.searchFor(term)

    fun removeSearch(id: String) = searchDelegate.removeSearch(id)

    fun clearSearchHistory() = searchDelegate.clearSearchHistory()

    fun onQueryChange(newValue: String) = searchDelegate.onQueryChange(newValue)

    fun submitSearch() = searchDelegate.submitSearch()

    fun setSearchSource(source: SearchSource) = searchDelegate.setSearchSource(source)

    fun loadLibrarySongs() = searchDelegate.loadLibrarySongs()

    fun onFilterChange(value: SearchFilter) = searchDelegate.onFilterChange(value)

    fun loadMoreSearchResults() = searchDelegate.loadMoreSearchResults()

    companion object {
        /** How many Spotify tracks are looked up on YouTube Music at once. */
        internal const val SPOTIFY_MATCH_PARALLELISM = 6

        /**
         * How long a keystroke waits before the typeahead is asked about it.
         *
         * Not the search's timer — searches aren't on a timer any more. This
         * one only stops a fast typist spending a round trip per letter, so it
         * wants to be as short as it can be while still collapsing a burst:
         * long enough that "cold" isn't four lookups, short enough that the
         * list is up by the time the thumb has left the key.
         */
        const val SUGGEST_DEBOUNCE_MS = 180L

        /**
         * Debounce for the parallel media-search pipeline. Slightly longer than
         * text suggestions so it doesn't fire on every single keystroke — a
         * full search is heavier than a suggestion request, and the UI only
         * needs a few results to fill the dropdown.
         */
        const val TYPEAHEAD_MEDIA_DEBOUNCE_MS = 350L

        /**
         * Maximum number of live media results shown in the typeahead dropdown.
         * Enough to give variety without making the list unscrollable.
         */
        const val TYPEAHEAD_MAX_RESULTS = 15

        const val SEARCH_CACHE_ENTRIES = 100

        /**
         * How long any one source gets to answer a search.
         *
         * Short on purpose: these run alongside the YouTube search, and their
         * only job is to be *there* when it lands. A home server reached over
         * a VPN that takes eight seconds has effectively not answered, and
         * holding the whole result list for it would make search feel worse
         * for the sake of results the user can still get by searching again.
         */
        const val SOURCE_SEARCH_TIMEOUT_MS = 4000L

        /** Enough to be worth scrolling, short enough not to bury YouTube's own rows. */
        const val SOURCE_SEARCH_LIMIT = 12

        /**
         * What a page with an empty listing says.
         *
         * Named because it is a state one can be got *out* of, not just a
         * message: an own playlist with nothing in it lands here, and adding the
         * first track to it has to be able to tell "this page is empty" apart
         * from "this page failed to load" — see [appendToOpenPlaylist].
         */

        /**
         * What a downloaded playlist's page says once the files under it are
         * gone.
         *
         * A record here outlives the folder it names — the user is expected to
         * manage Downloads with a file manager — so this is a state its page has
         * to be able to reach, not an error. Named because three places say it:
         * the page, its refresh, and the long-press menu that queues it without
         * opening it.
         */

        fun browseTypeOf(browseId: String, fallback: BrowseType = BrowseType.OTHER): BrowseType = when {
            // Built for playlists, but an album downloaded whole opens through
            // the same prefix, and its page should read as the album it is.
            browseId.startsWith(Downloads.PLAYLIST_PREFIX) ->
                Downloads.recordIdOf(browseId)
                    ?.let { Downloads.collections.value[it] }
                    ?.takeIf { !it.playlist }
                    ?.let { BrowseType.ALBUM }
                    ?: BrowseType.PLAYLIST
            browseId.startsWith(LocalGroups.PREFIX) -> LocalGroups.typeOf(browseId) ?: fallback
            browseId.startsWith(OfflinePlaylists.PREFIX) -> BrowseType.PLAYLIST
            browseId.startsWith(com.music.bitchord.data.spotify.LocalPlaylistStore.LOCAL_IMPORTED_PREFIX) -> BrowseType.PLAYLIST
            browseId.startsWith("UC") -> BrowseType.ARTIST
            browseId.startsWith("MPREb") || browseId.startsWith("VLOLAK") || browseId.startsWith("OLAK") -> BrowseType.ALBUM
            browseId.startsWith("VL") || browseId.startsWith("PL") -> BrowseType.PLAYLIST
            else -> fallback
        }
    }


    private val artistDiscographyHydrator = ArtistDiscographyHydrator(viewModelScope, releasePages)
    val artistAllSongsLoading: StateFlow<Set<String>> = artistDiscographyHydrator.loading

    fun loadAllArtistSongs(browseId: String) = artistDiscographyHydrator.loadAll(browseId)


    fun openDetail(
        browseId: String,
        title: String,
        subtitle: String = "",
        thumbnailUrl: String? = null,
        type: BrowseType = BrowseType.OTHER,
    ) = openDetailImpl(browseId, title, subtitle, thumbnailUrl, type)

    fun checkPlaylistAfterExternalReturn(browseId: String) = checkPlaylistAfterExternalReturnImpl(browseId)

    fun onAppForegroundReturn(openBrowseId: String?, onLibraryTab: Boolean) =
        onAppForegroundReturnImpl(openBrowseId, onLibraryTab)

    /** Online playlist browseIds currently syncing in the background (YouTube Music + Spotify). */
    val syncingPlaylists: StateFlow<Set<String>> = combine(
        PlaylistSnapshotCache.syncingBrowseIds,
        com.music.bitchord.data.spotify.SpotifySnapshotCache.syncingBrowseIds,
    ) { yt, sp -> yt + sp }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun refreshPlaylist(browseId: String) = refreshPlaylistImpl(browseId)

    fun refreshOnlineDetail(browseId: String) = refreshOnlineDetailImpl(browseId)

    fun openLocalGroup(group: LocalGroup) = localDelegate.openLocalGroup(group)

    /** Opens a Walkman Hub category (`local:cat:<TAB>`) on the navigation stack. */
    fun openLocalCategory(tab: com.music.bitchord.ui.screens.local.LocalFolderTab, title: String) =
        localDelegate.openLocalCategory(tab, title)

    /** Renames an open page in place — a device playlist, whose title is the store's. */
    fun retitleDetail(browseId: String, title: String) = localDelegate.retitleDetail(browseId, title)

    fun refreshLocalLibrary() = localDelegate.refreshLocalLibrary()

    fun ensureLocalIndexLoaded() = localDelegate.ensureLocalIndexLoaded()
    fun refreshLocalLibraryIfConfigured() = localDelegate.refreshLocalLibraryIfConfigured()

    fun forceFullLocalRescan() = localDelegate.forceFullLocalRescan()

    fun startLocalScanAll() = localDelegate.startLocalScanAll()

    fun startLocalScanFolders(
        mode: com.music.bitchord.data.settings.LocalMusicScanMode,
        folders: List<com.music.bitchord.data.settings.LocalScanFolder>,
        excluded: List<com.music.bitchord.data.settings.LocalScanFolder>,
    ) = localDelegate.startLocalScanFolders(mode, folders, excluded)

    fun cancelLocalScan() = localDelegate.cancelLocalScan()

    fun clearLocalLibrary() = localDelegate.clearLocalLibrary()

    fun reloadLocalDetail(browseId: String) = localDelegate.reloadLocalDetail(browseId)


    fun takePlaybackContext(browseId: String): DetailPage? = takePlaybackContextImpl(browseId)

    /**
     * Home and Explore cards don't say what they point at, and an artist
     * fetched as an album only yields the five songs on its landing page.
     * YouTube's browse ids are prefixed by kind, so use that.
     *
     * Public because the long-press menus ask the same question of a card
     * before offering to queue what is behind it — an artist is not a running
     * order, so it gets no queue actions.
     */
    fun browseTypeOf(browseId: String, fallback: BrowseType = BrowseType.OTHER): BrowseType =
        Companion.browseTypeOf(browseId, fallback)

    /**
     * Every track behind an album or playlist, handed to [onResult] once it is
     * all in.
     *
     * What a long-press on a card is acting on. A card has nothing but a browse
     * id — its page was never opened, so there is no track list anywhere to
     * read — and "add this album to the queue" means the whole album, so this
     * follows continuations to the end rather than taking the first page.
     *
     * Runs in [viewModelScope], not the caller's: the sheet the tap came from
     * closes immediately, and a three-hundred-track playlist must not be
     * abandoned halfway because of it.
     */
    fun collectSongs(
        browseId: String,
        artworkFallback: String? = null,
        onResult: (Result<List<Song>>) -> Unit,
    ) {
        viewModelScope.launch {
            val result = when (val local = localDelegate.localPageState(browseId)) {
                is UiState.Success -> Result.success(local.data)
                is UiState.Error -> Result.failure(IllegalStateException(local.message))
                UiState.Loading -> Result.failure(IllegalStateException(text(R.string.no_tracks_here)))
                null -> {
                    val listener = playlistCacheListener()
                    val cached = if (listener != null && PlaylistSnapshotCache.isPlaylist(browseId)) {
                        PlaylistSnapshotCache.read(getApplication(), listener, browseId)
                    } else null
                    val raw = if (cached != null) Result.success(cached.songs)
                    else YtMusicRepository.allSongs(browseId).map { rows ->
                        if (listener != null && PlaylistSnapshotCache.isPlaylist(browseId)) {
                            PlaylistSnapshotCache.reconcileSongs(listener, browseId, rows, serverIsComplete = true)
                        } else rows
                    }
                    raw.map { applyLikedOrderIfNeeded(browseId, listener, it) }
                }
            }
            onResult(result.map { it.withArtwork(artworkFallback) })
        }
    }

    /** Pops one page; returns false when there was nothing to pop. */
    fun closeDetail(): Boolean {
        if (!releasePages.pop()) return false
        navigator.onDetailStackShrunk(releasePages.open.value.size)
        return true
    }

    /** Removes every page for [browseId], from anywhere in the stack of any tab (e.g. after delete). */
    fun closeDetailsFor(browseId: String) = releasePages.remove(browseId, navigator::onPageRemoved)

    fun loadChannels(force: Boolean = false) = accountDelegate.loadChannels(force)

    fun selectChannel(channel: AccountChannel) = accountDelegate.selectChannel(channel)

    fun onWebSession(
        session: CapturedSession,
        mode: WebSessionMode,
        onComplete: (Boolean) -> Unit = {},
    ) = accountDelegate.onWebSession(session, mode, onComplete)

    fun selectProfile(accountId: String, selectedProfileId: String, supplied: YouTubeProfile? = null) =
        accountDelegate.selectProfile(accountId, selectedProfileId, supplied)

    fun stepProfile(forward: Boolean): Boolean = accountDelegate.stepProfile(forward)

    fun removeAccount(accountId: String) = accountDelegate.removeAccount(accountId)

    fun switchAccount(targetAccountId: String) = accountDelegate.switchAccount(targetAccountId)

    internal fun playlistCacheListener(): String? = accountDelegate.playlistCacheListener()

    internal fun listenerKey(): String? = accountDelegate.listenerKey()

    fun signOut() {
        LibrarySnapshotCache.clear(getApplication())
        accountDelegate.signOut()
    }

    internal fun Throwable.friendly(): String = when {
        message?.contains("resolve host", true) == true ||
            message?.contains("Unable to resolve", true) == true -> text(R.string.no_internet_connection)
        message?.contains("401") == true || message?.contains("403") == true ->
            text(R.string.youtube_request_rejected)
        else -> message ?: text(R.string.something_went_wrong)
    }

    internal fun text(id: Int): String = getApplication<Application>().getString(id)
}

/** Waits before each retry of a page's fill-in, as the service's own loader waits. */
internal val FILL_IN_RETRIES_MS = longArrayOf(2_000L, 5_000L, 15_000L)

/** [attempt], then again after each of [waitsMs] while it answers null; null if it never answers. */
internal suspend fun <T : Any> retryingOrNull(waitsMs: LongArray, attempt: suspend () -> T?): T? {
    attempt()?.let { return it }
    for (wait in waitsMs) {
        delay(wait)
        attempt()?.let { return it }
    }
    return null
}

/**
 * What one lyrics lookup for the playing track was made under. The order and
 * the syllable preference pick a different answer from the same providers, so
 * a change in either is a new lookup, as switching a source on or off is.
 */
/**
 * The in-memory listener cache is partitioned by identity.
 *
 * The account id comes first and the profile after it, so an account's entries are
 * exactly the keys carrying its `"<accountId>:"` prefix — which is what makes it
 * possible to drop one account's cached library without touching another's.
 */
internal fun listenerCacheKey(accountId: String, profileId: String): String = "$accountId:$profileId"

/** Every cache key still holding [accountId]'s listener data. */
internal fun listenerCacheKeysOf(keys: Collection<String>, accountId: String): List<String> =
    keys.filter { key -> key.startsWith("$accountId:") }

internal fun lyricsLookupKey(
    videoId: String,
    sources: Set<LyricsSource>,
    order: List<LyricsSource>,
): List<Any> = listOf(videoId, sources, order)
