@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.music.bitchord.playback.crossfade

import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.DEFAULT_SMART_FALLBACK_SECONDS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.IDLE_STEP_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOCAL_ANALYSIS_SETTLE_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOOP_ARM_LEAD_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.MEASURED_ENOUGH_TO_ENTER_ON
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.MIX_PREFETCH_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.PAUSED_MARKER_STEP_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.TAG


import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.music.bitchord.data.AppDiagnostics
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.AutomixLiveStatus
import com.music.bitchord.data.settings.AutomixPerformanceMode
import com.music.bitchord.data.settings.AutomixStylePreset
import com.music.bitchord.data.settings.resolveFadeLiveStatus
import com.music.bitchord.data.settings.resolveLoopLiveStatus
import com.music.bitchord.data.settings.MixBlend
import com.music.bitchord.data.settings.MixDeck
import com.music.bitchord.data.settings.MixTransitionView
import com.music.bitchord.playback.audio.bitperfect.BitPerfectOutput
import com.music.bitchord.data.settings.SmartAnalysis
import com.music.bitchord.data.settings.TrackAnalysisState
import com.music.bitchord.data.settings.TransitionWindow
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.model.QueueEntryIdentity
import com.music.bitchord.playback.loopmix.LoopMixPort
import com.music.bitchord.playback.loopmix.LoopMixRenderer
import com.music.bitchord.playback.loopmix.LoopMixSession
import com.music.bitchord.playback.loopmix.LoopRegion
import com.music.bitchord.playback.output.BackgroundFocusGate
import com.music.bitchord.playback.smart.AutomixOptions
import com.music.bitchord.playback.smart.CrossfadeMode
import com.music.bitchord.playback.smart.LoopMix
import com.music.bitchord.playback.smart.FILTER_ECHO_AT
import com.music.bitchord.playback.smart.FilterTransitionVariant
import com.music.bitchord.playback.smart.MixWaveform
import com.music.bitchord.playback.smart.TrackAnalysis
import com.music.bitchord.playback.smart.TransitionPlan
import com.music.bitchord.playback.smart.TransitionStyle
import com.music.bitchord.playback.smart.TransitionTrackInfo
import com.music.bitchord.playback.smart.echoTailSeconds
import com.music.bitchord.playback.smart.harmonicCompatibilityScore
import com.music.bitchord.playback.smart.planTransition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import java.util.Locale
import com.music.bitchord.playback.SleepTimer
import com.music.bitchord.playback.isVideoOrigin
import com.music.bitchord.playback.queueEntryId
import com.music.bitchord.playback.resolve.DirectSourceGate


/**
 * Arms a crossfade as the playing track runs out, and holds the track's
 * end for it ahead of that — see [holdAhead]. Whatever path through
 * [planAutoTransition] decides no transition is coming lets go of the
 * hold, which is free.
 */
internal fun CrossfadeController.considerAutoTransition() {
    val player = active()
    // Paused or buffering: the transition is no nearer, and a hold already
    // in place is still exactly as right as it was. The seek bar's marker
    // is the exception — see [refreshMarkerWhilePaused].
    if (!player.isPlaying) {
        refreshMarkerWhilePaused(player)
        return
    }
    holdWanted = false
    planAutoTransition(player)
    if (!holdWanted && phase == CrossfadeController.Phase.IDLE) releaseHold()
}

/**
 * Puts the Automix window on the seek bar for a track that is not playing.
 *
 * The marker comes out of the same plan that arms a transition, and that
 * plan only ran while playing — so a paused track never got one: a song
 * restored paused when the app opens, or paused before its first tick
 * planned, showed a bare bar with both tracks analysed. This plans for the
 * marker alone, at most once a [PAUSED_MARKER_STEP_MS]; nothing is armed
 * or held, and anything that would clear the marker while
 * playing is left for the playing path to decide.
 */
internal fun CrossfadeController.refreshMarkerWhilePaused(player: ExoPlayer) {
    if (!AppSettings.smartFadeEnabled.value) return
    val now = SystemClock.elapsedRealtime()
    // The mix popup reads the same plan, and someone looking at it is
    // waiting on the next answer rather than glancing at a marker.
    val step = if (AppSettings.mixViewOpen.value) IDLE_STEP_MS else PAUSED_MARKER_STEP_MS
    if (now - pausedMarkerAt < step) return
    pausedMarkerAt = now
    if (versionSwapActive() || ListenTogether.state.value.inParty) return
    if (!player.hasNextMediaItem() || player.repeatMode == Player.REPEAT_MODE_ONE) return
    // A queue restored paused is not prepared yet, so the player has no
    // duration until play: the runtime the item was queued with stands in,
    // then the analysed one.
    val item = player.currentMediaItem ?: return
    val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
        ?: queuedDurationMs(item).takeIf { it > 0L }
        ?: (analysisFor(item).duration * 1000).roundToLong().takeIf { it > 0L }
        ?: return
    considerSmartTransition(duration, markerOnly = true)
}


/**
 * Where the next transition out of a track starts, in media ms, as the
 * last idle tick planned it — or null when that track has no crossfade or
 * Automix transition coming and simply runs to its end.
 *
 * Read by [DirectSourceGate]'s window, which opens the next track's
 * resolve a fixed time before the blend rather than before the file end.
 */
internal fun CrossfadeController.plannedTransitionForImpl(mediaId: String): Long? =
    plannedTransition?.takeIf { it.first == mediaId }?.second


internal fun CrossfadeController.planAutoTransition(player: ExoPlayer) {
    plannedTransition = null
    // Not while a version swap owns the standby player — see
    // [versionSwapActive]. Nothing to clean up on the way out unlike the
    // party case below: a version swap is a between-tracks affair on the
    // same item, so the transition window and mix flag it would have
    // armed still describe the next track correctly once the swap lets go.
    if (versionSwapActive()) return
    // Not while listening together. A blend starts the next track early, by
    // a length this device decides for itself from its own copy of the
    // audio — so in a party every member would begin the next song at a
    // different moment, and each would then be dragged back by a correcting
    // seek. The transition a party shares is the plain one: whoever reaches
    // the end first publishes the change and everybody moves together. See
    // [PartySync].
    //
    // The analysis behind it stops too, including a pass already running —
    // see [com.music.bitchord.playback.smart.TrackAnalyzer], which reads
    // the party for itself. Nothing here asks for one while this returns,
    // but a request made a tick before the party started would otherwise
    // run to completion: a whole-track decode and two model passes, spent
    // on a transition that cannot happen.
    if (ListenTogether.state.value.inParty) {
        // Left behind by the last pair planned before the party started.
        // The marker describes a transition that is no longer going to
        // happen, and the flag a mix that is no longer running; both would
        // otherwise sit on screen for as long as the party lasts.
        AppSettings.smartTransitionWindow.value = null
        clearSmartMixLiveState()
        return
    }
    // Bit-perfect output carries one stream to the DAC, unchanged. A blend
    // needs two, with gain on both, so the queue plays gapless instead.
    if (BitPerfectOutput.ready.value || BitPerfectOutput.status.value.active) {
        AppSettings.smartTransitionWindow.value = null
        return
    }
    if (blendWouldLoseFocus(player)) {
        AppSettings.smartTransitionWindow.value = null
        return
    }
    // Nothing to transition *into*, so any analysis state left over from the
    // previous pair is stale — the last track of a queue should not still be
    // claiming both songs are measured.
    if (!player.hasNextMediaItem()) {
        AppSettings.smartTransitionWindow.value = null
        return
    }

    val duration = player.duration
    if (duration == C.TIME_UNSET || duration <= 0L) return

    // Repeating one track would crossfade it into itself, so nothing is
    // armed and no window is marked — but the queue behind the loop has not
    // moved, and what sits after it is still the track that plays next the
    // moment repeat-one comes off.
    //
    // Returning here outright is what made turning repeat off look like it
    // lost an analysis. Analysis is only ever asked for on the way to
    // planning a transition, so for as long as the loop ran nothing asked
    // for the following track at all, and the request that finally arrived
    // when repeat came off was the *first* one — a whole-track decode
    // starting from nothing on a song that was by then seconds away, where
    // an unlooped queue would have had it measured minutes earlier. The
    // measurement is the same either way, so it may as well be made during
    // the loop rather than after it.
    if (player.repeatMode == Player.REPEAT_MODE_ONE) {
        if (AppSettings.smartFadeEnabled.value) requestAnalysisAround(player, duration)
        // Stale otherwise: the marker would keep describing the transition
        // planned for this pair before the loop went on, at a point the
        // playhead now runs past on every lap without anything happening.
        AppSettings.smartTransitionWindow.value = null
        return
    }

    // Automix is its own on/off, independent of the manual crossfade
    // length: it decides its own duration from each pair of tracks (beats,
    // tempo, structure), so requiring a nonzero [AppSettings.crossfadeSeconds]
    // first would tie an automatic feature to a manual one it doesn't use.
    if (AppSettings.smartFadeEnabled.value) {
        considerSmartTransition(duration)
        return
    }

    if (configuredFadeMs() <= 0L) return
    // Repeat-all over a one-item queue resolves "next" to the current item:
    // blending it would be the same recording played against itself.
    if (isSelfTransition(player.currentMediaItemIndex, player.nextMediaItemIndex)) return
    val fade = fadeFor(duration)
    if (fade <= 0L) return

    val currentItem = player.currentMediaItem
    currentItem?.mediaId?.let { plannedTransition = it to duration - fade }
    val remaining = duration - player.currentPosition
    if (SleepTimer.shouldStopAfter(currentItem?.mediaId, currentItem?.queueEntryId)) {
        // The sleep timer is due when this track ends. There is no next
        // track to arm a crossfade into, so run the same fade-out this
        // pair would otherwise have used against silence instead — see
        // [beginSleepFadeOut]. No arm-lead margin: nothing is buffering.
        if (remaining > fade) return
        beginSleepFadeOut(fade)
        return
    }
    val nextIdx = player.nextMediaItemIndex
    val pairKey = if (nextIdx in 0 until player.mediaItemCount) {
        player.currentMediaItem?.mediaId?.let { it to player.getMediaItemAt(nextIdx).mediaId }
    } else null
    if (armRetryPair != null && armRetryPair != pairKey) resetArmRetries()
    if (pairKey != null && armRetryPair == pairKey &&
        !canAttemptArm(armRetryCount, SystemClock.elapsedRealtime(), armRetryAfterMs)
    ) return

    holdAhead(player, duration)
    // Arm early: the standby has to open the incoming track and buffer to
    // its cue point, and that work has to be finished by the time the fade
    // is due rather than started then.
    if (remaining > fade + ARM_LEAD_MS) return

    begin(fade, endMs = duration, smart = false)
}

/**
 * Arms a Automix transition once its plan says the playhead is close
 * enough to start arming for it.
 *
 * Reads the plan's timing (where the fade starts and how long it runs),
 * where the incoming track should be cued
 * ([com.music.bitchord.playback.smart.TransitionPlan.incomingCueTime]),
 * and the tempo-stretch to align it with the outgoing track
 * ([com.music.bitchord.playback.smart.TransitionPlan.incomingPlaybackRate])
 * — see [driveLap], which applies both at the handoff — and the style the
 * blend is rendered in
 * ([com.music.bitchord.playback.smart.TransitionPlan.transitionStyle]),
 * which [rideFilters] turns into a filter ride or a bass swap over the same
 * equal-power gain curve.
 */
internal fun CrossfadeController.considerSmartTransition(duration: Long, markerOnly: Boolean = false) {
    val player = active()
    val currentItem = player.currentMediaItem ?: return
    val nextIndex = player.nextMediaItemIndex
    if (nextIndex == C.INDEX_UNSET) return
    // One-item repeat-all: "next" is the song already playing, never a pair.
    if (isSelfTransition(player.currentMediaItemIndex, nextIndex)) return
    val nextItem = player.getMediaItemAt(nextIndex)
    // Even a manual catalogue match is still video-origin. AutoMix's
    // analysis and cueing are deliberately never applied to either side
    // of a transition involving a video row.
    if (currentItem.isVideoOrigin || nextItem.isVideoOrigin) {
        AppSettings.smartTransitionWindow.value = null
        clearSmartMixLiveState()
        return
    }
    val nextDuration = nextItemDurationMs(nextIndex, nextItem)

    // Even for the marker alone: a stored analysis is only loaded off disk
    // by asking for it, and without that a paused track plans blind.
    requestAnalysisAround(player, duration)

    // Only used before analysis lands, or when the evidence is too weak
    // for more than a plain fade (see [TransitionTier.PLAIN_CROSSFADE]):
    // once real analysis is available, [planTransition] sizes the overlap
    // itself from tempo and structure and ignores this entirely. Honours
    // the manual slider if the listener also set one, so the two settings
    // don't fight; falls back to a fixed length when it's at "Off".
    val fallbackSeconds = configuredFadeMs().takeIf { it > 0L }
        ?.div(1000.0)
        ?: DEFAULT_SMART_FALLBACK_SECONDS

    // Resolved once and reused: [analysisFor] was being called five separate
    // times per tick below, and the answer cannot change mid-tick.
    val currentAnalysis = analysisFor(currentItem)
    val nextAnalysis = analysisFor(nextItem)
    val analysisState = AppSettings.smartAnalysis.value
    // The DJ planner is Automix now; there is no separate mode switch.
    val advanced = true

    val albumSequential = isAlbumSequentialPlayback(player, player.currentMediaItemIndex, nextIndex)
    val options = AutomixOptions(
        preset = AppSettings.automixStylePreset.value,
        loudnessMatchEnabled = AppSettings.automixLoudnessMatch.value,
        harmonicAwareEnabled = AppSettings.automixHarmonicAware.value,
    )
    val plan = planTransition(
        analysis = currentAnalysis,
        nextAnalysis = nextAnalysis,
        currentTrack = currentItem.toTransitionInfo(duration),
        nextTrack = nextItem.toTransitionInfo(nextDuration),
        currentTime = player.currentPosition / 1000.0,
        duration = duration / 1000.0,
        fadeSeconds = fallbackSeconds,
        mode = CrossfadeMode.SMART,
        albumSequential = albumSequential,
        advanced = advanced,
        options = options,
        recentVariant = lastFilterVariant,
    )
    // One line per distinct verdict rather than one per 250ms tick, so the
    // log says what the planner decided for this pair without burying it.
    val verdict = "${plan.reason}|${plan.transitionStyle}|fade=${plan.fadeMs}" +
        "|cue=${plan.incomingCueTime}|rate=${plan.incomingPlaybackRate}" +
        "|vocalOverlap=${"%.2f".format(Locale.ROOT, plan.vocalOverlap)}" +
        "|advanced=$advanced|lock=${plan.phaseLock}|variant=${plan.filterVariant}|echo=${plan.echoSeconds}" +
        "|blocked=${plan.blocked}|policy=${plan.policyReasons.joinToString(",")}"
    if (verdict != lastPlanVerdict) {
        lastPlanVerdict = verdict
        Log.d(
            TAG,
            "plan ${currentItem.mediaId}->${nextItem.mediaId}: $verdict " +
                "bpm=${currentAnalysis.bpm}/${nextAnalysis.bpm} " +
                "conf=${currentAnalysis.beatConfidence}/${nextAnalysis.beatConfidence}",
        )
    }

    lastSmartPlan = plan
    lastSmartPlanStartMs = (plan.transitionStart * 1000).roundToLong()
    publishMixPreview(currentItem, nextItem, duration, nextDuration, currentAnalysis, nextAnalysis, analysisState, plan, advanced)

    // The loop mix first: a pair it can do never reaches the blend below.
    val allowLoopMix = options.preset.allowsLoopMix &&
        !(AppSettings.automixPerformanceMode.value == AutomixPerformanceMode.EFFICIENT &&
            currentAnalysis.beatConfidence < 0.7 && nextAnalysis.beatConfidence < 0.7)
    val loop = if (allowLoopMix) {
        loopPlanFor(
            player, currentItem, nextItem, currentAnalysis, nextAnalysis, duration, nextDuration, analysisState,
        )
    } else {
        null
    }
    if (loop != null && nextStreamReady(nextItem)) {
        val loopStartMs = (loop.out.loopStart * 1000).roundToLong()
        AppSettings.smartTransitionWindow.value = TransitionWindow(
            start = (loopStartMs.toFloat() / duration).coerceIn(0f, 1f),
            end = 1f,
        )
        if (markerOnly) return
        plannedTransition = currentItem.mediaId to loopStartMs
        holdAhead(player, duration)
        if (loopStartMs - player.currentPosition > LOOP_ARM_LEAD_MS) return
        beginLoop(player, loop, currentItem, nextItem, duration, nextDuration)
        return
    }

    // Gated on *both* tracks being measured, not on the plan alone. Until
    // then the planner is still sizing the overlap from a fallback that
    // moves as evidence lands, and a marker that slides along the bar while
    // you watch it is worse than none. Cleared during the transition itself
    // by [driveLap], because from that moment these fractions describe a
    // track the session player has already left.
    //
    // Asymmetric on purpose, because the two sides are read for different
    // things and a head-only result covers one of them completely.
    //
    // Where the window *sits* comes almost entirely from the outgoing track:
    // its content end, its outro, its mix-out anchors. A provisional result
    // has none of those — [analyzeHead] drops them deliberately rather than
    // answering confidently about a track it has only seen the opening of —
    // so the plan falls back to a plain end-of-track window, and the marker
    // would sit there and then jump backwards when the whole-track pass
    // lands. That is the sliding marker this guard exists for, so the
    // outgoing side still has to be finished.
    //
    // The incoming side is the opposite case. All the planner asks of it is
    // tempo, confidence and where it is safe to cue in — which are exactly
    // the fields a head pass measures, and it measures them over the same
    // opening window the whole-track pass would. Refining will sharpen those
    // numbers but not move them, so holding the marker back for it hid a
    // window that was already correct. Since the incoming track is now
    // routinely analysed from its opening long before it plays, that was
    // most of the time the marker was missing.
    val markable = !plan.blocked &&
        plan.markerVisible &&
        duration > 0L &&
        analysisState.current == TrackAnalysisState.ANALYSED &&
        analysisState.next in MEASURED_ENOUGH_TO_ENTER_ON &&
        // Last, because it is the only one that can read the cache.
        nextStreamReady(nextItem)
    val markerVerdict = when {
        markable -> "shown"
        plan.blocked -> "hidden: plan blocked (${plan.reason})"
        !plan.markerVisible -> "hidden: plan has no marker (${plan.reason})"
        duration <= 0L -> "hidden: no duration"
        analysisState.current != TrackAnalysisState.ANALYSED -> "hidden: current is ${analysisState.current}"
        analysisState.next !in MEASURED_ENOUGH_TO_ENTER_ON -> "hidden: next is ${analysisState.next}"
        else -> "hidden: next stream not ready"
    }
    if (markerVerdict != lastMarkerVerdict) {
        lastMarkerVerdict = markerVerdict
        Log.d(
            TAG,
            "marker ${currentItem.mediaId} \"${currentItem.mediaMetadata.title}\" -> " +
                "${nextItem.mediaId} \"${nextItem.mediaMetadata.title}\": $markerVerdict",
        )
    }
    val pairKey = currentItem.mediaId to nextItem.mediaId
    if (armRetryPair != null && armRetryPair != pairKey) resetArmRetries()
    val retriesExhausted = armRetryPair == pairKey && armRetryCount >= MAX_ARM_RETRIES
    val plannedStartMs = (plan.transitionStart * 1000).roundToLong()
    val plannedEndMs = (plan.transitionEnd * 1000).roundToLong()
    val fade = plan.fadeMs
    val sleepStop = SleepTimer.shouldStopAfter(currentItem.mediaId, currentItem.queueEntryId)
    val window = if (!plan.blocked && !markerOnly && fade > 0L && !sleepStop) {
        resolveEffectiveSmartWindow(
            currentPosMs = player.currentPosition,
            durationMs = duration,
            plannedStartMs = plannedStartMs,
            plannedEndMs = plannedEndMs,
            plannedFadeMs = fade,
        )
    } else {
        null
    }
    AppSettings.smartTransitionWindow.value = when {
        !markable || retriesExhausted -> null
        !plan.blocked && !markerOnly && fade > 0L && !sleepStop && window == null -> null
        window != null && window.reanchored -> TransitionWindow(
            start = (window.startMs.toFloat() / duration).coerceIn(0f, 1f),
            end = (window.endMs.toFloat() / duration).coerceIn(0f, 1f),
        )
        else -> TransitionWindow(
            start = (plan.transitionStart * 1000.0 / duration).toFloat().coerceIn(0f, 1f),
            end = (plan.transitionEnd * 1000.0 / duration).toFloat().coerceIn(0f, 1f),
        )
    }

    if (plan.blocked || markerOnly) return
    if (fade <= 0L) return

    if (sleepStop) {
        // Automix would start blending into the next track here; the sleep
        // timer means there is no next track, so run the same fade-out
        // against silence instead — see [beginSleepFadeOut].
        plannedTransition = currentItem.mediaId to plannedStartMs
        if (plannedStartMs - player.currentPosition > 0L) return
        beginSleepFadeOut(fade)
        return
    }
    if (window == null) return
    if (window.reanchored) lastSmartPlanStartMs = window.startMs
    plannedTransition = currentItem.mediaId to window.startMs
    val remaining = window.startMs - player.currentPosition
    if (remaining <= MIX_PREFETCH_MS && currentAnalysis.isUsable && nextAnalysis.isUsable) {
        prefetchMixWaves(
            currentItem, nextItem, duration, nextDuration,
            plan.transitionStart, plan.transitionEnd, plan.incomingCueTime,
            plan.incomingPlaybackRate / plan.outgoingPlaybackRate.coerceAtLeast(0.01),
        )
    }
    if (retriesExhausted) return
    val attemptIndex = if (armRetryPair == pairKey) armRetryCount else 0
    if (attemptIndex > 0 && !canAttemptArm(attemptIndex, SystemClock.elapsedRealtime(), armRetryAfterMs)) {
        return
    }

    holdAhead(player, duration)
    // Same arm-ahead margin as the standard path, just measured against
    // the plan's own start rather than a fixed offset from track end —
    // an analyzed mix-out anchor can place that start well before the
    // file actually ends.
    //
    // Plus, when the outgoing track is the one sped up, the beats that
    // ramp takes: it has to be at the incoming tempo by the fade, so it
    // starts that much earlier, from arming.
    val scheme = nextItem.localConfiguration?.uri?.scheme
    val plannedCueMs = (plan.incomingCueTime * 1000).roundToLong().coerceAtLeast(0L)
    val effectiveCueMs = if (window.reanchored) 0L else effectiveArmCueMs(plannedCueMs, scheme, attemptIndex)
    val degraded = window.reanchored || (plannedCueMs > 0L && effectiveCueMs == 0L)
    val beatMs = if (degraded) 0L else (plan.beatSeconds * 1000).roundToLong()
    val outgoingRate = if (degraded) 1.0 else plan.outgoingPlaybackRate
    val incomingRate = if (degraded) 1.0 else plan.incomingPlaybackRate
    val renderStyle = if (degraded) CrossfadeController.Render(style = TransitionStyle.EQUAL_POWER) else renderFor(plan, advanced)
    val rampMs = if (beatMs > 0L) rampStepsFor(outgoingRate) * beatMs else 0L
    val armLeadMs = armLeadMsForScheme(scheme, smart = true, directStream = DirectSourceGate.isActive())
    if (remaining > armLeadMs + rampMs) return

    begin(
        window.fadeMs,
        endMs = window.endMs,
        smart = true,
        cueTimeMs = effectiveCueMs,
        playbackRate = incomingRate,
        outgoingRate = outgoingRate,
        beatMs = beatMs,
        renderStyle = renderStyle,
        plan = if (degraded) null else plan,
        armLeadMs = armLeadMs,
    )
}

internal fun CrossfadeController.renderFor(plan: TransitionPlan, advanced: Boolean) = CrossfadeController.Render(
    style = plan.transitionStyle,
    bassSwap = plan.bassSwap,
    bassSwapFraction = plan.bassSwapFraction,
    filterSweep = plan.filterSweep,
    filterVariant = plan.filterVariant,
    vocalOverlap = plan.vocalOverlap,
    advanced = advanced,
    beats = if (plan.beatSeconds > 0) plan.fadeSeconds / plan.beatSeconds else 0.0,
    lockPhase = plan.phaseLock,
    echoSeconds = plan.echoSeconds,
    outgoingGainDb = plan.outgoingGainDb,
    incomingGainDb = plan.incomingGainDb,
    stylePreset = plan.stylePreset,
)

internal fun CrossfadeController.clearSmartMixLiveState() {
    AppSettings.smartMixInProgress.value = false
    AppSettings.smartMixStatus.value = null
    AppSettings.smartMixProgress.value = 0f
}

internal fun CrossfadeController.publishSmartMixStatus(next: AutomixLiveStatus) {
    if (AppSettings.smartMixStatus.value != next) {
        AppSettings.smartMixStatus.value = next
    }
}

internal fun CrossfadeController.activeHarmonicMatch(out: ExoPlayer, into: ExoPlayer): Boolean {
    val outAnalysis = out.currentMediaItem?.let(analysisFor) ?: return false
    val inAnalysis = into.currentMediaItem?.let(analysisFor) ?: return false
    if (outAnalysis.key.isBlank() || inAnalysis.key.isBlank()) return false
    if (outAnalysis.keyConfidence < 0.25 || inAnalysis.keyConfidence < 0.25) return false
    return harmonicCompatibilityScore(outAnalysis.key, inAnalysis.key) >= 0.65
}

internal fun CrossfadeController.styleBadgeLabel(r: CrossfadeController.Render): String = when (r.stylePreset) {
    AutomixStylePreset.SMOOTH -> "Smooth"
    AutomixStylePreset.RISE -> "Rise"
    AutomixStylePreset.CLUB_BLEND -> "Club Blend"
    AutomixStylePreset.FADE -> "Fade"
    AutomixStylePreset.AUTO -> when (r.style) {
        TransitionStyle.DJ_BLEND -> "Beatmatch"
        TransitionStyle.DJ_FILTER -> "Filter"
        TransitionStyle.EQUAL_POWER -> "Smooth"
        TransitionStyle.GAPLESS -> ""
    }
}

/**
 * Queues the playing track and the one queued after it for analysis.
 *
 * Cheap no-ops once a track is analysed or already in flight; called every
 * tick so a track that finishes caching mid-song is picked up without a
 * separate trigger.
 *
 * Not folded into [considerSmartTransition], because the pair still needs
 * measuring in the one case that never plans a transition at all: a track
 * on repeat-one, which will hand over to this same next track as soon as
 * the loop is switched off.
 */
internal fun CrossfadeController.requestAnalysisAround(player: ExoPlayer, duration: Long) {
    val currentItem = player.currentMediaItem ?: return
    val nextIndex = player.nextMediaItemIndex
    if (nextIndex == C.INDEX_UNSET) return
    val nextItem = player.getMediaItemAt(nextIndex)
    if (currentItem.isVideoOrigin || nextItem.isVideoOrigin) return
    // Give local tracks a short settle window before launching whole-file decode + ONNX
    // inference so rapid skipping through a local library doesn't spin up thermal churn.
    val currentUri = currentItem.localConfiguration?.uri
    if (currentUri != null &&
        com.music.bitchord.playback.smart.LocalAudioSource.isLocal(currentUri) &&
        player.currentPosition in 0L until LOCAL_ANALYSIS_SETTLE_MS &&
        duration > LOCAL_ANALYSIS_SETTLE_MS * 3L
    ) return
    requestAnalysis(currentItem, duration)
    requestAnalysis(nextItem, nextItemDurationMs(nextIndex, nextItem))
}

/**
 * Keeps the stats line describing the pair that is actually playing.
 *
 * Cheap enough to run unconditionally — two concurrent-map lookups and a
 * set membership test — and running it unconditionally is the point: any
 * gating reintroduces the staleness this exists to remove.
 */
internal fun CrossfadeController.publishAnalysisState() {
    val player = active()
    val currentItem = player.currentMediaItem
    val nextIndex = player.nextMediaItemIndex
    val nextItem = if (nextIndex == C.INDEX_UNSET) null else player.getMediaItemAt(nextIndex)
    AppSettings.smartAnalysis.value = SmartAnalysis(
        current = currentItem?.let { stateOf(it, analysisFor(it)) } ?: TrackAnalysisState.WAITING,
        next = nextItem?.let { stateOf(it, analysisFor(it)) } ?: TrackAnalysisState.WAITING,
    )
}

/**
 * Where one track stands, for the stats line. "Analysing" is asked for
 * first because a track can be in flight while a superseded provisional
 * result is already on record, and the work in progress is the more useful
 * thing to say about it.
 */
internal fun CrossfadeController.stateOf(item: MediaItem, analysis: TrackAnalysis): TrackAnalysisState = when {
    // Usable first, and a pass in flight *second*. The other order was
    // right up to the point a head-only result started arriving before the
    // whole-track one: a track measured off its opening reads as analysed,
    // then finishes caching, then has the full pass run over it to replace
    // the provisional numbers — and reported "analysing" again throughout.
    // Going backwards from analysed reads as something having broken, when
    // what is happening is a better answer being computed. Confidence on one
    // such track went 0.39 to 0.94 and its cue moved from 0.1s to 9.5s.
    analysis.isUsable ->
        if (analysisRunningFor(item)) TrackAnalysisState.REFINING else TrackAnalysisState.ANALYSED
    analysisRunningFor(item) -> TrackAnalysisState.ANALYSING
    // A recorded-but-unusable result is the analyzer's way of saying it
    // tried and got nothing, and that it will not try again — it writes a
    // ready-but-empty entry precisely so the track stops being retried. A
    // track nothing has looked at yet has no status at all, which is the
    // only case that is still merely waiting.
    analysis.status == TrackAnalysis.STATUS_READY -> TrackAnalysisState.FAILED
    else -> TrackAnalysisState.WAITING
}

/**
 * The next queue item's own duration.
 *
 * Media3 fills a timeline window's duration in when the item is *prepared*,
 * which for the track after this one happens a few seconds before it starts
 * playing. So for almost the whole of the current track this answered zero —
 * and zero is not a harmless "don't know" downstream. It reaches
 * [com.music.bitchord.playback.smart.TrackAnalyzer.request] as the next
 * track's duration, and with no duration to check a sibling copy against the
 * analyzer will only read the rendition the cache key resolves to *right
 * now*, which with source substitution on is the `#alt` entry — while the
 * copy actually on disk is the plain one its own head fetch just pulled
 * down. Nothing matches, the pass returns silently, and it does that on every
 * tick for the rest of the track. Measured: a fully cached next track sat
 * unread for three minutes and was analysed eight seconds before the fade it
 * was meant to inform, having been analysable the whole time.
 *
 * The runtime is on the item already — queued from a row that knew it, and
 * carried on the playback URI as `d=` because a cross-source match is made on
 * it (see `Song.matchQuery`). Reading it here costs nothing and is available
 * from the moment the queue is set.
 */
internal fun CrossfadeController.nextItemDurationMs(nextIndex: Int, item: MediaItem): Long {
    val timeline = active().currentTimeline
    if (!timeline.isEmpty) {
        timeline.getWindow(nextIndex, Timeline.Window()).durationMs
            .takeIf { it != C.TIME_UNSET && it > 0 }
            ?.let { return it }
    }
    return queuedDurationMs(item)
}

/**
 * The runtime the queue row carried, in milliseconds, or 0 when the item
 * doesn't state one — a local file, or a track queued without a duration.
 *
 * Deliberately forgiving: [Uri.getQueryParameter] throws on an opaque URI,
 * and a missing or unparsable value is simply an absent duration rather than
 * anything worth failing a tick over.
 */
internal fun CrossfadeController.queuedDurationMs(item: MediaItem): Long {
    val uri = item.localConfiguration?.uri ?: return 0L
    val seconds = runCatching { uri.getQueryParameter("d") }.getOrNull()?.toLongOrNull() ?: return 0L
    return if (seconds > 0) seconds * 1000L else 0L
}

/**
 * Returns true only when playback is advancing sequentially (unshuffled) through
 * an intact single-album queue, preserving gapless album flow without disabling
 * AutoMix on playlists or shuffles that happen to pair two album siblings.
 */
internal fun isAlbumSequentialPlayback(player: ExoPlayer, currentIndex: Int, nextIndex: Int): Boolean {
    if (player.shuffleModeEnabled) return false
    if (currentIndex < 0 || nextIndex != currentIndex + 1) return false
    val count = player.mediaItemCount
    if (nextIndex >= count) return false
    val current = player.getMediaItemAt(currentIndex)
    val scanLimit = minOf(count, currentIndex + 32)
    val upcoming = (nextIndex until scanLimit).map { player.getMediaItemAt(it) }
    return com.music.bitchord.playback.queue.SmartQueueOrderingHelper.isIntactSingleAlbum(current, upcoming)
}

/** Carries title, artist, and album metadata for gapless album and live-recording checks. */
internal fun MediaItem.toTransitionInfo(durationMs: Long) = TransitionTrackInfo(
    id = mediaId,
    durationMs = durationMs,
    title = mediaMetadata.title?.toString().orEmpty(),
    artist = mediaMetadata.artist?.toString().orEmpty(),
    album = mediaMetadata.albumTitle?.toString()?.trim().orEmpty(),
)

