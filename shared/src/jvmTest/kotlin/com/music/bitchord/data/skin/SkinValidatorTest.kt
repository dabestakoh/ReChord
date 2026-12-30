package com.music.bitchord.data.skin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SkinValidatorTest {
    private val base = SkinSpec(id = "test.skin", name = "Test", dark = SkinPalette(background = "#0B1020"))

    private fun failure(spec: SkinSpec) = assertFailsWith<SkinException> { SkinValidator.validate(spec) }

    @Test
    fun `ids that could leave the skins folder are refused`() {
        listOf("", "ab", "..", ".hidden", "a/b", "a\\b", "Upper", "a b", "x".repeat(81)).forEach {
            assertEquals(SkinProblem.BAD_ID, failure(base.copy(id = it)).problem, it)
        }
        listOf("abc", "com.example.midnight-2", "a_b").forEach { SkinValidator.validate(base.copy(id = it)) }
    }

    @Test
    fun `needs at least one palette and a format it knows`() {
        assertEquals(SkinProblem.NO_COLORS, failure(base.copy(dark = null)).problem)
        assertEquals(SkinProblem.TOO_NEW, failure(base.copy(format = SKIN_FORMAT + 1)).problem)
    }

    @Test
    fun `a colour that does not parse is named`() {
        listOf("red", "#FFF", "#80FFFFFF", "#GG0000", "#-12345").forEach {
            val error = failure(base.copy(dark = SkinPalette(primary = it)))
            assertEquals(SkinProblem.BAD_COLOR, error.problem, it)
            assertEquals("dark.primary", error.detail)
        }
        assertEquals("player.vinyl.color", failure(base.copy(player = SkinPlayer(vinyl = SkinVinyl(color = "x")))).detail)
    }

    @Test
    fun `palettes must match their mode`() {
        assertEquals(SkinProblem.WRONG_MODE, failure(base.copy(dark = SkinPalette(background = "#FFFFFF", onBackground = "#000000"))).problem)
        assertEquals(SkinProblem.WRONG_MODE, failure(base.copy(light = SkinPalette(surface = "#101010"))).problem)
    }

    @Test
    fun `unreadable text is refused`() {
        assertEquals("dark.onBackground", failure(base.copy(dark = SkinPalette(background = "#202020", onBackground = "#404040"))).detail)
        assertEquals("dark.primary", failure(base.copy(dark = SkinPalette(primary = "#111111"))).detail)
        assertEquals("dark.menu", failure(base.copy(dark = SkinPalette(menu = "#EEEEEE"))).detail)
        // Dark text on a mid grey reads there, but AMOLED would put it on black.
        assertEquals("dark.onBackground", failure(base.copy(dark = SkinPalette(background = "#A0A0A0", onBackground = "#000000"))).detail)
    }

    @Test
    fun `numbers are brought into range`() {
        val spec = SkinValidator.validate(
            base.copy(corners = 9f, background = SkinBackground("bg.webp", dim = 2f, blur = Float.NaN), name = "  "),
        )
        assertEquals(2f, spec.corners)
        assertEquals(0.9f, spec.background?.dim)
        assertEquals(0f, spec.background?.blur)
        assertEquals("test.skin", spec.name)
    }

    @Test
    fun `a palette naming nothing still resolves to something readable`() {
        listOf(true, false).forEach { dark ->
            val palette = SkinPalette()
            SkinValidator.validate(if (dark) base.copy(dark = palette) else base.copy(dark = null, light = palette))
            // White or black as an accent would hide the thumb or the look of "on", so those keep the green in dark.
            if (dark) assertNull(resolveSkinColors(palette, dark = true).switchOn)
        }
    }
}
