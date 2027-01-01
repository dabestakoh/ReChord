package com.music.bitchord.data.settings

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


internal fun AppSettings.setThemeModeImpl(value: ThemeMode) {
    themeMode.value = value
    prefs.edit().putString(KEY_THEME, value.name).apply()
}

internal fun AppSettings.setAccentStyleImpl(value: AccentStyle) {
    if (accentStyle.value == value) return
    accentStyle.value = value
    prefs.edit().putString(KEY_ACCENT_STYLE, value.name).apply()
    onVisualAppearanceChanged?.invoke()
}

internal fun AppSettings.setAppBackdropStyleImpl(value: AppBackdropStyle) {
    if (appBackdropStyle.value == value) return
    appBackdropStyle.value = value
    prefs.edit().putString(KEY_APP_BACKDROP_STYLE, value.name).apply()
}

internal fun AppSettings.setAppFontImpl(value: AppFont) {
    appFont.value = value
    prefs.edit().putString(KEY_APP_FONT, value.name).apply()
}

internal fun AppSettings.setKeepScreenOnImpl(value: KeepScreenOnMode) {
    keepScreenOn.value = value
    prefs.edit().putString(KEY_KEEP_SCREEN_ON, value.name).apply()
}

internal fun AppSettings.setReduceAnimationImpl(value: Boolean) {
    reduceAnimation.value = value
    if (value) highPerformanceMode.value = false
    val editor = prefs.edit().putBoolean(KEY_REDUCE_ANIMATION, value)
    if (value) editor.putBoolean(KEY_HIGH_PERFORMANCE_MODE, false)
    editor.apply()
}

internal fun AppSettings.setOnboardingCompleteImpl() {
    onboardingComplete.value = true
    prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETE, true).apply()
}

internal fun AppSettings.setStopOnTaskRemovedImpl(value: Boolean) {
    stopOnTaskRemoved.value = value
    prefs.edit().putBoolean(KEY_STOP_ON_TASK_REMOVED, value).apply()
}

internal fun AppSettings.setHideVolumeBarImpl(value: Boolean) {
    hideVolumeBar.value = value
    prefs.edit().putBoolean(KEY_HIDE_VOLUME_BAR, value).apply()
}

internal fun AppSettings.setHideStatusBarInPlayerImpl(value: Boolean) {
    hideStatusBarInPlayer.value = value
    prefs.edit().putBoolean(KEY_HIDE_STATUS_BAR_IN_PLAYER, value).apply()
}

internal fun AppSettings.setHideSongStatusImpl(value: Boolean) {
    hideSongStatus.value = value
    prefs.edit().putBoolean(KEY_HIDE_SONG_STATUS, value).apply()
}

internal fun AppSettings.setHideLyricsPreviewImpl(value: Boolean) {
    hideLyricsPreview.value = value
    prefs.edit().putBoolean(KEY_HIDE_LYRICS_PREVIEW, value).apply()
}

internal fun AppSettings.setLyricsCardLogoImpl(value: Boolean) {
    lyricsCardLogo.value = value
    prefs.edit().putBoolean(KEY_LYRICS_CARD_LOGO, value).apply()
}

internal fun AppSettings.setShowQueueHistoryImpl(value: Boolean) {
    showQueueHistory.value = value
    prefs.edit().putBoolean(KEY_SHOW_QUEUE_HISTORY, value).apply()
}

internal fun AppSettings.setSwipeToPlayNextImpl(value: Boolean) {
    swipeToPlayNext.value = value
    prefs.edit().putBoolean(KEY_SWIPE_TO_PLAY_NEXT, value).apply()
}

internal fun AppSettings.setDontRepeatSuggestionsImpl(value: Boolean) {
    dontRepeatSuggestions.value = value
    prefs.edit().putBoolean(KEY_DONT_REPEAT_SUGGESTIONS, value).apply()
}

internal fun AppSettings.setPreferMusicOnlyImpl(value: Boolean) {
    preferMusicOnly.value = value
    prefs.edit().putBoolean(KEY_PREFER_MUSIC_ONLY, value).apply()
}

internal fun AppSettings.setHideRecentsImpl(value: Boolean) {
    hideRecents.value = value
    prefs.edit().putBoolean(KEY_HIDE_RECENTS, value).apply()
}

internal fun AppSettings.setAutoplayModeImpl(mode: com.music.bitchord.data.model.AutoplayMode) {
    autoplayMode.value = mode
    prefs.edit().putString("autoplay_mode", mode.name).apply()
}

internal fun AppSettings.setHideHomeVideosImpl(value: Boolean) {
    hideHomeVideos.value = value
    prefs.edit().putBoolean(KEY_HIDE_HOME_VIDEOS, value).apply()
}

internal fun AppSettings.setHomeSectionVisibleImpl(key: String, visible: Boolean) {
    val dropOverride = com.music.bitchord.data.model.HomeSections.isDynamicFeedKey(key) &&
        visible &&
        homeSectionOverrides.value[com.music.bitchord.data.model.HomeSections.MORE_FEEDS] != false
    val updated = if (dropOverride) {
        homeSectionOverrides.value - key
    } else {
        homeSectionOverrides.value + (key to visible)
    }
    homeSectionOverrides.value = updated
    val editor = prefs.edit().putStringSet("home_section_overrides", updated.mapTo(mutableSetOf()) {
        (if (it.value) "+" else "-") + it.key
    })
    if (com.music.bitchord.data.model.HomeSections.isDynamicFeedKey(key)) {
        val updatedCatalog = if (!visible) {
            val label = liveHomeShelves.value[key] ?: homeShelfCatalog.value[key] ?: key.removePrefix("feed:")
            homeShelfCatalog.value + (key to label)
        } else {
            homeShelfCatalog.value - key
        }
        if (updatedCatalog != homeShelfCatalog.value) {
            homeShelfCatalog.value = updatedCatalog
            editor.putString("home_shelf_category_catalog", org.json.JSONObject(updatedCatalog).toString())
        }
    }
    editor.apply()
}

internal fun AppSettings.setHomeSectionOrderImpl(order: List<String>) {
    val normalized = com.music.bitchord.data.model.HomeSections.normalizeOrder(order)
    homeSectionOrder.value = normalized
    prefs.edit().putString(KEY_HOME_SECTION_ORDER, normalized.joinToString(",")).apply()
}

internal fun AppSettings.rememberHomeShelvesImpl(shelves: Map<String, String>) {
    // Keep only current-session extra dynamic feeds in memory so Settings never balloons with stale YTM tokens.
    val seenTitles = HashSet<String>()
    val live = LinkedHashMap<String, String>()
    for ((key, title) in shelves) {
        if (!com.music.bitchord.data.model.HomeSections.isDynamicFeedKey(key)) continue
        if (com.music.bitchord.data.model.HomeSections.isPinnedFeedKey(key)) continue
        val normalizedTitle = title.trim().lowercase(java.util.Locale.ROOT)
        if (normalizedTitle.isEmpty() || !seenTitles.add(normalizedTitle)) continue
        live[key] = title.trim()
        if (live.size >= com.music.bitchord.data.model.HomeSections.MAX_LIVE_DYNAMIC_SHELVES) break
    }
    if (live != liveHomeShelves.value) {
        liveHomeShelves.value = live
    }
}

internal fun AppSettings.clearHiddenDynamicHomeShelvesImpl() {
    val updatedOverrides = homeSectionOverrides.value.filter { (key, visible) ->
        !(com.music.bitchord.data.model.HomeSections.isDynamicFeedKey(key) && !visible)
    }
    homeSectionOverrides.value = updatedOverrides
    homeShelfCatalog.value = emptyMap()
    prefs.edit()
        .putString("home_shelf_category_catalog", "{}")
        .putStringSet("home_section_overrides", updatedOverrides.mapTo(mutableSetOf()) {
            (if (it.value) "+" else "-") + it.key
        })
        .apply()
}

internal fun AppSettings.setHideTopPicksImpl(value: Boolean) {
    hideTopPicks.value = value
    prefs.edit().putBoolean(KEY_HIDE_TOP_PICKS, value).apply()
}

internal fun AppSettings.setHideHomeMoodsImpl(value: Boolean) {
    hideHomeMoods.value = value
    prefs.edit().putBoolean(KEY_HIDE_HOME_MOODS, value).apply()
}

internal fun AppSettings.setSquareVideoThumbnailsImpl(value: Boolean) {
    squareVideoThumbnails.value = value
    VideoThumbnails.square = value
    prefs.edit().putBoolean(KEY_SQUARE_VIDEO_THUMBNAILS, value).apply()
}

internal fun AppSettings.setVideoSquareAspectImpl(square: Boolean) {
    if (videoSquareAspect.value == square) return
    videoSquareAspect.value = square
    prefs.edit().putBoolean(KEY_VIDEO_SQUARE_ASPECT, square).apply()
}

internal fun AppSettings.setSmartVersionAlignmentImpl(value: Boolean) {
    smartVersionAlignment.value = value
    prefs.edit().putBoolean(KEY_SMART_VERSION_ALIGNMENT, value).apply()
}

internal fun AppSettings.setDisableBlendEffectsImpl(value: Boolean) {
    disableBlendEffects.value = value
    prefs.edit().putBoolean(KEY_DISABLE_BLEND_EFFECTS, value).apply()
}

internal fun AppSettings.setReduceDynamicBlurImpl(value: Boolean) {
    reduceDynamicBlur.value = value
    if (value) highPerformanceMode.value = false
    val editor = prefs.edit().putBoolean(KEY_REDUCE_BLUR, value)
    if (value) editor.putBoolean(KEY_HIGH_PERFORMANCE_MODE, false)
    editor.apply()
}

internal fun AppSettings.setLiquidGlassImpl(value: Boolean) {
    liquidGlass.value = value
    prefs.edit().putBoolean(KEY_LIQUID_GLASS, value).apply()
}

internal fun AppSettings.setGlassPerformanceImpl(value: Boolean) {
    glassPerformance.value = value
    prefs.edit().putBoolean(KEY_GLASS_PERFORMANCE, value).apply()
}

internal fun AppSettings.setProgressiveBlurImpl(value: Boolean) {
    progressiveBlur.value = value
    prefs.edit().putBoolean(KEY_PROGRESSIVE_BLUR, value).apply()
}

internal fun AppSettings.setHighPerformanceModeImpl(value: Boolean) {
    highPerformanceMode.value = value
    if (value) {
        reduceAnimation.value = false
        reduceDynamicBlur.value = false
    }
    val editor = prefs.edit().putBoolean(KEY_HIGH_PERFORMANCE_MODE, value)
    if (value) {
        editor.putBoolean(KEY_REDUCE_ANIMATION, false)
        editor.putBoolean(KEY_REDUCE_BLUR, false)
    }
    editor.apply()
}

internal fun AppSettings.setPerformanceRefreshRateImpl(value: Int) {
    val normalized = normalizePerformanceRefreshRate(value)
    performanceRefreshRate.value = normalized
    prefs.edit().putInt(KEY_PERFORMANCE_REFRESH_RATE, normalized).apply()
}

internal fun AppSettings.setLyricsBlurImpl(value: Boolean) {
    lyricsBlur.value = value
    prefs.edit().putBoolean(KEY_LYRICS_BLUR, value).apply()
}

internal fun AppSettings.setGraphicsShadowsImpl(value: Boolean) {
    graphicsShadows.value = value
    prefs.edit().putBoolean(KEY_GRAPHICS_SHADOWS, value).apply()
}

internal fun AppSettings.setDetailedTexturesImpl(value: Boolean) {
    detailedTextures.value = value
    prefs.edit().putBoolean(KEY_DETAILED_TEXTURES, value).apply()
}

internal fun AppSettings.setMotionFrameRateImpl(value: MotionFrameRate) {
    motionFrameRate.value = value
    prefs.edit().putString(KEY_MOTION_FRAME_RATE, value.name).apply()
}

internal fun AppSettings.setAuroraBackdropImpl(value: Boolean) {
    auroraBackdrop.value = value
    prefs.edit().putBoolean(KEY_AURORA_BACKDROP, value).apply()
}

internal fun AppSettings.setAmbientChromeImpl(value: Boolean) {
    ambientChrome.value = value
    prefs.edit().putBoolean(KEY_AMBIENT_CHROME, value).apply()
}

internal fun AppSettings.setColoredShadowsImpl(value: Boolean) {
    coloredShadows.value = value
    prefs.edit().putBoolean(KEY_COLORED_SHADOWS, value).apply()
}

internal fun AppSettings.setAudioVisualizerImpl(value: Boolean) {
    audioVisualizer.value = value
    prefs.edit().putBoolean(KEY_AUDIO_VISUALIZER, value).apply()
}

/** Sets every effect a graphics preset decides, saved together so a preset is never left half applied. */
internal fun AppSettings.applyGraphicsEffectsImpl(effects: GraphicsEffects) {
    graphicsShadows.value = effects.shadows
    reduceDynamicBlur.value = !effects.blur
    lyricsBlur.value = effects.lyricsBlur
    disableBlendEffects.value = !effects.colorBlending
    animatedCanvas.value = effects.animatedCovers
    detailedTextures.value = effects.detailedTextures
    motionFrameRate.value = effects.motionFrameRate
    liquidGlass.value = effects.liquidGlass
    progressiveBlur.value = effects.progressiveBlur
    auroraBackdrop.value = effects.auroraBackdrop
    ambientChrome.value = effects.ambientChrome
    coloredShadows.value = effects.coloredShadows
    audioVisualizer.value = effects.audioVisualizer
    val editor = prefs.edit()
        .putBoolean(KEY_GRAPHICS_SHADOWS, effects.shadows)
        .putBoolean(KEY_REDUCE_BLUR, !effects.blur)
        .putBoolean(KEY_LYRICS_BLUR, effects.lyricsBlur)
        .putBoolean(KEY_DISABLE_BLEND_EFFECTS, !effects.colorBlending)
        .putBoolean(KEY_ANIMATED_CANVAS, effects.animatedCovers)
        .putBoolean(KEY_DETAILED_TEXTURES, effects.detailedTextures)
        .putString(KEY_MOTION_FRAME_RATE, effects.motionFrameRate.name)
        .putBoolean(KEY_LIQUID_GLASS, effects.liquidGlass)
        .putBoolean(KEY_PROGRESSIVE_BLUR, effects.progressiveBlur)
        .putBoolean(KEY_AURORA_BACKDROP, effects.auroraBackdrop)
        .putBoolean(KEY_AMBIENT_CHROME, effects.ambientChrome)
        .putBoolean(KEY_COLORED_SHADOWS, effects.coloredShadows)
        .putBoolean(KEY_AUDIO_VISUALIZER, effects.audioVisualizer)
    if (!effects.blur) {
        // The two exclude each other, as in setReduceDynamicBlur.
        highPerformanceMode.value = false
        editor.putBoolean(KEY_HIGH_PERFORMANCE_MODE, false)
    }
    editor.apply()
}

internal fun AppSettings.setLyricsOffsetMsImpl(value: Int) {
    val normalized = value.coerceIn(MIN_LYRICS_OFFSET_MS, MAX_LYRICS_OFFSET_MS)
    if (lyricsOffsetMs.value == normalized) return
    lyricsOffsetMs.value = normalized
    prefs.edit().putInt(KEY_LYRICS_OFFSET_MS, normalized).apply()
}

/** Combined global + per-song lyrics timing offset for [songId], clamped to valid bounds. */
internal fun AppSettings.effectiveLyricsOffsetForImpl(songId: String): Int =
    (lyricsOffsetMs.value + (perSongLyricsOffsets.value[songId] ?: 0))
        .coerceIn(MIN_LYRICS_OFFSET_MS, MAX_LYRICS_OFFSET_MS)

/** Blank restores "follow the app language"; see [translationLanguage]. */
internal fun AppSettings.setTranslationLanguageImpl(value: String) {
    translationLanguage.value = value
    prefs.edit().putString(KEY_TRANSLATION_LANGUAGE, value).apply()
}

internal fun AppSettings.setAutoTranslateLyricsImpl(value: Boolean) {
    autoTranslateLyrics.value = value
    prefs.edit().putBoolean(KEY_AUTO_TRANSLATE_LYRICS, value).apply()
}

internal fun AppSettings.setAutoRomanizeLyricsImpl(value: Boolean) {
    autoRomanizeLyrics.value = value
    prefs.edit().putBoolean(KEY_AUTO_ROMANIZE_LYRICS, value).apply()
}

internal fun AppSettings.setSwapTranslatedLyricsImpl(value: Boolean) {
    swapTranslatedLyrics.value = value
    prefs.edit().putBoolean(KEY_SWAP_TRANSLATED_LYRICS, value).apply()
}

internal fun AppSettings.setSyncedLyricsImpl(value: Boolean) {
    syncedLyrics.value = value
    prefs.edit().putBoolean(KEY_SYNCED_LYRICS, value).apply()
}

internal fun AppSettings.setLyricsSourcesImpl(value: Set<LyricsSource>) {
    lyricsSources.value = value
    prefs.edit()
        .putString(KEY_LYRICS_SOURCES, value.joinToString(",") { it.name })
        // Everything that was on the list this choice was made from, so a
        // later build can tell a source the user turned off from one they
        // have never been shown. See [readLyricsSources].
        .putString(KEY_LYRICS_SOURCES_SEEN, LyricsSource.offered.joinToString(",") { it.name })
        .apply()
}

/**
 * Stored as a joined list of names rather than a string set: a name that
 * no longer exists — a source dropped in a later build — has to fall out
 * quietly, and the default when nothing has been saved is "all of them",
 * which a missing key and an empty set would otherwise be unable to tell
 * apart.
 *
 * A source *added* by an upgrade is enabled rather than left out. Absence
 * from a saved list is a decision only about the sources that list was
 * chosen from; a new one was never on it, so its absence says nothing, and
 * treating it as "off" would ship a source nobody could discover without
 * first going and looking for it. [KEY_LYRICS_SOURCES_SEEN] is what makes
 * the two cases distinguishable — before it existed, [LEGACY_SOURCES]
 * stands in as the list of everything there was to have an opinion about.
 */
internal fun AppSettings.readLyricsSources(): Set<LyricsSource> {
    val stored = prefs.getString(KEY_LYRICS_SOURCES, null)
        ?: return LyricsSource.offered.toSet()
    val chosen = stored.split(",").toSources()
    val seen = prefs.getString(KEY_LYRICS_SOURCES_SEEN, null)
        ?.split(",")?.toSources()
        ?: LEGACY_SOURCES
    return (chosen + LyricsSource.entries.filter { it !in seen }).filterNot { it.hidden }.toSet()
}

internal fun List<String>.toSources(): Set<LyricsSource> =
    mapNotNull { name -> LyricsSource.entries.firstOrNull { it.name == name } }.toSet()

internal fun AppSettings.setLyricsSourceOrderImpl(value: List<LyricsSource>) {
    lyricsSourceOrder.value = value
    prefs.edit().putString(KEY_LYRICS_SOURCE_ORDER, value.joinToString(",") { it.name }).apply()
}

/**
 * A named source dropped from the stored order — an upgrade removed or
 * hid it since it was saved — falls out on read; one added since slots in
 * after its declared neighbour (see [LyricsSource.ordered]), so a fresh
 * install and an upgraded one agree on where a new source lands until the
 * user says otherwise.
 */
internal fun AppSettings.readLyricsSourceOrder(): List<LyricsSource> {
    val stored = prefs.getString(KEY_LYRICS_SOURCE_ORDER, null)
        ?: return LyricsSource.offered
    val saved = stored.split(",")
        .mapNotNull { name -> LyricsSource.entries.firstOrNull { it.name == name } }
    return LyricsSource.ordered(saved)
}

/**
 * Restores the source list and order from a fresh install. [syncedLyrics] itself is left alone —
 * this is "start over on *which* lyrics", not "turn lyrics off".
 */
internal fun AppSettings.resetLyricsSourceSettingsImpl() {
    setLyricsSources(LyricsSource.offered.toSet())
    setLyricsSourceOrder(LyricsSource.offered)
}

internal fun AppSettings.setAnimatedCanvasImpl(value: Boolean) {
    animatedCanvas.value = value
    prefs.edit().putBoolean(KEY_ANIMATED_CANVAS, value).apply()
}

internal fun AppSettings.setCanvasOverCellularImpl(value: Boolean) {
    canvasOverCellular.value = value
    prefs.edit().putBoolean(KEY_CANVAS_OVER_CELLULAR, value).apply()
}

internal fun AppSettings.setDisableSpotifyCanvasImpl(value: Boolean) {
    disableSpotifyCanvas.value = value
    updateEffectiveSpotifyCanvasSettings()
    prefs.edit().putBoolean(KEY_DISABLE_SPOTIFY_CANVAS, value).apply()
}

internal fun AppSettings.setSpotifyCanvasAutoHideImpl(value: Boolean) {
    spotifyCanvasAutoHide.value = value
    updateEffectiveSpotifyCanvasSettings()
    prefs.edit().putBoolean(KEY_SPOTIFY_CANVAS_AUTO_HIDE, value).apply()
}

internal fun AppSettings.setPrioritizeSpotifyCanvasImpl(value: Boolean) {
    prioritizeSpotifyCanvas.value = value
    updateEffectiveSpotifyCanvasSettings()
    prefs.edit().putBoolean(KEY_PRIORITIZE_SPOTIFY_CANVAS, value).apply()
}

internal fun AppSettings.setSignatureApiEnabledImpl(value: Boolean) {
    signatureApiEnabled.value = value
    prefs.edit().putBoolean(KEY_SIGNATURE_API_ENABLED, value).apply()
}

/** Normalizes (trim + strip trailing slash); blank forgets the provider. */
internal fun AppSettings.setSignatureApiUrlImpl(value: String) {
    val normalized = normalizeSignatureApiUrl(value)
    signatureApiUrl.value = normalized
    prefs.edit().putString(KEY_SIGNATURE_API_URL, normalized).apply()
}

internal fun AppSettings.setFullBleedArtworkImpl(value: Boolean) {
    fullBleedArtwork.value = value
    prefs.edit().putBoolean(KEY_FULL_BLEED_ARTWORK, value).apply()
}

internal fun AppSettings.setNativeAspectArtworkImpl(value: Boolean) {
    nativeAspectArtwork.value = value
    prefs.edit().putBoolean(KEY_NATIVE_ASPECT_ARTWORK, value).apply()
}

internal fun AppSettings.setFullBleedDetailArtworkImpl(value: Boolean) {
    fullBleedDetailArtwork.value = value
    prefs.edit().putBoolean(KEY_FULL_BLEED_DETAIL_ARTWORK, value).apply()
}

internal fun AppSettings.setDetailMeshBackgroundImpl(value: Boolean) {
    detailMeshBackground.value = value
    prefs.edit().putBoolean(KEY_DETAIL_MESH_BACKGROUND, value).apply()
}

internal fun AppSettings.applyNowPlayingLayoutSettingsImpl(layout: NowPlayingLayout, defaultHideVolume: Boolean, vinylHideVolume: Boolean, posterHideVolume: Boolean, fullBleed: Boolean, theme: PlayerTheme, coverOverCellular: Boolean, canvasAutoHide: Boolean, tapeDeckHideVolume: Boolean, speakerHideVolume: Boolean, nativeAspect: Boolean, seekbarStyle: SeekbarStyle, vinylTheme: PlayerTheme, posterTheme: PlayerTheme, tapeDeckTheme: PlayerTheme, speakerTheme: PlayerTheme, extensionLayout: String?, extensionHideVolume: Map<String, Boolean>, spectrumHideVolume: Boolean = hideSpectrumVolumeBar.value, spectrumTheme: PlayerTheme = spectrumPlayerTheme.value) {
    prefs.edit()
        .putString(KEY_NOW_PLAYING_LAYOUT, layout.name)
        // Null removes it.
        .putString(KEY_NOW_PLAYING_EXTENSION_LAYOUT, extensionLayout)
        .putString(KEY_EXTENSION_LAYOUT_HIDE_VOLUME, writeExtensionLayoutValues(extensionHideVolume))
        .putBoolean(KEY_HIDE_VOLUME_BAR, defaultHideVolume)
        .putBoolean(KEY_HIDE_VINYL_VOLUME_BAR, vinylHideVolume)
        .putBoolean(KEY_HIDE_POSTER_VOLUME_BAR, posterHideVolume)
        .putBoolean(KEY_HIDE_TAPE_DECK_VOLUME_BAR, tapeDeckHideVolume)
        .putBoolean(KEY_HIDE_SPEAKER_VOLUME_BAR, speakerHideVolume)
        .putBoolean(KEY_HIDE_SPECTRUM_VOLUME_BAR, spectrumHideVolume)
        .putBoolean(KEY_FULL_BLEED_ARTWORK, fullBleed)
        .putBoolean(KEY_NATIVE_ASPECT_ARTWORK, nativeAspect)
        .putString(KEY_PLAYER_THEME, theme.name)
        .putString(KEY_VINYL_PLAYER_THEME, vinylTheme.name)
        .putString(KEY_POSTER_PLAYER_THEME, posterTheme.name)
        .putString(KEY_TAPE_DECK_PLAYER_THEME, tapeDeckTheme.name)
        .putString(KEY_SPEAKER_PLAYER_THEME, speakerTheme.name)
        .putString(KEY_SPECTRUM_PLAYER_THEME, spectrumTheme.name)
        .putString(KEY_SEEKBAR_STYLE, seekbarStyle.name)
        .putBoolean(KEY_CANVAS_OVER_CELLULAR, coverOverCellular)
        .putBoolean(KEY_SPOTIFY_CANVAS_AUTO_HIDE, canvasAutoHide)
        .apply()
    hideVolumeBar.value = defaultHideVolume
    hideVinylVolumeBar.value = vinylHideVolume
    hidePosterVolumeBar.value = posterHideVolume
    hideTapeDeckVolumeBar.value = tapeDeckHideVolume
    hideSpeakerVolumeBar.value = speakerHideVolume
    extensionLayoutHideVolume.value = extensionHideVolume
    hideSpectrumVolumeBar.value = spectrumHideVolume
    fullBleedArtwork.value = fullBleed
    nativeAspectArtwork.value = nativeAspect
    playerTheme.value = theme
    vinylPlayerTheme.value = vinylTheme
    posterPlayerTheme.value = posterTheme
    tapeDeckPlayerTheme.value = tapeDeckTheme
    speakerPlayerTheme.value = speakerTheme
    spectrumPlayerTheme.value = spectrumTheme
    this.seekbarStyle.value = seekbarStyle
    canvasOverCellular.value = coverOverCellular
    spotifyCanvasAutoHide.value = canvasAutoHide
    updateEffectiveSpotifyCanvasSettings()
    nowPlayingLayout.value = layout
    nowPlayingExtensionLayout.value = extensionLayout
    onVisualAppearanceChanged?.invoke()
}

internal fun AppSettings.setSeekbarStyleImpl(value: SeekbarStyle) {
    if (seekbarStyle.value == value) return
    seekbarStyle.value = value
    prefs.edit().putString(KEY_SEEKBAR_STYLE, value.name).apply()
}

internal fun AppSettings.setNowPlayingLayoutImpl(value: NowPlayingLayout) {
    // The same one as before is still a change if an extension's layout was chosen over it.
    if (nowPlayingLayout.value == value && nowPlayingExtensionLayout.value == null) return
    nowPlayingLayout.value = value
    nowPlayingExtensionLayout.value = null
    prefs.edit().putString(KEY_NOW_PLAYING_LAYOUT, value.name).remove(KEY_NOW_PLAYING_EXTENSION_LAYOUT).apply()
    onVisualAppearanceChanged?.invoke()
}

/** The built-in layout stays as it is, for whenever the extension isn't there. */
internal fun AppSettings.setNowPlayingExtensionLayoutImpl(key: String) {
    if (nowPlayingExtensionLayout.value == key) return
    nowPlayingExtensionLayout.value = key
    prefs.edit().putString(KEY_NOW_PLAYING_EXTENSION_LAYOUT, key).apply()
}

internal fun AppSettings.setPosterVisualizerImpl(enabled: Boolean) {
    if (posterVisualizer.value == enabled) return
    posterVisualizer.value = enabled
    prefs.edit().putBoolean(KEY_POSTER_VISUALIZER, enabled).apply()
}

internal fun AppSettings.setPosterInteractiveLyricsImpl(enabled: Boolean) {
    if (posterInteractiveLyrics.value == enabled) return
    posterInteractiveLyrics.value = enabled
    prefs.edit().putBoolean(KEY_POSTER_INTERACTIVE_LYRICS, enabled).apply()
}

internal fun AppSettings.setPosterWordZoomImpl(enabled: Boolean) {
    if (posterWordZoom.value == enabled) return
    posterWordZoom.value = enabled
    prefs.edit().putBoolean(KEY_POSTER_WORD_ZOOM, enabled).apply()
}

internal fun AppSettings.setPosterAnimatedArtworkImpl(enabled: Boolean) {
    if (posterAnimatedArtwork.value == enabled) return
    posterAnimatedArtwork.value = enabled
    prefs.edit().putBoolean(KEY_POSTER_ANIMATED_ARTWORK, enabled).apply()
}

internal fun AppSettings.setTapeDeckWholeReelsImpl(enabled: Boolean) {
    if (tapeDeckWholeReels.value == enabled) return
    tapeDeckWholeReels.value = enabled
    prefs.edit().putBoolean(KEY_TAPE_DECK_WHOLE_REELS, enabled).apply()
    onVisualAppearanceChanged?.invoke()
}

internal fun AppSettings.setTapeDeckReelsLevelImpl(enabled: Boolean) {
    if (tapeDeckReelsLevel.value == enabled) return
    tapeDeckReelsLevel.value = enabled
    prefs.edit().putBoolean(KEY_TAPE_DECK_REELS_LEVEL, enabled).apply()
    onVisualAppearanceChanged?.invoke()
}

internal fun AppSettings.setTapeDeckAppearanceImpl(value: TapeDeckAppearance) {
    if (tapeDeckAppearance.value == value) return
    tapeDeckAppearance.value = value
    prefs.edit()
        .putString(TAPE_DECK_REEL_FINISH, value.finish.name)
        .putString(TAPE_DECK_COLOR_MODE, value.colorMode.name)
        .putInt(TAPE_DECK_CUSTOM_COLOR, value.customColor)
        .putString(TAPE_DECK_TAPE_COLOR, value.tape.name)
        .putString(TAPE_DECK_ALBUM_COVER, value.cover.name)
        .apply()
    onVisualAppearanceChanged?.invoke()
}

internal fun AppSettings.setSpeakerAppearanceImpl(value: SpeakerAppearance) {
    if (speakerAppearance.value == value) return
    speakerAppearance.value = value
    prefs.edit()
        .putString(SPEAKER_CONE_FINISH, value.finish.name)
        .putString(SPEAKER_COLOR_MODE, value.colorMode.name)
        .putInt(SPEAKER_CUSTOM_COLOR, value.customColor)
        .putBoolean(SPEAKER_FULL, value.fullSpeaker)
        .putBoolean(SPEAKER_MOVE_WITH_MUSIC, value.moveWithMusic)
        .apply()
    onVisualAppearanceChanged?.invoke()
}

internal fun AppSettings.setSpectrumAppearanceImpl(value: SpectrumAppearance) {
    if (spectrumAppearance.value == value) return
    spectrumAppearance.value = value
    prefs.edit()
        .putString(SPECTRUM_COLOR_MODE, value.colorMode.name)
        .putString(SPECTRUM_STYLE, value.style.name)
        .putInt(SPECTRUM_CUSTOM_COLOR, value.customColor)
        .putBoolean(SPECTRUM_SHOW_PEAK_HOLD, value.showPeakHold)
        .apply()
    onVisualAppearanceChanged?.invoke()
}

internal fun AppSettings.setVinylLandscapeFullDiscImpl(enabled: Boolean) {
    if (vinylLandscapeFullDisc.value == enabled) return
    vinylLandscapeFullDisc.value = enabled
    prefs.edit().putBoolean(KEY_VINYL_LANDSCAPE_FULL_DISC, enabled).apply()
    onVisualAppearanceChanged?.invoke()
}

internal fun AppSettings.setLyricsOffsetForImpl(songId: String, offsetMs: Int) {
    if (songId.isBlank()) return
    val clamped = offsetMs.coerceIn(-5_000, 5_000)
    val updated = LinkedHashMap(perSongLyricsOffsets.value)
    updated.remove(songId)
    if (clamped != 0) {
        updated[songId] = clamped
        while (updated.size > 500) {
            val oldest = updated.keys.firstOrNull() ?: break
            updated.remove(oldest)
        }
    }
    perSongLyricsOffsets.value = updated
    val serialized = updated.entries.joinToString("\n") { "${it.key}=${it.value}" }
    prefs.edit().putString(KEY_PER_SONG_LYRICS_OFFSETS, serialized).apply()
}

internal fun AppSettings.parsePerSongOffsets(raw: String?): Map<String, Int> {
    if (raw.isNullOrBlank()) return emptyMap()
    val out = LinkedHashMap<String, Int>()
    raw.lineSequence().forEach { line ->
        val sep = line.lastIndexOf('=')
        if (sep > 0) {
            val id = line.substring(0, sep)
            val value = line.substring(sep + 1).toIntOrNull()
            if (id.isNotBlank() && value != null && value != 0) {
                out[id] = value.coerceIn(-5_000, 5_000)
            }
        }
    }
    return out
}

internal fun AppSettings.setVinylAppearanceImpl(value: VinylAppearance) {
    if (vinylAppearance.value == value) return
    vinylAppearance.value = value
    val editor = prefs.edit()
        .putString(VINYL_COLOR_MODE, value.colorMode.name)
        .putString(VINYL_FINISH, value.finish.name)
        .putInt(VINYL_CUSTOM_COLOR, value.customColor)
    val secondary = value.secondaryColor
    if (secondary == null) editor.remove(VINYL_SECONDARY_COLOR) else editor.putInt(VINYL_SECONDARY_COLOR, secondary)
    editor.apply()
    onVisualAppearanceChanged?.invoke()
}

internal fun AppSettings.setLyricsStyleImpl(value: LyricsStyle) {
    if (lyricsStyle.value == value) return
    lyricsStyle.value = value
    prefs.edit().putString(KEY_LYRICS_STYLE, value.name).apply()
}

internal fun AppSettings.setShowTotalDurationImpl(value: Boolean) {
    showTotalDuration.value = value
    prefs.edit().putBoolean(KEY_SHOW_TOTAL_DURATION, value).apply()
}

internal fun AppSettings.setPlayerThemeImpl(value: PlayerTheme) {
    if (playerTheme.value == value) return
    playerTheme.value = value
    prefs.edit().putString(KEY_PLAYER_THEME, value.name).apply()
    onVisualAppearanceChanged?.invoke()
}

internal fun AppSettings.setPlayerThemeForImpl(layout: NowPlayingLayout, value: PlayerTheme) {
    val (flow, key) = when (layout) {
        NowPlayingLayout.DEFAULT -> playerTheme to KEY_PLAYER_THEME
        NowPlayingLayout.VINYL -> vinylPlayerTheme to KEY_VINYL_PLAYER_THEME
        NowPlayingLayout.POSTER -> posterPlayerTheme to KEY_POSTER_PLAYER_THEME
        NowPlayingLayout.TAPE_DECK -> tapeDeckPlayerTheme to KEY_TAPE_DECK_PLAYER_THEME
        NowPlayingLayout.SPEAKER -> speakerPlayerTheme to KEY_SPEAKER_PLAYER_THEME
        NowPlayingLayout.SPECTRUM -> spectrumPlayerTheme to KEY_SPECTRUM_PLAYER_THEME
        NowPlayingLayout.EXTENSION -> return
    }
    if (flow.value == value) return
    flow.value = value
    prefs.edit().putString(key, value.name).apply()
    onVisualAppearanceChanged?.invoke()
}

internal fun AppSettings.setLastPlayerScreenImpl(value: LastPlayerScreen) {
    if (lastPlayerScreen.value == value) return
    lastPlayerScreen.value = value
    prefs.edit().putString(KEY_LAST_PLAYER_SCREEN, value.name).apply()
}
