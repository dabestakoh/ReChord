package com.music.bitchord.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class UserReadableErrorsTest {

    @Test
    fun `strips AWS X-Ray trace IDs and maps auth rejection to plain English`() {
        val raw = "User authentication is required (Root=1-6b3179bd-3a1d0e454c63515c6e8a4684)"
        assertEquals("Session expired — sign in again", UserReadableErrors.cleanMessage(raw))
    }

    @Test
    fun `maps HTTP 403, 429, and 5xx to plain English`() {
        assertEquals("Temporarily blocked — try again later", UserReadableErrors.cleanMessage("HTTP 403 Forbidden (Ray ID: 8a1b2c)"))
        assertEquals("Too many requests — try again in a moment", UserReadableErrors.cleanMessage("HTTP 429 Too Many Requests"))
        assertEquals("Server is temporarily unavailable", UserReadableErrors.cleanMessage("HTTP 502 Bad Gateway"))
    }

    @Test
    fun `maps low-level network exceptions to plain English`() {
        assertEquals(
            "No internet connection or server not found",
            UserReadableErrors.format(UnknownHostException("Unable to resolve host \"www.qobuz.com\"")),
        )
        assertEquals(
            "Connection timed out — try again",
            UserReadableErrors.format(SocketTimeoutException("Read timed out")),
        )
        assertEquals(
            "Could not connect to server",
            UserReadableErrors.format(ConnectException("Failed to connect to /1.2.3.4:443")),
        )
        assertEquals(
            "Secure connection failed",
            UserReadableErrors.format(SSLHandshakeException("Chain validation failed")),
        )
    }

    @Test
    fun `preserves already-friendly messages, lossless, numbers, and geo-block notices`() {
        assertEquals("An addon URL is required", UserReadableErrors.cleanMessage("An addon URL is required"))
        assertEquals("No lossless stream available", UserReadableErrors.cleanMessage("No lossless stream available"))
        assertEquals("File exceeds 500 MB limit", UserReadableErrors.cleanMessage("File exceeds 500 MB limit"))
        assertEquals(
            "Qobuz is unavailable in this region. A VPN may be required.",
            UserReadableErrors.cleanMessage("Qobuz is unavailable in this region. A VPN may be required."),
        )
    }

    @Test
    fun `falls back cleanly on long HTML error pages`() {
        val longHtml = "<html><body><h1>Error</h1><p>" + "x".repeat(200) + "</p></body></html>"
        assertEquals("Could not reach source", UserReadableErrors.cleanMessage(longHtml, "Could not reach source"))
    }
}
