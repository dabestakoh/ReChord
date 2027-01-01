package com.music.bitchord

import com.music.bitchord.data.local.LocalGroups
import com.music.bitchord.data.model.Song
import com.music.bitchord.playback.library.LOCAL_GROUP_PREFIX
import com.music.bitchord.playback.library.LOCAL_OFFLINE_PREFIX
import com.music.bitchord.playback.library.LOCAL_PLAYLIST_PREFIX
import com.music.bitchord.playback.library.MEDIA_LOCAL_ALBUMS_ID
import com.music.bitchord.playback.library.MEDIA_LOCAL_ARTISTS_ID
import com.music.bitchord.playback.library.MEDIA_LOCAL_FOLDERS_ID
import com.music.bitchord.playback.library.MEDIA_LOCAL_PLAYLISTS_ID
import com.music.bitchord.playback.library.MEDIA_LOCAL_SONGS_ID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoBrowseLocalTest {
    @Test
    fun localBrowseIdsAndPrefixesAreDistinct() {
        val ids = listOf(
            MEDIA_LOCAL_SONGS_ID,
            MEDIA_LOCAL_ARTISTS_ID,
            MEDIA_LOCAL_ALBUMS_ID,
            MEDIA_LOCAL_FOLDERS_ID,
            MEDIA_LOCAL_PLAYLISTS_ID,
        )
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(LOCAL_GROUP_PREFIX != LOCAL_OFFLINE_PREFIX)
        assertTrue(LOCAL_GROUP_PREFIX != LOCAL_PLAYLIST_PREFIX)
        assertTrue(LOCAL_OFFLINE_PREFIX != LOCAL_PLAYLIST_PREFIX)
    }

    @Test
    fun localGroupsSupplyArtistsAlbumsAndFoldersForAutoBrowse() {
        val songs = listOf(
            Song(
                videoId = "local:1",
                title = "Track One",
                artist = "Alpha",
                thumbnailUrl = null,
                albumName = "First Album",
                localUri = "content://media/external/audio/media/1",
                localPath = "/storage/emulated/0/Music/Alpha/01.flac",
            ),
            Song(
                videoId = "local:2",
                title = "Track Two",
                artist = "Beta",
                thumbnailUrl = null,
                albumName = "Second Album",
                localUri = "content://media/external/audio/media/2",
                localPath = "/storage/emulated/0/Music/Beta/02.flac",
            ),
        )
        val groups = LocalGroups.hubSearchGroupsOf(songs)
        assertEquals(2, groups.artists.size)
        assertEquals(2, groups.albums.size)
        assertEquals(2, groups.folders.size)
        val counts = LocalGroups.staticHubCountsOf(songs, playlistsCount = 3)
        assertEquals(2, counts.songs)
        assertEquals(2, counts.artists)
        assertEquals(2, counts.albums)
        assertEquals(2, counts.folders)
        assertEquals(3, counts.playlists)
    }
}
