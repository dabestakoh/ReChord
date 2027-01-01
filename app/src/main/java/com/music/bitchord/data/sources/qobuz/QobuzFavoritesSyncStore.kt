package com.music.bitchord.data.sources.qobuz

import android.content.Context
import com.music.bitchord.data.ReChordStoreBridge
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Persistent state + pure diff helper for mirroring Qobuz Favorite Tracks into a real
 * ReChord playlist ("Qobuz Favorites").
 */
object QobuzFavoritesSyncStore {
    const val DEFAULT_PLAYLIST_TITLE = "Qobuz Favorites"
    const val NAMESPACE = "qobuz_favorites_sync_v1"
    private const val SCHEMA_VERSION = 1

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Serializable
    data class UnmatchedTrack(
        val title: String,
        val artist: String,
    )

    @Serializable
    data class SyncRecord(
        val qobuzAccountKey: String = "",
        val ytAccountKey: String = "",
        val targetBrowseId: String? = null,
        val isLocalPlaylist: Boolean = false,
        val lastSyncedVideoIds: List<String> = emptyList(),
        val lastSyncedAtMs: Long = 0L,
        val lastAdded: Int = 0,
        val lastRemoved: Int = 0,
        val lastUnmatched: Int = 0,
        val unmatchedTracks: List<UnmatchedTrack> = emptyList(),
    )

    data class MirrorDiff(
        val toAdd: List<String>,
        val toRemove: List<String>,
        val desiredOrder: List<String>,
    )

    /**
     * Computes additions and removals to mirror [desiredVideoIds] onto [currentVideoIds].
     *
     * Wipe guard: if [desiredVideoIds] is empty while [currentVideoIds] is non-empty and
     * [allowEmptyWipe] is false, returns no removals to protect against partial/errored fetches.
     */
    fun computeMirrorDiff(
        currentVideoIds: List<String>,
        desiredVideoIds: List<String>,
        allowEmptyWipe: Boolean = false,
    ): MirrorDiff {
        val cleanDesired = desiredVideoIds.filter { it.isNotBlank() }.distinct()
        val cleanCurrent = currentVideoIds.filter { it.isNotBlank() }
        if (cleanDesired.isEmpty() && cleanCurrent.isNotEmpty() && !allowEmptyWipe) {
            return MirrorDiff(
                toAdd = emptyList(),
                toRemove = emptyList(),
                desiredOrder = cleanCurrent,
            )
        }
        val currentSet = cleanCurrent.toSet()
        val desiredSet = cleanDesired.toSet()
        val toAdd = cleanDesired.filter { it !in currentSet }
        val toRemove = cleanCurrent.filter { it !in desiredSet }.distinct()
        return MirrorDiff(
            toAdd = toAdd,
            toRemove = toRemove,
            desiredOrder = cleanDesired,
        )
    }

    fun storageKey(qobuzAccountKey: String, ytAccountKey: String): String =
        "$qobuzAccountKey::${ytAccountKey.ifBlank { "local" }}"

    fun read(context: Context, qobuzAccountKey: String, ytAccountKey: String): SyncRecord? {
        if (qobuzAccountKey.isBlank()) return null
        val key = storageKey(qobuzAccountKey, ytAccountKey)
        val raw = runCatching {
            ReChordStoreBridge.store(context.applicationContext)?.getKvBlob(NAMESPACE, key)
        }.getOrNull() ?: return null
        return runCatching { json.decodeFromString(SyncRecord.serializer(), raw) }.getOrNull()
    }

    fun write(context: Context, record: SyncRecord) {
        if (record.qobuzAccountKey.isBlank()) return
        val key = storageKey(record.qobuzAccountKey, record.ytAccountKey)
        runCatching {
            ReChordStoreBridge.store(context.applicationContext)?.putKvBlob(
                NAMESPACE,
                key,
                SCHEMA_VERSION,
                json.encodeToString(SyncRecord.serializer(), record),
            )
        }
    }
}
