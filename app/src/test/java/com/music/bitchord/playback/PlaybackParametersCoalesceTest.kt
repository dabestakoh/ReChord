package com.music.bitchord.playback

import androidx.media3.common.PlaybackParameters
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackParametersCoalesceTest {

    @Test
    fun emitsInitialImmediatelyAndCoalescesRapidPitchBursts() = runTest {
        val speed = MutableStateFlow(1.0f)
        val pitch = MutableStateFlow(0.0f)
        val tuning = MutableStateFlow(ConcertTuning.STANDARD_440)
        val emitted = mutableListOf<PlaybackParameters>()

        val job = launch {
            playbackParametersFlow(speed, pitch, tuning, settleDelayMs = 150L).collect {
                emitted.add(it)
            }
        }
        runCurrent()
        assertEquals(1, emitted.size)
        assertEquals(1.0f, emitted[0].speed, 1e-4f)
        assertEquals(1.0f, emitted[0].pitch, 1e-4f)

        // Rapid slider/tuning burst within 150ms must collapse into a single final emission.
        pitch.value = -10.0f
        advanceTimeBy(40L)
        pitch.value = 9.5f
        advanceTimeBy(40L)
        pitch.value = -11.5f
        advanceTimeBy(40L)
        pitch.value = 2.0f
        runCurrent()
        assertEquals(1, emitted.size)

        advanceTimeBy(150L)
        runCurrent()
        assertEquals(2, emitted.size)
        assertEquals(PlaybackTuning.effectivePitch(2.0f, ConcertTuning.STANDARD_440), emitted[1].pitch, 1e-4f)

        job.cancel()
    }

    @Test
    fun ignoresRedundantSameValueUpdates() = runTest {
        val speed = MutableStateFlow(1.0f)
        val pitch = MutableStateFlow(0.0f)
        val tuning = MutableStateFlow(ConcertTuning.STANDARD_440)
        val emitted = mutableListOf<PlaybackParameters>()

        val job = launch {
            playbackParametersFlow(speed, pitch, tuning, settleDelayMs = 150L).collect {
                emitted.add(it)
            }
        }
        runCurrent()
        speed.value = 1.0f
        pitch.value = 0.0f
        advanceTimeBy(300L)
        runCurrent()
        assertEquals(1, emitted.size)

        job.cancel()
    }
}
