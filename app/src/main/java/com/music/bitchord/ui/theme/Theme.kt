package com.music.bitchord.ui.theme

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.settings.AccentStyle
import com.music.bitchord.data.settings.AppFont
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.ReChordBrandColors
import com.music.bitchord.data.settings.computeAccentGradientArgbs
import com.music.bitchord.data.settings.computeAccessibleAccentArgb
import com.music.bitchord.data.settings.computeHarmonizedSurfacePalette
import com.music.bitchord.data.settings.computeOnAccentArgb
import com.music.bitchord.ui.components.chrome.liquidGlassRim
import com.music.bitchord.ui.components.glass.GlassRimDecorator
import com.music.bitchord.ui.components.glass.LocalGlassBlurAllowed
import com.music.bitchord.ui.components.glass.LocalGlassRimDecorator
import com.music.bitchord.ui.player.automix.rememberArtworkSeedArgb

// Apple Music's signature red. No longer the primary accent, but kept for the
// spots (Replay's rank badge) that want that specific red regardless of theme.
val AccentRed = Color(0xFFFA2D48)

private val DarkColors = darkColorScheme(
    primary = Color.White,
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF2C2C2E),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFFD1D1D6),
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF242426),
    onSecondaryContainer = Color.White,
    tertiary = Color(0xFFAEAEB2),
    onTertiary = Color.Black,
    tertiaryContainer = Color(0xFF1C1C1E),
    onTertiaryContainer = Color.White,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color(0xFF0D0D0F),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1C1C1E),
    onSurfaceVariant = Color(0xFF8E8E93),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0D0D0F),
    surfaceContainer = Color(0xFF141416),
    surfaceContainerHigh = Color(0xFF1C1C1E),
    surfaceContainerHighest = Color(0xFF242426),
    outline = Color(0xFF2C2C2E),
)

// Pure black on OLED panels while preserving readable outlines and on-surface text.
private val AmoledColors = DarkColors.copy(
    surface = Color.Black,
    surfaceVariant = Color.Black,
    surfaceContainer = Color.Black,
    surfaceContainerLow = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerHigh = Color.Black,
    surfaceContainerHighest = Color.Black,
    surfaceDim = Color.Black,
    surfaceBright = Color.Black,
)

private val LightColors = lightColorScheme(
    primary = Color.Black,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE5E5EA),
    onPrimaryContainer = Color.Black,
    secondary = Color(0xFF3A3A3C),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFECECF0),
    onSecondaryContainer = Color.Black,
    tertiary = Color(0xFF636366),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF2F2F7),
    onTertiaryContainer = Color.Black,
    background = Color.White,
    onBackground = Color.Black,
    surface = Color(0xFFF7F7F9),
    onSurface = Color.Black,
    surfaceVariant = Color(0xFFF2F2F7),
    onSurfaceVariant = Color(0xFF6E6E73),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F7F9),
    surfaceContainer = Color(0xFFF2F2F7),
    surfaceContainerHigh = Color(0xFFECECF0),
    surfaceContainerHighest = Color(0xFFE5E5EA),
    outline = Color(0xFFE5E5EA),
)

// ReChord default Burgundy Wine & Mauve dark scheme — crisp #F7F2F4 text (>16:1 contrast).
private val ReChordDarkColors = darkColorScheme(
    primary = Color(ReChordBrandColors.OBSIDIAN_ON_SURFACE),
    onPrimary = Color(ReChordBrandColors.OBSIDIAN_BG),
    primaryContainer = Color(ReChordBrandColors.OBSIDIAN_CONTAINER_HIGHEST),
    onPrimaryContainer = Color(ReChordBrandColors.OBSIDIAN_ON_SURFACE),
    secondary = Color(0xFFE6D4DC),
    onSecondary = Color(ReChordBrandColors.OBSIDIAN_BG),
    secondaryContainer = Color(ReChordBrandColors.OBSIDIAN_CONTAINER_HIGH),
    onSecondaryContainer = Color(ReChordBrandColors.OBSIDIAN_ON_SURFACE),
    tertiary = Color(ReChordBrandColors.OBSIDIAN_ON_SURFACE_VARIANT),
    onTertiary = Color(ReChordBrandColors.OBSIDIAN_BG),
    tertiaryContainer = Color(ReChordBrandColors.OBSIDIAN_CONTAINER),
    onTertiaryContainer = Color(ReChordBrandColors.OBSIDIAN_ON_SURFACE),
    background = Color(ReChordBrandColors.OBSIDIAN_BG),
    onBackground = Color(ReChordBrandColors.OBSIDIAN_ON_SURFACE),
    surface = Color(ReChordBrandColors.OBSIDIAN_SURFACE),
    onSurface = Color(ReChordBrandColors.OBSIDIAN_ON_SURFACE),
    surfaceVariant = Color(ReChordBrandColors.OBSIDIAN_CONTAINER_HIGH),
    onSurfaceVariant = Color(ReChordBrandColors.OBSIDIAN_ON_SURFACE_VARIANT),
    surfaceContainerLowest = Color(ReChordBrandColors.OBSIDIAN_BG),
    surfaceContainerLow = Color(ReChordBrandColors.OBSIDIAN_SURFACE),
    surfaceContainer = Color(ReChordBrandColors.OBSIDIAN_CONTAINER),
    surfaceContainerHigh = Color(ReChordBrandColors.OBSIDIAN_CONTAINER_HIGH),
    surfaceContainerHighest = Color(ReChordBrandColors.OBSIDIAN_CONTAINER_HIGHEST),
    outline = Color(ReChordBrandColors.OBSIDIAN_OUTLINE),
    outlineVariant = Color(0xFF2B2026),
)

// Pure #000000 OLED surfaces paired with ReChord's warm-white ink and subtle burgundy-tinted outline.
private val ReChordAmoledColors = ReChordDarkColors.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceVariant = Color.Black,
    surfaceContainer = Color.Black,
    surfaceContainerLow = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerHigh = Color.Black,
    surfaceContainerHighest = Color.Black,
    surfaceDim = Color.Black,
    surfaceBright = Color.Black,
)

// Warm alabaster Light scheme matching ReChord's Burgundy Wine & Mauve tone (>16:1 contrast).
private val ReChordLightColors = lightColorScheme(
    primary = Color(ReChordBrandColors.LIGHT_ON_SURFACE),
    onPrimary = Color.White,
    primaryContainer = Color(ReChordBrandColors.LIGHT_CONTAINER_HIGHEST),
    onPrimaryContainer = Color(ReChordBrandColors.LIGHT_ON_SURFACE),
    secondary = Color(0xFF47353E),
    onSecondary = Color.White,
    secondaryContainer = Color(ReChordBrandColors.LIGHT_CONTAINER_HIGH),
    onSecondaryContainer = Color(ReChordBrandColors.LIGHT_ON_SURFACE),
    tertiary = Color(ReChordBrandColors.LIGHT_ON_SURFACE_VARIANT),
    onTertiary = Color.White,
    tertiaryContainer = Color(ReChordBrandColors.LIGHT_CONTAINER),
    onTertiaryContainer = Color(ReChordBrandColors.LIGHT_ON_SURFACE),
    background = Color(ReChordBrandColors.LIGHT_BG),
    onBackground = Color(ReChordBrandColors.LIGHT_ON_SURFACE),
    surface = Color(ReChordBrandColors.LIGHT_SURFACE),
    onSurface = Color(ReChordBrandColors.LIGHT_ON_SURFACE),
    surfaceVariant = Color(ReChordBrandColors.LIGHT_CONTAINER),
    onSurfaceVariant = Color(ReChordBrandColors.LIGHT_ON_SURFACE_VARIANT),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(ReChordBrandColors.LIGHT_CONTAINER_LOW),
    surfaceContainer = Color(ReChordBrandColors.LIGHT_CONTAINER),
    surfaceContainerHigh = Color(ReChordBrandColors.LIGHT_CONTAINER_HIGH),
    surfaceContainerHighest = Color(ReChordBrandColors.LIGHT_CONTAINER_HIGHEST),
    outline = Color(ReChordBrandColors.LIGHT_OUTLINE),
    outlineVariant = Color(0xFFEADCE2),
)

/**
 * SF Pro Display, the face Apple Music itself is set in, drawn one weight
 * lighter than it is asked for.
 *
 * Measured against Apple Music's own screens, every weight here came out a
 * cut heavier than the same text there: its titles are Semibold where these
 * asked for Bold, its metadata Medium where these asked for Semibold. The
 * shift is made once, in the family, so it reaches the type scale and every
 * weight set in place alike and keeps the steps between them: Heavy draws
 * Bold, Bold draws Semibold, Semibold draws Medium, Medium draws Regular.
 * Regular stays Regular — no lighter cut is bundled, and Apple's body text is
 * Regular too. A FontWeight in this app therefore names the step it sits at in
 * the scale, not the cut it draws.
 *
 * Compose synthesises nothing, so a weight outside these falls back to the
 * nearest one listed.
 */
val SFProDisplay = FontFamily(
    Font(R.font.sf_pro_display_regular, FontWeight.W400),
    Font(R.font.sf_pro_display_regular, FontWeight.W500),
    Font(R.font.sf_pro_display_medium, FontWeight.W600),
    Font(R.font.sf_pro_display_semibold, FontWeight.W700),
    Font(R.font.sf_pro_display_bold, FontWeight.W800),
)

/*
 * Letter spacing measured off Apple Music's own screens: the spacing the
 * bundled Display cut needs, at the weight it draws, to set a line to the
 * width Apple sets it. Apple sets text under 20pt in SF Pro Text, which is
 * spaced looser than Display, so the small sizes open up — about +0.25 to
 * +0.4 at 12 to 14 — and the spacing closes as the size grows, to just under
 * nothing for semibold titles at 18 to 24. The large titles had nothing to
 * measure against and follow the same trend.
 */
private val BitChordTypography = Typography(
    displayLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 34.sp, letterSpacing = (-0.5).sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 30.sp, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.W700, fontSize = 22.sp, letterSpacing = (-0.25).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.W700, fontSize = 20.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 16.sp, letterSpacing = 0.05.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.W400, fontSize = 16.sp, letterSpacing = 0.2.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.W400, fontSize = 14.sp, letterSpacing = 0.3.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 12.sp, letterSpacing = 0.25.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.W600, fontSize = 11.sp, letterSpacing = 0.3.sp),
).withFamily(SFProDisplay)

/**
 * SF Pro Display as the app first shipped it, before [SFProDisplay] moved every
 * weight a cut lighter: each weight draws its own cut, Heavy included. Kept for
 * [AppFont.LEGACY].
 */
val SFProDisplayLegacy = FontFamily(
    Font(R.font.sf_pro_display_regular, FontWeight.W400),
    Font(R.font.sf_pro_display_medium, FontWeight.W500),
    Font(R.font.sf_pro_display_semibold, FontWeight.W600),
    Font(R.font.sf_pro_display_bold, FontWeight.W700),
    Font(R.font.sf_pro_display_heavy, FontWeight.W800),
)

// Heavy, tight typography — the original scale [AppFont.LEGACY] restores.
private val LegacyTypography = Typography(
    displayLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 34.sp, letterSpacing = (-0.8).sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 30.sp, letterSpacing = (-0.7).sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.W700, fontSize = 22.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.W700, fontSize = 20.sp, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 16.sp, letterSpacing = (-0.2).sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.W400, fontSize = 16.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.W400, fontSize = 14.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 12.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.W600, fontSize = 11.sp),
).withFamily(SFProDisplayLegacy)

/**
 * Siglo, drawn at its true weights.
 *
 * Unlike [SFProDisplay], which shifts every weight one cut lighter, Siglo maps
 * each [FontWeight] straight to the cut of the same name so the family draws
 * its own design rather than an SF Pro approximation.
 */
val Siglo = FontFamily(
    Font(R.font.siglo_regular, FontWeight.W400),
    Font(R.font.siglo_medium, FontWeight.W500),
    Font(R.font.siglo_semibold, FontWeight.W600),
    Font(R.font.siglo_bold, FontWeight.W700),
    Font(R.font.siglo_extrabold, FontWeight.W800),
    Font(R.font.siglo_black, FontWeight.W900),
)

// Same scale as [BitChordTypography], set in [Siglo].
private val SigloTypography = Typography(
    displayLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 34.sp, letterSpacing = (-0.5).sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 30.sp, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.W700, fontSize = 22.sp, letterSpacing = (-0.25).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.W700, fontSize = 20.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 16.sp, letterSpacing = 0.05.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.W400, fontSize = 16.sp, letterSpacing = 0.2.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.W400, fontSize = 14.sp, letterSpacing = 0.3.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 12.sp, letterSpacing = 0.25.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.W600, fontSize = 11.sp, letterSpacing = 0.3.sp),
).withFamily(Siglo)

/** Applies [family] to every style in the scale, so nothing is left on Roboto. */
private fun Typography.withFamily(family: FontFamily) = Typography(
    displayLarge = displayLarge.copy(fontFamily = family),
    displayMedium = displayMedium.copy(fontFamily = family),
    displaySmall = displaySmall.copy(fontFamily = family),
    headlineLarge = headlineLarge.copy(fontFamily = family),
    headlineMedium = headlineMedium.copy(fontFamily = family),
    headlineSmall = headlineSmall.copy(fontFamily = family),
    titleLarge = titleLarge.copy(fontFamily = family),
    titleMedium = titleMedium.copy(fontFamily = family),
    titleSmall = titleSmall.copy(fontFamily = family),
    bodyLarge = bodyLarge.copy(fontFamily = family),
    bodyMedium = bodyMedium.copy(fontFamily = family),
    bodySmall = bodySmall.copy(fontFamily = family),
    labelLarge = labelLarge.copy(fontFamily = family),
    labelMedium = labelMedium.copy(fontFamily = family),
    labelSmall = labelSmall.copy(fontFamily = family),
)

@Composable
fun BitChordTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    font: AppFont = AppFont.DEFAULT,
    amoled: Boolean = false,
    accentStyle: AccentStyle = AccentStyle.MONOCHROME,
    accentColor: Color = Color.Unspecified,
    onAccentColor: Color = Color.Unspecified,
    content: @Composable () -> Unit,
) {
    val useMonochromeSurfaces = accentStyle == AccentStyle.MONOCHROME
    val baseScheme = when {
        amoled && useMonochromeSurfaces -> AmoledColors
        amoled -> ReChordAmoledColors
        darkTheme && useMonochromeSurfaces -> DarkColors
        darkTheme -> ReChordDarkColors
        useMonochromeSurfaces -> LightColors
        else -> ReChordLightColors
    }
    val scheme = remember(baseScheme, useMonochromeSurfaces, accentColor, onAccentColor, amoled, darkTheme) {
        if (!useMonochromeSurfaces && accentColor != Color.Unspecified && onAccentColor != Color.Unspecified) {
            if (amoled) {
                baseScheme.copy(
                    primary = accentColor,
                    onPrimary = onAccentColor,
                    primaryContainer = Color.Black,
                    onPrimaryContainer = baseScheme.onPrimaryContainer,
                    outline = lerp(baseScheme.outline, accentColor, 0.22f),
                    outlineVariant = lerp(baseScheme.outlineVariant, accentColor, 0.16f),
                )
            } else {
                val surfaces = computeHarmonizedSurfacePalette(accentColor.toArgb(), darkTheme)
                val onSurface = Color(surfaces.onSurface)
                val containerHighest = Color(surfaces.containerHighest)
                baseScheme.copy(
                    primary = accentColor,
                    onPrimary = onAccentColor,
                    primaryContainer = lerp(containerHighest, accentColor, if (darkTheme) 0.18f else 0.12f),
                    onPrimaryContainer = onSurface,
                    secondaryContainer = Color(surfaces.containerHigh),
                    onSecondaryContainer = onSurface,
                    tertiaryContainer = Color(surfaces.container),
                    onTertiaryContainer = onSurface,
                    background = Color(surfaces.background),
                    onBackground = onSurface,
                    surface = Color(surfaces.surface),
                    onSurface = onSurface,
                    surfaceVariant = Color(surfaces.containerHigh),
                    onSurfaceVariant = Color(surfaces.onSurfaceVariant),
                    surfaceContainerLowest = Color(surfaces.background),
                    surfaceContainerLow = Color(surfaces.containerLow),
                    surfaceContainer = Color(surfaces.container),
                    surfaceContainerHigh = Color(surfaces.containerHigh),
                    surfaceContainerHighest = containerHighest,
                    outline = Color(surfaces.outline),
                    outlineVariant = Color(surfaces.outlineVariant),
                )
            }
        } else {
            baseScheme
        }
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = when (font) {
            AppFont.DEFAULT -> BitChordTypography
            AppFont.LEGACY -> LegacyTypography
            AppFont.SIGLO -> SigloTypography
        },
    ) {
        CompositionLocalProvider(LocalContentColor provides scheme.onBackground) {
            content()
        }
    }
}

private object LiquidGlassRimDecorator : GlassRimDecorator {
    @Composable
    override fun apply(modifier: Modifier, shape: CornerBasedShape): Modifier =
        modifier.liquidGlassRim(shape)
}

/**
 * Phone/tablet theme root wrapping [BitChordTheme] with live [LocalReChordAccent],
 * [LocalReChordOnAccent], [LocalReChordGradient], [LocalAccentStyle],
 * [LocalGlassRimDecorator], and [LocalGlassBlurAllowed] providers.
 *
 * Kept outside `MainActivity.BitChordApp` so dynamic accent state adds zero locals or
 * DEX registers to `BitChordApp`, and backed by `compositionLocalOf` so smooth color
 * transitions only recompose leaves that read the accent.
 */
@Composable
fun ReChordThemeHost(
    darkTheme: Boolean = isSystemInDarkTheme(),
    font: AppFont = AppFont.DEFAULT,
    amoled: Boolean = false,
    content: @Composable () -> Unit,
) {
    val accentStyle by AppSettings.accentStyle.collectAsStateWithLifecycle()
    val appBackdropStyle by AppSettings.appBackdropStyle.collectAsStateWithLifecycle()
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val artworkUrl by ReChordAccentBus.currentArtworkUrl.collectAsStateWithLifecycle()

    val seedArgb: Int? = if (accentStyle == AccentStyle.DYNAMIC) {
        rememberArtworkSeedArgb(artworkUrl)
    } else {
        null
    }

    val targetAccent = remember(accentStyle, darkTheme, seedArgb) {
        Color(computeAccessibleAccentArgb(accentStyle, darkTheme, seedArgb))
    }
    val targetOnAccent = remember(targetAccent) {
        Color(computeOnAccentArgb(targetAccent.toArgb()))
    }
    val gradient = remember(accentStyle, darkTheme, seedArgb) {
        computeAccentGradientArgbs(accentStyle, darkTheme, seedArgb).map(::Color)
    }

    val colorSpec = if (reduceAnimation) snap<Color>() else tween(360)
    val animatedAccent by animateColorAsState(targetAccent, colorSpec, label = "rechordAccent")
    val animatedOnAccent by animateColorAsState(targetOnAccent, colorSpec, label = "rechordOnAccent")

    // Pass the discrete target colors into MaterialTheme's static ColorScheme so smooth
    // animatedAccent transitions never trigger full-tree recomposition on every frame;
    // leaves wanting smooth color fades read LocalReChordAccent / LocalReChordOnAccent.
    BitChordTheme(
        darkTheme = darkTheme,
        font = font,
        amoled = amoled,
        accentStyle = accentStyle,
        accentColor = targetAccent,
        onAccentColor = targetOnAccent,
    ) {
        CompositionLocalProvider(
            LocalAccentStyle provides accentStyle,
            LocalAppBackdropStyle provides appBackdropStyle,
            LocalReChordAccent provides animatedAccent,
            LocalReChordOnAccent provides animatedOnAccent,
            LocalReChordGradient provides gradient,
            LocalGlassRimDecorator provides LiquidGlassRimDecorator,
            LocalGlassBlurAllowed provides !reduceDynamicBlur,
        ) {
            content()
        }
    }
}

/**
 * Draws the status and navigation bar glyphs dark or light.
 *
 * `enableEdgeToEdge()` decides this from the *system* dark-mode setting, which
 * is the wrong input the moment the in-app theme disagrees with it: Light theme
 * on a phone in dark mode left white icons on a white bar, invisible. The bars
 * have to follow the content the app is actually painting. The player supplies
 * its own stable light-icon value and paints contrast behind it; every other
 * surface follows the theme. Hence a parameter rather than reading it here.
 */
@Composable
fun SystemBarIcons(dark: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    val window = findWindow(view) ?: return
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = dark
            isAppearanceLightNavigationBars = dark
        }
    }
}

