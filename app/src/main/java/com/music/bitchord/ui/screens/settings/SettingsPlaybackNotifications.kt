package com.music.bitchord.ui.screens.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.music.bitchord.R
import com.music.bitchord.playback.PlaybackService
import com.music.bitchord.playback.background.PlaybackNotificationAccess
import com.music.bitchord.playback.background.PlaybackNotificationAccess.Step
import com.music.bitchord.playback.findActivity
import com.music.bitchord.ui.icons.SfIcons

/** Shows whether playback controls notifications are allowed, and lets the user restore them. */
@Composable
internal fun SettingsGroupScope.PlaybackNotificationsRow() {
    val context = LocalContext.current
    if (!remember(context) { PlaybackNotificationAccess.isOffered(context) }) return
    val title = stringResource(R.string.playback_controls_notification)
    row(
        title,
        "notification", "notifications", "controls", "lock screen", "media", "shade", "permission", "island", "now bar",
        key = "playback_controls_notification",
    ) {
        val activity = remember(context) { context.findActivity() }
        var step by remember(context, activity) {
            mutableStateOf(PlaybackNotificationAccess.read(context, activity))
        }
        LifecycleResumeEffect(context, activity) {
            step = PlaybackNotificationAccess.read(context, activity)
            onPauseOrDispose { }
        }
        val launcher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) {
            step = PlaybackNotificationAccess.read(context, activity)
        }
        SettingsRow(
            icon = SfIcons.Notifications,
            title = title,
            subtitle = stringResource(
                when (step) {
                    Step.ENABLED -> R.string.playback_controls_notification_allowed
                    Step.REQUEST_PERMISSION -> R.string.playback_controls_notification_off
                    Step.OPEN_SETTINGS, Step.OPEN_CHANNEL_SETTINGS -> R.string.playback_controls_notification_blocked
                },
            ),
            trailing = { Chevron() },
            onClick = {
                when (step) {
                    Step.REQUEST_PERMISSION -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            PlaybackNotificationAccess.markAsked(context)
                            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            PlaybackNotificationAccess.openSettings(context)
                        }
                    }
                    Step.OPEN_CHANNEL_SETTINGS -> {
                        PlaybackNotificationAccess.openSettings(
                            context,
                            channelId = PlaybackService.CHANNEL_ID,
                        )
                    }
                    Step.OPEN_SETTINGS, Step.ENABLED -> {
                        PlaybackNotificationAccess.openSettings(context)
                    }
                }
            },
            titleMaxLines = 2,
        )
    }
}
