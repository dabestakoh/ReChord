package com.music.bitchord.ui.tv.search

import android.app.Activity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvVoiceSearchTest {

    @Test
    fun recognizedResultTrimsAndUsesFirstMatch() {
        val outcome = parseVoiceSearchResult(
            resultCode = Activity.RESULT_OK,
            matches = listOf("  Bohemian Rhapsody  ", "Other Match"),
        )
        assertEquals(VoiceSearchOutcome.Recognized("Bohemian Rhapsody"), outcome)
    }

    @Test
    fun blankOrEmptyOkResultReturnsError() {
        assertTrue(parseVoiceSearchResult(Activity.RESULT_OK, emptyList()) is VoiceSearchOutcome.Error)
        assertTrue(parseVoiceSearchResult(Activity.RESULT_OK, listOf("   ")) is VoiceSearchOutcome.Error)
        assertTrue(parseVoiceSearchResult(Activity.RESULT_OK, matches = null) is VoiceSearchOutcome.Error)
    }

    @Test
    fun cancelledResultReturnsCancelled() {
        assertEquals(
            VoiceSearchOutcome.Cancelled,
            parseVoiceSearchResult(Activity.RESULT_CANCELED, listOf("ignored")),
        )
    }

    @Test
    fun unknownResultCodeReturnsError() {
        assertTrue(parseVoiceSearchResult(42, listOf("ignored")) is VoiceSearchOutcome.Error)
    }
}
