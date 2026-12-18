package com.music.bitchord.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TvPlayerSkinsSettingsTest {

    private lateinit var fakePrefs: FakeSharedPreferences

    @Before
    fun setUp() {
        fakePrefs = FakeSharedPreferences()
        TvSettings.init(fakePrefs)
    }

    @Test
    fun defaultsAreSafeAndSmartLyricsModeAppliesPerSkin() {
        assertEquals(NowPlayingLayout.DEFAULT, TvSettings.tvPlayerLayout.value)
        assertNull(TvSettings.tvLyricsMode.value)
        assertTrue(TvSettings.tvVinylFullDisc.value)
        assertEquals(VinylColorMode.BLACK, TvSettings.tvVinylColorMode.value)
        assertEquals(VinylFinish.PLAIN, TvSettings.tvVinylFinish.value)
        assertTrue(TvSettings.tvPosterVisualizer.value)
        assertTrue(TvSettings.tvPosterAnimatedArtwork.value)

        // Smart defaults when explicit mode is null
        assertEquals(TvLyricsMode.NORMAL, effectiveTvLyricsMode(NowPlayingLayout.DEFAULT, null))
        assertEquals(TvLyricsMode.NORMAL, effectiveTvLyricsMode(NowPlayingLayout.VINYL, null))
        assertEquals(TvLyricsMode.INTERACTIVE, effectiveTvLyricsMode(NowPlayingLayout.POSTER, null))

        // Explicit selection overrides across all 3 skins
        assertEquals(TvLyricsMode.INTERACTIVE, effectiveTvLyricsMode(NowPlayingLayout.DEFAULT, TvLyricsMode.INTERACTIVE))
        assertEquals(TvLyricsMode.INTERACTIVE, effectiveTvLyricsMode(NowPlayingLayout.VINYL, TvLyricsMode.INTERACTIVE))
        assertEquals(TvLyricsMode.NORMAL, effectiveTvLyricsMode(NowPlayingLayout.POSTER, TvLyricsMode.NORMAL))
    }

    @Test
    fun preferencesPersistAcrossReinit() {
        TvSettings.setTvPlayerLayout(NowPlayingLayout.VINYL)
        TvSettings.setTvLyricsMode(TvLyricsMode.INTERACTIVE)
        TvSettings.setTvVinylFullDisc(false)
        TvSettings.setTvVinylColorMode(VinylColorMode.ALBUM)
        TvSettings.setTvVinylFinish(VinylFinish.GOLD_RECORD)
        TvSettings.setTvPosterVisualizer(false)
        TvSettings.setTvPosterAnimatedArtwork(false)

        // Reset in-memory values by loading a fresh empty prefs first, then reload fakePrefs
        TvSettings.init(FakeSharedPreferences())
        assertEquals(NowPlayingLayout.DEFAULT, TvSettings.tvPlayerLayout.value)

        TvSettings.init(fakePrefs)
        assertEquals(NowPlayingLayout.VINYL, TvSettings.tvPlayerLayout.value)
        assertEquals(TvLyricsMode.INTERACTIVE, TvSettings.tvLyricsMode.value)
        assertFalse(TvSettings.tvVinylFullDisc.value)
        assertEquals(VinylColorMode.ALBUM, TvSettings.tvVinylColorMode.value)
        assertEquals(VinylFinish.GOLD_RECORD, TvSettings.tvVinylFinish.value)
        assertFalse(TvSettings.tvPosterVisualizer.value)
        assertFalse(TvSettings.tvPosterAnimatedArtwork.value)
    }

    @Test
    fun corruptStoredEnumStringsFallBackSafely() {
        fakePrefs.edit()
            .putString("tv_player_layout", "BOGUS_SKIN")
            .putString("tv_lyrics_mode", "UNKNOWN_MODE")
            .putString("tv_vinyl_color_mode", "CUSTOM")
            .putString("tv_vinyl_finish", "NOT_A_FINISH")
            .apply()

        TvSettings.init(fakePrefs)

        assertEquals(NowPlayingLayout.DEFAULT, TvSettings.tvPlayerLayout.value)
        assertNull(TvSettings.tvLyricsMode.value)
        assertEquals(VinylColorMode.BLACK, TvSettings.tvVinylColorMode.value)
        assertEquals(VinylFinish.PLAIN, TvSettings.tvVinylFinish.value)
    }

    @Test
    fun allSixteenVinylFinishesHaveReadableLabelsAndLayoutSummaries() {
        assertEquals(16, VinylFinish.entries.size)
        val labels = VinylFinish.entries.map(::vinylFinishLabel)
        assertTrue(labels.all { it.isNotBlank() })
        assertEquals(16, labels.toSet().size)

        assertEquals("Default", tvPlayerLayoutSummary(NowPlayingLayout.DEFAULT, true))
        assertEquals("Vinyl · Full Disc", tvPlayerLayoutSummary(NowPlayingLayout.VINYL, true))
        assertEquals("Vinyl · Cropped", tvPlayerLayoutSummary(NowPlayingLayout.VINYL, false))
        assertEquals("Poster", tvPlayerLayoutSummary(NowPlayingLayout.POSTER, true))

        val appearance = tvVinylAppearance(VinylColorMode.ALBUM, VinylFinish.MARBLED)
        assertEquals(VinylColorMode.ALBUM, appearance.colorMode)
        assertEquals(VinylFinish.MARBLED, appearance.finish)
    }

    @Test
    fun tvLyricsStyleLabelsAndCyclingWorkCleanly() {
        assertEquals("Rise & Glow", tvLyricsStyleLabel(LyricsStyle.DEFAULT))
        assertEquals("Rise & Glow", tvLyricsStyleLabel(LyricsStyle.MOTION))
        assertEquals("Wave", tvLyricsStyleLabel(LyricsStyle.WAVE))
        assertEquals("Word Lift", tvLyricsStyleLabel(LyricsStyle.LIFT))
        assertEquals("Plain", tvLyricsStyleLabel(LyricsStyle.PLAIN))

        assertEquals(LyricsStyle.WAVE, nextTvLyricsStyle(LyricsStyle.DEFAULT, 1))
        assertEquals(LyricsStyle.WAVE, nextTvLyricsStyle(LyricsStyle.MOTION, 1))
        assertEquals(LyricsStyle.LIFT, nextTvLyricsStyle(LyricsStyle.WAVE, 1))
        assertEquals(LyricsStyle.PLAIN, nextTvLyricsStyle(LyricsStyle.LIFT, 1))
        assertEquals(LyricsStyle.MOTION, nextTvLyricsStyle(LyricsStyle.PLAIN, 1))
        assertEquals(LyricsStyle.PLAIN, nextTvLyricsStyle(LyricsStyle.MOTION, -1))
    }
}
