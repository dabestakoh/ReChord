package com.music.bitchord.playback.companion

import androidx.media3.exoplayer.ExoPlayer
import com.music.bitchord.playback.cast.RemoteSpeaker
import kotlinx.coroutines.CoroutineScope

/**
 * Integrates ReChord TV remote control into `PlaybackService.speakers` via the existing
 * [RemoteSpeaker] contract. Overridden in `:tv` with a `NoSpeaker` stub (same pattern as
 * `WearBridge.kt`).
 */
object TvCompanionBridge {

    @Volatile
    private var localPlayerProvider: (() -> ExoPlayer?)? = null

    @Volatile
    private var activeSpeaker: TvCompanionSpeaker? = null

    fun currentLocalPlayer(): ExoPlayer? = localPlayerProvider?.invoke()

    fun createSpeaker(
        scope: CoroutineScope,
        localPlayer: () -> ExoPlayer?,
        onChanged: () -> Unit = {},
        onStationPivot: () -> Unit = {},
    ): RemoteSpeaker {
        localPlayerProvider = localPlayer
        return TvCompanionSpeaker(
            scope = scope,
            localPlayer = localPlayer,
            onChanged = onChanged,
            onStationPivot = onStationPivot,
        ).also { activeSpeaker = it }
    }

    fun releaseSpeaker() {
        localPlayerProvider = null
        val speaker = activeSpeaker
        activeSpeaker = null
        if (speaker != null && TvCompanionClient.speakerCallback === speaker) {
            TvCompanionClient.speakerCallback = null
        }
    }
}
