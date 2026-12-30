package com.music.bitchord.ui.screens.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.settings.AppFont
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.ThemeMode
import com.music.bitchord.data.skin.SkinStore
import com.music.bitchord.ui.icons.SfIcons
import com.music.bitchord.ui.icons.rounded.Brightness4

@Composable
internal fun SettingsGroupScope.skinsRow(onOpen: () -> Unit) {
    val title = stringResource(R.string.skins)
    row(title, "skin", "theme", "color", "colour", "background", "corners", "customize") {
        val active by SkinStore.active.collectAsStateWithLifecycle()
        SettingsRow(
            icon = SfIcons.AutoAwesome,
            title = title,
            subtitle = stringResource(R.string.skins_subtitle),
            value = active?.name,
            onClick = onOpen,
        )
    }
}

/** The modes a skin has no colours for are out of reach while it is on, and the row says why. */
@Composable
internal fun SettingsGroupScope.themeRow(theme: ThemeMode) {
    val title = stringResource(R.string.theme)
    row(title, "dark mode", "light mode") {
        val skin by SkinStore.active.collectAsStateWithLifecycle()
        val forcedDark = skin?.forcedDark
        val shown = when {
            forcedDark == null -> theme
            !forcedDark -> ThemeMode.LIGHT
            theme == ThemeMode.AMOLED -> ThemeMode.AMOLED
            else -> ThemeMode.DARK
        }
        val outOfReach = when (forcedDark) {
            null -> emptySet()
            true -> setOf(ThemeMode.SYSTEM, ThemeMode.LIGHT)
            false -> ThemeMode.entries.toSet() - ThemeMode.LIGHT
        }
        SettingsRow(
            icon = Icons.Rounded.Brightness4,
            title = title,
            subtitle = if (forcedDark != null) stringResource(R.string.skin_set_by) else null,
        )
        SegmentedControl(
            options = ThemeMode.entries.map { it.localizedLabel() },
            selectedIndex = ThemeMode.entries.indexOf(shown),
            onSelect = { AppSettings.setThemeMode(ThemeMode.entries[it]) },
            disabled = outOfReach.map(ThemeMode.entries::indexOf).toSet(),
            modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
        )
    }
}

@Composable
internal fun SettingsGroupScope.fontRow(appFont: AppFont, onOpenChoice: (SettingsChoiceKind) -> Unit) {
    val title = stringResource(R.string.font)
    row(title, "typeface", "sf pro", "legacy") {
        val skin by SkinStore.active.collectAsStateWithLifecycle()
        val fromSkin = !skin?.fonts.isNullOrEmpty()
        SettingsRow(
            icon = SfIcons.Font,
            title = title,
            subtitle = if (fromSkin) stringResource(R.string.skin_set_by) else appFont.description(),
            value = if (fromSkin) null else appFont.localizedLabel(),
            enabled = !fromSkin,
            onClick = { onOpenChoice(SettingsChoiceKind.FONT) },
        )
    }
}
