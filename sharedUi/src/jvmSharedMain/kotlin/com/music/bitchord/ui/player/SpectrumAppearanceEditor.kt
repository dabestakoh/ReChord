package com.music.bitchord.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.settings.SpectrumAppearance
import com.music.bitchord.data.settings.SpectrumColorMode
import com.music.bitchord.data.settings.SpectrumStyle
import com.music.bitchord.sharedui.resources.*
import com.music.bitchord.ui.components.glass.IosSwitch
import com.music.bitchord.ui.components.glass.LANDSCAPE_ASPECT_TOLERANCE
import com.music.bitchord.ui.player.layouts.spectrum.SpectrumCanvas
import com.music.bitchord.ui.player.layouts.spectrum.SpectrumMeterState
import com.music.bitchord.ui.player.layouts.spectrum.resolveSpectrumColors
import com.music.bitchord.ui.theme.rememberArtworkPlayerAnalysis
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val SPECTRUM_CUSTOM_SWATCHES = listOf(
    0xFF00E5FF.toInt(),
    0xFF448AFF.toInt(),
    0xFF7C4DFF.toInt(),
    0xFFFF4081.toInt(),
    0xFFFF5252.toInt(),
    0xFFFFAB40.toInt(),
    0xFF69F0AE.toInt(),
    0xFFE0E0E0.toInt(),
)

/** Appearance editor for the Spectrum Now Playing layout (color mode, style, custom swatch, peak hold). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpectrumAppearanceEditor(
    value: SpectrumAppearance,
    onChange: (SpectrumAppearance) -> Unit,
    artwork: String?,
    modifier: Modifier = Modifier,
    availableHeight: Dp? = null,
    bottomContentPadding: Dp = 0.dp,
) {
    val palette = rememberArtworkPlayerAnalysis(artwork).accent
    val activePalette = palette ?: MaterialTheme.colorScheme.primary
    val backdropBase = Color(0xFF141417)
    val backdropTint = lerp(backdropBase, activePalette, 0.34f)
    val previewMeter = remember { SpectrumMeterState().apply { seedPreview() } }
    val (topColor, bottomColor) = resolveSpectrumColors(value, activePalette, activePalette)

    val showcase: @Composable (Modifier) -> Unit = { cardModifier ->
        Box(
            cardModifier
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.verticalGradient(listOf(backdropTint, backdropBase)))
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
                .padding(horizontal = 18.dp, vertical = 20.dp),
        ) {
            SpectrumCanvas(
                meter = previewMeter,
                appearance = value,
                topColor = topColor,
                bottomColor = bottomColor,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    val section: @Composable (StringResource, @Composable () -> Unit) -> Unit = { title, content ->
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(title),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
            )
            content()
        }
    }

    val controls: @Composable (Modifier) -> Unit = { colModifier ->
        Column(
            modifier = colModifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            section(Res.string.spectrum_color_mode) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SpectrumColorMode.entries.forEach { mode ->
                        val label = when (mode) {
                            SpectrumColorMode.MONOCHROME -> Res.string.spectrum_color_monochrome
                            SpectrumColorMode.ALBUM_ART -> Res.string.spectrum_color_album
                            SpectrumColorMode.MATERIAL_YOU -> Res.string.spectrum_color_material_you
                            SpectrumColorMode.CUSTOM -> Res.string.spectrum_color_custom
                        }
                        SpectrumOptionPill(
                            label = stringResource(label),
                            selected = value.colorMode == mode,
                            onClick = { onChange(value.copy(colorMode = mode)) },
                        )
                    }
                }
            }

            if (value.colorMode == SpectrumColorMode.CUSTOM) {
                section(Res.string.spectrum_color_custom) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SPECTRUM_CUSTOM_SWATCHES.forEach { argb ->
                            val isSelected = value.customColor == argb
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb))
                                    .border(
                                        width = if (isSelected) 2.5.dp else 1.dp,
                                        color = if (isSelected) Color.White else Color.White.copy(alpha = 0.25f),
                                        shape = CircleShape,
                                    )
                                    .semantics { selected = isSelected }
                                    .clickable(role = Role.RadioButton) {
                                        onChange(value.copy(customColor = argb))
                                    },
                            )
                        }
                    }
                }
            }

            section(Res.string.spectrum_style) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SpectrumStyle.entries.forEach { style ->
                        val label = when (style) {
                            SpectrumStyle.BARS -> Res.string.spectrum_style_bars
                            SpectrumStyle.LED_SEGMENTS -> Res.string.spectrum_style_led
                            SpectrumStyle.MIRROR -> Res.string.spectrum_style_mirror
                        }
                        SpectrumOptionPill(
                            label = stringResource(label),
                            selected = value.style == style,
                            onClick = { onChange(value.copy(style = style)) },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                    .clickable { onChange(value.copy(showPeakHold = !value.showPeakHold)) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(Res.string.spectrum_peak_hold),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                IosSwitch(
                    checked = value.showPeakHold,
                    onCheckedChange = { onChange(value.copy(showPeakHold = it)) },
                )
            }
            if (bottomContentPadding > 0.dp) Spacer(Modifier.height(bottomContentPadding))
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val isLandscape = maxWidth > maxHeight * LANDSCAPE_ASPECT_TOLERANCE && maxWidth >= 520.dp
        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (availableHeight != null) Modifier.height(availableHeight) else Modifier)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                showcase(Modifier.weight(0.45f).fillMaxHeight())
                controls(Modifier.weight(0.55f).fillMaxHeight())
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                showcase(Modifier.fillMaxWidth().height(160.dp))
                controls(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun SpectrumOptionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            maxLines = 1,
            softWrap = false,
        )
    }
}
