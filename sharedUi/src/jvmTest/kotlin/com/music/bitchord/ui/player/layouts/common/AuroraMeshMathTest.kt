package com.music.bitchord.ui.player.layouts.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.DefaultShadowColor
import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.ui.effects.resolveColoredShadowColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AuroraMeshMathTest {

    @Test
    fun `aurora frame rate clamps to 30fps max while honoring lower caps`() {
        assertEquals(AURORA_MAX_FPS, auroraEffectiveFps(0))
        assertEquals(AURORA_MAX_FPS, auroraEffectiveFps(120))
        assertEquals(AURORA_MAX_FPS, auroraEffectiveFps(60))
        assertEquals(30, auroraEffectiveFps(30))
        assertEquals(24, auroraEffectiveFps(24))
    }

    @Test
    fun `aurora bass bloom stays strictly within 0 to max bound and decays to zero when disabled`() {
        var bloom = 0f
        repeat(60) {
            bloom = auroraBassBloom(rawBass = 1.5f, currentBloom = bloom, dtSeconds = 0.033f, bassReactive = true)
            assertTrue("Bloom $bloom out of bounds", bloom in 0f..AURORA_MAX_BASS_BLOOM)
        }
        assertTrue("Expected bloom near max on peak bass", bloom > AURORA_MAX_BASS_BLOOM * 0.9f)

        repeat(120) {
            bloom = auroraBassBloom(rawBass = 1f, currentBloom = bloom, dtSeconds = 0.033f, bassReactive = false)
        }
        assertEquals(0f, bloom, 0f)
    }

    @Test
    fun `aurora bass bloom handles non-finite and unheard inputs safely`() {
        val nanBloom = auroraBassBloom(Float.NaN, Float.NaN, Float.NaN, bassReactive = true)
        assertTrue(nanBloom.isFinite() && nanBloom in 0f..AURORA_MAX_BASS_BLOOM)
        val unheard = auroraBassBloom(-1f, 0.08f, 0.033f, bassReactive = true)
        assertTrue("Unheard bass should decay bloom", unheard < 0.08f && unheard >= 0f)
    }

    @Test
    fun `aurora blob orbit is deterministic, distinct per slot, and responsive to phase and bloom`() {
        val a0 = computeAuroraBlob(0, phaseRadians = 0f, bassBloom = 0f)
        val a1 = computeAuroraBlob(1, phaseRadians = 0f, bassBloom = 0f)
        val b0 = computeAuroraBlob(0, phaseRadians = 1.2f, bassBloom = 0f)
        val bloomed = computeAuroraBlob(0, phaseRadians = 1.2f, bassBloom = AURORA_MAX_BASS_BLOOM)

        assertNotEquals(a0.centerXFraction, a1.centerXFraction, 0.01f)
        assertNotEquals(a0.centerXFraction, b0.centerXFraction, 0.001f)
        assertTrue("Expected boosted Aura base alpha >= 0.55f, got ${b0.alpha}", b0.alpha >= 0.55f)
        assertTrue("Expected bloomed alpha <= 0.74f, got ${bloomed.alpha}", bloomed.alpha <= 0.74f)
        assertTrue(bloomed.radiusFraction > b0.radiusFraction)
        assertTrue(bloomed.alpha > b0.alpha)
        assertTrue(computeAuroraBlob(-1, Float.NaN, Float.POSITIVE_INFINITY).centerXFraction.isFinite())
    }

    @Test
    fun `tuneAuroraPalette always produces 4 dark-friendly colors even from empty input`() {
        val fallback = tuneAuroraPalette(emptyList())
        assertEquals(4, fallback.size)
        val expanded = tuneAuroraPalette(listOf(Color(0xFF8B5CF6)))
        assertEquals(4, expanded.size)
        val twoColor = tuneAuroraPalette(listOf(Color(0xFF8B5CF6), Color(0xFFF43F5E)))
        assertEquals(4, twoColor.size)
        expanded.forEach { color ->
            assertEquals(1f, color.alpha, 0.01f)
        }
    }

    @Test
    fun `resolveThemeBackdropKind keeps Blend on artwork mesh and routes Aura to aurora when enabled`() {
        assertEquals(
            ThemeBackdropKind.SOLID,
            resolveThemeBackdropKind(PlayerTheme.SOLID, auroraEnabled = true, reduceAnimation = false),
        )
        assertEquals(
            ThemeBackdropKind.BLEND_MESH,
            resolveThemeBackdropKind(PlayerTheme.DEFAULT, auroraEnabled = true, reduceAnimation = false),
        )
        assertEquals(
            ThemeBackdropKind.AURORA,
            resolveThemeBackdropKind(PlayerTheme.LEGACY, auroraEnabled = true, reduceAnimation = false),
        )
        assertEquals(
            ThemeBackdropKind.LEGACY_MESH,
            resolveThemeBackdropKind(PlayerTheme.LEGACY, auroraEnabled = false, reduceAnimation = false),
        )
        assertEquals(
            ThemeBackdropKind.LEGACY_MESH,
            resolveThemeBackdropKind(PlayerTheme.LEGACY, auroraEnabled = true, reduceAnimation = true),
        )
        assertEquals(
            ThemeBackdropKind.BLUR,
            resolveThemeBackdropKind(PlayerTheme.SIMPLE, auroraEnabled = true, reduceAnimation = false),
        )
        assertEquals(
            ThemeBackdropKind.APP_THEME,
            resolveThemeBackdropKind(PlayerTheme.APP_THEME, auroraEnabled = true, reduceAnimation = false),
        )
        assertEquals(
            ThemeBackdropKind.APP_THEME,
            resolveThemeBackdropKind(PlayerTheme.APP_THEME, auroraEnabled = false, reduceAnimation = true),
        )
    }

    @Test
    fun `tuneAuroraPalette keeps neutral black, gray, and white covers strictly neutral`() {
        val neutrals = listOf(Color.Black, Color(0xFF808080), Color.White, Color(0xFFFFFDFB))
        val tuned = tuneAuroraPalette(neutrals)
        assertEquals(4, tuned.size)
        tuned.forEach { color ->
            val chroma = maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue)
            assertTrue("Neutral cover should not gain color cast (chroma=$chroma)", chroma < 0.01f)
        }
    }

    @Test
    fun `colored shadow tint preserves vivid accents and falls back to default for neutral or pale near-white`() {
        val vivid = resolveColoredShadowColor(Color(0xFF8B5CF6), enabled = true)
        assertNotEquals(DefaultShadowColor, vivid)
        assertEquals(1f, vivid.alpha, 0.01f)

        assertEquals(DefaultShadowColor, resolveColoredShadowColor(Color(0xFF8B5CF6), enabled = false))
        assertEquals(DefaultShadowColor, resolveColoredShadowColor(Color.Unspecified, enabled = true))
        assertEquals(DefaultShadowColor, resolveColoredShadowColor(Color.White, enabled = true))
        assertEquals(DefaultShadowColor, resolveColoredShadowColor(Color(0xFFFFFDFB), enabled = true))
        assertEquals(DefaultShadowColor, resolveColoredShadowColor(Color(0xFF808080), enabled = true))
    }
}
