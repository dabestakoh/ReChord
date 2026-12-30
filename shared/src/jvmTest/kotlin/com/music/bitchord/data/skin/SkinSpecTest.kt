package com.music.bitchord.data.skin

import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.data.settings.LyricsStyle
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.VinylAppearance
import com.music.bitchord.data.settings.VinylColorMode
import com.music.bitchord.data.settings.VinylFinish
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SkinSpecTest {

    @Test
    fun `reads a full skin and ignores what it does not know`() {
        val spec = SkinPackage.parseSpec(
            """
            {"format":1,"id":"a.b.c","name":"N","author":"A","version":"1.0","future":{"x":1},
             "dark":{"background":"#0B1020","primary":"#7AA2FF","sparkle":"#FFFFFF"},"corners":1.4,
             "font":{"regular":"font/R.ttf","bold":"font/B.ttf"},
             "background":{"image":"bg.webp","dim":0.45,"blur":12},
             "player":{"layout":"HOLOGRAM","lyricsStyle":"WAVE","vinyl":{"colorMode":"CUSTOM","finish":"NEW","color":"#112233"}}}
            """.trimIndent().toByteArray(),
        )
        assertEquals(listOf("font/R.ttf", "font/B.ttf", "bg.webp"), spec.files)
        assertEquals(mapOf(400 to "font/R.ttf", 700 to "font/B.ttf"), spec.font?.files)
        val look = spec.player!!.toLook()
        assertNull(look.layout)
        assertNull(look.liquidGlass)
        assertEquals(LyricsStyle.WAVE, look.lyricsStyle)
        assertEquals(VinylAppearance(VinylColorMode.CUSTOM, VinylFinish.PLAIN, 0xFF112233.toInt()), look.vinyl)
    }

    @Test
    fun `taking a skin off puts back only what it still holds`() {
        val restore = SkinRestore(
            before = PlayerLook(layout = NowPlayingLayout.DEFAULT, lyricsStyle = LyricsStyle.MOTION, liquidGlass = false),
            written = PlayerLook(layout = NowPlayingLayout.VINYL, lyricsStyle = LyricsStyle.WAVE),
        )
        // The user moved the layout on to the tape deck themselves; the lyrics are still the skin's.
        val now = PlayerLook(layout = NowPlayingLayout.TAPE_DECK, lyricsStyle = LyricsStyle.WAVE, liquidGlass = true)
        assertEquals(PlayerLook(lyricsStyle = LyricsStyle.MOTION), restore.undo(now))
    }

    @Test
    fun `a player background goes to the layout the skin picks, or to every one`() {
        val picked = SkinPlayer(layout = "VINYL", theme = "SIMPLE").toLook()
        assertEquals(mapOf(NowPlayingLayout.VINYL to PlayerTheme.SIMPLE), picked.themes)
        assertEquals(NowPlayingLayout.entries.toSet(), SkinPlayer(theme = "SIMPLE").toLook().themes.keys)
        assertEquals(PlayerTheme.DEFAULT, SkinPlayer(theme = "SOLID").toLook().themes[NowPlayingLayout.DEFAULT])

        val before = NowPlayingLayout.entries.associateWith { PlayerTheme.SOLID }
        val restore = SkinRestore(before = PlayerLook(themes = before), written = picked)
        assertEquals(mapOf(NowPlayingLayout.VINYL to PlayerTheme.SOLID), restore.undo(PlayerLook(themes = before + picked.themes)).themes)
        assertEquals(emptyMap(), restore.undo(PlayerLook(themes = before + (NowPlayingLayout.VINYL to PlayerTheme.LEGACY))).themes)
    }

    @Test
    fun `the default lyrics style is stored under the name it reads back as`() {
        assertEquals(LyricsStyle.MOTION, SkinPlayer(lyricsStyle = "DEFAULT").toLook().lyricsStyle)
    }

    @Test
    fun `the saved settings survive being stored`() {
        val restore = SkinRestore(before = PlayerLook(themes = mapOf(NowPlayingLayout.POSTER to PlayerTheme.SOLID), vinyl = VinylAppearance(secondaryColor = 7)), written = PlayerLook(liquidGlass = true))
        assertEquals(restore, Json.decodeFromString<SkinRestore>(Json.encodeToString(restore)))
    }
}
