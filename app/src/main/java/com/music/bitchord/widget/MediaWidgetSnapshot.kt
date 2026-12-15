package com.music.bitchord.widget

import android.content.Context
import androidx.media3.common.Player
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * What the sound is doing, as opposed to what the play button says.
 *
 * [MediaWidgetSnapshot.isPlaying] answers "was play pressed"; this answers "can
 * anything be heard", which is what the vinyl widget's record turns to.
 */
internal enum class PlaybackPhase { PLAYING, BUFFERING, STOPPED }

/** [playWhenReady] and [isPlaying] as the session's player reports them, [state] a `Player.STATE_*`. */
internal fun playbackPhase(playWhenReady: Boolean, isPlaying: Boolean, state: Int): PlaybackPhase = when {
    !playWhenReady -> PlaybackPhase.STOPPED
    isPlaying -> PlaybackPhase.PLAYING
    state == Player.STATE_BUFFERING -> PlaybackPhase.BUFFERING
    // Ended, failed, or silenced by a call: nothing is on its way.
    else -> PlaybackPhase.STOPPED
}

/** One coming track. [offset] counts from the playing one, so 1 is next. */
internal data class UpNext(val offset: Int, val mediaId: String, val title: String, val artist: String)

/**
 * Everything a home-screen widget needs to know about playback.
 *
 * Persisted rather than read live, because a widget outlives the app. It is on
 * screen while the process is dead, after a reboot, and in the seconds before a
 * launcher's first update reaches us — none of which a
 * [MediaController][androidx.media3.session.MediaController] can serve, since
 * connecting one means starting [PlaybackService][com.music.bitchord.playback.PlaybackService]
 * just to find out what to draw. So the service writes here whenever the answer
 * changes ([publishWidgetState][com.music.bitchord.playback.PlaybackService]) and
 * the widget only ever reads a file.
 */
internal data class MediaWidgetSnapshot(
    val mediaId: String?,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    /**
     * Whether the transport should show a pause glyph.
     *
     * This tracks `player.playWhenReady`, **not** `player.isPlaying`. The
     * difference matters more here than almost anywhere else in the app: a
     * YouTube track has to be resolved through NewPipe before it can buffer, and
     * that can run for seconds, all of which `isPlaying` spends false. Keyed on
     * it, a widget would answer a tap by leaving the play glyph exactly where it
     * was — the one thing that makes a control feel broken. `playWhenReady`
     * flips the instant the command lands, which is also what the media
     * notification shows.
     */
    val isPlaying: Boolean,
    val hasPrevious: Boolean,
    val hasNext: Boolean,
    /** Whether the track is liked. Drawn by the 4×1 widget's star. */
    val isLiked: Boolean = false,
    /**
     * Whether Like is offered for this track at all — the player's own rule:
     * signed in, and not a local file or a download. The star is hidden, not
     * disabled, when it is false, as it is in the player.
     */
    val canLike: Boolean = false,
    /** Whether shuffle is on. Drawn by the 4×1 widget's Shuffle. */
    val shuffleEnabled: Boolean = false,
    /** Whether anything can be heard. Drawn by the vinyl widget's record and arm. */
    val phase: PlaybackPhase = PlaybackPhase.STOPPED,
    /** The next few tracks, for the vinyl widget's queue. */
    val upNext: List<UpNext> = emptyList(),
) {
    /** Whether there is a track to draw at all. */
    val hasTrack: Boolean get() = mediaId != null

    companion object {

        val EMPTY = MediaWidgetSnapshot(
            mediaId = null,
            title = "",
            artist = "",
            artworkUrl = null,
            isPlaying = false,
            hasPrevious = false,
            hasNext = false,
        )

        fun save(context: Context, snapshot: MediaWidgetSnapshot) {
            prefs(context).edit()
                .putString(KEY_MEDIA_ID, snapshot.mediaId)
                .putString(KEY_TITLE, snapshot.title)
                .putString(KEY_ARTIST, snapshot.artist)
                .putString(KEY_ARTWORK, snapshot.artworkUrl)
                .putBoolean(KEY_PLAYING, snapshot.isPlaying)
                .putBoolean(KEY_HAS_PREVIOUS, snapshot.hasPrevious)
                .putBoolean(KEY_HAS_NEXT, snapshot.hasNext)
                .putBoolean(KEY_LIKED, snapshot.isLiked)
                .putBoolean(KEY_CAN_LIKE, snapshot.canLike)
                .putBoolean(KEY_SHUFFLE, snapshot.shuffleEnabled)
                .putString(KEY_PHASE, snapshot.phase.name)
                .putString(KEY_UP_NEXT, encodeUpNext(snapshot.upNext))
                .apply()
        }

        /** The last state published by the live playback service. */
        fun load(context: Context): MediaWidgetSnapshot {
            val prefs = prefs(context)
            val mediaId = prefs.getString(KEY_MEDIA_ID, null)
            if (mediaId != null) {
                return MediaWidgetSnapshot(
                    mediaId = mediaId,
                    title = prefs.getString(KEY_TITLE, "").orEmpty(),
                    artist = prefs.getString(KEY_ARTIST, "").orEmpty(),
                    artworkUrl = prefs.getString(KEY_ARTWORK, null),
                    isPlaying = prefs.getBoolean(KEY_PLAYING, false),
                    hasPrevious = prefs.getBoolean(KEY_HAS_PREVIOUS, false),
                    hasNext = prefs.getBoolean(KEY_HAS_NEXT, false),
                    isLiked = prefs.getBoolean(KEY_LIKED, false),
                    canLike = prefs.getBoolean(KEY_CAN_LIKE, false),
                    shuffleEnabled = prefs.getBoolean(KEY_SHUFFLE, false),
                    phase = PlaybackPhase.entries.firstOrNull { it.name == prefs.getString(KEY_PHASE, null) }
                        ?: PlaybackPhase.STOPPED,
                    upNext = decodeUpNext(prefs.getString(KEY_UP_NEXT, null)),
                )
            }
            return EMPTY
        }

        /** Where the snapshot lives; the Quick Settings tile watches it for changes. */
        fun prefs(context: Context) =
            context.getSharedPreferences("bitchord_widget", Context.MODE_PRIVATE)

        /** How many coming tracks are kept; a widget is a glance, not the queue screen. */
        const val MAX_UP_NEXT = 20

        private const val MAX_TEXT = 200

        fun encodeUpNext(rows: List<UpNext>): String = buildJsonArray {
            for (row in rows.take(MAX_UP_NEXT)) addJsonObject {
                put("o", row.offset)
                put("id", row.mediaId)
                put("t", row.title.take(MAX_TEXT))
                put("a", row.artist.take(MAX_TEXT))
            }
        }.toString()

        /** Empty for anything unreadable: a widget without a queue beats one that can't draw. */
        fun decodeUpNext(stored: String?): List<UpNext> {
            if (stored.isNullOrBlank()) return emptyList()
            return runCatching {
                Json.parseToJsonElement(stored).jsonArray.map { element ->
                    val row = element.jsonObject
                    fun text(key: String) = row.getValue(key).jsonPrimitive.content
                    UpNext(row.getValue("o").jsonPrimitive.int, text("id"), text("t"), text("a"))
                }
            }.getOrDefault(emptyList())
        }

        private const val KEY_PHASE = "phase"
        private const val KEY_UP_NEXT = "up_next"
        private const val KEY_MEDIA_ID = "media_id"
        private const val KEY_TITLE = "title"
        private const val KEY_ARTIST = "artist"
        private const val KEY_ARTWORK = "artwork"
        private const val KEY_PLAYING = "playing"
        private const val KEY_HAS_PREVIOUS = "has_previous"
        private const val KEY_HAS_NEXT = "has_next"
        private const val KEY_LIKED = "liked"
        private const val KEY_CAN_LIKE = "can_like"
        private const val KEY_SHUFFLE = "shuffle"
    }
}
