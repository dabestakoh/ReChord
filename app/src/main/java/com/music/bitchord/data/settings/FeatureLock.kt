package com.music.bitchord.data.settings

import android.content.SharedPreferences
import com.music.bitchord.BuildConfig
import java.io.InputStream
import java.net.URI
import java.net.URL
import java.security.MessageDigest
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

enum class UnlockResult { Unlocked, WrongCode, NoConnection, TooManyTries }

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
        val created = FeatureLockEngine(
            store = PrefsStore(prefs),
            fetchList = { download(url) },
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

    private class PrefsStore(private val prefs: SharedPreferences) : UnlockStore {
        override var fingerprint: String?
            get() = prefs.getString(KEY_FINGERPRINT, null)
            set(value) {
                prefs.edit().apply { if (value == null) remove(KEY_FINGERPRINT) else putString(KEY_FINGERPRINT, value) }.apply()
            }
        override var checkedAtMs: Long
            get() = prefs.getLong(KEY_CHECKED_AT, 0L)
            set(value) = prefs.edit().putLong(KEY_CHECKED_AT, value).apply()
    }

    private const val KEY_FINGERPRINT = "unlock_fingerprint"
    private const val KEY_CHECKED_AT = "unlock_checked_at"
    private const val MAX_LIST_BYTES = 64 * 1024
}

internal interface UnlockStore {
    var fingerprint: String?
    var checkedAtMs: Long
}

/** The unlock rules with no Android in them, so a unit test can drive them. */
internal class FeatureLockEngine(
    private val store: UnlockStore,
    private val fetchList: () -> String?,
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
        val text = withContext(Dispatchers.IO) { fetchList() } ?: return UnlockResult.NoConnection
        val list = UnlockCodes.parseList(text) ?: return UnlockResult.NoConnection
        val fingerprint = withContext(Dispatchers.Default) { UnlockCodes.fingerprint(code) }
        if (!UnlockCodes.contains(list, fingerprint)) return wrong()
        wrongStreak = 0
        store.fingerprint = fingerprint
        store.checkedAtMs = now()
        state.value = true
        UnlockResult.Unlocked
    }

    /** Looks the saved code up in the live list again, at most every [RECHECK_MS]. */
    suspend fun revalidateIfDue() = mutex.withLock {
        val saved = store.fingerprint ?: return
        if (now() - store.checkedAtMs < RECHECK_MS) return
        val text = withContext(Dispatchers.IO) { fetchList() } ?: return
        val list = UnlockCodes.parseList(text) ?: return
        if (UnlockCodes.contains(list, saved)) {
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

    /** The fingerprints in a downloaded list, or null when it is not a list at all (no header). */
    fun parseList(text: String): Set<String>? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.firstOrNull() != LIST_HEADER) return null
        return lines.drop(1)
            .filter { !it.startsWith("#") }
            .map { it.lowercase() }
            .filter { line -> line.length == HASH_HEX_LENGTH && line.all { it in '0'..'9' || it in 'a'..'f' } }
            .toSet()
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
