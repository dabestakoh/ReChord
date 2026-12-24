package com.music.bitchord.ui.player.layouts.tapedeck

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import com.music.bitchord.data.model.Song
import com.music.bitchord.ui.player.layouts.common.swipeIdentity
import kotlin.math.PI

// Where portrait's new supply reel slides in from, as shares of the stage width (the take-up mirrors it).
private const val NEW_FROM_X = 0.85f

/** Reload time at which the old title has faded out (the old reels have left) and the new one starts in. */
internal const val CAPTION_SWAP = 0.40f

/** Share of the reload the new title takes to fade in, matching the new reels' arrival. */
private const val CAPTION_FADE_IN = 0.3f

private const val NEW_FROM_Y = 0.08f

/**
 * The rest of a song's tape being wound onto the take-up reel before its reels leave, [wound] (0 to 1) of
 * the way from [from], how far through the song it was. Layers of even thickness come off one per turn, so
 * how far each reel has turned follows from how much its pack has shrunk or grown.
 */
internal class WindOn(private val from: Float, wound: Float) {
    /** How far through the tape the reels are now. */
    val progress: Float = wound.coerceIn(0f, 1f).let { from + (1f - from) * it * it * (3f - 2f * it) }

    /** Degrees each reel has turned, both the way they play. */
    val supplyTurn: Float get() = turnBetween(reelPackFraction(progress), reelPackFraction(from))
    val takeUpTurn: Float get() = turnBetween(reelPackFraction(1f - from), reelPackFraction(1f - progress))

    /** The tape that has run through the deck, in reel radii. */
    val length: Float
        get() {
            val a = reelPackFraction(from)
            val b = reelPackFraction(progress)
            return (a * a - b * b) / (2f * PACK_PER_TURN) * 2f * PI.toFloat()
        }

    private fun turnBetween(small: Float, large: Float) = (large - small) / PACK_PER_TURN * 360f

    companion object {
        // A whole reel winds on in this many turns: few enough for the eye to follow them.
        private const val FULL_TURNS = 3f
        private const val PACK_PER_TURN = (REEL_FULL_FRACTION - REEL_CORE_FRACTION) / FULL_TURNS

        /** How long winding on takes from [from]: longer the more tape is left, and nothing at the song's end. */
        fun millis(from: Float): Float = (1f - from.coerceIn(0f, 1f)).let { if (it < 0.01f) 0f else 300f + 900f * it }
    }
}

/** Where each beat of the reload stands at [t] (0 to 1 across [RELOAD_MS]). */
internal class ReloadBeats(t: Float) {
    /** The old tape's tail running off the supply reel and onto the take-up reel: 0 still joined, 1 wound on. */
    val unthread: Float = easeInOut((t / 0.17f).coerceIn(0f, 1f))

    /** Old reels leaving the deck: 0 seated, 1 gone. */
    val out: Float = easeInOut(((t - 0.15f) / 0.25f).coerceIn(0f, 1f))

    /** New reels arriving and settling on the spindles: 0 away, 1 seated (overshoots a little). */
    val into: Float = easeOutBack(((t - 0.33f) / 0.31f).coerceIn(0f, 1f))

    /** The new tape's end being drawn from the supply reel along the rollers to the take-up reel: 0 to 1. */
    val thread: Float = easeInOut(((t - 0.59f) / 0.36f).coerceIn(0f, 1f))

    val oldVisible: Boolean get() = out < 1f
}

/**
 * Where a song change's reload begins, so that one interrupting another carries on from the frame on screen:
 * the clock [t], how much of the old tape (last seen at [windFrom]) is already [wound] on, and how far the
 * outgoing reels had got when they were themselves still arriving ([arrival], a reload time; 1 = fully seated).
 */
internal class ReloadStart(val t: Float, val windFrom: Float, val wound: Float, val arrival: Float) {
    private val arrived = ReloadBeats(arrival)

    /** Whether the outgoing reels were threaded; if not, their loose tape is drawn back onto the supply reel. */
    val threaded: Boolean get() = arrived.thread >= 1f

    /** How far from the deck the outgoing reels were when interrupted. */
    val away: Float = 1f - arrived.into

    /** How much of the tape path the outgoing tape still covers at [beats]. */
    fun threadLeft(beats: ReloadBeats): Float = arrived.thread * (1f - beats.unthread)

    /** The outgoing reel's place at [beats], going from where it was on its way in [from] to [to]. */
    fun place(from: Offset, to: Offset, beats: ReloadBeats): Offset = from * (away * (1f - beats.out)) + to * beats.out

    fun scale(beats: ReloadBeats): Float = (1f + 0.06f * away * (1f - beats.out)) * (1f - 0.08f * beats.out)

    /** How long the rest of the tape takes to wind on before the reels leave. */
    val windMillis: Float get() = if (threaded) WindOn.millis(windFrom) else 0f

    companion object {
        /** The start after a reload stopped at [interrupted] (null when the reels were seated at [progress]). */
        fun after(interrupted: ReloadStart?, progress: Float): ReloadStart = when {
            interrupted == null -> ReloadStart(0f, progress, 0f, 1f)
            // Its new reels had taken over, so they are the ones to leave, from wherever they are.
            interrupted.t >= CAPTION_SWAP -> ReloadStart(0f, progress, 0f, interrupted.t)
            // The old reels are still going: the newer song's reels simply follow them instead.
            else -> interrupted
        }
    }
}

// In portrait the reels leave and arrive past the screen's sides. In landscape the controls fill the
// right half, so the pair travels together: the old one up past the top, the new one up from below.

/** Where the outgoing supply reel leaves to. */
internal fun oldSupplyAway(g: ReelsGeometry) = if (g.hasTransport) Offset(0f, -g.exitTravel)
else Offset(g.supplySide * g.size.width * 0.30f, -g.size.width * 0.95f)

/** Where the outgoing take-up reel leaves to. */
internal fun oldTakeUpAway(g: ReelsGeometry) = if (g.hasTransport) Offset(0f, -g.exitTravel)
else Offset(-g.supplySide * g.size.width * 0.80f, -g.size.width * 0.20f)

/** Where a new supply reel arrives from. */
internal fun newSupplyAway(g: ReelsGeometry) = if (g.hasTransport) Offset(0f, g.entryTravel)
else Offset(g.supplySide * g.size.width * NEW_FROM_X, g.size.width * NEW_FROM_Y)

/** Where a new take-up reel arrives from. */
internal fun newTakeUpAway(g: ReelsGeometry) = if (g.hasTransport) Offset(0f, g.entryTravel)
else Offset(-g.supplySide * g.size.width * NEW_FROM_X, g.size.width * 0.12f)

private fun easeInOut(x: Float): Float = if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f

private fun easeOutBack(x: Float): Float {
    if (x <= 0f) return 0f
    val c1 = 0.6f
    val c3 = c1 + 1f
    val y = x - 1f
    return 1f + c3 * y * y * y + c1 * y * y
}

/**
 * Keeps the player's background, its ink and the song title in step with the Tape Deck reload: the old song's colour
 * and title stay while the old reels are on the deck (including while the new song loads), the title
 * fades as those reels leave, and the new colour and title come in as the new reels slide in.
 */
internal object TapeDeckReloadBackdrop {
    private var lastTone: Color = Color.Unspecified
    private var fromTone: Color = Color.Unspecified
    private var lastTargetTone: Color = Color.Unspecified
    private var heldAccent: Color = Color.Unspecified
    private var active = false
    private var activeToken: Long = 0L
    private var activeKey by mutableStateOf<String?>(null)
    private var blend by mutableFloatStateOf(1f)
    private var cachedHeldTone: Color = Color.Unspecified
    private var cachedHeldBrush: Brush? = null

    /** How far the running reload has got (0 to 1); -1 when none is playing. */
    private var reloadT by mutableFloatStateOf(-1f)

    /** True once the running reload has passed the point where the new song's title takes over. */
    private var captionSwapped by mutableStateOf(false)

    /** Opacity the held title starts the reload from: below 1 when it was still fading in. */
    private var captionFrom by mutableFloatStateOf(1f)

    /** Opacity of the held title between an interrupted reload and the one replacing it. */
    private var captionRest by mutableFloatStateOf(1f)

    /** How far the new reels had arrived when the running reload took over, so its blend starts from 0. */
    private var blendFrom = 0f

    /** The song whose reels are seated on the deck; only its colour and title are held for the next reload. */
    var seatedKey by mutableStateOf<String?>(null)
        private set
    private var seatedSong by mutableStateOf<Song?>(null)

    /** Current reel pairs on screen. With none (the portrait queue covers them) nothing is held back. */
    private var reelsInView by mutableIntStateOf(0)

    fun reelsShown() { reelsInView++ }
    fun reelsHidden() { reelsInView = (reelsInView - 1).coerceAtLeast(0) }
    fun hasVisibleReels(): Boolean = reelsInView > 0

    /** True when the title and colour for [key] have no reload to wait for. */
    private fun settled(key: String): Boolean {
        if (reelsInView <= 0 || seatedSong == null) return true
        if (active && key == activeKey) return false
        return key == seatedKey
    }

    /** Records [song] (keyed [key]) as the one whose reels now sit on the deck. */
    fun seat(key: String, song: Song) {
        if (seatedKey != key) seatedKey = key
        if (seatedSong != song) seatedSong = song
        if (!active) captionRest = 1f
    }

    /** True once the running reload shows [key]'s own title; a song that interrupts it has yet to get there. */
    private fun swappedTo(key: String): Boolean = captionSwapped && (activeKey == null || activeKey == key)

    /** True while the title on screen is still the previous song's, not that of the current song [key]. */
    fun captionHeld(key: String, tapeDeck: Boolean): Boolean = tapeDeck && !settled(key) && !swappedTo(key)

    /** The background colour on screen now. */
    internal fun displayedTone(): Color = when {
        active && fromTone != Color.Unspecified && lastTargetTone != Color.Unspecified ->
            lerp(fromTone, lastTargetTone, blend.coerceIn(0f, 1f))
        active && fromTone != Color.Unspecified -> fromTone
        else -> lastTone
    }

    private fun displayedCaption(): Float {
        val t = reloadT
        return when {
            t < 0f -> captionRest
            t < CAPTION_SWAP -> captionFrom * (1f - ReloadBeats(t).out)
            else -> ((t - CAPTION_SWAP) / CAPTION_FADE_IN).coerceIn(0f, 1f)
        }
    }

    /** Starts the reload for [forKey] at [from], above 0 when it carries on one that was interrupted. */
    fun begin(forKey: String? = null, from: Float = 0f): Long {
        val token = ++activeToken
        val currentDisplayed = displayedTone()
        // Carrying on, the title keeps fading as it was; otherwise it leaves from the opacity it has now.
        if (from <= 0f) captionFrom = displayedCaption()
        activeKey = forKey
        reloadT = from
        captionSwapped = false
        blendFrom = if (from <= 0f) 0f else ReloadBeats(from).into.coerceIn(0f, 0.99f)
        if (currentDisplayed != Color.Unspecified) {
            fromTone = currentDisplayed
            lastTone = currentDisplayed
            active = true
            blend = 0f
        }
        return token
    }

    fun update(t: Float, into: Float, token: Long = activeToken) {
        if (token != activeToken) return
        reloadT = t
        if (t >= CAPTION_SWAP && !captionSwapped) captionSwapped = true
        if (active) blend = ((into - blendFrom) / (1f - blendFrom)).coerceIn(0f, 1f)
    }

    /** Stops a reload part way, keeping the colour and title opacity on screen for whatever follows. */
    fun cancel(token: Long) {
        if (token != activeToken) return
        lastTone = displayedTone()
        captionRest = displayedCaption()
        active = false
        activeKey = null
        blend = 1f
        reloadT = -1f
        captionSwapped = false
    }

    fun end(token: Long = activeToken) {
        if (token != activeToken) return
        if (active && lastTargetTone != Color.Unspecified) lastTone = lastTargetTone
        active = false
        activeKey = null
        blend = 1f
        reloadT = -1f
        captionSwapped = false
        captionFrom = 1f
        captionRest = 1f
    }

    /** The song whose title and artist to show for [current]: the seated one until the reload swaps them. */
    fun captionSong(current: Song, tapeDeck: Boolean): Song {
        if (!tapeDeck) return current
        val held = seatedSong ?: return current
        if (settled(current.swipeIdentity) || swappedTo(current.swipeIdentity)) return current
        return held
    }

    /**
     * Opacity of the line under the title (the lyrics preview), which always belongs to the current
     * song [key]: hidden while the seated song's title is still held, so the two never mismatch.
     */
    fun lineAlpha(key: String, tapeDeck: Boolean): Float =
        if (captionHeld(key, tapeDeck)) 0f else 1f

    /**
     * Opacity of the title for [key] (the current song): the held title fades as the old reels leave,
     * and the new one fades in as the new reels arrive.
     */
    fun captionAlpha(key: String, tapeDeck: Boolean): Float =
        if (!tapeDeck || settled(key)) 1f else displayedCaption()

    /**
     * The colour of the buttons and text for [target], the ink of song [key]: the seated song's is held
     * until the title swaps, when nothing is left on the deck to mismatch.
     */
    fun accent(target: Color, key: String, tapeDeck: Boolean): Color {
        if (captionHeld(key, tapeDeck) && heldAccent != Color.Unspecified) return heldAccent
        heldAccent = target
        return target
    }

    private fun heldBrush(tone: Color, build: (Color) -> Brush): Brush {
        val existing = cachedHeldBrush
        if (existing != null && cachedHeldTone == tone) return existing
        return build(tone).also {
            cachedHeldTone = tone
            cachedHeldBrush = it
        }
    }

    /** Notes [tone], the colour of the current song [key], as what the background is heading for or resting at. */
    internal fun aim(tone: Color, key: String) {
        if (!active || activeKey == null || key == activeKey) lastTargetTone = tone
        if (!active && (settled(key) || lastTone == Color.Unspecified)) lastTone = tone
    }

    /**
     * Draws the background for [tone] (the colour of song [key]), held at the outgoing song's colour
     * until the new song's reels arrive.
     */
    fun DrawScope.draw(tone: Color, key: String, currentBrush: Brush? = null, brush: (Color) -> Brush) {
        val b = blend
        aim(tone, key)
        if (!active) {
            if (settled(key) || lastTone == tone) {
                drawRect(currentBrush ?: heldBrush(tone, brush))
            } else {
                // The song changed but its reels are not on the deck yet: keep the old colour.
                drawRect(heldBrush(lastTone, brush))
            }
            return
        }
        drawRect(heldBrush(fromTone, brush))
        if (b <= 0f) return
        if (activeKey == null || key == activeKey) drawRect(currentBrush ?: brush(tone), alpha = b)
        // The song has just changed again: stay with the running reload's colour until it is replaced.
        else if (lastTargetTone != Color.Unspecified) drawRect(brush(lastTargetTone), alpha = b)
    }

    internal fun trimMemory() {
        cachedHeldBrush = null
        cachedHeldTone = Color.Unspecified
    }
}

/**
 * The like state to show beside the title: the titled song's own until the title swaps, so the heart
 * never describes a song other than the one named next to it.
 */
@Composable
internal fun rememberTitledLike(liked: Boolean, key: String, tapeDeck: Boolean): Boolean {
    val titled = remember { mutableStateOf(liked) }
    if (TapeDeckReloadBackdrop.captionHeld(key, tapeDeck)) return titled.value
    SideEffect { titled.value = liked }
    return liked
}

/** The reel set last seen playing, so the next reload can lift it off the deck looking just as it did. */
internal object TapeDeckMemory {
    var artwork: Any? = null
    var palette: Color = Color.Unspecified
    var reels: ReelState? = null

    /** The reload playing now, or the one a song change cut short; null once reels are seated. */
    var running: ReloadStart? = null

    fun hold(artwork: Any?, palette: Color, reels: ReelState) {
        this.artwork = artwork
        this.palette = palette
        this.reels = reels
    }

    fun seat(artwork: Any?, palette: Color, reels: ReelState) {
        hold(artwork, palette, reels)
        running = null
    }
}

internal class ReelState {
    var supplyAngle by mutableFloatStateOf(0f)
    var takeUpAngle by mutableFloatStateOf(0f)

    /** How far through the song the reels were last drawn seated. */
    var progress = 1f

    /** How much tape has run through the deck, in reel radii; moves the tape's glints and turns the rollers. */
    var travel by mutableFloatStateOf(0f)
}

internal fun trimTapeDeckCaches() {
    WoundTapeCache.clear()
    TapeDeckReloadBackdrop.trimMemory()
    if (!TapeDeckReloadBackdrop.hasVisibleReels()) TapeDeckMemory.artwork = null
}

/** How far a reel of [radius] turns, in degrees, rolling along [travel]. */
internal fun rollDegrees(travel: Offset, radius: Float): Float =
    (travel.x - travel.y * 0.35f) / radius.coerceAtLeast(1f) * DEGREES

/** How far the seated reels still have to turn, in degrees, while [length] radii of tape wind on or off a [pack]. */
private fun windDegrees(g: ReelsGeometry, length: Float, pack: Float): Float =
    length * g.radius / pack.coerceAtLeast(1f) * DEGREES

/** The outgoing supply reel's angle at [beats]: spun by the tape's tail running off, then rolling away. */
internal fun oldSupplyAngle(g: ReelsGeometry, beats: ReloadBeats, old: ReelState, wind: WindOn, start: ReloadStart): Float {
    val rolled = rollDegrees(oldSupplyAway(g), g.radius) * beats.out
    if (start.threaded) {
        return old.supplyAngle - wind.supplyTurn - windDegrees(g, g.tapeLength * beats.unthread, g.supplyPack(1f)) + rolled
    }
    // Interrupted on its way in: from the angle it had there, taking its loose tape back.
    return old.supplyAngle + windDegrees(g, g.tapeLength * (1f - start.threadLeft(beats)), g.supplyPack(wind.progress)) +
        rollDegrees(newSupplyAway(g), g.radius) * start.away + rolled
}

/** The outgoing take-up reel's angle at [beats]: winding the tail on, then rolling away. */
internal fun oldTakeUpAngle(g: ReelsGeometry, beats: ReloadBeats, old: ReelState, wind: WindOn, start: ReloadStart): Float {
    val rolled = rollDegrees(oldTakeUpAway(g), g.radius) * beats.out
    if (start.threaded) {
        return old.takeUpAngle - wind.takeUpTurn - windDegrees(g, g.tapeLength * beats.unthread, g.takeUpPack(1f)) + rolled
    }
    return old.takeUpAngle + rollDegrees(newTakeUpAway(g), g.radius) * start.away + rolled
}

/** Extra turn of the incoming supply reel at [beats]: rolling in, then paying out the tape as it is threaded. */
internal fun newSupplyTurn(g: ReelsGeometry, beats: ReloadBeats, progress: Float): Float =
    windDegrees(g, g.tapeLength * (1f - beats.thread), g.supplyPack(progress)) + rollDegrees(newSupplyAway(g), g.radius) * (1f - beats.into)
