package com.music.bitchord.data.spotify

import java.text.Collator
import java.util.Locale

enum class SpotifyFilter {
    ALL,
    PLAYLISTS,
    FOLDERS,
    BY_YOU,
    BY_SPOTIFY,
}

enum class SpotifySort {
    SPOTIFY_ORDER,
    ALPHABETICAL,
    RECENT,
}

/**
 * Infers the signed-in user's Spotify username from folder URIs
 * (`spotify:user:<username>:folder:<id>`) or, if no folders exist, the most
 * common non-Spotify owner name/URI. Returns null when ambiguous.
 */
fun inferSpotifySelfIdentity(items: List<SpotifyPlaylist>): Pair<String?, String?> {
    val folderUserId = items.firstNotNullOfOrNull { item ->
        val uri = item.folderUri ?: return@firstNotNullOfOrNull null
        val parts = uri.split(':')
        if (parts.size >= 4 && parts[0] == "spotify" && parts[1] == "user" && parts[2].isNotBlank()) {
            "spotify:user:${parts[2]}"
        } else {
            null
        }
    }
    val nonSpotifyOwners = items
        .filter { !it.isFolder && it.id != SpotifyLibrary.LIKED_ID }
        .filter { !it.owner.equals("Spotify", ignoreCase = true) }

    val matchingOwnerName = if (folderUserId != null) {
        nonSpotifyOwners.firstOrNull { it.ownerUri.equals(folderUserId, ignoreCase = true) }?.owner
    } else {
        nonSpotifyOwners
            .mapNotNull { it.owner?.takeIf { name -> name.isNotBlank() } }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
    }
    return folderUserId to matchingOwnerName
}

/**
 * Filters and sorts one folder level of Spotify library items.
 *
 * - Keeps [SpotifyLibrary.LIKED_ID] pinned first when included by the active filter.
 * - Handles missing owner metadata safely without crashing or hiding Liked Songs.
 * - Uses locale-aware collation for alphabetical sorting.
 */
fun applySpotifyFilterAndSort(
    items: List<SpotifyPlaylist>,
    filter: SpotifyFilter,
    sort: SpotifySort,
    selfOwnerUri: String? = null,
    selfOwnerName: String? = null,
    recentOpenedAtMs: Map<String, Long> = emptyMap(),
    pinnedKeys: Set<String> = emptySet(),
): List<SpotifyPlaylist> {
    val liked = items.firstOrNull { it.id == SpotifyLibrary.LIKED_ID }
    val rest = items.filterNot { it.id == SpotifyLibrary.LIKED_ID }

    val includeLiked = liked != null && when (filter) {
        SpotifyFilter.ALL, SpotifyFilter.PLAYLISTS, SpotifyFilter.BY_YOU -> true
        SpotifyFilter.FOLDERS, SpotifyFilter.BY_SPOTIFY -> false
    }

    val filtered = rest.filter { item ->
        when (filter) {
            SpotifyFilter.ALL -> true
            SpotifyFilter.PLAYLISTS -> !item.isFolder
            SpotifyFilter.FOLDERS -> item.isFolder
            SpotifyFilter.BY_SPOTIFY -> !item.isFolder && item.owner.equals("Spotify", ignoreCase = true)
            SpotifyFilter.BY_YOU -> {
                if (item.isFolder) {
                    false
                } else if (item.owner.equals("Spotify", ignoreCase = true)) {
                    false
                } else if (!selfOwnerUri.isNullOrBlank() && !item.ownerUri.isNullOrBlank()) {
                    item.ownerUri.equals(selfOwnerUri, ignoreCase = true)
                } else if (!selfOwnerName.isNullOrBlank() && !item.owner.isNullOrBlank()) {
                    item.owner.equals(selfOwnerName, ignoreCase = true)
                } else {
                    // Fallback when owner metadata is unavailable: non-Spotify playlists.
                    true
                }
            }
        }
    }

    val sorted = when (sort) {
        SpotifySort.SPOTIFY_ORDER -> filtered
        SpotifySort.ALPHABETICAL -> {
            val collator = Collator.getInstance(Locale.getDefault()).apply {
                strength = Collator.PRIMARY
            }
            filtered.sortedWith { a, b ->
                val cmp = collator.compare(a.name, b.name)
                if (cmp != 0) cmp else a.id.compareTo(b.id)
            }
        }
        SpotifySort.RECENT -> {
            filtered.withIndex().sortedWith(
                compareByDescending<IndexedValue<SpotifyPlaylist>> {
                    recentOpenedAtMs[it.value.folderUri ?: it.value.id] ?: 0L
                }.thenBy { it.index },
            ).map { it.value }
        }
    }

    val ordered = if (pinnedKeys.isNotEmpty()) {
        val (pinned, unpinned) = sorted.partition { (it.folderUri ?: it.id) in pinnedKeys }
        pinned + unpinned
    } else {
        sorted
    }

    return if (includeLiked && liked != null) listOf(liked) + ordered else ordered
}
