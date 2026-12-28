package com.music.bitchord.playback.background

import android.content.Context
import android.content.SharedPreferences
import com.music.bitchord.playback.background.BackgroundAccess.Step
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Whether to tell the listener, once, that their phone stops the music to save battery. Only a phone
 * that did it, or is set to do it, gets the message; the row in Settings is there for everyone.
 *
 * Kept apart from the app's settings, so that a backup never carries it to another phone.
 */
internal object BackgroundNotice {
    private const val FILE = "background_playback"
    private const val KEY_FROZEN = "frozen"
    private const val KEY_SHOWN = "shown"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Something played since the app started, so a restriction has something to stop. */
    @Volatile private var played = false

    private val _pending = MutableStateFlow(false)
    val pending: StateFlow<Boolean> = _pending.asStateFlow()

    private val _frozen = MutableStateFlow(false)

    /** The phone stopped ReChord while it played, now or in an earlier run. */
    val frozen: StateFlow<Boolean> = _frozen.asStateFlow()

    fun shouldShow(shown: Boolean, frozen: Boolean, played: Boolean, step: Step): Boolean =
        !shown && (frozen || (played && step == Step.APP_SETTINGS))

    fun notePlayed() {
        played = true
    }

    /** Saved at once: a phone that freezes the app may well end it next. */
    fun noteFrozen(context: Context) {
        _frozen.value = true
        val app = context.applicationContext
        scope.launch { prefs(app).edit().putBoolean(KEY_FROZEN, true).commit() }
    }

    suspend fun check(context: Context) {
        if (_pending.value || !BackgroundAccess.isOffered(context)) return
        val app = context.applicationContext
        withContext(Dispatchers.IO) {
            val prefs = prefs(app)
            if (prefs.getBoolean(KEY_FROZEN, false)) _frozen.value = true
            if (shouldShow(prefs.getBoolean(KEY_SHOWN, false), _frozen.value, played, BackgroundAccess.read(app))) {
                // On disk before it is on screen, so that it can never come back.
                prefs.edit().putBoolean(KEY_SHOWN, true).commit()
                _pending.value = true
            }
        }
    }

    /** The listener found the same text in Settings: the message has nothing to add. */
    fun markShown(context: Context) {
        val app = context.applicationContext
        scope.launch { prefs(app).edit().putBoolean(KEY_SHOWN, true).commit() }
    }

    fun dismiss() {
        _pending.value = false
    }

    private fun prefs(context: Context): SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
