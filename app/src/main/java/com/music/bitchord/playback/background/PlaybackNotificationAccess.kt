package com.music.bitchord.playback.background

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.music.bitchord.playback.PlaybackService

/**
 * Reports whether Android currently allows ReChord's playback controls notification, and opens
 * either the runtime permission prompt or the matching Android settings page to restore it.
 */
internal object PlaybackNotificationAccess {
    private const val PREFS_NAME = "bitchord_permission_prompts"
    private const val KEY_POST_NOTIFICATIONS_ASKED = "post_notifications_asked"

    enum class Step {
        /** Playback controls notifications are allowed by the system and channel. */
        ENABLED,

        /** Android 13+ runtime prompt can still be shown in-app. */
        REQUEST_PERMISSION,

        /** Notifications are disabled at the app level or permanently denied; open app settings. */
        OPEN_SETTINGS,

        /** App notifications are allowed, but the playback channel itself is muted. */
        OPEN_CHANNEL_SETTINGS,
    }

    internal fun nextStep(
        sdkInt: Int,
        notificationsEnabled: Boolean,
        permissionGranted: Boolean,
        channelMuted: Boolean,
        askedBefore: Boolean,
        shouldShowRationale: Boolean,
    ): Step {
        if (sdkInt >= Build.VERSION_CODES.TIRAMISU && !permissionGranted) {
            return if (!askedBefore || shouldShowRationale) {
                Step.REQUEST_PERMISSION
            } else {
                Step.OPEN_SETTINGS
            }
        }
        if (!notificationsEnabled) return Step.OPEN_SETTINGS
        if (channelMuted) return Step.OPEN_CHANNEL_SETTINGS
        return Step.ENABLED
    }

    fun read(context: Context, activity: Activity?): Step = runCatching {
        val notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val permissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        val channelMuted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = context.getSystemService(NotificationManager::class.java)
                ?.getNotificationChannel(PlaybackService.CHANNEL_ID)
            channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE
        } else {
            false
        }
        val askedBefore = context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_POST_NOTIFICATIONS_ASKED, false)
        val shouldShowRationale = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            activity != null &&
            ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        nextStep(
            sdkInt = Build.VERSION.SDK_INT,
            notificationsEnabled = notificationsEnabled,
            permissionGranted = permissionGranted,
            channelMuted = channelMuted,
            askedBefore = askedBefore,
            shouldShowRationale = shouldShowRationale,
        )
    }.getOrDefault(Step.OPEN_SETTINGS)

    fun markAsked(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_POST_NOTIFICATIONS_ASKED, true)
            .apply()
    }

    /** Cars do not expose phone notification-shade settings to the driver. */
    fun isOffered(context: Context): Boolean =
        !context.packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)

    fun openSettings(context: Context, channelId: String? = null) {
        val intents = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (channelId != null) {
                    add(
                        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            .putExtra(Settings.EXTRA_CHANNEL_ID, channelId),
                    )
                }
                add(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                )
            }
            add(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                ),
            )
            add(Intent(Settings.ACTION_SETTINGS))
        }
        for (intent in intents) {
            if (start(context, intent)) return
        }
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
