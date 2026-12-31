package com.music.bitchord

import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.keptExtensionLayout
import com.music.bitchord.data.settings.resolveShownLayout
import com.music.bitchord.extension.layoutName
import com.music.bitchord.extension.sampleSize
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class ShownPlayerLayoutTest {
    private val field = AppSettings::class.java.getDeclaredField("prefs").apply { isAccessible = true }
    private val previousPrefs = runCatching { field.get(AppSettings) }.getOrNull()
    private val previousLayout = AppSettings.nowPlayingLayout.value
    private val previousExtension = AppSettings.nowPlayingExtensionLayout.value
    private val prefs = MemoryPrefs()

    @Before fun setUp() {
        field.set(AppSettings, prefs)
        AppSettings.nowPlayingLayout.value = NowPlayingLayout.VINYL
        AppSettings.nowPlayingExtensionLayout.value = null
    }

    @After fun tearDown() {
        if (previousPrefs != null) field.set(AppSettings, previousPrefs)
        AppSettings.nowPlayingLayout.value = previousLayout
        AppSettings.nowPlayingExtensionLayout.value = previousExtension
    }

    @Test fun `an extension's layout is shown only while it is there`() {
        fun shown(chosen: String?, vararg there: String) =
            resolveShownLayout(NowPlayingLayout.VINYL, chosen, there.toSet())
        assertEquals(NowPlayingLayout.VINYL, shown(null, "a.b/one"))
        assertEquals(NowPlayingLayout.EXTENSION, shown("a.b/one", "a.b/one"))
        assertEquals(NowPlayingLayout.VINYL, shown("a.b/one"))
        assertEquals(NowPlayingLayout.VINYL, shown("a.b/one", "a.b/two"))
    }

    @Test fun `choosing an extension's layout keeps the built-in one under it`() {
        AppSettings.setNowPlayingExtensionLayout("a.b/one")
        assertEquals("a.b/one", AppSettings.nowPlayingExtensionLayout.value)
        assertEquals("a.b/one", prefs.getString(KEY, null))
        assertEquals(NowPlayingLayout.VINYL, AppSettings.nowPlayingLayout.value)
        assertFalse(prefs.contains("now_playing_layout"))
    }

    @Test fun `choosing the built-in layout already under it leaves the extension's`() {
        AppSettings.setNowPlayingExtensionLayout("a.b/one")
        AppSettings.setNowPlayingLayout(NowPlayingLayout.VINYL)
        assertNull(AppSettings.nowPlayingExtensionLayout.value)
        assertNull(prefs.getString(KEY, null))
        assertEquals("VINYL", prefs.getString("now_playing_layout", null))
    }

    @Test fun `a preview is read at about the size it is shown`() {
        assertEquals(1, sampleSize(longerSide = 800, maxPx = 1_200))
        assertEquals(1, sampleSize(longerSide = 2_399, maxPx = 1_200))
        assertEquals(2, sampleSize(longerSide = 2_400, maxPx = 1_200))
        assertEquals(8, sampleSize(longerSide = 12_000, maxPx = 1_200))
    }

    @Test fun `applying the layout shown for a missing one keeps the choice`() {
        val vinyl = NowPlayingLayout.VINYL
        assertEquals(KEY, keptExtensionLayout(vinyl, vinyl, KEY, emptySet()))
        // Another layout is a choice, and so is the built-in one over an extension's that is there.
        assertNull(keptExtensionLayout(NowPlayingLayout.POSTER, vinyl, KEY, emptySet()))
        assertNull(keptExtensionLayout(vinyl, vinyl, KEY, setOf(KEY)))
        assertNull(keptExtensionLayout(vinyl, vinyl, null, emptySet()))
    }

    @Test fun `a long name is shortened for its tab`() {
        assertEquals("Ring", layoutName(" Ring "))
        assertEquals("A".repeat(24), layoutName("A".repeat(24)))
        assertEquals("A layout with a very lo…", layoutName("A layout with a very long name"))
        assertEquals("A".repeat(22) + "…", layoutName("A".repeat(22) + "\uD83C\uDFB5 long"))
    }

    private companion object {
        const val KEY = "now_playing_extension_layout"
    }
}
