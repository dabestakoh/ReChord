package com.music.bitchord.data

import com.music.bitchord.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalDuplicateDetectorTest {

    private fun localSong(
        uri: String,
        path: String? = null,
        title: String = "Midnight City",
        artist: String = "M83",
        album: String? = "Hurry Up, We're Dreaming",
        durationText: String? = "4:03",
        format: String? = null,
        bitsPerSample: Int? = null,
        sampleRateHz: Int? = null,
        sizeBytes: Long? = null,
        dateAddedSec: Long? = 1_700_000_000L,
        clipStartMs: Long? = null,
        clipEndMs: Long? = null,
    ): Song = Song(
        videoId = uri,
        title = title,
        artist = artist,
        albumName = album,
        thumbnailUrl = null,
        durationText = durationText,
        localUri = uri,
        localPath = path,
        localFormat = format,
        localBitsPerSample = bitsPerSample,
        localSampleRateHz = sampleRateHz,
        localFileSizeBytes = sizeBytes,
        localDateAddedSeconds = dateAddedSec,
        clipStartMs = clipStartMs,
        clipEndMs = clipEndMs,
    )

    @Test
    fun `recommends keeping lossless FLAC over lossy MP3 even when FLAC is smaller and lacks bitDepth`() {
        val largerMp3 = localSong(
            uri = "content://media/external/audio/media/101",
            path = "/storage/emulated/0/Music/A_Midnight City.mp3",
            durationText = "4:03",
            format = "mp3",
            bitsPerSample = null,
            sampleRateHz = 48_000,
            sizeBytes = 12_000_000L,
            dateAddedSec = 1_000L,
        )
        val smallerFlac = localSong(
            uri = "content://media/external/audio/media/102",
            path = "/storage/emulated/0/Music/Z_Midnight City.flac",
            durationText = "4:04",
            format = "flac",
            bitsPerSample = null,
            sampleRateHz = 44_100,
            sizeBytes = 10_500_000L,
            dateAddedSec = 2_000L,
        )

        val group = LocalDuplicateDetector.findDuplicates(listOf(largerMp3, smallerFlac)).single()
        assertEquals(smallerFlac, group.recommendedKeep)
        assertEquals(listOf(largerMp3), group.duplicates)
        assertEquals(12_000_000L, group.reclaimableBytes)
    }

    @Test
    fun `isolates bitDepth sampleRate lossy bitrate and dateAdded ranking signals independently of size and path`() {
        // 1) Bit depth: smaller 24-bit FLAC beats larger 16-bit FLAC
        val larger16Bit = localSong(
            uri = "content://media/201",
            path = "/Music/A_16bit.flac",
            format = "flac",
            bitsPerSample = 16,
            sampleRateHz = 48_000,
            sizeBytes = 35_000_000L,
            dateAddedSec = 1_000L,
        )
        val smaller24Bit = localSong(
            uri = "content://media/202",
            path = "/Music/Z_24bit.flac",
            format = "flac",
            bitsPerSample = 24,
            sampleRateHz = 44_100,
            sizeBytes = 30_000_000L,
            dateAddedSec = 2_000L,
        )
        assertEquals(smaller24Bit, LocalDuplicateDetector.findDuplicates(listOf(larger16Bit, smaller24Bit)).single().recommendedKeep)

        // 2) Sample rate: smaller 96 kHz 24-bit FLAC beats larger 48 kHz 24-bit FLAC
        val larger48k = localSong(
            uri = "content://media/203",
            path = "/Music/A_48k.flac",
            format = "flac",
            bitsPerSample = 24,
            sampleRateHz = 48_000,
            sizeBytes = 45_000_000L,
            dateAddedSec = 1_000L,
        )
        val smaller96k = localSong(
            uri = "content://media/204",
            path = "/Music/Z_96k.flac",
            format = "flac",
            bitsPerSample = 24,
            sampleRateHz = 96_000,
            sizeBytes = 40_000_000L,
            dateAddedSec = 2_000L,
        )
        assertEquals(smaller96k, LocalDuplicateDetector.findDuplicates(listOf(larger48k, smaller96k)).single().recommendedKeep)

        // 3) Lossy: 320 kbps 44.1 kHz MP3 beats 128 kbps 48 kHz MP3
        val lowBitrate48k = localSong(
            uri = "content://media/205",
            path = "/Music/A_128_48k.mp3",
            format = "mp3",
            durationText = "4:00",
            sampleRateHz = 48_000,
            sizeBytes = 3_840_000L,
            dateAddedSec = 1_000L,
        )
        val highBitrate44k = localSong(
            uri = "content://media/206",
            path = "/Music/Z_320_44k.mp3",
            format = "mp3",
            durationText = "4:00",
            sampleRateHz = 44_100,
            sizeBytes = 9_600_000L,
            dateAddedSec = 2_000L,
        )
        assertEquals(highBitrate44k, LocalDuplicateDetector.findDuplicates(listOf(lowBitrate48k, highBitrate44k)).single().recommendedKeep)

        // 4) Date added tiebreaker: older file in /Z_Copy2/ beats newer file in /A_Copy1/
        val newerInCopy1 = localSong(
            uri = "content://media/207",
            path = "/Music/A_Copy1/Song.flac",
            format = "flac",
            bitsPerSample = 16,
            sampleRateHz = 44_100,
            sizeBytes = 28_000_000L,
            dateAddedSec = 5_000L,
        )
        val olderInCopy2 = localSong(
            uri = "content://media/208",
            path = "/Music/Z_Copy2/Song.flac",
            format = "flac",
            bitsPerSample = 16,
            sampleRateHz = 44_100,
            sizeBytes = 28_000_000L,
            dateAddedSec = 1_000L,
        )
        assertEquals(olderInCopy2, LocalDuplicateDetector.findDuplicates(listOf(newerInCopy1, olderInCopy2)).single().recommendedKeep)

        // 5) Unprobed lossless file (null bitDepth/sampleRate) falls back to byte size so 64 MB FLAC beats 28 MB 16/44.1 FLAC
        val probed16Bit = localSong(
            uri = "content://media/209",
            path = "/Music/A_Probed16.flac",
            format = "flac",
            bitsPerSample = 16,
            sampleRateHz = 44_100,
            sizeBytes = 28_000_000L,
            dateAddedSec = 1_000L,
        )
        val unprobedHiRes = localSong(
            uri = "content://media/210",
            path = "/Music/Z_UnprobedHiRes.flac",
            format = "flac",
            bitsPerSample = null,
            sampleRateHz = null,
            sizeBytes = 64_000_000L,
            dateAddedSec = 2_000L,
        )
        assertEquals(unprobedHiRes, LocalDuplicateDetector.findDuplicates(listOf(probed16Bit, unprobedHiRes)).single().recommendedKeep)

        // 6) Order-invariance across all 6 permutations of mixed probed (16-bit 42 MB WAV, 24-bit 35 MB FLAC) + unprobed (38 MB FLAC):
        val wav16 = localSong(uri = "content://media/211", path = "/Music/A.wav", format = "wav", bitsPerSample = 16, sampleRateHz = 44_100, sizeBytes = 42_000_000L)
        val flac24 = localSong(uri = "content://media/212", path = "/Music/B.flac", format = "flac", bitsPerSample = 24, sampleRateHz = 96_000, sizeBytes = 35_000_000L)
        val flacUnprobed = localSong(uri = "content://media/213", path = "/Music/C.flac", format = "flac", bitsPerSample = null, sampleRateHz = null, sizeBytes = 38_000_000L)
        val permutations = listOf(
            listOf(wav16, flac24, flacUnprobed),
            listOf(wav16, flacUnprobed, flac24),
            listOf(flac24, wav16, flacUnprobed),
            listOf(flac24, flacUnprobed, wav16),
            listOf(flacUnprobed, wav16, flac24),
            listOf(flacUnprobed, flac24, wav16),
        )
        val expectedOrder = listOf(flac24, wav16, flacUnprobed)
        for (perm in permutations) {
            assertEquals(expectedOrder, LocalDuplicateDetector.findDuplicates(perm).single().allCopies)
        }
    }

    @Test
    fun `does not group radio edit and extended mix with durations more than 2 seconds apart`() {
        val radioEdit = localSong(
            uri = "content://media/external/audio/media/301",
            path = "/storage/emulated/0/Music/Radio.flac",
            durationText = "3:15",
            sizeBytes = 22_000_000L,
        )
        val extendedMix = localSong(
            uri = "content://media/external/audio/media/302",
            path = "/storage/emulated/0/Music/Extended.flac",
            durationText = "6:42",
            sizeBytes = 46_000_000L,
        )

        assertTrue(LocalDuplicateDetector.findDuplicates(listOf(radioEdit, extendedMix)).isEmpty())
    }

    @Test
    fun `missing duration requires exact non-zero byte size match`() {
        val unknownDurA = localSong(
            uri = "content://media/external/audio/media/401",
            path = "/storage/emulated/0/Music/A.mp3",
            durationText = null,
            sizeBytes = 7_500_000L,
        )
        val unknownDurB = localSong(
            uri = "content://media/external/audio/media/402",
            path = "/storage/emulated/0/Music/B.mp3",
            durationText = null,
            sizeBytes = 8_100_000L,
        )
        val unknownDurExact = localSong(
            uri = "content://media/external/audio/media/403",
            path = "/storage/emulated/0/Music/C.mp3",
            durationText = null,
            sizeBytes = 7_500_000L,
        )

        assertTrue(LocalDuplicateDetector.findDuplicates(listOf(unknownDurA, unknownDurB)).isEmpty())
        val exactGroups = LocalDuplicateDetector.findDuplicates(listOf(unknownDurA, unknownDurExact))
        assertEquals(1, exactGroups.size)
    }

    @Test
    fun `untagged Track 01 with Unknown Artist from different sizes are not grouped even with same folder album`() {
        val ripA = localSong(
            uri = "content://media/external/audio/media/501",
            path = "/storage/emulated/0/Music/ArtistA/CD1/Track 01.flac",
            title = "Track 01",
            artist = "Unknown Artist",
            album = "CD1",
            durationText = "3:30",
            sizeBytes = 25_000_000L,
        )
        val ripB = localSong(
            uri = "content://media/external/audio/media/502",
            path = "/storage/emulated/0/Music/ArtistB/CD1/Track 01.mp3",
            title = "Track 01",
            artist = "Unknown Artist",
            album = "CD1",
            durationText = "3:30",
            sizeBytes = 8_000_000L,
        )
        assertTrue(LocalDuplicateDetector.findDuplicates(listOf(ripA, ripB)).isEmpty())

        val ripACopy = ripA.copy(
            videoId = "content://media/external/audio/media/503",
            localUri = "content://media/external/audio/media/503",
            localPath = "/storage/emulated/0/Download/Track 01 (1).flac",
        )
        assertEquals(1, LocalDuplicateDetector.findDuplicates(listOf(ripA, ripACopy)).size)
    }

    @Test
    fun `filterDeletableSongs refuses to delete duplicate when its survivor disappeared externally`() {
        val survivor = localSong(uri = "content://media/901", path = "/Music/Keep.flac", format = "flac")
        val duplicate = localSong(uri = "content://media/902", path = "/Music/Dup.mp3", format = "mp3")
        val cueSplit = localSong(uri = "content://media/903", path = "/Music/SideA.flac", clipStartMs = 0L, clipEndMs = 1000L)
        val replacements = listOf(duplicate to survivor)

        // When survivor exists on disk, duplicate is deletable (cueSplit is still blocked):
        val whenPresent = LocalFileOps.filterDeletableSongs(listOf(duplicate, cueSplit), replacements) { true }
        assertEquals(listOf(duplicate), whenPresent)

        // When survivor disappeared externally on disk, duplicate is protected from deletion:
        val whenMissing = LocalFileOps.filterDeletableSongs(listOf(duplicate), replacements) { false }
        assertTrue(whenMissing.isEmpty())
    }

    @Test
    fun `dropPendingDuplicateAlertsCoveredBy clears already-shown groups while keeping groups with new copies`() {
        LocalLibraryIndex.consumePendingDuplicateAlert()
        val a1 = localSong(uri = "content://media/1001", path = "/Music/a1.flac", format = "flac", sizeBytes = 30_000_000L)
        val a2 = localSong(uri = "content://media/1002", path = "/Music/a2.mp3", format = "mp3", sizeBytes = 8_000_000L)
        val a3 = localSong(uri = "content://media/1003", path = "/Music/a3.mp3", format = "mp3", sizeBytes = 7_000_000L)

        val pairGroup = LocalDuplicateDetector.findDuplicates(listOf(a1, a2))
        LocalLibraryIndex.emitDuplicateAlert(pairGroup)
        assertEquals(1, LocalLibraryIndex.pendingDuplicateAlert.value.size)

        // Dismissing a dialog that showed {a1, a2} clears the redundant queued alert:
        LocalLibraryIndex.dropPendingDuplicateAlertsCoveredBy(setOf("content://media/1001", "content://media/1002"))
        assertTrue(LocalLibraryIndex.pendingDuplicateAlert.value.isEmpty())

        // If a queued alert includes a new 3rd copy {a1, a2, a3}, dismissing {a1, a2} keeps the expanded alert queued:
        val tripleGroup = LocalDuplicateDetector.findDuplicates(listOf(a1, a2, a3))
        LocalLibraryIndex.emitDuplicateAlert(tripleGroup)
        LocalLibraryIndex.dropPendingDuplicateAlertsCoveredBy(setOf("content://media/1001", "content://media/1002"))
        assertEquals(1, LocalLibraryIndex.pendingDuplicateAlert.value.size)
        LocalLibraryIndex.consumePendingDuplicateAlert()
    }

    @Test
    fun `excludes split cue virtual tracks and deduplicates sdcard vs storage_emulated_0 aliases`() {
        val cueTrack1 = localSong(
            uri = "content://media/external/audio/media/600",
            path = "/storage/emulated/0/Music/SideA.flac",
            title = "Opening",
            clipStartMs = 0L,
            clipEndMs = 240_000L,
        )
        val standaloneOpening = localSong(
            uri = "content://media/external/audio/media/601",
            path = "/storage/emulated/0/Music/01 - Opening.flac",
            title = "Opening",
        )
        val sdcardSymlinkAliasRow = localSong(
            uri = "file:///sdcard/Music/01%20-%20Opening.flac",
            path = "/sdcard/Music/01 - Opening.flac",
            title = "Opening",
        )

        assertTrue(
            LocalDuplicateDetector.findDuplicates(
                listOf(cueTrack1, standaloneOpening, sdcardSymlinkAliasRow),
            ).isEmpty(),
        )
    }

    @Test
    fun `normalizes unicode fullwidth CJK case and extra whitespace`() {
        val copy1 = localSong(
            uri = "content://media/external/audio/media/701",
            path = "/storage/emulated/0/Music/夜に駆ける.flac",
            title = "  夜に駆ける ",
            artist = "ＹＯＡＳＯＢＩ",
            durationText = "4:21",
            format = "flac",
            sizeBytes = 31_000_000L,
        )
        val copy2 = localSong(
            uri = "content://media/external/audio/media/702",
            path = "/storage/emulated/0/Download/夜に駆ける.mp3",
            title = "夜に駆ける",
            artist = "yoasobi",
            durationText = "4:21",
            format = "mp3",
            sizeBytes = 10_000_000L,
        )

        val groups = LocalDuplicateDetector.findDuplicates(listOf(copy1, copy2))
        assertEquals(1, groups.size)
        assertEquals(copy1, groups.single().recommendedKeep)
    }

    @Test
    fun `respects dismissedSignatures until a third new copy appears`() {
        val a = localSong(uri = "content://media/1", path = "/Music/a.flac", format = "flac", sizeBytes = 30_000_000L)
        val b = localSong(uri = "content://media/2", path = "/Music/b.mp3", format = "mp3", sizeBytes = 8_000_000L)

        val initial = LocalDuplicateDetector.findDuplicates(listOf(a, b)).single()
        val dismissed = setOf(initial.signature)

        assertTrue(LocalDuplicateDetector.findDuplicates(listOf(a, b), dismissed).isEmpty())

        val c = localSong(uri = "content://media/3", path = "/Download/c.mp3", format = "mp3", sizeBytes = 7_500_000L)
        val retriggered = LocalDuplicateDetector.findDuplicates(listOf(a, b, c), dismissed)
        assertEquals(1, retriggered.size)
        assertEquals(3, retriggered.single().allCopies.size)
    }

    @Test
    fun `filterLiveGroups reconcileCheckedKeys and planDeletion preserve user choices and drop externally removed copies`() {
        val flac = localSong(uri = "content://media/10", path = "/Music/s.flac", format = "flac", sizeBytes = 30_000_000L)
        val mp3A = localSong(uri = "content://media/11", path = "/Music/s1.mp3", format = "mp3", sizeBytes = 9_000_000L)
        val mp3B = localSong(uri = "content://media/12", path = "/Music/s2.mp3", format = "mp3", sizeBytes = 6_000_000L)

        val initialGroups = LocalDuplicateDetector.findDuplicates(listOf(flac, mp3A))
        val initialChecked = LocalDuplicateDetector.reconcileCheckedKeys(
            groups = initialGroups,
            previousCheckedKeys = emptySet(),
            userUncheckedKeys = emptySet(),
            hadPriorState = false,
        )
        assertEquals(listOf("content://media/11"), initialChecked)

        // User unchecks mp3A to keep it, then mp3B arrives: mp3A stays unchecked, mp3B gets pre-checked
        val expandedGroups = LocalDuplicateDetector.findDuplicates(listOf(flac, mp3A, mp3B))
        val reconciled = LocalDuplicateDetector.reconcileCheckedKeys(
            groups = expandedGroups,
            previousCheckedKeys = emptySet(),
            userUncheckedKeys = setOf("content://media/11"),
            hadPriorState = true,
        )
        assertEquals(listOf("content://media/12"), reconciled)

        // Plan deletion pairs deleted mp3B with highest-ranked unchecked survivor (flac)
        val plan = LocalDuplicateDetector.planDeletion(expandedGroups, reconciled.toSet())
        assertEquals(listOf(mp3B), plan.songsToDelete)
        assertEquals(listOf(mp3B to flac), plan.survivorReplacements)

        // When both mp3A and mp3B were checked and flac is removed externally, mp3A is promoted
        // to recommendedKeep and automatically unchecked so reconciliation never leaves 0 survivors:
        val twoRemainingGroups = LocalDuplicateDetector.filterLiveGroups(expandedGroups, listOf(mp3A, mp3B))
        assertEquals(mp3A, twoRemainingGroups.single().recommendedKeep)
        val reconciledAfterFlacRemoved = LocalDuplicateDetector.reconcileCheckedKeys(
            groups = twoRemainingGroups,
            previousCheckedKeys = setOf("content://media/11", "content://media/12"),
            userUncheckedKeys = emptySet(),
            hadPriorState = true,
        )
        assertEquals(listOf("content://media/12"), reconciledAfterFlacRemoved)

        // When a better 3rd copy (flac) arrives while dialog showed mp3A as kept and mp3B as checked,
        // mp3A was already seen as kept and must NOT be silently auto-checked for deletion:
        val initialMp3Groups = LocalDuplicateDetector.findDuplicates(listOf(mp3A, mp3B))
        assertEquals(mp3A, initialMp3Groups.single().recommendedKeep)
        val mp3Checked = LocalDuplicateDetector.reconcileCheckedKeys(
            groups = initialMp3Groups,
            previousCheckedKeys = emptySet(),
            userUncheckedKeys = emptySet(),
            hadPriorState = false,
            previouslySeenKeys = emptySet(),
        )
        assertEquals(listOf("content://media/12"), mp3Checked)
        val afterFlacArrives = LocalDuplicateDetector.reconcileCheckedKeys(
            groups = expandedGroups,
            previousCheckedKeys = mp3Checked.toSet(),
            userUncheckedKeys = emptySet(),
            hadPriorState = true,
            previouslySeenKeys = setOf("content://media/11", "content://media/12"),
        )
        assertEquals(listOf("content://media/12"), afterFlacArrives)

        // If flac and mp3A are removed externally leaving only mp3B, filterLiveGroups drops the group completely
        assertTrue(LocalDuplicateDetector.filterLiveGroups(expandedGroups, listOf(mp3B)).isEmpty())
    }

    @Test
    fun `migratePlaylistsToSurvivors swaps deleted duplicate for kept high-quality copy without duplicating`() {
        val oldMp3 = localSong(
            uri = "content://media/external/audio/media/801",
            path = "/Music/Old.mp3",
            format = "mp3",
        ).copy(playlistAddedOrdinal = 42L)
        val newFlac = localSong(
            uri = "content://media/external/audio/media/802",
            path = "/Music/New.flac",
            format = "flac",
            bitsPerSample = 24,
            sampleRateHz = 96_000,
        )
        val otherSong = localSong(
            uri = "content://media/external/audio/media/899",
            path = "/Music/Other.flac",
            title = "Outro",
        ).copy(playlistAddedOrdinal = 10L)

        val liked = OfflinePlaylist(
            id = OfflinePlaylists.LIKED_ID,
            title = "Liked songs",
            songs = listOf(oldMp3, otherSong),
        )
        val alreadyHasBoth = OfflinePlaylist(
            id = "p_mix",
            title = "Roadtrip",
            songs = listOf(oldMp3, newFlac.copy(playlistAddedOrdinal = 99L)),
        )

        val migrated = OfflinePlaylists.migratePlaylistsToSurvivors(
            list = listOf(liked, alreadyHasBoth),
            replacements = listOf(oldMp3 to newFlac),
        )

        assertEquals(listOf(newFlac.localUri, otherSong.localUri), migrated[0].songs.map { it.localUri })
        assertEquals(42L, migrated[0].songs.first().playlistAddedOrdinal)
        // Deduplicates cleanly when survivor was already present in a playlist:
        assertEquals(listOf(newFlac.localUri), migrated[1].songs.map { it.localUri })
    }
}
