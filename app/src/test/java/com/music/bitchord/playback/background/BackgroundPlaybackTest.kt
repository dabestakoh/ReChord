package com.music.bitchord.playback.background

import com.music.bitchord.playback.background.BackgroundAccess.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundPlaybackTest {
    @Test
    fun aRestrictionIsLiftedBeforeAndroidIsAsked() {
        assertEquals(Step.APP_SETTINGS, BackgroundAccess.nextStep(restricted = true, exempt = false))
        assertEquals(Step.APP_SETTINGS, BackgroundAccess.nextStep(restricted = true, exempt = true))
        assertEquals(Step.ALLOW, BackgroundAccess.nextStep(restricted = false, exempt = false))
        assertEquals(Step.NONE, BackgroundAccess.nextStep(restricted = false, exempt = true))
    }

    @Test
    fun everyMakerWithItsOwnPageIsKnownByAllItsBrands() {
        for (maker in listOf("vivo", "iQOO", "Xiaomi", "Redmi", "POCO", "OPPO", "realme", "OnePlus", "HUAWEI", "HONOR", " Vivo ")) {
            val pages = BackgroundAccess.phonePages(maker)
            assertTrue(maker, pages.isNotEmpty())
            assertEquals(maker, pages.distinct(), pages)
        }
        for (maker in listOf("samsung", "Google", "TECNO", "HiBy", "")) {
            assertTrue(maker, BackgroundAccess.phonePages(maker).isEmpty())
        }
    }

    @Test
    fun aFrozenPhoneIsToldOnceWhateverAndroidAllows() {
        for (step in Step.entries) {
            assertTrue("$step", BackgroundNotice.shouldShow(shown = false, frozen = true, played = false, step = step))
            assertFalse("$step", BackgroundNotice.shouldShow(shown = true, frozen = true, played = true, step = step))
        }
    }

    @Test
    fun withoutAFreezeOnlyARestrictionThatCanStopMusicIsMentioned() {
        fun shows(played: Boolean, step: Step) =
            BackgroundNotice.shouldShow(shown = false, frozen = false, played = played, step = step)
        assertTrue(shows(played = true, step = Step.APP_SETTINGS))
        assertFalse("not at first start", shows(played = false, step = Step.APP_SETTINGS))
        assertFalse("most phones are optimised and play on", shows(played = true, step = Step.ALLOW))
        assertFalse(shows(played = true, step = Step.NONE))
    }
}
