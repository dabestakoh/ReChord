package com.music.bitchord.download

import com.music.bitchord.data.model.Song
import com.music.bitchord.playback.queue.resolveHistoryCanonicalIndices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadLoadingPerformanceTest {

    @Test
    fun `extractMediaStoreAudioId parses standard MediaStore audio URIs and rejects others`() {
        assertEquals(
            12345L,
            DownloadStore.extractMediaStoreAudioId("content://media/external/audio/media/12345"),
        )
        assertEquals(
            9876543210L,
            DownloadStore.extractMediaStoreAudioId("CONTENT://MEDIA/EXTERNAL/AUDIO/MEDIA/9876543210?foo=bar"),
        )
        assertEquals(
            0L,
            DownloadStore.extractMediaStoreAudioId("content://media/external/audio/media/0#frag"),
        )
        assertNull(DownloadStore.extractMediaStoreAudioId("file:///storage/emulated/0/Music/song.flac"))
        assertNull(DownloadStore.extractMediaStoreAudioId("content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2Fsong.flac"))
        assertNull(DownloadStore.extractMediaStoreAudioId("content://media/external/downloads/12345"))
        assertNull(DownloadStore.extractMediaStoreAudioId("content://media/external/audio/media/"))
        assertNull(DownloadStore.extractMediaStoreAudioId("content://media/external/audio/media/123/extra"))
        assertNull(DownloadStore.extractMediaStoreAudioId("content://media/external/audio/media/abc"))
    }

    @Test
    fun `isBatchMediaStoreHitValid enforces display name and positive size`() {
        val healthy = DownloadStore.MediaStoreFileInfo(
            displayName = "01 - Artist - Track.flac",
            dateModifiedSeconds = 1_700_000_000L,
            sizeBytes = 25_000_000L,
        )
        assertTrue(DownloadStore.isBatchMediaStoreHitValid(healthy, "01 - Artist - Track.flac"))
        assertTrue(DownloadStore.isBatchMediaStoreHitValid(healthy, "01 - artist - track.FLAC"))
        assertTrue(DownloadStore.isBatchMediaStoreHitValid(healthy, null))
        assertTrue(DownloadStore.isBatchMediaStoreHitValid(healthy, ""))
        assertFalse(DownloadStore.isBatchMediaStoreHitValid(healthy, "02 - Other - Song.flac"))

        val zeroByte = healthy.copy(sizeBytes = 0L)
        assertFalse(DownloadStore.isBatchMediaStoreHitValid(zeroByte, "01 - Artist - Track.flac"))

        val unknownSize = healthy.copy(sizeBytes = null)
        assertTrue(DownloadStore.isBatchMediaStoreHitValid(unknownSize, "01 - Artist - Track.flac"))

        assertFalse(DownloadStore.isBatchMediaStoreHitValid(null, "01 - Artist - Track.flac"))
    }

    @Test
    fun `copiesIndexFor caches by map reference and matches full scan on 250+ downloads`() {
        val copies = LinkedHashMap<String, List<SavedCopy>>()
        val meta = LinkedHashMap<String, SavedSongMetadata>()
        for (i in 1..250) {
            val id = "vid_$i"
            val uri = "content://media/external/audio/media/$i"
            val name = "Track $i.flac"
            copies[id] = listOf(SavedCopy(uri = uri, relativeFolder = "", displayName = name))
            meta[id] = SavedSongMetadata(
                videoId = id,
                title = "Track $i",
                artist = "Artist $i",
                uri = uri,
            )
        }
        // Add a cross-linked wrong pointer sharing track 42's URI.
        val sharedUri = "content://media/external/audio/media/42"
        copies["vid_wrong"] = listOf(SavedCopy(uri = sharedUri, relativeFolder = "", displayName = "Track 42.flac"))
        meta["vid_wrong"] = SavedSongMetadata(
            videoId = "vid_wrong",
            title = "Completely Different Song",
            artist = "Artist 42",
            uri = sharedUri,
        )

        val firstIndex = Downloads.copiesIndexFor(copies)
        val secondIndex = Downloads.copiesIndexFor(copies)
        assertSame("Same map instance should reuse cached URI index", firstIndex, secondIndex)

        val updatedCopies = copies + ("vid_251" to listOf(SavedCopy("content://media/external/audio/media/251", "", "Track 251.flac")))
        val thirdIndex = Downloads.copiesIndexFor(updatedCopies)
        assertNotSame("New map instance must rebuild URI index", firstIndex, thirdIndex)
        assertTrue("content://media/external/audio/media/251" in thirdIndex.copiesByUri)

        // Indexed lookup must match full-scan isCorruptedDownloadPointer for every entry.
        for ((id, m) in meta) {
            val copy = copies[id]!!.first()
            val expected = Downloads.isCorruptedDownloadPointer(
                videoId = id,
                uriString = m.uri,
                expectedTitle = m.title,
                expectedArtist = m.artist,
                displayName = copy.displayName,
                relativeFolder = copy.relativeFolder,
                customTagged = m.customTagged,
                allCopies = copies,
                allMeta = meta,
                sharedCopiesForUri = null,
            )
            val actual = Downloads.isCorruptedDownloadPointer(
                videoId = id,
                uriString = m.uri,
                expectedTitle = m.title,
                expectedArtist = m.artist,
                displayName = copy.displayName,
                relativeFolder = copy.relativeFolder,
                customTagged = m.customTagged,
                allCopies = copies,
                allMeta = meta,
                sharedCopiesForUri = firstIndex.copiesByUri[m.uri].orEmpty(),
            )
            assertEquals("Parity mismatch for $id", expected, actual)
        }
        assertTrue(
            Downloads.isCorruptedDownloadPointer(
                videoId = "vid_wrong",
                uriString = sharedUri,
                expectedTitle = "Completely Different Song",
                expectedArtist = "Artist 42",
                displayName = "Track 42.flac",
                relativeFolder = "",
                customTagged = false,
                allCopies = copies,
                allMeta = meta,
                sharedCopiesForUri = firstIndex.copiesByUri[sharedUri].orEmpty(),
            ),
        )
    }

    @Test
    fun `resolveHistoryCanonicalIndices matches first-index scan across 250+ songs`() {
        val canonical = (0 until 250).map { i ->
            Song(
                videoId = if (i == 200) "dup_id" else if (i == 50) "dup_id" else "song_$i",
                title = "Song $i",
                artist = "Artist $i",
                thumbnailUrl = null,
                fromAutoplay = false,
            )
        }
        val history = listOf(
            canonical[249],
            canonical[200], // duplicate key must resolve to first occurrence (50)
            Song(
                videoId = "missing_id",
                title = "Missing",
                artist = "Nobody",
                thumbnailUrl = null,
                fromAutoplay = false,
            ),
            canonical[0],
        )

        val actual = resolveHistoryCanonicalIndices(canonical, history)
        assertEquals(listOf(249, 50, -1, 0), actual)
        assertEquals(emptyList<Int>(), resolveHistoryCanonicalIndices(canonical, emptyList()))
    }
}
