package com.music.bitchord.ui.tv.dialogs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvPhoneSignInStateTest {

    @Test
    fun serverStartedWithValidHostTransitionsToReady() {
        val state = onPhoneServerStarted(8765 to "192.168.1.42")
        assertEquals(TvPhoneSignInState.Ready("http://192.168.1.42:8765/"), state)
        assertFalse(shouldStopPhoneServerOnState(state))
    }

    @Test
    fun serverStartedWithoutIpTransitionsToError() {
        val state = onPhoneServerStarted(null)
        assertTrue(state is TvPhoneSignInState.Error)
        assertTrue(shouldStopPhoneServerOnState(state))
    }

    @Test
    fun serverStartedWithBlankIpOrBadPortTransitionsToError() {
        assertTrue(onPhoneServerStarted(8765 to "   ") is TvPhoneSignInState.Error)
        assertTrue(onPhoneServerStarted(0 to "192.168.1.42") is TvPhoneSignInState.Error)
    }

    @Test
    fun cookieValidationAcceptsTrimmedKeyValueAndRejectsMalformed() {
        assertNull(validatePhoneSessionCookie(null))
        assertNull(validatePhoneSessionCookie("   "))
        assertNull(validatePhoneSessionCookie("not-a-cookie"))
        assertNull(validatePhoneSessionCookie("=empty"))
        assertNull(validatePhoneSessionCookie("KEY="))
        assertEquals("SAPISID=abc; SID=xyz", validatePhoneSessionCookie("  SAPISID=abc; SID=xyz  "))
    }

    @Test
    fun validCookieTransitionsReadyToVerifying() {
        val ready = TvPhoneSignInState.Ready("http://192.168.1.42:8765/")
        val (next, accepted) = onPhoneCookieReceived(ready, "  SAPISID=abc123; HSID=xyz  ")
        assertEquals(TvPhoneSignInState.Verifying(ready.url), next)
        assertEquals("SAPISID=abc123; HSID=xyz", accepted)
    }

    @Test
    fun invalidCookieRejectsWithoutAcceptingPayload() {
        val ready = TvPhoneSignInState.Ready("http://192.168.1.42:8765/")
        val (next, accepted) = onPhoneCookieReceived(ready, "bad")
        assertTrue(next is TvPhoneSignInState.Error)
        assertNull(accepted)
    }

    @Test
    fun staleCookieIgnoredOutsideReadyState() {
        val (next, accepted) = onPhoneCookieReceived(TvPhoneSignInState.Success, "SAPISID=abc")
        assertEquals(TvPhoneSignInState.Success, next)
        assertNull(accepted)
    }

    @Test
    fun authResultTransitionsToSuccessOrError() {
        assertEquals(TvPhoneSignInState.Success, onPhoneAuthCompleted(signedIn = true))
        assertTrue(shouldStopPhoneServerOnState(TvPhoneSignInState.Success))

        val error = onPhoneAuthCompleted(signedIn = false, errorMessage = "Expired")
        assertEquals(TvPhoneSignInState.Error("Expired"), error)
        assertNotNull((error as TvPhoneSignInState.Error).message)
        assertTrue(shouldStopPhoneServerOnState(error))
    }
}
