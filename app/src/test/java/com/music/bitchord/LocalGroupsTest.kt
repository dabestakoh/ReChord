package com.music.bitchord

import com.music.bitchord.data.LocalGroups
import com.music.bitchord.data.LocalPlayHistory
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.Song
import com.music.bitchord.download.DownloadedCollection
import com.music.bitchord.download.Downloads
import com.music.bitchord.ui.components.shareDisplayName
import com.music.bitchord.ui.components.uniqueStagedShareName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalGroupsTest {

    private fun song(id: String, title: String, artist: String = "Artist", album: String? = "Album", track: Int? = null) =
        Song(videoId = id, title = title, artist = artist, thumbnailUrl = null, albumName = album, trackNumber = track)

    @Test
    fun pageIds_roundTripNamesWithColons() {
        val id = LocalGroups.albumPageId("local:downloads", "Live: At The Hall")
        assertEquals("local:downloads", LocalGroups.folderOf(id))
        assertEquals(BrowseType.ALBUM, LocalGroups.typeOf(id))
        assertFalse(LocalGroups.isArtist(id))

        val artist = LocalGroups.artistPageId("local:all", "AC/DC")
        assertEquals("local:all", LocalGroups.folderOf(artist))
        assertEquals(BrowseType.OTHER, LocalGroups.typeOf(artist))
        assertTrue(LocalGroups.isArtist(artist))
    }

    @Test
    fun folderOf_ignoresEverythingElse() {
        assertNull(LocalGroups.folderOf("local:downloads"))
        assertNull(LocalGroups.folderOf(Downloads.pageIdFor("MPREb_x")))
        assertNull(LocalGroups.folderOf("local:group:bogus:all:x"))
        assertNull(LocalGroups.folderOf(null))
    }

    @Test
    fun songsOf_rebuildsTheGroupInReleaseOrder() {
        val folder = listOf(
            song("b", "B", album = "Live: At The Hall", track = 2),
            song("x", "X", album = "Other"),
            song("a", "A", album = "Live: At The Hall", track = 1),
        )
        val id = LocalGroups.albumPageId("local:all", "Live: At The Hall")
        assertEquals(listOf("a", "b"), LocalGroups.songsOf(id, folder).map { it.videoId })
    }

    @Test
    fun albumsOf_namedReleaseWinsOverItsOwnTags() {
        val tracks = listOf(song("a", "A", album = "Record"), song("b", "B", album = "Tagged"))
        val downloaded = DownloadedCollection(
            id = "MPREb_1",
            title = "record",
            subtitle = "",
            thumbnailUrl = "art",
            playlist = false,
            songs = listOf(tracks[0]),
        )
        val albums = LocalGroups.albumsOf("local:downloads", tracks, listOf(downloaded))
        assertEquals(listOf("record", "Tagged"), albums.map { it.title })
        assertEquals(Downloads.pageIdFor("MPREb_1"), albums[0].browseId)
        assertEquals("MPREb_1", albums[0].downloadId)
        assertEquals("Artist", albums[0].subtitle)
        assertNull(albums[1].downloadId)
    }

    private fun file(id: String, title: String, path: String?) =
        Song(videoId = id, title = title, artist = "Artist", thumbnailUrl = null, localUri = "content://$id", localPath = path)

    @Test
    fun directoryPageIds_roundTripPaths() {
        val id = LocalGroups.directoryPageId("local:all", "/storage/emulated/0/Music/Live: 2019")
        assertEquals("local:all", LocalGroups.folderOf(id))
        assertEquals(BrowseType.PLAYLIST, LocalGroups.typeOf(id))
        assertTrue(LocalGroups.isDirectory(id))
        assertFalse(LocalGroups.isArtist(id))
        assertFalse(LocalGroups.isDirectory(LocalGroups.albumPageId("local:all", "Live: 2019")))
    }

    @Test
    fun foldersOf_groupsByDirectoryAndSkipsPathless() {
        val tracks = listOf(
            file("b", "B", "/storage/emulated/0/Music/Rock/b.mp3"),
            file("a", "A", "/storage/emulated/0/Music/Rock/a.mp3"),
            file("c", "C", "/storage/1A2B-3C4D/Music/c.flac"),
            file("d", "D", "/storage/emulated/0/Download/d.mp3"),
            file("x", "X", null),
        )
        val folders = LocalGroups.foldersOf("local:all", tracks)
        assertEquals(listOf("Download", "Music", "Rock"), folders.map { it.title })
        assertEquals(listOf("", "External Storage", "Music"), folders.map { it.subtitle })
        val rock = folders.last()
        assertEquals(listOf("a", "b"), rock.songs.map { it.videoId })
        // The page reads the same rows back off a fresh listing.
        assertEquals(listOf("a", "b"), LocalGroups.songsOf(rock.browseId, tracks).map { it.videoId })
    }

    @Test
    fun foldersOf_usesFriendlyExternalNameWithoutChangingPageIds() {
        val root = "/storage/1A2B-3C4D"
        val tracks = listOf(
            file("root", "Root", "$root/root.flac"),
            file("nested", "Nested", "$root/Music/Rock/nested.flac"),
        )
        val named = LocalGroups.foldersOf("local:all", tracks, mapOf(root to "My Card"))
        assertEquals(listOf("My Card", "Rock"), named.map { it.title })
        assertEquals(listOf("", "My Card / Music"), named.map { it.subtitle })
        assertEquals(LocalGroups.directoryPageId("local:all", root), named.first().browseId)
        assertEquals(listOf("root"), LocalGroups.songsOf(named.first().browseId, tracks).map { it.videoId })

        val unnamed = LocalGroups.foldersOf("local:all", tracks, mapOf(root to "1A2B-3C4D"))
        assertEquals(listOf("External Storage", "Rock"), unnamed.map { it.title })
        assertEquals(listOf("", "External Storage / Music"), unnamed.map { it.subtitle })
    }

    @Test
    fun genresAndYears_groupAndRoundTripSongsOf() {
        val tracks = listOf(
            Song(videoId = "1", title = "A", artist = "X", thumbnailUrl = null, localGenre = "Jazz", localYear = 1999),
            Song(videoId = "2", title = "B", artist = "Y", thumbnailUrl = null, localGenre = "jazz", localYear = 2024),
            Song(videoId = "3", title = "C", artist = "Z", thumbnailUrl = null, localGenre = null, localYear = null),
        )
        val genres = LocalGroups.genresOf("local:all", tracks, unknownLabel = "Unknown Genre")
        assertEquals(listOf("Jazz", "Unknown Genre"), genres.map { it.title })
        assertEquals(listOf("1", "2"), LocalGroups.songsOf(genres.first().browseId, tracks).map { it.videoId })

        val years = LocalGroups.yearsOf("local:all", tracks, unknownLabel = "Unknown Year")
        assertEquals(listOf("2024", "1999", "Unknown Year"), years.map { it.title })
        assertEquals(listOf("2"), LocalGroups.songsOf(years.first().browseId, tracks).map { it.videoId })
        assertEquals(listOf("3"), LocalGroups.songsOf(years.last().browseId, tracks).map { it.videoId })
    }

    @Test
    fun localPlayHistory_dedupesCapsAndRanksMostPlayed() {
        val localA = Song(videoId = "a", title = "Alpha", artist = "Art", thumbnailUrl = null, localUri = "content://a")
        val localB = Song(videoId = "b", title = "Beta", artist = "Art", thumbnailUrl = null, localUri = "content://b")
        val localC = Song(videoId = "c", title = "Gamma", artist = "Art", thumbnailUrl = null, localUri = "content://c")
        val online = Song(videoId = "yt1", title = "Online", artist = "Art", thumbnailUrl = null)
        val cueClip = Song(
            videoId = "cue_1",
            title = "Cue Track",
            artist = "Art",
            thumbnailUrl = null,
            localUri = "content://sheet",
            clipStartMs = 0L,
            clipEndMs = 60_000L,
        )

        assertNull(LocalPlayHistory.keyOf(online))
        assertEquals("cue_1", LocalPlayHistory.keyOf(cueClip))
        assertEquals("content://a", LocalPlayHistory.keyOf(localA))

        var recent = emptyList<String>()
        recent = LocalPlayHistory.addRecent(recent, "content://a", limit = 2)
        recent = LocalPlayHistory.addRecent(recent, "content://b", limit = 2)
        recent = LocalPlayHistory.addRecent(recent, "content://a", limit = 2)
        assertEquals(listOf("content://a", "content://b"), recent)
        recent = LocalPlayHistory.addRecent(recent, "content://c", limit = 2)
        assertEquals(listOf("content://c", "content://a"), recent)

        // Deleted files are pruned automatically when resolving against live songs.
        val resolvedRecent = LocalPlayHistory.resolveRecentlyPlayed(listOf(localA, localB), recent, limit = 10)
        assertEquals(listOf("a"), resolvedRecent.map { it.videoId })

        var counts = emptyMap<String, Int>()
        counts = LocalPlayHistory.incrementCount(counts, "content://b")
        counts = LocalPlayHistory.incrementCount(counts, "content://b")
        counts = LocalPlayHistory.incrementCount(counts, "content://a")
        counts = LocalPlayHistory.incrementCount(counts, "content://c")
        counts = LocalPlayHistory.incrementCount(counts, "content://c")
        // b and c both have 2 plays; c is more recent so c ranks before b, then a (1 play).
        val most = LocalPlayHistory.resolveMostPlayed(
            songs = listOf(localA, localB, localC),
            counts = counts,
            recentOrder = listOf("content://c", "content://b", "content://a"),
            limit = 10,
        )
        assertEquals(listOf("c", "b", "a"), most.map { it.videoId })
    }

    @Test
    fun shareDisplayName_usesRealFilenameAndDeduplicatesStagedCopies() {
        val withPath = Song(
            videoId = "1",
            title = "Track One",
            artist = "Artist",
            thumbnailUrl = null,
            localPath = "/storage/emulated/0/Music/01 - Track One.flac",
            localFormat = "FLAC",
        )
        val noPath = Song(
            videoId = "2",
            title = "Live: Track/2",
            artist = "Artist",
            thumbnailUrl = null,
            localFormat = "mp3",
        )
        assertEquals("01 - Track One.flac", shareDisplayName(withPath))
        assertEquals("Live_ Track_2.mp3", shareDisplayName(noPath))

        val used = mutableSetOf<String>()
        assertEquals("01.flac", uniqueStagedShareName("01.flac", used))
        assertEquals("01 (2).flac", uniqueStagedShareName("01.flac", used))
        assertEquals("01 (3).FLAC", uniqueStagedShareName("01.FLAC", used))
    }

    @Test
    fun localPlayHistory_capPreservesNewlyIncrementedSong() {
        var counts = mapOf("k1" to 10, "k2" to 5)
        counts = LocalPlayHistory.incrementCount(counts, "k3", maxEntries = 2)
        assertEquals(2, counts.size)
        assertEquals(1, counts["k3"])
        assertEquals(10, counts["k1"])
    }

    @Test
    fun localGroups_groupOfUsesReadableTitleForGenreAndYear() {
        val tracks = listOf(
            Song(videoId = "1", title = "A", artist = "X", thumbnailUrl = null, localGenre = "Synthwave", localYear = 2021),
            Song(videoId = "2", title = "B", artist = "Y", thumbnailUrl = null, localGenre = null, localYear = null),
        )
        val genreId = LocalGroups.genrePageId("local:all", "synthwave")
        assertEquals("Synthwave", LocalGroups.groupOf(genreId, listOf(tracks[0]))?.title)
        val unknownGenreId = LocalGroups.genrePageId("local:all", "__unknown_genre__")
        assertEquals("Unknown Genre", LocalGroups.groupOf(unknownGenreId, listOf(tracks[1]))?.title)
        val unknownYearId = LocalGroups.yearPageId("local:all", "__unknown_year__")
        assertEquals("Unknown Year", LocalGroups.groupOf(unknownYearId, listOf(tracks[1]))?.title)
    }
}
