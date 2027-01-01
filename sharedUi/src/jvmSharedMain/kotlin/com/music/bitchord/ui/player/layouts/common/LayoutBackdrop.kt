package com.music.bitchord.ui.player.layouts.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** The near-black every layout's background is tinted from. */
internal val BACKDROP_BASE = Color(0xFF141417)

/** [tone] as a background tint, or a neutral grey when the cover gave no colour. */
internal fun backdropTint(tone: Color): Color =
    tone.takeUnless { it == Color.Unspecified || it == Color.White } ?: Color(0xFF3E4147)

/** The background's colour, moving to [target] as the song changes. */
@Composable
internal fun rememberBackdropTone(
    target: Color,
    args: LayoutPlayerArgs,
    swipe: LayoutTrackSwipe,
    changeMs: Int = 260,
): State<Color> {
    val tone = remember { androidx.compose.animation.Animatable(target) }
    val songId = args.song.swipeIdentity
    LaunchedEffect(target, songId, args.reduceAnimation) {
        // A finished swipe has already blended to the incoming song's colour, so go straight to it:
        // letting go must never flash back to the old one.
        if (args.reduceAnimation || swipe.consumeLastTrackSwipeCommitted(songId)) {
            tone.snapTo(target)
        } else {
            tone.animateTo(target, tween(changeMs, easing = FastOutSlowInEasing))
        }
    }
    return tone.asState()
}

/** Draws [current], with the neighbour a swipe is moving toward ([offset], -1 to 1) blended over it. */
internal fun DrawScope.drawSlidingBackdrop(current: Brush, previous: Brush, next: Brush, offset: Float) {
    drawRect(current)
    val strength = abs(offset)
    if (strength > 0.001f) drawRect(if (offset > 0f) previous else next, alpha = strength.coerceAtMost(1f))
}

/** The cover's colour, darkening downward; a swipe blends in the next song's. */
@Composable
internal fun coverToneBackdrop(args: LayoutPlayerArgs, swipe: LayoutTrackSwipe, covers: NeighborCovers): Modifier {
    val tone = rememberBackdropTone(covers.tone, args, swipe)
    return Modifier.drawWithCache {
        fun shade(color: Color) =
            Brush.verticalGradient(listOf(lerp(BACKDROP_BASE, backdropTint(color), 0.30f), BACKDROP_BASE))
        val shown = if (swipe.isSwipeCommittedPending(args.song.swipeIdentity)) covers.tone else tone.value
        val current = shade(shown)
        val previous = shade(covers.previousTone(shown))
        val next = shade(covers.nextTone(shown))
        onDrawBehind { drawSlidingBackdrop(current, previous, next, swipe.artworkOffset(args.song)) }
    }
}

/** Darkens the top of the artwork so the status bar's icons stay readable. */
@Composable
internal fun StatusScrim(alpha: Float) {
    if (alpha <= 0f) return
    Box(
        Modifier.fillMaxWidth().height(80.dp).background(
            Brush.verticalGradient(listOf(Color.Black.copy(alpha = alpha), Color.Transparent)),
        ),
    )
}
