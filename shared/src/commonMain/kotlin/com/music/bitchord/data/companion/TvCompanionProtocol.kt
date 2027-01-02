package com.music.bitchord.data.companion

/**
 * Protocol constants, QR deep-link URI encoding/parsing, and revision sync guards
 * shared between `:tv` and `:app`.
 */
data class TvPairRequest(
    val host: String,
    val port: Int,
    val token: String,
    val code: String,
    val name: String,
    val deviceId: String,
)

object TvCompanionProtocol {
    const val NSD_SERVICE_TYPE = "_rechord-tv._tcp."
    const val NSD_SERVICE_PREFIX = "ReChord-TV-"
    const val PROTOCOL_VERSION = 1
    const val DEFAULT_PORT = 8765
    const val PAIRING_TTL_MS = 300_000L
    const val MAX_PAIRING_ATTEMPTS = 5
    const val MAX_QUEUE_ITEMS = 500
    const val MAX_BODY_BYTES = 256 * 1024
    const val MAX_WAIT_MS = 5_000L
    const val MAX_DISPLAY_NAME_LEN = 64

    const val DEEP_LINK_SCHEME = "rechord"
    const val DEEP_LINK_HOST = "tv-pair"

    const val TXT_KEY_ID = "id"
    const val TXT_KEY_NAME = "name"
    const val TXT_KEY_VER = "ver"
    const val TXT_KEY_PAIRING = "pairing"
    const val TXT_KEY_PLAYING = "playing"

    const val CMD_PLAY = "play"
    const val CMD_PAUSE = "pause"
    const val CMD_TOGGLE = "toggle"
    const val CMD_NEXT = "next"
    const val CMD_PREVIOUS = "previous"
    const val CMD_JUMP = "jump"
    const val CMD_SEEK = "seek"
    const val CMD_SHUFFLE = "shuffle"
    const val CMD_REPEAT = "repeat"
    const val CMD_VOLUME = "volume"
    const val CMD_VOLUME_DELTA = "volumeDelta"

    const val QUEUE_OP_PLAY_NOW = "playNow"
    const val QUEUE_OP_PLAY_NEXT = "playNext"
    const val QUEUE_OP_ADD_TO_QUEUE = "addToQueue"
    const val QUEUE_OP_REPLACE = "replace"
    const val QUEUE_OP_MOVE = "move"
    const val QUEUE_OP_REMOVE = "remove"

    private val HEX_32 = Regex("^[0-9a-f]{32}$")
    private val DIGITS_6 = Regex("^[0-9]{6}$")

    fun buildPairUri(
        host: String,
        port: Int,
        token: String,
        code: String,
        name: String,
        deviceId: String,
    ): String {
        val safeName = percentEncode(name.trim().take(MAX_DISPLAY_NAME_LEN).ifEmpty { "ReChord TV" })
        val safeHost = percentEncode(host.trim())
        val safeId = percentEncode(deviceId.trim())
        return "$DEEP_LINK_SCHEME://$DEEP_LINK_HOST" +
            "?host=$safeHost&port=$port&token=${token.lowercase()}&code=$code&name=$safeName&id=$safeId"
    }

    /**
     * Parses and validates a `rechord://tv-pair?...` URI.
     * Returns `null` if any required parameter is missing or malformed.
     */
    fun parsePairUri(rawUri: String?): TvPairRequest? {
        if (rawUri.isNullOrBlank()) return null
        val trimmed = rawUri.trim()
        val prefix = "$DEEP_LINK_SCHEME://$DEEP_LINK_HOST"
        if (!trimmed.startsWith(prefix, ignoreCase = true)) return null
        val afterHost = trimmed.substring(prefix.length)
        if (!afterHost.startsWith("?")) return null
        val query = afterHost.substring(1).substringBefore('#')
        val params = parseQueryParams(query)

        val host = params["host"]?.trim().orEmpty()
        val port = params["port"]?.toIntOrNull() ?: return null
        val token = params["token"]?.trim()?.lowercase().orEmpty()
        val code = params["code"]?.trim().orEmpty()
        val name = params["name"]?.trim()?.take(MAX_DISPLAY_NAME_LEN).orEmpty().ifEmpty { "ReChord TV" }
        val deviceId = params["id"]?.trim().orEmpty()

        if (!isPrivateLanIpv4(host) || port !in 1..65535) return null
        if (!HEX_32.matches(token)) return null
        if (!DIGITS_6.matches(code)) return null
        if (deviceId.isEmpty()) return null

        return TvPairRequest(
            host = host,
            port = port,
            token = token,
            code = code,
            name = name,
            deviceId = deviceId,
        )
    }

    /**
     * Accepts [incoming] when we have no prior epoch, when the TV restarted (new [PlaybackSnapshot.sessionEpoch]),
     * or when [PlaybackSnapshot.revision] is monotonic (`>= currentRevision`).
     */
    fun shouldAcceptSnapshot(
        currentEpoch: Long?,
        currentRevision: Long,
        incoming: PlaybackSnapshot,
    ): Boolean = when {
        currentEpoch == null -> true
        incoming.sessionEpoch != currentEpoch -> true
        else -> incoming.revision >= currentRevision
    }

    fun isValidPairingToken(token: String?): Boolean =
        token != null && HEX_32.matches(token.trim().lowercase())

    fun isValidConfirmationCode(code: String?): Boolean =
        code != null && DIGITS_6.matches(code.trim())

    /**
     * Accepts only RFC 1918 private or RFC 3927 link-local IPv4 literals so pairing
     * links can never redirect a session cookie to a public host or arbitrary hostname.
     */
    fun isPrivateLanIpv4(host: String?): Boolean {
        val trimmed = host?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        val parts = trimmed.split('.')
        if (parts.size != 4) return false
        val octets = IntArray(4)
        for (i in 0..3) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || !part.all { it in '0'..'9' }) return false
            if (part.length > 1 && part[0] == '0') return false
            val v = part.toIntOrNull() ?: return false
            if (v !in 0..255) return false
            octets[i] = v
        }
        val a = octets[0]
        val b = octets[1]
        return a == 10 ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            (a == 169 && b == 254)
    }

    fun sanitizeDisplayName(raw: String?, fallback: String = "ReChord TV"): String =
        raw?.trim()?.replace(Regex("\\s+"), " ")?.take(MAX_DISPLAY_NAME_LEN)?.ifEmpty { fallback } ?: fallback

    fun buildNsdServiceName(deviceId: String): String {
        val clean = deviceId.filter { it.isLetterOrDigit() }.lowercase().take(8).ifEmpty { "tv" }
        return "$NSD_SERVICE_PREFIX$clean"
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (pair in query.split('&')) {
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val key = percentDecode(pair.substring(0, eq))
            val value = percentDecode(pair.substring(eq + 1))
            if (key !in result) result[key] = value
        }
        return result
    }

    internal fun percentEncode(value: String): String {
        val bytes = value.encodeToByteArray()
        val sb = StringBuilder(bytes.size)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (
                c in 'A'.code..'Z'.code ||
                c in 'a'.code..'z'.code ||
                c in '0'.code..'9'.code ||
                c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
            ) {
                sb.append(c.toChar())
            } else {
                sb.append('%')
                sb.append(HEX_CHARS[c ushr 4])
                sb.append(HEX_CHARS[c and 0x0F])
            }
        }
        return sb.toString()
    }

    internal fun percentDecode(value: String): String {
        val out = ArrayList<Byte>(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            when {
                ch == '+' -> {
                    out.add(' '.code.toByte())
                    i++
                }
                ch == '%' && i + 2 < value.length -> {
                    val hi = hexDigit(value[i + 1])
                    val lo = hexDigit(value[i + 2])
                    if (hi >= 0 && lo >= 0) {
                        out.add(((hi shl 4) or lo).toByte())
                        i += 3
                    } else {
                        out.add(ch.code.toByte())
                        i++
                    }
                }
                else -> {
                    out.add(ch.code.toByte())
                    i++
                }
            }
        }
        return out.toByteArray().decodeToString()
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private const val HEX_CHARS = "0123456789ABCDEF"
}
