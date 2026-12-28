package com.music.bitchord.ui.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Every album, artist and playlist page the app is holding: the ones [open]
 * over the tab on screen, and the ones parked under the tabs that are not.
 *
 * A parked page is still being loaded, edited and grown — a listing can land,
 * a playlist can be renamed, a like can be taken back while its tab is away —
 * so anything addressed to a page by its id goes through here and reaches
 * every copy of it, wherever it is. Only what concerns the page on screen
 * reads [open] directly.
 *
 * Main thread only.
 */
class ReleasePages<P : Any>(private val idOf: (P) -> String) {
    private val _open = MutableStateFlow<List<P>>(emptyList())

    /** The trail of the tab on screen, bottom first. */
    val open: StateFlow<List<P>> = _open.asStateFlow()

    private val parked = mutableMapOf<Int, List<P>>()

    private val _heldIds = MutableStateFlow<Set<String>>(emptySet())

    /**
     * The id of every page held, open or parked. For what is kept or loaded on
     * a page's behalf: once an id is gone from here, no tab can come back to it.
     */
    val heldIds: StateFlow<Set<String>> = _heldIds.asStateFlow()

    /** To be called wherever a page is added, taken away or dropped. */
    private fun refreshHeldIds() {
        _heldIds.value = all().mapTo(HashSet(), idOf)
    }

    /** Every page held: the open trail first, then each parked one. */
    fun all(): List<P> = _open.value + parked.values.flatten()

    fun ids(): Set<String> = _heldIds.value

    operator fun contains(id: String): Boolean = id in _heldIds.value

    /** The lowest copy of a page on the open trail, or on a parked one if it isn't open. */
    fun first(id: String): P? = all().firstOrNull { idOf(it) == id }

    /** The topmost copy of a page on the open trail, or on a parked one if it isn't open. */
    fun last(id: String): P? = _open.value.lastOrNull { idOf(it) == id }
        ?: parked.values.firstNotNullOfOrNull { trail -> trail.lastOrNull { idOf(it) == id } }

    /** Applies [transform] to every page, open or parked. */
    fun edit(transform: (P) -> P) {
        _open.value = _open.value.map(transform)
        parked.entries.forEach { it.setValue(it.value.map(transform)) }
    }

    /** Puts [page] in the place of the copy [last] answers with. */
    fun replaceLast(id: String, page: P) {
        val index = _open.value.indexOfLast { idOf(it) == id }
        if (index >= 0) {
            _open.value = _open.value.toMutableList().also { it[index] = page }
            return
        }
        for (entry in parked.entries) {
            val at = entry.value.indexOfLast { idOf(it) == id }
            if (at < 0) continue
            entry.setValue(entry.value.toMutableList().also { it[at] = page })
            return
        }
    }

    fun push(page: P) {
        _open.value += page
        refreshHeldIds()
    }

    /** Takes the top page off the open trail; false when there is none. */
    fun pop(): Boolean {
        if (_open.value.isEmpty()) return false
        _open.value = _open.value.dropLast(1)
        refreshHeldIds()
        return true
    }

    fun clear() {
        _open.value = emptyList()
        refreshHeldIds()
    }

    /** Rearranges the open trail itself, rather than what is on its pages. */
    fun updateOpen(transform: (List<P>) -> List<P>) {
        _open.value = transform(_open.value)
        refreshHeldIds()
    }

    /**
     * Takes every copy of a page away. [onRemoved] is told where each one was,
     * highest first so that the positions still to come stay true; the tab is
     * null for the open trail.
     */
    fun remove(id: String, onRemoved: (tab: Int?, index: Int) -> Unit) {
        fun List<P>.without(tab: Int?): List<P> {
            for (index in indices.reversed()) if (idOf(this[index]) == id) onRemoved(tab, index)
            return filterNot { idOf(it) == id }
        }
        _open.value = _open.value.without(null)
        parked.entries.forEach { it.setValue(it.value.without(it.key)) }
        refreshHeldIds()
    }

    /** Sets the open pages at [from] up to [until] aside under [tab], leaving nothing open. */
    fun park(tab: Int, from: Int, until: Int) {
        parked[tab] = _open.value.take(until).drop(from)
        _open.value = emptyList()
        refreshHeldIds()
    }

    /** Opens what was parked under [tab], in place of whatever is open. */
    fun restore(tab: Int) {
        _open.value = parked.remove(tab).orEmpty()
        refreshHeldIds()
    }

    fun dropParked(tab: Int) {
        parked.remove(tab)
        refreshHeldIds()
    }

    fun dropAllParked() {
        parked.clear()
        refreshHeldIds()
    }
}
