package com.music.bitchord.data.playlists

import android.content.Context
import android.content.SharedPreferences
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import uniffi.rechord_core.FfiKvWriteOp
import uniffi.rechord_core.StoreHandle
import com.music.bitchord.data.DebugLog
import com.music.bitchord.data.NormalizedJpeg
import com.music.bitchord.data.ReChordStoreBridge
import com.music.bitchord.data.local.LocalArtwork
import com.music.bitchord.data.local.LocalGroup
import com.music.bitchord.data.local.LocalGroups

/**
 * A playlist of files on this device, made in the Local Music folder's
 * Playlists tab — the offline player's own playlists, which never touch the
 * account. [LIKED_ID] is always there and always first.
 *
 * Tracks are held by [Song.localUri], the one thing about a file that the
 * folder, the player and a download all agree on. A track's row is kept whole
 * so the page can be drawn without listing the device first; whether the file
 * is still there is asked when the page is read (see
 * [LocalMediaRepository.present]), not by rewriting the record.
 */
data class OfflinePlaylist(
    val id: String,
    val title: String,
    /** In the order they were added; the newest like first for [LIKED_ID]. */
    val songs: List<Song>,
    /** Canonical source key for playlists auto-imported from on-device `.m3u/.m3u8/.pls/.xspf/.wpl` files. */
    val sourceKey: String? = null,
    val sourceModifiedMs: Long? = null,
    /** Set once the user manually edits or reorders an auto-imported playlist so scans never overwrite their changes. */
    val userModified: Boolean = false,
    /** Absolute path to a user-uploaded JPEG cover in `filesDir/custom_art/`, or null for default 2x2 collage. */
    val customCoverPath: String? = null,
) {
    val browseId: String get() = OfflinePlaylists.PREFIX + id
    val isLiked: Boolean get() = id == OfflinePlaylists.LIKED_ID

    fun customCoverUrl(): String? =
        customCoverPath?.takeIf { it.isNotBlank() && java.io.File(it).isFile }?.let { "file://$it" }
}

/**
 * The store behind [OfflinePlaylist]: in memory as a [StateFlow], on disk as
 * one JSON document written off the main thread.
 *
 * Writes are conflated — ten likes in a row are ten state updates and at most
 * a couple of disk writes, each of the newest state — so nothing here ever
 * waits on the disk.
 */
object OfflinePlaylists {
    /**
     * Under `local:` like every other page whose tracks are on the device —
     * which keeps the download button off it — in a segment of its own.
     */
    const val PREFIX = "local:offline:"
    const val LIKED_ID = "liked"

    private const val PREF_NAME = "bitchord_offline_playlists"
    private const val KV_NAMESPACE = "offline_playlists"
    private const val KV_SCHEMA = 1
    private const val KEY_MIGRATED_PREFS = "_migrated_prefs_v1"
    private const val KEY_PLAYLISTS = "playlists_json"
    private const val KEY_PLAYLISTS_CORRUPT = "playlists_json_corrupt"
    private const val KEY_DISMISSED_SOURCES = "dismissed_sources_json"

    private sealed interface ReadOutcome {
        data class Value(val raw: String?) : ReadOutcome
        data object Error : ReadOutcome
    }

    private interface BlobBacking {
        fun get(key: String): ReadOutcome
        fun put(key: String, value: String): Boolean
    }

    private class PrefsBacking(private val prefs: SharedPreferences) : BlobBacking {
        override fun get(key: String): ReadOutcome =
            runCatching { ReadOutcome.Value(prefs.getString(key, null)) }.getOrElse { ReadOutcome.Error }

        override fun put(key: String, value: String): Boolean =
            runCatching { prefs.edit().putString(key, value).commit() }.getOrDefault(false)
    }

    private class SqliteBacking(private val store: StoreHandle) : BlobBacking {
        override fun get(key: String): ReadOutcome =
            runCatching { ReadOutcome.Value(store.getKvBlob(KV_NAMESPACE, key)) }
                .onFailure { DebugLog.w("BitChord", "Offline playlists SQLite read failed ($key): ${it.message}") }
                .getOrElse { ReadOutcome.Error }

        override fun put(key: String, value: String): Boolean =
            runCatching {
                store.putKvBlob(KV_NAMESPACE, key, KV_SCHEMA, value)
                true
            }.onFailure { DebugLog.w("BitChord", "Offline playlists SQLite write failed ($key): ${it.message}") }
                .getOrDefault(false)
    }

    /** Fail-closed backing used when `rechord.db` exists on disk but failed to open. */
    private object LockedErrorBacking : BlobBacking {
        override fun get(key: String): ReadOutcome = ReadOutcome.Error
        override fun put(key: String, value: String): Boolean = false
    }

    private data class LoadResult(
        val playlists: List<OfflinePlaylist>,
        val lockWrites: Boolean,
    )

    private var backing: BlobBacking? = null
    private val lock = Any()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var initStarted = false
    private var loadedFromDisk = false
    @Volatile
    private var writesLocked = false
    private var loadGeneration = 0L
    private var persistCollectorJob: Job? = null
    private var dismissedCollectorJob: Job? = null
    private val pendingMutations = ArrayList<(List<OfflinePlaylist>) -> List<OfflinePlaylist>>()
    private val pendingDismissedAdds = HashSet<String>()
    private val pendingCoversToDelete = ArrayList<String>()
    private var dismissedSources: Set<String> = emptySet()
    private val _dismissedSourcesFlow = MutableStateFlow<Set<String>>(emptySet())
    private const val MAX_PENDING_PRELOAD_MUTATIONS = 256

    /** Set by [init] to the app's own wording for the built-in playlist. */
    private var likedTitle = "Liked songs"

    private val _playlists = MutableStateFlow(listOf(OfflinePlaylist(LIKED_ID, likedTitle, emptyList())))
    val playlists: StateFlow<List<OfflinePlaylist>> = _playlists.asStateFlow()

    private val _liked = MutableStateFlow<Set<String>>(emptySet())

    /** The [likeKey]s in [LIKED_ID] (`localUri` for whole files, `localUri#start:end` for split `.cue` tracks). */
    val liked: StateFlow<Set<String>> = _liked.asStateFlow()

    private val readyDeferred = CompletableDeferred<Unit>()

    /** Waits until the initial disk load finishes (bounded so tests/cold starts never hang). */
    suspend fun awaitReady(timeoutMs: Long = 3_000L) {
        withTimeoutOrNull(timeoutMs) { readyDeferred.await() }
    }

    fun init(context: Context, likedTitle: String) {
        val appContext = context.applicationContext
        val gen: Long
        synchronized(lock) {
            if (initStarted) return
            initStarted = true
            writesLocked = false
            this.likedTitle = likedTitle
            gen = ++loadGeneration
            publish(_playlists.value)
        }
        io.launch {
            try {
                val sqlStore = ReChordStoreBridge.store(appContext)
            val store: BlobBacking = when {
                sqlStore != null -> {
                    when (migrateLegacyPrefsToSqlite(appContext, sqlStore)) {
                        MigrationOutcome.USE_SQLITE -> SqliteBacking(sqlStore)
                        MigrationOutcome.USE_PREFS -> PrefsBacking(appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE))
                        MigrationOutcome.LOCK_WRITES -> LockedErrorBacking
                    }
                }
                ReChordStoreBridge.dbFile(appContext).isFile -> LockedErrorBacking
                else -> PrefsBacking(appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE))
            }
            val diskDismissed = loadDismissedSources(store)
            val diskResult = loadWithProtection(store)
            val baseline: List<OfflinePlaylist>
            val dismissedBaseline: Set<String>
            val hadPendingMutations: Boolean
            val hadPendingDismissed: Boolean
            val coversToDelete: List<String>
            synchronized(lock) {
                if (loadGeneration != gen) return@launch
                backing = store
                writesLocked = diskResult.lockWrites
                var merged = ensureLikedFirst(diskResult.playlists)
                hadPendingMutations = pendingMutations.isNotEmpty()
                for (op in pendingMutations) merged = op(merged)
                pendingMutations.clear()
                hadPendingDismissed = pendingDismissedAdds.isNotEmpty()
                dismissedSources = diskDismissed + pendingDismissedAdds
                pendingDismissedAdds.clear()
                _dismissedSourcesFlow.value = dismissedSources
                dismissedBaseline = dismissedSources
                coversToDelete = pendingCoversToDelete.toList()
                pendingCoversToDelete.clear()
                loadedFromDisk = true
                publish(merged)
                baseline = _playlists.value
            }
            coversToDelete.forEach { runCatching { java.io.File(it).delete() } }
            if (hadPendingDismissed) persistDismissedSources(store, dismissedBaseline)
            if (hadPendingMutations) persist(store, baseline)
            val collector = io.launch {
                playlists.filter { it !== baseline }.conflate().collect { persist(store, it) }
            }
            val dismissedCollector = io.launch {
                _dismissedSourcesFlow.filter { it !== dismissedBaseline }.conflate().collect {
                    persistDismissedSources(store, it)
                }
            }
            synchronized(lock) {
                if (loadGeneration == gen) {
                    persistCollectorJob?.cancel()
                    persistCollectorJob = collector
                    dismissedCollectorJob?.cancel()
                    dismissedCollectorJob = dismissedCollector
                } else {
                    collector.cancel()
                    dismissedCollector.cancel()
                }
            }
            } finally {
                readyDeferred.complete(Unit)
            }
        }
    }

    /** Deterministic test entry point; when [asyncLoad] is false, loads synchronously on caller thread. */
    internal fun initForTesting(
        testPrefs: SharedPreferences,
        title: String = "Liked songs",
        asyncLoad: Boolean = false,
        diskLoader: (() -> List<OfflinePlaylist>)? = null,
    ): Job? {
        val gen: Long
        synchronized(lock) {
            persistCollectorJob?.cancel()
            persistCollectorJob = null
            dismissedCollectorJob?.cancel()
            dismissedCollectorJob = null
            initStarted = true
            writesLocked = false
            likedTitle = title
            pendingMutations.clear()
            pendingDismissedAdds.clear()
            gen = ++loadGeneration
            if (!asyncLoad) {
                val testBacking = PrefsBacking(testPrefs)
                backing = testBacking
                dismissedSources = loadDismissedSources(testBacking)
                _dismissedSourcesFlow.value = dismissedSources
                val result = diskLoader?.let { LoadResult(it(), lockWrites = false) }
                    ?: loadWithProtection(testBacking)
                writesLocked = result.lockWrites
                loadedFromDisk = true
                publish(result.playlists)
                return null
            }
            backing = null
            dismissedSources = emptySet()
            _dismissedSourcesFlow.value = emptySet()
            loadedFromDisk = false
            publish(emptyList())
        }
        return io.launch {
            val testBacking = PrefsBacking(testPrefs)
            val diskDismissed = loadDismissedSources(testBacking)
            val diskResult = diskLoader?.let { LoadResult(it(), lockWrites = false) }
                ?: loadWithProtection(testBacking)
            val baseline: List<OfflinePlaylist>
            val dismissedBaseline: Set<String>
            val hadPending: Boolean
            val hadPendingDismissed: Boolean
            val coversToDelete: List<String>
            synchronized(lock) {
                if (loadGeneration != gen) return@launch
                backing = testBacking
                writesLocked = diskResult.lockWrites
                var merged = ensureLikedFirst(diskResult.playlists)
                hadPending = pendingMutations.isNotEmpty()
                for (op in pendingMutations) merged = op(merged)
                pendingMutations.clear()
                hadPendingDismissed = pendingDismissedAdds.isNotEmpty()
                dismissedSources = diskDismissed + pendingDismissedAdds
                pendingDismissedAdds.clear()
                _dismissedSourcesFlow.value = dismissedSources
                dismissedBaseline = dismissedSources
                coversToDelete = pendingCoversToDelete.toList()
                pendingCoversToDelete.clear()
                loadedFromDisk = true
                publish(merged)
                baseline = _playlists.value
            }
            coversToDelete.forEach { runCatching { java.io.File(it).delete() } }
            if (hadPendingDismissed) persistDismissedSources(testBacking, dismissedBaseline)
            if (hadPending) persist(testBacking, baseline)
        }
    }

    /** Canonical like/membership key: `localUri#start:end` for split `.cue` tracks, else `localUri`. */
    fun likeKey(song: Song): String? {
        if (song.localUri == null) return null
        return song.playlistKey().takeIf { it.isNotEmpty() }
    }

    fun isOfflinePlaylist(browseId: String?): Boolean = browseId?.startsWith(PREFIX) == true

    fun isLikedPage(browseId: String?): Boolean = browseId == PREFIX + LIKED_ID

    fun get(browseId: String?): OfflinePlaylist? {
        val id = browseId?.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX) ?: return null
        return _playlists.value.firstOrNull { it.id == id }
    }

    fun isLiked(song: Song): Boolean = likeKey(song)?.let { it in _liked.value } == true

    /** Likes or unlikes a device file (or individual split `.cue` track); returns whether it is liked now. */
    fun toggleLike(song: Song): Boolean {
        val key = likeKey(song) ?: return false
        val targetLiked = synchronized(lock) { key !in _liked.value }
        // Queue an explicit idempotent set(targetLiked) op rather than a relative toggle so
        // replaying after cold-start disk load never flips the user's intended state.
        mutate { list ->
            list.map { playlist ->
                if (!playlist.isLiked) return@map playlist
                val rest = playlist.songs.filterNot { it.playlistKey() == key }
                val nextRank = (rest.mapIndexed { i, s ->
                    s.playlistAddedOrdinal ?: (rest.size - i).toLong()
                }.maxOrNull() ?: 0L) + 1L
                playlist.copy(
                    songs = if (targetLiked) listOf(song.stored(nextRank)) + rest else rest,
                )
            }
        }
        return targetLiked
    }

    private val idSequence = java.util.concurrent.atomic.AtomicInteger(0)

    /** A new, empty playlist — or one holding [songs], when it was made to take them. */
    fun create(title: String, songs: List<Song> = emptyList()): OfflinePlaylist {
        val playlist = OfflinePlaylist(
            id = "p" + System.currentTimeMillis().toString(36) + "_" + idSequence.incrementAndGet().toString(36),
            title = title.trim().ifBlank { "Playlist" },
            songs = distinctPlaylistSongs(songs),
        )
        mutate { it + playlist }
        return playlist
    }

    internal fun distinctPlaylistSongs(songs: List<Song>): List<Song> =
        songs.filter { it.localUri != null }.distinctBy { it.playlistKey() }
            .mapIndexed { index, s -> s.stored(s.playlistAddedOrdinal ?: (index + 1).toLong()) }

    private fun Song.playlistKey(): String =
        if (clipStartMs != null || clipEndMs != null) {
            "${localUri.orEmpty()}#${clipStartMs ?: 0L}:${clipEndMs ?: -1L}"
        } else {
            localUri.orEmpty()
        }

    class AddResult(val added: Int, val alreadyThere: Int)

    /**
     * Adds [songs] to every playlist in [ids].
     * When [allowDuplicates] is false (default) or the target is [LIKED_ID], each track is
     * kept at most once per playlist. When [allowDuplicates] is true on a user playlist,
     * existing tracks are appended again as intentional duplicates with fresh ordinals.
     * [AddResult.added] counts the playlists that took at least one track.
     */
    fun add(ids: Collection<String>, songs: List<Song>, allowDuplicates: Boolean = false): AddResult {
        val rawIncoming = songs.filter { it.localUri != null }
        val distinctIncoming = rawIncoming.distinctBy { it.playlistKey() }
        var added = 0
        var alreadyThere = 0
        mutate { list ->
            list.map { playlist ->
                if (playlist.id !in ids) return@map playlist
                val allowDupesHere = allowDuplicates && !playlist.isLiked
                val incoming = if (allowDupesHere) rawIncoming else distinctIncoming
                val known = if (allowDupesHere) null else playlist.songs.mapTo(HashSet()) { it.playlistKey() }
                val maxRank = playlist.songs.mapIndexed { i, s ->
                    s.playlistAddedOrdinal ?: if (playlist.isLiked) (playlist.songs.size - i).toLong() else (i + 1).toLong()
                }.maxOrNull() ?: 0L
                val rawFresh = if (known == null) incoming else incoming.filter { known.add(it.playlistKey()) }
                if (rawFresh.isEmpty()) {
                    alreadyThere++
                    return@map playlist
                }
                val fresh = if (playlist.isLiked) {
                    rawFresh.mapIndexed { i, s -> s.stored(maxRank + (rawFresh.size - i).toLong()) }
                } else {
                    rawFresh.mapIndexed { i, s -> s.stored(maxRank + (i + 1).toLong()) }
                }
                added++
                // Liked keeps its newest first, as a like from the menu does.
                playlist.copy(
                    songs = if (playlist.isLiked) fresh + playlist.songs else playlist.songs + fresh,
                    userModified = true,
                )
            }
        }
        return AddResult(added, alreadyThere)
    }

    fun remove(browseId: String, song: Song) {
        val id = browseId.removePrefix(PREFIX)
        if (song.localUri == null) return
        val key = song.playlistKey()
        val targetOrdinal = song.playlistAddedOrdinal
        mutate { list ->
            list.map { playlist ->
                if (playlist.id != id) return@map playlist
                val updatedSongs = if (playlist.isLiked) {
                    playlist.songs.filterNot { s -> s.playlistKey() == key }
                } else {
                    val exactIndex = if (targetOrdinal != null) {
                        playlist.songs.indexOfFirst { s ->
                            s.playlistKey() == key && s.playlistAddedOrdinal == targetOrdinal
                        }
                    } else -1
                    val removeIndex = if (exactIndex >= 0) exactIndex
                    else playlist.songs.indexOfFirst { s -> s.playlistKey() == key }
                    if (removeIndex < 0) playlist.songs
                    else playlist.songs.filterIndexed { index, _ -> index != removeIndex }
                }
                playlist.copy(songs = updatedSongs, userModified = true)
            }
        }
    }

    /**
     * Migrates any offline-playlist or Liked entry matching a duplicate file about to be deleted
     * to its surviving higher-quality counterpart (`deleted -> survivor`), preserving order and
     * `playlistAddedOrdinal` while deduplicating if the survivor is already in that playlist.
     */
    fun migrateSongsToSurvivors(replacements: List<Pair<Song, Song>>) {
        if (replacements.isEmpty()) return
        mutate { list -> migratePlaylistsToSurvivors(list, replacements) }
    }

    internal fun migratePlaylistsToSurvivors(
        list: List<OfflinePlaylist>,
        replacements: List<Pair<Song, Song>>,
    ): List<OfflinePlaylist> {
        if (replacements.isEmpty() || list.isEmpty()) return list
        val byKey = HashMap<String, Song>(replacements.size * 3)
        for ((deleted, survivor) in replacements) {
            if (survivor.localUri.isNullOrBlank()) continue
            val delPlaylistKey = deleted.playlistKey()
            val survPlaylistKey = survivor.playlistKey()
            if (delPlaylistKey == survPlaylistKey) continue
            if (delPlaylistKey.isNotBlank()) byKey[delPlaylistKey] = survivor
            deleted.videoId.takeIf(String::isNotBlank)?.let { byKey[it] = survivor }
            deleted.localUri?.takeIf(String::isNotBlank)?.let { byKey[it] = survivor }
        }
        if (byKey.isEmpty()) return list

        var anyChanged = false
        val next = list.map { playlist ->
            val existingKeys = playlist.songs.mapTo(HashSet(playlist.songs.size)) { it.playlistKey() }
            var playlistChanged = false
            val updatedSongs = ArrayList<Song>(playlist.songs.size)
            for (s in playlist.songs) {
                val survivor = byKey[s.playlistKey()]
                    ?: byKey[s.videoId]
                    ?: s.localUri?.let { byKey[it] }
                if (survivor == null) {
                    updatedSongs.add(s)
                } else {
                    playlistChanged = true
                    val survKey = survivor.playlistKey()
                    if (existingKeys.add(survKey)) {
                        updatedSongs.add(survivor.stored(s.playlistAddedOrdinal))
                    }
                    // If survivor was already in this playlist, drop the deleted duplicate cleanly.
                }
            }
            if (playlistChanged) {
                anyChanged = true
                playlist.copy(songs = updatedSongs)
            } else {
                playlist
            }
        }
        return if (anyChanged) next else list
    }

    /** Removes every deleted track from all offline playlists and Liked songs in one atomic mutation. */
    fun removeSongsEverywhere(deleted: Collection<Song>) {
        if (deleted.isEmpty()) return
        val deletedKeys = HashSet<String>(deleted.size * 2)
        val deletedWholeUris = HashSet<String>(deleted.size)
        val deletedVideoIds = HashSet<String>(deleted.size)
        for (song in deleted) {
            song.videoId.takeIf(String::isNotBlank)?.let(deletedVideoIds::add)
            likeKey(song)?.let(deletedKeys::add)
            if (song.clipStartMs == null && song.clipEndMs == null) {
                song.localUri?.takeIf(String::isNotBlank)?.let(deletedWholeUris::add)
            }
        }
        mutate { list ->
            var anyChanged = false
            val next = list.map { playlist ->
                val filtered = playlist.songs.filterNot { s ->
                    s.videoId in deletedVideoIds ||
                        s.playlistKey() in deletedKeys ||
                        (s.localUri != null && s.localUri in deletedWholeUris)
                }
                if (filtered.size != playlist.songs.size) {
                    anyChanged = true
                    playlist.copy(songs = filtered)
                } else {
                    playlist
                }
            }
            if (anyChanged) next else list
        }
    }

    /** Removes every track matching any deleted URI/path from all offline playlists in one atomic mutation. */
    fun removeUrisEverywhere(uris: Set<String>) {
        if (uris.isEmpty()) return
        mutate { list ->
            var anyChanged = false
            val next = list.map { playlist ->
                val filtered = playlist.songs.filterNot { s ->
                    (s.localUri != null && s.localUri in uris) ||
                        (s.localPath != null && s.localPath in uris) ||
                        s.videoId in uris
                }
                if (filtered.size != playlist.songs.size) {
                    anyChanged = true
                    playlist.copy(songs = filtered)
                } else {
                    playlist
                }
            }
            if (anyChanged) next else list
        }
    }

    /** Liked is the app's, not the user's: it can't be renamed or deleted. */
    fun rename(browseId: String, title: String) {
        val id = browseId.removePrefix(PREFIX)
        if (id == LIKED_ID || title.isBlank()) return
        mutate { list -> list.map { if (it.id == id) it.copy(title = title.trim(), userModified = true) else it } }
    }

    fun delete(browseId: String) {
        val id = browseId.removePrefix(PREFIX)
        if (id == LIKED_ID) return
        val coverToDelete: String?
        synchronized(lock) {
            val target = _playlists.value.firstOrNull { it.id == id }
            coverToDelete = target?.customCoverPath
            val source = target?.sourceKey
            if (!source.isNullOrBlank()) {
                dismissedSources = dismissedSources + source
                if (!loadedFromDisk) {
                    pendingDismissedAdds.add(source)
                } else {
                    _dismissedSourcesFlow.value = dismissedSources
                }
            }
            val op: (List<OfflinePlaylist>) -> List<OfflinePlaylist> = { list ->
                val victim = list.firstOrNull { it.id == id }
                // When replayed against disk playlists after cold-start load, also dismiss sourceKey
                // and schedule orphaned custom cover deletion for playlists that weren't in memory yet.
                victim?.sourceKey?.takeIf(String::isNotBlank)?.let { s ->
                    dismissedSources = dismissedSources + s
                    if (!loadedFromDisk) pendingDismissedAdds.add(s)
                }
                victim?.customCoverPath?.takeIf(String::isNotBlank)?.let { path ->
                    if (!loadedFromDisk && path != coverToDelete) pendingCoversToDelete.add(path)
                }
                list.filterNot { it.id == id }
            }
            if (!loadedFromDisk && pendingMutations.size < MAX_PENDING_PRELOAD_MUTATIONS) {
                pendingMutations.add(op)
            }
            publish(op(_playlists.value))
        }
        if (!coverToDelete.isNullOrBlank()) {
            io.launch {
                runCatching { java.io.File(coverToDelete).delete() }
            }
        }
    }

    /** Sets or clears (when [jpeg] == null) a manual custom cover image for an offline playlist on IO. */
    suspend fun setCustomCover(context: Context, browseId: String, jpeg: NormalizedJpeg?): String? =
        withContext(Dispatchers.IO) {
            val id = browseId.removePrefix(PREFIX)
            if (id == LIKED_ID || id.isBlank()) return@withContext null
            val appContext = context.applicationContext
            val oldPath = get(browseId)?.customCoverPath
            val newPath = if (jpeg != null && jpeg.bytes.isNotEmpty()) {
                val dir = java.io.File(appContext.filesDir, "custom_art").apply { mkdirs() }
                val out = java.io.File(dir, "playlist_${id}_${System.currentTimeMillis()}.jpg")
                runCatching {
                    out.writeBytes(jpeg.bytes)
                    out.absolutePath
                }.getOrNull() ?: return@withContext null
            } else {
                null
            }
            mutate { list ->
                list.map { pl ->
                    if (pl.id == id) pl.copy(customCoverPath = newPath) else pl
                }
            }
            if (!oldPath.isNullOrBlank() && oldPath != newPath) {
                runCatching { java.io.File(oldPath).delete() }
                LocalArtwork.invalidateCoversFor(appContext, listOf("file://$oldPath"))
            }
            newPath?.let { "file://$it" }
        }

    /**
     * Replaces a playlist's song order (used by drag-to-reorder on local playlists),
     * preserving intentional duplicates and concurrent additions while never
     * resurrecting tracks deleted concurrently.
     */
    fun reorder(browseId: String, reorderedSongs: List<Song>, originalSnapshot: List<Song> = emptyList()): Boolean {
        val id = browseId.removePrefix(PREFIX)
        val validReordered = reorderedSongs.filter { it.localUri != null }
        var changed = false
        mutate { list ->
            list.map { playlist ->
                if (playlist.id != id) return@map playlist
                changed = true
                // Build a live pool of current playlist entries so concurrent deletions are
                // never resurrected, intentional duplicates survive intact, and concurrent
                // additions remain at the end (or head for Liked).
                val remaining = playlist.songs.toMutableList()
                val kept = ArrayList<Song>(playlist.songs.size)
                for (candidate in validReordered) {
                    val key = candidate.playlistKey()
                    val ord = candidate.playlistAddedOrdinal
                    val exactIdx = if (ord != null) {
                        remaining.indexOfFirst { it.playlistKey() == key && it.playlistAddedOrdinal == ord }
                    } else -1
                    val matchIdx = if (exactIdx >= 0) exactIdx
                    else remaining.indexOfFirst { it.playlistKey() == key }
                    if (matchIdx >= 0) {
                        kept.add(remaining.removeAt(matchIdx))
                    }
                }
                val merged = if (playlist.isLiked) remaining + kept else kept + remaining
                playlist.copy(songs = merged, userModified = true)
            }
        }
        return changed
    }

    fun isSourceDismissed(sourceKey: String): Boolean = synchronized(lock) { sourceKey in dismissedSources }

    fun findBySource(sourceKey: String): OfflinePlaylist? =
        _playlists.value.firstOrNull { it.sourceKey == sourceKey }

    /**
     * Creates or updates an auto-imported playlist for [sourceKey] (e.g. an on-device `.m3u8` file).
     * Skips if the user explicitly deleted this auto-imported playlist earlier, or if [sourceModifiedMs]
     * matches the already-imported revision.
     */
    fun upsertAutoImported(
        sourceKey: String,
        sourceModifiedMs: Long,
        title: String,
        songs: List<Song>,
    ): OfflinePlaylist? {
        if (sourceKey.isBlank()) return null
        val cleaned = distinctPlaylistSongs(songs)
        if (cleaned.isEmpty()) return null
        var result: OfflinePlaylist? = null
        val generatedId = "p" + System.currentTimeMillis().toString(36) + "_" + (sourceKey.hashCode().toUInt().toString(36))
        val cleanTitle = title.trim().ifEmpty { "Playlist" }
        val op: (List<OfflinePlaylist>) -> List<OfflinePlaylist> = { current ->
            if (sourceKey in dismissedSources) {
                current
            } else {
                val existing = current.firstOrNull { it.sourceKey == sourceKey }
                if (existing != null) {
                    if (existing.userModified || sourceModifiedMs <= 0L || existing.sourceModifiedMs == sourceModifiedMs) {
                        result = existing
                        current
                    } else {
                        val updated = existing.copy(
                            songs = cleaned,
                            sourceModifiedMs = sourceModifiedMs,
                        )
                        result = updated
                        current.map { if (it.id == existing.id) updated else it }
                    }
                } else {
                    val created = OfflinePlaylist(
                        id = generatedId,
                        title = cleanTitle,
                        songs = cleaned,
                        sourceKey = sourceKey,
                        sourceModifiedMs = sourceModifiedMs,
                    )
                    result = created
                    current + created
                }
            }
        }
        mutate(op)
        return result
    }

    /** Updates matching track metadata across all offline playlists (including Local Liked). */
    fun updateSongMetadata(updated: Song, includeArtwork: Boolean = false) =
        updateSongsMetadata(listOf(updated), includeArtwork = includeArtwork)

    /** Batch-updates matching track metadata (and optionally artwork) across all offline playlists in one write. */
    fun updateSongsMetadata(updatedSongs: Collection<Song>, includeArtwork: Boolean = false) {
        if (updatedSongs.isEmpty()) return
        val byVideoId = HashMap<String, Song>(updatedSongs.size)
        val byLocalUri = HashMap<String, Song>(updatedSongs.size)
        for (song in updatedSongs) {
            byVideoId[song.videoId] = song
            if (song.clipStartMs == null && !song.localUri.isNullOrBlank()) {
                byLocalUri[song.localUri!!] = song
            }
        }
        mutate { list ->
            list.map { playlist ->
                var changed = false
                val nextSongs = playlist.songs.map { s ->
                    val updated = if (s.clipStartMs != null) {
                        byVideoId[s.videoId]
                    } else {
                        byVideoId[s.videoId] ?: s.localUri?.let { byLocalUri[it] }
                    }
                    if (updated != null) {
                        val patched = s.copy(
                            title = updated.title,
                            artist = updated.artist,
                            albumName = updated.albumName,
                            thumbnailUrl = if (includeArtwork) updated.thumbnailUrl else s.thumbnailUrl,
                            localAlbumArtwork = if (includeArtwork) updated.localAlbumArtwork else s.localAlbumArtwork,
                            localAlbumArtist = updated.localAlbumArtist,
                            localTitleSort = updated.localTitleSort,
                            localArtistSort = updated.localArtistSort,
                            localAlbumSort = updated.localAlbumSort,
                            localAlbumArtistSort = updated.localAlbumArtistSort,
                            trackNumber = updated.trackNumber,
                            localDiscNumber = updated.localDiscNumber,
                            localFileSizeBytes = updated.localFileSizeBytes,
                            localGenre = updated.localGenre,
                            localYear = updated.localYear,
                            releaseDate = updated.releaseDate,
                        )
                        if (patched != s) changed = true
                        patched
                    } else {
                        s
                    }
                }
                if (changed) playlist.copy(songs = nextSongs) else playlist
            }
        }
    }

    private fun mutate(change: (List<OfflinePlaylist>) -> List<OfflinePlaylist>) {
        synchronized(lock) {
            if (!loadedFromDisk && pendingMutations.size < MAX_PENDING_PRELOAD_MUTATIONS) {
                pendingMutations.add(change)
            }
            publish(change(_playlists.value))
        }
    }

    private fun ensureLikedFirst(list: List<OfflinePlaylist>): List<OfflinePlaylist> {
        val liked = list.firstOrNull { it.isLiked } ?: OfflinePlaylist(LIKED_ID, likedTitle, emptyList())
        return listOf(liked.copy(title = likedTitle)) + list.filterNot { it.isLiked }
    }

    /** Sets the list and the liked set together, Liked pinned first. */
    private fun publish(list: List<OfflinePlaylist>) {
        val ordered = ensureLikedFirst(list)
        val liked = ordered.first()
        _playlists.value = ordered
        _liked.value = liked.songs.mapNotNullTo(HashSet()) { likeKey(it) }
    }

    /**
     * Only what playing and drawing a row needs. The queue fields a song picks
     * up on its way through the player are left behind: they describe where it
     * was played from last, not the file.
     */
    private fun Song.stored(addedOrdinal: Long? = playlistAddedOrdinal): Song = Song(
        videoId = videoId,
        title = title,
        artist = artist,
        thumbnailUrl = thumbnailUrl,
        durationText = durationText,
        artistId = artistId,
        albumId = albumId,
        albumName = albumName,
        playlistAddedOrdinal = addedOrdinal,
        localUri = localUri,
        localPath = localPath,
        localDateAddedSeconds = localDateAddedSeconds,
        localDateModifiedSeconds = localDateModifiedSeconds,
        trackNumber = trackNumber,
        sourceHiRes = sourceHiRes,
        localAlbumArtist = localAlbumArtist,
        localTitleSort = localTitleSort,
        localArtistSort = localArtistSort,
        localAlbumSort = localAlbumSort,
        localAlbumArtistSort = localAlbumArtistSort,
        localDiscNumber = localDiscNumber,
        localSampleRateHz = localSampleRateHz,
        localBitsPerSample = localBitsPerSample,
        localChannels = localChannels,
        localFormat = localFormat,
        localFileSizeBytes = localFileSizeBytes,
        localGenre = localGenre,
        localYear = localYear,
        releaseDate = releaseDate,
        clipStartMs = clipStartMs,
        clipEndMs = clipEndMs,
    )

    private enum class MigrationOutcome { USE_SQLITE, USE_PREFS, LOCK_WRITES }

    private fun migrateLegacyPrefsToSqlite(context: Context, store: StoreHandle): MigrationOutcome {
        val markerCheck = runCatching { store.getKvBlob(KV_NAMESPACE, KEY_MIGRATED_PREFS) }
        if (markerCheck.isFailure) return MigrationOutcome.LOCK_WRITES
        if (markerCheck.getOrNull() != null) return MigrationOutcome.USE_SQLITE

        val legacyPrefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val allEntries = legacyPrefs.all
        // While the marker is absent, the app never writes to SQLite, so legacy prefs are
        // authoritative; overwriting any partial pre-marker rows recovers interrupted migrations.
        val dataOps = ArrayList<FfiKvWriteOp>(allEntries.size)
        for ((k, v) in allEntries) {
            val str = v as? String ?: continue
            if (str.isBlank()) continue
            dataOps += FfiKvWriteOp(k, str)
        }
        val markerCommitted = runCatching {
            if (dataOps.isNotEmpty()) {
                store.putKvBlobsBatch(KV_NAMESPACE, KV_SCHEMA, dataOps)
                store.checkpointDurable()
            }
            store.putKvBlob(KV_NAMESPACE, KEY_MIGRATED_PREFS, KV_SCHEMA, "1")
            true
        }.onFailure { DebugLog.w("BitChord", "Offline playlists SQLite migration failed: ${it.message}") }
            .getOrDefault(false)
        if (!markerCommitted) return MigrationOutcome.USE_PREFS

        // Once the marker is written, SQLite is authoritative; clear legacy prefs only if checkpoint succeeds.
        if (dataOps.isNotEmpty() && runCatching { store.checkpointDurable() }.isSuccess) {
            legacyPrefs.edit().clear().apply()
        }
        return MigrationOutcome.USE_SQLITE
    }

    private fun quarantineRaw(store: BlobBacking, raw: String): Boolean {
        val primaryOutcome = store.get(KEY_PLAYLISTS_CORRUPT)
        if (primaryOutcome is ReadOutcome.Error) return false
        val existingPrimary = (primaryOutcome as ReadOutcome.Value).raw
        if (existingPrimary == raw) return true
        val targetKey = if (existingPrimary == null) {
            KEY_PLAYLISTS_CORRUPT
        } else {
            val hash = (raw.hashCode().toLong() and 0xFFFFFFFFL).toString(16)
            var candidate = "${KEY_PLAYLISTS_CORRUPT}_$hash"
            var suffix = 1
            while (true) {
                val existingOutcome = store.get(candidate)
                if (existingOutcome is ReadOutcome.Error) return false
                val existing = (existingOutcome as ReadOutcome.Value).raw
                if (existing == raw) return true
                if (existing == null) break
                candidate = "${KEY_PLAYLISTS_CORRUPT}_${hash}_${suffix++}"
            }
            candidate
        }
        return store.put(targetKey, raw)
    }

    private fun loadWithProtection(store: BlobBacking): LoadResult {
        val outcome = store.get(KEY_PLAYLISTS)
        if (outcome is ReadOutcome.Error) {
            return LoadResult(emptyList(), lockWrites = true)
        }
        val raw = (outcome as ReadOutcome.Value).raw ?: return LoadResult(emptyList(), lockWrites = false)
        val array = try {
            JSONArray(raw)
        } catch (e: Exception) {
            DebugLog.w("BitChord", "Offline playlists unreadable: ${e.message}")
            return LoadResult(emptyList(), lockWrites = !quarantineRaw(store, raw))
        }
        val list = ArrayList<OfflinePlaylist>(array.length())
        var skippedMalformedRow = false
        for (i in 0 until array.length()) {
            try {
                val obj = array.getJSONObject(i)
                val songs = obj.getJSONArray("songs")
                val id = obj.getString("id")
                val rawSongs = (0 until songs.length()).mapNotNull { idx ->
                    val songObj = songs.optJSONObject(idx)
                    if (songObj == null) {
                        skippedMalformedRow = true
                        null
                    } else {
                        songFrom(songObj)
                    }
                }
                val newestFirst = id == LIKED_ID
                val datedSongs = if (rawSongs.any { it.playlistAddedOrdinal == null }) {
                    rawSongs.mapIndexed { idx, s ->
                        val fallback = if (newestFirst) (rawSongs.size - idx).toLong() else (idx + 1).toLong()
                        s.copy(playlistAddedOrdinal = s.playlistAddedOrdinal ?: fallback)
                    }
                } else rawSongs
                list.add(
                    OfflinePlaylist(
                        id = id,
                        title = obj.optString("title"),
                        songs = datedSongs,
                        sourceKey = obj.optString("sourceKey").takeIf { it.isNotEmpty() },
                        sourceModifiedMs = if (obj.has("sourceModifiedMs") && !obj.isNull("sourceModifiedMs")) {
                            obj.optLong("sourceModifiedMs")
                        } else null,
                        userModified = obj.optBoolean("userModified", false),
                        customCoverPath = obj.optString("customCoverPath").takeIf { it.isNotEmpty() },
                    ),
                )
            } catch (e: Exception) {
                skippedMalformedRow = true
                DebugLog.w("BitChord", "Skipping malformed offline playlist row $i: ${e.message}")
            }
        }
        return LoadResult(
            playlists = list,
            lockWrites = skippedMalformedRow && !quarantineRaw(store, raw),
        )
    }

    internal fun persistNowForTesting(store: SharedPreferences) {
        persist(PrefsBacking(store), _playlists.value)
    }

    private fun persist(store: BlobBacking, list: List<OfflinePlaylist>) {
        if (writesLocked) return
        runCatching {
            val array = JSONArray()
            list.forEach { playlist ->
                val songs = JSONArray()
                playlist.songs.forEach { songs.put(it.toJson()) }
                array.put(
                    JSONObject()
                        .put("id", playlist.id)
                        .put("title", playlist.title)
                        .put("songs", songs)
                        .putOpt("sourceKey", playlist.sourceKey)
                        .putOpt("sourceModifiedMs", playlist.sourceModifiedMs)
                        .put("userModified", playlist.userModified)
                        .putOpt("customCoverPath", playlist.customCoverPath),
                )
            }
            store.put(KEY_PLAYLISTS, array.toString())
        }.onFailure { DebugLog.w("BitChord", "Offline playlists not saved: ${it.message}") }
    }

    private fun loadDismissedSources(store: BlobBacking): Set<String> {
        val outcome = store.get(KEY_DISMISSED_SOURCES)
        val raw = (outcome as? ReadOutcome.Value)?.raw ?: return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            buildSet {
                for (i in 0 until arr.length()) {
                    arr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }.getOrDefault(emptySet())
    }

    private fun persistDismissedSources(store: BlobBacking, sources: Set<String>) {
        runCatching {
            val arr = JSONArray()
            sources.forEach { arr.put(it) }
            store.put(KEY_DISMISSED_SOURCES, arr.toString())
        }
    }

    internal fun Song.toJson(): JSONObject = JSONObject().apply {
        put("videoId", videoId)
        put("title", title)
        put("artist", artist)
        putOpt("thumbnailUrl", thumbnailUrl)
        putOpt("durationText", durationText)
        putOpt("artistId", artistId)
        putOpt("albumId", albumId)
        putOpt("albumName", albumName)
        putOpt("localUri", localUri)
        putOpt("localPath", localPath)
        playlistAddedOrdinal?.let { put("addedOrd", it) }
        localDateAddedSeconds?.let { put("added", it) }
        localDateModifiedSeconds?.let { put("modified", it) }
        trackNumber?.let { put("track", it) }
        if (sourceHiRes) put("hiRes", true)
        putOpt("albumArtist", localAlbumArtist)
        putOpt("titleSort", localTitleSort)
        putOpt("artistSort", localArtistSort)
        putOpt("albumSort", localAlbumSort)
        putOpt("albumArtistSort", localAlbumArtistSort)
        localDiscNumber?.let { put("disc", it) }
        localSampleRateHz?.let { put("sampleRate", it) }
        localBitsPerSample?.let { put("bitDepth", it) }
        localChannels?.let { put("channels", it) }
        putOpt("format", localFormat)
        localFileSizeBytes?.let { put("sizeBytes", it) }
        putOpt("genre", localGenre)
        localYear?.let { put("year", it) }
        putOpt("releaseDate", releaseDate)
        clipStartMs?.let { put("clipStartMs", it) }
        clipEndMs?.let { put("clipEndMs", it) }
    }

    internal fun songFrom(obj: JSONObject): Song? {
        fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }
        val uri = obj.text("localUri") ?: return null
        return Song(
            videoId = obj.text("videoId") ?: uri,
            title = obj.optString("title"),
            artist = obj.optString("artist"),
            thumbnailUrl = obj.text("thumbnailUrl"),
            durationText = obj.text("durationText"),
            artistId = obj.text("artistId"),
            albumId = obj.text("albumId"),
            albumName = obj.text("albumName"),
            localUri = uri,
            localPath = obj.text("localPath"),
            playlistAddedOrdinal = if (obj.has("addedOrd") && !obj.isNull("addedOrd")) obj.optLong("addedOrd") else null,
            localDateAddedSeconds = if (obj.has("added") && !obj.isNull("added")) obj.optLong("added") else null,
            localDateModifiedSeconds = if (obj.has("modified") && !obj.isNull("modified")) obj.optLong("modified") else null,
            trackNumber = if (obj.has("track") && !obj.isNull("track")) obj.optInt("track") else null,
            sourceHiRes = obj.optBoolean("hiRes", false),
            localAlbumArtist = obj.text("albumArtist"),
            localTitleSort = obj.text("titleSort"),
            localArtistSort = obj.text("artistSort"),
            localAlbumSort = obj.text("albumSort"),
            localAlbumArtistSort = obj.text("albumArtistSort"),
            localDiscNumber = if (obj.has("disc") && !obj.isNull("disc")) obj.optInt("disc").takeIf { it > 0 } else null,
            localSampleRateHz = if (obj.has("sampleRate") && !obj.isNull("sampleRate")) obj.optInt("sampleRate").takeIf { it > 0 } else null,
            localBitsPerSample = if (obj.has("bitDepth") && !obj.isNull("bitDepth")) obj.optInt("bitDepth").takeIf { it > 0 } else null,
            localChannels = if (obj.has("channels") && !obj.isNull("channels")) obj.optInt("channels").takeIf { it > 0 } else null,
            localFormat = obj.text("format"),
            localFileSizeBytes = if (obj.has("sizeBytes") && !obj.isNull("sizeBytes")) obj.optLong("sizeBytes").takeIf { it > 0L } else null,
            localGenre = obj.text("genre"),
            localYear = if (obj.has("year") && !obj.isNull("year")) obj.optInt("year").takeIf { it in 1000..2999 } else null,
            releaseDate = obj.text("releaseDate"),
            clipStartMs = if (obj.has("clipStartMs") && !obj.isNull("clipStartMs")) obj.optLong("clipStartMs") else null,
            clipEndMs = if (obj.has("clipEndMs") && !obj.isNull("clipEndMs")) obj.optLong("clipEndMs") else null,
        )
    }
}

/**
 * As the Playlists tab lists it and its page opens — the same [LocalGroup]
 * an album out of the folder is. Liked keeps its heart rather than borrowing
 * the sleeve of whatever was liked last.
 */
fun OfflinePlaylist.toGroup(): LocalGroup = LocalGroup(
    browseId = browseId,
    title = title,
    subtitle = "",
    thumbnailUrl = if (isLiked) null else (customCoverUrl() ?: LocalGroups.bestCover(songs)),
    type = com.music.bitchord.data.model.BrowseType.PLAYLIST,
    songs = songs,
)
