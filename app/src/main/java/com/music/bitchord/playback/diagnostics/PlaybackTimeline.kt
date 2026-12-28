package com.music.bitchord.playback.diagnostics

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import com.music.bitchord.data.AppDiagnostics
import com.music.bitchord.data.DiagnosticLog
import com.music.bitchord.playback.StableSessionPlayer
import com.music.bitchord.playback.background.BackgroundNotice
import java.io.IOException
import java.util.Locale
import kotlin.math.abs

/**
 * The story of playback for the exported log: what the player did, when and why. A track is only ever
 * `#N`, so no title, file name or address is written.
 *
 * It listens to the session's one player, which stays the same through crossfades and rebuilds.
 * [listenTo] hears the players behind it. Everything runs on the main thread.
 */
@OptIn(UnstableApi::class)
internal class PlaybackTimeline(
    private val log: (line: String, urgent: Boolean) -> Unit,
    private val clock: () -> Long,
    /** Runs a task after a delay in ms and returns how to cancel it. */
    private val later: (Long, () -> Unit) -> (() -> Unit),
    /** The output and the phone, for the line that says all is well. */
    private val surroundings: () -> String = { "" },
    /** Something plays; and the app was found not to have run while it did. */
    private val onPlaying: () -> Unit = {},
    private val onNotRun: () -> Unit = {},
    private val origin: (String, MediaItem?) -> String = TrackOrigin::kind,
    /** Which of the players behind the session's one it is on now. */
    private val deckOf: (Player?) -> Player? = {
        ((it as? StableSessionPlayer)?.currentDelegate as? ForwardingPlayer)?.wrappedPlayer
    },
) : Player.Listener {

    private var player: Player? = null
    private val numbers = LinkedHashMap<String, Int>()
    private var nextNumber = 1
    private var waitingSinceMs: Long? = null
    private var stopWaitCheck: (() -> Unit)? = null
    private var stopHeartbeat: (() -> Unit)? = null
    private var stopRunCheck: (() -> Unit)? = null
    private var lastRanAtMs: Long? = null
    private val counts = HashMap<String, Int>()

    fun attach(next: Player) {
        detach()
        player = next
        next.addListener(this)
        log("playback service started", false)
    }

    fun detach() {
        val old = player ?: return
        player = null
        runCatching { old.removeListener(this) }
        stopWaitCheck?.invoke()
        stopHeartbeat?.invoke()
        stopRunCheck?.invoke()
        stopRunCheck = null
        lastRanAtMs = null
        stopWaitCheck = null
        stopHeartbeat = null
        waitingSinceMs = null
        log("playback service stopped", true)
    }

    /** One line with the state of everything, written while playing and before an export. */
    fun noteStatus() {
        val now = player ?: return
        runCatching {
            log(
                "status: ${if (now.isPlaying) "playing" else "not playing"} ${track(now.currentMediaItem)} at " +
                    "${seconds(now.currentPosition)}, ${now.totalBufferedDuration / 1_000} s ready, ${surroundings()}",
                false,
            )
        }
    }

    private fun number(mediaId: String): Int = numbers[mediaId] ?: nextNumber++.also {
        if (numbers.size == MAX_TRACKS) numbers.remove(numbers.keys.first())
        numbers[mediaId] = it
    }

    private fun track(item: MediaItem?): String = item?.let { "track #${number(it.mediaId)}" } ?: "no track"

    private fun at(): String = player?.let { " at ${seconds(it.currentPosition)}" }.orEmpty()

    /** For events that can repeat without end. */
    private fun counted(kind: String, line: (Int) -> String) {
        val count = counts.merge(kind, 1, Int::plus) ?: 1
        if (DiagnosticLog.worthLogging(count)) log(line(count), false)
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        val why = when (reason) {
            Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST -> "asked by the listener or the app"
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> "another app took the audio"
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> "the output was unplugged"
            Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE -> "a remote"
            Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM -> "end of the track"
            else -> "reason $reason"
        }
        log("${if (playWhenReady) "play" else "pause"}${at()}: $why", !playWhenReady)
        if (playWhenReady) watchForData() else endWait(report = false)
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        when (playbackState) {
            Player.STATE_BUFFERING -> if (player?.playWhenReady == true) watchForData()
            Player.STATE_READY -> endWait(report = true)
            Player.STATE_ENDED -> {
                endWait(report = false)
                log("queue ended", false)
            }
            Player.STATE_IDLE -> {
                endWait(report = false)
                log("player stopped${at()}", true)
            }
        }
    }

    /** Playback that should be heard has no audio yet; a wait that never ends is logged on its own. */
    private fun watchForData() {
        if (player?.playbackState != Player.STATE_BUFFERING || waitingSinceMs != null) return
        waitingSinceMs = clock()
        stopWaitCheck = later(LONG_WAIT_MS) {
            if (waitingSinceMs != null) log("still waiting for audio after ${LONG_WAIT_MS / 1_000} s${at()}", true)
        }
    }

    private fun endWait(report: Boolean) {
        stopWaitCheck?.invoke()
        stopWaitCheck = null
        val waited = clock() - (waitingSinceMs ?: return)
        waitingSinceMs = null
        if (report && waited >= SHORT_WAIT_MS) log("waited $waited ms for audio${at()}", false)
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        stopHeartbeat?.invoke()
        stopHeartbeat = null
        if (isPlaying) scheduleHeartbeat()
        stopRunCheck?.invoke()
        stopRunCheck = null
        noteTimeNotRun()
        lastRanAtMs = null
        if (isPlaying) {
            onPlaying()
            scheduleRunCheck()
        }
    }

    /** A phone can freeze the app while its notification still says "playing"; nothing else would show it. */
    private fun scheduleRunCheck() {
        lastRanAtMs = clock()
        stopRunCheck = later(RUN_CHECK_MS) {
            noteTimeNotRun()
            scheduleRunCheck()
        }
    }

    private fun noteTimeNotRun() {
        val away = clock() - (lastRanAtMs ?: return)
        if (away >= NOT_RUN_MS) {
            log("the app did not run for about ${away / 1_000} s while playing; ${surroundings()}", true)
            onNotRun()
        }
    }

    private fun scheduleHeartbeat() {
        stopHeartbeat = later(HEARTBEAT_MS) {
            noteStatus()
            scheduleHeartbeat()
        }
    }

    override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
        log(
            when (playbackSuppressionReason) {
                Player.PLAYBACK_SUPPRESSION_REASON_NONE -> "no longer silenced by Android"
                Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS ->
                    "silenced: another app has the audio for now"
                Player.PLAYBACK_SUPPRESSION_REASON_UNSUITABLE_AUDIO_OUTPUT -> "silenced: no suitable output"
                else -> "silenced: reason $playbackSuppressionReason"
            },
            false,
        )
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val how = when (reason) {
            Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> "after the one before"
            Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> "repeated"
            Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> "skipped to"
            else -> "queue changed"
        }
        val kind = mediaItem?.let { runCatching { origin(it.mediaId, it) }.getOrNull() }
        log("${track(mediaItem)} ($how)${kind?.let { ", $it" }.orEmpty()}", false)
    }

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) =
        log("speed ${playbackParameters.speed}, pitch ${playbackParameters.pitch}", false)

    override fun onPlayerError(error: PlaybackException) =
        log("playback error ${error.errorCode} ${causes(error.cause)}${at()}", true)

    /** What [deck], a player behind the session, reports about the sound itself. */
    fun listenTo(deck: Player): AnalyticsListener = object : AnalyticsListener {
        private fun of(event: AnalyticsListener.EventTime): String {
            val timeline = event.timeline
            if (timeline.isEmpty || event.windowIndex !in 0 until timeline.windowCount) return "no track"
            return track(timeline.getWindow(event.windowIndex, Timeline.Window()).mediaItem)
        }

        /**
         * Taken from here because the session's player reads its position live: by the time it reports a
         * seek, its old position is the new one. Only the deck the session is on counts: another one is
         * put in place for the next track, or for a better copy of this one.
         */
        override fun onPositionDiscontinuity(
            eventTime: AnalyticsListener.EventTime,
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            val id = newPosition.mediaItem?.mediaId ?: return
            if (oldPosition.mediaItem?.mediaId != id || oldPosition.mediaItemIndex != newPosition.mediaItemIndex) return
            if (deckOf(player) !== deck) return
            val from = oldPosition.positionMs
            val to = newPosition.positionMs
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                log("seek ${seconds(from)} -> ${seconds(to)}", false)
            } else if (reason != Player.DISCONTINUITY_REASON_AUTO_TRANSITION && abs(to - from) >= JUMP_MS) {
                log("position jumped ${seconds(from)} -> ${seconds(to)}", false)
            }
        }

        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) = log(
            "${of(eventTime)} format: ${format.sampleMimeType} ${format.sampleRate} Hz, ${format.channelCount} ch, " +
                "encoding ${format.pcmEncoding}" +
                if (format.bitrate > 0) ", ${format.bitrate / 1_000} kbps" else "",
            false,
        )

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) = log("decoder $decoderName ready in $initializationDurationMs ms", false)

        override fun onAudioTrackInitialized(
            eventTime: AnalyticsListener.EventTime,
            audioTrackConfig: AudioSink.AudioTrackConfig,
        ) = log(
            "Android output opened: ${audioTrackConfig.sampleRate} Hz, encoding ${audioTrackConfig.encoding}, " +
                "buffer ${audioTrackConfig.bufferSize}",
            false,
        )

        override fun onAudioUnderrun(
            eventTime: AnalyticsListener.EventTime,
            bufferSize: Int,
            bufferSizeMs: Long,
            elapsedSinceLastFeedMs: Long,
        ) = counted("underrun") {
            "sound dropped out (count $it): ${of(eventTime)}, buffer $bufferSizeMs ms, " +
                "last fed $elapsedSinceLastFeedMs ms before"
        }

        override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) =
            counted("sink") { "output error (count $it): ${causes(audioSinkError)}" }

        override fun onAudioCodecError(eventTime: AnalyticsListener.EventTime, audioCodecError: Exception) =
            counted("codec") { "decoder error (count $it): ${causes(audioCodecError)}" }

        override fun onLoadError(
            eventTime: AnalyticsListener.EventTime,
            loadEventInfo: LoadEventInfo,
            mediaLoadData: MediaLoadData,
            error: IOException,
            wasCanceled: Boolean,
        ) {
            if (!wasCanceled) counted("load") { "reading ${of(eventTime)} failed (count $it): ${causes(error)}" }
        }
    }

    companion object {
        const val HEARTBEAT_MS = 5 * 60_000L
        const val RUN_CHECK_MS = 10_000L

        /** Longer than [RUN_CHECK_MS] by more than a busy main thread explains. */
        const val NOT_RUN_MS = 15_000L
        const val LONG_WAIT_MS = 3_000L
        const val SHORT_WAIT_MS = 300L
        const val JUMP_MS = 2_000L
        private const val MAX_TRACKS = 500

        /** The kinds of error, never their messages: those can hold paths and addresses. */
        fun causes(error: Throwable?): String =
            generateSequence(error) { it.cause }.take(4).joinToString(" <- ") {
                it.javaClass.simpleName + when (it) {
                    is HttpDataSource.InvalidResponseCodeException -> " HTTP ${it.responseCode}"
                    is AudioSink.WriteException -> " ${it.errorCode}"
                    is AudioSink.InitializationException -> " ${it.audioTrackState}"
                    else -> ""
                }
            }.ifEmpty { "no cause" }

        fun seconds(ms: Long): String = "%d:%02d".format(Locale.ROOT, ms / 60_000, ms / 1_000 % 60)

        /** The one of the playback service. */
        val shared: PlaybackTimeline by lazy {
            val main = android.os.Handler(android.os.Looper.getMainLooper())
            PlaybackTimeline(
                log = { line, urgent -> AppDiagnostics.recordPlayback(line, urgent) },
                clock = android.os.SystemClock::elapsedRealtime,
                later = { delayMs, task ->
                    val run = Runnable { task() }
                    main.postDelayed(run, delayMs)
                    val cancel = { main.removeCallbacks(run) }
                    cancel
                },
                surroundings = PlaybackDiagnostics::surroundings,
                onPlaying = BackgroundNotice::notePlayed,
                onNotRun = PlaybackDiagnostics::noteNotRun,
            )
        }
    }
}
