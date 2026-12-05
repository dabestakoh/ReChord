package com.music.bitchord.playback.smart

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectralOffsetEstimatorTest {

    /** A deterministic run of decaying tone bursts at irregular times and pitches. */
    private class Music(seed: Long, spanSeconds: Double) {
        private val times = ArrayList<Double>()
        private val pitches = ArrayList<Double>()
        private val decay = ArrayList<Double>()

        init {
            var state = seed
            fun next(): Double {
                state = state * 6364136223846793005L + 1442695040888963407L
                return ((state ushr 33).toDouble() / (1L shl 31).toDouble()).coerceIn(0.0, 0.9999)
            }
            var t = 0.0
            while (t < spanSeconds) {
                t += 0.05 + next() * 0.25
                times += t
                pitches += 150.0 + next() * 5500.0
                decay += 0.03 + next() * 0.12
            }
        }

        /** The music at second [t]. */
        fun at(t: Double): Double {
            var sum = 0.0
            for (i in times.indices) {
                val dt = t - times[i]
                if (dt < 0.0 || dt > 0.6) continue
                sum += exp(-dt / decay[i]) * sin(2.0 * PI * pitches[i] * dt)
            }
            return sum * 0.2
        }
    }

    private fun capture(music: Music, rate: Int, startMs: Double, seconds: Double, shiftMs: Double): FloatArray {
        val count = (rate * seconds).toInt()
        return FloatArray(count) { i ->
            val standbyTime = startMs / 1000.0 + i.toDouble() / rate
            music.at(standbyTime - shiftMs / 1000.0).toFloat()
        }
    }

    private fun measure(shiftMs: Double, activeStartMs: Double = 10_000.0, standbyStartMs: Double = 10_200.0): SpectralOffsetEstimator.Result {
        val music = Music(seed = 7L, spanSeconds = 30.0)
        val active = capture(music, 48_000, activeStartMs, 4.5, 0.0)
        val standby = capture(music, 44_100, standbyStartMs, 4.5, shiftMs)
        val result = SpectralOffsetEstimator.estimate(
            active, 48_000, activeStartMs, standby, 44_100, standbyStartMs,
        )
        assertNotNull(result)
        return result!!
    }

    @Test
    fun theMeasuredOffsetKeepsItsSignAndSize() {
        for (shift in listOf(-1200.0, -350.0, 0.0, 250.0, 1500.0)) {
            val result = measure(shift)
            assertEquals("shift $shift: $result", shift, result.offsetMs, 20.0)
            assertTrue("shift $shift should be confident: $result", result.isConfident())
        }
    }

    @Test
    fun aLaterStandbyClockGivesAPositiveOffset() {
        // The standby stream plays the same passage 400 ms later on its own clock.
        val result = measure(400.0)
        assertTrue(result.offsetMs > 0.0)
        assertEquals(400.0, result.offsetMs, 20.0)
    }

    @Test
    fun captureStartsThatDifferDoNotChangeTheAnswer() {
        val result = measure(300.0, activeStartMs = 20_000.0, standbyStartMs = 19_850.0)
        assertEquals(300.0, result.offsetMs, 20.0)
    }

    @Test
    fun unrelatedMusicIsNotConfident() {
        val a = capture(Music(seed = 1L, spanSeconds = 30.0), 48_000, 10_000.0, 4.5, 0.0)
        val b = capture(Music(seed = 99L, spanSeconds = 30.0), 44_100, 10_000.0, 4.5, 0.0)
        val result = SpectralOffsetEstimator.estimate(a, 48_000, 10_000.0, b, 44_100, 10_000.0)
        assertTrue(result == null || !result.isConfident())
    }

    @Test
    fun silenceIsNotConfident() {
        val silent = FloatArray(48_000 * 5)
        val result = SpectralOffsetEstimator.estimate(silent, 48_000, 0.0, silent, 48_000, 0.0)
        assertTrue(result == null || !result.isConfident())
    }

    @Test
    fun tooShortABufferGivesNoAnswer() {
        val short = FloatArray(48_000)
        assertNull(SpectralOffsetEstimator.estimate(short, 48_000, 0.0, short, 48_000, 0.0))
    }

    @Test
    fun aShiftBeyondTheSearchIsRefused() {
        val result = measure(2_900.0)
        assertFalse(result.isConfident() && abs(result.offsetMs - 2_900.0) < 20.0)
    }
}
