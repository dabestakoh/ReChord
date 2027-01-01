package com.music.bitchord.data.settings

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * App-wide color accent & brand scheme.
 *
 * [RECHORD] is the default identity pulled from the launcher icon: warm espresso-plum
 * dark surfaces with the Burgundy Wine & Mauve equalizer gradient, clamped
 * for WCAG-AA legibility on Dark, AMOLED, and Light backgrounds.
 */
enum class AccentStyle(
    /** Representative swatch color (0xAARRGGBB) shown in the Appearance picker. */
    val swatchArgb: Int,
) {
    RECHORD(0xFF9F3A68.toInt()),
    DYNAMIC(0xFFCE5D7A.toInt()),
    MONOCHROME(0xFF8E8E93.toInt()),
    WARM_AMBER(0xFFF59E0B.toInt()),
    STUDIO_COBALT(0xFF3B82F6.toInt()),
    CRIMSON(0xFFF43F5E.toInt()),
    EMERALD(0xFF10B981.toInt()),
    PASTEL_ROSE(0xFFF2B5C4.toInt()),
    PASTEL_LAVENDER(0xFFC9B6F2.toInt()),
    PASTEL_SAGE(0xFFA3D4C0.toInt()),
    PASTEL_SKY(0xFFA3C8F2.toInt()),
    ;

    companion object {
        fun fromStored(raw: String?): AccentStyle =
            entries.firstOrNull { it.name == raw } ?: RECHORD
    }
}

/** Brand surface & Burgundy Deep spectrum tokens matching `ic_launcher_background.xml` and `ic_launcher_foreground.xml`. */
object ReChordBrandColors {
    const val OBSIDIAN_BG = 0xFF0B080A.toInt()
    const val OBSIDIAN_SURFACE = 0xFF151013.toInt()
    const val OBSIDIAN_CONTAINER = 0xFF1A1418.toInt()
    const val OBSIDIAN_CONTAINER_HIGH = 0xFF21191E.toInt()
    const val OBSIDIAN_CONTAINER_HIGHEST = 0xFF291F25.toInt()
    const val OBSIDIAN_OUTLINE = 0xFF3D2E37.toInt()
    const val OBSIDIAN_ON_SURFACE = 0xFFF7F2F4.toInt()
    const val OBSIDIAN_ON_SURFACE_VARIANT = 0xFFB4A2AA.toInt()

    const val LIGHT_BG = 0xFFFBF7F9.toInt()
    const val LIGHT_SURFACE = 0xFFF6EFF2.toInt()
    const val LIGHT_CONTAINER_LOW = 0xFFF8F2F5.toInt()
    const val LIGHT_CONTAINER = 0xFFF1E7EB.toInt()
    const val LIGHT_CONTAINER_HIGH = 0xFFECDFE5.toInt()
    const val LIGHT_CONTAINER_HIGHEST = 0xFFE4D7DD.toInt()
    const val LIGHT_OUTLINE = 0xFFD9C8D0.toInt()
    const val LIGHT_ON_SURFACE = 0xFF170E13.toInt()
    const val LIGHT_ON_SURFACE_VARIANT = 0xFF5E4954.toInt()

    // Burgundy Deep 3-stop spectrum from ic_launcher_foreground.xml
    const val SPECTRUM_VIOLET = 0xFF6E2B5C.toInt()
    const val SPECTRUM_FUCHSIA = 0xFF9F3A68.toInt()
    const val SPECTRUM_ROSE = 0xFFCE5D7A.toInt()

    // Deepened Burgundy spectrum for Light mode pills so white text over the gradient exceeds WCAG AA
    const val SPECTRUM_VIOLET_LIGHT = 0xFF5E224E.toInt()
    const val SPECTRUM_FUCHSIA_LIGHT = 0xFF8C305B.toInt()
    const val SPECTRUM_ROSE_LIGHT = 0xFFB84B68.toInt()

    // WCAG-AA+ readable primary accent tones
    const val ACCENT_DARK = 0xFFE49BB0.toInt()
    const val ACCENT_LIGHT = 0xFF8C2D52.toInt()
}

/**
 * Accent-harmonized surface ladder replacing the fixed navy-blue base for colored themes.
 * Anchored to neutral dark charcoal / light alabaster and subtly tinted toward the active
 * accent so warm, green, red, and dynamic themes never clash with cool blue cards.
 */
data class HarmonizedSurfacePalette(
    val background: Int,
    val surface: Int,
    val containerLow: Int,
    val container: Int,
    val containerHigh: Int,
    val containerHighest: Int,
    val outline: Int,
    val outlineVariant: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
)

private const val NEUTRAL_DARK_BG = 0xFF0A0A0A.toInt()
private const val NEUTRAL_DARK_SURFACE = 0xFF121212.toInt()
private const val NEUTRAL_DARK_CONTAINER = 0xFF181818.toInt()
private const val NEUTRAL_DARK_CONTAINER_HIGH = 0xFF1F1F1F.toInt()
private const val NEUTRAL_DARK_CONTAINER_HIGHEST = 0xFF282828.toInt()
private const val NEUTRAL_DARK_OUTLINE = 0xFF363636.toInt()
private const val NEUTRAL_DARK_OUTLINE_VARIANT = 0xFF2A2A2A.toInt()
private const val NEUTRAL_DARK_ON_SURFACE = 0xFFF5F5F5.toInt()
private const val NEUTRAL_DARK_ON_SURFACE_VARIANT = 0xFFAAAAAA.toInt()

private const val NEUTRAL_LIGHT_BG = 0xFFF9F9F9.toInt()
private const val NEUTRAL_LIGHT_SURFACE = 0xFFF4F4F4.toInt()
private const val NEUTRAL_LIGHT_CONTAINER_LOW = 0xFFF6F6F6.toInt()
private const val NEUTRAL_LIGHT_CONTAINER = 0xFFEFEFEF.toInt()
private const val NEUTRAL_LIGHT_CONTAINER_HIGH = 0xFFEAEAEA.toInt()
private const val NEUTRAL_LIGHT_CONTAINER_HIGHEST = 0xFFE3E3E3.toInt()
private const val NEUTRAL_LIGHT_OUTLINE = 0xFFD6D6D6.toInt()
private const val NEUTRAL_LIGHT_OUTLINE_VARIANT = 0xFFE2E2E2.toInt()
private const val NEUTRAL_LIGHT_ON_SURFACE = 0xFF111111.toInt()
private const val NEUTRAL_LIGHT_ON_SURFACE_VARIANT = 0xFF5C5C5C.toInt()

/**
 * Computes an accent-harmonized dark or light surface palette from neutral charcoal/alabaster
 * anchors blended gently toward [accentArgb]. Keeps relative luminance tightly bounded so
 * primary ink exceeds WCAG AAA (`>= 10:1`) and WCAG-AA accents remain `>= 4.5:1` across every
 * elevated container.
 */
fun computeHarmonizedSurfacePalette(
    accentArgb: Int,
    darkTheme: Boolean,
): HarmonizedSurfacePalette = if (darkTheme) {
    HarmonizedSurfacePalette(
        background = lerpArgb(NEUTRAL_DARK_BG, accentArgb, 0.03f),
        surface = lerpArgb(NEUTRAL_DARK_SURFACE, accentArgb, 0.05f),
        containerLow = lerpArgb(NEUTRAL_DARK_SURFACE, accentArgb, 0.05f),
        container = lerpArgb(NEUTRAL_DARK_CONTAINER, accentArgb, 0.06f),
        containerHigh = lerpArgb(NEUTRAL_DARK_CONTAINER_HIGH, accentArgb, 0.075f),
        containerHighest = lerpArgb(NEUTRAL_DARK_CONTAINER_HIGHEST, accentArgb, 0.085f),
        outline = lerpArgb(NEUTRAL_DARK_OUTLINE, accentArgb, 0.13f),
        outlineVariant = lerpArgb(NEUTRAL_DARK_OUTLINE_VARIANT, accentArgb, 0.10f),
        onSurface = NEUTRAL_DARK_ON_SURFACE,
        onSurfaceVariant = lerpArgb(NEUTRAL_DARK_ON_SURFACE_VARIANT, accentArgb, 0.06f),
    )
} else {
    HarmonizedSurfacePalette(
        background = lerpArgb(NEUTRAL_LIGHT_BG, accentArgb, 0.025f),
        surface = lerpArgb(NEUTRAL_LIGHT_SURFACE, accentArgb, 0.035f),
        containerLow = lerpArgb(NEUTRAL_LIGHT_CONTAINER_LOW, accentArgb, 0.03f),
        container = lerpArgb(NEUTRAL_LIGHT_CONTAINER, accentArgb, 0.04f),
        containerHigh = lerpArgb(NEUTRAL_LIGHT_CONTAINER_HIGH, accentArgb, 0.045f),
        containerHighest = lerpArgb(NEUTRAL_LIGHT_CONTAINER_HIGHEST, accentArgb, 0.05f),
        outline = lerpArgb(NEUTRAL_LIGHT_OUTLINE, accentArgb, 0.11f),
        outlineVariant = lerpArgb(NEUTRAL_LIGHT_OUTLINE_VARIANT, accentArgb, 0.08f),
        onSurface = NEUTRAL_LIGHT_ON_SURFACE,
        onSurfaceVariant = lerpArgb(NEUTRAL_LIGHT_ON_SURFACE_VARIANT, accentArgb, 0.06f),
    )
}

private fun lerpArgb(startArgb: Int, endArgb: Int, fraction: Float): Int {
    val t = fraction.coerceIn(0f, 1f)
    val sr = (startArgb ushr 16) and 0xFF
    val sg = (startArgb ushr 8) and 0xFF
    val sb = startArgb and 0xFF
    val er = (endArgb ushr 16) and 0xFF
    val eg = (endArgb ushr 8) and 0xFF
    val eb = endArgb and 0xFF
    val r = (sr + (er - sr) * t).roundToInt().coerceIn(0, 255)
    val g = (sg + (eg - sg) * t).roundToInt().coerceIn(0, 255)
    val b = (sb + (eb - sb) * t).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

private const val WCAG_AA_TEXT_CONTRAST = 4.5
// Clamp against a conservative worst-case harmonized container in each theme so every raised
// surface (including accent-tinted containers) meets or exceeds WCAG AA 4.5:1 contrast.
private const val DARK_REF_SURFACE = 0xFF32323A.toInt()
private const val LIGHT_REF_SURFACE = 0xFFD4D4DC.toInt()
private const val PURE_WHITE = 0xFFFFFFFF.toInt()
private const val PURE_BLACK = 0xFF000000.toInt()

/**
 * Computes a WCAG-AA readable accent ARGB color for [style] on [darkTheme].
 *
 * For [AccentStyle.DYNAMIC], [artworkSeedArgb] is hue-preserved and adjusted in
 * lightness/saturation until it hits at least 4.5:1 contrast against both the page
 * background and elevated containers. When no artwork seed is available (or in
 * [AccentStyle.MONOCHROME]), falls back cleanly to a readable default.
 */
fun computeAccessibleAccentArgb(
    style: AccentStyle,
    darkTheme: Boolean,
    artworkSeedArgb: Int? = null,
): Int {
    val refSurface = if (darkTheme) DARK_REF_SURFACE else LIGHT_REF_SURFACE
    return when (style) {
        AccentStyle.RECHORD ->
            if (darkTheme) ReChordBrandColors.ACCENT_DARK else ReChordBrandColors.ACCENT_LIGHT
        AccentStyle.MONOCHROME ->
            if (darkTheme) PURE_WHITE else PURE_BLACK
        AccentStyle.WARM_AMBER ->
            clampForContrast(0xFFF59E0B.toInt(), darkTheme, refSurface)
        AccentStyle.STUDIO_COBALT ->
            clampForContrast(0xFF3B82F6.toInt(), darkTheme, refSurface)
        AccentStyle.CRIMSON ->
            clampForContrast(0xFFF43F5E.toInt(), darkTheme, refSurface)
        AccentStyle.EMERALD ->
            clampForContrast(0xFF10B981.toInt(), darkTheme, refSurface)
        AccentStyle.PASTEL_ROSE ->
            clampForContrast(0xFFF2B5C4.toInt(), darkTheme, refSurface, maxSaturation = if (darkTheme) 0.72f else 0.45f)
        AccentStyle.PASTEL_LAVENDER ->
            clampForContrast(0xFFC9B6F2.toInt(), darkTheme, refSurface, maxSaturation = if (darkTheme) 0.72f else 0.45f)
        AccentStyle.PASTEL_SAGE ->
            clampForContrast(0xFFA3D4C0.toInt(), darkTheme, refSurface, maxSaturation = if (darkTheme) 0.50f else 0.40f)
        AccentStyle.PASTEL_SKY ->
            clampForContrast(0xFFA3C8F2.toInt(), darkTheme, refSurface, maxSaturation = if (darkTheme) 0.72f else 0.45f)
        AccentStyle.DYNAMIC -> {
            if (artworkSeedArgb == null) {
                if (darkTheme) ReChordBrandColors.ACCENT_DARK else ReChordBrandColors.ACCENT_LIGHT
            } else {
                clampForContrast(artworkSeedArgb, darkTheme, refSurface)
            }
        }
    }
}

/** Picks the higher-contrast foreground text/icon color (`OBSIDIAN_BG` vs `PURE_WHITE`) over [accentArgb]. */
fun computeOnAccentArgb(accentArgb: Int): Int {
    val onWhite = contrastRatioArgb(PURE_WHITE, accentArgb)
    val onDark = contrastRatioArgb(ReChordBrandColors.OBSIDIAN_BG, accentArgb)
    return if (onWhite >= onDark) PURE_WHITE else ReChordBrandColors.OBSIDIAN_BG
}

/**
 * Returns a 2- or 3-stop gradient ARGB list for signature ReChord surfaces
 * (Play pills, MiniPlayer progress hairline, FLOW orb) matching [style].
 */
fun computeAccentGradientArgbs(
    style: AccentStyle,
    darkTheme: Boolean,
    artworkSeedArgb: Int? = null,
): List<Int> = when {
    style == AccentStyle.RECHORD || (style == AccentStyle.DYNAMIC && artworkSeedArgb == null) -> if (darkTheme) {
        listOf(
            ReChordBrandColors.SPECTRUM_VIOLET,
            ReChordBrandColors.SPECTRUM_FUCHSIA,
            ReChordBrandColors.SPECTRUM_ROSE,
        )
    } else {
        listOf(
            ReChordBrandColors.SPECTRUM_VIOLET_LIGHT,
            ReChordBrandColors.SPECTRUM_FUCHSIA_LIGHT,
            ReChordBrandColors.SPECTRUM_ROSE_LIGHT,
        )
    }
    style == AccentStyle.MONOCHROME -> {
        val c = if (darkTheme) PURE_WHITE else PURE_BLACK
        listOf(c, c)
    }
    else -> {
        val base = computeAccessibleAccentArgb(style, darkTheme, artworkSeedArgb)
        val hsl = rgbToHsl(base)
        val chroma = hsl[1] * (1f - abs(2f * hsl[2] - 1f))
        // Keep near-neutral/grey artwork seeds clean neutral instead of injecting artificial color.
        if (chroma < 0.08f) return listOf(base, base)
        val shiftedHue = (hsl[0] + 28f) % 360f
        val shifted = clampForContrast(
            hslToRgb(shiftedHue, hsl[1].coerceAtMost(0.85f), hsl[2]),
            darkTheme,
            if (darkTheme) DARK_REF_SURFACE else LIGHT_REF_SURFACE,
            maxSaturation = hsl[1].coerceIn(0.40f, 0.84f),
        )
        listOf(base, shifted)
    }
}

private fun clampForContrast(
    seedArgb: Int,
    darkTheme: Boolean,
    refSurfaceArgb: Int,
    maxSaturation: Float = 0.84f,
): Int {
    val hsl = rgbToHsl(seedArgb)
    val h = hsl[0]
    // Use HSL chroma rather than raw saturation: off-white (#FFFDF8) and near-black (#0A0505)
    // can have high HSL saturation despite near-zero visual color, and must stay neutral.
    val chroma = hsl[1] * (1f - abs(2f * hsl[2] - 1f))
    val minSat = min(0.42f, maxSaturation)
    val s = if (chroma < 0.08f) 0f else hsl[1].coerceIn(minSat, maxSaturation)
    var l = if (darkTheme) hsl[2].coerceIn(0.64f, 0.82f) else hsl[2].coerceIn(0.28f, 0.42f)

    var candidate = hslToRgb(h, s, l)
    var guard = 0
    while (contrastRatioArgb(candidate, refSurfaceArgb) < WCAG_AA_TEXT_CONTRAST && guard < 32) {
        l = if (darkTheme) (l + 0.025f).coerceAtMost(0.94f) else (l - 0.025f).coerceAtLeast(0.10f)
        candidate = hslToRgb(h, s, l)
        guard++
    }
    if (contrastRatioArgb(candidate, refSurfaceArgb) < WCAG_AA_TEXT_CONTRAST) {
        return if (darkTheme) PURE_WHITE else PURE_BLACK
    }
    return candidate
}

/** WCAG 2.1 relative luminance in `[0.0, 1.0]`. */
fun relativeLuminanceArgb(argb: Int): Double {
    fun linear(channel: Int): Double {
        val c = channel / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    val r = (argb ushr 16) and 0xFF
    val g = (argb ushr 8) and 0xFF
    val b = argb and 0xFF
    return 0.2126 * linear(r) + 0.7152 * linear(g) + 0.0722 * linear(b)
}

/** WCAG 2.1 contrast ratio in `[1.0, 21.0]`. */
fun contrastRatioArgb(fgArgb: Int, bgArgb: Int): Double {
    val l1 = relativeLuminanceArgb(fgArgb)
    val l2 = relativeLuminanceArgb(bgArgb)
    val lighter = max(l1, l2)
    val darker = min(l1, l2)
    return (lighter + 0.05) / (darker + 0.05)
}

internal fun rgbToHsl(argb: Int): FloatArray {
    val r = ((argb ushr 16) and 0xFF) / 255f
    val g = ((argb ushr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val cMax = max(r, max(g, b))
    val cMin = min(r, min(g, b))
    val delta = cMax - cMin
    val l = (cMax + cMin) / 2f
    val s = if (delta == 0f) 0f else delta / (1f - abs(2f * l - 1f))
    val h = when {
        delta == 0f -> 0f
        cMax == r -> 60f * (((g - b) / delta) % 6f)
        cMax == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    return floatArrayOf(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
}

internal fun hslToRgb(h: Float, s: Float, l: Float): Int {
    val hue = ((h % 360f) + 360f) % 360f
    val sat = s.coerceIn(0f, 1f)
    val light = l.coerceIn(0f, 1f)
    val c = (1f - abs(2f * light - 1f)) * sat
    val x = c * (1f - abs((hue / 60f) % 2f - 1f))
    val m = light - c / 2f
    val (r1, g1, b1) = when {
        hue < 60f -> Triple(c, x, 0f)
        hue < 120f -> Triple(x, c, 0f)
        hue < 180f -> Triple(0f, c, x)
        hue < 240f -> Triple(0f, x, c)
        hue < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
