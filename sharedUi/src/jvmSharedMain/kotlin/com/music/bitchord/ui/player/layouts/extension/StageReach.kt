package com.music.bitchord.ui.player.layouts.extension

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.music.bitchord.ui.player.layouts.common.LayoutInsets

/** How far in pixels a landscape stage goes on past the safe area, to the screen's own edges. */
internal data class StageReach(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    /** What the stage then has to keep clear of. */
    fun padding(density: Density): PaddingValues = with(density) {
        PaddingValues.Absolute(left.toDp(), top.toDp(), right.toDp(), bottom.toDp())
    }

    companion object {
        val None = StageReach(0, 0, 0, 0)

        /** All of what [insets] keeps clear, but for the side the controls are on: the left in right-to-left. */
        fun of(insets: LayoutInsets, density: Density, direction: LayoutDirection): StageReach {
            val edges = insets.edges
            val outside = insets.consumedOutside
            val controlsOnLeft = direction == LayoutDirection.Rtl
            return StageReach(
                left = if (controlsOnLeft) 0 else insets.leftOutside(density, direction),
                top = (edges.getTop(density) - outside.getTop(density)).coerceAtLeast(0),
                right = if (!controlsOnLeft) 0
                else (edges.getRight(density, direction) - outside.getRight(density, direction)).coerceAtLeast(0),
                bottom = (edges.getBottom(density) - outside.getBottom(density)).coerceAtLeast(0),
            )
        }
    }
}

/** None in a card of the picker, which has no edges to keep clear of. */
@Composable
internal fun stageReach(insets: LayoutInsets, preview: Boolean): StageReach {
    if (preview) return StageReach.None
    return StageReach.of(insets, LocalDensity.current, LocalLayoutDirection.current)
}

/** Takes the room it would have had, and is larger than that by [reach]. */
internal fun Modifier.reachPast(reach: StageReach): Modifier =
    if (reach == StageReach.None) this else layout { measurable, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val placeable = measurable.measure(
            Constraints.fixed(width + reach.left + reach.right, height + reach.top + reach.bottom),
        )
        layout(width, height) { placeable.place(-reach.left, -reach.top) }
    }
