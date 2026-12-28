package com.music.bitchord.playback

import com.music.bitchord.data.settings.AppMode
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select

/** Video actions belong to the online + local experience only. */
internal fun showVideoMenuActions(localOnly: Boolean): Boolean = !localOnly

/** Start radio belongs to the online + local experience only. */
internal fun showStartRadioAction(localOnly: Boolean): Boolean = !localOnly

/**
 * A station is only offered for a real online stream, never in LOCAL_ONLY
 * and never for a local file URI.
 */
internal fun canStartRadioFor(videoId: String, localOnly: Boolean): Boolean =
    showStartRadioAction(localOnly) &&
        videoId.isNotBlank() &&
        !videoId.startsWith("content://") &&
        !videoId.startsWith("file://")

/** Which video-related exits LOCAL_ONLY asks for when it becomes active. */
internal data class LocalOnlyVideoExit(
    val exitFullVideo: Boolean,
    val clearCompanion: Boolean,
    val hideNativePictureId: String?,
)

internal fun localOnlyVideoExit(
    localOnly: Boolean,
    fullVideoMode: Boolean,
    hasCompanionPicture: Boolean,
    currentVideoId: String?,
    currentIsVideo: Boolean,
    nativePictureShown: Boolean,
): LocalOnlyVideoExit? {
    if (!localOnly) return null
    val hideNativePictureId = currentVideoId?.takeIf { currentIsVideo && nativePictureShown }
    if (!fullVideoMode && !hasCompanionPicture && hideNativePictureId == null) return null
    return LocalOnlyVideoExit(
        exitFullVideo = fullVideoMode,
        clearCompanion = hasCompanionPicture,
        hideNativePictureId = hideNativePictureId,
    )
}

internal suspend fun <T> awaitUnlessLocalOnly(appMode: Flow<AppMode>, block: suspend () -> T): T? {
    if (appMode.first() == AppMode.LOCAL_ONLY) return null
    return coroutineScope {
        val work = async { block() }
        val localOnly = async {
            appMode.first { it == AppMode.LOCAL_ONLY }
        }
        val outcome = select<Result<T>?> {
            localOnly.onAwait { null }
            work.onAwait { Result.success(it) }
        }
        if (outcome == null) {
            work.cancel()
            null
        } else {
            localOnly.cancel()
            outcome.getOrThrow()
        }
    }
}
