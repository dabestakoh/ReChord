package com.music.bitchord.playback.diagnostics

import com.music.bitchord.data.AppDiagnostics
import com.music.bitchord.data.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** The settings that can change how music sounds or whether it stops: names and fixed values only. */
internal object PlaybackSettingsLog {
    private val settings: List<Pair<String, StateFlow<*>>> = with(AppSettings) {
        listOf(
            "outputMode" to bitPerfectMode,
            "usbDriver" to usbBitPerfectDriver,
            "usbBuffer" to usbBufferProfile,
            "usbDsd" to usbDsdMode,
            "usbCompatibility" to usbCompatibilityMode,
            "usbStrictClock" to usbStrictClockVerification,
            "usbSoftwareVolume" to usbSoftwareVolume,
            "convertForDac" to convertForLimitedDac,
            "wiredDriver" to wiredHiResDriver,
            "builtInDac" to builtInDacMode,
            "pcm" to outputPcmMode,
            "atmos" to dolbyAtmos,
            "spatial" to spatialAudio,
            "equalizer" to equalizerEnabled,
            "loudness" to loudnessNormalization,
            "replayGain" to replayGainMode,
            "skipSilence" to skipSilence,
            "speed" to playbackSpeed,
            "crossfadeSeconds" to crossfadeSeconds,
            "fadeMs" to playbackFadeMs,
            "smartMix" to smartFadeEnabled,
            "smartMixLevel" to automixPerformanceMode,
            "qualityWifi" to audioQualityWifi,
            "qualityMobile" to audioQualityCellular,
            "seamlessUpgrade" to seamlessQualityUpgrade,
            "appMode" to appMode,
            "stopWhenSwipedAway" to stopOnTaskRemoved,
        )
    }

    fun describe(): String = settings.joinToString(", ") { (name, flow) -> "$name=${flow.value}" } +
        ", effectiveMode=${AppSettings.effectiveBitPerfectMode()}"

    fun watch(scope: CoroutineScope, log: (String) -> Unit = { AppDiagnostics.recordPlayback(it) }) {
        for ((name, flow) in settings) scope.launch { logChanges(name, flow, log) }
    }

    internal suspend fun logChanges(name: String, flow: Flow<*>, log: (String) -> Unit) {
        var known = false
        var last: Any? = null
        flow.collect { value ->
            if (known && value != last) log("setting $name: $last -> $value")
            known = true
            last = value
        }
    }
}
