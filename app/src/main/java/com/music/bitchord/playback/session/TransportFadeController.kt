package com.music.bitchord.playback.session

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.Player
import kotlin.math.PI
import kotlin.math.cos

/**
 * Smooth volume fade controller for manual play, pause, next, and previous actions.
 *
 * Lives on [SessionPlayer] so in-app buttons, Bluetooth headsets, Wear OS, Android Auto,
 * and lockscreen controls share the exact same behavior without growing `PlaybackService.kt`.
 * Always bypassed when disabled (`0 ms`), when Bit-Perfect output or Cast is active, or
 * when another controller (Crossfade, AutoMix, Quality Upgrade, Sleep Timer) owns volume.
 */
internal class TransportFadeController(
    private val durationMsProvider: () -> Int,
    private val isOutputBypassed: () -> Boolean,
    private val isExternalVolumeOwner: () -> Boolean,
    private val schedule: (delayMs: Long, runnable: Runnable) -> Cancellable = defaultScheduler(),
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
) {
    fun interface Cancellable {
        fun cancel()
    }

    private enum class Mode { NONE, FADE_IN, FADE_OUT_PAUSE, FADE_OUT_SKIP }

    private var activeJob: Cancellable? = null
    private var activeMode: Mode = Mode.NONE
    private var activePlayer: Player? = null
    private var pendingCommit: (() -> Unit)? = null
    private var touchedVolume: Boolean = false

    val hasPendingPause: Boolean get() = activeMode == Mode.FADE_OUT_PAUSE && pendingCommit != null

    fun fadeInPlay(player: Player, startPlayback: () -> Unit) {
        val dur = durationMsProvider().coerceIn(0, MAX_FADE_MS)
        if (dur <= 0 || isOutputBypassed() || isExternalVolumeOwner()) {
            // Only discard a pending pause on explicit play; never drop a pending skip.
            val wasPendingPause = activeMode == Mode.FADE_OUT_PAUSE
            cancelAndRestore(player, commitPending = !wasPendingPause)
            startPlayback()
            return
        }
        val prevMode = activeMode
        val prevCommit = pendingCommit
        cancelPendingOnly()

        if (prevMode == Mode.FADE_OUT_PAUSE) {
            // User tapped Play mid-pause-fade: cancel the pause and smoothly ramp back up.
            val from = player.volume.coerceIn(0f, 1f)
            startPlayback()
            if (from >= 0.99f) {
                finishAtUnity(player)
                return
            }
            val span = (dur * (1f - from)).toLong().coerceAtLeast(STEP_MS)
            startRamp(player, from, 1f, span, Mode.FADE_IN) {
                finishAtUnity(player)
            }
            return
        }

        if (prevMode == Mode.FADE_OUT_SKIP && prevCommit != null) {
            // Never drop a pending skip on Play: execute the skip first, then fade in.
            prevCommit()
            val from = player.volume.coerceIn(0f, 1f)
            startPlayback()
            val span = (dur * (1f - from)).toLong().coerceAtLeast(STEP_MS)
            startRamp(player, from, 1f, span, Mode.FADE_IN) {
                finishAtUnity(player)
            }
            return
        }

        if (player.isPlaying) {
            if (touchedVolume) finishAtUnity(player)
            startPlayback()
            return
        }
        touchedVolume = true
        activePlayer = player
        player.volume = 0f
        startPlayback()
        startRamp(player, 0f, 1f, dur.toLong(), Mode.FADE_IN) {
            finishAtUnity(player)
        }
    }

    fun fadeOutPause(player: Player, commitPause: () -> Unit) {
        val dur = durationMsProvider().coerceIn(0, MAX_FADE_MS)
        if (dur <= 0 || isOutputBypassed() || isExternalVolumeOwner() || !player.playWhenReady) {
            cancelAndRestore(player, commitPending = true)
            commitPause()
            return
        }
        if (activeMode == Mode.FADE_OUT_PAUSE) {
            // Second pause tap while fading out finishes immediately.
            cancelPendingOnly()
            commitPause()
            finishAtUnity(player)
            return
        }
        if (activeMode == Mode.FADE_OUT_SKIP) {
            // Carry out the pending skip before pausing.
            val skip = pendingCommit
            cancelPendingOnly()
            skip?.invoke()
            commitPause()
            finishAtUnity(player)
            return
        }
        cancelPendingOnly()
        val from = player.volume.coerceIn(0f, 1f)
        if (from <= 0.01f) {
            commitPause()
            finishAtUnity(player)
            return
        }
        val span = (dur * from).toLong().coerceAtLeast(STEP_MS)
        touchedVolume = true
        activePlayer = player
        pendingCommit = commitPause
        startRamp(player, from, 0f, span, Mode.FADE_OUT_PAUSE) {
            val action = pendingCommit
            pendingCommit = null
            action?.invoke()
            finishAtUnity(player)
        }
    }

    fun fadeSkip(player: Player, performSkip: () -> Unit) {
        val dur = durationMsProvider().coerceIn(0, MAX_FADE_MS)
        if (dur <= 0 || isOutputBypassed() || isExternalVolumeOwner() || !player.playWhenReady) {
            cancelAndRestore(player, commitPending = true)
            performSkip()
            return
        }
        val halfMs = (dur / 2).coerceIn(MIN_SKIP_HALF_MS, MAX_SKIP_HALF_MS).toLong()
        if (activeMode == Mode.FADE_OUT_SKIP) {
            // Rapid repeated taps execute BOTH the pending skip and the new skip immediately
            // so 2 taps skip 2 tracks without stacking fade-out delays.
            val firstSkip = pendingCommit
            cancelPendingOnly()
            touchedVolume = true
            activePlayer = player
            player.volume = 0f
            firstSkip?.invoke()
            performSkip()
            if (player.playWhenReady && !isOutputBypassed() && !isExternalVolumeOwner()) {
                startRamp(player, 0f, 1f, halfMs, Mode.FADE_IN) {
                    finishAtUnity(player)
                }
            } else {
                finishAtUnity(player)
            }
            return
        }
        if (activeMode == Mode.FADE_OUT_PAUSE) {
            // User skipped while pausing: execute the pause first or skip immediately at unity.
            val pause = pendingCommit
            cancelPendingOnly()
            pause?.invoke()
            finishAtUnity(player)
            performSkip()
            return
        }
        cancelPendingOnly()
        val from = player.volume.coerceIn(0f, 1f)
        touchedVolume = true
        activePlayer = player
        pendingCommit = performSkip
        startRamp(player, from, 0f, halfMs, Mode.FADE_OUT_SKIP) {
            val action = pendingCommit
            pendingCommit = null
            action?.invoke()
            if (player.playWhenReady && !isOutputBypassed() && !isExternalVolumeOwner()) {
                player.volume = 0f
                startRamp(player, 0f, 1f, halfMs, Mode.FADE_IN) {
                    finishAtUnity(player)
                }
            } else {
                finishAtUnity(player)
            }
        }
    }

    /**
     * Cancels any active ramp and restores unity volume. When [commitPending] is true
     * (default), any deferred pause or skip is executed immediately so user intent is
     * never silently dropped. Returns whether a pause was pending and committed.
     */
    fun cancelAndRestore(player: Player? = null, commitPending: Boolean = true): Boolean {
        val wasPendingPause = activeMode == Mode.FADE_OUT_PAUSE && pendingCommit != null
        val deferred = if (commitPending) pendingCommit else null
        cancelPendingOnly()
        val target = player ?: activePlayer
        activePlayer = null
        deferred?.invoke()
        if (touchedVolume) {
            touchedVolume = false
            if (target != null && !isExternalVolumeOwner()) {
                runCatching { target.volume = 1f }
            }
        }
        return commitPending && wasPendingPause
    }

    /**
     * Prepares for a direct seek to a specific queue item: cancels any pending skip fade
     * without firing its stale skip action (so it cannot jump away from the user's explicit
     * target), while still committing any pending pause so pause intent is never lost.
     */
    fun cancelPendingSkip(player: Player? = null) {
        val dropSkip = activeMode == Mode.FADE_OUT_SKIP
        cancelAndRestore(player, commitPending = !dropSkip)
    }

    private fun cancelPendingOnly() {
        activeJob?.cancel()
        activeJob = null
        activeMode = Mode.NONE
        pendingCommit = null
    }

    private fun finishAtUnity(player: Player) {
        activeJob = null
        activeMode = Mode.NONE
        activePlayer = null
        pendingCommit = null
        touchedVolume = false
        if (!isExternalVolumeOwner()) {
            runCatching { player.volume = 1f }
        }
    }

    private fun startRamp(
        player: Player,
        from: Float,
        to: Float,
        durationMs: Long,
        mode: Mode,
        onComplete: () -> Unit,
    ) {
        activeMode = mode
        activePlayer = player
        val startTime = clockMs()
        val safeSpan = durationMs.coerceAtLeast(1L)

        lateinit var step: Runnable
        step = Runnable {
            if (activeMode != mode || activePlayer !== player) return@Runnable
            if (isOutputBypassed() || isExternalVolumeOwner()) {
                cancelAndRestore(player, commitPending = true)
                return@Runnable
            }
            val elapsed = (clockMs() - startTime).coerceAtLeast(0L)
            val progress = (elapsed.toFloat() / safeSpan.toFloat()).coerceIn(0f, 1f)
            val eased = cosineEase(progress)
            val level = (from + (to - from) * eased).coerceIn(0f, 1f)
            runCatching { player.volume = level }
            if (progress >= 1f) {
                activeJob = null
                activeMode = Mode.NONE
                onComplete()
            } else {
                activeJob = schedule(STEP_MS, step)
            }
        }
        activeJob = schedule(STEP_MS, step)
    }

    companion object {
        const val STEP_MS = 16L
        const val MAX_FADE_MS = 1000
        const val MIN_SKIP_HALF_MS = 80
        const val MAX_SKIP_HALF_MS = 350

        internal fun cosineEase(progress: Float): Float {
            val p = progress.coerceIn(0f, 1f)
            return (0.5 - 0.5 * cos(p * PI)).toFloat()
        }

        private fun defaultScheduler(): (Long, Runnable) -> Cancellable {
            val handler = Handler(Looper.getMainLooper())
            return { delayMs, runnable ->
                handler.postDelayed(runnable, delayMs)
                Cancellable { handler.removeCallbacks(runnable) }
            }
        }
    }
}
