package com.music.bitchord.ui.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.data.model.Song
import com.music.bitchord.playback.MusicOnlyPlayback
import com.music.bitchord.playback.localOnlyVideoExit
import com.music.bitchord.ui.player.MusicVideoEngine

@Composable
internal fun LocalOnlyVideoExitEffect(
    localOnly: Boolean,
    fullVideoMode: MutableState<Boolean>,
    fullVideoSearching: MutableState<Boolean>,
    song: Song?,
) {
    val companionVideoId by MusicVideoEngine.companionVideoId.collectAsStateWithLifecycle()
    LaunchedEffect(localOnly, companionVideoId) {
        val exit = localOnlyVideoExit(
            localOnly = localOnly,
            fullVideoMode = fullVideoMode.value,
            hasCompanionPicture = companionVideoId != null,
            currentVideoId = song?.videoId,
            currentIsVideo = song?.isVideo == true,
            nativePictureShown = song?.let { MusicOnlyPlayback.showsPicture(it.videoId) } == true,
        ) ?: return@LaunchedEffect
        if (exit.exitFullVideo) {
            fullVideoMode.value = false
            fullVideoSearching.value = false
        }
        if (exit.clearCompanion) MusicVideoEngine.clearCompanion()
        exit.hideNativePictureId?.let { id ->
            MusicOnlyPlayback.settle(id)
            MusicOnlyPlayback.letGo(id)
        }
    }
}
