package com.music.bitchord.playback.smart

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Finds where two renditions of one song line up by matching what they sound
 * like, not how loud they are.
 *
 * Each side is cut into 10 ms frames, every frame is reduced to the energy in
 * [BANDS] mel-spaced bands between [MIN_HZ] and [MAX_HZ] — the range a lossy
 * Opus and a lossless FLAC agree on — and the two frame sequences are
 * correlated over a range of shifts. A loudness-only match locks onto the
 * wrong beat of a repeating track; a per-band spectral match does not.
 *
 * ## Sign
 *
 * [Result.offsetMs] is `standbyTime - activeTime` for the same music: when the
 * standby stream carries a passage [offsetMs] later on its own clock than the
 * active one does, the offset is positive, and the standby position that lines
 * up with an active position `p` is `p + offsetMs`.
 */
internal object SpectralOffsetEstimator {

    const val BANDS = 24
    const val MIN_HZ = 100.0
    const val MAX_HZ = 8000.0
    const val FFT_SIZE = 1024
    const val HOP_MS = 10.0

    /** The widest shift looked for, in frames either side of zero. */
    const val MAX_LAG_FRAMES = 200

    /** A peak this close to the edge of the search is a lag that may lie beyond it. */
    private const val EDGE_FRAMES = 3

    /** Fewer shared frames than this and a score is not worth believing. */
    private const val MIN_OVERLAP_FRAMES = 250

    /** The runner-up is looked for outside this many frames around the best lag. */
    private const val RUNNER_UP_EXCLUSION_FRAMES = 15

    /** A frame quieter than this counts as silence, in dB relative to full scale. */
    private const val SILENCE_DB = -45.0

    class Result(
        /** `standbyTime - activeTime` for the same music, in milliseconds. */
        val offsetMs: Double,
        /** Normalised correlation at the best shift, about -1..1. */
        val score: Double,
        /** The best score at a clearly different shift; a close one means the match is ambiguous. */
        val runnerUp: Double,
        val overlapFrames: Int,
        /** Share of frames on both sides that are louder than silence. */
        val audibleShare: Double,
        /** True when the best shift sits against the edge of the search. */
        val pinnedToEdge: Boolean,
    ) {
        /** Whether the match is good enough to act on. */
        fun isConfident(
            minScore: Double = 0.70,
            minMargin: Double = 0.12,
            minAudibleShare: Double = 0.5,
        ): Boolean = !pinnedToEdge && score >= minScore && score - runnerUp >= minMargin &&
            audibleShare >= minAudibleShare

        override fun toString(): String =
            "offset=${"%.1f".format(offsetMs)}ms score=${"%.2f".format(score)} " +
                "runnerUp=${"%.2f".format(runnerUp)} overlap=$overlapFrames " +
                "audible=${"%.2f".format(audibleShare)} pinned=$pinnedToEdge"
    }

    /**
     * Matches [active] against [standby].
     *
     * [activeStartMs] and [standbyStartMs] are the track times, on each
     * stream's own clock, of the first sample of each buffer. Returns null when
     * either side is too short to hold a single frame sequence worth matching.
     */
    fun estimate(
        active: FloatArray,
        activeRate: Int,
        activeStartMs: Double,
        standby: FloatArray,
        standbyRate: Int,
        standbyStartMs: Double,
    ): Result? {
        val a = frames(active, activeRate) ?: return null
        val s = frames(standby, standbyRate) ?: return null
        val framesA = a.size
        val framesS = s.size
        if (framesA < MIN_OVERLAP_FRAMES || framesS < MIN_OVERLAP_FRAMES) return null

        val na = normalised(a.energy)
        val ns = normalised(s.energy)

        val lags = 2 * MAX_LAG_FRAMES + 1
        val scores = DoubleArray(lags) { Double.NEGATIVE_INFINITY }
        val overlaps = IntArray(lags)
        for (index in 0 until lags) {
            val lag = index - MAX_LAG_FRAMES
            val from = max(0, -lag)
            val to = min(framesA, framesS - lag)
            val overlap = to - from
            if (overlap < MIN_OVERLAP_FRAMES) continue
            var sum = 0.0
            for (i in from until to) {
                val rowA = i * BANDS
                val rowS = (i + lag) * BANDS
                for (b in 0 until BANDS) sum += na[rowA + b] * ns[rowS + b]
            }
            scores[index] = sum / (overlap.toDouble() * BANDS)
            overlaps[index] = overlap
        }

        var best = -1
        for (index in 0 until lags) {
            if (scores[index] > (if (best < 0) Double.NEGATIVE_INFINITY else scores[best])) best = index
        }
        if (best < 0 || scores[best] == Double.NEGATIVE_INFINITY) return null

        var runnerUp = Double.NEGATIVE_INFINITY
        for (index in 0 until lags) {
            if (abs(index - best) <= RUNNER_UP_EXCLUSION_FRAMES) continue
            if (scores[index] > runnerUp) runnerUp = scores[index]
        }
        if (runnerUp == Double.NEGATIVE_INFINITY) runnerUp = 0.0

        // A parabola through the best score and its neighbours puts the peak
        // between frames, which is worth a few milliseconds on a 10 ms grid.
        var refined = 0.0
        if (best in 1 until lags - 1 &&
            scores[best - 1] > Double.NEGATIVE_INFINITY && scores[best + 1] > Double.NEGATIVE_INFINITY
        ) {
            val left = scores[best - 1]
            val centre = scores[best]
            val right = scores[best + 1]
            val denominator = left - 2 * centre + right
            if (denominator < 0.0) refined = (0.5 * (left - right) / denominator).coerceIn(-0.5, 0.5)
        }

        val lagFrames = best - MAX_LAG_FRAMES
        val originA = activeStartMs + a.centreMs
        val originS = standbyStartMs + s.centreMs
        val offsetMs = (lagFrames + refined) * HOP_MS + (originS - originA)
        val audibleShare = (a.audibleShare + s.audibleShare) / 2.0
        return Result(
            offsetMs = offsetMs,
            score = scores[best],
            runnerUp = runnerUp,
            overlapFrames = overlaps[best],
            audibleShare = audibleShare,
            pinnedToEdge = abs(lagFrames) >= MAX_LAG_FRAMES - EDGE_FRAMES,
        )
    }

    private class Frames(
        /** Row-major [frame][band] log energies. */
        val energy: DoubleArray,
        /** The frame count. */
        val size: Int,
        /** Where frame 0's centre falls, in ms after the buffer's first sample. */
        val centreMs: Double,
        val audibleShare: Double,
    )

    private fun frames(samples: FloatArray, rate: Int): Frames? {
        if (rate <= 0) return null
        val hop = (rate * HOP_MS / 1000.0).roundToInt().coerceAtLeast(1)
        val count = (samples.size - FFT_SIZE) / hop + 1
        if (count <= 0) return null

        val edges = bandEdgesBins(rate)
        val window = DoubleArray(FFT_SIZE) { 0.5 - 0.5 * cos(2.0 * PI * it / (FFT_SIZE - 1)) }
        val real = DoubleArray(FFT_SIZE)
        val imag = DoubleArray(FFT_SIZE)
        val out = DoubleArray(count * BANDS)
        var audible = 0
        // Full scale sine through a Hann window reads about this after the
        // transform; used only to turn a frame's level into dB for the silence test.
        val fullScale = FFT_SIZE * 0.25
        for (frame in 0 until count) {
            val start = frame * hop
            var peakPower = 0.0
            for (i in 0 until FFT_SIZE) {
                real[i] = samples[start + i] * window[i]
                imag[i] = 0.0
            }
            fft(real, imag)
            for (b in 0 until BANDS) {
                var power = 0.0
                for (k in edges[b] until edges[b + 1]) {
                    power += real[k] * real[k] + imag[k] * imag[k]
                }
                if (power > peakPower) peakPower = power
                out[frame * BANDS + b] = ln(power + 1e-6)
            }
            val db = 10.0 * ln(max(peakPower, 1e-12) / (fullScale * fullScale)) / ln(10.0)
            if (db > SILENCE_DB) audible++
        }
        val centreMs = (FFT_SIZE / 2.0) / rate * 1000.0
        return Frames(out, count, centreMs, audible.toDouble() / count)
    }

    /** FFT bin edges of the mel-spaced bands for this sample rate. */
    private fun bandEdgesBins(rate: Int): IntArray {
        val nyquist = rate / 2.0
        val maxHz = min(MAX_HZ, nyquist * 0.98)
        val melMin = hzToMel(MIN_HZ)
        val melMax = hzToMel(maxHz)
        val bins = IntArray(BANDS + 1)
        for (b in 0..BANDS) {
            val hz = melToHz(melMin + (melMax - melMin) * b / BANDS)
            bins[b] = ((hz / nyquist) * (FFT_SIZE / 2)).roundToInt().coerceIn(1, FFT_SIZE / 2 - 1)
        }
        // Every band gets at least one bin.
        for (b in 1..BANDS) if (bins[b] <= bins[b - 1]) bins[b] = min(bins[b - 1] + 1, FFT_SIZE / 2)
        return bins
    }

    private fun hzToMel(hz: Double) = 2595.0 * ln(1.0 + hz / 700.0) / ln(10.0)

    private fun melToHz(mel: Double) = 700.0 * (10.0.pow(mel / 2595.0) - 1.0)

    /** Each band's sequence brought to zero mean and unit variance. */
    private fun normalised(energy: DoubleArray): DoubleArray {
        val count = energy.size / BANDS
        val out = DoubleArray(energy.size)
        for (b in 0 until BANDS) {
            var mean = 0.0
            for (f in 0 until count) mean += energy[f * BANDS + b]
            mean /= count
            var variance = 0.0
            for (f in 0 until count) {
                val d = energy[f * BANDS + b] - mean
                variance += d * d
            }
            val deviation = sqrt(variance / count).coerceAtLeast(1e-9)
            for (f in 0 until count) out[f * BANDS + b] = (energy[f * BANDS + b] - mean) / deviation
        }
        return out
    }

    /** In-place radix-2 FFT of [real] and [imag], whose length is a power of two. */
    private fun fft(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }
        var length = 2
        while (length <= n) {
            val angle = -2.0 * PI / length
            val wr = cos(angle)
            val wi = sin(angle)
            var i = 0
            while (i < n) {
                var cr = 1.0
                var ci = 0.0
                for (k in 0 until length / 2) {
                    val ur = real[i + k]
                    val ui = imag[i + k]
                    val vr = real[i + k + length / 2] * cr - imag[i + k + length / 2] * ci
                    val vi = real[i + k + length / 2] * ci + imag[i + k + length / 2] * cr
                    real[i + k] = ur + vr
                    imag[i + k] = ui + vi
                    real[i + k + length / 2] = ur - vr
                    imag[i + k + length / 2] = ui - vi
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = nr
                }
                i += length
            }
            length = length shl 1
        }
    }
}
