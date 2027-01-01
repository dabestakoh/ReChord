package com.music.bitchord.ui.player.layouts.extension

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.LocalPlatformContext
import com.music.bitchord.data.settings.GraphicsEffects
import com.music.bitchord.ui.effects.LocalGraphicsEffects
import com.music.bitchord.ui.extension.ExtensionLayouts
import com.music.bitchord.ui.player.ART_PX
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.theme.rememberArtworkPlayerAnalysis
import com.rechord.extension.AppearanceScope
import com.rechord.extension.PlayerGraphics

/** The appearance page of [entry]'s layout, drawn by its extension over the whole of [modifier]. */
@Composable
fun ExtensionAppearance(
    entry: ExtensionLayouts.Entry,
    artwork: String?,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) = key(entry) {
    // First, so that it is noted before any of the extension's code is run.
    remember { ShowingMark(entry) }
    val context = LocalPlatformContext.current
    val scope = remember { Scope() }
    scope.accent = rememberArtworkPlayerAnalysis(artwork).accent ?: MaterialTheme.colorScheme.primary
    scope.graphics = PlayerLayoutAdapter.Graphics(LocalGraphicsEffects.current)
    scope.reduceAnimation = PlayerSettings.reduceAnimation.collectAsStateWithLifecycle().value
    scope.contentPadding = contentPadding
    LaunchedEffect(artwork) {
        scope.cover = null
        scope.cover = artwork?.let { loadPicture(context, it, ART_PX) }
    }
    Box(modifier) { entry.layout.Appearance(scope) }
}

@Stable
private class Scope : AppearanceScope {
    override var cover by mutableStateOf<ImageBitmap?>(null)
    override var accent by mutableStateOf(Color.White)
    override var graphics by mutableStateOf<PlayerGraphics>(PlayerLayoutAdapter.Graphics(GraphicsEffects()))
    override var reduceAnimation by mutableStateOf(false)
    override var contentPadding by mutableStateOf(PaddingValues(0.dp))
}
