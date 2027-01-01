package com.music.bitchord.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.music.bitchord.R
import com.music.bitchord.data.settings.AccentStyle
import com.music.bitchord.data.settings.ReChordBrandColors
import com.music.bitchord.data.settings.computeOnAccentArgb
import com.music.bitchord.ui.icons.SfIcons

/**
 * Horizontally scrollable accent & brand color scheme selector in Settings > Appearance.
 *
 * Uses `>= 48.dp` touch targets and single-line ellipsized labels so narrow 320dp DAPs
 * and 2.0x system font scaling remain crisp without clipping.
 */
@Composable
internal fun AccentStylePickerRow(
    selected: AccentStyle,
    onSelect: (AccentStyle) -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    SettingsRow(
        icon = SfIcons.Appearance,
        title = stringResource(R.string.accent_color),
        subtitle = selected.localizedDescription(),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        for (style in AccentStyle.entries) {
            AccentSwatchItem(
                style = style,
                isSelected = style == selected,
                isDark = isDark,
                onClick = { onSelect(style) },
            )
        }
    }
}

@Composable
private fun AccentSwatchItem(
    style: AccentStyle,
    isSelected: Boolean,
    isDark: Boolean,
    onClick: () -> Unit,
) {
    val label = style.localizedLabel()
    val ringColor = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Transparent
    val swatchBg = swatchBrush(style, isDark)
    val checkTint = when (style) {
        AccentStyle.RECHORD, AccentStyle.DYNAMIC -> Color.White
        AccentStyle.MONOCHROME -> if (isDark) Color.Black else Color.White
        else -> Color(computeOnAccentArgb(style.swatchArgb))
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .widthIn(min = 56.dp, max = 84.dp)
            .clip(RoundedCornerShape(12.dp))
            .semantics { this.selected = isSelected }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .border(2.dp, ringColor, CircleShape)
                .padding(4.dp)
                .clip(CircleShape)
                .background(swatchBg),
            contentAlignment = Alignment.Center,
        ) {
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(
                            if (style == AccentStyle.DYNAMIC) {
                                Color.Black.copy(alpha = 0.34f)
                            } else {
                                Color.Transparent
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = checkTint,
                        modifier = Modifier.size(16.dp),
                    )
                }
            } else if (style == AccentStyle.DYNAMIC) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.30f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = SfIcons.AutoAwesome,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (isSelected) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun swatchBrush(style: AccentStyle, isDark: Boolean): Brush = when (style) {
    AccentStyle.RECHORD -> Brush.linearGradient(
        listOf(
            Color(ReChordBrandColors.SPECTRUM_VIOLET),
            Color(ReChordBrandColors.SPECTRUM_FUCHSIA),
            Color(ReChordBrandColors.SPECTRUM_ROSE),
        ),
    )
    AccentStyle.DYNAMIC -> Brush.sweepGradient(
        listOf(
            Color(ReChordBrandColors.SPECTRUM_FUCHSIA),
            Color(0xFF3B82F6),
            Color(0xFF10B981),
            Color(0xFFF59E0B),
            Color(0xFFF43F5E),
            Color(ReChordBrandColors.SPECTRUM_FUCHSIA),
        ),
    )
    AccentStyle.MONOCHROME -> {
        val c = if (isDark) Color.White else Color.Black
        Brush.linearGradient(listOf(c, c.copy(alpha = 0.72f)))
    }
    else -> {
        val c = Color(style.swatchArgb)
        Brush.linearGradient(listOf(c, c))
    }
}

@Composable
private fun AccentStyle.localizedLabel(): String = stringResource(
    when (this) {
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
    },
)

@Composable
private fun AccentStyle.localizedDescription(): String = stringResource(
    when (this) {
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
    },
)
