package com.music.bitchord.playback.audio

import androidx.media3.common.C
import kotlin.math.abs

/**
 * A few seconds of one player's audio, kept so a quality upgrade can measure
 * how the two renditions line up. See
 * [com.music.bitchord.playback.smart.SpectralOffsetEstimator].
 *
 * Idle until [arm] is called. While idle, [observe] returns on its first line,
 * so a player that is not being measured pays nothing for carrying one. While
 * armed it downmixes each block into a buffer that was allocated when it was
 * armed, never on the audio thread, and stops by itself when the buffer is full.
 *
 * Each sample is tied to the track time its block carried, so the two sides can
 * be compared on their own clocks rather than on when the blocks happened to
 * arrive: a decoder runs ahead of what is audible by a varying amount, and
 * arrival time would bake that into the answer.
 *
 * Anything that breaks the run of audio — a seek, a flush, a change of sample
 * rate, a gap in the timestamps — marks the capture invalid rather than
 * stitching across it, because a stitched buffer would measure a shift that
 * isn't there.
 */
class AlignmentTap {

    class Capture internal constructor(capacitySamples: Int, private val seconds: Double) {
        internal val samples = FloatArray(capacitySamples)

        /** How many samples make the capture complete, known once the rate is. */
        internal val target: Int get() = if (sampleRate > 0) minOf(samples.size, (sampleRate * seconds).toInt()) else samples.size

        @Volatile
        var written = 0
            internal set

        @Volatile
        var sampleRate = 0
            internal set

        /** Track time, on the stream's own clock, of the first sample. */
        @Volatile
        var startTrackUs = C.TIME_UNSET
            internal set

        @Volatile
        var invalid = false
            internal set

        val isFull: Boolean get() = sampleRate > 0 && written >= target

        /** The audio, once complete and unbroken. */
        fun audioOrNull(): FloatArray? = if (isFull && !invalid) samples.copyOf(target) else null
    }

    @Volatile
    private var capture: Capture? = null

    /** Starts recording the next [seconds] of audio, discarding any earlier capture. */
    fun arm(seconds: Double = CAPTURE_SECONDS): Capture {
        val fresh = Capture((MAX_SAMPLE_RATE * seconds).toInt(), seconds)
        capture = fresh
        return fresh
    }

    fun disarm() {
        capture = null
    }

    /** A seek or flush broke the run of audio. */
    fun reset() {
        val c = capture ?: return
        if (!c.isFull) c.invalid = true
    }

    /**
     * Called on the audio thread with each block about to enter the effect
     * chain. [trackUs] is the block's time on the stream's own clock.
     */
    fun observe(block: AudioBlock, sampleRate: Int, trackUs: Long) {
        val c = capture ?: return
        if (c.invalid || c.isFull || block.frameCount <= 0 || sampleRate <= 0) return
        if (trackUs == C.TIME_UNSET) {
            c.invalid = true
            return
        }
        if (c.written == 0) {
            c.sampleRate = sampleRate
            c.startTrackUs = trackUs
        } else {
            if (sampleRate != c.sampleRate) {
                c.invalid = true
                return
            }
            val expectedUs = c.startTrackUs + c.written * 1_000_000L / sampleRate
            if (abs(trackUs - expectedUs) > MAX_GAP_US) {
                c.invalid = true
                return
            }
        }
        val channels = block.channelCount.coerceAtLeast(1)
        val source = block.samples
        var at = 0
        var out = c.written
        val room = c.target - out
        val frames = minOf(block.frameCount, room)
        for (frame in 0 until frames) {
            var sum = 0f
            for (channel in 0 until channels) sum += source[at++]
            c.samples[out++] = sum / channels
        }
        c.written = out
    }

    companion object {
        /** Long enough to hold a few seconds of music at any rate up to this. */
        private const val MAX_SAMPLE_RATE = 192_000

        const val CAPTURE_SECONDS = 4.5

        /** Timestamps that wander by more than this are not one unbroken run. */
        private const val MAX_GAP_US = 20_000L
    }
}
