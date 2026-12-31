package com.music.bitchord.ui.extension

import androidx.compose.ui.graphics.ImageBitmap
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
    )

    private val all = MutableStateFlow(emptyMap<String, Entry>())
    val entries: StateFlow<Map<String, Entry>> = all.asStateFlow()

    private val layoutId = Regex("[a-z0-9_-]{1,40}")
    private val savedKey = Regex("[A-Za-z][A-Za-z0-9_.]*/[a-z0-9_-]{1,40}")

    /** The key of [extension]'s layout [id]. Throws for an id that can't be saved. */
    fun keyOf(extension: String, id: String): String {
        require(layoutId.matches(id)) { "A layout's id is up to 40 lowercase letters, digits, - and _: \"$id\"" }
        return "$extension/$id"
    }

    fun isKey(text: String): Boolean = savedKey.matches(text)

    @Synchronized
    fun add(entry: Entry): AutoCloseable {
        require(entry.key !in all.value) { "There is a layout ${entry.key} already" }
        all.value += entry.key to entry
        return AutoCloseable { remove(entry) }
    }

    @Synchronized
    private fun remove(entry: Entry) {
        if (all.value[entry.key] === entry) all.value -= entry.key
    }
}
