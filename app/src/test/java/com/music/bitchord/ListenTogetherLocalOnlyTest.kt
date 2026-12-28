package com.music.bitchord

import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.settings.AppMode
import com.music.bitchord.playback.shouldRestorePersonalQueueOnPartyLeft
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenTogetherLocalOnlyTest {

    @Test
    fun `active party leaves when entering local only`() {
        assertTrue(ListenTogether.shouldLeavePartyForLocalOnly(AppMode.LOCAL_ONLY, inParty = true))
    }

    @Test
    fun `online mode keeps an active party`() {
        assertFalse(ListenTogether.shouldLeavePartyForLocalOnly(AppMode.ONLINE_AND_LOCAL, inParty = true))
    }

    @Test
    fun `no active party stays a no-op`() {
        assertFalse(ListenTogether.shouldLeavePartyForLocalOnly(AppMode.LOCAL_ONLY, inParty = false))
        assertFalse(ListenTogether.shouldLeavePartyForLocalOnly(AppMode.ONLINE_AND_LOCAL, inParty = false))
    }

    @Test
    fun `local only rejects new party entry`() {
        assertTrue(ListenTogether.shouldRejectPartyEntry(AppMode.LOCAL_ONLY))
        assertFalse(ListenTogether.shouldRejectPartyEntry(AppMode.ONLINE_AND_LOCAL))
    }

    @Test
    fun `local only runs leave even before state shows a party`() {
        // An in-flight create/join may commit after the mode emission, so the
        // observer must leave under the mutex without checking inParty first.
        assertTrue(ListenTogether.shouldRunLocalOnlyPartyLeave(AppMode.LOCAL_ONLY))
        assertFalse(ListenTogether.shouldRunLocalOnlyPartyLeave(AppMode.ONLINE_AND_LOCAL))
    }

    @Test
    fun `stashed personal queue is not restored on local only party leave`() {
        assertFalse(shouldRestorePersonalQueueOnPartyLeft(localOnly = true))
        assertTrue(shouldRestorePersonalQueueOnPartyLeft(localOnly = false))
    }
}
