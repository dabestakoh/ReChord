package com.music.bitchord.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.TurntableMaterial
import com.music.bitchord.data.settings.TurntableMotion
import com.music.bitchord.data.settings.TurntablePreset
import com.music.bitchord.data.settings.TurntableStyle
import com.music.bitchord.data.settings.TurntableTexture
import com.music.bitchord.ui.player.VinylAppearanceEditor
import com.music.bitchord.ui.player.VinylColorDot
import com.music.bitchord.ui.player.VinylShowcase
import com.music.bitchord.widget.VinylWidgetArt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The look of the vinyl widget: its turntable, then its record.
 *
 * The record's half is the Now Playing one's own editor, given this style to edit.
 * Every change is saved as it is made, and the widget follows.
 */
@Composable
internal fun TurntableStyleEditor(
    artwork: String?,
    modifier: Modifier = Modifier,
    availableHeight: Dp? = null,
    bottomContentPadding: Dp = 0.dp,
) {
    val style by AppSettings.turntableStyle.collectAsStateWithLifecycle()
    VinylAppearanceEditor(
        value = style.record,
        onChange = { AppSettings.setTurntableStyle(style.copy(record = it)) },
        artwork = artwork,
        modifier = modifier,
        availableHeight = availableHeight,
        bottomContentPadding = bottomContentPadding,
        preview = { TurntablePreview(style, artwork, it) },
        leadingControls = { TurntableControls(style) },
    )
}

/** The widget's own turntable, with the record turning on it. */
@Composable
private fun TurntablePreview(style: TurntableStyle, artwork: String?, modifier: Modifier) {
    val context = LocalContext.current
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val width = maxWidth.value
        val height = maxHeight.value.coerceAtMost(MAX_PREVIEW_DP)
        val body by produceState<ImageBitmap?>(null, style.material, style.texture, style.color, width, height) {
            value = withContext(Dispatchers.Default) {
                VinylWidgetArt.plinth(context, width, height, style).asImageBitmap()
            }
        }
        body?.let {
            Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        }
        Box(Modifier.padding(14.dp).aspectRatio(1.15f)) {
            VinylShowcase(style.record, artwork, Modifier.fillMaxSize())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TurntableControls(style: TurntableStyle) {
    val motion by AppSettings.turntableMotion.collectAsStateWithLifecycle()
    val edit = AppSettings::setTurntableStyle
    Chips(
        R.string.turntable_presets, TurntablePreset.entries, TurntablePreset.matching(style), TurntablePreset::label,
    ) { edit(it.style) }
    Chips(R.string.turntable_motion, TurntableMotion.entries, motion, TurntableMotion::label, AppSettings::setTurntableMotion)
    Text(
        stringResource(R.string.turntable_motion_note),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Chips(R.string.turntable_material, TurntableMaterial.entries, style.material, TurntableMaterial::label) {
        edit(style.copy(material = it))
    }
    Chips(R.string.turntable_texture, TurntableTexture.entries, style.texture, TurntableTexture::label) {
        edit(style.copy(texture = it))
    }
    Section(R.string.turntable_color) {
        for (color in SWATCHES) {
            VinylColorDot(
                color = Color(color),
                label = "#%06X".format(color and 0xFFFFFF),
                selected = style.color == color,
                onClick = { edit(style.copy(color = color)) },
            )
        }
    }
}

@Composable
private fun <T> Chips(
    @StringRes title: Int,
    options: List<T>,
    selected: T?,
    label: (T) -> Int,
    onSelect: (T) -> Unit,
) = Section(title) {
    for (option in options) {
        FilterChip(
            selected = option == selected,
            onClick = { onSelect(option) },
            label = { Text(stringResource(label(option))) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Section(@StringRes title: Int, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) { content() }
    }
}

private fun TurntablePreset.label(): Int = when (this) {
    TurntablePreset.WALNUT -> R.string.turntable_preset_walnut
    TurntablePreset.OAK -> R.string.turntable_preset_oak
    TurntablePreset.STUDIO_BLACK -> R.string.turntable_preset_studio_black
    TurntablePreset.SILVER -> R.string.turntable_preset_silver
    TurntablePreset.MARBLE -> R.string.turntable_preset_marble
    TurntablePreset.RETRO_CREAM -> R.string.turntable_preset_retro_cream
}

private fun TurntableMotion.label(): Int = when (this) {
    TurntableMotion.AUTOMATIC -> R.string.turntable_motion_automatic
    TurntableMotion.RECORD_CHANGES_ONLY -> R.string.turntable_motion_changes
    TurntableMotion.OFF -> R.string.off
}

private fun TurntableMaterial.label(): Int = when (this) {
    TurntableMaterial.WOOD -> R.string.turntable_material_wood
    TurntableMaterial.METAL -> R.string.turntable_material_metal
    TurntableMaterial.LACQUER -> R.string.turntable_material_lacquer
    TurntableMaterial.STONE -> R.string.turntable_material_stone
    TurntableMaterial.LEATHER -> R.string.turntable_material_leather
    TurntableMaterial.PLASTIC -> R.string.turntable_material_plastic
}

private fun TurntableTexture.label(): Int = when (this) {
    TurntableTexture.SMOOTH -> R.string.turntable_texture_smooth
    TurntableTexture.GRAIN -> R.string.turntable_texture_grain
    TurntableTexture.BRUSHED -> R.string.turntable_texture_brushed
    TurntableTexture.SPECKLED -> R.string.turntable_texture_speckled
}

/** The presets' own colours, and three more that none of them uses. */
private val SWATCHES: List<Int> =
    TurntablePreset.entries.map { it.style.color } + listOf(0xFF22324A, 0xFF5A1F2B, 0xFF2F4A3C).map { it.toInt() }

private const val MAX_PREVIEW_DP = 600f
