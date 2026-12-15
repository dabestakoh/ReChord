package com.music.bitchord.widget

import androidx.annotation.LayoutRes
import com.music.bitchord.R

/**
 * How the deck is put on screen. Each is a layout whose animations the launcher
 * plays by itself when it inflates them, so ReChord draws no frames.
 *
 * A launcher handed the layout it already has updates it in place, which is what
 * keeps a record turning through a Like. It also means a swap can't follow the
 * same swap, hence the two of each, taken in turns.
 */
internal enum class DeckVariant(
    @LayoutRes val layout: Int,
    val spins: Boolean = false,
    val armDown: Boolean = false,
    val change: Boolean = false,
) {
    /** Nothing moves. The only one with the arm in either place. */
    REST(R.layout.widget_vinyl_deck_rest),

    /** The arm comes off the record. */
    LIFT(R.layout.widget_vinyl_deck_lift),

    /** The arm goes onto the record. */
    LAND(R.layout.widget_vinyl_deck_land, armDown = true),

    /** The arm goes onto the record and it starts to turn. */
    START(R.layout.widget_vinyl_deck_start, spins = true, armDown = true),

    /** Already turning, with the arm already down. */
    TURN(R.layout.widget_vinyl_deck_turn, spins = true, armDown = true),
    CHANGE_TURN_A(R.layout.widget_vinyl_deck_change_turn_a, spins = true, armDown = true, change = true),
    CHANGE_TURN_B(R.layout.widget_vinyl_deck_change_turn_b, spins = true, armDown = true, change = true),
    CHANGE_LAND_A(R.layout.widget_vinyl_deck_change_land_a, armDown = true, change = true),
    CHANGE_LAND_B(R.layout.widget_vinyl_deck_change_land_b, armDown = true, change = true),

    /** The new record waits, arm clear of it, for its sound. */
    CHANGE_WAIT_A(R.layout.widget_vinyl_deck_change_wait_a, change = true),
    CHANGE_WAIT_B(R.layout.widget_vinyl_deck_change_wait_b, change = true),
    ;

    /** What is left once the one-off movement is over. */
    fun settled(): DeckVariant = if (spins) TURN else REST

    /** The same thing in a layout the launcher has to start afresh. */
    fun restarted(): DeckVariant = when {
        !spins -> this
        this == TURN -> START
        else -> TURN
    }
}

/** What a widget's deck is showing. */
internal data class DeckState(val trackId: String?, val phase: PlaybackPhase, val variant: DeckVariant)

/** The deck to show next. [previous] is null when nothing is known of the last one, so nothing is replayed. */
internal fun nextDeck(
    previous: DeckState?,
    trackId: String?,
    phase: PlaybackPhase,
    motion: WidgetMotion,
): DeckState = DeckState(trackId, phase, nextVariant(previous, trackId, phase, motion))

private fun nextVariant(
    previous: DeckState?,
    trackId: String?,
    phase: PlaybackPhase,
    motion: WidgetMotion,
): DeckVariant {
    if (motion == WidgetMotion.STILL) return DeckVariant.REST
    val spin = motion == WidgetMotion.SPIN
    val playing = phase == PlaybackPhase.PLAYING
    val changed = previous?.trackId != null && trackId != null && previous.trackId != trackId
    if (changed && phase != PlaybackPhase.STOPPED) {
        val (a, b) = when {
            !playing -> DeckVariant.CHANGE_WAIT_A to DeckVariant.CHANGE_WAIT_B
            spin -> DeckVariant.CHANGE_TURN_A to DeckVariant.CHANGE_TURN_B
            else -> DeckVariant.CHANGE_LAND_A to DeckVariant.CHANGE_LAND_B
        }
        return if (previous?.variant == a) b else a
    }
    val wasPlaying = previous?.phase == PlaybackPhase.PLAYING
    return when {
        // Unknown before: straight to how it should look.
        previous == null -> if (playing && spin) DeckVariant.TURN else DeckVariant.REST
        playing && !wasPlaying -> if (spin) DeckVariant.START else DeckVariant.LAND
        playing -> when {
            previous.variant.spins == spin -> previous.variant
            spin -> DeckVariant.TURN
            else -> DeckVariant.REST
        }
        wasPlaying -> DeckVariant.LIFT
        // Paused, or still loading, as it was. Left exactly alone.
        !changed && !previous.variant.armDown -> previous.variant
        else -> DeckVariant.REST
    }
}
