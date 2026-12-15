package com.music.bitchord.widget

import com.music.bitchord.ui.player.TurntableDeck

/** What fits. Decided by size alone, so a resize is all it takes to get more or less. */
internal enum class VinylTier {
    /** Record player, title, play. */
    SMALL,

    /** Record player beside the track and its controls, and what's next if there's a line for it. */
    WIDE,

    /** Record player above the track and its controls, then the queue. */
    TALL,

    /** [WIDE] with Like, Shuffle and the queue beneath. */
    LARGE,
}

/** All in dp. */
internal data class VinylWidgetSpec(
    val tier: VinylTier,
    val padding: Float,
    val deckWidth: Float,
    val deckHeight: Float,
    /** The row or column the deck is in, where that is taller than the deck itself. */
    val deckRowHeight: Float,
    /** Dropped before anything else is when large text leaves no room. */
    val showsArtist: Boolean,
    /** Room for [WIDE][VinylTier.WIDE]'s single line of what's next, or a queue worth having below. */
    val showsQueue: Boolean,
) {
    companion object {
        const val BUTTON = 48f

        /** Previous, play and next side by side. A tier that can't hold them isn't used. */
        const val TRANSPORT = BUTTON * 3
        const val GAP = 10f
        const val TITLE = 22f
        const val ARTIST = 19f

        /** Two lines of a queue, or one and the top of another, which says there is more. */
        private const val QUEUE = 52f
        private const val NEXT_UP = 18f
        private const val MIN_DECK = 64f
        private const val TALL_MIN = 190f

        /** The biggest tier whose every part fits; [VinylTier.SMALL] always does. */
        fun of(width: Float, height: Float, fontScale: Float): VinylWidgetSpec {
            val text = fontScale.coerceIn(0.85f, 2f)
            val tall = height >= TALL_MIN
            val padding = if (tall) 12f else 8f
            val innerW = width - padding * 2
            val innerH = height - padding * 2
            val titled = TITLE * text + BUTTON
            val full = titled + ARTIST * text
            val queue = QUEUE * text
            val beside = innerW - TRANSPORT - GAP

            fun deck(tier: VinylTier, maxWidth: Float, maxHeight: Float, row: Float, artist: Boolean, queued: Boolean): VinylWidgetSpec {
                val deckHeight = minOf(maxWidth / TurntableDeck.ASPECT, maxHeight).coerceAtLeast(1f)
                return VinylWidgetSpec(
                    tier, padding, deckHeight * TurntableDeck.ASPECT, deckHeight, maxOf(row, deckHeight), artist, queued,
                )
            }

            if (beside >= MIN_DECK * TurntableDeck.ASPECT) {
                if (tall && innerH >= full + BUTTON + queue) {
                    val row = (innerH * 0.56f).coerceIn(full, innerH - BUTTON - queue)
                    return deck(VinylTier.LARGE, beside, row, full, artist = true, queued = true)
                }
                if (innerH >= titled) {
                    val artist = innerH >= full
                    return deck(VinylTier.WIDE, beside, innerH, innerH, artist, artist && innerH >= full + NEXT_UP * text)
                }
            }
            if (tall && innerW >= TRANSPORT && innerH >= full + MIN_DECK) {
                val room = innerH - full
                return deck(
                    VinylTier.TALL, innerW, room, 0f, artist = true,
                    queued = room - innerW / TurntableDeck.ASPECT >= queue,
                )
            }
            return deck(VinylTier.SMALL, innerW, innerH - BUTTON, 0f, artist = false, queued = false)
        }
    }
}
