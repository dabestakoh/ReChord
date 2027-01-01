package com.music.bitchord.playback.audio

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs

/**
 * Abstraction over native Signalsmith Stretch pitch shifting so [PrecisionAudioSink]
 * can be unit-tested on the JVM without loading `libbitchord_loopmix.so`.
 */
interface PitchShifterBackend {
    val isAvailable: Boolean
    fun create(channels: Int, sampleRate: Int): Long
    fun setPitchFactor(handle: Long, factor: Float)
    fun processInterleaved(handle: Long, interleaved: FloatArray, frameCount: Int)
    fun latencyFrames(handle: Long): Int = 0
    fun reset(handle: Long)
    fun destroy(handle: Long)
}

internal object SignalsmithPitchNative : PitchShifterBackend {
    override val isAvailable: Boolean by lazy {
        try {
            System.loadLibrary("bitchord_loopmix")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    override fun create(channels: Int, sampleRate: Int): Long =
        if (isAvailable) nativeCreate(channels, sampleRate) else 0L

    override fun setPitchFactor(handle: Long, factor: Float) {
        if (handle != 0L) nativeSetPitchFactor(handle, factor)
    }

    override fun processInterleaved(handle: Long, interleaved: FloatArray, frameCount: Int) {
        if (handle != 0L && frameCount > 0) nativeProcessInterleaved(handle, interleaved, frameCount)
    }

    override fun latencyFrames(handle: Long): Int =
        if (handle != 0L) nativeLatencyFrames(handle) else 0

    override fun reset(handle: Long) {
        if (handle != 0L) nativeReset(handle)
    }

    override fun destroy(handle: Long) {
        if (handle != 0L) nativeDestroy(handle)
    }

    @JvmStatic private external fun nativeCreate(channels: Int, sampleRate: Int): Long
    @JvmStatic private external fun nativeSetPitchFactor(handle: Long, factor: Float)
    @JvmStatic private external fun nativeProcessInterleaved(handle: Long, interleaved: FloatArray, frameCount: Int)
    @JvmStatic private external fun nativeLatencyFrames(handle: Long): Int
    @JvmStatic private external fun nativeReset(handle: Long)
    @JvmStatic private external fun nativeDestroy(handle: Long)
}

/**
 * STFT phase-vocoder pitch shifter backed by Signalsmith Stretch (`libbitchord_loopmix.so`).
 * Preserves exact 1:1 input/output frame count when only transposing pitch, covering both
 * PCM16 and Float32 routes inside [PrecisionAudioSink] with zero JNI calls at unity pitch.
 */
class SignalsmithPitchProcessor(
    private val backend: PitchShifterBackend = SignalsmithPitchNative,
) : FloatAudioProcessor {
    private val lock = ReentrantLock()
    private var handle: Long = 0L
    @Volatile private var hasHandle: Boolean = false
    private var configuredChannels: Int = 0
    private var configuredSampleRate: Int = 0
    @Volatile private var pitchFactor: Float = 1.0f
    @Volatile private var cachedLatencyFrames: Int = 0
    @Volatile private var cachedLatencyUs: Long = 0L

    val isAvailable: Boolean get() = backend.isAvailable

    val isReady: Boolean get() = backend.isAvailable && hasHandle

    val isActive: Boolean get() = isReady && abs(pitchFactor - 1.0f) > UNITY_EPSILON

    /** Algorithmic STFT latency in frames when pitch shifting is active, else 0. */
    val latencyFrames: Int get() = if (isActive) cachedLatencyFrames else 0

    /** Algorithmic STFT latency in microseconds when pitch shifting is active, else 0. */
    val latencyUs: Long get() = if (isActive) cachedLatencyUs else 0L

    fun setPitchFactor(factor: Float) {
        val clamped = factor.coerceIn(0.5f, 2.0f)
        lock.withLock {
            val wasActive = abs(pitchFactor - 1.0f) > UNITY_EPSILON
            val nowActive = abs(clamped - 1.0f) > UNITY_EPSILON
            pitchFactor = clamped
            if (handle != 0L) {
                if (!wasActive && nowActive) {
                    backend.reset(handle)
                }
                backend.setPitchFactor(handle, clamped)
            }
        }
    }

    override fun configure(sampleRate: Int, channelCount: Int) {
        if (!backend.isAvailable) return
        lock.withLock {
            if (handle != 0L && configuredSampleRate == sampleRate && configuredChannels == channelCount) {
                backend.setPitchFactor(handle, pitchFactor)
                return
            }
            if (handle != 0L) {
                backend.destroy(handle)
                handle = 0L
                hasHandle = false
            }
            configuredSampleRate = sampleRate
            configuredChannels = channelCount
            if (sampleRate > 0 && channelCount in 1..MAX_CHANNELS) {
                handle = backend.create(channelCount, sampleRate)
                hasHandle = handle != 0L
                if (handle != 0L) {
                    val frames = backend.latencyFrames(handle).coerceAtLeast(0)
                    cachedLatencyFrames = frames
                    cachedLatencyUs = frames.toLong() * 1_000_000L / sampleRate.toLong()
                    backend.setPitchFactor(handle, pitchFactor)
                } else {
                    cachedLatencyFrames = 0
                    cachedLatencyUs = 0L
                }
            } else {
                hasHandle = false
                cachedLatencyFrames = 0
                cachedLatencyUs = 0L
            }
        }
    }

    override fun process(block: AudioBlock) {
        if (!isActive || block.frameCount <= 0) return
        lock.withLock {
            val h = handle
            if (h == 0L || abs(pitchFactor - 1.0f) <= UNITY_EPSILON) return
            backend.processInterleaved(h, block.samples, block.frameCount)
        }
    }

    override fun flush() = reset()

    override fun reset() {
        lock.withLock {
            if (handle != 0L) backend.reset(handle)
        }
    }

    fun close() {
        lock.withLock {
            if (handle != 0L) {
                backend.destroy(handle)
                handle = 0L
            }
            hasHandle = false
            configuredChannels = 0
            configuredSampleRate = 0
            cachedLatencyFrames = 0
            cachedLatencyUs = 0L
        }
    }

    companion object {
        const val UNITY_EPSILON = 1e-4f
        private const val MAX_CHANNELS = 8
    }
}
