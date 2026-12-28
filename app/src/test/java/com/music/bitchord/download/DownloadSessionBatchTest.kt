package com.music.bitchord.download

import com.music.bitchord.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadSessionBatchTest {

    private fun song(id: String) = Song(
        videoId = id,
        title = "Track $id",
        artist = "Artist",
        thumbnailUrl = null,
    )

    @Test
    fun queuedBatchHandlesLargePlaylistAndDeduplicates() {
        DownloadSession.clear()
        val batch = (1..1_000).map { song("id_$it") } + listOf(song("id_1"), song("id_500"))
        DownloadSession.queuedBatch(batch, from = "Liked Songs")

        val items = DownloadSession.state.value.items
        assertEquals(1_000, items.size)
        assertEquals("id_1", items.first().videoId)
        assertEquals("id_1000", items.last().videoId)
        assertEquals("Liked Songs", items.first().from)
        assertEquals(DownloadProgress.Queued, items.first().progress)

        // Retrying a failed track via queuedBatch resets it in-place without duplicating.
        DownloadSession.failed("id_42", "Network error")
        val seqBefore = DownloadSession.state.value.items.first { it.videoId == "id_42" }.sequence
        DownloadSession.queuedBatch(listOf(song("id_42")), from = "Liked Songs")

        val after = DownloadSession.state.value.items
        assertEquals(1_000, after.size)
        val retried = after.first { it.videoId == "id_42" }
        assertEquals(DownloadProgress.Queued, retried.progress)
        assertEquals(seqBefore, retried.sequence)

        // failedBatch marks all tracks failed in one pass.
        DownloadSession.failedBatch((1..1_000).map { "id_$it" }, "Wi-Fi only")
        val failed = DownloadSession.state.value.items
        assertEquals(1_000, failed.size)
        assertEquals(DownloadProgress.Failed("Wi-Fi only"), failed.first().progress)
        assertEquals(DownloadProgress.Failed("Wi-Fi only"), failed.last().progress)

        DownloadSession.clear()
    }
}
