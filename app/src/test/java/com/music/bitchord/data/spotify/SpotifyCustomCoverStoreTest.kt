package com.music.bitchord.data.spotify

import android.content.Context
import android.content.ContextWrapper
import com.music.bitchord.data.NormalizedJpeg
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SpotifyCustomCoverStoreTest {
    private lateinit var tempDir: File
    private lateinit var fakeContext: Context

    @Before
    fun setUp() {
        SpotifyCustomCoverStore.resetForTests()
        tempDir = Files.createTempDirectory("spotify_covers_test").toFile()
        fakeContext = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = tempDir
        }
    }

    @After
    fun tearDown() {
        SpotifyCustomCoverStore.resetForTests()
        tempDir.deleteRecursively()
    }

    @Test
    fun `setCover persists file and survives rehydration`() = runBlocking {
        val jpeg = NormalizedJpeg(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3), 100, 100)
        val url = SpotifyCustomCoverStore.setCover(fakeContext, "acctA", "liked", jpeg)
        assertNotNull(url)
        assertTrue(url!!.startsWith("file://"))
        val savedFile = File(url.removePrefix("file://"))
        assertTrue(savedFile.isFile)
        assertEquals(url, SpotifyCustomCoverStore.coverUrlFor(fakeContext, "acctA", "liked"))

        // Simulate cold start rehydration from disk.
        SpotifyCustomCoverStore.resetForTests()
        assertEquals(url, SpotifyCustomCoverStore.coverUrlFor(fakeContext, "acctA", "liked"))
    }

    @Test
    fun `covers are isolated per Spotify account`() = runBlocking {
        val jpegA = NormalizedJpeg(byteArrayOf(1, 2, 3), 10, 10)
        val jpegB = NormalizedJpeg(byteArrayOf(4, 5, 6), 10, 10)
        val urlA = SpotifyCustomCoverStore.setCover(fakeContext, "acctA", "liked", jpegA)
        val urlB = SpotifyCustomCoverStore.setCover(fakeContext, "acctB", "liked", jpegB)
        assertNotNull(urlA)
        assertNotNull(urlB)
        assertEquals(urlA, SpotifyCustomCoverStore.coverUrlFor(fakeContext, "acctA", "liked"))
        assertEquals(urlB, SpotifyCustomCoverStore.coverUrlFor(fakeContext, "acctB", "liked"))
        assertNull(SpotifyCustomCoverStore.coverUrlFor(fakeContext, "acctC", "liked"))
    }

    @Test
    fun `overwriting and resetting deletes old files cleanly`() = runBlocking {
        val first = SpotifyCustomCoverStore.setCover(
            fakeContext,
            "acctA",
            "pl_1",
            NormalizedJpeg(byteArrayOf(1, 2, 3), 10, 10),
        )!!
        val firstFile = File(first.removePrefix("file://"))
        assertTrue(firstFile.isFile)

        // Ensure unique timestamp for second write.
        Thread.sleep(5)
        val second = SpotifyCustomCoverStore.setCover(
            fakeContext,
            "acctA",
            "pl_1",
            NormalizedJpeg(byteArrayOf(9, 8, 7), 10, 10),
        )!!
        val secondFile = File(second.removePrefix("file://"))
        assertTrue(secondFile.isFile)
        assertFalse(firstFile.exists())

        // Resetting clears both the file and index entry.
        val cleared = SpotifyCustomCoverStore.setCover(fakeContext, "acctA", "pl_1", null)
        assertNull(cleared)
        assertFalse(secondFile.exists())
        assertNull(SpotifyCustomCoverStore.coverUrlFor(fakeContext, "acctA", "pl_1"))
    }

    @Test
    fun `missing file on disk self-heals to null`() = runBlocking {
        val url = SpotifyCustomCoverStore.setCover(
            fakeContext,
            "acctA",
            "folder_1",
            NormalizedJpeg(byteArrayOf(1, 2, 3), 10, 10),
        )!!
        File(url.removePrefix("file://")).delete()
        assertNull(SpotifyCustomCoverStore.coverUrlFor(fakeContext, "acctA", "folder_1"))
    }
}
