package com.music.bitchord.data.sources

import com.music.bitchord.data.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrackMatcherLanguageVersionTest {
    private fun song(
        id: String = "v1",
        title: String,
        artist: String = "TWICE",
        durationText: String = "3:27",
        albumName: String? = null,
    ) = Song(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = null,
        durationText = durationText,
        albumName = albumName,
    )

    @Test
    fun originalKoreanSongRejectsJapaneseAndEnglishVersions() {
        val target = TrackMatcher.Target(title = "Feel Special", artist = "TWICE", durationSec = 207)
        val candidates = listOf(
            song(id = "jp1", title = "Feel Special -Japanese ver.-"),
            song(id = "jp2", title = "Feel Special (Japanese Version)"),
            song(id = "jp3", title = "Feel Special (JPN Ver.)"),
            song(id = "jp4", title = "Feel Special (日本語バージョン)"),
            song(id = "en1", title = "Feel Special (English ver.)"),
        )
        assertNull(TrackMatcher.best(candidates, target))
    }

    @Test
    fun japaneseVersionSpellingsMatchEachOtherAndRejectOriginalOrKorean() {
        val target = TrackMatcher.Target(title = "Feel Special -Japanese ver.-", artist = "TWICE", durationSec = 207)

        // Must reject original and Korean version.
        assertNull(
            TrackMatcher.best(
                listOf(
                    song(id = "orig", title = "Feel Special"),
                    song(id = "kr", title = "Feel Special (Korean ver.)"),
                ),
                target,
            ),
        )

        // Must match all canonical Japanese spellings.
        for (jpTitle in listOf(
            "Feel Special (Japanese Version)",
            "Feel Special (JPN Ver.)",
            "Feel Special - Japanese ver.",
            "Feel Special (JP)",
            "Feel Special (日本語バージョン)",
            "Feel Special (日本語ver.)",
        )) {
            val matched = TrackMatcher.best(listOf(song(id = "jp", title = jpTitle)), target)
            assertNotNull(matched, "Expected '$jpTitle' to match '$target'")
            assertEquals("jp", matched.videoId)
        }
    }

    @Test
    fun searchableTitleKeepsCleanLanguageWord() {
        val query = TrackMatcher.searchableTitle("Feel Special -Japanese ver.-", "TWICE")
        assertTrue(query.contains("japanese"), "Expected 'japanese' in query '$query'")
        assertTrue(!query.contains("ver"), "Expected generic 'ver' dropped from query '$query'")
    }

    @Test
    fun albumVersionAndOriginalVerRemainNeutral() {
        val target = TrackMatcher.Target(title = "Magnetic", artist = "ILLIT", durationSec = 160)
        val matched = TrackMatcher.best(
            listOf(song(id = "ok", title = "Magnetic (Album Ver.)", artist = "ILLIT", durationText = "2:40")),
            target,
        )
        assertNotNull(matched)
        assertEquals("ok", matched.videoId)
    }

    @Test
    fun languageWordsInMainTitleOrFeaturingArtistAreNotMisclassified() {
        val jpDenim = TrackMatcher.Target(title = "Japanese Denim", artist = "Daniel Caesar", durationSec = 270)
        val matchedDenim = TrackMatcher.best(
            listOf(song(id = "d1", title = "Japanese Denim", artist = "Daniel Caesar", durationText = "4:30")),
            jpDenim,
        )
        assertNotNull(matchedDenim)

        val featJp = TrackMatcher.Target(title = "If the World Was Ending", artist = "JP Saxe", durationSec = 208)
        val matchedFeat = TrackMatcher.best(
            listOf(song(id = "f1", title = "If the World Was Ending (feat. JP Saxe)", artist = "Julia Michaels, JP Saxe", durationText = "3:28")),
            featJp,
        )
        assertNotNull(matchedFeat)
    }

    @Test
    fun languageTaggedAlbumProtectsOriginalTrackAndMatchesJapaneseTrack() {
        val originalTarget = TrackMatcher.Target(
            title = "Feel Special",
            artist = "TWICE",
            durationSec = 207,
            album = "Feel Special",
        )
        val jpAlbumCandidate = song(
            id = "jp_album",
            title = "Feel Special",
            artist = "TWICE",
            durationText = "3:27",
            albumName = "#TWICE3 (Japanese Version)",
        )
        assertNull(TrackMatcher.best(listOf(jpAlbumCandidate), originalTarget))

        val jpTarget = TrackMatcher.Target(
            title = "Feel Special -Japanese ver.-",
            artist = "TWICE",
            durationSec = 207,
            album = "#TWICE3",
        )
        val matched = TrackMatcher.best(listOf(jpAlbumCandidate), jpTarget)
        assertNotNull(matched)
        assertEquals("jp_album", matched.videoId)

        // Target on a Japanese album still matches an albumless candidate (e.g. video fallback).
        val targetOnJpAlbum = TrackMatcher.Target(
            title = "Candy Pop",
            artist = "TWICE",
            durationSec = 202,
            album = "BDZ (Japanese Ver.)",
        )
        val albumlessCandidate = song(
            id = "albumless",
            title = "Candy Pop",
            artist = "TWICE",
            durationText = "3:22",
            albumName = null,
        )
        assertNotNull(TrackMatcher.best(listOf(albumlessCandidate), targetOnJpAlbum))
    }

    @Test
    fun nonLanguageVerAndFilmSubtitlesDoNotRegress() {
        val acousticTarget = TrackMatcher.Target(title = "Song (Acoustic)", artist = "Artist", durationSec = 200)
        assertNotNull(
            TrackMatcher.best(
                listOf(song(id = "ac", title = "Song (Acoustic Ver.)", artist = "Artist", durationText = "3:20")),
                acousticTarget,
            ),
        )

        val filmTarget = TrackMatcher.Target(title = "Aline (From \"The French Dispatch\")", artist = "Jarvis Cocker", durationSec = 210)
        assertNotNull(
            TrackMatcher.best(
                listOf(song(id = "fr", title = "Aline", artist = "Jarvis Cocker", durationText = "3:30")),
                filmTarget,
            ),
        )
    }

    @Test
    fun mandarinAndCantoneseStayDistinct() {
        val cantoneseTarget = TrackMatcher.Target(title = "Song (Cantonese Version)", artist = "Artist", durationSec = 210)
        assertNull(
            TrackMatcher.best(
                listOf(
                    song(id = "md1", title = "Song (Mandarin Version)", artist = "Artist", durationText = "3:30"),
                    song(id = "md2", title = "Song (国语版)", artist = "Artist", durationText = "3:30"),
                ),
                cantoneseTarget,
            ),
        )
        assertNotNull(
            TrackMatcher.best(
                listOf(song(id = "ct", title = "Song (粤语版)", artist = "Artist", durationText = "3:30")),
                cantoneseTarget,
            ),
        )
    }

    @Test
    fun spanishEnPrepositionIsNotMisreadAsEnglish() {
        val spanishTarget = TrackMatcher.Target(title = "Song (En Español Version)", artist = "Artist", durationSec = 210)
        assertNotNull(
            TrackMatcher.best(
                listOf(song(id = "es", title = "Song (Spanish Version)", artist = "Artist", durationText = "3:30")),
                spanishTarget,
            ),
        )
        assertEquals(setOf("japanese"), TrackMatcher.languageMarkersOf("Feel Special (일본어 버전)"))
    }
}
