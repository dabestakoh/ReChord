package com.music.bitchord.data.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TurntableStyleTest {
    @Test
    fun aPresetIsRecognisedUntilAnythingIsChanged() {
        for (preset in TurntablePreset.entries) assertEquals(preset, TurntablePreset.matching(preset.style))
        assertNull(TurntablePreset.matching(TurntableStyle(texture = TurntableTexture.SPECKLED)))
        assertEquals(TurntablePreset.WALNUT, TurntablePreset.matching(TurntableStyle()))
    }

    @Test
    fun aNameFromAnotherVersionFallsBack() {
        assertEquals(TurntableMaterial.STONE, enumNamed("STONE", TurntableMaterial.WOOD))
        assertEquals(TurntableMaterial.WOOD, enumNamed("BAMBOO", TurntableMaterial.WOOD))
        assertEquals(TurntableMotion.AUTOMATIC, enumNamed(null, TurntableMotion.AUTOMATIC))
    }
}
