package com.music.bitchord.playback.companion

import android.content.Intent
import android.view.KeyEvent
import com.music.bitchord.data.listentogether.JamInviteLink
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.playback.MusicLink
import com.music.bitchord.playback.PlayerDeepLink

/**
 * Foreground helper invoked by `MainActivity` for incoming deep links and hardware
 * volume keys when connected to a ReChord TV, keeping `MainActivity.kt` within its
 * 680-line architecture budget.
 */
object TvCompanionKeyHandler {

    fun consumeAppLinks(intent: Intent) {
        if (!TvPairDeepLink.consume(intent)) {
            PlayerDeepLink.consume(intent)
            JamInviteLink.consume(intent)
            MusicLink.consume(intent)
        }
    }

    /**
     * Routes hardware Volume Up/Down to the connected TV while ReChord is in the foreground.
     * Leaving the app or disconnecting restores normal phone volume keys immediately.
     */
    fun handleVolumeKey(event: KeyEvent): Boolean =
        handleVolumeKeyCode(event.action, event.keyCode)

    internal fun handleVolumeKeyCode(action: Int, keyCode: Int): Boolean {
        if (!TvCompanionClient.isConnected() || !AppSettings.tvCompanionVolumeControl.value) {
            return false
        }
        if (action != KeyEvent.ACTION_DOWN) {
            return keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        }
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                TvCompanionClient.nudgeVolume(+VOLUME_STEP)
                true
            }
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                TvCompanionClient.nudgeVolume(-VOLUME_STEP)
                true
            }
            else -> false
        }
    }

    private const val VOLUME_STEP = 0.05f
}
