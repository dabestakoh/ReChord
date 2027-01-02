package com.music.bitchord.data.companion

import kotlinx.serialization.Serializable

/**
 * Shared wire models for local-Wi-Fi ReChord TV & Phone Companion.
 * Strictly free of Android and Compose dependencies (`:shared` `commonMain`).
 */

@Serializable
data class CompanionDevice(
    val deviceId: String,
    val displayName: String,
    val host: String,
    val port: Int,
    val protocolVersion: Int = TvCompanionProtocol.PROTOCOL_VERSION,
    val acceptingPairing: Boolean = false,
    val accountHint: String? = null,
    val isPlaying: Boolean = false,
    val currentTitle: String? = null,
    val currentArtist: String? = null,
    val lastSeenEpochMs: Long = 0L,
)

@Serializable
enum class PairingStatus {
    WAITING,
    VERIFYING,
    COMPLETED,
    EXPIRED,
    CANCELLED,
    FAILED,
}

@Serializable
data class PairingSession(
    val sessionId: String,
    val token: String,
    val confirmationCode: String,
    val createdAtEpochMs: Long,
    val expiresAtEpochMs: Long,
    val status: PairingStatus = PairingStatus.WAITING,
    val consumed: Boolean = false,
)

@Serializable
data class QueueTrackItem(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val artworkUrl: String? = null,
    val durationMs: Long = 0L,
    val queueEntryId: String,
)

@Serializable
data class PlaybackSnapshot(
    val revision: Long = 0L,
    val sessionEpoch: Long = 0L,
    val serverTimestampMs: Long = 0L,
    val currentTrack: QueueTrackItem? = null,
    val currentIndex: Int = -1,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val playbackState: Int = PLAYBACK_STATE_IDLE,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = REPEAT_MODE_OFF,
    val volume: Float = 0.5f,
    val queue: List<QueueTrackItem> = emptyList(),
    val acceptingPairing: Boolean = false,
    val accountHint: String? = null,
) {
    companion object {
        const val PLAYBACK_STATE_IDLE = 1
        const val PLAYBACK_STATE_BUFFERING = 2
        const val PLAYBACK_STATE_READY = 3
        const val PLAYBACK_STATE_ENDED = 4

        const val REPEAT_MODE_OFF = 0
        const val REPEAT_MODE_ONE = 1
        const val REPEAT_MODE_ALL = 2
    }
}

@Serializable
enum class HandoffDirection {
    PHONE_TO_TV,
    TV_TO_PHONE,
}

@Serializable
data class HandoffTransfer(
    val direction: HandoffDirection,
    val tracks: List<QueueTrackItem>,
    val startIndex: Int,
    val positionMs: Long,
    val playWhenReady: Boolean,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = PlaybackSnapshot.REPEAT_MODE_OFF,
    val skippedLocalCount: Int = 0,
)

data class HandoffFilterResult(
    val transfer: HandoffTransfer?,
    val skippedLocalCount: Int,
)

@Serializable
data class TvCommandRequest(
    val action: String,
    val value: Long? = null,
)

@Serializable
data class TvQueueRequest(
    val op: String,
    val tracks: List<QueueTrackItem> = emptyList(),
    val fromIndex: Int? = null,
    val toIndex: Int? = null,
    val queueEntryId: String? = null,
)

@Serializable
data class TvPairConfirmRequest(
    val token: String = "",
    val code: String,
    val cookie: String,
    val accountName: String = "",
)

@Serializable
data class TvPairStatusResponse(
    val status: String,
    val error: String? = null,
)

@Serializable
data class TvHandoffToTvResponse(
    val accepted: Boolean,
    val snapshot: PlaybackSnapshot? = null,
    val error: String? = null,
)

@Serializable
data class TvDeviceInfoResponse(
    val deviceId: String,
    val displayName: String,
    val protocolVersion: Int = TvCompanionProtocol.PROTOCOL_VERSION,
    val acceptingPairing: Boolean = false,
    val accountHint: String? = null,
    val isPlaying: Boolean = false,
    val currentTitle: String? = null,
    val currentArtist: String? = null,
)

sealed interface TvCompanionConnectionState {
    data object Idle : TvCompanionConnectionState
    data class Discovering(val devices: List<CompanionDevice>) : TvCompanionConnectionState
    data class Connecting(val target: CompanionDevice) : TvCompanionConnectionState
    data class Connected(
        val device: CompanionDevice,
        val snapshot: PlaybackSnapshot,
        val lastRevision: Long,
    ) : TvCompanionConnectionState
    data class Disconnected(
        val lastDevice: CompanionDevice,
        val reason: String,
    ) : TvCompanionConnectionState
    data class Error(
        val message: String,
        val lastDevice: CompanionDevice? = null,
    ) : TvCompanionConnectionState
}

enum class TvTapAction {
    CAST_FROM_PHONE,
    CONNECT_REMOTE,
    PROMPT_CHOOSE,
}
