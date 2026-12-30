package com.music.bitchord.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.ThemeMode
import com.music.bitchord.data.skin.SkinStore

/**
 * [BitChordTheme] as the user has it set, with the skin that is on laid over it. [content] is told whether that
 * came out dark, which a skin with colours for only one mode decides over the user's own choice.
 */
@Composable
fun SkinnedBitChordTheme(content: @Composable (darkTheme: Boolean) -> Unit) {
    val theme by AppSettings.themeMode.collectAsStateWithLifecycle()
    val font by AppSettings.appFont.collectAsStateWithLifecycle()
    val skin by SkinStore.active.collectAsStateWithLifecycle()
    val chosenDark = when (theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }
    val darkTheme = skin?.forcedDark ?: chosenDark
    RedrawOnNewCorners(skin?.corners ?: 1f)
    BitChordTheme(darkTheme = darkTheme, amoled = darkTheme && theme == ThemeMode.AMOLED, font = font, skin = skin) {
        KeepBackdropLoaded(SkinBackdrop.keyFor(skin, MaterialTheme.colorScheme.background))
        content(darkTheme)
    }
}

/** Compose keeps every outline it has cut, so a change of roundness needs the window built again. */
@Composable
private fun RedrawOnNewCorners(corners: Float) {
    val drawnWith = remember { corners }
    val activity = LocalContext.current as? Activity
    LaunchedEffect(corners) {
        if (corners != drawnWith) activity?.recreate()
    }
}

/** Loads the picture, and again after memory pressure has dropped it, but only while there is a window to see it. */
@Composable
private fun KeepBackdropLoaded(key: SkinBackdrop.Key?) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(key, lifecycle) {
        if (key == null) return@LaunchedEffect SkinBackdrop.load(context, null)
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            snapshotFlow { SkinBackdrop.image(key) == null }.collect { missing ->
                if (missing) SkinBackdrop.load(context, key)
            }
        }
    }
}
