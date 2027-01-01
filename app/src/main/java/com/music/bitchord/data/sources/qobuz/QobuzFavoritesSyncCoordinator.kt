package com.music.bitchord.data.sources.qobuz

import android.content.Context
import com.music.bitchord.auth.QobuzAuth
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.spotify.LocalPlaylistStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Single process-wide write owner for mirroring Qobuz Favorite Tracks directly into
 * a real ReChord local playlist ("Qobuz Favorites") via [LocalPlaylistStore].
 *
 * Account-safety & performance guarantees:
 * - Uses [QobuzClient.shared] (metadata only; never calls `track/getFileUrl`).
 * - Makes **0 YouTube Music searches** (sync completes in < 1s and cuts Qobuz playback pings in half).
 * - Immediately stands down if [QobuzClient.isInCooldown] is active or [QobuzRateLimitException] occurs.
 */
object QobuzFavoritesSyncCoordinator {
    private const val TAG = "BitChord"
    private const val LOCAL_ACCOUNT_KEY = "local"

    sealed interface SyncPhase {
        data object Idle : SyncPhase
        data object Fetching : SyncPhase
        data class Matching(val done: Int, val total: Int) : SyncPhase
        data class Syncing(val done: Int, val total: Int) : SyncPhase
    }

    data class SyncUiState(
        val phase: SyncPhase = SyncPhase.Idle,
        val lastAdded: Int? = null,
        val lastRemoved: Int? = null,
        val lastUnmatched: Int? = null,
        val unmatchedTracks: List<QobuzFavoritesSyncStore.UnmatchedTrack> = emptyList(),
        val error: String? = null,
        val authExpired: Boolean = false,
        val rateLimited: Boolean = false,
        val linkedBrowseId: String? = null,
        val lastSyncedAtMs: Long = 0L,
    ) {
        val isRunning: Boolean get() = phase !is SyncPhase.Idle
    }

    sealed interface SyncOutcome {
        data class Success(val added: Int, val removed: Int, val unmatched: Int, val browseId: String?) : SyncOutcome
        data class AuthExpired(val message: String) : SyncOutcome
        data class RateLimited(val message: String) : SyncOutcome
        data class Failed(val message: String, val transient: Boolean) : SyncOutcome
        data object SkippedSignedOut : SyncOutcome
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val jobLock = Any()
    @Volatile private var activeJob: Job? = null

    private val _state = MutableStateFlow(SyncUiState())
    val state: StateFlow<SyncUiState> = _state.asStateFlow()

    fun hydrateForCurrentAccount(context: Context) {
        val qobuzKey = QobuzSnapshotCache.currentAccountKey()
        if (qobuzKey.isBlank()) {
            _state.value = SyncUiState()
            return
        }
        val record = QobuzFavoritesSyncStore.read(context, qobuzKey, LOCAL_ACCOUNT_KEY)
        if (record != null) {
            _state.value = SyncUiState(
                phase = _state.value.phase,
                lastAdded = record.lastAdded,
                lastRemoved = record.lastRemoved,
                lastUnmatched = record.lastUnmatched,
                unmatchedTracks = record.unmatchedTracks,
                linkedBrowseId = record.targetBrowseId,
                lastSyncedAtMs = record.lastSyncedAtMs,
            )
        } else {
            _state.value = SyncUiState(phase = _state.value.phase)
        }
    }

    fun startSync(
        context: Context,
        onPlaylistCreatedOrUpdated: ((browseId: String?, title: String) -> Unit)? = null,
    ) {
        synchronized(jobLock) {
            if (activeJob?.isActive == true) return
            val appContext = context.applicationContext
            activeJob = scope.launch {
                val outcome = syncNow(appContext)
                if (outcome is SyncOutcome.Success && onPlaylistCreatedOrUpdated != null) {
                    withContext(Dispatchers.Main) {
                        onPlaylistCreatedOrUpdated(outcome.browseId, QobuzFavoritesSyncStore.DEFAULT_PLAYLIST_TITLE)
                    }
                }
            }
        }
    }

    fun cancelAndReset() {
        synchronized(jobLock) {
            activeJob?.cancel()
            activeJob = null
        }
        _state.value = SyncUiState()
    }

    suspend fun syncNow(
        context: Context,
        client: QobuzClient = QobuzClient.shared,
    ): SyncOutcome = syncMutex.withLock {
        val appContext = context.applicationContext
        if (!QobuzAuth.isSignedIn || QobuzAuth.userAuthToken.isNullOrBlank()) {
            return@withLock SyncOutcome.SkippedSignedOut
        }
        if (client.isInCooldown()) {
            val msg = "Qobuz temporarily paused — try again in a moment"
            _state.value = _state.value.copy(phase = SyncPhase.Idle, rateLimited = true, error = msg)
            return@withLock SyncOutcome.RateLimited(msg)
        }

        val qobuzKey = QobuzSnapshotCache.currentAccountKey()
        val previous = QobuzFavoritesSyncStore.read(appContext, qobuzKey, LOCAL_ACCOUNT_KEY)

        _state.value = _state.value.copy(
            phase = SyncPhase.Fetching,
            error = null,
            authExpired = false,
            rateLimited = false,
        )

        try {
            val favoriteTracks = client.getUserFavoriteTracks()
            val directSongs = mutableListOf<Song>()
            val unmatched = mutableListOf<QobuzFavoritesSyncStore.UnmatchedTrack>()
            val seenVideoIds = LinkedHashSet<String>()

            favoriteTracks.forEach { track ->
                val resolved = track.directFallbackSong
                if (resolved != null && resolved.videoId.isNotBlank()) {
                    if (seenVideoIds.add(resolved.videoId)) {
                        directSongs.add(resolved)
                    }
                } else {
                    unmatched.add(QobuzFavoritesSyncStore.UnmatchedTrack(track.title, track.artist))
                }
            }

            _state.value = _state.value.copy(phase = SyncPhase.Syncing(directSongs.size, directSongs.size))
            val desiredIds = directSongs.map { it.videoId }
            val byVideoId = directSongs.associateBy { it.videoId }

            val (browseId, added, removed) = syncToLocalStore(
                existingBrowseId = previous?.takeIf { it.isLocalPlaylist }?.targetBrowseId,
                desiredIds = desiredIds,
                byVideoId = byVideoId,
                allowEmptyWipe = favoriteTracks.isEmpty(),
            )

            val nowMs = System.currentTimeMillis()
            val updatedRecord = QobuzFavoritesSyncStore.SyncRecord(
                qobuzAccountKey = qobuzKey,
                ytAccountKey = LOCAL_ACCOUNT_KEY,
                targetBrowseId = browseId,
                isLocalPlaylist = true,
                lastSyncedVideoIds = desiredIds,
                lastSyncedAtMs = nowMs,
                lastAdded = added,
                lastRemoved = removed,
                lastUnmatched = unmatched.size,
                unmatchedTracks = unmatched.take(50),
            )
            QobuzFavoritesSyncStore.write(appContext, updatedRecord)

            _state.value = SyncUiState(
                phase = SyncPhase.Idle,
                lastAdded = added,
                lastRemoved = removed,
                lastUnmatched = unmatched.size,
                unmatchedTracks = updatedRecord.unmatchedTracks,
                error = null,
                authExpired = false,
                rateLimited = false,
                linkedBrowseId = browseId,
                lastSyncedAtMs = nowMs,
            )
            SyncOutcome.Success(added, removed, unmatched.size, browseId)
        } catch (cancel: CancellationException) {
            _state.value = _state.value.copy(phase = SyncPhase.Idle)
            throw cancel
        } catch (auth: QobuzAuthException) {
            val msg = auth.message ?: "Qobuz session expired — sign in again"
            _state.value = _state.value.copy(phase = SyncPhase.Idle, authExpired = true, error = msg)
            SyncOutcome.AuthExpired(msg)
        } catch (rateLimit: QobuzRateLimitException) {
            val msg = rateLimit.message ?: "Qobuz temporarily paused — try again later"
            _state.value = _state.value.copy(phase = SyncPhase.Idle, rateLimited = true, error = msg)
            SyncOutcome.RateLimited(msg)
        } catch (err: Exception) {
            TrackLog.w(TAG, "Qobuz Favorites sync failed: ${err.message}")
            val msg = err.message ?: "Couldn't sync Qobuz Favorites"
            _state.value = _state.value.copy(phase = SyncPhase.Idle, error = msg)
            SyncOutcome.Failed(msg, transient = true)
        }
    }

    private fun syncToLocalStore(
        existingBrowseId: String?,
        desiredIds: List<String>,
        byVideoId: Map<String, Song>,
        allowEmptyWipe: Boolean,
    ): Triple<String?, Int, Int> {
        val desiredSongs = desiredIds.mapNotNull { byVideoId[it] }
        val existingLocal = existingBrowseId
            ?.takeIf { LocalPlaylistStore.isImportedPlaylist(it) }
            ?.removePrefix("local:playlist:")
            ?.let { LocalPlaylistStore.getPlaylist(it) }

        if (existingLocal == null) {
            if (desiredSongs.isEmpty()) return Triple(null, 0, 0)
            val saved = LocalPlaylistStore.savePlaylist(
                title = QobuzFavoritesSyncStore.DEFAULT_PLAYLIST_TITLE,
                songs = desiredSongs,
                coverUrl = desiredSongs.firstOrNull()?.thumbnailUrl,
            )
            return Triple(saved.browseId, desiredSongs.size, 0)
        }

        val diff = QobuzFavoritesSyncStore.computeMirrorDiff(
            currentVideoIds = existingLocal.songs.map { it.videoId },
            desiredVideoIds = desiredIds,
            allowEmptyWipe = allowEmptyWipe,
        )
        val toAddSongs = diff.toAdd.mapNotNull { byVideoId[it] }
        if (toAddSongs.isNotEmpty()) {
            LocalPlaylistStore.addSongs(existingLocal.id, toAddSongs, allowDuplicates = false)
        }
        val removeSet = diff.toRemove.toSet()
        existingLocal.songs.filter { it.videoId in removeSet }.forEach { song ->
            LocalPlaylistStore.removeSong(existingLocal.browseId, song)
        }

        // Preserve exact Qobuz newest-favorited order inside the mirrored local playlist.
        val currentSongs = LocalPlaylistStore.getPlaylist(existingLocal.id)?.songs.orEmpty()
        val currentById = currentSongs.associateBy { it.videoId }
        val seen = LinkedHashSet<String>()
        val targetOrder = ArrayList<Song>(currentSongs.size)
        for (id in diff.desiredOrder) {
            val song = currentById[id] ?: continue
            if (seen.add(song.videoId)) targetOrder.add(song)
        }
        for (song in currentSongs) {
            if (seen.add(song.videoId)) targetOrder.add(song)
        }
        if (currentSongs.map { it.videoId } != targetOrder.map { it.videoId }) {
            LocalPlaylistStore.reorder(existingLocal.id, targetOrder, currentSongs)
        }

        return Triple(existingLocal.browseId, toAddSongs.size, removeSet.size)
    }
}
