/*
 * Ported from Orchard (https://github.com/SFG5453/Orchard), merging its
 * TransitionPlanner.kt and WsolaPlanner.kt into one file.
 *
 * Copyright (C) 2026 SFG545 (original Orchard implementation)
 * Copyright (C) 2026 Kushagra Singh (BitChord adaptation)
 *
 * Orchard's original source is licensed under the GNU Affero General Public
 * License, version 3 or later. Per AGPLv3 section 13, this file is combined
 * here into BitChord -- a work licensed under the GNU General Public
 * License, version 3 or later -- and remains itself governed by the AGPLv3
 * as part of that combination.
 *
 * This program is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero
 * General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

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

/**
 * Turns stored analysis into a concrete transition plan for one pair of
 * tracks.
 *
 * Nothing here touches PCM; the planner decides *where* a transition happens
 * and *how* ambitious it is. [CrossfadeController] is what executes a plan: it
 * reads the timing fields ([TransitionPlan.transitionStart], [TransitionPlan.fadeSeconds]),
 * cues the incoming track to [TransitionPlan.incomingCueTime] instead of 0,
 * stretches it by [TransitionPlan.incomingPlaybackRate] to align tempo, and
 * renders [TransitionPlan.transitionStyle] as filtering across the blend —
 * a closing low-pass over the outgoing track for [TransitionStyle.DJ_FILTER],
 * a low-end handover at [TransitionPlan.bassSwapFraction] for
 * [TransitionStyle.DJ_BLEND]. The gain curve underneath is equal-power in every
 * case; see [com.music.bitchord.playback.TransitionFilterProcessor].
 */

internal data class Overlap(
    val overlap: Double,
    val transitionBeats: Int,
    val incomingPlaybackRate: Double,
)

/**
 * How fast the incoming track plays for a blend whose incoming timeline must
 * run [mediaRatio] times the outgoing one's: the ratio itself, inside the
 * stretch window ([MIN_INCOMING_RATE]..[MAX_INCOMING_RATE]), in both modes.
 * Changing the already-audible outgoing deck's AudioTrack rate causes
 * discontinuities on some Android routes, so only the incoming one moves.
 */
@Suppress("UNUSED_PARAMETER")
internal fun incomingRateFor(mediaRatio: Double, advanced: Boolean): Double =
    roundRate(clamp(mediaRatio, MIN_INCOMING_RATE, MAX_INCOMING_RATE))

/** The audible outgoing deck is never tempo-shifted. */
internal fun outgoingRateFor(mediaRatio: Double, advanced: Boolean): Double =
    1.0

internal fun roundRate(rate: Double): Double = (rate * 10000).roundToInt() / 10000.0

/** Whole-track vocal likelihood above which both songs are taken to be sung through. */
internal const val VOCAL_CONFLICT_PROBABILITY = 0.62

// ---------------------------------------------------------------------------
// Advanced Automix. Everything below is read only when the listener turned it
// on; with it off, [PairTraits] is never built and each branch that consults
// it falls through to the classic plan unchanged.
// ---------------------------------------------------------------------------

/** Longest overlap a calm-into-calm pair may stretch to, in beats and in seconds. */
internal const val MAX_ADVANCED_BEATS = 32
internal const val CALM_MAX_SECONDS = 16.0

/** How much of each side's edge is averaged to judge its energy. */
internal const val ENERGY_WINDOW_BEATS = 8

/** A window below this fraction of its own track's mean energy is calm. */
internal const val CALM_ENERGY = 0.7

/** A planned overlap singing over itself this much is worth trying another exit for. */
internal const val VOCAL_REROUTE_OVERLAP = 0.3

/** At this overlap, musical variety yields to keeping only one lead vocal prominent. */
internal const val VOCAL_SAFE_FALLBACK_THRESHOLD = 0.18

/** Conservative overlap used when both tracks look sung but a timed vocal mask is unavailable. */
internal const val VOCAL_MASK_MISSING_PROTECTION = 0.55

/** ...and an alternative is taken only if it at least halves the collision. */
internal const val VOCAL_REROUTE_GAIN = 0.5
internal const val MAX_REROUTE_CANDIDATES = 3

/**
 * What an advanced plan needs to know about a pair beyond its tempo. Built
 * once per tick and shared by every exit [planTransition] tries, so the
 * whole-curve passes here are never repeated per candidate.
 */
internal class PairTraits(analysis: TrackAnalysis, nextAnalysis: TrackAnalysis) {
    private val currentBpm = analysis.bpm.orZero()
    private val nextBpm = nextAnalysis.bpm.orZero()

    /** Too far apart for either to be sped up to the other, so both kicks would flam. */
    val tempoFar = currentBpm > 0 && nextBpm > 0 && !stretchReachable(currentBpm, nextBpm)
    val keyClash: Boolean = run {
        val left = trustedKey(analysis)
        val right = trustedKey(nextAnalysis)
        left.isNotEmpty() && right.isNotEmpty() && !harmonicallyCompatible(left, right)
    }
    val vocalConflict = analysis.vocalProbability >= VOCAL_CONFLICT_PROBABILITY &&
        nextAnalysis.vocalProbability >= VOCAL_CONFLICT_PROBABILITY

    /** Both grids trusted and the stretch will match the tempi, so the beats can be held in phase. */
    val phaseLockable = currentBpm > 0 && nextBpm > 0 && !tempoFar &&
        analysis.beatConfidence.orZero() >= MIN_BEATMATCH_CONFIDENCE &&
        nextAnalysis.beatConfidence.orZero() >= MIN_BEATMATCH_CONFIDENCE

    /** Whether the outgoing grid is trusted enough to place a transition's edges on. */
    val outgoingGrid = currentBpm > 0 && analysis.beatConfidence.orZero() >= MIN_DJ_CONFIDENCE
    val outgoingMeanEnergy = meanEnergy(analysis.energyCurve)
    val incomingMeanEnergy = meanEnergy(nextAnalysis.energyCurve)
}

internal fun meanEnergy(curve: List<EnergySample>): Double {
    var sum = 0.0
    var count = 0
    for (point in curve) {
        if (point.energy.isFinite() && point.energy >= 0) {
            sum += point.energy
            count++
        }
    }
    return if (count > 0) sum / count else 0.0
}

/**
 * How the energy either side of the join scales the overlap: 2 for a quiet
 * outro into a quiet intro, which wants a long blend, and 1 otherwise or
 * without evidence. Only ever lengthens: halving two peaks meeting made
 * blends noticeably shorter than classic Automix, which read as a regression.
 */
internal fun energyScale(
    analysis: TrackAnalysis,
    nextAnalysis: TrackAnalysis,
    traits: PairTraits,
    exitAt: Double,
    beatSeconds: Double,
): Double {
    if (beatSeconds <= 0 || traits.outgoingMeanEnergy <= 0 || traits.incomingMeanEnergy <= 0) return 1.0
    val window = ENERGY_WINDOW_BEATS * beatSeconds
    val entry = incomingStartPoint(nextAnalysis)
    val out = averageEnergy(analysis.energyCurve, exitAt - window, exitAt) ?: return 1.0
    val into = averageEnergy(nextAnalysis.energyCurve, entry, entry + window) ?: return 1.0
    val outLevel = out / traits.outgoingMeanEnergy
    val inLevel = into / traits.incomingMeanEnergy
    return if (outLevel < CALM_ENERGY && inLevel < CALM_ENERGY) 2.0 else 1.0
}

/**
 * [seconds] rounded to the nearest whole bar, or down to one when the nearest
 * would pass [maximum]; unchanged when not even one bar fits.
 */
internal fun wholeBars(seconds: Double, beatSeconds: Double, maximum: Double): Double {
    if (beatSeconds <= 0) return seconds
    val bar = 4 * beatSeconds
    var bars = round(seconds / bar)
    if (bars * bar > maximum + 1e-6) bars = floor(maximum / bar + 1e-6)
    return if (bars >= 1) bars * bar else seconds
}

/** The outgoing downbeat at or up to [tolerance] before [time], so an exit lands on the one. */
internal fun onDownbeatBefore(analysis: TrackAnalysis, time: Double, tolerance: Double): Double =
    timedValueNearOrBefore(analysis.downbeats, time, tolerance) ?: time

/**
 * How long a mix should run when the tracks are related but not phrase-switchable.
 *
 * With [traits] (Advanced Automix) the length follows how well the pair
 * agrees: a key or vocal clash is mixed in 8 beats rather than drawn out, any
 * other pair earns 16, a calm join doubles either, and the result is whole
 * bars. Without it this is the classic rule, which gave *clashing* keys the
 * longer overlap.
 */
internal fun adaptiveOverlap(
    analysis: TrackAnalysis,
    nextAnalysis: TrackAnalysis,
    traits: PairTraits? = null,
    energy: Double = 1.0,
    filterVariant: FilterTransitionVariant = FilterTransitionVariant.SWEEP,
): Overlap {
    val currentBpm = analysis.bpm.orZero()
    val nextBpm = nextAnalysis.bpm.orZero()
    if (currentBpm <= 0 || nextBpm <= 0) {
        return Overlap(AUTO_FALLBACK_SECONDS, 0, 1.0)
    }

    val ratio = normalizedTempoRatio(currentBpm, nextBpm)
    val transitionBeats = if (traits == null) {
        val distance = keyDistance(trustedKey(analysis), trustedKey(nextAnalysis))
        val vocalConflict = analysis.vocalProbability >= VOCAL_CONFLICT_PROBABILITY &&
            nextAnalysis.vocalProbability >= VOCAL_CONFLICT_PROBABILITY
        if (!vocalConflict && (abs(1 - ratio) > 0.07 || (distance != null && distance > 4))) 16 else 8
    } else {
        // Tempo alone keeps the long ride: the one-kick bass handover is what
        // stops two unmatched grids flamming. Unmatched fallbacks deliberately
        // stay compact and vary by gesture; the old 10-12 second sweep made
        // every fallback sound like the same ordinary crossfade.
        val base = if (traits.tempoFar) {
            when (filterVariant) {
                FilterTransitionVariant.SWEEP -> 12
                FilterTransitionVariant.BASS_HANDOFF,
                FilterTransitionVariant.ECHO_RIDE,
                FilterTransitionVariant.HPF_WASH -> 8
                FilterTransitionVariant.DROP_CUT -> 4
            }
        } else if (traits.keyClash || traits.vocalConflict) {
            8
        } else {
            16
        }
        (base * energy).roundToInt().coerceIn(MIN_FADE_BEATS, MAX_ADVANCED_BEATS)
    }
    val beatSeconds = 60 / currentBpm
    val minimumOverlap = if (currentBpm >= 140) AUTO_FAST_TRACK_MIN_SECONDS else AUTO_MIN_SECONDS
    val maximumOverlap = if (traits != null && energy > 1) CALM_MAX_SECONDS else AUTO_TRANSITION_MAX_SECONDS
    val overlap = clamp(transitionBeats * beatSeconds, minimumOverlap, maximumOverlap)

    return Overlap(
        overlap = if (traits != null) wholeBars(overlap, beatSeconds, maximumOverlap) else overlap,
        transitionBeats = transitionBeats,
        // The timeline ratio the blend runs at; [mixPlan] splits it between
        // the two players. Advanced stretches anything a speed-up can meet.
        incomingPlaybackRate = when {
            traits != null -> if (traits.tempoFar) 1.0 else roundRate(1 / ratio)
            1 / ratio in MIN_INCOMING_RATE..MAX_INCOMING_RATE -> roundRate(1 / ratio)
            else -> 1.0
        },
    )
}

/**
 * How many times an echo repeats before it is inaudible. The renderer's
 * feedback is sized to this, and the planner reserves this many repeats of
 * outgoing audio after the exit, so the two cannot disagree about how long a
 * tail lasts.
 */
const val ECHO_REPEATS = 5

/**
 * Where in a filter ride the outgoing track echoes out, before the renderer
 * snaps it to a bar: the same point its low end hands over.
 */
const val FILTER_ECHO_AT = 0.5

/** The longest echo time; a slow track's beat is clamped to it. */
const val MAX_ECHO_SECONDS = 1.0

fun echoTailSeconds(echoSeconds: Double): Double = echoSeconds * ECHO_REPEATS

internal fun standardTransition(
    length: Double,
    playbackTime: Double,
    fadeSeconds: Double,
    minFadeSeconds: Double,
    reason: String = "standard",
): TransitionPlan {
    val fade = clamp(fadeSeconds, minFadeSeconds, 12.0)
    val transitionStart = max(0.0, length - fade)
    val started = playbackTime >= transitionStart
    return TransitionPlan(
        shouldStart = started,
        markerVisible = true,
        transitionStart = transitionStart,
        transitionEnd = length,
        fadeSeconds = fade,
        transitionStyle = TransitionStyle.EQUAL_POWER,
        reason = if (started) reason else "before-$reason-window",
    )
}

/** A stale analysis paired with the wrong track is worse than no analysis at all. */
internal fun analysisReadyForTrack(analysis: TrackAnalysis, track: TransitionTrackInfo?): Boolean {
    if (analysis.status.isBlank()) return true
    if (analysis.status != TrackAnalysis.STATUS_READY) return false
    return analysis.trackId.isBlank() || track?.id.isNullOrBlank() || analysis.trackId == track.id
}

/**
 * Plans the transition out of [currentTrack] and into [nextTrack].
 *
 * Called on every playback tick; the returned plan describes the transition
 * whether or not it has started yet.
 *
 * @param albumSequential true only when this is an album genuinely being
 *   played through in order, which is the sole case that earns a gapless
 *   handoff instead of a mix.
 * @param currentTime the outgoing track's playhead, in seconds.
 * @param advanced Advanced Automix: length from how well the pair agrees and
 *   how energetic the join is, edges on whole bars and downbeats, speed-ups
 *   of up to 10% to beat-match, an echo out where the outgoing track leaves
 *   singing, and another exit tried when the planned one sings over the
 *   incoming track. Off leaves every plan exactly as before.
 * @param phraseBars Apple-style Automix phrase length: `8` or `16` asks for a
 *   mix whose overlap is exactly that many bars of the outgoing track's own
 *   4/4 grid, both edges snapped onto phrase boundaries or downbeats. `0` (the
 *   default) leaves the adaptive overlap above in charge. A pair that cannot
 *   support a bar-aligned mix of that length — no trusted tempo, or too short
 *   to fit it — falls back to the ordinary smart plan rather than forcing a
 *   ragged one.
 * @param mixWindow Confine the mix to the last and first [MIX_WINDOW_SECONDS] of the pair — see
 *   [clampToMixWindow]. The desktop asks for it; the phone leaves it off, so its plans are
 *   unchanged.
 */
fun planTransition(
    analysis: TrackAnalysis = TrackAnalysis(),
    nextAnalysis: TrackAnalysis = TrackAnalysis(),
    currentTrack: TransitionTrackInfo? = null,
    nextTrack: TransitionTrackInfo? = null,
    currentTime: Double = 0.0,
    duration: Double = 0.0,
    fadeSeconds: Double = 6.0,
    minFadeSeconds: Double = 1.0,
    mode: CrossfadeMode = CrossfadeMode.STANDARD,
    albumSequential: Boolean = false,
    advanced: Boolean = false,
    phraseBars: Int = 0,
    mixWindow: Boolean = false,
    options: AutomixOptions = AutomixOptions(),
    recentVariant: FilterTransitionVariant? = null,
): TransitionPlan {
    val rawPlan = planTransitionInner(
        analysis = analysis,
        nextAnalysis = nextAnalysis,
        currentTrack = currentTrack,
        nextTrack = nextTrack,
        currentTime = currentTime,
        duration = duration,
        fadeSeconds = fadeSeconds,
        minFadeSeconds = minFadeSeconds,
        mode = mode,
        albumSequential = albumSequential,
        advanced = advanced,
        phraseBars = phraseBars,
        options = options,
        recentVariant = recentVariant,
    )
    val styledPlan = if (mode == CrossfadeMode.SMART) {
        applyAutomixOptions(rawPlan, analysis, nextAnalysis, options)
    } else {
        rawPlan
    }
    if (!mixWindow) return styledPlan
    return clampToMixWindow(
        styledPlan,
        length = max(duration.orZero(), trackDurationSeconds(currentTrack)),
        playbackTime = max(0.0, currentTime.orZero()),
    )
}

internal fun resolvedPhraseBars(preset: AutomixStylePreset, explicitPhraseBars: Int): Int {
    if (explicitPhraseBars == PHRASE_BARS_SHORT || explicitPhraseBars == PHRASE_BARS_LONG) {
        return explicitPhraseBars
    }
    return when (preset) {
        AutomixStylePreset.CLUB_BLEND -> PHRASE_BARS_LONG
        AutomixStylePreset.SMOOTH -> PHRASE_BARS_SHORT
        AutomixStylePreset.AUTO,
        AutomixStylePreset.RISE,
        AutomixStylePreset.FADE -> 0
    }
}

internal fun applyAutomixOptions(
    plan: TransitionPlan,
    analysis: TrackAnalysis,
    nextAnalysis: TrackAnalysis,
    options: AutomixOptions,
): TransitionPlan {
    if (plan.blocked || plan.transitionStyle == TransitionStyle.GAPLESS) {
        return plan.copy(stylePreset = options.preset)
    }
    var adjusted = when (options.preset) {
        AutomixStylePreset.AUTO -> plan
        AutomixStylePreset.FADE -> plan.copy(
            transitionStyle = TransitionStyle.EQUAL_POWER,
            incomingPlaybackRate = 1.0,
            outgoingPlaybackRate = 1.0,
            bassSwap = false,
            filterSweep = 0.0,
            phaseLock = false,
            echoSeconds = 0.0,
        )
        AutomixStylePreset.RISE -> plan.copy(
            transitionStyle = TransitionStyle.DJ_FILTER,
            filterSweep = FILTER_SWEEP,
            filterVariant = FilterTransitionVariant.HPF_WASH,
            bassSwap = false,
            echoSeconds = 0.0,
        )
        AutomixStylePreset.SMOOTH -> plan.copy(
            filterSweep = if (plan.transitionStyle == TransitionStyle.DJ_FILTER) FILTER_SWEEP * 0.6 else 0.0,
            bassSwapFraction = plan.bassSwapFraction.coerceIn(0.45, 0.60),
        )
        AutomixStylePreset.CLUB_BLEND -> if (plan.transitionStyle == TransitionStyle.DJ_BLEND) {
            plan.copy(
                bassSwap = true,
                bassSwapFraction = plan.bassSwapFraction.coerceIn(0.42, 0.58),
            )
        } else {
            plan
        }
    }
    val (outDb, inDb) = if (options.loudnessMatchEnabled) {
        computeTransitionLoudnessMatchDb(
            outgoing = analysis,
            incoming = nextAnalysis,
            transitionStart = adjusted.transitionStart,
            transitionEnd = adjusted.transitionEnd,
            incomingCueTime = adjusted.incomingCueTime,
        )
    } else {
        0.0 to 0.0
    }
    adjusted = adjusted.copy(
        outgoingGainDb = outDb,
        incomingGainDb = inDb,
        stylePreset = options.preset,
    )
    return adjusted
}

/**
 * Apple-style Automix window: mixing is confined to the last [MIX_WINDOW_SECONDS] of the outgoing
 * track and the first [MIX_WINDOW_SECONDS] of the incoming one. The planner's own overlaps are far
 * shorter than this in practice, so the clamp is a guard that keeps the invariant true no matter how
 * the anchors are ranked — it never lengthens a mix, only refuses to let one start too early or cue
 * too deep into the next track.
 */
internal fun clampToMixWindow(plan: TransitionPlan, length: Double, playbackTime: Double): TransitionPlan {
    if (plan.blocked || length <= 0.0) return plan
    var result = plan
    val earliestStart = (length - MIX_WINDOW_SECONDS).coerceAtLeast(0.0)
    if (result.transitionStart < earliestStart) {
        val end = result.transitionEnd.coerceAtLeast(earliestStart)
        result = result.copy(
            shouldStart = playbackTime >= earliestStart,
            transitionStart = earliestStart,
            transitionEnd = end,
            fadeSeconds = (end - earliestStart).coerceAtLeast(0.0),
        )
    }
    if (result.incomingCueTime > MIX_WINDOW_SECONDS) {
        result = result.copy(incomingCueTime = MIX_WINDOW_SECONDS)
    }
    return result
}

internal fun planTransitionInner(
    analysis: TrackAnalysis = TrackAnalysis(),
    nextAnalysis: TrackAnalysis = TrackAnalysis(),
    currentTrack: TransitionTrackInfo? = null,
    nextTrack: TransitionTrackInfo? = null,
    currentTime: Double = 0.0,
    duration: Double = 0.0,
    fadeSeconds: Double = 6.0,
    minFadeSeconds: Double = 1.0,
    mode: CrossfadeMode = CrossfadeMode.STANDARD,
    albumSequential: Boolean = false,
    advanced: Boolean = false,
    phraseBars: Int = 0,
    options: AutomixOptions = AutomixOptions(),
    recentVariant: FilterTransitionVariant? = null,
): TransitionPlan {
    val length = max(duration.orZero(), trackDurationSeconds(currentTrack))
    val playbackTime = max(0.0, currentTime.orZero())
    if (length <= 0) return blocked("no-duration")

    val standardFade = clamp(fadeSeconds, minFadeSeconds, 12.0)
    if (mode != CrossfadeMode.SMART) {
        return standardTransition(length, playbackTime, standardFade, minFadeSeconds)
    }

    if (length < MIN_SMART_DURATION_SECONDS) {
        return blocked("short-duration-guard", transitionStart = length, transitionEnd = length)
    }

    val analyzedContentEnd = analysis.contentEndTime.orZero().takeIf { it != 0.0 } ?: length
    val finalMixAnchor = if (analyzedContentEnd > 0 && analyzedContentEnd <= length) {
        analyzedContentEnd
    } else {
        length
    }
    // Ranked once and kept: the best is the anchor (what [resolveMixOutAnchor]
    // answers), and the rest are where an advanced plan looks for a vocal-free exit.
    val rankedMixOuts = rankMixOutCandidates(analysis, finalMixAnchor, length)
    val mixOutAnchor = rankedMixOuts.firstOrNull()
        ?.let { MixOutAnchor(it.time, it.type, it.discardedMusicSeconds) }
        ?: MixOutAnchor(finalMixAnchor, "content_end", 0.0)
    val hasInteriorMixOut = mixOutAnchor.time < finalMixAnchor - 1

    if (albumSequential && sameAlbum(currentTrack, nextTrack) && !hasInteriorMixOut) {
        val transitionStart = max(0.0, length - 0.45)
        val started = playbackTime >= transitionStart
        return TransitionPlan(
            shouldStart = started,
            markerVisible = true,
            transitionStart = transitionStart,
            transitionEnd = length,
            fadeSeconds = 0.12,
            transitionStyle = TransitionStyle.GAPLESS,
            reason = if (started) "same-album-gapless" else "before-gapless-window",
        )
    }

    if (isSpokenOrLive(currentTrack) || isSpokenOrLive(nextTrack)) {
        return blocked("blocked-speech-or-live")
    }

    if (!analysisReadyForTrack(analysis, currentTrack) ||
        !analysisReadyForTrack(nextAnalysis, nextTrack)
    ) {
        return standardTransition(
            length,
            playbackTime,
            standardFade,
            minFadeSeconds,
            "smart-analysis-fallback",
        )
    }

    val preferredMixAnchor = min(length, mixOutAnchor.time)
    val mixAnchor =
        if (playbackTime >= preferredMixAnchor - 0.05 && preferredMixAnchor < finalMixAnchor - 1) {
            finalMixAnchor
        } else {
            preferredMixAnchor
        }

    val policy = assessTransitionTier(analysis, nextAnalysis, advanced)
    if (policy.tier == TransitionTier.PLAIN_CROSSFADE) {
        val transitionStart = max(0.0, mixAnchor - standardFade)
        val started = playbackTime >= transitionStart
        return TransitionPlan(
            shouldStart = started,
            markerVisible = true,
            transitionStart = transitionStart,
            transitionEnd = mixAnchor,
            fadeSeconds = mixAnchor - transitionStart,
            transitionStyle = TransitionStyle.EQUAL_POWER,
            incomingCueTime = incomingStartPoint(nextAnalysis),
            policyReasons = policy.reasons,
            reason = if (started) "smart-plain-crossfade" else "before-plain-crossfade-window",
        )
    }

    val nextLength = max(nextAnalysis.duration.orZero(), trackDurationSeconds(nextTrack))

    // A pair no speed-up can match that also clashes in key or sings on both
    // sides has nothing a DJ gesture can fix: every one of them put two loud,
    // unsynced songs on top of each other mid-arrangement. The listener's own
    // crossfade at the real end of the song, into the incoming intro, is what
    // sounds right for these.
    if (isUnmixablePair(analysis, nextAnalysis, harmonicAware = options.harmonicAwareEnabled)) {
        val transitionStart = max(0.0, finalMixAnchor - standardFade)
        val incomingCueTime = incomingStartPoint(nextAnalysis)
        val started = playbackTime >= transitionStart
        val measuredVocalOverlap = plannedVocalOverlap(
            analysis = analysis,
            nextAnalysis = nextAnalysis,
            transitionStart = transitionStart,
            transitionEnd = finalMixAnchor,
            incomingCueTime = incomingCueTime,
            incomingPlaybackRate = 1.0,
        )
        val vocalOverlap = max(
            measuredVocalOverlap,
            if (analysis.vocalActivityMask.isEmpty() || nextAnalysis.vocalActivityMask.isEmpty()) {
                VOCAL_MASK_MISSING_PROTECTION
            } else {
                0.0
            },
        )
        val allowEcho = options.preset != AutomixStylePreset.FADE &&
            vocalOverlap < VOCAL_SAFE_FALLBACK_THRESHOLD
        return TransitionPlan(
            shouldStart = started,
            markerVisible = true,
            transitionStart = transitionStart,
            transitionEnd = finalMixAnchor,
            fadeSeconds = finalMixAnchor - transitionStart,
            transitionStyle = if (allowEcho) TransitionStyle.DJ_FILTER else TransitionStyle.EQUAL_POWER,
            filterSweep = if (allowEcho) FILTER_SWEEP else 0.0,
            filterVariant = if (allowEcho) FilterTransitionVariant.ECHO_RIDE else FilterTransitionVariant.SWEEP,
            echoSeconds = if (allowEcho) unmixableEchoSeconds(nextAnalysis) else 0.0,
            incomingCueTime = incomingCueTime,
            incomingHandoffTime = incomingCueTime,
            vocalOverlap = vocalOverlap,
            policyReasons = policy.reasons + "unmixable-pair",
            reason = when {
                allowEcho && started -> "smart-unmixable-echo"
                allowEcho -> "before-unmixable-echo"
                started -> "smart-unmixable-crossfade"
                else -> "before-unmixable-crossfade"
            },
        )
    }

    // Apple-style Automix: when the listener fixed the phrase length (or chose
    // Club Blend / Smooth), a bar-aligned mix of that many bars takes priority.
    // A null answer means the evidence will not support it, so adaptive runs.
    val effectivePhraseBars = resolvedPhraseBars(options.preset, phraseBars)
    if (effectivePhraseBars == PHRASE_BARS_SHORT || effectivePhraseBars == PHRASE_BARS_LONG) {
        phraseBarPlan(
            analysis = analysis,
            nextAnalysis = nextAnalysis,
            length = length,
            nextLength = nextLength,
            phraseBars = effectivePhraseBars,
            mixAnchor = mixAnchor,
            advanced = advanced,
        )?.let { plan ->
            if (playbackTime < plan.transitionEnd) {
                val started = playbackTime >= plan.transitionStart
                return capIncomingSkip(
                    plan.copy(
                        shouldStart = started,
                        policyReasons = policy.reasons,
                        reason = if (started) "smart-phrase-$effectivePhraseBars-bar" else "before-phrase-$effectivePhraseBars-bar",
                    ),
                    nextAnalysis,
                    nextLength,
                )
            }
        }
    }

    phraseSwitch(analysis, nextAnalysis, length, nextLength, advanced)
        ?.takeIf { playbackTime < it.transitionEnd }
        ?.let { plan ->
            val started = playbackTime >= plan.transitionStart
            return capIncomingSkip(
                plan.copy(
                    shouldStart = started,
                    policyReasons = policy.reasons,
                    reason = if (started) "smart-phrase-switch" else "before-phrase-switch",
                ),
                nextAnalysis,
                nextLength,
            )
        }

    val traits = if (advanced) PairTraits(analysis, nextAnalysis) else null
    val primary = mixPlan(analysis, nextAnalysis, mixAnchor, mixOutAnchor.type, nextLength, traits, recentVariant)
    // An exit where the outgoing track is still singing over the incoming one
    // is worth trading for another the analysis ranked, if one halves the
    // collision. Only planned while it could still be taken: once the playhead
    // is past a start, that plan has already been armed or lost.
    val plan = if (traits != null &&
        primary.vocalOverlap > VOCAL_REROUTE_OVERLAP &&
        playbackTime < primary.transitionStart
    ) {
        rankedMixOuts.asSequence()
            .filter { abs(it.time - mixAnchor) > 1.0 && it.time <= length }
            .take(MAX_REROUTE_CANDIDATES)
            .map { mixPlan(analysis, nextAnalysis, it.time, it.type, nextLength, traits, recentVariant) }
            .filter { playbackTime < it.transitionStart }
            .minByOrNull { it.vocalOverlap }
            ?.takeIf { it.vocalOverlap <= primary.vocalOverlap * VOCAL_REROUTE_GAIN }
            ?: primary
    } else {
        primary
    }
    val started = playbackTime >= plan.transitionStart
    return capIncomingSkip(
        plan.copy(
            shouldStart = started,
            policyReasons = policy.reasons,
            reason = if (started) plan.reason else "before-${plan.reason}",
        ),
        nextAnalysis,
        nextLength,
    )
}

/**
 * The adaptive overlap ending at [mixAnchor]: a beat-matched blend when the
 * tempi agree, a filter ride when they don't. Timing only; the caller
 * decides whether it has started.
 */
internal fun mixPlan(
    analysis: TrackAnalysis,
    nextAnalysis: TrackAnalysis,
    mixAnchor: Double,
    mixOutType: String,
    nextLength: Double,
    traits: PairTraits?,
    recentVariant: FilterTransitionVariant? = null,
): TransitionPlan {
    val currentBpm = analysis.bpm.orZero()
    val nextBpm = nextAnalysis.bpm.orZero()
    val gridBeatSeconds = if (traits?.outgoingGrid == true) 60 / currentBpm else 0.0
    val filterVariant = if (traits != null) {
        fallbackVariantFor(
            analysis = analysis,
            nextAnalysis = nextAnalysis,
            exitAt = mixAnchor,
            beatSeconds = if (currentBpm > 0) 60 / currentBpm else 0.0,
            recentVariant = recentVariant,
            keyClash = traits.keyClash,
        )
    } else {
        FilterTransitionVariant.SWEEP
    }
    val energy = if (traits != null) {
        energyScale(analysis, nextAnalysis, traits, mixAnchor, gridBeatSeconds)
    } else {
        1.0
    }
    val (overlap, transitionBeats, incomingPlaybackRate) = adaptiveOverlap(
        analysis, nextAnalysis, traits, energy, filterVariant,
    )
    val handoffBpm = if (currentBpm > 0) currentBpm else nextBpm
    // Advanced also blends any pair a speed-up matches on two trusted grids —
    // the 5-10% apart that used to be left to a filter ride.
    val sameBeatBlend = (traits == null || incomingPlaybackRate >= 1.0) && (
        currentBpm > 0 && nextBpm > 0 &&
            abs(1 - normalizedTempoRatio(currentBpm, nextBpm)) <= 0.05 &&
            (analysis.beatConfidence.orZero() >= 0.2 || nextAnalysis.beatConfidence.orZero() >= 0.2) ||
            traits?.phaseLockable == true
        )
    val outgoingArrangementOverlap =
        if (sameBeatBlend && mixOutType == "content_end") {
            min(ARRANGEMENT_OVERLAP_BEATS * 60 / currentBpm, MAX_DISCARDED_MUSIC_SECONDS)
        } else {
            0.0
        }
    val arrangementEnd = max(0.0, mixAnchor - outgoingArrangementOverlap)
    // Advanced: the exit pulled back onto a downbeat, so whatever the incoming
    // track lands on at the end of the overlap lands on the one.
    val mixEnd = if (gridBeatSeconds > 0) {
        onDownbeatBefore(analysis, arrangementEnd, 4 * gridBeatSeconds)
    } else {
        arrangementEnd
    }
    val maxBeats = if (traits != null) MAX_ADVANCED_BEATS.toDouble() else AUTO_TRANSITION_MAX_BEATS
    val fallbackMaxSeconds = when (filterVariant) {
        FilterTransitionVariant.SWEEP -> 8.0
        FilterTransitionVariant.BASS_HANDOFF -> 7.0
        FilterTransitionVariant.ECHO_RIDE -> 7.0
        FilterTransitionVariant.HPF_WASH -> 6.5
        FilterTransitionVariant.DROP_CUT -> 2.8
    }
    val maxSeconds = when {
        traits != null && !sameBeatBlend -> fallbackMaxSeconds
        traits != null && energy > 1 -> CALM_MAX_SECONDS
        else -> AUTO_TRANSITION_MAX_SECONDS
    }
    val maximumOverlap = minOf(
        if (handoffBpm > 0) (maxBeats * 60) / handoffBpm else maxSeconds,
        maxSeconds,
        mixEnd * 0.4,
        if (nextLength > 0) nextLength * 0.4 else maxSeconds,
    )
    val handoffBeats = if (sameBeatBlend) 8 else 4
    val beatSeconds = if (handoffBpm > 0) 60 / handoffBpm else 0.5
    val handoffSeconds = if (handoffBpm > 0) {
        clamp((handoffBeats * 60) / handoffBpm, 2.0, if (sameBeatBlend) 6.0 else 5.0)
    } else {
        4.0
    }
    val analyzedPickup = nextAnalysis.audibleStartTime ?: nextAnalysis.pickupTime
    val pickupSeconds = if (analyzedPickup != null && analyzedPickup.isFinite() && analyzedPickup >= 0) {
        analyzedPickup
    } else {
        0.0
    }
    val incomingDropTime = incomingCuePoint(nextAnalysis, latestIncomingCue(nextLength))
    val alignedIncomingBpm = alignTempoOctave(currentBpm, nextBpm)
    val requestedIncomingHandoff =
        if (sameBeatBlend && alignedIncomingBpm > 0) {
            incomingDropTime + ARRANGEMENT_OVERLAP_BEATS * 60 / alignedIncomingBpm
        } else {
            incomingDropTime
        }
    val maxIncomingHandoff = nextLength - MIN_INCOMING_CLEARANCE_SECONDS
    val incomingHandoffTime =
        if (maxIncomingHandoff >= incomingDropTime) {
            min(requestedIncomingHandoff, maxIncomingHandoff)
        } else {
            incomingDropTime
        }
    val rawIncomingCueTime = incomingStartPoint(nextAnalysis)

    val finalIncomingCueTime: Double
    val transitionStart: Double

    if (sameBeatBlend && beatSeconds > 0) {
        val introDropTime = incomingHandoffTime / max(0.8, incomingPlaybackRate)
        val clamped = clamp(introDropTime, min(12.0, maximumOverlap), maximumOverlap)
        val totalOverlap = if (traits != null) wholeBars(clamped, beatSeconds, maximumOverlap) else clamped
        val targetStart = max(0.0, mixEnd - totalOverlap)
        val earliestTransitionStart = max(0.0, mixEnd - maximumOverlap)
        transitionStart = alignedTransitionStart(
            analysis,
            targetStart,
            mixEnd - 0.05,
            preferEarlier = true,
            minimum = earliestTransitionStart,
        )
        finalIncomingCueTime =
            max(0.0, incomingHandoffTime - (mixEnd - transitionStart) * incomingPlaybackRate)
    } else {
        val clamped = clamp(overlap, min(handoffSeconds, maximumOverlap), maximumOverlap)
        val actualOverlap = if (traits != null) wholeBars(clamped, beatSeconds, maximumOverlap) else clamped
        val targetStart = max(0.0, mixEnd - actualOverlap)
        val earliestTransitionStart = max(0.0, mixEnd - maximumOverlap)
        transitionStart = alignedTransitionStart(
            analysis,
            targetStart,
            mixEnd - 0.05,
            preferEarlier = false,
            minimum = earliestTransitionStart,
        )
        // No shared grid to land the incoming arrangement on, so the overlap
        // sits over the incoming intro instead: cueing an unmatched song at its
        // drop put two full arrangements on top of each other.
        finalIncomingCueTime = rawIncomingCueTime
    }

    val alignedOverlap = mixEnd - transitionStart
    val hasBassContent = analysis.lowEnergyCurve.isNotEmpty() || nextAnalysis.lowEnergyCurve.isNotEmpty()
    val measuredVocalOverlap = plannedVocalOverlap(
        analysis = analysis,
        nextAnalysis = nextAnalysis,
        transitionStart = transitionStart,
        transitionEnd = mixEnd,
        incomingCueTime = finalIncomingCueTime,
        incomingPlaybackRate = incomingPlaybackRate,
    )
    // A missing time mask must not mean "instrumental". Whole-track vocal
    // likelihood is less precise, but it is a safe fallback when either side
    // has not produced its mask yet.
    val vocalOverlap = max(
        measuredVocalOverlap,
        if (
            traits?.vocalConflict == true &&
            (analysis.vocalActivityMask.isEmpty() || nextAnalysis.vocalActivityMask.isEmpty())
        ) VOCAL_MASK_MISSING_PROTECTION else 0.0,
    )
    val vocalSafeFallback = !sameBeatBlend && vocalOverlap >= VOCAL_SAFE_FALLBACK_THRESHOLD
    val resolvedFilterVariant = if (vocalSafeFallback) FilterTransitionVariant.SWEEP else filterVariant
    val echoSeconds = if (
        !sameBeatBlend &&
        !vocalSafeFallback &&
        (resolvedFilterVariant == FilterTransitionVariant.ECHO_RIDE ||
            resolvedFilterVariant == FilterTransitionVariant.DROP_CUT)
    ) {
        unmixableEchoSeconds(nextAnalysis)
    } else {
        0.0
    }
    return TransitionPlan(
        markerVisible = true,
        transitionStart = transitionStart,
        transitionEnd = mixEnd,
        fadeSeconds = alignedOverlap,
        handoffStartSeconds = 0.0,
        handoffDuration = alignedOverlap,
        incomingCueTime = finalIncomingCueTime,
        incomingHandoffTime = incomingHandoffTime,
        incomingPlaybackRate = incomingRateFor(incomingPlaybackRate, traits != null),
        outgoingPlaybackRate = outgoingRateFor(incomingPlaybackRate, traits != null),
        pickupSeconds = pickupSeconds,
        transitionBeats = transitionBeats,
        bassSwap = sameBeatBlend || hasBassContent,
        transitionStyle = if (sameBeatBlend) TransitionStyle.DJ_BLEND else TransitionStyle.DJ_FILTER,
        // The two styles are alternatives, not a scale: a matched pair hands the
        // low end over on a beat and otherwise stays open, while an unmatched
        // pair has no shared grid to hand anything over on and instead pulls the
        // outgoing track behind a closing low-pass. Left at zero on the blend
        // branch so the renderer doesn't do both at once.
        filterSweep = if (sameBeatBlend) 0.0 else FILTER_SWEEP,
        filterVariant = if (sameBeatBlend) FilterTransitionVariant.SWEEP else resolvedFilterVariant,
        vocalOverlap = vocalOverlap,
        beatSeconds = gridBeatSeconds,
        // Tempo is fixed while audible. Live phase-lock pulses changed
        // AudioTrack playback parameters mid-buffer and cracked on some phones.
        phaseLock = false,
        echoSeconds = echoSeconds,
        reason = "smart-duration",
    )
}
