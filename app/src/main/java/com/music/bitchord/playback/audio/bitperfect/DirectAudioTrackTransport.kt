/*
 * Copyright (C) 2026 BitChord Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 */
package com.music.bitchord.playback.audio.bitperfect

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import java.nio.ByteBuffer

/**
 * Exact-rate, mixer-free PCM through Android's Direct AudioTrack path
 * (`AUDIO_OUTPUT_FLAG_DIRECT`), used on Android 10+ DAPs (HiBy DTA, FiiO,
 * Shanling, iBasso, etc.) whose HAL exposes `direct_pcm` up to 384 kHz /
 * 24- or 32-bit but does not implement AAudio MMAP `SharingMode::Exclusive`.
 *
 * Regular phones without a `direct_pcm` HAL profile return false from
 * [isDirectSupported] and cleanly fall back to standard output with all
 * effects unlocked.
 */
@RequiresApi(29)
internal class DirectAudioTrackTransport private constructor(
    private val device: AudioDeviceInfo,
    track: AudioTrack,
    override val sampleRate: Int,
    override val channelCount: Int,
    override val outputBits: Int,
    override val bufferSizeFrames: Long,
) : BitPerfectTransport {

    override val driver = BitPerfectDriver.DIRECT_PCM
    override val deviceName: String =
        device.productName?.toString().orEmpty().ifBlank { "Wired Hi-Res DAC" }

    private val session = AudioTrackTransportSession(track, device, sampleRate, channelCount, outputBits)
    override val generation: Long get() = session.generation
    val routeVerified: Boolean get() = session.routeVerified

    override fun write(buffer: ByteBuffer, generation: Long, startFrame: Long) =
        session.write(buffer, generation, startFrame)

    override fun play() = session.play()
    override fun pause() = session.pause()
    override fun flush() = session.flush()
    override fun requestDrain(finalFrame: Long) = session.requestDrain(finalFrame)
    override fun healthCheck() = session.healthCheck()
    override fun close() = session.close()

    companion object {
        private const val TAG = "DirectAudioTrack"
        private const val MAX_RATE_ATTEMPTS = 3

        val ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        /**
         * Probes every standard PCM rate up to 384 kHz for Direct AudioTrack support
         * without opening any hardware stream. Called once per wired device and persisted.
         */
        fun probeCapabilities(channels: Int = 2): Map<Int, Set<Int>> {
            val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
            val candidateDepths = directPcmDepths(16, convert = false, widePcm = Build.VERSION.SDK_INT >= 31)
            val result = LinkedHashMap<Int, Set<Int>>()
            for (rate in BitPerfectPcm.STANDARD_RATES.filter { it <= 384_000 }) {
                val supported = candidateDepths.filterTo(LinkedHashSet()) { bits ->
                    val format = buildAudioFormat(rate, mask, bits) ?: return@filterTo false
                    isDirectSupported(format)
                }
                if (supported.isNotEmpty()) result[rate] = supported
            }
            return result
        }

        fun canOpenExact(rate: Int, channels: Int, sourceBits: Int): Boolean {
            if (Build.VERSION.SDK_INT < 29 || channels !in 1..2) return false
            val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
            val candidateDepths = directPcmDepths(sourceBits, convert = false, widePcm = Build.VERSION.SDK_INT >= 31)
            return candidateDepths.any { bits ->
                val format = buildAudioFormat(rate, mask, bits) ?: return@any false
                isDirectSupported(format)
            }
        }

        fun open(
            manager: AudioManager,
            rate: Int,
            channels: Int,
            sourceBits: Int,
            convert: Boolean,
            cachedCapabilities: Map<Int, Set<Int>>? = null,
            targetDevice: AudioDeviceInfo? = null,
        ): DirectAudioTrackTransport {
            val wired = targetDevice ?: ExclusiveTransport.wiredHiResDevice(manager)
                ?: throw BitPerfectTransportException("exclusive_unavailable")
            val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
            val offered = cachedCapabilities?.keys?.takeIf { it.isNotEmpty() }?.toList()
                ?: wired.sampleRates.takeIf { it.isNotEmpty() }?.toList()
                ?: BitPerfectPcm.STANDARD_RATES
            val rates = if (convert) {
                BitPerfectPcm.rankRates(rate, offered + rate).take(MAX_RATE_ATTEMPTS)
            } else {
                listOf(rate)
            }
            val candidateDepths = directPcmDepths(sourceBits, convert, widePcm = Build.VERSION.SDK_INT >= 31)

            var lastError: Throwable? = null
            var supportedFormat = false
            val candidates = rates.flatMap { candidateRate -> candidateDepths.map { candidateRate to it } }
            for ((candidateRate, chosenBits) in candidates) {
                val encoding = encodingForBits(chosenBits) ?: continue
                val audioFormat = buildAudioFormat(candidateRate, mask, chosenBits) ?: continue
                if (cachedCapabilities?.get(candidateRate)?.contains(chosenBits) != true) {
                    val supported = try {
                        queryDirectSupport(audioFormat)
                    } catch (error: Exception) {
                        lastError = error
                        continue
                    }
                    if (!supported) continue
                }
                supportedFormat = true

                var track: AudioTrack? = null
                try {
                    val minimum = AudioTrack.getMinBufferSize(candidateRate, mask, encoding)
                    if (minimum <= 0) continue
                    val frameBytes = channels * (chosenBits / 8)
                    val bufferBytes = maxOf(minimum * 2, (candidateRate / 2) * frameBytes)
                        .let { (it / frameBytes) * frameBytes }
                        .coerceAtLeast(frameBytes)
                    track = AudioTrack.Builder()
                        .setAudioAttributes(ATTRIBUTES)
                        .setAudioFormat(audioFormat)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .setBufferSizeInBytes(bufferBytes)
                        .build()
                    if (!track.setPreferredDevice(wired)) {
                        track.release()
                        continue
                    }
                    if (track.state != AudioTrack.STATE_INITIALIZED ||
                        track.sampleRate != candidateRate ||
                        track.audioFormat != encoding ||
                        track.channelCount != channels
                    ) {
                        track.release()
                        continue
                    }
                    track.setVolume(1f)
                    if (Build.VERSION.SDK_INT >= 31) track.setStartThresholdInFrames(1)
                    Log.i(
                        TAG,
                        "Opened Direct Hi-Res PCM on ${wired.productName}: ${candidateRate}Hz/${chosenBits}-bit (source ${rate}Hz/${sourceBits}-bit)",
                    )
                    return DirectAudioTrackTransport(
                        device = wired,
                        track = track,
                        sampleRate = candidateRate,
                        channelCount = channels,
                        outputBits = chosenBits,
                        bufferSizeFrames = track.bufferSizeInFrames.toLong(),
                    )
                } catch (error: Exception) {
                    runCatching { track?.release() }
                    lastError = error
                }
            }
            throw BitPerfectTransportException(
                "exclusive_unavailable",
                lastError,
                kind = if (supportedFormat || lastError != null) FailureKind.IO else FailureKind.FORMAT_REJECTED,
            )
        }

        private fun encodingForBits(bits: Int): Int? = when (bits) {
            16 -> AudioFormat.ENCODING_PCM_16BIT
            24 -> if (Build.VERSION.SDK_INT >= 31) AudioFormat.ENCODING_PCM_24BIT_PACKED else null
            32 -> if (Build.VERSION.SDK_INT >= 31) AudioFormat.ENCODING_PCM_32BIT else null
            else -> null
        }

        private fun buildAudioFormat(rate: Int, mask: Int, bits: Int): AudioFormat? {
            val encoding = encodingForBits(bits) ?: return null
            return runCatching {
                AudioFormat.Builder()
                    .setEncoding(encoding)
                    .setSampleRate(rate)
                    .setChannelMask(mask)
                    .build()
            }.getOrNull()
        }

        private fun isDirectSupported(format: AudioFormat): Boolean =
            runCatching { queryDirectSupport(format) }.getOrDefault(false)

        private fun queryDirectSupport(format: AudioFormat): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                AudioManager.getDirectPlaybackSupport(format, ATTRIBUTES) !=
                    AudioManager.DIRECT_PLAYBACK_NOT_SUPPORTED
            } else {
                @Suppress("DEPRECATION")
                AudioTrack.isDirectPlaybackSupported(format, ATTRIBUTES)
            }
    }
}

internal fun directPcmDepths(sourceBits: Int, convert: Boolean, widePcm: Boolean): List<Int> =
    (if (widePcm) listOf(32, 24, 16) else listOf(16)).filter { convert || it >= sourceBits }
