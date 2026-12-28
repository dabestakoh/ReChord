package com.music.bitchord.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalOnlyPlayerUiPolicyTest {

    @Test
    fun listenTogetherRowVisibleInOnlineAndLocalMode() {
        assertTrue(listenTogetherEntryVisible(localOnly = false))
    }

    @Test
    fun listenTogetherRowHiddenInLocalOnlyMode() {
        assertFalse(listenTogetherEntryVisible(localOnly = true))
    }

    @Test
    fun castRowVisibleInOnlineAndLocalMode() {
        assertTrue(castEntryVisible(localOnly = false))
    }

    @Test
    fun castRowHiddenInLocalOnlyMode() {
        assertFalse(castEntryVisible(localOnly = true))
    }
}
