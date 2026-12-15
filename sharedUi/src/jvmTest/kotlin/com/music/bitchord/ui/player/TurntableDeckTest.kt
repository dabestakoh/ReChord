package com.music.bitchord.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The widget's animations are resources, so they can only name the turntable's
 * proportions as numbers. These hold them to the geometry they were read from.
 */
class TurntableDeckTest {
    private val g = TurntableDeck.geometry(400f)
    private val width = 400f * TurntableDeck.ASPECT

    @Test
    fun theConstantsAreTheGeometrys() {
        assertEquals(TurntableDeck.RECORD_PIVOT_X, g.center.x / width, 0.002f)
        assertEquals(TurntableDeck.RECORD_PIVOT_Y, g.center.y / 400f, 0.002f)
        assertEquals(TurntableDeck.ARM_PIVOT_X, g.pivot.x / width, 0.002f)
        assertEquals(TurntableDeck.ARM_PIVOT_Y, g.pivot.y / 400f, 0.002f)
        assertEquals(
            TurntableDeck.ARM_SWING,
            TurntableDeck.armDegrees(g, onRecord = true) - TurntableDeck.armDegrees(g, onRecord = false),
            0.05f,
        )
    }

    @Test
    fun theWholeTurntableFitsItsPicture() {
        assertTrue(g.center.x - g.radius >= 0f && g.center.x + g.radius <= width)
        assertTrue(g.center.y - g.radius >= 0f && g.center.y + g.radius <= 400f)
    }

    @Test
    fun theAnimationsNameTheSameNumbers() {
        val anim = File("../app/src/main/res/anim")
        fun percent(f: Float) = f * 100
        fun attributes(file: String, name: String) =
            Regex("""android:$name="(-?[\d.]+)%?"""").findAll(File(anim, file).readText()).map { it.groupValues[1].toFloat() }.toList()
        for (file in listOf("turn", "turn_after_landing", "turn_after_change", "record_in", "record_out")) {
            val name = "widget_vinyl_$file.xml"
            assertEquals(name, percent(TurntableDeck.RECORD_PIVOT_X), attributes(name, "pivotX").single(), 0.01f)
            assertEquals(name, percent(TurntableDeck.RECORD_PIVOT_Y), attributes(name, "pivotY").single(), 0.01f)
        }
        for (file in listOf("arm_land", "arm_lift", "arm_change")) {
            val name = "widget_vinyl_$file.xml"
            for (x in attributes(name, "pivotX")) assertEquals(name, percent(TurntableDeck.ARM_PIVOT_X), x, 0.01f)
            for (y in attributes(name, "pivotY")) assertEquals(name, percent(TurntableDeck.ARM_PIVOT_Y), y, 0.01f)
            for (d in attributes(name, "fromDegrees") + attributes(name, "toDegrees")) {
                assertTrue("$name $d", d == 0f || kotlin.math.abs(d) == TurntableDeck.ARM_SWING)
            }
        }
    }
}
