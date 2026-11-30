package com.music.bitchord.data

import com.music.bitchord.data.model.CARD_ART_PX
import com.music.bitchord.data.model.HEADER_ART_PX
import com.music.bitchord.data.model.NOTIFICATION_ART_PX
import com.music.bitchord.data.model.ROW_ART_PX
import com.music.bitchord.data.model.playerArtPx
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalArtworkSizeTest {
    @Test
    fun rowsAndCardsUseTheThumbnail() {
        listOf(ROW_ART_PX, CARD_ART_PX).forEach { assertTrue(LocalArtwork.usesThumbnail(it, it)) }
    }

    @Test
    fun playerHeadersAndNotificationReadTheFullCover() {
        listOf(NOTIFICATION_ART_PX, playerArtPx(360f, 1f), playerArtPx(360f, 2f), HEADER_ART_PX, playerArtPx(360f, 4f)).forEach {
            assertFalse("$it", LocalArtwork.usesThumbnail(it, it))
        }
        assertFalse("original size", LocalArtwork.usesThumbnail(null, null))
    }
}
