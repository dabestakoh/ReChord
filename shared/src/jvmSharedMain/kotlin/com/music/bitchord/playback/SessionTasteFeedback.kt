package com.music.bitchord.playback

import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.TopPick
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Thread-safe taste & feedback tracker shared by `PlaybackService`,
 * `AutoplayRadio`, `TopPicks`, `MainViewModel`, and `PersistentTasteStore`.
 *
 * - Positive signals (likes, completions, manual Play Next / Add to Queue)
 *   build artist affinity and clear prior cooldowns without hijacking the
 *   currently playing radio's vibe on single queue additions.
 * - Negative signals (early skips < 15s, swipe-removing Autoplay items,
 *   Dislikes, and "Not interested" dismissals) demote tracks/artists and
 *   cool down repeatedly skipped artists.
 * - Durable across restarts per account/profile via [PersistentTasteStore].
 */
object SessionTasteFeedback {
    const val EARLY_SKIP_THRESHOLD_MS = 15_000L
    const val ARTIST_COOLDOWN_SKIP_COUNT = 2
    const val ARTIST_COOLDOWN_SCORE = -2.0

    data class Snapshot(
        val skippedVideoIds: List<String>,
        val cooledArtists: List<String>,
        val dismissedSeedKeys: List<String>,
        val artistAffinities: Map<String, Double>,
        val blockedArtists: Map<String, String> = emptyMap(),
    )

    private val lock = Any()
    private val skippedIds = LinkedHashSet<String>()
    private val artistSkipCounts = HashMap<String, Int>()
    private val cooledArtistKeys = LinkedHashSet<String>()
    private val artistAffinityMap = HashMap<String, Double>()
    private val blockedArtistMap = LinkedHashMap<String, String>()
    private val _blockedArtistsFlow = MutableStateFlow<Map<String, String>>(emptyMap())
    val blockedArtistsFlow: StateFlow<Map<String, String>> = _blockedArtistsFlow.asStateFlow()
    private val dismissedKeys = LinkedHashSet<String>()
    private val completedIds = LinkedHashSet<String>()
    private val knownTracks = LinkedHashSet<String>()
    private val knownArtists = LinkedHashSet<String>()
    private var anchorSong: Song? = null

    @Volatile
    private var onChanged: (() -> Unit)? = null

    fun setOnChangedListener(listener: (() -> Unit)?) {
        onChanged = listener
    }

    private fun notifyChanged() {
        onChanged?.invoke()
    }

    fun normalizeArtist(name: String?): String =
        name.orEmpty()
            .trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

    fun primaryArtistKey(song: Song): String {
        val primary = song.artists.firstOrNull()?.name?.takeIf(String::isNotBlank)
            ?: song.artist.split(',', '&', '•').firstOrNull().orEmpty()
        return normalizeArtist(primary)
    }

    /**
     * Normalized keys for all credited artists on [song] (structured credits,
     * full compound names like "Simon & Garfunkel", and split collab credits).
     */
    fun allArtistKeys(song: Song): Set<String> {
        val keys = LinkedHashSet<String>()
        for (credit in song.artists) {
            val k = normalizeArtist(credit.name)
            if (k.isNotBlank()) keys.add(k)
        }
        if (song.artist.isNotBlank()) {
            val full = normalizeArtist(song.artist)
            if (full.isNotBlank()) keys.add(full)
            for (segment in song.artist.split('•', '·')) {
                val segKey = normalizeArtist(segment)
                if (segKey.isNotBlank()) keys.add(segKey)
                for (commaPart in segment.split(',')) {
                    val commaKey = normalizeArtist(commaPart)
                    if (commaKey.isNotBlank()) keys.add(commaKey)
                    for (ampPart in commaPart.split('&')) {
                        val ampKey = normalizeArtist(ampPart)
                        if (ampKey.isNotBlank()) keys.add(ampKey)
                    }
                }
            }
        }
        return keys
    }

    /**
     * Matches [text] (e.g. a shelf subtitle or featured artist label) against [targetKeys],
     * checking full `•`/`·`-separated segments and comma-separated credits first so compound
     * names like "Simon & Garfunkel" match before falling back to `&`-split collab credits.
     */
    fun matchesArtistText(text: String?, targetKeys: Set<String>): Boolean {
        if (text.isNullOrBlank() || targetKeys.isEmpty()) return false
        for (segment in text.split('•', '·')) {
            val segKey = normalizeArtist(segment)
            if (segKey.isNotBlank() && segKey in targetKeys) return true
            for (commaPart in segment.split(',')) {
                val commaKey = normalizeArtist(commaPart)
                if (commaKey.isNotBlank() && commaKey in targetKeys) return true
                if (commaPart.contains('&')) {
                    for (ampPart in commaPart.split('&')) {
                        val ampKey = normalizeArtist(ampPart)
                        if (ampKey.isNotBlank() && ampKey in targetKeys) return true
                    }
                }
            }
        }
        return false
    }

    /** Permanently blocks [artistName] from algorithmic recommendations until unblocked. */
    fun blockArtist(artistName: String): String {
        val trimmed = artistName.trim()
        val key = normalizeArtist(trimmed)
        if (key.isBlank()) return ""
        synchronized(lock) {
            blockedArtistMap[key] = trimmed
            _blockedArtistsFlow.value = blockedArtistMap.toMap()
        }
        notifyChanged()
        return key
    }

    /** Removes [artistNameOrKey] from the permanent blocked-artists list. */
    fun unblockArtist(artistNameOrKey: String) {
        val key = normalizeArtist(artistNameOrKey)
        if (key.isBlank()) return
        val removed = synchronized(lock) {
            if (blockedArtistMap.remove(key) == null) return@synchronized false
            _blockedArtistsFlow.value = blockedArtistMap.toMap()
            true
        }
        if (removed) notifyChanged()
    }

    fun isArtistBlocked(artistName: String?): Boolean {
        val key = normalizeArtist(artistName)
        if (key.isBlank()) return false
        return synchronized(lock) { key in blockedArtistMap }
    }

    fun isSongBlocked(song: Song): Boolean = synchronized(lock) {
        if (blockedArtistMap.isEmpty()) return@synchronized false
        allArtistKeys(song).any { it in blockedArtistMap }
    }

    fun blockedArtistKeys(): Set<String> = synchronized(lock) { blockedArtistMap.keys.toSet() }
    fun blockedArtists(): Map<String, String> = synchronized(lock) { blockedArtistMap.toMap() }

    private fun adjustAffinityLocked(artistKey: String, delta: Double) {
        if (artistKey.isBlank()) return
        val current = artistAffinityMap[artistKey] ?: 0.0
        val next = (current + delta).coerceIn(-6.0, 10.0)
        artistAffinityMap[artistKey] = next
        if (next <= ARTIST_COOLDOWN_SCORE) {
            cooledArtistKeys.add(artistKey)
        } else if (delta > 0.0 && next > ARTIST_COOLDOWN_SCORE) {
            cooledArtistKeys.remove(artistKey)
        }
    }

    /**
     * Records an early skip (`< 15s`) or removed `AUTOPLAY` suggestion.
     * Returns `true` if the song's artist reached the cooldown threshold.
     */
    fun recordEarlySkip(song: Song): Boolean {
        val cooledNow = synchronized(lock) {
            if (song.videoId.isNotBlank()) skippedIds.add(song.videoId)
            val artistKey = primaryArtistKey(song)
            if (artistKey.isBlank()) return@synchronized false
            val nextCount = (artistSkipCounts[artistKey] ?: 0) + 1
            artistSkipCounts[artistKey] = nextCount
            adjustAffinityLocked(artistKey, -1.0)
            if (nextCount >= ARTIST_COOLDOWN_SKIP_COUNT) {
                cooledArtistKeys.add(artistKey)
                true
            } else {
                artistKey in cooledArtistKeys
            }
        }
        notifyChanged()
        return cooledNow
    }

    /** Reverses [recordEarlySkip] when the user taps Undo on a Queue removal. */
    fun undoEarlySkip(song: Song) {
        synchronized(lock) {
            if (song.videoId.isNotBlank()) skippedIds.remove(song.videoId)
            val artistKey = primaryArtistKey(song)
            if (artistKey.isNotBlank()) {
                val prev = artistSkipCounts[artistKey] ?: 0
                if (prev <= 1) artistSkipCounts.remove(artistKey) else artistSkipCounts[artistKey] = prev - 1
                adjustAffinityLocked(artistKey, +1.0)
                if ((artistSkipCounts[artistKey] ?: 0) < ARTIST_COOLDOWN_SKIP_COUNT &&
                    (artistAffinityMap[artistKey] ?: 0.0) > ARTIST_COOLDOWN_SCORE
                ) {
                    cooledArtistKeys.remove(artistKey)
                }
            }
        }
        notifyChanged()
    }

    /** Records an explicit Dislike — immediately cools down the song and its artist. */
    fun recordDislike(song: Song): String {
        val key = synchronized(lock) {
            if (song.videoId.isNotBlank()) skippedIds.add(song.videoId)
            val artistKey = primaryArtistKey(song)
            if (artistKey.isNotBlank()) {
                artistSkipCounts[artistKey] = ARTIST_COOLDOWN_SKIP_COUNT
                cooledArtistKeys.add(artistKey)
                adjustAffinityLocked(artistKey, -3.0)
            }
            artistKey
        }
        notifyChanged()
        return key
    }

    /**
     * Records a track the listener finished (`>= 30s` or `>= 50%`) or liked.
     * Updates [lastGoodAnchorSong] and boosts artist affinity.
     */
    fun recordCompletedOrLiked(song: Song, isLike: Boolean = false) {
        synchronized(lock) {
            if (song.videoId.isNotBlank()) {
                completedIds.add(song.videoId)
                knownTracks.add(song.videoId)
                skippedIds.remove(song.videoId)
            }
            val artistKey = primaryArtistKey(song)
            if (artistKey.isNotBlank()) {
                knownArtists.add(artistKey)
                artistSkipCounts.remove(artistKey)
                cooledArtistKeys.remove(artistKey)
                adjustAffinityLocked(artistKey, if (isLike) 2.0 else 1.0)
            }
            anchorSong = song
        }
        notifyChanged()
    }

    /**
     * Records deliberate Play Next / Add to Queue intent for an online song:
     * clears prior cooldowns and boosts artist affinity without overwriting [anchorSong].
     */
    fun recordQueuedIntent(song: Song) {
        synchronized(lock) {
            if (song.videoId.isNotBlank()) {
                knownTracks.add(song.videoId)
                skippedIds.remove(song.videoId)
            }
            val artistKey = primaryArtistKey(song)
            if (artistKey.isNotBlank()) {
                knownArtists.add(artistKey)
                artistSkipCounts.remove(artistKey)
                cooledArtistKeys.remove(artistKey)
                val current = artistAffinityMap[artistKey] ?: 0.0
                artistAffinityMap[artistKey] = kotlin.math.max(current, 0.0) + 1.0
            }
        }
        notifyChanged()
    }

    /** Seeds known liked/library/history tracks and artists for Familiar vs Discovery Autoplay. */
    fun setKnownTaste(trackIds: Set<String>, artistNames: Set<String>) = synchronized(lock) {
        knownTracks.clear()
        knownTracks.addAll(trackIds.filter(String::isNotBlank))
        knownArtists.clear()
        artistNames.map(::normalizeArtist).filterTo(knownArtists, String::isNotBlank)
    }

    /** Records a "Not interested" dismissal on a Home Featured card. */
    fun dismissFeaturedPick(pick: TopPick) {
        synchronized(lock) {
            dismissedKeys.add(pick.carouselKey)
            pick.seedTitle?.takeIf(String::isNotBlank)?.let { dismissedKeys.add(it.lowercase(Locale.ROOT)) }
            val artistKey = normalizeArtist(pick.artistName ?: pick.subtitle)
            if (artistKey.isNotBlank()) {
                cooledArtistKeys.add(artistKey)
                adjustAffinityLocked(artistKey, -3.0)
            }
        }
        notifyChanged()
    }

    /** Hydrates persisted per-account taste memory (called on startup and account switch). */
    fun hydrate(snapshot: Snapshot) = synchronized(lock) {
        skippedIds.clear()
        skippedIds.addAll(snapshot.skippedVideoIds)
        cooledArtistKeys.clear()
        cooledArtistKeys.addAll(snapshot.cooledArtists)
        dismissedKeys.clear()
        dismissedKeys.addAll(snapshot.dismissedSeedKeys)
        artistAffinityMap.clear()
        artistAffinityMap.putAll(snapshot.artistAffinities)
        blockedArtistMap.clear()
        for ((rawKey, displayName) in snapshot.blockedArtists) {
            val key = normalizeArtist(rawKey.ifBlank { displayName })
            val label = displayName.trim().ifBlank { rawKey.trim() }
            if (key.isNotBlank() && label.isNotBlank()) blockedArtistMap[key] = label
        }
        artistSkipCounts.clear()
        for (artist in snapshot.cooledArtists) {
            artistSkipCounts[artist] = ARTIST_COOLDOWN_SKIP_COUNT
        }
        anchorSong = null
        _blockedArtistsFlow.value = blockedArtistMap.toMap()
    }

    fun snapshotForPersistence(): Snapshot = synchronized(lock) {
        Snapshot(
            skippedVideoIds = skippedIds.toList(),
            cooledArtists = cooledArtistKeys.toList(),
            dismissedSeedKeys = dismissedKeys.toList(),
            artistAffinities = artistAffinityMap.toMap(),
            blockedArtists = blockedArtistMap.toMap(),
        )
    }

    fun skippedVideoIds(): Set<String> = synchronized(lock) { skippedIds.toSet() }
    fun cooledArtists(): Set<String> = synchronized(lock) {
        if (blockedArtistMap.isEmpty()) cooledArtistKeys.toSet() else cooledArtistKeys + blockedArtistMap.keys
    }
    fun dismissedSeedKeys(): Set<String> = synchronized(lock) { dismissedKeys.toSet() }
    fun completedVideoIds(): Set<String> = synchronized(lock) { completedIds.toSet() }
    fun knownTrackIds(): Set<String> = synchronized(lock) { knownTracks.toSet() }
    fun knownArtistKeys(): Set<String> = synchronized(lock) { knownArtists.toSet() }
    fun artistAffinities(): Map<String, Double> = synchronized(lock) { artistAffinityMap.toMap() }
    fun artistAffinity(artistName: String?): Double {
        val key = normalizeArtist(artistName)
        if (key.isBlank()) return 0.0
        return synchronized(lock) { artistAffinityMap[key] ?: 0.0 }
    }
    fun lastGoodAnchorSong(): Song? = synchronized(lock) { anchorSong }

    fun isArtistCooled(artistName: String?): Boolean {
        val key = normalizeArtist(artistName)
        if (key.isBlank()) return false
        return synchronized(lock) { key in cooledArtistKeys || key in blockedArtistMap }
    }

    fun isSongCooled(song: Song): Boolean = synchronized(lock) {
        song.videoId in skippedIds ||
            primaryArtistKey(song) in cooledArtistKeys ||
            (blockedArtistMap.isNotEmpty() && allArtistKeys(song).any { it in blockedArtistMap })
    }

    fun clearAnchor() = synchronized(lock) {
        anchorSong = null
    }

    fun reset() = synchronized(lock) {
        skippedIds.clear()
        artistSkipCounts.clear()
        cooledArtistKeys.clear()
        artistAffinityMap.clear()
        blockedArtistMap.clear()
        dismissedKeys.clear()
        completedIds.clear()
        knownTracks.clear()
        knownArtists.clear()
        anchorSong = null
        _blockedArtistsFlow.value = emptyMap()
    }
}
