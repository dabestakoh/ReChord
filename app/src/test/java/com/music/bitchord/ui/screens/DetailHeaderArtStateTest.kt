package com.music.bitchord.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailHeaderArtStateTest {

    @Test
    fun errorLatchesArtFailedAcrossSubsequentLoadingAndEmptyStates() {
        var failed = false
        failed = nextArtFailedState(failed, isError = true, isSuccess = false)
        assertTrue(failed)

        // Swapping from bleed AsyncImage to fallback sleeve emits Loading/Empty.
        // Keeping failed = true breaks the bleed <-> !bleed flicker loop.
        failed = nextArtFailedState(failed, isError = false, isSuccess = false)
        assertTrue(failed)
    }

    @Test
    fun successClearsArtFailed() {
        val cleared = nextArtFailedState(currentFailed = true, isError = false, isSuccess = true)
        assertFalse(cleared)
    }

    @Test
    fun loadingBeforeErrorKeepsHealthyStateFalse() {
        val stillHealthy = nextArtFailedState(currentFailed = false, isError = false, isSuccess = false)
        assertFalse(stillHealthy)
    }
}
