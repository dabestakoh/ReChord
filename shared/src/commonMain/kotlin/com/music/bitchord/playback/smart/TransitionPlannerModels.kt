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

/** Which crossfade behaviour the listener asked for. */
enum class CrossfadeMode { STANDARD, SMART }

/**
 * User-configurable AutoMix options passed from Settings into [planTransition].
 *
 * Defaults preserve existing AutoMix behavior so callers that omit this parameter
 * get identical plans.
 */
data class AutomixOptions(
    val preset: AutomixStylePreset = AutomixStylePreset.AUTO,
    val loudnessMatchEnabled: Boolean = true,
    val harmonicAwareEnabled: Boolean = true,
)

/**
 * The minimal facts about a queue item the planner needs, independent of
 * Media3's `MediaItem` — kept separate so this file stays pure and testable
 * without constructing one.
 */
data class TransitionTrackInfo(
    val id: String,
    val durationMs: Long,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumId: String = "",
)

/**
 * Four bars. Overlaps are counted in beats because that is what the ear
 * hears; the seconds values are rails for tempi where four bars would be
 * absurd, not the primary control. Eight to sixteen beats is the range the
 * automatic-DJ literature reports for stable dance material, and less for
 * dense pop.
 */
internal const val AUTO_TRANSITION_MAX_BEATS = 16.0
internal const val AUTO_MIN_SECONDS = 4.0
internal const val AUTO_FAST_TRACK_MIN_SECONDS = 6.0
internal const val AUTO_TRANSITION_MAX_SECONDS = 12.0
internal const val AUTO_FALLBACK_SECONDS = 8.0

/**
 * The Automix window: a mix lives entirely within the last 30 s of the outgoing track and the first
 * 30 s of the incoming one. See [clampToMixWindow].
 */
internal const val MIX_WINDOW_SECONDS = 30.0

/** Below this a track would spend too much of itself transitioning to be worth planning. */
internal const val MIN_SMART_DURATION_SECONDS = 45.0

/** Leave enough incoming material after a calibrated handoff to avoid landing in its outro. */
internal const val MIN_INCOMING_CLEARANCE_SECONDS = 5.0

internal val KEY_INDEX = mapOf(
    "C" to 0, "C♯" to 1, "D♭" to 1, "D" to 2, "D♯" to 3, "E♭" to 3,
    "E" to 4, "F" to 5, "F♯" to 6, "G♭" to 6, "G" to 7, "G♯" to 8,
    "A♭" to 8, "A" to 9, "A♯" to 10, "B♭" to 10, "B" to 11,
)

/** Spoken word, in any of a track's title, artist or album: mixing it is never wanted. */
internal val SPOKEN_TEXT = Regex(
    """\b(podcast|episode|audiobook|concert)\b""",
    RegexOption.IGNORE_CASE,
)

/**
 * A live recording, read off a title or album. Only the way a release *labels*
 * one counts — "(Live)", "[Live at Wembley]", "Song - Live", an album called
 * "Live at …" or "Live: …" — because the bare word was matching ordinary song
 * titles: "Live It Up", "Live Your Life", "Live While We're Young" were all
 * refused a mix, and a refused pair gets no seek-bar marker either.
 */
internal val LIVE_TEXT = Regex(
    // A bracketed tag: "(Live)", "(Acoustic Live)", "[Live at Wembley]", "(Live Version)".
    """[(\[]\s*(?:[^)\]]*\s)?live(?:\s+(?:at|from|in|on|version|session|recording|performance|edit)\b[^)\]]*)?\s*[)\]]""" +
        // A dash suffix: "Song - Live", "Song – Live from the Garden".
        """|[-–—]\s*live(?:\s+(?:at|from|in|on|version|session|recording|performance|edit)\b.*)?\s*$""" +
        // A live album: "Live at Wembley", "Live: At The Hall".
        """|^\s*live\s*(?::|\s(?:at|from|in|on)\b)""",
    RegexOption.IGNORE_CASE,
)

/** Whether [track] is spoken word or a live recording, which a transition leaves alone. */
internal fun isSpokenOrLive(track: TransitionTrackInfo?): Boolean {
    if (track == null) return false
    if (SPOKEN_TEXT.containsMatchIn(itemText(track))) return true
    // Not the artist: there is a band called Live.
    return LIVE_TEXT.containsMatchIn(track.title) || LIVE_TEXT.containsMatchIn(track.album)
}

/** For tests: whether a pair would be refused as spoken word or live. */
internal fun isSpokenOrLiveForTest(title: String, artist: String = "", album: String = ""): Boolean =
    isSpokenOrLive(TransitionTrackInfo(id = "t", durationMs = 0L, title = title, artist = artist, album = album))

/** How the renderer should execute a planned transition. */
enum class TransitionStyle {
    /** A constant-power fade, unfiltered. The only style the bottom tier permits. */
    EQUAL_POWER,

    /** Album siblings played through: a near-instant handoff, not a mix. */
    GAPLESS,

    /** Beat-aligned blend with a bass swap, for matching or near-matching tempi. */
    DJ_BLEND,

    /** Filtered handoff for tempi too far apart to blend flat. */
    DJ_FILTER,
}

/**
 * The gesture used inside an unmatched-tempo [TransitionStyle.DJ_FILTER].
 *
 * This is deterministic per pair rather than random per planner tick: the
 * planner runs repeatedly while a song plays, and a genuinely random answer
 * would make the marker and the renderer change their minds before arming.
 */
enum class FilterTransitionVariant {
    /** Strong complementary high/low-pass sweep. */
    SWEEP,

    /** Lighter colour change with a conspicuous low-end and fader handoff. */
    BASS_HANDOFF,

    /** Filter ride whose outgoing side trails away through the incoming-pocketed tape echo. */
    ECHO_RIDE,

    /** Upward high-pass tension wash on outgoing releasing into a clean incoming drop. */
    HPF_WASH,

    /** Tight, high-impact downbeat drop-cut with outgoing echo tail into a punchy entry. */
    DROP_CUT,
}

/**
 * The planned transition for one pair of tracks, in outgoing-track timeline
 * seconds.
 *
 * A plan is produced on every tick; [shouldStart] is what says the playhead
 * has actually reached it. [markerVisible] is separate because a future UI
 * may want to draw the upcoming transition before it begins. When [blocked]
 * is true nothing should happen at all and [reason] says why.
 */
data class TransitionPlan(
    val shouldStart: Boolean = false,
    val markerVisible: Boolean = false,
    val blocked: Boolean = false,
    val reason: String = "",
    val transitionStart: Double = 0.0,
    val transitionEnd: Double = 0.0,
    val fadeSeconds: Double = 0.0,
    val transitionStyle: TransitionStyle = TransitionStyle.EQUAL_POWER,
    /** Where in the incoming track playback should be cued to when the transition opens. */
    val incomingCueTime: Double = 0.0,
    /** Where the incoming track's arrangement lands, on its own timeline. */
    val incomingHandoffTime: Double = 0.0,
    val incomingPlaybackRate: Double = 1.0,
    /**
     * Advanced Automix: the speed-up the *outgoing* track is brought up to
     * over its last beats before the blend, when it is the slower of the two.
     * Tempo only ever moves up, so at most one of this and
     * [incomingPlaybackRate] is above 1, and neither is ever below it.
     */
    val outgoingPlaybackRate: Double = 1.0,
    val handoffStartSeconds: Double = 0.0,
    val handoffDuration: Double = 0.0,
    val pickupSeconds: Double = 0.0,
    val transitionBeats: Int = 0,
    val bassSwap: Boolean = false,
    val handoffFraction: Double = HANDOFF_FRACTION,
    val bedPosition: Double = BED_POSITION,
    val bassSwapFraction: Double = 0.7,
    val filterSweep: Double = 0.0,
    /** The stable per-pair gesture for [TransitionStyle.DJ_FILTER]. */
    val filterVariant: FilterTransitionVariant = FilterTransitionVariant.SWEEP,
    /**
     * How strongly the two tracks are expected to be singing over each other
     * through this overlap, 0..1; see [vocalOverlapAmount].
     *
     * Separate from [filterSweep] because they answer to different things.
     * [filterSweep] is a property of the *style* — a filter ride is what an
     * unmatched pair gets instead of a beat-matched blend — and a blend
     * deliberately asks for none of it. This is a property of the *material*, and
     * it applies whatever the style: two tempo-matched vocals sitting on the same
     * grid is the case a blend handles worst, precisely because nothing about the
     * arrangement is going to separate them.
     *
     * Zero whenever either track lacks a vocal mask, which leaves every style
     * rendering exactly as it did before this existed.
     */
    val vocalOverlap: Double = 0.0,
    /**
     * The tempi the overlap is built on, which are **not** the analyses' raw
     * BPMs: the incoming one has been folded into the outgoing one's octave.
     * Zero when the plan is not beat-matched.
     */
    val outgoingBpm: Double = 0.0,
    val incomingBpm: Double = 0.0,
    /**
     * One beat of the outgoing grid in seconds, or 0 when that grid is not
     * trusted. Advanced Automix lands its gain and filter moves on these beats.
     */
    val beatSeconds: Double = 0.0,
    /**
     * Both grids are trusted and the tempi are matched, so the renderer may
     * nudge the incoming track's speed to hold the two beats in phase.
     */
    val phaseLock: Boolean = false,
    /**
     * Advanced Automix echo out: the delay time, in seconds, the outgoing
     * track's last beat repeats at as it leaves, or 0 for no echo. Planned only
     * where the outgoing file has at least [ECHO_REPEATS] of these left after
     * the transition ends, because the tail is generated from the outgoing
     * player's own (silenced) audio and dies with it.
     */
    val echoSeconds: Double = 0.0,
    /** Why the policy landed where it did, when it declined to be more ambitious. */
    val policyReasons: List<String> = emptyList(),
    /**
     * Attenuation-only loudness leveling (in dB, `[-6.0, 0.0]`) applied to the louder side
     * during the transition window when track normalization is inactive. Zero means untouched.
     */
    val outgoingGainDb: Double = 0.0,
    val incomingGainDb: Double = 0.0,
    /** The user-selected style preset used to shape this plan. */
    val stylePreset: AutomixStylePreset = AutomixStylePreset.AUTO,
) {
    /** Convenience for the engine, which schedules in milliseconds. */
    val fadeMs: Long get() = (fadeSeconds * 1000).roundToLong()
}

internal fun blocked(reason: String, transitionStart: Double = 0.0, transitionEnd: Double = 0.0) =
    TransitionPlan(
        blocked = true,
        reason = reason,
        transitionStart = transitionStart,
        transitionEnd = transitionEnd,
    )

