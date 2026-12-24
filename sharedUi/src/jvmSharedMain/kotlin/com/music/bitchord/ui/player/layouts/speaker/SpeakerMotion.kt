package com.music.bitchord.ui.player.layouts.speaker

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// How far the cone travels at full excursion, and how much further the screen in its centre goes.
internal const val CONE_TRAVEL = 0.07f

internal const val SCREEN_TRAVEL = 0.045f

// The steady beat used when the music's bass cannot be heard.
internal const val SPEAKER_FALLBACK_BPM = 118f

internal const val RIPPLE_NS = 600_000_000L

/** Whether the steady beat (for music whose bass can't be heard) falls between [from] and [to] seconds in. */
internal fun speakerFallbackBeat(from: Float, to: Float): Boolean {
    val period = 60f / SPEAKER_FALLBACK_BPM
    return floor(to / period) > floor(from / period)
}

/** How hard the steady beat at [seconds] kicks: a strong beat, then a lighter one. */
internal fun speakerFallbackKick(seconds: Float): Float =
    if (floor(seconds * SPEAKER_FALLBACK_BPM / 60f).toInt() % 2 == 0) 1f else 0.6f

/** The slow drift that keeps the cone alive between beats while music plays, [seconds] in. */
internal fun speakerBreath(seconds: Float): Float {
    val turn = 2f * PI.toFloat() * seconds
    return 0.13f * sin(turn * 0.7f) + 0.06f * sin(turn * 1.9f)
}

/**
 * The cone on its suspension. A kick throws it out at once; the push then lets go gradually, so the cone sinks back,
 * dips a little past rest and settles. [pos] is the excursion: 1 is a full push toward the listener, below 0 the cone
 * is drawn in.
 */
internal class SpeakerSpring {
    var pos = 0f
        private set
    private var vel = 0f

    // The push of the last kicks, and the air drawn in behind it, which pulls the cone past rest on the way back.
    private var push = 0f
    private var draw = 0f

    fun kick(strength: Float) {
        push = (push + strength * KICK_PUSH).coerceAtMost(2f)
        vel += strength * KICK_VELOCITY
    }

    fun step(dt: Float, rest: Float) {
        val w = 2f * PI.toFloat() * HZ
        var left = dt.coerceIn(0f, 0.05f)
        while (left > 0f) {
            val h = min(left, 0.004f)
            push *= exp(-h / 0.15f)
            draw += (push - draw) * h / 0.2f
            val target = rest + push - 0.8f * draw
            vel += (-w * w * (pos - target) - 2f * DAMPING * w * vel) * h
            pos = (pos + vel * h).coerceIn(MIN, MAX)
            left -= h
        }
    }

    val settled: Boolean get() = abs(pos) < 0.002f && abs(vel) < 0.02f && push < 0.002f && draw < 0.002f

    fun reset() {
        pos = 0f
        vel = 0f
        push = 0f
        draw = 0f
    }

    companion object {
        private const val HZ = 9f
        private const val DAMPING = 0.5f
        private const val KICK_PUSH = 1.2f
        private const val KICK_VELOCITY = 14f
        const val MIN = -0.7f
        const val MAX = 1.4f
    }
}

/** The screen in the cone's centre: it hangs on the cone a little loosely, so it follows a moment late. */
internal class SpeakerFollower {
    var pos = 0f
        private set
    private var vel = 0f

    fun step(dt: Float, target: Float) {
        val w = 2f * PI.toFloat() * 5f
        var left = dt.coerceIn(0f, 0.05f)
        while (left > 0f) {
            val h = min(left, 0.004f)
            vel += (w * w * (target - pos) - w * vel) * h
            pos = (pos + vel * h).coerceIn(-1f, 1.6f)
            left -= h
        }
    }

    val settled: Boolean get() = abs(pos) < 0.002f && abs(vel) < 0.02f

    fun reset() {
        pos = 0f
        vel = 0f
    }
}

/**
 * Reads the bass two ways: [feed] finds the beats (a sharp rise above the recent level, at most one every 110 ms) and
 * [sway] is the cone's movement between them, riding the bass line up and down. Bass is taken against the loudest of
 * the last few seconds, so a quiet song moves the cone too, and glided over, as new readings can be far apart.
 */
internal class SpeakerBeat {
    // The bass over the last quarter second, the last second or so, and as the cone follows it.
    private var slow = 0f
    private var peak = 0f
    private var average = 0f
    private var level = 0f
    private var last = 0f
    private var sinceKick = 1f

    /** Where the bass itself holds the cone: out on a swell, in when it drops below its usual level. */
    val sway: Float get() = 1.2f * (level - 0.75f * average)

    /** Feeds [heard] bass after [dt] seconds; returns how hard to kick the cone, or 0 when this is no beat. */
    fun feed(heard: Float, dt: Float): Float {
        sinceKick += dt
        peak = max(heard, peak * exp(-dt / 8f))
        val bass = heard / max(peak, QUIETEST)
        val rise = bass - slow
        val onset = rise > 0.10f && bass > last && sinceKick >= 0.11f
        slow += rise * (1f - exp(-dt / 0.25f))
        average += (bass - average) * (1f - exp(-dt / 1.2f))
        level += (bass - level) * (1f - exp(-dt / if (bass > level) 0.07f else 0.25f))
        last = bass
        if (!onset) return 0f
        sinceKick = 0f
        // Both how sudden and how loud it is count, so a light beat stays light and a drop lands.
        return ((0.35f + 1.4f * rise) * (0.5f + 0.5f * bass * bass)).coerceAtMost(1.05f)
    }

    private companion object {
        /** Bass below this counts as quiet however quiet the song is, so near silence does not pump the cone. */
        const val QUIETEST = 0.15f
    }
}

internal fun easeInOut(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * The beats of the Speaker layout's song change at [t] (0 to 1): the music lets go of the cone and the rings dim,
 * the screen in the centre switches off, the cone draws in, and as the screen comes back on with the new song the
 * cone lands its hardest kick.
 */
internal class SpeakerSwap(t: Float) {
    private val time = t.coerceIn(0f, 1f)

    /** How much of the music's movement still reaches the cone. */
    val powerDown: Float = if (time >= LANDS) 1f else 1f - easeInOut(time / DIMMED)

    /** How bright the rings and the seek arc are. */
    val glow: Float = when {
        time < DIMMED -> 1f - 0.6f * easeInOut(time / DIMMED)
        time < LANDS -> 0.4f
        else -> 0.4f + 0.6f * easeInOut((time - LANDS) / (1f - LANDS))
    }

    /** The old song's screen brightness, switching off. */
    val screenOld: Float = 1f - easeInOut((time - OFF_FROM) / (OFF - OFF_FROM))

    /** The new song's screen brightness: dark, then on with one flicker, fully lit as the cone lands. */
    val screenNew: Float = run {
        val u = (time - ON_FROM) / (LANDS - ON_FROM)
        when {
            u <= 0f -> 0f
            u >= 1f -> 1f
            u < 0.35f -> 0.6f * (u / 0.35f)
            u < 0.55f -> 0.6f - 0.25f * ((u - 0.35f) / 0.2f)
            else -> 0.35f + 0.65f * easeInOut((u - 0.55f) / 0.45f)
        }
    }

    /** Where the cone is pulled to just before the kick: drawn in, like a fist pulled back. */
    val anticipation: Float = run {
        val u = (time - PULL_FROM) / (LANDS - PULL_FROM)
        if (u <= 0f || time >= LANDS) 0f else -0.45f * u * u
    }

    companion object {
        const val DIMMED = 240f / SWAP_MS
        const val OFF_FROM = 120f / SWAP_MS
        const val OFF = 260f / SWAP_MS
        const val ON_FROM = 440f / SWAP_MS
        const val PULL_FROM = 520f / SWAP_MS
        const val LANDS = 600f / SWAP_MS
        const val KICK = 1.4f

        /** How long the new song's colours take to come in: as long as its screen does. */
        const val COLOR_MS = 160
    }
}

/** Remembers the last seated speaker's cover, so the next song's speaker can show it switching off. */
internal object SpeakerDeckMemory {
    var trackKey: String? = null
    var artwork: Any? = null
}

/** A tap on the cone, as a share of the cone's radius from its centre. */
internal class SpeakerPunch(val x: Float, val y: Float, val strength: Float)

/**
 * Holds every colour of the Speaker layout (the speaker, the background, the arc and the text) on the old song's
 * until the screen in the centre comes back on, then lets them all go in the same frame. With no speaker on
 * screen nothing is held.
 */
internal class SpeakerColorHold {
    private var shownKey by mutableStateOf<String?>(null)
    private var inView by mutableIntStateOf(0)
    private var heldTone: Color? = null
    private var heldInk: Color? = null

    fun enter() { inView++ }

    fun leave() { inView = (inView - 1).coerceAtLeast(0) }

    /** The speaker now shows the song keyed [key]. */
    fun show(key: String) {
        if (shownKey != key) shownKey = key
    }

    private fun holds(key: String) = inView > 0 && shownKey != null && shownKey != key

    /** The speaker's and background's colour for the current song [key], which would be [target]. */
    fun tone(target: Color, key: String): Color {
        val held = heldTone
        if (held != null && holds(key)) return held
        heldTone = target
        return target
    }

    /** The arc's and text's colour for the current song [key], which would be [target]. */
    fun ink(target: Color, key: String): Color {
        val held = heldInk
        if (held != null && holds(key)) return held
        heldInk = target
        return target
    }
}

/** The hold for the one player on screen. */
internal val speakerColorHold = SpeakerColorHold()

/** Shared by the speaker and its seek arc, which is drawn (and touched) above it. */
internal object SpeakerStage {
    /** How bright the rings are, dimmed through a song change. */
    val glow = mutableFloatStateOf(1f)

    /** The cabinet's jolt as a new song lands, from 1 fading to 0. */
    val jolt = mutableFloatStateOf(0f)

    /** The latest tap on the cone. */
    val punch = mutableStateOf<SpeakerPunch?>(null)
}

/** Whether going from [shown] to [next] moves an edge that travels [travelPx] at full excursion far enough to see. */
internal fun coneMoved(shown: Float, next: Float, travelPx: Float): Boolean =
    travelPx <= 0f || abs(next - shown) * travelPx >= 0.25f

/** The cone's motion: its suspension, the beats it follows, the rings of air it pushes out. */
internal class SpeakerMotion {
    val spring = SpeakerSpring()
    val follower = SpeakerFollower()
    val beat = SpeakerBeat()
    val ripples = SpeakerRipples()
    val excursion = mutableFloatStateOf(0f)

    /** The screen's own excursion, a moment behind the cone's. */
    val screen = mutableFloatStateOf(0f)
    val rippleTick = mutableLongStateOf(0L)

    /** The cone's and the screen's size on screen; 0 until they are laid out. */
    var coneRadius = 0f
    var capRadius = 0f

    /** Puts the cone and the screen where they are now, unless too little has changed to be worth drawing. */
    fun show() {
        if (coneMoved(excursion.floatValue, spring.pos, coneRadius * CONE_TRAVEL)) excursion.floatValue = spring.pos
        if (coneMoved(screen.floatValue, follower.pos, capRadius * (CONE_TRAVEL + SCREEN_TRAVEL))) screen.floatValue = follower.pos
    }

    /** Bumped to wake the motion clock: a song change or a tap while it rests. */
    val poke = mutableIntStateOf(0)
    var joltStart = 0L

    /** With reduced motion, a tap lights the screen's glass instead of moving the cone. */
    val flash = Animatable(0f)
}

/** Up to four rings of air: from the screen's edge on strong beats, or from where a finger hit the cone. */
internal class SpeakerRipples {
    val start = LongArray(4)
    val strength = FloatArray(4)

    /** Where a ring starts, as a share of the cone's radius from its centre; both 0 for one from the screen. */
    val x = FloatArray(4)
    val y = FloatArray(4)
    private var next = 0

    fun emit(now: Long, power: Float, atX: Float = 0f, atY: Float = 0f) {
        start[next] = now
        strength[next] = power.coerceIn(0f, 1f)
        x[next] = atX
        y[next] = atY
        next = (next + 1) % start.size
    }

    fun alive(now: Long): Boolean = start.indices.any { start[it] != 0L && now - start[it] < RIPPLE_NS }
}
