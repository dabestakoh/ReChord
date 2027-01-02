package com.music.bitchord.playback.companion

import android.view.KeyEvent
import com.music.bitchord.data.companion.CompanionDevice
import com.music.bitchord.data.companion.HandoffDirection
import com.music.bitchord.data.companion.HandoffTransfer
import com.music.bitchord.data.companion.PlaybackSnapshot
import com.music.bitchord.data.companion.QueueTrackItem
import com.music.bitchord.data.companion.TvCompanionConnectionState
import com.music.bitchord.data.companion.TvCompanionProtocol
import com.music.bitchord.data.companion.TvHandoffToTvResponse
import com.music.bitchord.data.companion.TvPairRequest
import com.music.bitchord.data.companion.TvPairStatusResponse
import com.music.bitchord.data.settings.AppSettings
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class TvCompanionClientTest {

    private val json = Json { encodeDefaults = true }
    private lateinit var server: MockWebServer
    private lateinit var testDevice: CompanionDevice

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val client = HttpClient(OkHttp) {
            engine {
                config {
                    connectTimeout(2, TimeUnit.SECONDS)
                    readTimeout(2, TimeUnit.SECONDS)
                }
            }
        }
        TvCompanionClient.resetForTest(client)
        testDevice = CompanionDevice(
            deviceId = "tv-test-1",
            displayName = "Test TV",
            host = server.hostName,
            port = server.port,
        )
    }

    @After
    fun tearDown() {
        TvCompanionClient.resetForTest()
        server.shutdown()
    }

    @Test
    fun applyIncomingSnapshotEnforcesRevisionAndEpochReset() {
        var updates = 0
        TvCompanionClient.speakerCallback = object : TvCompanionClient.TvSpeakerCallback {
            override fun onConnectedSnapshot(device: CompanionDevice, snapshot: PlaybackSnapshot) { updates++ }
            override fun onSnapshotUpdated(snapshot: PlaybackSnapshot) { updates++ }
            override fun onDisconnected(reason: String) = Unit
            override fun onHandoffBackToPhone(transfer: HandoffTransfer) = Unit
        }

        val initial = PlaybackSnapshot(revision = 10L, sessionEpoch = 1L, positionMs = 5_000L)
        assertTrue(TvCompanionClient.applyIncomingSnapshot(testDevice, initial, isInitial = true))
        assertEquals(1, updates)

        val stale = PlaybackSnapshot(revision = 9L, sessionEpoch = 1L, positionMs = 1_000L)
        assertFalse(TvCompanionClient.applyIncomingSnapshot(testDevice, stale, isInitial = false))
        assertEquals(1, updates)

        val newer = PlaybackSnapshot(revision = 11L, sessionEpoch = 1L, positionMs = 7_000L)
        assertTrue(TvCompanionClient.applyIncomingSnapshot(testDevice, newer, isInitial = false))
        assertEquals(2, updates)

        val rebooted = PlaybackSnapshot(revision = 0L, sessionEpoch = 2L, positionMs = 0L)
        assertTrue(TvCompanionClient.applyIncomingSnapshot(testDevice, rebooted, isInitial = false))
        assertEquals(3, updates)
    }

    @Test
    fun castQueueToTvAbortsUntouchedForAllLocalQueue() = runBlocking {
        var pausedLocal = false
        TvCompanionClient.addManualDeviceAndIgnoreErrorForTest(testDevice)
        val countBefore = server.requestCount
        val result = TvCompanionClient.castQueueToTv(
            deviceId = testDevice.deviceId,
            items = listOf(
                QueueTrackItem("local:1", "Local", "Artist", queueEntryId = "1") to "file:///sdcard/a.mp3",
            ),
            activeIndex = 0,
            positionMs = 10_000L,
            playWhenReady = true,
            shuffleEnabled = false,
            repeatMode = 0,
            onAccepted = { pausedLocal = true },
        )

        assertTrue(result.isFailure)
        assertFalse(pausedLocal)
        assertEquals(countBefore, server.requestCount)
    }

    @Test
    fun castQueueToTvPausesPhoneOnlyAfterTvAcceptsAndReportsSkippedCount() = runBlocking {
        var pausedLocal = false
        val serverSnap = PlaybackSnapshot(
            revision = 2L,
            sessionEpoch = 5L,
            isPlaying = true,
            playWhenReady = true,
            positionMs = 45_000L,
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody(json.encodeToString(TvHandoffToTvResponse(accepted = true, snapshot = serverSnap))),
        )
        // Add device via /api/v1/info first
        val infoServer = MockWebServer()
        infoServer.start()
        try {
            infoServer.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"deviceId":"tv-cast","displayName":"Living TV","protocolVersion":1,"acceptingPairing":false,"isPlaying":false}"""),
            )
            infoServer.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(json.encodeToString(TvHandoffToTvResponse(accepted = true, snapshot = serverSnap))),
            )
            val dev = TvCompanionClient.addManualDevice(infoServer.hostName, infoServer.port).getOrThrow()
            val res = TvCompanionClient.castQueueToTv(
                deviceId = dev.deviceId,
                items = listOf(
                    QueueTrackItem("vid1", "Online", "Art", queueEntryId = "e1") to null,
                    QueueTrackItem("local:2", "Local", "Art", queueEntryId = "e2") to "content://media/2",
                ),
                activeIndex = 0,
                positionMs = 45_000L,
                playWhenReady = true,
                shuffleEnabled = false,
                repeatMode = 0,
                onAccepted = { pausedLocal = true },
            )
            assertTrue(res.isSuccess)
            assertEquals(1, res.getOrNull())
            assertTrue(pausedLocal)
            assertTrue(TvCompanionClient.connectionState.value is TvCompanionConnectionState.Connected)
        } finally {
            infoServer.shutdown()
        }
    }

    @Test
    fun switchToThisPhoneTransfersStateAndDisconnects() = runBlocking {
        var handedOff: HandoffTransfer? = null
        TvCompanionClient.speakerCallback = object : TvCompanionClient.TvSpeakerCallback {
            override fun onConnectedSnapshot(device: CompanionDevice, snapshot: PlaybackSnapshot) = Unit
            override fun onSnapshotUpdated(snapshot: PlaybackSnapshot) = Unit
            override fun onDisconnected(reason: String) = Unit
            override fun onHandoffBackToPhone(transfer: HandoffTransfer) { handedOff = transfer }
        }
        val transfer = HandoffTransfer(
            direction = HandoffDirection.TV_TO_PHONE,
            tracks = listOf(QueueTrackItem("abc", "Song", "Art", queueEntryId = "q1")),
            startIndex = 0,
            positionMs = 22_000L,
            playWhenReady = true,
            shuffleEnabled = true,
            repeatMode = PlaybackSnapshot.REPEAT_MODE_ALL,
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(json.encodeToString(transfer)))
        TvCompanionClient.applyIncomingSnapshot(testDevice, PlaybackSnapshot(revision = 1L, sessionEpoch = 1L), isInitial = true)

        val result = TvCompanionClient.switchToThisPhone()
        assertTrue(result.isSuccess)
        assertNotNull(handedOff)
        assertEquals(22_000L, handedOff?.positionMs)
        assertFalse(TvCompanionClient.isConnected())
    }

    @Test
    fun disconnectDoesNotSendPauseCommandToTv() {
        var disconnectedCalled = false
        TvCompanionClient.speakerCallback = object : TvCompanionClient.TvSpeakerCallback {
            override fun onConnectedSnapshot(device: CompanionDevice, snapshot: PlaybackSnapshot) = Unit
            override fun onSnapshotUpdated(snapshot: PlaybackSnapshot) = Unit
            override fun onDisconnected(reason: String) { disconnectedCalled = true }
            override fun onHandoffBackToPhone(transfer: HandoffTransfer) = Unit
        }
        TvCompanionClient.applyIncomingSnapshot(testDevice, PlaybackSnapshot(revision = 1L, sessionEpoch = 1L, isPlaying = true), isInitial = true)
        TvCompanionClient.disconnect()
        assertTrue(disconnectedCalled)
        assertFalse(TvCompanionClient.isConnected())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun confirmPairingMapsReplay409AndExpired410Errors() = runBlocking {
        TvCompanionClient.allowLoopbackForTest = true
        val req = TvPairRequest(
            host = server.hostName,
            port = server.port,
            token = "0123456789abcdef0123456789abcdef",
            code = "123456",
            name = "Test TV",
            deviceId = "tv-1",
        )
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"used"}"""))
        val replay = TvCompanionClient.confirmPairing(req, "SAPISID=abc", "Marlon")
        assertTrue(replay.isFailure)
        assertTrue(replay.exceptionOrNull()?.message.orEmpty().contains("already been used"))

        server.enqueue(MockResponse().setResponseCode(410).setBody("""{"error":"expired"}"""))
        val expired = TvCompanionClient.confirmPairing(req, "SAPISID=abc", "Marlon")
        assertTrue(expired.isFailure)
        assertTrue(expired.exceptionOrNull()?.message.orEmpty().contains("expired"))

        server.enqueue(MockResponse().setResponseCode(200).setBody(json.encodeToString(TvPairStatusResponse("verifying"))))
        val ok = TvCompanionClient.confirmPairing(req, "SAPISID=abc", "Marlon")
        assertTrue(ok.isSuccess)
        assertEquals("verifying", ok.getOrNull()?.status)
    }

    @Test
    fun confirmPairingRejectsPublicHost() = runBlocking {
        val req = TvPairRequest(
            host = "attacker.example",
            port = server.port,
            token = "0123456789abcdef0123456789abcdef",
            code = "123456",
            name = "Evil TV",
            deviceId = "tv-evil",
        )
        val res = TvCompanionClient.confirmPairing(req, "SAPISID=abc", "Marlon")
        assertTrue(res.isFailure)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun httpErrorStatusIsNotDecodedAsSnapshot() = runBlocking {
        val validInfoJson = """{"deviceId":"tv-err","displayName":"Err TV","protocolVersion":1,"acceptingPairing":false,"isPlaying":false}"""
        server.enqueue(MockResponse().setResponseCode(500).setBody(validInfoJson))
        val infoRes = runCatching { TvCompanionClient.fetchInfo(server.hostName, server.port) }
        assertTrue(infoRes.isFailure)
    }

    @Test
    fun connectToDeviceDisconnectsOldSpeakerWhenSwitchingToUnreachableTv() = runBlocking {
        var disconnects = 0
        TvCompanionClient.speakerCallback = object : TvCompanionClient.TvSpeakerCallback {
            override fun onConnectedSnapshot(device: CompanionDevice, snapshot: PlaybackSnapshot) = Unit
            override fun onSnapshotUpdated(snapshot: PlaybackSnapshot) = Unit
            override fun onDisconnected(reason: String) { disconnects++ }
            override fun onHandoffBackToPhone(transfer: HandoffTransfer) = Unit
        }
        TvCompanionClient.applyIncomingSnapshot(testDevice, PlaybackSnapshot(revision = 1L, sessionEpoch = 1L), isInitial = true)
        val unreachable = testDevice.copy(deviceId = "tv-down", displayName = "Down TV", port = 1)
        TvCompanionClient.connectToDevice(unreachable)
        assertEquals(1, disconnects)
    }

    @Test
    fun volumeControlDefaultsOnAndBlocksSetVolumeWhenOff() = runBlocking {
        val original = AppSettings.tvCompanionVolumeControl.value
        assertTrue(original)
        try {
            TvCompanionClient.applyIncomingSnapshot(
                testDevice,
                PlaybackSnapshot(revision = 1L, sessionEpoch = 1L, volume = 0.5f),
                isInitial = true,
            )
            AppSettings.tvCompanionVolumeControl.value = false
            TvCompanionClient.notifyVolumeControlPreferenceChanged()
            TvCompanionClient.setVolume(0.9f)
            kotlinx.coroutines.delay(220L)
            assertEquals(0.5f, TvCompanionClient.volume.value, 0.001f)
            assertEquals(0, server.requestCount)
        } finally {
            AppSettings.tvCompanionVolumeControl.value = original
            TvCompanionClient.notifyVolumeControlPreferenceChanged()
        }
    }

    @Test
    fun volumeControlSendsCommandWhenOn() = runBlocking {
        val original = AppSettings.tvCompanionVolumeControl.value
        try {
            AppSettings.tvCompanionVolumeControl.value = true
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(json.encodeToString(PlaybackSnapshot(revision = 2L, sessionEpoch = 1L, volume = 0.8f))),
            )
            TvCompanionClient.applyIncomingSnapshot(
                testDevice,
                PlaybackSnapshot(revision = 1L, sessionEpoch = 1L, volume = 0.5f),
                isInitial = true,
            )
            TvCompanionClient.setVolume(0.8f)
            val req = server.takeRequest(1500, TimeUnit.MILLISECONDS)
            assertNotNull(req)
            assertEquals("/api/v1/command", req!!.path)
            assertTrue(req.body.readUtf8().contains("\"action\":\"volume\""))
        } finally {
            AppSettings.tvCompanionVolumeControl.value = original
        }
    }

    @Test
    fun volumeKeyHandlerPassesThroughWhenVolumeControlOffAndInterceptsWhenOn() = runBlocking {
        val original = AppSettings.tvCompanionVolumeControl.value
        try {
            TvCompanionClient.applyIncomingSnapshot(
                testDevice,
                PlaybackSnapshot(revision = 1L, sessionEpoch = 1L, volume = 0.5f),
                isInitial = true,
            )
            AppSettings.tvCompanionVolumeControl.value = false
            assertFalse(TvCompanionKeyHandler.handleVolumeKeyCode(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP))
            assertFalse(TvCompanionKeyHandler.handleVolumeKeyCode(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP))
            assertFalse(TvCompanionKeyHandler.handleVolumeKeyCode(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN))
            assertFalse(TvCompanionKeyHandler.handleVolumeKeyCode(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_DOWN))
            kotlinx.coroutines.delay(220L)
            assertEquals(0, server.requestCount)

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(json.encodeToString(PlaybackSnapshot(revision = 2L, sessionEpoch = 1L, volume = 0.45f))),
            )
            AppSettings.tvCompanionVolumeControl.value = true
            assertTrue(TvCompanionKeyHandler.handleVolumeKeyCode(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN))
            assertTrue(TvCompanionKeyHandler.handleVolumeKeyCode(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_DOWN))
            val req = server.takeRequest(1500, TimeUnit.MILLISECONDS)
            assertNotNull(req)
            assertEquals("/api/v1/command", req!!.path)
            assertTrue(req.body.readUtf8().contains("\"action\":\"volume\""))
        } finally {
            AppSettings.tvCompanionVolumeControl.value = original
            TvCompanionClient.notifyVolumeControlPreferenceChanged()
        }
    }

    private fun TvCompanionClient.addManualDeviceAndIgnoreErrorForTest(device: CompanionDevice) {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"deviceId":"${device.deviceId}","displayName":"${device.displayName}","protocolVersion":1}"""),
        )
        runBlocking { addManualDevice(device.host, device.port) }
        server.takeRequest(1, TimeUnit.SECONDS)
    }
}
