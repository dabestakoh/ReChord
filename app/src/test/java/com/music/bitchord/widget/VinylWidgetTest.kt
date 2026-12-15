package com.music.bitchord.widget

import androidx.media3.common.Player
import com.music.bitchord.data.settings.TurntableMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VinylWidgetTest {

    // ---- what the sound is doing ----

    @Test
    fun phaseFollowsTheSoundNotTheButton() {
        assertEquals(PlaybackPhase.PLAYING, playbackPhase(true, true, Player.STATE_READY))
        assertEquals(PlaybackPhase.BUFFERING, playbackPhase(true, false, Player.STATE_BUFFERING))
        assertEquals(PlaybackPhase.STOPPED, playbackPhase(false, false, Player.STATE_BUFFERING))
        assertEquals(PlaybackPhase.STOPPED, playbackPhase(false, false, Player.STATE_READY))
        // A call is holding it: set to play, ready, and silent.
        assertEquals(PlaybackPhase.STOPPED, playbackPhase(true, false, Player.STATE_READY))
        assertEquals(PlaybackPhase.STOPPED, playbackPhase(true, false, Player.STATE_ENDED))
        assertEquals(PlaybackPhase.STOPPED, playbackPhase(true, false, Player.STATE_IDLE))
        // The service closing overrides a player that hasn't noticed yet.
        assertEquals(PlaybackPhase.STOPPED, playbackPhase(false, true, Player.STATE_READY))
    }

    // ---- when it may move ----

    private val fine = MotionSignals(
        reduceAnimation = false, animationsOff = false, lowRam = false,
        powerSave = false, hot = false, charging = false, batteryPercent = 80,
    )

    private fun allowed(signals: MotionSignals, setting: TurntableMotion = TurntableMotion.AUTOMATIC, saving: Boolean = false) =
        WidgetMotionPolicy.allowed(setting, signals, WidgetMotionPolicy.batteryLow(signals, saving))

    @Test
    fun spinsOnlyWhenNothingIsAgainstIt() {
        assertEquals(WidgetMotion.SPIN, allowed(fine))
        assertEquals(WidgetMotion.STILL, allowed(fine, TurntableMotion.OFF))
        assertEquals(WidgetMotion.CHANGES_ONLY, allowed(fine, TurntableMotion.RECORD_CHANGES_ONLY))
        assertEquals(WidgetMotion.STILL, allowed(fine.copy(reduceAnimation = true)))
        assertEquals(WidgetMotion.STILL, allowed(fine.copy(animationsOff = true)))
        assertEquals(WidgetMotion.STILL, allowed(fine.copy(lowRam = true)))
        assertEquals(WidgetMotion.STILL, allowed(fine.copy(powerSave = true)))
        assertEquals(WidgetMotion.STILL, allowed(fine.copy(hot = true)))
    }

    @Test
    fun batterySavingOutranksTheRecordChangesSetting() {
        assertEquals(WidgetMotion.STILL, allowed(fine.copy(powerSave = true), TurntableMotion.RECORD_CHANGES_ONLY))
    }

    @Test
    fun whatCannotBeReadCountsAgainstMoving() {
        assertEquals(WidgetMotion.STILL, allowed(fine.copy(powerSave = null)))
        assertEquals(WidgetMotion.STILL, allowed(fine.copy(hot = null)))
        assertEquals(WidgetMotion.CHANGES_ONLY, allowed(fine.copy(charging = null, batteryPercent = null)))
    }

    @Test
    fun lowBatteryStopsTheSpinAndItTakesMoreToStartAgain() {
        assertEquals(WidgetMotion.SPIN, allowed(fine.copy(batteryPercent = 31)))
        assertEquals(WidgetMotion.CHANGES_ONLY, allowed(fine.copy(batteryPercent = 30)))
        assertEquals(WidgetMotion.CHANGES_ONLY, allowed(fine.copy(batteryPercent = 35), saving = true))
        assertEquals(WidgetMotion.SPIN, allowed(fine.copy(batteryPercent = 36), saving = true))
        assertEquals(WidgetMotion.SPIN, allowed(fine.copy(batteryPercent = 5, charging = true), saving = true))
    }

    // ---- what the deck does ----

    private fun DeckState?.then(
        track: String?,
        phase: PlaybackPhase,
        motion: WidgetMotion = WidgetMotion.SPIN,
    ) = nextDeck(this, track, phase, motion)

    @Test
    fun playPauseAndBuffering() {
        val playing = DeckState("a", PlaybackPhase.STOPPED, DeckVariant.REST).then("a", PlaybackPhase.PLAYING)
        assertEquals(DeckVariant.START, playing.variant)
        // A Like or a queue edit must leave the launcher's layout, and so the spin, alone.
        assertEquals(DeckVariant.START, playing.then("a", PlaybackPhase.PLAYING).variant)
        val waiting = playing.then("a", PlaybackPhase.BUFFERING)
        assertEquals(DeckVariant.LIFT, waiting.variant)
        assertEquals(DeckVariant.LIFT, waiting.then("a", PlaybackPhase.STOPPED).variant)
        assertEquals(DeckVariant.START, waiting.then("a", PlaybackPhase.PLAYING).variant)
    }

    @Test
    fun aNewTrackChangesTheRecordEveryTime() {
        val first = DeckState("a", PlaybackPhase.PLAYING, DeckVariant.TURN).then("b", PlaybackPhase.PLAYING)
        val second = first.then("c", PlaybackPhase.PLAYING)
        val third = second.then("d", PlaybackPhase.PLAYING)
        assertEquals(DeckVariant.CHANGE_TURN_A, first.variant)
        assertNotEquals(first.variant.layout, second.variant.layout)
        assertNotEquals(second.variant.layout, third.variant.layout)
        assertTrue(second.variant.change && third.variant.change)
    }

    @Test
    fun aRecordStillLoadingWaitsWithTheArmClear() {
        val waiting = DeckState("a", PlaybackPhase.PLAYING, DeckVariant.TURN).then("b", PlaybackPhase.BUFFERING)
        assertEquals(DeckVariant.CHANGE_WAIT_A, waiting.variant)
        assertFalse(waiting.variant.spins || waiting.variant.armDown)
        assertEquals(DeckVariant.START, waiting.then("b", PlaybackPhase.PLAYING).variant)
        assertEquals(DeckVariant.CHANGE_WAIT_A, waiting.then("b", PlaybackPhase.STOPPED).variant)
    }

    @Test
    fun nothingIsReplayedWithNothingKnownOrWhilePaused() {
        assertEquals(DeckVariant.TURN, null.then("a", PlaybackPhase.PLAYING).variant)
        assertEquals(DeckVariant.REST, null.then("a", PlaybackPhase.STOPPED).variant)
        assertFalse(DeckState("a", PlaybackPhase.STOPPED, DeckVariant.LIFT).then("b", PlaybackPhase.STOPPED).variant.change)
        assertFalse(DeckState(null, PlaybackPhase.STOPPED, DeckVariant.REST).then("a", PlaybackPhase.PLAYING).variant.change)
    }

    @Test
    fun losingAndRegainingPermissionToSpin() {
        val playing = DeckState("a", PlaybackPhase.PLAYING, DeckVariant.START)
        assertEquals(DeckVariant.REST, playing.then("a", PlaybackPhase.PLAYING, WidgetMotion.STILL).variant)
        val changesOnly = playing.then("a", PlaybackPhase.PLAYING, WidgetMotion.CHANGES_ONLY)
        assertEquals(DeckVariant.REST, changesOnly.variant)
        assertEquals(DeckVariant.TURN, changesOnly.then("a", PlaybackPhase.PLAYING).variant)
        assertEquals(DeckVariant.CHANGE_LAND_A, playing.then("b", PlaybackPhase.PLAYING, WidgetMotion.CHANGES_ONLY).variant)
        assertEquals(DeckVariant.REST, playing.then("b", PlaybackPhase.PLAYING, WidgetMotion.STILL).variant)
    }

    @Test
    fun everyVariantOnlySpinsWithTheArmDownAndSettlesToTheSame() {
        for (variant in DeckVariant.entries) {
            if (variant.spins) assertTrue(variant.armDown)
            assertEquals(variant.spins, variant.settled().spins)
            assertFalse(variant.settled().change)
        }
        for (phase in PlaybackPhase.entries) for (motion in WidgetMotion.entries) for (from in DeckVariant.entries) {
            for (before in PlaybackPhase.entries) for (track in listOf("a", "b", null)) {
                val next = DeckState("a", before, from).then(track, phase, motion)
                if (phase != PlaybackPhase.PLAYING) assertFalse("$from $before -> $phase", next.variant.spins || next.variant.armDown)
                if (motion != WidgetMotion.SPIN) assertFalse("$motion", next.variant.spins)
                if (phase == PlaybackPhase.PLAYING && motion == WidgetMotion.SPIN) assertTrue(next.variant.spins)
            }
        }
    }

    // ---- a tapped row ----

    private fun resolve(ids: List<String>, current: Int, offset: Int, id: String) =
        resolveUpNext(ids.size, current, offset, id) { ids[it] }

    @Test
    fun aTappedRowIsTheTrackItNamedOrNothing() {
        assertEquals(2, resolve(listOf("a", "b", "c"), 0, 2, "c"))
        // Moved earlier and later since it was drawn.
        assertEquals(1, resolve(listOf("a", "c", "b"), 0, 2, "c"))
        assertEquals(3, resolve(listOf("a", "b", "d", "c"), 0, 2, "c"))
        assertNull(resolve(listOf("a", "b", "d"), 0, 2, "c"))
        // Twice in the queue: the row that was tapped, not the first of them.
        assertEquals(3, resolve(listOf("a", "c", "b", "c"), 0, 3, "c"))
        // Only behind the playing track now.
        assertNull(resolve(listOf("c", "a", "b"), 1, 5, "c"))
        assertNull(resolve(emptyList(), 0, 1, "c"))
    }

    // ---- the queue on disk ----

    @Test
    fun theQueueSurvivesBeingSaved() {
        val rows = listOf(
            UpNext(1, "id/1", "She said \"no\" \\ \u2764\uFE0F", "A & B, C"),
            UpNext(2, "file:///x y.flac", "\u5922", ""),
        )
        assertEquals(rows, MediaWidgetSnapshot.decodeUpNext(MediaWidgetSnapshot.encodeUpNext(rows)))
        val many = List(50) { UpNext(it + 1, "$it", "t".repeat(500), "a") }
        val kept = MediaWidgetSnapshot.decodeUpNext(MediaWidgetSnapshot.encodeUpNext(many))
        assertEquals(MediaWidgetSnapshot.MAX_UP_NEXT, kept.size)
        assertEquals(200, kept.first().title.length)
    }

    @Test
    fun anUnreadableQueueIsAnEmptyOne() {
        for (stored in listOf(null, "", "[", "{}", "[1]", "[{\"o\":1}]")) {
            assertTrue("$stored", MediaWidgetSnapshot.decodeUpNext(stored).isEmpty())
        }
    }

    // ---- what fits ----

    @Test
    fun restartingAlwaysChangesTheLayoutOfARecordThatTurns() {
        for (variant in DeckVariant.entries) {
            val again = variant.restarted()
            assertEquals(variant.spins, again.spins)
            assertEquals(variant.spins, again.layout != variant.layout)
        }
    }

    @Test
    fun sizeDecidesTheTier() {
        fun tier(w: Float, h: Float, scale: Float = 1f) = VinylWidgetSpec.of(w, h, scale).tier
        assertEquals(VinylTier.SMALL, tier(110f, 110f))
        assertEquals(VinylTier.SMALL, tier(160f, 180f))
        assertEquals(VinylTier.WIDE, tier(330f, 110f))
        assertEquals(VinylTier.WIDE, tier(330f, 180f))
        assertEquals(VinylTier.TALL, tier(180f, 280f))
        assertEquals(VinylTier.LARGE, tier(330f, 280f))
        // Three buttons don't fit across two narrow cells.
        assertEquals(VinylTier.SMALL, tier(140f, 400f))
        // Large text costs a tier rather than being cut off.
        assertEquals(VinylTier.LARGE, tier(330f, 230f))
        assertEquals(VinylTier.WIDE, tier(330f, 230f, 2f))
    }

    @Test
    fun everythingInATierFits() {
        val slack = 0.01f
        for (scale in listOf(0.85f, 1f, 1.3f, 2f)) for (w in 110..900 step 7) for (h in 110..900 step 7) {
            val spec = VinylWidgetSpec.of(w.toFloat(), h.toFloat(), scale)
            val at = "$w x $h at $scale: $spec"
            val innerW = w - spec.padding * 2 + slack
            val innerH = h - spec.padding * 2 + slack
            val text = VinylWidgetSpec.TITLE * scale + VinylWidgetSpec.BUTTON +
                if (spec.showsArtist) VinylWidgetSpec.ARTIST * scale else 0f
            assertEquals(at, 1.15f, spec.deckWidth / spec.deckHeight, 0.01f)
            when (spec.tier) {
                VinylTier.SMALL -> {
                    assertTrue(at, spec.deckWidth <= innerW)
                    assertTrue(at, spec.deckHeight + VinylWidgetSpec.BUTTON <= innerH)
                }
                VinylTier.WIDE, VinylTier.LARGE -> {
                    assertTrue(at, spec.deckWidth + VinylWidgetSpec.GAP + VinylWidgetSpec.TRANSPORT <= innerW)
                    assertTrue(at, spec.deckRowHeight + slack >= text && spec.deckRowHeight >= spec.deckHeight)
                    val below = if (spec.tier == VinylTier.LARGE) VinylWidgetSpec.BUTTON + 52f * scale else 0f
                    assertTrue(at, spec.deckRowHeight + below <= innerH)
                }
                VinylTier.TALL -> {
                    assertTrue(at, innerW >= VinylWidgetSpec.TRANSPORT && spec.deckWidth <= innerW)
                    assertTrue(at, spec.deckHeight + text + (if (spec.showsQueue) 52f * scale else 0f) <= innerH)
                }
            }
        }
    }
}
