package com.music.bitchord.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.playback.background.BackgroundAccess
import com.music.bitchord.playback.background.BackgroundAccess.Step
import com.music.bitchord.playback.background.BackgroundNotice

/** What the phone allows now, read again whenever the listener comes back from its settings. */
@Composable
internal fun rememberBackgroundStep(): Step {
    val context = LocalContext.current
    var step by remember { mutableStateOf(BackgroundAccess.read(context)) }
    LifecycleResumeEffect(context) {
        step = BackgroundAccess.read(context)
        onPauseOrDispose { }
    }
    return step
}

/** Explains why the phone can stop the music, and leads to the settings that prevent it. */
@Composable
internal fun BackgroundPlaybackDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val step = rememberBackgroundStep()
    val frozen by BackgroundNotice.frozen.collectAsStateWithLifecycle()
    // Without a page of the maker's own, both buttons would open the same one.
    val offerPhonePage = step == Step.NONE || (frozen && (step == Step.ALLOW || BackgroundAccess.hasPhonePage))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.background_playback)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(
                        // Nothing left to ask for, unless the phone froze the app all the same.
                        if (step == Step.NONE && !frozen) {
                            R.string.background_playback_allowed
                        } else {
                            R.string.background_playback_message
                        },
                    ),
                )
                if (step == Step.APP_SETTINGS) Text(stringResource(R.string.background_playback_unrestricted_hint))
                if (offerPhonePage) {
                    Text(stringResource(R.string.background_playback_phone_hint))
                    // Here, not below: three stacked buttons leave no room for the text on a small screen.
                    TextButton(
                        onClick = { BackgroundAccess.openPhonePage(context) },
                        contentPadding = PaddingValues(vertical = 8.dp),
                    ) {
                        Text(stringResource(R.string.open_battery_settings))
                    }
                }
            }
        },
        confirmButton = {
            when (step) {
                Step.APP_SETTINGS -> TextButton(onClick = { BackgroundAccess.openAppSettings(context) }) {
                    Text(stringResource(R.string.background_playback_open_app_settings))
                }
                Step.ALLOW -> TextButton(onClick = { BackgroundAccess.ask(context) }) {
                    Text(stringResource(R.string.background_playback_allow))
                }
                Step.NONE -> Unit
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(if (step == Step.NONE) R.string.close else R.string.not_yet))
            }
        },
    )
}

/** Shows the message once on a phone that stops the music; see [BackgroundNotice]. */
@Composable
internal fun BackgroundPlaybackNoticeHost() {
    val context = LocalContext.current
    val onboarded by AppSettings.onboardingComplete.collectAsStateWithLifecycle()
    val pending by BackgroundNotice.pending.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, onboarded) {
        if (onboarded) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                BackgroundNotice.frozen.collect { BackgroundNotice.check(context) }
            }
        }
    }
    if (pending) BackgroundPlaybackDialog(onDismiss = BackgroundNotice::dismiss)
}
