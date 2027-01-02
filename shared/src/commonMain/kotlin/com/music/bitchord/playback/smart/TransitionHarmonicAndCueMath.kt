package com.music.bitchord.playback.smart

import com.music.bitchord.data.settings.AutomixStylePreset
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal fun trackDurationSeconds(track: TransitionTrackInfo?): Double =
    if (track == null || track.durationMs <= 0) 0.0 else track.durationMs / 1000.0

internal fun itemText(track: TransitionTrackInfo?): String =
    if (track == null) "" else listOf(track.title, track.artist, track.album)
        .filter { it.isNotBlank() }
        .joinToString(" ")

/**
 * Tempi no speed-up can meet that simultaneously clash in key AND carry heavy
 * vocals on both sides. Requiring both (rather than either) prevents normal
 * vocal playlists from collapsing into plain volume fades whenever tempos vary.
 */
internal fun isUnmixablePair(
    analysis: TrackAnalysis,
    nextAnalysis: TrackAnalysis,
    harmonicAware: Boolean = true,
): Boolean {
    val currentBpm = analysis.bpm.orZero()
    val nextBpm = nextAnalysis.bpm.orZero()
    if (currentBpm <= 0 || nextBpm <= 0) return false
    if (stretchReachable(currentBpm, nextBpm)) return false
    val left = trustedKey(analysis)
    val right = trustedKey(nextAnalysis)
    val keyClash = harmonicAware &&
        left.isNotEmpty() && right.isNotEmpty() && !harmonicallyCompatible(left, right)
    val vocalConflict = analysis.vocalProbability >= VOCAL_CONFLICT_PROBABILITY &&
        nextAnalysis.vocalProbability >= VOCAL_CONFLICT_PROBABILITY
    return keyClash && vocalConflict
}

/**
 * Ambient tape-echo delay pocketed to the incoming track's groove (3/8 beat)
 * so repeats never flam against the arriving beat. Clamped to a musical
 * 0.28..0.48s dub window with a 0.375s fallback when incoming BPM is uncertain.
 */
internal fun unmixableEchoSeconds(nextAnalysis: TrackAnalysis): Double {
    val nextBpm = nextAnalysis.bpm.orZero()
    val trusted = nextBpm in MIN_BPM..MAX_BPM && nextAnalysis.beatConfidence.orZero() >= MIN_DJ_CONFIDENCE
    if (!trusted) return 0.375
    val beatSeconds = nextAnalysis.beatInterval.orZero().takeIf { it > 0 } ?: (60.0 / nextBpm)
    return (beatSeconds * 0.375).coerceIn(0.28, 0.48)
}

/** Low-band level, against the track's own loud end, at which a passage counts as carrying a kick. */
internal const val KICK_PRESENT = 0.5

/**
 * The gesture for an unmatched-tempo filter ride, chosen deterministically from
 * the material on either side of the join and rotated away from [recentVariant]
 * in Auto mode so back-to-back transitions stay varied.
 */
internal fun fallbackVariantFor(
    analysis: TrackAnalysis,
    nextAnalysis: TrackAnalysis,
    exitAt: Double,
    beatSeconds: Double,
    recentVariant: FilterTransitionVariant? = null,
    keyClash: Boolean = false,
): FilterTransitionVariant {
    val window = ENERGY_WINDOW_BEATS * (beatSeconds.takeIf { it > 0 } ?: 0.5)
    val entry = incomingStartPoint(nextAnalysis)
    val outReference = lowEnergyReference(analysis.lowEnergyCurve)
    val inReference = lowEnergyReference(nextAnalysis.lowEnergyCurve)
    val outLow = if (outReference != null) averageEnergy(analysis.lowEnergyCurve, exitAt - window, exitAt) else null
    val inLow = if (inReference != null) averageEnergy(nextAnalysis.lowEnergyCurve, entry, entry + window) else null
    val outHasKick = outReference != null && outLow != null && outLow / outReference >= KICK_PRESENT
    val inHasKick = inReference != null && inLow != null && inLow / inReference >= KICK_PRESENT

    val outEnergy = averageEnergy(analysis.energyCurve, exitAt - window, exitAt)
    val inEnergy = averageEnergy(nextAnalysis.energyCurve, entry, entry + window)
    val energyJump = if (outEnergy != null && inEnergy != null) inEnergy - outEnergy else 0.0

    val primary = when {
        energyJump >= 0.25 && inHasKick -> FilterTransitionVariant.DROP_CUT
        inEnergy != null && inEnergy >= 0.65 && energyJump >= 0.10 -> FilterTransitionVariant.HPF_WASH
        outHasKick && inHasKick -> FilterTransitionVariant.BASS_HANDOFF
        keyClash -> FilterTransitionVariant.ECHO_RIDE
        else -> FilterTransitionVariant.SWEEP
    }
    if (recentVariant == null || recentVariant != primary) return primary

    // Rotate deterministically to a musically compatible alternate so consecutive
    // transitions in Auto mode do not repeat the same gesture back-to-back.
    val rotation = when (primary) {
        FilterTransitionVariant.BASS_HANDOFF -> listOf(
            FilterTransitionVariant.HPF_WASH,
            FilterTransitionVariant.ECHO_RIDE,
            FilterTransitionVariant.SWEEP,
        )
        FilterTransitionVariant.SWEEP -> listOf(
            FilterTransitionVariant.HPF_WASH,
            FilterTransitionVariant.ECHO_RIDE,
            FilterTransitionVariant.BASS_HANDOFF,
        )
        FilterTransitionVariant.HPF_WASH -> listOf(
            if (inHasKick) FilterTransitionVariant.DROP_CUT else FilterTransitionVariant.ECHO_RIDE,
            FilterTransitionVariant.SWEEP,
        )
        FilterTransitionVariant.ECHO_RIDE -> listOf(
            FilterTransitionVariant.HPF_WASH,
            FilterTransitionVariant.SWEEP,
        )
        FilterTransitionVariant.DROP_CUT -> listOf(
            FilterTransitionVariant.HPF_WASH,
            FilterTransitionVariant.BASS_HANDOFF,
            FilterTransitionVariant.SWEEP,
        )
    }
    return rotation.firstOrNull { it != recentVariant } ?: primary
}

/**
 * Gapless is for an album being played through, not for any two songs that
 * happen to share an album. A playlist, a manual queue or a shuffle that
 * lands two album siblings back to back is a mix, and gets mixed; the caller
 * decides which of those it is via `albumSequential` and says so explicitly.
 */
internal fun sameAlbum(left: TransitionTrackInfo?, right: TransitionTrackInfo?): Boolean {
    if (left == null || right == null) return false
    if (left.albumId.isNotBlank() && left.albumId == right.albumId) return true
    return left.album.isNotBlank() && left.album == right.album && left.artist == right.artist
}

/** Folds [nextBpm] into the same octave as [currentBpm] and returns the ratio between them. */
internal fun normalizedTempoRatio(currentBpm: Double, nextBpm: Double): Double {
    if (currentBpm <= 0 || nextBpm <= 0) return 1.0
    var ratio = nextBpm / currentBpm
    while (ratio > 1.5) ratio /= 2
    while (ratio < 0.67) ratio *= 2
    return ratio
}

internal fun splitKey(key: String): Pair<Int?, String?> {
    val parts = key.trim().split(' ')
    return KEY_INDEX[parts.firstOrNull()] to parts.getOrNull(1)
}

internal fun keyDistance(left: String, right: String): Int? {
    val (leftIndex, leftMode) = splitKey(left)
    val (rightIndex, rightMode) = splitKey(right)
    if (leftIndex == null || rightIndex == null) return null
    val pitchDistance = min((leftIndex - rightIndex + 12) % 12, (rightIndex - leftIndex + 12) % 12)
    return pitchDistance + if (leftMode != null && rightMode != null && leftMode != rightMode) 1 else 0
}

internal fun harmonicallyCompatible(left: String, right: String): Boolean {
    val (leftIndex, leftMode) = splitKey(left)
    val (rightIndex, rightMode) = splitKey(right)
    if (leftIndex == null || rightIndex == null) return false
    val distance = min((leftIndex - rightIndex + 12) % 12, (rightIndex - leftIndex + 12) % 12)
    if (leftMode != null && rightMode != null && leftMode != rightMode) return distance <= 1
    // A fifth is as close as a second here: it is the move every DJ makes.
    return distance <= 2 || distance == 5
}

/**
 * Continuous harmonic compatibility score in `0.0..1.0` shared with [SmartQueueOrderer].
 *
 * Returns `1.0` for identical keys, `0.85` for fifth/relative moves, `0.65` for nearby
 * compatible keys, `0.5` when either key is missing/unparseable (neutral), and `0.1` for clashes.
 */
fun harmonicCompatibilityScore(left: String, right: String): Double {
    val (leftIndex, leftMode) = splitKey(left)
    val (rightIndex, rightMode) = splitKey(right)
    if (leftIndex == null || rightIndex == null) return 0.5
    val distance = min((leftIndex - rightIndex + 12) % 12, (rightIndex - leftIndex + 12) % 12)
    val sameMode = leftMode == null || rightMode == null || leftMode == rightMode
    return when {
        sameMode && distance == 0 -> 1.0
        sameMode && distance == 5 -> 0.85
        !sameMode && distance <= 1 -> 0.8
        sameMode && distance <= 2 -> 0.65
        else -> 0.1
    }
}

internal const val MAX_LOUDNESS_ATTENUATION_DB = 6.0

/**
 * Computes attenuation-only loudness leveling (`outgoingGainDb`, `incomingGainDb`) in
 * `[-6.0, 0.0]` dB for a planned transition window. Only the louder track is attenuated so
 * Android's `ExoPlayer.volume` (clamped at `1.0f`) never clips or silently drops positive gain.
 */
fun computeTransitionLoudnessMatchDb(
    outgoing: TrackAnalysis,
    incoming: TrackAnalysis,
    transitionStart: Double,
    transitionEnd: Double,
    incomingCueTime: Double,
): Pair<Double, Double> {
    val window = (transitionEnd - transitionStart).coerceIn(2.0, 12.0)
    val outRms = windowRms(outgoing, transitionStart, transitionStart + window) ?: return 0.0 to 0.0
    val inRms = windowRms(incoming, incomingCueTime, incomingCueTime + window) ?: return 0.0 to 0.0
    if (outRms <= 1e-3 || inRms <= 1e-3) return 0.0 to 0.0
    val diffDb = 20.0 * log10(outRms / inRms)
    if (!diffDb.isFinite() || abs(diffDb) < 0.5) return 0.0 to 0.0
    return if (diffDb > 0.0) {
        // Outgoing is louder: attenuate outgoing gently.
        -min(diffDb, MAX_LOUDNESS_ATTENUATION_DB) to 0.0
    } else {
        // Incoming is louder: attenuate incoming gently.
        0.0 to -min(-diffDb, MAX_LOUDNESS_ATTENUATION_DB)
    }
}

internal fun windowRms(analysis: TrackAnalysis, start: Double, end: Double): Double? {
    if (end <= start) return null
    if (analysis.levelWindows.isNotEmpty()) {
        var sum = 0.0
        var count = 0
        for (w in analysis.levelWindows) {
            if (w.frameRate <= 0 || w.values.isEmpty()) continue
            val lo = max(0, floor((start - w.startTime) * w.frameRate).toInt())
            val hi = min(w.values.size - 1, ceil((end - w.startTime) * w.frameRate).toInt())
            for (i in lo..hi) {
                val rms = rmsFromLevel(w.values[i].toDouble())
                if (rms > 1e-3) {
                    sum += rms
                    count++
                }
            }
        }
        if (count > 0) return sum / count
    }
    if (analysis.energyCurve.isNotEmpty()) {
        val avg = averageEnergy(analysis.energyCurve, start, end)
        if (avg != null && avg.isFinite() && avg > 1e-3) return avg
    }
    return null
}

/** A key the analyzer was not confident about is no key at all. */
internal fun trustedKey(analysis: TrackAnalysis): String =
    if (analysis.key.isBlank() || analysis.keyConfidence < 0.25) "" else analysis.key

internal fun nearestTimedValue(
    values: List<Double>,
    target: Double,
    tolerance: Double = Double.POSITIVE_INFINITY,
    minimum: Double = 0.0,
): Double? = values
    .filter { it.isFinite() && it >= minimum && abs(it - target) <= tolerance }
    .minByOrNull { abs(it - target) }

internal fun timedValueNearOrBefore(
    values: List<Double>,
    target: Double,
    tolerance: Double = Double.POSITIVE_INFINITY,
    minimum: Double = 0.0,
): Double? = values
    .filter { it.isFinite() && it >= minimum && it <= target && target - it <= tolerance }
    .maxOrNull()

/**
 * Snaps a transition start onto the outgoing track's grid: a phrase boundary
 * if one is near, a downbeat otherwise, and the raw target when neither is.
 */
internal fun alignedTransitionStart(
    analysis: TrackAnalysis,
    target: Double,
    end: Double,
    preferEarlier: Boolean,
    minimum: Double,
): Double {
    val interval = analysis.beatInterval.orZero().takeIf { it > 0 }
        ?: if (analysis.bpm.orZero() > 0) 60 / analysis.bpm else 0.0
    val phraseTolerance = max(1.0, interval * 4)
    val downbeatTolerance = max(0.75, interval * 2)
    val phrase = if (preferEarlier) {
        timedValueNearOrBefore(analysis.phraseBoundaries, target, phraseTolerance, minimum)
    } else {
        nearestTimedValue(analysis.phraseBoundaries, target, phraseTolerance, minimum)
    }
    val downbeat = if (preferEarlier) {
        timedValueNearOrBefore(analysis.downbeats, target, downbeatTolerance, minimum)
    } else {
        nearestTimedValue(analysis.downbeats, target, downbeatTolerance, minimum)
    }
    return clamp(phrase ?: downbeat ?: target, minimum, end)
}

/**
 * However well a later drop scores, a transition never cues the incoming song
 * more than this far into itself. Without it a main drop two minutes in was a
 * perfectly good mix-in candidate, and the listener arrived at a song with
 * twenty seconds left.
 */
const val MAX_INCOMING_SKIP_FRACTION = 0.25

/** The deepest an incoming song of [length] seconds may be cued; unbounded when the length is unknown. */
fun latestIncomingCue(length: Double): Double =
    if (length.isFinite() && length > 0) length * MAX_INCOMING_SKIP_FRACTION else Double.POSITIVE_INFINITY

/**
 * Where the incoming track's arrangement arrives: the point the outgoing
 * track should be gone by. Never later than [latest]; a candidate past it is
 * passed over for the best one before it.
 */
 fun incomingCuePoint(analysis: TrackAnalysis, latest: Double = Double.POSITIVE_INFINITY): Double {
    rankMixInCandidates(analysis).firstOrNull { it.time <= latest }?.let { return it.time }

    val interval = analysis.beatInterval.orZero().takeIf { it > 0 }
        ?: if (analysis.bpm.orZero() > 0) 60 / analysis.bpm else 0.0
    val downbeats = analysis.downbeats
    fun within(time: Double): Double =
        if (time <= latest) time else nearestAtOrBefore(downbeats, latest) ?: latest

    val analyzedMixIn = analysis.mixInTime
    if (analyzedMixIn.isFinite() && analyzedMixIn > 0) {
        return within(nearestTimedValue(downbeats, analyzedMixIn, max(0.5, interval * 2)) ?: analyzedMixIn)
    }

    val pickup = max(
        0.0,
        analysis.introEndTime.orZero().takeIf { it != 0.0 }
            ?: (analysis.audibleStartTime ?: analysis.pickupTime).orZero().takeIf { it != 0.0 }
            ?: analysis.firstBeat.orZero(),
    )
    val duration = analysis.duration.orZero().takeIf { it != 0.0 } ?: 300.0
    if (pickup > 0 && pickup < duration - 10) {
        downbeats.firstOrNull { it >= pickup }?.let { return within(it) }
    }
    val phrases = analysis.phraseBoundaries
    if (phrases.size > 1 && phrases[1] > 4) return within(phrases[1])
    if (downbeats.size >= 8) return within(downbeats[min(8, downbeats.size - 1)].orZero())
    return within(pickup)
}

/**
 * [plan] with its incoming side pulled back to within [latestIncomingCue] of
 * [nextLength], by whole incoming bars so a beat-aligned entry stays aligned.
 * The backstop behind the capped candidate choice above, for every path —
 * an arrangement overlap or a stretch can still carry a cue past the line.
 */
internal fun capIncomingSkip(plan: TransitionPlan, nextAnalysis: TrackAnalysis, nextLength: Double): TransitionPlan {
    val latest = latestIncomingCue(nextLength)
    if (plan.incomingCueTime <= latest) return plan
    val beat = nextAnalysis.beatInterval.orZero().takeIf { it > 0 }
        ?: if (nextAnalysis.bpm.orZero() > 0) 60 / nextAnalysis.bpm else 0.0
    val over = plan.incomingCueTime - latest
    val shift = if (beat > 0) ceil(over / (4 * beat)) * 4 * beat else over
    val cue = max(0.0, plan.incomingCueTime - shift)
    val moved = plan.incomingCueTime - cue
    return plan.copy(
        incomingCueTime = cue,
        incomingHandoffTime = max(cue, plan.incomingHandoffTime - moved),
    )
}

/** Where the incoming track first makes sound, so the fade is not cued into its lead-in silence. */
internal fun incomingStartPoint(analysis: TrackAnalysis): Double =
    listOfNotNull(analysis.audibleStartTime, analysis.pickupTime, analysis.firstBeat)
        .firstOrNull { it.isFinite() && it >= 0 } ?: 0.0

// ---------------------------------------------------------------------------
// Apple-style Automix: fixed-length phrase mixes (8 or 16 bars)
// ---------------------------------------------------------------------------

/** The two phrase lengths the listener may fix; see [planTransition]'s `phraseBars`. */
const val PHRASE_BARS_SHORT = 8
const val PHRASE_BARS_LONG = 16

/** Beats per bar in the 4/4 grid every phrase length is counted on. */
internal const val BEATS_PER_BAR = 4

/**
 * A ceiling on the whole phrase overlap in seconds, well above the adaptive
 * planner's [MAX_OVERLAP_SECONDS]: sixteen bars of a slow 70 BPM track run
 * past 50s, and the point of this mode is that the length is musical, not
 * bounded by wall-clock. It still has to fit inside both tracks, which the
 * caller checks.
 */
internal const val MAX_PHRASE_OVERLAP_SECONDS = 64.0

/**
 * Plans one fixed-length phrase mix: an overlap of exactly [phraseBars] bars of
 * the outgoing track's own 4/4 grid, both edges snapped onto its beat grid.
 *
 * Deliberately separate from [mixPlan] rather than a flag on it. That planner
 * sizes the overlap from how well the pair agrees and clamps it to
 * [MAX_OVERLAP_SECONDS]; this one takes the length as given and lets it run as
 * long as the bars need, which is the whole reason a listener picks it.
 *
 * Returns null whenever the evidence cannot carry a bar-aligned mix of that
 * length — no trusted tempo, or a track too short to fit it — so [planTransition]
 * falls through to the adaptive plan instead of forcing a ragged one.
 */
internal fun phraseBarPlan(
    analysis: TrackAnalysis,
    nextAnalysis: TrackAnalysis,
    length: Double,
    nextLength: Double,
    phraseBars: Int,
    mixAnchor: Double,
    advanced: Boolean,
): TransitionPlan? {
    val outgoingBpm = analysis.bpm.orZero()
    if (outgoingBpm < MIN_BPM || outgoingBpm > MAX_BPM) return null
    val beatSeconds = analysis.beatInterval.orZero().takeIf { it > 0 } ?: (60.0 / outgoingBpm)
    if (beatSeconds <= 0) return null

    val overlapBeats = phraseBars * BEATS_PER_BAR
    val requestedOverlap = overlapBeats * beatSeconds
    if (requestedOverlap <= 0 || requestedOverlap > MAX_PHRASE_OVERLAP_SECONDS) return null

    // End the mix on the outgoing grid near the analyzed exit, so the incoming
    // track's first bar lands on a downbeat rather than mid-phrase.
    val contentEnd = analysis.contentEndTime.orZero().takeIf { it != 0.0 } ?: length
    val anchor = min(mixAnchor, contentEnd).coerceAtMost(length)
    val gridTrusted = analysis.beatConfidence.orZero() >= MIN_DJ_CONFIDENCE
    val mixEnd = if (gridTrusted) onDownbeatBefore(analysis, anchor, BEATS_PER_BAR * beatSeconds) else anchor
    if (mixEnd <= 0) return null

    // Both edges on the grid: snap the start to a phrase boundary or downbeat at
    // or before the target, then run exactly [requestedOverlap] from it, so the
    // end lands on the grid too and the overlap is the length that was asked for.
    val latestStart = mixEnd - requestedOverlap
    if (latestStart < MIN_CLEARANCE_SECONDS) return null
    val transitionStart = if (gridTrusted) {
        alignedTransitionStart(
            analysis,
            latestStart,
            mixEnd - 0.05,
            preferEarlier = true,
            minimum = MIN_CLEARANCE_SECONDS,
        )
    } else {
        latestStart
    }
    val transitionEnd = transitionStart + requestedOverlap
    if (transitionEnd > length + 0.05) return null
    val overlapSeconds = transitionEnd - transitionStart
    if (overlapSeconds <= 0) return null

    // Tempo handling mirrors the adaptive blend: fold the incoming tempo into
    // the outgoing octave, stretch only what a speed-up can meet, and never slow
    // the incoming deck under Advanced.
    val policy = assessTransitionTier(analysis, nextAnalysis, advanced)
    val beatmatched = policy.tier == TransitionTier.BEATMATCHED
    val nextBpm = nextAnalysis.bpm.orZero()
    val alignedIncomingBpm = alignTempoOctave(outgoingBpm, nextBpm)
    val tempoFar = nextBpm > 0 && !stretchReachable(outgoingBpm, nextBpm)
    val mediaRatio =
        if (nextBpm > 0 && !tempoFar) roundRate(1.0 / normalizedTempoRatio(outgoingBpm, nextBpm)) else 1.0
    val incomingPlaybackRate = incomingRateFor(mediaRatio, advanced)
    val outgoingPlaybackRate = outgoingRateFor(mediaRatio, advanced)
    val incomingBeatSeconds = if (alignedIncomingBpm > 0) 60.0 / alignedIncomingBpm else beatSeconds

    val audibleStart = incomingStartPoint(nextAnalysis)
    val incomingDropTime = incomingCuePoint(nextAnalysis, latestIncomingCue(nextLength))
    // A fixed-length phrase mix runs the incoming track from its first audible beat under the
    // outgoing one for the whole overlap, so the incoming downbeat lines up with the transition
    // start. The drop point is carried for the renderer's handoff marker but does not gate the cue:
    // a 16-bar mix must not require an intro as long as itself, which backing the cue off from the
    // drop would.
    val finalIncomingCueTime = audibleStart
    val incomingHandoffTime =
        if (nextLength > 0) {
            min(incomingDropTime, nextLength - MIN_INCOMING_CLEARANCE_SECONDS).coerceAtLeast(finalIncomingCueTime)
        } else {
            incomingDropTime
        }
    val incomingResume = finalIncomingCueTime + overlapSeconds * incomingPlaybackRate
    if (nextLength > 0 && incomingResume + MIN_INCOMING_CLEARANCE_SECONDS > nextLength) return null

    val vocalOverlap = plannedVocalOverlap(
        analysis = analysis,
        nextAnalysis = nextAnalysis,
        transitionStart = transitionStart,
        transitionEnd = transitionEnd,
        incomingCueTime = finalIncomingCueTime,
        incomingPlaybackRate = incomingPlaybackRate,
    )
    val bassSwapFraction = bassSwapFractionFor(
        analysis = analysis,
        nextAnalysis = nextAnalysis,
        transitionStart = transitionStart,
        incomingCueTime = finalIncomingCueTime,
        outgoingBeatSeconds = beatSeconds,
        incomingBeatSeconds = incomingBeatSeconds,
        overlapSeconds = overlapSeconds,
        overlapBeats = overlapBeats,
    )
    val hasBassContent = analysis.lowEnergyCurve.isNotEmpty() || nextAnalysis.lowEnergyCurve.isNotEmpty()

    return TransitionPlan(
        markerVisible = true,
        transitionStart = transitionStart,
        transitionEnd = transitionEnd,
        fadeSeconds = overlapSeconds,
        handoffStartSeconds = 0.0,
        handoffDuration = overlapSeconds,
        incomingCueTime = finalIncomingCueTime,
        incomingHandoffTime = incomingHandoffTime,
        incomingPlaybackRate = incomingPlaybackRate,
        outgoingPlaybackRate = outgoingPlaybackRate,
        pickupSeconds = audibleStart,
        transitionBeats = overlapBeats,
        bassSwap = beatmatched || hasBassContent,
        handoffFraction = HANDOFF_FRACTION,
        bedPosition = BED_POSITION,
        bassSwapFraction = bassSwapFraction,
        // A matched pair hands the low end over on a beat and stays open; an
        // unmatched pair has no shared grid, so it rides the closing low-pass —
        // the same split [mixPlan] makes.
        filterSweep = if (beatmatched) 0.0 else FILTER_SWEEP,
        filterVariant = FilterTransitionVariant.SWEEP,
        vocalOverlap = vocalOverlap,
        outgoingBpm = outgoingBpm,
        incomingBpm = alignedIncomingBpm,
        beatSeconds = if (gridTrusted) beatSeconds else 0.0,
        // Tempo is fixed once either deck is audible; see [mixPlan].
        phaseLock = false,
        echoSeconds = 0.0,
        transitionStyle = if (beatmatched) TransitionStyle.DJ_BLEND else TransitionStyle.DJ_FILTER,
        reason = "smart-phrase-bars",
    )
}

// ---------------------------------------------------------------------------
// WSOLA-style beat-matched phrase-switch plan (ported from WsolaPlanner.kt)
// ---------------------------------------------------------------------------

// The fade is bounded in beats because overlap length is musical: bounding it
// in seconds makes a faster track get a longer mix, which is backwards. Four
// bars is the ceiling and one bar the floor, the latter for tracks whose
// intro cannot cover more.
internal const val MIN_FADE_BEATS = 4
internal const val MAX_FADE_BEATS = 16

// A ceiling on the whole overlap regardless of how long the incoming intro is.
internal const val MAX_OVERLAP_SECONDS = 16.0

/**
 * Moving both decks by the same musical amount preserves the beat grid and
 * overlap length while putting the incoming arrangement inside the blend
 * instead of making it the finish line. Applied only to a content-end exit on
 * the outgoing side; a real structural/energy exit has already supplied the
 * earlier anchor.
 */
 const val ARRANGEMENT_OVERLAP_BEATS = 8

/**
 * One continuous equal-power fade across the whole overlap. 0.5/0.5 is the
 * plain symmetric crossfade, which is exactly the sin/cos pair
 * [com.music.bitchord.playback.CrossfadeController] rides — so at these values
 * the renderer already honours them, and anything else would need a two-segment
 * gain curve it does not have.
 */
const val HANDOFF_FRACTION = 0.5
const val BED_POSITION = 0.5

/** The prior for where the low end hands over, on a pairing with no useful structural change. */
internal const val DEFAULT_BASS_SWAP_FRACTION = 0.7

/** Analysis may move the swap later than the prior, but never so late the outgoing low end survives almost to silence. */
internal const val MAX_BASS_SWAP_FRACTION = 0.85

/** A normalized low-band step smaller than this is too weak to move the swap away from its prior. */
internal const val MIN_BASS_STRUCTURE_SCORE = 0.25

/** Capped in absolute seconds too, so a long overlap does not scale the hold up with it. */
internal const val BASS_SWAP_MAX_SECONDS = 6.0

/**
 * How far the outgoing track's low-pass sweep travels by the end of the
 * overlap, as a fraction of a full ride. 1.0 is the whole way down to
 * [com.music.bitchord.playback.CrossfadeController.FILTER_FLOOR_HZ].
 */
const val FILTER_SWEEP = 1.0

/** The outgoing track must have this much audio before the overlap and the incoming this much after it. */
internal const val MIN_CLEARANCE_SECONDS = 5.0

internal fun averageEnergy(curve: List<EnergySample>, from: Double, until: Double): Double? {
    if (until <= from) return null
    var index = curve.binarySearchBy(from) { it.time }.let { if (it >= 0) it else -it - 1 }
    var sum = 0.0
    var count = 0
    while (index < curve.size && curve[index].time < until) {
        val point = curve[index++]
        if (point.time.isFinite() && point.energy.isFinite() && point.energy >= 0) {
            sum += point.energy
            count++
        }
    }
    return if (count > 0) sum / count else null
}

internal fun lowEnergyReference(curve: List<EnergySample>): Double? {
    val energies = curve.map { it.energy }.filter { it.isFinite() && it >= 0 }.sorted()
    if (energies.isEmpty()) return null
    val upperDecile = energies[(energies.lastIndex * 0.9).toInt()]
    val reference = max(upperDecile, (energies.lastOrNull() ?: 0.0) * 0.25)
    return reference.takeIf { it > 1e-9 }
}

internal fun lowEnergyResolution(curve: List<EnergySample>): Double {
    val gaps = curve.zipWithNext { left, right -> right.time - left.time }
        .filter { it.isFinite() && it > 0 }
        .sorted()
    return gaps.getOrNull(gaps.size / 2) ?: 0.0
}

/** Change in low-band energy across one beat either side of [at], normalized per track. */
internal fun lowEnergyChange(
    curve: List<EnergySample>,
    reference: Double?,
    at: Double,
    windowSeconds: Double,
): Double? {
    if (curve.isEmpty() || reference == null || windowSeconds <= 0) return null
    val before = averageEnergy(curve, at - windowSeconds, at) ?: return null
    val after = averageEnergy(curve, at, at + windowSeconds) ?: return null
    return (after / reference).coerceIn(0.0, 1.5) -
        (before / reference).coerceIn(0.0, 1.5)
}

/** Chooses one shared-grid beat for the low-end handoff. */
internal fun bassSwapFractionFor(
    analysis: TrackAnalysis,
    nextAnalysis: TrackAnalysis,
    transitionStart: Double,
    incomingCueTime: Double,
    outgoingBeatSeconds: Double,
    incomingBeatSeconds: Double,
    overlapSeconds: Double,
    overlapBeats: Int,
): Double {
    if (overlapSeconds <= 0) return DEFAULT_BASS_SWAP_FRACTION

    val latestFraction = min(MAX_BASS_SWAP_FRACTION, BASS_SWAP_MAX_SECONDS / overlapSeconds)
        .coerceIn(0.0, 1.0)
    val prior = min(DEFAULT_BASS_SWAP_FRACTION, latestFraction)
    if (overlapBeats < 2) return prior

    val earliestFraction = min(HANDOFF_FRACTION, latestFraction)
    val earliestBeat = ceil(earliestFraction * overlapBeats - 1e-9).toInt()
        .coerceIn(1, overlapBeats - 1)
    val latestBeat = floor(latestFraction * overlapBeats + 1e-9).toInt()
        .coerceIn(earliestBeat, overlapBeats - 1)
    val candidates = (earliestBeat..latestBeat).toList()
    val fallbackBeat = candidates.minWithOrNull(
        compareBy<Int> { abs(it.toDouble() / overlapBeats - prior) }
            .thenBy { if (it % 4 == 0) 0 else 1 },
    ) ?: return prior

    data class BassCandidate(val beat: Int, val score: Double)

    val outgoingReference = lowEnergyReference(analysis.lowEnergyCurve)
    val incomingReference = lowEnergyReference(nextAnalysis.lowEnergyCurve)
    val outgoingWindow = max(
        outgoingBeatSeconds,
        lowEnergyResolution(analysis.lowEnergyCurve) * 1.1,
    )
    val incomingWindow = max(
        incomingBeatSeconds,
        lowEnergyResolution(nextAnalysis.lowEnergyCurve) * 1.1,
    )
    val strongest = candidates.mapNotNull { beat ->
        val outgoingAt = transitionStart + beat * outgoingBeatSeconds
        val incomingAt = incomingCueTime + beat * incomingBeatSeconds
        val incomingChange = lowEnergyChange(
            nextAnalysis.lowEnergyCurve,
            incomingReference,
            incomingAt,
            incomingWindow,
        )
        val outgoingChange = lowEnergyChange(
            analysis.lowEnergyCurve,
            outgoingReference,
            outgoingAt,
            outgoingWindow,
        )
        if (incomingChange == null && outgoingChange == null) return@mapNotNull null
        BassCandidate(beat, (incomingChange ?: 0.0) - (outgoingChange ?: 0.0))
    }.maxWithOrNull(
        compareBy<BassCandidate> { it.score }
            .thenBy { if (it.beat % 4 == 0) 1 else 0 }
            .thenBy { -abs(it.beat.toDouble() / overlapBeats - prior) },
    )

    val chosenBeat = strongest?.takeIf { it.score >= MIN_BASS_STRUCTURE_SCORE }?.beat
        ?: fallbackBeat
    return chosenBeat.toDouble() / overlapBeats
}

/**
 * How vocal the planned overlap is on both sides at once, measured over the
 * windows the plan actually blends.
 *
 * The two windows are not the same length in wall-clock terms whenever the
 * incoming track is being stretched: [incomingPlaybackRate] above 1 means it
 * covers proportionally more of its own timeline in the same number of seconds,
 * so the incoming window is scaled by it rather than copied from the outgoing
 * one. Getting that wrong would measure a window the listener never hears.
 *
 * Answers zero for a degenerate span and for any track without a mask, so every
 * caller can set this unconditionally.
 */
internal fun plannedVocalOverlap(
    analysis: TrackAnalysis,
    nextAnalysis: TrackAnalysis,
    transitionStart: Double,
    transitionEnd: Double,
    incomingCueTime: Double,
    incomingPlaybackRate: Double,
): Double {
    val outgoingSpan = transitionEnd - transitionStart
    if (outgoingSpan <= 0.0 || !outgoingSpan.isFinite()) return 0.0
    val rate = incomingPlaybackRate.takeIf { it.isFinite() && it > 0 } ?: 1.0
    return simultaneousVocalFraction(
        outgoing = analysis,
        incoming = nextAnalysis,
        outStart = transitionStart,
        outEnd = transitionEnd,
        inStart = incomingCueTime,
        rate = rate,
    ) ?: 0.0
}

internal fun nearestAtOrBefore(values: List<Double>, target: Double): Double? =
    values.filter { it.isFinite() && it >= 0 && it <= target }.maxOrNull()

