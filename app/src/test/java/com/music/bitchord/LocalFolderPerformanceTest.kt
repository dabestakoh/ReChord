package com.music.bitchord

import com.music.bitchord.data.LocalArtwork
import com.music.bitchord.data.LocalGroup
import com.music.bitchord.data.LocalGroups
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.SongSort
import com.music.bitchord.data.sortedForDetailPage
import com.music.bitchord.data.sortedForFolder
import com.music.bitchord.ui.screens.resolveDisplayedDetailTracks
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Regression tests for local folder opening stutter and empty-state flashing (#165).
 */
class LocalFolderPerformanceTest {

    @Before
    fun setUp() {
        LocalArtwork.clearKnownMissingForTest()
        LocalGroups.clearCaches()
    }

    @After
    fun tearDown() {
        LocalArtwork.clearKnownMissingForTest()
        LocalGroups.clearCaches()
    }

    private fun song(
        id: String,
        title: String = "Track $id",
        path: String,
        trackNumber: Int? = null,
        discNumber: Int? = null,
        cover: String? = null,
        dateAdded: Long = 100L,
        setVideoId: String? = null,
    ) = Song(
        videoId = id,
        title = title,
        artist = "Artist",
        thumbnailUrl = cover,
        localAlbumArtwork = cover,
        localUri = "content://media/external/audio/media/$id",
        localPath = path,
        trackNumber = trackNumber,
        localDiscNumber = discNumber,
        localDateAddedSeconds = dateAdded,
        setVideoId = setVideoId,
    )

    @Test
    fun defaultDetailSortReturnsSameListWithoutRemapping() {
        val list = List(500) { i ->
            song("s$i", title = "Song $i", path = "/storage/emulated/0/Songs/Punjabi/s$i.mp3")
        }
        assertSame(list, list.sortedForDetailPage(SongSort.DEFAULT))
    }

    @Test
    fun sortedForFolderMatchesMultiAndSingleDirectoryOrdering() {
        val tracks = listOf(
            song("u10", title = "Track 10", path = "/storage/emulated/0/Songs/Punjabi/10-beta.mp3"),
            song("u2", title = "Track 2", path = "/storage/emulated/0/Songs/Punjabi/2-alpha.mp3"),
            song("t2", title = "Tagged 2", path = "/storage/emulated/0/Songs/Punjabi/z.mp3", trackNumber = 2, discNumber = 1),
            song("t1", title = "Tagged 1", path = "/storage/emulated/0/Songs/Punjabi/a.mp3", trackNumber = 1, discNumber = 1),
            song("d2", title = "Disc 2", path = "/storage/emulated/0/Songs/Punjabi/m.mp3", trackNumber = 1, discNumber = 2),
        )
        val expected = listOf("t1", "t2", "d2", "u2", "u10")
        assertEquals(expected, tracks.sortedForFolder(sameDirectory = false).map { it.videoId })
        assertEquals(expected, tracks.sortedForFolder(sameDirectory = true).map { it.videoId })
    }

    @Test
    fun folderTreeLeafReusesDirectSongsAndCachesWithEviction() {
        val punjabi1 = song("p1", path = "/storage/emulated/0/Songs/Punjabi/02.mp3", trackNumber = 2)
        val punjabi2 = song("p2", path = "/storage/emulated/0/Songs/Punjabi/01.mp3", trackNumber = 1)
        val english = song("e1", path = "/storage/emulated/0/Songs/English/01.mp3", trackNumber = 1)
        val allSongs = listOf(punjabi1, punjabi2, english)

        assertNull(LocalGroups.peekCachedFolderTree("local:all", "/storage/emulated/0/Songs/Punjabi", allSongs))

        val tree = LocalGroups.getOrComputeFolderTree("local:all", "/storage/emulated/0/Songs/Punjabi", allSongs)
        assertTrue(tree.childFolders.isEmpty())
        assertEquals(listOf("p2", "p1"), tree.directSongs.map { it.videoId })
        assertSame(tree.directSongs, tree.allRecursiveSongs)

        val cached = LocalGroups.peekCachedFolderTree("local:all", "/storage/emulated/0/Songs/Punjabi", allSongs)
        assertSame(tree, cached)

        // Breadcrumbs helper matches folderTreeOf synchronously without scanning songs.
        assertEquals(
            tree.breadcrumbs,
            LocalGroups.breadcrumbsForPath("/storage/emulated/0/Songs/Punjabi"),
        )

        // Evicting stale caches on a new list snapshot drops the old entry.
        val updatedSongs = allSongs + song("e2", path = "/storage/emulated/0/Songs/English/02.mp3")
        LocalGroups.evictStaleListCaches(updatedSongs)
        assertNull(LocalGroups.peekCachedFolderTree("local:all", "/storage/emulated/0/Songs/Punjabi", allSongs))
    }

    @Test
    fun folderTreeParentSeparatesDirectTracksAndChildSubfolders() {
        val rootTrack = song("r1", path = "/storage/emulated/0/Songs/root.mp3")
        val childTrack = song("c1", path = "/storage/emulated/0/Songs/Punjabi/track.mp3")
        val siblingTrack = song("o1", path = "/storage/emulated/0/Music/other.mp3")
        val allSongs = listOf(rootTrack, childTrack, siblingTrack)

        val parentTree = LocalGroups.folderTreeOf("local:all", "/storage/emulated/0/Songs", allSongs)
        assertEquals(listOf("r1"), parentTree.directSongs.map { it.videoId })
        assertEquals(listOf("r1", "c1"), parentTree.allRecursiveSongs.map { it.videoId })
        assertEquals(1, parentTree.childFolders.size)
        assertEquals("Punjabi", parentTree.childFolders.first().title)
        assertEquals(listOf("c1"), parentTree.childFolders.first().songs.map { it.videoId })
    }

    @Test
    fun collageCacheIsSharedBetweenFolderGroupAndDetailScreen() {
        val covers = (1..5).map { "localcover:r3:$it:$it|art$it" }
        val songs = covers.mapIndexed { idx, c ->
            song("s$idx", path = "/storage/emulated/0/Songs/Punjabi/$idx.mp3", cover = c, dateAdded = 1000L - idx)
        }
        val browseId = LocalGroups.directoryPageId("local:all", "/storage/emulated/0/Songs/Punjabi")
        val group = LocalGroup(
            browseId = browseId,
            title = "Punjabi",
            subtitle = "Songs",
            thumbnailUrl = covers.first(),
            type = BrowseType.PLAYLIST,
            songs = songs,
        )

        assertNull(LocalGroups.peekCachedCollageCovers(browseId, songs, byDateAdded = true, limit = 4))
        val computed = LocalGroups.getOrComputeCollageCovers(group, byDateAdded = true, limit = 4)
        val hit = LocalGroups.peekCachedCollageCovers(browseId, songs, byDateAdded = true, limit = 4)
        assertNotNull(hit)
        assertSame(computed, hit)
        assertEquals(covers.take(4), hit)
    }

    @Test
    fun resolveDisplayedDetailTracksNeverFlashesNoMatchesOnBlankQueryOrLoading() {
        val track = song("p1", path = "/storage/emulated/0/Songs/Punjabi/01.mp3")
        // Blank query + empty songs while preparing must NEVER show "Nothing here matches \"\"".
        val preparing = resolveDisplayedDetailTracks(
            songs = emptyList(),
            matches = emptyList(),
            activeTree = null,
            effectiveQuery = "",
            rawSongsNotEmpty = true,
            localSongsPreparing = true,
            matchesSettled = true,
        )
        assertFalse(preparing.showNoMatches)

        // Blank query on leaf folder returns songs directly without filtering or flashing.
        val leafSongs = listOf(track, song("p2", path = "/storage/emulated/0/Songs/Punjabi/02.mp3"))
        val leafTree = LocalGroups.folderTreeOf("local:all", "/storage/emulated/0/Songs/Punjabi", leafSongs)
        val leafResult = resolveDisplayedDetailTracks(
            songs = leafSongs,
            matches = emptyList(),
            activeTree = leafTree,
            effectiveQuery = "",
            rawSongsNotEmpty = true,
            localSongsPreparing = false,
            matchesSettled = true,
        )
        assertSame(leafSongs, leafResult.displayedSongs)
        assertFalse(leafResult.showNoMatches)
        assertEquals(listOf("p1", "p2"), leafResult.displayedKeys)

        // Non-blank query still settling must not flash no-matches; once settled with 0 hits it shows it.
        val searchingUnsettled = resolveDisplayedDetailTracks(
            songs = leafSongs,
            matches = emptyList(),
            activeTree = leafTree,
            effectiveQuery = "missing",
            rawSongsNotEmpty = true,
            localSongsPreparing = false,
            matchesSettled = false,
        )
        assertFalse(searchingUnsettled.showNoMatches)

        val searchingSettled = resolveDisplayedDetailTracks(
            songs = leafSongs,
            matches = emptyList(),
            activeTree = leafTree,
            effectiveQuery = "missing",
            rawSongsNotEmpty = true,
            localSongsPreparing = false,
            matchesSettled = true,
        )
        assertTrue(searchingSettled.showNoMatches)
    }

    @Test
    fun resolveDisplayedDetailTracksFiltersDirectSongsOnParentFolderAndDeduplicatesKeys() {
        val rootTrack = song("r1", path = "/storage/emulated/0/Songs/root.mp3")
        val childTrack = song("c1", path = "/storage/emulated/0/Songs/Punjabi/track.mp3")
        val allSongs = listOf(rootTrack, childTrack)
        val parentTree = LocalGroups.folderTreeOf("local:all", "/storage/emulated/0/Songs", allSongs)

        val parentResult = resolveDisplayedDetailTracks(
            songs = allSongs,
            matches = emptyList(),
            activeTree = parentTree,
            effectiveQuery = "",
            rawSongsNotEmpty = true,
            localSongsPreparing = false,
            matchesSettled = true,
        )
        assertEquals(listOf("r1"), parentResult.displayedSongs.map { it.videoId })
        assertFalse(parentResult.showNoMatches)

        // Duplicate playlist entries preserve distinct stable keys.
        val dupSongs = listOf(
            song("dup", path = "/storage/emulated/0/a.mp3", setVideoId = "s1"),
            song("dup", path = "/storage/emulated/0/a.mp3", setVideoId = "s2"),
            song("dup", path = "/storage/emulated/0/a.mp3", setVideoId = null),
            song("dup", path = "/storage/emulated/0/a.mp3", setVideoId = null),
        )
        val dupResult = resolveDisplayedDetailTracks(
            songs = dupSongs,
            matches = emptyList(),
            activeTree = null,
            effectiveQuery = "",
            rawSongsNotEmpty = true,
            localSongsPreparing = false,
            matchesSettled = true,
        )
        assertEquals(listOf("s1", "s2", "dup", "dup#1"), dupResult.displayedKeys)
    }
}
