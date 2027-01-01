package com.music.bitchord.ui.viewmodel

import android.app.Application
import android.util.Log
import com.music.bitchord.R
import com.music.bitchord.data.AppleArtistPhotos
import com.music.bitchord.data.LikeState
import com.music.bitchord.data.playlists.OfflinePlaylists
import com.music.bitchord.data.playlists.PlaylistSnapshotCache
import com.music.bitchord.data.ReChordStoreBridge
import com.music.bitchord.data.TopPicks
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.ArtistRef
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.KeyedMix
import com.music.bitchord.data.model.LibraryPage
import com.music.bitchord.data.model.MoodGenre
import com.music.bitchord.data.model.MoodGenreSection
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.TopPick
import com.music.bitchord.data.model.TopPickKind
import com.music.bitchord.data.model.UiState
import com.music.bitchord.data.model.UserPlaylist
import com.music.bitchord.data.model.withoutRepeatsOf
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.stats.ArtistFacts
import com.music.bitchord.data.stats.ListeningStats
import com.music.bitchord.data.stats.ReplayPeriod
import com.music.bitchord.playback.SessionTasteFeedback
import com.music.bitchord.ui.MainViewModel
import java.io.File
import java.time.LocalDateTime
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Owns Home, Top Picks, Explore, Mood/Genre, Mixes, and pull-to-refresh feed
 * state for [MainViewModel].
 */
internal class FeedViewModelDelegate(
    private val app: Application,
    private val scope: CoroutineScope,
    private val signedIn: StateFlow<Boolean>,
    private val listenerKey: () -> String?,
    private val playlistCacheListener: () -> String?,
    private val playlistsProvider: () -> List<UserPlaylist>,
    private val libraryProvider: () -> UiState<LibraryPage>,
    private val fetchLibrary: suspend (String?) -> Unit,
    private val fetchHistory: suspend (String?) -> Unit,
    private val text: (Int) -> String,
    private val friendlyError: (Throwable) -> String,
) {
    private val _home = MutableStateFlow<UiState<List<HomeShelf>>>(UiState.Loading)
    val home: StateFlow<UiState<List<HomeShelf>>> = _home.asStateFlow()

    private var homeContinuation: String? = null
    private val homeSeenTitles = mutableSetOf<String>()

    private val _homeLoadingMore = MutableStateFlow(false)
    private val _homePendingShelves = MutableStateFlow(0)

    val homeLoadingMore: StateFlow<Boolean> =
        combine(_homeLoadingMore, _homePendingShelves) { paging, pending -> paging || pending > 0 }
            .stateIn(scope, SharingStarted.Eagerly, false)

    private val _homeRecentlyPlayedLoading = MutableStateFlow(false)
    val homeRecentlyPlayedLoading: StateFlow<Boolean> = _homeRecentlyPlayedLoading.asStateFlow()
    private val homeLoadGeneration = AtomicLong(0L)

    private val _topPicks = MutableStateFlow<List<TopPick>?>(null)
    val topPicks: StateFlow<List<TopPick>?> = _topPicks.asStateFlow()
    private val _topPicksLoading = MutableStateFlow(false)
    val topPicksLoading: StateFlow<Boolean> = _topPicksLoading.asStateFlow()
    private var topPicksJob: Job? = null

    private val _explore = MutableStateFlow<UiState<List<MoodGenreSection>>>(UiState.Loading)
    val explore: StateFlow<UiState<List<MoodGenreSection>>> = _explore.asStateFlow()

    private val _exploreReleases = MutableStateFlow<List<ShelfItem>>(emptyList())
    val exploreReleases: StateFlow<List<ShelfItem>> = _exploreReleases.asStateFlow()

    private val _mixes = MutableStateFlow<UiState<List<KeyedMix>>>(UiState.Loading)
    val mixes: StateFlow<UiState<List<KeyedMix>>> = _mixes.asStateFlow()

    private val _selectedMoodGenre = MutableStateFlow<MoodGenre?>(null)
    val selectedMoodGenre: StateFlow<MoodGenre?> = _selectedMoodGenre.asStateFlow()

    private val _moodGenreShelves = MutableStateFlow<UiState<List<HomeShelf>>>(UiState.Loading)
    val moodGenreShelves: StateFlow<UiState<List<HomeShelf>>> = _moodGenreShelves.asStateFlow()

    private val _refreshing = MutableStateFlow(emptySet<MainViewModel.Feed>())
    val refreshing: StateFlow<Set<MainViewModel.Feed>> = _refreshing.asStateFlow()

    private var homeStale = false
    private var featuredDirty = false
    private var playsSinceFeaturedRefresh = 0

    private var mixesRequestedFor: String? = null
    private var mixesRequested = false
    private var mixesJob: Job? = null
    private var exploreRequested = false
    private var topPicksSlotShown: String? = null
    private var lastObservedBlockedKeys: Set<String> = emptySet()
    private val prependedShelfTitles = HashSet<String>()

    init {
        scope.launch {
            combine(
                AppSettings.filterAiMusic,
                AppSettings.aiFilterAllowlist,
            ) { enabled, allowlist -> enabled to allowlist }
                .drop(1)
                .collect {
                    featuredDirty = true
                    if (AppSettings.appMode.value == com.music.bitchord.data.settings.AppMode.LOCAL_ONLY) {
                        return@collect
                    }
                    if (_home.value is UiState.Success || homeLoadGeneration.get() > 0L) {
                        loadHome()
                    }
                    _selectedMoodGenre.value?.let(::openMoodGenre)
                }
        }
    }

    fun markFeaturedDirty() {
        featuredDirty = true
    }

    fun onPlayRegistered() {
        homeStale = true
        if (++playsSinceFeaturedRefresh >= 3) {
            featuredDirty = true
        }
    }

    fun loadHomeIfNotSuccess() {
        if (_home.value !is UiState.Success) loadHome()
    }

    fun reloadExploreIfRequested() {
        if (exploreRequested) loadExplore()
    }

    fun resetForListenerChange(clearExploreReleases: Boolean) {
        if (clearExploreReleases) _exploreReleases.value = emptyList()
        _mixes.value = UiState.Loading
        mixesRequested = false
        mixesRequestedFor = null
    }

    fun onHomeShown() {
        if (AppSettings.appMode.value == com.music.bitchord.data.settings.AppMode.LOCAL_ONLY) return
        val currentBlocked = SessionTasteFeedback.blockedArtistKeys()
        if (currentBlocked != lastObservedBlockedKeys) {
            lastObservedBlockedKeys = currentBlocked
            featuredDirty = true
            if (_home.value is UiState.Success) {
                loadHome()
            }
        }
        if (homeStale) {
            homeStale = false
            if (_home.value is UiState.Success) refreshHomeRecents()
        }
        if (featuredDirty && topPicksJob?.isActive != true) {
            featuredDirty = false
            playsSinceFeaturedRefresh = 0
            loadTopPicks(listenerKey(), rebuild = true)
        }
    }

    fun dismissTopPick(pick: TopPick) {
        SessionTasteFeedback.dismissFeaturedPick(pick)
        featuredDirty = true
        val current = _topPicks.value ?: return
        val cooledArtist = SessionTasteFeedback.normalizeArtist(pick.artistName ?: pick.subtitle)
        _topPicks.value = current.filterNot { candidate ->
            candidate.carouselKey == pick.carouselKey ||
                (cooledArtist.isNotBlank() &&
                    candidate.kind != TopPickKind.CONTINUE_LISTENING &&
                    SessionTasteFeedback.normalizeArtist(candidate.artistName ?: candidate.subtitle) == cooledArtist)
        }
    }

    /**
     * Permanently toggles "Don't recommend artist" for [artistName].
     * Returns `true` when the artist is now blocked, `false` when unblocked.
     */
    fun toggleBlockArtist(artistName: String): Boolean {
        val nowBlocked = if (SessionTasteFeedback.isArtistBlocked(artistName)) {
            SessionTasteFeedback.unblockArtist(artistName)
            featuredDirty = true
            false
        } else {
            val blockedKey = SessionTasteFeedback.blockArtist(artistName)
            if (blockedKey.isNotBlank()) {
                // Home is filtered in place below, so this block needs no reload,
                // while keeping any earlier Settings unblock pending for onHomeShown().
                lastObservedBlockedKeys = lastObservedBlockedKeys + blockedKey
                featuredDirty = true
                val blockedSet = setOf(blockedKey)
                _topPicks.value?.let { current ->
                    _topPicks.value = current.filterNot { candidate ->
                        candidate.kind != TopPickKind.CONTINUE_LISTENING &&
                            SessionTasteFeedback.matchesArtistText(candidate.artistName ?: candidate.subtitle, blockedSet)
                    }
                }
                (_home.value as? UiState.Success)?.data?.let { shelves ->
                    val blockedKeys = SessionTasteFeedback.blockedArtistKeys()
                    _home.value = UiState.Success(
                        shelves.mapNotNull { shelf ->
                            if (shelf.title.lowercase(Locale.ROOT) in prependedShelfTitles) {
                                shelf
                            } else {
                                filterBlockedHomeShelf(shelf, blockedKeys)
                            }
                        },
                    )
                }
            }
            blockedKey.isNotBlank()
        }
        return nowBlocked
    }

    private fun refreshHomeRecents() {
        if (!signedIn.value) return
        val identity = listenerKey()
        val generation = homeLoadGeneration.get()
        scope.launch {
            YtMusicRepository.homeRecentlyPlayed().onSuccess { shelf ->
                if (!isCurrentHomeLoad(identity, generation)) return@onSuccess
                shelf?.let { publishHomeShelves(listOf(it), prepend = true) }
            }
        }
    }

    fun refresh(feed: MainViewModel.Feed) {
        if (feed in _refreshing.value) return
        if ((feed == MainViewModel.Feed.LIBRARY || feed == MainViewModel.Feed.MIXES || feed == MainViewModel.Feed.HISTORY) && !signedIn.value) return
        val identity = listenerKey()
        _refreshing.value = _refreshing.value + feed
        scope.launch {
            try {
                when (feed) {
                    MainViewModel.Feed.HOME -> refreshHome(identity)
                    MainViewModel.Feed.EXPLORE -> fetchExplore()
                    MainViewModel.Feed.MOOD_GENRE -> fetchMoodGenreInPlace()
                    MainViewModel.Feed.LIBRARY -> fetchLibrary(identity)
                    MainViewModel.Feed.MIXES -> fetchMixes(identity)
                    MainViewModel.Feed.HISTORY -> fetchHistory(identity)
                }
            } finally {
                _refreshing.value = _refreshing.value - feed
            }
        }
    }

    private suspend fun fetchMoodGenreInPlace() {
        val item = _selectedMoodGenre.value ?: return
        val next = YtMusicRepository.moodGenreShelves(item.browseId, item.params, forceRefresh = true).fold(
            onSuccess = { shelves ->
                if (shelves.isEmpty()) UiState.Error(text(R.string.nothing_to_explore))
                else UiState.Success(shelves)
            },
            onFailure = { failure ->
                (_moodGenreShelves.value as? UiState.Success) ?: UiState.Error(friendlyError(failure))
            },
        )
        if (_selectedMoodGenre.value == item) _moodGenreShelves.value = next
    }

    fun loadMixes() {
        mixesRequested = true
        val identity = listenerKey()
        mixesRequestedFor = identity
        _mixes.value = UiState.Loading
        mixesJob?.cancel()
        mixesJob = scope.launch { fetchMixes(identity) }
    }

    fun onMixesShown() {
        if (AppSettings.appMode.value == com.music.bitchord.data.settings.AppMode.LOCAL_ONLY) return
        if (!signedIn.value) return
        if (!mixesRequested || mixesRequestedFor != listenerKey() || _mixes.value is UiState.Error) {
            loadMixes()
        }
    }

    private suspend fun fetchMixes(identity: String?) {
        val state: UiState<List<KeyedMix>> = YtMusicRepository.mixedForYouKeyed().fold(
            onSuccess = { UiState.Success(it) },
            onFailure = { UiState.Error(friendlyError(it)) },
        )
        if (identity == listenerKey()) _mixes.value = state
    }

    fun loadExplore() {
        exploreRequested = true
        _explore.value = UiState.Loading
        scope.launch { fetchExplore() }
    }

    fun onExploreShown() {
        if (AppSettings.appMode.value == com.music.bitchord.data.settings.AppMode.LOCAL_ONLY) return
        if (!exploreRequested) loadExplore()
    }

    private suspend fun fetchExplore() = coroutineScope {
        val identity = listenerKey()
        launch {
            val releases = YtMusicRepository.newReleases().getOrNull() ?: return@launch
            val history = YtMusicRepository.recentHistory().getOrNull().orEmpty()
            val ranked = TopPicks.rankReleases(releases, history, localTaste())
            if (identity == listenerKey()) _exploreReleases.value = ranked
        }
        val state = YtMusicRepository.moodAndGenres().fold(
            onSuccess = { sections ->
                if (sections.isEmpty()) {
                    UiState.Error(text(R.string.nothing_to_explore))
                } else {
                    UiState.Success(sections)
                }
            },
            onFailure = { UiState.Error(friendlyError(it)) },
        )
        _explore.value = state
        (state as? UiState.Success)?.data?.let(::loadMoodGenreArtwork)
    }

    private fun loadMoodGenreArtwork(sections: List<MoodGenreSection>) {
        scope.launch {
            val limiter = Semaphore(4)
            coroutineScope {
                sections.flatMap(MoodGenreSection::items).forEach { item ->
                    launch {
                        val artwork = limiter.withPermit {
                            YtMusicRepository.moodGenreArtwork(item.browseId, item.params).getOrNull()
                        } ?: return@launch
                        val current = (_explore.value as? UiState.Success)?.data ?: return@launch
                        _explore.value = UiState.Success(current.map { section ->
                            section.copy(items = section.items.map { currentItem ->
                                if (currentItem.browseId == item.browseId && currentItem.params == item.params) {
                                    currentItem.copy(thumbnailUrl = artwork)
                                } else {
                                    currentItem
                                }
                            })
                        })
                    }
                }
            }
        }
    }

    fun openMoodGenre(item: MoodGenre) {
        _selectedMoodGenre.value = item
        _moodGenreShelves.value = UiState.Loading
        scope.launch {
            _moodGenreShelves.value = YtMusicRepository.moodGenreShelves(item.browseId, item.params).fold(
                onSuccess = { shelves ->
                    if (shelves.isEmpty()) UiState.Error(text(R.string.nothing_to_explore))
                    else UiState.Success(shelves)
                },
                onFailure = { UiState.Error(friendlyError(it)) },
            )
        }
    }

    fun closeMoodGenre(): Boolean {
        if (_selectedMoodGenre.value == null) return false
        _selectedMoodGenre.value = null
        return true
    }

    fun loadHome() {
        if (AppSettings.appMode.value == com.music.bitchord.data.settings.AppMode.LOCAL_ONLY) return
        val identity = listenerKey()
        val generation = homeLoadGeneration.incrementAndGet()
        _home.value = UiState.Loading
        homeContinuation = null
        homeSeenTitles.clear()
        _homeLoadingMore.value = false
        _homeRecentlyPlayedLoading.value = signedIn.value
        _homePendingShelves.value = 1 + YtMusicRepository.HOME_SUPPLEMENT_BROWSE_IDS.size
        _topPicksLoading.value = _topPicks.value == null
        loadTopPicks(identity, rebuild = false)
        scope.launch {
            val tasteReady = async(Dispatchers.IO) {
                com.music.bitchord.data.stats.PersistentTasteStore.switchListener(identity)
            }
            launch {
                try {
                    YtMusicRepository.home()
                        .onSuccess { feed ->
                            tasteReady.await()
                            if (!isCurrentHomeLoad(identity, generation)) return@onSuccess
                            homeContinuation = feed.continuation
                            publishHomeShelves(feed.shelves)
                        }
                        .onFailure { failure ->
                            if (isCurrentHomeLoad(identity, generation) && _home.value !is UiState.Success) {
                                _home.value = UiState.Error(friendlyError(failure))
                            }
                        }
                } finally {
                    homeShelfRequestSettled(identity, generation)
                }
            }
            if (signedIn.value) {
                launch {
                    YtMusicRepository.homeRecentlyPlayed()
                        .onSuccess { shelf ->
                            if (isCurrentHomeLoad(identity, generation)) {
                                _homeRecentlyPlayedLoading.value = false
                                shelf?.let { publishHomeShelves(listOf(it), prepend = true) }
                            }
                        }
                        .onFailure {
                            if (isCurrentHomeLoad(identity, generation)) _homeRecentlyPlayedLoading.value = false
                        }
                }
            }
            YtMusicRepository.HOME_SUPPLEMENT_BROWSE_IDS.forEach { browseId ->
                launch {
                    try {
                        YtMusicRepository.homeSupplement(browseId).onSuccess { shelves ->
                            tasteReady.await()
                            if (isCurrentHomeLoad(identity, generation)) publishHomeShelves(shelves)
                        }
                    } finally {
                        homeShelfRequestSettled(identity, generation)
                    }
                }
            }
        }
    }

    private fun loadTopPicks(identity: String?, rebuild: Boolean) {
        topPicksJob?.cancel()
        val slot = topPicksSlot()
        topPicksJob = scope.launch {
            withContext(Dispatchers.IO) {
                com.music.bitchord.data.stats.PersistentTasteStore.switchListener(identity)
            }
            val stored = if (rebuild) {
                null
            } else {
                withContext(Dispatchers.IO) {
                    readTopPicksJson()?.let(TopPicks::decode)
                }?.takeIf { it.listener == identity && it.revision >= 2 && it.picks.isNotEmpty() }
            }
            if (identity != listenerKey()) return@launch
            stored?.let { AppleArtistPhotos.seed(it.photos) }
            if (stored != null) {
                val dismissed = SessionTasteFeedback.dismissedSeedKeys()
                val cooled = SessionTasteFeedback.cooledArtists()
                val filteredPicks = stored.picks.filter { pick ->
                    pick.kind == TopPickKind.CONTINUE_LISTENING || (
                        pick.carouselKey !in dismissed &&
                            pick.seedTitle?.lowercase(Locale.ROOT) !in dismissed &&
                            SessionTasteFeedback.normalizeArtist(pick.artistName ?: pick.subtitle) !in cooled
                        )
                }
                _topPicks.value = TopPicks.fillFeaturedFromArtistPicks(filteredPicks)
                topPicksSlotShown = stored.day.takeIf { stored.revision == 5 }
            } else if (!rebuild) {
                _topPicks.value = null
            }
            if (!rebuild && stored?.day == slot && stored.revision == 5) {
                _topPicksLoading.value = false
                return@launch
            }
            // Pull-to-refresh (`rebuild`) and stale-slot reloads already have a full
            // carousel on screen, so passing them through `appendFeaturedCards` would
            // keep every old card and discard the freshly built picks.
            val replaceExisting = rebuild || stored != null
            val retained = _topPicks.value.orEmpty().isNotEmpty()
            _topPicksLoading.value = !retained
            var latest = emptyList<TopPick>()
            val deadline = if (retained) null else launch {
                delay(2500)
                if (identity == listenerKey()) {
                    _topPicksLoading.value = false
                    _topPicks.value = latest
                }
            }
            val result = try {
                buildTopPicks { cards ->
                    latest = cards
                    if (!_topPicksLoading.value && !replaceExisting && identity == listenerKey()) {
                        _topPicks.value = TopPicks.appendFeaturedCards(_topPicks.value.orEmpty(), cards)
                    }
                }
            } finally {
                deadline?.cancel()
            }
            if (identity != listenerKey()) return@launch
            _topPicksLoading.value = false
            val built = result?.picks.orEmpty()
            if (built.isEmpty()) {
                if (_topPicks.value == null) _topPicks.value = emptyList()
                return@launch
            }
            val picks = resolveTopPicksUpdate(
                current = _topPicks.value.orEmpty(),
                incoming = built,
                replaceExisting = replaceExisting,
            )
            _topPicks.value = picks
            if (result?.complete != true) return@launch
            topPicksSlotShown = slot
            withContext(Dispatchers.IO) {
                writeTopPicksJson(
                    TopPicks.encode(TopPicks.Stored(identity, slot, built, AppleArtistPhotos.snapshot(), revision = 5)),
                )
            }
        }
    }

    private fun readTopPicksJson(): String? {
        ReChordStoreBridge.awaitMigrationOffMainThread()
        val sql = ReChordStoreBridge.store(app) ?: return null
        val dbRead = runCatching { sql.getKvBlob(TOP_PICKS_NAMESPACE, TOP_PICKS_KEY) }
        if (dbRead.isFailure) return null
        dbRead.getOrNull()?.let { return it }
        val legacy = File(app.filesDir, TOP_PICKS_FILE)
        if (!legacy.isFile || legacy.length() > MAX_TOP_PICKS_BYTES) return null
        val raw = runCatching { legacy.readText() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        if (TopPicks.decode(raw) == null) return null
        runCatching {
            sql.putKvBlob(TOP_PICKS_NAMESPACE, TOP_PICKS_KEY, TOP_PICKS_SCHEMA, raw)
            sql.checkpointDurable()
            legacy.renameTo(File(legacy.parentFile, "${legacy.name}.bak"))
        }
        return raw
    }

    private fun writeTopPicksJson(encoded: String) {
        val sql = ReChordStoreBridge.store(app) ?: return
        runCatching {
            sql.putKvBlob(TOP_PICKS_NAMESPACE, TOP_PICKS_KEY, TOP_PICKS_SCHEMA, encoded)
            val legacy = File(app.filesDir, TOP_PICKS_FILE)
            if (legacy.isFile) {
                sql.checkpointDurable()
                legacy.renameTo(File(legacy.parentFile, "${legacy.name}.bak"))
            }
        }
    }

    fun refreshTopPicksIfStale() {
        if (topPicksJob?.isActive == true) return
        if (topPicksSlotShown == topPicksSlot()) return
        loadTopPicks(listenerKey(), rebuild = false)
    }

    private fun topPicksSlot(now: LocalDateTime = LocalDateTime.now()): String =
        "${now.toLocalDate()}T%02d".format(now.hour)

    private suspend fun buildTopPicks(onAvailable: suspend (List<TopPick>) -> Unit): TopPicks.Build? {
        val shelves = (_home.value as? UiState.Success)?.data.orEmpty()
        return try {
            TopPicks.build(shelves, localTaste(includePlaylists = true), onAvailable = onAvailable)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("BitChord", "topPicks failed: ${e.message}")
            null
        }
    }

    suspend fun topPickQueue(pick: TopPick): Result<List<Song>> {
        val identity = listenerKey()
        val result = when (pick.kind) {
            TopPickKind.PERSONAL_STATION, TopPickKind.DISCOVERY_STATION -> TopPicks.queue(pick, localTaste())
            else -> TopPicks.queue(pick)
        }
        return if (identity == listenerKey()) result
        else Result.failure(IllegalStateException("Listener changed while loading recommendations"))
    }

    private suspend fun localTaste(includePlaylists: Boolean = false): TopPicks.LocalTaste = coroutineScope {
        val recent = async { ListeningStats.summary(ReplayPeriod.THIS_WEEK) }
        val lifetime = async { ListeningStats.summary(ReplayPeriod.ALL_TIME) }
        val remote = async {
            if (!includePlaylists || !signedIn.value) return@async emptyList()
            withTimeoutOrNull(2200) {
                val playlists = playlistsProvider().ifEmpty { YtMusicRepository.userPlaylists().getOrNull().orEmpty() }
                playlists.filterNot { it.playlistId == "LM" }.take(3).map { playlist ->
                    async { YtMusicRepository.browseSongs(playlist.browseId).getOrNull()?.songs.orEmpty().take(8) }
                }.awaitAll().flatten()
            }.orEmpty()
        }
        val localPlaylists = if (includePlaylists) {
            OfflinePlaylists.playlists.value.filterNot { OfflinePlaylists.isLikedPage(it.browseId) }
                .take(3).flatMap { it.songs.take(8) } +
                com.music.bitchord.data.spotify.LocalPlaylistStore.playlists.value.take(3).flatMap { it.songs.take(8) }
        } else emptyList()
        val all = lifetime.await()
        val week = recent.await()
        val cachedLiked = playlistCacheListener()?.let { listener ->
            PlaylistSnapshotCache.read(app, listener, YtMusicRepository.LIKED_MUSIC)?.songs
        }
        val liked = cachedLiked?.takeIf(List<Song>::isNotEmpty)
            ?: (libraryProvider() as? UiState.Success)?.data?.likedSongs.orEmpty()
        val tod = com.music.bitchord.data.stats.TimeOfDayTasteStore.forHour(app)
        val topArtists = (week.artists.take(10) + all.artists.take(15)).distinctBy { it.browseId ?: it.title }
        val topSongs = all.songs.take(60).map { it.song }
        val recentSongs = week.songs.take(25).map { it.song }
        SessionTasteFeedback.setKnownTaste(
            trackIds = (liked.take(200) + topSongs + recentSongs).mapTo(HashSet()) { it.videoId },
            artistNames = (topArtists.map { it.title } + liked.take(100).map { it.artist }).toSet(),
        )
        TopPicks.LocalTaste(
            artists = topArtists.map { ArtistRef(name = it.title, browseId = it.browseId) },
            songs = topSongs,
            recent = recentSongs,
            genres = all.genres.take(3).map { it.title },
            recentGenres = week.genres.take(4).map { it.title },
            genresForArtist = ArtistFacts::genresFor,
            liked = liked,
            albumIds = (week.albums.take(5) + all.albums.take(10)).mapNotNull { it.browseId }.toSet(),
            playlistSongs = (localPlaylists + remote.await()).distinctBy { it.videoId },
            dislikedIds = LikeState.dislikedIds(),
            completedIds = SessionTasteFeedback.completedVideoIds() + all.songs.take(40).map { it.song.videoId },
            dismissedSeedKeys = SessionTasteFeedback.dismissedSeedKeys(),
            artistAffinities = SessionTasteFeedback.artistAffinities(),
            cooledArtists = SessionTasteFeedback.cooledArtists(),
            blockedArtists = SessionTasteFeedback.blockedArtistKeys(),
            timeOfDayVideoIds = tod.videoIds,
            timeOfDayArtists = tod.artistKeys,
        )
    }

    private fun homeShelfRequestSettled(identity: String?, generation: Long) {
        if (!isCurrentHomeLoad(identity, generation)) return
        val remaining = (_homePendingShelves.value - 1).coerceAtLeast(0)
        _homePendingShelves.value = remaining
        if (remaining == 0 && _home.value is UiState.Loading) {
            _home.value = UiState.Success(emptyList())
        }
    }

    private fun isCurrentHomeLoad(identity: String?, generation: Long) =
        identity == listenerKey() && generation == homeLoadGeneration.get()

    private fun publishHomeShelves(shelves: List<HomeShelf>, prepend: Boolean = false) {
        val existing = (_home.value as? UiState.Success)?.data.orEmpty()
        if (prepend) {
            val replacing = shelves.map { it.title.lowercase(Locale.ROOT) }.toSet()
            prependedShelfTitles.addAll(replacing)
            homeSeenTitles.addAll(replacing)
            _home.value = UiState.Success(shelves + existing.filterNot {
                it.title.lowercase(Locale.ROOT) in replacing
            })
            return
        }
        val blocked = SessionTasteFeedback.blockedArtistKeys()
        lastObservedBlockedKeys = blocked
        val added = shelves.withoutRepeatsOf(existing)
            .filter { homeSeenTitles.add(it.title.lowercase(Locale.ROOT)) }
            .mapNotNull { filterBlockedHomeShelf(it, blocked) }
        if (added.isNotEmpty()) _home.value = UiState.Success(existing + added.map(TopPicks::diversifyQuickPicks))
    }

    private suspend fun refreshHome(identity: String?) = coroutineScope {
        val generation = homeLoadGeneration.incrementAndGet()
        val tasteReady = async(Dispatchers.IO) {
            com.music.bitchord.data.stats.PersistentTasteStore.switchListener(identity)
        }
        val recent = if (signedIn.value) async { YtMusicRepository.homeRecentlyPlayed() } else null
        val supplements = YtMusicRepository.HOME_SUPPLEMENT_BROWSE_IDS.map { browseId ->
            async { YtMusicRepository.homeSupplement(browseId) }
        }
        if (topPicksJob?.isActive != true) loadTopPicks(identity, rebuild = true)
        var homeReplaced = false
        YtMusicRepository.home().onSuccess { feed ->
            tasteReady.await()
            if (!isCurrentHomeLoad(identity, generation)) return@onSuccess
            val blocked = SessionTasteFeedback.blockedArtistKeys()
            val candidateSeen = HashSet<String>()
            val shelves = feed.shelves.withoutRepeatsOf(emptyList())
                .filter { candidateSeen.add(it.title.lowercase(Locale.ROOT)) }
                .mapNotNull { filterBlockedHomeShelf(it, blocked) }
            if (shelves.isNotEmpty()) {
                homeContinuation = feed.continuation
                homeSeenTitles.clear()
                homeSeenTitles.addAll(candidateSeen)
                prependedShelfTitles.clear()
                lastObservedBlockedKeys = blocked
                _home.value = UiState.Success(shelves.map(TopPicks::diversifyQuickPicks))
                homeReplaced = true
            }
        }
        recent?.await()?.onSuccess { shelf ->
            if (isCurrentHomeLoad(identity, generation)) shelf?.let { publishHomeShelves(listOf(it), prepend = true) }
        }
        if (homeReplaced) {
            supplements.forEach { request ->
                request.await().onSuccess { shelves ->
                    tasteReady.await()
                    if (isCurrentHomeLoad(identity, generation)) publishHomeShelves(shelves)
                }
            }
        } else {
            supplements.forEach { it.cancel() }
        }
        if (isCurrentHomeLoad(identity, generation)) {
            _homePendingShelves.value = 0
        }
    }

    fun loadMoreHome() {
        val token = homeContinuation ?: return
        if (_homeLoadingMore.value) return
        val identity = listenerKey()
        _homeLoadingMore.value = true
        scope.launch {
            YtMusicRepository.moreHome(token).onSuccess { feed ->
                if (identity == listenerKey()) {
                    val existing = (_home.value as? UiState.Success)?.data ?: emptyList()
                    val blocked = SessionTasteFeedback.blockedArtistKeys()
                    val rawAdded = feed.shelves.withoutRepeatsOf(existing)
                        .filter { homeSeenTitles.add(it.title.lowercase(Locale.ROOT)) }
                    val added = rawAdded.mapNotNull { filterBlockedHomeShelf(it, blocked) }
                    homeContinuation = feed.continuation.takeIf { rawAdded.isNotEmpty() }
                    if (added.isNotEmpty()) _home.value = UiState.Success(existing + added.map(TopPicks::diversifyQuickPicks))
                }
            }
            if (identity == listenerKey()) _homeLoadingMore.value = false
        }
    }

    private companion object {
        const val TOP_PICKS_FILE = "top_picks_v5.json"
        const val TOP_PICKS_NAMESPACE = "top_picks"
        const val TOP_PICKS_KEY = "v5"
        const val TOP_PICKS_SCHEMA = 5
        const val MAX_TOP_PICKS_BYTES = 4L * 1024L * 1024L
    }
}

/**
 * Merges freshly built Top Picks into the currently displayed carousel:
 * - On an explicit rebuild (pull-to-refresh / dirty taste) or stale-slot reload,
 *   replaces recommendation cards with [incoming] while preserving any live
 *   [TopPickKind.CONTINUE_LISTENING] entry (and keeping [current] intact if
 *   [incoming] is empty, e.g. offline).
 * - On incremental cold-start loading, delegates to [TopPicks.appendFeaturedCards]
 *   so already-visible cards stay in place while slower sources finish.
 */
internal fun resolveTopPicksUpdate(
    current: List<TopPick>,
    incoming: List<TopPick>,
    replaceExisting: Boolean,
): List<TopPick> {
    if (incoming.isEmpty()) return current
    if (!replaceExisting) return TopPicks.appendFeaturedCards(current, incoming)
    val continueCards = current.filter { it.kind == TopPickKind.CONTINUE_LISTENING }
    val incomingHasContinue = incoming.any { it.kind == TopPickKind.CONTINUE_LISTENING }
    return if (continueCards.isEmpty() || incomingHasContinue) {
        incoming
    } else {
        continueCards + incoming
    }
}

/**
 * Removes items credited to any artist in [blockedKeys] from a Home recommendation shelf.
 * Returns `null` when filtering empties the shelf; returns [shelf] unchanged when [blockedKeys] is empty.
 */
internal fun filterBlockedHomeShelf(shelf: HomeShelf, blockedKeys: Set<String>): HomeShelf? {
    if (blockedKeys.isEmpty()) return shelf
    if (shelf.subjectBrowseId?.startsWith("UC") == true &&
        SessionTasteFeedback.normalizeArtist(shelf.title) in blockedKeys
    ) {
        return null
    }
    val filtered = shelf.items.filterNot { item ->
        val browseId = item.browseId
        val isPlaylistOrMix = browseId != null && (
            browseId.startsWith("VL") ||
                browseId.startsWith("PL") ||
                browseId.startsWith("RD")
            )
        if (isPlaylistOrMix) {
            false
        } else if (browseId?.startsWith("UC") == true &&
            SessionTasteFeedback.normalizeArtist(item.title) in blockedKeys
        ) {
            true
        } else {
            SessionTasteFeedback.matchesArtistText(item.subtitle, blockedKeys)
        }
    }
    return if (filtered.isEmpty()) null else shelf.copy(items = filtered)
}
