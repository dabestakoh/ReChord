package com.music.bitchord.playback.background

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * What the phone's battery settings let ReChord do in the background, and the pages where the
 * listener can change it. Only they can: an app may ask, never switch any of this on itself.
 */
internal object BackgroundAccess {
    /** What the listener can do next. */
    enum class Step {
        /** Background use is restricted: only ReChord's page in Android's settings can lift that. */
        APP_SETTINGS,

        /** Battery optimisation is on: Android has its own question for that. */
        ALLOW,

        /** Android itself sets no limit. The phone's maker may still have one. */
        NONE,
    }

    fun nextStep(restricted: Boolean, exempt: Boolean): Step = when {
        restricted -> Step.APP_SETTINGS
        !exempt -> Step.ALLOW
        else -> Step.NONE
    }

    fun read(context: Context): Step = runCatching {
        val restricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
        val exempt = context.getSystemService(PowerManager::class.java)
            .isIgnoringBatteryOptimizations(context.packageName)
        nextStep(restricted, exempt)
    }.getOrDefault(Step.NONE)

    /** A car has no such settings for the driver to change. */
    fun isOffered(context: Context): Boolean =
        !context.packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)

    /**
     * The maker's own pages for background use, the likeliest first. None of these are documented by
     * the makers and they move between versions, so [openPhonePage] tries them and never relies on one.
     */
    fun phonePages(manufacturer: String): List<Pair<String, String>> = when (manufacturer.trim().lowercase()) {
        "vivo", "iqoo" -> listOf(
            "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
            "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
        )
        "xiaomi", "redmi", "poco" -> listOf(
            "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
        )
        "oppo", "realme" -> OPPO_PAGES
        "oneplus" -> listOf(
            "com.oneplus.security" to "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
        ) + OPPO_PAGES
        "huawei", "honor" -> listOf(
            "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
        )
        else -> emptyList()
    }

    private val OPPO_PAGES = listOf(
        "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
        "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
        "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
    )

    /** Whether this phone is known to have a page besides ReChord's own in Android's settings. */
    val hasPhonePage: Boolean get() = phonePages(Build.MANUFACTURER.orEmpty()).isNotEmpty()

    @SuppressLint("BatteryLife") // Playing music in the background is what the app is for.
    fun ask(context: Context) {
        val question = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri(context))
        if (!start(context, question)) openAppSettings(context)
    }

    fun openPhonePage(context: Context) {
        val opened = phonePages(Build.MANUFACTURER.orEmpty()).any { (owner, page) ->
            start(context, Intent().setComponent(ComponentName(owner, page)))
        }
        if (!opened) openAppSettings(context)
    }

    fun openAppSettings(context: Context) {
        if (!start(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(context)))) {
            start(context, Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun packageUri(context: Context) = Uri.fromParts("package", context.packageName, null)

    /** Tried, not looked up first: Android hides other apps' pages from a lookup. */
    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
