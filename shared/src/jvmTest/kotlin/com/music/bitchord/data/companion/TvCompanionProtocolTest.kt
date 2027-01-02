package com.music.bitchord.data.companion

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvCompanionProtocolTest {

    private val validToken = "0123456789abcdef0123456789abcdef"

    @Test
    fun buildAndParsePairUriRoundTrips() {
        val uri = TvCompanionProtocol.buildPairUri(
            host = "192.168.1.42",
            port = 8765,
            token = validToken,
            code = "042719",
            name = "Living Room TV",
            deviceId = "tv-abc-123",
        )
        val parsed = TvCompanionProtocol.parsePairUri(uri)
        assertNotNull(parsed)
        assertEquals("192.168.1.42", parsed.host)
        assertEquals(8765, parsed.port)
        assertEquals(validToken, parsed.token)
        assertEquals("042719", parsed.code)
        assertEquals("Living Room TV", parsed.name)
        assertEquals("tv-abc-123", parsed.deviceId)
    }

    @Test
    fun parsePairUriRejectsMalformedValues() {
        assertNull(TvCompanionProtocol.parsePairUri(null))
        assertNull(TvCompanionProtocol.parsePairUri("https://example.com/?token=$validToken"))
        assertNull(TvCompanionProtocol.parsePairUri("rechord://tv-pair?host=192.168.1.2&port=99999&token=$validToken&code=123456&id=a"))
        assertNull(TvCompanionProtocol.parsePairUri("rechord://tv-pair?host=192.168.1.2&port=8765&token=short&code=123456&id=a"))
        assertNull(TvCompanionProtocol.parsePairUri("rechord://tv-pair?host=192.168.1.2&port=8765&token=$validToken&code=12ab56&id=a"))
        assertNull(TvCompanionProtocol.parsePairUri("rechord://tv-pair?host=&port=8765&token=$validToken&code=123456&id=a"))
        assertNull(TvCompanionProtocol.parsePairUri("rechord://tv-pair?host=192.168.1.2&port=8765&token=$validToken&code=123456&id="))
    }

    @Test
    fun parsePairUriRejectsPublicAndNonIpv4Hosts() {
        assertNull(TvCompanionProtocol.parsePairUri("rechord://tv-pair?host=attacker.example&port=8765&token=$validToken&code=123456&id=a"))
        assertNull(TvCompanionProtocol.parsePairUri("rechord://tv-pair?host=8.8.8.8&port=8765&token=$validToken&code=123456&id=a"))
        assertNull(TvCompanionProtocol.parsePairUri("rechord://tv-pair?host=127.0.0.1&port=8765&token=$validToken&code=123456&id=a"))
        assertNull(TvCompanionProtocol.parsePairUri("rechord://tv-pair?host=172.32.0.1&port=8765&token=$validToken&code=123456&id=a"))
        assertNull(TvCompanionProtocol.parsePairUri("rechord://tv-pair?host=192.168.01.2&port=8765&token=$validToken&code=123456&id=a"))
        assertNotNull(TvCompanionProtocol.parsePairUri("rechord://tv-pair?host=10.0.2.2&port=8765&token=$validToken&code=123456&id=a"))
        assertNotNull(TvCompanionProtocol.parsePairUri("rechord://tv-pair?host=172.16.0.5&port=8765&token=$validToken&code=123456&id=a"))
        assertNotNull(TvCompanionProtocol.parsePairUri("rechord://tv-pair?host=169.254.1.2&port=8765&token=$validToken&code=123456&id=a"))
    }

    @Test
    fun shouldAcceptSnapshotEnforcesMonotonicRevisionAndEpochReset() {
        val snap5 = PlaybackSnapshot(revision = 5L, sessionEpoch = 100L)
        val snap4 = PlaybackSnapshot(revision = 4L, sessionEpoch = 100L)
        val snap6 = PlaybackSnapshot(revision = 6L, sessionEpoch = 100L)
        val rebooted = PlaybackSnapshot(revision = 0L, sessionEpoch = 200L)

        assertTrue(TvCompanionProtocol.shouldAcceptSnapshot(currentEpoch = null, currentRevision = 0L, incoming = snap5))
        assertTrue(TvCompanionProtocol.shouldAcceptSnapshot(currentEpoch = 100L, currentRevision = 5L, incoming = snap5))
        assertTrue(TvCompanionProtocol.shouldAcceptSnapshot(currentEpoch = 100L, currentRevision = 5L, incoming = snap6))
        assertFalse(TvCompanionProtocol.shouldAcceptSnapshot(currentEpoch = 100L, currentRevision = 5L, incoming = snap4))
        assertTrue(TvCompanionProtocol.shouldAcceptSnapshot(currentEpoch = 100L, currentRevision = 5L, incoming = rebooted))
    }

    @Test
    fun filterForHandoffSkipsLocalSourcesAndRemapsIndex() {
        val online1 = QueueTrackItem(videoId = "dQw4w9WgXcQ", title = "A", artist = "X", queueEntryId = "e1")
        val local = QueueTrackItem(videoId = "local:123", title = "Local", artist = "Y", queueEntryId = "e2")
        val smb = QueueTrackItem(videoId = "smb_track", title = "SMB", artist = "Z", queueEntryId = "e3")
        val online2 = QueueTrackItem(videoId = "9bZkp7q19f0", title = "B", artist = "W", queueEntryId = "e4")

        val result = TvHandoffFilter.filterForHandoff(
            items = listOf(
                online1 to null,
                local to "content://media/audio/1",
                smb to "smb://nas/music/song.flac",
                online2 to "https://music.youtube.com/watch?v=9bZkp7q19f0",
            ),
            activeIndex = 3,
            positionMs = 45_000L,
            playWhenReady = true,
            shuffleEnabled = true,
            repeatMode = PlaybackSnapshot.REPEAT_MODE_ALL,
        )

        val transfer = assertNotNull(result.transfer)
        assertEquals(2, result.skippedLocalCount)
        assertEquals(2, transfer.skippedLocalCount)
        assertEquals(listOf("dQw4w9WgXcQ", "9bZkp7q19f0"), transfer.tracks.map { it.videoId })
        assertEquals(1, transfer.startIndex)
        assertEquals(45_000L, transfer.positionMs)
        assertTrue(transfer.playWhenReady)
        assertTrue(transfer.shuffleEnabled)
        assertEquals(PlaybackSnapshot.REPEAT_MODE_ALL, transfer.repeatMode)
    }

    @Test
    fun filterForHandoffResetsPositionWhenActiveTrackSkippedAndAbortsWhenAllLocal() {
        val localOnly = QueueTrackItem(videoId = "track1", title = "L", artist = "A", queueEntryId = "1")
        val cue = QueueTrackItem(videoId = "album.cue#1", title = "C", artist = "A", queueEntryId = "2")
        val allLocal = TvHandoffFilter.filterForHandoff(
            items = listOf(localOnly to "file:///sdcard/a.flac", cue to null),
            activeIndex = 0,
            positionMs = 12_000L,
            playWhenReady = true,
            shuffleEnabled = false,
            repeatMode = 0,
        )
        assertNull(allLocal.transfer)
        assertEquals(2, allLocal.skippedLocalCount)

        val online = QueueTrackItem(videoId = "abc123XYZ", title = "O", artist = "A", queueEntryId = "3")
        val activeSkipped = TvHandoffFilter.filterForHandoff(
            items = listOf(localOnly to "webdav://host/a.mp3", online to null),
            activeIndex = 0,
            positionMs = 30_000L,
            playWhenReady = false,
            shuffleEnabled = false,
            repeatMode = 0,
        )
        val transfer = assertNotNull(activeSkipped.transfer)
        assertEquals(0, transfer.startIndex)
        assertEquals(0L, transfer.positionMs)
        assertFalse(transfer.playWhenReady)
    }

    @Test
    fun resolveTvTapActionFollowsSmartDefaultPolicy() {
        assertEquals(
            TvTapAction.CAST_FROM_PHONE,
            TvTapPolicy.resolveTvTapAction(tvIsPlaying = false, phoneIsPlaying = true, phoneHasQueue = true),
        )
        assertEquals(
            TvTapAction.CAST_FROM_PHONE,
            TvTapPolicy.resolveTvTapAction(tvIsPlaying = false, phoneIsPlaying = false, phoneHasQueue = true),
        )
        assertEquals(
            TvTapAction.CONNECT_REMOTE,
            TvTapPolicy.resolveTvTapAction(tvIsPlaying = false, phoneIsPlaying = false, phoneHasQueue = false),
        )
        assertEquals(
            TvTapAction.CONNECT_REMOTE,
            TvTapPolicy.resolveTvTapAction(tvIsPlaying = true, phoneIsPlaying = false, phoneHasQueue = true),
        )
        assertEquals(
            TvTapAction.PROMPT_CHOOSE,
            TvTapPolicy.resolveTvTapAction(tvIsPlaying = true, phoneIsPlaying = true, phoneHasQueue = true),
        )
    }

    @Test
    fun isTransferableCatalogTrackAllowsDownloadedYouTubeTracksButBlocksLocalFiles() {
        assertTrue(TvHandoffFilter.isTransferableCatalogTrack("dQw4w9WgXcQ", "file:///data/user/0/app/files/dl.m4a"))
        assertTrue(TvHandoffFilter.isTransferableCatalogTrack("9bZkp7q19f0", "http://127.0.0.1:43210/stream"))
        assertTrue(TvHandoffFilter.isTransferableCatalogTrack("cG_HkYeuZII", "http://localhost:8080/cache"))
        assertFalse(TvHandoffFilter.isTransferableCatalogTrack("local:12345", "file:///sdcard/song.flac"))
        assertFalse(TvHandoffFilter.isTransferableCatalogTrack("track1", "file:///sdcard/song.flac"))
        assertFalse(TvHandoffFilter.isTransferableCatalogTrack("dQw4w9WgXcQ", "content://media/audio/1"))
        assertFalse(TvHandoffFilter.isTransferableCatalogTrack("dQw4w9WgXcQ", "smb://nas/music/song.flac"))
    }

    @Test
    fun filterForHandoffWindowsLongQueueAroundActiveIndex() {
        val items = (0 until 700).map { i ->
            QueueTrackItem(videoId = "vid_$i", title = "T$i", artist = "A", queueEntryId = "e$i") to null
        }
        val result = TvHandoffFilter.filterForHandoff(
            items = items,
            activeIndex = 600,
            positionMs = 33_000L,
            playWhenReady = true,
            shuffleEnabled = false,
            repeatMode = 0,
        )
        val transfer = assertNotNull(result.transfer)
        assertEquals(TvCompanionProtocol.MAX_QUEUE_ITEMS, transfer.tracks.size)
        assertEquals("vid_600", transfer.tracks[transfer.startIndex].videoId)
        assertEquals(33_000L, transfer.positionMs)
    }
}
