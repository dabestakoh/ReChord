package com.music.bitchord

import com.music.bitchord.data.settings.AppMode
import com.music.bitchord.playback.cast.CastController
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CastLocalOnlyPolicyTest {

    @Test
    fun `local only ends an active cast`() {
        assertTrue(
            CastController.shouldDisconnectForLocalOnly(
                mode = AppMode.LOCAL_ONLY,
                casting = true,
            ),
        )
    }

    @Test
    fun `local only without an active cast is a no-op`() {
        assertFalse(
            CastController.shouldDisconnectForLocalOnly(
                mode = AppMode.LOCAL_ONLY,
                casting = false,
            ),
        )
    }

    @Test
    fun `online and local keeps an active cast`() {
        assertFalse(
            CastController.shouldDisconnectForLocalOnly(
                mode = AppMode.ONLINE_AND_LOCAL,
                casting = true,
            ),
        )
    }

    @Test
    fun `online and local without an active cast is a no-op`() {
        assertFalse(
            CastController.shouldDisconnectForLocalOnly(
                mode = AppMode.ONLINE_AND_LOCAL,
                casting = false,
            ),
        )
    }
}
