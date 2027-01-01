package com.music.bitchord.data.settings

import com.music.bitchord.ui.extension.ExtensionLayouts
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
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File


internal fun AppSettings.seedFreshInstallPrefs(context: Context) {
    val isCarMode = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) ==
        android.content.res.Configuration.UI_MODE_TYPE_CAR
    val isLowRam = context.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true
    val editor = prefs.edit()
        .putBoolean(KEY_NERD_STATS, true)
        .putBoolean(KEY_AUTO_ROMANIZE_LYRICS, true)
        .putString(KEY_LOCAL_MUSIC_SCAN_MODE, LocalMusicScanMode.NOT_CONFIGURED.name)
        .putInt(KEY_LOCAL_MUSIC_MIN_DURATION_SEC, DEFAULT_LOCAL_MIN_DURATION_SEC)
        .putBoolean(KEY_LOCAL_MUSIC_RESPECT_NOMEDIA, true)
    if (shouldDefaultToLightBlur(
            isCarMode = isCarMode,
            isLowRam = isLowRam,
            isConstrainedDevice = com.music.bitchord.BitChordApplication.isConstrainedDevice,
            isDedicatedDap = com.music.bitchord.playback.audio.bitperfect.route.DeviceProfiles.isDedicatedDap(),
        )
    ) {
        editor.putBoolean(KEY_REDUCE_BLUR, true)
        editor.putBoolean(KEY_GLASS_PERFORMANCE, true)
    }
    editor.apply()
}

internal fun AppSettings.readAll() {
    migrateSingleQuality()
    audioQualityWifi.value = readQuality(KEY_QUALITY_WIFI)
    audioQualityCellular.value = readQuality(KEY_QUALITY_CELLULAR)
    upgradeLengthSlackSeconds.value = prefs.getInt(
        KEY_UPGRADE_LENGTH_SLACK_SECONDS,
        DEFAULT_UPGRADE_LENGTH_SLACK_SECONDS,
    ).coerceIn(MIN_UPGRADE_LENGTH_SLACK_SECONDS, MAX_UPGRADE_LENGTH_SLACK_SECONDS)
    migrateDownloadQuality()
    downloadQuality.value = readDownloadQuality()
    wifiOnlyDownloads.value = prefs.getBoolean(KEY_WIFI_ONLY_DOWNLOADS, true)
    val folderUri = prefs.getString(KEY_DOWNLOAD_FOLDER_URI, null)?.takeIf { it.isNotBlank() }
    downloadFolderUri.value = folderUri
    val resolvedMode = resolveDownloadSaveMode(
        storedMode = prefs.getString(KEY_DOWNLOAD_SAVE_MODE, null),
        hasLegacyExportKey = prefs.contains(KEY_EXPORT_DOWNLOADS),
        legacyExportValue = prefs.getBoolean(KEY_EXPORT_DOWNLOADS, false),
        folderUri = folderUri,
    )
    downloadSaveMode.value = resolvedMode
    exportDownloads.value = resolvedMode != DownloadSaveMode.PRIVATE
    downloadTemplate.value = DownloadPathTemplate.effective(
        prefs.getString(KEY_DOWNLOAD_TEMPLATE, null),
        isPlaylist = false,
    )
    downloadPlaylistTemplate.value = DownloadPathTemplate.effective(
        prefs.getString(KEY_DOWNLOAD_PLAYLIST_TEMPLATE, null),
        isPlaylist = true,
    )
    syncDownloadedPlaylists.value = prefs.getBoolean(KEY_SYNC_DOWNLOADED_PLAYLISTS, false)
    downloadLikedSongs.value = prefs.getBoolean(KEY_DOWNLOAD_LIKED_SONGS, false)
    crossfadeSeconds.value = prefs.getInt(KEY_CROSSFADE, 0)
    playbackFadeMs.value = sanitizePlaybackFadeMs(prefs.getInt(KEY_PLAYBACK_FADE_MS, 0))
    smartFadeEnabled.value = prefs.getBoolean(KEY_SMART_FADE, false)
    _autoMixArtwork.value = AutoMixArtworkPreferences(
        artTransition = prefs.getBoolean(KEY_AUTOMIX_ART_TRANSITION, false),
        miniPlayerTransition = prefs.getBoolean(KEY_AUTOMIX_MINI_ART_TRANSITION, false),
    )
    sleepTimerFadeOut.value = prefs.getBoolean(KEY_SLEEP_TIMER_FADE_OUT, true)
    automixPerformanceMode.value = runCatching {
        AutomixPerformanceMode.valueOf(
            prefs.getString(KEY_AUTOMIX_PERFORMANCE_MODE, null) ?: AutomixPerformanceMode.BALANCED.name,
        )
    }.getOrDefault(AutomixPerformanceMode.BALANCED)
    automixStylePreset.value = runCatching {
        AutomixStylePreset.valueOf(
            prefs.getString(KEY_AUTOMIX_STYLE_PRESET, null) ?: AutomixStylePreset.AUTO.name,
        )
    }.getOrDefault(AutomixStylePreset.AUTO)
    automixLoudnessMatch.value = prefs.getBoolean(KEY_AUTOMIX_LOUDNESS_MATCH, true)
    automixHarmonicAware.value = prefs.getBoolean(KEY_AUTOMIX_HARMONIC_AWARE, true)
    automixLiveBadge.value = prefs.getBoolean(KEY_AUTOMIX_LIVE_BADGE, true)
    automixSmartQueueOrder.value = prefs.getBoolean(KEY_AUTOMIX_SMART_QUEUE_ORDER, false)
    skipSilence.value = prefs.getBoolean(KEY_SKIP_SILENCE, false)
    outputPcmMode.value = runCatching {
        OutputPcmMode.valueOf(
            prefs.getString(KEY_OUTPUT_PCM_MODE, OutputPcmMode.AUTO.name)
                ?: OutputPcmMode.AUTO.name,
        )
    }.getOrDefault(OutputPcmMode.AUTO)
    bitPerfectMode.value = compatibleBitPerfectMode(runCatching {
        BitPerfectMode.valueOf(prefs.getString(KEY_BIT_PERFECT_MODE, null) ?: defaultBitPerfectMode().name)
    }.getOrDefault(defaultBitPerfectMode()))
    usbBitPerfectDriver.value = bitPerfectMode.value.takeIf { it != BitPerfectMode.OFF }
        ?: compatibleBitPerfectMode(runCatching {
            BitPerfectMode.valueOf(prefs.getString(KEY_LAST_USB_DRIVER, null) ?: defaultBitPerfectMode().name)
        }.getOrDefault(defaultBitPerfectMode()))
    wiredHiResDriver.value = runCatching {
        WiredHiResDriver.valueOf(prefs.getString(KEY_WIRED_HIRES_DRIVER, null) ?: WiredHiResDriver.AUTO.name)
    }.getOrDefault(WiredHiResDriver.AUTO)
    builtInDacMode.value = runCatching {
        BuiltInDacMode.valueOf(prefs.getString(KEY_BUILT_IN_DAC_MODE, null) ?: BuiltInDacMode.AUTO.name)
    }.getOrDefault(BuiltInDacMode.AUTO)
    usbSoftwareVolume.value = prefs.getBoolean("usb_software_volume", false)
    usbAllowFixedVolume.value = prefs.getBoolean(KEY_USB_ALLOW_FIXED_VOLUME, false)
    convertForLimitedDac.value = prefs.getBoolean(KEY_CONVERT_FOR_LIMITED_DAC, true)
    usbDsdMode.value = runCatching {
        UsbDsdMode.valueOf(prefs.getString(KEY_USB_DSD_MODE, null) ?: UsbDsdMode.AUTO.name)
    }.getOrDefault(UsbDsdMode.AUTO)
    usbCompatibilityMode.value = runCatching {
        UsbCompatibilityMode.valueOf(
            prefs.getString(KEY_USB_COMPATIBILITY_MODE, null) ?: UsbCompatibilityMode.STANDARD.name,
        )
    }.getOrDefault(UsbCompatibilityMode.STANDARD)
    usbStrictClockVerification.value = prefs.getBoolean(KEY_USB_STRICT_CLOCK_VERIFICATION, false)
    usbBufferProfile.value = runCatching {
        UsbBufferProfile.valueOf(
            prefs.getString(KEY_USB_BUFFER_PROFILE, null) ?: UsbBufferProfile.BALANCED.name,
        )
    }.getOrDefault(UsbBufferProfile.BALANCED)
    loudnessNormalization.value = prefs.getBoolean(KEY_LOUDNESS_NORMALIZATION, false)
    loudnessOffOnSpeaker.value = prefs.getBoolean(KEY_LOUDNESS_OFF_ON_SPEAKER, true)
    replayGainMode.value = prefs.getString(KEY_REPLAYGAIN_MODE, null)
        ?.let { raw -> ReplayGainMode.entries.firstOrNull { it.name == raw } }
        ?: ReplayGainMode.OFF
    replayGainPreampDb.value = prefs.getFloat(KEY_REPLAYGAIN_PREAMP_DB, 0f).coerceIn(-6f, 6f)
    replayGainPreventClipping.value = prefs.getBoolean(KEY_REPLAYGAIN_PREVENT_CLIPPING, true)
    if (!prefs.getBoolean(KEY_ATMOS_FOLDED_MIGRATED, false)) {
        val legacyForcedAtmos = prefs.getBoolean(KEY_FORCE_DOLBY_ATMOS, false)
        dolbyAtmos.value = when {
            legacyForcedAtmos -> true
            bitPerfectMode.value != BitPerfectMode.OFF -> false
            else -> prefs.getBoolean(KEY_DOLBY_ATMOS, false)
        }
        prefs.edit()
            .putBoolean(KEY_DOLBY_ATMOS, dolbyAtmos.value)
            .putBoolean(KEY_ATMOS_FOLDED_MIGRATED, true)
            .remove(KEY_FORCE_DOLBY_ATMOS)
            .apply()
    } else {
        dolbyAtmos.value = prefs.getBoolean(KEY_DOLBY_ATMOS, false)
    }
    val savedDirectSource = if (prefs.contains(KEY_DIRECT_SOURCE_STREAM)) {
        prefs.getBoolean(KEY_DIRECT_SOURCE_STREAM, true)
    } else {
        null
    }
    val savedSeamlessUpgrade = prefs.getBoolean(KEY_SEAMLESS_QUALITY_UPGRADE, false)
    val (resolvedDirect, resolvedSeamless) = resolveDirectSourceAndSeamless(savedDirectSource, savedSeamlessUpgrade)
    directSourceStream.value = resolvedDirect
    seamlessQualityUpgrade.value = resolvedSeamless
    if (savedSeamlessUpgrade && resolvedDirect) {
        prefs.edit().putBoolean(KEY_SEAMLESS_QUALITY_UPGRADE, false).apply()
    }
    spatialAudio.value = prefs.getBoolean(KEY_SPATIAL_AUDIO, false)
    equalizerEnabled.value = prefs.getBoolean(KEY_EQ_ENABLED, false)
    equalizerMode.value = runCatching {
        EqualizerMode.valueOf(prefs.getString(KEY_EQ_MODE, null) ?: EqualizerMode.DYNAMIC.name)
    }.getOrDefault(EqualizerMode.DYNAMIC)
    equalizerToneX.value = prefs.getInt(KEY_EQ_TONE_X, 0).coerceIn(-EqLayout.TONE_STEPS, EqLayout.TONE_STEPS)
    equalizerToneY.value = prefs.getInt(KEY_EQ_TONE_Y, 0).coerceIn(-EqLayout.TONE_STEPS, EqLayout.TONE_STEPS)
    equalizerFocused.value = prefs.getBoolean(KEY_EQ_FOCUSED, false)
    equalizerBalance.value = prefs.getFloat(KEY_EQ_BALANCE, 0f).coerceIn(-1f, 1f)
    equalizerBands.value = readEqualizerBands()
    equalizerPreampDb.value = prefs.getFloat(KEY_EQ_PREAMP_DB, 0f)
        .coerceIn(-EqLayout.PREAMP_RANGE_DB, EqLayout.PREAMP_RANGE_DB)
    equalizerAutoPreamp.value = prefs.getBoolean(KEY_EQ_AUTO_PREAMP, true)
    equalizerLimiter.value = prefs.getBoolean(KEY_EQ_LIMITER, true)
    equalizerCustomPresets.value = readCustomEqualizerPresets()
    equalizerPeqProfiles.value = readPeqProfiles()
    equalizerAutoSwitchByDevice.value = prefs.getBoolean(KEY_EQ_AUTO_SWITCH_BY_DEVICE, true)
    val validPeqIds = equalizerPeqProfiles.value.mapTo(HashSet()) { it.id }
    val restoredBindings = DeviceEqProfiles.pruneDanglingBindings(
        DeviceEqProfiles.parseBindingsJson(prefs.getString(KEY_EQ_DEVICE_PROFILES, null)),
        validPeqIds,
    )
    equalizerDeviceProfiles.value = restoredBindings
    val hasSavedPeqKey = prefs.contains(KEY_EQ_ACTIVE_PEQ_ID)
    val savedPeqId = prefs.getString(KEY_EQ_ACTIVE_PEQ_ID, null)?.takeIf { it.isNotBlank() }
    equalizerActivePeqId.value = savedPeqId?.takeIf { id -> id in validPeqIds }
        ?: if (!hasSavedPeqKey && restoredBindings.isEmpty()) equalizerPeqProfiles.value.firstOrNull()?.id else null
    equalizerPreset.value = EqualizerPreset.matching(equalizerBands.value)
    playbackSpeed.value = com.music.bitchord.playback.PlaybackTuning.clampSpeed(prefs.getFloat(KEY_SPEED, 1.0f))
    playbackPitchSemitones.value = com.music.bitchord.playback.PlaybackTuning.clampSemitones(
        prefs.getFloat(KEY_PITCH_SEMITONES, 0f),
    )
    val savedTuning = prefs.getString(KEY_CONCERT_TUNING, null)
    concertTuning.value = if (savedTuning != null) {
        runCatching { com.music.bitchord.playback.ConcertTuning.valueOf(savedTuning) }
            .getOrDefault(com.music.bitchord.playback.ConcertTuning.STANDARD_440)
    } else if (prefs.getBoolean(KEY_TUNING_432HZ, false)) {
        com.music.bitchord.playback.ConcertTuning.A4_432
    } else {
        com.music.bitchord.playback.ConcertTuning.STANDARD_440
    }
    themeMode.value = runCatching {
        ThemeMode.valueOf(prefs.getString(KEY_THEME, null) ?: "DARK")
    }.getOrDefault(ThemeMode.DARK)
    accentStyle.value = AccentStyle.fromStored(prefs.getString(KEY_ACCENT_STYLE, null))
    appBackdropStyle.value = AppBackdropStyle.fromStored(prefs.getString(KEY_APP_BACKDROP_STYLE, null))
    appFont.value = runCatching {
        AppFont.valueOf(prefs.getString(KEY_APP_FONT, null) ?: AppFont.DEFAULT.name)
    }.getOrDefault(AppFont.DEFAULT)
    autoplay.value = prefs.getBoolean(KEY_AUTOPLAY, true)
    filterAiMusic.value = prefs.getBoolean(KEY_FILTER_AI_MUSIC, false)
    aiFilterAllowlist.value = prefs.getStringSet(KEY_AI_FILTER_ALLOWLIST, emptySet()).orEmpty().toSet()
    com.music.bitchord.data.aifilter.AiMusicFilter.setAllowlist(aiFilterAllowlist.value)
    com.music.bitchord.data.aifilter.AiMusicFilter.setEnabled(filterAiMusic.value)
    autoplayMode.value = runCatching {
        com.music.bitchord.data.model.AutoplayMode.valueOf(
            prefs.getString("autoplay_mode", null) ?: com.music.bitchord.data.model.AutoplayMode.FAMILIAR.name,
        )
    }.getOrDefault(com.music.bitchord.data.model.AutoplayMode.FAMILIAR)
    shuffleEnabled.value = prefs.getBoolean(KEY_SHUFFLE_ENABLED, false)
    playResetsShuffle.value = prefs.getBoolean(KEY_PLAY_RESETS_SHUFFLE, false)
    continueNextAlbum.value = prefs.getBoolean(KEY_CONTINUE_NEXT_ALBUM, false)
    repeatMode.value = prefs.getInt(KEY_REPEAT_MODE, Player.REPEAT_MODE_OFF)
    showNerdStats.value = prefs.getBoolean(KEY_NERD_STATS, false)
    showBestPart.value = prefs.getBoolean(KEY_BEST_PART, false)
    showListenTogetherButton.value = prefs.getBoolean(KEY_LISTEN_TOGETHER_BUTTON, false)
    reduceAnimation.value = prefs.getBoolean(KEY_REDUCE_ANIMATION, false)
    keepScreenOn.value = runCatching {
        KeepScreenOnMode.valueOf(prefs.getString(KEY_KEEP_SCREEN_ON, null) ?: KeepScreenOnMode.OFF.name)
    }.getOrDefault(KeepScreenOnMode.OFF)
    onboardingComplete.value = prefs.getBoolean(KEY_ONBOARDING_COMPLETE, false)
    highPerformanceMode.value = prefs.getBoolean(KEY_HIGH_PERFORMANCE_MODE, false)
    performanceRefreshRate.value = normalizePerformanceRefreshRate(
        prefs.getInt(KEY_PERFORMANCE_REFRESH_RATE, DEFAULT_PERFORMANCE_REFRESH_RATE),
    )
    stopOnTaskRemoved.value = prefs.getBoolean(KEY_STOP_ON_TASK_REMOVED, true)
    playAlongsideOtherApps.value = prefs.getBoolean(KEY_PLAY_ALONGSIDE_OTHER_APPS, false)
    seekIncrementSeconds.value = prefs.getInt(KEY_SEEK_INCREMENT_SECONDS, DEFAULT_SEEK_INCREMENT_SECONDS)
        .coerceIn(MIN_SEEK_INCREMENT_SECONDS, MAX_SEEK_INCREMENT_SECONDS)
    doubleTapArtworkToSeek.value = prefs.getBoolean(KEY_DOUBLE_TAP_ARTWORK_TO_SEEK, true)
    hideVolumeBar.value = prefs.getBoolean(KEY_HIDE_VOLUME_BAR, false)
    hideVinylVolumeBar.value = prefs.getBoolean(KEY_HIDE_VINYL_VOLUME_BAR, false)
    hidePosterVolumeBar.value = prefs.getBoolean(KEY_HIDE_POSTER_VOLUME_BAR, false)
    hideTapeDeckVolumeBar.value = prefs.getBoolean(KEY_HIDE_TAPE_DECK_VOLUME_BAR, false)
    hideSpeakerVolumeBar.value = prefs.getBoolean(KEY_HIDE_SPEAKER_VOLUME_BAR, false)
    posterVisualizer.value = prefs.getBoolean(KEY_POSTER_VISUALIZER, false)
    posterInteractiveLyrics.value = prefs.getBoolean(KEY_POSTER_INTERACTIVE_LYRICS, true)
    posterWordZoom.value = prefs.getBoolean(KEY_POSTER_WORD_ZOOM, true)
    posterAnimatedArtwork.value = prefs.getBoolean(KEY_POSTER_ANIMATED_ARTWORK, true)
    vinylLandscapeFullDisc.value = prefs.getBoolean(KEY_VINYL_LANDSCAPE_FULL_DISC, false)
    tapeDeckWholeReels.value = prefs.getBoolean(KEY_TAPE_DECK_WHOLE_REELS, true)
    tapeDeckReelsLevel.value = prefs.getBoolean(KEY_TAPE_DECK_REELS_LEVEL, false)
    perSongLyricsOffsets.value = parsePerSongOffsets(prefs.getString(KEY_PER_SONG_LYRICS_OFFSETS, null))
    hideStatusBarInPlayer.value = prefs.getBoolean(KEY_HIDE_STATUS_BAR_IN_PLAYER, false)
    hideSongStatus.value = prefs.getBoolean(KEY_HIDE_SONG_STATUS, false)
    hideLyricsPreview.value = prefs.getBoolean(KEY_HIDE_LYRICS_PREVIEW, false)
    lyricsCardLogo.value = prefs.getBoolean(KEY_LYRICS_CARD_LOGO, true)
    showQueueHistory.value = prefs.getBoolean(KEY_SHOW_QUEUE_HISTORY, false)
    swipeToPlayNext.value = prefs.getBoolean(KEY_SWIPE_TO_PLAY_NEXT, false)
    dontRepeatSuggestions.value = prefs.getBoolean(KEY_DONT_REPEAT_SUGGESTIONS, false)
    preferMusicOnly.value = prefs.getBoolean(KEY_PREFER_MUSIC_ONLY, false)
    hideRecents.value = prefs.getBoolean(KEY_HIDE_RECENTS, false)
    hideHomeVideos.value = prefs.getBoolean(KEY_HIDE_HOME_VIDEOS, false)
    hideTopPicks.value = prefs.getBoolean(KEY_HIDE_TOP_PICKS, false)
    hideHomeMoods.value = prefs.getBoolean(KEY_HIDE_HOME_MOODS, false)
    homeSectionOverrides.value = mapOf(
        "carousel" to !hideTopPicks.value,
        "recents" to !hideRecents.value,
        "moods" to !hideHomeMoods.value,
    ) + prefs.getStringSet("home_section_overrides", emptySet()).orEmpty()
        .associate { it.drop(1) to it.startsWith("+") }
    homeSectionOrder.value = com.music.bitchord.data.model.HomeSections.normalizeOrder(
        prefs.getString(KEY_HOME_SECTION_ORDER, null)
            ?.split(',')
            ?.map(String::trim)
            ?.filter(String::isNotEmpty)
            .orEmpty(),
    )
    homeShelfCatalog.value = runCatching {
        val catalogKey = "home_shelf_category_catalog"
        val legacy = !prefs.contains(catalogKey)
        val json = org.json.JSONObject(
            prefs.getString(if (legacy) "home_shelf_catalog" else catalogKey, "{}").orEmpty(),
        )
        json.keys().asSequence().associateWith { json.getString(it) }
    }.getOrDefault(emptyMap())
    val rawCatalog = homeShelfCatalog.value
    val prunedCatalog = rawCatalog.filter { (key, title) ->
        com.music.bitchord.data.model.HomeSections.isDynamicFeedKey(key) &&
            !com.music.bitchord.data.model.HomeSections.removed(title) &&
            homeSectionOverrides.value[key] == false
    }
    val retiredHomeKeys = rawCatalog.filterValues(com.music.bitchord.data.model.HomeSections::removed).keys
    if (prunedCatalog != rawCatalog || retiredHomeKeys.isNotEmpty()) {
        homeShelfCatalog.value = prunedCatalog
        homeSectionOverrides.value = homeSectionOverrides.value - retiredHomeKeys
        prefs.edit()
            .putString("home_shelf_category_catalog", org.json.JSONObject(prunedCatalog).toString())
            .putStringSet("home_section_overrides", homeSectionOverrides.value.mapTo(mutableSetOf()) {
                (if (it.value) "+" else "-") + it.key
            }).apply()
    }
    squareVideoThumbnails.value = prefs.getBoolean(KEY_SQUARE_VIDEO_THUMBNAILS, false)
    VideoThumbnails.square = squareVideoThumbnails.value
    videoSquareAspect.value = prefs.getBoolean(KEY_VIDEO_SQUARE_ASPECT, false)
    smartVersionAlignment.value = prefs.getBoolean(KEY_SMART_VERSION_ALIGNMENT, true)
    reduceDynamicBlur.value = prefs.getBoolean(KEY_REDUCE_BLUR, false)
    disableBlendEffects.value = prefs.getBoolean(KEY_DISABLE_BLEND_EFFECTS, false)
    liquidGlass.value = prefs.getBoolean(KEY_LIQUID_GLASS, false)
    glassPerformance.value = prefs.getBoolean(KEY_GLASS_PERFORMANCE, false)
    progressiveBlur.value = prefs.getBoolean(KEY_PROGRESSIVE_BLUR, false)
    lyricsBlur.value = prefs.getBoolean(KEY_LYRICS_BLUR, true)
    graphicsShadows.value = prefs.getBoolean(KEY_GRAPHICS_SHADOWS, true)
    detailedTextures.value = prefs.getBoolean(KEY_DETAILED_TEXTURES, true)
    motionFrameRate.value = runCatching {
        MotionFrameRate.valueOf(prefs.getString(KEY_MOTION_FRAME_RATE, null) ?: MotionFrameRate.DISPLAY.name)
    }.getOrDefault(MotionFrameRate.DISPLAY)
    val extendedDefault = GraphicsQuality.defaultExtendedVisualEffects(
        shadows = graphicsShadows.value,
        blur = !reduceDynamicBlur.value,
        lyricsBlur = lyricsBlur.value,
        colorBlending = !disableBlendEffects.value,
        detailedTextures = detailedTextures.value,
        motionFrameRate = motionFrameRate.value,
    )
    auroraBackdrop.value = prefs.getBoolean(KEY_AURORA_BACKDROP, extendedDefault)
    ambientChrome.value = prefs.getBoolean(KEY_AMBIENT_CHROME, extendedDefault)
    coloredShadows.value = prefs.getBoolean(KEY_COLORED_SHADOWS, extendedDefault)
    audioVisualizer.value = prefs.getBoolean(KEY_AUDIO_VISUALIZER, extendedDefault)
    if (!prefs.contains(KEY_AURORA_BACKDROP) ||
        !prefs.contains(KEY_AMBIENT_CHROME) ||
        !prefs.contains(KEY_COLORED_SHADOWS) ||
        !prefs.contains(KEY_AUDIO_VISUALIZER)
    ) {
        prefs.edit()
            .putBoolean(KEY_AURORA_BACKDROP, auroraBackdrop.value)
            .putBoolean(KEY_AMBIENT_CHROME, ambientChrome.value)
            .putBoolean(KEY_COLORED_SHADOWS, coloredShadows.value)
            .putBoolean(KEY_AUDIO_VISUALIZER, audioVisualizer.value)
            .apply()
    }
    lyricsOffsetMs.value = prefs.getInt(KEY_LYRICS_OFFSET_MS, 0)
        .coerceIn(MIN_LYRICS_OFFSET_MS, MAX_LYRICS_OFFSET_MS)
    translationLanguage.value = prefs.getString(KEY_TRANSLATION_LANGUAGE, "").orEmpty()
    autoTranslateLyrics.value = prefs.getBoolean(KEY_AUTO_TRANSLATE_LYRICS, false)
    autoRomanizeLyrics.value = prefs.getBoolean(KEY_AUTO_ROMANIZE_LYRICS, false)
    swapTranslatedLyrics.value = prefs.getBoolean(KEY_SWAP_TRANSLATED_LYRICS, false)
    if (highPerformanceMode.value) {
        reduceAnimation.value = false
        reduceDynamicBlur.value = false
    }
    animatedCanvas.value = prefs.getBoolean(KEY_ANIMATED_CANVAS, true)
    canvasOverCellular.value = prefs.getBoolean(KEY_CANVAS_OVER_CELLULAR, false)
    disableSpotifyCanvas.value = prefs.getBoolean(KEY_DISABLE_SPOTIFY_CANVAS, false)
    spotifyCanvasAutoHide.value = prefs.getBoolean(KEY_SPOTIFY_CANVAS_AUTO_HIDE, true)
    prioritizeSpotifyCanvas.value = prefs.getBoolean(KEY_PRIORITIZE_SPOTIFY_CANVAS, false)
    updateEffectiveSpotifyCanvasSettings()
    signatureApiEnabled.value = prefs.getBoolean(KEY_SIGNATURE_API_ENABLED, false)
    signatureApiUrl.value = normalizeSignatureApiUrl(prefs.getString(KEY_SIGNATURE_API_URL, "").orEmpty())
    fullBleedArtwork.value = prefs.getBoolean(KEY_FULL_BLEED_ARTWORK, true)
    nativeAspectArtwork.value = prefs.getBoolean(KEY_NATIVE_ASPECT_ARTWORK, false)
    fullBleedDetailArtwork.value = prefs.getBoolean(KEY_FULL_BLEED_DETAIL_ARTWORK, false)
    detailMeshBackground.value = prefs.getBoolean(KEY_DETAIL_MESH_BACKGROUND, true)
    showTotalDuration.value = prefs.getBoolean(KEY_SHOW_TOTAL_DURATION, false)
    seekbarStyle.value = SeekbarStyle.entries
        .firstOrNull { it.name == prefs.getString(KEY_SEEKBAR_STYLE, null) }
        ?: SeekbarStyle.CAPSULE
    // The old legacy mesh switch answers until a theme has been picked.
    val savedLayout = prefs.getString(KEY_NOW_PLAYING_LAYOUT, null)
    nowPlayingLayout.value = NowPlayingLayout.builtIn.firstOrNull { it.name == savedLayout }
        ?: NowPlayingLayout.DEFAULT
    nowPlayingExtensionLayout.value = prefs.getString(KEY_NOW_PLAYING_EXTENSION_LAYOUT, null)
        ?.takeIf(ExtensionLayouts::isKey)
    val defaultVinyl = VinylAppearance()
    val vinylColor = prefs.getString(VINYL_COLOR_MODE, null)
    val vinylFinish = prefs.getString(VINYL_FINISH, null)
    vinylAppearance.value = VinylAppearance(
        colorMode = VinylColorMode.entries.firstOrNull { it.name == vinylColor } ?: defaultVinyl.colorMode,
        finish = VinylFinish.entries.firstOrNull { it.name == vinylFinish } ?: defaultVinyl.finish,
        customColor = prefs.getInt(VINYL_CUSTOM_COLOR, defaultVinyl.customColor),
        secondaryColor = if (prefs.contains(VINYL_SECONDARY_COLOR)) prefs.getInt(VINYL_SECONDARY_COLOR, 0) else null,
    )
    val defaultTapeDeck = TapeDeckAppearance()
    val reelFinish = prefs.getString(TAPE_DECK_REEL_FINISH, null)
    val reelColor = prefs.getString(TAPE_DECK_COLOR_MODE, null)
    val tapeColor = prefs.getString(TAPE_DECK_TAPE_COLOR, null)
    val reelCover = prefs.getString(TAPE_DECK_ALBUM_COVER, null)
    tapeDeckAppearance.value = TapeDeckAppearance(
        finish = ReelFinish.entries.firstOrNull { it.name == reelFinish } ?: defaultTapeDeck.finish,
        colorMode = ReelColorMode.entries.firstOrNull { it.name == reelColor } ?: defaultTapeDeck.colorMode,
        customColor = prefs.getInt(TAPE_DECK_CUSTOM_COLOR, defaultTapeDeck.customColor),
        tape = TapeColor.entries.firstOrNull { it.name == tapeColor } ?: defaultTapeDeck.tape,
        cover = ReelCover.entries.firstOrNull { it.name == reelCover } ?: defaultTapeDeck.cover,
    )
    val defaultSpeaker = SpeakerAppearance()
    val coneFinish = prefs.getString(SPEAKER_CONE_FINISH, null)
    val speakerColor = prefs.getString(SPEAKER_COLOR_MODE, null)
    speakerAppearance.value = SpeakerAppearance(
        finish = SpeakerConeFinish.entries.firstOrNull { it.name == coneFinish } ?: defaultSpeaker.finish,
        colorMode = SpeakerColorMode.entries.firstOrNull { it.name == speakerColor } ?: defaultSpeaker.colorMode,
        customColor = prefs.getInt(SPEAKER_CUSTOM_COLOR, defaultSpeaker.customColor),
        fullSpeaker = prefs.getBoolean(SPEAKER_FULL, defaultSpeaker.fullSpeaker),
        moveWithMusic = prefs.getBoolean(SPEAKER_MOVE_WITH_MUSIC, defaultSpeaker.moveWithMusic),
    )
    val defaultSpectrum = SpectrumAppearance()
    val spectrumColor = prefs.getString(SPECTRUM_COLOR_MODE, null)
    val spectrumStyleName = prefs.getString(SPECTRUM_STYLE, null)
    spectrumAppearance.value = SpectrumAppearance(
        colorMode = SpectrumColorMode.entries.firstOrNull { it.name == spectrumColor } ?: defaultSpectrum.colorMode,
        style = SpectrumStyle.entries.firstOrNull { it.name == spectrumStyleName } ?: defaultSpectrum.style,
        customColor = prefs.getInt(SPECTRUM_CUSTOM_COLOR, defaultSpectrum.customColor),
        showPeakHold = prefs.getBoolean(SPECTRUM_SHOW_PEAK_HOLD, defaultSpectrum.showPeakHold),
    )
    hideSpectrumVolumeBar.value = prefs.getBoolean(KEY_HIDE_SPECTRUM_VOLUME_BAR, false)
    val savedLyricsStyle = prefs.getString(KEY_LYRICS_STYLE, null)
    lyricsStyle.value = LyricsStyle.entries.firstOrNull { it.name == savedLyricsStyle && it != LyricsStyle.DEFAULT }
        ?: LyricsStyle.MOTION
    playerTheme.value = runCatching {
        PlayerTheme.valueOf(prefs.getString(KEY_PLAYER_THEME, null).orEmpty())
    }.getOrElse {
        if (prefs.getBoolean(KEY_LEGACY_MESH_GRADIENT, false)) PlayerTheme.LEGACY else PlayerTheme.DEFAULT
    }
    vinylPlayerTheme.value = runCatching {
        PlayerTheme.valueOf(prefs.getString(KEY_VINYL_PLAYER_THEME, null).orEmpty())
    }.getOrDefault(PlayerTheme.SOLID)
    posterPlayerTheme.value = runCatching {
        PlayerTheme.valueOf(prefs.getString(KEY_POSTER_PLAYER_THEME, null).orEmpty())
    }.getOrDefault(PlayerTheme.SOLID)
    tapeDeckPlayerTheme.value = runCatching {
        PlayerTheme.valueOf(prefs.getString(KEY_TAPE_DECK_PLAYER_THEME, null).orEmpty())
    }.getOrDefault(PlayerTheme.SOLID)
    speakerPlayerTheme.value = runCatching {
        PlayerTheme.valueOf(prefs.getString(KEY_SPEAKER_PLAYER_THEME, null).orEmpty())
    }.getOrDefault(PlayerTheme.SOLID)
    spectrumPlayerTheme.value = runCatching {
        PlayerTheme.valueOf(prefs.getString(KEY_SPECTRUM_PLAYER_THEME, null).orEmpty())
    }.getOrDefault(PlayerTheme.SOLID)
    lastPlayerScreen.value = runCatching {
        LastPlayerScreen.valueOf(
            prefs.getString(KEY_LAST_PLAYER_SCREEN, null) ?: LastPlayerScreen.MAIN.name,
        )
    }.getOrDefault(LastPlayerScreen.MAIN)
    syncedLyrics.value = prefs.getBoolean(KEY_SYNCED_LYRICS, true)
    lyricsSources.value = readLyricsSources()
    lyricsSourceOrder.value = readLyricsSourceOrder()
    // PaxSenix was removed upstream (1.10.1): drop any credential an older build saved.
    if (prefs.contains(KEY_PAXSENIX_API_KEY) || secret(KEY_PAXSENIX_API_KEY).isNotBlank()) {
        prefs.edit().remove(KEY_PAXSENIX_API_KEY).apply()
        putSecret(KEY_PAXSENIX_API_KEY, "")
    }
    audioCacheLimitBytes.value = clampCacheLimit(prefs.getLong(KEY_CACHE_LIMIT, DEFAULT_CACHE_LIMIT_BYTES))
    showCacheFolder.value = prefs.getBoolean(KEY_SHOW_CACHE_FOLDER, false)
    listenBrainzEnabled.value = prefs.getBoolean(KEY_LISTENBRAINZ_ENABLED, false)
    listenBrainzToken.value = secret(KEY_LISTENBRAINZ_TOKEN)
    listenBrainzPrimaryArtistOnly.value = prefs.getBoolean(KEY_LISTENBRAINZ_PRIMARY_ARTIST_ONLY, false)
    spotifySpdcToken.value = secret(KEY_SPOTIFY_SPDC_TOKEN)
    spotifyLikedSyncAutoEnabled.value = prefs.getBoolean(KEY_SPOTIFY_LIKED_SYNC_AUTO_ENABLED, false)
    spotifyLikedSyncWifiOnly.value = prefs.getBoolean(KEY_SPOTIFY_LIKED_SYNC_WIFI_ONLY, true)
    spotifyViewType.value = readLibraryViewType(KEY_SPOTIFY_VIEW_TYPE, default = LibraryViewType.GRID)
    spotifySort.value = prefs.getString(KEY_SPOTIFY_SORT, null)
        ?.let { raw -> runCatching { com.music.bitchord.data.spotify.SpotifySort.valueOf(raw) }.getOrNull() }
        ?: com.music.bitchord.data.spotify.SpotifySort.SPOTIFY_ORDER
    spotifyPinnedItems.value = prefs.getStringSet(KEY_SPOTIFY_PINNED_ITEMS, emptySet()).orEmpty().toSet()
    replayGenres.value = prefs.getBoolean(KEY_REPLAY_GENRES, true)
    filterNonMusicAudio.value = prefs.getBoolean(KEY_FILTER_NON_MUSIC_AUDIO, true)
    localMusicSort.value = readLocalMusicSort(KEY_LOCAL_MUSIC_SORT)
    downloadedMusicSort.value = readLocalMusicSort(KEY_DOWNLOADED_MUSIC_SORT)
    localMusicViewType.value = readLibraryViewType(KEY_LOCAL_MUSIC_VIEW_TYPE)
    downloadedMusicViewType.value = readLibraryViewType(KEY_DOWNLOADED_MUSIC_VIEW_TYPE)
    libraryViewType.value = readLibraryViewType(KEY_LIBRARY_VIEW_TYPE, default = LibraryViewType.LIST)
    libraryShelfViewTypes.value = parseLibraryShelfViewTypes(prefs.getString(KEY_LIBRARY_SHELF_VIEW_TYPES, null))
    artistShelfViewType.value = readLibraryViewType(KEY_ARTIST_SHELF_VIEW_TYPE, default = LibraryViewType.GRID)
    librarySort.value = prefs.getString(KEY_LIBRARY_SORT, null)
        ?.let { saved -> LibrarySort.entries.firstOrNull { it.name == saved } }
        ?: LibrarySort.DEFAULT
    libraryShelfSorts.value = parseLibraryShelfSorts(prefs.getString(KEY_LIBRARY_SHELF_SORTS, null))
    detailSongSorts.value = readDetailSongSorts()
    localMusicFolderUri.value = prefs.getString(KEY_LOCAL_MUSIC_FOLDER_URI, "").orEmpty()
    localMusicScanMode.value = prefs.getString(KEY_LOCAL_MUSIC_SCAN_MODE, null)
        ?.let { saved -> LocalMusicScanMode.entries.firstOrNull { it.name == saved } }
        ?: LocalMusicScanMode.NOT_CONFIGURED
    localMusicFolders.value = readScanFolders(KEY_LOCAL_MUSIC_FOLDERS)
    localMusicExcludedFolders.value = readScanFolders(KEY_LOCAL_MUSIC_EXCLUDED_FOLDERS)
    localLegacyScanMode.value = prefs.getString(KEY_LOCAL_LEGACY_SCAN_MODE, null)
        ?.let { saved -> LocalLegacyScanMode.entries.firstOrNull { it.name == saved } }
        ?: LocalLegacyScanMode.AUTO
    libraryScrollStyle.value = prefs.getString(KEY_LIBRARY_SCROLL_STYLE, null)
        ?.let { saved -> LibraryScrollStyle.entries.firstOrNull { it.name == saved } }
        ?: LibraryScrollStyle.ALPHABET
    localMusicLayout.value = prefs.getString(KEY_LOCAL_MUSIC_LAYOUT, null)
        ?.let { saved -> LocalMusicLayout.entries.firstOrNull { it.name == saved } }
        ?: LocalMusicLayout.HUB
    localIgnoreArticles.value = prefs.getString(KEY_LOCAL_IGNORE_ARTICLES, null)
        ?.let { saved -> LocalIgnoreArticles.entries.firstOrNull { it.name == saved } }
        ?: LocalIgnoreArticles.THE
    appMode.value = prefs.getString(KEY_APP_MODE, null)
        ?.let { saved -> AppMode.entries.firstOrNull { it.name == saved } }
        ?: AppMode.ONLINE_AND_LOCAL
    localMusicRespectNomedia.value = prefs.getBoolean(KEY_LOCAL_MUSIC_RESPECT_NOMEDIA, false)
    localHubHiddenCategories.value = prefs.getStringSet(KEY_LOCAL_HUB_HIDDEN_CATEGORIES, emptySet())
        ?.filter { it.isNotBlank() }?.toSet().orEmpty()
    localMusicMinDurationSec.value = normalizeLocalMinDurationSec(
        prefs.getInt(KEY_LOCAL_MUSIC_MIN_DURATION_SEC, DEFAULT_LOCAL_MIN_DURATION_SEC),
    )
    localMusicIgnoredUris.value = prefs.getStringSet(KEY_LOCAL_MUSIC_IGNORED_URIS, emptySet())
        ?.filter { it.isNotBlank() }?.toSet().orEmpty()
    localMusicTagOverrides.value = readTagOverrides()
    localAllFilesPromptShown.value = prefs.getBoolean(KEY_LOCAL_ALL_FILES_PROMPT_SHOWN, false)
    localCheckDuplicatesOnScan.value = prefs.getBoolean(KEY_LOCAL_CHECK_DUPLICATES_ON_SCAN, true)
    localDismissedDuplicateSignatures.value = prefs.getStringSet(KEY_LOCAL_DISMISSED_DUPLICATE_SIGNATURES, emptySet())
        ?.filter { it.isNotBlank() }?.toSet().orEmpty()
    webdavUrl.value = prefs.getString(KEY_WEBDAV_URL, "").orEmpty()
    webdavUsername.value = prefs.getString(KEY_WEBDAV_USERNAME, "").orEmpty()
    webdavPassword.value = authStore.webdavPassword.orEmpty()
    smbHost.value = prefs.getString(KEY_SMB_HOST, "").orEmpty()
    smbShare.value = prefs.getString(KEY_SMB_SHARE, "").orEmpty()
    smbBasePath.value = prefs.getString(KEY_SMB_BASE_PATH, "").orEmpty()
    smbUsername.value = prefs.getString(KEY_SMB_USERNAME, "").orEmpty()
    smbPassword.value = authStore.smbPassword.orEmpty()
    jellyfinUrl.value = prefs.getString(KEY_JELLYFIN_URL, "").orEmpty()
    jellyfinUsername.value = prefs.getString(KEY_JELLYFIN_USERNAME, "").orEmpty()
    jellyfinUserId.value = prefs.getString(KEY_JELLYFIN_USER_ID, "").orEmpty()
    val currentOrigin = com.music.bitchord.data.jellyfin.JellyfinConfig.originOf(jellyfinUrl.value)
    val savedTokenOrigin = authStore.jellyfinTokenOrigin
    val tokenMatchesOrigin = com.music.bitchord.data.jellyfin.JellyfinConfig
        .matchesSavedOrigin(jellyfinUrl.value, savedTokenOrigin)
    if (tokenMatchesOrigin && currentOrigin != null && savedTokenOrigin != null && "://" !in savedTokenOrigin) {
        authStore.jellyfinTokenOrigin = currentOrigin
    }
    jellyfinToken.value = if (tokenMatchesOrigin) authStore.jellyfinToken.orEmpty() else ""
    jellyfinDeviceId.value = prefs.getString(KEY_JELLYFIN_DEVICE_ID, "").orEmpty().ifBlank {
        java.util.UUID.randomUUID().toString().also { generated ->
            prefs.edit().putString(KEY_JELLYFIN_DEVICE_ID, generated).apply()
        }
    }
    com.music.bitchord.data.smb.SmbAuth.update(
        smbHost.value,
        smbShare.value,
        smbBasePath.value,
        smbUsername.value,
        smbPassword.value,
    )
    com.music.bitchord.data.webdav.WebDavAuth.update(
        webdavUrl.value,
        webdavUsername.value,
        webdavPassword.value,
    )
    com.music.bitchord.data.jellyfin.JellyfinAuth.updateFromUrl(
        jellyfinUrl.value,
        jellyfinToken.value,
        jellyfinUserId.value,
    )
    subsonicUrl.value = prefs.getString(KEY_SUBSONIC_URL, "").orEmpty()
    subsonicUsername.value = prefs.getString(KEY_SUBSONIC_USERNAME, "").orEmpty()
    val subsonicOriginMatches = com.music.bitchord.data.subsonic.SubsonicConfig
        .matchesSavedOrigin(subsonicUrl.value, authStore.subsonicOrigin)
    subsonicPassword.value = if (subsonicOriginMatches) authStore.subsonicPassword.orEmpty() else ""
    com.music.bitchord.data.subsonic.SubsonicAuth.updateSubsonicFromUrl(
        subsonicUrl.value,
        subsonicUsername.value,
        subsonicPassword.value,
    )
    pinnedPlaylists.value = readPinnedPlaylists()
    pinnedSpeedDial.value = readPinnedSpeedDial()
    favoriteLocalArtists.value = readFavoriteLocalArtists()
    val initialOAuthAccess = authStore.discordOAuthAccessToken.orEmpty()
    val initialOAuthRefresh = authStore.discordOAuthRefreshToken.orEmpty()
    val initialOAuthExpires = authStore.discordOAuthExpiresAtMs
    val initialLegacyToken = authStore.discordToken.orEmpty()
    when {
        initialOAuthAccess.isNotEmpty() || initialOAuthRefresh.isNotEmpty() -> {
            discordAuthKind.value = DiscordAuthKind.OAUTH
            discordOAuthExpiresAtMs.value = initialOAuthExpires
            discordToken.value = initialOAuthAccess
            discordTokenSession.value = DiscordTokenSession(
                token = initialOAuthAccess,
                epoch = discordReconnectCounter.get(),
                authKind = DiscordAuthKind.OAUTH,
            )
        }
        initialLegacyToken.isNotEmpty() -> {
            discordAuthKind.value = DiscordAuthKind.LEGACY_TOKEN
            discordOAuthExpiresAtMs.value = 0L
            discordToken.value = initialLegacyToken
            discordTokenSession.value = DiscordTokenSession(
                token = initialLegacyToken,
                epoch = discordReconnectCounter.get(),
                authKind = DiscordAuthKind.LEGACY_TOKEN,
            )
        }
        else -> {
            discordAuthKind.value = DiscordAuthKind.NONE
            discordOAuthExpiresAtMs.value = 0L
            discordToken.value = ""
            discordTokenSession.value = DiscordTokenSession(
                token = "",
                epoch = discordReconnectCounter.get(),
                authKind = DiscordAuthKind.NONE,
            )
        }
    }
    discordUsername.value = prefs.getString(KEY_DISCORD_USERNAME, "").orEmpty()
    discordName.value = prefs.getString(KEY_DISCORD_NAME, "").orEmpty()
    discordAvatar.value = prefs.getString(KEY_DISCORD_AVATAR, "").orEmpty()
    discordRpcEnabled.value = prefs.getBoolean(KEY_DISCORD_RPC_ENABLED, true)
    discordUseDetails.value = prefs.getBoolean(KEY_DISCORD_USE_DETAILS, false)
    discordShowAudioQuality.value = prefs.getBoolean(KEY_DISCORD_SHOW_AUDIO_QUALITY, true)
    discordShowOutputDevice.value = prefs.getBoolean(KEY_DISCORD_SHOW_OUTPUT_DEVICE, true)
    discordArtworkSource.value = prefs.getString(KEY_DISCORD_ARTWORK_SOURCE, "auto").orEmpty()
    discordAdvancedMode.value = prefs.getBoolean(KEY_DISCORD_ADVANCED_MODE, false)
    discordStatus.value = prefs.getString(KEY_DISCORD_STATUS, "online").orEmpty()
    discordActivityType.value = prefs.getString(KEY_DISCORD_ACTIVITY_TYPE, "listening").orEmpty()
    discordActivityName.value = prefs.getString(KEY_DISCORD_ACTIVITY_NAME, "").orEmpty()
    discordButton1Text.value = prefs.getString(KEY_DISCORD_BUTTON_1_TEXT, "").orEmpty()
    discordButton1Visible.value = prefs.getBoolean(KEY_DISCORD_BUTTON_1_VISIBLE, true)
    discordButton2Text.value = prefs.getString(KEY_DISCORD_BUTTON_2_TEXT, "").orEmpty()
    discordButton2Visible.value = prefs.getBoolean(KEY_DISCORD_BUTTON_2_VISIBLE, true)
    discordInfoDismissed.value = prefs.getBoolean(KEY_DISCORD_INFO_DISMISSED, false)
    secureDnsMode.value = SecureDnsMode.fromStored(prefs.getString(KEY_SECURE_DNS_MODE, null))
    secureDnsCustomUrl.value = prefs.getString(KEY_SECURE_DNS_CUSTOM_URL, "").orEmpty()
    SecureDns.configure(secureDnsMode.value, secureDnsCustomUrl.value)
}

/**
 * True the first time this is called after [currentVersionCode] rises above
 * whatever was last recorded — i.e. once per update, on the first launch
 * after it installs. A fresh install has nothing to compare against, so
 * the very first call seeds the stored value from [currentVersionCode]
 * rather than reporting an update.
 *
 * BitChord ships sideloaded (see [com.music.bitchord.data.AppUpdateChecker]),
 * so installing a new APK over the old one is the only "update" there is —
 * app data, this pref included, survives it exactly like a Play Store
 * update. Call once per process start, before anything reads a cache that
 * an update should invalidate.
 */
internal fun AppSettings.consumeVersionUpdateImpl(currentVersionCode: Int): Boolean {
    val last = prefs.getInt(KEY_LAST_VERSION_CODE, currentVersionCode)
    if (last != currentVersionCode) {
        prefs.edit().putInt(KEY_LAST_VERSION_CODE, currentVersionCode).apply()
    }
    return currentVersionCode > last
}

/**
 * A ceiling saved when there was only one applies to both connections.
 * Someone who picked Low to protect a data plan would not thank us for
 * quietly putting Wi-Fi *and* mobile back on High.
 */
internal fun AppSettings.migrateSingleQuality() {
    val legacy = prefs.getString(KEY_QUALITY_LEGACY, null) ?: return
    prefs.edit()
        .putString(KEY_QUALITY_WIFI, legacy)
        .putString(KEY_QUALITY_CELLULAR, legacy)
        .remove(KEY_QUALITY_LEGACY)
        .apply()
}

internal fun AppSettings.readQuality(key: String): AudioQuality {
    val stored = prefs.getString(key, null) ?: return AudioQuality.LOSSLESS
    return runCatching { AudioQuality.valueOf(stored) }.getOrDefault(AudioQuality.LOSSLESS)
}

/**
 * Write down what the download path was already doing, before it starts
 * being asked instead.
 *
 * Download quality used to be derived rather than chosen: a lossless copy
 * was kept when `SourceResolver.requestForNow()` said Lossless, which meant
 * a download quietly turned on the lossless preference and off again with
 * it. Someone who switched that off on the Sources screen was getting AAC
 * downloads on purpose, and defaulting them to Lossless now would answer a
 * question they had already answered — with thirty-five megabytes a track.
 *
 * The ceilings are deliberately *not* consulted. They were only in that
 * derivation because there was nowhere else to say "not on mobile data",
 * and [wifiOnlyDownloads] is now where that is said.
 */
internal fun AppSettings.migrateDownloadQuality() {
    if (prefs.contains(KEY_QUALITY_DOWNLOAD)) return
    // Was derived from the old `losslessAudio` switch, which defaulted to
    // on; LOSSLESS is what that produced for all but the few installs that
    // had turned it off, and is the default a fresh install gets anyway.
    prefs.edit().putString(KEY_QUALITY_DOWNLOAD, DownloadQuality.LOSSLESS.name).apply()
}

internal fun AppSettings.readDownloadQuality(): DownloadQuality {
    val stored = prefs.getString(KEY_QUALITY_DOWNLOAD, null) ?: return DownloadQuality.LOSSLESS
    return runCatching { DownloadQuality.valueOf(stored) }.getOrDefault(DownloadQuality.LOSSLESS)
}
