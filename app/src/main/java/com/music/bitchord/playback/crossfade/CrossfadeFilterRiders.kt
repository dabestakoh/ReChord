@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.music.bitchord.playback.crossfade

import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.BASS_SWAP_HZ
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.BASS_SWAP_WIDTH
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.BLEND_ENTRY_CLASH_HIGH_PASS_HZ
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.BLEND_ENTRY_HIGH_PASS_HZ
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.BLEND_EXIT_CLASH_LOW_PASS_HZ
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.BLEND_EXIT_FROM
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.BLEND_EXIT_LOW_PASS_HZ
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.EASE_FALLBACK_STEP_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.ECHO_DECAY
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.ECHO_LEVEL
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.ENTRY_HIGH_PASS_HZ
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.ENTRY_OPEN_BY
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.ENTRY_SHAPE
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.FALLBACK_HANDOFF_ENTRY_HZ
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.FALLBACK_HANDOFF_FLOOR_HZ
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.FALLBACK_HANDOFF_SHAPE
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.FILTER_ENTRY_HZ
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.FILTER_FALL_SHAPE
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.FILTER_FLOOR_HZ
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.FILTER_RISE_SHAPE
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.FILTER_SWEEP_SHAPE
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOCK_DEADBAND_SECONDS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOCK_IN_PHASE_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOCK_MAX_BEATS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOCK_SAMPLES
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOCK_SETTLE_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOCK_UNTIL
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.MAX_NUDGE_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.MAX_TOTAL_SPEED_UP
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.NUDGE
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.SPEED_CHANGE_EPSILON
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.SPEED_NOTCH_HOLD_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.SPEED_NOTCH_STEPS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.SPEED_NOTCH_STEP_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.TEMPO_STEP_PER_BEAT
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.VOCAL_SAFE_ENTRY_HIGH_PASS_HZ
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.VOCAL_SAFE_EXIT_SHAPE
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.VOCAL_SAFE_FALL_SHAPE
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.VOCAL_SAFE_RISE_SHAPE
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.VOCAL_SEPARATION_FLOOR_HZ
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.VOCAL_SEPARATION_HIGH_PASS_HZ


import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.music.bitchord.data.AppDiagnostics
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.AutomixLiveStatus
import com.music.bitchord.data.settings.AutomixPerformanceMode
import com.music.bitchord.data.settings.AutomixStylePreset
import com.music.bitchord.data.settings.resolveFadeLiveStatus
import com.music.bitchord.data.settings.resolveLoopLiveStatus
import com.music.bitchord.data.settings.MixBlend
import com.music.bitchord.data.settings.MixDeck
import com.music.bitchord.data.settings.MixTransitionView
import com.music.bitchord.playback.audio.bitperfect.BitPerfectOutput
import com.music.bitchord.data.settings.SmartAnalysis
import com.music.bitchord.data.settings.TrackAnalysisState
import com.music.bitchord.data.settings.TransitionWindow
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.model.QueueEntryIdentity
import com.music.bitchord.playback.loopmix.LoopMixPort
import com.music.bitchord.playback.loopmix.LoopMixRenderer
import com.music.bitchord.playback.loopmix.LoopMixSession
import com.music.bitchord.playback.loopmix.LoopRegion
import com.music.bitchord.playback.output.BackgroundFocusGate
import com.music.bitchord.playback.smart.AutomixOptions
import com.music.bitchord.playback.smart.CrossfadeMode
import com.music.bitchord.playback.smart.LoopMix
import com.music.bitchord.playback.smart.FILTER_ECHO_AT
import com.music.bitchord.playback.smart.FilterTransitionVariant
import com.music.bitchord.playback.smart.MixWaveform
import com.music.bitchord.playback.smart.TrackAnalysis
import com.music.bitchord.playback.smart.TransitionPlan
import com.music.bitchord.playback.smart.TransitionStyle
import com.music.bitchord.playback.smart.TransitionTrackInfo
import com.music.bitchord.playback.smart.echoTailSeconds
import com.music.bitchord.playback.smart.harmonicCompatibilityScore
import com.music.bitchord.playback.smart.planTransition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import java.util.Locale


/**
 * Aims the incoming filter at [incomingAt] and the outgoing one at
 * [outgoingAt]: each the point in the blend its sink is processing *now*,
 * which is seconds past the point being heard — see
 * [TransitionFilterProcessor.leadUs]. Driving both off the heard progress,
 * as this used to, left every filter move seconds late: the incoming track
 * played its first seconds unfiltered, and the entry filter was still
 * lifting after the faders had finished.
 *
 * One style pass when the two agree, two masked passes when they don't —
 * a handful of `pow`s either way. [outgoingAt] is null for the arming
 * case, where the outgoing sink has not reached the blend yet and must be
 * left open.
 */
internal fun CrossfadeController.rideFilters(incomingAt: Float, outgoingAt: Float?) {
    if (outgoingAt == incomingAt) {
        rideStyle(incomingAt)
        return
    }
    // Incoming first: the few progress-independent branches that open both
    // filters agree with themselves, and the outgoing pass after this one
    // then has the last word on its own side.
    aimOutgoing = false
    rideStyle(incomingAt)
    aimOutgoing = true
    if (outgoingAt == null) return
    aimIncoming = false
    rideStyle(outgoingAt)
    aimIncoming = true
}

/**
 * Renders the plan's [TransitionStyle] as filtering across the blend.
 *
 * The gain curve is the same equal-power pair for every style — this is
 * what makes them sound different from each other, and it is the whole of
 * CrossfadeController.Phase 4. Driven off the same `progress` as the gains so the two stay
 * locked: a pause parks the filter exactly where it parks the fade.
 */
internal fun CrossfadeController.rideStyle(progress: Float) {
    when (render.style) {
        TransitionStyle.DJ_FILTER -> when (render.filterVariant) {
            FilterTransitionVariant.BASS_HANDOFF -> rideFallbackBassHandoff(progress)
            FilterTransitionVariant.HPF_WASH -> rideHpfWash(progress)
            FilterTransitionVariant.DROP_CUT -> rideDropCut(progress)
            FilterTransitionVariant.SWEEP,
            FilterTransitionVariant.ECHO_RIDE,
            -> rideFilterSweep(progress)
        }
        TransitionStyle.DJ_BLEND ->
            if (render.bassSwap) rideBassSwap(progress) else rideVocalSeparation(progress)
        // GAPLESS is an album being played through, where any filtering would
        // be an edit the record didn't ask for — so it stays open whatever
        // the material does.
        TransitionStyle.GAPLESS -> filters.open()
        // EQUAL_POWER used to be defined the same way: the bottom tier,
        // reached because the evidence was too weak to justify anything more
        // opinionated, therefore don't touch the spectrum.
        //
        // That conflated two different kinds of evidence. The tier is decided
        // by tempo and beat confidence; whether both tracks are singing is
        // measured by a separate model that doesn't depend on either. A pair
        // can have useless tempo evidence — dropping it to this tier — and a
        // perfectly good vocal mask on both sides saying they collide. Every
        // one of those transitions was rendered as a plain crossfade with two
        // full vocals over each other, because the weak half of the evidence
        // was silencing the strong half.
        TransitionStyle.EQUAL_POWER -> rideVocalSeparation(progress)
    }
    if (render.echo) rideEchoOut(progress)
}

/**
 * Echo out, over whatever the style did to the outgoing side: that track
 * stays open — an echo of a muffled signal is only mud — with its low end
 * handed off on the echo beat, the send opening across the beat before it,
 * and the dry signal killed on it. After that only the repeats are left,
 * ringing over the incoming track.
 *
 * Left alone before the send opens, so the echo stage is not even engaged
 * — not a sample touched — until the beat that feeds it.
 */
internal fun CrossfadeController.rideEchoOut(progress: Float) {
    val p = progress.toDouble()
    val handover = ((p - (render.echoAt - render.swapWidth)) / render.swapWidth).coerceIn(0.0, 1.0)
    tracks.outgoing(TransitionFilterProcessor.OPEN_HZ, bassCutoff(handover))
    if (p < render.echoFrom) return
    val send = if (p >= render.echoAt) 0.0 else (p - render.echoFrom) / (render.echoAt - render.echoFrom)
    tracks.outgoingEcho(render.echoSecondsF, send.toFloat(), echoDry(progress))
}

/** The outgoing dry level in an echo out: whole until the echo beat, gone a fraction of a beat after. */
internal fun CrossfadeController.echoDry(progress: Float): Float =
    (1.0 - ((progress - render.echoAt) / render.echoKill).coerceIn(0.0, 1.0)).toFloat()

/**
 * How loud the outgoing track actually is at [progress] — uncapped, since
 * an echo tail runs past the end of the blend — for the headroom trim: its
 * fader, or with an echo out, where the fader stays up for the repeats and
 * the chain does the fading, the louder of its dry signal and its repeats.
 * The repeats sum with a full-level incoming track in the platform mixer
 * just as a dry signal would.
 */
internal fun CrossfadeController.outgoingLevel(progress: Float, wallSpan: Float): Float {
    if (!render.echo) return mixFall(progress)
    val sinceEcho = (progress - render.echoAt.toFloat()) * wallSpan
    val repeats = if (sinceEcho > 0f) sinceEcho / (render.echoSecondsF * 1000f) else 0f
    val wet = if (sinceEcho > 0f) ECHO_LEVEL * ECHO_DECAY.pow(repeats) else 0f
    return maxOf(echoDry(progress), wet)
}

/**
 * The minimum intervention: pull two colliding vocals apart, and otherwise
 * leave the spectrum alone.
 *
 * Not a filter ride. [rideFilterSweep] is a *style* — a gesture chosen for a
 * pair that cannot be blended flat, driving to [FILTER_FLOOR_HZ] and taking
 * the outgoing track somewhere distant. This is damage control on a pair that
 * was going to be crossfaded plainly, and it has to stay subtle enough that a
 * listener notices the absence of the clash rather than the presence of a
 * filter. So it works the same way — complementary bands, outgoing losing its
 * top while the incoming enters with its body lifted — over a much shorter
 * distance, and only as far as the measured collision justifies.
 *
 * Zero overlap leaves both sides open, which is exactly what these styles did
 * before, so nothing changes for a pair that doesn't collide or for either
 * track lacking a vocal mask.
 */
internal fun CrossfadeController.rideVocalSeparation(progress: Float) {
    val amount = render.vocalOverlap.coerceIn(0.0, 1.0)
    if (amount <= 0.0) {
        filters.open()
        return
    }
    val open = TransitionFilterProcessor.OPEN_HZ.toDouble()
    // Both endpoints scaled by the collision, so a marginal clash is nudged
    // and a full one is properly separated, rather than everything getting
    // the same treatment at different speeds.
    val floor = glide(open, VOCAL_SEPARATION_FLOOR_HZ, amount)
    tracks.outgoing(
        glide(open, floor, progress.toDouble().pow(FILTER_SWEEP_SHAPE)).toFloat(),
        TransitionFilterProcessor.OFF_HZ,
    )
    tracks.incoming(
        TransitionFilterProcessor.OPEN_HZ,
        entryHighPass(progress, amount, VOCAL_SEPARATION_HIGH_PASS_HZ, ENTRY_OPEN_BY),
    )
}

/**
 * Pulls the outgoing track behind a closing low-pass while the incoming one
 * arrives with its body lifted out, for a pair too far apart in tempo to
 * blend flat.
 *
 * ## Why both sides are filtered
 *
 * The first version filtered only the outgoing track, and squared the
 * progress so that the sweep was spent almost entirely in the second half.
 * Both halves of that were wrong for the same reason: at the midpoint the
 * outgoing cutoff was still at 6.9kHz — wide open across the whole vocal
 * range — and the incoming track was explicitly set to no filtering at all.
 * So for the entire first half of every transition, two complete vocals
 * played over each other at comparable level, and the only thing
 * distinguishing them was gain. That is what a plain crossfade sounds like,
 * which is the one thing this is meant not to be.
 *
 * What a DJ does instead is hand the midrange over rather than double it:
 * the outgoing track starts losing its top the moment the blend begins, and
 * the incoming one enters high-passed — hats and presence only, no vocal
 * body — opening out as the outgoing track darkens. The two occupy
 * complementary bands through the middle of the blend and never compete for
 * the range a voice lives in.
 *
 * [FILTER_SWEEP_SHAPE] is what replaces the squaring: front-loaded now, so
 * the outgoing track's top is gone within the first tenth of the blend
 * rather than somewhere past the midpoint. What keeps that from gutting the
 * track being left is [FILTER_FLOOR_HZ] — the ride settles onto a 300Hz bed
 * and stays there — not restraint in the early travel, which is the part the
 * listener reads as the transition happening at all.
 */
internal fun CrossfadeController.rideFilterSweep(progress: Float) {
    val sweep = render.filterSweep.coerceIn(0.0, 1.0)
    if (sweep <= 0.0) {
        filters.open()
        return
    }
    // Both ends scaled by [filterSweep], so a partial sweep engages less
    // sharply *and* stops short of the floor rather than crawling the same
    // distance more slowly.
    val open = TransitionFilterProcessor.OPEN_HZ.toDouble()
    val entry = glide(open, FILTER_ENTRY_HZ, sweep)
    val floor = glide(open, FILTER_FLOOR_HZ, sweep)
    val cutoff = glide(entry, floor, progress.toDouble().pow(FILTER_SWEEP_SHAPE))
    val entryCorner = entryHighPass(
        progress,
        sweep,
        glide(ENTRY_HIGH_PASS_HZ, VOCAL_SAFE_ENTRY_HIGH_PASS_HZ, render.clash),
        render.vocalEntryOpenBy,
    )
    // Classic and advanced alike: two tempi that don't match are two kicks that flam, and the 300Hz bed
    // keeps the outgoing kick whole. So the low end still changes hands
    // once, on a beat — only one kick is ever playing.
    val handover = ((progress - (render.filterSwapAt - render.swapWidth)) / render.swapWidth).coerceIn(0.0, 1.0)
    tracks.outgoing(cutoff.toFloat(), bassCutoff(handover))
    tracks.incoming(TransitionFilterProcessor.OPEN_HZ, maxOf(entryCorner, bassCutoff(1.0 - handover)))
}

/**
 * A compact fallback move for unmatched grids: keep the mids recognisable,
 * remove the two kicks from each other's way, then darken the outgoing deck
 * as the incoming low end takes over. This is deliberately a different
 * gesture from the long filter sweep and uses the same two filter stages.
 */
internal fun CrossfadeController.rideFallbackBassHandoff(progress: Float) {
    val p = progress.toDouble()
    val handover = ((p - (render.filterSwapAt - render.swapWidth)) / render.swapWidth).coerceIn(0.0, 1.0)
    val exitAmount = ((p - render.filterSwapAt) / (1.0 - render.filterSwapAt)).coerceIn(0.0, 1.0)
    val handoffTone = glide(
        TransitionFilterProcessor.OPEN_HZ.toDouble(),
        FALLBACK_HANDOFF_FLOOR_HZ,
        exitAmount.pow(FALLBACK_HANDOFF_SHAPE),
    )
    // If timed masks found two singers, start clearing the outgoing vocal
    // range immediately instead of waiting for the bass exchange.
    val vocalTone = glide(
        TransitionFilterProcessor.OPEN_HZ.toDouble(),
        VOCAL_SEPARATION_FLOOR_HZ,
        render.clash * p.pow(VOCAL_SAFE_EXIT_SHAPE),
    )
    val outgoingTone = minOf(handoffTone, vocalTone).toFloat()
    val incomingEntry = entryHighPass(
        progress,
        1.0,
        glide(FALLBACK_HANDOFF_ENTRY_HZ, VOCAL_SAFE_ENTRY_HIGH_PASS_HZ, render.clash),
        render.vocalEntryOpenBy,
    )
    tracks.outgoing(outgoingTone, bassCutoff(handover))
    tracks.incoming(TransitionFilterProcessor.OPEN_HZ, maxOf(incomingEntry, bassCutoff(1.0 - handover)))
}

/**
 * True DJ High-Pass Tension Wash ("Rise"): sweeps the outgoing track upward
 * into an airy shimmer while holding incoming low-end back until the drop,
 * then releases full-range energy on the arriving downbeat.
 */
internal fun CrossfadeController.rideHpfWash(progress: Float) {
    val p = progress.toDouble()
    val sweep = render.filterSweep.coerceIn(0.0, 1.0)
    val washHighPass = glide(
        TransitionFilterProcessor.OFF_HZ.toDouble(),
        3_200.0,
        sweep * p.pow(0.85),
    ).toFloat()
    val incomingEntry = entryHighPass(
        progress,
        sweep,
        glide(600.0, VOCAL_SAFE_ENTRY_HIGH_PASS_HZ, render.clash),
        render.vocalEntryOpenBy,
    )
    val handover = ((p - (render.filterSwapAt - render.swapWidth)) / render.swapWidth).coerceIn(0.0, 1.0)
    tracks.outgoing(TransitionFilterProcessor.OPEN_HZ, maxOf(washHighPass, bassCutoff(handover)))
    tracks.incoming(TransitionFilterProcessor.OPEN_HZ, maxOf(incomingEntry, bassCutoff(1.0 - handover)))
}

/**
 * Tight, high-impact downbeat drop-cut: lifts outgoing low/mid weight quickly
 * as the echo tail engages, and opens incoming full-range right on the cut.
 */
internal fun CrossfadeController.rideDropCut(progress: Float) {
    val p = progress.toDouble()
    val liftHighPass = glide(
        TransitionFilterProcessor.OFF_HZ.toDouble(),
        1_800.0,
        p.pow(0.65),
    ).toFloat()
    val incomingEntry = entryHighPass(progress, 0.8, 420.0, render.entryOpenBy)
    tracks.outgoing(TransitionFilterProcessor.OPEN_HZ, liftHighPass)
    tracks.incoming(TransitionFilterProcessor.OPEN_HZ, incomingEntry)
}

/**
 * Where the incoming track's high-pass sits at [progress].
 *
 * Rides from [topHz] down to nothing by [openBy] of the fade, so the track
 * is whole well before it is alone — the filter is there to keep it out of
 * the outgoing vocal's way during the overlap, not to colour the track the
 * listener is left with. [amount] scales the whole gesture, so a partial
 * sweep lifts proportionally less out.
 *
 * [ENTRY_SHAPE] is why the descent isn't linear. A geometric glide runs from
 * [TransitionFilterProcessor.OFF_HZ] to [topHz], and the bottom half of that
 * range is sub-bass nobody hears a filter in: measured, a plain ride was
 * down to 123Hz by a third of the way through, which is to say doing nothing
 * at all for two thirds of the overlap. The exponent spends the travel where
 * a voice actually is — 772Hz at a sixth of the way in, 436Hz at a third —
 * and still arrives at fully open on time.
 */
internal fun CrossfadeController.entryHighPass(progress: Float, amount: Double, topHz: Double, openBy: Double): Float {
    val remaining = (1.0 - progress / openBy).coerceIn(0.0, 1.0)
    return glide(TransitionFilterProcessor.OFF_HZ.toDouble(), topHz, amount * remaining.pow(ENTRY_SHAPE))
        .toFloat()
}

/**
 * Geometric interpolation between two cutoffs: [amount] 0 gives [from], 1
 * gives [to].
 *
 * Geometric rather than linear because pitch is logarithmic — a cutoff
 * moving in equal Hz steps sounds like it lurches through the bottom of its
 * range and crawls through the top.
 */
internal fun CrossfadeController.glide(from: Double, to: Double, amount: Double): Double =
    from * (to / from).pow(amount.coerceIn(0.0, 1.0))

/**
 * Hands the low end from one track to the other, once, at the beat the
 * planner chose.
 *
 * Below [BASS_SWAP_HZ] exactly one track is present at any instant: the
 * incoming track arrives with its low end lifted out, and takes it over as
 * the outgoing track's is lifted in turn. Ramped over [BASS_SWAP_WIDTH] of
 * the fade rather than switched, because a 24 dB/octave filter appearing in
 * one buffer is a transient of its own.
 *
 * The midrange is handled far more lightly than in [rideFilterSweep] but is
 * no longer left alone, which it was. This style is chosen for pairs that
 * are beat-matched and close in tempo, so the two tracks are *meant* to
 * sound simultaneous — but "simultaneous" and "two lead vocals at once" are
 * not the same thing, and only the bass was ever being separated. So the
 * incoming track still enters with its body lifted, over a shorter window
 * and from a lower corner, and the outgoing track loses its top in the last
 * half, where it is already quiet enough that the change reads as it
 * receding rather than as an effect.
 */
internal fun CrossfadeController.rideBassSwap(progress: Float) {
    // 0 before the swap window, 1 after it: how much of the low end has
    // changed hands. Classically a window centred on the swap; advanced,
    // half a beat that ends on it, so the new kick arrives on the one.
    val handover = ((progress - render.swapFrom) / render.swapWidth).coerceIn(0.0, 1.0)
    // The incoming track's own low end is already being held out by the
    // swap, so whichever corner sits higher is the one doing the work.
    // Scaled up by however much the two are actually singing over each other.
    // A blend is chosen for pairs on a shared grid, which is the case where
    // nothing about the arrangement separates two lead vocals — they sit in
    // the same bar and the same range for the whole overlap — so the fixed
    // corner that was here handled a marginal collision and a head-on one
    // identically. At full collision the entry corner reaches
    // [BLEND_ENTRY_CLASH_HIGH_PASS_HZ] and holds longer.
    val clash = render.vocalOverlap.coerceIn(0.0, 1.0)
    val entry = maxOf(
        bassCutoff(1.0 - handover),
        entryHighPass(
            progress,
            1.0,
            glide(BLEND_ENTRY_HIGH_PASS_HZ, BLEND_ENTRY_CLASH_HIGH_PASS_HZ, clash),
            render.blendEntryOpenBy,
        ),
    )
    tracks.incoming(TransitionFilterProcessor.OPEN_HZ, entry)
    tracks.outgoing(blendExitLowPass(progress, clash), bassCutoff(handover))
}

/**
 * The outgoing track's low-pass through a beat-matched blend: open until
 * [BLEND_EXIT_FROM], then closing to [BLEND_EXIT_LOW_PASS_HZ] by the end.
 *
 * Deliberately shallow. Enough to take the air and the sibilance off a voice
 * that is on its way out, so it stops competing with the one arriving;
 * nowhere near the [FILTER_FLOOR_HZ] that [rideFilterSweep] drives to, which
 * would contradict the reason this style was chosen.
 *
 * [clash] both starts it earlier and takes it further, because "shallow" is
 * the right default and the wrong answer for two choruses landing together.
 */
internal fun CrossfadeController.blendExitLowPass(progress: Float, clash: Double): Float {
    val from = render.blendExitFrom
    val amount = ((progress - from) / (1.0 - from)).coerceIn(0.0, 1.0)
    val floor = glide(BLEND_EXIT_LOW_PASS_HZ, BLEND_EXIT_CLASH_LOW_PASS_HZ, clash)
    return glide(TransitionFilterProcessor.OPEN_HZ.toDouble(), floor, amount).toFloat()
}

/** [amount] 0 leaves the low end alone; 1 lifts it out entirely. */
internal fun CrossfadeController.bassCutoff(amount: Double): Float =
    glide(TransitionFilterProcessor.OFF_HZ.toDouble(), BASS_SWAP_HZ, amount).toFloat()

/**
 * Whether the transition in flight is doing something a plain crossfade
 * could not — which is what [AppSettings.smartMixInProgress] promises the
 * listener when it lights the scrubber up.
 *
 * Any one of three things qualifies, because they are the three things
 * analysis buys: a style that filters or swaps bass, an incoming track cued
 * into its arrangement instead of its first frame, or a tempo stretch. The
 * case this exists to exclude is the fallback — an unanalysed pair, cued at
 * 0:00, fading equal-power — which is indistinguishable from what the app
 * did before Automix existed and would be a lie to advertise.
 */
internal fun CrossfadeController.isRealMix(): Boolean = smartFadeActive && (
    render.style == TransitionStyle.DJ_BLEND ||
        render.style == TransitionStyle.DJ_FILTER ||
        incomingCueTimeMs > 0L ||
        incomingPlaybackRate != 1.0 ||
        outgoingPlaybackRate != 1.0
    )

/** Equal-power pair: [riseGain]² + [fallGain]² = 1, so the blend never dips. */
internal fun CrossfadeController.riseGain(progress: Float): Float =
    sin(progress.coerceIn(0f, 1f) * PI.toFloat() / 2f)

internal fun CrossfadeController.fallGain(progress: Float): Float =
    cos(progress.coerceIn(0f, 1f) * PI.toFloat() / 2f)

/**
 * The incoming fader for the blend in flight. Classic Automix — and every
 * non-DJ style — is the equal-power [riseGain]. Advanced, each style gets
 * the curve a DJ would ride it on, with the filters doing the separating:
 *  - a bass-swap blend has the incoming fader fully up by the swap
 *    ("both faders up"), backed off toward equal power as far as the two
 *    vocals collide;
 *  - a filter ride brings it up a little early, behind its high-pass.
 *
 * [headroomFor] keeps two faders at full from summing past full scale.
 */
internal fun CrossfadeController.mixRise(progress: Float): Float {
    if (!render.advanced) return riseGain(progress)
    val styled = when (render.style) {
        TransitionStyle.DJ_BLEND ->
            if (render.bassSwap) held(riseGain(progress), riseGain(progress / render.swapAtF)) else riseGain(progress)
        // One smooth pair for every filter gesture: the filters are what
        // tell the variants apart, and the low end changes hands on a beat
        // in all of them, so no fader needs to sit at full to make room.
        TransitionStyle.DJ_FILTER -> riseGain(progress.pow(FILTER_RISE_SHAPE))
        else -> riseGain(progress)
    }
    val vocalSafe = riseGain(progress.pow(VOCAL_SAFE_RISE_SHAPE))
    return styled + (vocalSafe - styled) * render.clash.toFloat()
}

/**
 * The outgoing fader, [mixRise]'s partner: held at full in a blend until
 * [CrossfadeController.Render.fallFrom] — the swap, but never past the midpoint or within a
 * bar of the end — and a smooth fall in a filter ride, where the closing
 * low-pass is already taking it away.
 */
internal fun CrossfadeController.mixFall(progress: Float): Float {
    if (!render.advanced) return fallGain(progress)
    // The fader carries the repeats too, so an echo out leaves it up and
    // fades the dry signal in the chain instead — see [rideEchoOut].
    if (render.echo) return 1f
    val styled = when (render.style) {
        TransitionStyle.DJ_BLEND -> {
            if (!render.bassSwap) {
                fallGain(progress)
            } else {
                val from = render.fallFrom
                held(fallGain(progress), if (progress <= from) 1f else fallGain((progress - from) / (1f - from)))
            }
        }
        TransitionStyle.DJ_FILTER -> fallGain(progress.pow(FILTER_FALL_SHAPE))
        else -> fallGain(progress)
    }
    val vocalSafe = fallGain(progress.pow(VOCAL_SAFE_FALL_SHAPE))
    return styled + (vocalSafe - styled) * render.clash.toFloat()
}

/** [dj] as far as [CrossfadeController.Render.holdFaders] allows, the rest of the way back toward [plain]. */
internal fun CrossfadeController.held(plain: Float, dj: Float): Float = plain + (dj - plain) * render.holdFaders

// ---- CrossfadeController.Phase lock ---------------------------------------------------------

/**
 * Keeps the incoming track's beats on the outgoing track's, the way a DJ
 * rides the jog wheel: measure how far apart the two beats are, then run the
 * incoming track a few percent fast or slow for just long enough to close
 * the gap.
 *
 * The incoming track starts on a 40ms arming tick plus however long its
 * player takes to start, so it lands anything up to tens of milliseconds
 * off the beat — the "galloping" of a bad mix. Nothing measured or
 * corrected that before.
 *
 * Pulsed rather than continuous on purpose. A speed change is only heard
 * once the audio already buffered ahead has played out, so a controller
 * that reacted to every reading would keep correcting an error it had
 * already fixed and oscillate. A pulse of known size and length moves the
 * incoming track by exactly the measured error however late it lands, and
 * the lock then waits [LOCK_SETTLE_MS] before measuring again. Readings are
 * taken [LOCK_SAMPLES] at a time and the median used, because a player's
 * reported position jitters by about as much as the error being fixed.
 *
 * No new processing: this is the same speed control the beatmatch stretch
 * already runs through, moved briefly.
 */
internal fun CrossfadeController.holdPhase(out: ExoPlayer, into: ExoPlayer, progress: Float) {
    val now = SystemClock.elapsedRealtime()
    if (nudgeUntil != 0L) {
        // A pause mid-pulse ends it early; the next reading picks up the rest.
        if (now < nudgeUntil && into.isPlaying) return
        nudgeUntil = 0L
        into.setPlaybackSpeed(incomingBaseSpeed())
        lockQuietUntil = now + LOCK_SETTLE_MS
        lockCount = 0
        return
    }
    // Once the outgoing track is on its way out its beat stops mattering.
    if (progress >= LOCK_UNTIL || now < lockQuietUntil) return
    if (!out.isPlaying || !into.isPlaying) {
        lockCount = 0
        return
    }
    val error = phaseError(out, into)
    if (error.isNaN()) return
    lockErrors[lockCount++] = error
    if (lockCount < LOCK_SAMPLES) return
    lockCount = 0
    lockErrors.sort()
    val median = lockErrors[LOCK_SAMPLES / 2]
    if (abs(median) < LOCK_DEADBAND_SECONDS) {
        lockQuietUntil = now + LOCK_IN_PHASE_MS
        return
    }
    val base = incomingBaseSpeed()
    // Ahead slows down, behind speeds up; the pulse lasts as long as it
    // takes that offset in speed to cover the error.
    // Speeding up is capped so a nudge stacked on a large stretch never
    // takes the incoming track past [MAX_TOTAL_SPEED_UP].
    val factor = if (median > 0) {
        1f - NUDGE
    } else {
        minOf(1f + NUDGE, (MAX_TOTAL_SPEED_UP / incomingPlaybackRate).toFloat())
    }
    if (factor <= 1f && median < 0) return
    into.setPlaybackSpeed(base * factor)
    nudgeUntil = now + (abs(median) / (base * abs(factor - 1f)) * 1000).roundToLong().coerceIn(1L, MAX_NUDGE_MS)
}

internal fun CrossfadeController.incomingBaseSpeed(): Float = (AppSettings.playbackSpeed.value * incomingPlaybackRate).toFloat()

/**
 * How far the incoming beat sits ahead (positive) or behind the outgoing
 * one, in incoming-timeline seconds, or NaN when either has no grid or
 * the two are too far apart for this to be a phase error rather than a
 * grid disagreement.
 *
 * Read in outgoing seconds so the two grids compare directly: the incoming
 * one is divided by the stretch. Wrapped to the shorter of the two beats,
 * so a track counted at half or double time against the other still
 * locks on the shared pulse.
 */
internal fun CrossfadeController.phaseError(out: ExoPlayer, into: ExoPlayer): Double {
    if (!beatAt(outgoingAnalysis, positionMs(out) / 1000.0)) return Double.NaN
    val outSince = beatScratch[0]
    val outBeat = beatScratch[1]
    if (!beatAt(incomingAnalysis, positionMs(into) / 1000.0)) return Double.NaN
    val rate = mediaRatio
    val period = minOf(outBeat, beatScratch[1] / rate)
    var diff = (beatScratch[0] / rate - outSince) % period
    if (diff > period / 2) diff -= period else if (diff < -period / 2) diff += period
    if (abs(diff) > period * LOCK_MAX_BEATS) return Double.NaN
    return diff * rate
}

/**
 * Where [positionSec] falls in [analysis]'s beat: seconds past the last
 * beat into [beatScratch]`[0]`, that beat's length into `[1]`. False when
 * the track has no grid at all.
 *
 * Beats are counted within the bar the analyzer's downbeats bound, not off
 * one constant interval from the first beat, so a track that drifts still
 * reads its own local beat rather than one that slid minutes ago.
 */
internal fun CrossfadeController.beatAt(analysis: TrackAnalysis, positionSec: Double): Boolean {
    // The tempo is the authority. A stored beat interval that disagrees with
    // it by more than a quarter is not a beat — a head-only analysis was seen
    // carrying one of 24.7s on a 127 BPM track, which stopped the scrubber's
    // pulse dead for the rest of the blend.
    val fromTempo = if (analysis.bpm > 0.0) 60.0 / analysis.bpm else 0.0
    val interval = analysis.beatInterval
    val nominal = when {
        interval > 0.0 && (fromTempo <= 0.0 || abs(interval / fromTempo - 1.0) < 0.25) -> interval
        fromTempo > 0.0 -> fromTempo
        else -> return false
    }
    val downbeats = analysis.downbeats
    val next = downbeats.binarySearch(positionSec).let { if (it >= 0) it + 1 else -it - 1 }
    val origin: Double
    var beat = nominal
    if (next in 1 until downbeats.size) {
        origin = downbeats[next - 1]
        val bar = downbeats[next] - origin
        // A bar of one to eight beats is a bar, counted from the analyzer's own
        // downbeats. Anything longer is a stretch the analyzer found no
        // downbeat in, and dividing it up would invent a tempo.
        val beatsInBar = (bar / nominal).roundToInt()
        if (beatsInBar in 1..8) beat = bar / beatsInBar
    } else {
        origin = if (next >= 1) downbeats[next - 1] else analysis.firstBeat
    }
    if (beat <= 0.0 || !beat.isFinite()) return false
    beatScratch[0] = ((positionSec - origin) % beat + beat) % beat
    beatScratch[1] = beat
    return true
}

// ---- Tempo ease-back ----------------------------------------------------

/**
 * Starts walking [player] off a beatmatch stretch of [rate], one small
 * step per beat of its own track, instead of snapping it back to the
 * listener's speed the moment the blend ends.
 *
 * Each step is at most [TEMPO_STEP_PER_BEAT] — under what anyone hears as
 * the tempo moving — so the length follows the stretch: a 10% speed-up
 * comes off over 14 beats, a 3% one over 4. One speed change per beat, not
 * per tick: each is a real change to the audio path.
 *
 * Plain speed changes, like [rampOutgoing]'s, not [setPlaybackSpeedClickless]:
 * its gain notch on every beat was the audible part, heard as a pump.
 */
internal fun CrossfadeController.beginEase(player: ExoPlayer, rate: Double, analysis: TrackAnalysis) {
    val targetSpeed = AppSettings.playbackSpeed.value
    val stretch = rate - 1.0
    if (abs(stretch) < EASE_DONE) {
        if (abs(player.playbackParameters.speed - targetSpeed) >= SPEED_CHANGE_EPSILON) {
            player.setPlaybackSpeed(targetSpeed)
        }
        return
    }
    if (shouldUseSingleClicklessEase(stretch, usesSonicSpeed())) {
        // On PCM16 routes Media3 uses SonicAudioProcessor, where each live
        // setPlaybackSpeed() drains Sonic to EOS with zero-padding and
        // cold-recreates it. One short clickless settle replaces dozens of
        // mid-phrase Sonic crackles.
        setPlaybackSpeedClickless(player, targetSpeed)
        return
    }
    val beat = when {
        analysis.beatInterval > 0.0 -> analysis.beatInterval
        analysis.bpm > 0.0 -> 60.0 / analysis.bpm
        else -> 0.0
    }
    val steps = rampStepsFor(rate)
    easeStep = stretch / steps
    easeRate = rate
    easeStepMs = if (beat > 0.0) (beat * 1000).roundToLong() else EASE_FALLBACK_STEP_MS
    easeItemIndex = player.currentMediaItemIndex
    easeNextAtMs = player.currentPosition + easeStepMs
    easing = player
    // Drops any phase-lock nudge still in flight back onto the plain stretch.
    val stretchedSpeed = (targetSpeed * rate).toFloat()
    if (abs(player.playbackParameters.speed - stretchedSpeed) >= SPEED_CHANGE_EPSILON) {
        player.setPlaybackSpeed(stretchedSpeed)
    }
}

/**
 * One step of the ease, when the playhead has crossed the next bar.
 * Measured on the track's own position so a pause holds it. Anything that
 * moves the listener off the stretched track — a skip, the next song, a
 * seek backwards, a party starting, the player no longer being the
 * session's — ends it on the listener's speed at once.
 */
internal fun CrossfadeController.driveEase() {
    val player = easing ?: return
    val position = player.currentPosition
    if (player !== active() ||
        player.currentMediaItemIndex != easeItemIndex ||
        position < easeNextAtMs - 2 * easeStepMs ||
        ListenTogether.state.value.inParty
    ) {
        endEase()
        return
    }
    if (position < easeNextAtMs) return
    easeRate -= easeStep
    if (abs(easeRate - 1.0) < EASE_DONE) {
        // The last step, the same size as the others.
        endEase(clickless = false)
        return
    }
    player.setPlaybackSpeed((AppSettings.playbackSpeed.value * easeRate).toFloat())
    easeNextAtMs += easeStepMs
}

/**
 * Brings the outgoing track up to [outgoingPlaybackRate] over its last
 * [rampSteps] beats before the fade, one [TEMPO_STEP_PER_BEAT] step per
 * beat, so it arrives at the incoming track's tempo instead of the incoming
 * track being slowed to its own. Stepped off the track's position, so a
 * tick landing late only delays a step, never skips the tempo it reaches.
 */
internal fun CrossfadeController.rampOutgoing(out: ExoPlayer) {
    val due = ((out.currentPosition - rampStartMs) / rampStepMs + 1).toInt().coerceIn(0, rampSteps)
    if (due <= rampStep) return
    rampStep = due
    val rate = 1.0 + (outgoingPlaybackRate - 1.0) * due / rampSteps
    out.setPlaybackSpeed((AppSettings.playbackSpeed.value * rate).toFloat())
}

/** Beats a tempo change of [rate] takes at [TEMPO_STEP_PER_BEAT]; 0 for none. */
internal fun CrossfadeController.rampStepsFor(rate: Double): Int {
    val stretch = abs(rate - 1.0)
    return if (stretch < EASE_DONE) 0 else ceil(stretch / TEMPO_STEP_PER_BEAT).toInt()
}

/** Puts the easing player on the listener's own speed and forgets it. Idempotent. */
internal fun CrossfadeController.endEase(clickless: Boolean = true) {
    val player = easing
    easing = null
    if (player == null) {
        if (!clickless) {
            val hadActiveRamp = softSpeedJob?.isActive == true
            softSpeedJob?.cancel()
            softSpeedJob = null
            if (hadActiveRamp) {
                val current = active()
                current.volume = 1f
                current.playbackParameters = androidx.media3.common.PlaybackParameters(
                    AppSettings.playbackSpeed.value,
                    AppSettings.effectivePlaybackPitch(),
                )
            }
        }
        return
    }
    if (clickless) {
        setPlaybackSpeedClickless(player, AppSettings.playbackSpeed.value)
    } else {
        softSpeedJob?.cancel()
        softSpeedJob = null
        player.volume = 1f
        player.playbackParameters = androidx.media3.common.PlaybackParameters(
            AppSettings.playbackSpeed.value,
            AppSettings.effectivePlaybackPitch(),
        )
    }
}

/**
 * Changes speed behind a very short gain notch. Android's AudioTrack speed
 * path can expose a discontinuity when PlaybackParams changes with a
 * non-zero sample under the cursor; the notch puts that boundary at silence.
 * Used only between transitions, so the fade's own gain automation never
 * competes with it. The incoming deck is configured while silent instead.
 */
internal fun CrossfadeController.setPlaybackSpeedClickless(player: ExoPlayer, target: Float) {
    val targetPitch = AppSettings.effectivePlaybackPitch()
    val currentParams = player.playbackParameters
    if (abs(currentParams.speed - target) < SPEED_CHANGE_EPSILON &&
        abs(currentParams.pitch - targetPitch) < SPEED_CHANGE_EPSILON
    ) return
    val targetParams = androidx.media3.common.PlaybackParameters(target, targetPitch)
    if (!player.isPlaying || player !== active() || player.volume <= 0f) {
        player.playbackParameters = targetParams
        return
    }
    softSpeedJob?.cancel()
    softSpeedJob = scope.launch {
        val level = player.volume
        try {
            for (step in 1..SPEED_NOTCH_STEPS) {
                player.volume = level * (1f - step.toFloat() / SPEED_NOTCH_STEPS)
                delay(SPEED_NOTCH_STEP_MS)
            }
            player.playbackParameters = targetParams
            delay(SPEED_NOTCH_HOLD_MS)
            for (step in 1..SPEED_NOTCH_STEPS) {
                player.volume = level * step.toFloat() / SPEED_NOTCH_STEPS
                delay(SPEED_NOTCH_STEP_MS)
            }
        } finally {
            if (player === active() && phase == CrossfadeController.Phase.IDLE) player.volume = level
        }
    }
}

/** See [onBlendHeadroom]. */
internal fun CrossfadeController.headroomFor(incomingGain: Float, outgoingGain: Float): Float =
    crossfadeHeadroom(incomingGain, outgoingGain)

// There is deliberately no second, equal-gain pair here any more. It existed
// for the handoff of a track from one player to the other, where the two
// signals were the same signal and so summed in amplitude rather than in
// power. Nothing in this class renders the same audio twice now, so every
// gain it applies is a gain against a genuinely different track, and
// equal-power is right everywhere.

