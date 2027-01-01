package com.music.bitchord.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekSettingsTest {

    @Test
    fun seekIncrementClampsBetweenOneAndTwentySeconds() {
        val original = AppSettings.seekIncrementSeconds.value
        try {
            AppSettings.setSeekIncrementSeconds(0)
            assertEquals(MIN_SEEK_INCREMENT_SECONDS, AppSettings.seekIncrementSeconds.value)

            AppSettings.setSeekIncrementSeconds(-15)
            assertEquals(MIN_SEEK_INCREMENT_SECONDS, AppSettings.seekIncrementSeconds.value)

            AppSettings.setSeekIncrementSeconds(7)
            assertEquals(7, AppSettings.seekIncrementSeconds.value)

            AppSettings.setSeekIncrementSeconds(25)
            assertEquals(MAX_SEEK_INCREMENT_SECONDS, AppSettings.seekIncrementSeconds.value)

            AppSettings.setSeekIncrementSeconds(DEFAULT_SEEK_INCREMENT_SECONDS)
            assertEquals(10, AppSettings.seekIncrementSeconds.value)
        } finally {
            AppSettings.setSeekIncrementSeconds(original)
        }
    }

    @Test
    fun doubleTapArtworkDefaultsOnAndToggles() {
        val original = AppSettings.doubleTapArtworkToSeek.value
        try {
            AppSettings.setDoubleTapArtworkToSeek(false)
            assertEquals(false, AppSettings.doubleTapArtworkToSeek.value)
            AppSettings.setDoubleTapArtworkToSeek(true)
            assertTrue(AppSettings.doubleTapArtworkToSeek.value)
        } finally {
            AppSettings.setDoubleTapArtworkToSeek(original)
        }
    }
}
