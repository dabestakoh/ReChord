package com.music.bitchord.ui.player

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.music.bitchord.ui.player.layouts.common.LayoutInsets
import com.music.bitchord.ui.player.layouts.extension.StageReach
import kotlin.test.Test
import kotlin.test.assertEquals

class StageReachTest {
    private val density = Density(2f)
    private val insets = LayoutInsets(WindowInsets(left = 130, top = 0, right = 40, bottom = 65))

    @Test
    fun `the stage goes on to every edge but the one the controls are at`() {
        assertEquals(StageReach(130, 0, 0, 65), StageReach.of(insets, density, LayoutDirection.Ltr))
        assertEquals(StageReach(0, 0, 40, 65), StageReach.of(insets, density, LayoutDirection.Rtl))
    }

    @Test
    fun `what is kept clear outside the player is not counted again`() {
        val inside = LayoutInsets(insets.edges).apply { consumedOutside = WindowInsets(200, 0, 0, 15) }
        assertEquals(StageReach(0, 0, 0, 50), StageReach.of(inside, density, LayoutDirection.Ltr))
    }

    @Test
    fun `the padding is as much as the stage goes on`() {
        val padding = StageReach(130, 0, 0, 65).padding(density)
        assertEquals(65.dp, padding.calculateLeftPadding(LayoutDirection.Rtl))
        assertEquals(32.5.dp, padding.calculateBottomPadding())
    }
}
