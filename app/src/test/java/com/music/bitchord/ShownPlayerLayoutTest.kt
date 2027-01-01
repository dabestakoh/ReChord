package com.music.bitchord

import androidx.compose.runtime.Composable
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.extensionLayoutThemes
import com.music.bitchord.data.settings.nowPlayingExtensionLayout
import com.music.bitchord.data.settings.setExtensionLayoutTheme
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.data.settings.keptExtensionLayout
import com.music.bitchord.data.settings.readExtensionLayoutHideVolume
import com.music.bitchord.data.settings.readExtensionLayoutThemes
import com.music.bitchord.data.settings.resolveShownEntry
import com.music.bitchord.data.settings.writeExtensionLayoutValues
import com.music.bitchord.extension.layoutName
import com.music.bitchord.extension.sampleSize
import com.music.bitchord.ui.extension.ExtensionLayouts
import com.rechord.extension.PlayerLayout
import com.rechord.extension.PlayerLayoutScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ShownPlayerLayoutTest {
    private val field = AppSettings::class.java.getDeclaredField("prefs").apply { isAccessible = true }
    private val previousPrefs = runCatching { field.get(AppSettings) }.getOrNull()
    private val previousLayout = AppSettings.nowPlayingLayout.value
    private val previousExtension = AppSettings.nowPlayingExtensionLayout.value
    private val previousThemes = AppSettings.extensionLayoutThemes.value
    private val prefs = MemoryPrefs()

    @Before fun setUp() {
        field.set(AppSettings, prefs)
        AppSettings.nowPlayingLayout.value = NowPlayingLayout.VINYL
        AppSettings.nowPlayingExtensionLayout.value = null
        AppSettings.extensionLayoutThemes.value = emptyMap()
    }

    @After fun tearDown() {
        if (previousPrefs != null) field.set(AppSettings, previousPrefs)
        AppSettings.nowPlayingLayout.value = previousLayout
        AppSettings.nowPlayingExtensionLayout.value = previousExtension
        AppSettings.extensionLayoutThemes.value = previousThemes
    }

    private object Empty : PlayerLayout {
        override val id = "empty"
        override val name = "Empty"

        @Composable
        override fun Stage(player: PlayerLayoutScope) = Unit
    }

    private fun entry(key: String, replaces: NowPlayingLayout? = null) = ExtensionLayouts.Entry(
        key = key, name = key, seeksOnStage = false, layout = Empty,
        preview = { _, _ -> null }, onShowing = {}, replaces = replaces,
    )

    @Test fun `an extension's layout is shown only while it is there`() {
        fun shown(chosen: String?, vararg there: String) =
            resolveShownEntry(NowPlayingLayout.VINYL, chosen, there.associateWith { entry(it) }, emptyList())?.key
        assertNull(shown(null, "a.b/one"))
        assertEquals("a.b/one", shown("a.b/one", "a.b/one"))
        assertNull(shown("a.b/one"))
        assertNull(shown("a.b/one", "a.b/two"))
    }

    @Test fun `a built-in layout is replaced unless an extension's is chosen over it`() {
        val picked = entry("a.b/picked")
        val instead = entry("a.b/instead", replaces = NowPlayingLayout.VINYL)
        fun shown(builtIn: NowPlayingLayout, chosen: String?, there: Map<String, ExtensionLayouts.Entry>) =
            resolveShownEntry(builtIn, chosen, there, listOf(instead))
        assertSame(instead, shown(NowPlayingLayout.VINYL, null, emptyMap()))
        assertNull(shown(NowPlayingLayout.POSTER, null, emptyMap()))
        assertSame(picked, shown(NowPlayingLayout.VINYL, picked.key, mapOf(picked.key to picked)))
        // The chosen one is missing, so what is under it shows, replaced or not.
        assertSame(instead, shown(NowPlayingLayout.VINYL, picked.key, emptyMap()))
    }

    @Test fun `replacing a layout changes nothing that is saved`() {
        val added = ExtensionLayouts.add(entry("a.b/instead", replaces = NowPlayingLayout.VINYL))
        try {
            assertEquals(NowPlayingLayout.VINYL, AppSettings.nowPlayingLayout.value)
            assertNull(AppSettings.nowPlayingExtensionLayout.value)
            assertFalse(prefs.contains(KEY))
            assertFalse(prefs.contains("now_playing_layout"))
        } finally {
            added.close()
        }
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

    @Test fun `each extension's layout keeps its own theme and volume choice`() {
        AppSettings.setExtensionLayoutTheme("a.b/one", PlayerTheme.SOLID)
        AppSettings.setExtensionLayoutTheme("a.b/two", PlayerTheme.LEGACY)
        val themes = readExtensionLayoutThemes(prefs.getString("extension_layout_themes", null))
        assertEquals(mapOf("a.b/one" to PlayerTheme.SOLID, "a.b/two" to PlayerTheme.LEGACY), themes)
        assertEquals(themes, AppSettings.extensionLayoutThemes.value)
        assertEquals(PlayerTheme.SOLID, entry("a.b/one").playerTheme(themes, PlayerTheme.SIMPLE))
        assertEquals(PlayerTheme.LEGACY, entry("a.b/two").playerTheme(themes, PlayerTheme.SIMPLE))
        assertEquals(PlayerTheme.DEFAULT, entry("a.b/new").playerTheme(themes, PlayerTheme.SIMPLE))

        val hidden = mapOf("a.b/one" to true, "a.b/two" to false)
        assertEquals(hidden, readExtensionLayoutHideVolume(writeExtensionLayoutValues(hidden)))
        assertTrue(entry("a.b/one").hidesVolumeBar(hidden, usual = false))
        assertFalse(entry("a.b/two").hidesVolumeBar(hidden, usual = true))
        // Until it is set, as for Default.
        assertTrue(entry("a.b/new").hidesVolumeBar(hidden, usual = true))
    }

    @Test fun `a layout in place of a built-in one has that one's theme and volume choice`() {
        val instead = entry("a.b/one", replaces = NowPlayingLayout.VINYL)
        assertEquals(PlayerTheme.SIMPLE, instead.playerTheme(mapOf("a.b/one" to PlayerTheme.SOLID), PlayerTheme.SIMPLE))
        assertFalse(instead.hidesVolumeBar(mapOf("a.b/one" to true), usual = false))
    }

    @Test fun `what can't be read of the extensions' settings is left out`() {
        assertEquals(
            mapOf("a.b/one" to PlayerTheme.SOLID),
            readExtensionLayoutThemes("""{"a.b/one":"SOLID","a.b/two":"NEON","no key":"SOLID"}"""),
        )
        assertEquals(mapOf("a.b/two" to false), readExtensionLayoutHideVolume("""{"a.b/one":"maybe","a.b/two":"false"}"""))
        for (raw in listOf(null, "", "{", "[]")) assertEquals(emptyMap<String, PlayerTheme>(), readExtensionLayoutThemes(raw))
        assertNull(writeExtensionLayoutValues(emptyMap()))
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
