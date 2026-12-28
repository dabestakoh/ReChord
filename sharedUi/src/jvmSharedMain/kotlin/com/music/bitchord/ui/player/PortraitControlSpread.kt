package com.music.bitchord.ui.player

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import kotlin.math.floor

/**
 * Exact integer-pixel spacer heights above and below the portrait transport row.
 *
 * Keeping the split in integer pixels guarantees that changing [spreadPx] by
 * `2k` changes `topPx + bottomPx` by *exact* `2k` on every display density,
 * avoiding IEEE-754 `Dp -> Px` half-way rounding jumps that can otherwise turn
 * a 2px spread update into a 3px deck-height jump.
 */
internal data class TransportGapPx(
    val topPx: Int,
    val bottomPx: Int,
) {
    val totalPx: Int get() = topPx + bottomPx
}

internal fun evenSpreadPx(px: Int): Int = (px.coerceAtLeast(0) / 2) * 2

/**
 * Computes the exact integer-pixel spacers above and below the portrait
 * transport controls for both visible and hidden volume-bar layouts.
 */
internal fun computeTransportGapPx(
    hideVolumeBar: Boolean,
    transportTopGapPx: Int,
    transportBottomGapPx: Int,
    volumeBottomGapPx: Int,
    volumeRowHeightPx: Int,
    scrubberLabelLiftPx: Int,
    spreadPx: Int,
): TransportGapPx {
    val halfSpread = evenSpreadPx(spreadPx) / 2
    return if (!hideVolumeBar) {
        TransportGapPx(
            topPx = transportTopGapPx.coerceAtLeast(0) + halfSpread,
            bottomPx = transportBottomGapPx.coerceAtLeast(0) + halfSpread,
        )
    } else {
        val baseRun = (
            transportTopGapPx.coerceAtLeast(0) +
                transportBottomGapPx.coerceAtLeast(0) +
                volumeBottomGapPx.coerceAtLeast(0) +
                volumeRowHeightPx.coerceAtLeast(0)
            )
        val lift = scrubberLabelLiftPx.coerceAtLeast(0) / 2
        val baseTop = (baseRun / 2 - lift).coerceAtLeast(0)
        val baseBottom = (baseRun - baseTop).coerceAtLeast(0)
        TransportGapPx(
            topPx = baseTop + halfSpread,
            bottomPx = baseBottom + halfSpread,
        )
    }
}

/**
 * Floors available artwork slack down to an even non-negative pixel grant
 * bounded by [maxSpreadPx], so granted spread never exceeds available slack.
 */
internal fun computeTargetControlSpreadPx(slackPx: Float, maxSpreadPx: Int): Int {
    if (!slackPx.isFinite() || slackPx <= 0f || maxSpreadPx <= 0) return 0
    val floored = floor(slackPx.toDouble()).toInt().coerceAtMost(maxSpreadPx)
    return evenSpreadPx(floored)
}

/**
 * Computes the spread-free height available to the portrait artwork box.
 *
 * Once the control deck has measured its own spread-free [baseDeckHeightPx],
 * this depends only on the outer host height and the deck's invariant base
 * height — breaking the `BoxWithConstraints -> SideEffect -> Column` feedback
 * loop completely even when subcomposition lags by one or more frames.
 */
internal fun computeRoomyHeightPx(
    queueHostHeightPx: Int,
    baseDeckHeightPx: Int,
    artBoxVerticalPadPx: Int,
    fallbackMaxHeightPx: Int,
    fallbackSpreadPx: Int,
): Int {
    if (baseDeckHeightPx > 0 && queueHostHeightPx > 0) {
        return (queueHostHeightPx - baseDeckHeightPx - artBoxVerticalPadPx.coerceAtLeast(0)).coerceAtLeast(0)
    }
    return (fallbackMaxHeightPx + evenSpreadPx(fallbackSpreadPx)).coerceAtLeast(0)
}

/**
 * Holds the settled portrait control spread and spread-free deck base height.
 *
 * [recordedBasePx] is kept outside Compose snapshot state so recording the
 * measured height inside [measureDeckBaseHeight] never subscribes the deck's
 * measure pass to [baseDeckHeightPx].
 */
@Stable
internal class PortraitControlSpreadState(initialSpreadPx: Int) {
    var spreadPx by mutableIntStateOf(evenSpreadPx(initialSpreadPx))
    var baseDeckHeightPx by mutableIntStateOf(0)
        private set

    private var recordedBasePx: Int = 0

    val evenSpreadPx: Int
        get() = evenSpreadPx(spreadPx)

    fun recordDeckHeight(measuredHeightPx: Int, appliedSpreadPx: Int, maxHeightPx: Int) {
        if (measuredHeightPx <= 0) return
        if (maxHeightPx != Constraints.Infinity && measuredHeightPx >= maxHeightPx && appliedSpreadPx > 0) {
            // Emergency short-window clip: clear both spread and stale base so the next pass re-measures unclipped.
            recordedBasePx = 0
            baseDeckHeightPx = 0
            spreadPx = 0
            return
        }
        val basePx = (measuredHeightPx - evenSpreadPx(appliedSpreadPx)).coerceAtLeast(0)
        if (basePx != recordedBasePx) {
            recordedBasePx = basePx
            baseDeckHeightPx = basePx
        }
    }
}

internal fun Modifier.exactHeightPx(heightPx: Int): Modifier = layout { measurable, constraints ->
    val h = constraints.constrainHeight(heightPx.coerceAtLeast(0))
    val placeable = measurable.measure(constraints.copy(minHeight = h, maxHeight = h))
    layout(placeable.width, h) {
        placeable.placeRelative(0, 0)
    }
}

internal fun Modifier.measureDeckBaseHeight(
    appliedSpreadPx: Int,
    enabled: Boolean,
    state: PortraitControlSpreadState,
): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    if (enabled) {
        state.recordDeckHeight(
            measuredHeightPx = placeable.height,
            appliedSpreadPx = appliedSpreadPx,
            maxHeightPx = constraints.maxHeight,
        )
    }
    layout(placeable.width, placeable.height) {
        placeable.placeRelative(0, 0)
    }
}

/**
 * Portrait transport row and optional volume bar with exact integer-pixel
 * adaptive spacing around the transport controls.
 */
@Composable
internal fun PortraitTransportAndVolumeSection(
    hideVolumeBar: Boolean,
    transportTopGap: Dp,
    transportBottomGap: Dp,
    volumeBottomGap: Dp,
    spreadPx: Int,
    transport: @Composable () -> Unit,
    volumeValue: () -> Float,
    onVolumeChange: (Float) -> Unit,
    onVolumeChangeFinished: () -> Unit,
) {
    val density = LocalDensity.current
    val volumeBottomGapPx = with(density) { volumeBottomGap.roundToPx() }
    val gaps = with(density) {
        computeTransportGapPx(
            hideVolumeBar = hideVolumeBar,
            transportTopGapPx = transportTopGap.roundToPx(),
            transportBottomGapPx = transportBottomGap.roundToPx(),
            volumeBottomGapPx = volumeBottomGapPx,
            volumeRowHeightPx = VOLUME_ROW_HEIGHT.roundToPx(),
            scrubberLabelLiftPx = SCRUBBER_LABEL_LIFT.roundToPx(),
            spreadPx = spreadPx,
        )
    }
    Spacer(Modifier.exactHeightPx(gaps.topPx))
    transport()
    Spacer(Modifier.exactHeightPx(gaps.bottomPx))
    if (!hideVolumeBar) {
        VolumeRow(
            value = volumeValue,
            onValueChange = onVolumeChange,
            onValueChangeFinished = onVolumeChangeFinished,
        )
        // The volume slider already has 13dp below its drawn track.
        // Balance that invisible inset with the caption gap below the icons.
        Spacer(Modifier.exactHeightPx(volumeBottomGapPx))
    }
}
