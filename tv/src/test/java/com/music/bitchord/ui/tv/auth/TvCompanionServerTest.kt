package com.music.bitchord.ui.tv.auth

import com.music.bitchord.data.companion.HandoffDirection
import com.music.bitchord.data.companion.HandoffTransfer
import com.music.bitchord.data.companion.PairingStatus
import com.music.bitchord.data.companion.PlaybackSnapshot
import com.music.bitchord.data.companion.QueueTrackItem
import com.music.bitchord.data.companion.TvCommandRequest
import com.music.bitchord.data.companion.TvCompanionProtocol
import com.music.bitchord.data.companion.TvDeviceInfoResponse
import com.music.bitchord.data.companion.TvHandoffToTvResponse
import com.music.bitchord.data.companion.TvPairConfirmRequest
import com.music.bitchord.data.companion.TvQueueRequest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class TvCompanionServerTest {

    private val json = Json { encodeDefaults = true }

    private fun fakeHandler(
        accountHint: String? = null,
        signedIn: Boolean = !accountHint.isNullOrBlank(),
        allowPairingRequest: Boolean = true,
        onPairingRequested: () -> Unit = {},
        onPairingCancelled: () -> Unit = {},
        onCookie: (String, String) -> Unit = { _, _ -> },
    ): TvCompanionHandler = object : TvCompanionHandler {
        private var snap = PlaybackSnapshot(revision = 1L, sessionEpoch = 42L)
        private val lock = Object()

        override fun deviceInfo() = TvDeviceInfoResponse(
            deviceId = "tv-1",
            displayName = "Living Room TV",
            accountHint = accountHint,
            isPlaying = snap.isPlaying,
        )

        override fun currentSnapshot() = snap

        override fun awaitSnapshot(sinceRevision: Long, waitMs: Long): PlaybackSnapshot {
            val deadline = System.currentTimeMillis() + waitMs
            synchronized(lock) {
                while (snap.revision <= sinceRevision) {
                    val left = deadline - System.currentTimeMillis()
                    if (left <= 0L) break
                    lock.wait(left)
                }
                return snap
            }
        }

        override fun handleCommand(request: TvCommandRequest): PlaybackSnapshot {
            synchronized(lock) {
                snap = snap.copy(
                    revision = snap.revision + 1,
                    isPlaying = request.action == "play",
                )
                lock.notifyAll()
                return snap
            }
        }

        override fun handleQueueOp(request: TvQueueRequest): PlaybackSnapshot {
            snap = snap.copy(revision = snap.revision + 1, queue = request.tracks)
            return snap
        }

        override fun handleHandoffToTv(transfer: HandoffTransfer): TvHandoffToTvResponse {
            snap = snap.copy(
                revision = snap.revision + 1,
                queue = transfer.tracks,
                currentIndex = transfer.startIndex,
                positionMs = transfer.positionMs,
                playWhenReady = transfer.playWhenReady,
            )
            return TvHandoffToTvResponse(accepted = true, snapshot = snap)
        }

        override fun handleHandoffToPhone(): HandoffTransfer = HandoffTransfer(
            direction = HandoffDirection.TV_TO_PHONE,
            tracks = snap.queue,
            startIndex = snap.currentIndex.coerceAtLeast(0),
            positionMs = snap.positionMs,
            playWhenReady = snap.playWhenReady,
        )

        override fun onPairingCookieAccepted(sessionId: String, cookie: String, accountName: String) {
            onCookie(sessionId, cookie)
        }

        override fun isSignedIn(): Boolean = signedIn

        override fun onPairingRequested(): Boolean {
            if (!allowPairingRequest) return false
            onPairingRequested()
            return true
        }

        override fun onPairingCancelled() {
            onPairingCancelled()
        }
    }

    @Test
    fun pairConfirmAcceptsOnceThenRejectsReplayWith409() {
        var now = 1_000L
        val sessions = TvPairingSessionManager(clockMs = { now }, ttlMs = 300_000L)
        var acceptedCount = 0
        val router = TvCompanionRouter(sessions) {
            fakeHandler { _, _ -> acceptedCount++ }
        }
        val session = sessions.startSession()
        val body = json.encodeToString(
            TvPairConfirmRequest(
                token = session.token,
                code = session.confirmationCode,
                cookie = "SAPISID=abc123; SID=xyz",
                accountName = "Marlon",
            ),
        )

        val first = router.route("POST", "/api/v1/pair/confirm", "", body)
        assertEquals(200, first.statusCode)
        assertEquals(1, acceptedCount)

        val second = router.route("POST", "/api/v1/pair/confirm", "", body)
        assertEquals(409, second.statusCode)
        assertEquals(1, acceptedCount)
    }

    @Test
    fun pairConfirmRejectsExpiredSessionWith410() {
        var now = 1_000L
        val sessions = TvPairingSessionManager(clockMs = { now }, ttlMs = 300_000L)
        val router = TvCompanionRouter(sessions) { fakeHandler() }
        val session = sessions.startSession()
        now += 300_001L

        val body = json.encodeToString(
            TvPairConfirmRequest(
                token = session.token,
                code = session.confirmationCode,
                cookie = "SAPISID=abc123",
            ),
        )
        val res = router.route("POST", "/api/v1/pair/confirm", "", body)
        assertEquals(410, res.statusCode)
        assertEquals(PairingStatus.EXPIRED, sessions.currentSession()?.status)
    }

    @Test
    fun pairConfirmRejectsBadCodeWith403AndRateLimitsAfterFiveAttempts() {
        val sessions = TvPairingSessionManager()
        val router = TvCompanionRouter(sessions) { fakeHandler() }
        val session = sessions.startSession()
        val wrongCode = if (session.confirmationCode == "000000") "111111" else "000000"
        val badBody = json.encodeToString(
            TvPairConfirmRequest(
                token = session.token,
                code = wrongCode,
                cookie = "SAPISID=abc123",
            ),
        )

        repeat(4) {
            assertEquals(403, router.route("POST", "/api/v1/pair/confirm", "", badBody).statusCode)
        }
        assertEquals(429, router.route("POST", "/api/v1/pair/confirm", "", badBody).statusCode)

        val goodBody = json.encodeToString(
            TvPairConfirmRequest(
                token = session.token,
                code = session.confirmationCode,
                cookie = "SAPISID=abc123",
            ),
        )
        assertEquals(429, router.route("POST", "/api/v1/pair/confirm", "", goodBody).statusCode)
    }

    @Test
    fun handoffToTvRejectsEmptyQueueAndAcceptsValidQueue() {
        val router = TvCompanionRouter { fakeHandler() }
        val empty = json.encodeToString(
            HandoffTransfer(
                direction = HandoffDirection.PHONE_TO_TV,
                tracks = emptyList(),
                startIndex = 0,
                positionMs = 0L,
                playWhenReady = true,
            ),
        )
        val emptyRes = router.route("POST", "/api/v1/handoff/to-tv", "", empty)
        assertEquals(400, emptyRes.statusCode)
        assertTrue(emptyRes.body.contains("empty_transferable_queue"))

        val valid = json.encodeToString(
            HandoffTransfer(
                direction = HandoffDirection.PHONE_TO_TV,
                tracks = listOf(QueueTrackItem(videoId = "abc", title = "Song", artist = "Art", queueEntryId = "q1")),
                startIndex = 0,
                positionMs = 45_000L,
                playWhenReady = true,
            ),
        )
        val okRes = router.route("POST", "/api/v1/handoff/to-tv", "", valid)
        assertEquals(200, okRes.statusCode)
        assertTrue(okRes.body.contains("\"accepted\":true"))
        assertFalse(okRes.body.contains("error"))
    }

    @Test
    fun statusLongPollWakesWhenCommandBumpsRevision() {
        val handler = fakeHandler()
        val router = TvCompanionRouter { handler }
        var pollResult: TvCompanionRouter.HttpResult? = null
        val thread = Thread {
            pollResult = router.route("GET", "/api/v1/status", "sinceRevision=1&waitMs=2000", "")
        }
        thread.start()
        Thread.sleep(60L)
        router.route("POST", "/api/v1/command", "", json.encodeToString(TvCommandRequest("play")))
        thread.join(1_500L)

        assertEquals(200, pollResult?.statusCode)
        assertTrue(pollResult?.body.orEmpty().contains("\"revision\":2"))
        assertTrue(pollResult?.body.orEmpty().contains("\"isPlaying\":true"))
    }

    @Test
    fun readHttpRequestReadsExactMultiByteUtf8ContentLengthAndRoutes200() {
        val payload = json.encodeToString(
            TvQueueRequest(
                op = TvCompanionProtocol.QUEUE_OP_ADD_TO_QUEUE,
                tracks = listOf(
                    QueueTrackItem(
                        videoId = "xgwQ1UDrQ94",
                        title = "Don’t Stop • Niño 東京 🎵",
                        artist = "Artíst",
                        queueEntryId = "q-utf8",
                    ),
                ),
            ),
        )
        val bodyBytes = payload.toByteArray(Charsets.UTF_8)
        assertTrue(bodyBytes.size > payload.length)
        val rawRequest = buildString {
            append("POST /api/v1/queue HTTP/1.1\r\n")
            append("Host: 127.0.0.1:8765\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("\r\n")
        }.toByteArray(Charsets.ISO_8859_1) + bodyBytes

        val parsed = TvAuthServer.readHttpRequest(ByteArrayInputStream(rawRequest))
        assertNotNull(parsed)
        assertFalse(parsed!!.payloadTooLarge)
        assertEquals("POST", parsed.method)
        assertEquals("/api/v1/queue", parsed.path)
        assertEquals(payload, parsed.body)

        val router = TvCompanionRouter { fakeHandler() }
        val res = router.route(parsed.method, parsed.path, parsed.query, parsed.body)
        assertEquals(200, res.statusCode)
        assertTrue(res.body.contains("Don’t Stop • Niño 東京 🎵"))
    }

    @Test
    fun jumpCommandRoutesActionAndIndexToHandler() {
        var captured: TvCommandRequest? = null
        val delegate = fakeHandler()
        val router = TvCompanionRouter {
            object : TvCompanionHandler by delegate {
                override fun handleCommand(request: TvCommandRequest): PlaybackSnapshot {
                    captured = request
                    return delegate.currentSnapshot().copy(revision = 9L, currentIndex = request.value?.toInt() ?: -1)
                }
            }
        }
        val body = json.encodeToString(TvCommandRequest(action = TvCompanionProtocol.CMD_JUMP, value = 2L))
        val res = router.route("POST", "/api/v1/command", "", body)
        assertEquals(200, res.statusCode)
        assertEquals(TvCompanionProtocol.CMD_JUMP, captured?.action)
        assertEquals(2L, captured?.value)
        assertTrue(res.body.contains("\"currentIndex\":2"))
    }

    @Test
    fun routeRejectsOriginHeaderAndNonJsonPost() {
        val router = TvCompanionRouter { fakeHandler() }
        val body = json.encodeToString(TvCommandRequest(action = TvCompanionProtocol.CMD_PAUSE))
        val csrf = router.route(
            method = "POST",
            path = "/api/v1/command",
            query = "",
            body = body,
            origin = "https://evil.example",
            contentType = "application/json",
            requireJsonContentType = true,
        )
        assertEquals(403, csrf.statusCode)

        val plainPost = router.route(
            method = "POST",
            path = "/api/v1/command",
            query = "",
            body = body,
            origin = null,
            contentType = "text/plain",
            requireJsonContentType = true,
        )
        assertEquals(415, plainPost.statusCode)

        val valid = router.route(
            method = "POST",
            path = "/api/v1/command",
            query = "",
            body = body,
            origin = null,
            contentType = "application/json; charset=utf-8",
            requireJsonContentType = true,
        )
        assertEquals(200, valid.statusCode)
    }

    @Test
    fun confirmWithoutHandlerReturns503AndDoesNotConsumeSession() {
        val sessions = TvPairingSessionManager()
        val session = sessions.startSession()
        val router = TvCompanionRouter(pairingSessions = sessions) { null }
        val body = """{"token":"${session.token}","code":"${session.confirmationCode}","cookie":"SAPISID=abc","accountName":"A"}"""
        val res = router.route("POST", "/api/v1/pair/confirm", "", body)
        assertEquals(503, res.statusCode)
        assertTrue(sessions.isAcceptingPairing())
    }

    @Test
    fun pairConfirmWithCodeOnlyAcceptsOnceThenRejectsReplayWith409() {
        var now = 1_000L
        val sessions = TvPairingSessionManager(clockMs = { now }, ttlMs = 300_000L)
        var acceptedCount = 0
        val router = TvCompanionRouter(sessions) {
            fakeHandler { _, _ -> acceptedCount++ }
        }
        val session = sessions.startSession()
        val body = json.encodeToString(
            TvPairConfirmRequest(
                token = "",
                code = session.confirmationCode,
                cookie = "SAPISID=abc123; SID=xyz",
                accountName = "Marlon",
            ),
        )

        val first = router.route("POST", "/api/v1/pair/confirm", "", body)
        assertEquals(200, first.statusCode)
        assertEquals(1, acceptedCount)

        val second = router.route("POST", "/api/v1/pair/confirm", "", body)
        assertEquals(409, second.statusCode)
        assertEquals(1, acceptedCount)
    }

    @Test
    fun pairConfirmWithCodeOnlyRejectsBadCodeWith403AndRateLimitsAfterFiveAttempts() {
        val sessions = TvPairingSessionManager()
        val router = TvCompanionRouter(sessions) { fakeHandler() }
        val session = sessions.startSession()
        val wrongCode = if (session.confirmationCode == "000000") "111111" else "000000"
        val badBody = json.encodeToString(
            TvPairConfirmRequest(
                token = "",
                code = wrongCode,
                cookie = "SAPISID=abc123",
            ),
        )

        repeat(4) {
            assertEquals(403, router.route("POST", "/api/v1/pair/confirm", "", badBody).statusCode)
        }
        assertEquals(429, router.route("POST", "/api/v1/pair/confirm", "", badBody).statusCode)

        val goodBody = json.encodeToString(
            TvPairConfirmRequest(
                token = "",
                code = session.confirmationCode,
                cookie = "SAPISID=abc123",
            ),
        )
        assertEquals(429, router.route("POST", "/api/v1/pair/confirm", "", goodBody).statusCode)
    }

    @Test
    fun pairConfirmRejectsWrongNonBlankTokenEvenWithValidCode() {
        val sessions = TvPairingSessionManager()
        val router = TvCompanionRouter(sessions) { fakeHandler() }
        val session = sessions.startSession()
        val wrongToken = if (session.token == "0".repeat(32)) "1".repeat(32) else "0".repeat(32)
        val body = json.encodeToString(
            TvPairConfirmRequest(
                token = wrongToken,
                code = session.confirmationCode,
                cookie = "SAPISID=abc123",
            ),
        )

        val res = router.route("POST", "/api/v1/pair/confirm", "", body)
        assertEquals(403, res.statusCode)
        assertTrue(sessions.isAcceptingPairing())
    }

    @Test
    fun statusReportsLiveAcceptingPairingAndAccountHint() {
        val sessions = TvPairingSessionManager()
        val router = TvCompanionRouter(sessions) { fakeHandler(accountHint = "Marlon") }

        val idle = json.decodeFromString<PlaybackSnapshot>(router.route("GET", "/api/v1/status", "", "").body)
        assertFalse(idle.acceptingPairing)
        assertEquals("Marlon", idle.accountHint)

        val session = sessions.startSession()
        val waiting = json.decodeFromString<PlaybackSnapshot>(router.route("GET", "/api/v1/status", "", "").body)
        assertTrue(waiting.acceptingPairing)
        assertEquals("Marlon", waiting.accountHint)

        sessions.cancelSession(session.sessionId)
        val cancelled = json.decodeFromString<PlaybackSnapshot>(router.route("GET", "/api/v1/status", "", "").body)
        assertFalse(cancelled.acceptingPairing)
        assertEquals("Marlon", cancelled.accountHint)
    }

    @Test
    fun pairRequestStartsSessionWhenSignedOutAndIsIdempotent() {
        val sessions = TvPairingSessionManager()
        var requestCount = 0
        val router = TvCompanionRouter(sessions) {
            fakeHandler(accountHint = null, onPairingRequested = { requestCount++ })
        }

        val first = router.route("POST", "/api/v1/pair/request", "", "{}")
        assertEquals(200, first.statusCode)
        assertTrue(first.body.contains("\"status\":\"waiting\""))
        assertEquals(1, requestCount)
        val firstSession = sessions.currentSession()
        assertNotNull(firstSession)
        assertTrue(sessions.isAcceptingPairing())

        val second = router.route("POST", "/api/v1/pair/request", "", "{}")
        assertEquals(200, second.statusCode)
        assertEquals(1, requestCount)
        val secondSession = sessions.currentSession()
        assertEquals(firstSession!!.sessionId, secondSession!!.sessionId)
        assertEquals(firstSession.confirmationCode, secondSession.confirmationCode)
    }

    @Test
    fun pairRequestReturns409WhenIsSignedInTrueEvenWithNullAccountHint() {
        val sessions = TvPairingSessionManager()
        var requestCount = 0
        val router = TvCompanionRouter(sessions) {
            fakeHandler(accountHint = null, signedIn = true, onPairingRequested = { requestCount++ })
        }

        val res = router.route("POST", "/api/v1/pair/request", "", "{}")
        assertEquals(409, res.statusCode)
        assertTrue(res.body.contains("tv_already_signed_in"))
        assertEquals(0, requestCount)
        assertFalse(sessions.isAcceptingPairing())
    }

    @Test
    fun pairRequestReturns409TvBusyAndCancelsSessionWhenHandlerRefuses() {
        val sessions = TvPairingSessionManager()
        val router = TvCompanionRouter(sessions) {
            fakeHandler(accountHint = null, signedIn = false, allowPairingRequest = false)
        }

        val res = router.route("POST", "/api/v1/pair/request", "", "{}")
        assertEquals(409, res.statusCode)
        assertTrue(res.body.contains("tv_busy"))
        assertFalse(sessions.isAcceptingPairing())
    }

    @Test
    fun pairRequestWithoutHandlerReturns503() {
        val sessions = TvPairingSessionManager()
        val router = TvCompanionRouter(sessions) { null }

        val res = router.route("POST", "/api/v1/pair/request", "", "{}")
        assertEquals(503, res.statusCode)
        assertFalse(sessions.isAcceptingPairing())
    }

    @Test
    fun accountHintAndAcceptingPairingSurviveCommandAndQueue() {
        val sessions = TvPairingSessionManager()
        val router = TvCompanionRouter(sessions) { fakeHandler(accountHint = "Marlon") }
        sessions.startSession()

        val cmdRes = router.route(
            "POST",
            "/api/v1/command",
            "",
            json.encodeToString(TvCommandRequest(action = "play")),
        )
        assertEquals(200, cmdRes.statusCode)
        val cmdSnap = json.decodeFromString<PlaybackSnapshot>(cmdRes.body)
        assertEquals("Marlon", cmdSnap.accountHint)
        assertTrue(cmdSnap.acceptingPairing)

        val qRes = router.route(
            "POST",
            "/api/v1/queue",
            "",
            json.encodeToString(TvQueueRequest(op = TvCompanionProtocol.QUEUE_OP_ADD_TO_QUEUE, tracks = emptyList())),
        )
        assertEquals(200, qRes.statusCode)
        val qSnap = json.decodeFromString<PlaybackSnapshot>(qRes.body)
        assertEquals("Marlon", qSnap.accountHint)
        assertTrue(qSnap.acceptingPairing)
    }

    @Test
    fun pairRequestReturns409WhenTvAlreadySignedIn() {
        val sessions = TvPairingSessionManager()
        var requestCount = 0
        val router = TvCompanionRouter(sessions) {
            fakeHandler(accountHint = "Marlon", onPairingRequested = { requestCount++ })
        }

        val res = router.route("POST", "/api/v1/pair/request", "", "{}")
        assertEquals(409, res.statusCode)
        assertTrue(res.body.contains("tv_already_signed_in"))
        assertEquals(0, requestCount)
        assertFalse(sessions.isAcceptingPairing())
    }

    @Test
    fun pairCancelCancelsWaitingSessionAndNotifiesHandler() {
        val sessions = TvPairingSessionManager()
        var cancelledCount = 0
        val router = TvCompanionRouter(sessions) {
            fakeHandler(accountHint = null, onPairingCancelled = { cancelledCount++ })
        }

        val session = sessions.startSession()
        assertTrue(sessions.isAcceptingPairing())

        val res = router.route("POST", "/api/v1/pair/cancel", "", "{}")
        assertEquals(200, res.statusCode)
        assertTrue(res.body.contains("\"status\":\"cancelled\""))
        assertEquals(1, cancelledCount)
        assertFalse(sessions.isAcceptingPairing())
        assertEquals(PairingStatus.CANCELLED, sessions.currentSession()?.status)
        assertEquals(session.sessionId, sessions.currentSession()?.sessionId)
    }
}
