package com.music.bitchord.ui.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppChromeBarsTopFadeTest {

    @Test
    fun hidesTopChromeFadeWhileReorderingPlaylist() {
        assertFalse(shouldShowTopChromeFade(reorderActive = true))
    }

    @Test
    fun showsTopChromeFadeWhenNotReordering() {
        assertTrue(shouldShowTopChromeFade(reorderActive = false))
    }
}
