package com.music.bitchord.data.skin

import kotlin.math.pow

/**
 * One mode's palette with every gap filled in, as opaque ARGB. A skin may name as little as a background: the
 * rest is stepped off it the way the stock palettes step off theirs.
 */
data class SkinColors(
    val dark: Boolean,
    val background: Int,
    val onBackground: Int,
    val surface: Int,
    val onSurface: Int,
    val surfaceVariant: Int,
    val onSurfaceVariant: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val surfaceContainerHighest: Int,
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val secondary: Int,
    val onSecondary: Int,
    val tertiary: Int,
    val onTertiary: Int,
    val outline: Int,
    /** Null keeps the stock slab, whose labels are known to read on it. */
    val menu: Int?,
    val glass: Int,
    /** Null keeps the platform's green. */
    val switchOn: Int?,
)

private const val BLACK = 0xFF000000.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()

/** The label colour the menus draw in, which a menu slab has to carry. */
internal fun menuLabel(dark: Boolean): Int = if (dark) WHITE else 0xFF1A1A1A.toInt()

/** `#RRGGBB` as opaque ARGB, or null for anything else. */
fun parseSkinColor(text: String): Int? {
    if (text.length != 7 || text[0] != '#') return null
    if (!text.drop(1).all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
    return text.drop(1).toInt(16) or BLACK
}

/** WCAG relative luminance, the same measure Compose's `Color.luminance()` gives. */
fun skinLuminance(color: Int): Double {
    fun channel(shift: Int): Double {
        val c = (color shr shift and 0xFF) / 255.0
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
}

/** WCAG contrast ratio, 1 to 21. */
fun skinContrast(a: Int, b: Int): Double {
    val la = skinLuminance(a)
    val lb = skinLuminance(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}

private fun mix(from: Int, to: Int, amount: Double): Int {
    fun channel(shift: Int): Int {
        val a = from shr shift and 0xFF
        val b = to shr shift and 0xFF
        return (a + (b - a) * amount + 0.5).toInt().coerceIn(0, 255)
    }
    return BLACK or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

private fun readableOn(color: Int): Int = if (skinContrast(WHITE, color) >= skinContrast(BLACK, color)) WHITE else BLACK

/** Fills in [palette]. A colour that doesn't parse counts as left out; [SkinValidator] has refused it already. */
fun resolveSkinColors(palette: SkinPalette, dark: Boolean): SkinColors {
    fun named(text: String?): Int? = text?.let(::parseSkinColor)
    val background = named(palette.background) ?: if (dark) BLACK else WHITE
    val onBackground = named(palette.onBackground) ?: if (dark) WHITE else BLACK
    val surface = named(palette.surface) ?: mix(background, onBackground, 0.05)
    val onSurface = named(palette.onSurface) ?: onBackground
    val high = mix(surface, onSurface, 0.06)
    val highest = mix(surface, onSurface, 0.09)
    val primary = named(palette.primary) ?: onBackground
    val secondary = named(palette.secondary) ?: mix(onBackground, background, 0.18)
    val tertiary = named(palette.tertiary) ?: mix(onBackground, background, 0.32)
    val variant = named(palette.surfaceVariant) ?: high
    return SkinColors(
        dark = dark,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = variant,
        onSurfaceVariant = named(palette.onSurfaceVariant) ?: mix(onSurface, surface, 0.35),
        surfaceContainer = mix(surface, onSurface, 0.03),
        surfaceContainerHigh = high,
        surfaceContainerHighest = highest,
        primary = primary,
        onPrimary = named(palette.onPrimary) ?: readableOn(primary),
        primaryContainer = mix(surface, onSurface, 0.12),
        secondary = secondary,
        onSecondary = readableOn(secondary),
        tertiary = tertiary,
        onTertiary = readableOn(tertiary),
        outline = named(palette.outline) ?: mix(surface, onSurface, 0.12),
        menu = named(palette.menu) ?: high.takeIf { skinContrast(it, menuLabel(dark)) >= MIN_TEXT_CONTRAST },
        glass = named(palette.glass) ?: surface,
        // The thumb is white, so an accent near white would leave a switch that is on looking blank.
        switchOn = named(palette.switchOn) ?: primary.takeIf { skinContrast(it, WHITE) >= MIN_SWITCH_CONTRAST },
    )
}

/** WCAG AA for body text. */
internal const val MIN_TEXT_CONTRAST = 4.5

/** WCAG AA for large text and controls. */
internal const val MIN_ACCENT_CONTRAST = 3.0
private const val MIN_SWITCH_CONTRAST = 1.6
