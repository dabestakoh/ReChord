package com.music.bitchord

import com.music.bitchord.data.local.LocalArtworkDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalArtworkDecoderCapTest {
    @Test
    fun fullCoverMaxBudgetIs1600Px() {
        assertEquals(1600, LocalArtworkDecoder.FULL_COVER_MAX_PX)
    }

    @Test
    fun computeSampleSizeUsesPowerOfTwoFloor() {
        assertEquals(1, LocalArtworkDecoder.computeSampleSize(1200, 1200, 1600))
        assertEquals(1, LocalArtworkDecoder.computeSampleSize(1600, 1600, 1600))
        assertEquals(2, LocalArtworkDecoder.computeSampleSize(4000, 4000, 1600))
        assertEquals(4, LocalArtworkDecoder.computeSampleSize(6400, 4800, 1600))
    }

    @Test
    fun computeScaledDimensionsCapsLongestSideAndKeepsAspectRatio() {
        assertEquals(1200 to 900, LocalArtworkDecoder.computeScaledDimensions(1200, 900, 1600))
        assertEquals(1600 to 1600, LocalArtworkDecoder.computeScaledDimensions(4000, 4000, 1600))
        val (w, h) = LocalArtworkDecoder.computeScaledDimensions(4000, 2000, 1600)
        assertEquals(1600, w)
        assertEquals(800, h)
        assertTrue(maxOf(w, h) <= LocalArtworkDecoder.FULL_COVER_MAX_PX)
    }

    @Test
    fun computeScaledDimensionsClampsPortraitAndTinySizes() {
        val (w, h) = LocalArtworkDecoder.computeScaledDimensions(2000, 4000, 1600)
        assertEquals(800, w)
        assertEquals(1600, h)
        assertEquals(1 to 1, LocalArtworkDecoder.computeScaledDimensions(0, 0, 1600))
    }
}
