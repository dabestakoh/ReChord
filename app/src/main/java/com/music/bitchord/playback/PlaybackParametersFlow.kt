package com.music.bitchord.playback

import androidx.media3.common.PlaybackParameters
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

internal const val PLAYBACK_PARAMETERS_SETTLE_MS = 150L

/**
 * Combines speed, pitch semitones, and concert tuning into Media3 [PlaybackParameters],
 * emitting the initial value immediately and coalescing rapid subsequent changes so
 * PCM16 [androidx.media3.common.audio.SonicAudioProcessor] is not drained and recreated
 * dozens of times per second.
 */
@OptIn(FlowPreview::class)
internal fun playbackParametersFlow(
    speed: Flow<Float>,
    pitchSemitones: Flow<Float>,
    concertTuning: Flow<ConcertTuning>,
    settleDelayMs: Long = PLAYBACK_PARAMETERS_SETTLE_MS,
): Flow<PlaybackParameters> = flow {
    var initial = true
    combine(speed, pitchSemitones, concertTuning) { s, st, tuning ->
        PlaybackParameters(s, PlaybackTuning.effectivePitch(st, tuning))
    }.distinctUntilChanged().debounce {
        if (initial) {
            initial = false
            0L
        } else {
            settleDelayMs
        }
    }.collect { emit(it) }
}
