package com.music.bitchord.ui.tv.companion

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.music.bitchord.data.companion.HandoffDirection
import com.music.bitchord.data.companion.HandoffTransfer
import com.music.bitchord.data.companion.PlaybackSnapshot
import com.music.bitchord.data.companion.QueueTrackItem
import com.music.bitchord.data.companion.TvCommandRequest
import com.music.bitchord.data.companion.TvCompanionProtocol
import com.music.bitchord.data.companion.TvDeviceInfoResponse
import com.music.bitchord.data.companion.TvHandoffToTvResponse
import com.music.bitchord.data.companion.TvQueueRequest
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.TvSettings
import com.music.bitchord.playback.toMediaItem
import com.music.bitchord.ui.tv.auth.TvCompanionHandler
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * Bridges TV's `MediaController`, `AudioManager`, and account pairing callbacks
 * to [TvCompanionHandler] with monotonic revision tracking and long-poll wakeup.
 */
class TvCompanionBridge(
    private val context: Context,
    private val onPairingCookie: (sessionId: String, cookie: String, accountName: String) -> Unit,
    private val accountHintProvider: () -> String? = { null },
    private val signedInProvider: () -> Boolean = { !accountHintProvider().isNullOrBlank() },
    private val onPlayingChanged: (Boolean) -> Unit = {},
    private val requestPairingDialog: () -> Boolean = { false },
    private val cancelPairingDialog: () -> Unit = {},
) : TvCompanionHandler {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val sessionEpoch = System.currentTimeMillis()
    private val revision = AtomicLong(0L)
    private val snapshotLock = Object()

    @Volatile
    private var mediaController: MediaController? = null

    @Volatile
    private var lastSnapshot: PlaybackSnapshot = PlaybackSnapshot(sessionEpoch = sessionEpoch)

    @Volatile
    private var lastWindowStart: Int = 0

    @Volatile
    private var lastIsPlaying: Boolean = false

    fun attachController(controller: MediaController?) {
        val old = mediaController
        if (old === controller) return
        old?.removeListener(playerListener)
        mediaController = controller
        controller?.addListener(playerListener)
        publishCurrentSnapshot()
    }

    fun detach() {
        mediaController?.removeListener(playerListener)
        mediaController = null
    }

    fun publishCurrentSnapshot() {
        runOnMainSync {
            captureSnapshotLocked()?.let { updateSnapshot(it) }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            captureSnapshotLocked()?.let { updateSnapshot(it) }
        }
    }

    override fun deviceInfo(): TvDeviceInfoResponse {
        val snap = currentSnapshot()
        return TvDeviceInfoResponse(
            deviceId = TvSettings.tvDeviceId.value.ifBlank { "tv" },
            displayName = TvSettings.resolvedDeviceDisplayName(),
            protocolVersion = TvCompanionProtocol.PROTOCOL_VERSION,
            acceptingPairing = false,
            accountHint = accountHintProvider(),
            isPlaying = snap.isPlaying,
            currentTitle = snap.currentTrack?.title,
            currentArtist = snap.currentTrack?.artist,
        )
    }

    override fun currentSnapshot(): PlaybackSnapshot {
        val live = runOnMainSync { captureSnapshotLocked(bumpRevision = false) }
        return live ?: lastSnapshot
    }

    override fun awaitSnapshot(sinceRevision: Long, waitMs: Long): PlaybackSnapshot {
        val deadline = System.currentTimeMillis() + waitMs.coerceIn(0L, TvCompanionProtocol.MAX_WAIT_MS)
        val (snap, timedOut) = synchronized(snapshotLock) {
            while (lastSnapshot.revision <= sinceRevision) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0L) break
                runCatching { snapshotLock.wait(remaining) }
            }
            lastSnapshot to (lastSnapshot.revision <= sinceRevision)
        }
        return if (timedOut) currentSnapshot() else snap
    }

    override fun handleCommand(request: TvCommandRequest): PlaybackSnapshot? {
        val controller = mediaController ?: return null
        val ok = runOnMainSync {
            when (request.action) {
                TvCompanionProtocol.CMD_PLAY -> {
                    controller.play(); true
                }
                TvCompanionProtocol.CMD_PAUSE -> {
                    controller.pause(); true
                }
                TvCompanionProtocol.CMD_TOGGLE -> {
                    if (controller.isPlaying || controller.playWhenReady) controller.pause() else controller.play()
                    true
                }
                TvCompanionProtocol.CMD_NEXT -> {
                    controller.seekToNextMediaItem(); true
                }
                TvCompanionProtocol.CMD_PREVIOUS -> {
                    controller.seekToPreviousMediaItem(); true
                }
                TvCompanionProtocol.CMD_JUMP -> {
                    val rawIdx = request.value?.toInt() ?: return@runOnMainSync false
                    val idx = rawIdx + lastWindowStart
                    if (idx !in 0 until controller.mediaItemCount) return@runOnMainSync false
                    controller.seekToDefaultPosition(idx)
                    true
                }
                TvCompanionProtocol.CMD_SEEK -> {
                    val pos = (request.value ?: return@runOnMainSync false).coerceAtLeast(0L)
                    controller.seekTo(pos)
                    true
                }
                TvCompanionProtocol.CMD_SHUFFLE -> {
                    val enabled = (request.value ?: 0L) != 0L
                    controller.shuffleModeEnabled = enabled
                    true
                }
                TvCompanionProtocol.CMD_REPEAT -> {
                    val mode = (request.value?.toInt() ?: 0)
                        .coerceIn(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL)
                    controller.repeatMode = mode
                    true
                }
                TvCompanionProtocol.CMD_VOLUME -> {
                    val pct = (request.value ?: return@runOnMainSync false).coerceIn(0L, 100L)
                    setSystemVolumeFraction(pct / 100f)
                    true
                }
                TvCompanionProtocol.CMD_VOLUME_DELTA -> {
                    val delta = (request.value ?: return@runOnMainSync false).coerceIn(-25L, 25L)
                    adjustSystemVolume(delta / 100f)
                    true
                }
                else -> false
            }
        } ?: false
        if (!ok) return null
        return captureAndBump()
    }

    override fun handleQueueOp(request: TvQueueRequest): PlaybackSnapshot? {
        val controller = mediaController ?: return null
        val ok = runOnMainSync {
            when (request.op) {
                TvCompanionProtocol.QUEUE_OP_PLAY_NOW -> {
                    val items = request.tracks.map { it.toSong().toMediaItem() }
                    if (items.isEmpty()) return@runOnMainSync false
                    controller.setMediaItems(items, 0, 0L)
                    controller.prepare()
                    controller.play()
                    true
                }
                TvCompanionProtocol.QUEUE_OP_REPLACE -> {
                    val maxItems = TvCompanionProtocol.MAX_QUEUE_ITEMS
                    val rawStart = (request.fromIndex ?: 0).coerceIn(0, (request.tracks.size - 1).coerceAtLeast(0))
                    val winStart = if (request.tracks.size > maxItems) {
                        (rawStart - maxItems / 2).coerceIn(0, request.tracks.size - maxItems)
                    } else {
                        0
                    }
                    val windowed = if (request.tracks.size > maxItems) {
                        request.tracks.subList(winStart, winStart + maxItems)
                    } else {
                        request.tracks
                    }
                    val items = windowed.map { it.toSong().toMediaItem() }
                    if (items.isEmpty()) return@runOnMainSync false
                    val startIdx = (rawStart - winStart).coerceIn(0, items.lastIndex)
                    val sameTrack = controller.currentMediaItem?.mediaId?.substringBefore('#') ==
                        items[startIdx].mediaId.substringBefore('#')
                    val position = if (sameTrack) controller.currentPosition.coerceAtLeast(0L) else 0L
                    val resume = if (sameTrack) controller.playWhenReady else true
                    controller.setMediaItems(items, startIdx, position)
                    controller.prepare()
                    controller.playWhenReady = resume
                    true
                }
                TvCompanionProtocol.QUEUE_OP_PLAY_NEXT -> {
                    val items = request.tracks.map { it.toSong().toMediaItem() }
                    if (items.isEmpty()) return@runOnMainSync false
                    val insertAt = (controller.currentMediaItemIndex + 1).coerceIn(0, controller.mediaItemCount)
                    controller.addMediaItems(insertAt, items)
                    true
                }
                TvCompanionProtocol.QUEUE_OP_ADD_TO_QUEUE -> {
                    val items = request.tracks.map { it.toSong().toMediaItem() }
                    if (items.isEmpty()) return@runOnMainSync false
                    controller.addMediaItems(items)
                    true
                }
                TvCompanionProtocol.QUEUE_OP_MOVE -> {
                    val from = (request.fromIndex ?: return@runOnMainSync false) + lastWindowStart
                    val to = (request.toIndex ?: return@runOnMainSync false) + lastWindowStart
                    val count = controller.mediaItemCount
                    if (from !in 0 until count || to !in 0 until count) return@runOnMainSync false
                    controller.moveMediaItem(from, to)
                    true
                }
                TvCompanionProtocol.QUEUE_OP_REMOVE -> {
                    val count = controller.mediaItemCount
                    val reqFrom = request.fromIndex?.plus(lastWindowStart)
                    val reqEntryId = request.queueEntryId
                    val idx = when {
                        reqFrom != null && reqFrom in 0 until count &&
                            (reqEntryId.isNullOrBlank() || controller.getMediaItemAt(reqFrom).mediaId == reqEntryId) -> reqFrom
                        !reqEntryId.isNullOrBlank() -> (0 until count).firstOrNull { i ->
                            controller.getMediaItemAt(i).mediaId == reqEntryId
                        }
                        reqFrom != null -> reqFrom
                        else -> null
                    } ?: return@runOnMainSync false
                    if (idx !in 0 until count) return@runOnMainSync false
                    controller.removeMediaItem(idx)
                    true
                }
                else -> false
            }
        } ?: false
        if (!ok) return null
        return captureAndBump()
    }

    override fun handleHandoffToTv(transfer: HandoffTransfer): TvHandoffToTvResponse {
        val controller = mediaController
            ?: return TvHandoffToTvResponse(accepted = false, error = "tv_player_not_ready")
        if (transfer.tracks.isEmpty()) {
            return TvHandoffToTvResponse(accepted = false, error = "empty_transferable_queue")
        }
        val capped = transfer.tracks.take(TvCompanionProtocol.MAX_QUEUE_ITEMS)
        val startIndex = transfer.startIndex.coerceIn(0, capped.lastIndex)
        val startPos = transfer.positionMs.coerceAtLeast(0L)
        val applied = runOnMainSync {
            val items = capped.map { it.toSong().toMediaItem() }
            controller.setMediaItems(items, startIndex, startPos)
            controller.shuffleModeEnabled = transfer.shuffleEnabled
            controller.repeatMode = transfer.repeatMode
                .coerceIn(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL)
            controller.prepare()
            controller.playWhenReady = transfer.playWhenReady
            true
        } ?: false
        if (!applied) {
            return TvHandoffToTvResponse(accepted = false, error = "handoff_apply_failed")
        }
        return TvHandoffToTvResponse(accepted = true, snapshot = captureAndBump())
    }

    override fun handleHandoffToPhone(): HandoffTransfer {
        val result = runOnMainSync {
            val controller = mediaController
            val snap = captureSnapshotLocked(bumpRevision = false) ?: lastSnapshot
            val wasPlaying = controller?.playWhenReady == true || snap.isPlaying
            controller?.pause()
            HandoffTransfer(
                direction = HandoffDirection.TV_TO_PHONE,
                tracks = snap.queue,
                startIndex = snap.currentIndex.coerceAtLeast(0),
                positionMs = snap.positionMs.coerceAtLeast(0L),
                playWhenReady = wasPlaying,
                shuffleEnabled = snap.shuffleEnabled,
                repeatMode = snap.repeatMode,
            )
        } ?: HandoffTransfer(
            direction = HandoffDirection.TV_TO_PHONE,
            tracks = emptyList(),
            startIndex = 0,
            positionMs = 0L,
            playWhenReady = false,
        )
        captureAndBump()
        return result
    }

    override fun onPairingCookieAccepted(sessionId: String, cookie: String, accountName: String) {
        onPairingCookie(sessionId, cookie, accountName)
    }

    override fun accountHint(): String? = accountHintProvider()

    override fun isSignedIn(): Boolean = signedInProvider()

    override fun onPairingRequested(): Boolean = runOnMainSync {
        requestPairingDialog()
    } == true

    override fun onPairingCancelled() {
        mainHandler.post { cancelPairingDialog() }
    }

    private fun captureAndBump(): PlaybackSnapshot {
        val snap = runOnMainSync { captureSnapshotLocked(bumpRevision = true) }
        return if (snap != null) {
            updateSnapshot(snap)
            snap
        } else {
            lastSnapshot
        }
    }

    private fun captureSnapshotLocked(bumpRevision: Boolean = true): PlaybackSnapshot? {
        val c = mediaController ?: return null
        val totalCount = c.mediaItemCount
        val maxItems = TvCompanionProtocol.MAX_QUEUE_ITEMS
        val windowStart = if (totalCount > maxItems) {
            val safeActive = c.currentMediaItemIndex.coerceIn(0, totalCount - 1)
            (safeActive - maxItems / 2).coerceIn(0, totalCount - maxItems)
        } else {
            0
        }
        val windowEnd = (windowStart + maxItems).coerceAtMost(totalCount)
        lastWindowStart = windowStart
        val queue = ArrayList<QueueTrackItem>((windowEnd - windowStart).coerceAtLeast(0))
        var activeIdx = -1
        for (i in windowStart until windowEnd) {
            val item = c.getMediaItemAt(i)
            val meta = item.mediaMetadata
            val vid = item.mediaId.substringBefore('#').takeIf { it.isNotBlank() }
                ?: item.requestMetadata.mediaUri?.lastPathSegment?.takeIf { it.isNotBlank() }
                ?: continue
            val resolvedArt = com.music.bitchord.playback.ArtworkContentProvider.resolveOriginal(
                meta.artworkUri,
                meta.extras?.getString(com.music.bitchord.playback.EXTRA_ORIGINAL_ARTWORK_URI),
            )?.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
                ?: if (YT_VIDEO_ID.matches(vid)) "https://i.ytimg.com/vi/$vid/hqdefault.jpg" else null
            if (i == c.currentMediaItemIndex) activeIdx = queue.size
            queue.add(
                QueueTrackItem(
                    videoId = vid,
                    title = meta.title?.toString().orEmpty(),
                    artist = meta.artist?.toString().orEmpty(),
                    album = meta.albumTitle?.toString(),
                    artworkUrl = resolvedArt,
                    durationMs = if (i == c.currentMediaItemIndex && c.duration > 0L) c.duration else 0L,
                    queueEntryId = item.mediaId.ifBlank { "${vid}_$i" },
                ),
            )
        }
        val rev = if (bumpRevision) revision.incrementAndGet() else revision.get()
        return PlaybackSnapshot(
            revision = rev,
            sessionEpoch = sessionEpoch,
            serverTimestampMs = System.currentTimeMillis(),
            currentTrack = queue.getOrNull(activeIdx),
            currentIndex = activeIdx,
            positionMs = c.currentPosition.coerceAtLeast(0L),
            durationMs = c.duration.coerceAtLeast(0L),
            isPlaying = c.isPlaying,
            playWhenReady = c.playWhenReady,
            playbackState = c.playbackState,
            shuffleEnabled = c.shuffleModeEnabled,
            repeatMode = c.repeatMode,
            volume = readSystemVolumeFraction(),
            queue = queue,
        )
    }

    private fun updateSnapshot(snap: PlaybackSnapshot) {
        synchronized(snapshotLock) {
            if (snap.revision < lastSnapshot.revision) return
            lastSnapshot = snap
            snapshotLock.notifyAll()
        }
        if (snap.isPlaying != lastIsPlaying) {
            lastIsPlaying = snap.isPlaying
            onPlayingChanged(snap.isPlaying)
        }
    }

    private fun readSystemVolumeFraction(): Float {
        val am = audioManager ?: return 0.5f
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        return (cur.toFloat() / max.toFloat()).coerceIn(0f, 1f)
    }

    private fun setSystemVolumeFraction(fraction: Float) {
        val am = audioManager ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = (fraction.coerceIn(0f, 1f) * max).roundToInt().coerceIn(0, max)
        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
    }

    private fun adjustSystemVolume(deltaFraction: Float) {
        val am = audioManager ?: return
        if (deltaFraction == 0f) return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        val rawDelta = (deltaFraction * max).roundToInt()
        val step = if (rawDelta == 0) if (deltaFraction > 0f) 1 else -1 else rawDelta
        val target = (cur + step).coerceIn(0, max)
        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
    }

    private fun <T> runOnMainSync(block: () -> T): T? {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return runCatching { block() }.getOrNull()
        }
        var result: T? = null
        val latch = CountDownLatch(1)
        mainHandler.post {
            try {
                result = runCatching { block() }.getOrNull()
            } finally {
                latch.countDown()
            }
        }
        latch.await(2_000L, TimeUnit.MILLISECONDS)
        return result
    }

    private fun QueueTrackItem.toSong(): Song = Song(
        videoId = videoId,
        title = title,
        artist = artist,
        thumbnailUrl = artworkUrl,
        fromAutoplay = false,
    )

    private companion object {
        val YT_VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
    }
}
