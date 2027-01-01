package com.music.bitchord.ui.extension

import androidx.compose.ui.graphics.ImageBitmap
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.PlayerTheme
import com.rechord.extension.LayoutPicture
import com.rechord.extension.PlayerLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The Now Playing layouts of the extensions that are running, by the key a choice of one is saved as. */
object ExtensionLayouts {
    class Entry(
        val key: String,
        val name: String,
        val seeksOnStage: Boolean,
        val layout: PlayerLayout,
        /** Reads the layout's picture for the picker, about as large as asked. Not for the main thread. */
        val preview: (landscape: Boolean, maxPx: Int) -> ImageBitmap?,
        /** Told before the layout is first drawn, and once it no longer is. */
        val onShowing: (Boolean) -> Unit,
        /** The built-in layout it is shown in place of, or null for one to pick by itself. */
        val replaces: NowPlayingLayout? = null,
        val buttonsInColumn: Boolean = false,
        /** Tells one version of the extension from another, whose pictures may look different. */
        val build: String = "",
        /** What the layout's own picture depends on, or null if it has none. Compose state. */
        val pictureKey: () -> String? = { null },
        /** Has the layout draw its stage, or gives null if it can't. Main thread. */
        val picture: suspend (LayoutPicture) -> ImageBitmap? = { null },
        val hasAppearance: Boolean = false,
        /** Told when code of the layout's that ReChord called while drawing has thrown. */
        val onFault: (Throwable) -> Unit = {},
    ) {
        /** Its player theme: that of the layout it is in place of, which is [replaced], or else its [own]. */
        fun playerTheme(own: Map<String, PlayerTheme>, replaced: PlayerTheme): PlayerTheme =
            if (replaces != null) replaced else own[key] ?: PlayerTheme.DEFAULT

        /** Whether it hides the volume bar: [usual] is for the layout it is in place of, or until it has its [own]. */
        fun hidesVolumeBar(own: Map<String, Boolean>, usual: Boolean): Boolean =
            if (replaces != null) usual else own[key] ?: usual
    }

    private val all = MutableStateFlow(emptyMap<String, Entry>())
    val entries: StateFlow<Map<String, Entry>> = all.asStateFlow()

    private val replacing = MutableStateFlow(emptyList<Entry>())

    /** Those shown in place of a built-in layout, in the order they were added. */
    val replacements: StateFlow<List<Entry>> = replacing.asStateFlow()

    private val layoutId = Regex("[a-z0-9_-]{1,40}")
    private val savedKey = Regex("[A-Za-z][A-Za-z0-9_.]*/[a-z0-9_-]{1,40}")

    /** The key of [extension]'s layout [id]. Throws for an id that can't be saved. */
    fun keyOf(extension: String, id: String): String {
        require(layoutId.matches(id)) { "A layout's id is up to 40 lowercase letters, digits, - and _: \"$id\"" }
        return "$extension/$id"
    }

    fun isKey(text: String): Boolean = savedKey.matches(text)

    /** The layout saved as [key], to pick by itself or in place of a built-in one. */
    fun find(key: String, entries: Map<String, Entry>, replacements: List<Entry>): Entry? =
        entries[key] ?: replacements.lastOrNull { it.key == key }

    @Synchronized
    fun add(entry: Entry): AutoCloseable {
        if (entry.replaces != null) {
            require(replacing.value.none { it.key == entry.key && it.replaces == entry.replaces }) {
                "${entry.key} is in place of ${entry.replaces} already"
            }
            replacing.value += entry
            return AutoCloseable { remove(entry) }
        }
        require(entry.key !in all.value) { "There is a layout ${entry.key} already" }
        all.value += entry.key to entry
        return AutoCloseable { remove(entry) }
    }

    @Synchronized
    private fun remove(entry: Entry) {
        if (all.value[entry.key] === entry) all.value -= entry.key
        replacing.value = replacing.value.filter { it !== entry }
    }
}

/** What is shown in place of [layout]: of several, the one added last. */
fun List<ExtensionLayouts.Entry>.inPlaceOf(layout: NowPlayingLayout): ExtensionLayouts.Entry? = lastOrNull { it.replaces == layout }
