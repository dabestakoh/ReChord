package com.music.bitchord.ui.player.layouts.extension

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.music.bitchord.ui.player.controls.PlayerDock
import com.music.bitchord.ui.player.layouts.common.PANE_COVER_CORNER
import com.music.bitchord.ui.player.layouts.common.roundDockCover

/** How an extension's layout has the cover look as it flies. [onFault] is told when the layout's own look throws. */
internal class FlyingCover(private val onFault: (Throwable) -> Unit) {
    private var corner by mutableStateOf(0.dp)
    private var look by mutableStateOf<(GraphicsLayerScope.(Float) -> Unit)?>(null)
    private var failed = false

    fun set(corner: Dp, look: (GraphicsLayerScope.(Float) -> Unit)?) {
        this.corner = corner
        this.look = look.takeUnless { failed }
    }

    fun forgetLook() {
        look = null
    }

    /** Beside the lyrics or queue, which is not [onMainPane], the cover is ReChord's and keeps its plain look. */
    fun GraphicsLayerScope.apply(dock: PlayerDock, opacity: Float, onMainPane: Boolean) {
        val corner = if (onMainPane) corner else PANE_COVER_CORNER
        roundDockCover(dock, corner, opacity)
        val look = look.takeIf { onMainPane } ?: return
        try {
            look(dock.openFraction())
        } catch (failure: Throwable) {
            // Never again, or it would be reported on every frame until the extension is off.
            failed = true
            this@FlyingCover.look = null
            roundDockCover(dock, corner, opacity)
            onFault(failure)
        }
    }
}
