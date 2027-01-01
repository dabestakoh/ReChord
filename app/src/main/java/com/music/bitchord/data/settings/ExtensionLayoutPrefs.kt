package com.music.bitchord.data.settings

import com.music.bitchord.ui.extension.ExtensionLayouts
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

// What the user has set for each extension's layout, saved as one JSON object by the layout's key. It stays while
// the extension is off or missing, like the choice of the layout itself.

private val valuesByLayout = MapSerializer(String.serializer(), String.serializer())

private object State {
    val chosen = MutableStateFlow<String?>(null)
    val themes = MutableStateFlow<Map<String, PlayerTheme>>(emptyMap())
    val hideVolume = MutableStateFlow<Map<String, Boolean>>(emptyMap())
}

/**
 * The extension's layout chosen over [AppSettings.nowPlayingLayout], or null. It stays chosen while the extension is
 * off or missing, so see [ShownPlayerLayout] for what the player looks like.
 */
internal val AppSettings.nowPlayingExtensionLayout: MutableStateFlow<String?> get() = State.chosen

/** The player theme and hidden volume bar of extensions' layouts, by key. Only those the user has set. */
internal val AppSettings.extensionLayoutThemes: MutableStateFlow<Map<String, PlayerTheme>> get() = State.themes
internal val AppSettings.extensionLayoutHideVolume: MutableStateFlow<Map<String, Boolean>> get() = State.hideVolume

internal fun AppSettings.setExtensionLayoutTheme(key: String, value: PlayerTheme) {
    if (extensionLayoutThemes.value[key] == value) return
    val themes = extensionLayoutThemes.updateAndGet { it + (key to value) }
    prefs.edit().putString(KEY_EXTENSION_LAYOUT_THEMES, writeExtensionLayoutValues(themes)).apply()
}

/** Null, which removes the setting, when nothing is set. */
internal fun writeExtensionLayoutValues(values: Map<String, Any>): String? =
    values.takeIf { it.isNotEmpty() }?.let { set ->
        Json.encodeToString(valuesByLayout, set.mapValues { (_, value) -> if (value is Enum<*>) value.name else value.toString() })
    }

internal fun readExtensionLayoutThemes(raw: String?): Map<String, PlayerTheme> =
    readValues(raw) { name -> PlayerTheme.entries.firstOrNull { it.name == name } }

internal fun readExtensionLayoutHideVolume(raw: String?): Map<String, Boolean> =
    readValues(raw, String::toBooleanStrictOrNull)

/** Leaves out whatever can't be read, so one bad value costs only itself. */
private fun <T : Any> readValues(raw: String?, parse: (String) -> T?): Map<String, T> {
    if (raw.isNullOrBlank()) return emptyMap()
    val saved = runCatching { Json.decodeFromString(valuesByLayout, raw) }.getOrNull() ?: return emptyMap()
    return buildMap {
        for ((key, text) in saved) if (ExtensionLayouts.isKey(key)) parse(text)?.let { put(key, it) }
    }
}
