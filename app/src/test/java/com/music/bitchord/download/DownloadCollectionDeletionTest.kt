package com.music.bitchord.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadCollectionDeletionTest {

    @Test
    fun pruneEmptyCollectionsMap_removesTouchedEmptyCollectionAndPreservesUntouchedQueued() {
        val albumA = SavedCollection(
            id = "MPREb_albumA",
            title = "Album A",
            subtitle = "Artist A",
            thumbnailUrl = null,
            playlist = false,
            videoIds = listOf("v1", "v2"),
        )
        val queuedAlbumB = SavedCollection(
            id = "MPREb_albumB",
            title = "Album B (Queued)",
            subtitle = "Artist B",
            thumbnailUrl = null,
            playlist = false,
            videoIds = listOf("v3", "v4"),
        )
        val collections = mapOf(albumA.id to albumA, queuedAlbumB.id to queuedAlbumB)

        // All songs of albumA were deleted; albumB was never touched (queued download).
        val pruned = Downloads.pruneEmptyCollectionsMap(
            collections = collections,
            touchedVideoIds = setOf("v1", "v2"),
            onDisk = emptyMap(),
        )

        assertFalse(albumA.id in pruned)
        assertTrue(queuedAlbumB.id in pruned)
    }

    @Test
    fun pruneEmptyCollectionsMap_preservesActiveOverlappingQueuedCollection() {
        val albumA = SavedCollection(
            id = "MPREb_albumA",
            title = "Album A",
            subtitle = "Artist A",
            thumbnailUrl = null,
            playlist = false,
            videoIds = listOf("v1"),
        )
        val overlappingQueuedB = SavedCollection(
            id = "MPREb_albumB",
            title = "Album B (Downloading)",
            subtitle = "Artist B",
            thumbnailUrl = null,
            playlist = false,
            videoIds = listOf("v1", "v2"),
        )

        val pruned = Downloads.pruneEmptyCollectionsMap(
            collections = mapOf(albumA.id to albumA, overlappingQueuedB.id to overlappingQueuedB),
            touchedVideoIds = setOf("v1"),
            onDisk = emptyMap(),
            activeCollectionIds = setOf(overlappingQueuedB.id),
        )

        assertFalse(albumA.id in pruned)
        assertTrue(overlappingQueuedB.id in pruned)
    }

    @Test
    fun pruneEmptyCollectionsMap_keepsCollectionWhenAnyTrackSurvives() {
        val albumA = SavedCollection(
            id = "MPREb_albumA",
            title = "Album A",
            subtitle = "Artist A",
            thumbnailUrl = null,
            playlist = false,
            videoIds = listOf("v1", "v2"),
        )
        val onDisk = mapOf("v2" to "file:///music/v2.flac")

        val pruned = Downloads.pruneEmptyCollectionsMap(
            collections = mapOf(albumA.id to albumA),
            touchedVideoIds = setOf("v1"),
            onDisk = onDisk,
        )

        assertEquals(setOf(albumA.id), pruned.keys)
    }

    @Test
    fun urisKeptAfterCollectionDelete_allowsDeletingFileSharedOnlyByAliasIdsInSameCollection() {
        val sharedUri = "file:///music/playlist/shared.flac"
        val keptByStandalone = "file:///music/standalone.flac"
        val copiesSnap = mapOf(
            "videoAlias" to listOf(SavedCopy(uri = sharedUri, relativeFolder = "PL", collectionId = "PL1")),
            "catalogueAlias" to listOf(SavedCopy(uri = sharedUri, relativeFolder = "PL", collectionId = "PL1")),
            "otherTrack" to listOf(SavedCopy(uri = keptByStandalone, relativeFolder = "", collectionId = null)),
        )
        val savedSnap = mapOf(
            "videoAlias" to sharedUri,
            "catalogueAlias" to sharedUri,
            "otherTrack" to keptByStandalone,
        )

        val kept = Downloads.urisKeptAfterCollectionDelete(
            collectionId = "PL1",
            targetVideoIds = setOf("videoAlias", "catalogueAlias"),
            protectedUris = emptySet(),
            copiesSnap = copiesSnap,
            savedSnap = savedSnap,
        )

        // Both alias IDs are being removed by PL1, so sharedUri must NOT be in keptUris (physical file gets deleted).
        assertFalse(sharedUri in kept)
        assertTrue(keptByStandalone in kept)
    }
}
