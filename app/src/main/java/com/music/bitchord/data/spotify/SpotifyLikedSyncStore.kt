package com.music.bitchord.data.spotify

import android.content.Context
import android.content.SharedPreferences
import com.music.bitchord.data.model.SPOTIFY_MISSING_PREFIX
import com.music.bitchord.data.model.SPOTIFY_PENDING_PREFIX
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Persisted mirror-sync metadata for a single Spotify account's Liked Songs
 * playlist, plus pure, unit-testable diff, wipe-guard, and order helpers.
 */
object SpotifyLikedSyncStore {
    private const val PREF_NAME = "rechord_spotify_liked_sync"
    private const val KEY_PREFIX = "account_"
    const val DEFAULT_PLAYLIST_TITLE = "Spotify Liked Songs"
    const val MAX_STORED_UNMATCHED = 200

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    data class UnmatchedTrack(
        val title: String,
        val artist: String,
    )

    @Serializable
    data class AccountSyncMetadata(
        /** Legacy single link kept for backward compatibility. */
        val linkedBrowseId: String? = null,
        /** Per-YouTube-account linked playlist browseId (`listenerKey -> VL...`). */
        val linkedYouTubeIds: Map<String, String> = emptyMap(),
        /** Linked local playlist browseId (`local:playlist:...`) when signed out of YT Music. */
        val linkedLocalBrowseId: String? = null,
        val linkedTitle: String = DEFAULT_PLAYLIST_TITLE,
        /** Legacy shared track map (migrated on read when per-destination map is empty). */
        val syncedTrackMap: Map<String, String> = emptyMap(),
        /** Per-destination `spotifyId -> videoId` maps (`ytListenerKey` or `"local"`). */
        val syncedTrackMapsByDest: Map<String, Map<String, String>> = emptyMap(),
        val lastSyncedAtMs: Long = 0L,
        val lastSyncedCount: Int = 0,
        val lastAddedCount: Int = 0,
        val lastRemovedCount: Int = 0,
        val lastUnmatchedCount: Int = 0,
        val unmatchedTracks: List<UnmatchedTrack> = emptyList(),
        val authExpired: Boolean = false,
        val savedLocally: Boolean = false,
    ) {
        fun browseIdFor(ytListenerKey: String?): String? =
            if (!ytListenerKey.isNullOrBlank()) {
                linkedYouTubeIds[ytListenerKey]
                    ?: if (linkedYouTubeIds.isEmpty()) {
                        linkedBrowseId?.takeIf { !LocalPlaylistStore.isImportedPlaylist(it) }
                    } else null
            } else {
                linkedLocalBrowseId
                    ?: linkedBrowseId?.takeIf { LocalPlaylistStore.isImportedPlaylist(it) }
            }

        fun destinationKey(ytListenerKey: String?): String =
            ytListenerKey?.takeIf { it.isNotBlank() } ?: "local"

        fun trackMapFor(ytListenerKey: String?): Map<String, String> {
            val key = destinationKey(ytListenerKey)
            return syncedTrackMapsByDest[key]
                ?: if (syncedTrackMapsByDest.isEmpty()) syncedTrackMap else emptyMap()
        }

        fun withBrowseIdFor(ytListenerKey: String?, browseId: String): AccountSyncMetadata =
            if (!ytListenerKey.isNullOrBlank()) {
                copy(
                    linkedBrowseId = browseId,
                    linkedYouTubeIds = linkedYouTubeIds + (ytListenerKey to browseId),
                    savedLocally = false,
                )
            } else {
                copy(
                    linkedBrowseId = browseId,
                    linkedLocalBrowseId = browseId,
                    savedLocally = true,
                )
            }
    }

    data class MirrorDiff(
        val toAdd: List<Song>,
        val toRemove: List<Song>,
        val targetOrderVideoIds: List<String>,
        val protectedVideoIds: Set<String>,
    )

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _metadata = MutableStateFlow<Map<String, AccountSyncMetadata>>(emptyMap())
    val metadataByAccount: StateFlow<Map<String, AccountSyncMetadata>> = _metadata.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    fun get(context: Context, accountKey: String): AccountSyncMetadata {
        if (accountKey.isBlank()) return AccountSyncMetadata()
        _metadata.value[accountKey]?.let { return it }
        init(context)
        val raw = prefs?.getString(KEY_PREFIX + accountKey, null) ?: return AccountSyncMetadata()
        val parsed = runCatching { json.decodeFromString<AccountSyncMetadata>(raw) }
            .getOrDefault(AccountSyncMetadata())
        _metadata.update { it + (accountKey to parsed) }
        return parsed
    }

    fun save(context: Context, accountKey: String, metadata: AccountSyncMetadata) {
        if (accountKey.isBlank()) return
        init(context)
        _metadata.update { it + (accountKey to metadata) }
        prefs?.edit()?.putString(KEY_PREFIX + accountKey, json.encodeToString(metadata))?.apply()
    }

    fun markAuthExpired(context: Context, accountKey: String, expired: Boolean) {
        if (accountKey.isBlank()) return
        val current = get(context, accountKey)
        if (current.authExpired == expired) return
        save(context, accountKey, current.copy(authExpired = expired))
    }

    fun clearAccount(context: Context, accountKey: String) {
        if (accountKey.isBlank()) return
        init(context)
        _metadata.update { it - accountKey }
        prefs?.edit()?.remove(KEY_PREFIX + accountKey)?.apply()
    }

    /** True if [song] is a real playable matched track (not a Spotify placeholder). */
    fun isPlayableMatch(song: Song?): Boolean {
        val id = song?.videoId ?: return false
        return id.isNotBlank() &&
            !id.startsWith(SPOTIFY_PENDING_PREFIX) &&
            !id.startsWith(SPOTIFY_MISSING_PREFIX)
    }

    /**
     * Wipe-protection guard: removals are allowed ONLY when the Spotify fetch
     * finished cleanly, no tracks are still pending matching, and we did not
     * receive a suspicious empty list for a previously populated collection.
     */
    fun shouldAbortRemovals(
        fetchComplete: Boolean,
        hasPending: Boolean,
        desiredCount: Int,
        previousSyncedCount: Int,
    ): Boolean {
        if (!fetchComplete) return true
        if (hasPending) return true
        if (desiredCount == 0 && previousSyncedCount > 0) return true
        return false
    }

    /**
     * Merges persisted metadata after a sync run. When [removalsAborted] is true,
     * [AccountSyncMetadata.lastSyncedCount] and [AccountSyncMetadata.syncedTrackMap]
     * are preserved/merged so a subsequent empty/incomplete run can NEVER disarm
     * the wipe-protection guard.
     */
    fun mergeMetadataAfterSync(
        previous: AccountSyncMetadata,
        ytListenerKey: String?,
        browseId: String,
        newTrackMap: Map<String, String>,
        matchedCount: Int,
        added: Int,
        removed: Int,
        unmatched: Int,
        nowMs: Long,
        removalsAborted: Boolean,
        failedAddVideoIds: Set<String> = emptySet(),
        unmatchedTracks: List<UnmatchedTrack> = emptyList(),
    ): AccountSyncMetadata {
        val destKey = previous.destinationKey(ytListenerKey)
        val previousDestMap = previous.trackMapFor(ytListenerKey)
        val safeCount = if (removalsAborted) maxOf(previous.lastSyncedCount, matchedCount) else matchedCount
        val mergedMap = if (removalsAborted) previousDestMap + newTrackMap else newTrackMap
        val safeMap = if (failedAddVideoIds.isEmpty()) {
            mergedMap
        } else {
            mergedMap.filterValues { it !in failedAddVideoIds }
        }
        val cappedUnmatched = unmatchedTracks.take(MAX_STORED_UNMATCHED)
        return previous
            .withBrowseIdFor(ytListenerKey, browseId)
            .copy(
                linkedTitle = DEFAULT_PLAYLIST_TITLE,
                syncedTrackMap = safeMap,
                syncedTrackMapsByDest = previous.syncedTrackMapsByDest + (destKey to safeMap),
                lastSyncedAtMs = nowMs,
                lastSyncedCount = safeCount,
                lastAddedCount = added,
                lastRemovedCount = removed,
                lastUnmatchedCount = unmatched,
                unmatchedTracks = cappedUnmatched,
                authExpired = false,
            )
    }

    /**
     * Returns true ONLY for definite "playlist does not exist" errors — never
     * for transient 503 Service Unavailable or timeout errors.
     */
    fun isDefinitelyDeletedPlaylistError(message: String?): Boolean {
        val msg = message?.trim().orEmpty()
        if (msg.isEmpty()) return false
        if (msg.contains("503") || msg.contains("service unavailable", ignoreCase = true)) return false
        return msg.contains("404") ||
            msg.contains("NOT_FOUND", ignoreCase = true) ||
            msg.contains("playlist not found", ignoreCase = true) ||
            msg.contains("does not exist", ignoreCase = true)
    }

    /**
     * Computes additions, safe removals, and the exact newest-liked-first order
     * for mirroring Spotify Liked Songs into a ReChord playlist.
     */
    fun computeMirrorDiff(
        desiredSpotifyIds: List<String>,
        matchedBySpotifyId: Map<String, Song>,
        existingSongs: List<Song>,
        previousTrackMap: Map<String, String>,
        allowRemovals: Boolean,
        requireSetVideoIdForRemoval: Boolean = true,
    ): MirrorDiff {
        val seenDesiredVideoIds = LinkedHashSet<String>()
        val desiredSongsInOrder = ArrayList<Song>()
        val protectedVideoIds = HashSet<String>()

        for (spotifyId in desiredSpotifyIds) {
            val matched = matchedBySpotifyId[spotifyId]
            if (isPlayableMatch(matched) && matched != null) {
                protectedVideoIds.add(matched.videoId)
                if (seenDesiredVideoIds.add(matched.videoId)) {
                    desiredSongsInOrder.add(matched)
                }
            } else {
                previousTrackMap[spotifyId]?.takeIf { it.isNotBlank() }?.let { protectedVideoIds.add(it) }
            }
        }

        if (!allowRemovals) {
            existingSongs.forEach { protectedVideoIds.add(it.videoId) }
        }

        val existingVideoIds = existingSongs.mapTo(HashSet()) { it.videoId }
        val toAdd = desiredSongsInOrder.filter { it.videoId !in existingVideoIds }

        val toRemove = if (!allowRemovals) {
            emptyList()
        } else {
            existingSongs.filter { song ->
                song.videoId !in protectedVideoIds &&
                    (!requireSetVideoIdForRemoval || song.setVideoId != null)
            }
        }

        val targetOrder = ArrayList<String>(seenDesiredVideoIds)
        for (existing in existingSongs) {
            if (existing.videoId !in seenDesiredVideoIds && existing.videoId in protectedVideoIds) {
                targetOrder.add(existing.videoId)
            }
        }

        return MirrorDiff(
            toAdd = toAdd,
            toRemove = toRemove,
            targetOrderVideoIds = targetOrder,
            protectedVideoIds = protectedVideoIds,
        )
    }

    /**
     * Maps [desiredOrderVideoIds] to the playlist's current `setVideoId`s so
     * `YtMusicRepository.reorderPlaylist` can put newly liked songs at the top.
     */
    fun computeTargetSetVideoIds(
        desiredOrderVideoIds: List<String>,
        currentEntries: List<Song>,
    ): List<String> {
        val byVideoId = LinkedHashMap<String, MutableList<String>>()
        val allSetIds = ArrayList<String>(currentEntries.size)
        for (entry in currentEntries) {
            val setId = entry.setVideoId ?: continue
            allSetIds.add(setId)
            byVideoId.getOrPut(entry.videoId) { ArrayList() }.add(setId)
        }
        if (allSetIds.isEmpty()) return emptyList()

        val used = HashSet<String>(allSetIds.size)
        val target = ArrayList<String>(allSetIds.size)
        for (videoId in desiredOrderVideoIds) {
            val queue = byVideoId[videoId] ?: continue
            val next = queue.firstOrNull { it !in used } ?: continue
            used.add(next)
            target.add(next)
        }
        for (setId in allSetIds) {
            if (used.add(setId)) target.add(setId)
        }
        return target
    }
}
