package com.music.bitchord.data.spotify

import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpotifyLibraryTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun playlistsIncludeFolderLeaves() {
        val root = json.parseToJsonElement(
            """
            {"data":{"me":{"libraryV3":{"totalCount":1,"items":[
              {"item":{"__typename":"PlaylistResponseWrapper","_uri":"spotify:playlist:abc","data":{
                "__typename":"Playlist","name":"Road","ownerV2":{"data":{"name":"Amit"}},
                "images":{"items":[{"sources":[{"url":"https://i.scdn.co/x"}]}]}
              }}}
            ]}}}}
            """.trimIndent(),
        ).jsonObject
        val (items, total) = parsePlaylistPage(root)
        assertEquals(1, total)
        assertEquals("abc", items.single().id)
        assertEquals("Road", items.single().name)
        assertEquals("Amit", items.single().owner)
        assertEquals("https://i.scdn.co/x", items.single().imageUrl)
    }

    @Test
    fun libraryParseReadsFoldersAndPlaylistsTogether() {
        val root = json.parseToJsonElement(
            """
            {"data":{"me":{"libraryV3":{"totalCount":2,"items":[
              {"item":{"__typename":"FolderResponseWrapper","_uri":"spotify:user:allan:folder:f1","data":{
                "__typename":"Folder","name":"Study Playlist","playlistCount":4,"folderCount":0
              }}},
              {"item":{"__typename":"PlaylistResponseWrapper","_uri":"spotify:playlist:p1","data":{
                "__typename":"Playlist","name":"Focus Mix","ownerV2":{"data":{"name":"Allan","uri":"spotify:user:allan"}},
                "images":{"items":[{"sources":[{"url":"https://i.scdn.co/p1"}]}]}
              }}}
            ]}}}}
            """.trimIndent(),
        ).jsonObject
        val (items, total) = parsePlaylistPage(root)
        assertEquals(2, total)
        assertEquals(2, items.size)
        val folder = items[0]
        assertTrue(folder.isFolder)
        assertEquals("f1", folder.id)
        assertEquals("Study Playlist", folder.name)
        assertEquals("spotify:user:allan:folder:f1", folder.folderUri)
        assertEquals(4, folder.itemCount)

        val playlist = items[1]
        assertEquals(false, playlist.isFolder)
        assertEquals("p1", playlist.id)
        assertEquals("spotify:user:allan", playlist.ownerUri)
    }

    @Test
    fun filterAndSortCoversAllChipsSortsAndLikedPinning() {
        val liked = SpotifyPlaylist(id = SpotifyLibrary.LIKED_ID, name = "Liked Songs", owner = null, imageUrl = null)
        val folder = SpotifyPlaylist(
            id = "f1",
            name = "Study Playlist",
            owner = null,
            imageUrl = null,
            isFolder = true,
            folderUri = "spotify:user:allan:folder:f1",
            itemCount = 4,
        )
        val mine = SpotifyPlaylist(
            id = "p1",
            name = "Zebra Mix",
            owner = "Allan",
            imageUrl = null,
            ownerUri = "spotify:user:allan",
        )
        val spotify = SpotifyPlaylist(
            id = "p2",
            name = "Alpha Hits",
            owner = "Spotify",
            imageUrl = null,
            ownerUri = "spotify:user:spotify",
        )
        val list = listOf(liked, folder, mine, spotify)
        val (selfUri, selfName) = inferSpotifySelfIdentity(list)
        assertEquals("spotify:user:allan", selfUri)
        assertEquals("Allan", selfName)

        // Folders chip hides Liked Songs and playlists
        assertEquals(
            listOf("f1"),
            applySpotifyFilterAndSort(list, SpotifyFilter.FOLDERS, SpotifySort.SPOTIFY_ORDER, selfUri, selfName).map { it.id },
        )
        // By Spotify hides Liked Songs and user playlists
        assertEquals(
            listOf("p2"),
            applySpotifyFilterAndSort(list, SpotifyFilter.BY_SPOTIFY, SpotifySort.SPOTIFY_ORDER, selfUri, selfName).map { it.id },
        )
        // By you keeps Liked Songs pinned first + user playlists
        assertEquals(
            listOf(SpotifyLibrary.LIKED_ID, "p1"),
            applySpotifyFilterAndSort(list, SpotifyFilter.BY_YOU, SpotifySort.SPOTIFY_ORDER, selfUri, selfName).map { it.id },
        )
        // Alphabetical keeps Liked Songs first, sorts rest A-Z
        assertEquals(
            listOf(SpotifyLibrary.LIKED_ID, "p2", "f1", "p1"),
            applySpotifyFilterAndSort(list, SpotifyFilter.ALL, SpotifySort.ALPHABETICAL, selfUri, selfName).map { it.id },
        )
        // Recents puts most recently opened item first after Liked Songs
        assertEquals(
            listOf(SpotifyLibrary.LIKED_ID, "p1", "f1", "p2"),
            applySpotifyFilterAndSort(
                list,
                SpotifyFilter.ALL,
                SpotifySort.RECENT,
                selfUri,
                selfName,
                recentOpenedAtMs = mapOf("p1" to 200L, "spotify:user:allan:folder:f1" to 100L),
            ).map { it.id },
        )
        // Pinned items float right below Liked Songs in Spotify order, respecting active filter
        assertEquals(
            listOf(SpotifyLibrary.LIKED_ID, "p2", "f1", "p1"),
            applySpotifyFilterAndSort(
                list,
                SpotifyFilter.ALL,
                SpotifySort.SPOTIFY_ORDER,
                selfUri,
                selfName,
                pinnedKeys = setOf("p2"),
            ).map { it.id },
        )
        // Pinning a playlist must NOT leak it into Folders chip
        assertEquals(
            listOf("f1"),
            applySpotifyFilterAndSort(
                list,
                SpotifyFilter.FOLDERS,
                SpotifySort.SPOTIFY_ORDER,
                selfUri,
                selfName,
                pinnedKeys = setOf("p2"),
            ).map { it.id },
        )
    }

    @Test
    fun tracksReadTitleArtistAndDuration() {
        val root = json.parseToJsonElement(
            """
            {"data":{"playlistV2":{"content":{"totalCount":1,"items":[
              {"itemV2":{"data":{
                "name":"Song","uri":"spotify:track:t1",
                "artists":{"items":[{"uri":"spotify:artist:a","profile":{"name":"Artist"}}]},
                "albumOfTrack":{"name":"Album","coverArt":{"sources":[{"url":"https://img"}]}},
                "duration":{"totalMilliseconds":180000}
              }}}
            ]}}}}
            """.trimIndent(),
        ).jsonObject
        val track = parseTrackPage(root).first.single()
        assertEquals("t1", track.id)
        assertEquals("Song", track.title)
        assertEquals("Artist", track.artist)
        assertEquals("Album", track.album)
        assertEquals(180000, track.durationMs)
        assertEquals("https://img", track.imageUrl)
    }

    @Test
    fun playlistIdsComeFromLinksAndUris() {
        val id = "37i9dQZF1DXcBWIGoYBM5M"
        assertEquals(id, SpotifyImporter.extractPlaylistId("https://open.spotify.com/playlist/$id"))
        assertEquals(id, SpotifyImporter.extractPlaylistId("  https://open.spotify.com/playlist/$id?si=abc123  "))
        assertEquals(id, SpotifyImporter.extractPlaylistId("https://open.spotify.com/intl-id/playlist/$id"))
        assertEquals(id, SpotifyImporter.extractPlaylistId("spotify:playlist:$id"))
        assertNull(SpotifyImporter.extractPlaylistId("https://open.spotify.com/album/$id"))
        assertNull(SpotifyImporter.extractPlaylistId("https://notspotify.com/playlist/$id"))
        assertNull(SpotifyImporter.extractPlaylistId("ftp://open.spotify.com/playlist/$id"))
        assertNull(SpotifyImporter.extractPlaylistId("https://open.spotify.com/playlist/short"))
        assertNull(SpotifyImporter.extractPlaylistId(""))
    }

    @Test
    fun matchTrackPropagatesTransientSearchFailureInsteadOfReturningNull() {
        val sample = SpotifyTrack(
            id = "t1",
            title = "Face Down",
            artist = "The Red Jumpsuit Apparatus",
            album = null,
            durationMs = 0,
            imageUrl = null,
        )
        var threw = false
        try {
            kotlinx.coroutines.runBlocking {
                SpotifyImporter.matchTrackWith(sample) { _, _ -> Result.failure(java.io.IOException("timeout")) }
            }
        } catch (_: java.io.IOException) {
            threw = true
        }
        assertTrue(threw, "Transient search errors must throw so playlists stay pending instead of missing")

        var videoThrew = false
        try {
            kotlinx.coroutines.runBlocking {
                SpotifyImporter.matchTrackWith(sample) { _, filter ->
                    if (filter == SearchFilter.SONGS) Result.success(emptyList())
                    else Result.failure(java.io.IOException("video timeout"))
                }
            }
        } catch (_: java.io.IOException) {
            videoThrew = true
        }
        assertTrue(videoThrew, "Transient video fallback errors must also throw instead of marking missing")

        val cleanMiss = kotlinx.coroutines.runBlocking {
            SpotifyImporter.matchTrackWith(sample) { _, _ -> Result.success(emptyList()) }
        }
        assertNull(cleanMiss)
    }

    private fun testSong(
        videoId: String,
        title: String,
        artist: String,
        durationText: String,
        isVideo: Boolean,
    ) = Song(
        videoId = videoId,
        title = title,
        artist = artist,
        thumbnailUrl = null,
        durationText = durationText,
        fromAutoplay = false,
        isVideo = isVideo,
    )

    @Test
    fun matchTrackPrefersSongsAndSkipsVideosWhenSongMatches() {
        val sample = SpotifyTrack(
            id = "t2",
            title = "Walang Alam",
            artist = "Hev Abi, NJ",
            album = null,
            durationMs = 185_000,
            imageUrl = null,
        )
        val filtersCalled = mutableListOf<SearchFilter>()
        val studioSong = testSong(
            videoId = "yt-song-1",
            title = "Walang Alam",
            artist = "Hev Abi, NJ",
            durationText = "3:05",
            isVideo = false,
        )
        val matched = kotlinx.coroutines.runBlocking {
            SpotifyImporter.matchTrackWith(sample) { _, filter ->
                filtersCalled += filter
                Result.success(listOf(SearchResult.Track(studioSong)))
            }
        }
        assertEquals("yt-song-1", matched?.videoId)
        assertEquals(listOf(SearchFilter.SONGS), filtersCalled)
    }

    @Test
    fun matchTrackFallsBackToYouTubeVideosForArtistAndLabelUploads() {
        val sample = SpotifyTrack(
            id = "t3",
            title = "Burgis",
            artist = "Flow G, Hev Abi",
            album = null,
            durationMs = 210_000,
            imageUrl = null,
        )
        val labelUpload = testSong(
            videoId = "yt-vid-label",
            title = "Flow G x Hev Abi - Burgis (Official Music Video)",
            artist = "Ex Battalion Music",
            durationText = "3:55",
            isVideo = true,
        )
        val artistChannelUpload = testSong(
            videoId = "yt-vid-artist",
            title = "Burgis (Official Audio)",
            artist = "Flow G",
            durationText = "3:31",
            isVideo = true,
        )

        // Label upload matches when no artist-channel upload is present
        val labelMatched = kotlinx.coroutines.runBlocking {
            SpotifyImporter.matchTrackWith(sample) { _, filter ->
                if (filter == SearchFilter.SONGS) Result.success(emptyList())
                else Result.success(listOf(SearchResult.Track(labelUpload)))
            }
        }
        assertEquals("yt-vid-label", labelMatched?.videoId)

        // Artist-channel upload ranks ahead of label upload
        val preferred = kotlinx.coroutines.runBlocking {
            SpotifyImporter.matchTrackWith(sample) { _, filter ->
                if (filter == SearchFilter.SONGS) Result.success(emptyList())
                else Result.success(listOf(SearchResult.Track(labelUpload), SearchResult.Track(artistChannelUpload)))
            }
        }
        assertEquals("yt-vid-artist", preferred?.videoId)
    }

    @Test
    fun matchTrackVideoFallbackRejectsCoversRemixesAndUnrelatedUploads() {
        val sample = SpotifyTrack(
            id = "t4",
            title = "Kalimutan Ka",
            artist = "Skusta Clee",
            album = null,
            durationMs = 240_000,
            imageUrl = null,
        )
        val rejected = listOf(
            testSong(videoId = "v1", title = "Kalimutan Ka - Skusta Clee (Cover by Juan)", artist = "Juan", durationText = "4:00", isVideo = true),
            testSong(videoId = "v2", title = "Kalimutan Ka (Slowed + Reverb)", artist = "Skusta Clee", durationText = "4:30", isVideo = true),
            testSong(videoId = "v3", title = "Kalimutan Ka (Live at Wish 107.5)", artist = "Skusta Clee", durationText = "4:02", isVideo = true),
            testSong(videoId = "v4", title = "Kalimutan Ka (Karaoke)", artist = "Karaoke Channel", durationText = "4:00", isVideo = true),
            testSong(videoId = "v5", title = "Kalimutan Ka", artist = "Unrelated Artist", durationText = "4:45", isVideo = true),
            testSong(videoId = "v6", title = "Kalimutan Ka", artist = "Unrelated Artist", durationText = "4:00", isVideo = true),
        )
        val matched = kotlinx.coroutines.runBlocking {
            SpotifyImporter.matchTrackWith(sample) { _, filter ->
                if (filter == SearchFilter.SONGS) Result.success(emptyList())
                else Result.success(rejected.map { SearchResult.Track(it) })
            }
        }
        assertNull(matched)

        // Self-titled song must not treat its own title half as the artist credit.
        val selfTitled = SpotifyTrack(
            id = "t5",
            title = "Black Sabbath",
            artist = "Black Sabbath",
            album = null,
            durationMs = 380_000,
            imageUrl = null,
        )
        val wrongBand = testSong(
            videoId = "v7",
            title = "Other Band - Black Sabbath",
            artist = "Other Band",
            durationText = "6:20",
            isVideo = true,
        )
        val selfTitledMatch = kotlinx.coroutines.runBlocking {
            SpotifyImporter.matchTrackWith(selfTitled) { _, filter ->
                if (filter == SearchFilter.SONGS) Result.success(emptyList())
                else Result.success(listOf(SearchResult.Track(wrongBand)))
            }
        }
        assertNull(selfTitledMatch)
    }
}
