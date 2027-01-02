package com.music.bitchord.ui.tv.auth

import com.music.bitchord.data.companion.PairingSession
import com.music.bitchord.data.companion.PairingStatus
import com.music.bitchord.data.companion.TvCompanionProtocol
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

sealed interface PairConfirmResult {
    data class Accepted(val session: PairingSession, val cookie: String) : PairConfirmResult
    data class Invalid(val error: String) : PairConfirmResult
    data class Forbidden(val error: String) : PairConfirmResult
    data class RateLimited(val error: String) : PairConfirmResult
    data class Conflict(val error: String) : PairConfirmResult
    data class Expired(val error: String) : PairConfirmResult
}

/**
 * Owns short-lived, single-use phone-to-TV pairing sessions in memory.
 * Enforces 128-bit tokens, 6-digit codes, 5-minute TTL, atomic consumption,
 * and a 5-attempt invalid-code rate limit.
 */
class TvPairingSessionManager(
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val ttlMs: Long = TvCompanionProtocol.PAIRING_TTL_MS,
) {
    private val lock = Any()
    private val random = SecureRandom()

    private var activeSession: PairingSession? = null
    private var invalidAttempts: Int = 0
    private var lastError: String? = null

    fun startSession(): PairingSession = synchronized(lock) {
        val now = clockMs()
        val session = PairingSession(
            sessionId = UUID.randomUUID().toString(),
            token = generateHexToken(),
            confirmationCode = generateSixDigitCode(),
            createdAtEpochMs = now,
            expiresAtEpochMs = now + ttlMs,
            status = PairingStatus.WAITING,
            consumed = false,
        )
        activeSession = session
        invalidAttempts = 0
        lastError = null
        session
    }

    fun getOrStartSession(): PairingSession = synchronized(lock) {
        refreshExpiryLocked()
        val current = activeSession
        if (current != null &&
            current.status == PairingStatus.WAITING &&
            !current.consumed &&
            clockMs() < current.expiresAtEpochMs
        ) {
            return@synchronized current
        }
        startSession()
    }

    fun currentSession(): PairingSession? = synchronized(lock) {
        refreshExpiryLocked()
        activeSession
    }

    fun isAcceptingPairing(): Boolean = synchronized(lock) {
        refreshExpiryLocked()
        val s = activeSession
        s != null && s.status == PairingStatus.WAITING && !s.consumed
    }

    fun cancelSession(sessionId: String? = null) = synchronized(lock) {
        val current = activeSession ?: return@synchronized
        if (sessionId == null || current.sessionId == sessionId) {
            if (current.status == PairingStatus.WAITING) {
                activeSession = current.copy(status = PairingStatus.CANCELLED)
            }
        }
    }

    fun confirm(token: String, code: String, rawCookie: String): PairConfirmResult = synchronized(lock) {
        refreshExpiryLocked()
        val current = activeSession
            ?: return@synchronized PairConfirmResult.Expired("No active pairing session on TV.")

        if (invalidAttempts >= TvCompanionProtocol.MAX_PAIRING_ATTEMPTS) {
            return@synchronized PairConfirmResult.RateLimited(
                "Too many invalid pairing attempts. Start a new pairing code on TV.",
            )
        }

        if (current.status == PairingStatus.EXPIRED || current.status == PairingStatus.CANCELLED) {
            return@synchronized PairConfirmResult.Expired("This pairing code has expired or was cancelled.")
        }

        if (current.consumed || current.status != PairingStatus.WAITING) {
            return@synchronized PairConfirmResult.Conflict("This pairing code has already been used.")
        }

        val normalizedToken = token.trim().lowercase()
        val normalizedCode = code.trim()
        val tokenProvided = normalizedToken.isNotEmpty()
        val tokenMatches = !tokenProvided || (
            TvCompanionProtocol.isValidPairingToken(normalizedToken) &&
                MessageDigest.isEqual(normalizedToken.toByteArray(), current.token.toByteArray())
            )
        val codeMatches = TvCompanionProtocol.isValidConfirmationCode(normalizedCode) &&
            MessageDigest.isEqual(normalizedCode.toByteArray(), current.confirmationCode.toByteArray())

        if (!tokenMatches) {
            return@synchronized PairConfirmResult.Forbidden("Invalid pairing token or confirmation code.")
        }
        if (!codeMatches) {
            invalidAttempts++
            return@synchronized if (invalidAttempts >= TvCompanionProtocol.MAX_PAIRING_ATTEMPTS) {
                activeSession = current.copy(status = PairingStatus.CANCELLED)
                PairConfirmResult.RateLimited(
                    "Too many invalid pairing attempts. Start a new pairing code on TV.",
                )
            } else {
                PairConfirmResult.Forbidden("Invalid pairing token or confirmation code.")
            }
        }

        val trimmedCookie = rawCookie.trim()
        val validShape = trimmedCookie.isNotEmpty() && trimmedCookie.split(';').any { part ->
            val eq = part.indexOf('=')
            eq > 0 && eq < part.lastIndex
        }
        if (!validShape) {
            return@synchronized PairConfirmResult.Invalid("Invalid account session payload.")
        }

        val updated = current.copy(status = PairingStatus.VERIFYING, consumed = true)
        activeSession = updated
        lastError = null
        PairConfirmResult.Accepted(session = updated, cookie = trimmedCookie)
    }

    fun markCompleted(sessionId: String? = null) = synchronized(lock) {
        val current = activeSession ?: return@synchronized
        if (sessionId == null || current.sessionId == sessionId) {
            activeSession = current.copy(status = PairingStatus.COMPLETED, consumed = true)
            lastError = null
        }
    }

    fun markFailed(error: String, sessionId: String? = null) = synchronized(lock) {
        val current = activeSession ?: return@synchronized
        if (sessionId == null || current.sessionId == sessionId) {
            activeSession = current.copy(status = PairingStatus.FAILED, consumed = true)
            lastError = error
        }
    }

    fun statusForToken(token: String): Pair<PairingStatus, String?>? = synchronized(lock) {
        refreshExpiryLocked()
        val current = activeSession ?: return@synchronized null
        val matches = MessageDigest.isEqual(
            token.trim().lowercase().toByteArray(),
            current.token.toByteArray(),
        )
        if (!matches) return@synchronized null
        current.status to lastError
    }

    private fun refreshExpiryLocked() {
        val current = activeSession ?: return
        if (current.status == PairingStatus.WAITING && clockMs() >= current.expiresAtEpochMs) {
            activeSession = current.copy(status = PairingStatus.EXPIRED)
        }
    }

    private fun generateHexToken(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        val hex = "0123456789abcdef"
        val sb = StringBuilder(32)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(hex[v ushr 4])
            sb.append(hex[v and 0x0F])
        }
        return sb.toString()
    }

    private fun generateSixDigitCode(): String {
        val num = random.nextInt(1_000_000)
        return num.toString().padStart(6, '0')
    }
}
