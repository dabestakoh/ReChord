package com.music.bitchord.ui.tv.auth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvAuthServerHtmlTest {

    @Test
    fun authHtmlRemovesFakeScriptCopyAndKeepsSubmitForm() {
        val html = TvAuthServer.getAuthHtml()
        assertFalse(html.contains("1-click script", ignoreCase = true))
        assertTrue(html.contains("PC browser", ignoreCase = true))
        assertTrue(html.contains("""action="/submit""""))
        assertTrue(html.contains("""name="cookie""""))
    }

    @Test
    fun authHtmlRendersProvidedError() {
        val html = TvAuthServer.getAuthHtml(error = "Bad cookie")
        assertTrue(html.contains("Bad cookie"))
    }

    @Test
    fun successHtmlRemovesDeadRemoteLinkAndTellsUserToCloseTab() {
        val html = TvAuthServer.getSuccessHtml()
        assertFalse(html.contains("/remote"))
        assertFalse(html.contains("Open TV Remote"))
        assertTrue(html.contains("close this tab", ignoreCase = true))
    }
}
