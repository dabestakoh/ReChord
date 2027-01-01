package com.music.bitchord.data.settings

import com.music.bitchord.data.settings.AppSettings.DiscordAuthKind
import com.music.bitchord.data.settings.AppSettings.DiscordTokenSession
import com.music.bitchord.data.jellyfin.updateFromUrl
import com.music.bitchord.data.subsonic.updateFromUrl as updateSubsonicFromUrl
import com.music.bitchord.data.webdav.update
import com.music.bitchord.ui.components.VideoThumbnails
import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import androidx.media3.common.Player
import com.music.bitchord.BuildConfig
import com.music.bitchord.auth.AuthStore
import com.music.bitchord.data.local.FavoriteLocalArtist
import com.music.bitchord.data.SecureDns
import com.music.bitchord.data.SecureDnsMode
import com.music.bitchord.data.local.parseFavoriteLocalArtists
import com.music.bitchord.data.local.serializeFavoriteLocalArtists
import com.music.bitchord.data.local.toggleFavoriteLocalArtistList
import com.music.bitchord.data.scrobbling.ScrobbleRetry
import com.music.bitchord.data.canvas.SpotifyToken
import com.music.bitchord.data.innertube.StreamResolver
import com.music.bitchord.data.lyrics.LyricsSource
import com.music.bitchord.data.sources.SourceKind
import com.music.bitchord.download.DownloadPathTemplate
import com.music.bitchord.playback.AutoMixVisualFeed
import com.music.bitchord.playback.EqLayout
import com.music.bitchord.playback.EqualizerPreset
import com.music.bitchord.ui.player.automix.AutoMixArtworkPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import com.music.bitchord.data.model.PinnedSpeedDialTrack
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.toPinnedSpeedDialTrack
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File


internal fun AppSettings.setAutoplayImpl(value: Boolean) {
    autoplay.value = value
    prefs.edit().putBoolean(KEY_AUTOPLAY, value).apply()
}

internal fun AppSettings.setFilterAiMusicImpl(value: Boolean) {
    // Update engine state before publishing the Flow so synchronous Main.immediate
    // collectors (Feed/Search delegates) never read the previous toggle state.
    com.music.bitchord.data.aifilter.AiMusicFilter.setEnabled(value)
    filterAiMusic.value = value
    prefs.edit().putBoolean(KEY_FILTER_AI_MUSIC, value).apply()
}

internal fun AppSettings.allowAiKeysImpl(keys: Collection<String>) {
    if (keys.isEmpty()) return
    val updated = (aiFilterAllowlist.value + keys).toSet()
    com.music.bitchord.data.aifilter.AiMusicFilter.setAllowlist(updated)
    aiFilterAllowlist.value = updated
    prefs.edit().putStringSet(KEY_AI_FILTER_ALLOWLIST, updated).apply()
}

internal fun AppSettings.clearAiAllowlistImpl() {
    com.music.bitchord.data.aifilter.AiMusicFilter.setAllowlist(emptySet())
    aiFilterAllowlist.value = emptySet()
    prefs.edit().remove(KEY_AI_FILTER_ALLOWLIST).apply()
}

internal fun AppSettings.setShuffleEnabledImpl(value: Boolean) {
    shuffleEnabled.value = value
    prefs.edit().putBoolean(KEY_SHUFFLE_ENABLED, value).apply()
}

internal fun AppSettings.setPlayResetsShuffleImpl(value: Boolean) {
    playResetsShuffle.value = value
    prefs.edit().putBoolean(KEY_PLAY_RESETS_SHUFFLE, value).apply()
}

/**
 * Clamped to [DEFAULT_CACHE_LIMIT_BYTES]..[MAX_CACHE_LIMIT_BYTES] — the floor is the default, not zero.
 * Anything past [MAX_CACHE_LIMIT_BYTES] is [UNLIMITED_CACHE_LIMIT_BYTES].
 */
internal fun AppSettings.setAudioCacheLimitBytesImpl(value: Long) {
    val clamped = clampCacheLimit(value)
    audioCacheLimitBytes.value = clamped
    prefs.edit().putLong(KEY_CACHE_LIMIT, clamped).apply()
}

internal fun AppSettings.clampCacheLimit(value: Long): Long =
    if (value > MAX_CACHE_LIMIT_BYTES) UNLIMITED_CACHE_LIMIT_BYTES
    else value.coerceAtLeast(DEFAULT_CACHE_LIMIT_BYTES)

internal fun AppSettings.setShowCacheFolderImpl(value: Boolean) {
    showCacheFolder.value = value
    prefs.edit().putBoolean(KEY_SHOW_CACHE_FOLDER, value).apply()
}

internal fun AppSettings.setSpotifySpdcTokenImpl(value: String) {
    spotifySpdcToken.value = value
    putSecret(KEY_SPOTIFY_SPDC_TOKEN, value)
    SpotifyToken.invalidate()
    if (value.isBlank()) {
        com.music.bitchord.data.spotify.SpotifyLikedSyncCoordinator.cancelSync()
        appContext?.let { ctx ->
            runCatching { com.music.bitchord.data.spotify.SpotifyLikedSyncWorker.cancel(ctx) }
        }
    } else if (spotifyLikedSyncAutoEnabled.value) {
        appContext?.let { ctx ->
            runCatching {
                com.music.bitchord.data.spotify.SpotifyLikedSyncWorker.schedule(
                    ctx,
                    enabled = true,
                    wifiOnly = spotifyLikedSyncWifiOnly.value,
                )
            }
        }
    }
}

fun AppSettings.setSpotifyLikedSyncAutoEnabled(value: Boolean) {
    spotifyLikedSyncAutoEnabled.value = value
    prefs.edit().putBoolean(KEY_SPOTIFY_LIKED_SYNC_AUTO_ENABLED, value).apply()
}

fun AppSettings.setSpotifyLikedSyncWifiOnly(value: Boolean) {
    spotifyLikedSyncWifiOnly.value = value
    prefs.edit().putBoolean(KEY_SPOTIFY_LIKED_SYNC_WIFI_ONLY, value).apply()
}

fun AppSettings.setSpotifyViewType(value: LibraryViewType) {
    spotifyViewType.value = value
    prefs.edit().putString(KEY_SPOTIFY_VIEW_TYPE, value.name).apply()
}

fun AppSettings.setSpotifySort(value: com.music.bitchord.data.spotify.SpotifySort) {
    spotifySort.value = value
    prefs.edit().putString(KEY_SPOTIFY_SORT, value.name).apply()
}

fun AppSettings.toggleSpotifyPinnedItem(key: String): Boolean {
    if (key.isBlank()) return false
    val current = spotifyPinnedItems.value
    val nowPinned = key !in current
    val next = if (nowPinned) current + key else current - key
    spotifyPinnedItems.value = next
    prefs.edit().putStringSet(KEY_SPOTIFY_PINNED_ITEMS, next).apply()
    return nowPinned
}

internal fun AppSettings.setDownloadSaveModeImpl(mode: DownloadSaveMode) {
    val effective = if (mode == DownloadSaveMode.CUSTOM && downloadFolderUri.value.isNullOrBlank()) {
        DownloadSaveMode.MUSIC
    } else {
        mode
    }
    downloadSaveMode.value = effective
    exportDownloads.value = effective != DownloadSaveMode.PRIVATE
    prefs.edit()
        .putString(KEY_DOWNLOAD_SAVE_MODE, effective.name)
        .putBoolean(KEY_EXPORT_DOWNLOADS, effective != DownloadSaveMode.PRIVATE)
        .apply()
}

internal fun AppSettings.setDownloadFolderUriImpl(uri: String?) {
    val cleaned = uri?.takeIf { it.isNotBlank() }
    downloadFolderUri.value = cleaned
    prefs.edit().apply {
        if (cleaned == null) remove(KEY_DOWNLOAD_FOLDER_URI) else putString(KEY_DOWNLOAD_FOLDER_URI, cleaned)
    }.apply()
    if (cleaned == null && downloadSaveMode.value == DownloadSaveMode.CUSTOM) {
        setDownloadSaveMode(DownloadSaveMode.MUSIC)
    }
}

internal fun AppSettings.setDownloadTemplateImpl(template: String) {
    val valid = DownloadPathTemplate.effective(template, isPlaylist = false)
    downloadTemplate.value = valid
    prefs.edit().putString(KEY_DOWNLOAD_TEMPLATE, valid).apply()
}

internal fun AppSettings.setDownloadPlaylistTemplateImpl(template: String) {
    val valid = DownloadPathTemplate.effective(template, isPlaylist = true)
    downloadPlaylistTemplate.value = valid
    prefs.edit().putString(KEY_DOWNLOAD_PLAYLIST_TEMPLATE, valid).apply()
}

internal fun AppSettings.resolveDownloadSaveModeImpl(storedMode: String?, hasLegacyExportKey: Boolean, legacyExportValue: Boolean, folderUri: String?): DownloadSaveMode {
    val parsed = storedMode?.let { raw ->
        runCatching { DownloadSaveMode.valueOf(raw) }.getOrNull()
    }
    val mode = when {
        parsed != null -> parsed
        hasLegacyExportKey -> if (legacyExportValue) DownloadSaveMode.MUSIC else DownloadSaveMode.PRIVATE
        else -> DownloadSaveMode.MUSIC
    }
    return if (mode == DownloadSaveMode.CUSTOM && folderUri.isNullOrBlank()) {
        DownloadSaveMode.MUSIC
    } else {
        mode
    }
}

internal fun AppSettings.setSyncDownloadedPlaylistsImpl(value: Boolean) {
    syncDownloadedPlaylists.value = value
    prefs.edit().putBoolean(KEY_SYNC_DOWNLOADED_PLAYLISTS, value).apply()
}

internal fun AppSettings.setDownloadLikedSongsImpl(value: Boolean) {
    downloadLikedSongs.value = value
    prefs.edit().putBoolean(KEY_DOWNLOAD_LIKED_SONGS, value).apply()
}

internal fun AppSettings.setListenBrainzEnabledImpl(value: Boolean) {
    listenBrainzEnabled.value = value
    prefs.edit().putBoolean(KEY_LISTENBRAINZ_ENABLED, value).apply()
}

internal fun AppSettings.setListenBrainzTokenImpl(value: String) {
    val previous = listenBrainzToken.value
    val trimmed = value.trim()
    listenBrainzToken.value = trimmed
    putSecret(KEY_LISTENBRAINZ_TOKEN, trimmed)
    if (trimmed.isBlank()) {
        setListenBrainzEnabled(false)
        ScrobbleRetry.clearListenBrainz()
    } else {
        if (previous.isNotBlank() && previous != trimmed) {
            ScrobbleRetry.clearListenBrainz()
        }
        setListenBrainzEnabled(true)
    }
}

internal fun AppSettings.setListenBrainzPrimaryArtistOnlyImpl(value: Boolean) {
    listenBrainzPrimaryArtistOnly.value = value
    prefs.edit().putBoolean(KEY_LISTENBRAINZ_PRIMARY_ARTIST_ONLY, value).apply()
}

/** Writes a legacy raw user token through to the encrypted store; pass "" to disconnect. */
internal fun AppSettings.setDiscordTokenImpl(value: String) {
    val tokenChanged = synchronized(discordAuthLock) {
        val nextKind = if (value.isNotEmpty()) DiscordAuthKind.LEGACY_TOKEN else DiscordAuthKind.NONE
        val changed = value != discordToken.value || discordAuthKind.value != nextKind
        discordToken.value = value
        discordAuthKind.value = nextKind
        discordOAuthExpiresAtMs.value = 0L
        discordSessionExpired.value = false
        authStore.clearDiscordOAuth()
        authStore.discordToken = value.ifEmpty { null }
        discordTokenSession.value = DiscordTokenSession(
            token = value,
            epoch = discordReconnectCounter.incrementAndGet(),
            authKind = nextKind,
        )
        changed
    }
    if (tokenChanged) {
        setDiscordAccount("", "", null)
    }
}

/** Saves a fresh official Discord Social SDK OAuth2 session and reconnects the gateway. */
internal fun AppSettings.setDiscordOAuthSessionImpl(accessToken: String, refreshToken: String?, expiresAtMs: Long) {
    val kindChanged = synchronized(discordAuthLock) {
        val prevKind = discordAuthKind.value
        discordToken.value = accessToken
        discordAuthKind.value = DiscordAuthKind.OAUTH
        discordOAuthExpiresAtMs.value = expiresAtMs
        discordSessionExpired.value = false
        authStore.discordToken = null
        authStore.saveDiscordOAuthSession(accessToken, refreshToken, expiresAtMs)
        discordTokenSession.value = DiscordTokenSession(
            token = accessToken,
            epoch = discordReconnectCounter.incrementAndGet(),
            authKind = DiscordAuthKind.OAUTH,
        )
        prevKind != DiscordAuthKind.OAUTH
    }
    if (kindChanged) {
        setDiscordAccount("", "", null)
    }
}

/**
 * Rotates OAuth2 tokens in place during routine background refresh without
 * bumping [discordTokenSession], so an active gateway session is not torn
 * down mid-request. Serialized with [discordAuthLock] so a concurrent
 * disconnect cannot interleave and have OAuth tokens resurrected on disk.
 */
internal fun AppSettings.updateDiscordOAuthTokensInPlaceImpl(accessToken: String, refreshToken: String?, expiresAtMs: Long): Boolean = synchronized(discordAuthLock) {
    if (discordAuthKind.value != DiscordAuthKind.OAUTH) return@synchronized false
    val effectiveRefresh = refreshToken?.takeIf { it.isNotBlank() }
        ?: authStore.discordOAuthRefreshToken
    discordToken.value = accessToken
    discordOAuthExpiresAtMs.value = expiresAtMs
    discordSessionExpired.value = false
    authStore.saveDiscordOAuthSession(accessToken, effectiveRefresh, expiresAtMs)
    true
}

internal fun AppSettings.getDiscordOAuthRefreshTokenImpl(): String? = synchronized(discordAuthLock) {
    if (discordAuthKind.value == DiscordAuthKind.OAUTH) authStore.discordOAuthRefreshToken else null
}

internal fun AppSettings.saveDiscordOAuthPendingImpl(codeVerifier: String, state: String, createdAtMs: Long) {
    authStore.saveDiscordOAuthPending(codeVerifier, state, createdAtMs)
}

internal fun AppSettings.consumeDiscordOAuthPendingIfStateMatchesImpl(returnedState: String, nowMs: Long, ttlMs: Long) = authStore.consumeDiscordOAuthPendingIfStateMatches(returnedState, nowMs, ttlMs)

internal fun AppSettings.clearDiscordOAuthPendingImpl() {
    authStore.clearDiscordOAuthPending()
}

internal fun AppSettings.setDiscordAccountImpl(username: String, name: String, avatar: String?) {
    discordUsername.value = username
    discordName.value = name
    discordAvatar.value = avatar.orEmpty()
    prefs.edit()
        .putString(KEY_DISCORD_USERNAME, username)
        .putString(KEY_DISCORD_NAME, name)
        .putString(KEY_DISCORD_AVATAR, avatar.orEmpty())
        .apply()
}

internal fun AppSettings.setDiscordRpcEnabledImpl(value: Boolean) {
    discordRpcEnabled.value = value
    prefs.edit().putBoolean(KEY_DISCORD_RPC_ENABLED, value).apply()
}

internal fun AppSettings.setDiscordUseDetailsImpl(value: Boolean) {
    discordUseDetails.value = value
    prefs.edit().putBoolean(KEY_DISCORD_USE_DETAILS, value).apply()
}

internal fun AppSettings.setDiscordShowAudioQualityImpl(value: Boolean) {
    discordShowAudioQuality.value = value
    prefs.edit().putBoolean(KEY_DISCORD_SHOW_AUDIO_QUALITY, value).apply()
}

internal fun AppSettings.setDiscordShowOutputDeviceImpl(value: Boolean) {
    discordShowOutputDevice.value = value
    prefs.edit().putBoolean(KEY_DISCORD_SHOW_OUTPUT_DEVICE, value).apply()
}

internal fun AppSettings.setDiscordArtworkSourceImpl(value: String) {
    discordArtworkSource.value = value
    prefs.edit().putString(KEY_DISCORD_ARTWORK_SOURCE, value).apply()
}

internal fun AppSettings.setDiscordAdvancedModeImpl(value: Boolean) {
    discordAdvancedMode.value = value
    prefs.edit().putBoolean(KEY_DISCORD_ADVANCED_MODE, value).apply()
}

internal fun AppSettings.setDiscordStatusImpl(value: String) {
    discordStatus.value = value
    prefs.edit().putString(KEY_DISCORD_STATUS, value).apply()
}

internal fun AppSettings.setDiscordActivityTypeImpl(value: String) {
    discordActivityType.value = value
    prefs.edit().putString(KEY_DISCORD_ACTIVITY_TYPE, value).apply()
}

internal fun AppSettings.setDiscordActivityNameImpl(value: String) {
    discordActivityName.value = value
    prefs.edit().putString(KEY_DISCORD_ACTIVITY_NAME, value).apply()
}

internal fun AppSettings.setDiscordButton1TextImpl(value: String) {
    discordButton1Text.value = value
    prefs.edit().putString(KEY_DISCORD_BUTTON_1_TEXT, value).apply()
}

internal fun AppSettings.setDiscordButton1VisibleImpl(value: Boolean) {
    discordButton1Visible.value = value
    prefs.edit().putBoolean(KEY_DISCORD_BUTTON_1_VISIBLE, value).apply()
}

internal fun AppSettings.setDiscordButton2TextImpl(value: String) {
    discordButton2Text.value = value
    prefs.edit().putString(KEY_DISCORD_BUTTON_2_TEXT, value).apply()
}

internal fun AppSettings.setDiscordButton2VisibleImpl(value: Boolean) {
    discordButton2Visible.value = value
    prefs.edit().putBoolean(KEY_DISCORD_BUTTON_2_VISIBLE, value).apply()
}

internal fun AppSettings.setDiscordInfoDismissedImpl(value: Boolean) {
    discordInfoDismissed.value = value
    prefs.edit().putBoolean(KEY_DISCORD_INFO_DISMISSED, value).apply()
}

internal fun AppSettings.setReplayGenresImpl(value: Boolean) {
    if (replayGenres.value == value) return
    replayGenres.value = value
    prefs.edit().putBoolean(KEY_REPLAY_GENRES, value).apply()
    com.music.bitchord.data.stats.ArtistFacts.onGenresPreferenceChanged(value)
}

internal fun AppSettings.setFilterNonMusicAudioImpl(value: Boolean) {
    filterNonMusicAudio.value = value
    prefs.edit().putBoolean(KEY_FILTER_NON_MUSIC_AUDIO, value).apply()
}

internal fun AppSettings.setLocalMusicSortImpl(value: LocalMusicSort) {
    localMusicSort.value = value
    prefs.edit().putString(KEY_LOCAL_MUSIC_SORT, value.name).apply()
}

internal fun AppSettings.setDownloadedMusicSortImpl(value: LocalMusicSort) {
    downloadedMusicSort.value = value
    prefs.edit().putString(KEY_DOWNLOADED_MUSIC_SORT, value.name).apply()
}

internal fun AppSettings.setLibrarySortImpl(value: LibrarySort) {
    librarySort.value = value
    prefs.edit().putString(KEY_LIBRARY_SORT, value.name).apply()
}

internal fun AppSettings.setLibrarySortForShelfImpl(shelfTitle: String?, value: LibrarySort) {
    val key = shelfTitle?.trim()?.takeIf { it.isNotEmpty() }
    if (key == null) {
        setLibrarySort(value)
        return
    }
    libraryShelfSorts.value = libraryShelfSorts.value + (key to value)
    prefs.edit().putString(
        KEY_LIBRARY_SHELF_SORTS,
        serializeLibraryShelfSorts(libraryShelfSorts.value),
    ).apply()
}

internal fun AppSettings.setDetailSongSortImpl(browseId: String, value: SongSort) {
    detailSongSorts.value = detailSongSorts.value + (browseId to value)
    prefs.edit().putString(
        KEY_DETAIL_SONG_SORTS,
        serializeDetailSongSorts(detailSongSorts.value),
    ).apply()
}

internal fun AppSettings.setLocalMusicViewTypeImpl(value: LibraryViewType) {
    localMusicViewType.value = value
    prefs.edit().putString(KEY_LOCAL_MUSIC_VIEW_TYPE, value.name).apply()
}

internal fun AppSettings.setDownloadedMusicViewTypeImpl(value: LibraryViewType) {
    downloadedMusicViewType.value = value
    prefs.edit().putString(KEY_DOWNLOADED_MUSIC_VIEW_TYPE, value.name).apply()
}

internal fun AppSettings.setLibraryViewTypeImpl(value: LibraryViewType) {
    libraryViewType.value = value
    if (isPrefsInitialized()) {
        prefs.edit().putString(KEY_LIBRARY_VIEW_TYPE, value.name).apply()
    }
}

internal fun AppSettings.setLibraryViewTypeForShelfImpl(shelfTitle: String?, value: LibraryViewType) {
    val key = shelfTitle?.trim()?.takeIf { it.isNotEmpty() }
    if (key == null) {
        setLibraryViewType(value)
        return
    }
    libraryShelfViewTypes.value = libraryShelfViewTypes.value + (key to value)
    if (isPrefsInitialized()) {
        prefs.edit().putString(
            KEY_LIBRARY_SHELF_VIEW_TYPES,
            serializeLibraryShelfViewTypes(libraryShelfViewTypes.value),
        ).apply()
    }
}

internal fun AppSettings.setArtistShelfViewTypeImpl(value: LibraryViewType) {
    artistShelfViewType.value = value
    if (isPrefsInitialized()) {
        prefs.edit().putString(KEY_ARTIST_SHELF_VIEW_TYPE, value.name).apply()
    }
}

internal fun AppSettings.setLocalMusicFolderUriImpl(value: String) {
    localMusicFolderUri.value = value
    prefs.edit().putString(KEY_LOCAL_MUSIC_FOLDER_URI, value).apply()
}

internal fun AppSettings.setLocalMusicScanModeImpl(value: LocalMusicScanMode) {
    localMusicScanMode.value = value
    if (isPrefsInitialized()) {
        prefs.edit().putString(KEY_LOCAL_MUSIC_SCAN_MODE, value.name).apply()
    }
}

internal fun AppSettings.setLibraryScrollStyleImpl(value: LibraryScrollStyle) {
    libraryScrollStyle.value = value
    if (isPrefsInitialized()) {
        prefs.edit().putString(KEY_LIBRARY_SCROLL_STYLE, value.name).apply()
    }
}

internal fun AppSettings.setLocalMusicLayoutImpl(value: LocalMusicLayout) {
    localMusicLayout.value = value
    if (isPrefsInitialized()) {
        prefs.edit().putString(KEY_LOCAL_MUSIC_LAYOUT, value.name).apply()
    }
}

internal fun AppSettings.setLocalIgnoreArticlesImpl(value: LocalIgnoreArticles) {
    localIgnoreArticles.value = value
    if (isPrefsInitialized()) {
        prefs.edit().putString(KEY_LOCAL_IGNORE_ARTICLES, value.name).apply()
    }
}

internal fun AppSettings.setAppModeImpl(value: AppMode) {
    appMode.value = value
    if (isPrefsInitialized()) {
        prefs.edit().putString(KEY_APP_MODE, value.name).apply()
    }
}

internal fun AppSettings.setLocalMusicRespectNomediaImpl(value: Boolean) {
    localMusicRespectNomedia.value = value
    if (isPrefsInitialized()) {
        prefs.edit().putBoolean(KEY_LOCAL_MUSIC_RESPECT_NOMEDIA, value).apply()
    }
}

/**
 * Toggles whether [tabName] (`LocalFolderTab.name`) is visible in Local Music's menu and tabs.
 * Refuses to hide the final remaining category when [totalCategories] is known.
 */
internal fun AppSettings.setLocalHubCategoryVisibleImpl(tabName: String, visible: Boolean, totalCategories: Int) {
    if (tabName.isBlank()) return
    val current = localHubHiddenCategories.value
    val next = if (visible) {
        current - tabName
    } else {
        val candidate = current + tabName
        if (totalCategories > 0 && candidate.size >= totalCategories) current else candidate
    }
    if (next == current) return
    localHubHiddenCategories.value = next
    if (isPrefsInitialized()) {
        prefs.edit().putStringSet(KEY_LOCAL_HUB_HIDDEN_CATEGORIES, next).apply()
    }
}

internal fun AppSettings.resetLocalHubCategoriesImpl() {
    localHubHiddenCategories.value = emptySet()
    if (isPrefsInitialized()) {
        prefs.edit().remove(KEY_LOCAL_HUB_HIDDEN_CATEGORIES).apply()
    }
}

internal fun AppSettings.setLocalMusicFoldersImpl(folders: List<LocalScanFolder>) {
    val cleaned = folders.distinctBy { "${it.isTreeUri}:${it.id}" }
    localMusicFolders.value = cleaned
    if (isPrefsInitialized()) {
        val encoded = localFoldersJson.encodeToString(ListSerializer(LocalScanFolder.serializer()), cleaned)
        prefs.edit().putString(KEY_LOCAL_MUSIC_FOLDERS, encoded).apply()
    }
}

internal fun AppSettings.setLocalMusicExcludedFoldersImpl(folders: List<LocalScanFolder>) {
    val cleaned = folders.distinctBy { "${it.isTreeUri}:${it.id}" }
    localMusicExcludedFolders.value = cleaned
    if (isPrefsInitialized()) {
        val encoded = localFoldersJson.encodeToString(ListSerializer(LocalScanFolder.serializer()), cleaned)
        prefs.edit().putString(KEY_LOCAL_MUSIC_EXCLUDED_FOLDERS, encoded).apply()
    }
}

internal fun AppSettings.addLocalMusicExcludedFolderImpl(folder: LocalScanFolder) {
    setLocalMusicExcludedFolders(localMusicExcludedFolders.value + folder)
}

internal fun AppSettings.setLocalLegacyScanModeImpl(value: LocalLegacyScanMode) {
    localLegacyScanMode.value = value
    if (isPrefsInitialized()) {
        prefs.edit().putString(KEY_LOCAL_LEGACY_SCAN_MODE, value.name).apply()
    }
}

internal fun AppSettings.setLocalMusicMinDurationSecImpl(seconds: Int) {
    val clamped = normalizeLocalMinDurationSec(seconds)
    localMusicMinDurationSec.value = clamped
    if (isPrefsInitialized()) {
        prefs.edit().putInt(KEY_LOCAL_MUSIC_MIN_DURATION_SEC, clamped).apply()
    }
}

internal fun AppSettings.addIgnoredLocalSongUrisImpl(uris: Collection<String>) {
    val next = localMusicIgnoredUris.value + uris.filter { it.isNotBlank() }
    localMusicIgnoredUris.value = next
    if (isPrefsInitialized()) {
        prefs.edit().putStringSet(KEY_LOCAL_MUSIC_IGNORED_URIS, next).apply()
    }
}

internal fun AppSettings.removeIgnoredLocalSongUriImpl(uri: String) {
    val next = localMusicIgnoredUris.value - uri
    localMusicIgnoredUris.value = next
    if (isPrefsInitialized()) {
        prefs.edit().putStringSet(KEY_LOCAL_MUSIC_IGNORED_URIS, next).apply()
    }
}

internal fun AppSettings.clearIgnoredLocalSongUrisImpl() {
    localMusicIgnoredUris.value = emptySet()
    if (isPrefsInitialized()) {
        prefs.edit().remove(KEY_LOCAL_MUSIC_IGNORED_URIS).apply()
    }
}

internal fun AppSettings.setLocalTagOverrideImpl(uri: String, override: LocalTagOverride) {
    if (uri.isBlank()) return
    val next = localMusicTagOverrides.value + (uri to override)
    localMusicTagOverrides.value = next
    if (isPrefsInitialized()) {
        val encoded = localFoldersJson.encodeToString(
            MapSerializer(String.serializer(), LocalTagOverride.serializer()),
            next,
        )
        prefs.edit().putString(KEY_LOCAL_MUSIC_TAG_OVERRIDES, encoded).apply()
    }
}

internal fun AppSettings.removeLocalTagOverridesImpl(uris: Collection<String>) {
    if (uris.isEmpty()) return
    val next = localMusicTagOverrides.value - uris.toSet()
    localMusicTagOverrides.value = next
    if (isPrefsInitialized()) {
        val encoded = localFoldersJson.encodeToString(
            MapSerializer(String.serializer(), LocalTagOverride.serializer()),
            next,
        )
        prefs.edit().putString(KEY_LOCAL_MUSIC_TAG_OVERRIDES, encoded).apply()
    }
}

internal fun AppSettings.markLocalAllFilesPromptShownImpl() {
    localAllFilesPromptShown.value = true
    if (isPrefsInitialized()) {
        prefs.edit().putBoolean(KEY_LOCAL_ALL_FILES_PROMPT_SHOWN, true).apply()
    }
}

internal fun AppSettings.setLocalCheckDuplicatesOnScanImpl(value: Boolean) {
    localCheckDuplicatesOnScan.value = value
    if (isPrefsInitialized()) {
        prefs.edit().putBoolean(KEY_LOCAL_CHECK_DUPLICATES_ON_SCAN, value).apply()
    }
}

internal fun AppSettings.dismissLocalDuplicateSignaturesImpl(signatures: Collection<String>) {
    val clean = signatures.filter { it.isNotBlank() }
    if (clean.isEmpty()) return
    val next = localDismissedDuplicateSignatures.value + clean
    localDismissedDuplicateSignatures.value = next
    if (isPrefsInitialized()) {
        prefs.edit().putStringSet(KEY_LOCAL_DISMISSED_DUPLICATE_SIGNATURES, next).apply()
    }
}

internal fun AppSettings.readTagOverrides(): Map<String, LocalTagOverride> {
    val raw = prefs.getString(KEY_LOCAL_MUSIC_TAG_OVERRIDES, null).orEmpty()
    if (raw.isBlank()) return emptyMap()
    return runCatching {
        localFoldersJson.decodeFromString(
            MapSerializer(String.serializer(), LocalTagOverride.serializer()),
            raw,
        )
    }.getOrDefault(emptyMap())
}

/** Resets Local Music scan configuration back to the first-time opt-in screen. */
internal fun AppSettings.resetLocalMusicConfigImpl() {
    localMusicScanMode.value = LocalMusicScanMode.NOT_CONFIGURED
    localMusicFolders.value = emptyList()
    localMusicExcludedFolders.value = emptyList()
    localMusicFolderUri.value = ""
    localMusicIgnoredUris.value = emptySet()
    localMusicTagOverrides.value = emptyMap()
    localDismissedDuplicateSignatures.value = emptySet()
    if (isPrefsInitialized()) {
        prefs.edit()
            .putString(KEY_LOCAL_MUSIC_SCAN_MODE, LocalMusicScanMode.NOT_CONFIGURED.name)
            .remove(KEY_LOCAL_MUSIC_FOLDERS)
            .remove(KEY_LOCAL_MUSIC_EXCLUDED_FOLDERS)
            .remove(KEY_LOCAL_MUSIC_IGNORED_URIS)
            .remove(KEY_LOCAL_MUSIC_TAG_OVERRIDES)
            .remove(KEY_LOCAL_DISMISSED_DUPLICATE_SIGNATURES)
            .putString(KEY_LOCAL_MUSIC_FOLDER_URI, "")
            .apply()
    }
}

internal fun AppSettings.normalizeLocalMinDurationSecImpl(seconds: Int): Int {
    val clamped = seconds.coerceIn(0, MAX_LOCAL_MIN_DURATION_SEC)
    return ((clamped + LOCAL_MIN_DURATION_STEP_SEC / 2) / LOCAL_MIN_DURATION_STEP_SEC) * LOCAL_MIN_DURATION_STEP_SEC
}

internal fun AppSettings.readScanFolders(key: String): List<LocalScanFolder> {
    val raw = prefs.getString(key, null).orEmpty()
    if (raw.isBlank()) return emptyList()
    return runCatching {
        localFoldersJson.decodeFromString(ListSerializer(LocalScanFolder.serializer()), raw)
    }.getOrDefault(emptyList())
}

internal fun AppSettings.setWebDavUrlImpl(value: String) {
    val normalized = value.trim().trimEnd('/')
    webdavUrl.value = normalized
    prefs.edit().putString(KEY_WEBDAV_URL, normalized).apply()
    publishWebDavAuth()
}

internal fun AppSettings.setWebDavUsernameImpl(value: String) {
    val normalized = value.trim()
    webdavUsername.value = normalized
    prefs.edit().putString(KEY_WEBDAV_USERNAME, normalized).apply()
    publishWebDavAuth()
}

/** Writes through to the encrypted store; pass "" to forget. */
internal fun AppSettings.setWebDavPasswordImpl(value: String) {
    webdavPassword.value = value
    authStore.webdavPassword = value.ifEmpty { null }
    publishWebDavAuth()
}

internal fun AppSettings.clearWebDavImpl() {
    setWebDavUrl("")
    setWebDavUsername("")
    setWebDavPassword("")
}

internal fun AppSettings.setSmbHostImpl(value: String) {
    val normalized = value.trim()
    smbHost.value = normalized
    prefs.edit().putString(KEY_SMB_HOST, normalized).apply()
    publishSmbAuth()
}

internal fun AppSettings.setSmbShareImpl(value: String) {
    val normalized = value.trim().trim('/')
    smbShare.value = normalized
    prefs.edit().putString(KEY_SMB_SHARE, normalized).apply()
    publishSmbAuth()
}

internal fun AppSettings.setSmbBasePathImpl(value: String) {
    val normalized = value.trim().trim('/')
    smbBasePath.value = normalized
    prefs.edit().putString(KEY_SMB_BASE_PATH, normalized).apply()
    publishSmbAuth()
}

internal fun AppSettings.setSmbUsernameImpl(value: String) {
    val normalized = value.trim()
    smbUsername.value = normalized
    prefs.edit().putString(KEY_SMB_USERNAME, normalized).apply()
    publishSmbAuth()
}

/** Writes through to the encrypted store; pass "" to forget. */
internal fun AppSettings.setSmbPasswordImpl(value: String) {
    smbPassword.value = value
    authStore.smbPassword = value.ifEmpty { null }
    publishSmbAuth()
}

internal fun AppSettings.clearSmbImpl() {
    setSmbHost("")
    setSmbShare("")
    setSmbBasePath("")
    setSmbUsername("")
    setSmbPassword("")
}

internal fun AppSettings.publishSmbAuth() {
    if (!isPrefsInitialized() || !isAuthStoreInitialized()) return
    com.music.bitchord.data.smb.SmbAuth.update(
        smbHost.value,
        smbShare.value,
        smbBasePath.value,
        smbUsername.value,
        smbPassword.value,
    )
}

internal fun AppSettings.publishWebDavAuth() {
    if (!isPrefsInitialized() || !isAuthStoreInitialized()) return
    com.music.bitchord.data.webdav.WebDavAuth.update(
        webdavUrl.value,
        webdavUsername.value,
        webdavPassword.value,
    )
}

internal fun AppSettings.saveJellyfinSessionImpl(url: String, username: String, userId: String, token: String) {
    val normalizedUrl = url.trim().trimEnd('/')
    val cleanUser = username.trim()
    val cleanUserId = userId.trim()
    jellyfinUrl.value = normalizedUrl
    jellyfinUsername.value = cleanUser
    jellyfinUserId.value = cleanUserId
    jellyfinToken.value = token
    prefs.edit()
        .putString(KEY_JELLYFIN_URL, normalizedUrl)
        .putString(KEY_JELLYFIN_USERNAME, cleanUser)
        .putString(KEY_JELLYFIN_USER_ID, cleanUserId)
        .apply()
    authStore.jellyfinToken = token.ifEmpty { null }
    authStore.jellyfinTokenOrigin = com.music.bitchord.data.jellyfin.JellyfinConfig
        .originOf(normalizedUrl)
    publishJellyfinAuth()
}

internal fun AppSettings.clearJellyfinImpl() {
    jellyfinUrl.value = ""
    jellyfinUsername.value = ""
    jellyfinUserId.value = ""
    jellyfinToken.value = ""
    prefs.edit()
        .remove(KEY_JELLYFIN_URL)
        .remove(KEY_JELLYFIN_USERNAME)
        .remove(KEY_JELLYFIN_USER_ID)
        .apply()
    authStore.jellyfinToken = null
    authStore.jellyfinTokenOrigin = null
    publishJellyfinAuth()
}

internal fun AppSettings.publishJellyfinAuth() {
    if (!isPrefsInitialized() || !isAuthStoreInitialized()) return
    com.music.bitchord.data.jellyfin.JellyfinAuth.updateFromUrl(
        jellyfinUrl.value,
        jellyfinToken.value,
        jellyfinUserId.value,
    )
}

internal fun AppSettings.saveSubsonicSessionImpl(url: String, username: String, password: String) {
    val normalizedUrl = com.music.bitchord.data.subsonic.SubsonicConfig.normalizeUrl(url)
    val cleanUser = username.trim()
    subsonicUrl.value = normalizedUrl
    subsonicUsername.value = cleanUser
    subsonicPassword.value = password
    prefs.edit()
        .putString(KEY_SUBSONIC_URL, normalizedUrl)
        .putString(KEY_SUBSONIC_USERNAME, cleanUser)
        .apply()
    authStore.subsonicPassword = password.ifEmpty { null }
    authStore.subsonicOrigin = com.music.bitchord.data.subsonic.SubsonicConfig
        .originOf(normalizedUrl)
    publishSubsonicAuth()
}

internal fun AppSettings.clearSubsonicImpl() {
    subsonicUrl.value = ""
    subsonicUsername.value = ""
    subsonicPassword.value = ""
    prefs.edit()
        .remove(KEY_SUBSONIC_URL)
        .remove(KEY_SUBSONIC_USERNAME)
        .apply()
    authStore.subsonicPassword = null
    authStore.subsonicOrigin = null
    publishSubsonicAuth()
}

internal fun AppSettings.publishSubsonicAuth() {
    if (!isPrefsInitialized() || !isAuthStoreInitialized()) return
    com.music.bitchord.data.subsonic.SubsonicAuth.updateSubsonicFromUrl(
        subsonicUrl.value,
        subsonicUsername.value,
        subsonicPassword.value,
    )
}

internal fun AppSettings.readLocalMusicSort(key: String): LocalMusicSort {
    val saved = prefs.getString(key, null)
    return LocalMusicSort.entries.firstOrNull { it.name == saved } ?: LocalMusicSort.TITLE_ASC
}

internal fun AppSettings.readLibraryViewType(
    key: String,
    default: LibraryViewType = LibraryViewType.LIST,
): LibraryViewType =
    prefs.getString(key, null)
        ?.let { saved -> LibraryViewType.entries.firstOrNull { it.name == saved } }
        ?: default

/**
 * Pins or unpins [browseId], returning whether it is pinned afterwards.
 *
 * Pinning past [MAX_PINNED_PLAYLISTS] is refused rather than evicting the
 * oldest pin: a silent swap would mean a playlist someone pinned on purpose
 * disappears from the row without them ever having touched it, the moment
 * they pin a sixth. Unpinning always succeeds.
 */
internal fun AppSettings.togglePinnedPlaylistImpl(browseId: String): Boolean {
    val current = pinnedPlaylists.value
    val updated = when {
        browseId in current -> current - browseId
        current.size >= MAX_PINNED_PLAYLISTS -> return false
        else -> current + browseId
    }
    pinnedPlaylists.value = updated
    prefs.edit().putString(KEY_PINNED_PLAYLISTS, updated.joinToString(",")).apply()
    return browseId in updated
}

/** Removes [browseId] (and normalized VL / downloaded / local:playlist variants) from [pinnedPlaylists] when deleted or unsaved. */
internal fun AppSettings.unpinPlaylistImpl(browseId: String) {
    val clean = browseId.trim()
    if (clean.isEmpty()) return
    val candidates = buildSet {
        add(clean)
        val stripped = clean
            .removePrefix("local:playlist:")
            .removePrefix("downloaded:")
        if (stripped.isNotEmpty() && stripped != clean) {
            add(stripped)
        }
        if (':' !in stripped && stripped.isNotEmpty()) {
            val raw = stripped.removePrefix("VL")
            val vl = "VL$raw"
            add(raw)
            add(vl)
            add("local:playlist:$raw")
            add("local:playlist:$vl")
            add("downloaded:$raw")
            add("downloaded:$vl")
        }
    }
    val current = pinnedPlaylists.value
    val updated = current.filterNot { it in candidates }
    if (updated.size == current.size) return
    pinnedPlaylists.value = updated
    prefs.edit().putString(KEY_PINNED_PLAYLISTS, updated.joinToString(",")).apply()
}

internal fun AppSettings.serializeLibraryShelfSortsImpl(map: Map<String, LibrarySort>): String =
    Json.encodeToString(
        MapSerializer(String.serializer(), String.serializer()),
        map.mapValues { (_, sort) -> sort.name },
    )

internal fun AppSettings.parseLibraryShelfSortsImpl(raw: String?): Map<String, LibrarySort> {
    if (raw.isNullOrBlank()) return emptyMap()
    val decoded = runCatching {
        Json.decodeFromString(
            MapSerializer(String.serializer(), String.serializer()),
            raw.trim(),
        )
    }.getOrNull() ?: return emptyMap()
    return decoded.mapNotNull { (title, name) ->
        val sort = LibrarySort.entries.firstOrNull { it.name == name }
        if (title.isBlank() || sort == null) null else title to sort
    }.toMap()
}

internal fun AppSettings.serializeLibraryShelfViewTypesImpl(map: Map<String, LibraryViewType>): String =
    Json.encodeToString(
        MapSerializer(String.serializer(), String.serializer()),
        map.mapValues { (_, viewType) -> viewType.name },
    )

internal fun AppSettings.parseLibraryShelfViewTypesImpl(raw: String?): Map<String, LibraryViewType> {
    if (raw.isNullOrBlank()) return emptyMap()
    val decoded = runCatching {
        Json.decodeFromString(
            MapSerializer(String.serializer(), String.serializer()),
            raw.trim(),
        )
    }.getOrNull() ?: return emptyMap()
    return decoded.mapNotNull { (title, name) ->
        val viewType = LibraryViewType.entries.firstOrNull { it.name == name }
        if (title.isBlank() || viewType == null) null else title to viewType
    }.toMap()
}

internal fun AppSettings.readDetailSongSorts(): Map<String, SongSort> =
    parseDetailSongSorts(prefs.getString(KEY_DETAIL_SONG_SORTS, null))

internal fun AppSettings.serializeDetailSongSortsImpl(map: Map<String, SongSort>): String =
    Json.encodeToString(
        MapSerializer(String.serializer(), String.serializer()),
        map.mapValues { (_, sort) -> sort.name },
    )

internal fun AppSettings.parseDetailSongSortsImpl(raw: String?): Map<String, SongSort> {
    if (raw.isNullOrBlank()) return emptyMap()
    val trimmed = raw.trim()
    if (trimmed.startsWith("{")) {
        val decoded = runCatching {
            Json.decodeFromString(
                MapSerializer(String.serializer(), String.serializer()),
                trimmed,
            )
        }.getOrNull()
        if (decoded != null) {
            return decoded.mapNotNull { (id, name) ->
                val sort = SongSort.entries.firstOrNull { it.name == name }
                if (id.isBlank() || sort == null) null else id to sort
            }.toMap()
        }
    }
    // Legacy comma-separated `id=SORT` fallback.
    return trimmed.split(",")
        .mapNotNull { entry ->
            val eq = entry.lastIndexOf('=')
            if (eq <= 0) return@mapNotNull null
            val id = entry.substring(0, eq)
            val sort = SongSort.entries.firstOrNull { it.name == entry.substring(eq + 1) }
            if (id.isBlank() || sort == null) null else id to sort
        }
        .toMap()
}

internal fun AppSettings.readPinnedPlaylists(): List<String> {
    val stored = prefs.getString(KEY_PINNED_PLAYLISTS, null) ?: return emptyList()
    return stored.split(",").filter { it.isNotBlank() }
}

/**
 * Pins or unpins [song] in [pinnedSpeedDial], returning whether it is pinned
 * afterwards. Persisted as a JSON array of [PinnedSpeedDialTrack] so IDs with
 * commas (SMB/WebDAV/local paths) never corrupt and pinned tiles remain visible
 * and unpinnable even after a backup restore or Recents eviction.
 *
 * Counts only pins visible in the current mode (`localOnly` vs online+local)
 * against [MAX_PINNED_SPEED_DIAL] so hidden online pins never block pinning
 * local tracks in Local Only mode while keeping online pins preserved.
 */
internal fun AppSettings.togglePinnedSpeedDialImpl(song: Song, localOnly: Boolean = false): Boolean {
    val cleanId = song.videoId.trim()
    if (cleanId.isEmpty()) return false
    val current = pinnedSpeedDial.value
    val alreadyPinned = current.any { it.videoId == cleanId }
    val visiblePinCount = if (localOnly) {
        current.count { it.toSong().isDirectFilePlayback }
    } else {
        current.size
    }
    val updated = when {
        alreadyPinned -> current.filterNot { it.videoId == cleanId }
        visiblePinCount >= MAX_PINNED_SPEED_DIAL -> return false
        else -> current + song.toPinnedSpeedDialTrack()
    }
    pinnedSpeedDial.value = updated
    if (isPrefsInitialized()) {
        val encoded = Json.encodeToString(ListSerializer(PinnedSpeedDialTrack.serializer()), updated)
        prefs.edit().putString(KEY_PINNED_SPEED_DIAL, encoded).apply()
    }
    return updated.any { it.videoId == cleanId }
}

internal fun AppSettings.readPinnedSpeedDial(): List<PinnedSpeedDialTrack> {
    val stored = prefs.getString(KEY_PINNED_SPEED_DIAL, null)?.trim()
    if (stored.isNullOrEmpty()) return emptyList()
    return runCatching {
        Json.decodeFromString(ListSerializer(PinnedSpeedDialTrack.serializer()), stored)
            .filter { it.videoId.isNotBlank() }
            .distinctBy { it.videoId }
            .take(MAX_PINNED_SPEED_DIAL * 2)
    }.getOrDefault(emptyList())
}

/**
 * Toggles [artist] in [favoriteLocalArtists], returning whether it is favorited afterwards.
 * Persisted in [AppSettings] so favorites work offline and are included in backups.
 */
internal fun AppSettings.toggleFavoriteLocalArtistImpl(artist: FavoriteLocalArtist): Boolean {
    val current = favoriteLocalArtists.value
    val updated = toggleFavoriteLocalArtistList(current, artist)
    if (updated === current) return current.any { it.browseId == artist.browseId.trim() }
    favoriteLocalArtists.value = updated
    if (isPrefsInitialized()) {
        prefs.edit().putString(KEY_FAVORITE_LOCAL_ARTISTS, serializeFavoriteLocalArtists(updated)).apply()
    }
    return updated.any { it.browseId == artist.browseId.trim() }
}

internal fun AppSettings.isFavoriteLocalArtistImpl(browseId: String): Boolean =
    favoriteLocalArtists.value.any { it.browseId == browseId }

internal fun AppSettings.readFavoriteLocalArtists(): List<FavoriteLocalArtist> =
    parseFavoriteLocalArtists(prefs.getString(KEY_FAVORITE_LOCAL_ARTISTS, null))

/** Forgets the account: token and cached profile. */
internal fun AppSettings.clearDiscordAccountImpl() {
    setDiscordToken("")
    setDiscordAccount("", "", null)
}
