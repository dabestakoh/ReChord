package com.music.bitchord

import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.SpectrumAppearance
import com.music.bitchord.data.settings.SpectrumColorMode
import com.music.bitchord.data.settings.SpectrumStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectrumAppearanceTest {
    @Test
    fun spectrumIsInBuiltInLayouts() {
        assertTrue(NowPlayingLayout.SPECTRUM in NowPlayingLayout.builtIn)
        assertEquals(6, NowPlayingLayout.builtIn.size)
    }

    @Test
    fun defaultAppearanceUsesAlbumArtBarsAndPeakHold() {
        val defaults = SpectrumAppearance()
        assertEquals(SpectrumColorMode.ALBUM_ART, defaults.colorMode)
        assertEquals(SpectrumStyle.BARS, defaults.style)
        assertTrue(defaults.showPeakHold)
    }

    @Test
    fun allColorModesAndStylesAreDistinct() {
        assertEquals(4, SpectrumColorMode.entries.size)
        assertEquals(3, SpectrumStyle.entries.size)
    }
}
