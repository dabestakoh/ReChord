package com.music.bitchord.data

import com.music.bitchord.data.model.SPOTIFY_MISSING_PREFIX
import com.music.bitchord.data.model.SPOTIFY_PENDING_PREFIX
import com.music.bitchord.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Test

class CustomPlaylistOrderStoreTest {

    private fun testSong(videoId: String, title: String, setVideoId: String?) = Song(
        videoId = videoId,
        title = title,
        artist = "Artist",
        thumbnailUrl = null,
        durationText = "3:00",
        fromAutoplay = false,
        setVideoId = setVideoId,
    )

    @Test
    fun `spotify track key stays stable across pending missing and matched states`() {
        val pending = testSong("${SPOTIFY_PENDING_PREFIX}abc123", "Track A", "sp:0:abc123")
        val missing = testSong("${SPOTIFY_MISSING_PREFIX}abc123", "Track A", "sp:0:abc123")
        val matched = testSong("ytVideo999", "Track A", "sp:0:abc123")
        val key = CustomPlaylistOrderStore.trackOrderKey(pending)
        assertEquals("sp:abc123", key)
        assertEquals(key, CustomPlaylistOrderStore.trackOrderKey(missing))
        assertEquals(key, CustomPlaylistOrderStore.trackOrderKey(matched))
    }

    @Test
    fun `applyCustomOrder reorders known tracks drops removed and appends new`() {
        val a = testSong("ytA", "A", "sp:0:idA")
        val b = testSong("ytB", "B", "sp:1:idB")
        val c = testSong("ytC", "C", "sp:2:idC")
        val savedKeys = listOf("sp:idB", "sp:idRemoved", "sp:idA")

        val ordered = CustomPlaylistOrderStore.applyCustomOrder(listOf(a, b, c), savedKeys)
        assertEquals(listOf("ytB", "ytA", "ytC"), ordered.map { it.videoId })
    }
}
