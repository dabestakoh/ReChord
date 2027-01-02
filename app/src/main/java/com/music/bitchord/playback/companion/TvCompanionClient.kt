package com.music.bitchord.playback.companion

import android.content.Context
import android.util.Log
import com.music.bitchord.data.companion.CompanionDevice
import com.music.bitchord.data.companion.HandoffDirection
import com.music.bitchord.data.companion.HandoffTransfer
import com.music.bitchord.data.companion.PlaybackSnapshot
import com.music.bitchord.data.companion.QueueTrackItem
import com.music.bitchord.data.companion.TvCommandRequest
import com.music.bitchord.data.companion.TvCompanionConnectionState
import com.music.bitchord.data.companion.TvCompanionProtocol
import com.music.bitchord.data.companion.TvDeviceInfoResponse
import com.music.bitchord.data.companion.TvHandoffFilter
import com.music.bitchord.data.companion.TvHandoffToTvResponse
import com.music.bitchord.data.companion.TvPairConfirmRequest
import com.music.bitchord.data.companion.TvPairRequest
import com.music.bitchord.data.companion.TvPairStatusResponse
import com.music.bitchord.data.companion.TvQueueRequest
import com.music.bitchord.data.settings.AppSettings
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * Local-Wi-Fi HTTP/JSON companion client for ReChord TV.
 * Reuses existing `io.ktor:ktor-client-okhttp` (zero new dependencies).
 */
object TvCompanionClient {
    private const val TAG = "TvCompanionClient"
    private const val POLL_WAIT_MS = 2_500L
    private const val MAX_CONSECUTIVE_FAILURES = 2
    private const val OPTIMISTIC_WINDOW_MS = 800L
    private const val VOLUME_THROTTLE_MS = 120L

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    internal var httpClient: HttpClient = buildClient()
    internal var allowLoopbackForTest: Boolean = false

    private fun buildClient(): HttpClient = HttpClient(OkHttp) {
        engine {
            config {
                connectTimeout(3, TimeUnit.SECONDS)
                readTimeout(6, TimeUnit.SECONDS)
                writeTimeout(3, TimeUnit.SECONDS)
            }
        }
    }

    private val _connectionState = MutableStateFlow<TvCompanionConnectionState>(TvCompanionConnectionState.Idle)
    val connectionState: StateFlow<TvCompanionConnectionState> = _connectionState.asStateFlow()

    private val _devices = MutableStateFlow<List<CompanionDevice>>(emptyList())
    val devices: StateFlow<List<CompanionDevice>> = _devices.asStateFlow()

    private val _discovering = MutableStateFlow(false)
    val discovering: StateFlow<Boolean> = _discovering.asStateFlow()

    private val _volume = MutableStateFlow(0.5f)
    val volume: StateFlow<Float> = _volume.asStateFlow()

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    private var discovery: TvNsdDiscovery? = null
    private var discoveryCollectJob: Job? = null
    private var pollJob: Job? = null
    private var volumeJob: Job? = null
    private val snapshotLock = Any()
    private val connectionGen = AtomicLong(0L)
    private val commandChannel = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (op in commandChannel) {
                runCatching { op() }.onFailure { err ->
                    if (err is CancellationException) throw err
                    Log.w(TAG, "Companion mutation failed", err)
                }
            }
        }
    }

    @Volatile
    private var currentEpoch: Long? = null

    @Volatile
    private var lastRevision: Long = 0L

    @Volatile
    private var lastSentVolume: Int = -1

    @Volatile
    private var optimisticVolumeUntilMs: Long = 0L

    @Volatile
    private var optimisticSeekUntilMs: Long = 0L

    @Volatile
    private var optimisticPositionMs: Long = 0L

    @Volatile
    var speakerCallback: TvSpeakerCallback? = null

    interface TvSpeakerCallback {
        fun onConnectedSnapshot(device: CompanionDevice, snapshot: PlaybackSnapshot)
        fun onSnapshotUpdated(snapshot: PlaybackSnapshot)
        fun onDisconnected(reason: String)
        fun onHandoffBackToPhone(transfer: HandoffTransfer)
        fun onVolumeControlPreferenceChanged() {}
    }

    fun notifyVolumeControlPreferenceChanged() {
        if (!AppSettings.tvCompanionVolumeControl.value) {
            volumeJob?.cancel()
            volumeJob = null
            optimisticVolumeUntilMs = 0L
        }
        speakerCallback?.onVolumeControlPreferenceChanged()
    }

    fun isConnected(): Boolean = _connectionState.value is TvCompanionConnectionState.Connected

    fun activeDevice(): CompanionDevice? =
        (_connectionState.value as? TvCompanionConnectionState.Connected)?.device

    fun currentSnapshot(): PlaybackSnapshot? =
        (_connectionState.value as? TvCompanionConnectionState.Connected)?.snapshot

    fun startDiscovery(context: Context) {
        val d = discovery ?: TvNsdDiscovery(context).also { created ->
            discovery = created
            discoveryCollectJob?.cancel()
            discoveryCollectJob = scope.launch {
                created.devices.collect { list ->
                    _devices.value = list
                }
            }
            scope.launch {
                created.discovering.collect { active -> _discovering.value = active }
            }
        }
        d.start()
        if (_connectionState.value is TvCompanionConnectionState.Idle) {
            _connectionState.value = TvCompanionConnectionState.Discovering(_devices.value)
        }
    }

    fun restartDiscovery(context: Context) {
        discovery?.stop()
        startDiscovery(context)
    }

    fun stopDiscovery() {
        discovery?.stop()
        if (_connectionState.value is TvCompanionConnectionState.Discovering) {
            _connectionState.value = TvCompanionConnectionState.Idle
        }
    }

    /**
     * Connects to a TV manually by `host:port` (useful on NAT/guest networks or emulators).
     */
    suspend fun addManualDevice(host: String, port: Int = TvCompanionProtocol.DEFAULT_PORT): Result<CompanionDevice> {
        val cleanHost = host.trim().removePrefix("http://").removePrefix("https://").substringBefore("/")
        if (cleanHost.isEmpty() || port !in 1..65535) {
            return Result.failure(IllegalArgumentException("Enter a valid TV IP address and port."))
        }
        return runCatching {
            val info = fetchInfo(cleanHost, port)
            val device = CompanionDevice(
                deviceId = info.deviceId,
                displayName = info.displayName,
                host = cleanHost,
                port = port,
                protocolVersion = info.protocolVersion,
                acceptingPairing = info.acceptingPairing,
                accountHint = info.accountHint,
                isPlaying = info.isPlaying,
                currentTitle = info.currentTitle,
                currentArtist = info.currentArtist,
                lastSeenEpochMs = System.currentTimeMillis(),
            )
            discovery?.addOrUpdateManual(device)
            _devices.update { list -> list.filterNot { it.deviceId == device.deviceId } + device }
            device
        }
    }

    suspend fun fetchInfo(host: String, port: Int): TvDeviceInfoResponse {
        val resp = httpClient.get("http://$host:$port/api/v1/info")
        val raw = resp.bodyAsText()
        if (resp.status.value !in 200..299) {
            error("TV info failed (${resp.status.value})")
        }
        return json.decodeFromString<TvDeviceInfoResponse>(raw)
    }

    fun connect(deviceId: String) {
        val target = _devices.value.firstOrNull { it.deviceId == deviceId }
            ?: (_connectionState.value as? TvCompanionConnectionState.Disconnected)?.lastDevice
                ?.takeIf { it.deviceId == deviceId }
            ?: (_connectionState.value as? TvCompanionConnectionState.Error)?.lastDevice
                ?.takeIf { it.deviceId == deviceId }
            ?: return
        connectToDevice(target)
    }

    fun connectToDevice(device: CompanionDevice) {
        val wasConnected = _connectionState.value is TvCompanionConnectionState.Connected
        val gen = connectionGen.incrementAndGet()
        pollJob?.cancel()
        volumeJob?.cancel()
        volumeJob = null
        lastSentVolume = -1
        synchronized(snapshotLock) {
            currentEpoch = null
            lastRevision = 0L
        }
        if (wasConnected) {
            speakerCallback?.onDisconnected("Switching TVs")
        }
        _connectionState.value = TvCompanionConnectionState.Connecting(device)
        pollJob = scope.launch {
            try {
                val info = fetchInfo(device.host, device.port)
                if (connectionGen.get() != gen) return@launch
                val resolved = device.copy(
                    displayName = info.displayName,
                    isPlaying = info.isPlaying,
                    currentTitle = info.currentTitle,
                    currentArtist = info.currentArtist,
                    acceptingPairing = info.acceptingPairing,
                    accountHint = info.accountHint,
                    lastSeenEpochMs = System.currentTimeMillis(),
                )
                val snap = fetchStatus(resolved, sinceRevision = null, waitMs = 0L)
                if (connectionGen.get() != gen) return@launch
                applyIncomingSnapshot(resolved, snap, isInitial = true, expectedGen = gen)
                runLongPollLoop(resolved, gen)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (connectionGen.get() != gen) return@launch
                Log.w(TAG, "Failed to connect to TV ${device.displayName}", e)
                _connectionState.value = TvCompanionConnectionState.Error(
                    message = "Couldn't reach ${device.displayName}. Check that both devices are on the same Wi-Fi.",
                    lastDevice = device,
                )
                _notices.tryEmit("Couldn't connect to ${device.displayName}.")
            }
        }
    }

    private suspend fun runLongPollLoop(device: CompanionDevice, gen: Long) {
        var failures = 0
        while (connectionGen.get() == gen) {
            try {
                val snap = fetchStatus(device, sinceRevision = lastRevision, waitMs = POLL_WAIT_MS)
                if (connectionGen.get() != gen) return
                failures = 0
                applyIncomingSnapshot(device, snap, isInitial = false, expectedGen = gen)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (connectionGen.get() != gen) return
                failures++
                if (failures >= MAX_CONSECUTIVE_FAILURES) {
                    if (!connectionGen.compareAndSet(gen, gen + 1L)) return
                    val reason = "Lost connection to ${device.displayName}."
                    _connectionState.value = TvCompanionConnectionState.Disconnected(device, reason)
                    speakerCallback?.onDisconnected(reason)
                    _notices.tryEmit(reason)
                    break
                }
                delay(400L)
            }
        }
    }

    private suspend fun fetchStatus(
        device: CompanionDevice,
        sinceRevision: Long?,
        waitMs: Long,
    ): PlaybackSnapshot {
        val qs = if (sinceRevision != null && waitMs > 0L) {
            "?sinceRevision=$sinceRevision&waitMs=$waitMs"
        } else {
            ""
        }
        val resp = httpClient.get("http://${device.host}:${device.port}/api/v1/status$qs")
        val raw = resp.bodyAsText()
        if (resp.status.value !in 200..299) {
            error("TV status failed (${resp.status.value})")
        }
        return json.decodeFromString<PlaybackSnapshot>(raw)
    }

    internal fun applyIncomingSnapshot(
        device: CompanionDevice,
        incoming: PlaybackSnapshot,
        isInitial: Boolean,
        expectedGen: Long? = null,
    ): Boolean {
        val updatedDevice: CompanionDevice
        val adjusted: PlaybackSnapshot
        synchronized(snapshotLock) {
            if (expectedGen != null && connectionGen.get() != expectedGen) return false
            if (!isInitial && !TvCompanionProtocol.shouldAcceptSnapshot(currentEpoch, lastRevision, incoming)) {
                if (incoming.sessionEpoch == currentEpoch && incoming.revision == lastRevision) {
                    val cur = _connectionState.value as? TvCompanionConnectionState.Connected
                    if (cur != null && (
                            cur.device.acceptingPairing != incoming.acceptingPairing ||
                                cur.snapshot.acceptingPairing != incoming.acceptingPairing ||
                                cur.device.accountHint != incoming.accountHint ||
                                cur.snapshot.accountHint != incoming.accountHint
                            )
                    ) {
                        val syncedDevice = cur.device.copy(
                            acceptingPairing = incoming.acceptingPairing,
                            accountHint = incoming.accountHint,
                        )
                        _connectionState.value = cur.copy(
                            device = syncedDevice,
                            snapshot = cur.snapshot.copy(
                                acceptingPairing = incoming.acceptingPairing,
                                accountHint = incoming.accountHint,
                            ),
                        )
                        _devices.update { list ->
                            list.map {
                                if (it.deviceId == syncedDevice.deviceId) {
                                    it.copy(
                                        acceptingPairing = incoming.acceptingPairing,
                                        accountHint = incoming.accountHint,
                                    )
                                } else {
                                    it
                                }
                            }
                        }
                    }
                }
                return false
            }
            currentEpoch = incoming.sessionEpoch
            lastRevision = incoming.revision

            val now = System.currentTimeMillis()
            val effectivePos = if (now < optimisticSeekUntilMs) optimisticPositionMs else incoming.positionMs
            val effectiveVol = if (now < optimisticVolumeUntilMs) _volume.value else incoming.volume
            adjusted = incoming.copy(positionMs = effectivePos, volume = effectiveVol)

            _volume.value = effectiveVol.coerceIn(0f, 1f)
            updatedDevice = device.copy(
                isPlaying = adjusted.isPlaying,
                acceptingPairing = adjusted.acceptingPairing,
                accountHint = adjusted.accountHint,
                currentTitle = adjusted.currentTrack?.title,
                currentArtist = adjusted.currentTrack?.artist,
                lastSeenEpochMs = now,
            )
            _connectionState.value = TvCompanionConnectionState.Connected(
                device = updatedDevice,
                snapshot = adjusted,
                lastRevision = adjusted.revision,
            )
            _devices.update { list ->
                list.map { if (it.deviceId == updatedDevice.deviceId) updatedDevice else it }
            }
        }
        if (isInitial) {
            speakerCallback?.onConnectedSnapshot(updatedDevice, adjusted)
        } else {
            speakerCallback?.onSnapshotUpdated(adjusted)
        }
        return true
    }

    fun sendCommand(action: String, value: Long? = null) {
        val dev = activeDevice() ?: return
        val gen = connectionGen.get()
        if (action == TvCompanionProtocol.CMD_SEEK && value != null) {
            optimisticPositionMs = value.coerceAtLeast(0L)
            optimisticSeekUntilMs = System.currentTimeMillis() + OPTIMISTIC_WINDOW_MS
        }
        commandChannel.trySend {
            if (connectionGen.get() != gen) return@trySend
            if (action == TvCompanionProtocol.CMD_VOLUME && !AppSettings.tvCompanionVolumeControl.value) return@trySend
            val resp = httpClient.post("http://${dev.host}:${dev.port}/api/v1/command") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(TvCommandRequest(action = action, value = value)))
            }
            val raw = resp.bodyAsText()
            if (resp.status.value !in 200..299) {
                Log.w(TAG, "Command $action rejected (${resp.status.value})")
                return@trySend
            }
            val snap = json.decodeFromString<PlaybackSnapshot>(raw)
            applyIncomingSnapshot(dev, snap, isInitial = false, expectedGen = gen)
        }
    }

    fun setVolume(fraction: Float) {
        if (!AppSettings.tvCompanionVolumeControl.value) return
        val clamped = fraction.coerceIn(0f, 1f)
        _volume.value = clamped
        optimisticVolumeUntilMs = System.currentTimeMillis() + OPTIMISTIC_WINDOW_MS
        if (volumeJob?.isActive == true) return
        lastSentVolume = -1
        val gen = connectionGen.get()
        volumeJob = scope.launch {
            while (connectionGen.get() == gen) {
                delay(VOLUME_THROTTLE_MS)
                val target = (_volume.value * 100f).roundToInt().coerceIn(0, 100)
                if (target == lastSentVolume) break
                lastSentVolume = target
                sendCommand(TvCompanionProtocol.CMD_VOLUME, target.toLong())
            }
        }
    }

    fun nudgeVolume(deltaFraction: Float) {
        setVolume(_volume.value + deltaFraction)
    }

    fun sendQueueOp(request: TvQueueRequest) {
        val dev = activeDevice() ?: return
        val gen = connectionGen.get()
        commandChannel.trySend {
            if (connectionGen.get() != gen) return@trySend
            val resp = httpClient.post("http://${dev.host}:${dev.port}/api/v1/queue") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(request))
            }
            val raw = resp.bodyAsText()
            if (resp.status.value !in 200..299) {
                Log.w(TAG, "Queue op ${request.op} rejected (${resp.status.value})")
                return@trySend
            }
            val snap = json.decodeFromString<PlaybackSnapshot>(raw)
            applyIncomingSnapshot(dev, snap, isInitial = false, expectedGen = gen)
        }
    }

    /**
     * Casts phone queue items to [deviceId].
     * Pauses local phone playback ONLY after TV accepts the transfer (`onAccepted`).
     */
    suspend fun castQueueToTv(
        deviceId: String,
        items: List<Pair<QueueTrackItem, String?>>,
        activeIndex: Int,
        positionMs: Long,
        playWhenReady: Boolean,
        shuffleEnabled: Boolean,
        repeatMode: Int,
        onAccepted: () -> Unit,
    ): Result<Int> {
        val target = _devices.value.firstOrNull { it.deviceId == deviceId }
            ?: return Result.failure(IllegalStateException("Selected TV is no longer reachable."))

        val filtered = TvHandoffFilter.filterForHandoff(
            items = items,
            activeIndex = activeIndex,
            positionMs = positionMs,
            playWhenReady = playWhenReady,
            shuffleEnabled = shuffleEnabled,
            repeatMode = repeatMode,
            direction = HandoffDirection.PHONE_TO_TV,
        )
        val transfer = filtered.transfer
            ?: run {
                val msg = "Local-only tracks cannot be cast to TV yet."
                _notices.tryEmit(msg)
                return Result.failure(IllegalStateException(msg))
            }

        val startGen = connectionGen.get()
        return runCatching {
            val httpResp = httpClient.post("http://${target.host}:${target.port}/api/v1/handoff/to-tv") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(transfer))
            }
            val raw = httpResp.bodyAsText()
            if (httpResp.status.value !in 200..299) {
                error("TV cast failed (${httpResp.status.value})")
            }
            val response = json.decodeFromString<TvHandoffToTvResponse>(raw)
            val snap = response.snapshot
            if (!response.accepted || snap == null) {
                error(response.error ?: "TV rejected the cast request.")
            }
            if (!connectionGen.compareAndSet(startGen, startGen + 1L)) {
                error("Connection changed.")
            }
            val gen = startGen + 1L
            pollJob?.cancel()
            volumeJob?.cancel()
            volumeJob = null
            lastSentVolume = -1
            onAccepted()
            applyIncomingSnapshot(target, snap, isInitial = true, expectedGen = gen)
            pollJob = scope.launch { runLongPollLoop(target, gen) }
            if (filtered.skippedLocalCount > 0) {
                val count = filtered.skippedLocalCount
                val label = if (count == 1) "1 local track skipped." else "$count local tracks skipped."
                _notices.tryEmit("Casting to ${target.displayName} • $label")
            }
            filtered.skippedLocalCount
        }.onFailure { err ->
            if (err !is CancellationException) {
                _notices.tryEmit("Couldn't cast to ${target.displayName}.")
            }
        }
    }

    /**
     * Requests a TV → Phone handoff, pausing the TV and returning its snapshot to play locally.
     */
    suspend fun switchToThisPhone(): Result<HandoffTransfer> {
        val dev = activeDevice() ?: return Result.failure(IllegalStateException("No TV connected."))
        val startGen = connectionGen.get()
        return runCatching {
            val resp = httpClient.post("http://${dev.host}:${dev.port}/api/v1/handoff/to-phone") {
                contentType(ContentType.Application.Json)
                setBody("{}")
            }
            val raw = resp.bodyAsText()
            if (resp.status.value !in 200..299) {
                error("TV handoff failed (${resp.status.value})")
            }
            if (connectionGen.get() != startGen) {
                error("Connection changed.")
            }
            val transfer = json.decodeFromString<HandoffTransfer>(raw)
            disconnect()
            speakerCallback?.onHandoffBackToPhone(transfer)
            transfer
        }.onFailure { err ->
            if (err !is CancellationException) {
                _notices.tryEmit("Couldn't hand off from ${dev.displayName}.")
            }
        }
    }

    /**
     * Disconnects remote control WITHOUT pausing or disturbing TV playback.
     */
    fun disconnect() {
        connectionGen.incrementAndGet()
        pollJob?.cancel()
        pollJob = null
        volumeJob?.cancel()
        volumeJob = null
        lastSentVolume = -1
        synchronized(snapshotLock) {
            currentEpoch = null
            lastRevision = 0L
        }
        optimisticSeekUntilMs = 0L
        optimisticVolumeUntilMs = 0L
        _connectionState.value = if (_discovering.value) {
            TvCompanionConnectionState.Discovering(_devices.value)
        } else {
            TvCompanionConnectionState.Idle
        }
        speakerCallback?.onDisconnected("Disconnected")
    }

    /**
     * Asks a signed-out TV to open its phone-assisted 6-digit pairing prompt.
     */
    suspend fun requestPairing(host: String, port: Int): Result<Unit> = runCatching {
        val isAllowedHost = TvCompanionProtocol.isPrivateLanIpv4(host) ||
            (allowLoopbackForTest && (host == "127.0.0.1" || host == "localhost"))
        if (!isAllowedHost) {
            error("Refusing to request sign-in from non-LAN host.")
        }
        val response = httpClient.post("http://$host:$port/api/v1/pair/request") {
            contentType(ContentType.Application.Json)
            setBody("{}")
        }
        if (response.status.value !in 200..299) {
            val text = runCatching { response.bodyAsText() }.getOrDefault("")
            val errMsg = when (response.status.value) {
                409 -> "This TV is already signed in."
                503 -> "TV pairing is unavailable right now."
                else -> runCatching {
                    json.decodeFromString<Map<String, String>>(text)["error"]
                }.getOrNull() ?: "Couldn't open sign-in on TV."
            }
            error(errMsg)
        }
    }

    /**
     * Best-effort request to close a phone-initiated pairing prompt on TV when skipped.
     */
    suspend fun cancelPairing(host: String, port: Int) {
        val isAllowedHost = TvCompanionProtocol.isPrivateLanIpv4(host) ||
            (allowLoopbackForTest && (host == "127.0.0.1" || host == "localhost"))
        if (!isAllowedHost) return
        runCatching {
            httpClient.post("http://$host:$port/api/v1/pair/cancel") {
                contentType(ContentType.Application.Json)
                setBody("{}")
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            Log.d(TAG, "Best-effort pair cancel failed for $host:$port", err)
        }
    }

    /**
     * Submits an explicit, user-confirmed phone account session to a waiting TV pairing invitation.
     */
    suspend fun confirmPairing(
        request: TvPairRequest,
        cookie: String,
        accountName: String,
    ): Result<TvPairStatusResponse> = runCatching {
        val isAllowedHost = TvCompanionProtocol.isPrivateLanIpv4(request.host) ||
            (allowLoopbackForTest && (request.host == "127.0.0.1" || request.host == "localhost"))
        if (!isAllowedHost) {
            error("Refusing to send sign-in session to non-LAN host.")
        }
        val response = httpClient.post("http://${request.host}:${request.port}/api/v1/pair/confirm") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    TvPairConfirmRequest(
                        token = request.token,
                        code = request.code,
                        cookie = cookie,
                        accountName = accountName,
                    ),
                ),
            )
        }
        val text = response.bodyAsText()
        if (response.status.value !in 200..299) {
            val errMsg = when (response.status.value) {
                409 -> "This pairing code has already been used."
                410 -> "This pairing code has expired. Generate a new code on TV."
                403 -> "Confirmation code did not match the TV."
                429 -> "Too many invalid attempts. Generate a new code on TV."
                else -> runCatching {
                    json.decodeFromString<Map<String, String>>(text)["error"]
                }.getOrNull() ?: "TV rejected the sign-in request."
            }
            error(errMsg)
        }
        json.decodeFromString<TvPairStatusResponse>(text)
    }

    internal fun resetForTest(client: HttpClient? = null) {
        disconnect()
        _devices.value = emptyList()
        allowLoopbackForTest = false
        if (client != null) httpClient = client
    }
}
