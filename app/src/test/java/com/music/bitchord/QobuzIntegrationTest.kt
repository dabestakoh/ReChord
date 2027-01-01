package com.music.bitchord

import com.music.bitchord.auth.QobuzAccountState
import com.music.bitchord.auth.QobuzAuth
import com.music.bitchord.auth.isQobuzGeoBlockedUrl
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.sources.MusicSource
import com.music.bitchord.data.sources.QobuzSource
import com.music.bitchord.data.sources.QobuzSource.Companion.toStreamFormat
import com.music.bitchord.data.sources.SourceConfig
import com.music.bitchord.data.sources.SourceHealth
import com.music.bitchord.data.sources.SourceKind
import com.music.bitchord.data.sources.SourceRegistry
import com.music.bitchord.data.sources.SourceResolver
import com.music.bitchord.data.sources.SourceStream
import com.music.bitchord.data.sources.StreamFormat
import com.music.bitchord.data.sources.StreamRequest
import com.music.bitchord.data.sources.TrackMatcher
import com.music.bitchord.data.sources.qobuz.QobuzAlbum
import com.music.bitchord.data.sources.qobuz.QobuzAppCredentials
import com.music.bitchord.data.sources.qobuz.QobuzArtist
import com.music.bitchord.data.sources.qobuz.QobuzAuthException
import com.music.bitchord.data.sources.qobuz.QobuzBundleExtractor
import com.music.bitchord.data.sources.qobuz.QobuzClient
import com.music.bitchord.data.sources.qobuz.QobuzFileUrlResponse
import com.music.bitchord.data.sources.qobuz.QobuzGeoBlockedException
import com.music.bitchord.data.sources.qobuz.QobuzQualityTier
import com.music.bitchord.data.sources.qobuz.QobuzRateLimitException
import com.music.bitchord.data.sources.qobuz.QobuzRestriction
import com.music.bitchord.data.sources.qobuz.QobuzTrack
import com.music.bitchord.download.Downloads
import com.music.bitchord.download.batchWorkersFor
import com.music.bitchord.playback.cache.AudioCache
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class QobuzIntegrationTest {

    @Test
    fun `bundle parser extracts app_id and decodes timezone secret`() {
        val expectedSecret = "0123456789abcdef0123456789abcdef"
        val encoded = Base64.getEncoder().encodeToString(expectedSecret.toByteArray(Charsets.UTF_8))
        val padding44 = "A".repeat(44)
        val combined = encoded + padding44
        val seed = combined.substring(0, 12)
        val info = combined.substring(12, 28)
        val extras = combined.substring(28)

        val bundleJs = """
            var x={production:{api:{appId:"950096963",appSecret:""}}};
            d.initialSeed("$seed",window.utimezone.berlin);
            {name:"Europe/Berlin",info:"$info",extras:"$extras"}
        """.trimIndent()

        val parsed = QobuzBundleExtractor.parseBundle(bundleJs)
        assertNotNull(parsed)
        assertEquals("950096963", parsed!!.first)
        assertEquals(listOf(expectedSecret), parsed.second)
    }

    @Test
    fun `request_sig computes deterministic lowercase MD5`() {
        val sig = QobuzBundleExtractor.signGetFileUrl(
            trackId = "5966783",
            formatId = 27,
            requestTs = "1700000000",
            appSecret = "secret123",
        )
        assertEquals(32, sig.length)
        assertEquals(
            QobuzBundleExtractor.md5Hex("trackgetFileUrlformat_id27intentstreamtrack_id59667831700000000secret123"),
            sig,
        )
    }

    @Test
    fun `geo-blocked URL detection flags unavailable redirects`() {
        assertTrue(isQobuzGeoBlockedUrl("https://www.qobuz.com/us-en/unavailable"))
        assertTrue(isQobuzGeoBlockedUrl("https://play.qobuz.com/country-not-supported"))
        assertFalse(isQobuzGeoBlockedUrl("https://play.qobuz.com/login"))
        assertFalse(isQobuzGeoBlockedUrl("https://play.qobuz.com/featured"))
    }

    @Test
    fun `bundle script regex matches alternate script attributes and quotes`() {
        assertEquals(
            "/resources/7.1.0-b012/bundle.js",
            QobuzBundleExtractor.findBundleScriptPath("""<script src="/resources/7.1.0-b012/bundle.js"></script>"""),
        )
        assertEquals(
            "/resources/8.0.0-abc/bundle.js",
            QobuzBundleExtractor.findBundleScriptPath("""<script type="text/javascript" defer src='/resources/8.0.0-abc/bundle.js'></script>"""),
        )
    }

    @Test
    fun `verifySecret status check accepts only 200, 401, and 402`() {
        assertTrue(QobuzBundleExtractor.isAcceptedVerifyStatus(200))
        assertTrue(QobuzBundleExtractor.isAcceptedVerifyStatus(401))
        assertTrue(QobuzBundleExtractor.isAcceptedVerifyStatus(402))
        assertFalse(QobuzBundleExtractor.isAcceptedVerifyStatus(400))
        assertFalse(QobuzBundleExtractor.isAcceptedVerifyStatus(403))
        assertFalse(QobuzBundleExtractor.isAcceptedVerifyStatus(429))
        assertFalse(QobuzBundleExtractor.isAcceptedVerifyStatus(451))
        assertFalse(QobuzBundleExtractor.isAcceptedVerifyStatus(500))
        assertFalse(QobuzBundleExtractor.isAcceptedVerifyStatus(503))
    }

    @Test
    fun `API error classifier detects geo-blocks without false positives`() {
        val wrongPwdBody = """{"status":"error","code":401,"message":"Invalid username or password"}"""
        val msg = com.music.bitchord.data.sources.qobuz.QobuzClient.parseApiErrorMessage(wrongPwdBody)
        assertEquals("Invalid username or password", msg)
        assertFalse(com.music.bitchord.data.sources.qobuz.QobuzClient.isGeoBlockedResponse(401, wrongPwdBody, msg))

        val bad400 = """{"status":"error","code":400,"message":"Invalid password"}"""
        val bad400Msg = com.music.bitchord.data.sources.qobuz.QobuzClient.parseApiErrorMessage(bad400)
        assertFalse(com.music.bitchord.data.sources.qobuz.QobuzClient.isGeoBlockedResponse(400, bad400, bad400Msg))

        val generic403 = """{"status":"error","code":403,"message":"Forbidden"}"""
        val generic403Msg = com.music.bitchord.data.sources.qobuz.QobuzClient.parseApiErrorMessage(generic403)
        assertFalse(com.music.bitchord.data.sources.qobuz.QobuzClient.isGeoBlockedResponse(403, generic403, generic403Msg))

        val geo403 = """{"status":"error","code":403,"message":"Qobuz is not available in your country."}"""
        val geo403Msg = com.music.bitchord.data.sources.qobuz.QobuzClient.parseApiErrorMessage(geo403)
        assertTrue(com.music.bitchord.data.sources.qobuz.QobuzClient.isGeoBlockedResponse(403, geo403, geo403Msg))
        assertTrue(com.music.bitchord.data.sources.qobuz.QobuzClient.isGeoBlockedResponse(451, "", null))
    }

    @Test
    fun `normalizeAuthToken strips quotes and rejects placeholders`() {
        val normalize = com.music.bitchord.data.sources.qobuz.QobuzClient::normalizeAuthToken
        assertEquals("abc123token", normalize("abc123token"))
        assertEquals("abc123token", normalize("  \"abc123token\"  "))
        assertEquals("abc123token", normalize("\"\\\"abc123token\\\"\""))
        assertEquals("abc123token", normalize("'abc123token'"))
        assertEquals(null, normalize(null))
        assertEquals(null, normalize(""))
        assertEquals(null, normalize("   "))
        assertEquals(null, normalize("null"))
        assertEquals(null, normalize("\"null\""))
        assertEquals(null, normalize("undefined"))
    }

    @Test
    fun `QobuzTrack merges title and version without duplicating`() {
        val remaster = QobuzTrack(
            id = 1L,
            title = "Take on Me",
            version = "2015 Remaster",
            performer = QobuzArtist("a-ha"),
            album = QobuzAlbum("Hunting High and Low", artist = QobuzArtist("Various Artists")),
        )
        assertEquals("Take on Me (2015 Remaster)", remaster.fullTitle)
        assertEquals("a-ha", remaster.bestArtist)

        val alreadyIncluded = QobuzTrack(
            id = 2L,
            title = "Take on Me (Live)",
            version = "Live",
        )
        assertEquals("Take on Me (Live)", alreadyIncluded.fullTitle)
    }

    @Test
    fun `QobuzFileUrlResponse converts sampling rate kHz to Hz and rejects previews`() {
        val hiRes = QobuzFileUrlResponse(
            trackId = 10L,
            duration = 225,
            url = "https://streaming-qobuz-std.akamaized.net/file.flac",
            formatId = 27,
            mimeType = "audio/flac",
            samplingRateKhz = 192.0,
            bitDepth = 24,
            sample = false,
        )
        val format = hiRes.toStreamFormat()
        assertEquals("flac", format.codec)
        assertEquals(24, format.bitDepth)
        assertEquals(192_000, format.sampleRateHz)
        assertEquals(true, format.isLossless)
        assertFalse(hiRes.isPreviewOrRestricted)

        val preview = hiRes.copy(sample = true)
        assertTrue(preview.isPreviewOrRestricted)

        val restricted = hiRes.copy(restrictions = listOf(QobuzRestriction("TrackRestrictedByRightHolders")))
        assertTrue(restricted.isPreviewOrRestricted)
    }

    @Test
    fun `quality tier fallback ladder steps down at most once to CD lossless`() {
        assertEquals(
            listOf(QobuzQualityTier.HI_RES_192, QobuzQualityTier.CD_LOSSLESS),
            QobuzQualityTier.fallbackLadder(QobuzQualityTier.HI_RES_192),
        )
        assertEquals(
            listOf(QobuzQualityTier.HI_RES_96, QobuzQualityTier.CD_LOSSLESS),
            QobuzQualityTier.fallbackLadder(QobuzQualityTier.HI_RES_96),
        )
        assertEquals(
            listOf(QobuzQualityTier.CD_LOSSLESS),
            QobuzQualityTier.fallbackLadder(QobuzQualityTier.CD_LOSSLESS),
        )
        assertEquals(
            listOf(QobuzQualityTier.MP3_320),
            QobuzQualityTier.fallbackLadder(QobuzQualityTier.MP3_320),
        )
    }

    @Test
    fun `Qobuz ranks ahead of addons and wins even when an addon answers faster`() = runBlocking {
        assertTrue(SourceKind.QOBUZ.rank < SourceKind.ADDON.rank)

        val target = TrackMatcher.Target(title = "Dreams", artist = "Fleetwood Mac", durationSec = 257)
        val qobuz = FakeSource(
            configId = "qobuz-1",
            kind = SourceKind.QOBUZ,
            delayMs = 150L,
            stream = SourceStream(
                url = "https://streaming-qobuz-std.akamaized.net/dreams.flac",
                format = StreamFormat(codec = "flac", bitDepth = 24, sampleRateHz = 96_000),
                durationSec = 257,
            ),
        )
        val fastAddon = FakeSource(
            configId = "addon-1",
            kind = SourceKind.ADDON,
            delayMs = 10L,
            stream = SourceStream(
                url = "https://addon.example/dreams.flac",
                format = StreamFormat(codec = "flac", bitDepth = 16, sampleRateHz = 44_100),
                durationSec = 257,
            ),
        )

        val winner = SourceResolver.bestAcross(
            sources = listOf(qobuz, fastAddon),
            target = target,
            request = StreamRequest.Lossless,
            waitForAll = false,
            strictLength = true,
            requireSharedArtist = true,
        )
        assertNotNull(winner)
        assertEquals(SourceKind.QOBUZ, winner!!.first.kind)
        assertEquals(96_000, winner.second.format.sampleRateHz)
    }

    @Test
    fun `held addon answer wins immediately when Qobuz has no match`() = runBlocking {
        val target = TrackMatcher.Target(title = "Rare Track", artist = "Indie Artist", durationSec = 200)
        val qobuzMiss = FakeSource(
            configId = "qobuz-1",
            kind = SourceKind.QOBUZ,
            delayMs = 80L,
            stream = null,
        )
        val fastAddon = FakeSource(
            configId = "addon-1",
            kind = SourceKind.ADDON,
            delayMs = 10L,
            stream = SourceStream(
                url = "https://addon.example/rare.flac",
                format = StreamFormat(codec = "flac", bitDepth = 16, sampleRateHz = 44_100),
                durationSec = 200,
            ),
        )

        val winner = SourceResolver.bestAcross(
            sources = listOf(qobuzMiss, fastAddon),
            target = target,
            request = StreamRequest.Lossless,
            waitForAll = false,
            strictLength = true,
            requireSharedArtist = true,
        )
        assertNotNull(winner)
        assertEquals(SourceKind.ADDON, winner!!.first.kind)
    }

    @Test
    fun `waitForAll fast-exits when Qobuz returns lossless without waiting for slow addon`() = runBlocking {
        val previousAtmos = AppSettings.dolbyAtmos.value
        AppSettings.dolbyAtmos.value = false
        try {
            val target = TrackMatcher.Target(title = "Dreams", artist = "Fleetwood Mac", durationSec = 257)
            val qobuz = FakeSource(
                configId = "qobuz-1",
                kind = SourceKind.QOBUZ,
                delayMs = 40L,
                stream = SourceStream(
                    url = "https://streaming-qobuz-std.akamaized.net/dreams.flac",
                    format = StreamFormat(codec = "flac", bitDepth = 24, sampleRateHz = 96_000),
                    durationSec = 257,
                ),
            )
            val slowAddon = FakeSource(
                configId = "addon-slow",
                kind = SourceKind.ADDON,
                delayMs = 60_000L,
                stream = SourceStream(
                    url = "https://addon.example/dreams.flac",
                    format = StreamFormat(codec = "flac", bitDepth = 16, sampleRateHz = 44_100),
                    durationSec = 257,
                ),
            )

            val winner = SourceResolver.bestAcross(
                sources = listOf(qobuz, slowAddon),
                target = target,
                request = StreamRequest.Lossless,
                waitForAll = true,
                strictLength = true,
                requireSharedArtist = true,
            )

            assertNotNull(winner)
            assertEquals(SourceKind.QOBUZ, winner!!.first.kind)
            assertFalse("Slow addon should be cancelled instead of waited on", slowAddon.completed.get())
        } finally {
            AppSettings.dolbyAtmos.value = previousAtmos
        }
    }

    @Test
    fun `QobuzTrack toSong uses LOSSLESS tag so Hi-Res ranks ahead of CD and preserves explicit and isrc`() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val cd = json.decodeFromString(
            QobuzTrack.serializer(),
            """{"id":1,"title":"Dreams","duration":257,"parental_warning":false,"isrc":"USRH10400001","maximum_bit_depth":16,"maximum_sampling_rate":44.1,"performer":{"name":"Fleetwood Mac"}}""",
        )
        val hiRes = json.decodeFromString(
            QobuzTrack.serializer(),
            """{"id":2,"title":"Dreams","duration":257,"parental_warning":true,"isrc":"USRH10400002","hires":true,"maximum_bit_depth":24,"maximum_sampling_rate":96.0,"performer":{"name":"Fleetwood Mac"}}""",
        )

        assertEquals(false, cd.parentalWarning)
        assertEquals("USRH10400001", cd.isrc)
        assertEquals(true, hiRes.parentalWarning)
        assertEquals("USRH10400002", hiRes.isrc)

        val cdSong = with(QobuzSource) { cd.toSong("qobuz-1") }
        val hiResSong = with(QobuzSource) { hiRes.toSong("qobuz-1") }

        assertEquals(com.music.bitchord.data.sources.ModuleSource.LOSSLESS, cdSong.sourceQuality)
        assertEquals(com.music.bitchord.data.sources.ModuleSource.LOSSLESS, hiResSong.sourceQuality)
        assertFalse(cdSong.sourceHiRes)
        assertTrue(hiResSong.sourceHiRes)
        assertEquals(false, cdSong.isExplicit)
        assertEquals(true, hiResSong.isExplicit)

        val target = TrackMatcher.Target(title = "Dreams", artist = "Fleetwood Mac", durationSec = 257)
        val ordered = SourceResolver.preferred(listOf(cdSong, hiResSong), target, wantsLossless = true)
        assertEquals(hiResSong.videoId, ordered.first().videoId)
    }

    @Test
    fun `AudioCache gates Origin QOBUZ on qobuzEnabled flag`() {
        assertTrue(
            AudioCache.isAllowedCachedOrigin(
                origin = AudioCache.Origin.QOBUZ,
                jioSaavnEnabled = false,
                allowOther = false,
                qobuzEnabled = true,
            ),
        )
        assertFalse(
            AudioCache.isAllowedCachedOrigin(
                origin = AudioCache.Origin.QOBUZ,
                jioSaavnEnabled = true,
                allowOther = true,
                qobuzEnabled = false,
            ),
        )
    }

    @Test
    fun `verifySession classifies 5xx and 403 as IOException, 401 as AuthException, sends token in header only, and propagates geo-block`() =
        runBlocking {
            var capturedUrl: String? = null
            var capturedTokenHeader: String? = null
            var capturedAppIdHeader: String? = null
            fun clientReturning(code: Int, body: String): QobuzClient {
                val http = OkHttpClient.Builder()
                    .addInterceptor { chain ->
                        val req = chain.request()
                        capturedUrl = req.url.toString()
                        capturedTokenHeader = req.header("X-User-Auth-Token")
                        capturedAppIdHeader = req.header("X-App-Id")
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(code)
                            .message("stub")
                            .body(body.toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    .build()
                return QobuzClient(
                    httpClient = http,
                    appCredentialsProvider = { QobuzAppCredentials("950096963", "0123456789abcdef0123456789abcdef") },
                    saveAppCredentials = {},
                )
            }

            val token = "valid_qobuz_token_1234567890"
            val outageClient = clientReturning(503, """{"message":"Service temporarily unavailable"}""")
            try {
                outageClient.verifySession(userAuthToken = token, customAppId = "950096963")
                fail("Expected IOException for HTTP 503")
            } catch (_: IOException) {
                // Expected transient outage classification
            } finally {
                outageClient.release()
            }
            assertFalse("Token must not appear in URL query", capturedUrl.orEmpty().contains(token))
            assertFalse("App ID must not appear in URL query", capturedUrl.orEmpty().contains("app_id="))
            assertEquals(token, capturedTokenHeader)
            assertEquals("950096963", capturedAppIdHeader)

            val blockedClient = clientReturning(403, """{"message":"Forbidden"}""")
            try {
                blockedClient.verifySession(userAuthToken = token, customAppId = "950096963")
                fail("Expected IOException for HTTP 403 (WAF/block must not trigger session expired)")
            } catch (e: IOException) {
                assertFalse("HTTP 403 must not throw QobuzAuthException", e is QobuzAuthException)
                assertEquals("Temporarily blocked by Qobuz — try again later", e.message)
            } finally {
                blockedClient.release()
            }

            val rejectedClient = clientReturning(401, """{"message":"User authentication is required (Root=1-6b3179bd-3a1d)"}""")
            try {
                rejectedClient.verifySession(userAuthToken = token, customAppId = "950096963")
                fail("Expected QobuzAuthException for HTTP 401")
            } catch (e: QobuzAuthException) {
                assertEquals("Session expired — sign in again", e.message)
            } finally {
                rejectedClient.release()
            }

            val geoClient = QobuzClient(
                httpClient = OkHttpClient(),
                appCredentialsProvider = { null },
                saveAppCredentials = {},
                bundleExtractor = { throw QobuzGeoBlockedException("Blocked in region") },
            )
            try {
                geoClient.verifySession(userAuthToken = token)
                fail("Expected QobuzGeoBlockedException to propagate from bundleExtractor")
            } catch (_: QobuzGeoBlockedException) {
                // Expected geo-block propagation
            } finally {
                geoClient.release()
            }
        }

    private class FakeSource(
        override val configId: String,
        override val kind: SourceKind,
        private val delayMs: Long,
        private val stream: SourceStream?,
    ) : MusicSource {
        val completed = AtomicBoolean(false)
        val searchCalls = AtomicInteger(0)
        val streamCalls = AtomicInteger(0)
        override val displayName: String = kind.label
        override suspend fun health(): SourceHealth = SourceHealth.Ok()

        override suspend fun search(
            query: String,
            limit: Int,
            waitForAll: Boolean,
            request: StreamRequest?,
        ): List<Song> {
            searchCalls.incrementAndGet()
            delay(delayMs)
            completed.set(true)
            if (stream == null) return emptyList()
            val dur = stream.durationSec ?: 200
            return listOf(
                Song(
                    videoId = SourceRegistry.trackKey(configId, "track-1"),
                    title = if (query.contains("Rare", ignoreCase = true)) "Rare Track" else "Dreams",
                    artist = if (query.contains("Rare", ignoreCase = true)) "Indie Artist" else "Fleetwood Mac",
                    thumbnailUrl = "",
                    durationText = "${dur / 60}:${"%02d".format(dur % 60)}",
                    fromAutoplay = false,
                ),
            )
        }

        override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? {
            streamCalls.incrementAndGet()
            return stream
        }
    }

    @Test
    fun `HTTP 429 Retry-After triggers cooldown and suppresses subsequent calls until elapsed`() = runBlocking {
        var nowMs = 10_000L
        val calls = AtomicInteger(0)
        var status = 429
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                calls.incrementAndGet()
                val builder = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(status)
                    .message("stub")
                if (status == 429) {
                    builder.header("Retry-After", "120")
                        .body("""{"message":"Too many requests"}""".toResponseBody("application/json".toMediaType()))
                } else {
                    builder.body("""{"tracks":{"items":[]}}""".toResponseBody("application/json".toMediaType()))
                }
                builder.build()
            }
            .build()
        val client = QobuzClient(
            httpClient = http,
            tokenProvider = { "valid_qobuz_token_1234567890" },
            appCredentialsProvider = { QobuzAppCredentials("950096963", "0123456789abcdef0123456789abcdef") },
            saveAppCredentials = {},
            monotonicNowMs = { nowMs },
            sleepMs = { nowMs += it },
        )
        try {
            try {
                client.searchTracks("Dreams")
                fail("Expected QobuzRateLimitException on HTTP 429")
            } catch (_: QobuzRateLimitException) {
                // Expected
            }
            assertEquals(1, calls.get())
            assertTrue(client.isInCooldown())

            nowMs += 60_000L
            try {
                client.searchTracks("Other Song")
                fail("Expected fast-fail QobuzRateLimitException during cooldown")
            } catch (_: QobuzRateLimitException) {
                // Expected
            }
            assertEquals("No HTTP requests may fire during cooldown", 1, calls.get())

            nowMs += 61_000L
            status = 200
            val results = client.searchTracks("Other Song")
            assertTrue(results.isEmpty())
            assertEquals(2, calls.get())
            assertFalse(client.isInCooldown())
        } finally {
            client.release()
        }
    }

    @Test
    fun `HTTP 403 trips 10 minute circuit breaker and trimMemory preserves cooldown`() = runBlocking {
        var nowMs = 5_000L
        val calls = AtomicInteger(0)
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                calls.incrementAndGet()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(403)
                    .message("Forbidden")
                    .body("""{"message":"Forbidden"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val client = QobuzClient(
            httpClient = http,
            tokenProvider = { "valid_qobuz_token_1234567890" },
            appCredentialsProvider = { QobuzAppCredentials("950096963", "0123456789abcdef0123456789abcdef") },
            saveAppCredentials = {},
            monotonicNowMs = { nowMs },
            sleepMs = { nowMs += it },
        )
        try {
            try {
                client.searchTracks("Dreams")
                fail("Expected QobuzRateLimitException on HTTP 403")
            } catch (_: QobuzRateLimitException) {
                // Expected
            }
            assertEquals(1, calls.get())
            assertTrue(client.isInCooldown())

            client.trimMemory()
            assertTrue("trimMemory must not clear cooldown", client.isInCooldown())

            nowMs += 9L * 60L * 1000L
            try {
                client.getTrackFileUrl("101", QobuzQualityTier.CD_LOSSLESS)
                fail("Expected QobuzRateLimitException during 10-minute 403 cooldown")
            } catch (_: QobuzRateLimitException) {
                // Expected
            }
            assertEquals(1, calls.get())
        } finally {
            client.release()
        }
    }

    @Test
    fun `concurrent getTrackFileUrl calls are serialized and paced by at least 1200ms`() = runBlocking {
        var nowMs = 1_000L
        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)
        val sleeps = CopyOnWriteArrayList<Long>()
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val active = inFlight.incrementAndGet()
                maxInFlight.accumulateAndGet(active, ::maxOf)
                try {
                    Thread.sleep(25)
                    val trackId = chain.request().url.queryParameter("track_id") ?: "0"
                    val body = """{"track_id":$trackId,"duration":200,"url":"https://streaming-qobuz-std.akamaized.net/$trackId.flac","format_id":6,"mime_type":"audio/flac","sampling_rate":44.1,"bit_depth":16,"sample":false}"""
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                } finally {
                    inFlight.decrementAndGet()
                }
            }
            .build()
        val client = QobuzClient(
            httpClient = http,
            tokenProvider = { "valid_qobuz_token_1234567890" },
            appCredentialsProvider = { QobuzAppCredentials("950096963", "0123456789abcdef0123456789abcdef") },
            saveAppCredentials = {},
            monotonicNowMs = { nowMs },
            sleepMs = { ms ->
                sleeps += ms
                nowMs += ms
            },
        )
        try {
            coroutineScope {
                listOf(
                    async { client.getTrackFileUrl("101", QobuzQualityTier.CD_LOSSLESS) },
                    async { client.getTrackFileUrl("102", QobuzQualityTier.CD_LOSSLESS) },
                ).awaitAll()
            }
            assertEquals("Only 1 Qobuz API call may be in flight at once", 1, maxInFlight.get())
            assertTrue("Expected pacing sleep >= 1200ms, got $sleeps", sleeps.any { it >= 1_200L })
        } finally {
            client.release()
        }
    }

    @Test
    fun `preview-only track stops after at most 2 getFileUrl attempts (27 to 6)`() = runBlocking {
        var nowMs = 1_000L
        val requestedFormats = CopyOnWriteArrayList<String?>()
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                requestedFormats += chain.request().url.queryParameter("format_id")
                val fmt = chain.request().url.queryParameter("format_id") ?: "27"
                val body = """{"track_id":555,"duration":30,"url":"https://streaming-qobuz-std.akamaized.net/sample.flac","format_id":$fmt,"mime_type":"audio/flac","sample":true}"""
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val client = QobuzClient(
            httpClient = http,
            tokenProvider = { "valid_qobuz_token_1234567890" },
            appCredentialsProvider = { QobuzAppCredentials("950096963", "0123456789abcdef0123456789abcdef") },
            saveAppCredentials = {},
            monotonicNowMs = { nowMs },
            sleepMs = { nowMs += it },
        )
        try {
            val result = client.getTrackFileUrl("555", QobuzQualityTier.HI_RES_192)
            assertNull(result)
            assertEquals(listOf("27", "6"), requestedFormats)
        } finally {
            client.release()
        }
    }

    @Test
    fun `QobuzBundleExtractor verifySecret omits X-User-Auth-Token and sends web player headers`() = runBlocking {
        val expectedSecret = "0123456789abcdef0123456789abcdef"
        val encoded = Base64.getEncoder().encodeToString(expectedSecret.toByteArray(Charsets.UTF_8))
        val combined = encoded + "A".repeat(44)
        val seed = combined.substring(0, 12)
        val info = combined.substring(12, 28)
        val extras = combined.substring(28)
        val loginHtml = """<script src="/resources/7.1.0-b012/bundle.js"></script>"""
        val bundleJs = """
            var x={production:{api:{appId:"950096963",appSecret:""}}};
            d.initialSeed("$seed",window.utimezone.berlin);
            {name:"Europe/Berlin",info:"$info",extras:"$extras"}
        """.trimIndent()

        var verifyTokenHeader: String? = "UNSET"
        var verifyAppIdHeader: String? = null
        var verifyOriginHeader: String? = null
        var verifyRefererHeader: String? = null
        var verifyAcceptHeader: String? = null
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                when {
                    path.endsWith("/login") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body(loginHtml.toResponseBody("text/html".toMediaType()))
                        .build()
                    path.endsWith("/bundle.js") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body(bundleJs.toResponseBody("application/javascript".toMediaType()))
                        .build()
                    path.endsWith("/track/getFileUrl") -> {
                        verifyTokenHeader = req.header("X-User-Auth-Token")
                        verifyAppIdHeader = req.header("X-App-Id")
                        verifyOriginHeader = req.header("Origin")
                        verifyRefererHeader = req.header("Referer")
                        verifyAcceptHeader = req.header("Accept")
                        Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(401).message("Unauthorized")
                            .body("""{"message":"User authentication required"}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    else -> error("Unexpected URL: ${req.url}")
                }
            }
            .build()

        val creds = QobuzBundleExtractor.extract(http, userAuthToken = "do-not-send-token")
        assertEquals("950096963", creds.appId)
        assertEquals(expectedSecret, creds.appSecret)
        assertNull("verifySecret must omit X-User-Auth-Token", verifyTokenHeader)
        assertEquals("950096963", verifyAppIdHeader)
        assertEquals("https://play.qobuz.com", verifyOriginHeader)
        assertEquals("https://play.qobuz.com/", verifyRefererHeader)
        assertEquals("application/json", verifyAcceptHeader)
    }

    @Test
    fun `API requests and QobuzSource streams carry matching web player headers`() = runBlocking {
        var capturedOrigin: String? = null
        var capturedReferer: String? = null
        var capturedAccept: String? = null
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                capturedOrigin = req.header("Origin")
                capturedReferer = req.header("Referer")
                capturedAccept = req.header("Accept")
                val body = """{"track_id":42,"duration":210,"url":"https://streaming-qobuz-std.akamaized.net/42.flac","format_id":27,"mime_type":"audio/flac","sampling_rate":96.0,"bit_depth":24,"sample":false}"""
                Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val client = QobuzClient(
            httpClient = http,
            tokenProvider = { "valid_qobuz_token_1234567890" },
            appCredentialsProvider = { QobuzAppCredentials("950096963", "0123456789abcdef0123456789abcdef") },
            saveAppCredentials = {},
        )
        val source = QobuzSource(
            config = SourceConfig(id = "qobuz", kind = SourceKind.QOBUZ, enabled = true),
            client = client,
            tokenProvider = { "valid_qobuz_token_1234567890" },
        )
        val previousState = QobuzAuth.state.value
        QobuzAuth.setTestState(QobuzAccountState(isSignedIn = true))
        try {
            val stream = source.stream("42", StreamRequest.Lossless)
            assertNotNull(stream)
            assertEquals("https://play.qobuz.com", capturedOrigin)
            assertEquals("https://play.qobuz.com/", capturedReferer)
            assertEquals("application/json", capturedAccept)
            assertEquals(QobuzClient.cdnHeaders(), stream!!.headers)
        } finally {
            QobuzAuth.setTestState(previousState)
            source.release()
        }
    }

    @Test
    fun `Qobuz disables speculative queue prefetching`() {
        assertFalse(SourceKind.QOBUZ.worthPrefetching)
    }

    @Test
    fun `Qobuz runs sequentially before addons and never calls addons on a lossless hit`() = runBlocking {
        val previousAtmos = AppSettings.dolbyAtmos.value
        AppSettings.dolbyAtmos.value = false
        try {
            val target = TrackMatcher.Target(title = "Dreams", artist = "Fleetwood Mac", durationSec = 257)
            val qobuzHit = FakeSource(
                configId = "qobuz-1",
                kind = SourceKind.QOBUZ,
                delayMs = 10L,
                stream = SourceStream(
                    url = "https://streaming-qobuz-std.akamaized.net/dreams.flac",
                    format = StreamFormat(codec = "flac", bitDepth = 24, sampleRateHz = 96_000),
                    durationSec = 257,
                ),
            )
            val addon = FakeSource(
                configId = "addon-1",
                kind = SourceKind.ADDON,
                delayMs = 1L,
                stream = SourceStream(
                    url = "https://addon.example/dreams.flac",
                    format = StreamFormat(codec = "flac", bitDepth = 16, sampleRateHz = 44_100),
                    durationSec = 257,
                ),
            )

            val hit = SourceResolver.bestAcross(
                sources = listOf(qobuzHit, addon),
                target = target,
                request = StreamRequest.Lossless,
                waitForAll = false,
                strictLength = true,
                requireSharedArtist = true,
            )
            assertNotNull(hit)
            assertEquals(SourceKind.QOBUZ, hit!!.first.kind)
            assertEquals(0, addon.searchCalls.get())
            assertEquals(0, addon.streamCalls.get())

            val qobuzMiss = FakeSource("qobuz-1", SourceKind.QOBUZ, delayMs = 5L, stream = null)
            val fallbackAddon = FakeSource(
                configId = "addon-2",
                kind = SourceKind.ADDON,
                delayMs = 1L,
                stream = SourceStream(
                    url = "https://addon.example/dreams.flac",
                    format = StreamFormat(codec = "flac", bitDepth = 16, sampleRateHz = 44_100),
                    durationSec = 257,
                ),
            )
            val fallback = SourceResolver.bestAcross(
                sources = listOf(qobuzMiss, fallbackAddon),
                target = target,
                request = StreamRequest.Lossless,
                waitForAll = false,
                strictLength = true,
                requireSharedArtist = true,
            )
            assertNotNull(fallback)
            assertEquals(SourceKind.ADDON, fallback!!.first.kind)
            assertEquals(1, fallbackAddon.searchCalls.get())
        } finally {
            AppSettings.dolbyAtmos.value = previousAtmos
        }
    }

    @Test
    fun `streamBest tries only 1 matching row for Qobuz while addons keep up to 3`() = runBlocking {
        class MultiRowSource(
            override val configId: String,
            override val kind: SourceKind,
        ) : MusicSource {
            val streamCalls = AtomicInteger(0)
            override val displayName: String = kind.label
            override suspend fun health(): SourceHealth = SourceHealth.Ok()
            override suspend fun search(
                query: String,
                limit: Int,
                waitForAll: Boolean,
                request: StreamRequest?,
            ): List<Song> = (1..3).map { i ->
                Song(
                    videoId = SourceRegistry.trackKey(configId, "row-$i"),
                    title = "Dreams",
                    artist = "Fleetwood Mac",
                    thumbnailUrl = "",
                    durationText = "4:17",
                    fromAutoplay = false,
                )
            }

            override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? {
                streamCalls.incrementAndGet()
                return null
            }
        }

        val target = TrackMatcher.Target(title = "Dreams", artist = "Fleetwood Mac", durationSec = 257)
        val qobuz = MultiRowSource("qobuz-1", SourceKind.QOBUZ)
        val addon = MultiRowSource("addon-1", SourceKind.ADDON)

        assertNull(
            SourceResolver.bestAcross(
                sources = listOf(qobuz),
                target = target,
                request = StreamRequest.Lossless,
                strictLength = true,
                requireSharedArtist = true,
            ),
        )
        assertNull(
            SourceResolver.bestAcross(
                sources = listOf(addon),
                target = target,
                request = StreamRequest.Lossless,
                strictLength = true,
                requireSharedArtist = true,
            ),
        )
        assertEquals(1, qobuz.streamCalls.get())
        assertEquals(3, addon.streamCalls.get())
    }

    @Test
    fun `batchWorkersFor drops to 1 when Qobuz is active for downloads`() {
        val qobuz = FakeSource("qobuz-1", SourceKind.QOBUZ, delayMs = 0L, stream = null)
        val addon = FakeSource("addon-1", SourceKind.ADDON, delayMs = 0L, stream = null)
        assertEquals(1, batchWorkersFor(listOf(qobuz, addon)))
        assertEquals(1, batchWorkersFor(listOf(qobuz)))
        assertEquals(Downloads.BATCH_WORKERS, batchWorkersFor(listOf(addon)))
        assertEquals(Downloads.BATCH_WORKERS, batchWorkersFor(emptyList()))
    }

    @Test
    fun `cancelled queued Qobuz request is dropped before hitting HTTP`() = runBlocking {
        var nowMs = 1_000L
        val requestedIds = CopyOnWriteArrayList<String?>()
        val firstEntered = java.util.concurrent.CountDownLatch(1)
        val releaseFirst = java.util.concurrent.CountDownLatch(1)
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val id = chain.request().url.queryParameter("track_id")
                requestedIds += id
                if (id == "201") {
                    firstEntered.countDown()
                    releaseFirst.await(5, java.util.concurrent.TimeUnit.SECONDS)
                }
                val body = """{"track_id":$id,"duration":200,"url":"https://streaming-qobuz-std.akamaized.net/$id.flac","format_id":6,"mime_type":"audio/flac","sampling_rate":44.1,"bit_depth":16,"sample":false}"""
                Response.Builder()
                    .request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val client = QobuzClient(
            httpClient = http,
            tokenProvider = { "valid_qobuz_token_1234567890" },
            appCredentialsProvider = { QobuzAppCredentials("950096963", "0123456789abcdef0123456789abcdef") },
            saveAppCredentials = {},
            monotonicNowMs = { nowMs },
            sleepMs = { nowMs += it },
        )
        try {
            coroutineScope {
                val first = async(kotlinx.coroutines.Dispatchers.IO) { client.getTrackFileUrl("201", QobuzQualityTier.CD_LOSSLESS) }
                assertTrue(firstEntered.await(5, java.util.concurrent.TimeUnit.SECONDS))
                val skipped = async(kotlinx.coroutines.Dispatchers.IO) { client.getTrackFileUrl("202", QobuzQualityTier.CD_LOSSLESS) }
                delay(30)
                skipped.cancel()
                delay(30)
                releaseFirst.countDown()
                assertNotNull(first.await())
                val stoppedOn = client.getTrackFileUrl("203", QobuzQualityTier.CD_LOSSLESS)
                assertNotNull(stoppedOn)
            }
            assertFalse("Skipped track 202 must not hit Qobuz", requestedIds.contains("202"))
            assertEquals(listOf("201", "203"), requestedIds)
        } finally {
            releaseFirst.countDown()
            client.release()
        }
    }

    @Test
    fun `QobuzSource still serves cached stream during cooldown`() = runBlocking {
        var nowMs = 1_000L
        val calls = AtomicInteger(0)
        var status = 200
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                calls.incrementAndGet()
                val req = chain.request()
                val body = when {
                    status == 403 -> """{"message":"Forbidden"}"""
                    req.url.encodedPath.endsWith("/track/getFileUrl") ->
                        """{"track_id":42,"duration":210,"url":"https://streaming-qobuz-std.akamaized.net/42.flac","format_id":27,"mime_type":"audio/flac","sampling_rate":96.0,"bit_depth":24,"sample":false}"""
                    else -> """{"tracks":{"items":[]}}"""
                }
                Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(status).message("stub")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val client = QobuzClient(
            httpClient = http,
            tokenProvider = { "valid_qobuz_token_1234567890" },
            appCredentialsProvider = { QobuzAppCredentials("950096963", "0123456789abcdef0123456789abcdef") },
            saveAppCredentials = {},
            monotonicNowMs = { nowMs },
            sleepMs = { nowMs += it },
        )
        val source = QobuzSource(
            config = SourceConfig(id = "qobuz", kind = SourceKind.QOBUZ, enabled = true),
            client = client,
            tokenProvider = { "valid_qobuz_token_1234567890" },
        )
        val previousState = QobuzAuth.state.value
        QobuzAuth.setTestState(QobuzAccountState(isSignedIn = true))
        try {
            assertNotNull(source.stream("42", StreamRequest.Lossless))
            status = 403
            assertTrue(source.search("Blocked", 10).isEmpty())
            assertTrue(client.isInCooldown())
            // Cached track 42 must still be served during cooldown with zero new HTTP calls.
            val callsBefore = calls.get()
            assertNotNull(source.stream("42", StreamRequest.Lossless))
            assertEquals(callsBefore, calls.get())
        } finally {
            QobuzAuth.setTestState(previousState)
            source.release()
        }
    }

    @Test
    fun `QobuzBundleExtractor stops on 429 and invokes rate-limit callback`() = runBlocking {
        val secret1 = "0123456789abcdef0123456789abcdef"
        val secret2 = "fedcba9876543210fedcba9876543210"
        fun pack(secret: String, tz: String, city: String): Pair<String, String> {
            val encoded = Base64.getEncoder().encodeToString(secret.toByteArray(Charsets.UTF_8)) + "A".repeat(44)
            val seed = encoded.substring(0, 12)
            val info = encoded.substring(12, 28)
            val extras = encoded.substring(28)
            return """d.initialSeed("$seed",window.utimezone.$tz);""" to
                """{name:"Europe/$city",info:"$info",extras:"$extras"}"""
        }
        val (s1, e1) = pack(secret1, "berlin", "Berlin")
        val (s2, e2) = pack(secret2, "paris", "Paris")
        val loginHtml = """<script src="/resources/7.1.0-b012/bundle.js"></script>"""
        val bundleJs = """var x={production:{api:{appId:"950096963",appSecret:""}}};$s1$s2$e1$e2"""

        val verifyCalls = AtomicInteger(0)
        val callbackCodes = CopyOnWriteArrayList<Int>()
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                when {
                    path.endsWith("/login") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body(loginHtml.toResponseBody("text/html".toMediaType()))
                        .build()
                    path.endsWith("/bundle.js") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body(bundleJs.toResponseBody("application/javascript".toMediaType()))
                        .build()
                    path.endsWith("/track/getFileUrl") -> {
                        verifyCalls.incrementAndGet()
                        Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(429).message("Too Many Requests")
                            .header("Retry-After", "90")
                            .body("""{"message":"Too many requests"}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    else -> error("Unexpected URL: ${req.url}")
                }
            }
            .build()

        try {
            QobuzBundleExtractor.extract(
                httpClient = http,
                onRateLimit = { code, _ -> callbackCodes += code },
            )
            fail("Expected QobuzRateLimitException on 429 during verifySecret")
        } catch (_: QobuzRateLimitException) {
            // Expected
        }
        assertEquals("Must stop immediately without probing second secret", 1, verifyCalls.get())
        assertEquals(listOf(429), callbackCodes)
    }

    @Test
    fun `isPlaylistAccessDenied skips private playlist messages without blocking account`() {
        assertTrue(com.music.bitchord.data.sources.qobuz.QobuzClient.isPlaylistAccessDenied("This playlist is private"))
        assertTrue(com.music.bitchord.data.sources.qobuz.QobuzClient.isPlaylistAccessDenied("Playlist not found"))
        assertFalse(com.music.bitchord.data.sources.qobuz.QobuzClient.isPlaylistAccessDenied("Forbidden"))
        assertFalse(com.music.bitchord.data.sources.qobuz.QobuzClient.isPlaylistAccessDenied(null))
    }

    @Test
    fun `bestAcross falls back to addon when Qobuz hangs past its own priority cap`() = runBlocking {
        val previousAtmos = AppSettings.dolbyAtmos.value
        AppSettings.dolbyAtmos.value = false
        try {
            val target = TrackMatcher.Target(title = "Dreams", artist = "Fleetwood Mac", durationSec = 257)
            val hangingQobuz = FakeSource(
                configId = "qobuz-hang",
                kind = SourceKind.QOBUZ,
                delayMs = 15_000L,
                stream = SourceStream(
                    url = "https://streaming-qobuz-std.akamaized.net/dreams.flac",
                    format = StreamFormat(codec = "flac", bitDepth = 24, sampleRateHz = 96_000),
                    durationSec = 257,
                ),
            )
            val addon = FakeSource(
                configId = "addon-1",
                kind = SourceKind.ADDON,
                delayMs = 10L,
                stream = SourceStream(
                    url = "https://addon.example/dreams.flac",
                    format = StreamFormat(codec = "flac", bitDepth = 16, sampleRateHz = 44_100),
                    durationSec = 257,
                ),
            )
            val winner = SourceResolver.bestAcross(
                sources = listOf(hangingQobuz, addon),
                target = target,
                request = StreamRequest.Lossless,
                waitForAll = false,
                strictLength = true,
                requireSharedArtist = true,
                timeoutMs = 5_000L,
            )
            assertNotNull("Addon must still answer when Qobuz hits its shorter cap", winner)
            assertEquals(SourceKind.ADDON, winner!!.first.kind)
        } finally {
            AppSettings.dolbyAtmos.value = previousAtmos
        }
    }

    @Test
    fun `QobuzSource health caches Ok for 10 min, clears on trimMemory, and never caches errors`() =
        runBlocking {
            var nowMs = 1_000_000L
            var calls = 0
            var nextCode = 200
            val okJson = """{"id":42,"display_name":"Listener","credential":{"label":"Studio","parameters":{"lossy_streaming":true,"lossless_streaming":true}}}"""
            val http = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    calls++
                    val body = if (nextCode == 200) okJson else """{"message":"Service unavailable"}"""
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(nextCode)
                        .message("stub")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
                .build()
            val client = QobuzClient(
                httpClient = http,
                appCredentialsProvider = { QobuzAppCredentials("950096963", "0123456789abcdef0123456789abcdef") },
                saveAppCredentials = {},
            )
            val source = com.music.bitchord.data.sources.QobuzSource(
                config = com.music.bitchord.data.sources.SourceConfig(id = "qobuz", kind = SourceKind.QOBUZ, enabled = true),
                client = client,
                clockMs = { nowMs },
                tokenProvider = { "valid_qobuz_token_1234567890" },
            )
            try {
                assertTrue(source.health() is SourceHealth.Ok)
                assertEquals(1, calls)

                nowMs += 5L * 60L * 1000L
                assertTrue(source.health() is SourceHealth.Ok)
                assertEquals(1, calls)

                source.trimMemory()
                assertTrue(source.health() is SourceHealth.Ok)
                assertEquals(2, calls)

                nowMs += 11L * 60L * 1000L
                nextCode = 503
                assertTrue(source.health() is SourceHealth.Unreachable)
                assertEquals(3, calls)

                nextCode = 200
                assertTrue(source.health() is SourceHealth.Ok)
                assertEquals(4, calls)
            } finally {
                source.release()
            }
        }
}
