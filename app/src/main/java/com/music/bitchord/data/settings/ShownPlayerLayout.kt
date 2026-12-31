package com.music.bitchord.data.settings

import com.music.bitchord.ui.extension.ExtensionLayouts
import com.music.bitchord.ui.extension.inPlaceOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * The layout the player has now: an extension's if one is chosen and there, or else the built-in one under it, or
 * what an extension shows in place of that. The saved choice is only ever read here.
 */
internal object ShownPlayerLayout {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The extension's layout, or null while the built-in one is shown. */
    val entry: StateFlow<ExtensionLayouts.Entry?> = combine(
        AppSettings.nowPlayingLayout,
        AppSettings.nowPlayingExtensionLayout,
        ExtensionLayouts.entries,
        ExtensionLayouts.replacements,
        ::resolveShownEntry,
    ).stateIn(
        scope,
        SharingStarted.Eagerly,
        // Extensions start before the first screen, so the right one is known from the first frame.
        resolveShownEntry(
            AppSettings.nowPlayingLayout.value,
            AppSettings.nowPlayingExtensionLayout.value,
            ExtensionLayouts.entries.value,
            ExtensionLayouts.replacements.value,
        ),
    )

    val layout: StateFlow<NowPlayingLayout> = combine(AppSettings.nowPlayingLayout, entry, ::shownLayout)
        .stateIn(scope, SharingStarted.Eagerly, shownLayout(AppSettings.nowPlayingLayout.value, entry.value))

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

internal fun resolveShownEntry(
    builtIn: NowPlayingLayout,
    chosen: String?,
    there: Map<String, ExtensionLayouts.Entry>,
    replacements: List<ExtensionLayouts.Entry>,
): ExtensionLayouts.Entry? = chosen?.let(there::get) ?: replacements.inPlaceOf(builtIn)

private fun shownLayout(builtIn: NowPlayingLayout, entry: ExtensionLayouts.Entry?): NowPlayingLayout =
    if (entry != null) NowPlayingLayout.EXTENSION else builtIn
