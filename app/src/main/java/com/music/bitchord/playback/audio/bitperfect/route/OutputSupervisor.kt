package com.music.bitchord.playback.audio.bitperfect.route

import com.music.bitchord.playback.audio.bitperfect.BitPerfectDriver
import com.music.bitchord.playback.audio.bitperfect.BitPerfectTransportException
import com.music.bitchord.playback.audio.bitperfect.FailureKind

/**
 * The recovery ladder for one sink: walks a [RoutePlan], remembers what failed,
 * and never tries a failed candidate twice within a stream, even after its
 * [RouteMemory] entry has expired. The proof that a candidate works is the
 * transport's own progress watchdog; its verdict arrives at [recordFailure].
 */
internal class OutputSupervisor(private val memory: RouteMemory) {
    private val failed = HashSet<RouteCandidate>()
    private var plan: RoutePlan? = null
    private var current: RouteCandidate? = null
    private var routeLosses = 0

    /** The highest-priority output that was passed over, if any. */
    @Volatile var note: RouteSkip? = null
        private set

    @Synchronized
    fun newStream() {
        failed.clear()
        routeLosses = 0
        plan = null
        current = null
        note = null
    }

    /**
     * Opens the first candidate that will, or throws the first reason none did.
     * A failure that took the DAC ends the call at once: it is thrown still
     * marked [BitPerfectTransportException.awaitsHandback] when candidates
     * remain, for the caller to ask again once Android has the DAC back.
     */
    @Synchronized
    fun <T> open(plan: RoutePlan, factory: (RouteCandidate) -> T): T {
        this.plan = plan
        current = null
        val passedOver = mutableListOf<RouteSkip>()
        var firstError: BitPerfectTransportException? = null
        for (step in plan.steps) {
            when (step) {
                is RouteStep.Skip -> passedOver += step.skip
                is RouteStep.Try -> {
                    val candidate = step.candidate
                    if (candidate in failed) {
                        passedOver += skipOf(candidate, memory.blocked(candidate) ?: SkipReason.FAILED)
                        continue
                    }
                    try {
                        val opened = factory(candidate)
                        current = candidate
                        note = passedOver.firstOrNull { !it.isAnsweredBy(candidate) }
                        return opened
                    } catch (error: BitPerfectTransportException) {
                        if (error.retrySame) throw error
                        failed += candidate
                        memory.record(candidate, error.kind)
                        passedOver += skipOf(candidate, RouteMemory.reasonFor(error.kind))
                        if (error.awaitsHandback) {
                            note = passedOver.first()
                            if (hasRemaining(plan)) throw error
                            throw BitPerfectTransportException(error.message.orEmpty(), error, error.kind)
                        }
                        firstError = firstError ?: error
                    }
                }
            }
        }
        note = passedOver.firstOrNull()
        throw firstError ?: BitPerfectTransportException("format", kind = FailureKind.FORMAT_REJECTED)
    }

    /** Condemns the open candidate. True when the plan still holds another to try. */
    @Synchronized
    fun recordFailure(kind: FailureKind): Boolean {
        val candidate = current ?: return false
        current = null
        if (kind == FailureKind.ROUTE_CHANGED && routeLosses < MAX_ROUTE_LOSSES) {
            // The output went away (a DAC re-enumerating); it did not misbehave, so
            // it is neither condemned for this stream nor blocked for 30 seconds.
            routeLosses++
            return true
        }
        failed += candidate
        memory.record(candidate, kind)
        note = note ?: skipOf(candidate, RouteMemory.reasonFor(kind))
        return plan?.let(::hasRemaining) == true
    }

    private companion object {
        /** Route losses forgiven per stream; a route that keeps vanishing is a fault. */
        const val MAX_ROUTE_LOSSES = 2
    }

    private fun hasRemaining(plan: RoutePlan) =
        plan.candidates.any { it !in failed && memory.blocked(it) == null }

    private fun RouteSkip.isAnsweredBy(candidate: RouteCandidate) =
        candidate.convert && driver == candidate.driver && reason == SkipReason.UNSUPPORTED

    private fun skipOf(candidate: RouteCandidate, reason: SkipReason) = RouteSkip(
        candidate.driver, reason, candidate.bits.takeIf { candidate.driver == BitPerfectDriver.DIRECT_PCM },
    )
}
