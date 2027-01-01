package com.music.bitchord.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.ui.components.chrome.LocalStartRailClearance
import com.music.bitchord.ui.components.glass.resolveSideBySideChrome
import com.music.bitchord.ui.extension.ExtensionLayouts
import com.music.bitchord.ui.player.layouts.extension.ExtensionAppearance

/** The appearance page of the extension's layout saved as [layoutKey], or nothing once it is gone: [onGone] then leaves it. */
@Composable
internal fun LayoutAppearancePage(
    layoutKey: String,
    artwork: String?,
    contentPadding: PaddingValues,
    windowWidth: Dp,
    windowHeight: Dp,
    onGone: () -> Unit,
) {
    val entries by ExtensionLayouts.entries.collectAsStateWithLifecycle()
    val replacements by ExtensionLayouts.replacements.collectAsStateWithLifecycle()
    val entry = ExtensionLayouts.find(layoutKey, entries, replacements)?.takeIf { it.hasAppearance }
    if (entry == null) return LaunchedEffect(Unit) { onGone() }
    val direction = LocalLayoutDirection.current
    val railActive = LocalStartRailClearance.current > 0.dp
    // As on the built-in layouts' pages: in landscape the tabs and mini player share one row.
    val oneRow = !railActive && resolveSideBySideChrome(windowWidth.value, windowHeight.value)
    val bottom = contentPadding.calculateBottomPadding().let {
        if (oneRow) minOf(it, WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 96.dp) else it
    }
    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
        // A short page gives its title's room to the extension.
        if (windowHeight >= 480.dp) SettingsPageTitle(stringResource(R.string.appearance))
        ExtensionAppearance(
            entry, artwork,
            contentPadding = PaddingValues(
                start = contentPadding.calculateStartPadding(direction) + ROW_INSET,
                end = contentPadding.calculateEndPadding(direction) + ROW_INSET,
                bottom = bottom,
            ),
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
    }
}
