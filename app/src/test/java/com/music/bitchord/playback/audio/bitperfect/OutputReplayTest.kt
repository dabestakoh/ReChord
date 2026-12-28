package com.music.bitchord.playback.audio.bitperfect

import androidx.media3.common.util.UnstableApi
import com.music.bitchord.data.settings.BitPerfectMode
import com.music.bitchord.playback.audio.bitperfect.BitPerfectDriver.ANDROID_MIXER
import com.music.bitchord.playback.audio.bitperfect.BitPerfectDriver.DIRECT_PCM
import com.music.bitchord.playback.audio.bitperfect.BitPerfectDriver.USB_DIRECT
import com.music.bitchord.playback.audio.bitperfect.route.RouteMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What real DACs did, in the order and at the times their logs show, replayed through the real
 * sink, supervisor, planner and memory. The first section guards healthy DACs: none of the fixes
 * for the faults below may add a claim, a wait or a retry to a DAC that works.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class OutputReplayTest {

    private val testedRates = listOf(44_100, 48_000, 96_000, 192_000)

    // ---- Healthy DACs: exactly one claim per format, nothing else --------------------------------

    @Test
    fun aHealthyDacPlaysEveryRateOnDirectUsbWithOneClaimEach() {
        val play = WorldPlayback(OutputWorld(BitPerfectMode.USB_DIRECT))
        play.start(testedRates.first())
        assertTrue(play.offer())
        for (rate in testedRates.drop(1)) {
            play.configure(rate)
            assertFalse("the outgoing track drains first", play.offerNext())
            play.hear()
            assertTrue(play.offerNext())
        }
        assertEquals(testedRates, play.world.opened.map { it.sampleRate })
        play.assertHealthyDirectUsb()
    }

    @Test
    fun aHealthyDacIsNeverClaimedAgainForASeekOrAShortPause() {
        val play = WorldPlayback(OutputWorld(BitPerfectMode.USB_DIRECT))
        play.start()
        assertTrue(play.offer())
        play.router.flush()
        assertTrue(play.offerNext())
        play.router.pause()
        play.world.now += 30_000
        play.tick()
        play.router.play()
        assertTrue(play.offerNext())
        assertEquals(1, play.world.opened.size)
        play.assertHealthyDirectUsb()
    }

    @Test
    fun fiveFastSkipsClaimAHealthyDacOncePerFormat() {
        val play = WorldPlayback(OutputWorld(BitPerfectMode.USB_DIRECT))
        play.start(44_100)
        assertTrue(play.offer())
        for (rate in listOf(48_000, 96_000, 192_000, 44_100, 48_000)) {
            play.world.now += 300
            play.router.flush()
            play.configure(rate)
            play.offerNext()
            play.hear()
            assertTrue(play.offerNext())
        }
        assertEquals(6, play.world.opened.size)
        play.assertHealthyDirectUsb()
    }

    @Test
    fun aHealthyDacPlaysATrackToItsEnd() {
        val play = WorldPlayback(OutputWorld(BitPerfectMode.USB_DIRECT))
        play.start()
        assertTrue(play.offer())
        play.router.playToEndOfStream()
        play.hear()
        assertTrue(play.router.isEnded())
        assertEquals(1, play.world.opened.size)
        play.assertHealthyDirectUsb()
    }

    private fun WorldPlayback.assertHealthyDirectUsb() {
        assertTrue(world.attempts.all { it == USB_DIRECT })
        assertEquals(world.opened.size, world.attempts.size)
        assertTrue(world.recovered.isEmpty())
        assertTrue(normal.samples.isEmpty())
        assertTrue(router.isBitPerfect)
    }

    // ---- Faults that are already answered well -----------------------------------------------------

    /** iFi, NiceHCK 10th Anniversary: a replugged DAC has no USB permission until the listener allows it. */
    @Test
    fun aRepluggedDacPlaysOnAndroidUntilTheListenerAllowsDirectUsb() {
        val world = OutputWorld(BitPerfectMode.USB_DIRECT).apply {
            permission = false
            attachedAtMs = 0L
        }
        val before = WorldPlayback(world)
        before.start()
        assertTrue(before.offer())
        assertEquals(listOf(ANDROID_MIXER), world.attempts)
        assertTrue(before.normal.samples.isEmpty())

        world.permission = true
        world.revision++
        before.router.reset()
        val after = WorldPlayback(world)
        after.start()
        assertTrue(after.offer())
        assertEquals(USB_DIRECT, world.opened.last().driver)
        assertTrue(after.normal.samples.isEmpty())
    }

    /** A stream that waited 2.5 minutes for data: no fault, and it plays when the data comes. */
    @Test
    fun aLongWaitForDataIsNoFault() {
        val play = WorldPlayback(OutputWorld(BitPerfectMode.USB_DIRECT))
        play.start()
        assertTrue(play.offer())
        play.hear()
        repeat(150) {
            play.world.now += 1_000
            play.tick()
        }
        assertTrue(play.offerNext())
        assertEquals(1, play.world.opened.size)
        play.assertHealthyDirectUsb()
    }

    // ---- Android answers with its mixer although it offers Direct PCM ------------------------------

    private fun androidDac(answers: Map<Int, Int>) = OutputWorld(BitPerfectMode.USB_ANDROID).apply {
        now = 60_000L
        mixerOffered = false
        mixerAnswers += answers
    }

    /** YD Small (+2548s), TC30 Pro (+3268s): the mixer four times in the first half second, exact later. */
    @Test
    fun aMixerAnswerJustAfterAReleaseIsAskedAgainUntilItIsExact() {
        val world = androidDac(mapOf(48_000 to 4)).apply { noteNormalOutputStopped() }
        val play = WorldPlayback(world)
        play.start()
        assertFalse(play.offer())
        play.pump(times = 20, step = 100)
        assertTrue(play.offer())

        assertTrue(play.router.isBitPerfect)
        assertEquals(DIRECT_PCM, world.opened.single().driver)
        assertEquals(5, world.attempts.size)
        assertTrue(play.normal.samples.isEmpty())
    }

    /** NiceHCK 10th Anniversary (+2137s): 96 to 48 kHz, with no plug and no Direct USB release nearby. */
    @Test
    fun aMixerAnswerOnAPlainRateChangeIsAskedAgain() {
        val world = androidDac(mapOf(48_000 to 1))
        val play = WorldPlayback(world)
        play.start(96_000)
        assertTrue(play.offer())
        world.now += 60_000
        play.configure(48_000)
        play.offerNext()
        play.hear()
        play.offerNext()
        play.pump(times = 3, step = 100)
        assertTrue(play.offerNext())

        assertTrue(play.router.isBitPerfect)
        assertEquals(listOf(96_000, 48_000), world.opened.map { it.sampleRate })
        assertTrue(play.normal.samples.isEmpty())
    }

    @Test
    fun aMixerAnswerThatNeverChangesCostsAtMostOneShortWaitPerRateAndConnection() {
        val world = androidDac(mapOf(48_000 to Int.MAX_VALUE)).apply { noteNormalOutputStopped() }
        val first = WorldPlayback(world)
        first.start()
        assertFalse(first.offer())
        val began = world.now
        while (!first.offer()) {
            world.now += 50
            first.tick()
            assertTrue("normal output takes over within 1.6 s", world.now - began <= 1_600)
        }
        assertFalse(first.router.isBitPerfect)
        assertEquals(first.allSamples, first.normal.samples)

        first.router.reset()
        val second = WorldPlayback(world)
        second.start()
        assertTrue("the next track of this rate does not wait again", second.offer())

        // Another connection may answer differently.
        world.arrival.onDetached(7)
        second.router.reset()
        world.now += 40_000
        world.noteNormalOutputStopped()
        val replugged = WorldPlayback(world)
        replugged.start()
        assertFalse(replugged.offer())
    }

    /** iFi, 44.1 kHz: Android lists the DAC's rates without it, so its mixer always resamples. */
    @Test
    fun aRateAndroidDoesNotListIsNotWaitedFor() {
        val world = androidDac(mapOf(44_100 to Int.MAX_VALUE)).apply {
            ratesListed = setOf(48_000, 96_000)
            noteNormalOutputStopped()
        }
        val play = WorldPlayback(world)
        play.start(44_100)
        assertTrue(play.offer())
        assertEquals(play.allSamples, play.normal.samples)
    }

    /** Long after any release a mixer answer is final, as it always was. */
    @Test
    fun aMixerAnswerWithNothingReleasedNearbyIsNotWaitedFor() {
        val play = WorldPlayback(androidDac(mapOf(48_000 to Int.MAX_VALUE)))
        play.start()
        assertTrue(play.offer())
        assertEquals(play.allSamples, play.normal.samples)
    }

    // ---- Issue 158: the same answer on a phone's own DAC (ReChord 1.32.6, Android 15) --------------

    private fun internalDac(answers: Map<Int, Int> = emptyMap()) =
        OutputWorld(BitPerfectMode.USB_ANDROID, sdk = 35).apply {
            wired = true
            now = 60_000L
            // What the phone lists is its mixer's limit; 96 and 192 kHz opened exactly all the same.
            ratesListed = setOf(48_000)
            mixerAnswers += answers
        }

    /** +4094s to +4104s and +4163s to +4167s: a change of format gets the mixer at every depth. */
    @Test
    fun anInternalDacStaysBitPerfectWhenTheFormatChanges() {
        // More answers than the three depths of the ladder, so only waiting gets past them.
        val world = internalDac(mapOf(44_100 to 4))
        val play = WorldPlayback(world)
        play.start(192_000)
        assertTrue(play.offer())
        world.now += 10_000
        play.configure(44_100)
        play.offerNext()
        play.hear()
        play.offerNext()
        play.pump(times = 20, step = 100)
        assertTrue(play.offerNext())

        assertTrue(play.router.isBitPerfect)
        assertEquals(listOf(192_000, 44_100), world.opened.map { it.sampleRate })
        assertTrue(play.normal.samples.isEmpty())
    }

    /** +5s of a fresh process, with nothing of ours released before it. */
    @Test
    fun theFirstOpenOnAnInternalDacIsAskedAgainToo() {
        val play = WorldPlayback(internalDac(mapOf(96_000 to 1)))
        play.start(96_000)
        assertFalse(play.offer())
        play.pump(times = 2, step = 100)
        assertTrue(play.offer())
        assertTrue(play.router.isBitPerfect)
        assertTrue(play.normal.samples.isEmpty())
    }

    @Test
    fun anInternalDacThatKeepsAnsweringWithItsMixerCostsOneShortWaitUntilItIsForgotten() {
        val world = internalDac(mapOf(96_000 to Int.MAX_VALUE))
        val first = WorldPlayback(world)
        first.start(96_000)
        assertFalse(first.offer())
        val began = world.now
        while (!first.offer()) {
            world.now += 50
            first.tick()
            assertTrue("normal output takes over within 1.6 s", world.now - began <= 1_600)
        }
        assertFalse(first.router.isBitPerfect)
        assertEquals(first.allSamples, first.normal.samples)

        first.router.reset()
        world.noteNormalOutputStopped()
        val second = WorldPlayback(world)
        second.start(96_000)
        assertTrue("the next track of this rate does not wait again", second.offer())
        assertFalse(second.router.isBitPerfect)

        // It still gets one try per track, so it comes back by itself.
        second.router.reset()
        world.mixerAnswers.clear()
        val recovered = WorldPlayback(world)
        recovered.start(96_000)
        assertTrue(recovered.offer())
        assertTrue(recovered.router.isBitPerfect)

        // That exact open also ended the memory: a new mixer answer is waited for.
        recovered.router.reset()
        world.mixerAnswers[96_000] = Int.MAX_VALUE
        world.noteNormalOutputStopped()
        val again = WorldPlayback(world)
        again.start(96_000)
        assertFalse(again.offer())
    }

    // ---- RC-PJSPZ5: a player whose own DAC never plays 44.1 kHz exactly (ReChord 1.32.7, Android 14) ---

    /** Each question takes half a second there, so asking them all again put 3 to 6 s before every track. */
    private fun neverExactAt44() = internalDac(mapOf(44_100 to Int.MAX_VALUE)).apply {
        convert = true
        openCostMs = 450L
    }

    private fun OutputWorld.playTrack(rate: Int = 44_100): Long {
        val play = WorldPlayback(this)
        val began = now
        play.start(rate)
        while (!play.offer()) {
            now += 10
            play.tick()
            assertTrue("never starts", now - began < 10_000)
        }
        assertTrue(play.router.isBitPerfect)
        val waited = now - began
        play.router.reset()
        return waited
    }

    @Test
    fun theOutputThatWorkedIsUsedAtOnceForTheNextTracks() {
        val world = neverExactAt44()
        assertTrue("the repeats keep to their limit", world.playTrack() < 4_500)
        repeat(3) {
            val before = world.attempts.size
            assertTrue(world.playTrack() < 1_000)
            assertEquals("one question", 1, world.attempts.size - before)
        }
        assertEquals(List(4) { 88_200 }, world.opened.map { it.sampleRate })
    }

    @Test
    fun theExactOutputIsAskedForAgainLaterWithoutRepeatsAndIsUsedOnceItOpens() {
        val world = neverExactAt44()
        world.playTrack()
        world.now += RouteMemory.STALL_RETRY_MS
        val before = world.attempts.size
        world.playTrack()
        assertEquals("three depths once each, then the one that works", 4, world.attempts.size - before)

        world.now += RouteMemory.STALL_RETRY_MS
        val held = world.attempts.size
        world.playTrack()
        assertEquals("a second refusal is believed for longer", 1, world.attempts.size - held)

        world.mixerAnswers.clear()
        world.now += RouteMemory.SETTLED_LONG_MS
        world.playTrack()
        assertEquals(44_100, world.opened.last().sampleRate)
    }

    @Test
    fun aHealthyInternalDacOpensEveryRateOnTheFirstTry() {
        val play = WorldPlayback(internalDac())
        play.start(testedRates.first())
        assertTrue(play.offer())
        for (rate in testedRates.drop(1)) {
            play.configure(rate)
            assertFalse("the outgoing track drains first", play.offerNext())
            play.hear()
            assertTrue(play.offerNext())
        }
        assertEquals(testedRates, play.world.opened.map { it.sampleRate })
        assertEquals(testedRates.size, play.world.attempts.size)
        assertTrue(play.normal.samples.isEmpty())
    }

    // ---- A DAC that drops off USB and comes back ----------------------------------------------------

    private fun playingDirect() = WorldPlayback(OutputWorld(BitPerfectMode.USB_DIRECT)).apply {
        start()
        assertTrue(offer())
        world.opened.last().advance(2)
        tick()
    }

    private fun WorldPlayback.assertSilentOnPhone() = assertTrue(normal.samples.isEmpty())

    /** iFi, a loose cable: away for two seconds, and playback goes on where it was. */
    @Test
    fun aDacBackWithinThreeSecondsPlaysOnFromTheLastFrameHeard() {
        val play = playingDirect()
        play.world.dropDac()
        play.tick()
        assertTrue(play.world.opened.first().released)
        play.pump(times = 20, step = 100)
        assertTrue("waiting is not pausing", play.router.isBitPerfect)

        play.world.returnDac()
        play.pump(times = 8, step = 100)
        assertEquals(2, play.world.opened.size)
        // Two of the six frames were heard, so four are played again.
        assertEquals(4L, play.world.opened.last().written)
        assertEquals(0, play.world.pauses)
        play.assertSilentOnPhone()
    }

    /** iFi: away for up to 16 seconds. */
    @Test
    fun aDacThatStaysAwayPausesOnceAndNothingReachesThePhoneSpeaker() {
        val play = playingDirect()
        play.world.dropDac()
        play.pump(times = 29, step = 100)
        assertEquals(0, play.world.pauses)
        play.pump(times = 5, step = 100)
        assertEquals(1, play.world.pauses)
        play.assertSilentOnPhone()

        // The player's pause arrives; the DAC returns much later and nothing plays by itself.
        play.world.listenerPaused = true
        play.router.pause()
        play.world.returnDac()
        play.pump(times = 100, step = 100)
        assertEquals(1, play.world.opened.size)
        assertEquals(1, play.world.pauses)
        play.assertSilentOnPhone()
    }

    /** A replugged DAC needs the listener's permission again, which rarely takes under three seconds. */
    @Test
    fun aDacBackWithoutPermissionPauses() {
        val play = playingDirect()
        play.world.dropDac()
        play.pump(times = 10, step = 100)
        play.world.permission = false
        play.world.returnDac()
        play.pump(times = 24, step = 100)
        assertEquals(1, play.world.pauses)
        assertEquals(1, play.world.opened.size)
        play.assertSilentOnPhone()
    }

    /** TC30 Pro (+3262s): lost while Android still lists it. */
    @Test
    fun aDacLostWhileStillListedIsClaimedAgainAfterItsSettle() {
        val play = playingDirect()
        play.world.dropDac(stillListed = true)
        play.pump(times = 5, step = 100)
        assertEquals("it may still be on its way out", 1, play.world.opened.size)
        play.pump(times = 4, step = 100)
        assertEquals(2, play.world.opened.size)
        assertEquals(0, play.world.pauses)
        play.assertSilentOnPhone()
    }

    /** The old TC30 Pro log: every connection drops again before a frame is heard. */
    @Test
    fun aDacThatKeepsDroppingPausesAfterThreeReturns() {
        val play = WorldPlayback(OutputWorld(BitPerfectMode.USB_DIRECT))
        play.start()
        assertTrue(play.offer())
        repeat(20) {
            if (play.world.opened.last().fault == null) play.world.dropDac()
            play.pump(times = 2, step = 100)
            play.world.returnDac()
            play.pump(times = 7, step = 100)
        }
        assertEquals("the first claim and three returns", 4, play.world.opened.size)
        assertEquals(1, play.world.pauses)
    }

    @Test
    fun aListenerWhoPausedIsNotWaitedFor() {
        val play = playingDirect()
        play.world.listenerPaused = true
        play.router.pause()
        play.world.dropDac()
        play.tick()
        assertFalse(play.world.returning.open)
        assertEquals(1, play.world.opened.size)
        play.assertSilentOnPhone()
    }

    /** A track change while the DAC is away waits like the track before it. */
    @Test
    fun theNextTrackWaitsForTheDacToo() {
        val play = playingDirect()
        play.world.dropDac()
        play.pump(times = 5, step = 100)
        play.router.flush()
        play.configure(96_000)
        play.offerNext()
        play.assertSilentOnPhone()
        play.world.returnDac()
        repeat(8) {
            play.world.now += 100
            play.tick()
        }
        play.offerNext()
        assertEquals(96_000, play.world.opened.last().sampleRate)
        play.assertSilentOnPhone()
    }
}
