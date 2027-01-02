package com.music.bitchord.playback.companion

import androidx.media3.exoplayer.ExoPlayer
import com.music.bitchord.playback.cast.NoSpeaker
import com.music.bitchord.playback.cast.RemoteSpeaker
import kotlinx.coroutines.CoroutineScope

/** TV build stub matching `tv/.../wear/WearBridge.kt` (`NoSpeaker`). */
object TvCompanionBridge {
    fun currentLocalPlayer(): ExoPlayer? = null

    fun createSpeaker(
        scope: CoroutineScope,
        localPlayer: () -> ExoPlayer?,
        onChanged: () -> Unit = {},
        onStationPivot: () -> Unit = {},
    ): RemoteSpeaker = NoSpeaker

    fun releaseSpeaker() = Unit
}
