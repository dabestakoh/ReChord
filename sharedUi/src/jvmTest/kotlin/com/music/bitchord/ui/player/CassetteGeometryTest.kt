package com.music.bitchord.ui.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.music.bitchord.data.settings.CassetteAppearance
import com.music.bitchord.data.settings.ReelColorMode
import com.music.bitchord.data.settings.ReelFinish
import com.music.bitchord.data.settings.TapeColor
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
    fun wholeReelsApplyOnlyInLandscape() {
        val portrait = ReelsGeometry(Size(393f, 851f), maxBottom = 560f, wholeReels = true, levelReels = true)
        assertEquals(ReelLayout.PORTRAIT, portrait.layout)
        assertTrue("Portrait keeps the original cropped reels", portrait.supply.x + portrait.radius > 393f)
        assertTrue("Portrait keeps its single guide roller", !portrait.hasTransport)
        assertEquals(ReelLayout.CROPPED, ReelsGeometry(Size(714f, 640f), landscape = true).layout)
        assertEquals(ReelLayout.STAGGERED, ReelsGeometry(Size(714f, 640f), landscape = true, wholeReels = true).layout)
        assertEquals(ReelLayout.LEVEL, ReelsGeometry(Size(714f, 640f), landscape = true, wholeReels = true, levelReels = true).layout)
    }

    @Test
    fun wholeLandscapeReelsFitTheirStage() {
        for (stage in listOf(Size(900f, 520f), Size(714f, 640f), Size(340f, 170f), Size(600f, 360f))) {
            for (level in listOf(false, true)) {
                val g = ReelsGeometry(stage, landscape = true, wholeReels = true, levelReels = level)
                assertTrue("Clear gap between the reels", (g.takeUp - g.supply).getDistance() >= g.radius * 2.3f)
                for (c in listOf(g.supply, g.takeUp)) {
                    assertTrue("Whole reels stay inside the stage", c.x - g.radius >= -0.01f && c.x + g.radius <= stage.width + 0.01f)
                    assertTrue("Whole reels stay inside the stage", c.y - g.radius >= -0.01f && c.y + g.radius <= stage.height + 0.01f)
                }
                if (level) assertEquals(g.supply.y, g.takeUp.y, 0.01f) else assertTrue("Staggered", g.takeUp.y > g.supply.y + g.radius * 0.5f)
            }
        }
    }

    @Test
    fun landscapeTransportClearsTheReelsAndStaysOnStage() {
        for (stage in listOf(Size(900f, 520f), Size(714f, 640f), Size(600f, 360f))) {
            for ((whole, level) in listOf(false to false, true to false, true to true)) {
                val g = ReelsGeometry(stage, landscape = true, wholeReels = whole, levelReels = level)
                assertTrue(g.hasTransport)
                val parts = g.rollers.map { it to g.rollerRadius } +
                    listOf(g.capstan!! to g.capstanRadius, g.pinch!! to g.pinchRadius, g.head!!.center to g.head!!.width / 2f)
                for ((c, r) in parts) {
                    for (reel in listOf(g.supply, g.takeUp)) {
                        assertTrue("${g.layout}: deck part clears the reels", (c - reel).getDistance() - r > g.radius)
                    }
                    assertTrue("${g.layout}: deck part inside the stage", c.x - r >= 0f && c.x + r <= stage.width && c.y + r <= stage.height)
                }
                val head = g.head!!
                assertTrue("Head sits between the first roller and the capstan", head.left > g.rollers.first().x && head.right < g.capstan!!.x)
                assertEquals("The tape runs between capstan and pinch roller", g.capstan!!.y + g.capstanRadius, g.pinch!!.y - g.pinchRadius, 0.01f)
            }
        }
    }

    @Test
    fun landscapeTapeLeavesBothPacksOnTheOutside() {
        val g = ReelsGeometry(Size(900f, 520f), landscape = true, wholeReels = true, levelReels = true)
        val a = tangentPoint(g.supply, g.supplyPack(0.5f), g.tapeNodes.first().center, g.takeUp)
        val b = tangentPoint(g.takeUp, g.takeUpPack(0.5f), g.tapeNodes.last().center, g.supply)
        assertTrue("Tape leaves the supply reel on its far side", a.x < g.supply.x)
        assertTrue("Tape reaches the take-up reel on its far side", b.x > g.takeUp.x)
    }

    @Test
    fun croppedLandscapeReelsStayOutOfTheControls() {
        for (stage in listOf(Size(714f, 640f), Size(600f, 360f), Size(900f, 420f))) {
            val g = ReelsGeometry(stage, landscape = true)
            assertTrue("Reels must not overlap", (g.takeUp - g.supply).getDistance() >= g.radius * 2f)
            assertTrue("Supply reel runs off the left edge", g.supply.x - g.radius < 0f)
            assertTrue("Nothing crosses the stage's right edge", g.takeUp.x + g.radius <= stage.width)
        }
    }

    @Test
    fun everyFinishAndTapeHasItsOwnLook() {
        val looks = ReelFinish.entries.map { reelColors(CassetteAppearance(finish = it), Color.Red).mid }
        assertEquals(looks.size, looks.distinct().size)
        val brown = reelColors(CassetteAppearance(tape = TapeColor.BROWN), Color.Red).tapeMid
        val black = reelColors(CassetteAppearance(tape = TapeColor.BLACK), Color.Red).tapeMid
        assertTrue(brown != black)
        val natural = reelColors(CassetteAppearance(), Color.Red).mid
        val album = reelColors(CassetteAppearance(colorMode = ReelColorMode.ALBUM), Color.Red).mid
        assertTrue("Album colour tints the reels", natural != album)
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
        assertTrue("Old reels are gone before the new tape settles on the roller", ReloadBeats(0.52f).out == 1f)
    }

    @Test
    fun turningTakesTheShortWayRound() {
        assertEquals(20f, shortestTurn(170f, -170f), 0.001f)
        assertEquals(-20f, shortestTurn(-170f, 170f), 0.001f)
    }
}
