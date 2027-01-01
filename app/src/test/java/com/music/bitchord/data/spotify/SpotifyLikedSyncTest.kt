package com.music.bitchord.data.spotify

import androidx.work.NetworkType
import com.music.bitchord.data.model.SPOTIFY_MISSING_PREFIX
import com.music.bitchord.data.model.SPOTIFY_PENDING_PREFIX
import com.music.bitchord.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyLikedSyncTest {

    private fun song(videoId: String, setVideoId: String? = "set_$videoId") = Song(
        videoId = videoId,
        title = "Title $videoId",
        artist = "Artist",
        thumbnailUrl = null,
        setVideoId = setVideoId,
    )

    @Test
    fun `first sync adds all matched songs in newest-first order and skips placeholders`() {
        val diff = SpotifyLikedSyncStore.computeMirrorDiff(
            desiredSpotifyIds = listOf("sp3", "sp2", "sp_pending", "sp_missing", "sp1"),
            matchedBySpotifyId = mapOf(
                "sp3" to song("v3"),
                "sp2" to song("v2"),
                "sp_pending" to song("${SPOTIFY_PENDING_PREFIX}p1"),
                "sp_missing" to song("${SPOTIFY_MISSING_PREFIX}m1"),
                "sp1" to song("v1"),
            ),
            existingSongs = emptyList(),
            previousTrackMap = emptyMap(),
            allowRemovals = true,
        )

        assertEquals(listOf("v3", "v2", "v1"), diff.toAdd.map { it.videoId })
        assertTrue(diff.toRemove.isEmpty())
        assertEquals(listOf("v3", "v2", "v1"), diff.targetOrderVideoIds)
    }

    @Test
    fun `mirror sync adds new tracks and removes truly unliked tracks`() {
        val diff = SpotifyLikedSyncStore.computeMirrorDiff(
            desiredSpotifyIds = listOf("sp_new", "sp_keep"),
            matchedBySpotifyId = mapOf(
                "sp_new" to song("v_new"),
                "sp_keep" to song("v_keep"),
            ),
            existingSongs = listOf(song("v_keep"), song("v_unliked")),
            previousTrackMap = mapOf("sp_keep" to "v_keep", "sp_old" to "v_unliked"),
            allowRemovals = true,
        )

        assertEquals(listOf("v_new"), diff.toAdd.map { it.videoId })
        assertEquals(listOf("v_unliked"), diff.toRemove.map { it.videoId })
        assertEquals(listOf("v_new", "v_keep"), diff.targetOrderVideoIds)
    }

    @Test
    fun `temporarily unmatched track still liked on Spotify is protected from removal`() {
        val diff = SpotifyLikedSyncStore.computeMirrorDiff(
            desiredSpotifyIds = listOf("sp_keep", "sp_temp_unmatched"),
            matchedBySpotifyId = mapOf(
                "sp_keep" to song("v_keep"),
                // sp_temp_unmatched temporarily failed to match this run
            ),
            existingSongs = listOf(song("v_keep"), song("v_temp")),
            previousTrackMap = mapOf("sp_keep" to "v_keep", "sp_temp_unmatched" to "v_temp"),
            allowRemovals = true,
        )

        assertTrue(diff.toAdd.isEmpty())
        assertTrue("Protected song must not be deleted", diff.toRemove.isEmpty())
        assertTrue(diff.protectedVideoIds.contains("v_temp"))
        assertEquals(listOf("v_keep", "v_temp"), diff.targetOrderVideoIds)
    }

    @Test
    fun `deduplicates matched tracks pointing to the same videoId`() {
        val diff = SpotifyLikedSyncStore.computeMirrorDiff(
            desiredSpotifyIds = listOf("sp_a", "sp_b", "sp_c"),
            matchedBySpotifyId = mapOf(
                "sp_a" to song("v1"),
                "sp_b" to song("v1"),
                "sp_c" to song("v2"),
            ),
            existingSongs = emptyList(),
            previousTrackMap = emptyMap(),
            allowRemovals = true,
        )

        assertEquals(listOf("v1", "v2"), diff.toAdd.map { it.videoId })
        assertEquals(listOf("v1", "v2"), diff.targetOrderVideoIds)
    }

    @Test
    fun `skips removals when allowRemovals is false`() {
        val diff = SpotifyLikedSyncStore.computeMirrorDiff(
            desiredSpotifyIds = listOf("sp_new"),
            matchedBySpotifyId = mapOf("sp_new" to song("v_new")),
            existingSongs = listOf(song("v_old")),
            previousTrackMap = mapOf("sp_old" to "v_old"),
            allowRemovals = false,
        )

        assertEquals(listOf("v_new"), diff.toAdd.map { it.videoId })
        assertTrue(diff.toRemove.isEmpty())
    }

    @Test
    fun `skips YouTube removal when entry has null setVideoId`() {
        val diff = SpotifyLikedSyncStore.computeMirrorDiff(
            desiredSpotifyIds = listOf("sp_keep"),
            matchedBySpotifyId = mapOf("sp_keep" to song("v_keep")),
            existingSongs = listOf(song("v_keep"), song("v_no_set", setVideoId = null)),
            previousTrackMap = emptyMap(),
            allowRemovals = true,
        )

        assertTrue(diff.toRemove.isEmpty())
    }

    @Test
    fun `shouldAbortRemovals protects against incomplete, pending, and empty wipes`() {
        assertTrue(
            SpotifyLikedSyncStore.shouldAbortRemovals(
                fetchComplete = false,
                hasPending = false,
                desiredCount = 10,
                previousSyncedCount = 10,
            ),
        )
        assertTrue(
            SpotifyLikedSyncStore.shouldAbortRemovals(
                fetchComplete = true,
                hasPending = true,
                desiredCount = 10,
                previousSyncedCount = 10,
            ),
        )
        assertTrue(
            SpotifyLikedSyncStore.shouldAbortRemovals(
                fetchComplete = true,
                hasPending = false,
                desiredCount = 0,
                previousSyncedCount = 50,
            ),
        )
        assertFalse(
            SpotifyLikedSyncStore.shouldAbortRemovals(
                fetchComplete = true,
                hasPending = false,
                desiredCount = 49,
                previousSyncedCount = 50,
            ),
        )
    }

    @Test
    fun `computeTargetSetVideoIds puts newly liked song at top and keeps extra rows at tail`() {
        val currentEntries = listOf(
            song("v1", setVideoId = "s1"),
            song("v2", setVideoId = "s2"),
            song("v_new", setVideoId = "s_new"),
            song("v_extra", setVideoId = "s_extra"),
        )
        val target = SpotifyLikedSyncStore.computeTargetSetVideoIds(
            desiredOrderVideoIds = listOf("v_new", "v2", "v1"),
            currentEntries = currentEntries,
        )
        assertEquals(listOf("s_new", "s2", "s1", "s_extra"), target)
    }

    @Test
    fun `worker constraints respect wifiOnly and battery not low`() {
        val wifi = SpotifyLikedSyncWorker.workConstraints(wifiOnly = true)
        assertEquals(NetworkType.UNMETERED, wifi.requiredNetworkType)
        assertTrue(wifi.requiresBatteryNotLow())

        val any = SpotifyLikedSyncWorker.workConstraints(wifiOnly = false)
        assertEquals(NetworkType.CONNECTED, any.requiredNetworkType)
        assertTrue(any.requiresBatteryNotLow())
    }

    @Test
    fun `mergeMetadataAfterSync preserves count and map when removals aborted so wipe guard never disarms`() {
        val previous = SpotifyLikedSyncStore.AccountSyncMetadata(
            linkedYouTubeIds = mapOf("yt_1" to "VLpl1"),
            syncedTrackMap = mapOf("sp1" to "v1", "sp2" to "v2"),
            lastSyncedCount = 50,
            lastSyncedAtMs = 1000L,
        )
        // Run 1: Spotify returns 0 songs -> removalsAborted = true
        val afterRun1 = SpotifyLikedSyncStore.mergeMetadataAfterSync(
            previous = previous,
            ytListenerKey = "yt_1",
            browseId = "VLpl1",
            newTrackMap = emptyMap(),
            matchedCount = 0,
            added = 0,
            removed = 0,
            unmatched = 0,
            nowMs = 2000L,
            removalsAborted = true,
        )
        assertEquals(50, afterRun1.lastSyncedCount)
        assertEquals(mapOf("sp1" to "v1", "sp2" to "v2"), afterRun1.syncedTrackMap)
        // Run 2 (6h later): Spotify STILL returns 0 songs -> guard MUST still abort!
        assertTrue(
            SpotifyLikedSyncStore.shouldAbortRemovals(
                fetchComplete = true,
                hasPending = false,
                desiredCount = 0,
                previousSyncedCount = afterRun1.lastSyncedCount,
            ),
        )
    }

    @Test
    fun `isDefinitelyDeletedPlaylistError never treats 503 Service Unavailable as deleted`() {
        assertFalse(SpotifyLikedSyncStore.isDefinitelyDeletedPlaylistError("HTTP 503 Service Unavailable"))
        assertFalse(SpotifyLikedSyncStore.isDefinitelyDeletedPlaylistError("playlist entries unavailable"))
        assertFalse(SpotifyLikedSyncStore.isDefinitelyDeletedPlaylistError("timeout"))
        assertTrue(SpotifyLikedSyncStore.isDefinitelyDeletedPlaylistError("HTTP 404 NOT_FOUND"))
        assertTrue(SpotifyLikedSyncStore.isDefinitelyDeletedPlaylistError("Playlist not found"))
    }

    @Test
    fun `linked playlist ids stay isolated across YouTube accounts and signed-out local store`() {
        val base = SpotifyLikedSyncStore.AccountSyncMetadata()
        val withLocal = base.withBrowseIdFor(ytListenerKey = null, browseId = "local:playlist:sp_local_1")
        val withYtA = withLocal.withBrowseIdFor(ytListenerKey = "yt_a", browseId = "VL_a")
        // Before yt_b has synced, it must NOT inherit yt_a's private playlist.
        assertEquals(null, withYtA.browseIdFor("yt_b"))

        val withYtB = withYtA.withBrowseIdFor(ytListenerKey = "yt_b", browseId = "VL_b")
        assertEquals("local:playlist:sp_local_1", withYtB.browseIdFor(null))
        assertEquals("VL_a", withYtB.browseIdFor("yt_a"))
        assertEquals("VL_b", withYtB.browseIdFor("yt_b"))
    }

    @Test
    fun `track maps stay isolated per destination and failed adds are stripped after union`() {
        val afterA = SpotifyLikedSyncStore.mergeMetadataAfterSync(
            previous = SpotifyLikedSyncStore.AccountSyncMetadata(),
            ytListenerKey = "yt_a",
            browseId = "VL_a",
            newTrackMap = mapOf("sp1" to "v1", "sp2" to "v2"),
            matchedCount = 2,
            added = 2,
            removed = 0,
            unmatched = 0,
            nowMs = 1000L,
            removalsAborted = false,
        )
        // Account B has its own empty track map (must not see A's v1/v2).
        assertTrue(afterA.trackMapFor("yt_b").isEmpty())

        // Account A retries and v2 fails to add (even though v2 was in previousDestMap):
        // failedAddVideoIds must be stripped AFTER union so v2 is retried next run.
        val afterFailure = SpotifyLikedSyncStore.mergeMetadataAfterSync(
            previous = afterA,
            ytListenerKey = "yt_a",
            browseId = "VL_a",
            newTrackMap = mapOf("sp1" to "v1", "sp2" to "v2"),
            matchedCount = 2,
            added = 0,
            removed = 0,
            unmatched = 0,
            nowMs = 2000L,
            removalsAborted = true,
            failedAddVideoIds = setOf("v2"),
        )
        assertEquals(mapOf("sp1" to "v1"), afterFailure.trackMapFor("yt_a"))
    }

    @Test
    fun `unmatched tracks list is capped at MAX_STORED_UNMATCHED`() {
        val hugeUnmatched = List(SpotifyLikedSyncStore.MAX_STORED_UNMATCHED + 50) { i ->
            SpotifyLikedSyncStore.UnmatchedTrack("Song $i", "Artist $i")
        }
        val merged = SpotifyLikedSyncStore.mergeMetadataAfterSync(
            previous = SpotifyLikedSyncStore.AccountSyncMetadata(),
            ytListenerKey = "yt_a",
            browseId = "VL_a",
            newTrackMap = emptyMap(),
            matchedCount = 10,
            added = 0,
            removed = 0,
            unmatched = hugeUnmatched.size,
            nowMs = 1000L,
            removalsAborted = false,
            unmatchedTracks = hugeUnmatched,
        )
        assertEquals(SpotifyLikedSyncStore.MAX_STORED_UNMATCHED, merged.unmatchedTracks.size)
        assertEquals(hugeUnmatched.size, merged.lastUnmatchedCount)
    }
}
