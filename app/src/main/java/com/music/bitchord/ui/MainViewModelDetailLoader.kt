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
import androidx.lifecycle.viewModelScope

internal fun MainViewModel.openDetailImpl(
    browseId: String,
    title: String,
    subtitle: String = "",
    thumbnailUrl: String? = null,
    type: BrowseType = BrowseType.OTHER,
) {
    // A fast double tap used to push two identical loading pages and launch
    // two identical browse requests. Besides wasting the connection, both
    // completions then raced to update every matching browse id in the
    // stack. The page is pushed synchronously, so this closes that window
    // without suppressing a deliberate revisit after the first page loads.
    if (releasePages.open.value.lastOrNull()?.let {
            it.browseId == browseId && it.songs is UiState.Loading
        } == true
    ) return
    if (browseId.startsWith(SPOTIFY_PAGE_PREFIX)) {
        openSpotifyPage(browseId, title, subtitle, thumbnailUrl)
        return
    }
    if (com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache.isQobuzBrowseId(browseId)) {
        openQobuzPage(browseId, title, subtitle, thumbnailUrl, type)
        return
    }
    val resolved = browseTypeOf(browseId, type)
    releasePages.push(
        DetailPage(
            browseId = browseId,
            title = title,
            subtitle = subtitle.orEmpty(),
            thumbnailUrl = thumbnailUrl,
            songs = UiState.Loading,
            type = resolved,
        ),
    )
    viewModelScope.launch {
        var sections = emptyList<HomeShelf>()
        // Callers that open an artist from a track — the player, the
        // long-press menu — only have that track's cover art and its full
        // credit ("A, B & C") to hand, so the page swaps in the artist's
        // own picture and name once they arrive.
        var artwork: String? = null
        var name: String? = null
        /**
         * The credit line, when the page had to supply its own.
         *
         * Only a link tapped outside the app arrives with neither — see
         * [com.music.bitchord.playback.MusicLink]. Every other caller was
         * looking at a card that already said this.
         */
        var credit: String? = null
        /** Set when the track list carries on past its first response. */
        var more: String? = null
        /** Tracks YouTube offers to round the playlist out — see [DetailPage.suggestedSongs]. */
        var suggested: List<Song> = emptyList()
        /** Whether this release is already saved — see [DetailPage.library]. */
        var library: LibraryState? = null
        /** YouTube's own "About" blurb — see [DetailPage.description]. */
        var description: String? = null
        /** Artist header stats — see [DetailPage.subscriberCountText]. */
        var subscriberCountText: String? = null
        var monthlyListenerCount: String? = null
        /** Whether this artist is subscribed to — see [DetailPage.subscription]. */
        var subscription: SubscriptionState? = null
        val localPlaylist = com.music.bitchord.data.spotify.LocalPlaylistStore.getPlaylist(browseId)
        val isRemote = localDelegate.isRemoteLibrary(browseId)
        // A release downloaded whole and opened by its YouTube id — the
        // Playlists shelf, a search hit — used to wait on the network for
        // tracks already on the device, and showed an error with no
        // connection at all. Its downloaded copy goes up first; the
        // online listing replaces it if and when that arrives.
        val onDevice = if (localPlaylist == null && !isRemote && !browseId.startsWith("local:")) {
            localDelegate.downloadedCopyOf(browseId)
        } else {
            emptyList()
        }
        if (onDevice.isNotEmpty()) {
            releasePages.edit {
                if (it.browseId == browseId && it.songs is UiState.Loading) it.copy(songs = UiState.Success(onDevice)) else it
            }
        }
        if (localPlaylist != null) {
            name = localPlaylist.title
            credit = getApplication<Application>().getString(R.string.local_playlist_subtitle, localPlaylist.songs.size)
            artwork = localPlaylist.coverUrl?.takeIf { it.isNotBlank() }
                ?: localPlaylist.songs.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
        }
        // Named by the store rather than by whatever opened it, which
        // may be a "Playing from" label from before a rename.
        OfflinePlaylists.get(browseId)?.let { pl ->
            name = pl.title
            pl.customCoverUrl()?.let { artwork = it }
        }
        val local = localDelegate.localPageState(browseId)
        val playlistListener = playlistCacheListener()
            ?.takeIf { local == null && resolved == BrowseType.PLAYLIST && PlaylistSnapshotCache.isPlaylist(browseId) }
        val cachedPlaylist = playlistListener?.let {
            PlaylistSnapshotCache.read(getApplication(), it, browseId)
        }
        if (cachedPlaylist != null) {
            cachedPlaylist.owned?.let { setPlaylistOwned(browseId, it) }
            val orderedSongs = applyLikedOrderIfNeeded(browseId, playlistListener, cachedPlaylist.songs)
            releasePages.edit { current ->
                if (current.browseId != browseId) current
                else if (current.songs !is UiState.Loading && (onDevice.isEmpty() || orderedSongs.isEmpty())) {
                    val hydratedLibrary = cachedPlaylist.library ?: current.library
                    if (hydratedLibrary == current.library) current else current.copy(library = hydratedLibrary)
                } else current.copy(
                    songs = if (orderedSongs.isEmpty()) UiState.Error(text(R.string.no_tracks_here))
                        else UiState.Success(orderedSongs.withArtwork(current.thumbnailUrl)),
                    title = if (current.title.isBlank()) cachedPlaylist.title ?: current.title else current.title,
                    subtitle = cachedPlaylist.subtitle?.takeIf(String::isNotBlank) ?: current.subtitle,
                    thumbnailUrl = cachedPlaylist.thumbnailUrl?.takeIf(String::isNotBlank) ?: current.thumbnailUrl,
                    library = cachedPlaylist.library ?: current.library,
                    continuation = null,
                )
            }
            PlaylistSnapshotCache.requestSync(getApplication(), playlistListener, browseId)
            return@launch
        }
        var firstPlaylistPage: YtMusicRepository.SongPage? = null
        // Reopened by id alone — the player's "Playing from" — a page off
        // the device arrives with only its title, and offline nothing from
        // YouTube or Apple ever lends it a cover. It takes the cover and
        // credit its own card had instead.
        if (local is UiState.Success) {
            val record = Downloads.recordIdOf(browseId)?.let { Downloads.collections.value[it] }
            val group = LocalGroups.groupOf(
                browseId, local.data,
                if (LocalGroups.isDirectory(browseId)) {
                    com.music.bitchord.data.local.LocalStorageVolumes.externalDisplayLabels(getApplication())
                } else emptyMap(),
                text(R.string.local_storage_external),
            )
            if (thumbnailUrl == null) artwork = record?.thumbnailUrl ?: group?.thumbnailUrl
            if (subtitle.isBlank()) credit = (record?.subtitle ?: group?.subtitle)?.ifBlank { null }
        }
        val state = when {
            local != null -> local
            resolved == BrowseType.ARTIST -> {
                YtMusicRepository.artistPage(browseId).fold(
                    onSuccess = { page ->
                        sections = page.sections
                        artwork = page.thumbnailUrl
                        name = page.name
                        description = page.description
                        subscriberCountText = page.subscriberCountText
                        monthlyListenerCount = page.monthlyListenerCount
                        subscription = page.subscription
                        if (page.songs.isEmpty()) {
                            UiState.Error(text(R.string.no_tracks_here))
                        } else {
                            UiState.Success(page.songs.withArtwork(thumbnailUrl ?: artwork))
                        }
                    },
                    onFailure = { UiState.Error(it.friendly()) },
                )
            }
            else -> {
                YtMusicRepository.browseSongs(browseId).fold(
                    onSuccess = { page ->
                        if (playlistListener != null) firstPlaylistPage = page
                        sections = page.sections
                        // Free here — the page that returned these rows is
                        // the one thing that states who made the playlist,
                        // so its own menu never has to go and ask. Recorded
                        // even when the listing came back empty.
                        page.owned?.let { setPlaylistOwned(browseId, it) }
                        // Only for the caller that had nothing: a card's own
                        // title is what the user just tapped, and must not
                        // be swapped for the header's wording underneath them.
                        page.header?.let { header ->
                            if (title.isBlank()) name = header.title
                            // Album cards often only carry the artist, while
                            // the page header also carries the release year.
                            // Prefer that richer line so the year appears
                            // directly below the artist on the album page.
                            if (resolved == BrowseType.ALBUM && header.subtitle.isNotBlank()) {
                                credit = header.subtitle
                            } else if (subtitle.isBlank()) {
                                credit = header.subtitle
                            }
                            if (thumbnailUrl == null) artwork = header.thumbnailUrl
                        }
                        description = page.description
                        more = page.continuation
                        suggested = page.suggested.withArtwork(thumbnailUrl ?: artwork)
                        library = page.library
                        val reconciled = if (playlistListener != null) {
                            val merged = PlaylistSnapshotCache.reconcileSongs(
                                listener = playlistListener,
                                browseId = browseId,
                                serverSongs = page.songs,
                                serverIsComplete = page.continuation == null,
                            )
                            preservePlaylistAddedOrder(
                                null,
                                merged,
                                newestFirst = isNewestFirstPlaylist(browseId),
                            )
                        } else {
                            page.songs
                        }
                        if (reconciled.isEmpty()) {
                            UiState.Error(text(R.string.no_tracks_here))
                        } else {
                            val ordered = applyLikedOrderIfNeeded(browseId, playlistListener, reconciled)
                            UiState.Success(ordered.withArtwork(thumbnailUrl ?: artwork))
                        }
                    },
                    onFailure = { UiState.Error(it.friendly()) },
                )
            }
        }
        // Update by id — the user may have pushed another page meanwhile.
        // A page showing its downloaded copy takes only a real listing: a
        // failed or empty fetch leaves the downloaded tracks up.
        releasePages.edit {
            if (it.browseId == browseId &&
                (it.songs is UiState.Loading || (onDevice.isNotEmpty() && state is UiState.Success))
            ) {
                it.copy(
                    songs = state,
                    sections = sections,
                    thumbnailUrl = artwork ?: it.thumbnailUrl,
                    title = name ?: it.title,
                    subtitle = credit ?: it.subtitle,
                    suggestedSongs = suggested,
                    continuation = more,
                    library = library,
                    description = description,
                    subscriberCountText = subscriberCountText,
                    monthlyListenerCount = monthlyListenerCount,
                    subscription = subscription,
                )
            } else {
                it
            }
        }
        // Only once the first page is on screen: [fillIn] appends to it,
        // and has nothing to append to before this.
        if (playlistListener != null && firstPlaylistPage != null) {
            PlaylistSnapshotCache.requestSync(
                getApplication(), playlistListener, browseId, firstPage = firstPlaylistPage,
            )
        } else {
            more?.let { fillIn(browseId, it, thumbnailUrl ?: artwork) }
        }
    }
}

/** Check for external edits after returning to an already open playlist.
 * A failed check never replaces cached rows or modifies playback.
 */
internal fun MainViewModel.checkPlaylistAfterExternalReturnImpl(browseId: String) {
    if (!PlaylistSnapshotCache.isPlaylist(browseId)) return
    val listener = playlistCacheListener() ?: return
    PlaylistSnapshotCache.requestSync(
        getApplication(), listener, browseId, checkOnReturn = true,
    )
}

/**
 * Clears probe cooldowns when returning from another app (e.g. YouTube Music)
 * so opening any cached playlist checks Page 1 immediately, and refreshes an
 * open playlist or the Library tab's Liked Songs preview in the background.
 */
internal fun MainViewModel.onAppForegroundReturnImpl(openBrowseId: String?, onLibraryTab: Boolean) {
    PlaylistSnapshotCache.onAppForegroundReturn()
    com.music.bitchord.data.spotify.SpotifySnapshotCache.onAppForegroundReturn()
    if (openBrowseId != null && PlaylistSnapshotCache.isPlaylist(openBrowseId)) {
        checkPlaylistAfterExternalReturn(openBrowseId)
    } else if (openBrowseId != null &&
        com.music.bitchord.data.spotify.SpotifySnapshotCache.isSpotifyPlaylist(openBrowseId)
    ) {
        val cookie = AppSettings.spotifySpdcToken.value
        if (cookie.isNotBlank()) {
            com.music.bitchord.data.spotify.SpotifySnapshotCache.requestPlaylistSync(
                getApplication(),
                cookie,
                openBrowseId.removePrefix(SPOTIFY_PAGE_PREFIX),
                force = false,
            )
        }
    } else if (onLibraryTab) {
        val listener = playlistCacheListener() ?: return
        viewModelScope.launch {
            val cached = PlaylistSnapshotCache.read(getApplication(), listener, YtMusicRepository.LIKED_MUSIC)
            if (cached != null) {
                PlaylistSnapshotCache.requestSync(
                    getApplication(), listener, YtMusicRepository.LIKED_MUSIC, force = false,
                )
            }
        }
    }
}

/** Force a fresh server comparison while retaining the current playable rows. */
internal fun MainViewModel.refreshPlaylistImpl(browseId: String) {
    if (com.music.bitchord.data.spotify.SpotifySnapshotCache.isSpotifyPlaylist(browseId)) {
        val cookie = AppSettings.spotifySpdcToken.value
        if (cookie.isNotBlank()) {
            val page = releasePages.last(browseId)
            com.music.bitchord.data.spotify.SpotifySnapshotCache.requestPlaylistSync(
                getApplication(),
                cookie,
                browseId.removePrefix(SPOTIFY_PAGE_PREFIX),
                title = page?.title,
                subtitle = page?.subtitle,
                thumbnailUrl = page?.thumbnailUrl,
                force = true,
            )
        }
        return
    }
    if (!PlaylistSnapshotCache.isPlaylist(browseId)) return
    val listener = playlistCacheListener() ?: return
    PlaylistSnapshotCache.requestSync(
        getApplication(), listener, browseId, force = true,
    )
}

/**
 * Re-fetches an online Artist or Album detail page in place on manual pull-to-refresh, preserving
 * visible rows and shelves during the fetch and on offline failures.
 */
internal fun MainViewModel.refreshOnlineDetailImpl(browseId: String) {
    if (browseId in _refreshingDetailIds.value) return
    val current = releasePages.last(browseId) ?: return
    if (browseId.startsWith("local:") || browseId.startsWith("remote:") || browseId.startsWith("offline:")) return
    _refreshingDetailIds.value = _refreshingDetailIds.value + browseId
    viewModelScope.launch {
        try {
            if (current.type == BrowseType.ARTIST) {
                YtMusicRepository.artistPage(browseId).onSuccess { fetched ->
                    val art = fetched.thumbnailUrl?.takeIf(String::isNotBlank) ?: current.thumbnailUrl
                    val songsState = if (fetched.songs.isEmpty()) {
                        (current.songs as? UiState.Success) ?: UiState.Error(text(R.string.no_tracks_here))
                    } else {
                        UiState.Success(fetched.songs.withArtwork(art))
                    }
                    releasePages.edit { page ->
                        if (page.browseId != browseId) page
                        else page.copy(
                            title = fetched.name?.takeIf(String::isNotBlank) ?: page.title,
                            thumbnailUrl = art,
                            songs = songsState,
                            sections = fetched.sections,
                            description = fetched.description ?: page.description,
                            subscriberCountText = fetched.subscriberCountText ?: page.subscriberCountText,
                            monthlyListenerCount = fetched.monthlyListenerCount ?: page.monthlyListenerCount,
                            subscription = fetched.subscription ?: page.subscription,
                        )
                    }
                }
            } else {
                YtMusicRepository.browseSongs(browseId).onSuccess { fetched ->
                    val art = fetched.header?.thumbnailUrl?.takeIf(String::isNotBlank) ?: current.thumbnailUrl
                    val credit = if (current.type == BrowseType.ALBUM && !fetched.header?.subtitle.isNullOrBlank()) {
                        fetched.header?.subtitle
                    } else {
                        null
                    }
                    val songsState = if (fetched.songs.isEmpty()) {
                        (current.songs as? UiState.Success) ?: UiState.Error(text(R.string.no_tracks_here))
                    } else {
                        UiState.Success(fetched.songs.withArtwork(art))
                    }
                    releasePages.edit { page ->
                        if (page.browseId != browseId) page
                        else page.copy(
                            title = if (page.title.isBlank()) fetched.header?.title ?: page.title else page.title,
                            subtitle = credit ?: page.subtitle,
                            thumbnailUrl = art,
                            songs = songsState,
                            sections = fetched.sections,
                            description = fetched.description ?: page.description,
                            continuation = fetched.continuation,
                            suggestedSongs = fetched.suggested.withArtwork(art),
                            library = fetched.library ?: page.library,
                        )
                    }
                    fetched.continuation?.let { token ->
                        fillIn(browseId, token, art)
                    }
                }
            }
        } finally {
            _refreshingDetailIds.value = _refreshingDetailIds.value - browseId
        }
    }
}

/**
 * A Spotify playlist opened as an ordinary playlist page, backed by
 * [com.music.bitchord.data.spotify.SpotifySnapshotCache] for instant cached opens,
 * incremental YouTube match reuse, and flicker-free batched updates.
 */
internal fun MainViewModel.openSpotifyPage(browseId: String, title: String, subtitle: String, thumbnailUrl: String?) {
    releasePages.push(
        DetailPage(
            browseId = browseId,
            title = title,
            subtitle = subtitle.orEmpty(),
            thumbnailUrl = thumbnailUrl,
            songs = UiState.Loading,
            type = BrowseType.PLAYLIST,
        ),
    )
    viewModelScope.launch {
        val cookie = AppSettings.spotifySpdcToken.value
        if (cookie.isBlank()) {
            releasePages.edit { page ->
                if (page.browseId == browseId && page.songs is UiState.Loading) {
                    page.copy(songs = UiState.Error(text(R.string.spotify_connect_subtitle)))
                } else page
            }
            return@launch
        }
        val playlistId = browseId.removePrefix(SPOTIFY_PAGE_PREFIX)
        val accountKey = com.music.bitchord.data.spotify.SpotifySnapshotCache.accountKey(cookie)
        val customCover = com.music.bitchord.data.spotify.SpotifyCustomCoverStore.coverUrlFor(
            getApplication(),
            accountKey,
            playlistId,
        )
        val cached = com.music.bitchord.data.spotify.SpotifySnapshotCache.readPlaylist(
            getApplication(),
            cookie,
            playlistId,
        )
        if (cached != null && cached.entries.isNotEmpty()) {
            val cachedSongs = playlistManagementDelegate.applyLikedOrderIfNeeded(
                browseId,
                playlistCacheListener(),
                cached.toSongs(),
            )
            val bestCover = customCover ?: cached.coverUrl?.takeIf(String::isNotBlank) ?: thumbnailUrl
            releasePages.edit { page ->
                if (page.browseId == browseId && page.songs is UiState.Loading) {
                    page.copy(
                        title = cached.title?.takeIf(String::isNotBlank) ?: page.title,
                        subtitle = cached.subtitle?.takeIf(String::isNotBlank) ?: page.subtitle,
                        thumbnailUrl = bestCover,
                        songs = UiState.Success(cachedSongs),
                    )
                } else page
            }
            com.music.bitchord.data.spotify.SpotifySnapshotCache.requestPlaylistSync(
                getApplication(),
                cookie,
                playlistId,
                title = title,
                subtitle = subtitle.orEmpty(),
                thumbnailUrl = bestCover,
                force = false,
            )
        } else {
            com.music.bitchord.data.spotify.SpotifySnapshotCache.requestPlaylistSync(
                getApplication(),
                cookie,
                playlistId,
                title = title,
                subtitle = subtitle.orEmpty(),
                thumbnailUrl = thumbnailUrl,
                force = true,
            )
        }
    }
}

internal fun SpotifyTrack.asPendingSong() = Song(
    videoId = SPOTIFY_PENDING_PREFIX + id,
    title = title,
    artist = artist,
    thumbnailUrl = imageUrl,
    durationText = durationMs.takeIf { it > 0 }?.let { ms ->
        "%d:%02d".format(ms / 60000, ms / 1000 % 60)
    },
    albumName = album,
)

/**
 * Pushes one album, playlist or artist out of a device folder as a page of
 * its own, with the rows the folder already had in hand — so it opens on
 * its tracks rather than on a skeleton while the folder is read again.
 * [reloadLocalDetail] keeps it current from there, like any `local:` page.
 */

/**
 * Follows a detail page's continuations in the background, appending each
 * page to what is already being read.
 *
 * A playlist of a few hundred tracks is several round trips, and taking
 * them before showing anything meant a spinner for all of them. Growing
 * the list underneath the reader is also what makes it safe to keep
 * following continuations however deep the playlist runs — nobody is
 * waiting on the last one — so a playlist past YouTube's ~1000-track,
 * ten-page shelf still loads to the end instead of stopping there.
 *
 * Stops the moment the page leaves the stack: there is no one to append
 * for. A page that adds nothing new (below) is the other exit, for a feed
 * that loops back on itself instead of running dry.
 */
internal fun MainViewModel.fillIn(browseId: String, token: String, artworkFallback: String?) {
    fillInJobs[browseId]?.cancel()
    fillInJobs[browseId] = viewModelScope.launch {
        // Publish and draw the first response before spending the shared
        // connection on page two. On a long playlist the continuation can
        // otherwise start in the same main-loop turn as the state update,
        // making a ready first screen feel as if it were still loading.
        delay(150)
        var next: String? = token
        while (next != null) {
            val token = next
            // One dropped request used to end the walk for good, leaving a
            // long playlist cut short on screen and in its menu (#1178).
            val fetched = retryingOrNull(FILL_IN_RETRIES_MS) {
                YtMusicRepository.moreSongs(token).getOrNull()
            } ?: return@launch
            // Repository calls may finish after cancellation. Do not let
            // an in-flight UI page append after the playback service has
            // taken the continuation over.
            currentCoroutineContext().ensureActive()
            // The same page can be on the stack twice (opened again from
            // inside itself). One walk per browseId grows every copy; a
            // second walk replaces the first, so each copy merges by key
            // and only takes a token from a page that taught it something.
            if (browseId !in releasePages) return@launch
            var progressed = false
            releasePages.edit { current ->
                if (current.browseId != browseId) return@edit current
                val existing = (current.songs as? UiState.Success)?.data ?: return@edit current
                val known = existing.mapTo(HashSet()) { it.contextEntryKey() }
                val added = fetched.songs
                    .filter { known.add(it.contextEntryKey()) }
                    .withArtwork(artworkFallback)
                val knownVideoIds = (existing + added).mapTo(HashSet()) { it.videoId }
                // Suggestions can arrive on a later page than the real
                // tracks, once the playlist's own continuation runs dry —
                // see parsePlaylistShelf — so they're tracked separately
                // rather than folded into [known].
                val knownSuggested = current.suggestedSongs.mapTo(HashSet()) { it.videoId }
                val addedSuggested = fetched.suggested
                    .filter { it.videoId !in knownVideoIds && knownSuggested.add(it.videoId) }
                    .withArtwork(artworkFallback)
                if (added.isEmpty() && addedSuggested.isEmpty()) return@edit current
                progressed = true
                current.copy(
                    songs = UiState.Success(existing + added),
                    suggestedSongs = current.suggestedSongs + addedSuggested,
                    continuation = fetched.continuation,
                )
            }
            // A page with nothing new for any copy means the feed has looped
            // back rather than run dry with a token still attached.
            if (!progressed) return@launch
            next = fetched.continuation
        }
    }.also { job ->
        job.invokeOnCompletion {
            if (fillInJobs[browseId] === job) fillInJobs.remove(browseId)
        }
    }
}

/**
 * Applies the service-owned canonical context to its matching open page.
 *
 * The service only materialises a small queue window, while its registry
 * keeps the complete canonical list. Mirroring that registry here avoids a
 * page that appears to stop growing as soon as playback starts.
 */
internal fun MainViewModel.applyBoundedContextSnapshot(snapshot: BoundedContextRequests.Snapshot) {
    val browseId = snapshot.request.source.id ?: return
    val page = releasePages.last(browseId) ?: return
    if (page.type != BrowseType.ALBUM && page.type != BrowseType.PLAYLIST) return
    // Exactly one loader walks the continuation. While the service owns
    // it the page's own fill-in stops; when the service gives up (or never
    // took it — a party, a Cast race) the page resumes from the newest token.
    if (snapshot.serviceOwned) {
        if (snapshot.continuationToken != null) fillInJobs.remove(browseId)?.cancel()
    } else if (snapshot.released && snapshot.continuationToken != null &&
        fillInJobs[browseId]?.isActive != true
    ) {
        fillIn(browseId, snapshot.continuationToken, page.thumbnailUrl)
    }
    val existing = (page.songs as? UiState.Success)?.data ?: return
    val known = existing.mapTo(HashSet()) { it.contextEntryKey() }
    val added = snapshot.songs
        .filter { known.add(it.contextEntryKey()) }
        .withArtwork(page.thumbnailUrl)
    // Never move the page's token backwards: a page whose own fill-in is
    // ahead of the service would otherwise hand a later tap a token for
    // songs it already has, which the registry rejects as a duplicate page.
    val continuation = if (snapshot.songs.size >= existing.size) snapshot.continuationToken else page.continuation
    if (added.isEmpty() && page.continuation == continuation) return
    releasePages.replaceLast(
        browseId,
        page.copy(
            songs = UiState.Success(existing + added),
            continuation = continuation,
        ),
    )
}

/**
 * Returns the newest page snapshot for a bounded playback handoff. The
 * page's own fill-in keeps running until the service reports that it has
 * taken the continuation over (see [applyBoundedContextSnapshot]); the
 * tap may yet go down another path, and cancelling here left the page
 * permanently cut short whenever it did.
 */
internal fun MainViewModel.takePlaybackContextImpl(browseId: String): DetailPage? {
    val page = releasePages.last(browseId) ?: return null
    val mirrored = BoundedContextRequests.snapshot.value
        ?.takeIf { it.request.source.id == browseId }
    if (mirrored != null) {
        applyBoundedContextSnapshot(mirrored)
        return releasePages.last(browseId)
    }
    return page
}

/**
 * An album's track listing doesn't repeat the cover on every row — the
 * page carries it once — so rows arrive with no artwork and stay blank
 * through to the queue and the notification. Fall back to the page's.
 */
internal fun List<Song>.withArtwork(fallback: String?): List<Song> {
    if (fallback == null) return this
    return map { if (it.thumbnailUrl == null) it.copy(thumbnailUrl = fallback) else it }
}

private fun MainViewModel.openQobuzPage(
    browseId: String,
    title: String,
    subtitle: String?,
    thumbnailUrl: String?,
    type: BrowseType,
) {
    val accountKey = com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache.currentAccountKey()
    val itemKey = com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache.itemKeyFromBrowseId(browseId)
    val customCover = itemKey?.let {
        com.music.bitchord.data.sources.qobuz.QobuzCustomCoverStore.coverUrlFor(getApplication(), accountKey, it)
    }
    val initialCover = customCover ?: thumbnailUrl
    val resolvedType = if (browseId.startsWith(com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache.ALBUM_PREFIX)) {
        BrowseType.ALBUM
    } else if (type != BrowseType.OTHER) {
        type
    } else {
        BrowseType.PLAYLIST
    }
    releasePages.push(
        DetailPage(
            browseId = browseId,
            title = title,
            subtitle = subtitle.orEmpty(),
            thumbnailUrl = initialCover,
            songs = UiState.Loading,
            type = resolvedType,
        ),
    )
    viewModelScope.launch {
        try {
            val (fetchedCover, songs) = com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache
                .loadDetailSongs(browseId)
            val finalCover = customCover ?: fetchedCover ?: initialCover
            releasePages.edit { page ->
                if (page.browseId == browseId) {
                    page.copy(
                        thumbnailUrl = finalCover,
                        songs = UiState.Success(songs.withArtwork(finalCover)),
                    )
                } else {
                    page
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            releasePages.edit { page ->
                if (page.browseId == browseId) {
                    page.copy(
                        songs = UiState.Error(err.message ?: "Couldn't load Qobuz tracks"),
                    )
                } else {
                    page
                }
            }
        }
    }
}
