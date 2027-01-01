package com.music.bitchord

import com.music.bitchord.data.local.LocalArtwork
import com.music.bitchord.data.local.LocalLibraryScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLibraryMemoryAndResetTest {

    @Test
    fun recommendedWorkerCount_capsAtTwoOn256MbHeapDevices() {
        assertEquals(2, LocalLibraryScanner.recommendedWorkerCount(processors = 8, maxHeapMb = 256L))
        assertEquals(2, LocalLibraryScanner.recommendedWorkerCount(processors = 6, maxHeapMb = 192L))
        assertEquals(8, LocalLibraryScanner.recommendedWorkerCount(processors = 8, maxHeapMb = 512L))
        assertEquals(4, LocalLibraryScanner.recommendedWorkerCount(processors = 4, maxHeapMb = 512L))
    }

    @Test
    fun shouldGuardSilentEmptyScan_protectsExistingLibraryOnSilentCheckOnly() {
        assertTrue(
            LocalLibraryScanner.shouldGuardSilentEmptyScan(
                isSilentCheck = true,
                hadPreviousEntries = true,
                hasLiveSongs = false,
                hasPersistedIndex = false,
            ),
        )
        assertTrue(
            LocalLibraryScanner.shouldGuardSilentEmptyScan(
                isSilentCheck = true,
                hadPreviousEntries = false,
                hasLiveSongs = false,
                hasPersistedIndex = true,
            ),
        )
        assertFalse(
            LocalLibraryScanner.shouldGuardSilentEmptyScan(
                isSilentCheck = false,
                hadPreviousEntries = true,
                hasLiveSongs = true,
                hasPersistedIndex = true,
            ),
        )
        assertFalse(
            LocalLibraryScanner.shouldGuardSilentEmptyScan(
                isSilentCheck = true,
                hadPreviousEntries = false,
                hasLiveSongs = false,
                hasPersistedIndex = false,
            ),
        )
    }

    @Test
    fun prewarmConcurrencyAndHeapHeadroom_throttleOn256MbHeaps() {
        assertEquals(1, LocalArtwork.prewarmWorkerCount(playbackActive = false, maxHeapMb = 256L))
        assertEquals(1, LocalArtwork.prewarmWorkerCount(playbackActive = true, maxHeapMb = 512L))
        assertEquals(2, LocalArtwork.prewarmWorkerCount(playbackActive = false, maxHeapMb = 512L))

        val mb = 1024L * 1024L
        // 256 MB heap stops warming at >= 65% used (167 MB > 166.4 MB)
        assertFalse(LocalArtwork.hasHeapHeadroomForPrewarm(usedBytes = 170L * mb, maxBytes = 256L * mb))
        assertTrue(LocalArtwork.hasHeapHeadroomForPrewarm(usedBytes = 150L * mb, maxBytes = 256L * mb))
        // 512 MB heap keeps 75% ceiling (360 MB < 384 MB)
        assertTrue(LocalArtwork.hasHeapHeadroomForPrewarm(usedBytes = 360L * mb, maxBytes = 512L * mb))
        assertFalse(LocalArtwork.hasHeapHeadroomForPrewarm(usedBytes = 390L * mb, maxBytes = 512L * mb))
    }
}
