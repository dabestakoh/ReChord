package com.music.bitchord.data.settings

import com.music.bitchord.ui.extension.ExtensionLayouts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** The layout the player has now: an extension's if one is chosen and there, or else the built-in one under it. */
internal object ShownPlayerLayout {
    val layout: StateFlow<NowPlayingLayout> = combine(
        AppSettings.nowPlayingLayout,
        AppSettings.nowPlayingExtensionLayout,
        ExtensionLayouts.entries,
    ) { builtIn, chosen, there -> resolveShownLayout(builtIn, chosen, there.keys) }
        .stateIn(
            CoroutineScope(SupervisorJob() + Dispatchers.Default),
            SharingStarted.Eagerly,
            // Extensions start before the first screen, so the right one is known from the first frame.
            resolveShownLayout(
                AppSettings.nowPlayingLayout.value,
                AppSettings.nowPlayingExtensionLayout.value,
                ExtensionLayouts.entries.value.keys,
            ),
        )

    fun keptExtension(applied: NowPlayingLayout): String? = keptExtensionLayout(
        applied,
        AppSettings.nowPlayingLayout.value,
        AppSettings.nowPlayingExtensionLayout.value,
        ExtensionLayouts.entries.value.keys,
    )
}

/**
 * The extension's layout to keep when a built-in one is applied: the [chosen] one, if it only isn't there now and
 * [applied] is the one shown in its place. Applying that again is no choice against it.
 */
internal fun keptExtensionLayout(applied: NowPlayingLayout, builtIn: NowPlayingLayout, chosen: String?, there: Set<String>): String? =
    chosen?.takeIf { applied == builtIn && it !in there }

internal fun resolveShownLayout(builtIn: NowPlayingLayout, chosen: String?, there: Set<String>): NowPlayingLayout =
    if (chosen != null && chosen in there) NowPlayingLayout.EXTENSION else builtIn
