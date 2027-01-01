package com.music.bitchord.ui.tv.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import com.music.bitchord.R
import com.music.bitchord.data.settings.AccentStyle
import com.music.bitchord.data.settings.AppFont
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.ReChordBrandColors
import com.music.bitchord.data.settings.TvSettings
import com.music.bitchord.data.settings.computeAccentGradientArgbs
import com.music.bitchord.data.settings.computeAccessibleAccentArgb
import com.music.bitchord.data.settings.computeHarmonizedSurfacePalette
import com.music.bitchord.data.settings.computeOnAccentArgb
import com.music.bitchord.ui.player.automix.rememberArtworkSeedArgb
import com.music.bitchord.ui.theme.LocalAccentStyle
import com.music.bitchord.ui.theme.LocalAppBackdropStyle
import com.music.bitchord.ui.theme.LocalReChordAccent
import com.music.bitchord.ui.theme.LocalReChordGradient
import com.music.bitchord.ui.theme.LocalReChordOnAccent
import com.music.bitchord.ui.theme.ReChordAccentBus
import com.music.bitchord.ui.theme.Siglo
import com.music.bitchord.ui.tv.personalization.AppThemeOption

// ─────────────────────────────────────────────────────────────────────────────
// Immutable palette data class — one instance per theme variant
// ─────────────────────────────────────────────────────────────────────────────

@Immutable
data class TvColorPalette(
    // Accents
    val accentRed: Color,
    val accentRedGlow: Color,
    val accentPink: Color,
    val accentPurple: Color,
    val accentBlue: Color,

    // Canvas & surfaces
    val background: Color,
    val backgroundElevated: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val surfaceFocused: Color,
    val surfaceSelected: Color,

    // Text hierarchy
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,

    // Borders & focus
    val borderSubtle: Color,
    val borderFocused: Color,
    val borderFocusedWhite: Color,

    // Overlays & scrims
    val scrimDark: Color,
    val glassOverlay: Color,
    val glassOverlayFocused: Color,

    // Background gradient
    val backgroundGradient: Brush,

    // Whether this is a dark palette
    val isDark: Boolean,

    // tvOS canvas: the two ends of the screen-filling background gradient
    val canvasTop: Color = Color(0xFF26272C),
    val canvasBottom: Color = Color(0xFF101012),
    // Whether the canvas picks up a tint from the playing song's artwork
    val tintsCanvas: Boolean = true,
)

// ─────────────────────────────────────────────────────────────────────────────
// 1. Dark Palette (ReChord Burgundy Wine & Mauve default dark canvas)
// ─────────────────────────────────────────────────────────────────────────────

val TvDarkPalette = TvColorPalette(
    accentRed = Color(ReChordBrandColors.ACCENT_DARK),
    accentRedGlow = Color(ReChordBrandColors.SPECTRUM_FUCHSIA).copy(alpha = 0.40f),
    accentPink = Color(ReChordBrandColors.SPECTRUM_ROSE),
    accentPurple = Color(ReChordBrandColors.SPECTRUM_VIOLET),
    accentBlue = Color(ReChordBrandColors.ACCENT_DARK),

    background = Color(ReChordBrandColors.OBSIDIAN_BG),
    backgroundElevated = Color(ReChordBrandColors.OBSIDIAN_SURFACE),
    surface = Color(ReChordBrandColors.OBSIDIAN_CONTAINER),
    surfaceVariant = Color(ReChordBrandColors.OBSIDIAN_CONTAINER_HIGH),
    surfaceFocused = Color(ReChordBrandColors.OBSIDIAN_CONTAINER_HIGHEST),
    surfaceSelected = Color(0xFF3A1A28),

    textPrimary = Color(ReChordBrandColors.OBSIDIAN_ON_SURFACE),
    textSecondary = Color(ReChordBrandColors.OBSIDIAN_ON_SURFACE_VARIANT),
    textMuted = Color(0xFF83717A),

    borderSubtle = Color(ReChordBrandColors.OBSIDIAN_OUTLINE),
    borderFocused = Color(0xFFFFFFFF),
    borderFocusedWhite = Color(0xFFFFFFFF),

    scrimDark = Color(0xCC0B080A),
    glassOverlay = Color(0x3321191E),
    glassOverlayFocused = Color(0x44FFFFFF),

    backgroundGradient = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF261820),
            Color(0xFF140D11),
            Color(ReChordBrandColors.OBSIDIAN_BG),
        ),
    ),

    isDark = true,
    canvasTop = Color(0xFF261820),
    canvasBottom = Color(ReChordBrandColors.OBSIDIAN_BG),
    tintsCanvas = true,
)

// ─────────────────────────────────────────────────────────────────────────────
// 2. Pure Black OLED Palette (True #000000 Canvas for 100% OLED Pixel Shutdown)
// ─────────────────────────────────────────────────────────────────────────────

val TvOledPalette = TvColorPalette(
    accentRed = Color(ReChordBrandColors.ACCENT_DARK),
    accentRedGlow = Color(ReChordBrandColors.SPECTRUM_FUCHSIA).copy(alpha = 0.40f),
    accentPink = Color(ReChordBrandColors.SPECTRUM_ROSE),
    accentPurple = Color(ReChordBrandColors.SPECTRUM_VIOLET),
    accentBlue = Color(ReChordBrandColors.ACCENT_DARK),

    background = Color(0xFF000000),
    backgroundElevated = Color(0xFF080808),
    surface = Color(0xFF0E0E0E),
    surfaceVariant = Color(0xFF161616),
    surfaceFocused = Color(0xFF282828),
    surfaceSelected = Color(0xFF2A141E),

    textPrimary = Color(ReChordBrandColors.OBSIDIAN_ON_SURFACE),
    textSecondary = Color(0xFFB4A8AE),
    textMuted = Color(0xFF70656B),

    borderSubtle = Color(0xFF241E22),
    borderFocused = Color(0xFFFFFFFF),
    borderFocusedWhite = Color(0xFFFFFFFF),

    scrimDark = Color(0xFA000000),
    glassOverlay = Color(0x22000000),
    glassOverlayFocused = Color(0x44FFFFFF),

    backgroundGradient = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF000000),
            Color(0xFF000000),
            Color(0xFF000000),
        ),
    ),

    isDark = true,
    canvasTop = Color(0xFF000000),
    canvasBottom = Color(0xFF000000),
    tintsCanvas = false,
)

/**
 * Pure palette builder combining the active TV canvas mode ([themeOption]) with any of the
 * 11 shared [AccentStyle] presets and an optional [artworkSeedArgb] for [AccentStyle.DYNAMIC].
 */
fun buildTvColorPalette(
    themeOption: AppThemeOption,
    accentStyle: AccentStyle,
    artworkSeedArgb: Int? = null,
): TvColorPalette {
    val accessibleAccentArgb = computeAccessibleAccentArgb(
        style = accentStyle,
        darkTheme = true,
        artworkSeedArgb = artworkSeedArgb,
    )
    val accentColor = Color(accessibleAccentArgb)
    val gradientColors = computeAccentGradientArgbs(
        style = accentStyle,
        darkTheme = true,
        artworkSeedArgb = artworkSeedArgb,
    ).map(::Color)
    val secondaryAccent = gradientColors.lastOrNull() ?: accentColor
    val tertiaryAccent = gradientColors.firstOrNull() ?: accentColor

    if (themeOption == AppThemeOption.PURE_BLACK) {
        return TvOledPalette.copy(
            accentRed = accentColor,
            accentRedGlow = accentColor.copy(alpha = 0.40f),
            accentPink = secondaryAccent,
            accentPurple = tertiaryAccent,
            accentBlue = accentColor,
            surfaceSelected = accentColor.copy(alpha = 0.22f),
        )
    }

    if (accentStyle == AccentStyle.RECHORD) {
        return TvDarkPalette.copy(
            accentRed = accentColor,
            accentRedGlow = accentColor.copy(alpha = 0.40f),
            accentPink = secondaryAccent,
            accentPurple = tertiaryAccent,
            accentBlue = accentColor,
        )
    }

    val harmonized = computeHarmonizedSurfacePalette(
        accentArgb = accessibleAccentArgb,
        darkTheme = true,
    )
    val bg = Color(harmonized.background)
    val elevated = Color(harmonized.surface)
    val container = Color(harmonized.container)
    val containerHigh = Color(harmonized.containerHigh)
    val containerHighest = Color(harmonized.containerHighest)
    val canvasTop = Color(harmonized.containerHigh)
    return TvColorPalette(
        accentRed = accentColor,
        accentRedGlow = accentColor.copy(alpha = 0.40f),
        accentPink = secondaryAccent,
        accentPurple = tertiaryAccent,
        accentBlue = accentColor,
        background = bg,
        backgroundElevated = elevated,
        surface = container,
        surfaceVariant = containerHigh,
        surfaceFocused = containerHighest,
        surfaceSelected = accentColor.copy(alpha = 0.22f),
        textPrimary = Color(harmonized.onSurface),
        textSecondary = Color(harmonized.onSurfaceVariant),
        textMuted = Color(harmonized.onSurfaceVariant).copy(alpha = 0.72f),
        borderSubtle = Color(harmonized.outline),
        borderFocused = Color(0xFFFFFFFF),
        borderFocusedWhite = Color(0xFFFFFFFF),
        scrimDark = Color(0xCC000000),
        glassOverlay = container.copy(alpha = 0.42f),
        glassOverlayFocused = Color(0x44FFFFFF),
        backgroundGradient = Brush.verticalGradient(listOf(canvasTop, elevated, bg)),
        isDark = true,
        canvasTop = canvasTop,
        canvasBottom = bg,
        tintsCanvas = accentStyle != AccentStyle.MONOCHROME,
    )
}

/**
 * TV-budgeted frosted-glass surface tokens.
 * Cards/rows/pills always draw translucent fills (or solid fallbacks) with a static 1.dp rim;
 * single-layer blur is reserved exclusively for `TvTopBar` and `TvDialog`.
 */
@Immutable
data class TvGlassTokens(
    val fill: Color,
    val fillElevated: Color,
    val solidFallback: Color,
    val solidFallbackElevated: Color,
    val rimTop: Color,
    val rimBottom: Color,
    val scrim: Color,
)

fun buildTvGlassTokens(palette: TvColorPalette, isOled: Boolean): TvGlassTokens = if (isOled) {
    TvGlassTokens(
        fill = Color(0xFF141416).copy(alpha = 0.72f),
        fillElevated = Color(0xFF1E1E22).copy(alpha = 0.84f),
        solidFallback = Color(0xFF121214),
        solidFallbackElevated = Color(0xFF1C1C1F),
        rimTop = Color.White.copy(alpha = 0.22f),
        rimBottom = Color.White.copy(alpha = 0.06f),
        scrim = Color.Black.copy(alpha = 0.88f),
    )
} else {
    TvGlassTokens(
        fill = palette.surface.copy(alpha = 0.62f),
        fillElevated = palette.surfaceVariant.copy(alpha = 0.76f),
        solidFallback = palette.surface.copy(alpha = 0.96f),
        solidFallbackElevated = palette.surfaceVariant.copy(alpha = 0.98f),
        rimTop = Color.White.copy(alpha = 0.24f),
        rimBottom = Color.White.copy(alpha = 0.07f),
        scrim = palette.background.copy(alpha = 0.82f),
    )
}

val LocalTvGlassTokens = staticCompositionLocalOf {
    buildTvGlassTokens(TvDarkPalette, isOled = false)
}



// ─────────────────────────────────────────────────────────────────────────────
// CompositionLocal & Static Accessors
// ─────────────────────────────────────────────────────────────────────────────

val LocalTvColors = compositionLocalOf { TvDarkPalette }

object TvColors {
    val AccentRed: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.accentRed

    val AccentRedGlow: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.accentRedGlow

    val AccentPink: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.accentPink

    val AccentPurple: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.accentPurple

    val AccentBlue: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.accentBlue

    val Background: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.background

    val BackgroundElevated: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.backgroundElevated

    val Surface: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.surface

    val SurfaceVariant: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.surfaceVariant

    val SurfaceFocused: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.surfaceFocused

    val SurfaceSelected: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.surfaceSelected

    val TextPrimary: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.textPrimary

    val TextSecondary: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.textSecondary

    val TextMuted: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.textMuted

    val BorderSubtle: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.borderSubtle

    val BorderFocused: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.borderFocused

    val BorderFocusedWhite: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.borderFocusedWhite

    val ScrimDark: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.scrimDark

    val GlassOverlay: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.glassOverlay

    val GlassOverlayFocused: Color
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.glassOverlayFocused

    val BackgroundGradient: Brush
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current.backgroundGradient
}

object TvThemeColors {
    val current: TvColorPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalTvColors.current
}

// ─────────────────────────────────────────────────────────────────────────────
// Font family
// ─────────────────────────────────────────────────────────────────────────────

val TvSFProDisplay = FontFamily(
    Font(R.font.sf_pro_display_regular, FontWeight.W400),
    Font(R.font.sf_pro_display_medium, FontWeight.W500),
    Font(R.font.sf_pro_display_semibold, FontWeight.W600),
    Font(R.font.sf_pro_display_bold, FontWeight.W700),
    Font(R.font.sf_pro_display_heavy, FontWeight.W800),
)

val TvGoogleSans = FontFamily(
    Font(R.font.google_sans_regular, FontWeight.W400),
    Font(R.font.google_sans_medium, FontWeight.W500),
    Font(R.font.google_sans_bold, FontWeight.W700),
)

val TvMinecraft = FontFamily(
    Font(R.font.minecraft, FontWeight.W400),
    Font(R.font.minecraft_bold, FontWeight.W700),
)

// ─────────────────────────────────────────────────────────────────────────────
// 10-foot TV typography scale
// ─────────────────────────────────────────────────────────────────────────────

fun resolveTvFontFamily(appFont: AppFont): FontFamily = when (appFont) {
    AppFont.DEFAULT -> TvSFProDisplay
    AppFont.LEGACY -> TvSFProDisplay
    AppFont.SIGLO -> Siglo
}

fun createTvTypography(
    palette: TvColorPalette,
    appFont: AppFont = AppFont.DEFAULT,
): Typography {
    val family = resolveTvFontFamily(appFont)
    val tightOffset = if (appFont == AppFont.LEGACY) -0.25f else 0f
    val heavyWeight = if (appFont == AppFont.LEGACY) FontWeight.W800 else FontWeight.W700
    return Typography(
        displayLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.W800,
            fontSize = 37.sp,
            lineHeight = 44.sp,
            letterSpacing = (-0.7f + tightOffset).sp,
            color = palette.textPrimary,
        ),
        displayMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.W800,
            fontSize = 31.sp,
            lineHeight = 37.sp,
            letterSpacing = (-0.5f + tightOffset).sp,
            color = palette.textPrimary,
        ),
        displaySmall = TextStyle(
            fontFamily = family,
            fontWeight = heavyWeight,
            fontSize = 24.sp,
            lineHeight = 31.sp,
            letterSpacing = (-0.3f + tightOffset).sp,
            color = palette.textPrimary,
        ),
        headlineLarge = TextStyle(
            fontFamily = family,
            fontWeight = heavyWeight,
            fontSize = 20.sp,
            lineHeight = 27.sp,
            letterSpacing = tightOffset.sp,
            color = palette.textPrimary,
        ),
        headlineMedium = TextStyle(
            fontFamily = family,
            fontWeight = heavyWeight,
            fontSize = 17.sp,
            lineHeight = 24.sp,
            letterSpacing = tightOffset.sp,
            color = palette.textPrimary,
        ),
        headlineSmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.W600,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            color = palette.textPrimary,
        ),
        titleLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.W600,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            color = palette.textPrimary,
        ),
        titleMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.W600,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            color = palette.textPrimary,
        ),
        titleSmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.W500,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = palette.textSecondary,
        ),
        bodyLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.W400,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = palette.textPrimary,
        ),
        bodyMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.W400,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = palette.textSecondary,
        ),
        bodySmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.W400,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            color = palette.textMuted,
        ),
        labelLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.W600,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            color = palette.textPrimary,
        ),
        labelMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.W600,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            color = palette.textSecondary,
        ),
        labelSmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.W600,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            color = palette.textMuted,
        ),
    )
}

@Immutable
data class TvTypeRamp(
    val largeTitle: TextStyle,
    val title: TextStyle,
    val headline: TextStyle,
    val body: TextStyle,
    val callout: TextStyle,
    val cardTitle: TextStyle,
    val caption: TextStyle,
    val tab: TextStyle,
)

fun createTvTypeRamp(appFont: AppFont = AppFont.DEFAULT): TvTypeRamp {
    val family = resolveTvFontFamily(appFont)
    val tight = if (appFont == AppFont.LEGACY) -0.25f else 0f
    val titleWeight = if (appFont == AppFont.LEGACY) FontWeight.W800 else FontWeight.W700
    return TvTypeRamp(
        largeTitle = TextStyle(fontFamily = family, fontWeight = titleWeight, fontSize = 29.sp, lineHeight = 34.sp, letterSpacing = (-0.3f + tight).sp),
        title = TextStyle(fontFamily = family, fontWeight = titleWeight, fontSize = 22.sp, lineHeight = 27.sp, letterSpacing = (-0.3f + tight).sp),
        headline = TextStyle(fontFamily = family, fontWeight = if (appFont == AppFont.LEGACY) FontWeight.W700 else FontWeight.W600, fontSize = 16.sp, lineHeight = 20.sp, letterSpacing = tight.sp),
        body = TextStyle(fontFamily = family, fontWeight = FontWeight.W500, fontSize = 14.sp, lineHeight = 18.sp),
        callout = TextStyle(fontFamily = family, fontWeight = FontWeight.W400, fontSize = 13.sp, lineHeight = 18.sp),
        cardTitle = TextStyle(fontFamily = family, fontWeight = FontWeight.W500, fontSize = 12.sp, lineHeight = 15.sp),
        caption = TextStyle(fontFamily = family, fontWeight = FontWeight.W400, fontSize = 11.sp, lineHeight = 14.sp),
        tab = TextStyle(fontFamily = family, fontWeight = FontWeight.W600, fontSize = 13.sp, lineHeight = 17.sp),
    )
}

val LocalTvTypeRamp = staticCompositionLocalOf { createTvTypeRamp(AppFont.DEFAULT) }

object TvDimensions {
    val SafeMarginHorizontal = 38.dp
    val SafeMarginVertical = 22.dp
    val CardSpacing = 16.dp
    val ShelfSpacing = 24.dp
    val TopNavBarHeight = 51.dp

    /** Where scrolling content starts so its first row clears the floating tab bar. */
    val ContentTop = 69.dp

    val NavigationRailWidth = 61.dp
    val NavigationRailExpandedWidth = 176.dp
}

/**
 * tvOS "materials" on a dark canvas. Everything is white at an alpha so the same
 * values read correctly on every theme, and nothing here needs a theme lookup.
 */
object TvGlass {
    /** Resting fill for buttons, rows, the tab bar's capsule. */
    val Fill = Color.White.copy(alpha = 0.10f)
    /** Resting fill for a primary button, a touch brighter than [Fill]. */
    val FillStrong = Color.White.copy(alpha = 0.18f)
    /** The selected-but-unfocused tab or segment. */
    val FillSelected = Color.White.copy(alpha = 0.28f)
    /** The tab bar's own capsule. */
    val Bar = Color.White.copy(alpha = 0.08f)
    /** Placeholder behind artwork that hasn't loaded. */
    val Placeholder = Color(0xFF2E2F33)
    val Hairline = Color.White.copy(alpha = 0.10f)

    /** The focused platter: tvOS inverts a focused control to white. */
    val Platter = Color.White
    val OnPlatter = Color(0xFF0C0C0E)
    val OnPlatterSecondary = Color(0xFF0C0C0E).copy(alpha = 0.60f)

    val TextPrimary = Color.White
    val TextSecondary = Color.White.copy(alpha = 0.60f)
    val TextTertiary = Color.White.copy(alpha = 0.38f)

    /** Apple Music red, kept for the few places that mean "music": playing, liked. */
    val AppleRed = Color(0xFFFA2D48)
    val Destructive = Color(0xFFFF453A)
}

/** The 10-foot type ramp, in the dp space of a 1080p panel (960 × 540 dp). */
object TvType {
    val LargeTitle: TextStyle
        @Composable
        @ReadOnlyComposable
        get() = LocalTvTypeRamp.current.largeTitle
    val Title: TextStyle
        @Composable
        @ReadOnlyComposable
        get() = LocalTvTypeRamp.current.title
    val Headline: TextStyle
        @Composable
        @ReadOnlyComposable
        get() = LocalTvTypeRamp.current.headline
    val Body: TextStyle
        @Composable
        @ReadOnlyComposable
        get() = LocalTvTypeRamp.current.body
    val Callout: TextStyle
        @Composable
        @ReadOnlyComposable
        get() = LocalTvTypeRamp.current.callout
    val CardTitle: TextStyle
        @Composable
        @ReadOnlyComposable
        get() = LocalTvTypeRamp.current.cardTitle
    val Caption: TextStyle
        @Composable
        @ReadOnlyComposable
        get() = LocalTvTypeRamp.current.caption
    val Tab: TextStyle
        @Composable
        @ReadOnlyComposable
        get() = LocalTvTypeRamp.current.tab
}

// ─────────────────────────────────────────────────────────────────────────────
// Font Customization & CompositionLocal
// ─────────────────────────────────────────────────────────────────────────────

val LocalTvFontFamily = compositionLocalOf { TvSFProDisplay }

// ─────────────────────────────────────────────────────────────────────────────
// Theme wrapper — reacts directly to TvSettings & AppSettings appearance prefs
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun BitChordTvTheme(
    content: @Composable () -> Unit,
) {
    val tvThemeId by TvSettings.tvTheme.collectAsState()
    val tvUiScale by TvSettings.tvUiScale.collectAsState()
    val accentStyle by AppSettings.accentStyle.collectAsState()
    val appBackdropStyle by AppSettings.appBackdropStyle.collectAsState()
    val appFont by AppSettings.appFont.collectAsState()
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsState()
    val reduceAnimation by AppSettings.reduceAnimation.collectAsState()
    val artworkUrl by ReChordAccentBus.currentArtworkUrl.collectAsState()

    val themeOption = AppThemeOption.fromId(tvThemeId)
    val budget = rememberTvGraphicsBudget(
        reduceDynamicBlur = reduceDynamicBlur,
        reduceAnimation = reduceAnimation,
    )

    val seedArgb: Int? = if (accentStyle == AccentStyle.DYNAMIC) {
        rememberArtworkSeedArgb(artworkUrl)
    } else {
        null
    }

    val palette = remember(themeOption, accentStyle, seedArgb) {
        buildTvColorPalette(
            themeOption = themeOption,
            accentStyle = accentStyle,
            artworkSeedArgb = seedArgb,
        )
    }
    val glassTokens = remember(palette, themeOption) {
        buildTvGlassTokens(palette, isOled = themeOption == AppThemeOption.PURE_BLACK)
    }

    val targetAccent = remember(accentStyle, seedArgb) {
        Color(computeAccessibleAccentArgb(accentStyle, darkTheme = true, artworkSeedArgb = seedArgb))
    }
    val targetOnAccent = remember(targetAccent) {
        Color(computeOnAccentArgb(targetAccent.toArgb()))
    }
    val gradient = remember(accentStyle, seedArgb) {
        computeAccentGradientArgbs(accentStyle, darkTheme = true, artworkSeedArgb = seedArgb).map(::Color)
    }
    val accentSpec = if (reduceAnimation || budget.isLowRamDevice) snap<Color>() else tween(360)
    val animatedAccent by animateColorAsState(targetAccent, accentSpec, label = "tvReChordAccent")
    val animatedOnAccent by animateColorAsState(targetOnAccent, accentSpec, label = "tvReChordOnAccent")

    val colorScheme = remember(palette, targetAccent, targetOnAccent) {
        darkColorScheme(
            primary = targetAccent,
            onPrimary = targetOnAccent,
            primaryContainer = palette.surfaceVariant,
            onPrimaryContainer = palette.textPrimary,
            secondary = palette.accentPink,
            onSecondary = targetOnAccent,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceVariant,
            onSurfaceVariant = palette.textSecondary,
            border = palette.borderSubtle,
        )
    }

    // Harmonized standard Compose M3 ColorScheme so :sharedUi components (such as
    // TvSpectrumStage in MATERIAL_YOU mode) never fall back to stock M3 purple.
    val m3ColorScheme = remember(palette, targetAccent, targetOnAccent) {
        androidx.compose.material3.darkColorScheme(
            primary = targetAccent,
            onPrimary = targetOnAccent,
            primaryContainer = palette.surfaceVariant,
            onPrimaryContainer = palette.textPrimary,
            secondary = palette.accentPink,
            onSecondary = targetOnAccent,
            tertiary = palette.accentPurple,
            onTertiary = targetOnAccent,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceVariant,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.borderSubtle,
            outlineVariant = palette.borderSubtle.copy(alpha = 0.6f),
        )
    }

    val typography = remember(palette, appFont) {
        createTvTypography(palette, appFont)
    }
    val typeRamp = remember(appFont) {
        createTvTypeRamp(appFont)
    }
    val fontFamily = remember(appFont) {
        resolveTvFontFamily(appFont)
    }

    // Apply user DPI scale by overriding LocalDensity for the entire TV UI tree
    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, tvUiScale) {
        Density(density = baseDensity.density * tvUiScale, fontScale = baseDensity.fontScale * tvUiScale)
    }

    CompositionLocalProvider(
        LocalTvColors provides palette,
        LocalTvGlassTokens provides glassTokens,
        LocalTvGraphicsBudget provides budget,
        LocalTvFontFamily provides fontFamily,
        LocalTvTypeRamp provides typeRamp,
        LocalReChordAccent provides animatedAccent,
        LocalReChordOnAccent provides animatedOnAccent,
        LocalReChordGradient provides gradient,
        LocalAccentStyle provides accentStyle,
        LocalAppBackdropStyle provides appBackdropStyle,
        LocalDensity provides scaledDensity,
    ) {
        androidx.compose.material3.MaterialTheme(
            colorScheme = m3ColorScheme,
        ) {
            MaterialTheme(
                colorScheme = colorScheme,
                typography = typography,
                content = content,
            )
        }
    }
}
