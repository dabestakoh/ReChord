package com.music.bitchord

import com.music.bitchord.data.settings.FeatureLockEngine
import com.music.bitchord.data.settings.RemoteRedeemOutcome
import com.music.bitchord.data.settings.RemoteVerifyOutcome
import com.music.bitchord.data.settings.UnlockCodes
import com.music.bitchord.data.settings.UnlockRemote
import com.music.bitchord.data.settings.UnlockResult
import com.music.bitchord.data.settings.UnlockStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureLockTest {
    private val code = "0123456789ABCDEF"
    private val codeFingerprint = "93f0d376f7578197c94218edd0a723b36c72f05da0413568b14fc130a43f091f"
    private val otherFingerprint = "a".repeat(64)

    private class FakeStore(
        override var fingerprint: String? = null,
        override var checkedAtMs: Long = 0L,
        override var deviceId: String = "test-device",
    ) : UnlockStore

    private fun list(vararg hashes: String) = (listOf(UnlockCodes.LIST_HEADER) + hashes).joinToString("\n")

    private class Rig(
        val store: FakeStore,
        var body: String?,
        var clock: Long = 1_000_000_000L,
    ) {
        val state = MutableStateFlow(false)
        val engine = FeatureLockEngine(store, fetchList = { body }, now = { clock }, state = state)
    }

    @Test
    fun fingerprintMatchesTheGeneratorsKnownVector() {
        assertEquals(codeFingerprint, UnlockCodes.fingerprint(code))
    }

    @Test
    fun normaliseAcceptsHowCodesArePasted() {
        assertEquals(code, UnlockCodes.normalise("RC-0123-4567-89AB-CDEF"))
        assertEquals(code, UnlockCodes.normalise("  rc 0123 4567 89ab cdef \n"))
        assertEquals(code, UnlockCodes.normalise(code))
        assertEquals("1100", UnlockCodes.normalise("ilo0"))
    }

    @Test
    fun normaliseIgnoresThePhonesLanguage() {
        val saved = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR"))
            assertEquals(code, UnlockCodes.normalise("rc-0123-4567-89ab-cdef"))
            assertEquals("1111", UnlockCodes.normalise("iIlL"))
            assertEquals(UnlockCodes.fingerprint("1111111111111111"), UnlockCodes.fingerprint(UnlockCodes.normalise("iiiiiiiiiiiiiiii")))
        } finally {
            java.util.Locale.setDefault(saved)
        }
    }

    @Test
    fun aBareCodeThatStartsWithRcKeepsItsRc() {
        val bare = "RC23456789ABCDEF"
        assertEquals(bare, UnlockCodes.normalise(bare))
        assertEquals(bare, UnlockCodes.normalise("RC-RC23-4567-89AB-CDEF"))
    }

    @Test
    fun wellFormedNeedsSixteenCharactersOfTheAlphabet() {
        assertTrue(UnlockCodes.isWellFormed(code))
        assertFalse(UnlockCodes.isWellFormed("0123"))
        assertFalse(UnlockCodes.isWellFormed("0123456789ABCDEU".replace('U', '!')))
    }

    @Test
    fun listNeedsItsHeader() {
        assertNull(UnlockCodes.parseList(""))
        assertNull(UnlockCodes.parseList("<html>404</html>"))
        assertNull(UnlockCodes.parseList(codeFingerprint))
        assertEquals(emptySet<String>(), UnlockCodes.parseList(UnlockCodes.LIST_HEADER))
    }

    @Test
    fun listKeepsOnlyFingerprintLines() {
        val parsed = UnlockCodes.parseList(list("# note", "${codeFingerprint.uppercase()} # close friends", "not-a-hash", "  $otherFingerprint  ", ""))
        assertEquals(setOf(codeFingerprint, otherFingerprint), parsed)
    }

    @Test
    fun parseCatalogSupportsInlineCommentsOnReusableAndOnceLines() {
        val catalog = UnlockCodes.parseCatalog(
            list(
                "# header comment",
                "$codeFingerprint # close friends",
                "$otherFingerprint once # Jo",
            ),
        )
        assertEquals(setOf(codeFingerprint), catalog?.reusable)
        assertEquals(setOf(otherFingerprint), catalog?.once)
    }

    @Test
    fun aCodeInTheListUnlocks() = runBlocking {
        val rig = Rig(FakeStore(), list(otherFingerprint, codeFingerprint))
        assertEquals(UnlockResult.Unlocked, rig.engine.tryUnlock("RC-0123-4567-89AB-CDEF"))
        assertTrue(rig.state.value)
        assertEquals(codeFingerprint, rig.store.fingerprint)
    }

    @Test
    fun aCodeNotInTheListDoesNot() = runBlocking {
        val rig = Rig(FakeStore(), list(otherFingerprint))
        assertEquals(UnlockResult.WrongCode, rig.engine.tryUnlock(code))
        assertFalse(rig.state.value)
        assertNull(rig.store.fingerprint)
    }

    @Test
    fun aMalformedCodeIsWrongWithoutAskingTheNetwork() = runBlocking {
        val rig = Rig(FakeStore(), body = null)
        assertEquals(UnlockResult.WrongCode, rig.engine.tryUnlock("hello"))
    }

    @Test
    fun noConnectionOrAFileThatIsNotAListIsNotAWrongCode() = runBlocking {
        val offline = Rig(FakeStore(), body = null)
        assertEquals(UnlockResult.NoConnection, offline.engine.tryUnlock(code))
        val notAList = Rig(FakeStore(), body = "404: Not Found")
        assertEquals(UnlockResult.NoConnection, notAList.engine.tryUnlock(code))
    }

    @Test
    fun fiveWrongTriesPauseTheSixth() = runBlocking {
        val rig = Rig(FakeStore(), list(otherFingerprint))
        repeat(5) { assertEquals(UnlockResult.WrongCode, rig.engine.tryUnlock(code)) }
        rig.body = list(codeFingerprint)
        assertEquals(UnlockResult.TooManyTries, rig.engine.tryUnlock(code))
        rig.clock += 31_000L
        assertEquals(UnlockResult.Unlocked, rig.engine.tryUnlock(code))
    }

    @Test
    fun aSavedCodeStartsUnlocked() {
        val rig = Rig(FakeStore(fingerprint = codeFingerprint), body = null)
        assertTrue(rig.state.value)
    }

    @Test
    fun aSavedCodeStaysWhileItIsStillListed() = runBlocking {
        val rig = Rig(FakeStore(fingerprint = codeFingerprint, checkedAtMs = 0L), list(codeFingerprint))
        rig.engine.revalidateIfDue()
        assertTrue(rig.state.value)
        assertEquals(rig.clock, rig.store.checkedAtMs)
    }

    @Test
    fun aRevokedCodeLocksAgain() = runBlocking {
        val rig = Rig(FakeStore(fingerprint = codeFingerprint, checkedAtMs = 0L), list(otherFingerprint))
        rig.engine.revalidateIfDue()
        assertFalse(rig.state.value)
        assertNull(rig.store.fingerprint)
    }

    @Test
    fun anEmptyButValidListRevokesEveryone() = runBlocking {
        val rig = Rig(FakeStore(fingerprint = codeFingerprint, checkedAtMs = 0L), list())
        rig.engine.revalidateIfDue()
        assertFalse(rig.state.value)
    }

    @Test
    fun badSignalOrABrokenFileNeverLocksAnyone() = runBlocking {
        for (body in listOf(null, "", "<html>502 Bad Gateway</html>", otherFingerprint)) {
            val rig = Rig(FakeStore(fingerprint = codeFingerprint, checkedAtMs = 0L), body)
            rig.engine.revalidateIfDue()
            assertTrue("body=$body", rig.state.value)
            assertEquals(codeFingerprint, rig.store.fingerprint)
        }
    }

    @Test
    fun aRecentCheckIsNotRepeated() = runBlocking {
        var fetches = 0
        val store = FakeStore(fingerprint = codeFingerprint, checkedAtMs = 1_000_000_000L - 60_000L)
        val engine = FeatureLockEngine(store, fetchList = { fetches++; list() }, now = { 1_000_000_000L }, state = MutableStateFlow(false))
        engine.revalidateIfDue()
        assertEquals(0, fetches)
    }

    @Test
    fun oneTimeRemoteRedeemBlocksSecondDeviceAndRevalidates() = runBlocking {
        val claimedBy = mutableMapOf<String, String>()
        val remote = object : UnlockRemote {
            override fun redeem(code: String, deviceId: String): RemoteRedeemOutcome {
                val fingerprint = UnlockCodes.fingerprint(code)
                if (fingerprint != codeFingerprint) return RemoteRedeemOutcome.WrongCode
                val owner = claimedBy[fingerprint]
                return when {
                    owner == null -> {
                        claimedBy[fingerprint] = deviceId
                        RemoteRedeemOutcome.Unlocked
                    }
                    owner == deviceId -> RemoteRedeemOutcome.Unlocked
                    else -> RemoteRedeemOutcome.AlreadyUsed
                }
            }

            override fun verify(fingerprint: String, deviceId: String): RemoteVerifyOutcome =
                if (claimedBy[fingerprint] == deviceId) RemoteVerifyOutcome.Valid else RemoteVerifyOutcome.Revoked
        }

        val state1 = MutableStateFlow(false)
        val store1 = FakeStore(deviceId = "device-1")
        val engine1 = FeatureLockEngine(store1, fetchList = { null }, remote = remote, now = { 1_000_000_000L }, state = state1)
        assertEquals(UnlockResult.Unlocked, engine1.tryUnlock(code))
        assertTrue(state1.value)

        val state2 = MutableStateFlow(false)
        val store2 = FakeStore(deviceId = "device-2")
        val engine2 = FeatureLockEngine(store2, fetchList = { null }, remote = remote, now = { 1_000_000_000L }, state = state2)
        assertEquals(UnlockResult.AlreadyUsed, engine2.tryUnlock(code))
        assertFalse(state2.value)
        assertNull(store2.fingerprint)

        // Revoking the claim locks device 1 on revalidation.
        claimedBy.clear()
        store1.checkedAtMs = 0L
        engine1.revalidateIfDue()
        assertFalse(state1.value)
        assertNull(store1.fingerprint)
    }

    @Test
    fun remoteFallbackUsesStaticListWhenServerNotConfigured() = runBlocking {
        val fallbackRemote = object : UnlockRemote {
            override fun redeem(code: String, deviceId: String) = RemoteRedeemOutcome.Fallback
            override fun verify(fingerprint: String, deviceId: String) = RemoteVerifyOutcome.Fallback
        }
        val state = MutableStateFlow(false)
        val store = FakeStore()
        val engine = FeatureLockEngine(store, fetchList = { list(codeFingerprint) }, remote = fallbackRemote, now = { 1_000_000_000L }, state = state)
        assertEquals(UnlockResult.Unlocked, engine.tryUnlock(code))
        assertTrue(state.value)
    }

    @Test
    fun staticFallbackNeverRevokesActiveOnceCodeAndRejectsRedeemingOnceCode() = runBlocking {
        val fallbackRemote = object : UnlockRemote {
            override fun redeem(code: String, deviceId: String) = RemoteRedeemOutcome.Fallback
            override fun verify(fingerprint: String, deviceId: String) = RemoteVerifyOutcome.Fallback
        }
        val onceList = list("$codeFingerprint once")

        // Cannot redeem a 1-time code without the backend.
        val redeemState = MutableStateFlow(false)
        val redeemEngine = FeatureLockEngine(FakeStore(), fetchList = { onceList }, remote = fallbackRemote, now = { 1_000_000_000L }, state = redeemState)
        assertEquals(UnlockResult.NoConnection, redeemEngine.tryUnlock(code))
        assertFalse(redeemState.value)

        // Already-unlocked 1-time code stays unlocked during static fallback while still listed.
        val verifyStore = FakeStore(fingerprint = codeFingerprint, checkedAtMs = 0L)
        val verifyState = MutableStateFlow(true)
        val verifyEngine = FeatureLockEngine(verifyStore, fetchList = { onceList }, remote = fallbackRemote, now = { 1_000_000_000L }, state = verifyState)
        verifyEngine.revalidateIfDue()
        assertTrue(verifyState.value)
        assertEquals(codeFingerprint, verifyStore.fingerprint)
    }

    @Test
    fun reusableCodeStillWorksWhenBackendIsUnavailable() = runBlocking {
        val downRemote = object : UnlockRemote {
            override fun redeem(code: String, deviceId: String) = RemoteRedeemOutcome.Unavailable
            override fun verify(fingerprint: String, deviceId: String) = RemoteVerifyOutcome.Unavailable
        }
        val state = MutableStateFlow(false)
        val engine = FeatureLockEngine(FakeStore(), fetchList = { list(codeFingerprint) }, remote = downRemote, now = { 1_000_000_000L }, state = state)
        assertEquals(UnlockResult.Unlocked, engine.tryUnlock(code))
        assertTrue(state.value)
    }
}
