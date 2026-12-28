package com.music.bitchord.ui.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PortraitCanvasFadeTest {

    @Test
    fun appleThreeByFourClip_trimsFadeEndToHeroHeight_aboveTitleRow() {
        // 20:9 phone (1080x2400) where a 3:4 clip (1440px tall) extends below heroHeight (1180px).
        val fade = computePortraitCanvasFade(
            aspect = 0.75f,
            viewWidthPx = 1080f,
            viewHeightPx = 2400f,
            heroHeightPx = 1180f,
            heroFadeFraction = HERO_FADE_FRACTION,
            compactPortrait = false,
        )
        assertTrue(fade.trimmed)
        assertEquals(1180f, fade.fadeEndPx, 0.01f)
        assertEquals(PORTRAIT_TRIMMED_FADE_FRACTION, fade.fadeFraction, 0.0001f)
    }

    @Test
    fun tallNineBySixteenClip_keepsFullHeightAndOriginalFadePixels() {
        val fade = computePortraitCanvasFade(
            aspect = 9f / 16f,
            viewWidthPx = 1080f,
            viewHeightPx = 2400f,
            heroHeightPx = 1180f,
            heroFadeFraction = HERO_FADE_FRACTION,
            compactPortrait = false,
        )
        val expectedRawBottom = 1080f / (9f / 16f) // 1920f
        assertFalse(fade.trimmed)
        assertEquals(expectedRawBottom, fade.fadeEndPx, 0.01f)
        assertEquals(1180f * HERO_FADE_FRACTION / expectedRawBottom, fade.fadeFraction, 0.0001f)
    }

    @Test
    fun threeByFourOnTallViewport_alreadyAboveHeroHeight_staysUntrimmed() {
        val fade = computePortraitCanvasFade(
            aspect = 0.75f,
            viewWidthPx = 1080f,
            viewHeightPx = 2400f,
            heroHeightPx = 1500f,
            heroFadeFraction = HERO_FADE_FRACTION,
            compactPortrait = false,
        )
        val expectedRawBottom = 1080f / 0.75f // 1440f
        assertFalse(fade.trimmed)
        assertEquals(expectedRawBottom, fade.fadeEndPx, 0.01f)
        assertEquals(1500f * HERO_FADE_FRACTION / expectedRawBottom, fade.fadeFraction, 0.0001f)
    }

    @Test
    fun compactPortrait_usesCompactTrimmedFraction() {
        val fade = computePortraitCanvasFade(
            aspect = 0.75f,
            viewWidthPx = 720f,
            viewHeightPx = 1280f,
            heroHeightPx = 560f,
            heroFadeFraction = COMPACT_HERO_FADE_FRACTION,
            compactPortrait = true,
        )
        assertTrue(fade.trimmed)
        assertEquals(560f, fade.fadeEndPx, 0.01f)
        assertEquals(COMPACT_PORTRAIT_TRIMMED_FADE_FRACTION, fade.fadeFraction, 0.0001f)
    }

    @Test
    fun squareLandscapeOrUnmeasured_returnsZeroFade() {
        val square = computePortraitCanvasFade(1f, 1080f, 2400f, 1180f, HERO_FADE_FRACTION)
        val landscape = computePortraitCanvasFade(16f / 9f, 1080f, 2400f, 1180f, HERO_FADE_FRACTION)
        val unmeasured = computePortraitCanvasFade(0.75f, 0f, 2400f, 1180f, HERO_FADE_FRACTION)
        assertEquals(0f, square.fadeEndPx, 0.001f)
        assertEquals(0f, landscape.fadeEndPx, 0.001f)
        assertEquals(0f, unmeasured.fadeEndPx, 0.001f)
    }
}
