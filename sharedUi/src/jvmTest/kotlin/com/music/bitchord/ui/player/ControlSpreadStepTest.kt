package com.music.bitchord.ui.player

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class ControlSpreadStepTest {

    @Test
    fun targetSpreadAlwaysFloorsToEvenNonNegativePixelsWithinCap() {
        assertEquals(0, computeTargetControlSpreadPx(slackPx = -5f, maxSpreadPx = 100))
        assertEquals(0, computeTargetControlSpreadPx(slackPx = 0f, maxSpreadPx = 100))
        assertEquals(0, computeTargetControlSpreadPx(slackPx = 1.99f, maxSpreadPx = 100))
        assertEquals(6, computeTargetControlSpreadPx(slackPx = 7.0f, maxSpreadPx = 100))
        assertEquals(6, computeTargetControlSpreadPx(slackPx = 7.9f, maxSpreadPx = 100))
        assertEquals(20, computeTargetControlSpreadPx(slackPx = 21.5f, maxSpreadPx = 100))
        assertEquals(48, computeTargetControlSpreadPx(slackPx = 120f, maxSpreadPx = 49))
        assertEquals(0, computeTargetControlSpreadPx(slackPx = Float.NaN, maxSpreadPx = 100))
    }

    @Test
    fun transportGapPxScalesLinearlyWithSpreadAndMatchesAcrossVolumeBarToggle() {
        val densities = listOf(1.5f, 2.0f, 2.625f, 2.75f, 3.0f, 3.25f, 3.375f, 3.5f)
        for (d in densities) {
            val top = (4f * d).roundToInt()
            val bot = (6f * d).roundToInt()
            val volBot = (2f * d).roundToInt()
            val volH = (32f * d).roundToInt()
            val lift = (9f * d).roundToInt()

            val shown0 = computeTransportGapPx(false, top, bot, volBot, volH, lift, spreadPx = 0)
            val hidden0 = computeTransportGapPx(true, top, bot, volBot, volH, lift, spreadPx = 0)
            assertEquals(
                "hidden and visible volume bar must have exact total height parity at d=$d",
                shown0.totalPx + volH + volBot,
                hidden0.totalPx,
            )

            for (spread in 0..144 step 2) {
                val shown = computeTransportGapPx(false, top, bot, volBot, volH, lift, spreadPx = spread)
                val hidden = computeTransportGapPx(true, top, bot, volBot, volH, lift, spreadPx = spread)
                assertEquals(shown0.totalPx + spread, shown.totalPx)
                assertEquals(hidden0.totalPx + spread, hidden.totalPx)
            }
        }
    }

    @Test
    fun multiFrameLayoutLoopNeverOscillatesAcrossDensitiesAndSubcompositionLag() {
        val densities = listOf(1.5f, 2.0f, 2.25f, 2.5f, 2.625f, 2.75f, 2.8125f, 3.0f, 3.0625f, 3.125f, 3.25f, 3.375f, 3.5f, 4.0f)
        val baseDeckOtherPx = 900
        val maxArtWidthDp = 360.dp
        val artTitleGapDp = 8.dp

        for (lagFrames in 0..2) {
            for (d in densities) {
                val topPx = (4f * d).roundToInt()
                val botPx = (6f * d).roundToInt()
                val volBotPx = (2f * d).roundToInt()
                val volHPx = (32f * d).roundToInt()
                val liftPx = (9f * d).roundToInt()
                val maxSpreadPx = (48f * d).roundToInt()
                val artPadPx = (8f * d).roundToInt() + (4f * d).roundToInt()

                for (hideVolumeBar in listOf(false, true)) {
                    for (delta in 0..90 step 3) {
                        val hostHeightPx = (380f * d).toInt() + baseDeckOtherPx + delta
                        val state = PortraitControlSpreadState(initialSpreadPx = 0)
                        val history = mutableListOf<Int>()
                        val pendingDeckMeasures = ArrayDeque<Pair<Int, Int>>()

                        repeat(24) { frame ->
                            // Simulate a mid-session deck height change (e.g. toggling song status) at frame 10.
                            val currentBaseOtherPx = if (frame >= 10) baseDeckOtherPx - 24 else baseDeckOtherPx
                            val applied = state.evenSpreadPx
                            val gaps = computeTransportGapPx(
                                hideVolumeBar = hideVolumeBar,
                                transportTopGapPx = topPx,
                                transportBottomGapPx = botPx,
                                volumeBottomGapPx = volBotPx,
                                volumeRowHeightPx = volHPx,
                                scrubberLabelLiftPx = liftPx,
                                spreadPx = applied,
                            )
                            val deckHeightPx = currentBaseOtherPx + gaps.totalPx + if (hideVolumeBar) 0 else volHPx + volBotPx
                            pendingDeckMeasures.addLast(deckHeightPx to applied)
                            if (pendingDeckMeasures.size > lagFrames) {
                                val (measuredDeck, measuredSpread) = pendingDeckMeasures.removeFirst()
                                state.recordDeckHeight(measuredDeck, measuredSpread, hostHeightPx)
                            }

                            val fallbackMaxHeightPx = (hostHeightPx - deckHeightPx - artPadPx).coerceAtLeast(0)
                            val roomyPx = computeRoomyHeightPx(
                                queueHostHeightPx = hostHeightPx,
                                baseDeckHeightPx = state.baseDeckHeightPx,
                                artBoxVerticalPadPx = artPadPx,
                                fallbackMaxHeightPx = fallbackMaxHeightPx,
                                fallbackSpreadPx = applied,
                            )
                            val layout = computePortraitExpandedLayout(
                                maxHeight = (fallbackMaxHeightPx / d).dp,
                                roomy = (roomyPx / d).dp,
                                maxArtWidth = maxArtWidthDp,
                                artTitleGap = artTitleGapDp,
                                expandedHeaderHeight = 0.dp,
                                topLift = 0.dp,
                            )
                            val target = computeTargetControlSpreadPx(
                                slackPx = layout.slack.value * d,
                                maxSpreadPx = maxSpreadPx,
                            )
                            history += state.spreadPx
                            state.spreadPx = target
                        }

                        val tail = history.takeLast(8)
                        assertEquals(
                            "oscillation at d=$d hideVol=$hideVolumeBar lag=$lagFrames delta=$delta: $tail",
                            1,
                            tail.toSet().size,
                        )
                        assertTrue(
                            "expected fast settling before frame 10 at d=$d hideVol=$hideVolumeBar lag=$lagFrames: $history",
                            history.subList(lagFrames + 2, 10).toSet().size == 1,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun clippedShortWindowResetsSpreadAndStaleBaseSafely() {
        val state = PortraitControlSpreadState(initialSpreadPx = 64)
        // Record a valid prior base height on a tall window first.
        state.recordDeckHeight(measuredHeightPx = 784, appliedSpreadPx = 64, maxHeightPx = 1800)
        assertEquals(720, state.baseDeckHeightPx)

        // Window shrinks so the deck clips: both spread and stale base must reset.
        state.recordDeckHeight(measuredHeightPx = 600, appliedSpreadPx = 64, maxHeightPx = 600)
        assertEquals(0, state.spreadPx)
        assertEquals(0, state.baseDeckHeightPx)

        // Next pass with spread=0 measures the new unclipped base height cleanly.
        state.recordDeckHeight(measuredHeightPx = 560, appliedSpreadPx = 0, maxHeightPx = Constraints.Infinity)
        assertEquals(560, state.baseDeckHeightPx)
    }
}
