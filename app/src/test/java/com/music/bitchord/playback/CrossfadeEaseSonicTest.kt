package com.music.bitchord.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.ExoPlayer
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.playback.smart.TrackAnalysis
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy
import kotlin.math.abs

/** RC-75GTMC: PCM16 Sonic routes must not hammer SonicAudioProcessor with beat-by-beat speed resets after AutoMix. */
@OptIn(ExperimentalCoroutinesApi::class)
class CrossfadeEaseSonicTest {

    private class FakePlayer(
        private val items: List<MediaItem>,
        var index: Int,
        var position: Long,
        var wanted: Boolean,
    ) {
        val listeners = mutableListOf<Player.Listener>()
        val speedWrites = mutableListOf<Float>()
        val postFinishVolumes = mutableListOf<Float>()
        var params: PlaybackParameters = PlaybackParameters.DEFAULT
        var volume: Float = 1f
        var held = false

        val player: ExoPlayer = Proxy.newProxyInstance(
            ExoPlayer::class.java.classLoader,
            arrayOf(ExoPlayer::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "addListener" -> { listeners += args[0] as Player.Listener; null }
                "removeListener" -> { listeners -= args[0] as Player.Listener; null }
                "setPauseAtEndOfMediaItems" -> { held = args[0] as Boolean; null }
                "getPauseAtEndOfMediaItems" -> held
                "setPlayWhenReady" -> { wanted = args[0] as Boolean; null }
                "play" -> { wanted = true; null }
                "pause" -> { wanted = false; null }
                "stop" -> { wanted = false; null }
                "getPlayWhenReady", "isPlaying" -> wanted
                "getPlaybackState" -> Player.STATE_READY
                "getDuration" -> DURATION_MS
                "getCurrentPosition" -> position
                "getCurrentMediaItemIndex" -> index
                "getCurrentMediaItem" -> items[index]
                "getMediaItemAt" -> items[args[0] as Int]
                "getMediaItemCount" -> items.size
                "getNextMediaItemIndex" -> if (index + 1 < items.size) index + 1 else -1
                "hasNextMediaItem" -> index + 1 < items.size
                "setMediaItems" -> {
                    if (args.size >= 3) {
                        index = args[1] as Int
                        position = (args[2] as Long).coerceAtLeast(0L)
                    }
                    null
                }
                "getPlaybackParameters" -> params
                "setPlaybackParameters" -> {
                    params = args[0] as PlaybackParameters
                    speedWrites += params.speed
                    null
                }
                "setPlaybackSpeed" -> {
                    val speed = args[0] as Float
                    params = PlaybackParameters(speed, params.pitch)
                    speedWrites += speed
                    null
                }
                "getVolume" -> volume
                "setVolume" -> {
                    volume = args[0] as Float
                    postFinishVolumes += volume
                    null
                }
                "getCurrentTimeline" -> Timeline.EMPTY
                "equals" -> proxy === args[0]
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "FakePlayer($index)"
                else -> when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    Float::class.javaPrimitiveType -> 1f
                    else -> null
                }
            }
        } as ExoPlayer
    }

    private val queue = listOf("a", "b").map { MediaItem.Builder().setMediaId(it).build() }
    private val analyses = mapOf(
        "a" to TrackAnalysis(
            status = TrackAnalysis.STATUS_READY,
            trackId = "a",
            duration = DURATION_MS / 1000.0,
            bpm = 120.0,
            beatInterval = 0.5,
            beatConfidence = 0.9,
            downbeats = (0..100).map { it * 2.0 },
            key = "C major",
            keyConfidence = 0.9,
            contentEndTime = 198.0,
            outroStartTime = 180.0,
            mixOutTime = 192.0,
        ),
        "b" to TrackAnalysis(
            status = TrackAnalysis.STATUS_READY,
            trackId = "b",
            duration = DURATION_MS / 1000.0,
            bpm = 111.0,
            beatInterval = 60.0 / 111.0,
            beatConfidence = 0.9,
            downbeats = (0..90).map { it * (240.0 / 111.0) },
            key = "C major",
            keyConfidence = 0.9,
            contentEndTime = 198.0,
            introEndTime = 12.0,
            mixInTime = 4.0,
        ),
    )

    private val smartBefore = AppSettings.smartFadeEnabled.value
    private val crossfadeBefore = AppSettings.crossfadeSeconds.value
    private val speedBefore = AppSettings.playbackSpeed.value

    @Before
    fun setUp() {
        AppSettings.smartFadeEnabled.value = true
        AppSettings.crossfadeSeconds.value = 0
        AppSettings.playbackSpeed.value = 1.0f
    }

    @After
    fun tearDown() {
        AppSettings.smartFadeEnabled.value = smartBefore
        AppSettings.crossfadeSeconds.value = crossfadeBefore
        AppSettings.playbackSpeed.value = speedBefore
    }

    @Test
    fun pureHelperSelectsSingleClicklessEaseOnlyForStretchedSonicRoutes() {
        assertTrue(shouldUseSingleClicklessEase(stretch = 0.08, usesSonicSpeed = true))
        assertTrue(shouldUseSingleClicklessEase(stretch = -0.05, usesSonicSpeed = true))
        assertFalse(shouldUseSingleClicklessEase(stretch = 0.0, usesSonicSpeed = true))
        assertFalse(shouldUseSingleClicklessEase(stretch = 0.08, usesSonicSpeed = false))
    }

    @Test
    fun sonicRouteSettlesInASingleClicklessStepInsteadOfPerBeatSpeedResets() {
        val result = runAutoMixAndAdvanceAfterFinish(usesSonicSpeed = true)
        assertTrue(
            "expected incoming track to arm with beatmatch stretch > 1.0, saw ${result.speedWrites}",
            result.speedWrites.any { it > 1.05f },
        )
        val postArmWrites = result.speedWrites.drop(1)
        assertEquals(
            "Sonic route must settle in one speed write instead of beat-by-beat resets: ${result.speedWrites}",
            1,
            postArmWrites.size,
        )
        assertEquals(1.0f, result.params.speed, 1e-4f)
        assertEquals(1.0f, result.volume, 1e-4f)
        assertTrue(
            "clickless settle should briefly dip volume after finish(): ${result.postFinishVolumes}",
            result.postFinishVolumes.any { it < 0.6f },
        )
    }

    @Test
    fun floatRoutePreservesMultiStepBeatByBeatEase() {
        val result = runAutoMixAndAdvanceAfterFinish(usesSonicSpeed = false)
        val postArmWrites = result.speedWrites.drop(1)
        assertTrue(
            "Float route should keep gradual beat-by-beat ease (> 3 steps), saw ${result.speedWrites}",
            postArmWrites.size > 3,
        )
        assertEquals(1.0f, result.params.speed, 1e-4f)
        assertEquals(1.0f, result.volume, 1e-4f)
    }

    private fun runAutoMixAndAdvanceAfterFinish(usesSonicSpeed: Boolean): FakePlayer {
        val scope = TestScope(StandardTestDispatcher())
        val first = FakePlayer(queue, index = 0, position = 150_000L, wanted = true)
        val second = FakePlayer(queue, index = 0, position = 0L, wanted = false)
        var current = first
        var spare = second
        val controller = CrossfadeController(
            scope = scope,
            active = { current.player },
            standby = { spare.player },
            onHandoff = { _, _ ->
                val prev = current
                current = spare
                spare = prev
            },
            analysisFor = { item -> analyses[item.mediaId] ?: TrackAnalysis() },
            usesSonicSpeed = { usesSonicSpeed },
        )
        controller.start()
        try {
            // Walk outgoing into arm window and blend start.
            var pos = 176_000L
            while (pos <= 193_000L && !second.wanted) {
                first.position = pos
                scope.testScheduler.advanceTimeBy(300)
                pos += 500L
            }
            assertTrue("blend should have started", second.wanted)

            // Drive incoming past handoff and blend completion.
            var inPos = second.position
            repeat(40) {
                if (current === second && !controller.isTransitioning()) return@repeat
                inPos += 500L
                second.position = inPos
                first.position = (first.position + 500L).coerceAtMost(DURATION_MS)
                // Capture volume writes from the finish tick onwards (reset before each pre-finish tick).
                if (controller.isTransitioning()) second.postFinishVolumes.clear()
                scope.testScheduler.advanceTimeBy(100)
            }
            assertTrue("handoff should have promoted incoming player", current === second)
            assertFalse("blend should have finished", controller.isTransitioning())

            // Advance 15 seconds of post-blend playback beat-by-beat.
            repeat(30) {
                second.position += 600L
                scope.testScheduler.advanceTimeBy(300)
            }
            assertTrue("final speed must reach 1.0", abs(second.params.speed - 1.0f) < 1e-3f)
            return second
        } finally {
            controller.release()
        }
    }

    private companion object {
        const val DURATION_MS = 200_000L
    }
}
