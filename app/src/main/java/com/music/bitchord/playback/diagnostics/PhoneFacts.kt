package com.music.bitchord.playback.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.music.bitchord.playback.AudioCache
import com.music.bitchord.playback.PlaybackService

/** What an exported log says about the phone: its model and the limits Android puts on the app. */
internal object PhoneFacts {
    private const val MB = 1024 * 1024L

    fun describe(context: Context): String {
        val activity = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also { activity?.getMemoryInfo(it) }
        val power = context.getSystemService(PowerManager::class.java)
        val restricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && activity?.isBackgroundRestricted == true
        return listOf(
            "model: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, " +
                "${Build.SUPPORTED_ABIS.firstOrNull()}",
            "memory: ${memory.availMem / MB} of ${memory.totalMem / MB} MB free, app limit ${activity?.memoryClass} MB, " +
                "low=${yes(memory.lowMemory)}, lowRamDevice=${yes(activity?.isLowRamDevice == true)}",
            "storage: ${context.filesDir.usableSpace / MB} MB free",
            "limits: batteryOptimised=${yes(power?.isIgnoringBatteryOptimizations(context.packageName) != true)}, " +
                "backgroundRestricted=${yes(restricted)}",
            "now: ${powerState(context)}, network=${if (AudioCache.isOffline()) "none" else "available"}",
        ).joinToString("\n")
    }

    /** Screen, battery and battery saver, as short words. */
    fun powerState(context: Context): String {
        val power = context.getSystemService(PowerManager::class.java)
        val battery = context.getSystemService(BatteryManager::class.java)
        val percent = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
        return "screen ${if (power?.isInteractive == false) "off" else "on"}, " +
            "battery ${percent?.let { "$it%" } ?: "unknown"}${if (battery?.isCharging == true) " charging" else ""}" +
            if (power?.isPowerSaveMode == true) ", battery saver on" else ""
    }

    /** What Android lets the app do right now: its rank among processes, and the service that keeps it running. */
    @Suppress("DEPRECATION") // Still answers for the app's own services.
    fun processState(context: Context): String {
        val process = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        val foreground = context.getSystemService(ActivityManager::class.java)
            ?.getRunningServices(Int.MAX_VALUE).orEmpty()
            .any { it.foreground && it.service.className == PlaybackService::class.java.name }
        return "foreground service ${yes(foreground)}, importance ${process.importance}"
    }

    private fun yes(value: Boolean) = if (value) "yes" else "no"
}
