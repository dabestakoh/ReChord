package com.music.bitchord.data.settings

import android.content.SharedPreferences
import com.music.bitchord.BuildConfig
import java.io.InputStream
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class UnlockResult { Unlocked, WrongCode, AlreadyUsed, NoConnection, TooManyTries }

/**
 * The friends-only features. A code is checked against a list of one-way
 * fingerprints kept in a plain file on GitHub ([BuildConfig.UNLOCK_LIST_URL]),
 * so adding or revoking a code is an edit to that file, never a new build.
 *
 * Once a code is accepted the device stays unlocked. It locks again only after
 * a download that is a valid list and no longer holds that code's fingerprint;
 * no connection, an error page or a damaged file never lock anyone out.
 */
object FeatureLock {
    private val state = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = state.asStateFlow()

    private var engine: FeatureLockEngine? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** False in builds with no list address (forks, local builds): the unlock row is not offered. */
    val available: Boolean get() = engine != null

    fun init(prefs: SharedPreferences) {
        if (engine != null) return
        val url = listUrl(BuildConfig.UNLOCK_LIST_URL) ?: return
        val remote = listUrl(BuildConfig.UNLOCK_REDEEM_URL)?.let { BackendRemote(it) }
        val created = FeatureLockEngine(
            store = PrefsStore(prefs),
            fetchList = { download(url) },
            remote = remote,
            now = System::currentTimeMillis,
            state = state,
        )
        engine = created
        scope.launch { created.revalidateIfDue() }
    }

    suspend fun tryUnlock(input: String): UnlockResult =
        engine?.tryUnlock(input) ?: UnlockResult.NoConnection

    private fun listUrl(raw: String): URL? = runCatching {
        val uri = URI(raw.trim())
        require(uri.scheme == "https" && uri.host != null && uri.userInfo == null && uri.fragment == null)
        uri.toURL()
    }.getOrNull()

    /** Blocking; callers run it on the IO dispatcher. Null on any failure. */
    private fun download(url: URL): String? = runCatching {
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.requestMethod = "GET"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 15_000
            if (connection.responseCode != 200) return@runCatching null
            connection.inputStream.use { readBounded(it, MAX_LIST_BYTES) }?.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    private fun readBounded(stream: InputStream, max: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4_096)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            if (out.size() > max) return null
        }
        return out.toByteArray()
    }

    private class BackendRemote(private val baseUrl: URL) : UnlockRemote {
        override fun redeem(code: String, deviceId: String): RemoteRedeemOutcome {
            val payload = JSONObject()
                .put("code", code)
                .put("device_id", deviceId)
            val res = postJson("/api/unlock/redeem", payload) ?: return RemoteRedeemOutcome.Unavailable
            return when (res.code) {
                200 -> if (res.json?.optString("status") == "unlocked") RemoteRedeemOutcome.Unlocked else RemoteRedeemOutcome.Unavailable
                409 -> RemoteRedeemOutcome.AlreadyUsed
                429 -> RemoteRedeemOutcome.TooManyTries
                404 -> if (res.json?.optString("status") == "wrong_code") RemoteRedeemOutcome.WrongCode else RemoteRedeemOutcome.Fallback
                501 -> RemoteRedeemOutcome.Fallback
                else -> RemoteRedeemOutcome.Unavailable
            }
        }

        override fun verify(fingerprint: String, deviceId: String): RemoteVerifyOutcome {
            val payload = JSONObject()
                .put("fingerprint", fingerprint)
                .put("device_id", deviceId)
            val res = postJson("/api/unlock/verify", payload) ?: return RemoteVerifyOutcome.Unavailable
            return when (res.code) {
                200 -> {
                    val json = res.json ?: return RemoteVerifyOutcome.Unavailable
                    if (!json.has("valid")) return RemoteVerifyOutcome.Unavailable
                    if (json.optBoolean("valid", false)) RemoteVerifyOutcome.Valid else RemoteVerifyOutcome.Revoked
                }
                404 -> if (res.json?.has("valid") == true) RemoteVerifyOutcome.Unavailable else RemoteVerifyOutcome.Fallback
                501 -> RemoteVerifyOutcome.Fallback
                else -> RemoteVerifyOutcome.Unavailable
            }
        }

        private data class HttpResult(val code: Int, val json: JSONObject?)

        private fun postJson(path: String, payload: JSONObject): HttpResult? = runCatching {
            val endpoint = URL(baseUrl.toString().trimEnd('/') + path)
            val connection = endpoint.openConnection() as HttpsURLConnection
            try {
                connection.requestMethod = "POST"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 8_000
                connection.readTimeout = 15_000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val bytes = payload.toString().toByteArray(Charsets.UTF_8)
                connection.outputStream.use { it.write(bytes) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val raw = stream?.use { readBounded(it, MAX_LIST_BYTES) }?.toString(Charsets.UTF_8).orEmpty()
                val json = runCatching { if (raw.isNotBlank()) JSONObject(raw) else null }.getOrNull()
                HttpResult(code, json)
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    private class PrefsStore(private val prefs: SharedPreferences) : UnlockStore {
        override var fingerprint: String?
            get() = prefs.getString(KEY_FINGERPRINT, null)
            set(value) {
                prefs.edit().apply { if (value == null) remove(KEY_FINGERPRINT) else putString(KEY_FINGERPRINT, value) }.apply()
            }
        override var checkedAtMs: Long
            get() = prefs.getLong(KEY_CHECKED_AT, 0L)
            set(value) = prefs.edit().putLong(KEY_CHECKED_AT, value).apply()
        override var deviceId: String
            get() {
                val existing = prefs.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() }
                if (existing != null) return existing
                val created = UUID.randomUUID().toString()
                prefs.edit().putString(KEY_DEVICE_ID, created).apply()
                return created
            }
            set(value) = prefs.edit().putString(KEY_DEVICE_ID, value).apply()
    }

    private const val KEY_FINGERPRINT = "unlock_fingerprint"
    private const val KEY_CHECKED_AT = "unlock_checked_at"
    private const val KEY_DEVICE_ID = "unlock_device_id"
    private const val MAX_LIST_BYTES = 64 * 1024
}

internal enum class RemoteRedeemOutcome { Unlocked, WrongCode, AlreadyUsed, TooManyTries, Unavailable, Fallback }
internal enum class RemoteVerifyOutcome { Valid, Revoked, Unavailable, Fallback }

internal interface UnlockRemote {
    fun redeem(code: String, deviceId: String): RemoteRedeemOutcome
    fun verify(fingerprint: String, deviceId: String): RemoteVerifyOutcome
}

internal interface UnlockStore {
    var fingerprint: String?
    var checkedAtMs: Long
    var deviceId: String
}

/** The unlock rules with no Android in them, so a unit test can drive them. */
internal class FeatureLockEngine(
    private val store: UnlockStore,
    private val fetchList: () -> String?,
    private val remote: UnlockRemote? = null,
    private val now: () -> Long,
    private val state: MutableStateFlow<Boolean>,
) {
    private val mutex = Mutex()
    private var wrongStreak = 0
    private var blockedUntilMs = 0L

    init {
        state.value = store.fingerprint != null
    }

    suspend fun tryUnlock(input: String): UnlockResult = mutex.withLock {
        if (now() < blockedUntilMs) return UnlockResult.TooManyTries
        val code = UnlockCodes.normalise(input)
        if (!UnlockCodes.isWellFormed(code)) return wrong()
        val fingerprint = withContext(Dispatchers.Default) { UnlockCodes.fingerprint(code) }
        var serverUnavailable = false
        if (remote != null) {
            when (withContext(Dispatchers.IO) { remote.redeem(code, store.deviceId) }) {
                RemoteRedeemOutcome.Unlocked -> {
                    wrongStreak = 0
                    store.fingerprint = fingerprint
                    store.checkedAtMs = now()
                    state.value = true
                    return UnlockResult.Unlocked
                }
                RemoteRedeemOutcome.AlreadyUsed -> return UnlockResult.AlreadyUsed
                RemoteRedeemOutcome.WrongCode -> return wrong()
                RemoteRedeemOutcome.TooManyTries -> return UnlockResult.TooManyTries
                RemoteRedeemOutcome.Unavailable -> serverUnavailable = true
                RemoteRedeemOutcome.Fallback -> Unit
            }
        }
        val text = withContext(Dispatchers.IO) { fetchList() } ?: return UnlockResult.NoConnection
        val catalog = UnlockCodes.parseCatalog(text) ?: return UnlockResult.NoConnection
        // Static fallback only unlocks reusable codes; 1-time codes require the backend.
        if (UnlockCodes.contains(catalog.reusable, fingerprint)) {
            wrongStreak = 0
            store.fingerprint = fingerprint
            store.checkedAtMs = now()
            state.value = true
            return UnlockResult.Unlocked
        }
        if (serverUnavailable || UnlockCodes.contains(catalog.once, fingerprint)) {
            return UnlockResult.NoConnection
        }
        return wrong()
    }

    /** Looks the saved code up in the live list again, at most every [RECHECK_MS]. */
    suspend fun revalidateIfDue() = mutex.withLock {
        val saved = store.fingerprint ?: return
        if (now() - store.checkedAtMs < RECHECK_MS) return
        if (remote != null) {
            when (withContext(Dispatchers.IO) { remote.verify(saved, store.deviceId) }) {
                RemoteVerifyOutcome.Valid -> {
                    store.checkedAtMs = now()
                    return
                }
                RemoteVerifyOutcome.Revoked -> {
                    store.fingerprint = null
                    state.value = false
                    return
                }
                RemoteVerifyOutcome.Unavailable -> return
                RemoteVerifyOutcome.Fallback -> Unit
            }
        }
        val text = withContext(Dispatchers.IO) { fetchList() } ?: return
        val catalog = UnlockCodes.parseCatalog(text) ?: return
        // Never revoke an active 1-time code during static fallback; only revoke
        // when the fingerprint is absent from both reusable and 1-time entries.
        if (UnlockCodes.contains(catalog.reusable, saved) || UnlockCodes.contains(catalog.once, saved)) {
            store.checkedAtMs = now()
        } else {
            store.fingerprint = null
            state.value = false
        }
    }

    private fun wrong(): UnlockResult {
        wrongStreak++
        if (wrongStreak >= MAX_WRONG) {
            wrongStreak = 0
            blockedUntilMs = now() + BLOCK_MS
        }
        return UnlockResult.WrongCode
    }

    private companion object {
        const val RECHECK_MS = 12L * 60 * 60 * 1000
        const val MAX_WRONG = 5
        const val BLOCK_MS = 30_000L
    }
}

/**
 * The code format. A code is [CODE_LENGTH] random characters from [ALPHABET],
 * shown as RC-XXXX-XXXX-XXXX-XXXX. Its fingerprint is PBKDF2-HMAC-SHA256 of the
 * normalised code with [SALT] and [ITERATIONS], in lowercase hex; one per line
 * under [LIST_HEADER] in the list file. Whatever makes the codes must follow
 * the same recipe (FeatureLockTest holds a known code and its fingerprint).
 */
internal object UnlockCodes {
    const val CODE_LENGTH = 16
    const val LIST_HEADER = "# rechord-unlock v1"
    private const val PREFIX = "RC"
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTUVWXYZ"
    private const val SALT = "rechord-unlock-v1"
    private const val ITERATIONS = 100_000
    private const val HASH_HEX_LENGTH = 64

    /** Pasted codes arrive with dashes, spaces, line breaks, lowercase and look-alike letters. */
    fun normalise(input: String): String {
        val out = StringBuilder()
        for (ch in input.uppercase()) {
            if (ch !in 'A'..'Z' && ch !in '0'..'9') continue
            out.append(
                when (ch) {
                    'I', 'L' -> '1'
                    'O' -> '0'
                    else -> ch
                },
            )
        }
        // The RC prefix is optional, but a bare code may itself begin with "RC".
        return if (out.length == CODE_LENGTH + PREFIX.length && out.startsWith(PREFIX)) {
            out.substring(PREFIX.length)
        } else {
            out.toString()
        }
    }

    fun isWellFormed(code: String): Boolean = code.length == CODE_LENGTH && code.all { it in ALPHABET }

    fun fingerprint(code: String): String {
        val spec = PBEKeySpec(code.toCharArray(), SALT.toByteArray(Charsets.UTF_8), ITERATIONS, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return bytes.joinToString("") { "%02x".format(it) }
    }

    internal data class Catalog(val reusable: Set<String>, val once: Set<String>)

    /** The reusable fingerprints in a downloaded list, or null when it is not a list at all (no header). */
    fun parseList(text: String): Set<String>? = parseCatalog(text)?.reusable

    /** Splits a downloaded list into reusable and 1-time fingerprints, or null without [LIST_HEADER]. */
    fun parseCatalog(text: String): Catalog? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.firstOrNull() != LIST_HEADER) return null
        val reusable = LinkedHashSet<String>()
        val once = LinkedHashSet<String>()
        for (raw in lines.drop(1)) {
            val stripped = raw.substringBefore('#').trim()
            if (stripped.isEmpty()) continue
            val parts = stripped.split(Regex("\\s+"))
            val fp = parts[0].lowercase()
            if (fp.length != HASH_HEX_LENGTH || !fp.all { it in '0'..'9' || it in 'a'..'f' }) continue
            when {
                parts.size == 1 -> if (fp !in once) reusable += fp
                parts.size == 2 && parts[1].equals("once", ignoreCase = true) -> {
                    reusable -= fp
                    once += fp
                }
            }
        }
        return Catalog(reusable = reusable, once = once)
    }

    /** Compares against every entry so the time taken does not say how close a guess was. */
    fun contains(list: Set<String>, fingerprint: String): Boolean {
        val wanted = fingerprint.toByteArray(Charsets.UTF_8)
        var found = false
        for (entry in list) {
            if (MessageDigest.isEqual(entry.toByteArray(Charsets.UTF_8), wanted)) found = true
        }
        return found
    }
}
