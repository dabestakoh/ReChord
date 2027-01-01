package com.music.bitchord.ui.app

import com.music.bitchord.data.model.HomeSections
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeScrollStateTest {

    @Test
    fun shouldStartHomeRevealed_falseOnColdStart() {
        assertFalse(
            shouldStartHomeRevealed(
                revealedSignedIn = null,
                currentSignedIn = false,
                isFeedSuccess = true,
            ),
        )
        assertFalse(
            shouldStartHomeRevealed(
                revealedSignedIn = null,
                currentSignedIn = true,
                isFeedSuccess = true,
            ),
        )
    }

    @Test
    fun shouldStartHomeRevealed_falseWhenFeedNotSuccess() {
        assertFalse(
            shouldStartHomeRevealed(
                revealedSignedIn = true,
                currentSignedIn = true,
                isFeedSuccess = false,
            ),
        )
        assertFalse(
            shouldStartHomeRevealed(
                revealedSignedIn = false,
                currentSignedIn = false,
                isFeedSuccess = false,
            ),
        )
    }

    @Test
    fun shouldStartHomeRevealed_falseWhenSignInChanges() {
        assertFalse(
            shouldStartHomeRevealed(
                revealedSignedIn = true,
                currentSignedIn = false,
                isFeedSuccess = true,
            ),
        )
        assertFalse(
            shouldStartHomeRevealed(
                revealedSignedIn = false,
                currentSignedIn = true,
                isFeedSuccess = true,
            ),
        )
    }

    @Test
    fun shouldStartHomeRevealed_trueWhenSameSessionAndSuccess() {
        assertTrue(
            shouldStartHomeRevealed(
                revealedSignedIn = true,
                currentSignedIn = true,
                isFeedSuccess = true,
            ),
        )
        assertTrue(
            shouldStartHomeRevealed(
                revealedSignedIn = false,
                currentSignedIn = false,
                isFeedSuccess = true,
            ),
        )
    }

    @Test
    fun shouldResetHomeScroll_falseOnFirstObservationOrUnchanged() {
        assertFalse(shouldResetHomeScroll(null, HomeSections.DEFAULT_ORDER))
        assertFalse(shouldResetHomeScroll(HomeSections.DEFAULT_ORDER, HomeSections.DEFAULT_ORDER))
    }

    @Test
    fun shouldResetHomeScroll_trueWhenOrderChanges() {
        assertTrue(shouldResetHomeScroll(HomeSections.DEFAULT_ORDER, HomeSections.YTM_CLASSIC_ORDER))
        val swapped = HomeSections.DEFAULT_ORDER.toMutableList().apply {
            val first = this[0]
            this[0] = this[1]
            this[1] = first
        }
        assertTrue(shouldResetHomeScroll(HomeSections.DEFAULT_ORDER, swapped))
    }
}
