package com.music.bitchord.ui.player

import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import com.music.bitchord.ui.player.controls.PlayerDock
import com.music.bitchord.ui.player.layouts.common.roundDockCover
import com.music.bitchord.ui.player.layouts.extension.FlyingCover
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class FlyingCoverTest {
    private val faults = mutableListOf<Throwable>()
    private val cover = FlyingCover { faults += it }
    private val dock = PlayerDock().apply { sheetTravel = 1000f; sheetOffset = { 250f } }

    private fun drawn(onMainPane: Boolean = true): GraphicsLayerScope =
        GraphicsLayerScope().also { layer -> with(cover) { layer.apply(dock, opacity = 0.8f, onMainPane) } }

    private fun plain(corner: Int) = GraphicsLayerScope().apply { roundDockCover(dock, corner.dp, 0.8f) }

    private fun assertPlain(corner: Int, layer: GraphicsLayerScope) {
        assertEquals(plain(corner).shape, layer.shape)
        assertEquals(0.8f, layer.alpha)
        assertEquals(0f, layer.rotationZ)
    }

    @Test
    fun `the look is given how open the player is and comes after the rounding`() {
        var found = 0f
        cover.set(20.dp) { open ->
            found = alpha
            assertEquals(plain(20).shape, shape)
            rotationZ = 40f * open
            shape = RectangleShape
        }
        val layer = drawn()
        assertEquals(0.8f, found)
        assertEquals(30f, layer.rotationZ)
        assertSame(RectangleShape, layer.shape)
    }

    @Test
    fun `the lyrics and queue keep their own small cover`() {
        cover.set(20.dp) { rotationZ = 40f }
        assertPlain(7, drawn(onMainPane = false))
        assertEquals(40f, drawn().rotationZ)
    }

    @Test
    fun `a later look replaces it and a plain target or a stage that is gone drops it`() {
        cover.set(20.dp) { rotationZ = 40f }
        cover.set(20.dp) { rotationZ = 50f }
        assertEquals(50f, drawn().rotationZ)
        cover.forgetLook()
        assertPlain(20, drawn())
        cover.set(20.dp) { rotationZ = 40f }
        cover.set(10.dp, null)
        assertPlain(10, drawn())
    }

    @Test
    fun `a look that throws is reported once and not used again`() {
        val failure = IllegalStateException()
        cover.set(20.dp) { alpha = 0f; throw failure }
        assertPlain(20, drawn())
        cover.set(20.dp) { throw failure }
        assertPlain(20, drawn())
        assertSame(failure, faults.single())
    }
}
