package com.music.bitchord.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Typography
import com.music.bitchord.wear.R

/**
 * SF Pro Display, as on the phone — subset to Latin for the watch (the phone's
 * files are 2.3 MB a weight; these are ~50 KB). Anything outside the subset, a
 * Hindi or Japanese title, falls back to the system face glyph by glyph.
 */
val SFPro = FontFamily(
    Font(R.font.sf_pro_display_regular, FontWeight.W400),
    Font(R.font.sf_pro_display_medium, FontWeight.W500),
    Font(R.font.sf_pro_display_semibold, FontWeight.W600),
    Font(R.font.sf_pro_display_bold, FontWeight.W700),
)

/**
 * What the player and its lists are drawn in: the phone player's ink, taken from
 * the cover (its LocalPlayerAccent) and sent over. White without one.
 */
val LocalInk = compositionLocalOf { Color.White }

/** How far [LocalInk] is let down for each job, as the phone's player does it. */
object InkAlpha {
    /** The artist under the title. */
    const val SECONDARY = 0.74f
    const val DISABLED = 0.32f

    /** The fill of a round button or a cell. */
    const val FILL = 0.13f
    const val FILL_PRESSED = 0.24f

    /** The unfilled part of a ring or bar. */
    const val TRACK = 0.22f
}

/** A list row's text over the mesh, as the phone's queue sets it. */
val RowText = Color.White.copy(alpha = 0.92f)
val RowSubText = Color.White.copy(alpha = 0.55f)

/** Secondary text on black: the phone's onSurfaceVariant. */
val Secondary = Color(0xFF8E8E93)

/** Spaced as the phone's scale is: open at the small sizes, closing as they grow. */
object WearType {
    val title = TextStyle(fontFamily = SFPro, fontWeight = FontWeight.W600, fontSize = 15.sp, letterSpacing = 0.05.sp)
    val subtitle = TextStyle(fontFamily = SFPro, fontWeight = FontWeight.W400, fontSize = 13.sp, letterSpacing = 0.3.sp)
    val header = TextStyle(fontFamily = SFPro, fontWeight = FontWeight.W600, fontSize = 17.sp, letterSpacing = (-0.1).sp)
    val row = TextStyle(fontFamily = SFPro, fontWeight = FontWeight.W500, fontSize = 14.sp, letterSpacing = 0.1.sp)
    val rowSub = TextStyle(fontFamily = SFPro, fontWeight = FontWeight.W400, fontSize = 12.sp, letterSpacing = 0.25.sp)
    val button = TextStyle(fontFamily = SFPro, fontWeight = FontWeight.W600, fontSize = 14.sp, letterSpacing = 0.1.sp)
    val caption = TextStyle(fontFamily = SFPro, fontWeight = FontWeight.W500, fontSize = 11.sp, letterSpacing = 0.3.sp)
}

@Composable
fun BitChordWearTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ColorScheme(
            primary = Color.White,
            onPrimary = Color.Black,
            background = Color.Black,
            onBackground = Color.White,
            onSurface = Color.White,
            onSurfaceVariant = Secondary,
            surfaceContainer = Color(0xFF141416),
        ),
        typography = Typography(defaultFontFamily = SFPro),
        content = content,
    )
}
