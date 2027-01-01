package com.music.bitchord.data.sources.qobuz

import android.content.Context
import com.music.bitchord.auth.QobuzAuth
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.ReChordStoreBridge
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.spotify.SpotifyImportTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest

/**
 * Disk (`ReChordStoreBridge`) + in-memory cache for the Qobuz User Library screen.
 *
 * Rate-limit & account-safety guarantees:
 * - Uses [QobuzClient.shared] (single app-wide `apiMutex` + cooldown window).
 * - Fetches playlists and favorite albums **strictly sequentially**, never in parallel.
 * - 30-minute revalidation TTL + 30-second manual refresh cooldown.
 * - Zero background pre-fetching of playlist/album tracks.
 * - Immediately stands down if [QobuzClient.isInCooldown] is active; never caches errors.
 */
object QobuzSnapshotCache {
    private const val TAG = "BitChord"
    private const val MENU_NAMESPACE = "qobuz_snapshot_menu_v1"
    private const val RECENT_NAMESPACE = "qobuz_recent_opened_v1"
    private const val SCHEMA_VERSION = 1
    private const val REVALIDATE_AFTER_MS = 30L * 60L * 1000L
    private const val MANUAL_REFRESH_COOLDOWN_MS = 30_000L
    const val PAGE_PREFIX = "qobuz:"
    const val PLAYLIST_PREFIX = "qobuz:playlist:"
    const val ALBUM_PREFIX = "qobuz:album:"
    const val FAVORITE_TRACKS_BROWSE_ID = "qobuz:favorite_tracks"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Serializable
    private data class StoredMenuSnapshot(
        val fetchedAtMs: Long = 0L,
        val items: List<QobuzLibraryItem> = emptyList(),
    )

    data class MenuUiState(
        val accountKey: String = "",
        val items: List<QobuzLibraryItem> = emptyList(),
        val loading: Boolean = false,
        val refreshing: Boolean = false,
        val error: String? = null,
        val rateLimited: Boolean = false,
        val fetchedAtMs: Long = 0L,
    )

    private data class CachedDetail(
        val fetchedAtMs: Long,
        val coverUrl: String?,
        val songs: List<Song>,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val menuMutex = Mutex()
    private val detailLock = Any()
    private val detailCache = LinkedHashMap<String, CachedDetail>()
    @Volatile private var lastManualRefreshMs = 0L

    private val _menuState = MutableStateFlow(MenuUiState())
    val menuState: StateFlow<MenuUiState> = _menuState.asStateFlow()

    private val _recentOpenedAt = MutableStateFlow<Map<String, Long>>(emptyMap())
    val recentOpenedAt: StateFlow<Map<String, Long>> = _recentOpenedAt.asStateFlow()

    fun isQobuzBrowseId(browseId: String): Boolean = browseId.startsWith(PAGE_PREFIX)

    fun browseIdFor(item: QobuzLibraryItem): String = when (item.kind) {
        QobuzLibraryItemKind.FAVORITE_TRACKS -> FAVORITE_TRACKS_BROWSE_ID
        QobuzLibraryItemKind.PLAYLIST -> "$PLAYLIST_PREFIX${item.id}"
        QobuzLibraryItemKind.ALBUM -> "$ALBUM_PREFIX${item.id}"
    }

    fun itemKeyFromBrowseId(browseId: String): String? = when {
        browseId == FAVORITE_TRACKS_BROWSE_ID -> QobuzLibraryItem.FAVORITE_TRACKS_ID
        browseId.startsWith(PLAYLIST_PREFIX) -> browseId.removePrefix(PLAYLIST_PREFIX)
        browseId.startsWith(ALBUM_PREFIX) -> browseId.removePrefix(ALBUM_PREFIX)
        else -> null
    }

    fun accountKeyFor(userId: String?, token: String?): String {
        val cleanId = userId?.trim().orEmpty()
        if (cleanId.isNotEmpty()) return "uid:$cleanId"
        val cleanToken = token?.trim().orEmpty()
        if (cleanToken.isEmpty()) return ""
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(cleanToken.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)
        return "tok:$hash"
    }

    fun currentAccountKey(): String =
        accountKeyFor(QobuzAuth.state.value.userId, QobuzAuth.userAuthToken)

    fun recordOpened(context: Context, itemKey: String) {
        if (itemKey.isBlank()) return
        val now = System.currentTimeMillis()
        val updated = _recentOpenedAt.value.toMutableMap().apply { put(itemKey, now) }
        _recentOpenedAt.value = updated
        val accountKey = currentAccountKey()
        if (accountKey.isNotBlank()) {
            scope.launch {
                runCatching {
                    val encoded = updated.entries.joinToString("\n") { "${it.key}=${it.value}" }
                    ReChordStoreBridge.store(context.applicationContext)
                        ?.putKvBlob(RECENT_NAMESPACE, accountKey, SCHEMA_VERSION, encoded)
                }
            }
        }
    }

    fun ensureMenuLoaded(
        context: Context,
        forceRefresh: Boolean = false,
        client: QobuzClient = QobuzClient.shared,
    ) {
        val accountKey = currentAccountKey()
        if (accountKey.isBlank()) {
            _menuState.value = MenuUiState()
            return
        }
        val appContext = context.applicationContext
        scope.launch {
            loadMenuLocked(appContext, accountKey, forceRefresh, client)
        }
    }

    private suspend fun loadMenuLocked(
        appContext: Context,
        accountKey: String,
        forceRefresh: Boolean,
        client: QobuzClient,
    ) = menuMutex.withLock {
        val now = System.currentTimeMillis()
        hydrateRecentsLocked(appContext, accountKey)

        // Hydrate from disk cache if in-memory state is empty or belongs to another account.
        var current = _menuState.value
        if (current.accountKey != accountKey || current.items.isEmpty()) {
            val cached = readMenuSnapshot(appContext, accountKey)
            if (cached != null && cached.items.isNotEmpty()) {
                current = MenuUiState(
                    accountKey = accountKey,
                    items = cached.items,
                    fetchedAtMs = cached.fetchedAtMs,
                )
                _menuState.value = current
            }
        }

        // Respect 30-minute revalidation TTL unless the user explicitly pulled to refresh.
        val cacheFresh = current.accountKey == accountKey &&
            current.items.isNotEmpty() &&
            now - current.fetchedAtMs in 0L until REVALIDATE_AFTER_MS
        if (!forceRefresh && cacheFresh) return@withLock

        // Enforce 30-second cooldown on manual pull-to-refresh so double-swipes don't burst Qobuz.
        if (forceRefresh && now - lastManualRefreshMs in 0L until MANUAL_REFRESH_COOLDOWN_MS) {
            _menuState.value = current.copy(refreshing = false, loading = false)
            return@withLock
        }

        // Stand down immediately if QobuzClient is inside a 429/403 safety cooldown.
        if (client.isInCooldown()) {
            _menuState.value = current.copy(
                accountKey = accountKey,
                loading = false,
                refreshing = false,
                rateLimited = true,
                error = if (current.items.isEmpty()) "Qobuz temporarily paused — try again in a moment" else null,
            )
            return@withLock
        }

        if (forceRefresh) lastManualRefreshMs = now
        _menuState.value = current.copy(
            accountKey = accountKey,
            loading = current.items.isEmpty(),
            refreshing = current.items.isNotEmpty(),
            error = null,
            rateLimited = false,
        )

        try {
            val userIdLong = QobuzAuth.state.value.userId?.toLongOrNull()
            // Strictly sequential: playlists first, then favorite albums (never parallel bursts).
            val playlists = client.getUserPlaylists()
            val albums = client.getUserFavoriteAlbums()

            val combined = buildList {
                add(
                    QobuzLibraryItem(
                        id = QobuzLibraryItem.FAVORITE_TRACKS_ID,
                        name = QobuzFavoritesSyncStore.DEFAULT_PLAYLIST_TITLE,
                        subtitle = null,
                        imageUrl = null,
                        trackCount = null,
                        kind = QobuzLibraryItemKind.FAVORITE_TRACKS,
                        isOwnedByUser = true,
                    ),
                )
                playlists.forEach { pl ->
                    val owned = userIdLong != null && pl.owner?.id == userIdLong
                    add(
                        QobuzLibraryItem(
                            id = pl.id.toString(),
                            name = pl.name.ifBlank { "Qobuz Playlist" },
                            subtitle = pl.owner?.name?.takeIf { it.isNotBlank() },
                            imageUrl = pl.bestImageUrl,
                            trackCount = pl.tracksCount,
                            kind = QobuzLibraryItemKind.PLAYLIST,
                            isOwnedByUser = owned,
                            updatedAtSec = pl.updatedAt,
                        ),
                    )
                }
                albums.forEach { album ->
                    if (album.id.isBlank()) return@forEach
                    add(
                        QobuzLibraryItem(
                            id = album.id,
                            name = album.title.ifBlank { "Qobuz Album" },
                            subtitle = album.artist?.name?.takeIf { it.isNotBlank() },
                            imageUrl = album.image?.bestUrl,
                            trackCount = album.tracksCount,
                            kind = QobuzLibraryItemKind.ALBUM,
                            isOwnedByUser = false,
                        ),
                    )
                }
            }

            // Guard against account sign-out or switch while the network fetch was in flight.
            if (currentAccountKey() != accountKey) return@withLock

            val fetchedAt = System.currentTimeMillis()
            writeMenuSnapshot(appContext, accountKey, StoredMenuSnapshot(fetchedAtMs = fetchedAt, items = combined))
            _menuState.value = MenuUiState(
                accountKey = accountKey,
                items = combined,
                loading = false,
                refreshing = false,
                error = null,
                rateLimited = false,
                fetchedAtMs = fetchedAt,
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (rateLimit: QobuzRateLimitException) {
            TrackLog.w(TAG, "Qobuz library load paused by cooldown: ${rateLimit.message}")
            _menuState.value = _menuState.value.copy(
                loading = false,
                refreshing = false,
                rateLimited = true,
                error = if (_menuState.value.items.isEmpty()) rateLimit.message else null,
            )
        } catch (err: Exception) {
            TrackLog.w(TAG, "Qobuz library load failed: ${err.message}")
            _menuState.value = _menuState.value.copy(
                loading = false,
                refreshing = false,
                error = err.message ?: "Couldn't load your Qobuz library",
            )
        }
    }

    /**
     * Fetches tracks on-demand for a Qobuz Favorite Tracks, Playlist, or Album page
     * directly from Qobuz (zero YouTube Music searches on open) and caches the result
     * in memory for 30 minutes so re-opens make 0 network calls.
     */
    suspend fun loadDetailSongs(
        browseId: String,
        client: QobuzClient = QobuzClient.shared,
        forceRefresh: Boolean = false,
    ): Pair<String?, List<Song>> = withContext(Dispatchers.IO) {
        val accountKey = currentAccountKey()
        val cacheKey = "$accountKey::$browseId"
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            synchronized(detailLock) {
                detailCache[cacheKey]?.takeIf { now - it.fetchedAtMs in 0L until REVALIDATE_AFTER_MS }
            }?.let { cached ->
                return@withContext cached.coverUrl to cached.songs
            }
        }

        val (coverUrl, tracks: List<SpotifyImportTrack>) = when {
            browseId == FAVORITE_TRACKS_BROWSE_ID -> {
                null to client.getUserFavoriteTracks()
            }
            browseId.startsWith(PLAYLIST_PREFIX) -> {
                val id = browseId.removePrefix(PLAYLIST_PREFIX)
                val fetched = client.getPlaylistTracks(id)
                fetched.coverUrl to fetched.tracks
            }
            browseId.startsWith(ALBUM_PREFIX) -> {
                val id = browseId.removePrefix(ALBUM_PREFIX)
                val fetched = client.getAlbumTracks(id)
                fetched.coverUrl to fetched.tracks
            }
            else -> return@withContext null to emptyList()
        }

        val resolved = tracks.mapIndexed { idx, track ->
            track.directFallbackSong ?: Song(
                videoId = "qobuz:track:$browseId:$idx",
                title = track.title,
                artist = track.artist,
                thumbnailUrl = coverUrl,
                durationText = track.durationMs?.takeIf { it > 0L }?.let { ms ->
                    val sec = ms / 1000L
                    "${sec / 60}:${"%02d".format(java.util.Locale.ROOT, sec % 60)}"
                },
            )
        }
        if (resolved.isNotEmpty() && currentAccountKey() == accountKey) {
            synchronized(detailLock) {
                if (detailCache.size >= 24) {
                    val oldestKey = detailCache.keys.firstOrNull()
                    if (oldestKey != null) detailCache.remove(oldestKey)
                }
                detailCache[cacheKey] = CachedDetail(
                    fetchedAtMs = System.currentTimeMillis(),
                    coverUrl = coverUrl,
                    songs = resolved,
                )
            }
        }
        coverUrl to resolved
    }

    fun trimMemory() {
        synchronized(detailLock) { detailCache.clear() }
        QobuzClient.shared.trimMemory()
    }

    fun clearMemory() {
        lastManualRefreshMs = 0L
        synchronized(detailLock) { detailCache.clear() }
        _menuState.value = MenuUiState()
        _recentOpenedAt.value = emptyMap()
    }

    private fun readMenuSnapshot(appContext: Context, accountKey: String): StoredMenuSnapshot? {
        val raw = runCatching {
            ReChordStoreBridge.store(appContext)?.getKvBlob(MENU_NAMESPACE, accountKey)
        }.getOrNull() ?: return null
        return runCatching { json.decodeFromString(StoredMenuSnapshot.serializer(), raw) }.getOrNull()
    }

    private fun writeMenuSnapshot(appContext: Context, accountKey: String, snapshot: StoredMenuSnapshot) {
        runCatching {
            ReChordStoreBridge.store(appContext)?.putKvBlob(
                MENU_NAMESPACE,
                accountKey,
                SCHEMA_VERSION,
                json.encodeToString(StoredMenuSnapshot.serializer(), snapshot),
            )
        }
    }

    private fun hydrateRecentsLocked(appContext: Context, accountKey: String) {
        if (_recentOpenedAt.value.isNotEmpty()) return
        val raw = runCatching {
            ReChordStoreBridge.store(appContext)?.getKvBlob(RECENT_NAMESPACE, accountKey)
        }.getOrNull() ?: return
        val map = buildMap {
            raw.lineSequence().forEach { line ->
                val idx = line.indexOf('=')
                if (idx > 0) {
                    val k = line.substring(0, idx)
                    val v = line.substring(idx + 1).toLongOrNull()
                    if (k.isNotBlank() && v != null) put(k, v)
                }
            }
        }
        if (map.isNotEmpty()) _recentOpenedAt.value = map
    }
}
