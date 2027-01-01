package com.example.layout

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.rechord.extension.ExtensionHost
import com.rechord.extension.PlayerLayout
import com.rechord.extension.PlayerLayoutScope
import com.rechord.extension.RechordExtension
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/** A Now Playing layout: a round cover, with a ring around it to see how far the song is and to seek with. */
class LayoutExtension : RechordExtension {
    override fun onLoad(host: ExtensionHost) {
        host.ui.playerLayout(RingLayout(host.context.getString(R.string.ring)))
        // To show it in place of one of ReChord's own instead:
        // host.ui.replacePlayerLayout(BuiltInLayout.VINYL, RingLayout(host.context.getString(R.string.ring)))
    }
}

private class RingLayout(override val name: String) : PlayerLayout {
    override val id = "ring"
    override val preview = R.drawable.preview

    // The ring is the seek bar, so the standard controls leave theirs out.
    override val seeksOnStage = true

    @Composable
    override fun Stage(player: PlayerLayoutScope) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val stageWidth = constraints.maxWidth
            BoxWithConstraints(
                Modifier.fillMaxSize().padding(player.stagePadding),
                contentAlignment = Alignment.Center,
            ) {
                val ring = minOf(maxWidth, maxHeight, 460.dp) * 0.84f
                val cover = ring - RING_GAP * 2
                Ring(player, ring)
                // The songs on either side come in with the finger, a stage's width away.
                if (player.previousSong != null) Cover(player.previousCover, cover, Modifier.neighbor(player, -stageWidth))
                if (player.nextSong != null) Cover(player.nextCover, cover, Modifier.neighbor(player, stageWidth))
                Cover(
                    player.cover, cover,
                    Modifier
                        .graphicsLayer {
                            translationX = player.swipeOffset()
                            alpha = player.coverAlpha()
                        }
                        // Where the cover flies to as the player opens.
                        .then(with(player) { Modifier.coverTarget(cover / 2) }),
                )
            }
        }
    }

    private fun Modifier.neighbor(player: PlayerLayoutScope, distance: Int) = graphicsLayer {
        val offset = player.swipeOffset()
        translationX = offset + distance
        alpha = if (offset == 0f) 0f else 1f
    }

    @Composable
    private fun Cover(picture: ImageBitmap?, size: Dp, modifier: Modifier) {
        val round = Modifier.size(size).then(modifier).clip(CircleShape).background(Color(0xFF2A2A30))
        if (picture == null) Box(round) else Image(picture, null, round, contentScale = ContentScale.Crop)
    }

    /** progress() is read while drawing, so nothing is composed again as the song plays. */
    @Composable
    private fun Ring(player: PlayerLayoutScope, size: Dp) {
        Box(
            Modifier.size(size)
                .then(if (player.canSeek) Modifier.seekAround(player) else Modifier)
                .drawBehind {
                    val width = RING_WIDTH.toPx()
                    val corner = Offset(width / 2, width / 2)
                    val arc = Size(this.size.width - width, this.size.height - width)
                    drawArc(player.accent.copy(alpha = 0.25f), 0f, 360f, false, corner, arc, style = Stroke(width))
                    drawArc(
                        player.accent, -90f, 360f * player.progress(), false, corner, arc,
                        style = Stroke(width, cap = StrokeCap.Round),
                    )
                },
        )
    }
}

/** Only a touch on the ring seeks. The rest is left to ReChord, which swipes to another song with it. */
private fun Modifier.seekAround(player: PlayerLayoutScope) = pointerInput(player) {
    awaitEachGesture {
        val down = awaitFirstDown()
        if (!onRing(down.position, size)) return@awaitEachGesture
        down.consume()
        var at = turn(down.position, size)
        player.scrub(at)
        val lifted = drag(down.id) { change ->
            val to = turn(change.position, size)
            // Past the top it stays at that end instead of jumping to the other.
            at = if (abs(to - at) < 0.5f) to else if (at > 0.5f) 1f else 0f
            player.scrub(at)
            change.consume()
        }
        if (lifted) player.finishScrub() else player.cancelScrub()
    }
}

private fun PointerInputScope.onRing(at: Offset, size: IntSize): Boolean {
    val fromCenter = hypot(at.x - size.width / 2f, at.y - size.height / 2f)
    return abs(fromCenter - min(size.width, size.height) / 2f) < TOUCH_WIDTH.toPx() / 2
}

/** How far around from the top, clockwise, from 0 to 1. */
private fun turn(at: Offset, size: IntSize): Float {
    val angle = atan2(at.x - size.width / 2f, size.height / 2f - at.y) / (2 * PI.toFloat())
    return if (angle < 0f) angle + 1f else angle
}

private val RING_WIDTH = 6.dp
private val RING_GAP = 18.dp
private val TOUCH_WIDTH = 48.dp
