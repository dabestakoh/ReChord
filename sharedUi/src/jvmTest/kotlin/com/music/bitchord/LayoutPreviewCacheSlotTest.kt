package com.music.bitchord

import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.ui.player.layoutPreviewSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class LayoutPreviewCacheSlotTest {

    @Test
    fun previewSlotIsSongIndependentAndOrientationSpecific() {
        for (layout in NowPlayingLayout.builtIn) {
            val portrait = layoutPreviewSlot(layout, landscape = false)
            val landscape = layoutPreviewSlot(layout, landscape = true)
            assertNotEquals(portrait, landscape, "Portrait and landscape slots must differ for $layout")
            assertEquals("theme-v5_${layout.name}_portrait", portrait)
            assertEquals("theme-v5_${layout.name}_landscape", landscape)
        }
    }
}
