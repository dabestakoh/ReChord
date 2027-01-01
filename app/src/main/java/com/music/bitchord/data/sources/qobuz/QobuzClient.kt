package com.music.bitchord.data.sources.qobuz

import com.music.bitchord.auth.QobuzAuth
import com.music.bitchord.data.Http
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.UserReadableErrors
import com.music.bitchord.data.sources.module.SharedCalls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.sources.ModuleSource
import com.music.bitchord.data.sources.SourceKind
import com.music.bitchord.data.sources.SourceRegistry
import com.music.bitchord.data.spotify.PlaylistLinkImporter
import com.music.bitchord.data.spotify.SpotifyImportTrack
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Direct Qobuz API client (`https://www.qobuz.com/api.json/0.2/`).
 *
 * Uses ReChord's shared [Http.client] (OkHttp + SecureDns) and [SharedCalls]
 * singleflight caching (5 min for track searches, 2 min for signed Akamai CDN
 * stream URLs; errors are never cached). All credentials and signed stream URLs
 * are omitted from [TrackLog].
 */
class QobuzClient(
    private val httpClient: OkHttpClient = Http.client,
    private val tokenProvider: () -> String? = { QobuzAuth.userAuthToken },
    private val appCredentialsProvider: () -> QobuzAppCredentials? = {
        val id = QobuzAuth.appId
        val secret = QobuzAuth.appSecret
        if (!id.isNullOrBlank() && !secret.isNullOrBlank()) QobuzAppCredentials(id, secret) else null
    },
    private val saveAppCredentials: (QobuzAppCredentials) -> Unit = { creds ->
        QobuzAuth.saveAppCredentials(creds.appId, creds.appSecret)
    },
    private val bundleExtractor: (suspend (String?) -> QobuzAppCredentials)? = null,
    private val nowSec: () -> Long = { System.currentTimeMillis() / 1000L },
    private val monotonicNowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val sleepMs: suspend (Long) -> Unit = { delay(it) },
    private val minFileUrlSpacingMs: Long = DEFAULT_FILE_URL_SPACING_MS,
    private val minApiSpacingMs: Long = DEFAULT_API_SPACING_MS,
) {
    private val json = Json {
        isLenient = true
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
    }

    private val callsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val apiMutex = Mutex()
    private val cooldownUntilMs = AtomicLong(Long.MIN_VALUE)
    private var lastApiCallAtMs: Long = Long.MIN_VALUE
    private var lastFileUrlCallAtMs: Long = Long.MIN_VALUE

    internal fun isInCooldown(): Boolean {
        val until = cooldownUntilMs.get()
        return until != Long.MIN_VALUE && monotonicNowMs() < until
    }

    private fun onExternalRateLimit(code: Int, retryAfterHeader: String?) {
        val waitMs = if (code == 429) retryAfterMs(retryAfterHeader) else FORBIDDEN_COOLDOWN_MS
        recordCooldown(waitMs)
    }

    private fun checkCooldown() {
        val until = cooldownUntilMs.get()
        if (until != Long.MIN_VALUE) {
            if (monotonicNowMs() < until) {
                throw QobuzRateLimitException("Qobuz temporarily paused — try again later")
            }
            cooldownUntilMs.compareAndSet(until, Long.MIN_VALUE)
        }
    }

    private fun recordCooldown(waitMs: Long) {
        if (waitMs <= 0L) return
        val next = monotonicNowMs() + waitMs
        cooldownUntilMs.accumulateAndGet(next) { current, candidate ->
            if (current == Long.MIN_VALUE) candidate else maxOf(current, candidate)
        }
    }

    private fun retryAfterMs(header: String?): Long {
        val raw = header?.trim()?.takeIf { it.isNotEmpty() }
        val deltaSec = raw?.toDoubleOrNull()
        if (deltaSec != null && deltaSec.isFinite() && deltaSec >= 0.0) {
            return (deltaSec * 1000.0).toLong().coerceIn(RATE_LIMIT_MIN_COOLDOWN_MS, RATE_LIMIT_MAX_COOLDOWN_MS)
        }
        if (raw != null) {
            val dateMs = runCatching {
                ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant()
                    .toEpochMilli()
            }.getOrNull()
            if (dateMs != null) {
                val deltaMs = dateMs - (nowSec() * 1000L)
                if (deltaMs > 0L) {
                    return deltaMs.coerceIn(RATE_LIMIT_MIN_COOLDOWN_MS, RATE_LIMIT_MAX_COOLDOWN_MS)
                }
            }
        }
        return DEFAULT_429_COOLDOWN_MS
    }

    private suspend fun <T> pacedApiCall(
        isFileUrl: Boolean,
        shouldSend: () -> Boolean = { true },
        block: () -> T,
    ): T {
        if (!shouldSend()) throw CancellationException("Caller no longer waiting for Qobuz request")
        checkCooldown()
        return apiMutex.withLock {
            if (!shouldSend()) throw CancellationException("Caller no longer waiting for Qobuz request")
            checkCooldown()
            val now = monotonicNowMs()
            var waitMs = 0L
            if (lastApiCallAtMs != Long.MIN_VALUE) {
                val sinceApi = (now - lastApiCallAtMs).coerceAtLeast(0L)
                waitMs = maxOf(waitMs, (minApiSpacingMs - sinceApi).coerceAtLeast(0L))
            }
            if (isFileUrl && lastFileUrlCallAtMs != Long.MIN_VALUE) {
                val sinceFileUrl = (now - lastFileUrlCallAtMs).coerceAtLeast(0L)
                waitMs = maxOf(waitMs, (minFileUrlSpacingMs - sinceFileUrl).coerceAtLeast(0L))
            }
            if (waitMs > 0L) {
                sleepMs(waitMs)
                if (!shouldSend()) throw CancellationException("Caller no longer waiting for Qobuz request")
                checkCooldown()
            }
            val startedAt = monotonicNowMs()
            lastApiCallAtMs = startedAt
            if (isFileUrl) lastFileUrlCallAtMs = startedAt
            withContext(Dispatchers.IO) {
                block()
            }
        }
    }

    private fun Request.Builder.applyWebPlayerHeaders(): Request.Builder =
        header("User-Agent", USER_AGENT)
            .header("Origin", PLAY_ORIGIN)
            .header("Referer", "$PLAY_ORIGIN/")
            .header("Accept", "application/json")

    private val searches = SharedCalls<List<QobuzTrack>>(
        ttlMs = SEARCH_TTL_MS,
        scope = callsScope,
        log = { TrackLog.d(TAG, "Qobuz: $it") },
    )

    private val streams = SharedCalls<QobuzFileUrlResponse?>(
        ttlMs = STREAM_TTL_MS,
        scope = callsScope,
        log = { TrackLog.d(TAG, "Qobuz: $it") },
    )

    suspend fun ensureAppCredentials(
        forceRefresh: Boolean = false,
        customAppId: String? = null,
        customAppSecret: String? = null,
        userAuthToken: String? = null,
    ): QobuzAppCredentials {
        if (!customAppId.isNullOrBlank() && !customAppSecret.isNullOrBlank()) {
            val manual = QobuzAppCredentials(customAppId.trim(), customAppSecret.trim())
            saveAppCredentials(manual)
            return manual
        }
        if (!forceRefresh) {
            appCredentialsProvider()?.let { return it }
        }
        val targetToken = userAuthToken ?: tokenProvider()
        val extracted = if (bundleExtractor != null) {
            bundleExtractor.invoke(targetToken)
        } else {
            QobuzBundleExtractor.extract(
                httpClient = httpClient,
                userAuthToken = targetToken,
                isBlocked = { isInCooldown() },
                onRateLimit = { code, retryAfter -> onExternalRateLimit(code, retryAfter) },
                paceWait = { sleepMs(minApiSpacingMs) },
            )
        }
        saveAppCredentials(extracted)
        return extracted
    }

    /**
     * Validates a `user_auth_token` (from WebView login or manual paste) and
     * returns the user profile + subscription entitlement.
     */
    suspend fun verifySession(
        userAuthToken: String,
        customAppId: String? = null,
        customAppSecret: String? = null,
        userId: String? = null,
    ): QobuzUser = withContext(Dispatchers.IO) {
        val cleanToken = normalizeAuthToken(userAuthToken)
            ?: throw QobuzAuthException("Invalid Qobuz auth token")
        val resolvedAppId = customAppId?.trim()?.takeIf { it.isNotEmpty() }
            ?: try {
                ensureAppCredentials(
                    customAppId = customAppId,
                    customAppSecret = customAppSecret,
                    userAuthToken = cleanToken,
                ).appId
            } catch (e: CancellationException) {
                throw e
            } catch (e: QobuzGeoBlockedException) {
                throw e
            } catch (e: Exception) {
                TrackLog.w(TAG, "Qobuz app credential extraction failed during verify: ${e.message}")
                appCredentialsProvider()?.appId
            }
            ?: throw IllegalStateException("Could not determine Qobuz app ID. Try signing in again.")

        val urlBuilder = "$API_BASE/user/get".toHttpUrl().newBuilder()
        if (!userId.isNullOrBlank()) {
            urlBuilder.addQueryParameter("user_id", userId.trim())
        }
        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("X-App-Id", resolvedAppId)
            .header("X-User-Auth-Token", cleanToken)
            .applyWebPlayerHeaders()
            .get()
            .build()

        pacedApiCall(isFileUrl = false) {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                when (response.code) {
                    200 -> json.decodeFromString(QobuzUser.serializer(), body)
                    else -> {
                        val apiMessage = parseApiErrorMessage(body)
                        TrackLog.w(TAG, "Qobuz user/get failed: HTTP ${response.code} ${apiMessage.orEmpty()}".trim())
                        when {
                            isGeoBlockedResponse(response.code, body, apiMessage) -> throw QobuzGeoBlockedException(
                                "Qobuz is unavailable in this region. A VPN may be required.",
                            )
                            response.code == 429 -> {
                                val waitMs = retryAfterMs(response.header("Retry-After"))
                                recordCooldown(waitMs)
                                throw QobuzRateLimitException("Qobuz rate limited — paused for ${waitMs / 1000L}s")
                            }
                            response.code == 401 -> throw QobuzAuthException(
                                UserReadableErrors.cleanMessage(apiMessage, "Session expired — sign in again"),
                            )
                            response.code == 403 -> {
                                recordCooldown(FORBIDDEN_COOLDOWN_MS)
                                throw QobuzRateLimitException("Temporarily blocked by Qobuz — try again later")
                            }
                            else -> throw IOException(
                                UserReadableErrors.cleanMessage(apiMessage, "Could not reach Qobuz"),
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Searches Qobuz's track catalogue. Properly URL-encodes international scripts.
     */
    suspend fun searchTracks(query: String, limit: Int = 25): List<QobuzTrack> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val key = "${trimmed.lowercase(Locale.ROOT)}|$limit"
        return searches.getWithWaiters(
            key = key,
            describe = { "search '$trimmed'" },
        ) { hasWaiters ->
            runCatching {
                executeSearch(trimmed, limit, hasWaiters)
            }.onFailure { if (it is CancellationException) throw it }
        }.getOrThrow()
    }

    private suspend fun executeSearch(
        query: String,
        limit: Int,
        hasWaiters: () -> Boolean,
    ): List<QobuzTrack> = withContext(Dispatchers.IO) {
        val token = normalizeAuthToken(tokenProvider()) ?: throw QobuzAuthException("Not signed in to Qobuz")
        val creds = ensureAppCredentials(userAuthToken = token)
        val url = "$API_BASE/track/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("limit", limit.coerceIn(1, 50).toString())
            .build()
        val request = Request.Builder()
            .url(url)
            .header("X-App-Id", creds.appId)
            .header("X-User-Auth-Token", token)
            .applyWebPlayerHeaders()
            .get()
            .build()

        pacedApiCall(isFileUrl = false, shouldSend = hasWaiters) {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                when (response.code) {
                    200 -> {
                        val parsed = json.decodeFromString(QobuzTrackSearchResponse.serializer(), body)
                        parsed.tracks?.items.orEmpty()
                    }
                    else -> {
                        val apiMessage = parseApiErrorMessage(body)
                        TrackLog.w(TAG, "Qobuz track/search failed: HTTP ${response.code} ${apiMessage.orEmpty()}".trim())
                        when {
                            isGeoBlockedResponse(response.code, body, apiMessage) -> throw QobuzGeoBlockedException(
                                apiMessage ?: "Qobuz unavailable in this region",
                            )
                            response.code == 429 -> {
                                val waitMs = retryAfterMs(response.header("Retry-After"))
                                recordCooldown(waitMs)
                                throw QobuzRateLimitException("Qobuz rate limited — paused for ${waitMs / 1000L}s")
                            }
                            response.code == 401 -> throw QobuzAuthException(
                                apiMessage ?: "Qobuz session expired (HTTP 401)",
                            )
                            response.code == 403 -> {
                                recordCooldown(FORBIDDEN_COOLDOWN_MS)
                                throw QobuzRateLimitException("Temporarily blocked by Qobuz — try again later")
                            }
                            else -> throw IOException(apiMessage ?: "Qobuz search failed (HTTP ${response.code})")
                        }
                    }
                }
            }
        }
    }

    /**
     * Fetches the highest non-preview stream URL starting at [requestedTier].
     *
     * Automatically steps down `27 → 7 → 6 → 5` if a higher tier returns a
     * 30-second sample, and retries once after refreshing bundle credentials if
     * Qobuz returns HTTP 400 (rotated `app_secret`). Returns `null` if the track
     * is preview-only or unavailable so callers fall back cleanly to addons/YouTube.
     */
    suspend fun getTrackFileUrl(
        trackId: String,
        requestedTier: QobuzQualityTier,
    ): QobuzFileUrlResponse? {
        val key = "$trackId|${requestedTier.formatId}"
        return streams.getWithWaiters(
            key = key,
            describe = { "stream $trackId@${requestedTier.formatId}" },
        ) { hasWaiters ->
            runCatching {
                resolveWithLadder(trackId, requestedTier, hasWaiters)
            }.onFailure { if (it is CancellationException) throw it }
        }.getOrThrow()
    }

    private suspend fun resolveWithLadder(
        trackId: String,
        requestedTier: QobuzQualityTier,
        hasWaiters: () -> Boolean,
    ): QobuzFileUrlResponse? = withContext(Dispatchers.IO) {
        val token = normalizeAuthToken(tokenProvider()) ?: throw QobuzAuthException("Not signed in to Qobuz")
        var creds = ensureAppCredentials(userAuthToken = token)
        var refreshedBundle = false

        for (tier in QobuzQualityTier.fallbackLadder(requestedTier)) {
            val response = try {
                requestFileUrl(trackId, tier.formatId, token, creds, hasWaiters)
            } catch (e: QobuzInvalidSignatureException) {
                if (refreshedBundle) throw e
                refreshedBundle = true
                creds = ensureAppCredentials(forceRefresh = true, userAuthToken = token)
                requestFileUrl(trackId, tier.formatId, token, creds, hasWaiters)
            }

            if (response != null && response.url.isNotBlank() && !response.isPreviewOrRestricted) {
                return@withContext response
            }
        }
        null
    }

    private suspend fun requestFileUrl(
        trackId: String,
        formatId: Int,
        userAuthToken: String,
        creds: QobuzAppCredentials,
        hasWaiters: () -> Boolean,
    ): QobuzFileUrlResponse? {
        val ts = nowSec().toString()
        val sig = QobuzBundleExtractor.signGetFileUrl(
            trackId = trackId,
            formatId = formatId,
            requestTs = ts,
            appSecret = creds.appSecret,
        )
        val url = "$API_BASE/track/getFileUrl".toHttpUrl().newBuilder()
            .addQueryParameter("track_id", trackId)
            .addQueryParameter("format_id", formatId.toString())
            .addQueryParameter("intent", "stream")
            .addQueryParameter("request_ts", ts)
            .addQueryParameter("request_sig", sig)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("X-App-Id", creds.appId)
            .header("X-User-Auth-Token", userAuthToken)
            .applyWebPlayerHeaders()
            .get()
            .build()

        return pacedApiCall(isFileUrl = true, shouldSend = hasWaiters) {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                when (response.code) {
                    200 -> json.decodeFromString(QobuzFileUrlResponse.serializer(), body)
                    400 -> throw QobuzInvalidSignatureException("Qobuz rejected request signature (HTTP 400)")
                    402, 404 -> null
                    else -> {
                        val apiMessage = parseApiErrorMessage(body)
                        TrackLog.w(TAG, "Qobuz track/getFileUrl failed: HTTP ${response.code} ${apiMessage.orEmpty()}".trim())
                        when {
                            isGeoBlockedResponse(response.code, body, apiMessage) -> throw QobuzGeoBlockedException(
                                apiMessage ?: "Qobuz stream blocked in this region",
                            )
                            response.code == 429 -> {
                                val waitMs = retryAfterMs(response.header("Retry-After"))
                                recordCooldown(waitMs)
                                throw QobuzRateLimitException("Qobuz rate limited — paused for ${waitMs / 1000L}s")
                            }
                            response.code == 401 -> throw QobuzAuthException(
                                apiMessage ?: "Qobuz session expired (HTTP 401)",
                            )
                            response.code == 403 -> {
                                recordCooldown(FORBIDDEN_COOLDOWN_MS)
                                throw QobuzRateLimitException("Temporarily blocked by Qobuz — try again later")
                            }
                            else -> throw IOException(apiMessage ?: "Qobuz stream failed (HTTP ${response.code})")
                        }
                    }
                }
            }
        }
    }

    /**
     * Fetches a Qobuz playlist's title, cover artwork, and tracks (up to 500 per page).
     * Sends `user_auth_token` when signed in so both private and public playlists work;
     * when signed out, public playlists still work via `app_id`.
     */
    suspend fun getPlaylistTracks(playlistId: String): PlaylistLinkImporter.ExternalPlaylistFetch =
        withContext(Dispatchers.IO) {
            val token = normalizeAuthToken(tokenProvider())
            val creds = try {
                ensureAppCredentials(userAuthToken = token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: QobuzGeoBlockedException) {
                throw e
            } catch (e: Exception) {
                appCredentialsProvider()
                    ?: throw IllegalStateException("Could not determine Qobuz app ID. Sign in to Qobuz in Settings and try again.")
            }

            val tracks = mutableListOf<SpotifyImportTrack>()
            var title: String? = null
            var coverUrl: String? = null
            var offset = 0
            var total = Int.MAX_VALUE
            var partial = false
            val pageSize = 500

            var pages = 0
            while (offset < total) {
                currentCoroutineContext().ensureActive()
                if (++pages > 200) {
                    partial = true
                    break
                }
                val urlBuilder = "$API_BASE/playlist/get".toHttpUrl().newBuilder()
                    .addQueryParameter("playlist_id", playlistId)
                    .addQueryParameter("extra", "tracks")
                    .addQueryParameter("limit", pageSize.toString())
                    .addQueryParameter("offset", offset.toString())
                val requestBuilder = Request.Builder()
                    .url(urlBuilder.build())
                    .header("X-App-Id", creds.appId)
                    .applyWebPlayerHeaders()
                if (!token.isNullOrBlank()) {
                    requestBuilder.header("X-User-Auth-Token", token)
                }
                val request = requestBuilder.build()

                val body = pacedApiCall(isFileUrl = false) {
                    httpClient.newCall(request).execute().use { response ->
                        val payload = response.body?.string().orEmpty()
                        if (!response.isSuccessful) {
                            val apiMessage = parseApiErrorMessage(payload)
                            if (isGeoBlockedResponse(response.code, payload, apiMessage)) {
                                throw QobuzGeoBlockedException(apiMessage ?: "Qobuz is blocked in this region.")
                            }
                            if (response.code == 429) {
                                val waitMs = retryAfterMs(response.header("Retry-After"))
                                recordCooldown(waitMs)
                                if (offset > 0 && tracks.isNotEmpty()) {
                                    partial = true
                                    return@use null
                                }
                                throw QobuzRateLimitException("Qobuz rate limited — paused for ${waitMs / 1000L}s")
                            }
                            if (response.code == 403 && !token.isNullOrBlank() && !isPlaylistAccessDenied(apiMessage)) {
                                recordCooldown(FORBIDDEN_COOLDOWN_MS)
                            }
                            if (offset > 0 && tracks.isNotEmpty()) {
                                partial = true
                                return@use null
                            }
                            if (response.code == 401 || response.code == 403 || response.code == 404) {
                                error(
                                    if (token.isNullOrBlank()) {
                                        "This Qobuz playlist is private or unavailable. Sign in to Qobuz in Settings or make the playlist public."
                                    } else {
                                        "This Qobuz playlist is unavailable or your Qobuz session expired."
                                    },
                                )
                            }
                            error(apiMessage ?: "Qobuz playlist unavailable (HTTP ${response.code}).")
                        }
                        payload
                    }
                } ?: break

                val root = json.parseToJsonElement(body) as? JsonObject
                    ?: error("Qobuz returned an unexpected playlist response.")
                if (offset == 0) {
                    title = (root["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                    coverUrl = (root["images300"] as? JsonArray)?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }
                        ?: (root["image_rectangle"] as? JsonArray)?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }
                }
                val tracksObj = root["tracks"] as? JsonObject
                total = (tracksObj?.get("total") as? JsonPrimitive)?.intOrNull
                    ?: (root["tracks_count"] as? JsonPrimitive)?.intOrNull
                    ?: 0
                val items = (tracksObj?.get("items") as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
                if (items.isEmpty()) {
                    if (tracks.size < total) partial = true
                    break
                }
                val qobuzConfigId = activeQobuzConfigId()
                for (item in items) {
                    val trackTitle = (item["title"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                    if (trackTitle.isEmpty()) continue
                    val artist = ((item["performer"] as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull
                        ?: (((item["album"] as? JsonObject)?.get("artist") as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull
                        ?: ""
                    val durationSec = (item["duration"] as? JsonPrimitive)?.longOrNull
                    val trackId = (item["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                    val albumObj = item["album"] as? JsonObject
                    val albumTitle = (albumObj?.get("title") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                    val albumImage = (albumObj?.get("image") as? JsonObject)?.let { img ->
                        (img["large"] as? JsonPrimitive)?.contentOrNull
                            ?: (img["small"] as? JsonPrimitive)?.contentOrNull
                    }
                    val hires = (item["hires_streamable"] as? JsonPrimitive)?.contentOrNull == "true" ||
                        (item["hires"] as? JsonPrimitive)?.contentOrNull == "true"
                    val fallbackSong = if (qobuzConfigId != null && trackId != null) {
                        Song(
                            videoId = SourceRegistry.trackKey(qobuzConfigId, trackId),
                            title = trackTitle,
                            artist = artist.trim(),
                            albumName = albumTitle,
                            thumbnailUrl = albumImage ?: coverUrl,
                            durationText = durationSec?.takeIf { it > 0 }?.let {
                                "${it / 60}:${"%02d".format(Locale.ROOT, it % 60)}"
                            },
                            sourceQuality = ModuleSource.LOSSLESS,
                            sourceHiRes = hires,
                        )
                    } else {
                        null
                    }
                    tracks.add(
                        SpotifyImportTrack(
                            title = trackTitle,
                            artist = artist.trim(),
                            durationMs = durationSec?.takeIf { it > 0 }?.times(1000L),
                            directFallbackSong = fallbackSong,
                        ),
                    )
                }
                offset += items.size
            }

            check(tracks.isNotEmpty()) { "No readable tracks in this Qobuz playlist." }
            PlaylistLinkImporter.ExternalPlaylistFetch(
                title = title ?: "Qobuz",
                tracks = tracks,
                partial = partial,
                coverUrl = coverUrl,
            )
        }

    /**
     * Fetches the signed-in user's Qobuz playlists (created and followed), paced through [pacedApiCall].
     */
    suspend fun getUserPlaylists(): List<QobuzPlaylistSummary> = withContext(Dispatchers.IO) {
        val token = normalizeAuthToken(tokenProvider()) ?: throw QobuzAuthException("Not signed in to Qobuz")
        val creds = ensureAppCredentials(userAuthToken = token)
        val results = mutableListOf<QobuzPlaylistSummary>()
        var offset = 0
        var total = Int.MAX_VALUE
        val pageSize = 500
        var pages = 0

        while (offset < total && ++pages <= 20) {
            currentCoroutineContext().ensureActive()
            val url = "$API_BASE/playlist/getUserPlaylists".toHttpUrl().newBuilder()
                .addQueryParameter("limit", pageSize.toString())
                .addQueryParameter("offset", offset.toString())
                .build()
            val request = Request.Builder()
                .url(url)
                .header("X-App-Id", creds.appId)
                .header("X-User-Auth-Token", token)
                .applyWebPlayerHeaders()
                .get()
                .build()

            val body = executeSignedLibraryRequest(request, "playlist/getUserPlaylists")
            val parsed = json.decodeFromString(QobuzUserPlaylistsResponse.serializer(), body)
            val page = parsed.playlists
            total = page?.total ?: 0
            val items = page?.items.orEmpty()
            if (items.isEmpty()) break
            results.addAll(items)
            offset += items.size
            if (items.size < pageSize) break
        }
        results
    }

    /**
     * Fetches the signed-in user's Qobuz Favorite Albums, paced through [pacedApiCall].
     */
    suspend fun getUserFavoriteAlbums(): List<QobuzAlbum> = withContext(Dispatchers.IO) {
        val token = normalizeAuthToken(tokenProvider()) ?: throw QobuzAuthException("Not signed in to Qobuz")
        val creds = ensureAppCredentials(userAuthToken = token)
        val results = mutableListOf<QobuzAlbum>()
        var offset = 0
        var total = Int.MAX_VALUE
        val pageSize = 500
        var pages = 0

        while (offset < total && ++pages <= 20) {
            currentCoroutineContext().ensureActive()
            val url = "$API_BASE/favorite/getUserFavorites".toHttpUrl().newBuilder()
                .addQueryParameter("type", "albums")
                .addQueryParameter("limit", pageSize.toString())
                .addQueryParameter("offset", offset.toString())
                .build()
            val request = Request.Builder()
                .url(url)
                .header("X-App-Id", creds.appId)
                .header("X-User-Auth-Token", token)
                .applyWebPlayerHeaders()
                .get()
                .build()

            val body = executeSignedLibraryRequest(request, "favorite/getUserFavorites(albums)")
            val parsed = json.decodeFromString(QobuzFavoritesResponse.serializer(), body)
            val page = parsed.albums
            total = page?.total ?: 0
            val items = page?.items.orEmpty()
            if (items.isEmpty()) break
            results.addAll(items)
            offset += items.size
            if (items.size < pageSize) break
        }
        results
    }

    /**
     * Fetches the signed-in user's Qobuz Favorite Tracks, paced through [pacedApiCall].
     * Never calls `track/getFileUrl` — metadata only.
     */
    suspend fun getUserFavoriteTracks(maxPages: Int = 40): List<SpotifyImportTrack> = withContext(Dispatchers.IO) {
        val token = normalizeAuthToken(tokenProvider()) ?: throw QobuzAuthException("Not signed in to Qobuz")
        val creds = ensureAppCredentials(userAuthToken = token)
        val tracks = mutableListOf<SpotifyImportTrack>()
        var offset = 0
        var total = Int.MAX_VALUE
        val pageSize = 500
        var pages = 0
        val qobuzConfigId = activeQobuzConfigId()

        while (offset < total && ++pages <= maxPages) {
            currentCoroutineContext().ensureActive()
            val url = "$API_BASE/favorite/getUserFavorites".toHttpUrl().newBuilder()
                .addQueryParameter("type", "tracks")
                .addQueryParameter("limit", pageSize.toString())
                .addQueryParameter("offset", offset.toString())
                .build()
            val request = Request.Builder()
                .url(url)
                .header("X-App-Id", creds.appId)
                .header("X-User-Auth-Token", token)
                .applyWebPlayerHeaders()
                .get()
                .build()

            val body = executeSignedLibraryRequest(request, "favorite/getUserFavorites(tracks)")
            val root = json.parseToJsonElement(body) as? JsonObject
                ?: error("Qobuz returned an unexpected favorites response.")
            val tracksObj = root["tracks"] as? JsonObject
            total = (tracksObj?.get("total") as? JsonPrimitive)?.intOrNull ?: 0
            val items = (tracksObj?.get("items") as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            if (items.isEmpty()) break
            for (item in items) {
                parseTrackJsonObject(item, fallbackCoverUrl = null, qobuzConfigId = qobuzConfigId)?.let(tracks::add)
            }
            offset += items.size
            if (items.size < pageSize) break
        }
        tracks
    }

    /**
     * Fetches a Qobuz album's title, cover artwork, and tracklist via `/album/get`,
     * paced through [pacedApiCall].
     */
    suspend fun getAlbumTracks(albumId: String): PlaylistLinkImporter.ExternalPlaylistFetch = withContext(Dispatchers.IO) {
        val token = normalizeAuthToken(tokenProvider())
        val creds = ensureAppCredentials(userAuthToken = token)
        val url = "$API_BASE/album/get".toHttpUrl().newBuilder()
            .addQueryParameter("album_id", albumId)
            .build()
        val requestBuilder = Request.Builder()
            .url(url)
            .header("X-App-Id", creds.appId)
            .applyWebPlayerHeaders()
            .get()
        if (!token.isNullOrBlank()) {
            requestBuilder.header("X-User-Auth-Token", token)
        }
        val body = executeSignedLibraryRequest(requestBuilder.build(), "album/get")
        val root = json.parseToJsonElement(body) as? JsonObject
            ?: error("Qobuz returned an unexpected album response.")
        val albumTitle = (root["title"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val albumArtist = ((root["artist"] as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val coverUrl = (root["image"] as? JsonObject)?.let { img ->
            (img["large"] as? JsonPrimitive)?.contentOrNull
                ?: (img["small"] as? JsonPrimitive)?.contentOrNull
        }
        val tracksObj = root["tracks"] as? JsonObject
        val items = (tracksObj?.get("items") as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        val qobuzConfigId = activeQobuzConfigId()
        val tracks = items.mapNotNull { item ->
            parseTrackJsonObject(
                item = item,
                fallbackCoverUrl = coverUrl,
                qobuzConfigId = qobuzConfigId,
                fallbackArtist = albumArtist,
                fallbackAlbumTitle = albumTitle,
            )
        }
        check(tracks.isNotEmpty()) { "No readable tracks in this Qobuz album." }
        PlaylistLinkImporter.ExternalPlaylistFetch(
            title = albumTitle ?: "Qobuz",
            tracks = tracks,
            partial = false,
            coverUrl = coverUrl,
        )
    }

    private suspend fun executeSignedLibraryRequest(request: Request, label: String): String =
        pacedApiCall(isFileUrl = false) {
            httpClient.newCall(request).execute().use { response ->
                val payload = response.body?.string().orEmpty()
                if (response.isSuccessful) return@use payload
                val apiMessage = parseApiErrorMessage(payload)
                TrackLog.w(TAG, "Qobuz $label failed: HTTP ${response.code} ${apiMessage.orEmpty()}".trim())
                when {
                    isGeoBlockedResponse(response.code, payload, apiMessage) -> throw QobuzGeoBlockedException(
                        apiMessage ?: "Qobuz is unavailable in this region.",
                    )
                    response.code == 401 -> throw QobuzAuthException(
                        UserReadableErrors.cleanMessage(apiMessage, "Qobuz session expired — sign in again"),
                    )
                    response.code == 429 -> {
                        val waitMs = retryAfterMs(response.header("Retry-After"))
                        recordCooldown(waitMs)
                        throw QobuzRateLimitException("Qobuz rate limited — paused for ${waitMs / 1000L}s")
                    }
                    response.code == 403 -> {
                        recordCooldown(FORBIDDEN_COOLDOWN_MS)
                        throw QobuzRateLimitException("Temporarily blocked by Qobuz — try again later")
                    }
                    else -> throw IOException(
                        UserReadableErrors.cleanMessage(apiMessage, "Could not reach Qobuz (HTTP ${response.code})"),
                    )
                }
            }
        }

    private fun activeQobuzConfigId(): String? {
        if (!QobuzAuth.isSignedIn) return null
        val configs = SourceRegistry.currentConfigs()
        val preferred = configs.firstOrNull { it.kind == SourceKind.QOBUZ && it.enabled }
            ?: configs.firstOrNull { it.kind == SourceKind.QOBUZ }
        return preferred?.id
    }

    private fun parseTrackJsonObject(
        item: JsonObject,
        fallbackCoverUrl: String?,
        qobuzConfigId: String?,
        fallbackArtist: String = "",
        fallbackAlbumTitle: String? = null,
    ): SpotifyImportTrack? {
        val rawTitle = (item["title"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (rawTitle.isEmpty()) return null
        val version = (item["version"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val trackTitle = if (version.isNotEmpty() && !rawTitle.contains(version, ignoreCase = true)) {
            "$rawTitle ($version)"
        } else {
            rawTitle
        }
        val artist = ((item["performer"] as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull
            ?: (((item["album"] as? JsonObject)?.get("artist") as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull
            ?: fallbackArtist
        val durationSec = (item["duration"] as? JsonPrimitive)?.longOrNull
        val trackId = (item["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val albumObj = item["album"] as? JsonObject
        val albumTitle = (albumObj?.get("title") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: fallbackAlbumTitle
        val albumImage = (albumObj?.get("image") as? JsonObject)?.let { img ->
            (img["large"] as? JsonPrimitive)?.contentOrNull
                ?: (img["small"] as? JsonPrimitive)?.contentOrNull
        }
        val hires = (item["hires_streamable"] as? JsonPrimitive)?.contentOrNull == "true" ||
            (item["hires"] as? JsonPrimitive)?.contentOrNull == "true"
        val fallbackSong = if (qobuzConfigId != null && trackId != null) {
            Song(
                videoId = SourceRegistry.trackKey(qobuzConfigId, trackId),
                title = trackTitle,
                artist = artist.trim(),
                albumName = albumTitle,
                thumbnailUrl = albumImage ?: fallbackCoverUrl,
                durationText = durationSec?.takeIf { it > 0 }?.let {
                    "${it / 60}:${"%02d".format(Locale.ROOT, it % 60)}"
                },
                sourceQuality = ModuleSource.LOSSLESS,
                sourceHiRes = hires,
            )
        } else {
            null
        }
        return SpotifyImportTrack(
            title = trackTitle,
            artist = artist.trim(),
            durationMs = durationSec?.takeIf { it > 0 }?.times(1000L),
            directFallbackSong = fallbackSong,
        )
    }

    fun clearCompletedCalls() {
        searches.clearCompleted()
        streams.clearCompleted()
    }

    fun trimMemory() {
        searches.clearCompleted()
        streams.clearCompleted()
    }

    fun release() {
        searches.clear()
        streams.clear()
        cooldownUntilMs.set(Long.MIN_VALUE)
        callsScope.cancel()
    }

    companion object {
        /**
         * Process-wide shared client so Qobuz playback, playlist link import,
         * Qobuz Library browsing, and Favorites sync share one single [apiMutex]
         * pacer and [cooldownUntilMs] safety window.
         */
        val shared: QobuzClient by lazy { QobuzClient() }

        private const val TAG = "BitChord"
        private const val API_BASE = "https://www.qobuz.com/api.json/0.2"
        private const val PLAY_ORIGIN = "https://play.qobuz.com"
        private const val SEARCH_TTL_MS = 5L * 60L * 1000L
        /** Kept well below Qobuz Akamai CDN signed-URL expiry (~5–15 min). */
        private const val STREAM_TTL_MS = 2L * 60L * 1000L
        internal const val DEFAULT_FILE_URL_SPACING_MS = 1_200L
        internal const val DEFAULT_API_SPACING_MS = 350L
        internal const val DEFAULT_429_COOLDOWN_MS = 60_000L
        internal const val FORBIDDEN_COOLDOWN_MS = 10L * 60L * 1000L
        private const val RATE_LIMIT_MIN_COOLDOWN_MS = 5_000L
        private const val RATE_LIMIT_MAX_COOLDOWN_MS = 15L * 60L * 1000L
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        /** Headers matching the web-player API requests for Akamai CDN stream/download fetches. */
        fun cdnHeaders(): Map<String, String> = mapOf(
            "User-Agent" to USER_AGENT,
            "Origin" to PLAY_ORIGIN,
            "Referer" to "$PLAY_ORIGIN/",
        )

        private val errorJson = Json { ignoreUnknownKeys = true; isLenient = true }

        /**
         * Sanitizes tokens captured from WebView/JS or pasted manually: strips
         * whitespace and surrounding/escaped JSON quotes, and rejects empty or
         * placeholder values (`"null"`, `"undefined"`).
         */
        internal fun normalizeAuthToken(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            var cleaned = raw.trim()
            repeat(2) {
                cleaned = cleaned
                    .replace("\\\"", "\"")
                    .removeSurrounding("\"")
                    .removeSurrounding("'")
                    .trim()
            }
            if (cleaned.isEmpty()) return null
            if (cleaned.equals("null", ignoreCase = true) || cleaned.equals("undefined", ignoreCase = true)) {
                return null
            }
            return cleaned
        }

        internal fun parseApiErrorMessage(body: String): String? {
            if (body.isBlank()) return null
            return runCatching {
                val obj = errorJson.parseToJsonElement(body) as? kotlinx.serialization.json.JsonObject
                val msg = (obj?.get("message") as? kotlinx.serialization.json.JsonPrimitive)?.content
                msg?.trim()?.takeIf { it.isNotEmpty() }
            }.getOrNull()
        }

        internal fun isPlaylistAccessDenied(apiMessage: String?): Boolean {
            val lower = apiMessage.orEmpty().lowercase(Locale.ROOT)
            return lower.contains("private") ||
                lower.contains("not found") ||
                lower.contains("permission") ||
                lower.contains("playlist")
        }

        internal fun isGeoBlockedResponse(code: Int, body: String, apiMessage: String?): Boolean {
            if (code == 451) return true
            val combined = "${apiMessage.orEmpty()} $body".lowercase(Locale.ROOT)
            return combined.contains("not available in your country") ||
                combined.contains("unavailable in your country") ||
                combined.contains("not yet available in your country") ||
                combined.contains("not available in your region") ||
                combined.contains("country not supported") ||
                combined.contains("geo-block") ||
                combined.contains("geoblock")
        }
    }
}
