package com.music.bitchord.data.companion

/**
 * Pure policies for filtering phone-only tracks during Phone ↔ TV handoff
 * and resolving smart-default taps in the Audio Output drawer.
 */
object TvHandoffFilter {

    private val LOCAL_PREFIXES = listOf(
        "local:",
        "file://",
        "content://",
        "smb://",
        "webdav://",
        "http://127.",
        "http://localhost",
        "cue:",
        "dl:",
        "downloaded:",
        "jellyfin:",
        "subsonic:",
    )

    private val CACHE_OR_DOWNLOAD_PREFIXES = listOf(
        "file://",
        "http://127.",
        "http://localhost",
    )

    private val YT_VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")

    /**
     * Returns `true` only for online catalog items the TV can resolve independently.
     */
    fun isTransferableCatalogTrack(videoId: String?, sourceOrUri: String? = null): Boolean {
        val id = videoId?.trim().orEmpty()
        if (id.isEmpty()) return false
        val idLower = id.lowercase()
        if (LOCAL_PREFIXES.any { idLower.startsWith(it) }) return false
        if (idLower.contains(".cue#") || idLower.endsWith(".cue")) return false
        if (id.contains('/') || id.contains('\\')) return false

        val src = sourceOrUri?.trim()?.lowercase().orEmpty()
        if (src.isNotEmpty()) {
            // Downloaded/cached YouTube Music tracks keep their 11-char videoId; TV streams it directly.
            if (YT_VIDEO_ID.matches(id) && CACHE_OR_DOWNLOAD_PREFIXES.any { src.startsWith(it) }) {
                return true
            }
            if (LOCAL_PREFIXES.any { src.startsWith(it) }) return false
            if (src.contains(".cue#") || src.endsWith(".cue")) return false
        }
        return true
    }

    /**
     * Filters [items] (track paired with optional source/URI string) into a TV-ready
     * [HandoffTransfer], remapping [activeIndex] and counting skipped local items.
     *
     * Returns `transfer = null` when zero tracks are transferable so the caller leaves
     * phone playback untouched.
     */
    fun filterForHandoff(
        items: List<Pair<QueueTrackItem, String?>>,
        activeIndex: Int,
        positionMs: Long,
        playWhenReady: Boolean,
        shuffleEnabled: Boolean,
        repeatMode: Int,
        direction: HandoffDirection = HandoffDirection.PHONE_TO_TV,
    ): HandoffFilterResult {
        if (items.isEmpty()) {
            return HandoffFilterResult(transfer = null, skippedLocalCount = 0)
        }

        val maxItems = TvCompanionProtocol.MAX_QUEUE_ITEMS
        val windowStart = if (items.size > maxItems) {
            val safeActive = activeIndex.coerceIn(0, items.lastIndex)
            (safeActive - maxItems / 2).coerceIn(0, items.size - maxItems)
        } else {
            0
        }
        val capped = if (items.size > maxItems) {
            items.subList(windowStart, windowStart + maxItems)
        } else {
            items
        }
        val relativeActiveIndex = activeIndex - windowStart

        val kept = ArrayList<QueueTrackItem>(capped.size)
        var skipped = 0
        var mappedActiveIndex: Int? = null

        capped.forEachIndexed { index, (track, sourceOrUri) ->
            if (isTransferableCatalogTrack(track.videoId, sourceOrUri)) {
                if (index == relativeActiveIndex) mappedActiveIndex = kept.size
                kept.add(track)
            } else {
                skipped++
            }
        }

        if (kept.isEmpty()) {
            return HandoffFilterResult(transfer = null, skippedLocalCount = skipped)
        }

        val startIndex = mappedActiveIndex ?: 0
        val resumePositionMs = if (mappedActiveIndex != null) positionMs.coerceAtLeast(0L) else 0L

        return HandoffFilterResult(
            transfer = HandoffTransfer(
                direction = direction,
                tracks = kept,
                startIndex = startIndex,
                positionMs = resumePositionMs,
                playWhenReady = playWhenReady,
                shuffleEnabled = shuffleEnabled,
                repeatMode = repeatMode,
                skippedLocalCount = skipped,
            ),
            skippedLocalCount = skipped,
        )
    }
}

object TvTapPolicy {
    /**
     * Smart-default tap rule for the Audio Output drawer:
     * - TV idle + phone has queue → cast immediately.
     * - TV idle + phone has empty queue → connect as remote.
     * - TV playing + phone idle/paused → connect as remote without interrupting TV.
     * - Both actively playing → prompt user to choose "Control TV" or "Cast from Phone".
     */
    fun resolveTvTapAction(
        tvIsPlaying: Boolean,
        phoneIsPlaying: Boolean,
        phoneHasQueue: Boolean,
    ): TvTapAction = when {
        !tvIsPlaying && phoneHasQueue -> TvTapAction.CAST_FROM_PHONE
        !tvIsPlaying -> TvTapAction.CONNECT_REMOTE
        !phoneIsPlaying -> TvTapAction.CONNECT_REMOTE
        else -> TvTapAction.PROMPT_CHOOSE
    }
}
