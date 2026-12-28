package com.music.bitchord.data

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLException

/**
 * Turns raw network, HTTP, and server error strings (such as AWS X-Ray trace IDs,
 * Cloudflare Ray IDs, HTML error pages, or Java exception names) into short,
 * plain-English messages safe to show in the UI.
 *
 * Full technical details should still be logged to [TrackLog] before calling this.
 */
object UserReadableErrors {

    private val AWS_TRACE_REGEX = Regex("""\s*\(\s*Root=[^)]+\)""", RegexOption.IGNORE_CASE)
    private val CLOUDFLARE_RAY_REGEX = Regex("""\s*\(?\s*Ray\s*ID\s*[:=]\s*[\w-]+\)?""", RegexOption.IGNORE_CASE)
    private val REQUEST_ID_REGEX = Regex("""\s*\(?\s*request[_ -]?id\s*[:=]\s*[\w-]+\)?""", RegexOption.IGNORE_CASE)
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val EXCEPTION_PREFIX_REGEX = Regex("""^(?:[a-zA-Z0-9_]+\.)+[A-Za-z0-9_]+(?:Exception|Error)\s*:\s*""")
    private val SSL_WORD_REGEX = Regex("""\b(?:ssl|tls)\b""", RegexOption.IGNORE_CASE)
    private val HTTP_5XX_REGEX = Regex("""\bHTTP\s+5\d\d\b""", RegexOption.IGNORE_CASE)
    private val HTTP_401_REGEX = Regex("""\bHTTP\s+401\b""", RegexOption.IGNORE_CASE)
    private val HTTP_403_REGEX = Regex("""\bHTTP\s+403\b""", RegexOption.IGNORE_CASE)
    private val HTTP_429_REGEX = Regex("""\bHTTP\s+429\b""", RegexOption.IGNORE_CASE)
    private val WHITESPACE_REGEX = Regex("""\s+""")

    fun format(throwable: Throwable?, fallback: String = "Something went wrong — try again"): String {
        if (throwable == null) return fallback
        val causeChain = generateSequence(throwable) { it.cause }.take(6).toList()
        for (cause in causeChain) {
            when (cause) {
                is UnknownHostException -> return "No internet connection or server not found"
                is SocketTimeoutException -> return "Connection timed out — try again"
                is ConnectException -> return "Could not connect to server"
                is SSLException -> return "Secure connection failed"
            }
        }
        return cleanMessage(throwable.message, fallback)
    }

    fun cleanMessage(raw: String?, fallback: String = "Something went wrong — try again"): String {
        if (raw.isNullOrBlank()) return fallback
        var text = raw
            .replace(AWS_TRACE_REGEX, "")
            .replace(CLOUDFLARE_RAY_REGEX, "")
            .replace(REQUEST_ID_REGEX, "")
            .replace(HTML_TAG_REGEX, " ")
            .replace(EXCEPTION_PREFIX_REGEX, "")
            .replace(WHITESPACE_REGEX, " ")
            .trim()

        if (text.isEmpty()) return fallback
        val lower = text.lowercase(Locale.ROOT)

        // Preserve clear geo-block messages as-is.
        if (lower.contains("unavailable in this region") ||
            lower.contains("not available in your country") ||
            lower.contains("not available in your region") ||
            lower.contains("vpn may be required")
        ) {
            return text
        }

        return when {
            lower.contains("unable to resolve host") ||
                lower.contains("no address associated with hostname") ||
                lower.contains("unknownhost") -> "No internet connection or server not found"

            lower.contains("timed out") || lower.contains("timeout") ->
                "Connection timed out — try again"

            lower.contains("failed to connect") ||
                lower.contains("connection refused") ||
                lower.contains("connection reset") ||
                lower.contains("broken pipe") -> "Could not connect to server"

            SSL_WORD_REGEX.containsMatchIn(text) || lower.contains("certificate") || lower.contains("handshake") ->
                "Secure connection failed"

            lower.contains("user authentication is required") ||
                lower.contains("invalid user_auth_token") ||
                lower.contains("session expired") ||
                HTTP_401_REGEX.containsMatchIn(text) -> "Session expired — sign in again"

            lower.contains("temporarily blocked") ||
                lower == "forbidden" ||
                HTTP_403_REGEX.containsMatchIn(text) -> "Temporarily blocked — try again later"

            lower.contains("too many requests") ||
                lower.contains("rate limit") ||
                HTTP_429_REGEX.containsMatchIn(text) -> "Too many requests — try again in a moment"

            HTTP_5XX_REGEX.containsMatchIn(text) ||
                lower.contains("bad gateway") ||
                lower.contains("service unavailable") ||
                lower.contains("internal server error") -> "Server is temporarily unavailable"

            text.length > 140 -> fallback
            else -> text
        }
    }
}
