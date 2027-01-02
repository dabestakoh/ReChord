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


internal fun AppSettings.setContinueNextAlbumImpl(value: Boolean) {
    continueNextAlbum.value = value
    prefs.edit().putBoolean(KEY_CONTINUE_NEXT_ALBUM, value).apply()
}

internal fun AppSettings.setPlayAlongsideOtherAppsImpl(value: Boolean) {
    playAlongsideOtherApps.value = value
    if (isPrefsInitialized()) prefs.edit().putBoolean(KEY_PLAY_ALONGSIDE_OTHER_APPS, value).apply()
}

fun AppSettings.setSeekIncrementSeconds(value: Int) {
    val normalized = value.coerceIn(MIN_SEEK_INCREMENT_SECONDS, MAX_SEEK_INCREMENT_SECONDS)
    seekIncrementSeconds.value = normalized
    if (isPrefsInitialized()) prefs.edit().putInt(KEY_SEEK_INCREMENT_SECONDS, normalized).apply()
}

fun AppSettings.setDoubleTapArtworkToSeek(value: Boolean) {
    doubleTapArtworkToSeek.value = value
    if (isPrefsInitialized()) prefs.edit().putBoolean(KEY_DOUBLE_TAP_ARTWORK_TO_SEEK, value).apply()
}

internal fun AppSettings.setRepeatModeImpl(value: Int) {
    repeatMode.value = value
    prefs.edit().putInt(KEY_REPEAT_MODE, value).apply()
}

internal fun AppSettings.setAudioQualityWifiImpl(value: AudioQuality) {
    audioQualityWifi.value = value
    prefs.edit().putString(KEY_QUALITY_WIFI, value.name).apply()
}

internal fun AppSettings.setAudioQualityCellularImpl(value: AudioQuality) {
    audioQualityCellular.value = value
    prefs.edit().putString(KEY_QUALITY_CELLULAR, value.name).apply()
}

internal fun AppSettings.setUpgradeLengthSlackSecondsImpl(value: Int) {
    val normalized = value.coerceIn(
        MIN_UPGRADE_LENGTH_SLACK_SECONDS,
        MAX_UPGRADE_LENGTH_SLACK_SECONDS,
    )
    upgradeLengthSlackSeconds.value = normalized
    prefs.edit().putInt(KEY_UPGRADE_LENGTH_SLACK_SECONDS, normalized).apply()
}

internal fun AppSettings.setDownloadQualityImpl(value: DownloadQuality) {
    downloadQuality.value = value
    prefs.edit().putString(KEY_QUALITY_DOWNLOAD, value.name).apply()
}

internal fun AppSettings.setWifiOnlyDownloadsImpl(value: Boolean) {
    wifiOnlyDownloads.value = value
    prefs.edit().putBoolean(KEY_WIFI_ONLY_DOWNLOADS, value).apply()
}

internal fun AppSettings.setCrossfadeSecondsImpl(value: Int) {
    crossfadeSeconds.value = value
    prefs.edit().putInt(KEY_CROSSFADE, value).apply()
}

internal fun AppSettings.setPlaybackFadeMsImpl(value: Int) {
    val clamped = sanitizePlaybackFadeMs(value)
    playbackFadeMs.value = clamped
    prefs.edit().putInt(KEY_PLAYBACK_FADE_MS, clamped).apply()
}

internal fun AppSettings.sanitizePlaybackFadeMs(value: Int): Int {
    val bounded = value.coerceIn(0, 1000)
    return ((bounded + 50) / 100) * 100
}

internal fun AppSettings.setSmartFadeEnabledImpl(value: Boolean) {
    if (smartFadeEnabled.value != value) {
        val previous = _autoMixArtwork.value
        _autoMixArtwork.value = previous.copy(
            skipArtworkThrough = artworkCutoff(previous.skipArtworkThrough),
            skipMiniThrough = artworkCutoff(previous.skipMiniThrough),
        )
    }
    smartFadeEnabled.value = value
    prefs.edit().putBoolean(KEY_SMART_FADE, value).apply()
}

internal fun AppSettings.setAutoMixArtTransitionImpl(value: Boolean) {
    val previous = _autoMixArtwork.value
    if (previous.artTransition == value) return
    _autoMixArtwork.value = previous.copy(
        artTransition = value,
        skipArtworkThrough = artworkCutoff(previous.skipArtworkThrough),
    )
    prefs.edit().putBoolean(KEY_AUTOMIX_ART_TRANSITION, value).apply()
}

internal fun AppSettings.setAutoMixMiniPlayerTransitionImpl(value: Boolean) {
    val previous = _autoMixArtwork.value
    if (previous.miniPlayerTransition == value) return
    _autoMixArtwork.value = previous.copy(
        miniPlayerTransition = value,
        skipMiniThrough = artworkCutoff(previous.skipMiniThrough),
    )
    prefs.edit().putBoolean(KEY_AUTOMIX_MINI_ART_TRANSITION, value).apply()
}

// At either edge, skip the generation already in flight. Even a rapid
// off/on round trip cannot revive the artwork on a renderer just mounting.
internal fun AppSettings.artworkCutoff(previous: Long): Long =
    maxOf(previous, AutoMixVisualFeed.state.value?.generation ?: 0L)

internal fun AppSettings.setSleepTimerFadeOutImpl(value: Boolean) {
    sleepTimerFadeOut.value = value
    prefs.edit().putBoolean(KEY_SLEEP_TIMER_FADE_OUT, value).apply()
}

internal fun AppSettings.setAutomixPerformanceModeImpl(value: AutomixPerformanceMode) {
    automixPerformanceMode.value = value
    prefs.edit().putString(KEY_AUTOMIX_PERFORMANCE_MODE, value.name).apply()
}

internal fun AppSettings.setAutomixStylePresetImpl(value: AutomixStylePreset) {
    automixStylePreset.value = value
    prefs.edit().putString(KEY_AUTOMIX_STYLE_PRESET, value.name).apply()
}

internal fun AppSettings.setAutomixLoudnessMatchImpl(value: Boolean) {
    automixLoudnessMatch.value = value
    prefs.edit().putBoolean(KEY_AUTOMIX_LOUDNESS_MATCH, value).apply()
}

internal fun AppSettings.setAutomixHarmonicAwareImpl(value: Boolean) {
    automixHarmonicAware.value = value
    prefs.edit().putBoolean(KEY_AUTOMIX_HARMONIC_AWARE, value).apply()
}

internal fun AppSettings.setAutomixLiveBadgeImpl(value: Boolean) {
    automixLiveBadge.value = value
    prefs.edit().putBoolean(KEY_AUTOMIX_LIVE_BADGE, value).apply()
}

internal fun AppSettings.setAutomixSmartQueueOrderImpl(value: Boolean) {
    automixSmartQueueOrder.value = value
    prefs.edit().putBoolean(KEY_AUTOMIX_SMART_QUEUE_ORDER, value).apply()
}

internal fun AppSettings.setSkipSilenceImpl(value: Boolean) {
    skipSilence.value = value
    prefs.edit().putBoolean(KEY_SKIP_SILENCE, value).apply()
}

internal fun AppSettings.setDolbyAtmosImpl(value: Boolean) {
    dolbyAtmos.value = value
    prefs.edit().putBoolean(KEY_DOLBY_ATMOS, value).apply()
}

internal fun AppSettings.effectiveBitPerfectModeImpl(): BitPerfectMode =
    if (dolbyAtmos.value) BitPerfectMode.OFF else bitPerfectMode.value

internal fun AppSettings.resolveDirectSourceAndSeamlessImpl(savedDirectSource: Boolean?, savedSeamlessUpgrade: Boolean): Pair<Boolean, Boolean> {
    val direct = savedDirectSource ?: !savedSeamlessUpgrade
    val seamless = savedSeamlessUpgrade && !direct
    return direct to seamless
}

internal fun AppSettings.setDirectSourceStreamImpl(value: Boolean) {
    val edit = prefs.edit().putBoolean(KEY_DIRECT_SOURCE_STREAM, value)
    if (value) {
        seamlessQualityUpgrade.value = false
        edit.putBoolean(KEY_SEAMLESS_QUALITY_UPGRADE, false)
    }
    directSourceStream.value = value
    edit.apply()
}

internal fun AppSettings.setSeamlessQualityUpgradeImpl(value: Boolean) {
    val edit = prefs.edit().putBoolean(KEY_SEAMLESS_QUALITY_UPGRADE, value)
    if (value) {
        directSourceStream.value = false
        edit.putBoolean(KEY_DIRECT_SOURCE_STREAM, false)
    }
    seamlessQualityUpgrade.value = value
    edit.apply()
}

internal fun AppSettings.setSpatialAudioImpl(value: Boolean) {
    spatialAudio.value = value
    prefs.edit().putBoolean(KEY_SPATIAL_AUDIO, value).apply()
}

internal fun AppSettings.setEqualizerEnabledImpl(value: Boolean) {
    equalizerEnabled.value = value
    prefs.edit().putBoolean(KEY_EQ_ENABLED, value).apply()
}

internal fun AppSettings.setEqualizerModeImpl(value: EqualizerMode) {
    equalizerMode.value = value
    prefs.edit().putString(KEY_EQ_MODE, value.name).apply()
}

internal fun AppSettings.setEqualizerToneImpl(x: Int, y: Int) {
    val steps = EqLayout.TONE_STEPS
    val clampedX = x.coerceIn(-steps, steps)
    val clampedY = y.coerceIn(-steps, steps)
    equalizerToneX.value = clampedX
    equalizerToneY.value = clampedY
    prefs.edit().putInt(KEY_EQ_TONE_X, clampedX).putInt(KEY_EQ_TONE_Y, clampedY).apply()
}

internal fun AppSettings.setEqualizerFocusedImpl(value: Boolean) {
    equalizerFocused.value = value
    prefs.edit().putBoolean(KEY_EQ_FOCUSED, value).apply()
}

internal fun AppSettings.setEqualizerBalanceImpl(value: Float) {
    val clamped = if (!value.isFinite()) 0f else value.coerceIn(-1f, 1f)
    equalizerBalance.value = clamped
    prefs.edit().putFloat(KEY_EQ_BALANCE, clamped).apply()
}

internal fun AppSettings.setEqualizerBandsImpl(values: List<Float>) {
    val clamped = List(EqLayout.MANUAL_COUNT) {
        val raw = values.getOrElse(it) { 0f }
        if (!raw.isFinite()) 0f else raw.coerceIn(-EqLayout.MANUAL_RANGE_DB, EqLayout.MANUAL_RANGE_DB)
    }
    equalizerBands.value = clamped
    equalizerPreset.value = EqualizerPreset.matching(clamped)
    prefs.edit().putString(KEY_EQ_BANDS, clamped.joinToString(",")).apply()
}

internal fun AppSettings.setEqualizerPreampDbImpl(value: Float) {
    val clamped = if (!value.isFinite()) 0f else value.coerceIn(-EqLayout.PREAMP_RANGE_DB, EqLayout.PREAMP_RANGE_DB)
    equalizerPreampDb.value = clamped
    prefs.edit().putFloat(KEY_EQ_PREAMP_DB, clamped).apply()
}

internal fun AppSettings.setEqualizerAutoPreampImpl(value: Boolean) {
    equalizerAutoPreamp.value = value
    prefs.edit().putBoolean(KEY_EQ_AUTO_PREAMP, value).apply()
}

internal fun AppSettings.setEqualizerLimiterImpl(value: Boolean) {
    equalizerLimiter.value = value
    prefs.edit().putBoolean(KEY_EQ_LIMITER, value).apply()
}

/** Applies a built-in preset's curve (and resets manual preamp to 0 dB). */
internal fun AppSettings.setEqualizerPresetImpl(preset: EqualizerPreset) {
    if (preset == EqualizerPreset.CUSTOM) return
    setEqualizerPreampDb(0f)
    setEqualizerBands(preset.bands)
}

internal fun AppSettings.saveCustomEqualizerPresetImpl(name: String, bands: List<Float>, preampDb: Float): com.music.bitchord.playback.CustomEqualizerPreset? {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return null
    val clampedBands = com.music.bitchord.playback.migrateEqualizerBands(bands)
    val clampedPreamp = preampDb.coerceIn(-EqLayout.PREAMP_RANGE_DB, EqLayout.PREAMP_RANGE_DB)
    val existing = equalizerCustomPresets.value.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
    val preset = com.music.bitchord.playback.CustomEqualizerPreset(
        id = existing?.id ?: "eq_${System.currentTimeMillis()}_${(trimmed.hashCode().toUInt()).toString(36)}",
        name = trimmed,
        bandsDb = clampedBands,
        preampDb = clampedPreamp,
    )
    val updated = listOf(preset) + equalizerCustomPresets.value.filterNot { it.id == preset.id }
    equalizerCustomPresets.value = updated
    persistCustomEqualizerPresets(updated)
    return preset
}

internal fun AppSettings.renameCustomEqualizerPresetImpl(id: String, newName: String) {
    val trimmed = newName.trim()
    if (trimmed.isEmpty()) return
    if (equalizerCustomPresets.value.any { it.id != id && it.name.equals(trimmed, ignoreCase = true) }) return
    val updated = equalizerCustomPresets.value.map {
        if (it.id == id) it.copy(name = trimmed) else it
    }
    equalizerCustomPresets.value = updated
    persistCustomEqualizerPresets(updated)
}

internal fun AppSettings.deleteCustomEqualizerPresetImpl(id: String) {
    val updated = equalizerCustomPresets.value.filterNot { it.id == id }
    equalizerCustomPresets.value = updated
    persistCustomEqualizerPresets(updated)
}

internal fun AppSettings.applyCustomEqualizerPresetImpl(preset: com.music.bitchord.playback.CustomEqualizerPreset) {
    setEqualizerPreampDb(preset.preampDb)
    setEqualizerBands(preset.bandsDb)
}

internal fun AppSettings.activePeqProfileImpl(): com.music.bitchord.playback.PeqProfile? {
    val id = equalizerActivePeqId.value ?: return equalizerPeqProfiles.value.firstOrNull()
    return equalizerPeqProfiles.value.firstOrNull { it.id == id }
        ?: equalizerPeqProfiles.value.firstOrNull()
}

internal fun AppSettings.importPeqProfilesImpl(incoming: List<com.music.bitchord.playback.PeqProfile>): com.music.bitchord.playback.PeqProfile? {
    if (incoming.isEmpty()) return null
    val current = equalizerPeqProfiles.value.toMutableList()
    var firstImported: com.music.bitchord.playback.PeqProfile? = null
    for (raw in incoming) {
        val trimmedName = raw.name.trim().ifEmpty { "Imported PEQ" }
        val existingIdx = current.indexOfFirst { it.name.equals(trimmedName, ignoreCase = true) }
        val profile = if (existingIdx >= 0) {
            raw.copy(id = current[existingIdx].id, name = trimmedName)
        } else {
            val uniqueId = if (current.any { it.id == raw.id }) {
                "${raw.id}_${System.nanoTime().toString(36)}"
            } else {
                raw.id
            }
            raw.copy(id = uniqueId, name = trimmedName)
        }
        if (existingIdx >= 0) current.removeAt(existingIdx)
        current.add(0, profile)
        if (firstImported == null) firstImported = profile
    }
    equalizerPeqProfiles.value = current
    persistPeqProfiles(current)
    firstImported?.let { setActivePeqProfile(it.id) }
    return firstImported
}

internal fun AppSettings.setActivePeqProfileImpl(id: String?) {
    equalizerActivePeqId.value = id
    if (isPrefsInitialized()) {
        // Store "" for explicit flat/unbound default so KEY_EQ_ACTIVE_PEQ_ID stays present
        // and AppSettingsReader distinguishes explicit flat from a pre-AutoEQ legacy upgrade.
        prefs.edit().putString(KEY_EQ_ACTIVE_PEQ_ID, id ?: "").apply()
    }
}

internal fun AppSettings.renamePeqProfileImpl(id: String, newName: String) {
    val trimmed = newName.trim()
    if (trimmed.isEmpty()) return
    if (equalizerPeqProfiles.value.any { it.id != id && it.name.equals(trimmed, ignoreCase = true) }) return
    val updated = equalizerPeqProfiles.value.map {
        if (it.id == id) it.copy(name = trimmed) else it
    }
    equalizerPeqProfiles.value = updated
    persistPeqProfiles(updated)
}

internal fun AppSettings.deletePeqProfileImpl(id: String) {
    val updated = equalizerPeqProfiles.value.filterNot { it.id == id }
    equalizerPeqProfiles.value = updated
    persistPeqProfiles(updated)
    val validIds = updated.mapTo(HashSet()) { it.id }
    val prunedBindings = DeviceEqProfiles.pruneDanglingBindings(equalizerDeviceProfiles.value, validIds)
    if (prunedBindings != equalizerDeviceProfiles.value) {
        equalizerDeviceProfiles.value = prunedBindings
        persistDeviceEqBindings(prunedBindings)
    }
    if (equalizerActivePeqId.value == id) {
        val nextFallback = if (prunedBindings.isEmpty()) updated.firstOrNull()?.id else null
        setActivePeqProfile(nextFallback)
    }
}

internal fun AppSettings.setEqualizerAutoSwitchByDeviceImpl(value: Boolean) {
    equalizerAutoSwitchByDevice.value = value
    if (isPrefsInitialized()) {
        prefs.edit().putBoolean(KEY_EQ_AUTO_SWITCH_BY_DEVICE, value).apply()
    }
}

internal fun AppSettings.bindPeqProfileToDeviceImpl(device: AudioDeviceIdentity, peqProfileId: String) {
    if (equalizerPeqProfiles.value.none { it.id == peqProfileId }) return
    val updated = DeviceEqProfiles.upsertBinding(equalizerDeviceProfiles.value, device, peqProfileId)
    equalizerDeviceProfiles.value = updated
    persistDeviceEqBindings(updated)
    // Clear active fallback if it pointed to this newly device-bound profile so disconnecting
    // this headset/DAC reverts cleanly instead of leaking its curve onto the phone speaker.
    if (equalizerActivePeqId.value == peqProfileId && equalizerAutoSwitchByDevice.value) {
        setActivePeqProfileImpl(null)
    }
}

internal fun AppSettings.unbindDevicePeqProfileImpl(deviceKey: String) {
    val updated = DeviceEqProfiles.removeBinding(equalizerDeviceProfiles.value, deviceKey)
    if (updated == equalizerDeviceProfiles.value) return
    equalizerDeviceProfiles.value = updated
    persistDeviceEqBindings(updated)
}

internal fun AppSettings.importAndBindPeqProfileImpl(
    profile: com.music.bitchord.playback.PeqProfile,
    device: AudioDeviceIdentity?,
): com.music.bitchord.playback.PeqProfile? {
    val current = equalizerPeqProfiles.value.toMutableList()
    val baseName = profile.name.trim().ifEmpty { "Imported PEQ" }
    // Match strictly by stable ID so importing from AutoEQ never overwrites a user's hand-tuned profile of the same name.
    val existingIdx = current.indexOfFirst { it.id == profile.id }
    val saved = if (existingIdx >= 0) {
        profile.copy(id = current[existingIdx].id, name = current[existingIdx].name)
    } else {
        val uniqueName = disambiguatePeqProfileName(baseName, current)
        profile.copy(name = uniqueName)
    }
    if (existingIdx >= 0) current.removeAt(existingIdx)
    current.add(0, saved)
    equalizerPeqProfiles.value = current
    persistPeqProfiles(current)
    if (device != null) {
        bindPeqProfileToDeviceImpl(device, saved.id)
        // If auto-switch is turned off, also set active fallback so the picked profile is heard immediately.
        if (!equalizerAutoSwitchByDevice.value) {
            setActivePeqProfileImpl(saved.id)
        }
    } else {
        setActivePeqProfileImpl(saved.id)
    }
    return saved
}

internal fun disambiguatePeqProfileName(
    baseName: String,
    existing: List<com.music.bitchord.playback.PeqProfile>,
): String {
    if (existing.none { it.name.equals(baseName, ignoreCase = true) }) return baseName
    var suffix = 1
    while (true) {
        val candidate = if (suffix == 1) "$baseName (AutoEQ)" else "$baseName (AutoEQ $suffix)"
        if (existing.none { it.name.equals(candidate, ignoreCase = true) }) return candidate
        suffix++
    }
}

private fun AppSettings.persistDeviceEqBindings(bindings: List<DeviceEqBinding>) {
    if (!isPrefsInitialized()) return
    runCatching {
        prefs.edit().putString(KEY_EQ_DEVICE_PROFILES, DeviceEqProfiles.serializeBindingsJson(bindings)).apply()
    }
}

internal fun AppSettings.readPeqProfiles(): List<com.music.bitchord.playback.PeqProfile> {
    val raw = prefs.getString(KEY_EQ_PEQ_PROFILES, null) ?: return emptyList()
    return runCatching {
        val arr = org.json.JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("id", "").takeIf { it.isNotBlank() } ?: continue
                val name = obj.optString("name", "").takeIf { it.isNotBlank() } ?: continue
                val rawPreamp = obj.optDouble("preamp", 0.0).toFloat()
                val preamp = if (!rawPreamp.isFinite()) 0f else rawPreamp.coerceIn(-24f, 24f)
                val bandsArr = obj.optJSONArray("bands") ?: continue
                val bands = buildList {
                    for (b in 0 until bandsArr.length().coerceAtMost(com.music.bitchord.playback.MAX_PARAMETRIC_BANDS)) {
                        val bo = bandsArr.optJSONObject(b) ?: continue
                        val kind = runCatching {
                            com.music.bitchord.playback.FilterKind.valueOf(bo.optString("kind", "BELL"))
                        }.getOrDefault(com.music.bitchord.playback.FilterKind.BELL)
                        val freq = bo.optDouble("freq", 1000.0).toFloat()
                            .takeIf { it.isFinite() }?.coerceIn(20f, 20_000f) ?: 1000f
                        val gain = bo.optDouble("gain", 0.0).toFloat()
                            .takeIf { it.isFinite() }?.coerceIn(-24f, 24f) ?: 0f
                        val q = bo.optDouble("q", 0.707).toFloat()
                            .takeIf { it.isFinite() }?.coerceIn(0.1f, 20f) ?: 0.707f
                        add(com.music.bitchord.playback.ParametricBand(kind, freq, gain, q))
                    }
                }
                add(com.music.bitchord.playback.PeqProfile(id, name, preamp, bands))
            }
        }
    }.getOrDefault(emptyList())
}

internal fun AppSettings.persistPeqProfiles(list: List<com.music.bitchord.playback.PeqProfile>) {
    if (!isPrefsInitialized()) return
    runCatching {
        val arr = org.json.JSONArray()
        for (profile in list) {
            val obj = org.json.JSONObject()
            obj.put("id", profile.id)
            obj.put("name", profile.name)
            obj.put("preamp", profile.preampDb.toDouble())
            val bandsArr = org.json.JSONArray()
            for (band in profile.bands) {
                val bo = org.json.JSONObject()
                bo.put("kind", band.kind.name)
                bo.put("freq", band.frequencyHz.toDouble())
                bo.put("gain", band.gainDb.toDouble())
                bo.put("q", band.q.toDouble())
                bandsArr.put(bo)
            }
            obj.put("bands", bandsArr)
            arr.put(obj)
        }
        prefs.edit().putString(KEY_EQ_PEQ_PROFILES, arr.toString()).apply()
    }
}

internal fun AppSettings.readEqualizerBands(): List<Float> {
    val raw = prefs.getString(KEY_EQ_BANDS, null)
    val stored = raw
        ?.split(",")
        ?.mapNotNull { it.trim().toFloatOrNull() }
        .orEmpty()
    val migrated = com.music.bitchord.playback.migrateEqualizerBands(stored)
    if (stored.size == EqLayout.LEGACY_7_BANDS_HZ.size && raw != null) {
        val edit = prefs.edit().putString(KEY_EQ_BANDS, migrated.joinToString(","))
        if (!prefs.contains(KEY_EQ_BANDS_LEGACY_7)) {
            edit.putString(KEY_EQ_BANDS_LEGACY_7, raw)
        }
        edit.apply()
    }
    return migrated
}

internal fun AppSettings.readCustomEqualizerPresets(): List<com.music.bitchord.playback.CustomEqualizerPreset> {
    val raw = prefs.getString(KEY_EQ_CUSTOM_PRESETS, null) ?: return emptyList()
    return runCatching {
        val arr = org.json.JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("id", "").takeIf { it.isNotBlank() } ?: continue
                val name = obj.optString("name", "").takeIf { it.isNotBlank() } ?: continue
                val bandsArr = obj.optJSONArray("bands") ?: continue
                val rawBands = List(bandsArr.length()) { idx -> bandsArr.optDouble(idx, 0.0).toFloat() }
                val bands = com.music.bitchord.playback.migrateEqualizerBands(rawBands)
                val rawPreamp = obj.optDouble("preamp", 0.0).toFloat()
                val preamp = if (!rawPreamp.isFinite()) 0f else rawPreamp.coerceIn(-EqLayout.PREAMP_RANGE_DB, EqLayout.PREAMP_RANGE_DB)
                add(com.music.bitchord.playback.CustomEqualizerPreset(id, name, bands, preamp))
            }
        }
    }.getOrDefault(emptyList())
}

internal fun AppSettings.persistCustomEqualizerPresets(list: List<com.music.bitchord.playback.CustomEqualizerPreset>) {
    if (!isPrefsInitialized()) return
    runCatching {
        val arr = org.json.JSONArray()
        for (preset in list) {
            val obj = org.json.JSONObject()
            obj.put("id", preset.id)
            obj.put("name", preset.name)
            obj.put("preamp", preset.preampDb.toDouble())
            val bandsArr = org.json.JSONArray()
            preset.bandsDb.forEach { bandsArr.put(it.toDouble()) }
            obj.put("bands", bandsArr)
            arr.put(obj)
        }
        prefs.edit().putString(KEY_EQ_CUSTOM_PRESETS, arr.toString()).apply()
    }
}

internal fun AppSettings.setPlaybackSpeedImpl(value: Float) {
    val clamped = com.music.bitchord.playback.PlaybackTuning.clampSpeed(value)
    playbackSpeed.value = clamped
    if (isPrefsInitialized()) prefs.edit().putFloat(KEY_SPEED, clamped).apply()
}

internal fun AppSettings.setPlaybackPitchSemitonesImpl(value: Float) {
    val clamped = com.music.bitchord.playback.PlaybackTuning.clampSemitones(value)
    playbackPitchSemitones.value = clamped
    if (isPrefsInitialized()) prefs.edit().putFloat(KEY_PITCH_SEMITONES, clamped).apply()
}

internal fun AppSettings.setConcertTuningImpl(value: com.music.bitchord.playback.ConcertTuning) {
    concertTuning.value = value
    if (isPrefsInitialized()) prefs.edit().putString(KEY_CONCERT_TUNING, value.name).apply()
}

internal fun AppSettings.resetPlaybackTuningImpl() {
    setPlaybackSpeed(com.music.bitchord.playback.PlaybackTuning.SPEED_DEFAULT)
    setPlaybackPitchSemitones(com.music.bitchord.playback.PlaybackTuning.PITCH_SEMITONES_DEFAULT)
    setConcertTuning(com.music.bitchord.playback.ConcertTuning.STANDARD_440)
}

internal fun AppSettings.effectivePlaybackPitchImpl(): Float =
    com.music.bitchord.playback.PlaybackTuning.effectivePitch(
        semitones = playbackPitchSemitones.value,
        tuning = concertTuning.value,
    )

internal fun AppSettings.setShowNerdStatsImpl(value: Boolean) {
    showNerdStats.value = value
    prefs.edit().putBoolean(KEY_NERD_STATS, value).apply()
}

internal fun AppSettings.setSecureDnsModeImpl(mode: SecureDnsMode) {
    secureDnsMode.value = mode
    prefs.edit().putString(KEY_SECURE_DNS_MODE, mode.name).apply()
    SecureDns.configure(mode, secureDnsCustomUrl.value)
}

internal fun AppSettings.setSecureDnsImpl(mode: SecureDnsMode, customUrl: String) {
    val normalized = if (mode == SecureDnsMode.CUSTOM) {
        SecureDns.normalizeCustomUrl(customUrl).orEmpty()
    } else {
        customUrl.trim()
    }
    secureDnsMode.value = mode
    secureDnsCustomUrl.value = normalized
    prefs.edit()
        .putString(KEY_SECURE_DNS_MODE, mode.name)
        .putString(KEY_SECURE_DNS_CUSTOM_URL, normalized)
        .apply()
    SecureDns.configure(mode, normalized)
}

internal fun AppSettings.setShowBestPartImpl(value: Boolean) {
    showBestPart.value = value
    prefs.edit().putBoolean(KEY_BEST_PART, value).apply()
}

internal fun AppSettings.setShowListenTogetherButtonImpl(value: Boolean) {
    showListenTogetherButton.value = value
    prefs.edit().putBoolean(KEY_LISTEN_TOGETHER_BUTTON, value).apply()
}

internal fun AppSettings.setOutputPcmModeImpl(value: OutputPcmMode) {
    outputPcmMode.value = value
    prefs.edit().putString(KEY_OUTPUT_PCM_MODE, value.name).apply()
}

internal fun AppSettings.setBitPerfectModeImpl(value: BitPerfectMode) {
    val compatible = compatibleBitPerfectMode(value)
    if (compatible != BitPerfectMode.OFF) {
        usbBitPerfectDriver.value = compatible
        prefs.edit().putString(KEY_LAST_USB_DRIVER, compatible.name).apply()
    }
    bitPerfectMode.value = compatible
    prefs.edit().putString(KEY_BIT_PERFECT_MODE, compatible.name).apply()
}

internal fun AppSettings.setBitPerfectEnabledImpl(enabled: Boolean) {
    setBitPerfectMode(if (enabled) usbBitPerfectDriver.value else BitPerfectMode.OFF)
}

internal fun AppSettings.setUsbBitPerfectDriverImpl(driver: BitPerfectMode) {
    val compatible = compatibleBitPerfectMode(driver).takeIf { it != BitPerfectMode.OFF }
        ?: defaultBitPerfectMode()
    usbBitPerfectDriver.value = compatible
    prefs.edit().putString(KEY_LAST_USB_DRIVER, compatible.name).apply()
    if (bitPerfectMode.value != BitPerfectMode.OFF) {
        bitPerfectMode.value = compatible
        prefs.edit().putString(KEY_BIT_PERFECT_MODE, compatible.name).apply()
    }
}

internal fun AppSettings.setWiredHiResDriverImpl(value: WiredHiResDriver) {
    wiredHiResDriver.value = value
    prefs.edit().putString(KEY_WIRED_HIRES_DRIVER, value.name).apply()
}

internal fun AppSettings.setBuiltInDacModeImpl(value: BuiltInDacMode) {
    builtInDacMode.value = value
    prefs.edit().putString(KEY_BUILT_IN_DAC_MODE, value.name).apply()
}

internal fun AppSettings.setUsbSoftwareVolumeImpl(value: Boolean) {
    usbSoftwareVolume.value = value
    prefs.edit().putBoolean("usb_software_volume", value).apply()
}

internal fun AppSettings.setUsbAllowFixedVolumeImpl(value: Boolean) {
    usbAllowFixedVolume.value = value
    prefs.edit().putBoolean(KEY_USB_ALLOW_FIXED_VOLUME, value).apply()
}

internal fun AppSettings.setTvCompanionVolumeControlImpl(value: Boolean) {
    tvCompanionVolumeControl.value = value
    prefs.edit().putBoolean(KEY_TV_COMPANION_VOLUME_CONTROL, value).apply()
}

internal fun AppSettings.setConvertForLimitedDacImpl(value: Boolean) {
    convertForLimitedDac.value = value
    prefs.edit().putBoolean(KEY_CONVERT_FOR_LIMITED_DAC, value).apply()
}

internal fun AppSettings.setUsbDsdModeImpl(value: UsbDsdMode) {
    usbDsdMode.value = value
    prefs.edit().putString(KEY_USB_DSD_MODE, value.name).apply()
}

internal fun AppSettings.setUsbCompatibilityModeImpl(value: UsbCompatibilityMode) {
    usbCompatibilityMode.value = value
    prefs.edit().putString(KEY_USB_COMPATIBILITY_MODE, value.name).apply()
}

internal fun AppSettings.setUsbStrictClockVerificationImpl(value: Boolean) {
    usbStrictClockVerification.value = value
    prefs.edit().putBoolean(KEY_USB_STRICT_CLOCK_VERIFICATION, value).apply()
}

internal fun AppSettings.setUsbBufferProfileImpl(value: UsbBufferProfile) {
    usbBufferProfile.value = value
    prefs.edit().putString(KEY_USB_BUFFER_PROFILE, value.name).apply()
}

internal fun AppSettings.setLoudnessOffOnSpeakerImpl(value: Boolean) {
    loudnessOffOnSpeaker.value = value
    prefs.edit().putBoolean(KEY_LOUDNESS_OFF_ON_SPEAKER, value).apply()
}

internal fun AppSettings.setLoudnessNormalizationImpl(value: Boolean) {
    loudnessNormalization.value = value
    prefs.edit().putBoolean(KEY_LOUDNESS_NORMALIZATION, value).apply()
}

internal fun AppSettings.setReplayGainModeImpl(mode: ReplayGainMode) {
    replayGainMode.value = mode
    prefs.edit().putString(KEY_REPLAYGAIN_MODE, mode.name).apply()
}

internal fun AppSettings.setReplayGainPreampDbImpl(db: Float) {
    // Snap cleanly to 0.5 dB steps within [-6.0, +6.0].
    val snapped = (kotlin.math.round(db.coerceIn(-6f, 6f) * 2f) / 2f)
    replayGainPreampDb.value = snapped
    prefs.edit().putFloat(KEY_REPLAYGAIN_PREAMP_DB, snapped).apply()
}

internal fun AppSettings.setReplayGainPreventClippingImpl(value: Boolean) {
    replayGainPreventClipping.value = value
    prefs.edit().putBoolean(KEY_REPLAYGAIN_PREVENT_CLIPPING, value).apply()
}

internal fun AppSettings.setExportDownloadsImpl(value: Boolean) {
    setDownloadSaveMode(if (value) DownloadSaveMode.MUSIC else DownloadSaveMode.PRIVATE)
}
