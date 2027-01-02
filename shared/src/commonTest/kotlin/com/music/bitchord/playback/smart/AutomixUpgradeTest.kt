package com.music.bitchord.playback.smart

import com.music.bitchord.data.settings.AutomixStylePreset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutomixUpgradeTest {

    private fun track(id: String, bpm: Double, key: String, level: Float = 0.7f): TrackAnalysis {
        val beatInterval = 60.0 / bpm
        val downbeats = (0 until 60).map { it * 4.0 * beatInterval }
        val levelValues = FloatArray(200) { level }
        return TrackAnalysis(
            status = TrackAnalysis.STATUS_READY,
            trackId = id,
            duration = 200.0,
            bpm = bpm,
            beatInterval = beatInterval,
            beatConfidence = 0.85,
            downbeats = downbeats,
            firstBeat = 0.0,
            key = key,
            keyConfidence = 0.8,
            contentEndTime = 198.0,
            outroStartTime = 175.0,
            mixInTime = 4.0,
            mixOutTime = 185.0,
            levelWindows = listOf(CurveWindow(startTime = 0.0, frameRate = 1.0, values = levelValues)),
        )
    }

    @Test
    fun fadePresetDisablesTimeStretchAndFilters() {
        val out = track("a", bpm = 120.0, key = "C major")
        val inn = track("b", bpm = 122.0, key = "C major")
        val plan = planTransition(
            analysis = out,
            nextAnalysis = inn,
            currentTrack = TransitionTrackInfo("a", 200_000L),
            nextTrack = TransitionTrackInfo("b", 200_000L),
            currentTime = 180.0,
            duration = 200.0,
            mode = CrossfadeMode.SMART,
            advanced = true,
            options = AutomixOptions(preset = AutomixStylePreset.FADE),
        )
        assertEquals(TransitionStyle.EQUAL_POWER, plan.transitionStyle)
        assertEquals(1.0, plan.incomingPlaybackRate)
        assertEquals(1.0, plan.outgoingPlaybackRate)
        assertFalse(plan.bassSwap)
        assertEquals(0.0, plan.filterSweep)
        assertFalse(AutomixStylePreset.FADE.allowsLoopMix)
    }

    @Test
    fun risePresetUsesHpfWash() {
        val out = track("a", bpm = 120.0, key = "C major")
        val inn = track("b", bpm = 120.0, key = "C major")
        val plan = planTransition(
            analysis = out,
            nextAnalysis = inn,
            currentTrack = TransitionTrackInfo("a", 200_000L),
            nextTrack = TransitionTrackInfo("b", 200_000L),
            currentTime = 180.0,
            duration = 200.0,
            mode = CrossfadeMode.SMART,
            advanced = true,
            options = AutomixOptions(preset = AutomixStylePreset.RISE),
        )
        assertEquals(TransitionStyle.DJ_FILTER, plan.transitionStyle)
        assertEquals(FilterTransitionVariant.HPF_WASH, plan.filterVariant)
        assertTrue(plan.filterSweep > 0.0)
        assertFalse(plan.bassSwap)
        assertEquals(0.0, plan.echoSeconds)
    }

    @Test
    fun clubBlendUses16BarPhraseAndSmoothUses8BarPhrase() {
        val out = track("a", bpm = 120.0, key = "C major")
        val inn = track("b", bpm = 120.0, key = "C major")
        val club = planTransition(
            analysis = out,
            nextAnalysis = inn,
            currentTrack = TransitionTrackInfo("a", 200_000L),
            nextTrack = TransitionTrackInfo("b", 200_000L),
            currentTime = 140.0,
            duration = 200.0,
            mode = CrossfadeMode.SMART,
            advanced = true,
            options = AutomixOptions(preset = AutomixStylePreset.CLUB_BLEND),
        )
        assertTrue(club.reason.contains("phrase-16-bar"), "Expected 16-bar phrase plan, got ${club.reason}")
        assertTrue(club.bassSwap)
        assertTrue(club.bassSwapFraction in 0.42..0.58)

        val smooth = planTransition(
            analysis = out,
            nextAnalysis = inn,
            currentTrack = TransitionTrackInfo("a", 200_000L),
            nextTrack = TransitionTrackInfo("b", 200_000L),
            currentTime = 140.0,
            duration = 200.0,
            mode = CrossfadeMode.SMART,
            advanced = true,
            options = AutomixOptions(preset = AutomixStylePreset.SMOOTH),
        )
        assertTrue(smooth.reason.contains("phrase-8-bar"), "Expected 8-bar phrase plan, got ${smooth.reason}")
        assertTrue(smooth.bassSwapFraction in 0.45..0.60)
    }

    @Test
    fun tempoFarVocalPairsAvoidPlainFadeAndUnmixableEchoesCleanly() {
        val cleanMask = List(200) { 0.0 }
        val energy = List(200) { EnergySample(it.toDouble(), 0.5) }
        val out = track("a", bpm = 128.0, key = "C major").copy(
            vocalProbability = 0.85,
            energyCurve = energy,
            vocalActivityMask = cleanMask,
        )
        // Tempo-far + key-clashing + high vocalProbability, but clean outro/intro window -> Echo-Out instead of plain fade.
        val inn = track("b", bpm = 92.0, key = "F♯ major").copy(
            vocalProbability = 0.85,
            energyCurve = energy,
            vocalActivityMask = cleanMask,
        )
        val autoPlan = planTransition(
            analysis = out,
            nextAnalysis = inn,
            currentTrack = TransitionTrackInfo("a", 200_000L),
            nextTrack = TransitionTrackInfo("b", 200_000L),
            currentTime = 170.0,
            duration = 200.0,
            mode = CrossfadeMode.SMART,
            advanced = true,
            options = AutomixOptions(preset = AutomixStylePreset.AUTO),
        )
        assertEquals(TransitionStyle.DJ_FILTER, autoPlan.transitionStyle)
        assertEquals(FilterTransitionVariant.ECHO_RIDE, autoPlan.filterVariant)
        assertTrue(autoPlan.echoSeconds in 0.28..0.48, "Expected incoming-pocketed echo, got ${autoPlan.echoSeconds}")

        // FADE preset still forces plain EQUAL_POWER with zero echo.
        val fadePlan = planTransition(
            analysis = out,
            nextAnalysis = inn,
            currentTrack = TransitionTrackInfo("a", 200_000L),
            nextTrack = TransitionTrackInfo("b", 200_000L),
            currentTime = 170.0,
            duration = 200.0,
            mode = CrossfadeMode.SMART,
            advanced = true,
            options = AutomixOptions(preset = AutomixStylePreset.FADE),
        )
        assertEquals(TransitionStyle.EQUAL_POWER, fadePlan.transitionStyle)
        assertEquals(0.0, fadePlan.echoSeconds)
    }

    @Test
    fun autoModeRotatesFilterVariantAwayFromRecentVariant() {
        val energy = List(200) { EnergySample(it.toDouble(), 0.5) }
        val kicks = List(200) { EnergySample(it.toDouble(), 1.0) }
        val out = track("a", bpm = 128.0, key = "C major").copy(energyCurve = energy, lowEnergyCurve = kicks)
        val inn = track("b", bpm = 94.0, key = "C major").copy(energyCurve = energy, lowEnergyCurve = kicks)
        val first = planTransition(
            analysis = out,
            nextAnalysis = inn,
            currentTrack = TransitionTrackInfo("a", 200_000L),
            nextTrack = TransitionTrackInfo("b", 200_000L),
            currentTime = 170.0,
            duration = 200.0,
            mode = CrossfadeMode.SMART,
            advanced = true,
            recentVariant = null,
        )
        val second = planTransition(
            analysis = out,
            nextAnalysis = inn,
            currentTrack = TransitionTrackInfo("a", 200_000L),
            nextTrack = TransitionTrackInfo("b", 200_000L),
            currentTime = 170.0,
            duration = 200.0,
            mode = CrossfadeMode.SMART,
            advanced = true,
            recentVariant = first.filterVariant,
        )
        assertEquals(TransitionStyle.DJ_FILTER, first.transitionStyle)
        assertEquals(TransitionStyle.DJ_FILTER, second.transitionStyle)
        assertTrue(first.filterVariant != second.filterVariant, "Expected variety rotation away from ${first.filterVariant}")
    }

    @Test
    fun albumSequentialPreservesGaplessWhileShuffledMixes() {
        val out = track("a", bpm = 120.0, key = "C major")
        val inn = track("b", bpm = 120.0, key = "C major")
        val t1 = TransitionTrackInfo("a", 200_000L, title = "Track 1", artist = "Artist", album = "Concept LP")
        val t2 = TransitionTrackInfo("b", 200_000L, title = "Track 2", artist = "Artist", album = "Concept LP")

        val sequential = planTransition(
            analysis = out,
            nextAnalysis = inn,
            currentTrack = t1,
            nextTrack = t2,
            currentTime = 190.0,
            duration = 200.0,
            mode = CrossfadeMode.SMART,
            albumSequential = true,
            advanced = true,
        )
        assertEquals(TransitionStyle.GAPLESS, sequential.transitionStyle)

        val shuffled = planTransition(
            analysis = out,
            nextAnalysis = inn,
            currentTrack = t1,
            nextTrack = t2,
            currentTime = 170.0,
            duration = 200.0,
            mode = CrossfadeMode.SMART,
            albumSequential = false,
            advanced = true,
        )
        assertTrue(shuffled.transitionStyle != TransitionStyle.GAPLESS)
    }

    @Test
    fun loudnessMatchAttenuatesOnlyLouderSideWithinSixDb() {
        val loudOut = track("a", bpm = 120.0, key = "C major", level = 0.9f)
        val quietIn = track("b", bpm = 120.0, key = "C major", level = 0.6f)
        val (outDb, inDb) = computeTransitionLoudnessMatchDb(
            outgoing = loudOut,
            incoming = quietIn,
            transitionStart = 175.0,
            transitionEnd = 185.0,
            incomingCueTime = 4.0,
        )
        assertTrue(outDb in -6.0..-0.5, "Expected outgoing attenuation in [-6, -0.5], got $outDb")
        assertEquals(0.0, inDb)

        // Missing loudness evidence returns neutral 0/0.
        val empty = TrackAnalysis(status = TrackAnalysis.STATUS_READY, trackId = "c", bpm = 120.0)
        assertEquals(0.0 to 0.0, computeTransitionLoudnessMatchDb(empty, quietIn, 10.0, 20.0, 0.0))
    }

    @Test
    fun harmonicCompatibilityScoreOrdersKeysCorrectly() {
        assertEquals(1.0, harmonicCompatibilityScore("C major", "C major"))
        assertEquals(0.85, harmonicCompatibilityScore("C major", "G major"))
        assertEquals(0.1, harmonicCompatibilityScore("C major", "F♯ major"))
        assertEquals(0.5, harmonicCompatibilityScore("", "C major"))
    }

    @Test
    fun smartQueueOrdererFlowsByBpmAndKeyAndPreservesUnanalyzed() {
        val anchor = track("0", bpm = 120.0, key = "C major")
        val far = SmartQueueOrderer.Entry("far", track("1", bpm = 92.0, key = "F♯ major"))
        val close = SmartQueueOrderer.Entry("close", track("2", bpm = 121.0, key = "G major"))
        val unanalyzed = SmartQueueOrderer.Entry("raw", null)

        val ordered = SmartQueueOrderer.order(anchor, listOf(far, unanalyzed, close))
        assertEquals(listOf("close", "far", "raw"), ordered)
    }
}
