package com.music.bitchord.download

import com.music.bitchord.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadMultiCopyTest {

    @Test
    fun `saved copies migration preserves existing copies and wraps legacy saved entries`() {
        val legacySaved = mapOf(
            "v1" to "content://media/external/audio/media/1",
            "v2" to "file:///downloads/v2.m4a",
        )
        val persisted = mapOf(
            "v1" to listOf(
                SavedCopy("content://media/external/audio/media/1", "Artist/Album", "MPREb1"),
                SavedCopy("content://media/external/audio/media/2", "Playlists/Gym", "VLPL1"),
            ),
        )
        val migrated = migrateSavedCopies(legacySaved, persisted)
        assertEquals(2, migrated["v1"]?.size)
        assertEquals(1, migrated["v2"]?.size)
        assertEquals("file:///downloads/v2.m4a", migrated["v2"]?.first()?.uri)
        assertEquals("", migrated["v2"]?.first()?.relativeFolder)

        val primary = derivePrimarySaved(migrated)
        assertEquals("content://media/external/audio/media/1", primary["v1"])
        assertEquals("file:///downloads/v2.m4a", primary["v2"])
    }

    @Test
    fun `copyInFolder matches case-insensitively and ignores other folders`() {
        val copies = mapOf(
            "v1" to listOf(
                SavedCopy("content://1", "The Weeknd/After Hours", "MPREb1"),
                SavedCopy("content://2", "Playlists/Gym Mix", "VLPL1"),
            ),
        )
        assertEquals("content://1", Downloads.copyInFolder("v1", "the weeknd/after hours/", copies)?.uri)
        assertEquals("content://2", Downloads.copyInFolder("v1", "Playlists/Gym Mix", copies)?.uri)
        assertNull(Downloads.copyInFolder("v1", "Playlists/Road Trip", copies))
        assertNull(Downloads.copyInFolder("v1", "Playlists/Gym Mix", copies) { false })
    }

    @Test
    fun `isOwnedDownload checks all saved copies`() {
        val saved = mapOf("v1" to "content://1")
        val copies = mapOf(
            "v1" to listOf(
                SavedCopy("content://1", "Artist/Album"),
                SavedCopy("content://2", "Playlists/Mix"),
            ),
        )
        assertTrue(isOwnedDownload("v1", "content://1", saved, copies))
        assertTrue(isOwnedDownload("v1", "content://2", saved, copies))
        assertFalse(isOwnedDownload("v2", "content://2", saved, copies))
    }

    @Test
    fun `referencedPackageNames includes packages from secondary copies`() {
        val copies = mapOf(
            "v1" to listOf(
                SavedCopy("content://1", "Artist/Album"),
                SavedCopy("file:///data/files/offline-hls/pkg-v1/playlist.m3u8", ""),
            ),
        )
        val refs = Downloads.referencedPackageNames(saved = mapOf("v1" to "content://1"), copies = copies)
        assertTrue("pkg-v1" in refs)
    }

    @Test
    fun `PendingDownload persists DownloadOrigin, albumArtist, and trackNumber cleanly`() {
        val song = Song(
            videoId = "abc",
            title = "Blinding Lights",
            artist = "The Weeknd",
            albumName = "After Hours",
            localAlbumArtist = "The Weeknd",
            trackNumber = 3,
            thumbnailUrl = null,
        )
        val origin = DownloadOrigin(collectionId = "VLPL1", title = "Gym Mix", isPlaylist = true)
        val job = PendingDownload.from(song, from = "Gym Mix", origin = origin)
        val encoded = DownloadJobCodec.encode(listOf(job))
        val decoded = DownloadJobCodec.decode(encoded).single()
        assertEquals(origin, decoded.origin)
        assertEquals("The Weeknd", decoded.albumArtist)
        assertEquals(3, decoded.trackNumber)
        assertEquals(3, decoded.toSong().trackNumber)
        assertEquals("The Weeknd", decoded.toSong().localAlbumArtist)

        // Old journal JSON without origin/albumArtist/trackNumber still decodes.
        val legacyJson = """[{"videoId":"old1","title":"T","artist":"A"}]"""
        val legacy = DownloadJobCodec.decode(legacyJson).single()
        assertEquals("old1", legacy.videoId)
        assertNull(legacy.origin)
        assertNull(legacy.trackNumber)
        assertNotNull(legacy.toSong())
    }
}
