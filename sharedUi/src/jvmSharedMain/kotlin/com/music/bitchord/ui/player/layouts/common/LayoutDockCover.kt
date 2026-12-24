package com.music.bitchord.ui.player.layouts.common

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.music.bitchord.ui.player.PlayerDock
import com.music.bitchord.ui.player.PlayerPane
import kotlin.math.roundToInt

/** Where the player and its artwork rest on screen, so the cover can fly between them and the mini player. */
internal class LayoutDockAnchor(val dock: PlayerDock?) {
    private var root: LayoutCoordinates? = null
    private var restOrigin: Offset? = null
    private var anchorSize: IntSize = IntSize.Zero
    private var artwork: LayoutCoordinates? = null
    private var artworkPane: PlayerPane? = null
    var ready by mutableStateOf(false)
        private set

    private fun markReadyIfComplete() {
        if (!ready && root != null && restOrigin != null && artwork?.isAttached == true) ready = true
    }

    /** Forgets the artwork's place when [pane] opens: each pane shows the cover somewhere else. */
    fun show(pane: PlayerPane) {
        if (artworkPane != pane) {
            artworkPane = pane
            artwork = null
        }
    }

    fun reportArtwork(coordinates: LayoutCoordinates) {
        if (dock != null && coordinates.isAttached && coordinates.size.width > 0 && coordinates.size.height > 0) {
            artwork = coordinates
            markReadyIfComplete()
        }
    }

    fun reportRoot(coordinates: LayoutCoordinates) {
        root = coordinates
        // Measured once per size: this is called on every frame of the sheet's slide, and writing state on
        // each would recompose the player all the way up.
        if (restOrigin != null && anchorSize == coordinates.size) return
        val offset = dock?.offset()?.toInt()?.toFloat() ?: return
        val origin = coordinates.localToScreen(Offset.Zero)
        if (origin.isSpecified) {
            anchorSize = coordinates.size
            restOrigin = origin - Offset(0f, offset)
            markReadyIfComplete()
        }
    }

    /** Whether a cover can fly at all; without one the layout's own cover always shows. */
    val canFly: Boolean get() = dock != null && dock.hasMiniArt() && artwork?.isAttached == true

    /** Opacity of the layout's own cover: the flying one hands over to it over the last few frames. */
    fun coverAlpha(): Float {
        if (dock == null || !canFly) return 1f
        val open = dock.openFraction()
        if (open >= 0.995f) return 1f
        return ((open - 0.96f) / 0.035f).coerceIn(0f, 1f)
    }

    /**
     * The flying cover's rectangle this frame, in the player's own pixels, or null when there is none.
     * [landsAt] is how open the player is when it lands; [leftBleed] widens the resting artwork to the left.
     */
    fun flight(landsAt: Float, leftBleed: Float): Rect? {
        val dock = dock ?: return null
        // Read before anything can return: these reads are what bring the cover back here as the sheet moves,
        // and a pane that has just opened has no artwork yet.
        val offset = dock.offset()?.toInt()?.toFloat()
        val open = dock.openFraction()
        val root = root?.takeIf { it.isAttached } ?: return null
        val source = artwork?.takeIf { it.isAttached } ?: return null
        val atRest = restOrigin ?: return null
        if (offset == null || open >= 0.995f) return null
        val liveOrigin = root.localToScreen(Offset.Zero)
        val rest = if (liveOrigin.isSpecified) liveOrigin - Offset(0f, offset) else atRest
        val origin = rest + root.localPositionOf(source, Offset.Zero) - Offset(leftBleed, 0f)
        val size = Size(source.size.width.toFloat() + leftBleed, source.size.height.toFloat())
        val rect = dock.artworkInFlight(Rect(origin, size), landsAt) ?: return null
        // The layout's coordinates may still describe the preceding placement.
        return rect.translate(-rest - Offset(0f, offset))
    }
}

@Composable
internal fun rememberLayoutDockAnchor(args: LayoutPlayerArgs): LayoutDockAnchor {
    val anchor = remember(args.dock) { LayoutDockAnchor(args.dock) }
    anchor.show(args.pane)
    if (args.dock != null && anchor.ready) {
        SideEffect { if (!args.dock.attached) args.dock.attached = true }
    }
    return anchor
}

/** Keeps a turning cover's rotation continuous if it crosses zero degrees while flying. */
internal class DockCoverRotation {
    private var previous = Float.NaN
    private var unwrapped = 0f

    fun angle(current: Float, fraction: Float): Float {
        fun shortest(delta: Float) = (delta + 180f).mod(360f) - 180f
        unwrapped = if (previous.isNaN()) shortest(current) else unwrapped + shortest(current - previous)
        previous = if (fraction in 0.001f..0.999f) current else Float.NaN
        return unwrapped * fraction
    }
}

/**
 * The cover flying between the mini player and the layout's artwork. [look] gives it the layout's shape,
 * turn and opacity on each frame; [mask] is drawn over the result, for a shape an outline can't make.
 */
@Composable
internal fun LayoutDockCover(
    anchor: LayoutDockAnchor,
    cover: Any?,
    trackId: String,
    landsAt: () -> Float = { 1f },
    leftBleed: () -> Float = { 0f },
    mask: Modifier = Modifier,
    look: GraphicsLayerScope.(PlayerDock) -> Unit,
) {
    val dock = anchor.dock
    if (dock == null || !dock.hasMiniArt() || !anchor.ready) return
    LayoutArtwork(
        cover,
        Modifier
            .clearAndSetSemantics {}
            .layout { measurable, constraints ->
                val rect = anchor.flight(landsAt(), leftBleed())
                if (rect == null) {
                    val invisible = measurable.measure(Constraints.fixed(0, 0))
                    layout(0, 0) { invisible.place(0, 0) }
                } else {
                    val placed = measurable.measure(
                        Constraints.fixed(rect.width.roundToInt().coerceAtLeast(1), rect.height.roundToInt().coerceAtLeast(1)),
                    )
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placed.place(rect.left.roundToInt(), rect.top.roundToInt())
                    }
                }
            }
            .graphicsLayer { look(dock) }
            .then(mask),
        placeholder = dock.miniPainterFor(trackId),
        trackId = trackId,
    )
}

/** Rounds the flying cover from the mini player's corners to [corner], showing it at [opacity]. */
internal fun GraphicsLayerScope.roundDockCover(dock: PlayerDock, corner: Dp, opacity: Float) {
    shape = RoundedCornerShape(androidx.compose.ui.unit.lerp(dock.miniArtCorner(), corner, dock.openFraction()))
    clip = true
    alpha = opacity
}

/** The corner of the small cover beside the lyrics, and of any cover flying to it. */
internal val PANE_COVER_CORNER = 7.dp
