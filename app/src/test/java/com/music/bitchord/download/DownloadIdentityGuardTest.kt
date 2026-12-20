package com.music.bitchord.download

import com.music.bitchord.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadIdentityGuardTest {

    @Test
    fun `rejects issue 80 mismatched downloaded filename against requested song`() {
        val wrongUri =
            "file:///storage/emulated/0/Android/data/com.rechord.app/files/downloads/Playlists/Liked%20songs/48%20-%20Earl%20Agustin%20-%20A%20Little%20Bit.webm"
        assertFalse(
            Downloads.savedUriMatchesSong(
                uriString = wrongUri,
                expectedTitle = "Lifetime (Reimagined)",
                expectedArtist = "Ben&Ben",
                videoId = "vid_lifetime",
            ),
        )
        // The real owner of that file still matches cleanly.
        assertTrue(
            Downloads.savedUriMatchesSong(
                uriString = wrongUri,
                expectedTitle = "A Little Bit",
                expectedArtist = "Earl Agustin",
                videoId = "vid_little_bit",
            ),
        )
    }

    @Test
    fun `accepts legitimate downloads across templates, collision suffixes, truncation, scripts, and opaque uris`() {
        assertTrue(
            Downloads.savedUriMatchesSong(
                "file:///storage/emulated/0/Music/03%20-%20Lewis%20Capaldi%20-%20Someone%20You%20Loved%20(2).flac",
                expectedTitle = "Someone You Loved",
                expectedArtist = "Lewis Capaldi",
            ),
        )
        assertTrue(
            Downloads.savedUriMatchesSong(
                "file:///storage/emulated/0/Music/01%20-%20Artist%20-%20Supercalifragilistic.webm",
                expectedTitle = "Supercalifragilisticexpialidocious (Official Audio)",
                expectedArtist = "Artist",
            ),
        )
        assertTrue(
            Downloads.savedUriMatchesSong(
                "file:///storage/emulated/0/Music/01%20-%20LiSA%20-%20%E7%B4%85%E8%93%AE%E8%8F%AF.flac",
                expectedTitle = "紅蓮華 (Gurenge)",
                expectedArtist = "LiSA",
            ),
        )
        assertTrue(
            Downloads.savedUriMatchesSong(
                "file:///storage/emulated/0/Music/01%20-%20ROS%C3%89%20-%20APT_.opus",
                expectedTitle = "APT.",
                expectedArtist = "ROSÉ",
            ),
        )
        // Opaque URIs and offline HLS packages fail open.
        assertTrue(
            Downloads.savedUriMatchesSong(
                "file:///data/user/0/com.rechord/files/hls/abc/playlist.m3u8",
                expectedTitle = "Lifetime (Reimagined)",
            ),
        )
        assertTrue(
            Downloads.savedUriMatchesSong(
                "content://media/external/audio/media/42",
                expectedTitle = "Lifetime (Reimagined)",
            ),
        )
        assertTrue(
            Downloads.savedUriMatchesSong(
                "file:///storage/emulated/0/Music/dQw4w9WgXcQ.webm",
                expectedTitle = "Never Gonna Give You Up",
                videoId = "dQw4w9WgXcQ",
            ),
        )
        // MediaStore content:// URI with explicit displayName IS checked.
        assertFalse(
            Downloads.savedUriMatchesSong(
                "content://media/external/audio/media/42",
                expectedTitle = "Lifetime (Reimagined)",
                displayName = "48 - Earl Agustin - A Little Bit.webm",
            ),
        )
    }

    @Test
    fun `pruneMismatchedDownloadLinks unlinks only corrupted pointer and preserves real song owner`() {
        val fileUri =
            "file:///storage/emulated/0/Music/48%20-%20Earl%20Agustin%20-%20A%20Little%20Bit.webm"
        val copies = mapOf(
            "vid_lifetime" to listOf(SavedCopy(fileUri, "Playlists/Liked songs")),
            "vid_little_bit" to listOf(SavedCopy(fileUri, "Playlists/Liked songs")),
        )
        val metadata = mapOf(
            "vid_lifetime" to SavedSongMetadata(
                videoId = "vid_lifetime",
                title = "Lifetime (Reimagined)",
                artist = "Ben&Ben",
                durationText = "4:08",
                uri = fileUri,
            ),
            "vid_little_bit" to SavedSongMetadata(
                videoId = "vid_little_bit",
                title = "A Little Bit",
                artist = "Earl Agustin",
                durationText = "3:52",
                uri = fileUri,
            ),
        )

        val (prunedCopies, prunedMeta) = Downloads.pruneMismatchedDownloadLinks(copies, metadata)
        assertNull(prunedCopies["vid_lifetime"])
        assertNull(prunedMeta["vid_lifetime"])
        assertEquals(listOf(SavedCopy(fileUri, "Playlists/Liked songs")), prunedCopies["vid_little_bit"])
        assertEquals("A Little Bit", prunedMeta["vid_little_bit"]?.title)
    }

    @Test
    fun `existingCopy refuses to alias a corrupted file copy to another videoId`() {
        val corruptedUri =
            "file:///data/user/0/com.rechord.app/files/downloads/Playlists/Liked%20songs/48%20-%20Earl%20Agustin%20-%20A%20Little%20Bit.webm"
        val copies = mapOf(
            "vid_corrupt" to listOf(SavedCopy(corruptedUri, "Playlists/Liked songs")),
            "vid_real" to listOf(SavedCopy(corruptedUri, "Playlists/Liked songs")),
        )
        val metadata = mapOf(
            "vid_corrupt" to SavedSongMetadata(
                videoId = "vid_corrupt",
                title = "Lifetime (Reimagined)",
                artist = "Ben&Ben",
                durationText = "4:08",
                uri = corruptedUri,
            ),
            "vid_real" to SavedSongMetadata(
                videoId = "vid_real",
                title = "A Little Bit",
                artist = "Earl Agustin",
                durationText = "3:52",
                uri = corruptedUri,
            ),
        )
        val requested = Song("vid_new", "Lifetime (Reimagined)", "Ben&Ben", null, durationText = "4:08")
        assertNull(
            Downloads.existingCopy(
                song = requested,
                copies = copies,
                metadata = metadata,
                mode = com.music.bitchord.data.settings.DownloadSaveMode.PRIVATE,
            ),
        )
        // Non-vacuous control: the real owner of the same PRIVATE /downloads/ URI still matches.
        val realMatch = Downloads.existingCopy(
            song = Song("vid_real_alt", "A Little Bit", "Earl Agustin", null, durationText = "3:52"),
            copies = copies,
            metadata = metadata,
            mode = com.music.bitchord.data.settings.DownloadSaveMode.PRIVATE,
        )
        assertEquals(corruptedUri, realMatch?.copy?.uri)
    }

    @Test
    fun `rejects single shared packaging or common word mismatches`() {
        assertFalse(
            Downloads.savedUriMatchesSong(
                uriString = "file:///storage/emulated/0/Music/01%20-%20Artist%20-%20Other%20(Official%20Audio).opus",
                expectedTitle = "Song (Official Audio)",
                expectedArtist = "Artist",
            ),
        )
        assertFalse(
            Downloads.savedUriMatchesSong(
                uriString = "file:///storage/emulated/0/Music/01%20-%20Artist%20-%20Bad%20Habits.opus",
                expectedTitle = "Bad Guy",
                expectedArtist = "Artist",
            ),
        )
    }

    @Test
    fun `accepts cross-script localized title when artist matches filename stem`() {
        assertTrue(
            Downloads.savedUriMatchesSong(
                uriString = "file:///storage/emulated/0/Music/01%20-%20LiSA%20-%20%E7%B4%85%E8%93%AE%E8%8F%AF.flac",
                expectedTitle = "Gurenge",
                expectedArtist = "LiSA",
            ),
        )
        // Same-script different song by the same artist is still rejected by savedUriMatchesSong.
        assertFalse(
            Downloads.savedUriMatchesSong(
                uriString = "file:///storage/emulated/0/Music/01%20-%20Ben%26Ben%20-%20Leaves.webm",
                expectedTitle = "Lifetime",
                expectedArtist = "Ben&Ben",
            ),
        )
    }

    @Test
    fun `pruneMismatchedDownloadLinks preserves customTagged and legacy pre-update retitled downloads`() {
        val fileUri = "file:///data/user/0/com.rechord.app/files/downloads/01%20-%20Ben%26Ben%20-%20Lifetime.webm"
        val customCopies = mapOf("vid_1" to listOf(SavedCopy(fileUri, "")))
        val customMeta = mapOf(
            "vid_1" to SavedSongMetadata(
                videoId = "vid_1",
                title = "Forever (My Custom Title)",
                artist = "Custom Artist",
                durationText = "4:08",
                uri = fileUri,
                customTagged = true,
            ),
        )
        assertEquals(customCopies to customMeta, Downloads.pruneMismatchedDownloadLinks(customCopies, customMeta))
        // existingCopy also honors customTagged.
        assertEquals(
            fileUri,
            Downloads.existingCopy(
                song = Song("vid_1", "Forever (My Custom Title)", "Custom Artist", null, durationText = "4:08"),
                copies = customCopies,
                metadata = customMeta,
                mode = com.music.bitchord.data.settings.DownloadSaveMode.PRIVATE,
            )?.copy?.uri,
        )

        // Legacy pre-update retitled download (customTagged=false, same artist, single owner) stays intact.
        val legacyMeta = mapOf(
            "vid_1" to SavedSongMetadata(
                videoId = "vid_1",
                title = "Forever (Retitled Before Update)",
                artist = "Ben&Ben",
                uri = fileUri,
                customTagged = false,
            ),
        )
        assertEquals(customCopies to legacyMeta, Downloads.pruneMismatchedDownloadLinks(customCopies, legacyMeta))

        // Shared-URI cross-link by the SAME artist IS still pruned because another videoId matches the filename.
        val sharedCopies = mapOf(
            "vid_wrong" to listOf(SavedCopy(fileUri, "")),
            "vid_owner" to listOf(SavedCopy(fileUri, "")),
        )
        val sharedMeta = mapOf(
            "vid_wrong" to SavedSongMetadata(
                videoId = "vid_wrong",
                title = "Leaves",
                artist = "Ben&Ben",
                uri = fileUri,
            ),
            "vid_owner" to SavedSongMetadata(
                videoId = "vid_owner",
                title = "Lifetime",
                artist = "Ben&Ben",
                uri = fileUri,
            ),
        )
        val (prunedShared, prunedSharedMeta) = Downloads.pruneMismatchedDownloadLinks(sharedCopies, sharedMeta)
        assertNull(prunedShared["vid_wrong"])
        assertNull(prunedSharedMeta["vid_wrong"])
        assertEquals(listOf(SavedCopy(fileUri, "")), prunedShared["vid_owner"])
    }

    @Test
    fun `honors artist in parent folder path for albumartist-album-title download preset`() {
        val crossScriptPresetUri =
            "file:///storage/emulated/0/Music/ReChord/LiSA/LEO-NiNE/%E7%B4%85%E8%93%AE%E8%8F%AF.flac"
        assertTrue(
            Downloads.savedUriMatchesSong(
                uriString = crossScriptPresetUri,
                expectedTitle = "Gurenge",
                expectedArtist = "LiSA",
                relativeFolder = "LiSA/LEO-NiNE",
            ),
        )

        val legacyRetitledPresetUri =
            "file:///storage/emulated/0/Music/ReChord/Ben%26Ben/Pebble%20House/Lifetime.webm"
        val copies = mapOf("vid_preset" to listOf(SavedCopy(legacyRetitledPresetUri, "Ben&Ben/Pebble House")))
        val meta = mapOf(
            "vid_preset" to SavedSongMetadata(
                videoId = "vid_preset",
                title = "Forever (Retitled)",
                artist = "Ben&Ben",
                uri = legacyRetitledPresetUri,
                customTagged = false,
            ),
        )
        assertEquals(copies to meta, Downloads.pruneMismatchedDownloadLinks(copies, meta))
    }

    @Test
    fun `lazy uriOwnedByAnotherId overload skips scan when filename already matches`() {
        var scanned = false
        val matched = Downloads.isClearWrongFileMismatch(
            uriString = "file:///storage/emulated/0/Music/01%20-%20Ben%26Ben%20-%20Lifetime.webm",
            expectedTitle = "Lifetime",
            expectedArtist = "Ben&Ben",
            videoId = "vid_lifetime",
            uriOwnedByAnotherId = {
                scanned = true
                true
            },
        )
        assertFalse(matched)
        assertFalse("Lazy owner scan must not run when savedUriMatchesSong already passes", scanned)
    }
}
