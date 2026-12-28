package com.music.bitchord.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackLogRedactionTest {

    @Test
    fun `signed media URL parameters are redacted`() {
        val text = redactSensitive("https://rr1.googlevideo.com/a?itag=251&sig=SECRET&pot=TOKEN&expire=1")
        assertFalse(text.contains("SECRET"))
        assertFalse(text.contains("TOKEN"))
        assertTrue(text.contains("sig=<redacted>"))
    }

    @Test
    fun `authorization and addon proof headers are redacted`() {
        assertEquals(
            "Authorization: Bearer <redacted>",
            redactSensitive("Authorization: Bearer abc.def"),
        )
        assertEquals(
            "X-BitChord-Token: <redacted>",
            redactSensitive("X-BitChord-Token: durable-token"),
        )
    }

    @Test
    fun `ordinary diagnostics are untouched`() {
        assertEquals("resolve: 3 candidates", redactSensitive("resolve: 3 candidates"))
        // Android HAL versioned library names must survive email redaction.
        assertEquals(
            "android.hardware.audio@7.0-impl.so",
            redactSensitive("android.hardware.audio@7.0-impl.so"),
        )
        // A parameter that merely ends in a sensitive word is not one.
        assertEquals("a?monkey=1&mode=2", redactSensitive("a?monkey=1&mode=2"))
    }

    @Test
    fun `second signature, api keys, basic auth and cookies are redacted`() {
        val url = redactSensitive("https://rr1.googlevideo.com/a?lsig=LSIGSECRET&api_key=K1&access_token=T1")
        listOf("LSIGSECRET", "K1", "T1").forEach { assertFalse("$it leaked: $url", url.contains(it)) }
        assertEquals("Authorization: Basic <redacted>", redactSensitive("Authorization: Basic dXNlcjpwYXNz"))
        assertEquals("Authorization: SAPISIDHASH <redacted>", redactSensitive("Authorization: SAPISIDHASH 1700000000_abcdef"))
        assertEquals("Authorization: <redacted>", redactSensitive("Authorization: raw-secret-token"))
        assertEquals(
            "{Authorization=Bearer <redacted>, Cookie=<redacted>}",
            redactSensitive("{Authorization=Bearer abc123, Cookie=SAPISID=xyz}"),
        )
        assertEquals(
            """{"access_token":"<redacted>","accessToken":"<redacted>","ok":true}""",
            redactSensitive("""{"access_token":"secret-jwt-value","accessToken":"camel-secret","ok":true}"""),
        )
        assertEquals("Cookie: <redacted>", redactSensitive("Cookie: prefs={\"a\":1}; SAPISID=abc; SID=def"))
    }

    @Test
    fun `stack traces recorded with an error are redacted too`() {
        val error = IllegalStateException("HTTP 403 for https://rr1.googlevideo.com/a?sig=TRACESECRET")
        val line = TrackLog.withTrace("stream failed", error)
        assertTrue(line.contains("IllegalStateException"))
        assertTrue(line.contains("sig=<redacted>"))
        assertFalse(line.contains("TRACESECRET"))
    }

    @Test
    fun `url credentials, emails and discord webhooks are redacted`() {
        val text = redactSensitive(
            "dav=https://alice:hunter2@nas.example.com/music " +
                "emailUser=https://me@example.com:hunter2@192.168.1.5/dav " +
                "tokenUser=https://SECRET_TOKEN@git.example.com/repo " +
                "smb=smb://bob:p@ss@192.168.1.5/share " +
                "queryEmail=http://host:80?to=alice@example.com " +
                "mail=listener.one@example.org hook=https://discord.com/api/webhooks/123456789/AbCdEf-Secret_99",
        )
        assertFalse(text.contains("hunter2"))
        assertFalse(text.contains("alice:hunter2"))
        assertFalse(text.contains("SECRET_TOKEN"))
        assertTrue(text.contains("dav=https://<redacted>@nas.example.com/music"))
        assertTrue(text.contains("emailUser=https://<redacted>@192.168.1.5/dav"))
        assertTrue(text.contains("tokenUser=https://<redacted>@git.example.com/repo"))
        assertFalse(text.contains("p@ss"))
        assertTrue(text.contains("smb=smb://<redacted>@192.168.1.5/share"))
        assertTrue(text.contains("queryEmail=http://host:80?to=<redacted-email>"))
        assertFalse(text.contains("listener.one@example.org"))
        assertTrue(text.contains("mail=<redacted-email>"))
        assertFalse(text.contains("AbCdEf-Secret_99"))
        assertTrue(text.contains("hook=<redacted-webhook>"))
    }

    @Test
    fun `recentLog enforces maxChars even when header prefix is longer than cap`() {
        TrackLog.clearForTest()
        val prevSources = TrackLog.sourcesLine
        val prevHeaders = TrackLog.headerLines
        try {
            TrackLog.sourcesLine = { "sources: " + "a".repeat(200) }
            TrackLog.headerLines = { emptyList() }
            TrackLog.d("Test", "entry-1")
            val capped = TrackLog.recentLog(maxChars = 40)
            assertTrue("expected <= 40 chars, got ${capped.length}", capped.length <= 40)
        } finally {
            TrackLog.sourcesLine = prevSources
            TrackLog.headerLines = prevHeaders
            TrackLog.clearForTest()
        }
    }

    @Test
    fun `recentLog returns chronological newest lines within cap`() {
        TrackLog.clearForTest()
        val prevSources = TrackLog.sourcesLine
        val prevHeaders = TrackLog.headerLines
        try {
            TrackLog.sourcesLine = { "sources: local" }
            TrackLog.headerLines = { emptyList() }
            assertEquals("", TrackLog.recentLog())
            for (i in 1..20) {
                TrackLog.d("Test", "entry-$i " + "x".repeat(40))
            }
            val full = TrackLog.recentLog(maxChars = 10_000)
            assertTrue(full.startsWith("sources: local\n"))
            assertTrue(full.contains("entry-1 "))
            assertTrue(full.contains("entry-20 "))
            assertTrue(full.indexOf("entry-1 ") < full.indexOf("entry-20 "))

            val capped = TrackLog.recentLog(maxChars = 320)
            assertTrue("expected capped log <= 320 chars, got ${capped.length}", capped.length <= 320)
            assertTrue(capped.contains("truncated: omitted"))
            assertTrue(capped.contains("entry-20 "))
            assertFalse(capped.contains("entry-1 "))
        } finally {
            TrackLog.sourcesLine = prevSources
            TrackLog.headerLines = prevHeaders
            TrackLog.clearForTest()
        }
    }
}
