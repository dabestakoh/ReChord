package com.music.bitchord.data.spotify

import android.content.Context
import com.music.bitchord.R
import com.music.bitchord.auth.AuthStore
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.PlaylistPrivacy
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Single process-wide write owner for mirroring Spotify Liked Songs into a real
 * ReChord playlist (YouTube Music private playlist when signed in, or
 * [LocalPlaylistStore] when signed out).
 */
object SpotifyLikedSyncCoordinator {

    private const val ADD_BATCH_SIZE = 50
    private const val REMOVE_BATCH_SIZE = 50
    private const val BATCH_DELAY_MS = 250L

    sealed interface SyncPhase {
        data object Idle : SyncPhase
        data object Matching : SyncPhase
        data class Syncing(val done: Int, val total: Int) : SyncPhase
        data object Reordering : SyncPhase
    }

    data class SyncUiState(
        val phase: SyncPhase = SyncPhase.Idle,
        val lastAdded: Int? = null,
        val lastRemoved: Int? = null,
        val lastUnmatched: Int? = null,
        val unmatchedTracks: List<SpotifyLikedSyncStore.UnmatchedTrack> = emptyList(),
        val partialNote: String? = null,
        val error: String? = null,
        val authExpired: Boolean = false,
        val linkedBrowseId: String? = null,
        val lastSyncedAtMs: Long = 0L,
    ) {
        val isRunning: Boolean get() = phase !is SyncPhase.Idle
    }

    sealed interface SyncOutcome {
        data class Success(val added: Int, val removed: Int, val unmatched: Int, val browseId: String?) : SyncOutcome
        data class AuthExpired(val message: String) : SyncOutcome
        data class Failed(val message: String, val transient: Boolean) : SyncOutcome
        data object Cancelled : SyncOutcome
        data object SkippedSignedOut : SyncOutcome
    }

    private class AccountSwitchedException : RuntimeException()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val jobLock = Any()
    @Volatile private var activeJob: Job? = null
    @Volatile private var runningSyncJob: Job? = null
    @Volatile private var runningSpotifyAccountKey: String? = null

    private val _state = MutableStateFlow(SyncUiState())
    val state: StateFlow<SyncUiState> = _state.asStateFlow()

    fun startSync(
        context: Context,
        onPlaylistCreatedOrUpdated: ((browseId: String?, title: String) -> Unit)? = null,
    ) {
        synchronized(jobLock) {
            if (activeJob?.isActive == true || runningSyncJob?.isActive == true) return
            val appContext = context.applicationContext
            activeJob = scope.launch {
                val outcome = syncNow(appContext)
                if (outcome is SyncOutcome.Success && onPlaylistCreatedOrUpdated != null) {
                    withContext(Dispatchers.Main) {
                        onPlaylistCreatedOrUpdated.invoke(
                            outcome.browseId,
                            SpotifyLikedSyncStore.DEFAULT_PLAYLIST_TITLE,
                        )
                    }
                }
            }
        }
    }

    /** Cancels whichever sync is currently running — manual OR background worker. */
    fun cancelSync() {
        val jobsToCancel = synchronized(jobLock) {
            val list = listOfNotNull(activeJob, runningSyncJob)
            activeJob = null
            runningSyncJob = null
            runningSpotifyAccountKey = null
            list
        }
        jobsToCancel.forEach { it.cancel() }
        _state.value = _state.value.copy(phase = SyncPhase.Idle)
    }

    fun hydrateForAccount(context: Context, cookie: String) {
        val accountKey = SpotifySnapshotCache.accountKey(cookie)
        val runningKey = synchronized(jobLock) { runningSpotifyAccountKey }
        if (runningKey != null && runningKey != accountKey) {
            cancelSync()
        }
        if (accountKey.isEmpty()) {
            _state.value = SyncUiState()
            return
        }
        val ytKey = currentYtListenerKey(context)
        val meta = SpotifyLikedSyncStore.get(context, accountKey)
        if (!_state.value.isRunning) {
            _state.value = SyncUiState(
                phase = SyncPhase.Idle,
                linkedBrowseId = meta.browseIdFor(ytKey),
                lastSyncedAtMs = meta.lastSyncedAtMs,
                lastAdded = meta.lastAddedCount.takeIf { meta.lastSyncedAtMs > 0L },
                lastRemoved = meta.lastRemovedCount.takeIf { meta.lastSyncedAtMs > 0L },
                lastUnmatched = meta.lastUnmatchedCount.takeIf { meta.lastSyncedAtMs > 0L },
                unmatchedTracks = meta.unmatchedTracks,
                authExpired = meta.authExpired,
                error = null,
                partialNote = null,
            )
        }
    }

    private fun currentYtListenerKey(context: Context): String? {
        val auth = AuthStore(context.applicationContext)
        if (!auth.isSignedIn) return null
        val account = auth.activeSession?.accountId ?: return null
        val profile = auth.resolvedActiveProfileId ?: return null
        return "$account:$profile"
    }

    suspend fun syncNow(context: Context): SyncOutcome {
        val appContext = context.applicationContext
        val cookie = AppSettings.spotifySpdcToken.value.trim()
        if (cookie.isEmpty()) return SyncOutcome.SkippedSignedOut
        val accountKey = SpotifySnapshotCache.accountKey(cookie)
        if (accountKey.isEmpty()) return SyncOutcome.SkippedSignedOut

        return syncMutex.withLock {
            val myJob = currentCoroutineContext()[Job]
            synchronized(jobLock) {
                runningSyncJob = myJob
                runningSpotifyAccountKey = accountKey
            }
            try {
                val ytListenerKey = currentYtListenerKey(appContext)
                val previous = SpotifyLikedSyncStore.get(appContext, accountKey)
                val existingBrowseId = previous.browseIdFor(ytListenerKey)

                _state.value = _state.value.copy(
                    phase = SyncPhase.Matching,
                    error = null,
                    partialNote = null,
                    authExpired = false,
                    linkedBrowseId = existingBrowseId,
                    lastSyncedAtMs = previous.lastSyncedAtMs,
                )

                val awaited = SpotifySnapshotCache.syncAndAwaitPlaylist(
                    context = appContext,
                    cookie = cookie,
                    playlistId = SpotifyLibrary.LIKED_ID,
                )

                if (awaited.authFailed) {
                    SpotifyLikedSyncStore.markAuthExpired(appContext, accountKey, true)
                    val msg = awaited.error ?: appContext.getString(R.string.spotify_liked_sync_error_auth_expired)
                    _state.value = _state.value.copy(
                        phase = SyncPhase.Idle,
                        authExpired = true,
                        error = msg,
                    )
                    return@withLock SyncOutcome.AuthExpired(msg)
                }

                // Do not treat a failed Spotify fetch as a successful sync (even if a stale cache exists).
                if (awaited.error != null || awaited.snapshot == null) {
                    val msg = awaited.error ?: appContext.getString(R.string.spotify_liked_sync_error_load_failed)
                    _state.value = _state.value.copy(phase = SyncPhase.Idle, error = msg)
                    return@withLock SyncOutcome.Failed(msg, transient = true)
                }

                val snapshot = awaited.snapshot
                val totalEntries = snapshot.entries.size
                val desiredSpotifyIds = ArrayList<String>(totalEntries)
                val matchedBySpotifyId = LinkedHashMap<String, Song>(totalEntries)
                var hasPending = false
                var unmatchedCount = 0
                val unmatchedTracks = ArrayList<SpotifyLikedSyncStore.UnmatchedTrack>()

                snapshot.entries.forEachIndexed { index, entry ->
                    desiredSpotifyIds.add(entry.spotifyId)
                    val song = entry.toSong(index, totalEntries, true)
                    if (SpotifyLikedSyncStore.isPlayableMatch(song)) {
                        matchedBySpotifyId[entry.spotifyId] = song
                    } else if (entry.matched == null && !entry.missing) {
                        hasPending = true
                    } else {
                        unmatchedCount++
                        if (unmatchedTracks.size < SpotifyLikedSyncStore.MAX_STORED_UNMATCHED) {
                            unmatchedTracks.add(
                                SpotifyLikedSyncStore.UnmatchedTrack(
                                    title = entry.title,
                                    artist = entry.artist,
                                ),
                            )
                        }
                    }
                }

                val fetchComplete = awaited.completed && awaited.error == null
                val abortRemovals = SpotifyLikedSyncStore.shouldAbortRemovals(
                    fetchComplete = fetchComplete,
                    hasPending = hasPending,
                    desiredCount = desiredSpotifyIds.size,
                    previousSyncedCount = previous.lastSyncedCount,
                )

                var partialNote: String? = null
                if (abortRemovals && previous.lastSyncedCount > 0) {
                    partialNote = if (desiredSpotifyIds.isEmpty()) {
                        appContext.getString(R.string.spotify_liked_sync_note_empty_paused)
                    } else {
                        appContext.getString(R.string.spotify_liked_sync_note_pending_paused)
                    }
                }

                val previousDestMap = previous.trackMapFor(ytListenerKey)
                val ensureSameYtAccount: () -> Unit = {
                    val liveSpotifyKey = SpotifySnapshotCache.accountKey(AppSettings.spotifySpdcToken.value)
                    if (currentYtListenerKey(appContext) != ytListenerKey || liveSpotifyKey != accountKey) {
                        throw AccountSwitchedException()
                    }
                }
                ensureSameYtAccount()

                val nextTrackMap = buildTrackMap(desiredSpotifyIds, matchedBySpotifyId, previousDestMap)
                val persistBrowseIdImmediately: (String) -> Unit = { createdId ->
                    ensureSameYtAccount()
                    val currentMeta = SpotifyLikedSyncStore.get(appContext, accountKey)
                    SpotifyLikedSyncStore.save(
                        appContext,
                        accountKey,
                        currentMeta.withBrowseIdFor(ytListenerKey, createdId),
                    )
                    _state.value = _state.value.copy(linkedBrowseId = createdId)
                }

                val syncResult = if (ytListenerKey != null) {
                    syncToYouTubeMusic(
                        appContext = appContext,
                        existingBrowseId = existingBrowseId,
                        desiredSpotifyIds = desiredSpotifyIds,
                        matchedBySpotifyId = matchedBySpotifyId,
                        previousTrackMap = previousDestMap,
                        allowRemovals = !abortRemovals,
                        ensureSameAccount = ensureSameYtAccount,
                        onCreatedBrowseId = persistBrowseIdImmediately,
                        onPartial = { partialNote = it },
                    )
                } else {
                    syncToLocalStore(
                        existingBrowseId = existingBrowseId,
                        desiredSpotifyIds = desiredSpotifyIds,
                        matchedBySpotifyId = matchedBySpotifyId,
                        previousTrackMap = previousDestMap,
                        allowRemovals = !abortRemovals,
                    )
                }

                ensureSameYtAccount()
                val nowMs = System.currentTimeMillis()
                val updatedMeta = SpotifyLikedSyncStore.mergeMetadataAfterSync(
                    previous = SpotifyLikedSyncStore.get(appContext, accountKey),
                    ytListenerKey = ytListenerKey,
                    browseId = syncResult.browseId,
                    newTrackMap = nextTrackMap,
                    matchedCount = matchedBySpotifyId.size,
                    added = syncResult.added,
                    removed = syncResult.removed,
                    unmatched = unmatchedCount,
                    nowMs = nowMs,
                    removalsAborted = abortRemovals || syncResult.hadFailures,
                    failedAddVideoIds = syncResult.failedAddVideoIds,
                    unmatchedTracks = unmatchedTracks,
                )
                SpotifyLikedSyncStore.save(appContext, accountKey, updatedMeta)

                if (syncResult.hadFailures) {
                    val failureMsg = partialNote ?: appContext.getString(R.string.spotify_liked_sync_error_partial_retry)
                    _state.value = SyncUiState(
                        phase = SyncPhase.Idle,
                        lastAdded = syncResult.added,
                        lastRemoved = syncResult.removed,
                        lastUnmatched = unmatchedCount,
                        unmatchedTracks = updatedMeta.unmatchedTracks,
                        partialNote = failureMsg,
                        error = null,
                        authExpired = false,
                        linkedBrowseId = syncResult.browseId,
                        lastSyncedAtMs = nowMs,
                    )
                    return@withLock SyncOutcome.Failed(failureMsg, transient = true)
                }

                _state.value = SyncUiState(
                    phase = SyncPhase.Idle,
                    lastAdded = syncResult.added,
                    lastRemoved = syncResult.removed,
                    lastUnmatched = unmatchedCount,
                    unmatchedTracks = updatedMeta.unmatchedTracks,
                    partialNote = partialNote,
                    error = null,
                    authExpired = false,
                    linkedBrowseId = syncResult.browseId,
                    lastSyncedAtMs = nowMs,
                )
                SyncOutcome.Success(
                    added = syncResult.added,
                    removed = syncResult.removed,
                    unmatched = unmatchedCount,
                    browseId = syncResult.browseId,
                )
            } catch (cancel: CancellationException) {
                _state.value = _state.value.copy(phase = SyncPhase.Idle)
                throw cancel
            } catch (switched: AccountSwitchedException) {
                val msg = appContext.getString(R.string.spotify_liked_sync_error_account_changed)
                _state.value = _state.value.copy(phase = SyncPhase.Idle, error = msg)
                SyncOutcome.Failed(msg, transient = true)
            } catch (err: Exception) {
                val msg = err.message ?: appContext.getString(R.string.spotify_liked_sync_error_failed)
                _state.value = _state.value.copy(phase = SyncPhase.Idle, error = msg)
                SyncOutcome.Failed(msg, transient = true)
            } finally {
                synchronized(jobLock) {
                    if (runningSyncJob === myJob) {
                        runningSyncJob = null
                        runningSpotifyAccountKey = null
                    }
                }
            }
        }
    }

    private data class BackendResult(
        val browseId: String,
        val added: Int,
        val removed: Int,
        val hadFailures: Boolean = false,
        val failedAddVideoIds: Set<String> = emptySet(),
    )

    private fun buildTrackMap(
        desiredSpotifyIds: List<String>,
        matchedBySpotifyId: Map<String, Song>,
        previous: Map<String, String>,
    ): Map<String, String> {
        val out = LinkedHashMap<String, String>(desiredSpotifyIds.size)
        for (spotifyId in desiredSpotifyIds) {
            val videoId = matchedBySpotifyId[spotifyId]?.videoId ?: previous[spotifyId]
            if (!videoId.isNullOrBlank()) out[spotifyId] = videoId
        }
        return out
    }

    private suspend fun syncToYouTubeMusic(
        appContext: Context,
        existingBrowseId: String?,
        desiredSpotifyIds: List<String>,
        matchedBySpotifyId: Map<String, Song>,
        previousTrackMap: Map<String, String>,
        allowRemovals: Boolean,
        ensureSameAccount: () -> Unit,
        onCreatedBrowseId: (String) -> Unit,
        onPartial: (String) -> Unit,
    ): BackendResult {
        val desiredSongsInOrder = desiredSpotifyIds
            .mapNotNull { matchedBySpotifyId[it] }
            .distinctBy { it.videoId }

        if (existingBrowseId.isNullOrBlank()) {
            return createYtPlaylistInOrder(appContext, desiredSongsInOrder, ensureSameAccount, onCreatedBrowseId, onPartial)
        }

        val playlistId = existingBrowseId.removePrefix("VL")
        ensureSameAccount()
        val entriesResult = YtMusicRepository.playlistEntries(existingBrowseId)
        val existingEntries = entriesResult.getOrElse { err ->
            ensureSameAccount()
            if (SpotifyLikedSyncStore.isDefinitelyDeletedPlaylistError(err.message)) {
                return createYtPlaylistInOrder(appContext, desiredSongsInOrder, ensureSameAccount, onCreatedBrowseId, onPartial)
            }
            // Playlist unreadable or past MAX_PLAYLIST_PAGES: still append truly new songs,
            // skip removals & reordering safely.
            val knownVideoIds = previousTrackMap.values.toHashSet()
            val toAddFallback = desiredSongsInOrder.filter { it.videoId !in knownVideoIds }
            var addedFallback = 0
            val failedAddIds = HashSet<String>()
            toAddFallback.chunked(ADD_BATCH_SIZE).forEach { chunk ->
                ensureSameAccount()
                val res = YtMusicRepository.addToPlaylist(playlistId, chunk.map { it.videoId }, allowDuplicates = false)
                if (res.isSuccess) {
                    addedFallback += chunk.size
                } else {
                    chunk.forEach { failedAddIds.add(it.videoId) }
                }
                if (toAddFallback.size > ADD_BATCH_SIZE) delay(BATCH_DELAY_MS)
            }
            onPartial(appContext.getString(R.string.spotify_liked_sync_note_read_partial))
            return BackendResult(
                browseId = existingBrowseId,
                added = addedFallback,
                removed = 0,
                hadFailures = failedAddIds.isNotEmpty(),
                failedAddVideoIds = failedAddIds,
            )
        }

        val diff = SpotifyLikedSyncStore.computeMirrorDiff(
            desiredSpotifyIds = desiredSpotifyIds,
            matchedBySpotifyId = matchedBySpotifyId,
            existingSongs = existingEntries,
            previousTrackMap = previousTrackMap,
            allowRemovals = allowRemovals,
            requireSetVideoIdForRemoval = true,
        )

        val totalWork = diff.toAdd.size + diff.toRemove.size
        var done = 0
        var added = 0
        var removed = 0
        val failedAddIds = HashSet<String>()
        var failedRemoveChunks = 0

        diff.toAdd.chunked(ADD_BATCH_SIZE).forEach { chunk ->
            ensureSameAccount()
            _state.value = _state.value.copy(phase = SyncPhase.Syncing(done, totalWork))
            val res = YtMusicRepository.addToPlaylist(playlistId, chunk.map { it.videoId }, allowDuplicates = false)
            if (res.isSuccess) {
                added += chunk.size
            } else {
                chunk.forEach { failedAddIds.add(it.videoId) }
            }
            done += chunk.size
            if (totalWork > ADD_BATCH_SIZE) delay(BATCH_DELAY_MS)
        }

        diff.toRemove.chunked(REMOVE_BATCH_SIZE).forEach { chunk ->
            val pairs = chunk.mapNotNull { song ->
                val setId = song.setVideoId ?: return@mapNotNull null
                setId to song.videoId
            }
            if (pairs.isNotEmpty()) {
                ensureSameAccount()
                _state.value = _state.value.copy(phase = SyncPhase.Syncing(done, totalWork))
                val res = YtMusicRepository.removeFromPlaylist(playlistId, pairs)
                if (res.isSuccess) removed += pairs.size else failedRemoveChunks++
            }
            done += chunk.size
            if (totalWork > REMOVE_BATCH_SIZE) delay(BATCH_DELAY_MS)
        }

        val updatedEntries = if (added > 0 || removed > 0) {
            ensureSameAccount()
            YtMusicRepository.playlistEntries(existingBrowseId).getOrNull()
        } else {
            existingEntries
        }
        if (updatedEntries != null) {
            val currentSetIds = updatedEntries.mapNotNull { it.setVideoId }
            val targetSetIds = SpotifyLikedSyncStore.computeTargetSetVideoIds(
                desiredOrderVideoIds = diff.targetOrderVideoIds,
                currentEntries = updatedEntries,
            )
            if (currentSetIds.isNotEmpty() && currentSetIds != targetSetIds && currentSetIds.size == targetSetIds.size) {
                ensureSameAccount()
                _state.value = _state.value.copy(phase = SyncPhase.Reordering)
                val reorderResult = YtMusicRepository.reorderPlaylist(playlistId, currentSetIds, targetSetIds)
                if (reorderResult.isFailure) {
                    onPartial(appContext.getString(R.string.spotify_liked_sync_note_reorder_failed))
                }
            }
        }

        val hadFailures = failedAddIds.isNotEmpty() || failedRemoveChunks > 0
        if (hadFailures) {
            onPartial(appContext.getString(R.string.spotify_liked_sync_note_batches_failed))
        }

        return BackendResult(
            browseId = existingBrowseId,
            added = added,
            removed = removed,
            hadFailures = hadFailures,
            failedAddVideoIds = failedAddIds,
        )
    }

    private suspend fun createYtPlaylistInOrder(
        appContext: Context,
        songsInOrder: List<Song>,
        ensureSameAccount: () -> Unit,
        onCreatedBrowseId: (String) -> Unit,
        onPartial: (String) -> Unit,
    ): BackendResult {
        ensureSameAccount()
        val initialIds = songsInOrder.take(ADD_BATCH_SIZE).map { it.videoId }
        val createdId = YtMusicRepository.createPlaylist(
            title = SpotifyLikedSyncStore.DEFAULT_PLAYLIST_TITLE,
            privacy = PlaylistPrivacy.PRIVATE,
            videoIds = initialIds,
        ).getOrThrow()
        val rawId = createdId.removePrefix("VL")
        val browseId = "VL$rawId"
        // Persist immediately so cancelling or killing mid-batch never creates duplicates.
        onCreatedBrowseId(browseId)

        var added = initialIds.size
        val failedAddIds = HashSet<String>()
        val remaining = songsInOrder.drop(ADD_BATCH_SIZE)
        var done = initialIds.size
        remaining.chunked(ADD_BATCH_SIZE).forEach { chunk ->
            ensureSameAccount()
            _state.value = _state.value.copy(phase = SyncPhase.Syncing(done, songsInOrder.size))
            val res = YtMusicRepository.addToPlaylist(rawId, chunk.map { it.videoId }, allowDuplicates = false)
            if (res.isSuccess) {
                added += chunk.size
            } else {
                chunk.forEach { failedAddIds.add(it.videoId) }
            }
            done += chunk.size
            if (remaining.size > ADD_BATCH_SIZE) delay(BATCH_DELAY_MS)
        }
        if (failedAddIds.isNotEmpty()) {
            onPartial(appContext.getString(R.string.spotify_liked_sync_note_created_partial))
        }
        return BackendResult(
            browseId = browseId,
            added = added,
            removed = 0,
            hadFailures = failedAddIds.isNotEmpty(),
            failedAddVideoIds = failedAddIds,
        )
    }

    private fun syncToLocalStore(
        existingBrowseId: String?,
        desiredSpotifyIds: List<String>,
        matchedBySpotifyId: Map<String, Song>,
        previousTrackMap: Map<String, String>,
        allowRemovals: Boolean,
    ): BackendResult {
        val desiredSongsInOrder = desiredSpotifyIds
            .mapNotNull { matchedBySpotifyId[it] }
            .distinctBy { it.videoId }

        val existingLocal = existingBrowseId
            ?.takeIf { LocalPlaylistStore.isImportedPlaylist(it) }
            ?.removePrefix("local:playlist:")
            ?.let { LocalPlaylistStore.getPlaylist(it) }

        if (existingLocal == null) {
            val saved = LocalPlaylistStore.savePlaylist(
                title = SpotifyLikedSyncStore.DEFAULT_PLAYLIST_TITLE,
                songs = desiredSongsInOrder,
                coverUrl = SpotifyCustomCoverStore.LIKED_SONGS_FALLBACK_COVER,
            )
            return BackendResult(
                browseId = saved.browseId,
                added = desiredSongsInOrder.size,
                removed = 0,
            )
        }

        // Reuse the same pure computeMirrorDiff helper for local playlists.
        val diff = SpotifyLikedSyncStore.computeMirrorDiff(
            desiredSpotifyIds = desiredSpotifyIds,
            matchedBySpotifyId = matchedBySpotifyId,
            existingSongs = existingLocal.songs,
            previousTrackMap = previousTrackMap,
            allowRemovals = allowRemovals,
            requireSetVideoIdForRemoval = false,
        )

        if (diff.toAdd.isNotEmpty()) {
            LocalPlaylistStore.addSongs(existingLocal.id, diff.toAdd, allowDuplicates = false)
        }
        diff.toRemove.forEach { song ->
            LocalPlaylistStore.removeSong(existingLocal.browseId, song)
        }

        val currentSongs = LocalPlaylistStore.getPlaylist(existingLocal.id)?.songs.orEmpty()
        val byVideoId = currentSongs.associateBy { it.videoId }
        val reordered = LinkedHashSet<String>()
        val targetSongs = ArrayList<Song>(currentSongs.size)
        for (videoId in diff.targetOrderVideoIds) {
            val current = byVideoId[videoId] ?: continue
            if (reordered.add(current.videoId)) targetSongs.add(current)
        }
        for (current in currentSongs) {
            if (reordered.add(current.videoId)) targetSongs.add(current)
        }
        if (currentSongs.map { it.videoId } != targetSongs.map { it.videoId }) {
            LocalPlaylistStore.reorder(existingLocal.id, targetSongs, currentSongs)
        }

        return BackendResult(
            browseId = existingLocal.browseId,
            added = diff.toAdd.size,
            removed = diff.toRemove.size,
        )
    }
}
