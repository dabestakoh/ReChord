package com.music.bitchord.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccentStyleContrastTest {

    private val darkSurfaces = listOf(
        ReChordBrandColors.OBSIDIAN_BG,
        ReChordBrandColors.OBSIDIAN_SURFACE,
        ReChordBrandColors.OBSIDIAN_CONTAINER,
        ReChordBrandColors.OBSIDIAN_CONTAINER_HIGH,
        ReChordBrandColors.OBSIDIAN_CONTAINER_HIGHEST,
        0xFF000000.toInt(), // AMOLED pure black
    )

    private val lightSurfaces = listOf(
        ReChordBrandColors.LIGHT_BG,
        ReChordBrandColors.LIGHT_SURFACE,
        ReChordBrandColors.LIGHT_CONTAINER_LOW,
        ReChordBrandColors.LIGHT_CONTAINER,
        ReChordBrandColors.LIGHT_CONTAINER_HIGH,
        ReChordBrandColors.LIGHT_CONTAINER_HIGHEST,
        0xFFFFFFFF.toInt(),
    )

    private val extremeArtworkSeeds = listOf(
        0xFF000000.toInt(), // pure black cover
        0xFFFFFFFF.toInt(), // pure white cover
        0xFFFFFDF8.toInt(), // near-white cover (high HSL S, near-zero chroma)
        0xFF0A0505.toInt(), // near-black cover (high HSL S, near-zero chroma)
        0xFFFFFF00.toInt(), // neon yellow
        0xFF0000AA.toInt(), // deep navy
        0xFF880000.toInt(), // dark crimson
        0xFF22CC88.toInt(), // bright mint
        0xFF777777.toInt(), // neutral grey
    )

    @Test
    fun brandTextSurfacesExceedWcagAaaContrast() {
        assertTrue(
            "Obsidian dark ink contrast",
            contrastRatioArgb(ReChordBrandColors.OBSIDIAN_ON_SURFACE, ReChordBrandColors.OBSIDIAN_BG) >= 15.0,
        )
        assertTrue(
            "Obsidian dark secondary ink contrast",
            contrastRatioArgb(ReChordBrandColors.OBSIDIAN_ON_SURFACE_VARIANT, ReChordBrandColors.OBSIDIAN_SURFACE) >= 7.0,
        )
        assertTrue(
            "Alabaster light ink contrast",
            contrastRatioArgb(ReChordBrandColors.LIGHT_ON_SURFACE, ReChordBrandColors.LIGHT_BG) >= 15.0,
        )
        assertTrue(
            "Alabaster light secondary ink contrast",
            contrastRatioArgb(ReChordBrandColors.LIGHT_ON_SURFACE_VARIANT, ReChordBrandColors.LIGHT_BG) >= 5.5,
        )
    }

    @Test
    fun everyPresetMeetsWcagAaContrastOnDarkAmoledAndLight() {
        for (style in AccentStyle.entries) {
            val darkAccent = computeAccessibleAccentArgb(style, darkTheme = true)
            for (surface in darkSurfaces) {
                val ratio = contrastRatioArgb(darkAccent, surface)
                assertTrue("$style dark accent contrast $ratio < 4.5 on ${surface.toUInt().toString(16)}", ratio >= 4.5)
            }
            val lightAccent = computeAccessibleAccentArgb(style, darkTheme = false)
            for (surface in lightSurfaces) {
                val ratio = contrastRatioArgb(lightAccent, surface)
                assertTrue("$style light accent contrast $ratio < 4.5 on ${surface.toUInt().toString(16)}", ratio >= 4.5)
            }
        }
    }

    @Test
    fun dynamicAccentClampsExtremeArtworkSeedsToWcagAa() {
        for (seed in extremeArtworkSeeds) {
            val darkAccent = computeAccessibleAccentArgb(AccentStyle.DYNAMIC, darkTheme = true, artworkSeedArgb = seed)
            for (surface in darkSurfaces) {
                val ratio = contrastRatioArgb(darkAccent, surface)
                assertTrue("Dynamic dark seed ${seed.toUInt().toString(16)} ratio $ratio < 4.5", ratio >= 4.5)
            }
            val lightAccent = computeAccessibleAccentArgb(AccentStyle.DYNAMIC, darkTheme = false, artworkSeedArgb = seed)
            for (surface in lightSurfaces) {
                val ratio = contrastRatioArgb(lightAccent, surface)
                assertTrue("Dynamic light seed ${seed.toUInt().toString(16)} ratio $ratio < 4.5", ratio >= 4.5)
            }
        }
    }

    @Test
    fun onAccentForegroundAlwaysMeetsWcagAa() {
        for (style in AccentStyle.entries) {
            for (dark in listOf(true, false)) {
                val accent = computeAccessibleAccentArgb(style, darkTheme = dark)
                val fg = computeOnAccentArgb(accent)
                val ratio = contrastRatioArgb(fg, accent)
                assertTrue("$style dark=$dark onAccent ratio $ratio < 4.5", ratio >= 4.5)
            }
        }
    }

    @Test
    fun dynamicWithoutArtworkFallsBackToReChordDefault() {
        val fallbackDark = computeAccessibleAccentArgb(
            AccentStyle.DYNAMIC,
            darkTheme = true,
            artworkSeedArgb = null,
        )
        assertEquals(ReChordBrandColors.ACCENT_DARK, fallbackDark)
        assertEquals(
            computeAccentGradientArgbs(AccentStyle.RECHORD, darkTheme = true),
            computeAccentGradientArgbs(AccentStyle.DYNAMIC, darkTheme = true, artworkSeedArgb = null),
        )
        assertEquals(AccentStyle.RECHORD, AccentStyle.fromStored(null))
        assertEquals(AccentStyle.RECHORD, AccentStyle.fromStored("UNKNOWN_LEGACY"))
    }

    @Test
    fun offWhiteAndNearBlackSeedsStayNeutral() {
        for (nearNeutral in listOf(0xFFFFFDF8.toInt(), 0xFF0A0505.toInt(), 0xFF777777.toInt())) {
            for (dark in listOf(true, false)) {
                val accent = computeAccessibleAccentArgb(AccentStyle.DYNAMIC, darkTheme = dark, artworkSeedArgb = nearNeutral)
                val hsl = rgbToHsl(accent)
                assertTrue(
                    "Near-neutral ${nearNeutral.toUInt().toString(16)} dark=$dark should stay achromatic, got s=${hsl[1]}",
                    hsl[1] < 0.01f,
                )
                val gradient = computeAccentGradientArgbs(AccentStyle.DYNAMIC, darkTheme = dark, artworkSeedArgb = nearNeutral)
                assertEquals(2, gradient.size)
                assertEquals(gradient[0], gradient[1])
            }
        }
    }

    @Test
    fun harmonizedSurfacesRemoveColdBlueDominanceForWarmGreenAndRedPresets() {
        val amberDark = computeHarmonizedSurfacePalette(
            computeAccessibleAccentArgb(AccentStyle.WARM_AMBER, darkTheme = true),
            darkTheme = true,
        )
        assertTrue(
            "Warm Amber dark card must not have blue > red (got ${amberDark.containerHigh.toUInt().toString(16)})",
            redChannel(amberDark.containerHigh) > blueChannel(amberDark.containerHigh),
        )

        val emeraldDark = computeHarmonizedSurfacePalette(
            computeAccessibleAccentArgb(AccentStyle.EMERALD, darkTheme = true),
            darkTheme = true,
        )
        assertTrue(
            "Emerald dark card must favor green over blue (got ${emeraldDark.containerHigh.toUInt().toString(16)})",
            greenChannel(emeraldDark.containerHigh) >= blueChannel(emeraldDark.containerHigh),
        )

        val crimsonDark = computeHarmonizedSurfacePalette(
            computeAccessibleAccentArgb(AccentStyle.CRIMSON, darkTheme = true),
            darkTheme = true,
        )
        assertTrue(
            "Crimson dark card must favor red over blue (got ${crimsonDark.containerHigh.toUInt().toString(16)})",
            redChannel(crimsonDark.containerHigh) > blueChannel(crimsonDark.containerHigh),
        )
    }

    @Test
    fun harmonizedSurfacesPreserveWcagAaAccentsAndAaaInkAcrossAllPresetsAndSeeds() {
        val seeds = listOf<Int?>(null) + extremeArtworkSeeds
        for (style in AccentStyle.entries) {
            if (style == AccentStyle.MONOCHROME) continue
            val styleSeeds = if (style == AccentStyle.DYNAMIC) seeds else listOf<Int?>(null)
            for (seed in styleSeeds) {
                for (dark in listOf(true, false)) {
                    val accent = computeAccessibleAccentArgb(style, darkTheme = dark, artworkSeedArgb = seed)
                    val palette = computeHarmonizedSurfacePalette(accent, darkTheme = dark)
                    val elevated = listOf(
                        palette.background,
                        palette.surface,
                        palette.containerLow,
                        palette.container,
                        palette.containerHigh,
                        palette.containerHighest,
                    )
                    for (surface in elevated) {
                        val accentRatio = contrastRatioArgb(accent, surface)
                        assertTrue(
                            "$style dark=$dark seed=${seed?.toUInt()?.toString(16)} accent contrast $accentRatio < 4.5 on ${surface.toUInt().toString(16)}",
                            accentRatio >= 4.5,
                        )
                        val inkRatio = contrastRatioArgb(palette.onSurface, surface)
                        assertTrue(
                            "$style dark=$dark ink contrast $inkRatio < 10.0 on ${surface.toUInt().toString(16)}",
                            inkRatio >= 10.0,
                        )
                    }
                    val secondaryRatio = contrastRatioArgb(palette.onSurfaceVariant, palette.containerHigh)
                    assertTrue(
                        "$style dark=$dark secondary ink contrast $secondaryRatio < 5.0",
                        secondaryRatio >= 5.0,
                    )
                }
            }
        }
    }

    @Test
    fun brandTokensAndSwatchesExcludeBannedAiSlopColors() {
        val banned = setOf(
            0xFF8B5CF6.toInt(),
            0xFFD946EF.toInt(),
            0xFF7C3AED.toInt(),
            0xFFC026D3.toInt(),
            0xFFA855F7.toInt(),
            0xFFEC4899.toInt(),
        )
        val brandValues = listOf(
            ReChordBrandColors.SPECTRUM_VIOLET,
            ReChordBrandColors.SPECTRUM_FUCHSIA,
            ReChordBrandColors.SPECTRUM_ROSE,
            ReChordBrandColors.SPECTRUM_VIOLET_LIGHT,
            ReChordBrandColors.SPECTRUM_FUCHSIA_LIGHT,
            ReChordBrandColors.SPECTRUM_ROSE_LIGHT,
            ReChordBrandColors.ACCENT_DARK,
            ReChordBrandColors.ACCENT_LIGHT,
            ReChordBrandColors.OBSIDIAN_BG,
            ReChordBrandColors.OBSIDIAN_SURFACE,
        )
        for (c in brandValues) {
            assertTrue("Banned AI-slop color 0x${c.toUInt().toString(16)} found in ReChordBrandColors", c !in banned)
        }
        for (style in AccentStyle.entries) {
            assertTrue("Banned AI-slop swatch 0x${style.swatchArgb.toUInt().toString(16)} on $style", style.swatchArgb !in banned)
        }
    }

    private fun redChannel(argb: Int): Int = (argb ushr 16) and 0xFF
    private fun greenChannel(argb: Int): Int = (argb ushr 8) and 0xFF
    private fun blueChannel(argb: Int): Int = argb and 0xFF
}
