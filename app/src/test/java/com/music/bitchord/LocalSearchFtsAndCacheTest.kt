package com.music.bitchord

import com.music.bitchord.data.local.LocalGroups
import com.music.bitchord.data.local.LocalLibraryScanner
import com.music.bitchord.data.local.SearchTerm
import com.music.bitchord.data.local.matchesSearch
import com.music.bitchord.data.model.Song
import com.music.bitchord.ui.screens.local.computeLocalHubSearch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSearchFtsAndCacheTest {

    @After
    fun tearDown() {
        LocalGroups.clearCaches()
    }

    private fun localSong(
        id: String,
        title: String,
        artist: String = "Artist",
        album: String = "Album",
        genre: String? = null,
        path: String? = null,
    ) = Song(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = null,
        albumName = album,
        localUri = "content://media/$id",
        localPath = path,
        localGenre = genre,
    )

    @Test
    fun matchesSearchFindsMultiGenreWithoutSplitting() {
        val song = localSong(
            id = "s1",
            title = "Midnight",
            genre = "Rock; Electronic / Ambient",
        )
        assertTrue(song.matchesSearch(SearchTerm("electronic")))
        assertTrue(song.matchesSearch(SearchTerm("Ambient")))
        assertTrue(song.matchesSearch(SearchTerm("rock")))
        assertTrue(song.matchesSearch(SearchTerm("midnight")))
    }

    @Test
    fun matchesSearchFindsUntaggedFilename() {
        val song = localSong(
            id = "s2",
            title = "Track 01",
            path = "/storage/emulated/0/Music/RareDemo_Live.flac",
        )
        assertTrue(song.matchesSearch(SearchTerm("raredemo")))
    }

    @Test
    fun hubSearchReusesCachedGroupsAndPrematchedSongs() {
        val songs = listOf(
            localSong("1", "Starlight", "Muse", "Black Holes", genre = "Rock"),
            localSong("2", "Supermassive", "Muse", "Black Holes", genre = "Rock"),
        )
        val firstGroups = LocalGroups.hubSearchGroupsOf(songs)
        val secondGroups = LocalGroups.hubSearchGroupsOf(songs)
        assertSame(firstGroups, secondGroups)

        val prematched = listOf(songs.first())
        val result = computeLocalHubSearch(songs, emptyList(), "muse", prematchedSongs = prematched)
        assertEquals(prematched, result.songs)
        assertEquals(1, result.artists.size)
        assertEquals(1, result.albums.size)

        LocalGroups.clearCaches()
        assertNull(LocalGroups.peekStaticHubCounts(songs, playlistsCount = 0))
        val counts = LocalGroups.staticHubCountsOf(songs, playlistsCount = 0)
        assertNotNull(LocalGroups.peekStaticHubCounts(songs, playlistsCount = 0))
        assertEquals(2, counts.songs)
    }

    @Test
    fun scannerWorkerCountScalesUpOnNormalHeap() {
        assertEquals(2, LocalLibraryScanner.recommendedWorkerCount(processors = 8, maxHeapMb = 256L))
        assertEquals(8, LocalLibraryScanner.recommendedWorkerCount(processors = 12, maxHeapMb = 512L))
        assertEquals(4, LocalLibraryScanner.recommendedWorkerCount(processors = 4, maxHeapMb = 512L))
    }

    @Test
    fun staticHubCountsCacheIgnoresPlaylistsCount() {
        val songs = listOf(localSong("10", "Track A", "Artist A", "Album A", genre = "Pop"))
        val zero = LocalGroups.staticHubCountsOf(songs, playlistsCount = 0)
        val withPlaylists = LocalGroups.staticHubCountsOf(songs, playlistsCount = 5)
        assertEquals(0, zero.playlists)
        assertEquals(5, withPlaylists.playlists)
        assertEquals(zero.songs, withPlaylists.songs)
        assertEquals(zero.albums, withPlaylists.albums)
    }
}
