package com.music.bitchord.playback.diagnostics

import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import com.music.bitchord.data.AppDiagnostics
import com.music.bitchord.playback.AudioOutputStatus
import com.music.bitchord.playback.AudioRouting
import com.music.bitchord.playback.background.BackgroundNotice
import com.music.bitchord.playback.cast.CastController
import com.music.bitchord.playback.audio.FallbackReason
import com.music.bitchord.playback.audio.bitperfect.BitPerfectOutput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus

/**
 * Writes the playback part of the exported log while the service lives: the player's own story
 * ([PlaybackTimeline]), the settings, and what happens around it on the phone. It only listens.
 */
internal class PlaybackDiagnostics(private val context: Context, parent: CoroutineScope) {
    private val scope = parent + SupervisorJob(parent.coroutineContext[Job])
    private val audio = context.getSystemService(AudioManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var watching = false

    private fun log(line: String) = AppDiagnostics.recordPlayback(line)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            log(
                when (intent.action) {
                    Intent.ACTION_SCREEN_ON -> "screen on"
                    Intent.ACTION_SCREEN_OFF -> "screen off, ${processState(context)}"
                    Intent.ACTION_POWER_CONNECTED -> "charger connected"
                    Intent.ACTION_POWER_DISCONNECTED -> "charger removed"
                    PowerManager.ACTION_POWER_SAVE_MODE_CHANGED,
                    PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED,
                    -> {
                        val power = context.getSystemService(PowerManager::class.java)
                        "battery saver ${onOff(power?.isPowerSaveMode)}, phone asleep ${onOff(power?.isDeviceIdleMode)}"
                    }
                    else -> return
                },
            )
        }
    }

    private val network = object : ConnectivityManager.NetworkCallback() {
        private var last = ""

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = note(
            when {
                networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
                else -> "other"
            },
        )

        override fun onLost(network: Network) = note("none")

        private fun note(now: String) {
            if (now == last) return
            last = now
            log("network: $now")
        }
    }

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = note("available", addedDevices)

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = note("gone", removedDevices)

        private fun note(what: String, changed: Array<out AudioDeviceInfo>) {
            val kinds = changed.filter { it.isSink }.map { AudioRouting.sinkTypeToken(it.type) }.distinct()
            if (kinds.isNotEmpty()) log("outputs $what: ${kinds.joinToString(", ")}")
        }
    }

    private val memory = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) = log(
            if (level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
                "app left the screen"
            } else {
                "Android asks to free memory: level $level"
            },
        )

        override fun onConfigurationChanged(newConfig: Configuration) = Unit

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = log("Android is out of memory")
    }

    fun start(session: Player) {
        if (watching) return
        watching = true
        running = context.applicationContext
        PlaybackTimeline.shared.attach(session)
        // Nothing here may ever stop the service from starting.
        runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_POWER_CONNECTED)
                    addAction(Intent.ACTION_POWER_DISCONNECTED)
                    addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
                    addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        runCatching { connectivity?.registerDefaultNetworkCallback(network) }
        runCatching { audio?.registerAudioDeviceCallback(devices, Handler(Looper.getMainLooper())) }
        runCatching { context.registerComponentCallbacks(memory) }
        PlaybackSettingsLog.watch(scope)
        scope.launch {
            AudioOutputStatus.current.map { androidOutput(it) }.distinctUntilChanged().collect { log("output: $it") }
        }
        scope.launch {
            BitPerfectOutput.status.map { exclusiveOutput(it) }.distinctUntilChanged()
                .collect { log("exclusive output: $it") }
        }
    }

    fun stop() {
        if (!watching) return
        watching = false
        runCatching { context.unregisterReceiver(receiver) }
        runCatching { connectivity?.unregisterNetworkCallback(network) }
        runCatching { audio?.unregisterAudioDeviceCallback(devices) }
        runCatching { context.unregisterComponentCallbacks(memory) }
        scope.cancel()
        PlaybackTimeline.shared.detach()
        running = null
    }

    companion object {
        @Volatile private var running: Context? = null

        /** A phone that casts may sleep: the sound comes from elsewhere. */
        fun noteNotRun() {
            if (!CastController.state.value.casting) running?.let(BackgroundNotice::noteFrozen)
        }

        private fun processState(context: Context): String =
            runCatching { PhoneFacts.processState(context) }.getOrDefault("app state unknown")

        /** The output and the phone in one line. */
        fun surroundings(): String {
            val power = running?.let { runCatching { PhoneFacts.powerState(it) }.getOrNull() } ?: "phone state unknown"
            val process = running?.let(::processState) ?: "app state unknown"
            return "output ${androidOutput(AudioOutputStatus.current.value)}, " +
                "exclusive ${exclusiveOutput(BitPerfectOutput.status.value)}, $power, $process"
        }

        internal fun androidOutput(now: AudioOutputStatus.Snapshot): String =
            "${now.routeKind.name} ${now.transportType.name} ${now.actualSampleRateHz ?: "?"} Hz, " +
                "encoding ${now.actualEncoding ?: "?"}" +
                if (now.fallbackReason == FallbackReason.NONE) "" else ", fallback ${now.fallbackReason.name}"

        /** Why it is off matters as much as what it plays. */
        internal fun exclusiveOutput(now: BitPerfectOutput.Status): String = when {
            now.active -> "${now.driver} ${now.sampleRateHz} Hz ${now.validOutputBits}/${now.outputBits} bit from " +
                "${now.sourceRateHz} Hz ${now.sourceBits} bit, exact=${now.exact}, converted=${now.dacLimited}, " +
                "volume=${now.selectedVolumeMode?.name ?: "none"}"
            now.openingUsb -> "opening"
            else -> "off" + now.fallbackReason?.let { ", reason $it" }.orEmpty()
        }

        private fun onOff(value: Boolean?) = if (value == true) "on" else "off"
    }
}
