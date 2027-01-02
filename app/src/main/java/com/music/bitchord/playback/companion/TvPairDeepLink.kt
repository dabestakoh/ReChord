package com.music.bitchord.playback.companion

import android.content.Intent
import com.music.bitchord.data.companion.TvCompanionProtocol
import com.music.bitchord.data.companion.TvPairRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Relays incoming `rechord://tv-pair?...` deep links (from scanning the TV QR code
 * with the phone's built-in camera) from `MainActivity` to the Compose UI.
 * Mirrors `PlayerDeepLink.kt` and clears intent data after consuming.
 */
object TvPairDeepLink {

    private val _pending = MutableStateFlow<TvPairRequest?>(null)
    val pending: StateFlow<TvPairRequest?> = _pending.asStateFlow()

    fun consume(intent: Intent?): Boolean {
        val raw = intent?.dataString ?: return false
        val parsed = TvCompanionProtocol.parsePairUri(raw) ?: return false
        // Strip URI so configuration changes do not reopen the pairing sheet.
        intent.data = null
        _pending.value = parsed
        return true
    }

    fun clear() {
        _pending.value = null
    }
}
