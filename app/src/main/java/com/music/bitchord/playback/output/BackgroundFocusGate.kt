package com.music.bitchord.playback.output

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.content.Context
import android.os.Build
import android.os.SystemClock

/**
 * Whether the audio may be handed to another player now.
 *
 * A handover drops audio focus on one player and asks for it on the other. From Android 15 on, an
 * app that is neither on screen nor running a foreground service is refused that request, and the
 * player it was for stops. Android takes the foreground service away from an app the listener
 * restricted in the background, so there the player that already has the focus must carry on alone.
 */
internal object BackgroundFocusGate {
    private const val FIRST_SDK = 35
    private const val FRESH_MS = 250L

    @Volatile private var readAtMs = Long.MIN_VALUE
    @Volatile private var last = true

    fun mayMoveFocus(sdkInt: Int, importance: Int, backgroundRestricted: Boolean): Boolean =
        sdkInt < FIRST_SDK ||
            importance <= RunningAppProcessInfo.IMPORTANCE_FOREGROUND ||
            (importance <= RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE && !backgroundRestricted)

    internal fun shouldRefresh(readAtMs: Long, nowMs: Long, fresh: Boolean): Boolean =
        fresh || readAtMs == Long.MIN_VALUE || nowMs < readAtMs || nowMs - readAtMs >= FRESH_MS

    /** A blend asks on every step, so an answer is kept for a moment unless [fresh] is set for a handover commit. */
    fun mayMoveFocus(context: Context, fresh: Boolean = false): Boolean {
        if (Build.VERSION.SDK_INT < FIRST_SDK) return true
        val now = SystemClock.elapsedRealtime()
        if (shouldRefresh(readAtMs, now, fresh)) {
            // Without an answer, blends stay as they are.
            last = runCatching {
                val process = RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
                val restricted = context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
                mayMoveFocus(Build.VERSION.SDK_INT, process.importance, restricted)
            }.getOrDefault(true)
            readAtMs = now
        }
        return last
    }
}
