package com.music.bitchord.ui.viewmodel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileResolutionReloadTest {

    @Test
    fun reloadsWhenPlaceholderProfileIsReplacedWithRealChannelId() {
        assertTrue(shouldReloadAfterProfileResolution("profile:Marlon", "sync:12345"))
    }

    @Test
    fun reloadsWhenPreviousProfileIdIsNull() {
        assertTrue(shouldReloadAfterProfileResolution(null, "sync:12345"))
    }

    @Test
    fun doesNotReloadWhenResolvedProfileMatchesExistingProfile() {
        assertFalse(shouldReloadAfterProfileResolution("sync:12345", "sync:12345"))
    }

    @Test
    fun doesNotReloadWhenResolvedProfileIsNull() {
        assertFalse(shouldReloadAfterProfileResolution("profile:Marlon", null))
    }
}
