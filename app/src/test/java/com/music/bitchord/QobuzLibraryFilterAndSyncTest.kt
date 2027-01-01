package com.music.bitchord

import com.music.bitchord.data.sources.qobuz.QobuzAppCredentials
import com.music.bitchord.data.sources.qobuz.QobuzClient
import com.music.bitchord.data.sources.qobuz.QobuzFavoritesSyncStore
import com.music.bitchord.data.sources.qobuz.QobuzFilter
import com.music.bitchord.data.sources.qobuz.QobuzLibraryItem
import com.music.bitchord.data.sources.qobuz.QobuzLibraryItemKind
import com.music.bitchord.data.sources.qobuz.QobuzRateLimitException
import com.music.bitchord.data.sources.qobuz.QobuzSort
import com.music.bitchord.data.sources.qobuz.applyQobuzFilterAndSort
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QobuzLibraryFilterAndSyncTest {

    private val sampleItems = listOf(
        QobuzLibraryItem(
            id = QobuzLibraryItem.FAVORITE_TRACKS_ID,
            name = "Qobuz Favorites",
            kind = QobuzLibraryItemKind.FAVORITE_TRACKS,
            isOwnedByUser = true,
        ),
        QobuzLibraryItem(
            id = "p1",
            name = "Zeta Jazz",
            subtitle = "Allan",
            kind = QobuzLibraryItemKind.PLAYLIST,
            isOwnedByUser = true,
            updatedAtSec = 100L,
        ),
        QobuzLibraryItem(
            id = "p2",
            name = "Alpha Hi-Res",
            subtitle = "Qobuz",
            kind = QobuzLibraryItemKind.PLAYLIST,
            isOwnedByUser = false,
            updatedAtSec = 300L,
        ),
        QobuzLibraryItem(
            id = "a1",
            name = "Kind of Blue",
            subtitle = "Miles Davis",
            kind = QobuzLibraryItemKind.ALBUM,
            isOwnedByUser = false,
            updatedAtSec = 200L,
        ),
    )

    @Test
    fun `filter pills separate playlists albums owned and followed`() {
        assertEquals(
            listOf("p1", "p2"),
            applyQobuzFilterAndSort(sampleItems, QobuzFilter.PLAYLISTS, QobuzSort.QOBUZ_ORDER).map { it.id },
        )
        assertEquals(
            listOf("a1"),
            applyQobuzFilterAndSort(sampleItems, QobuzFilter.ALBUMS, QobuzSort.QOBUZ_ORDER).map { it.id },
        )
        assertEquals(
            listOf("p1"),
            applyQobuzFilterAndSort(sampleItems, QobuzFilter.BY_YOU, QobuzSort.QOBUZ_ORDER).map { it.id },
        )
        assertEquals(
            listOf("p2"),
            applyQobuzFilterAndSort(sampleItems, QobuzFilter.FOLLOWED, QobuzSort.QOBUZ_ORDER).map { it.id },
        )
    }

    @Test
    fun `favorites stay first while pinned items float ahead of unpinned`() {
        val sorted = applyQobuzFilterAndSort(
            items = sampleItems,
            filter = QobuzFilter.ALL,
            sort = QobuzSort.ALPHABETICAL,
            pinnedKeys = setOf("p1"),
        )
        assertEquals(
            listOf(QobuzLibraryItem.FAVORITE_TRACKS_ID, "p1", "p2", "a1"),
            sorted.map { it.id },
        )
    }

    @Test
    fun `recent sort prefers recently opened timestamps over updatedAt`() {
        val sorted = applyQobuzFilterAndSort(
            items = sampleItems,
            filter = QobuzFilter.ALL,
            sort = QobuzSort.RECENT,
            recentOpenedAtMs = mapOf("a1" to 999_999_999L),
        )
        assertEquals(
            listOf(QobuzLibraryItem.FAVORITE_TRACKS_ID, "a1", "p2", "p1"),
            sorted.map { it.id },
        )
    }

    @Test
    fun `search matches both title and subtitle case-insensitively`() {
        val byArtist = applyQobuzFilterAndSort(
            items = sampleItems,
            filter = QobuzFilter.ALL,
            sort = QobuzSort.QOBUZ_ORDER,
            searchQuery = "miles davis",
        )
        assertEquals(listOf("a1"), byArtist.map { it.id })
    }

    @Test
    fun `mirror diff wipe guard prevents accidental empty wipe unless explicitly allowed`() {
        val guarded = QobuzFavoritesSyncStore.computeMirrorDiff(
            currentVideoIds = listOf("v1", "v2"),
            desiredVideoIds = emptyList(),
            allowEmptyWipe = false,
        )
        assertTrue(guarded.toAdd.isEmpty())
        assertTrue(guarded.toRemove.isEmpty())
        assertEquals(listOf("v1", "v2"), guarded.desiredOrder)

        val allowed = QobuzFavoritesSyncStore.computeMirrorDiff(
            currentVideoIds = listOf("v1", "v2"),
            desiredVideoIds = emptyList(),
            allowEmptyWipe = true,
        )
        assertEquals(listOf("v1", "v2"), allowed.toRemove)
    }

    @Test
    fun `client parses user playlists favorite albums and album tracks through paced endpoints`() = runBlocking {
        val seenPaths = mutableListOf<String>()
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val path = req.url.encodedPath
                    seenPaths.add(path)
                    val json = when {
                        path.endsWith("/playlist/getUserPlaylists") -> """
                            {
                              "playlists": {
                                "total": 1,
                                "items": [
                                  {
                                    "id": 42,
                                    "name": "Audiophile Test",
                                    "tracks_count": 12,
                                    "updated_at": 1700000000,
                                    "owner": { "id": 7, "name": "Allan" },
                                    "images300": ["https://img.example/pl42.jpg"]
                                  }
                                ]
                              }
                            }
                        """.trimIndent()
                        path.endsWith("/favorite/getUserFavorites") && req.url.queryParameter("type") == "albums" -> """
                            {
                              "albums": {
                                "total": 1,
                                "items": [
                                  {
                                    "id": "alb_99",
                                    "title": "Aja",
                                    "tracks_count": 7,
                                    "artist": { "id": 3, "name": "Steely Dan" },
                                    "image": { "large": "https://img.example/aja.jpg" }
                                  }
                                ]
                              }
                            }
                        """.trimIndent()
                        path.endsWith("/album/get") -> """
                            {
                              "id": "alb_99",
                              "title": "Aja",
                              "artist": { "id": 3, "name": "Steely Dan" },
                              "image": { "large": "https://img.example/aja.jpg" },
                              "tracks": {
                                "items": [
                                  { "id": 1001, "title": "Black Cow", "duration": 310 }
                                ]
                              }
                            }
                        """.trimIndent()
                        else -> "{}"
                    }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(json.toResponseBody("application/json".toMediaType()))
                        .build()
                },
            )
            .build()

        val client = QobuzClient(
            httpClient = mockHttp,
            tokenProvider = { "valid_token" },
            appCredentialsProvider = { QobuzAppCredentials("app1", "sec1") },
            sleepMs = {},
        )

        val playlists = client.getUserPlaylists()
        val albums = client.getUserFavoriteAlbums()
        val albumTracks = client.getAlbumTracks("alb_99")

        assertEquals(1, playlists.size)
        assertEquals("Audiophile Test", playlists.first().name)
        assertEquals("https://img.example/pl42.jpg", playlists.first().bestImageUrl)
        assertEquals(1, albums.size)
        assertEquals("alb_99", albums.first().id)
        assertEquals("Steely Dan", albums.first().artist?.name)
        assertEquals("Aja", albumTracks.title)
        assertEquals(1, albumTracks.tracks.size)
        assertEquals("Black Cow", albumTracks.tracks.first().title)
        assertEquals("Steely Dan", albumTracks.tracks.first().artist)
        assertFalse(client.isInCooldown())
        assertEquals(3, seenPaths.size)
    }

    @Test
    fun `library endpoint triggers shared cooldown on HTTP 429`() = runBlocking {
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(429)
                        .message("Too Many Requests")
                        .header("Retry-After", "30")
                        .body("""{"message":"Too many requests"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                },
            )
            .build()

        val client = QobuzClient(
            httpClient = mockHttp,
            tokenProvider = { "valid_token" },
            appCredentialsProvider = { QobuzAppCredentials("app1", "sec1") },
            sleepMs = {},
        )

        var caughtRateLimit = false
        try {
            client.getUserPlaylists()
        } catch (_: QobuzRateLimitException) {
            caughtRateLimit = true
        }
        assertTrue(caughtRateLimit)
        assertTrue(client.isInCooldown())
    }

    @Test
    fun `loadDetailSongs returns album tracks directly without YouTube searches and caches subsequent opens`() = runBlocking {
        com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache.clearMemory()
        var requestCount = 0
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    requestCount++
                    val json = """
                        {
                          "id": "alb_fast",
                          "title": "Random Access Memories",
                          "artist": { "id": 1, "name": "Daft Punk" },
                          "image": { "large": "https://img.example/ram.jpg" },
                          "tracks": {
                            "items": [
                              { "id": 501, "title": "Give Life Back to Music", "duration": 274 },
                              { "id": 502, "title": "Giorgio by Moroder", "duration": 544 }
                            ]
                          }
                        }
                    """.trimIndent()
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(json.toResponseBody("application/json".toMediaType()))
                        .build()
                },
            )
            .build()

        val client = QobuzClient(
            httpClient = mockHttp,
            tokenProvider = { "valid_token" },
            appCredentialsProvider = { QobuzAppCredentials("app1", "sec1") },
            sleepMs = {},
        )

        val (cover1, songs1) = com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache.loadDetailSongs(
            browseId = "${com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache.ALBUM_PREFIX}alb_fast",
            client = client,
        )
        val (cover2, songs2) = com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache.loadDetailSongs(
            browseId = "${com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache.ALBUM_PREFIX}alb_fast",
            client = client,
        )

        assertEquals("https://img.example/ram.jpg", cover1)
        assertEquals(2, songs1.size)
        assertEquals("Give Life Back to Music", songs1[0].title)
        assertEquals("Daft Punk", songs1[0].artist)
        assertEquals(cover1, cover2)
        assertEquals(songs1, songs2)
        assertEquals(1, requestCount)
        com.music.bitchord.data.sources.qobuz.QobuzSnapshotCache.clearMemory()
    }
}
