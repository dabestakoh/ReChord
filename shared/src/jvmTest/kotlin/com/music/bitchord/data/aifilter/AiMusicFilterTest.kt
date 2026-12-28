package com.music.bitchord.data.aifilter

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiMusicFilterTest {

    @Test
    fun parseAiBlocklist_extractsHandlesCompactHandlesAndChannelIds() {
        val raw = """
            ! AiSList header comment
            # Another comment
            @SlopChannel
            @Mixed_Case-AI
            UC1234567890abcdefghijkl
            not-a-valid-entry
            @
        """.trimIndent()

        val parsed = AiMusicFilter.parseAiBlocklist(raw)
        assertEquals(setOf("slopchannel", "mixed_case-ai"), parsed.handles)
        assertEquals(setOf("slopchannel", "mixedcaseai"), parsed.compactHandles)
        assertEquals(setOf("UC1234567890abcdefghijkl"), parsed.channelIds)
        assertEquals(3, parsed.totalCount)
    }

    @Test
    fun extractUploaderIdentity_handlesPercentEncodedAndChannelUrls() {
        val handle = AiMusicFilter.extractUploaderIdentity("https://www.youtube.com/@Caf%C3%A9AI/videos")
        assertEquals("caféai", handle.handle)
        assertEquals("", handle.channelId)

        val channel = AiMusicFilter.extractUploaderIdentity("https://www.youtube.com/channel/UC1234567890abcdefghijkl")
        assertEquals("", channel.handle)
        assertEquals("UC1234567890abcdefghijkl", channel.channelId)

        assertTrue(AiMusicFilter.extractUploaderIdentity(null).isEmpty)
    }

    @Test
    fun isLikelyYouTubeVideoId_rejectsLocalAndThirdPartyIds() {
        assertTrue(AiMusicFilter.isLikelyYouTubeVideoId("dQw4w9WgXcQ"))
        assertFalse(AiMusicFilter.isLikelyYouTubeVideoId("local:12345"))
        assertFalse(AiMusicFilter.isLikelyYouTubeVideoId("qobuz:987654"))
        assertFalse(AiMusicFilter.isLikelyYouTubeVideoId("file:///music/a.flac"))
        assertFalse(AiMusicFilter.isLikelyYouTubeVideoId("short"))
    }

    @Test
    fun dualKeyMatching_andAllowlistOverride() {
        val blocklist = AiBlocklistIndex(
            handles = setOf("aiband"),
            compactHandles = setOf("aiband"),
            channelIds = setOf("UC1234567890abcdefghijkl"),
        )
        assertTrue(
            AiMusicFilter.isItemBlocked(
                videoId = "dQw4w9WgXcQ",
                channelIds = listOf("UC1234567890abcdefghijkl"),
                blocklist = blocklist,
                allowlist = emptySet(),
                flagged = emptySet(),
            ),
        )
        assertFalse(
            AiMusicFilter.isItemBlocked(
                videoId = "dQw4w9WgXcQ",
                channelIds = listOf("UC1234567890abcdefghijkl"),
                blocklist = blocklist,
                allowlist = setOf("UC1234567890abcdefghijkl"),
                flagged = setOf("dQw4w9WgXcQ"),
            ),
        )
    }

    @Test
    fun compactArtistNameMatching_catchesArtistCardsBulletSubtitlesAndRespectsShortNamesAndAllowlist() {
        val blocklist = AiMusicFilter.parseAiBlocklist(
            """
            @skateavenueph
            @Any_AI-Band
            @sia
            """.trimIndent(),
        )
        // Artist card with no videoId matches via compact artist name
        assertTrue(
            AiMusicFilter.isItemBlocked(
                videoId = null,
                channelIds = emptyList(),
                artistKeys = AiMusicFilter.extractCompactArtistKeys(listOf("Skate Avenue PH")),
                blocklist = blocklist,
                allowlist = emptySet(),
                flagged = emptySet(),
            ),
        )
        // Hyphenated/underscored handle matches spaced artist name in bullet-separated subtitle
        assertTrue(
            AiMusicFilter.isItemBlocked(
                videoId = null,
                channelIds = emptyList(),
                artistKeys = AiMusicFilter.extractCompactArtistKeys(listOf("Any AI Band • 50K plays")),
                blocklist = blocklist,
                allowlist = emptySet(),
                flagged = emptySet(),
            ),
        )
        // Short names (< 5 chars) never match by artist name
        assertFalse(
            AiMusicFilter.isItemBlocked(
                videoId = null,
                channelIds = emptyList(),
                artistKeys = AiMusicFilter.extractCompactArtistKeys(listOf("Sia")),
                blocklist = blocklist,
                allowlist = emptySet(),
                flagged = emptySet(),
            ),
        )
        // Personal allowlist overrides artist-name match
        assertFalse(
            AiMusicFilter.isItemBlocked(
                videoId = null,
                channelIds = emptyList(),
                artistKeys = AiMusicFilter.extractCompactArtistKeys(listOf("Skate Avenue PH")),
                blocklist = blocklist,
                allowlist = setOf("@skateavenueph"),
                flagged = emptySet(),
            ),
        )
    }

    @Test
    fun filterList_whenDisabled_isHealthyPathNoOp() = runBlocking {
        val prev = AiMusicFilter.enabled.value
        try {
            AiMusicFilter.setEnabled(false)
            val items = listOf("dQw4w9WgXcQ", "local:42")
            val kept = AiMusicFilter.filterList(items, waitMs = 0L, videoIdOf = { it })
            assertEquals(items, kept)
        } finally {
            AiMusicFilter.setEnabled(prev)
        }
    }

    @Test
    fun setEnabled_false_clearsFlaggedVideoIds_andRestoresWhenReEnabled() {
        val prevEnabled = AiMusicFilter.enabled.value
        val prevIndex = AiMusicFilter.index
        val prevLoader = AiMusicFilter.listLoaderOverride
        val vid = "AiFlagTest1"
        try {
            AiMusicFilter.listLoaderOverride = {}
            AiMusicFilter.index = AiMusicFilter.parseAiBlocklist("@aiflagchannel")
            AiMusicFilter.uploaderCache[vid] = UploaderIdentity(handle = "aiflagchannel")
            AiMusicFilter.setEnabled(true)
            assertTrue(vid in AiMusicFilter.flaggedVideoIds.value)
            assertTrue(AiMusicFilter.isFlagged(vid))

            // Turning OFF must immediately clear visible badges and isFlagged().
            AiMusicFilter.setEnabled(false)
            assertTrue(AiMusicFilter.flaggedVideoIds.value.isEmpty())
            assertFalse(AiMusicFilter.isFlagged(vid))

            // Turning ON restores the flag from cached uploader identity.
            AiMusicFilter.setEnabled(true)
            assertTrue(vid in AiMusicFilter.flaggedVideoIds.value)
        } finally {
            AiMusicFilter.uploaderCache.remove(vid)
            AiMusicFilter.index = prevIndex
            AiMusicFilter.listLoaderOverride = prevLoader
            AiMusicFilter.setEnabled(prevEnabled)
        }
    }

    @Test
    fun filterList_partialTimeout_keepsAlreadyResolvedUploaders() = runBlocking {
        val prevEnabled = AiMusicFilter.enabled.value
        val prevIndex = AiMusicFilter.index
        val prevFetcher = AiMusicFilter.uploaderFetcher
        val prevLoader = AiMusicFilter.listLoaderOverride
        val fastAiId = "FastAiId001"
        val slowId = "SlowTrack02"
        val releaseSlow = CompletableDeferred<Unit>()
        try {
            AiMusicFilter.listLoaderOverride = {}
            AiMusicFilter.index = AiMusicFilter.parseAiBlocklist("@fastslopchannel")
            AiMusicFilter.uploaderCache.remove(fastAiId)
            AiMusicFilter.uploaderCache.remove(slowId)
            AiMusicFilter.uploaderFetcher = { id ->
                if (id == fastAiId) {
                    UploaderIdentity(handle = "fastslopchannel")
                } else {
                    releaseSlow.await()
                    null
                }
            }
            AiMusicFilter.setEnabled(true)

            val kept = AiMusicFilter.filterList(
                items = listOf(fastAiId, slowId),
                waitMs = 150L,
                videoIdOf = { it },
            )
            // Fast AI item must be retained in cache and filtered out even though the batch timed out.
            assertEquals(listOf(slowId), kept)
            assertEquals(UploaderIdentity(handle = "fastslopchannel"), AiMusicFilter.uploaderCache[fastAiId])
        } finally {
            // Disable first and release any in-flight slow coroutine before restoring fetcher.
            AiMusicFilter.setEnabled(false)
            releaseSlow.complete(Unit)
            AiMusicFilter.uploaderCache.remove(fastAiId)
            AiMusicFilter.uploaderCache.remove(slowId)
            AiMusicFilter.uploaderFetcher = prevFetcher
            AiMusicFilter.listLoaderOverride = prevLoader
            AiMusicFilter.index = prevIndex
            AiMusicFilter.setEnabled(prevEnabled)
        }
    }
}
