package com.music.bitchord.playback.companion

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.music.bitchord.data.companion.CompanionDevice
import com.music.bitchord.data.companion.HandoffTransfer
import com.music.bitchord.data.companion.PlaybackSnapshot
import com.music.bitchord.data.companion.QueueTrackItem
import com.music.bitchord.data.companion.TvCompanionConnectionState
import com.music.bitchord.data.companion.TvCompanionProtocol
import com.music.bitchord.data.companion.TvHandoffFilter
import com.music.bitchord.data.companion.TvQueueRequest
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.playback.cast.CastSink
import com.music.bitchord.playback.cast.RemoteSpeaker
import com.music.bitchord.playback.fromAutoplay
import com.music.bitchord.playback.toMediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

internal class TvCompanionSpeaker(
    private val scope: CoroutineScope,
    private val localPlayer: () -> ExoPlayer?,
    private val onChanged: () -> Unit,
    private val onStationPivot: () -> Unit,
) : RemoteSpeaker, TvCompanionClient.TvSpeakerCallback {

    override var sink: CastSink? = null

    @Volatile
    override var active: Boolean = false
        private set

    override val ownsQueueRemotely: Boolean get() = active
    override val controlsVolume: Boolean get() = AppSettings.tvCompanionVolumeControl.value

    @Volatile
    private var snapshot: PlaybackSnapshot = PlaybackSnapshot()

    @Volatile
    private var lastSyncedQueueKeys: List<String> = emptyList()

    @Volatile
    private var lastSyncedSnapshotKeys: List<String> = emptyList()

    @Volatile
    private var lastSyncedIndex: Int = -1

    @Volatile
    private var applyingMirror: Boolean = false

    @Volatile
    private var pendingPlayNowKey: String? = null

    @Volatile
    private var pendingReplacedKeys: Set<String> = emptySet()

    init {
        TvCompanionClient.speakerCallback = this
        val existing = TvCompanionClient.connectionState.value as? TvCompanionConnectionState.Connected
        if (existing != null) {
            onConnectedSnapshot(existing.device, existing.snapshot)
        }
    }

    override val playWhenReady: Boolean get() = snapshot.playWhenReady
    override val isPlaying: Boolean get() = snapshot.isPlaying
    override val playbackState: Int get() = snapshot.playbackState
    override val positionMs: Long get() = snapshot.positionMs
    override val durationMs: Long
        get() = if (snapshot.durationMs > 0L) snapshot.durationMs else C.TIME_UNSET
    override val deviceVolume: Int
        get() = (TvCompanionClient.volume.value * 100f).toInt().coerceIn(0, 100)

    override fun play() {
        TvCompanionClient.sendCommand(TvCompanionProtocol.CMD_PLAY)
    }

    override fun pause() {
        TvCompanionClient.sendCommand(TvCompanionProtocol.CMD_PAUSE)
    }

    override fun seekTo(positionMs: Long) {
        snapshot = snapshot.copy(positionMs = positionMs.coerceAtLeast(0L))
        TvCompanionClient.sendCommand(TvCompanionProtocol.CMD_SEEK, positionMs.coerceAtLeast(0L))
        sink?.onRemotePlaybackChanged()
    }

    override fun setVolume(fraction: Float) {
        TvCompanionClient.setVolume(fraction)
        sink?.onRemoteVolumeChanged()
    }

    override fun onLocalTransition(item: MediaItem?, reason: Int) {
        if (!active || applyingMirror || item == null) return
        if (item.mediaId in pendingReplacedKeys) return
        val vid = resolveVideoId(item)
        if (vid.isBlank()) return
        if (snapshot.currentTrack?.let { it.queueEntryId == item.mediaId || it.videoId == vid } == true) {
            return
        }
        val localIdx = localPlayer()?.currentMediaItemIndex
        val targetIdx = if (
            localIdx != null &&
            snapshot.queue.getOrNull(localIdx)?.let { it.queueEntryId == item.mediaId || it.videoId == vid } == true
        ) {
            localIdx
        } else {
            snapshot.queue.indexOfFirst { it.queueEntryId == item.mediaId || it.videoId == vid }
        }
        if (targetIdx >= 0) {
            TvCompanionClient.sendCommand(TvCompanionProtocol.CMD_JUMP, targetIdx.toLong())
            return
        }
        val uriStr = item.localConfiguration?.uri?.toString()
            ?: item.requestMetadata.mediaUri?.toString()
        if (!TvHandoffFilter.isTransferableCatalogTrack(vid, uriStr)) return
        val track = item.toQueueTrackItem(vid)
        pendingPlayNowKey = item.mediaId.ifBlank { vid }
        TvCompanionClient.sendQueueOp(
            TvQueueRequest(
                op = TvCompanionProtocol.QUEUE_OP_PLAY_NOW,
                tracks = listOf(track),
            ),
        )
    }

    override fun onLocalQueueChanged() {
        if (!active || applyingMirror) return
        val player = localPlayer() ?: return
        val totalCount = player.mediaItemCount
        val maxItems = TvCompanionProtocol.MAX_QUEUE_ITEMS
        val activeIdx = player.currentMediaItemIndex
        val windowStart = if (totalCount > maxItems) {
            val safeActive = activeIdx.coerceIn(0, totalCount - 1)
            (safeActive - maxItems / 2).coerceIn(0, totalCount - maxItems)
        } else {
            0
        }
        val windowEnd = (windowStart + maxItems).coerceAtMost(totalCount)
        val keys = ArrayList<String>((windowEnd - windowStart).coerceAtLeast(0))
        for (i in windowStart until windowEnd) {
            keys.add(player.getMediaItemAt(i).mediaId)
        }
        val previousKeys = lastSyncedQueueKeys
        if (keys == previousKeys) return
        val isPureAppend = windowStart == 0 &&
            previousKeys.isNotEmpty() &&
            keys.size > previousKeys.size &&
            keys.subList(0, previousKeys.size) == previousKeys
        val removedIdx = if (keys.size == previousKeys.size - 1) {
            previousKeys.indices.firstOrNull { i -> keys.getOrNull(i) != previousKeys[i] } ?: -1
        } else {
            -1
        }
        val isSingleRemoval = removedIdx >= 0 &&
            keys == previousKeys.filterIndexed { i, _ -> i != removedIdx }
        val skipKey = pendingPlayNowKey
        pendingPlayNowKey = null

        if (isPureAppend) {
            val added = ArrayList<QueueTrackItem>()
            for (i in previousKeys.size until keys.size) {
                val item = player.getMediaItemAt(i)
                if (!item.fromAutoplay && item.mediaId != skipKey) {
                    val vid = resolveVideoId(item)
                    val uriStr = item.localConfiguration?.uri?.toString()
                        ?: item.requestMetadata.mediaUri?.toString()
                    if (vid.isNotBlank() && TvHandoffFilter.isTransferableCatalogTrack(vid, uriStr)) {
                        added.add(item.toQueueTrackItem(vid))
                    }
                }
            }
            lastSyncedQueueKeys = keys
            if (added.isNotEmpty()) {
                TvCompanionClient.sendQueueOp(
                    TvQueueRequest(
                        op = TvCompanionProtocol.QUEUE_OP_ADD_TO_QUEUE,
                        tracks = added,
                    ),
                )
            }
            return
        }

        if (isSingleRemoval) {
            lastSyncedQueueKeys = keys
            val removedKey = previousKeys[removedIdx]
            TvCompanionClient.sendQueueOp(
                TvQueueRequest(
                    op = TvCompanionProtocol.QUEUE_OP_REMOVE,
                    fromIndex = removedIdx,
                    queueEntryId = removedKey.takeIf { it.isNotBlank() },
                ),
            )
            return
        }

        // Album replacement (with or without overlap), Play Next insert, or reorder.
        if (keys.isNotEmpty()) {
            val replacement = ArrayList<QueueTrackItem>(keys.size)
            var mappedStart = 0
            for (i in windowStart until windowEnd) {
                val item = player.getMediaItemAt(i)
                val vid = resolveVideoId(item)
                val uriStr = item.localConfiguration?.uri?.toString()
                    ?: item.requestMetadata.mediaUri?.toString()
                if (vid.isNotBlank() && !item.fromAutoplay && TvHandoffFilter.isTransferableCatalogTrack(vid, uriStr)) {
                    if (i == activeIdx) mappedStart = replacement.size
                    replacement.add(item.toQueueTrackItem(vid))
                }
            }
            lastSyncedQueueKeys = keys
            if (replacement.isNotEmpty()) {
                pendingReplacedKeys = keys.toSet()
                TvCompanionClient.sendQueueOp(
                    TvQueueRequest(
                        op = TvCompanionProtocol.QUEUE_OP_REPLACE,
                        tracks = replacement,
                        fromIndex = mappedStart,
                    ),
                )
            }
            return
        }
        lastSyncedQueueKeys = keys
    }

    override fun onLocalRepeatChanged(repeatMode: Int) {
        if (!active || applyingMirror) return
        TvCompanionClient.sendCommand(TvCompanionProtocol.CMD_REPEAT, repeatMode.toLong())
    }

    override fun onLocalStartedPlaying(player: Player) {
        if (!active) return
        player.pause()
        TvCompanionClient.sendCommand(TvCompanionProtocol.CMD_PLAY)
    }

    override fun onConnectedSnapshot(device: CompanionDevice, snapshot: PlaybackSnapshot) {
        this.snapshot = snapshot
        active = true
        pendingReplacedKeys = emptySet()
        scope.launch(Dispatchers.Main) {
            onStationPivot()
            localPlayer()?.pause()
            mirrorQueueToPausedLocalPlayer(snapshot)
            sink?.onRemoteRouteChanged()
            sink?.onRemotePlaybackChanged()
            sink?.onRemoteVolumeChanged()
            onChanged()
        }
    }

    override fun onSnapshotUpdated(snapshot: PlaybackSnapshot) {
        val prevVol = this.snapshot.volume
        this.snapshot = snapshot
        pendingReplacedKeys = emptySet()
        scope.launch(Dispatchers.Main) {
            if (active) {
                mirrorQueueToPausedLocalPlayer(snapshot)
                sink?.onRemotePlaybackChanged()
                if (kotlin.math.abs(prevVol - snapshot.volume) > 0.005f) {
                    sink?.onRemoteVolumeChanged()
                }
                onChanged()
            }
        }
    }

    override fun onDisconnected(reason: String) {
        if (!active) return
        active = false
        pendingPlayNowKey = null
        pendingReplacedKeys = emptySet()
        lastSyncedQueueKeys = emptyList()
        lastSyncedSnapshotKeys = emptyList()
        lastSyncedIndex = -1
        scope.launch(Dispatchers.Main) {
            sink?.onRemoteRouteChanged()
            sink?.onRemotePlaybackChanged()
            onChanged()
        }
    }

    override fun onVolumeControlPreferenceChanged() {
        if (!active) return
        scope.launch(Dispatchers.Main) {
            if (active) {
                sink?.onRemoteRouteChanged()
                onChanged()
            }
        }
    }

    override fun onHandoffBackToPhone(transfer: HandoffTransfer) {
        active = false
        pendingPlayNowKey = null
        pendingReplacedKeys = emptySet()
        lastSyncedQueueKeys = emptyList()
        lastSyncedSnapshotKeys = emptyList()
        lastSyncedIndex = -1
        scope.launch(Dispatchers.Main) {
            val player = localPlayer() ?: return@launch
            if (transfer.tracks.isNotEmpty()) {
                val items = transfer.tracks.map { it.toSong().toMediaItem() }
                val startIdx = transfer.startIndex.coerceIn(0, items.lastIndex)
                val posMs = transfer.positionMs.coerceAtLeast(0L)
                applyingMirror = true
                try {
                    player.setMediaItems(items, startIdx, posMs)
                    // Handed-off tracks are already in TV's playing order; keep ExoPlayer shuffle off to preserve QueueShuffle invariant.
                    player.shuffleModeEnabled = false
                    player.repeatMode = transfer.repeatMode
                        .coerceIn(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL)
                    player.prepare()
                    player.playWhenReady = transfer.playWhenReady
                } finally {
                    applyingMirror = false
                }
            }
            sink?.onRemoteRouteChanged()
            sink?.onRemotePlaybackChanged()
            onChanged()
        }
    }

    private fun mirrorQueueToPausedLocalPlayer(snap: PlaybackSnapshot) {
        val player = localPlayer() ?: return
        val newSnapKeys = snap.queue.map { it.queueEntryId }
        if (newSnapKeys.isEmpty()) {
            if (lastSyncedQueueKeys.isEmpty()) {
                val count = player.mediaItemCount.coerceAtMost(TvCompanionProtocol.MAX_QUEUE_ITEMS)
                lastSyncedQueueKeys = List(count) { i -> player.getMediaItemAt(i).mediaId }
            }
            return
        }
        if (newSnapKeys == lastSyncedSnapshotKeys && snap.currentIndex == lastSyncedIndex) return
        applyingMirror = true
        try {
            if (newSnapKeys != lastSyncedSnapshotKeys) {
                val items = snap.queue.map { it.toSong().toMediaItem() }
                val idx = snap.currentIndex.coerceIn(0, items.lastIndex)
                player.setMediaItems(items, idx, snap.positionMs.coerceAtLeast(0L))
                player.pause()
                lastSyncedSnapshotKeys = newSnapKeys
                lastSyncedQueueKeys = items.map { it.mediaId }
                lastSyncedIndex = idx
            } else if (snap.currentIndex in 0 until player.mediaItemCount) {
                player.seekToDefaultPosition(snap.currentIndex)
                player.pause()
                lastSyncedIndex = snap.currentIndex
            }
        } finally {
            applyingMirror = false
        }
    }

    private fun resolveVideoId(item: MediaItem): String =
        item.mediaId.substringBefore('#').takeIf { it.isNotBlank() }
            ?: item.requestMetadata.mediaUri?.lastPathSegment.orEmpty()

    private fun MediaItem.toQueueTrackItem(vid: String): QueueTrackItem = QueueTrackItem(
        videoId = vid,
        title = mediaMetadata.title?.toString().orEmpty(),
        artist = mediaMetadata.artist?.toString().orEmpty(),
        album = mediaMetadata.albumTitle?.toString(),
        artworkUrl = com.music.bitchord.playback.ArtworkContentProvider.resolveOriginal(
            mediaMetadata.artworkUri,
            mediaMetadata.extras?.getString(com.music.bitchord.playback.EXTRA_ORIGINAL_ARTWORK_URI),
        )?.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) },
        queueEntryId = mediaId.ifBlank { vid },
    )

    private fun QueueTrackItem.toSong(): Song = Song(
        videoId = videoId,
        title = title,
        artist = artist,
        thumbnailUrl = artworkUrl,
        fromAutoplay = false,
    )
}
