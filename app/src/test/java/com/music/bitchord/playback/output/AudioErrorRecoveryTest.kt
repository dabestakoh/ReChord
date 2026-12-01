package com.music.bitchord.playback.output

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioErrorRecoveryTest {
    private var now = 0L
    private val recovery = AudioErrorRecovery { now }

    @Test
    fun repeatedFailuresClimbTheLadderAndStop() {
        assertEquals(AudioErrorRecovery.Step.RETRY, recovery.next())
        assertEquals(AudioErrorRecovery.Step.SYSTEM_DEFAULT, recovery.next())
        repeat(5) { assertEquals(AudioErrorRecovery.Step.STOP, recovery.next()) }
    }

    @Test
    fun aQuietSpellOrANewOutputStartsOver() {
        repeat(3) { recovery.next() }
        now += AudioErrorRecovery.QUIET_MS + 1
        assertEquals(AudioErrorRecovery.Step.RETRY, recovery.next())
        recovery.next()
        recovery.reset()
        assertEquals(AudioErrorRecovery.Step.RETRY, recovery.next())
    }

    @Test
    fun onlyAudioOutputErrorsAreTheOutputs() {
        assertTrue(AudioErrorRecovery.isOutputError(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED))
        assertTrue(AudioErrorRecovery.isOutputError(PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED))
        assertFalse(AudioErrorRecovery.isOutputError(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertFalse(AudioErrorRecovery.isOutputError(PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertFalse(AudioErrorRecovery.isOutputError(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED))
    }
}
