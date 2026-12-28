package com.music.bitchord.data

import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.LibraryPage
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.ShelfLayout
import com.music.bitchord.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LibrarySnapshotCacheTest {

    @Test
    fun encodeDecode_roundTripsPlaylistsShelfAndSongs() {
        val page = LibraryPage(
            likedSongs = listOf(
                Song(
                    videoId = "vid1",
                    title = "Liked Song",
                    artist = "Artist One",
                    thumbnailUrl = "https://example.com/1.jpg",
                    durationText = "3:45",
                    albumName = "Album One",
                ),
            ),
            librarySongs = listOf(
                Song(
                    videoId = "vid2",
                    title = "Library Song",
                    artist = "Artist Two",
                    thumbnailUrl = null,
                ),
            ),
            shelves = listOf(
                HomeShelf(
                    title = "Playlists",
                    items = listOf(
                        ShelfItem(
                            title = "My Roadtrip Mix",
                            subtitle = "12 songs",
                            thumbnailUrl = "https://example.com/pl.jpg",
                            videoId = null,
                            browseId = "VLPL123",
                        ),
                    ),
                    layout = ShelfLayout.CARDS,
                ),
            ),
            likedContinuation = "should-not-persist",
        )

        val encoded = LibrarySnapshotCache.encode(page)
        val decoded = LibrarySnapshotCache.decode(encoded)

        assertNotNull(decoded)
        assertEquals(1, decoded!!.likedSongs.size)
        assertEquals("vid1", decoded.likedSongs.single().videoId)
        assertEquals(1, decoded.librarySongs.size)
        assertEquals("vid2", decoded.librarySongs.single().videoId)
        assertEquals(1, decoded.shelves.size)
        assertEquals("Playlists", decoded.shelves.single().title)
        assertEquals("VLPL123", decoded.shelves.single().items.single().browseId)
        assertEquals("My Roadtrip Mix", decoded.shelves.single().items.single().title)
        assertNull(decoded.likedContinuation)
    }

    @Test
    fun decode_returnsNullForEmptyCorruptOrMismatchedSchema() {
        assertNull(LibrarySnapshotCache.decode(""))
        assertNull(LibrarySnapshotCache.decode("{not-json"))
        assertNull(LibrarySnapshotCache.decode("""{"schema":999,"shelves":[]}"""))
        assertNull(LibrarySnapshotCache.decode("""{"schema":1,"likedSongs":[],"librarySongs":[],"shelves":[]}"""))
    }
}
