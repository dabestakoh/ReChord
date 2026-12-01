package com.music.bitchord.playback.output

/**
 * What to do when the audio output itself fails. The track is not at fault, so
 * it is never skipped for this: the same output is tried again, then Android's
 * own choice of output, then playback waits for the listener or a new output.
 */
internal class AudioErrorRecovery(private val clock: () -> Long) {
    enum class Step { RETRY, SYSTEM_DEFAULT, STOP }

    private var failures = 0
    private var lastAtMs = 0L

    @Synchronized
    fun next(): Step {
        val now = clock()
        if (failures > 0 && now - lastAtMs > QUIET_MS) failures = 0
        lastAtMs = now
        failures++
        return when (failures) {
            1 -> Step.RETRY
            2 -> Step.SYSTEM_DEFAULT
            else -> Step.STOP
        }
    }

    /** A new output starts with a clean record. */
    @Synchronized
    fun reset() {
        failures = 0
    }

    companion object {
        const val QUIET_MS = 10_000L

        /** Media3's audio track error codes are the 5000s. */
        fun isOutputError(errorCode: Int): Boolean = errorCode in 5000..5999
    }
}
