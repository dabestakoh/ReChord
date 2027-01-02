package com.music.bitchord.ui.tv.auth

import com.music.bitchord.data.companion.HandoffTransfer
import com.music.bitchord.data.companion.PlaybackSnapshot
import com.music.bitchord.data.companion.TvCommandRequest
import com.music.bitchord.data.companion.TvCompanionProtocol
import com.music.bitchord.data.companion.TvDeviceInfoResponse
import com.music.bitchord.data.companion.TvHandoffToTvResponse
import com.music.bitchord.data.companion.TvPairConfirmRequest
import com.music.bitchord.data.companion.TvPairStatusResponse
import com.music.bitchord.data.companion.TvQueueRequest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.OutputStream

/**
 * Callback interface bridging the HTTP companion router to TV playback & account state.
 */
interface TvCompanionHandler {
    fun deviceInfo(): TvDeviceInfoResponse
    fun currentSnapshot(): PlaybackSnapshot
    fun awaitSnapshot(sinceRevision: Long, waitMs: Long): PlaybackSnapshot
    fun handleCommand(request: TvCommandRequest): PlaybackSnapshot?
    fun handleQueueOp(request: TvQueueRequest): PlaybackSnapshot?
    fun handleHandoffToTv(transfer: HandoffTransfer): TvHandoffToTvResponse
    fun handleHandoffToPhone(): HandoffTransfer
    fun onPairingCookieAccepted(sessionId: String, cookie: String, accountName: String)
    fun accountHint(): String? = deviceInfo().accountHint
    fun isSignedIn(): Boolean = !accountHint().isNullOrBlank()
    fun onPairingRequested(): Boolean = false
    fun onPairingCancelled() {}
}

/**
 * Stateless HTTP/JSON router for `/api/v1/...` companion endpoints served by ReChord TV.
 * Separated from `ServerSocket` management so every security & protocol rule is JVM-testable.
 */
class TvCompanionRouter(
    val pairingSessions: TvPairingSessionManager = TvPairingSessionManager(),
    private val handler: () -> TvCompanionHandler?,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
    private val pairRequestLock = Any()

    data class HttpResult(
        val statusCode: Int,
        val statusText: String,
        val body: String,
    )

    fun route(
        method: String,
        path: String,
        query: String,
        body: String,
        origin: String? = null,
        contentType: String? = null,
        requireJsonContentType: Boolean = false,
    ): HttpResult {
        if (!origin.isNullOrBlank()) {
            return error(403, "Forbidden", "cross_origin_blocked")
        }
        if (requireJsonContentType && method == "POST") {
            val ct = contentType?.trim()?.lowercase().orEmpty()
            if (!ct.startsWith("application/json")) {
                return error(415, "Unsupported Media Type", "json_content_type_required")
            }
        }
        if (body.toByteArray(Charsets.UTF_8).size > TvCompanionProtocol.MAX_BODY_BYTES) {
            return error(413, "Payload Too Large", "payload_too_large")
        }

        val h = handler()

        return when {
            path == "/api/v1/info" && method == "GET" -> {
                val info = h?.deviceInfo()?.copy(
                    acceptingPairing = pairingSessions.isAcceptingPairing(),
                ) ?: TvDeviceInfoResponse(
                    deviceId = "tv",
                    displayName = "ReChord TV",
                    acceptingPairing = pairingSessions.isAcceptingPairing(),
                )
                ok(json.encodeToString(info))
            }

            path == "/api/v1/status" && method == "GET" -> {
                val params = parseQuery(query)
                val sinceRevision = params["sinceRevision"]?.toLongOrNull()
                val waitMs = (params["waitMs"]?.toLongOrNull() ?: 0L)
                    .coerceIn(0L, TvCompanionProtocol.MAX_WAIT_MS)
                val snapshot = when {
                    h == null -> PlaybackSnapshot()
                    sinceRevision != null && waitMs > 0L -> h.awaitSnapshot(sinceRevision, waitMs)
                    else -> h.currentSnapshot()
                }
                ok(json.encodeToString(overlayFlags(snapshot, h)))
            }

            path == "/api/v1/command" && method == "POST" -> {
                val req = runCatching { json.decodeFromString<TvCommandRequest>(body) }.getOrNull()
                    ?: return error(400, "Bad Request", "invalid_command")
                val updated = h?.handleCommand(req)
                    ?: return error(400, "Bad Request", "invalid_command")
                ok(json.encodeToString(overlayFlags(updated, h)))
            }

            path == "/api/v1/queue" && method == "POST" -> {
                val req = runCatching { json.decodeFromString<TvQueueRequest>(body) }.getOrNull()
                    ?: return error(400, "Bad Request", "invalid_queue_op")
                val updated = h?.handleQueueOp(req)
                    ?: return error(400, "Bad Request", "invalid_queue_op")
                ok(json.encodeToString(overlayFlags(updated, h)))
            }

            path == "/api/v1/handoff/to-tv" && method == "POST" -> {
                val transfer = runCatching { json.decodeFromString<HandoffTransfer>(body) }.getOrNull()
                    ?: return error(400, "Bad Request", "invalid_handoff_payload")
                if (transfer.tracks.isEmpty()) {
                    return HttpResult(
                        400,
                        "Bad Request",
                        json.encodeToString(
                            TvHandoffToTvResponse(
                                accepted = false,
                                error = "empty_transferable_queue",
                            ),
                        ),
                    )
                }
                val resp = h?.handleHandoffToTv(transfer)
                    ?: TvHandoffToTvResponse(accepted = false, error = "tv_unavailable")
                if (resp.accepted) {
                    val overlaid = resp.copy(snapshot = resp.snapshot?.let { overlayFlags(it, h) })
                    ok(json.encodeToString(overlaid))
                } else {
                    HttpResult(400, "Bad Request", json.encodeToString(resp))
                }
            }

            path == "/api/v1/handoff/to-phone" && method == "POST" -> {
                val transfer = h?.handleHandoffToPhone()
                    ?: return error(503, "Service Unavailable", "tv_unavailable")
                ok(json.encodeToString(transfer))
            }

            path == "/api/v1/pair/request" && method == "POST" -> {
                if (h == null) {
                    return error(503, "Service Unavailable", "tv_unavailable")
                }
                synchronized(pairRequestLock) {
                    if (h.isSignedIn()) {
                        return error(409, "Conflict", "tv_already_signed_in")
                    }
                    if (pairingSessions.isAcceptingPairing()) {
                        return ok(json.encodeToString(TvPairStatusResponse(status = "waiting")))
                    }
                    val session = pairingSessions.getOrStartSession()
                    if (!h.onPairingRequested()) {
                        pairingSessions.cancelSession(session.sessionId)
                        return error(409, "Conflict", "tv_busy")
                    }
                    ok(json.encodeToString(TvPairStatusResponse(status = "waiting")))
                }
            }

            path == "/api/v1/pair/cancel" && method == "POST" -> {
                pairingSessions.cancelSession()
                h?.onPairingCancelled()
                ok(json.encodeToString(TvPairStatusResponse(status = "cancelled")))
            }

            path == "/api/v1/pair/confirm" && method == "POST" -> {
                if (h == null) {
                    return error(503, "Service Unavailable", "tv_unavailable")
                }
                val req = runCatching { json.decodeFromString<TvPairConfirmRequest>(body) }.getOrNull()
                    ?: return error(400, "Bad Request", "invalid_pair_request")
                when (val res = pairingSessions.confirm(req.token, req.code, req.cookie)) {
                    is PairConfirmResult.Accepted -> {
                        h.onPairingCookieAccepted(res.session.sessionId, res.cookie, req.accountName)
                        ok(json.encodeToString(TvPairStatusResponse(status = "verifying")))
                    }
                    is PairConfirmResult.Invalid -> error(400, "Bad Request", res.error)
                    is PairConfirmResult.Forbidden -> error(403, "Forbidden", res.error)
                    is PairConfirmResult.Conflict -> error(409, "Conflict", res.error)
                    is PairConfirmResult.Expired -> error(410, "Gone", res.error)
                    is PairConfirmResult.RateLimited -> error(429, "Too Many Requests", res.error)
                }
            }

            path == "/api/v1/pair/status" && method == "GET" -> {
                val token = parseQuery(query)["token"].orEmpty()
                val pairState = pairingSessions.statusForToken(token)
                    ?: return error(404, "Not Found", "unknown_session")
                ok(
                    json.encodeToString(
                        TvPairStatusResponse(
                            status = pairState.first.name.lowercase(),
                            error = pairState.second,
                        ),
                    ),
                )
            }

            else -> error(404, "Not Found", "not_found")
        }
    }

    fun writeResponse(out: OutputStream, result: HttpResult) {
        val bytes = result.body.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 ${result.statusCode} ${result.statusText}\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Cache-Control: no-store\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        out.write(header.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun ok(body: String): HttpResult = HttpResult(200, "OK", body)

    private fun overlayFlags(snapshot: PlaybackSnapshot, h: TvCompanionHandler?): PlaybackSnapshot =
        snapshot.copy(
            acceptingPairing = pairingSessions.isAcceptingPairing(),
            accountHint = h?.accountHint(),
        )

    private fun error(code: Int, text: String, message: String): HttpResult = HttpResult(
        statusCode = code,
        statusText = text,
        body = json.encodeToString(mapOf("error" to message)),
    )

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (part in query.split('&')) {
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val k = part.substring(0, eq)
            val v = part.substring(eq + 1)
            out[k] = v
        }
        return out
    }
}
