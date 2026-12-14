package com.music.bitchord.ui.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CassetteGeometryTest {

    @Test
    fun supplyReelUnwindsOntoTheTakeUpReel() {
        assertEquals(REEL_FULL_FRACTION, reelPackFraction(0f), 0.0001f)
        assertEquals(REEL_CORE_FRACTION, reelPackFraction(1f), 0.0001f)
        val g = ReelsGeometry(Size(393f, 851f), maxBottom = 560f)
        assertTrue(g.supplyPack(0.2f) > g.takeUpPack(0.2f))
        assertTrue(g.supplyPack(0.8f) < g.takeUpPack(0.8f))
        assertEquals(g.supplyPack(0.5f), g.takeUpPack(0.5f), 0.001f)
    }

    @Test
    fun tapeAreaChangesSteadily() {
        val core2 = REEL_CORE_FRACTION * REEL_CORE_FRACTION
        val full2 = REEL_FULL_FRACTION * REEL_FULL_FRACTION
        for (step in 0..10) {
            val p = step / 10f
            val r = reelPackFraction(p)
            assertEquals(full2 - (full2 - core2) * p, r * r, 0.0001f)
        }
    }

    @Test
    fun emptierReelSpinsFaster() {
        assertEquals(1f, reelSpinRatio(REEL_FULL_FRACTION), 0.0001f)
        assertTrue(reelSpinRatio(REEL_CORE_FRACTION) > reelSpinRatio(0.7f))
    }

    @Test
    fun portraitReelsSitOnADiagonalWithoutTouching() {
        for ((size, bottom) in listOf(Size(393f, 851f) to 560f, Size(360f, 640f) to 380f, Size(393f, 851f) to null)) {
            val g = ReelsGeometry(size, maxBottom = bottom)
            assertTrue("Reels must not overlap", (g.takeUp - g.supply).getDistance() >= g.radius * 2f)
            assertTrue("Supply reel runs off the right edge", g.supply.x + g.radius > size.width)
            assertTrue("Take-up reel runs off the left edge", g.takeUp.x - g.radius < 0f)
            assertTrue("Take-up reel leaves the lower right free for the side buttons", g.takeUp.x + g.radius < size.width * 0.84f)
            assertTrue("Take-up reel sits lower", g.takeUp.y > g.supply.y)
            val limit = bottom ?: (size.height * 0.62f)
            assertTrue("Reels stay above the controls", g.takeUp.y + g.radius <= limit + 0.5f)
            for (c in listOf(g.supply, g.takeUp)) {
                assertTrue("Guide roller clears both reels", (g.guide - c).getDistance() > g.radius)
            }
        }
    }

    @Test
    fun previewReelsSitSideBySideInsideTheirBounds() {
        for (bounds in listOf(Size(240f, 240f), Size(320f, 180f), Size(180f, 360f))) {
            val g = ReelsGeometry(bounds, wholeReels = true)
            assertTrue((g.takeUp - g.supply).getDistance() >= g.radius * 2f)
            assertTrue(g.supply.x - g.radius >= 0f && g.takeUp.x + g.radius <= bounds.width + 0.01f)
            assertTrue(g.supply.y - g.radius >= 0f && g.supply.y + g.radius <= bounds.height + 0.01f)
        }
    }

    @Test
    fun landscapeTapeRunsInAVBelowTheReels() {
        val g = ReelsGeometry(Size(900f, 520f), landscape = true)
        assertTrue("Clear gap between the reels", (g.takeUp - g.supply).getDistance() >= g.radius * 2.3f)
        assertEquals((g.supply.x + g.takeUp.x) / 2f, g.guide.x, 0.01f)
        assertTrue("Roller below the reels", g.guide.y > g.supply.y + g.radius * 0.5f)
        assertTrue("Roller inside the stage", g.guide.y + g.guideRadius < 520f)
        val a = tangentPoint(g.supply, g.supplyPack(0.5f), g.guide, g.tapeAwayFrom(supplyReel = true))
        val b = tangentPoint(g.takeUp, g.takeUpPack(0.5f), g.guide, g.tapeAwayFrom(supplyReel = false))
        assertTrue("Tape leaves both packs from underneath", a.y > g.supply.y && b.y > g.takeUp.y)
    }

    @Test
    fun onlyTheRingsAroundTheHubsTurnTheReels() {
        val g = ReelsGeometry(Size(393f, 851f), maxBottom = 560f)
        assertNull("The album art itself is not a grab point", g.reelAt(g.supply, 0f))
        assertEquals(g.supply, g.reelAt(g.supply + Offset(g.radius * 0.7f, 0f), 0f))
        assertEquals(g.takeUp, g.reelAt(g.takeUp + Offset(0f, -g.radius * 0.7f), 0f))
    }

    @Test
    fun tapeLeavesTheOutsideOfEachPack() {
        val g = ReelsGeometry(Size(393f, 851f), maxBottom = 560f)
        val pack = g.supplyPack(0.3f)
        val a = tangentPoint(g.supply, pack, g.guide, g.takeUp)
        assertEquals(pack, (a - g.supply).getDistance(), 0.01f)
        val other = tangentPoint(g.supply, pack, g.guide, g.supply + (g.supply - g.takeUp))
        assertTrue((a - g.takeUp).getDistance() >= (other - g.takeUp).getDistance() - 0.01f)
    }

    @Test
    fun reloadBeatsPlayInOrder() {
        val start = ReloadBeats(0f)
        assertEquals(0f, start.out, 0.0001f)
        assertEquals(0f, start.into, 0.0001f)
        assertEquals(0f, start.thread, 0.0001f)
        val end = ReloadBeats(1f)
        assertEquals(1f, end.out, 0.0001f)
        assertEquals(1f, end.into, 0.0001f)
        assertEquals(1f, end.thread, 0.0001f)
        assertTrue("Old reels are mostly away before the tape is threaded", ReloadBeats(0.62f).out == 1f)
    }

    @Test
    fun turningTakesTheShortWayRound() {
        assertEquals(20f, shortestTurn(170f, -170f), 0.001f)
        assertEquals(-20f, shortestTurn(-170f, 170f), 0.001f)
    }
}
