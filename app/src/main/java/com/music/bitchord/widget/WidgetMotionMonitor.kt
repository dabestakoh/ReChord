package com.music.bitchord.widget

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.TurntableMotion

/**
 * Watches the battery and the heat while a vinyl widget has something to spin.
 *
 * Only then: with nothing playing, no widget placed, or motion turned off there is
 * nothing to decide, so nothing is listened to. No timers and no wake-ups either way.
 */
internal object WidgetMotionMonitor {
    private var receiver: BroadcastReceiver? = null
    private var thermal: Any? = null

    @Volatile
    private var batteryLow = false

    @Volatile
    private var last: WidgetMotion? = null

    fun allowed(context: Context): WidgetMotion {
        val signals = read(context)
        batteryLow = WidgetMotionPolicy.batteryLow(signals, batteryLow)
        return WidgetMotionPolicy.allowed(AppSettings.turntableMotion.value, signals, batteryLow).also { last = it }
    }

    fun watch(context: Context, playing: Boolean) {
        if (playing && AppSettings.turntableMotion.value != TurntableMotion.OFF) start(context) else stop(context)
    }

    @Synchronized
    private fun start(context: Context) {
        if (receiver != null) return
        val watcher = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = check(context.applicationContext)
        }
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED).apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        runCatching {
            ContextCompat.registerReceiver(context, watcher, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiver = watcher
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val listener = PowerManager.OnThermalStatusChangedListener { check(context) }
            runCatching {
                context.getSystemService(PowerManager::class.java).addThermalStatusListener(context.mainExecutor, listener)
                thermal = listener
            }
        }
    }

    @Synchronized
    fun stop(context: Context) {
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
        receiver = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            (thermal as? PowerManager.OnThermalStatusChangedListener)?.let {
                runCatching { context.getSystemService(PowerManager::class.java).removeThermalStatusListener(it) }
            }
        }
        thermal = null
    }

    /** The battery reports every percent; the widgets are only redrawn when the answer is different. */
    private fun check(context: Context) {
        val before = last
        if (allowed(context) != before) VinylWidgetUpdater.refresh(context)
    }

    private fun read(context: Context): MotionSignals {
        val power = context.getSystemService(PowerManager::class.java)
        // Sticky: asking for it with no receiver answers with the last one sent.
        val battery = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return MotionSignals(
            reduceAnimation = AppSettings.reduceAnimation.value,
            // The setting itself: ValueAnimator only learns of it in a process with a window open.
            animationsOff = Settings.Global.getFloat(
                context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
            ) == 0f,
            lowRam = context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true,
            powerSave = power?.isPowerSaveMode,
            hot = when {
                // There is nothing to ask before Android 10.
                Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> false
                else -> runCatching { power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE }.getOrNull()
            },
            charging = battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)?.let { it != 0 },
            batteryPercent = if (level >= 0 && scale > 0) level * 100 / scale else null,
        )
    }
}
