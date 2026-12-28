package com.music.bitchord.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.music.bitchord.R
import com.music.bitchord.playback.background.BackgroundAccess
import com.music.bitchord.playback.background.BackgroundAccess.Step
import com.music.bitchord.playback.background.BackgroundNotice
import com.music.bitchord.ui.components.BackgroundPlaybackDialog
import com.music.bitchord.ui.components.rememberBackgroundStep

/** Whether the phone lets the music play on in the background, and the way to change it. */
@Composable
internal fun SettingsGroupScope.BackgroundPlaybackRow() {
    val context = LocalContext.current
    if (!remember(context) { BackgroundAccess.isOffered(context) }) return
    val title = stringResource(R.string.background_playback)
    row(
        title, "battery", "background", "optimisation", "optimization", "unrestricted", "stops", "screen off",
        key = "background_playback",
    ) {
        var open by rememberSaveable { mutableStateOf(false) }
        SettingsRow(
            icon = Icons.Rounded.BatteryChargingFull,
            title = title,
            subtitle = stringResource(
                when (rememberBackgroundStep()) {
                    Step.APP_SETTINGS -> R.string.background_playback_restricted
                    Step.ALLOW -> R.string.background_playback_limited
                    Step.NONE -> R.string.background_playback_allowed
                },
            ),
            trailing = { Chevron() },
            onClick = {
                BackgroundNotice.markShown(context)
                open = true
            },
        )
        if (open) BackgroundPlaybackDialog(onDismiss = { open = false })
    }
}
