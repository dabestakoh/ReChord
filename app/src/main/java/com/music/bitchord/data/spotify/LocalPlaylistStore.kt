package com.music.bitchord.data.spotify

import android.content.Context
import android.content.SharedPreferences
import com.music.bitchord.data.ReChordStoreBridge
import com.music.bitchord.data.model.ArtistRef
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import uniffi.rechord_core.FfiKvWriteOp
import uniffi.rechord_core.StoreHandle

data class LocalPlaylist(
    val id: String,
    val title: String,
    val songs: List<Song>,
    val coverUrl: String? = null,
) {
    val browseId: String get() = "local:playlist:$id"
}

object LocalPlaylistStore {
    private const val PREF_NAME = "bitchord_local_playlists"
    private const val KV_NAMESPACE = "imported_playlists"
    private const val KV_SCHEMA = 1
    private const val KEY_MIGRATED_PREFS = "_migrated_prefs_v1"
    private const val KEY_PLAYLISTS = "playlists_json"
    private const val KEY_PLAYLISTS_CORRUPT_PREFIX = "playlists_json_corrupt_"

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
                .getOrElse { ReadOutcome.Error }

        override fun put(key: String, value: String): Boolean =
            runCatching {
                store.putKvBlob(KV_NAMESPACE, key, KV_SCHEMA, value)
                true
            }.getOrDefault(false)
    }

    /** Fail-closed backing used when `rechord.db` exists on disk but failed to open. */
    private object LockedErrorBacking : BlobBacking {
        override fun get(key: String): ReadOutcome = ReadOutcome.Error
        override fun put(key: String, value: String): Boolean = false
    }

    private var backing: BlobBacking? = null
    private val lock = Any()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var initStarted = false
    private var loadedFromDisk = false
    private var loadGeneration = 0L
    private var persistJob: Job? = null
    private var synchronousPersistForTests = false
    private val pendingMutations = ArrayList<(List<LocalPlaylist>) -> List<LocalPlaylist>>()
    private const val MAX_PENDING_PRELOAD_MUTATIONS = 256

    /** Set when the stored blob could not be rescued, so writes must not overwrite it. */
    @Volatile
    private var loadFailed = false

    private val _playlists = MutableStateFlow<List<LocalPlaylist>>(emptyList())
    val playlists = _playlists.asStateFlow()

    const val LOCAL_IMPORTED_PREFIX = "local:playlist:sp_local_"

    private val readyDeferred = CompletableDeferred<Unit>()

    /** Waits until the initial disk load finishes (bounded so tests/cold starts never hang). */
    suspend fun awaitReady(timeoutMs: Long = 3_000L) {
        withTimeoutOrNull(timeoutMs) { readyDeferred.await() }
    }

    fun init(context: Context) {
        val appContext = context.applicationContext
        val gen: Long
        synchronized(lock) {
            if (initStarted) return
            initStarted = true
            synchronousPersistForTests = false
            gen = ++loadGeneration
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
            val parsed = parseFromBacking(store)
            val baseline: List<LocalPlaylist>
            val hadPending: Boolean
            synchronized(lock) {
                if (loadGeneration != gen) return@launch
                backing = store
                loadFailed = parsed.lockWrites
                var merged = parsed.playlists
                hadPending = pendingMutations.isNotEmpty()
                for (op in pendingMutations) merged = op(merged)
                pendingMutations.clear()
                loadedFromDisk = true
                _playlists.value = merged
                baseline = merged
            }
            if (hadPending) writeToBacking(store, baseline)
            val collector = io.launch {
                playlists.filter { it !== baseline }.conflate().collect { writeToBacking(store, it) }
            }
            synchronized(lock) {
                if (loadGeneration == gen) {
                    persistJob?.cancel()
                    persistJob = collector
                } else {
                    collector.cancel()
                }
            }
            } finally {
                readyDeferred.complete(Unit)
            }
        }
    }

    internal fun initForTesting(
        testPrefs: SharedPreferences,
        asyncLoad: Boolean = false,
        diskLoader: (() -> List<LocalPlaylist>)? = null,
    ): Job? {
        val gen: Long
        synchronized(lock) {
            persistJob?.cancel()
            persistJob = null
            initStarted = true
            pendingMutations.clear()
            gen = ++loadGeneration
            if (!asyncLoad) {
                synchronousPersistForTests = true
                val testBacking = PrefsBacking(testPrefs)
                backing = testBacking
                loadedFromDisk = true
                val parsed = parseForTesting(testBacking, diskLoader)
                loadFailed = parsed.lockWrites
                _playlists.value = parsed.playlists
                return null
            }
            synchronousPersistForTests = false
            backing = null
            loadedFromDisk = false
            loadFailed = false
            _playlists.value = emptyList()
        }
        return io.launch {
            val testBacking = PrefsBacking(testPrefs)
            val parsed = parseForTesting(testBacking, diskLoader)
            val baseline: List<LocalPlaylist>
            val hadPending: Boolean
            synchronized(lock) {
                if (loadGeneration != gen) return@launch
                backing = testBacking
                loadFailed = parsed.lockWrites
                var merged = parsed.playlists
                hadPending = pendingMutations.isNotEmpty()
                for (op in pendingMutations) merged = op(merged)
                pendingMutations.clear()
                loadedFromDisk = true
                _playlists.value = merged
                baseline = merged
            }
            if (hadPending) writeToBacking(testBacking, baseline)
        }
    }

    private enum class MigrationOutcome { USE_SQLITE, USE_PREFS, LOCK_WRITES }

    private fun migrateLegacyPrefsToSqlite(context: Context, store: StoreHandle): MigrationOutcome {
        val markerCheck = runCatching { store.getKvBlob(KV_NAMESPACE, KEY_MIGRATED_PREFS) }
        if (markerCheck.isFailure) return MigrationOutcome.LOCK_WRITES
        if (markerCheck.getOrNull() != null) return MigrationOutcome.USE_SQLITE

        val legacyPrefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val allEntries = legacyPrefs.all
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
        }.getOrDefault(false)
        if (!markerCommitted) return MigrationOutcome.USE_PREFS

        if (dataOps.isNotEmpty() && runCatching { store.checkpointDurable() }.isSuccess) {
            legacyPrefs.edit().clear().apply()
        }
        return MigrationOutcome.USE_SQLITE
    }

    fun isImportedPlaylist(browseId: String): Boolean =
        browseId.startsWith(LOCAL_IMPORTED_PREFIX) || getPlaylist(browseId) != null

    private data class ParsedPlaylists(
        val playlists: List<LocalPlaylist>,
        val lockWrites: Boolean,
    )

    private fun parseFromBacking(store: BlobBacking): ParsedPlaylists {
        return when (val outcome = store.get(KEY_PLAYLISTS)) {
            is ReadOutcome.Error -> ParsedPlaylists(emptyList(), lockWrites = true)
            is ReadOutcome.Value -> parsePlaylists(store, outcome.raw)
        }
    }

    private fun parseForTesting(
        store: BlobBacking,
        diskLoader: (() -> List<LocalPlaylist>)?,
    ): ParsedPlaylists = if (diskLoader != null) {
        ParsedPlaylists(diskLoader(), lockWrites = false)
    } else {
        parseFromBacking(store)
    }

    private fun parsePlaylists(store: BlobBacking, raw: String?): ParsedPlaylists {
        if (raw == null) return ParsedPlaylists(emptyList(), lockWrites = false)
        val jsonArray = try {
            JSONArray(raw)
        } catch (_: Exception) {
            // Keep the raw blob so later saves cannot erase the only copy. Only
            // lock writes when that rescue copy could not be stored.
            return ParsedPlaylists(emptyList(), lockWrites = !quarantineRaw(store, raw))
        }
        val list = mutableListOf<LocalPlaylist>()
        var skippedMalformedRow = false
        for (i in 0 until jsonArray.length()) {
            try {
                val obj = jsonArray.getJSONObject(i)
                val id = obj.getString("id")
                val title = obj.getString("title")
                val songsArray = obj.getJSONArray("songs")
                val songs = mutableListOf<Song>()
                for (j in 0 until songsArray.length()) {
                    songs.add(parseSong(songsArray.getJSONObject(j)))
                }
                val coverUrl = obj.optNullableString("coverUrl")
                list.add(LocalPlaylist(id, title, songs, coverUrl))
            } catch (_: Exception) {
                skippedMalformedRow = true
            }
        }
        return ParsedPlaylists(
            playlists = list,
            lockWrites = skippedMalformedRow && !quarantineRaw(store, raw),
        )
    }

    private fun mutate(change: (List<LocalPlaylist>) -> List<LocalPlaylist>): List<LocalPlaylist> {
        val updated: List<LocalPlaylist>
        val syncStore: BlobBacking?
        synchronized(lock) {
            if (!loadedFromDisk && pendingMutations.size < MAX_PENDING_PRELOAD_MUTATIONS) {
                pendingMutations.add(change)
            }
            updated = change(_playlists.value)
            _playlists.value = updated
            syncStore = if (synchronousPersistForTests) backing else null
        }
        if (syncStore != null) writeToBacking(syncStore, updated)
        return updated
    }

    private val idSequence = java.util.concurrent.atomic.AtomicInteger(0)

    fun savePlaylist(title: String, songs: List<Song>, coverUrl: String? = null): LocalPlaylist {
        val id = "sp_local_${System.currentTimeMillis()}_${idSequence.incrementAndGet()}"
        val playlist = LocalPlaylist(id = id, title = title, songs = songs, coverUrl = coverUrl)
        mutate { list -> listOf(playlist) + list.filterNot { it.id == id } }
        return playlist
    }

    fun deletePlaylist(id: String) {
        mutate { list ->
            list.filterNot { it.id == id || it.browseId == id || it.id == id.removePrefix("local:playlist:") }
        }
    }

    fun renamePlaylist(id: String, newTitle: String) {
        val cleanId = id.removePrefix("local:playlist:").removePrefix("VL")
        mutate { list ->
            list.map {
                if (it.id == cleanId || it.id == id || it.browseId == id) {
                    it.copy(title = newTitle)
                } else it
            }
        }
    }

    /** Appends [songs] to an existing imported playlist, deduplicating by videoId unless [allowDuplicates] is true. */
    fun addSongs(id: String, songs: List<Song>, allowDuplicates: Boolean = false): Int {
        if (songs.isEmpty()) return 0
        val cleanId = id.removePrefix("local:playlist:").removePrefix("VL")
        var addedCount = 0
        mutate { list ->
            list.map { playlist ->
                if (playlist.id != cleanId && playlist.id != id && playlist.browseId != id) {
                    return@map playlist
                }
                val toAppend = if (allowDuplicates) {
                    songs
                } else {
                    val existingIds = playlist.songs.mapTo(HashSet()) { it.videoId }
                    songs.filter { existingIds.add(it.videoId) }
                }
                if (toAppend.isEmpty()) {
                    playlist
                } else {
                    addedCount = toAppend.size
                    playlist.copy(songs = playlist.songs + toAppend)
                }
            }
        }
        return addedCount
    }

    /**
     * Takes one row of [song] out of the playlist at [browseId], matching exact
     * entry identity when available before falling back to the first matching videoId.
     */
    fun removeSong(browseId: String, song: Song) {
        val cleanId = browseId.removePrefix("local:playlist:").removePrefix("VL")
        mutate { list ->
            list.map { playlist ->
                if (playlist.id != cleanId && playlist.id != browseId && playlist.browseId != browseId) {
                    return@map playlist
                }
                val exactIndex = when {
                    !song.setVideoId.isNullOrBlank() ->
                        playlist.songs.indexOfFirst { it.setVideoId == song.setVideoId }
                    song.playlistAddedOrdinal != null ->
                        playlist.songs.indexOfFirst {
                            it.videoId == song.videoId && it.playlistAddedOrdinal == song.playlistAddedOrdinal
                        }
                    else -> -1
                }
                val index = if (exactIndex >= 0) exactIndex
                else playlist.songs.indexOfFirst { it.videoId == song.videoId }
                if (index < 0) playlist else playlist.copy(songs = playlist.songs.filterIndexed { i, _ -> i != index })
            }
        }
    }

    /**
     * Replaces the song order for an imported local playlist.
     *
     * When [originalSnapshot] is supplied, rejects stale saves if the playlist changed
     * concurrently while the reorder screen was open. Also verifies [reordered] preserves
     * the exact multiset of `videoId`s (including duplicate rows) so no track is ever
     * silently dropped or duplicated.
     */
    fun reorder(id: String, reordered: List<Song>, originalSnapshot: List<Song>? = null): Boolean {
        val cleanId = id.removePrefix("local:playlist:").removePrefix("VL")
        var succeeded = false
        val updated: List<LocalPlaylist>?
        val syncStore: BlobBacking?
        synchronized(lock) {
            val current = _playlists.value
            val targetIndex = current.indexOfFirst { it.id == cleanId || it.id == id || it.browseId == id }
            if (targetIndex < 0) return false
            val target = current[targetIndex]
            if (originalSnapshot != null) {
                if (target.songs.size != originalSnapshot.size ||
                    target.songs.indices.any { target.songs[it].videoId != originalSnapshot[it].videoId }
                ) {
                    return false
                }
            }
            if (reordered.size != target.songs.size) return false
            if (target.songs.groupingBy { it.videoId }.eachCount() != reordered.groupingBy { it.videoId }.eachCount()) {
                return false
            }
            val next = current.toMutableList().apply {
                this[targetIndex] = target.copy(songs = reordered.toList())
            }
            val reorderedCopy = reordered.toList()
            if (!loadedFromDisk && pendingMutations.size < MAX_PENDING_PRELOAD_MUTATIONS) {
                pendingMutations.add { list ->
                    val idx = list.indexOfFirst { it.id == cleanId || it.id == id || it.browseId == id }
                    if (idx < 0) list else list.toMutableList().apply { this[idx] = list[idx].copy(songs = reorderedCopy) }
                }
            }
            _playlists.value = next
            succeeded = true
            updated = next
            syncStore = if (synchronousPersistForTests) backing else null
        }
        if (succeeded && syncStore != null && updated != null) writeToBacking(syncStore, updated)
        return succeeded
    }

    fun getPlaylist(id: String): LocalPlaylist? {
        val cleanId = id.removePrefix("local:playlist:").removePrefix("VL")
        return _playlists.value.firstOrNull { it.id == cleanId || it.id == id || it.browseId == id }
    }

    private fun writeToBacking(store: BlobBacking, list: List<LocalPlaylist>) {
        if (loadFailed) return
        runCatching {
            val jsonArray = JSONArray()
            for (playlist in list) {
                val pObj = JSONObject()
                pObj.put("id", playlist.id)
                pObj.put("title", playlist.title)
                playlist.coverUrl?.let { pObj.put("coverUrl", it) }
                val songsArray = JSONArray()
                for (song in playlist.songs) {
                    val sObj = JSONObject()
                    sObj.put("videoId", song.videoId)
                    sObj.put("title", song.title)
                    sObj.put("artist", song.artist)
                    sObj.put("thumbnailUrl", song.thumbnailUrl)
                    sObj.put("durationText", song.durationText)
                    sObj.put("artistId", song.artistId)
                    sObj.put("albumId", song.albumId)
                    sObj.put("albumName", song.albumName)
                    sObj.put("isVideo", song.isVideo)
                    sObj.put("isVideoOrigin", song.isVideoOrigin)
                    song.setVideoId?.let { sObj.put("setVideoId", it) }
                    song.localUri?.let { sObj.put("localUri", it) }
                    song.localPath?.let { sObj.put("localPath", it) }
                    song.trackNumber?.let { sObj.put("trackNumber", it) }
                    song.sourceQuality?.let { sObj.put("sourceQuality", it) }
                    sObj.put("sourceHiRes", song.sourceHiRes)
                    if (song.artists.isNotEmpty()) {
                        val artistsArray = JSONArray()
                        for (artist in song.artists) {
                            val aObj = JSONObject()
                            aObj.put("name", artist.name)
                            artist.browseId?.let { aObj.put("browseId", it) }
                            artistsArray.put(aObj)
                        }
                        sObj.put("artists", artistsArray)
                    }
                    song.clipStartMs?.let { sObj.put("clipStartMs", it) }
                    song.clipEndMs?.let { sObj.put("clipEndMs", it) }
                    songsArray.put(sObj)
                }
                pObj.put("songs", songsArray)
                jsonArray.put(pObj)
            }
            store.put(KEY_PLAYLISTS, jsonArray.toString())
        }
    }

    private fun parseSong(sObj: JSONObject): Song {
        val isVideo = sObj.optBoolean("isVideo", false)
        return Song(
            videoId = sObj.optString("videoId", ""),
            title = sObj.optString("title", ""),
            artist = sObj.optString("artist", ""),
            thumbnailUrl = sObj.optNullableString("thumbnailUrl"),
            durationText = sObj.optNullableString("durationText"),
            artistId = sObj.optNullableString("artistId"),
            artists = sObj.optArtists("artists"),
            albumId = sObj.optNullableString("albumId"),
            albumName = sObj.optNullableString("albumName"),
            isVideo = isVideo,
            isVideoOrigin = if (sObj.has("isVideoOrigin") && !sObj.isNull("isVideoOrigin")) {
                sObj.getBoolean("isVideoOrigin")
            } else {
                isVideo
            },
            setVideoId = sObj.optNullableString("setVideoId"),
            localUri = sObj.optNullableString("localUri"),
            localPath = sObj.optNullableString("localPath"),
            trackNumber = sObj.optNullableInt("trackNumber"),
            sourceQuality = sObj.optNullableString("sourceQuality"),
            sourceHiRes = sObj.optBoolean("sourceHiRes", false),
            clipStartMs = sObj.optNullableLong("clipStartMs"),
            clipEndMs = sObj.optNullableLong("clipEndMs"),
        )
    }

    private fun quarantineRaw(store: BlobBacking, raw: String): Boolean {
        val hash = (raw.hashCode().toLong() and 0xFFFFFFFFL).toString(16)
        val baseKey = KEY_PLAYLISTS_CORRUPT_PREFIX + hash
        var key = baseKey
        var suffix = 1
        while (true) {
            val outcome = store.get(key)
            if (outcome is ReadOutcome.Error) return false
            val existing = (outcome as ReadOutcome.Value).raw
            if (existing == raw) return true
            if (existing == null) break
            key = baseKey + "_" + suffix++
        }
        return store.put(key, raw)
    }
}

private fun JSONObject.optNullableString(key: String): String? =
    optString(key, null).takeIf { !it.isNullOrBlank() && it != "null" }

private fun JSONObject.optNullableInt(key: String): Int? =
    if (has(key) && !isNull(key)) getInt(key) else null

private fun JSONObject.optNullableLong(key: String): Long? =
    if (has(key) && !isNull(key)) getLong(key) else null

private fun JSONObject.optArtists(key: String): List<ArtistRef> {
    val array = optJSONArray(key) ?: return emptyList()
    val artists = mutableListOf<ArtistRef>()
    for (i in 0 until array.length()) {
        val obj = array.optJSONObject(i) ?: continue
        val name = obj.optNullableString("name") ?: continue
        artists.add(ArtistRef(name = name, browseId = obj.optNullableString("browseId")))
    }
    return artists
}
