package com.music.bitchord.ui.tv.theme

import com.music.bitchord.data.settings.AccentStyle
import com.music.bitchord.data.settings.AppFont
import com.music.bitchord.data.settings.computeAccessibleAccentArgb
import com.music.bitchord.ui.tv.personalization.AppThemeOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvGraphicsBudgetTest {

    @Test
    fun capableTvAllowsAllBudgetedEffects() {
        val budget = computeTvGraphicsBudget(
            apiLevel = 31,
            isLowRamDevice = false,
            reduceDynamicBlur = false,
            reduceAnimation = false,
        )
        assertTrue(budget.allowSingleLayerBlur)
        assertTrue(budget.allowAmbientDrift)
        assertTrue(budget.allowLyricsBlur)
    }

    @Test
    fun preApi31DisablesBlurAndLyricsBlurButKeepsDrift() {
        for (api in listOf(26, 28, 30)) {
            val budget = computeTvGraphicsBudget(
                apiLevel = api,
                isLowRamDevice = false,
                reduceDynamicBlur = false,
                reduceAnimation = false,
            )
            assertFalse("API $api must disable single-layer blur", budget.allowSingleLayerBlur)
            assertFalse("API $api must disable lyrics blur", budget.allowLyricsBlur)
            assertTrue("API $api keeps ambient drift when RAM allows", budget.allowAmbientDrift)
        }
    }

    @Test
    fun lowRamTvDisablesAllOptionalEffectsEvenOnNewApi() {
        val budget = computeTvGraphicsBudget(
            apiLevel = 34,
            isLowRamDevice = true,
            reduceDynamicBlur = false,
            reduceAnimation = false,
        )
        assertFalse(budget.allowSingleLayerBlur)
        assertFalse(budget.allowAmbientDrift)
        assertFalse(budget.allowLyricsBlur)
    }

    @Test
    fun reduceDynamicBlurOnlyDisablesBlurFlags() {
        val budget = computeTvGraphicsBudget(
            apiLevel = 34,
            isLowRamDevice = false,
            reduceDynamicBlur = true,
            reduceAnimation = false,
        )
        assertFalse(budget.allowSingleLayerBlur)
        assertFalse(budget.allowLyricsBlur)
        assertTrue(budget.allowAmbientDrift)
    }

    @Test
    fun reduceAnimationOnlyDisablesDriftFlag() {
        val budget = computeTvGraphicsBudget(
            apiLevel = 34,
            isLowRamDevice = false,
            reduceDynamicBlur = false,
            reduceAnimation = true,
        )
        assertTrue(budget.allowSingleLayerBlur)
        assertTrue(budget.allowLyricsBlur)
        assertFalse(budget.allowAmbientDrift)
    }

    @Test
    fun allAccentStylesBuildValidDarkAndOledPalettesAndFontsResolve() {
        for (style in AccentStyle.entries) {
            val expectedAccent = computeAccessibleAccentArgb(style = style, darkTheme = true, artworkSeedArgb = null)
            val darkPalette = buildTvColorPalette(AppThemeOption.DYNAMIC_ARTWORK, style, null)
            val oledPalette = buildTvColorPalette(AppThemeOption.PURE_BLACK, style, null)
            assertEquals(expectedAccent, darkPalette.accentRed.value.shr(32).toInt())
            assertEquals(0xFF000000.toInt(), oledPalette.background.value.shr(32).toInt())
            assertFalse(oledPalette.tintsCanvas)
        }
        assertEquals(TvSFProDisplay, resolveTvFontFamily(AppFont.DEFAULT))
        assertEquals(TvSFProDisplay, resolveTvFontFamily(AppFont.LEGACY))
        assertNotNull(resolveTvFontFamily(AppFont.SIGLO))
    }
}
