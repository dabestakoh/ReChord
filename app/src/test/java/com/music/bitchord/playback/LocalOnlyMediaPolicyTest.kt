package com.music.bitchord.playback

import com.music.bitchord.data.settings.AppMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalOnlyMediaPolicyTest {

    // 1. Menu visibility

    @Test
    fun `online and local mode shows video mode and convert to video actions`() {
        assertTrue(showVideoMenuActions(localOnly = false))
    }

    @Test
    fun `local only mode hides video mode and convert to video actions`() {
        assertFalse(showVideoMenuActions(localOnly = true))
    }

    @Test
    fun `online and local mode shows start radio action`() {
        assertTrue(showStartRadioAction(localOnly = false))
    }

    @Test
    fun `local only mode hides start radio action`() {
        assertFalse(showStartRadioAction(localOnly = true))
    }

    // 1b. Start radio eligibility

    @Test
    fun `online and local mode allows start radio for normal stream id`() {
        assertTrue(canStartRadioFor(videoId = "dQw4w9WgXcQ", localOnly = false))
    }

    @Test
    fun `online and local mode rejects start radio for blank id`() {
        assertFalse(canStartRadioFor(videoId = "", localOnly = false))
        assertFalse(canStartRadioFor(videoId = "   ", localOnly = false))
    }

    @Test
    fun `online and local mode rejects start radio for content and file ids`() {
        assertFalse(canStartRadioFor(videoId = "content://media/external/audio/1", localOnly = false))
        assertFalse(canStartRadioFor(videoId = "file:///storage/emulated/0/Music/song.mp3", localOnly = false))
    }

    @Test
    fun `local only mode rejects start radio for normal stream id`() {
        assertFalse(canStartRadioFor(videoId = "dQw4w9WgXcQ", localOnly = true))
    }

    @Test
    fun `local only mode rejects start radio for content and file ids`() {
        assertFalse(canStartRadioFor(videoId = "content://media/external/audio/1", localOnly = true))
        assertFalse(canStartRadioFor(videoId = "file:///storage/emulated/0/Music/song.mp3", localOnly = true))
    }

    // 2. No exit when not local-only

    @Test
    fun `online and local mode never exits video mode or hides picture`() {
        assertNull(
            localOnlyVideoExit(
                localOnly = false,
                fullVideoMode = true,
                hasCompanionPicture = true,
                currentVideoId = "vid-1",
                currentIsVideo = true,
                nativePictureShown = true,
            ),
        )
    }

    @Test
    fun `online and local mode returns null even when only companion picture is active`() {
        assertNull(
            localOnlyVideoExit(
                localOnly = false,
                fullVideoMode = false,
                hasCompanionPicture = true,
                currentVideoId = null,
                currentIsVideo = false,
                nativePictureShown = false,
            ),
        )
    }

    // 3. Local-only with nothing active

    @Test
    fun `local only mode with nothing active returns null`() {
        assertNull(
            localOnlyVideoExit(
                localOnly = true,
                fullVideoMode = false,
                hasCompanionPicture = false,
                currentVideoId = null,
                currentIsVideo = false,
                nativePictureShown = false,
            ),
        )
    }

    @Test
    fun `local only mode with audio track and no active state returns null`() {
        assertNull(
            localOnlyVideoExit(
                localOnly = true,
                fullVideoMode = false,
                hasCompanionPicture = false,
                currentVideoId = "audio-1",
                currentIsVideo = false,
                nativePictureShown = true,
            ),
        )
    }

    // 4. Local-only exits

    @Test
    fun `local only mode exits full video mode only`() {
        assertEquals(
            LocalOnlyVideoExit(
                exitFullVideo = true,
                clearCompanion = false,
                hideNativePictureId = null,
            ),
            localOnlyVideoExit(
                localOnly = true,
                fullVideoMode = true,
                hasCompanionPicture = false,
                currentVideoId = null,
                currentIsVideo = false,
                nativePictureShown = false,
            ),
        )
    }

    @Test
    fun `local only mode clears companion picture only`() {
        assertEquals(
            LocalOnlyVideoExit(
                exitFullVideo = false,
                clearCompanion = true,
                hideNativePictureId = null,
            ),
            localOnlyVideoExit(
                localOnly = true,
                fullVideoMode = false,
                hasCompanionPicture = true,
                currentVideoId = null,
                currentIsVideo = false,
                nativePictureShown = false,
            ),
        )
    }

    @Test
    fun `local only mode hides native picture when video track is actively showing it`() {
        assertEquals(
            LocalOnlyVideoExit(
                exitFullVideo = false,
                clearCompanion = false,
                hideNativePictureId = "vid-1",
            ),
            localOnlyVideoExit(
                localOnly = true,
                fullVideoMode = false,
                hasCompanionPicture = false,
                currentVideoId = "vid-1",
                currentIsVideo = true,
                nativePictureShown = true,
            ),
        )
    }

    @Test
    fun `local only mode applies all exits together when everything is active`() {
        assertEquals(
            LocalOnlyVideoExit(
                exitFullVideo = true,
                clearCompanion = true,
                hideNativePictureId = "vid-1",
            ),
            localOnlyVideoExit(
                localOnly = true,
                fullVideoMode = true,
                hasCompanionPicture = true,
                currentVideoId = "vid-1",
                currentIsVideo = true,
                nativePictureShown = true,
            ),
        )
    }

    @Test
    fun `local only mode handles companion plus native picture without full video mode`() {
        assertEquals(
            LocalOnlyVideoExit(
                exitFullVideo = false,
                clearCompanion = true,
                hideNativePictureId = "vid-2",
            ),
            localOnlyVideoExit(
                localOnly = true,
                fullVideoMode = false,
                hasCompanionPicture = true,
                currentVideoId = "vid-2",
                currentIsVideo = true,
                nativePictureShown = true,
            ),
        )
    }

    @Test
    fun `local only mode does not hide native picture for audio tracks`() {
        assertNull(
            localOnlyVideoExit(
                localOnly = true,
                fullVideoMode = false,
                hasCompanionPicture = false,
                currentVideoId = "audio-1",
                currentIsVideo = false,
                nativePictureShown = true,
            ),
        )
    }

    @Test
    fun `local only mode does not hide native picture when current video id is missing`() {
        assertEquals(
            LocalOnlyVideoExit(
                exitFullVideo = true,
                clearCompanion = false,
                hideNativePictureId = null,
            ),
            localOnlyVideoExit(
                localOnly = true,
                fullVideoMode = true,
                hasCompanionPicture = false,
                currentVideoId = null,
                currentIsVideo = true,
                nativePictureShown = true,
            ),
        )
    }

    @Test
    fun `local only mode does not hide native picture when picture is not shown`() {
        assertNull(
            localOnlyVideoExit(
                localOnly = true,
                fullVideoMode = false,
                hasCompanionPicture = false,
                currentVideoId = "vid-1",
                currentIsVideo = true,
                nativePictureShown = false,
            ),
        )
    }

    // 5. awaitUnlessLocalOnly

    @Test
    fun `awaitUnlessLocalOnly skips block when already local only`() = runTest {
        val mode = MutableStateFlow(AppMode.LOCAL_ONLY)
        var invoked = false

        val result = awaitUnlessLocalOnly(mode) {
            invoked = true
            "should-not-run"
        }

        assertNull(result)
        assertFalse("block must not be invoked in LOCAL_ONLY", invoked)
    }

    @Test
    fun `awaitUnlessLocalOnly returns immediate result in online and local mode`() = runTest {
        val mode = MutableStateFlow(AppMode.ONLINE_AND_LOCAL)

        val result = awaitUnlessLocalOnly(mode) { "done" }
        advanceUntilIdle()

        assertEquals("done", result)
        assertEquals(AppMode.ONLINE_AND_LOCAL, mode.value)
    }

    @Test
    fun `awaitUnlessLocalOnly returns result from suspended block that finishes first`() = runTest {
        val mode = MutableStateFlow(AppMode.ONLINE_AND_LOCAL)
        var watcherCompleted = false
        val trackedMode = mode.onCompletion { watcherCompleted = true }
        val gate = CompletableDeferred<String>()
        var blockFinished = false

        val deferred = async {
            awaitUnlessLocalOnly(trackedMode) {
                val value = gate.await()
                blockFinished = true
                value
            }
        }
        runCurrent()
        assertFalse("block must still be suspended", blockFinished)

        gate.complete("finished")
        advanceUntilIdle()

        assertEquals("finished", deferred.await())
        assertTrue(blockFinished)
        assertTrue("watcher flow must be cancelled after block finishes first", watcherCompleted)
    }

    @Test
    fun `awaitUnlessLocalOnly cancels suspended block and returns null on switch to local only`() = runTest {
        val mode = MutableStateFlow(AppMode.ONLINE_AND_LOCAL)
        val gate = CompletableDeferred<String>()
        var blockStarted = false
        var blockCancelled = false
        var sideEffectAfterCancellation = false

        val deferred = async {
            awaitUnlessLocalOnly(mode) {
                blockStarted = true
                try {
                    gate.await()
                } catch (e: CancellationException) {
                    blockCancelled = true
                    throw e
                }
                sideEffectAfterCancellation = true
                "late"
            }
        }
        runCurrent()
        assertTrue("block must have started", blockStarted)

        mode.value = AppMode.LOCAL_ONLY
        assertNull(deferred.await())
        advanceUntilIdle()

        assertTrue("suspended block must observe cancellation", blockCancelled)
        assertTrue("awaitUnlessLocalOnly must complete after mode switch", deferred.isCompleted)
        assertFalse("no side effect may run after cancellation", sideEffectAfterCancellation)
        assertFalse("cancelled gate must not complete the block", gate.isCompleted)
    }

    @Test
    fun `awaitUnlessLocalOnly does not run block when mode switches before lookup starts`() = runTest {
        val mode = MutableStateFlow(AppMode.ONLINE_AND_LOCAL)
        mode.value = AppMode.LOCAL_ONLY
        var invoked = false

        val result = awaitUnlessLocalOnly(mode) {
            invoked = true
            "nope"
        }

        assertNull(result)
        assertFalse(invoked)
    }
}
