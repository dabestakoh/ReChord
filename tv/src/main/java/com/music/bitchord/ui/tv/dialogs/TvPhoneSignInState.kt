package com.music.bitchord.ui.tv.dialogs

import androidx.compose.runtime.Immutable

/**
 * Explicit lifecycle state for local-network phone-assisted TV sign-in.
 * Enforces `data-model.md` transitions and stop-server invariants.
 */
@Immutable
sealed interface TvPhoneSignInState {
    data object Starting : TvPhoneSignInState
    data class Ready(val url: String) : TvPhoneSignInState
    data class Verifying(val url: String) : TvPhoneSignInState
    data class Error(val message: String) : TvPhoneSignInState
    data object Success : TvPhoneSignInState
}

internal fun onPhoneServerStarted(hostAndPort: Pair<Int, String>?): TvPhoneSignInState {
    if (hostAndPort == null) {
        return TvPhoneSignInState.Error("Connect this TV to Wi-Fi, then try again.")
    }
    val (port, ip) = hostAndPort
    val cleanIp = ip.trim()
    if (cleanIp.isEmpty() || port <= 0) {
        return TvPhoneSignInState.Error("Could not start local pairing address. Try again or sign in on this TV.")
    }
    return TvPhoneSignInState.Ready("http://$cleanIp:$port/")
}

/**
 * Validates a session cookie payload handed over from a phone browser.
 * Returns the trimmed cookie when non-blank and shaped like at least one key=value pair.
 */
internal fun validatePhoneSessionCookie(rawCookie: String?): String? {
    val trimmed = rawCookie?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val hasKeyValue = trimmed.split(';').any { part ->
        val eq = part.indexOf('=')
        eq > 0 && eq < part.lastIndex
    }
    return if (hasKeyValue) trimmed else null
}

/**
 * Advances [current] when the local server receives a cookie submission.
 * Returns the next UI state paired with the accepted cookie (null if rejected).
 */
internal fun onPhoneCookieReceived(
    current: TvPhoneSignInState,
    rawCookie: String?,
): Pair<TvPhoneSignInState, String?> {
    if (current !is TvPhoneSignInState.Ready) {
        return current to null
    }
    val validCookie = validatePhoneSessionCookie(rawCookie)
        ?: return TvPhoneSignInState.Error(
            "Received an invalid sign-in session. Try again or sign in on this TV.",
        ) to null
    return TvPhoneSignInState.Verifying(current.url) to validCookie
}

internal fun onPhoneAuthCompleted(
    signedIn: Boolean,
    errorMessage: String? = null,
): TvPhoneSignInState = if (signedIn) {
    TvPhoneSignInState.Success
} else {
    TvPhoneSignInState.Error(
        errorMessage?.takeIf { it.isNotBlank() }
            ?: "Sign-in could not be completed. Try again or sign in on this TV.",
    )
}

internal fun shouldStopPhoneServerOnState(state: TvPhoneSignInState): Boolean =
    state is TvPhoneSignInState.Success || state is TvPhoneSignInState.Error
