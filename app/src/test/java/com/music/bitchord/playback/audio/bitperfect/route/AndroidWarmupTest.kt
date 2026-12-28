package com.music.bitchord.playback.audio.bitperfect.route

import com.music.bitchord.data.settings.BitPerfectMode
import com.music.bitchord.playback.audio.bitperfect.BitPerfectDriver
import com.music.bitchord.playback.audio.bitperfect.BitPerfectOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidWarmupTest {

    private fun waits(
        mode: BitPerfectMode = BitPerfectMode.USB_ANDROID,
        attached: Boolean = true,
        hasOutput: Boolean = false,
        since: Long? = 100L,
    ) = AndroidWarmup.waits(mode, attached, hasOutput, since)

    @Test
    fun waitsInBothUsbModesWhileTheDacIsNewAndTheStreamHasNoOutput() {
        assertTrue(waits(BitPerfectMode.USB_ANDROID))
        assertTrue(waits(BitPerfectMode.USB_DIRECT))
    }

    @Test
    fun anyOutputInThePlanIsPlayedAtOnce() {
        assertFalse(waits(hasOutput = true))
    }

    @Test
    fun theWindowIsShortAndEndsByItself() {
        assertTrue(waits(since = AndroidWarmup.WINDOW_MS - 1))
        assertFalse(waits(since = AndroidWarmup.WINDOW_MS))
        assertFalse(waits(since = 60_000L))
    }

    @Test
    fun neverWaitsWithoutAChangeOrADacOrOutsideTheUsbModes() {
        assertFalse(waits(since = null))
        assertFalse(waits(attached = false))
        assertFalse(waits(BitPerfectMode.OFF))
        assertFalse(waits(BitPerfectMode.DAP_EXCLUSIVE))
        assertFalse(waits(since = -1L))
    }

    @Test
    fun aDacAlreadyThereAtTheFirstLookOpensNoWindow() {
        val arrival = UsbArrival()
        arrival.look(7, 1_000L)
        assertNull(arrival.seenAtMs)
        arrival.look(7, 2_000L)
        assertNull(arrival.seenAtMs)
    }

    @Test
    fun aLaterAttachStampsTheTimeAndAnUnplugOrClearEndsIt() {
        val arrival = UsbArrival()
        arrival.look(null, 0L)
        arrival.look(7, 5_000L)
        assertEquals(5_000L, arrival.seenAtMs)
        // The same device seen again keeps its time.
        arrival.look(7, 9_000L)
        assertEquals(5_000L, arrival.seenAtMs)
        arrival.look(null, 10_000L)
        assertNull(arrival.seenAtMs)
        // A replug starts a new window; a cleared one stays cleared until the next change.
        arrival.look(8, 20_000L)
        assertEquals(20_000L, arrival.seenAtMs)
        arrival.clear()
        assertNull(arrival.seenAtMs)
        arrival.look(8, 21_000L)
        assertNull(arrival.seenAtMs)
    }

    @Test
    fun physicalDetachForgetsDeviceIdSoSameIdReattachOpensNewWindow() {
        val arrival = UsbArrival()
        arrival.look(8, 1_000L)
        assertNull(arrival.seenAtMs)
        arrival.onDetached(8)
        assertNull(arrival.seenAtMs)
        arrival.look(8, 25_000L)
        assertEquals(25_000L, arrival.seenAtMs)
    }

    @Test
    fun theMoreRecentOfReleaseAndAttachCounts() {
        assertEquals(200L, AndroidWarmup.sinceChange(200L, 900L))
        assertEquals(50L, AndroidWarmup.sinceChange(null, 50L))
        assertEquals(70L, AndroidWarmup.sinceChange(70L, null))
        assertNull(AndroidWarmup.sinceChange(null, null))
    }

    @Test
    fun knownUnsupportedSkipsRepeatWarmupWaitUntilDetachOrDeviceChange() {
        assertFalse(AndroidWarmup.waits(BitPerfectMode.USB_ANDROID, usbAttached = true, planHasOutput = false, sinceChangeMs = 100L, knownUnsupported = true))
        val arrival = UsbArrival()
        arrival.look(7, 1_000L)
        assertFalse(arrival.isAndroidUnsupported(7))
        arrival.markAndroidUnsupported(7)
        assertTrue(arrival.isAndroidUnsupported(7))
        assertFalse(arrival.isAndroidUnsupported(8))

        // Clearing when Android offers an exclusive output resets the marker.
        arrival.clearAndroidUnsupported(7)
        assertFalse(arrival.isAndroidUnsupported(7))

        // Physical detach clears the marker so a replug gets a fresh warmup window.
        arrival.markAndroidUnsupported(7)
        arrival.onDetached(7)
        assertFalse(arrival.isAndroidUnsupported(7))

        // Switching to a different USB device also clears the marker.
        arrival.look(9, 2_000L)
        arrival.markAndroidUnsupported(9)
        arrival.look(10, 3_000L)
        assertFalse(arrival.isAndroidUnsupported(9))
        assertFalse(arrival.isAndroidUnsupported(10))
    }

    @Test
    fun theRepeatsAfterAMixerAnswerTakeOneAndAHalfSecondsInAll() {
        val delays = generateSequence(0) { it + 1 }.map(AndroidWarmup::mixerRetryDelayMs).takeWhile { it != null }
        assertEquals(listOf(100L, 200L, 400L, 800L), delays.toList())
    }

    @Test
    fun aMixerAnswerIsRepeatedOnlyNearARelease() {
        assertNull(MixerAnswerRetry(MixerOnlyRates()).next(48_000, sinceChangeMs = null, rateListed = true))
        assertNull(MixerAnswerRetry(MixerOnlyRates()).next(48_000, AndroidWarmup.WINDOW_MS + 1, rateListed = true))
        assertNull(MixerAnswerRetry(MixerOnlyRates()).next(44_100, 100L, rateListed = false))
        assertEquals(100L, MixerAnswerRetry(MixerOnlyRates()).next(48_000, 100L, rateListed = true))
    }

    @Test
    fun usedUpRepeatsAreRememberedPerRateUntilTheDacLeavesOrTheRateOpens() {
        val arrival = UsbArrival()
        val retry = MixerAnswerRetry(arrival.mixerOnly)
        repeat(4) { retry.next(48_000, 0L, rateListed = true) }
        assertNull(retry.next(48_000, 0L, rateListed = true))
        assertTrue(retry.exhausted)
        // The same track at another depth: no wait, and its opening does not forget the rate.
        assertFalse(retry.opened(48_000))
        // Nor when a second depth got the mixer in between.
        assertNull(retry.next(48_000, 0L, rateListed = true))
        assertFalse(retry.opened(48_000))
        retry.reset()
        assertNull(retry.next(48_000, 0L, rateListed = true))
        assertFalse(retry.exhausted)
        assertEquals(100L, retry.next(96_000, 0L, rateListed = true))

        retry.reset()
        arrival.onDetached(7)
        assertEquals(100L, retry.next(48_000, 0L, rateListed = true))
        assertTrue(retry.opened(48_000))
    }

    @Test
    fun slowAnswersUseUpTheSameTimeAsQuickOnes() {
        var now = 0L
        val rates = MixerOnlyRates()
        val retry = MixerAnswerRetry(rates) { now }
        var asked = 0
        while (true) {
            val wait = retry.next(44_100, 0L, rateListed = true) ?: break
            asked++
            now += wait + 450
        }
        assertEquals(3, asked)
        assertTrue(retry.exhausted)
        assertTrue(44_100 in rates)
    }

    @Test
    fun aRateWithAKnownAlternativeIsNotWaitedFor() {
        val rates = MixerOnlyRates()
        val retry = MixerAnswerRetry(rates)
        assertNull(retry.next(44_100, 0L, rateListed = true, hasAlternative = true))
        assertFalse(retry.exhausted)
        assertFalse(44_100 in rates)
    }

    @Test
    fun aStreamWaitsForOneRateAndLeavesTheRestOfItsLadderUnmarked() {
        val rates = MixerOnlyRates()
        val retry = MixerAnswerRetry(rates)
        repeat(5) { retry.next(44_100, 0L, rateListed = true) }
        assertTrue(44_100 in rates)
        assertNull(retry.next(88_200, 0L, rateListed = true))
        assertFalse(retry.exhausted)
        assertFalse(88_200 in rates)
        assertFalse("88.2 kHz opened without a repeat of its own", retry.opened(88_200))
        assertTrue(44_100 in rates)
    }

    @Test
    fun anInternalDacsMixerAnswerIsForgottenAfterAWhile() {
        var now = 1_000L
        val rates = MixerOnlyRates(expiresAfterMs = 5_000L) { now }
        rates.mark(96_000)
        now += 4_999
        assertTrue(96_000 in rates)
        now += 1
        assertFalse(96_000 in rates)
    }

    @Test
    fun onlyAMixerAnswerToDirectPcmMayBeRepeated() {
        fun may(
            driver: BitPerfectDriver = BitPerfectDriver.DIRECT_PCM,
            wired: Boolean = true,
            code: String = BitPerfectOutput.DIRECT_ROUTED_TO_MIXER,
            awaits: Boolean = false,
            usb: Boolean = false,
        ) = MixerAnswerRetry.mayRepeat(driver, wired, code, awaits, usb)

        assertTrue("internal DAC, no USB", may())
        assertTrue("USB DAC", may(wired = false, usb = true))
        assertFalse("USB DAC that left", may(wired = false))
        assertFalse(may(driver = BitPerfectDriver.AAUDIO_EXCLUSIVE))
        assertFalse(may(code = "exclusive_unavailable"))
        assertFalse(may(awaits = true))
    }
}
