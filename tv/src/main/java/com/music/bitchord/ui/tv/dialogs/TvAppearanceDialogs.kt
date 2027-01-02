package com.music.bitchord.ui.tv.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.music.bitchord.R
import com.music.bitchord.data.settings.AccentStyle
import com.music.bitchord.data.settings.AppBackdropStyle
import com.music.bitchord.data.settings.AppFont
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.ui.tv.components.TvDialog
import com.music.bitchord.ui.tv.components.TvListRow
import com.music.bitchord.ui.tv.components.tvInitialFocus
import com.music.bitchord.ui.tv.theme.LocalTvGraphicsBudget

@Composable
fun TvAccentStyleDialog(onDismiss: () -> Unit) {
    val current by AppSettings.accentStyle.collectAsState()

    TvDialog(title = stringResource(R.string.accent_color), onDismissRequest = onDismiss) {
        LazyColumn(
            modifier = Modifier.heightIn(min = 340.dp, max = 380.dp),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            items(AccentStyle.entries, key = { it.name }) { style ->
                TvListRow(
                    title = stringResource(accentStyleLabelRes(style)),
                    subtitle = stringResource(accentStyleSubtitleRes(style)),
                    leading = {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(Color(style.swatchArgb)),
                        )
                    },
                    trailingIcon = if (style == current) Icons.Rounded.Check else null,
                    modifier = if (style == current) Modifier.tvInitialFocus() else Modifier,
                    onClick = {
                        AppSettings.setAccentStyle(style)
                        onDismiss()
                    },
                )
            }
        }
    }
}

@Composable
fun TvBackdropDialog(onDismiss: () -> Unit) {
    val current by AppSettings.appBackdropStyle.collectAsState()
    val budget = LocalTvGraphicsBudget.current

    TvDialog(title = stringResource(R.string.app_backdrop), onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.heightIn(min = 240.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            AppBackdropStyle.entries.forEach { style ->
                val subtitle = stringResource(appBackdropSubtitleRes(style)) +
                    if (style == AppBackdropStyle.AMBIENT_MESH && !budget.allowAmbientDrift) {
                        " (Static on this TV / Reduce Motion)"
                    } else {
                        ""
                    }
                TvListRow(
                    title = stringResource(appBackdropLabelRes(style)),
                    subtitle = subtitle,
                    trailingIcon = if (style == current) Icons.Rounded.Check else null,
                    modifier = if (style == current) Modifier.tvInitialFocus() else Modifier,
                    onClick = {
                        AppSettings.setAppBackdropStyle(style)
                        onDismiss()
                    },
                )
            }
        }
    }
}

@Composable
fun TvFontDialog(onDismiss: () -> Unit) {
    val current by AppSettings.appFont.collectAsState()

    TvDialog(title = "Font", onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.heightIn(min = 210.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            AppFont.entries.forEach { font ->
                TvListRow(
                    title = tvFontLabel(font),
                    subtitle = tvFontSubtitle(font),
                    trailingIcon = if (font == current) Icons.Rounded.Check else null,
                    modifier = if (font == current) Modifier.tvInitialFocus() else Modifier,
                    onClick = {
                        AppSettings.setAppFont(font)
                        onDismiss()
                    },
                )
            }
        }
    }
}

fun accentStyleLabelRes(style: AccentStyle): Int = when (style) {
    AccentStyle.RECHORD -> R.string.accent_style_rechord
    AccentStyle.DYNAMIC -> R.string.accent_style_dynamic
    AccentStyle.MONOCHROME -> R.string.accent_style_monochrome
    AccentStyle.WARM_AMBER -> R.string.accent_style_amber
    AccentStyle.STUDIO_COBALT -> R.string.accent_style_cobalt
    AccentStyle.CRIMSON -> R.string.accent_style_crimson
    AccentStyle.EMERALD -> R.string.accent_style_emerald
    AccentStyle.PASTEL_ROSE -> R.string.accent_style_pastel_rose
    AccentStyle.PASTEL_LAVENDER -> R.string.accent_style_pastel_lavender
    AccentStyle.PASTEL_SAGE -> R.string.accent_style_pastel_sage
    AccentStyle.PASTEL_SKY -> R.string.accent_style_pastel_sky
}

fun accentStyleSubtitleRes(style: AccentStyle): Int = when (style) {
    AccentStyle.RECHORD -> R.string.accent_style_rechord_subtitle
    AccentStyle.DYNAMIC -> R.string.accent_style_dynamic_subtitle
    AccentStyle.MONOCHROME -> R.string.accent_style_monochrome_subtitle
    AccentStyle.WARM_AMBER -> R.string.accent_style_amber_subtitle
    AccentStyle.STUDIO_COBALT -> R.string.accent_style_cobalt_subtitle
    AccentStyle.CRIMSON -> R.string.accent_style_crimson_subtitle
    AccentStyle.EMERALD -> R.string.accent_style_emerald_subtitle
    AccentStyle.PASTEL_ROSE -> R.string.accent_style_pastel_rose_subtitle
    AccentStyle.PASTEL_LAVENDER -> R.string.accent_style_pastel_lavender_subtitle
    AccentStyle.PASTEL_SAGE -> R.string.accent_style_pastel_sage_subtitle
    AccentStyle.PASTEL_SKY -> R.string.accent_style_pastel_sky_subtitle
}

fun appBackdropLabelRes(style: AppBackdropStyle): Int = when (style) {
    AppBackdropStyle.AMBIENT_MESH -> R.string.app_backdrop_ambient
    AppBackdropStyle.GRADIENT -> R.string.app_backdrop_gradient
    AppBackdropStyle.NONE -> R.string.app_backdrop_none
}

fun appBackdropSubtitleRes(style: AppBackdropStyle): Int = when (style) {
    AppBackdropStyle.AMBIENT_MESH -> R.string.app_backdrop_subtitle_ambient
    AppBackdropStyle.GRADIENT -> R.string.app_backdrop_subtitle_gradient
    AppBackdropStyle.NONE -> R.string.app_backdrop_subtitle_none
}

fun tvFontLabel(font: AppFont): String = when (font) {
    AppFont.DEFAULT -> "Default"
    AppFont.LEGACY -> "Legacy"
    AppFont.SIGLO -> "Siglo"
}

private fun tvFontSubtitle(font: AppFont): String = when (font) {
    AppFont.DEFAULT -> "SF Pro Display · Balanced spacing"
    AppFont.LEGACY -> "SF Pro Display · Heavier, tighter cut"
    AppFont.SIGLO -> "Siglo · Neogrotesk sans serif"
}
