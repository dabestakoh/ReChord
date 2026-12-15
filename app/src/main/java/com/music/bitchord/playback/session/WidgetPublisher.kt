package com.music.bitchord.playback.session

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.music.bitchord.data.LikeState
import com.music.bitchord.data.OfflinePlaylists
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.playback.QueueShuffle
import com.music.bitchord.playback.toSong
import com.music.bitchord.wear.WearBridge
import com.music.bitchord.widget.MediaWidget
import com.music.bitchord.widget.MediaWidgetSnapshot
import com.music.bitchord.widget.PlaybackPhase
import com.music.bitchord.widget.UpNext
import com.music.bitchord.widget.playbackPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Tells the home-screen widgets, and the watch behind them, what is playing. Main thread only. */
internal class WidgetPublisher(
    private val context: Context,
    private val scope: CoroutineScope,
    private val host: Host,
) {
    interface Host {
        /** The phone's own player, which holds the queue. */
        val player: ExoPlayer?

        /**
         * The session's player, which answers for Cast or the watch while one is the speaker.
         * Not the facade the session holds: that one keeps its own copy of the state, and inside
         * the player's callbacks, where the widgets are published, it is still the copy from before.
         */
        val sessionPlayer: Player?
        fun canLike(item: MediaItem?): Boolean
    }

    init {
        alive = true
    }

    private var last: MediaWidgetSnapshot? = null
    private var queueJob: Job? = null

    /**
     * Kept out of the queue's own saving even though every caller does both: that
     * one also runs from a per-second sampler, and pushing a bitmap to the
     * launcher once a second would be a lot of work to redraw the same picture.
     *
     * [playing] overrides what the player reports, for the callers that know
     * better than it does — teardown above all, where the player is still
     * nominally set to play right up to the moment it is released.
     */
    fun publish(playing: Boolean? = null) {
        val exoPlayer = host.player
        val song = exoPlayer?.currentMediaItem?.toSong()
        if (song == null) {
            // Clearing the queue is a real state: do not leave the launcher
            // and the watch showing the last track's controls forever.
            MediaWidgetSnapshot.save(context, MediaWidgetSnapshot.EMPTY)
            // Not before the player exists: the last queue is about to be
            // restored, and the widgets would blink empty in between.
            if (exoPlayer != null && last != MediaWidgetSnapshot.EMPTY) MediaWidget.refresh(context)
            last = MediaWidgetSnapshot.EMPTY
            return
        }
        // LikeState only knows ratings this process has seen: a fresh service
        // started from the widget or a restart has none until something seeds
        // it. Unknown is not "not liked", so keep what was last published for
        // this same track rather than emptying a heart that was right.
        val liked = (if (song.localUri != null) OfflinePlaylists.isLiked(song) else null)
            ?: LikeState.overrides.value[song.videoId]?.let { it == LikeStatus.LIKE }
            ?: MediaWidgetSnapshot.load(context).takeIf { it.mediaId == song.videoId }?.isLiked
            ?: false
        val reported: Player = host.sessionPlayer ?: exoPlayer
        val snapshot = MediaWidgetSnapshot(
            mediaId = song.videoId,
            title = song.title,
            artist = song.artist,
            artworkUrl = song.thumbnailUrl,
            // playWhenReady, not isPlaying — see MediaWidgetSnapshot.isPlaying.
            isPlaying = playing ?: reported.playWhenReady,
            hasPrevious = exoPlayer.hasPreviousMediaItem(),
            hasNext = exoPlayer.hasNextMediaItem(),
            isLiked = liked,
            canLike = host.canLike(exoPlayer.currentMediaItem),
            shuffleEnabled = QueueShuffle.enabled.value,
            phase = phaseOf(reported, playing),
            upNext = upNext(exoPlayer),
        )
        last = snapshot
        MediaWidgetSnapshot.save(context, snapshot)
        MediaWidget.refresh(context)
        // The watch app follows the widget — same moments, same snapshot.
        WearBridge.publish(context, snapshot, reported, playing)
    }

    /**
     * A track was added, moved or removed. Edits arrive in bursts — a playlist
     * queued row by row, a drag — so one redraw answers all of them, and none is
     * spent on an edit further down than a widget shows.
     */
    fun onQueueChanged() {
        queueJob?.cancel()
        queueJob = scope.launch {
            delay(QUEUE_SETTLE_MS)
            val exoPlayer = host.player ?: return@launch
            val before = last
            if (before == null || exoPlayer.mediaItemCount == 0) {
                publish()
                return@launch
            }
            if (before.upNext != upNext(exoPlayer) ||
                before.hasNext != exoPlayer.hasNextMediaItem() ||
                before.hasPrevious != exoPlayer.hasPreviousMediaItem()
            ) {
                publish()
            }
        }
    }

    /** Loading, ending and failing can all happen without play or pause changing. */
    fun onPlaybackStateChanged() {
        val exoPlayer = host.player ?: return
        val before = last ?: return
        if (before.hasTrack && before.phase != phaseOf(host.sessionPlayer ?: exoPlayer, null)) publish()
    }

    /** The service is going: one last word, and nothing after it. */
    fun close() {
        queueJob?.cancel()
        publish(playing = false)
        alive = false
    }

    private fun phaseOf(player: Player, playing: Boolean?): PlaybackPhase =
        playbackPhase(playing ?: player.playWhenReady, player.isPlaying, player.playbackState)

    private fun upNext(player: Player): List<UpNext> {
        val current = player.currentMediaItemIndex
        val end = minOf(player.mediaItemCount - 1, current + MediaWidgetSnapshot.MAX_UP_NEXT)
        return (current + 1..end).map { index ->
            val item = player.getMediaItemAt(index)
            UpNext(
                offset = index - current,
                mediaId = item.mediaId,
                title = item.mediaMetadata.title?.toString().orEmpty(),
                artist = item.mediaMetadata.artist?.toString().orEmpty(),
            )
        }
    }

    companion object {
        private const val QUEUE_SETTLE_MS = 150L

        /**
         * Whether a playback service is running in this process. A saved snapshot
         * that says "playing" is only believed while one is: if Android killed
         * the last one, nothing was left to write otherwise.
         */
        @Volatile
        var alive = false
            private set
    }
}
