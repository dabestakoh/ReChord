package com.music.bitchord.ui.receipt

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class ReceiptPaperTest {

    @Test
    fun `paper and print plans are deterministic for one sheet seed`() {
        val seed = 0x5EED1234L
        assertEquals(buildPaperPlan(seed, ReceiptTheme.CLASSIC), buildPaperPlan(seed, ReceiptTheme.CLASSIC))
        assertEquals(buildPaperPlan(seed, ReceiptTheme.VINTAGE), buildPaperPlan(seed, ReceiptTheme.VINTAGE))
        assertEquals(buildPrintPlan(seed), buildPrintPlan(seed))
        for (role in listOf("title", "row", "total", "footer")) {
            assertEquals(printInkFor(seed, role, 3), printInkFor(seed, role, 3))
        }
    }

    @Test
    fun `different sheet seeds produce different paper and print`() {
        assertNotEquals(
            buildPaperPlan(111L, ReceiptTheme.CLASSIC),
            buildPaperPlan(222L, ReceiptTheme.CLASSIC),
        )
        assertNotEquals(buildPrintPlan(111L), buildPrintPlan(222L))
        assertNotEquals(printInkFor(111L, "row", 1), printInkFor(222L, "row", 1))
        assertNotEquals(printInkFor(111L, "row", 1), printInkFor(111L, "row", 2))
    }

    @Test
    fun `paper plan stays inside its visual bounds and only Vintage has stains`() {
        for (seed in 1L..200L) {
            val classic = buildPaperPlan(seed, ReceiptTheme.CLASSIC)
            val vintage = buildPaperPlan(seed, ReceiptTheme.VINTAGE)
            for (plan in listOf(classic, vintage)) {
                assertTrue(plan.cropShiftX in 0f..1f)
                assertTrue(plan.cropShiftY in 0f..1f)
                assertTrue(abs(plan.toneDelta) <= 0.018f)
                assertTrue(plan.lightCenterX in 0f..1f)
                assertTrue(plan.lightCenterY in 0f..1f)
                assertTrue(plan.lightStrength in 0.06f..0.12f)
                assertTrue(plan.edgeDarkness in 0.025f..0.06f)
                assertTrue(plan.noiseScale in 2.4f..4.2f)
                assertTrue(abs(plan.noiseAngle) <= 16f)
                assertTrue(plan.noiseOffsetX in 0f..PAPER_NOISE_TILE_SIZE.toFloat())
                assertTrue(plan.noiseOffsetY in 0f..PAPER_NOISE_TILE_SIZE.toFloat())
                assertTrue(plan.mottles.size in 3..5)
                plan.mottles.forEach { mottle ->
                    assertTrue(mottle.x in 0.08f..0.92f)
                    assertTrue(mottle.y in 0.06f..0.94f)
                    assertTrue(mottle.radius in 0.12f..0.30f)
                    if (mottle.light) {
                        assertTrue(mottle.alpha in 0.02f..0.04f)
                    } else {
                        assertTrue(mottle.alpha in 0.012f..0.025f)
                    }
                }
                assertTrue(plan.fibers.size in 24..40)
                plan.fibers.forEach { fiber ->
                    assertTrue(fiber.x in 0f..1f)
                    assertTrue(fiber.y in 0f..1f)
                    assertTrue(fiber.length in 0.008f..0.032f)
                    assertTrue(fiber.angle in 0f..(2f * PI.toFloat()))
                    assertTrue(abs(fiber.bend) <= 0.8f)
                    assertTrue(fiber.alpha in 0.02f..0.06f)
                }
                assertTrue(plan.folds.size in 2..4)
                assertEquals(plan.folds.map { it.position }.sorted(), plan.folds.map { it.position })
                plan.folds.forEach { fold ->
                    assertTrue(fold.position in 0.10f..0.90f)
                    assertTrue(abs(fold.tilt) <= 0.012f)
                    assertTrue(fold.strength in 0.55f..1.0f)
                }
                assertTrue(plan.wrinkles.size in 2..3)
                plan.wrinkles.forEach { wrinkle ->
                    assertTrue(wrinkle.centerX in 0.15f..0.85f)
                    assertTrue(wrinkle.centerY in 0.10f..0.90f)
                    assertTrue(abs(wrinkle.angleDeg) in 18f..52f)
                    assertTrue(wrinkle.length in 0.35f..0.85f)
                    assertTrue(wrinkle.strength in 0.35f..0.80f)
                }
                assertTrue(plan.verticalCrease.position in 0.18f..0.82f)
                assertTrue(abs(plan.verticalCrease.tilt) <= 0.003f)
                assertTrue(plan.verticalCrease.strength in 0.35f..0.70f)
            }
            // Toggling Classic/Vintage on one sheet must keep the same generated base paper.
            assertEquals(classic, vintage.copy(stains = emptyList()))
            assertTrue(classic.stains.isEmpty())
            assertTrue(vintage.stains.size in 1..2)
            vintage.stains.forEach { stain ->
                assertTrue(stain.x in 0.18f..0.82f)
                assertTrue(stain.y in 0.20f..0.88f)
                assertTrue(stain.radius in 0.09f..0.21f)
                assertTrue(stain.alpha in 0.04f..0.075f)
            }
        }
    }

    @Test
    fun `generated paper grain is deterministic and changes with the sheet seed`() {
        val first = buildPaperNoisePixels(111L, 48)
        assertArrayEquals(first, buildPaperNoisePixels(111L, 48))
        assertTrue(!first.contentEquals(buildPaperNoisePixels(222L, 48)))
        assertTrue(first.any { (it ushr 24) != 0 })
        assertTrue(first.any { (it ushr 24) == 0 })
    }

    @Test
    fun `print wear and line ink stay subtle enough to keep text legible`() {
        assertTrue(MAX_LINE_JITTER_X <= 0.55f)
        assertTrue(MAX_LINE_JITTER_Y <= 0.45f)
        assertTrue(MIN_LINE_INK_ALPHA >= 0.90f)
        assertTrue(MAX_FADE_BAND_ALPHA <= 0.06f)
        assertTrue(MAX_HEAD_STREAK_ALPHA <= 0.04f)

        for (seed in 1L..200L) {
            val print = buildPrintPlan(seed)
            assertTrue(print.fadeBands.size in 2..3)
            assertEquals(print.fadeBands.map { it.position }.sorted(), print.fadeBands.map { it.position })
            print.fadeBands.forEach { band ->
                assertTrue(band.position in 0.14f..0.86f)
                assertTrue(band.height in 0.018f..0.048f)
                assertTrue(band.alpha in MIN_FADE_BAND_ALPHA..MAX_FADE_BAND_ALPHA)
            }
            assertTrue(print.headStreak.position in 0.08f..0.92f)
            assertTrue(print.headStreak.width in 0.0015f..0.005f)
            assertTrue(print.headStreak.alpha in MIN_HEAD_STREAK_ALPHA..MAX_HEAD_STREAK_ALPHA)

            for (role in listOf("title", "subtitle", "order", "date", "column-header", "row", "total", "footer")) {
                for (index in 0..25) {
                    val ink = printInkFor(seed, role, index)
                    assertTrue(abs(ink.offsetX) <= MAX_LINE_JITTER_X)
                    assertTrue(abs(ink.offsetY) <= MAX_LINE_JITTER_Y)
                    assertTrue(ink.alpha in MIN_LINE_INK_ALPHA..MAX_LINE_INK_ALPHA)
                }
            }
        }
    }
}
