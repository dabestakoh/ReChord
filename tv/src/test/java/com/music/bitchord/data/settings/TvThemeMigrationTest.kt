package com.music.bitchord.data.settings

import com.music.bitchord.ui.tv.personalization.AppThemeOption
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class TvThemeMigrationTest {

    private lateinit var fakePrefs: FakeSharedPreferences

    @Before
    fun setUp() {
        fakePrefs = FakeSharedPreferences()
    }

    @Test
    fun legacyMidnightAndUnknownIdsMigrateToDynamicArtwork() {
        assertEquals(AppThemeOption.DYNAMIC_ARTWORK, AppThemeOption.fromId("midnight"))
        assertEquals(AppThemeOption.DYNAMIC_ARTWORK, AppThemeOption.fromId("MIDNIGHT"))
        assertEquals(AppThemeOption.DYNAMIC_ARTWORK, AppThemeOption.fromId(null))
        assertEquals(AppThemeOption.DYNAMIC_ARTWORK, AppThemeOption.fromId("unknown_theme"))
        assertEquals(AppThemeOption.PURE_BLACK, AppThemeOption.fromId("pure_black"))
        assertEquals(AppThemeOption.PURE_BLACK, AppThemeOption.fromId("oled"))
        assertEquals(AppThemeOption.PURE_BLACK, AppThemeOption.fromId("pure_black_oled"))
    }

    @Test
    fun initMigratesLegacyMidnightWithoutLosingOtherPreferences() {
        fakePrefs.edit()
            .putString("tv_theme", "midnight")
            .putFloat("tv_ui_scale", 1.2f)
            .putString("tv_refresh_rate", "60HZ")
            .putString("tv_nickname", "LivingRoom")
            .apply()

        TvSettings.init(fakePrefs)

        assertEquals(AppThemeOption.DYNAMIC_ARTWORK.id, TvSettings.tvTheme.value)
        assertEquals(AppThemeOption.DYNAMIC_ARTWORK.id, fakePrefs.getString("tv_theme", null))
        assertEquals(1.2f, TvSettings.tvUiScale.value, 0.001f)
        assertEquals("60HZ", TvSettings.tvRefreshRate.value)
        assertEquals("LivingRoom", TvSettings.tvNickname.value)
    }

    @Test
    fun appThemePlayerStylePersistsAndUnknownValueFallsBackToDefault() {
        TvSettings.init(fakePrefs)
        assertEquals(TvPlayerStyle.DEFAULT, TvSettings.tvPlayerStyle.value)

        TvSettings.setTvPlayerStyle(TvPlayerStyle.APP_THEME)
        assertEquals(TvPlayerStyle.APP_THEME, TvSettings.tvPlayerStyle.value)
        assertEquals("APP_THEME", fakePrefs.getString("tv_player_style", null))

        // Re-initializing reloads APP_THEME cleanly.
        TvSettings.init(fakePrefs)
        assertEquals(TvPlayerStyle.APP_THEME, TvSettings.tvPlayerStyle.value)

        // Unknown stored style falls back safely to DEFAULT.
        fakePrefs.edit().putString("tv_player_style", "NON_EXISTENT").apply()
        TvSettings.init(fakePrefs)
        assertEquals(TvPlayerStyle.DEFAULT, TvSettings.tvPlayerStyle.value)
    }
}
