package com.music.bitchord.data.sources.qobuz

import java.util.Locale

enum class QobuzFilter {
    ALL,
    PLAYLISTS,
    ALBUMS,
    BY_YOU,
    FOLLOWED,
}

enum class QobuzSort {
    QOBUZ_ORDER,
    ALPHABETICAL,
    RECENT,
}

/**
 * Pure filter, search, pinning, and sort engine for the Qobuz User Library screen.
 *
 * - Keeps the Favorite Tracks card pinned first when [filter] is [QobuzFilter.ALL].
 * - Pinned playlists/albums always float ahead of unpinned items (respecting [sort] within each group).
 * - Preserves Qobuz's natural order as tiebreaker for [QobuzSort.QOBUZ_ORDER] and [QobuzSort.RECENT].
 */
fun applyQobuzFilterAndSort(
    items: List<QobuzLibraryItem>,
    filter: QobuzFilter,
    sort: QobuzSort,
    recentOpenedAtMs: Map<String, Long> = emptyMap(),
    pinnedKeys: Set<String> = emptySet(),
    searchQuery: String = "",
): List<QobuzLibraryItem> {
    val trimmedQuery = searchQuery.trim()
    val filtered = items.filter { item ->
        val passesFilter = when (filter) {
            QobuzFilter.ALL -> true
            QobuzFilter.PLAYLISTS -> item.isPlaylist
            QobuzFilter.ALBUMS -> item.isAlbum
            QobuzFilter.BY_YOU -> item.isPlaylist && item.isOwnedByUser
            QobuzFilter.FOLLOWED -> item.isPlaylist && !item.isOwnedByUser
        }
        if (!passesFilter) return@filter false
        if (trimmedQuery.isEmpty()) return@filter true
        item.name.contains(trimmedQuery, ignoreCase = true) ||
            item.subtitle?.contains(trimmedQuery, ignoreCase = true) == true
    }

    val (favorites, rest) = filtered.partition { it.isFavoriteTracks }
    val (pinned, unpinned) = rest.partition { it.id in pinnedKeys }

    fun sortGroup(group: List<QobuzLibraryItem>): List<QobuzLibraryItem> = when (sort) {
        QobuzSort.QOBUZ_ORDER -> group
        QobuzSort.ALPHABETICAL -> group.sortedWith(
            compareBy<QobuzLibraryItem> { it.name.lowercase(Locale.ROOT) }
                .thenBy { it.id },
        )
        QobuzSort.RECENT -> group.sortedWith(
            compareByDescending<QobuzLibraryItem> { recentOpenedAtMs[it.id] ?: (it.updatedAtSec * 1000L) }
                .thenBy { it.name.lowercase(Locale.ROOT) },
        )
    }

    return favorites + sortGroup(pinned) + sortGroup(unpinned)
}
