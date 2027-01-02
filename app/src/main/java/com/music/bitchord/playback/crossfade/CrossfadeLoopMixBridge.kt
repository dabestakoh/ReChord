@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.music.bitchord.playback.crossfade

import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOOP_ALIGN_ROUNDS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOOP_ALIGN_SAMPLES
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOOP_ALIGN_SAMPLE_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOOP_ALIGN_SETTLE_SECONDS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOOP_ANNOUNCE_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOOP_ARM_LEAD_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOOP_BUILD_TIMEOUT_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOOP_END_MARGIN_SECONDS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOOP_MIN_LEAD_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOOP_RENDERER_CLOSE_DELAY_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOOP_SETUP_SECONDS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOOP_WRAP_MS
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
import com.music.bitchord.playback.AutoMixVisualFeed
import com.music.bitchord.playback.SleepTimer
import com.music.bitchord.playback.isVideoOrigin
import com.music.bitchord.playback.queueEntryId


/** Asks for [item]'s synced lyrics once; a loop they vouch for needs no vocal mask. */
internal fun CrossfadeController.askLyrics(item: MediaItem, durationMs: Long) {
    val id = item.mediaId
    if (!lyricsAsked.add(id)) return
    scope.launch(Dispatchers.IO) {
        val lines = runCatching { syncedLines(item, durationMs) }.getOrNull()
        // Only line-synced lyrics say where a voice is; plain text says nothing about time.
        val spans = lines?.takeIf { found -> found.count { it.timeMs > 0 } >= 4 }?.let { found ->
            LoopMix.sungSpans(
                found.map { line ->
                    val end = line.sungUntilMs ?: line.words.lastOrNull()?.endMs
                    LoopMix.Line(line.timeMs, end, blank = line.isGap || line.text.isBlank())
                },
            )
        }
        lyricSpans[id] = CrossfadeController.LyricSpans(spans)
    }
}

/** Why [current] -> [next] can't be a loop mix right now, or null when it can. */
internal fun CrossfadeController.loopRefusalFor(player: ExoPlayer, current: MediaItem, next: MediaItem, state: SmartAnalysis): String? = when {
    !LoopMixRenderer.available -> "no renderer"
    AppSettings.playbackSpeed.value != 1f -> "playback speed is not 1x"
    player.skipSilenceEnabled -> "skip silence is on"
    SleepTimer.shouldStopAfter(current.mediaId, current.queueEntryId) -> "sleep timer"
    state.current != TrackAnalysisState.ANALYSED || state.next != TrackAnalysisState.ANALYSED -> "waiting on analysis"
    isSourceBacked(current) || isSourceBacked(next) -> "analysed off another recording"
    loopPortOf(player)?.supportsLoopMix != true -> "this output can't take it"
    loopPortOf(standby()) == null -> "no standby sink"
    else -> null
}

/** A track whose analysis reads a matched YouTube recording rather than what plays. */
internal fun CrossfadeController.isSourceBacked(item: MediaItem): Boolean {
    val uri = item.localConfiguration?.uri ?: return true
    return uri.getQueryParameter("v") == null && uri.authority == "source"
}

/**
 * The loop mix for [current] -> [next], planned once per pair and analysis,
 * or null when the pair gets none.
 */
internal fun CrossfadeController.loopPlanFor(
    player: ExoPlayer,
    current: MediaItem,
    next: MediaItem,
    currentAnalysis: TrackAnalysis,
    nextAnalysis: TrackAnalysis,
    durationMs: Long,
    nextDurationMs: Long,
    state: SmartAnalysis,
): LoopMix.Plan? {
    val pair = "${current.mediaId}->${next.mediaId}"
    loopRefusalFor(player, current, next, state)?.let { why ->
        noteLoopVerdict(pair, null, why)
        return null
    }
    askLyrics(current, durationMs)
    askLyrics(next, nextDurationMs)
    val outLyrics = lyricSpans[current.mediaId]
    val inLyrics = lyricSpans[next.mediaId]
    val hasVocalMasks = currentAnalysis.vocalWindows.isNotEmpty() && nextAnalysis.vocalWindows.isNotEmpty()
    if ((outLyrics == null || inLyrics == null) && !hasVocalMasks) {
        noteLoopVerdict(pair, null, "waiting on lyrics")
        return null
    }
    val key = "$pair|${System.identityHashCode(currentAnalysis)}|${System.identityHashCode(nextAnalysis)}"
    val cached = loopPlanned
    // Kept while its loop is still far enough ahead to set up; a seek past
    // that plans again from the new playhead.
    if (key == loopPlanKey && (cached == null || cached.out.loopStart * 1000 - player.currentPosition >= LOOP_MIN_LEAD_MS)) {
        return cached
    }
    val why = StringBuilder()
    val plan = LoopMix.plan(
        out = currentAnalysis,
        outDuration = durationMs / 1000.0,
        inn = nextAnalysis,
        inDuration = nextDurationMs / 1000.0,
        earliestOutSec = player.currentPosition / 1000.0 + LOOP_SETUP_SECONDS,
        sungOut = outLyrics?.spans.orEmpty(),
        sungIn = inLyrics?.spans.orEmpty(),
        why = why,
    )
    loopPlanKey = key
    loopPlanned = plan
    val lyricsNote = "lyrics ${if (outLyrics?.spans != null) "out" else "-"}/${if (inLyrics?.spans != null) "in" else "-"}"
    noteLoopVerdict(pair, plan, if (plan == null) "$why; $lyricsNote" else null)
    return plan
}

internal fun CrossfadeController.noteLoopVerdict(pair: String, plan: LoopMix.Plan?, refusal: String?) {
    val verdict = "$pair: " + (plan?.let { "loop mix at ${"%.2f".format(Locale.ROOT, it.out.loopStart)}s · ${describeLoop(it)}" } ?: "no loop mix ($refusal)")
    if (verdict == lastLoopVerdict) return
    lastLoopVerdict = verdict
    Log.d(TAG, "loop $verdict")
}

/** "out 4-bar, clear by lyrics · in 2-bar, clear by mask · 111 → 85 BPM over 11 bars". */
internal fun CrossfadeController.describeLoop(plan: LoopMix.Plan): String {
    val from = plan.out.bpm.roundToInt()
    val to = plan.targetBpm.roundToInt()
    val tempo = if (from == to) "$from BPM" else "$from → $to BPM over ${plan.rampBars} bars"
    val fold = when {
        plan.fold > 1 -> " (next in double time)"
        plan.fold < 1 -> " (next in half time)"
        else -> ""
    }
    fun side(pick: LoopMix.Pick): String {
        val by = when (pick.checkedBy) {
            LoopMix.Check.LYRICS -> "lyrics"
            LoopMix.Check.MASK -> "mask"
            LoopMix.Check.LYRICS_AND_MASK -> "lyrics + mask"
        }
        return "${pick.bars}-bar, clear by $by"
    }
    return "out ${side(plan.out)} · in ${side(plan.inn)} · $tempo$fold"
}

/**
 * Starts building the decks, [LOOP_ARM_LEAD_MS] before the loop: decoding
 * both regions and loading the renderer happen off the main thread, then
 * [armLoop] puts them on the sinks.
 */
internal fun CrossfadeController.beginLoop(
    out: ExoPlayer,
    plan: LoopMix.Plan,
    outItem: MediaItem,
    inItem: MediaItem,
    durationMs: Long,
    nextDurationMs: Long,
) {
    val into = standby()
    if (out === into) return
    val nextIndex = out.nextMediaItemIndex
    if (nextIndex == C.INDEX_UNSET) return
    val outPort = loopPortOf(out) ?: return
    val inPort = loopPortOf(into) ?: return
    endEase(clickless = false)
    phase = CrossfadeController.Phase.LOOP_ARMING
    smartFadeActive = true
    handedOff = false
    outgoing = out
    incoming = into
    outgoingItemIndex = out.currentMediaItemIndex
    armDeadline = SystemClock.elapsedRealtime() + LOOP_BUILD_TIMEOUT_MS
    armAutoMixVisual(out, into, nextIndex, (0 until out.mediaItemCount).map(out::getMediaItemAt))
    holdAtEnd(out)
    val sampleRate = outPort.sampleRate
    val inLevel = (loudnessGain(inItem.mediaId) / loudnessGain(outItem.mediaId))
        .takeIf { it.isFinite() && it > 0f } ?: 1f
    Log.d(
        TAG,
        "loop build ${outItem.mediaId}->${inItem.mediaId} at ${sampleRate}Hz, loop at " +
            "${"%.2f".format(Locale.ROOT, plan.out.loopStart)}s, playhead ${out.currentPosition}ms",
    )
    loopBuildJob = scope.launch {
        val began = SystemClock.elapsedRealtime()
        val session = withContext(Dispatchers.Default) {
            runCatching {
                LoopMixSession.build(plan, outItem.mediaId, inItem.mediaId, sampleRate, inLevel) { side, from, to ->
                    if (side == LoopMix.Side.OUT) {
                        loopRegion(outItem, durationMs, from, to, sampleRate)
                    } else {
                        loopRegion(inItem, nextDurationMs, from, to, sampleRate)
                    }
                }
            }.onFailure { Log.w(TAG, "loop build failed", it) }.getOrNull()
        }
        if (phase != CrossfadeController.Phase.LOOP_ARMING || outgoing !== out) {
            session?.close()
            return@launch
        }
        if (session == null) {
            loopFallBack("the decks would not build")
            return@launch
        }
        Log.d(TAG, "loop decks built in ${SystemClock.elapsedRealtime() - began}ms")
        armLoop(session, out, into, nextIndex, outPort, inPort)
    }
}

/** The decks are built: the incoming player loads its song, and both sinks are armed. */
internal fun CrossfadeController.armLoop(
    session: LoopMixSession,
    out: ExoPlayer,
    into: ExoPlayer,
    nextIndex: Int,
    outPort: LoopMixPort,
    inPort: LoopMixPort,
) {
    val items = (0 until out.mediaItemCount).map { out.getMediaItemAt(it) }
    queuedItemCount = items.size
    into.skipSilenceEnabled = false
    into.repeatMode = out.repeatMode
    into.shuffleModeEnabled = false
    into.setPlaybackSpeed(AppSettings.playbackSpeed.value)
    // Silent through its own sink until the handover, so the player's
    // volume stays where the listener's ear expects it.
    into.volume = 1f
    out.volume = 1f
    filters.open()
    onBlendHeadroom(1f)
    into.setMediaItems(items, nextIndex, (session.inStartTrack * 1000).roundToLong())
    items.getOrNull(nextIndex)?.let { item ->
        val after = into.nextMediaItemIndex
        val afterId = if (after == C.INDEX_UNSET) null else items.getOrNull(after)?.mediaId
        onArmIncoming(item, afterId)
    }
    into.playWhenReady = false
    inPort.armIncoming(LoopMixPort.InArm((session.handoverTrack * 1_000_000).roundToLong()))
    into.prepare()
    session.attach(outPort, inPort)
    loopSession = session
    loopIncomingStarted = false
    lastLoopPositionMs = -1L
    lastLoopBeat = -1
    Log.d(
        TAG,
        "loop armed: takeover at ${session.takeoverUs}us (stream offset ${outPort.streamOffsetUs}us), " +
            "incoming from ${"%.3f".format(Locale.ROOT, session.inStartTrack)}s, handover at " +
            "${"%.3f".format(Locale.ROOT, session.handoverTrack)}s, mix ${"%.1f".format(Locale.ROOT, session.clock.elementAt)}s",
    )
    items.getOrNull(nextIndex)?.let(onArmAutoMixIncoming)
}

/** Waits for the outgoing sink to splice over to the renderer. */
internal fun CrossfadeController.driveLoopArming() {
    val out = outgoing ?: return loopBail("no outgoing player")
    if (!out.playWhenReady) return loopBail("paused before the loop")
    val session = loopSession
    if (session == null) {
        if (SystemClock.elapsedRealtime() > armDeadline) loopFallBack("the decks took too long")
        return
    }
    if (incoming?.playerError != null) return loopFallBack("incoming player error")
    if (session.outPort.interrupted) return loopFallBack("the outgoing sink was flushed")
    if (session.outPort.tookOver) {
        phase = CrossfadeController.Phase.LOOP_RUNNING
        AppSettings.smartTransitionWindow.value = null
        AppSettings.smartMixInProgress.value = true
        scope.launch(Dispatchers.Default) {
            session.outPort.spliceLag()?.let { (lag, score) ->
                Log.d(
                    TAG,
                    "loop splice: deck ${"%+.2f".format(Locale.ROOT, lag * 1000.0 / session.sampleRate)}ms " +
                        "against its song (r=${"%.3f".format(Locale.ROOT, score)})",
                )
            }
        }
        return
    }
    val m = session.mixSeconds(System.nanoTime(), out.isPlaying) ?: return
    if (m > 1.0) loopFallBack("the sink never reached the loop")
}

/** The mix is running: starts the incoming player, aligns it, hands the session over, and ends. */
internal fun CrossfadeController.driveLoopMix() {
    val session = loopSession ?: return finish()
    val out = outgoing ?: return loopBail("no outgoing player")
    val into = incoming ?: return loopBail("no incoming player")
    val sessionPlayer = if (handedOff) into else out
    if (session.outPort.interrupted || (loopIncomingStarted && session.inPort.interrupted)) {
        return loopBail("a sink was flushed", settle = false)
    }
    if (!sessionPlayer.playWhenReady) return loopBail("paused", settle = true)
    val now = System.nanoTime()
    val m = session.mixSeconds(now, out.isPlaying) ?: return
    if (!loopIncomingStarted && m >= session.inStartAt) {
        into.playWhenReady = true
        loopIncomingStarted = true
    }
    if (loopIncomingStarted && loopAlignJob == null && into.isPlaying &&
        session.inPort.positionUs != C.TIME_UNSET && m >= session.inStartAt + LOOP_ALIGN_SETTLE_SECONDS
    ) {
        startLoopAlignment(session)
    }
    val visualEnd = session.clock.releaseAt
    if (m >= 0.0) {
        AutoMixVisualFeed.start(visualGeneration, m.coerceAtMost(visualEnd), styleLabel = "Beatmatch")
        if (visualEnd > 0.0) {
            AppSettings.smartMixProgress.value = (m / visualEnd).toFloat().coerceIn(0f, 1f)
        }
        publishSmartMixStatus(
            resolveLoopLiveStatus(
                mixSeconds = m,
                rampStartSec = session.clock.enterEnd,
                swapSec = session.clock.handoffAt,
                exitStartSec = session.clock.rampEnd,
                releaseSec = visualEnd,
                outgoingBpm = session.clock.plan.out.bpm,
                incomingBpm = session.clock.plan.inn.bpm,
                harmonicMatch = activeHarmonicMatch(out, into),
            ),
        )
    }
    if (!handedOff && m >= session.clock.handoffAt) {
        if (!mayMoveFocusFresh()) return loopBail("audio focus could not move")
        handOff(out, into, m, visualEnd)
    }
    if (m >= 0.0) {
        AutoMixVisualFeed.advance(visualGeneration, m.coerceAtMost(visualEnd), visualEnd)
        if (m >= visualEnd) AutoMixVisualFeed.complete(visualGeneration)
    }
    publishLoopBeat(session, m, now)
    announceLoopPosition()
    if (m >= session.clock.elementAt + LOOP_END_MARGIN_SECONDS) finishLoop()
}

/**
 * Puts the incoming player exactly in step with the deck it takes over
 * from, while it is still silent: measures the offset on both sinks' own
 * clocks, and has its sink drop frames or insert silence to cancel it.
 */
internal fun CrossfadeController.startLoopAlignment(session: LoopMixSession) {
    loopAlignJob = scope.launch {
        repeat(LOOP_ALIGN_ROUNDS) { round ->
            val samples = ArrayList<Double>(LOOP_ALIGN_SAMPLES)
            repeat(LOOP_ALIGN_SAMPLES) {
                session.offsetNow(System.nanoTime())?.let(samples::add)
                delay(LOOP_ALIGN_SAMPLE_MS)
            }
            if (samples.size < LOOP_ALIGN_SAMPLES / 2) return@launch
            samples.sort()
            val error = samples[samples.size / 2]
            val spread = samples.last() - samples.first()
            Log.d(
                TAG,
                "loop align $round: incoming ${"%+.2f".format(Locale.ROOT, error * 1000)}ms against the deck " +
                    "(spread ${"%.2f".format(Locale.ROOT, spread * 1000)}ms)",
            )
            session.recordAligned(error)
            if (LoopMixSession.aligned(error)) return@launch
            // A shift lands where the sink is processing, its lead ahead of
            // what is heard, and runs for as long as it is: both have to
            // have played out before the next reading means anything.
            val port = session.inPort
            val lead = if (port.processedUs != C.TIME_UNSET && port.positionUs != C.TIME_UNSET) {
                ((port.processedUs - port.positionUs).coerceAtLeast(0L)) / 1e6
            } else {
                1.0
            }
            session.correct(error)
            delay(((lead + abs(error) + 0.4) * 1000).roundToLong().coerceIn(300L, 12_000L))
        }
        session.offsetNow(System.nanoTime())?.let {
            session.recordAligned(it)
            Log.d(TAG, "loop align: left at ${"%+.2f".format(Locale.ROOT, it * 1000)}ms")
        }
    }
}

/** The scrubber's beat pulse, on the mix's own beats (they move through the ramp). */
internal fun CrossfadeController.publishLoopBeat(session: LoopMixSession, m: Double, now: Long) {
    if (m < 0) return
    val (beat, _) = session.clock.beatAt(m)
    val times = session.clock.beatTimes
    if (beat == lastLoopBeat || beat !in 0 until times.size - 1) return
    lastLoopBeat = beat
    val beatMs = ((times[beat + 1] - times[beat]) * 1000).toFloat()
    val anchor = now - ((m - times[beat]) * 1e9).roundToLong()
    AppSettings.smartMixBlend.value = MixBlend(beatMs = beatMs, beatAnchorNanos = anchor, playing = true)
}

/**
 * Re-anchors the session's controllers on the mix's playhead: at every loop
 * wrap (a deliberate jump back) and every couple of seconds through the
 * ramp, where the song runs at the ramp's tempo rather than at 1x.
 */
internal fun CrossfadeController.announceLoopPosition() {
    val position = loopPositionMs() ?: return
    val now = SystemClock.elapsedRealtime()
    val wrapped = lastLoopPositionMs >= 0 && position < lastLoopPositionMs - LOOP_WRAP_MS
    lastLoopPositionMs = position
    if (wrapped || now - lastLoopAnnounceAt >= LOOP_ANNOUNCE_MS) {
        lastLoopAnnounceAt = now
        onMixPositionJump(wrapped)
    }
}

/**
 * Where the session's song is during a loop mix, from the mix's own clock:
 * looping, following the ramp, and on its own after the release. Null
 * outside one, where the player's own position is the truth.
 */
internal fun CrossfadeController.loopPositionMsImpl(): Long? {
    if (phase != CrossfadeController.Phase.LOOP_RUNNING) return null
    val session = loopSession ?: return null
    val playing = outgoing?.isPlaying ?: return null
    val m = session.mixSeconds(System.nanoTime(), playing) ?: return null
    if (m < 0) return null
    val side = if (handedOff) LoopMix.Side.IN else LoopMix.Side.OUT
    val position = LoopMix.positionAt(session.clock, side, m) ?: return null
    return (position * 1000).roundToLong()
}

/** The mix played out: the incoming player is the song, the outgoing one is retired. */
internal fun CrossfadeController.finishLoop() {
    val session = loopSession
    Log.d(
        TAG,
        "loop mix done: incoming ${"%+.2f".format(Locale.ROOT, session?.alignedErrorMs ?: Double.NaN)}ms " +
            "against the deck at the handover",
    )
    loopAlignJob?.cancel()
    loopAlignJob = null
    loopSession = null
    session?.outPort?.disarm()
    session?.inPort?.disarm()
    finish()
    session?.renderer?.let(::closeLater)
}

/**
 * The mix can't go on (a pause, a seek, a skip, a flush): settles onto
 * whichever song is ahead in it, at the mix's own position for it — or,
 * when [settle] is false, leaves the session player where something else
 * already put it.
 */
internal fun CrossfadeController.loopBail(reason: String, settle: Boolean = true) {
    cancelAutoMixVisual()
    val session = loopSession
    Log.d(TAG, "loop mix stops ($phase): $reason")
    loopBuildJob?.cancel()
    loopBuildJob = null
    loopAlignJob?.cancel()
    loopAlignJob = null
    loopSession = null
    val out = outgoing
    val into = incoming
    val wasHandedOff = handedOff
    val m = session?.mixSeconds(System.nanoTime(), playing = false)
    val tookOver = session?.outPort?.tookOver == true
    session?.outPort?.disarm()
    session?.inPort?.disarm()
    // The settle point, worked out before [finish] forgets the plan.
    val target: Long? = when {
        session == null -> null
        wasHandedOff -> m?.let { LoopMix.positionAt(session.clock, LoopMix.Side.IN, it) }?.let { (it * 1000).roundToLong() }
        tookOver -> (m?.takeIf { it >= 0 }?.let { LoopMix.positionAt(session.clock, LoopMix.Side.OUT, it) }
            ?: session.plan.out.loopStart).let { (it * 1000).roundToLong() }
        else -> null
    }
    finish()
    session?.renderer?.let(::closeLater)
    // The session player, after [finish]: idle by then, so the seek's own
    // discontinuity can't come back here as another bail.
    val sessionPlayer = if (wasHandedOff) into else out
    if (sessionPlayer != null && target != null && (settle || (!wasHandedOff && tookOver))) {
        sessionPlayer.seekTo(target)
    }
}

/** The loop mix isn't happening after all: the pair takes the planner's blend instead. */
internal fun CrossfadeController.loopFallBack(reason: String) {
    Log.d(TAG, "loop mix falls back to a blend: $reason")
    loopPlanned = null
    loopBail(reason, settle = false)
}

/** Frees the renderer once the retired sink is certain to have stopped calling it. */
internal fun CrossfadeController.closeLater(renderer: LoopMixRenderer) {
    closeLoopRendererLater(scope, LOOP_RENDERER_CLOSE_DELAY_MS, renderer)
}

// ---- Stats for nerds ----------------------------------------------------


/**
 * The detailed Automix line under the stream stats: both songs' analysis
 * while it waits, then the planned mix and why a pair isn't beatmatched.
 */
internal fun CrossfadeController.publishAutomixDetail() {
    val player = active()
    val item = player.currentMediaItem
    val text = when {
        !AppSettings.smartFadeEnabled.value || item == null || ListenTogether.state.value.inParty -> null
        else -> describeAutomix(player, item)
    }
    if (AppSettings.automixDetail.value != text) AppSettings.automixDetail.value = text
    if (item != null && text != null && "waiting" in text) {
        noteAutomixWaiting(player, item, text)
    } else {
        waitingTrackMediaId = null
        waitingSinceMs = 0L
    }
}

/** Records once per track why Automix is still waiting after 5 s of wall-clock playback. */
internal fun CrossfadeController.noteAutomixWaiting(player: ExoPlayer, item: MediaItem, text: String) {
    if (!player.isPlaying) {
        waitingSinceMs = 0L
        return
    }
    val mediaId = item.mediaId
    if (mediaId.isBlank() || waitingNotedMediaId == mediaId) return
    val now = SystemClock.elapsedRealtime()
    if (waitingTrackMediaId != mediaId || waitingSinceMs == 0L) {
        waitingTrackMediaId = mediaId
        waitingSinceMs = now
        return
    }
    if (now - waitingSinceMs < 5_000L) return
    val nextIndex = player.nextMediaItemIndex
    val next = if (nextIndex == C.INDEX_UNSET) null else player.getMediaItemAt(nextIndex)
    val reason = when {
        versionSwapActive() -> "version_swap"
        BitPerfectOutput.ready.value || BitPerfectOutput.status.value.active -> "bitperfect"
        blendWouldLoseFocus(player) -> "focus"
        next == null -> "no_next"
        item.isVideoOrigin || next.isVideoOrigin -> "video"
        player.repeatMode == Player.REPEAT_MODE_ONE -> "repeat_one"
        else -> "cur=${stateOf(item, analysisFor(item)).name.lowercase()},next=${stateOf(next, analysisFor(next)).name.lowercase()}"
    }
    waitingNotedMediaId = mediaId
    AppDiagnostics.recordPlayback("automix still waiting at ${player.currentPosition / 1_000}s: $reason ($text)")
}

internal fun CrossfadeController.describeAutomix(player: ExoPlayer, item: MediaItem): String {
    val session = loopSession
    if (session != null) {
        val m = session.mixSeconds(System.nanoTime(), outgoing?.isPlaying ?: false)
        val stage = when {
            phase == CrossfadeController.Phase.LOOP_ARMING || m == null || m < 0 ->
                "loop mix in ${ceil(-(m ?: -LOOP_ARM_LEAD_MS / 1000.0)).toInt().coerceAtLeast(0)} s"
            m < session.clock.releaseAt -> "looping"
            else -> "letting go"
        }
        return "Automix · $stage"
    }
    val nextIndex = player.nextMediaItemIndex
    val next = if (nextIndex == C.INDEX_UNSET) null else player.getMediaItemAt(nextIndex)
    val planned = loopPlanned
    if (planned != null && next != null && loopPlanKey?.startsWith("${item.mediaId}->${next.mediaId}|") == true) {
        val inSeconds = (planned.out.loopStart - player.currentPosition / 1000.0).coerceAtLeast(0.0)
        return "Automix · loop mix in ${ceil(inSeconds).toInt()} s"
    }
    val plan = lastSmartPlan
    if (plan != null && !plan.blocked && next != null && AppSettings.smartTransitionWindow.value != null) {
        val inSeconds = ((lastSmartPlanStartMs - player.currentPosition) / 1000.0).coerceAtLeast(0.0)
        val whenText = if (inSeconds > 0) "in ${ceil(inSeconds).toInt()} s" else "now"
        val bars = if (plan.beatSeconds > 0) (plan.fadeSeconds / (4 * plan.beatSeconds)).roundToInt() else 0
        val length = if (bars > 0) "$bars bars" else "${"%.1f".format(Locale.ROOT, plan.fadeSeconds)} s"
        return when (plan.transitionStyle) {
            TransitionStyle.EQUAL_POWER -> "Automix · crossfading $whenText"
            TransitionStyle.DJ_FILTER -> "Automix · filter mix $whenText · $length"
            else -> {
                val rate = plan.incomingPlaybackRate
                val stretch = if (abs(rate - 1) < 0.0005) "same tempo" else "next at ${"%.3f".format(Locale.ROOT, rate)}×"
                "Automix · mixing $whenText · $stretch"
            }
        }
    }
    fun label(target: MediaItem?, outgoing: Boolean): String {
        if (target == null) return "none"
        val analysis = analysisFor(target)
        val state = stateOf(target, analysis)
        if (state == TrackAnalysisState.ANALYSING) return "analysing…"
        if (state == TrackAnalysisState.WAITING) return "waiting"
        if (state == TrackAnalysisState.FAILED || !analysis.isUsable) return "failed"
        val side = if (outgoing) analysis.tailBeats else analysis.headBeats
        val bpm = side?.bpm ?: analysis.bpm
        return if (state == TrackAnalysisState.REFINING) "refining" else "${bpm.roundToInt()} BPM"
    }
    val current = label(item, true)
    val upcoming = label(next, false)
    return when {
        current == "analysing…" && upcoming == current -> "Automix · analysing both tracks…"
        next == null -> "Automix · $current"
        current.endsWith(" BPM") && upcoming.endsWith(" BPM") ->
            "Automix · ready · ${current.removeSuffix(" BPM")} → $upcoming"
        else -> "Automix · $current · next: $upcoming"
    }
}

// ---- Lifecycle of a transition -----------------------------------------

