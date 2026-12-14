package com.music.bitchord.ui.player

import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CassetteGeometryTest {

    private val hub = CASSETTE_HUB_FRACTION / CASSETTE_PACK_FRACTION

    @Test
    fun reelsStartFullAndEmptyAndSwapByTheEnd() {
        val (startLeft, startRight) = cassettePackFractions(0f)
        assertEquals(1f, startLeft, 0.0001f)
        assertEquals(hub, startRight, 0.0001f)
        val (endLeft, endRight) = cassettePackFractions(1f)
        assertEquals(hub, endLeft, 0.0001f)
        assertEquals(1f, endRight, 0.0001f)
    }

    @Test
    fun tapeAreaIsConservedAcrossTheSong() {
        val total = 1f + hub * hub
        for (step in 0..20) {
            val (left, right) = cassettePackFractions(step / 20f)
            assertEquals(total, left * left + right * right, 0.0001f)
        }
    }

    @Test
    fun emptierReelSpinsFaster() {
        val (left, right) = cassettePackFractions(0.1f)
        assertTrue(cassetteSpinRatio(right) > cassetteSpinRatio(left))
        assertEquals(1f, cassetteSpinRatio(1f), 0.0001f)
        assertEquals(1f / hub, cassetteSpinRatio(0f), 0.0001f)
    }

    @Test
    fun portraitTapeBleedsOffTheSidesButKeepsItsLabelUnderTheStatusBar() {
        for ((width, height) in listOf(393f to 851f, 360f to 640f)) {
            val g = CassetteGeometry(Size(width, height), mountTopInset = 40)
            assertTrue("Tape runs off the left edge", g.left < 0f)
            assertTrue("Label starts below the status bar", g.label.top > 40f)
            assertTrue("Tape runs off the right edge", g.left + g.width > width)
            assertTrue("Both reels are on screen", g.leftReel.x > 0f && g.rightReel.x < width)
            assertTrue("Album art starts on screen", g.art.left >= 0f)
            assertTrue("Title stays on screen", g.text.right <= width)
        }
    }

    @Test
    fun portraitTapeRespectsTheControlsBelowIt() {
        val g = CassetteGeometry(Size(393f, 851f), mountTopInset = 40, maxBottom = 400f)
        assertTrue("Tape ends above the controls", g.top + g.height <= 400.01f)
        assertTrue("Tape still runs edge to edge", g.width >= 393f)
    }

    @Test
    fun wholeTapePreviewFitsInsideItsBounds() {
        for (bounds in listOf(Size(240f, 240f), Size(320f, 180f), Size(180f, 360f))) {
            val g = CassetteGeometry(bounds, wholeTape = true)
            assertTrue(g.left >= 0f && g.top >= 0f)
            assertTrue(g.left + g.width <= bounds.width + 0.01f)
            assertTrue(g.top + g.height <= bounds.height + 0.01f)
        }
    }
}
