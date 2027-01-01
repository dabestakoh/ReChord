package com.music.bitchord.data.spotify

import android.content.Context
import android.os.SystemClock
import android.util.AtomicFile
import android.util.Log
import com.music.bitchord.data.ReChordStoreBridge
import com.music.bitchord.data.model.ArtistRef
import com.music.bitchord.data.model.SPOTIFY_MISSING_PREFIX
import com.music.bitchord.data.model.SPOTIFY_PENDING_PREFIX
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Durable cache for the Spotify playlist menu and individual Spotify playlists
 * (including resolved YouTube Music matches and full-res covers).
 *
 * Parity with [com.music.bitchord.data.PlaylistSnapshotCache]:
 * - Instant cached render on open (zero loading flash or empty reset).
 * - Detached background sync so closing a playlist never wastes matching work.
 * - Incremental diff: unchanged playlists emit nothing; added tracks reuse all
 *   existing YouTube matches and only match truly new tracks.
 * - Batched UI emissions + stable `setVideoId` keys to eliminate Compose flicker.
 * - Bounded in-memory LRU + [trimMemory] hook for low-RAM DAPs and head units.
 */
object SpotifySnapshotCache {
    private const val TAG = "SpotifySnapshotCache"
    private const val KV_MENU_NAMESPACE = "spotify_snapshot_menu"
    private const val KV_PLAYLIST_NAMESPACE = "spotify_snapshot_playlist"
    const val REVALIDATE_AFTER_MS = 6L * 60 * 60 * 1000
    private const val MAX_IDLE_MS = 30L * 24 * 60 * 60 * 1000
    private const val MAX_DISK_BYTES = 48L * 1024 * 1024
    private const val MAX_SNAPSHOT_BYTES = 16L * 1024 * 1024
    private const val DEFAULT_MAX_MEMORY_ENTRIES = 16
    private const val MATCH_PARALLELISM = 8
    private const val MATCH_RETRY_BACKOFF_MS = 1_500L
    private const val MATCH_TRACK_TIMEOUT_MS = 15_000L
    private const val UI_FLUSH_INTERVAL_MS = 350L
    private const val UI_FLUSH_BATCH_SIZE = 12
    private const val DISK_CHECKPOINT_BATCH = 50
    private const val SCHEMA = 1
    /** Bumped to 2 when native Spotify folders were added so old flat menus refresh once. */
    private const val MENU_SCHEMA = 2
    data class AwaitedSyncResult(
        val snapshot: PlaylistSnapshot?,
        val error: String?,
        val authFailed: Boolean = false,
        val completed: Boolean = false,
    )

    private val lastSyncErrors = ConcurrentHashMap<PlaylistKey, String>()
    private val lastSyncCompleted = ConcurrentHashMap<PlaylistKey, Boolean>()
    /** Bumped when matching improves so cached playlists retry only previously missing tracks once. */
    internal const val CURRENT_MATCH_VERSION = 4

    data class MenuUiState(
        val accountKey: String = "",
        val playlists: List<SpotifyPlaylist> = emptyList(),
        val loading: Boolean = false,
        val syncing: Boolean = false,
        val error: String? = null,
    )

    data class PlaylistSnapshot(
        val playlistId: String,
        val title: String?,
        val subtitle: String?,
        val coverUrl: String?,
        val checkedAt: Long,
        val entries: List<CachedTrackEntry>,
        val matchVersion: Int = 1,
    ) {
        fun toSongs(): List<Song> {
            val isLiked = playlistId == SpotifyLibrary.LIKED_ID
            val total = entries.size
            return entries.mapIndexed { index, entry -> entry.toSong(index, total, isLiked) }
        }
    }

    data class PlaylistUpdate(
        val accountKey: String,
        val browseId: String,
        val songs: List<Song>,
        val complete: Boolean,
        val title: String? = null,
        val subtitle: String? = null,
        val coverUrl: String? = null,
        val error: String? = null,
    )

    @Serializable
    data class CachedTrackEntry(
        val spotifyId: String,
        val title: String,
        val artist: String,
        val album: String? = null,
        val durationMs: Int = 0,
        val imageUrl: String? = null,
        val matched: StoredSong? = null,
        val missing: Boolean = false,
    ) {
        fun toSong(index: Int, total: Int = index + 1, newestFirst: Boolean = false): Song {
            val stableKey = "sp:$index:$spotifyId"
            val ordinal = if (newestFirst) (total - index).coerceAtLeast(1).toLong() else (index + 1).toLong()
            matched?.let { return it.toSong(stableKey, fallbackThumb = imageUrl, addedOrdinal = ordinal) }
            val prefix = if (missing) SPOTIFY_MISSING_PREFIX else SPOTIFY_PENDING_PREFIX
            return Song(
                videoId = prefix + spotifyId,
                title = title,
                artist = artist,
                thumbnailUrl = imageUrl,
                durationText = durationMs.takeIf { it > 0 }?.let { ms ->
                    "%d:%02d".format(ms / 60000, ms / 1000 % 60)
                },
                albumName = album,
                setVideoId = stableKey,
                playlistAddedOrdinal = ordinal,
            )
        }
    }

    @Serializable
    data class StoredSong(
        val videoId: String,
        val title: String,
        val artist: String,
        val thumbnailUrl: String? = null,
        val durationText: String? = null,
        val albumName: String? = null,
        val albumId: String? = null,
        val artistId: String? = null,
        val artists: List<StoredArtist> = emptyList(),
        val isExplicit: Boolean? = null,
        val isVideo: Boolean = false,
    ) {
        fun toSong(stableKey: String, fallbackThumb: String?, addedOrdinal: Long? = null): Song = Song(
            videoId = videoId,
            title = title,
            artist = artist,
            thumbnailUrl = thumbnailUrl ?: fallbackThumb,
            durationText = durationText,
            albumName = albumName,
            albumId = albumId,
            artistId = artistId,
            artists = artists.map { ArtistRef(it.name, it.browseId) },
            setVideoId = stableKey,
            playlistAddedOrdinal = addedOrdinal,
            isExplicit = isExplicit,
            isVideo = isVideo,
        )

        companion object {
            fun from(song: Song) = StoredSong(
                videoId = song.videoId,
                title = song.title,
                artist = song.artist,
                thumbnailUrl = song.thumbnailUrl,
                durationText = song.durationText,
                albumName = song.albumName,
                albumId = song.albumId,
                artistId = song.artistId,
                artists = song.artists.map { StoredArtist(it.name, it.browseId) },
                isExplicit = song.isExplicit,
                isVideo = song.isVideo,
            )
        }
    }

    @Serializable
    data class StoredArtist(val name: String, val browseId: String? = null)

    @Serializable
    private data class StoredMenu(
        val schema: Int = MENU_SCHEMA,
        val accountKey: String,
        val checkedAt: Long,
        val playlists: List<StoredPlaylist>,
    )

    @Serializable
    private data class StoredPlaylist(
        val id: String,
        val name: String,
        val owner: String? = null,
        val imageUrl: String? = null,
        val isFolder: Boolean = false,
        val folderUri: String? = null,
        val ownerUri: String? = null,
        val itemCount: Int? = null,
    ) {
        fun toModel() = SpotifyPlaylist(
            id = id,
            name = name,
            owner = owner,
            imageUrl = imageUrl,
            isFolder = isFolder,
            folderUri = folderUri,
            ownerUri = ownerUri,
            itemCount = itemCount,
        )

        companion object {
            fun from(p: SpotifyPlaylist) = StoredPlaylist(
                id = p.id,
                name = p.name,
                owner = p.owner,
                imageUrl = p.imageUrl,
                isFolder = p.isFolder,
                folderUri = p.folderUri,
                ownerUri = p.ownerUri,
                itemCount = p.itemCount,
            )
        }
    }

    @Serializable
    private data class StoredPlaylistSnapshot(
        val schema: Int = SCHEMA,
        val matchVersion: Int = 1,
        val accountKey: String,
        val playlistId: String,
        val title: String? = null,
        val subtitle: String? = null,
        val coverUrl: String? = null,
        val checkedAt: Long,
        val entries: List<CachedTrackEntry>,
    )

    private data class PlaylistKey(val accountKey: String, val playlistId: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    private val _menuState = MutableStateFlow(MenuUiState())
    val menuState: StateFlow<MenuUiState> = _menuState.asStateFlow()

    private val _folderStates = MutableStateFlow<Map<String, MenuUiState>>(emptyMap())
    val folderStates: StateFlow<Map<String, MenuUiState>> = _folderStates.asStateFlow()

    private val _recentOpenedAt = MutableStateFlow<Map<String, Long>>(emptyMap())
    val recentOpenedAt: StateFlow<Map<String, Long>> = _recentOpenedAt.asStateFlow()

    private val folderJobs = ConcurrentHashMap<String, Job>()
    private val folderCheckedAt = ConcurrentHashMap<String, Long>()

    fun recordOpened(itemKey: String) {
        if (itemKey.isBlank()) return
        _recentOpenedAt.update { it + (itemKey to System.currentTimeMillis()) }
    }

    private val menuLock = Any()
    private var menuJob: Job? = null
    private var menuCheckedAt: Long = 0L
    @Volatile private var activeAccountKey: String = ""
    @Volatile private var foregroundReturnAtMs: Long = 0L

    @Volatile private var maxMemoryEntries = DEFAULT_MAX_MEMORY_ENTRIES
    private val memoryLock = Any()
    private val memory = object : LinkedHashMap<PlaylistKey, PlaylistSnapshot>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<PlaylistKey, PlaylistSnapshot>): Boolean =
            size > maxMemoryEntries
    }
    private val locks = ConcurrentHashMap<PlaylistKey, Any>()
    private data class ActiveSyncJob(val job: Job, val forced: Boolean)

    private val jobs = ConcurrentHashMap<PlaylistKey, ActiveSyncJob>()
    private val lastProbe = ConcurrentHashMap<PlaylistKey, Long>()
    private val retriedMatches = ConcurrentHashMap<PlaylistKey, ConcurrentHashMap<String, StoredSong>>()

    private val syncingLock = Any()
    private val syncingCounts = HashMap<String, Int>()
    private val _syncing = MutableStateFlow<Set<String>>(emptySet())
    val syncingBrowseIds: StateFlow<Set<String>> = _syncing.asStateFlow()

    private val updatesFlow = MutableSharedFlow<PlaylistUpdate>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val updates = updatesFlow.asSharedFlow()

    fun isSpotifyPlaylist(browseId: String): Boolean = browseId.startsWith(SPOTIFY_PAGE_PREFIX)

    fun accountKey(cookie: String): String {
        val trimmed = cookie.trim()
        if (trimmed.isEmpty()) return ""
        return sha256(trimmed).take(16)
    }

    fun configureMemoryLimit(maxEntries: Int) {
        val cap = maxEntries.coerceAtLeast(1)
        maxMemoryEntries = cap
        synchronized(memoryLock) {
            val iter = memory.entries.iterator()
            while (memory.size > cap && iter.hasNext()) {
                iter.next()
                iter.remove()
            }
        }
    }

    /** Clears in-memory playlist snapshots under memory pressure; disk cache stays intact. */
    fun trimMemory() {
        synchronized(memoryLock) { memory.clear() }
        _folderStates.value = emptyMap()
        folderCheckedAt.clear()
    }

    /** Marks snapshots checked before now as eligible for background revalidation after returning to ReChord. */
    fun onAppForegroundReturn() {
        foregroundReturnAtMs = System.currentTimeMillis()
        synchronized(menuLock) { menuCheckedAt = 0L }
        lastProbe.clear()
    }

    private fun cancelAllPlaylistJobs() {
        val activeJobs = synchronized(jobs) {
            val copy = jobs.values.map { it.job }
            jobs.clear()
            copy
        }
        activeJobs.forEach { it.cancel() }
    }

    /**
     * Loads the cached Spotify playlist menu immediately (no spinner if cached) and
     * revalidates in the background when stale or when [force] is true.
     */
    fun ensureMenuLoaded(context: Context, cookie: String, force: Boolean = false) {
        val account = accountKey(cookie)
        if (account.isEmpty()) {
            synchronized(menuLock) {
                menuJob?.cancel()
                menuJob = null
                menuCheckedAt = 0L
                activeAccountKey = ""
                _menuState.value = MenuUiState()
            }
            cancelAllPlaylistJobs()
            trimMemory()
            return
        }
        val appContext = context.applicationContext
        var switchedAccount = false
        synchronized(menuLock) {
            if (activeAccountKey != account) {
                switchedAccount = true
                menuJob?.cancel()
                menuJob = null
                menuCheckedAt = 0L
                activeAccountKey = account
                _menuState.value = MenuUiState(accountKey = account)
            }
            if (menuJob?.isActive == true && !force) return
            val job = scope.launch {
                val cached = readMenu(appContext, account)
                ensureActive()
                synchronized(menuLock) {
                    if (activeAccountKey != account) return@launch
                    val current = _menuState.value
                    if (cached != null && (current.accountKey != account || current.playlists.isEmpty())) {
                        _menuState.value = MenuUiState(
                            accountKey = account,
                            playlists = cached.playlists,
                            loading = false,
                            syncing = false,
                            error = null,
                        )
                    }
                }
                val now = System.currentTimeMillis()
                val lastCheck = maxOf(menuCheckedAt, cached?.checkedAt ?: 0L)
                val staleAfterReturn = lastCheck < foregroundReturnAtMs
                if (!force && !staleAfterReturn && cached != null && now - lastCheck in 0L until REVALIDATE_AFTER_MS) {
                    return@launch
                }
                synchronized(menuLock) {
                    if (activeAccountKey != account) return@launch
                    val hasRows = _menuState.value.accountKey == account && _menuState.value.playlists.isNotEmpty()
                    _menuState.value = _menuState.value.copy(
                        accountKey = account,
                        loading = !hasRows,
                        syncing = hasRows,
                        error = null,
                    )
                }
                val result = try {
                    Result.success(SpotifyLibrary.libraryItems(folderUri = null))
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (err: Exception) {
                    Result.failure(err)
                }
                ensureActive()
                result.onSuccess { fetched ->
                    val refreshedAt = System.currentTimeMillis()
                    synchronized(menuLock) {
                        if (activeAccountKey != account) return@onSuccess
                        menuCheckedAt = refreshedAt
                        val existing = _menuState.value.playlists
                        val changed = fetched != existing || cached == null
                        if (changed) {
                            _menuState.value = MenuUiState(
                                accountKey = account,
                                playlists = fetched,
                                loading = false,
                                syncing = false,
                                error = null,
                            )
                        } else {
                            _menuState.value = _menuState.value.copy(
                                loading = false,
                                syncing = false,
                                error = null,
                            )
                        }
                    }
                    runCatching {
                        writeMenu(appContext, account, fetched, refreshedAt)
                    }.onFailure { err ->
                        Log.w(TAG, "Failed to persist Spotify menu snapshot", err)
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Spotify menu sync failed; keeping existing cache", err)
                    synchronized(menuLock) {
                        if (activeAccountKey != account) return@onFailure
                        _menuState.value = _menuState.value.copy(
                            loading = false,
                            syncing = false,
                            error = if (_menuState.value.playlists.isEmpty()) err.message else null,
                        )
                    }
                }
            }
            menuJob = job
            job.invokeOnCompletion {
                synchronized(menuLock) { if (menuJob === job) menuJob = null }
            }
        }
        if (switchedAccount) {
            cancelAllPlaylistJobs()
            folderJobs.values.forEach { it.cancel() }
            folderJobs.clear()
            trimMemory()
        }
    }

    /**
     * Lazy-loads one Spotify folder's contents on demand (cached in memory + SQLite KV)
     * and revalidates when stale or when [force] is true.
     */
    fun ensureFolderLoaded(
        context: Context,
        cookie: String,
        folderUri: String,
        force: Boolean = false,
    ) {
        val account = accountKey(cookie)
        if (account.isEmpty() || folderUri.isBlank()) return
        val cacheId = "$account:$folderUri"
        if (!force && folderJobs[cacheId]?.isActive == true) return
        val appContext = context.applicationContext
        val job = scope.launch {
            val cached = readFolderMenu(appContext, account, folderUri)
            ensureActive()
            if (cached != null) {
                _folderStates.update { map ->
                    val existing = map[folderUri]
                    if (existing == null || existing.accountKey != account || existing.playlists.isEmpty()) {
                        map + (
                            folderUri to MenuUiState(
                                accountKey = account,
                                playlists = cached.first,
                                loading = false,
                                syncing = false,
                                error = null,
                            )
                            )
                    } else map
                }
            }
            val now = System.currentTimeMillis()
            val lastCheck = maxOf(folderCheckedAt[cacheId] ?: 0L, cached?.second ?: 0L)
            if (!force && cached != null && now - lastCheck in 0L until REVALIDATE_AFTER_MS) {
                return@launch
            }
            _folderStates.update { map ->
                val current = map[folderUri]
                val hasRows = current?.accountKey == account && current.playlists.isNotEmpty()
                map + (
                    folderUri to (current ?: MenuUiState(accountKey = account)).copy(
                        accountKey = account,
                        loading = !hasRows,
                        syncing = hasRows,
                        error = null,
                    )
                    )
            }
            val result = try {
                Result.success(SpotifyLibrary.libraryItems(folderUri = folderUri))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                Result.failure(err)
            }
            ensureActive()
            result.onSuccess { fetched ->
                val refreshedAt = System.currentTimeMillis()
                folderCheckedAt[cacheId] = refreshedAt
                _folderStates.update { map ->
                    map + (
                        folderUri to MenuUiState(
                            accountKey = account,
                            playlists = fetched,
                            loading = false,
                            syncing = false,
                            error = null,
                        )
                        )
                }
                runCatching {
                    writeFolderMenu(appContext, account, folderUri, fetched, refreshedAt)
                }
            }.onFailure { err ->
                _folderStates.update { map ->
                    val existing = map[folderUri]
                    map + (
                        folderUri to (existing ?: MenuUiState(accountKey = account)).copy(
                            loading = false,
                            syncing = false,
                            error = if (existing?.playlists.isNullOrEmpty()) err.message else null,
                        )
                        )
                }
            }
        }
        folderJobs[cacheId] = job
        job.invokeOnCompletion { folderJobs.remove(cacheId, job) }
    }

    suspend fun readPlaylist(context: Context, cookie: String, playlistId: String): PlaylistSnapshot? =
        withContext(Dispatchers.IO) {
            val account = accountKey(cookie)
            if (account.isEmpty()) return@withContext null
            val key = PlaylistKey(account, playlistId)
            synchronized(lock(key)) { readPlaylistLocked(context.applicationContext ?: context, key) }
        }

    internal fun shouldReplaceActiveJob(
        existingActive: Boolean,
        existingForced: Boolean,
        requestForced: Boolean,
    ): Boolean = existingActive && requestForced && !existingForced

    /**
     * Triggers a forced refresh for [playlistId], waits for the detached match job
     * to settle, and returns the resulting snapshot alongside any error captured.
     */
    suspend fun syncAndAwaitPlaylist(
        context: Context,
        cookie: String,
        playlistId: String,
    ): AwaitedSyncResult {
        val account = accountKey(cookie)
        if (account.isEmpty()) {
            return AwaitedSyncResult(snapshot = null, error = null, authFailed = true)
        }
        val key = PlaylistKey(account, playlistId)
        lastSyncErrors.remove(key)
        lastSyncCompleted[key] = false
        val job = requestPlaylistSync(context, cookie, playlistId, force = true)
            ?: return AwaitedSyncResult(snapshot = null, error = null, authFailed = true)
        job.join()
        val error = lastSyncErrors[key]
        val completed = lastSyncCompleted[key] == true
        val authFailed = error != null && (
            error.contains("expired", ignoreCase = true) ||
                error.contains("sign-in", ignoreCase = true) ||
                error.contains("401", ignoreCase = true)
            )
        val snapshot = readPlaylist(context, cookie, playlistId)
        return AwaitedSyncResult(
            snapshot = snapshot,
            error = error,
            authFailed = authFailed,
            completed = completed,
        )
    }

    /**
     * Detached background sync for one Spotify playlist: fetches fresh tracks and cover,
     * reuses cached YouTube matches for unchanged tracks, matches only new tracks in
     * batched UI updates, and persists the snapshot atomically to disk.
     */
    fun requestPlaylistSync(
        context: Context,
        cookie: String,
        playlistId: String,
        title: String? = null,
        subtitle: String? = null,
        thumbnailUrl: String? = null,
        force: Boolean = false,
    ): Job? {
        val account = accountKey(cookie)
        if (account.isEmpty()) return null
        val switchedAccount = synchronized(menuLock) {
            val switched = activeAccountKey.isNotEmpty() && activeAccountKey != account
            activeAccountKey = account
            switched
        }
        if (switchedAccount) {
            cancelAllPlaylistJobs()
            trimMemory()
        }
        val key = PlaylistKey(account, playlistId)
        val appContext = context.applicationContext
        synchronized(jobs) {
            val existing = jobs[key]
            var previousJob: Job? = null
            if (existing != null && existing.job.isActive) {
                if (!shouldReplaceActiveJob(existingActive = true, existingForced = existing.forced, requestForced = force)) {
                    return existing.job
                }
                previousJob = existing.job
                existing.job.cancel()
            }
            val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                try {
                    previousJob?.join()
                    syncPlaylist(appContext, key, title, subtitle, thumbnailUrl, force)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    Log.w(TAG, "Spotify playlist sync failed; keeping existing cache", error)
                }
            }
            val entry = ActiveSyncJob(job, forced = force)
            jobs[key] = entry
            job.invokeOnCompletion { jobs.remove(key, entry) }
            job.start()
            return job
        }
    }

    private suspend fun syncPlaylist(
        context: Context,
        key: PlaylistKey,
        fallbackTitle: String?,
        fallbackSubtitle: String?,
        fallbackThumb: String?,
        force: Boolean,
    ) {
        val appCtx = context.applicationContext ?: context
        val browseId = SPOTIFY_PAGE_PREFIX + key.playlistId
        val cached = synchronized(lock(key)) { readPlaylistLocked(appCtx, key) }
        val now = System.currentTimeMillis()
        val hasPending = cached?.entries?.any { it.matched == null && !it.missing } == true
        val lastCheck = maxOf(lastProbe[key] ?: 0L, cached?.checkedAt ?: 0L)
        // Auto-heal playlists poisoned by prior transient failures where every cached track
        // was saved as missing (bounded by a 60s cooldown so rapid reopens never loop).
        val allMissingHeal = cached != null &&
            cached.entries.isNotEmpty() &&
            cached.entries.none { it.matched != null } &&
            cached.entries.all { it.missing } &&
            now - lastCheck >= 60_000L
        val outdatedMissing = needsMissingRetry(cached)
        val staleAfterReturn = lastCheck < foregroundReturnAtMs
        if (!force && !staleAfterReturn && cached != null && !hasPending && !allMissingHeal &&
            !outdatedMissing && now - lastCheck in 0L until REVALIDATE_AFTER_MS
        ) {
            return
        }
        beginSyncing(browseId)
        try {
            val coverDeferred = scope.async {
                runCatching { SpotifyLibrary.cover(key.playlistId) }.getOrNull()
            }

            val tracks = try {
                SpotifyLibrary.tracks(key.playlistId) { soFar ->
                    // Progressive rows only when we have no cached snapshot on screen yet.
                    if (cached == null && soFar.isNotEmpty() && activeAccountKey == key.accountKey) {
                        val preview = mergeEntries(emptyList(), soFar).entries
                        val isLiked = key.playlistId == SpotifyLibrary.LIKED_ID
                        val previewTotal = preview.size
                        updatesFlow.tryEmit(
                            PlaylistUpdate(
                                accountKey = key.accountKey,
                                browseId = browseId,
                                songs = preview.mapIndexed { i, e -> e.toSong(i, previewTotal, isLiked) },
                                complete = false,
                                title = fallbackTitle,
                                subtitle = fallbackSubtitle,
                                coverUrl = fallbackThumb,
                            ),
                        )
                    }
                }
            } catch (cancel: CancellationException) {
                coverDeferred.cancel()
                throw cancel
            } catch (err: Exception) {
                coverDeferred.cancel()
                currentCoroutineContext().ensureActive()
                lastSyncErrors[key] = err.message ?: err.javaClass.simpleName
                lastSyncCompleted[key] = false
                if (cached == null && activeAccountKey == key.accountKey) {
                    updatesFlow.emit(
                        PlaylistUpdate(
                            accountKey = key.accountKey,
                            browseId = browseId,
                            songs = emptyList(),
                            complete = true,
                            error = err.message,
                        ),
                    )
                }
                return
            }

            if (activeAccountKey != key.accountKey) {
                coverDeferred.cancel()
                return
            }
            val latestCover = coverDeferred.await()?.takeIf { it.isNotBlank() }
                ?: cached?.coverUrl
                ?: fallbackThumb
            val resolvedTitle = fallbackTitle?.takeIf { it.isNotBlank() } ?: cached?.title
            val resolvedSubtitle = fallbackSubtitle?.takeIf { it.isNotBlank() } ?: cached?.subtitle

            if (tracks.isEmpty()) {
                if (cached == null && activeAccountKey == key.accountKey) {
                    updatesFlow.emit(
                        PlaylistUpdate(
                            accountKey = key.accountKey,
                            browseId = browseId,
                            songs = emptyList(),
                            complete = true,
                        ),
                    )
                }
                return
            }

            val merged = mergeEntries(
                cached?.entries.orEmpty(),
                tracks,
                retryMissing = force || allMissingHeal || outdatedMissing,
            )
            val checkedAt = System.currentTimeMillis()
            lastProbe[key] = checkedAt

            val metadataUnchanged = cached != null &&
                latestCover == cached.coverUrl &&
                resolvedTitle == cached.title &&
                resolvedSubtitle == cached.subtitle
            if (merged.unchanged && metadataUnchanged) {
                val refreshed = cached!!.copy(checkedAt = checkedAt, matchVersion = CURRENT_MATCH_VERSION)
                currentCoroutineContext().ensureActive()
                if (activeAccountKey == key.accountKey) {
                    synchronized(lock(key)) { writePlaylistLocked(appCtx, key, refreshed) }
                }
                currentCoroutineContext().ensureActive()
                lastSyncErrors.remove(key)
                lastSyncCompleted[key] = true
                return
            }

            val working = merged.entries.toMutableList()
            val workLock = Any()
            val initialSnapshot = PlaylistSnapshot(
                playlistId = key.playlistId,
                title = resolvedTitle,
                subtitle = resolvedSubtitle,
                coverUrl = latestCover,
                checkedAt = checkedAt,
                entries = working.toList(),
                matchVersion = CURRENT_MATCH_VERSION,
            )
            if (activeAccountKey != key.accountKey) return
            synchronized(lock(key)) { writePlaylistLocked(appCtx, key, initialSnapshot) }
            updatesFlow.emit(
                PlaylistUpdate(
                    accountKey = key.accountKey,
                    browseId = browseId,
                    songs = initialSnapshot.toSongs(),
                    complete = merged.pendingIndices.isEmpty(),
                    title = resolvedTitle,
                    subtitle = resolvedSubtitle,
                    coverUrl = latestCover,
                ),
            )

            if (merged.pendingIndices.isEmpty()) {
                currentCoroutineContext().ensureActive()
                lastSyncErrors.remove(key)
                lastSyncCompleted[key] = true
                return
            }

            val gate = Semaphore(MATCH_PARALLELISM)
            val sinceLastEmit = AtomicInteger(0)
            val sinceLastDisk = AtomicInteger(0)
            val emittedAny = AtomicBoolean(false)
            val lastEmitAt = AtomicLong(SystemClock.elapsedRealtime())
            val pendingTotal = merged.pendingIndices.size

            coroutineScope {
                for (index in merged.pendingIndices) {
                    val track = tracks[index]
                    launch {
                        var timedOut = false
                        var matchResult = gate.withPermit {
                            if (activeAccountKey != key.accountKey) return@launch
                            try {
                                Result.success(
                                    withTimeout(MATCH_TRACK_TIMEOUT_MS) {
                                        SpotifyImporter.matchTrackCached(track)
                                    },
                                )
                            } catch (timeout: TimeoutCancellationException) {
                                timedOut = true
                                Result.failure(timeout)
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (err: Exception) {
                                Result.failure(err)
                            }
                        }
                        if (matchResult.isFailure && !timedOut && activeAccountKey == key.accountKey) {
                            delay(MATCH_RETRY_BACKOFF_MS)
                            if (activeAccountKey != key.accountKey) return@launch
                            matchResult = gate.withPermit {
                                if (activeAccountKey != key.accountKey) return@launch
                                try {
                                    Result.success(
                                        withTimeout(MATCH_TRACK_TIMEOUT_MS) {
                                            SpotifyImporter.matchTrackCached(track)
                                        },
                                    )
                                } catch (timeout: TimeoutCancellationException) {
                                    Result.failure(timeout)
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (err: Exception) {
                                    Result.failure(err)
                                }
                            }
                        }
                        if (activeAccountKey != key.accountKey) return@launch
                        val updatedEntry = when {
                            matchResult.isFailure -> working[index] // transient network error: keep pending for retry
                            matchResult.getOrNull() != null -> {
                                val match = matchResult.getOrNull()!!
                                working[index].copy(
                                    matched = StoredSong.from(
                                        match.copy(thumbnailUrl = match.thumbnailUrl ?: track.imageUrl),
                                    ),
                                    missing = false,
                                )
                            }
                            else -> working[index].copy(matched = null, missing = true)
                        }
                        val snapshotList = synchronized(workLock) {
                            working[index] = updatedEntry
                            val count = sinceLastEmit.incrementAndGet()
                            val nowElapsed = SystemClock.elapsedRealtime()
                            val shouldEmit = shouldFlushMatchUpdate(
                                pendingTotal = pendingTotal,
                                completedSinceEmit = count,
                                emittedAny = emittedAny.get(),
                                elapsedSinceEmitMs = nowElapsed - lastEmitAt.get(),
                            )
                            if (shouldEmit) {
                                emittedAny.set(true)
                                sinceLastEmit.set(0)
                                lastEmitAt.set(nowElapsed)
                                working.toList()
                            } else null
                        }
                        if (sinceLastDisk.incrementAndGet() >= DISK_CHECKPOINT_BATCH &&
                            activeAccountKey == key.accountKey
                        ) {
                            sinceLastDisk.set(0)
                            val checkpoint = synchronized(workLock) { working.toList() }
                            synchronized(lock(key)) {
                                writePlaylistLocked(
                                    appCtx,
                                    key,
                                    PlaylistSnapshot(
                                        playlistId = key.playlistId,
                                        title = resolvedTitle,
                                        subtitle = resolvedSubtitle,
                                        coverUrl = latestCover,
                                        checkedAt = System.currentTimeMillis(),
                                        entries = checkpoint,
                                        matchVersion = CURRENT_MATCH_VERSION,
                                    ),
                                )
                            }
                        }
                        if (snapshotList != null && activeAccountKey == key.accountKey) {
                            val isLiked = key.playlistId == SpotifyLibrary.LIKED_ID
                            val mergedList = applyRetriedMatches(key, snapshotList)
                            val snapTotal = mergedList.size
                            updatesFlow.emit(
                                PlaylistUpdate(
                                    accountKey = key.accountKey,
                                    browseId = browseId,
                                    songs = mergedList.mapIndexed { i, e -> e.toSong(i, snapTotal, isLiked) },
                                    complete = false,
                                    title = resolvedTitle,
                                    subtitle = resolvedSubtitle,
                                    coverUrl = latestCover,
                                ),
                            )
                        }
                    }
                }
            }

            if (activeAccountKey != key.accountKey) return
            val finalEntries = applyRetriedMatches(key, synchronized(workLock) { working.toList() })
            val finalSnapshot = PlaylistSnapshot(
                playlistId = key.playlistId,
                title = resolvedTitle,
                subtitle = resolvedSubtitle,
                coverUrl = latestCover,
                checkedAt = System.currentTimeMillis(),
                entries = finalEntries,
                matchVersion = CURRENT_MATCH_VERSION,
            )
            currentCoroutineContext().ensureActive()
            synchronized(lock(key)) { writePlaylistLocked(appCtx, key, finalSnapshot) }
            currentCoroutineContext().ensureActive()
            lastSyncErrors.remove(key)
            lastSyncCompleted[key] = true
            updatesFlow.emit(
                PlaylistUpdate(
                    accountKey = key.accountKey,
                    browseId = browseId,
                    songs = finalSnapshot.toSongs(),
                    complete = true,
                    title = resolvedTitle,
                    subtitle = resolvedSubtitle,
                    coverUrl = latestCover,
                ),
            )
        } finally {
            endSyncing(browseId)
        }
    }

    internal fun shouldFlushMatchUpdate(
        pendingTotal: Int,
        completedSinceEmit: Int,
        emittedAny: Boolean,
        elapsedSinceEmitMs: Long,
    ): Boolean = !emittedAny ||
        pendingTotal <= UI_FLUSH_BATCH_SIZE ||
        completedSinceEmit >= UI_FLUSH_BATCH_SIZE ||
        elapsedSinceEmitMs >= UI_FLUSH_INTERVAL_MS

    internal fun needsMissingRetry(snapshot: PlaylistSnapshot?): Boolean =
        snapshot != null &&
            snapshot.matchVersion < CURRENT_MATCH_VERSION &&
            snapshot.entries.any { it.missing || !isCachedMatchCompatible(it) }

    internal fun isCachedMatchCompatible(entry: CachedTrackEntry): Boolean {
        val matched = entry.matched ?: return true
        val wantedLang = com.music.bitchord.data.sources.TrackMatcher.languageMarkersOf(entry.title)
        val matchedLang = com.music.bitchord.data.sources.TrackMatcher.languageMarkersOf(matched.title)
        return wantedLang == matchedLang
    }

    internal data class MergeResult(
        val entries: List<CachedTrackEntry>,
        val pendingIndices: List<Int>,
        val unchanged: Boolean,
    )

    /**
     * Pure diff-merge: reuses cached YouTube matches for any track already present by
     * `spotifyId`, and returns only the indices that still need matching.
     */
    internal fun mergeEntries(
        previous: List<CachedTrackEntry>,
        fresh: List<SpotifyTrack>,
        retryMissing: Boolean = false,
    ): MergeResult {
        val reused = HashMap<String, CachedTrackEntry>(previous.size)
        for (entry in previous) {
            val keepMatch = entry.matched != null && (!retryMissing || isCachedMatchCompatible(entry))
            if (keepMatch || (!retryMissing && entry.missing)) {
                reused.putIfAbsent(entry.spotifyId, entry)
            }
        }
        val entries = ArrayList<CachedTrackEntry>(fresh.size)
        val pending = ArrayList<Int>()
        for (index in fresh.indices) {
            val track = fresh[index]
            val prior = reused[track.id]
            val entry = CachedTrackEntry(
                spotifyId = track.id,
                title = track.title,
                artist = track.artist,
                album = track.album,
                durationMs = track.durationMs,
                imageUrl = track.imageUrl,
                matched = prior?.matched,
                missing = !retryMissing && prior?.matched == null && prior?.missing == true,
            )
            entries += entry
            if (entry.matched == null && !entry.missing) pending += index
        }
        val sameOrder = previous.size == fresh.size &&
            previous.indices.all { previous[it].spotifyId == fresh[it].id }
        val unchanged = sameOrder && pending.isEmpty()
        return MergeResult(entries, pending, unchanged)
    }

    private fun beginSyncing(browseId: String) {
        synchronized(syncingLock) {
            val count = (syncingCounts[browseId] ?: 0) + 1
            syncingCounts[browseId] = count
            if (count == 1) _syncing.value = _syncing.value + browseId
        }
    }

    private fun endSyncing(browseId: String) {
        synchronized(syncingLock) {
            val next = (syncingCounts[browseId] ?: 1) - 1
            if (next <= 0) {
                syncingCounts.remove(browseId)
                _syncing.value = _syncing.value - browseId
            } else {
                syncingCounts[browseId] = next
            }
        }
    }

    private fun lock(key: PlaylistKey): Any = locks.computeIfAbsent(key) { Any() }

    private fun legacyCacheDir(context: Context): File =
        File(context.filesDir, "spotify_snapshots")

    private fun menuKey(accountKey: String): String = "menu_$accountKey"

    private fun playlistKey(accountKey: String, playlistId: String): String =
        "pl_${sha256("$accountKey\u0000$playlistId").take(32)}"

    internal fun menuFile(dir: File, accountKey: String): File =
        File(dir, "${menuKey(accountKey)}.json")

    internal fun playlistFile(dir: File, accountKey: String, playlistId: String): File =
        File(dir, "${playlistKey(accountKey, playlistId)}.json")

    private fun readMenu(context: Context, accountKey: String): Pair<List<SpotifyPlaylist>, Long>? {
        ReChordStoreBridge.awaitMigrationOffMainThread()
        val key = menuKey(accountKey)
        val store = ReChordStoreBridge.store(context)
        if (store != null) {
            val sqlResult = runCatching { store.getKvBlob(KV_MENU_NAMESPACE, key) }
            if (sqlResult.isFailure) return null
            val raw = sqlResult.getOrNull()
            if (raw != null && raw.length <= MAX_SNAPSHOT_BYTES) {
                val parsed = runCatching {
                    val stored = json.decodeFromString<StoredMenu>(raw)
                    if (stored.accountKey == accountKey && (stored.schema == MENU_SCHEMA || stored.schema == SCHEMA)) {
                        val effectiveCheckedAt = if (stored.schema == MENU_SCHEMA) stored.checkedAt else 0L
                        stored.playlists.map { it.toModel() } to effectiveCheckedAt
                    } else null
                }.getOrNull()
                if (parsed != null) return parsed
            }
        }
        val legacy = menuFile(legacyCacheDir(context), accountKey)
        if (!legacy.exists() || legacy.length() <= 0L || legacy.length() > MAX_SNAPSHOT_BYTES) return null
        return runCatching {
            val raw = AtomicFile(legacy).openRead().bufferedReader().use { it.readText() }
            val stored = json.decodeFromString<StoredMenu>(raw)
            if (stored.schema != SCHEMA || stored.accountKey != accountKey) return null
            val durable = store != null && runCatching {
                store.putKvBlob(KV_MENU_NAMESPACE, key, SCHEMA, raw)
                store.checkpointDurable()
                true
            }.getOrDefault(false)
            if (durable) {
                runCatching { legacy.renameTo(File(legacy.parentFile, "${legacy.name}.bak")) }
            }
            stored.playlists.map { it.toModel() } to stored.checkedAt
        }.getOrNull()
    }

    private val Pair<List<SpotifyPlaylist>, Long>.playlists get() = first
    private val Pair<List<SpotifyPlaylist>, Long>.checkedAt get() = second

    private fun writeMenu(context: Context, accountKey: String, playlists: List<SpotifyPlaylist>, checkedAt: Long) {
        val raw = json.encodeToString(
            StoredMenu(
                schema = MENU_SCHEMA,
                accountKey = accountKey,
                checkedAt = checkedAt,
                playlists = playlists.map(StoredPlaylist::from),
            ),
        )
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_SNAPSHOT_BYTES) return
        val store = ReChordStoreBridge.store(context) ?: return
        val key = menuKey(accountKey)
        store.putKvBlob(KV_MENU_NAMESPACE, key, MENU_SCHEMA, raw)
        val legacy = menuFile(legacyCacheDir(context), accountKey)
        if (legacy.isFile && runCatching { store.checkpointDurable() }.isSuccess) {
            runCatching { legacy.renameTo(File(legacy.parentFile, "${legacy.name}.bak")) }
        }
    }

    private fun readFolderMenu(context: Context, accountKey: String, folderUri: String): Pair<List<SpotifyPlaylist>, Long>? {
        val store = ReChordStoreBridge.store(context) ?: return null
        val key = "${menuKey(accountKey)}_f_${sha256(folderUri).take(16)}"
        val raw = runCatching { store.getKvBlob(KV_MENU_NAMESPACE, key) }.getOrNull() ?: return null
        if (raw.length > MAX_SNAPSHOT_BYTES) return null
        return runCatching {
            val stored = json.decodeFromString<StoredMenu>(raw)
            if (stored.accountKey != accountKey) return null
            stored.playlists.map { it.toModel() } to stored.checkedAt
        }.getOrNull()
    }

    private fun writeFolderMenu(
        context: Context,
        accountKey: String,
        folderUri: String,
        playlists: List<SpotifyPlaylist>,
        checkedAt: Long,
    ) {
        val raw = json.encodeToString(
            StoredMenu(
                schema = MENU_SCHEMA,
                accountKey = accountKey,
                checkedAt = checkedAt,
                playlists = playlists.map(StoredPlaylist::from),
            ),
        )
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_SNAPSHOT_BYTES) return
        val store = ReChordStoreBridge.store(context) ?: return
        val key = "${menuKey(accountKey)}_f_${sha256(folderUri).take(16)}"
        store.putKvBlob(KV_MENU_NAMESPACE, key, MENU_SCHEMA, raw)
    }

    private fun readPlaylistLocked(context: Context, key: PlaylistKey): PlaylistSnapshot? {
        synchronized(memoryLock) { memory[key] }?.let { return it }
        ReChordStoreBridge.awaitMigrationOffMainThread()
        val plKey = playlistKey(key.accountKey, key.playlistId)
        val store = ReChordStoreBridge.store(context)
        if (store != null) {
            val sqlResult = runCatching { store.getKvBlob(KV_PLAYLIST_NAMESPACE, plKey) }
            if (sqlResult.isFailure) return null
            val raw = sqlResult.getOrNull()
            if (raw != null && raw.length <= MAX_SNAPSHOT_BYTES) {
                val parsed = decodePlaylistSnapshot(raw, key)
                if (parsed != null) {
                    synchronized(memoryLock) { memory[key] = parsed }
                    return parsed
                }
            }
        }
        val legacy = playlistFile(legacyCacheDir(context), key.accountKey, key.playlistId)
        if (!legacy.exists() || legacy.length() <= 0L || legacy.length() > MAX_SNAPSHOT_BYTES) return null
        return runCatching {
            val raw = AtomicFile(legacy).openRead().bufferedReader().use { it.readText() }
            val snapshot = decodePlaylistSnapshot(raw, key) ?: return null
            val durable = store != null && runCatching {
                store.putKvBlob(KV_PLAYLIST_NAMESPACE, plKey, SCHEMA, raw)
                store.checkpointDurable()
                true
            }.getOrDefault(false)
            if (durable) {
                runCatching { legacy.renameTo(File(legacy.parentFile, "${legacy.name}.bak")) }
            }
            synchronized(memoryLock) { memory[key] = snapshot }
            snapshot
        }.getOrNull()
    }

    private fun decodePlaylistSnapshot(raw: String, key: PlaylistKey): PlaylistSnapshot? = runCatching {
        val stored = json.decodeFromString<StoredPlaylistSnapshot>(raw)
        if (stored.schema != SCHEMA || stored.accountKey != key.accountKey ||
            stored.playlistId != key.playlistId
        ) return null
        PlaylistSnapshot(
            playlistId = stored.playlistId,
            title = stored.title,
            subtitle = stored.subtitle,
            coverUrl = stored.coverUrl,
            checkedAt = stored.checkedAt,
            entries = stored.entries,
            matchVersion = stored.matchVersion,
        )
    }.getOrNull()

    /**
     * Retries YouTube Music matching for a single unavailable Spotify track in
     * [playlistId], bypassing the positive match cache. On a network error,
     * leaves the cached entry untouched and returns [Result.failure]. On a
     * successful match, persists the updated snapshot and emits a
     * [PlaylistUpdate] so the open playlist refreshes in place.
     */
    suspend fun retryTrackMatch(
        context: Context,
        cookie: String,
        playlistId: String,
        spotifyTrackId: String,
        bypassCache: Boolean = true,
        fallbackSong: Song? = null,
    ): Result<Song?> = withContext(Dispatchers.IO) {
        val accKey = accountKey(cookie)
        if (accKey.isEmpty() || spotifyTrackId.isBlank()) return@withContext Result.success(null)
        val appCtx = context.applicationContext ?: context
        val key = PlaylistKey(accKey, playlistId)
        val snapshot = readPlaylist(appCtx, cookie, playlistId)
        val sample = snapshot?.entries?.firstOrNull { it.spotifyId == spotifyTrackId }
        val track = when {
            sample != null -> SpotifyTrack(
                id = sample.spotifyId,
                title = sample.title,
                artist = sample.artist,
                album = sample.album,
                durationMs = sample.durationMs,
                imageUrl = sample.imageUrl,
            )
            fallbackSong != null -> SpotifyTrack(
                id = spotifyTrackId,
                title = fallbackSong.title,
                artist = fallbackSong.artist,
                album = fallbackSong.albumName,
                durationMs = parseDurationMs(fallbackSong.durationText),
                imageUrl = fallbackSong.thumbnailUrl,
            )
            else -> return@withContext Result.success(null)
        }
        val match = try {
            withTimeout(MATCH_TRACK_TIMEOUT_MS) {
                SpotifyImporter.matchTrackCached(track, bypassCache = bypassCache || sample == null)
            }
        } catch (timeout: TimeoutCancellationException) {
            return@withContext Result.failure(timeout)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            return@withContext Result.failure(err)
        }
        if (match == null) return@withContext Result.success(null)

        val resolvedSong = match.copy(thumbnailUrl = match.thumbnailUrl ?: track.imageUrl)
        if (sample == null) {
            // Preview row before snapshot exists on disk: play immediately without
            // persisting into retriedMatches so bulk sync saves the canonical match.
            return@withContext Result.success(resolvedSong)
        }

        val storedMatch = StoredSong.from(resolvedSong)
        val updatedSnapshot = synchronized(lock(key)) {
            retriedMatches.computeIfAbsent(key) { ConcurrentHashMap() }[spotifyTrackId] = storedMatch
            val latest = readPlaylistLocked(appCtx, key) ?: snapshot ?: return@synchronized null
            val updatedEntries = latest.entries.map { entry ->
                if (entry.spotifyId == spotifyTrackId) {
                    entry.copy(
                        matched = StoredSong.from(
                            match.copy(thumbnailUrl = match.thumbnailUrl ?: entry.imageUrl),
                        ),
                        missing = false,
                    )
                } else {
                    entry
                }
            }
            val next = latest.copy(
                entries = updatedEntries,
                matchVersion = CURRENT_MATCH_VERSION,
            )
            writePlaylistLocked(appCtx, key, next)
            next
        }

        if (updatedSnapshot != null) {
            val browseId = SPOTIFY_PAGE_PREFIX + playlistId
            val isComplete = updatedSnapshot.entries.none { it.matched == null && !it.missing }
            updatesFlow.emit(
                PlaylistUpdate(
                    accountKey = accKey,
                    browseId = browseId,
                    songs = updatedSnapshot.toSongs(),
                    complete = isComplete,
                    title = updatedSnapshot.title,
                    subtitle = updatedSnapshot.subtitle,
                    coverUrl = updatedSnapshot.coverUrl,
                ),
            )
        }
        Result.success(resolvedSong)
    }

    private fun parseDurationMs(durationText: String?): Int {
        val parts = durationText?.trim()?.split(":")?.mapNotNull { it.toIntOrNull() } ?: return 0
        val seconds = when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> return 0
        }
        return (seconds * 1000).coerceAtLeast(0)
    }

    private fun applyRetriedMatches(key: PlaylistKey, entries: List<CachedTrackEntry>): List<CachedTrackEntry> {
        val overlay = retriedMatches[key] ?: return entries
        if (overlay.isEmpty()) return entries
        return entries.map { entry ->
            if (entry.matched == null) {
                val retried = overlay[entry.spotifyId]
                if (retried != null) entry.copy(matched = retried, missing = false) else entry
            } else {
                entry
            }
        }
    }

    private fun writePlaylistLocked(context: Context, key: PlaylistKey, snapshot: PlaylistSnapshot) {
        val mergedSnapshot = snapshot.copy(entries = applyRetriedMatches(key, snapshot.entries))
        val raw = json.encodeToString(
            StoredPlaylistSnapshot(
                matchVersion = mergedSnapshot.matchVersion,
                accountKey = key.accountKey,
                playlistId = key.playlistId,
                title = mergedSnapshot.title,
                subtitle = mergedSnapshot.subtitle,
                coverUrl = mergedSnapshot.coverUrl,
                checkedAt = mergedSnapshot.checkedAt,
                entries = mergedSnapshot.entries,
            ),
        )
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_SNAPSHOT_BYTES) return
        val store = ReChordStoreBridge.store(context) ?: return
        val plKey = playlistKey(key.accountKey, key.playlistId)
        store.putKvBlob(KV_PLAYLIST_NAMESPACE, plKey, SCHEMA, raw)
        synchronized(memoryLock) { memory[key] = mergedSnapshot }
        val legacy = playlistFile(legacyCacheDir(context), key.accountKey, key.playlistId)
        if (legacy.isFile && runCatching { store.checkpointDurable() }.isSuccess) {
            runCatching { legacy.renameTo(File(legacy.parentFile, "${legacy.name}.bak")) }
        }
        prune(context)
    }

    private fun prune(context: Context) {
        val store = ReChordStoreBridge.store(context) ?: return
        runCatching {
            store.pruneKvNamespaceOlderThan(KV_PLAYLIST_NAMESPACE, MAX_IDLE_MS)
            store.pruneKvNamespaceBytes(KV_PLAYLIST_NAMESPACE, MAX_DISK_BYTES)
        }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
