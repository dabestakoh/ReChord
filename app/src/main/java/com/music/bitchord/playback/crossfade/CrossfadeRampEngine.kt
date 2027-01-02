@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.music.bitchord.playback.crossfade

import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.ANCHOR_TOLERANCE_NANOS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.BAIL_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.HANDOFF_GUARD_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.HOLD_AHEAD_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.HOLD_SAFETY_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.LOCK_START_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.MEDIA3_READ_AHEAD_LIMIT_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.MIX_PREFETCH_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.MIX_PREFETCH_PAD_SECONDS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.MIX_PREVIEW_STALE_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.MIX_VIEW_CONTEXT
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.MIX_VIEW_FADER_POINTS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.MIX_WAVE_BINS_PER_SECOND
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.MIX_WAVE_MAX_BINS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.MIX_WAVE_RETRY_MS
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.TAG
import com.music.bitchord.playback.crossfade.CrossfadeController.Companion.TEMPO_TOLERANCE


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
import com.music.bitchord.playback.ArtworkContentProvider
import com.music.bitchord.playback.AutoMixVisualFeed
import com.music.bitchord.playback.EXTRA_ORIGINAL_ARTWORK_URI
import com.music.bitchord.playback.SleepTimer
import com.music.bitchord.playback.queue.QueueShuffle
import com.music.bitchord.playback.queue.StandbyQueueTransfer
import com.music.bitchord.playback.queueEntryId
import com.music.bitchord.playback.resolve.DirectSourceGate


/**
 * Loads the standby player with the queue, positioned on the incoming track
 * at the plan's cue point, and leaves it buffering there silently.
 *
 * Nothing is committed here. The standby is a scratch player until
 * [startFade] runs, so a queue edit, a skip or a pause arriving during
 * arming costs nothing but the decoder it was holding.
 *
 * The cue point is reached by *starting there* rather than by seeking:
 * `setMediaItems` takes the position the item is to begin at, so the
 * incoming track opens at its analyzed mix-in point with no seek, no
 * discontinuity and no frame-rounding. Same for the beatmatch stretch, which
 * is applied before a note has been rendered rather than being switched on
 * underneath one already playing.
 */
internal fun CrossfadeController.begin(
    fade: Long,
    endMs: Long,
    smart: Boolean,
    cueTimeMs: Long = 0L,
    playbackRate: Double = 1.0,
    outgoingRate: Double = 1.0,
    beatMs: Long = 0L,
    renderStyle: CrossfadeController.Render = CrossfadeController.Render(),
    plan: TransitionPlan? = null,
    armLeadMs: Long = ARM_LEAD_MS,
): Boolean {
    // Avoid arming a second renderer while an exclusive DAC is available.
    // The ordinary queue advances on its existing player instead.
    if (BitPerfectOutput.ready.value || BitPerfectOutput.status.value.active) return false
    val out = active()
    val into = standby()
    if (out === into) return false
    val nextIndex = out.nextMediaItemIndex
    if (nextIndex == C.INDEX_UNSET) return false
    // The last blend's stretch, if it is somehow still easing off: this
    // player is about to be the outgoing side of a new one.
    endEase(clickless = false)

    fadeMs = fade
    fadeEndMs = endMs
    smartFadeActive = smart
    incomingCueTimeMs = cueTimeMs.coerceAtLeast(0L)
    incomingPlaybackRate = playbackRate
    outgoingPlaybackRate = outgoingRate
    rampSteps = if (beatMs > 0L) rampStepsFor(outgoingRate) else 0
    rampStepMs = beatMs
    rampStartMs = endMs - fade - rampSteps * beatMs
    rampStep = 0
    render = renderStyle
    planInFlight = plan
    armDeadline = SystemClock.elapsedRealtime() + armDeadlineOffsetMs(armLeadMs, rampSteps * beatMs)
    fadePointReachedAtMs = 0L
    handedOff = false
    outgoing = out
    incoming = into
    outgoingItemIndex = out.currentMediaItemIndex
    armingPair = out.currentMediaItem?.mediaId?.let { it to out.getMediaItemAt(nextIndex).mediaId }

    val t0 = SystemClock.elapsedRealtimeNanos()
    val reused = StandbyQueueTransfer.prepare(out, into, nextIndex, incomingCueTimeMs)
    val transferDurationUs = (SystemClock.elapsedRealtimeNanos() - t0) / 1000L
    queuedItemCount = out.mediaItemCount
    Log.d(
        TAG,
        if (reused) {
            "begin() standby queue reused: ${out.mediaItemCount} tracks in ${transferDurationUs}µs"
        } else {
            "begin() queue transfer: ${out.mediaItemCount} tracks in ${transferDurationUs}µs"
        },
    )

    Log.d(
        TAG,
        "arm ${if (smart) "smart" else "standard"} fade=${fade}ms end=${endMs}ms " +
            "cue=${incomingCueTimeMs}ms rate=$incomingPlaybackRate at=${out.currentPosition}ms " +
            "style=${render.style} bassSwap=${render.bassSwap}@${render.swapAt} " +
            "advanced=${render.advanced} lock=${render.phaseLock} handoff=${render.handoffAt} " +
            "echo=${if (render.echo) "${render.echoSecondsF}s@${render.echoAt}" else "off"} " +
            "sweep=${render.filterSweep}",
    )

    holdAtEnd(out)

    // Carried across so the incoming track inherits the listener's own
    // settings rather than whatever the standby was left on last time.
    into.skipSilenceEnabled = out.skipSilenceEnabled
    into.repeatMode = out.repeatMode
    into.shuffleModeEnabled = false
    // Stacks on top of the listener's speed control rather than replacing
    // it, so a beatmatched transition and "play everything at 1.25x" don't
    // fight each other. Undone in [finish].
    into.setPlaybackSpeed((AppSettings.playbackSpeed.value * incomingPlaybackRate).toFloat())
    into.volume = 0f
    // Before `prepare`, so the standby's per-player audio state is right
    // for the incoming track from its very first decoded frame rather than
    // from the handoff, which is half a blend too late.
    val inItem = out.getMediaItemAt(nextIndex)
    val after = into.nextMediaItemIndex
    val afterId = if (after in 0 until out.mediaItemCount) out.getMediaItemAt(after).mediaId else null
    onArmIncoming(inItem, afterId)
    // Ensure Direct Source Stream admits the incoming track immediately so
    // the standby loader never stalls waiting on ReadAheadController's poll.
    if (DirectSourceGate.isActive()) DirectSourceGate.openNext(inItem.mediaId)
    // Buffers without sounding. Started for real in [startFade].
    into.playWhenReady = false
    into.prepare()
    if (smart && plan != null) {
        val outItem = if (outgoingItemIndex in 0 until out.mediaItemCount) {
            out.getMediaItemAt(outgoingItemIndex)
        } else {
            null
        }
        if (outItem != null) {
            val outDuration = out.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            val geometry = mixGeometry()
            prefetchMixWaves(
                outItem, inItem, outDuration, queuedDurationMs(inItem),
                geometry.outStart, geometry.outEnd, geometry.inStart, geometry.ratio,
            )
        }
    }

    phase = CrossfadeController.Phase.ARMING
    if (smart) {
        // The AutoMix visual keeps the queue it was armed against, so it
        // needs its own snapshot; the plain crossfade above no longer
        // copies the queue at every boundary.
        val snapshot = List(out.mediaItemCount) { out.getMediaItemAt(it) }
        armAutoMixVisual(out, into, nextIndex, snapshot)
        onArmAutoMixIncoming(inItem)
    }
    return true
}

/**
 * Stops [out] reading on into the next track, so the handoff can cut its
 * queue without a break in its sound.
 *
 * A player reads well ahead of what it plays: everything its sink holds,
 * seconds of it on a float route, plus what the decoder has in flight. So
 * the outgoing player starts reading the *next* item — the song fading
 * in — that far before its own track ends, and its audio is already
 * queued behind the last of this one. [handOff] then removes that item,
 * and Media3, finding the period its renderers are reading gone, seeks to
 * where it already is: the sink is flushed and refilled, and the track
 * still sounding through the second half of the blend drops out for a
 * moment. Back when the handoff came at the start of the blend that
 * never happened — the track had a whole fade left to run — which is why
 * the break arrived with the midpoint handoff.
 *
 * Pausing at the end of the item keeps the renderers on this track: they
 * are told it is final, play it out to its last sample and stop. Removing
 * the items behind it then touches nothing being read. It has to be set
 * before the read-ahead reaches the next track, though — setting it once
 * that has happened makes Media3 flush to undo it, the same break, at
 * full volume, just before the blend.
 *
 * Which is what the standard crossfade kept doing. This used to be set
 * at arm time and trusted an estimate of the read-ahead — the sink's lead
 * plus a second and a half for the decoder — and the standard path arms
 * only its fade plus [ARM_LEAD_MS] before the file ends, inside what a
 * deep decoder pipeline (FLAC frames, a software decoder's queue) really
 * reads ahead. Automix mostly escaped it by arming off a mix-out point
 * well clear of the file end. So the estimate is gone: this only holds
 * where Media3 *cannot* yet be reading on — see [MEDIA3_READ_AHEAD_LIMIT_MS]
 * — and [holdAhead] puts it there from the idle tick, for either kind of
 * transition, long before either arms. Where that is too late — a seek
 * into the last seconds — the end is left unheld, and [handOff] leaves
 * the queue alone rather than flush.
 *
 * Released in [finish], by an idle tick that no longer expects a
 * transition, and by [listener] if the track runs out while still the
 * session's.
 */
internal fun CrossfadeController.holdAtEnd(out: ExoPlayer) {
    if (heldAtEnd === out) return
    val duration = out.duration
    if (duration == C.TIME_UNSET || duration <= 0L) return
    val left = duration - out.currentPosition
    if (left <= maxReadAheadMs(out)) {
        Log.d(TAG, "end not held: ${left}ms left, may already be reading on (${maxReadAheadMs(out)}ms)")
        return
    }
    releaseHold()
    out.pauseAtEndOfMediaItems = true
    heldAtEnd = out
    Log.d(TAG, "end held at ${left}ms left")
}

/**
 * Holds the playing track's end for the transition an idle tick has
 * found coming, as soon as it is within reach of [holdAtEnd] — whether or
 * not that transition has armed yet. Arming waits for its own lead;
 * holding cannot, because by then the player may already be reading on.
 */
internal fun CrossfadeController.holdAhead(player: ExoPlayer, duration: Long) {
    val left = duration - player.currentPosition
    val limit = maxReadAheadMs(player)
    if (left > limit + HOLD_AHEAD_MS) return
    holdWanted = true
    // Silently, past the point it can be done: [begin] says so once, not
    // every idle tick.
    if (left > limit) holdAtEnd(player)
}

/** Undoes [holdAtEnd]. Idempotent; never flushes. */
internal fun CrossfadeController.releaseHold() {
    heldAtEnd?.pauseAtEndOfMediaItems = false
    heldAtEnd = null
}

/**
 * The furthest before its track's end, in media ms, that [player] can
 * have started reading the next one: Media3's wall-clock limit at its
 * current speed, and a margin for a position report that is a tick old
 * and the hop to the playback thread.
 */
internal fun CrossfadeController.maxReadAheadMs(player: ExoPlayer): Long {
    val speed = player.playbackParameters.speed.coerceAtLeast(1f)
    return (MEDIA3_READ_AHEAD_LIMIT_MS * speed).roundToLong() + HOLD_SAFETY_MS
}

/**
 * Whether [out], left unheld, has run on from its own track into the one
 * after it — the song fading in, started a second time on the player
 * that is leaving. Never true for a held player: it stops on its track.
 */
internal fun CrossfadeController.ranOn(out: ExoPlayer): Boolean =
    handedOff && outgoingItemIndex != C.INDEX_UNSET && out.currentMediaItemIndex != outgoingItemIndex

/**
 * Waits for the standby to have the incoming track ready at its cue point,
 * and for the outgoing track to reach the fade.
 *
 * There is nothing to align here — the two players hold different songs — so
 * this is only ever waiting on a buffer.
 */
internal fun CrossfadeController.driveArming() {
    val out = outgoing ?: return bail("no outgoing player")
    val into = incoming ?: return bail("no incoming player")
    if (!stillWorthFading()) return bail("no longer worth fading")
    // Paused while armed: the transition is no longer imminent, and holding
    // a prepared decoder open against a stopped player is worse than arming
    // again when playback resumes.
    if (!out.playWhenReady) return bail("paused while arming")

    val now = SystemClock.elapsedRealtime()
    val ready = into.playbackState == Player.STATE_READY
    val buffering = into.playbackState == Player.STATE_BUFFERING
    // Wait for the track to actually reach the fade point. [fadeEndMs] is
    // the track's own duration in standard mode, or an Automix plan's
    // analyzed mix-out anchor when it ends before the file does.
    val atFadePoint = fadeEndMs <= 0L || fadeEndMs - out.currentPosition <= fadeMs
    if (atFadePoint && fadePointReachedAtMs == 0L) fadePointReachedAtMs = now
    val outRemainingMs = out.duration.takeIf { it != C.TIME_UNSET && it > 0L }
        ?.minus(out.currentPosition)
        ?: Long.MAX_VALUE
    val timedOut = !ready && shouldTimeoutArming(
        nowMs = now,
        armDeadlineMs = armDeadline,
        atFadePoint = atFadePoint,
        fadePointReachedAtMs = fadePointReachedAtMs,
        isBuffering = buffering,
        outRemainingMs = outRemainingMs,
    )

    // A standby that failed to prepare or timed out has nothing to fade
    // up. Record a bounded retry attempt with cooldown so transient network
    // or range-seek errors recover cleanly without spamming prepare().
    if (into.playerError != null || into.playbackState == Player.STATE_IDLE || timedOut) {
        val reason = when {
            into.playerError != null -> "standby error"
            into.playbackState == Player.STATE_IDLE -> "standby idle"
            else -> "arm timeout"
        }
        recordArmFailure(armingPair, now)
        return bail(reason)
    }

    // Both sinks write seconds ahead of the speaker. The standby fills its
    // whole buffer while it waits here, so its filter has to be at the
    // blend's opening position before that audio is written, not once the
    // fade starts — otherwise the incoming track's first seconds are heard
    // unfiltered. Only start riding the outgoing filter and tempo ramp once
    // the standby is actually ready so a slow/failing stream never muffles
    // or speeds up the active track prematurely.
    val outgoingAt = if (ready && fadeMs > 0L && fadeEndMs > 0L) {
        (out.currentPosition + tracks.outgoingLeadMs() - (fadeEndMs - fadeMs)).toFloat() / fadeMs
    } else {
        0f
    }
    rideFilters(0f, outgoingAt.takeIf { it > 0f }?.coerceAtMost(1f))
    if (ready && rampSteps > 0) rampOutgoing(out)

    if (!atFadePoint) return
    if (ready) startFade()
}

/**
 * Starts the incoming track under the outgoing one.
 *
 * The session stays where it is: the player, the notification and the
 * queue keep showing the outgoing song through the first half of the
 * blend, while its bar fills to the end, and move to the incoming song at
 * the midpoint — see [handOff]. Switching the moment the incoming track
 * first sounded put a song on screen that could barely be heard yet, under
 * one that was still plainly playing.
 */
internal fun CrossfadeController.startFade() {
    // The DAC can become available while the standby buffers. Never start
    // two simultaneous outputs when exclusive playback takes priority.
    if (BitPerfectOutput.ready.value || BitPerfectOutput.status.value.active) return bail("bit-perfect active")
    val out = outgoing ?: return bail("no outgoing player")
    val into = incoming ?: return bail("no incoming player")
    resetArmRetries()

    into.volume = 0f
    into.playWhenReady = true
    fadeStartedAt = SystemClock.elapsedRealtime()
    nudgeUntil = 0L
    lockCount = 0
    outClock.reset()
    inClock.reset()
    // The incoming player's clock is still settling off its start.
    lockQuietUntil = fadeStartedAt + LOCK_START_MS
    // However the ramp went — a late arm, a slow buffer — the blend starts
    // on the incoming tempo.
    if (rampSteps > 0 && rampStep < rampSteps) {
        rampStep = rampSteps
        out.setPlaybackSpeed((AppSettings.playbackSpeed.value * outgoingPlaybackRate).toFloat())
    }
    outgoingAnalysis = out.currentMediaItem?.let(analysisFor) ?: TrackAnalysis()
    incomingAnalysis = into.currentMediaItem?.let(analysisFor) ?: TrackAnalysis()

    Log.d(TAG, "blend start at cue=${into.currentPosition}ms out=${out.currentPosition}ms")

    // Published before the mix flag, in the same tick: the scrubber shows
    // the old sheen for a mix flag with no blend beside it, and would flash
    // it for a frame otherwise.
    publishBlend(out, into, force = true)
    AppSettings.smartMixInProgress.value = isRealMix()
    if (isRealMix()) publishMixView(out, into)
    // The bar fills to the end through the first half of the blend, which
    // would run straight over the marker for the transition now under way.
    AppSettings.smartTransitionWindow.value = null
    if (render.style == TransitionStyle.DJ_FILTER) {
        lastFilterVariant = render.filterVariant
    }
    phase = CrossfadeController.Phase.FADING
    AutoMixVisualFeed.start(visualGeneration, audioSeconds = 0.0, styleLabel = styleBadgeLabel(render))
}

/**
 * Moves the session onto the incoming player, halfway through the blend.
 *
 * Everything hanging off the session player — queue index, metadata, the
 * notification, the UI, audio focus — flips to the incoming song at the
 * point it becomes the louder of the two. From here [outgoing] is the idle
 * player, still audible, being faded away.
 */
internal fun CrossfadeController.handOff(
    out: ExoPlayer,
    into: ExoPlayer,
    visualAudioSeconds: Double? = null,
    visualEndSeconds: Double? = null,
) {
    if (handedOff) return
    // AutoPlay may have appended to the queue since the standby was loaded
    // with a copy of it — during arming or the first half of the blend,
    // both of which the outgoing player owned — and those tracks would
    // otherwise be lost at the swap.
    reconcileQueue(out, into)

    Log.d(TAG, "handoff at in=${into.currentPosition}ms out=${out.currentPosition}ms")

    // Before the swap, so the listener follows the session rather than
    // firing on a player this class is about to demote.
    listenTo(into)
    handedOff = true
    AutoMixVisualFeed.pending(visualGeneration)?.let { visual ->
        val expected = visualQueue.getOrNull(visual.incoming.armedIndex)
        if (expected == null || into.currentMediaItemIndex != visual.incoming.armedIndex ||
            !sameVisualQueueItem(expected, into.currentMediaItem)
        ) {
            cancelAutoMixVisual()
        } else {
            visualQueue = (0 until into.mediaItemCount).map(into::getMediaItemAt)
            visualCurrentIndex = into.currentMediaItemIndex
        }
    }
    val endOfItemSample = if (visualAudioSeconds == null && AutoMixVisualFeed.pending(visualGeneration) != null) {
        // A hold can hand over between ticks. Sample positions without advancing
        // the interpolated clock used by the faders, before changing session roles.
        val span = effectiveFadeSpan(into)
        val axisMs = if (render.advanced) span * mediaRatio.toFloat() else span.toFloat()
        val elapsed = (into.currentPosition - incomingCueTimeMs).coerceAtLeast(0L).toFloat()
        val remaining = out.duration.takeIf { it != C.TIME_UNSET && it > 0L }?.minus(out.currentPosition)
        val endProgress = remaining?.let { (span - it).toFloat() / span } ?: 0f
        val progress = maxOf(elapsed / axisMs, endProgress).coerceIn(0f, 1f)
        (progress * axisMs / 1000.0) to (axisMs / 1000.0)
    } else null
    onHandoff(out, into)
    val swap = visualAudioSeconds ?: endOfItemSample?.first
    val end = visualEndSeconds ?: endOfItemSample?.second
    if (swap != null && end != null) AutoMixVisualFeed.swap(visualGeneration, swap, end)

    // The outgoing player holds the whole queue too, and a standard
    // crossfade runs right up to its track's natural end — at which point
    // ExoPlayer would do what it always does and advance to the next item,
    // starting the incoming song a second time, on top of itself, out of the
    // player that is supposed to be going quiet. Truncating the queue at the
    // playing item turns that into STATE_ENDED, which [driveFade] already
    // reads as the tail being spent. Safe to discard: [into] is the
    // authoritative queue from here, and this player is retired seconds
    // later anyway.
    //
    // Only seamless because [holdAtEnd] kept this player from reading into
    // the items being removed. Without the hold, a handoff this close to
    // the track's end removes the period its renderers are reading, and
    // Media3 flushes the sink to recover — a break in the track still
    // playing. So an unheld player keeps its queue: it runs on into the
    // incoming song at the very end of its fade, where [ranOn] has it
    // silenced, and [finish] retires it a tick or two later.
    if (heldAtEnd === out && out.mediaItemCount > out.currentMediaItemIndex + 1) {
        out.removeMediaItems(out.currentMediaItemIndex + 1, out.mediaItemCount)
    }
}

/**
 * Copies onto the standby anything appended to the queue while it was
 * arming.
 *
 * AutoPlay extending the queue mid-transition is explicitly allowed — it
 * doesn't change the playing item, so it has never been a reason to drop a
 * blend. Under the old design that was free, because only one player ever
 * held the queue. Now the standby is carrying a copy taken at arm time, and
 * that copy is what survives the swap, so the difference has to be carried
 * across or the appended tracks simply vanish when the roles change.
 *
 * Only a pure append is reconciled. Anything else — a queue replaced, an
 * item removed or moved — changes what the incoming track *is*, and
 * [listener] has already bailed the transition for it.
 */
/**
 * Notifies the controller of a timeline edit on the outgoing queue while a transition may be
 * arming or fading. Edits touching any index up to and including the armed incoming track
 * invalidate what is about to play (e.g., Play Next or removing/moving the incoming track),
 * so we bail cleanly; edits strictly behind the incoming track are carried across at handoff
 * by [reconcileQueue].
 */
internal fun CrossfadeController.onQueueMutatedImpl(firstAffectedIndex: Int) {
    if (phase == CrossfadeController.Phase.IDLE || handedOff) return
    val incomingIndex = incoming?.currentMediaItemIndex
        ?.takeIf { it >= 0 }
        ?: (outgoingItemIndex + 1)
    if (firstAffectedIndex <= incomingIndex) {
        Log.d(TAG, "queue mutated at $firstAffectedIndex (<= incoming $incomingIndex); bailing transition")
        bail()
    }
}

internal fun CrossfadeController.reconcileQueue(out: ExoPlayer, into: ExoPlayer) {
    val intoCurrent = into.currentMediaItemIndex
    val tailStart = intoCurrent + 1
    val outCurrentAtInto = if (intoCurrent in 0 until out.mediaItemCount) out.getMediaItemAt(intoCurrent) else null
    val intoCurrentItem = into.currentMediaItem
    val alignedAtCurrent = outCurrentAtInto != null &&
        intoCurrentItem != null &&
        outCurrentAtInto.mediaId == intoCurrentItem.mediaId &&
        outCurrentAtInto.queueEntryId == intoCurrentItem.queueEntryId
    if (!alignedAtCurrent) {
        val appended = (queuedItemCount until out.mediaItemCount).map { out.getMediaItemAt(it) }
        if (appended.isNotEmpty()) {
            into.addMediaItems(appended)
            Log.d(TAG, "reconciled ${appended.size} appended item(s) onto the incoming player")
        }
        queuedItemCount = out.mediaItemCount
        return
    }
    val desiredTail = (tailStart until out.mediaItemCount).map { out.getMediaItemAt(it) }
    if (QueueShuffle.replaceChanged(into, tailStart, into.mediaItemCount, desiredTail)) {
        Log.d(TAG, "reconciled tail (${desiredTail.size} item(s)) onto the incoming player")
    }
    queuedItemCount = out.mediaItemCount
}

internal fun CrossfadeController.effectiveFadeSpan(player: ExoPlayer): Long {
    val remainingIncoming = player.duration
        .takeIf { it != C.TIME_UNSET && it > 0L }
        ?.minus(incomingCueTimeMs)
        ?.coerceAtLeast(0L)
    val incomingCap = remainingIncoming?.div(3) ?: Long.MAX_VALUE
    return minOf(fadeMs, incomingCap).coerceAtLeast(1L)
}

/**
 * The crossfade proper.
 *
 * Driven off the *incoming* track's position rather than off a clock, so a
 * pause parks the transition where it stands and resuming picks it back up
 * — no timer to reconcile, and neither player left hanging at half volume
 * while the other waits.
 */
internal fun CrossfadeController.driveFade() {
    val out = outgoing ?: return bail()
    val player = incoming ?: return bail()
    // The incoming track gets the same say over the length as the outgoing
    // one did, so a long crossfade into a short track tightens rather than
    // swallowing it. Its duration is often still unknown when the fade
    // starts — the stream is only being opened — so this is read every tick
    // and simply narrows the span once the answer arrives. Capped only by
    // the incoming track's own length, not by [configuredFadeMs] — a Smart
    // Fade plan already sized itself independently of that setting, and
    // may be running with it at zero.
    // Measured from where the incoming track was *cued*, not from zero. A
    // Automix plan can drop it in mid-arrangement, and reading its raw
    // position as elapsed-fade would put a cue at 0:45 instantly past the
    // end of an 8-second fade — finishing the blend on its first tick and
    // landing as an abrupt cut, which is precisely the failure a cued
    // transition is supposed to avoid.
    val span = effectiveFadeSpan(player)
    val elapsed = (inClock.read(player) - incomingCueTimeMs).coerceAtLeast(0.0).toFloat()
    // Advanced: [fadeMs] is outgoing time, and a stretched incoming track
    // covers `rate` times as much of its own timeline in it — unscaled, a
    // 4% stretch finished the blend 4% early and left the incoming drop
    // landing after it rather than on its end.
    val wallSpan = if (render.advanced) span * mediaRatio.toFloat() else span.toFloat()
    val incomingProgress = (elapsed / wallSpan).coerceIn(0f, 1f)
    // Duration/decoder timing can put the real file end ahead of the
    // analysed anchor. In that case the outgoing deck must still reach
    // zero before its final sample instead of remaining loud and appearing
    // to stop. Normally this is zero and incoming timing remains authority.
    // Through [outClock], not the raw report: near the file end this term leads the
    // blend, and the raw position only moves every ~280ms (see [CrossfadeController.PositionClock]). Read
    // raw, the faders and the AutoMix artwork reveal advanced in quarter-second lurches.
    val outRemaining = out.duration.takeIf { it != C.TIME_UNSET && it > 0L }
        ?.minus(outClock.read(out).toLong())
    val endDrivenProgress = outRemaining?.let {
        ((span - it).toFloat() / span).coerceIn(0f, 1f)
    } ?: 0f
    val progress = maxOf(incomingProgress, endDrivenProgress)

    // Before the handoff the session is still the outgoing player, so a
    // failure on the incoming one would otherwise go unheard: its position
    // stops, the blend parks at whatever mix it had reached, and the
    // outgoing track runs out under it.
    if (!handedOff && player.playbackState == Player.STATE_IDLE) return bail()

    // Faders act at the speaker; everything in the DSP chain — the filters
    // and the headroom trim — acts where each sink is writing, its lead
    // ahead of that. So those are aimed at the blend as it will be when the
    // audio they touch is played, each side by its own lead.
    val incomingAt = ((elapsed + tracks.incomingLeadMs()) / wallSpan).coerceIn(0f, 1f)
    val outgoingAt = (progress + tracks.outgoingLeadMs() / span.toFloat()).coerceIn(0f, 1f)

    val rise = mixRise(progress)
    val fall = mixFall(progress)
    // Attenuation-only RMS loudness leveling: only active when per-track normalization
    // (`loudnessGain`) is neutral on both tracks, gliding smoothly back to 1.0 by blend end
    // so the incoming track never clips or jumps when the blend finishes.
    val outId = out.currentMediaItem?.mediaId
    val inId = player.currentMediaItem?.mediaId
    val trackNormActive = (outId != null && abs(loudnessGain(outId) - 1f) > 0.01f) ||
        (inId != null && abs(loudnessGain(inId) - 1f) > 0.01f)
    val outLevelScale = if (!trackNormActive && render.outgoingGainDb < -0.05) {
        10.0.pow(render.outgoingGainDb / 20.0).toFloat().coerceIn(0.5f, 1f)
    } else {
        1f
    }
    val inLevelScale = if (!trackNormActive && render.incomingGainDb < -0.05) {
        val base = 10.0.pow(render.incomingGainDb / 20.0).toFloat().coerceIn(0.5f, 1f)
        // Release attenuation smoothly over the second half of the blend so exit volume is 1.0f.
        val release = ((progress - 0.5f) * 2f).coerceIn(0f, 1f)
        base + (1f - base) * release
    } else {
        1f
    }
    player.volume = (rise * inLevelScale).coerceIn(0f, 1f)
    out.volume = if (ranOn(out)) 0f else (fall * outLevelScale).coerceIn(0f, 1f)
    onBlendHeadroom(
        headroomFor(mixRise(outgoingAt), outgoingLevel(elapsed / wallSpan + tracks.outgoingLeadMs() / span.toFloat(), wallSpan)),
    )
    if (render.phaseLock) holdPhase(out, player, progress)

    // The midpoint, or sooner if the outgoing track is about to run out
    // from under it: until the handoff its queue still runs on past the
    // track, and reaching the end would start the next item — the very
    // song fading in — a second time on the player that is leaving.
    val visualEnd = wallSpan / 1000.0
    val visualTime = progress * wallSpan / 1000.0
    if (!handedOff && (progress >= render.handoffAt || (outRemaining != null && outRemaining <= HANDOFF_GUARD_MS))) {
        if (!mayMoveFocusFresh()) return bail("audio focus could not move")
        handOff(out, player, visualTime, visualEnd)
    }
    AutoMixVisualFeed.advance(visualGeneration, visualTime, visualEnd)
    if (progress >= 1f) AutoMixVisualFeed.complete(visualGeneration)
    publishBlend(out, player)
    if (AppSettings.smartMixInProgress.value || AppSettings.smartMixView.value != null) {
        AppSettings.smartMixProgress.value = progress
    }
    if (AppSettings.smartMixInProgress.value) {
        val outAnalysis = out.currentMediaItem?.let(analysisFor)
        val inAnalysis = player.currentMediaItem?.let(analysisFor)
        publishSmartMixStatus(
            resolveFadeLiveStatus(
                progress = progress,
                style = render.style,
                preset = render.stylePreset,
                bassSwap = render.bassSwap,
                bassSwapFraction = render.swapAt.toFloat(),
                filterActive = render.filterSweep > 0.0,
                vocalClash = render.clash,
                loudnessActive = !trackNormActive && (render.outgoingGainDb < -0.05 || render.incomingGainDb < -0.05),
                outgoingBpm = outAnalysis?.bpm ?: 0.0,
                incomingBpm = inAnalysis?.bpm ?: 0.0,
                harmonicMatch = activeHarmonicMatch(out, player),
            ),
        )
    }
    rideFilters(incomingAt, outgoingAt)

    // Finish when the fade runs its course or its setting is switched off.
    // The outgoing decoder ending is not completion: its final sample may
    // arrive early, and the incoming fader still has to finish rising.
    // Checked against the
    // setting that actually started it — a Automix normally runs with
    // [configuredFadeMs] at zero, and reading that as "turned off" would
    // end every Automix on its first tick.
    val settingSwitchedOff = if (smartFadeActive) {
        !AppSettings.smartFadeEnabled.value
    } else {
        configuredFadeMs() <= 0L
    }
    // An echo out rings past the end of the blend, carried by the outgoing
    // player's own silenced audio, so that player is kept until its tail
    // has been heard out.
    val tailDone = !render.echo || elapsed / wallSpan >= render.echoAt + render.echoTailMs / wallSpan
    val done = (progress >= 1f && tailDone) || settingSwitchedOff
    if (done) {
        if (!handedOff && !mayMoveFocusFresh()) return bail("audio focus could not move")
        // A blend cut short before its midpoint still ends on the incoming
        // track — it is the one playing on, and what [finish] keeps.
        handOff(out, player)
        finish()
    }
}

/**
 * Tells the scrubber where the blend's beats fall, and whether it is moving.
 *
 * The grid comes from whichever side the listener is hearing more of —
 * the outgoing track until the handoff, the incoming one after — at the
 * rate it is actually playing: the listener's speed, and for the incoming
 * side the beatmatch stretch on top. On a beatmatched pair both grids
 * agree anyway; on one that isn't, this follows the dominant track.
 *
 * Computed every fade tick but *published* only when it has moved: the
 * scrubber runs its own beat clock and only leans on this anchor, so
 * re-sending the same grid thirty times a second just wakes every
 * collector for nothing. A new value goes out when the tempo changes, the
 * anchor drifts past [ANCHOR_TOLERANCE_NANOS] — a pause, a stall, the
 * grid moving to the other song — or playback starts or stops.
 */
internal fun CrossfadeController.publishBlend(out: ExoPlayer, into: ExoPlayer, force: Boolean = false) {
    if (!smartFadeActive) return
    val session = if (handedOff) into else out
    val playing = session.isPlaying
    val last = AppSettings.smartMixBlend.value
    // A paused blend's grid is frozen along with its players; re-deriving
    // it against a clock that keeps running would only slide the anchor.
    if (!force && last != null && !playing && !last.playing) return

    // Placed with [beatAt], the grid the phase lock itself steers by: beats
    // counted within the analyzer's downbeat bars, not off one interval from
    // the first beat. That constant grid drifts — a 0.1% tempo error is
    // 180ms three minutes in, a third of a beat, right where a blend runs —
    // so the pulse sat visibly off audio the lock had put exactly on it.
    // The rate is each player's real speed, which includes any phase-lock
    // nudge in flight rather than the stretch it was armed with.
    val sides = if (handedOff) {
        listOf(incomingAnalysis to into, outgoingAnalysis to out)
    } else {
        listOf(outgoingAnalysis to out, incomingAnalysis to into)
    }
    var beatMs = 0f
    var anchor = 0L
    for ((analysis, player) in sides) {
        if (!beatAt(analysis, positionMs(player) / 1000.0)) continue
        val rate = player.playbackParameters.speed.toDouble().takeIf { it > 0.0 } ?: 1.0
        val sinceBeat = beatScratch[0]
        beatMs = (beatScratch[1] * 1000.0 / rate).toFloat()
        anchor = System.nanoTime() - (sinceBeat / rate * 1e9).toLong()
        break
    }
    if (!force && last != null && last.playing == playing && sameGrid(last, beatMs, anchor)) return
    AppSettings.smartMixBlend.value = MixBlend(
        beatMs = beatMs,
        beatAnchorNanos = anchor,
        playing = playing,
    )
}


internal fun CrossfadeController.mixGeometry(): CrossfadeController.MixGeometry {
    val outEnd = fadeEndMs / 1000.0
    val outStart = outEnd - (fadeMs / 1000.0).coerceAtLeast(0.5)
    val ratio = if (render.advanced) mediaRatio else 1.0
    val inStart = incomingCueTimeMs / 1000.0
    return CrossfadeController.MixGeometry(outStart, outEnd, inStart, inStart + (outEnd - outStart) * ratio, ratio)
}


internal fun CrossfadeController.waveFailedRecently(id: String) =
    failedWaveAt[id]?.let { SystemClock.elapsedRealtime() - it < MIX_WAVE_RETRY_MS } == true

/**
 * Decodes both waveforms the mix popup will draw, once the next
 * transition is [MIX_PREFETCH_MS] away. Padded beyond the popup's own
 * context, since the plan can still shift a little before it arms; the
 * popup places each waveform by its time, so the extra is simply offscreen.
 *
 * Only the windows themselves are decoded, never the whole file, and on a
 * background thread long before they are needed: a blend can be over in
 * a few seconds, which is less than a decode deep into a file can take.
 */
internal fun CrossfadeController.prefetchMixWaves(
    outItem: MediaItem,
    inItem: MediaItem,
    outDurationMs: Long,
    inDurationMs: Long,
    outStart: Double,
    outEnd: Double,
    inStart: Double,
    ratio: Double,
    /** Each side on its own: the popup's preview decodes a track as soon as that one is measured. */
    wantOut: Boolean = true,
    wantIn: Boolean = true,
) {
    // Waveforms exist only for the mix view/preview. Decoding both decks
    // for a popup nobody opens wastes two cache reads on every boundary.
    if (!shouldPrefetchMixWaves(AppSettings.smartMixView.value, AppSettings.smartMixPreview.value)) return
    val span = (outEnd - outStart).coerceAtLeast(0.5)
    val pad = span * MIX_VIEW_CONTEXT + MIX_PREFETCH_PAD_SECONDS
    val outFrom = (outStart - pad).coerceAtLeast(0.0)
    val outTo = outEnd + pad
    val inFrom = (inStart - pad * ratio).coerceAtLeast(0.0)
    val inTo = inStart + (span + pad) * ratio
    val pair = "${outItem.mediaId}->${inItem.mediaId}"
    if (mixWavePair != null && mixWavePair != pair) failedWaveAt.clear()
    val outReady = !wantOut || waveFailedRecently(outItem.mediaId) ||
        outgoingWave?.covers(outItem.mediaId, outFrom + MIX_PREFETCH_PAD_SECONDS, outTo - MIX_PREFETCH_PAD_SECONDS) == true
    val inReady = !wantIn || waveFailedRecently(inItem.mediaId) ||
        incomingWave?.covers(inItem.mediaId, inFrom + MIX_PREFETCH_PAD_SECONDS, inTo - MIX_PREFETCH_PAD_SECONDS) == true
    if (outReady && inReady) return
    if (mixViewJob?.isActive == true && mixWavePair == pair) return
    mixViewJob?.cancel()
    mixWavePair = pair
    pendingWaveIds.clear()
    if (!outReady) pendingWaveIds += outItem.mediaId
    if (!inReady) pendingWaveIds += inItem.mediaId
    republishWaves()
    mixViewJob = scope.launch {
        suspend fun wave(item: MediaItem, durationMs: Long, from: Double, to: Double): CrossfadeController.DeckWave? =
            withContext(Dispatchers.IO) {
                val began = SystemClock.elapsedRealtime()
                val bins = ((to - from) * MIX_WAVE_BINS_PER_SECOND).toInt().coerceIn(64, MIX_WAVE_MAX_BINS)
                val bands = runCatching { mixWaveform(item, durationMs, from, to, bins) }
                    .onFailure { Log.w(TAG, "mix waveform failed for ${item.mediaId}", it) }
                    .getOrNull()
                Log.d(
                    TAG,
                    "mix waveform ${item.mediaId} " +
                        String.format(Locale.ROOT, "%.1f-%.1fs", from, to) +
                        ": ${if (bands == null) "none" else "ok"} in ${SystemClock.elapsedRealtime() - began}ms",
                )
                bands?.let { CrossfadeController.DeckWave(item.mediaId, from, to, it) }
            }
        if (!outReady) {
            outgoingWave = wave(outItem, outDurationMs, outFrom, outTo)
            if (outgoingWave == null) failedWaveAt[outItem.mediaId] = SystemClock.elapsedRealtime()
            pendingWaveIds -= outItem.mediaId
            republishWaves()
        }
        if (!inReady) {
            incomingWave = wave(inItem, inDurationMs, inFrom, inTo)
            if (incomingWave == null) failedWaveAt[inItem.mediaId] = SystemClock.elapsedRealtime()
            pendingWaveIds -= inItem.mediaId
            republishWaves()
        }
    }
}

/** Puts whatever waveforms have arrived into the views the popup can be showing. */
internal fun CrossfadeController.republishWaves() {
    AppSettings.smartMixView.value?.let { AppSettings.smartMixView.value = withWaves(it, mixViewIds) }
    AppSettings.smartMixPreview.value?.let { AppSettings.smartMixPreview.value = withWaves(it, mixPreviewIds) }
}

/** [view] with the decoded waveforms of [ids] in, and each deck marked while its own is still coming. */
internal fun CrossfadeController.withWaves(view: MixTransitionView, ids: Pair<String, String>?): MixTransitionView {
    fun MixDeck.with(wave: CrossfadeController.DeckWave?, id: String?): MixDeck {
        val decoded = if (wave != null && wave.mediaId == id) {
            withWave(wave.bands.low, wave.bands.mid, wave.bands.high, wave.from, wave.to)
        } else {
            this
        }
        return decoded.withDecoding(id != null && id in pendingWaveIds)
    }
    return view.withDecks(
        view.outgoing.with(outgoingWave, ids?.first),
        view.incoming.with(incomingWave, ids?.second),
    )
}


/**
 * Lays the next transition out for a mix popup opened by hand between
 * blends: the same decks, frame and faders the blend will show, from the
 * plan as it stands. Only while the popup is up — nobody else reads it —
 * and its waveforms are decoded now rather than [MIX_PREFETCH_MS] out,
 * because someone is looking.
 *
 * A side still being measured goes out flagged and without numbers, and
 * the popup draws a skeleton for it; the frame it sits in may still move
 * as that measurement lands.
 */
internal fun CrossfadeController.publishMixPreview(
    currentItem: MediaItem,
    nextItem: MediaItem,
    duration: Long,
    nextDuration: Long,
    currentAnalysis: TrackAnalysis,
    nextAnalysis: TrackAnalysis,
    state: SmartAnalysis,
    plan: TransitionPlan,
    advanced: Boolean,
) {
    if (!AppSettings.mixViewOpen.value || AppSettings.smartMixView.value != null) return
    mixPreviewAt = SystemClock.elapsedRealtime()
    val outStart = plan.transitionStart
    val outEnd = maxOf(plan.transitionEnd, outStart + 0.5)
    val inStart = plan.incomingCueTime
    val ratio = plan.incomingPlaybackRate / plan.outgoingPlaybackRate.coerceAtLeast(0.01)
    val geometry = CrossfadeController.MixGeometry(outStart, outEnd, inStart, inStart + (outEnd - outStart) * ratio, ratio)
    val currentAnalysing = state.current == TrackAnalysisState.WAITING || state.current == TrackAnalysisState.ANALYSING
    val nextAnalysing = state.next == TrackAnalysisState.WAITING || state.next == TrackAnalysisState.ANALYSING
    val beatSeconds = if (currentAnalysis.isUsable) plan.beatSeconds else 0.0
    val beats = if (beatSeconds > 0) (geometry.outSpan / beatSeconds).roundToInt() else 0

    // Before the waveforms, so a decode that starts now is marked on the decks below.
    prefetchMixWaves(
        currentItem, nextItem, duration, nextDuration, outStart, outEnd, inStart, ratio,
        wantOut = currentAnalysis.isUsable,
        wantIn = nextAnalysis.isUsable,
    )

    val ids = currentItem.mediaId to nextItem.mediaId
    val key = "${ids.first}|${ids.second}|${round(outStart * 20)}|${round(outEnd * 20)}|${round(inStart * 20)}|" +
        "$beats|$currentAnalysing|$nextAnalysing|${currentAnalysis.bpm}|${nextAnalysis.bpm}|" +
        "${currentAnalysis.key}|${nextAnalysis.key}|${plan.transitionStyle}|${plan.bassSwap}"
    if (key == mixPreviewKey && mixPreviewIds == ids && AppSettings.smartMixPreview.value != null) return
    mixPreviewKey = key

    // The plan's own fader curves, through the same code the blend will
    // ride them with. Swapped in and straight back out on this thread:
    // [render] is only read by the blend, and no blend is running while
    // there is a plan to preview.
    val planned = renderFor(plan, advanced)
    val running = render
    render = planned
    val samples = MIX_VIEW_FADER_POINTS
    val wallSpan = (plan.fadeMs * if (planned.advanced) ratio else 1.0).toFloat()
    val fadeOut: FloatArray
    val fadeIn: FloatArray
    try {
        fadeOut = FloatArray(samples) { outgoingLevel(it / (samples - 1f), wallSpan).coerceIn(0f, 1f) }
        fadeIn = FloatArray(samples) { mixRise(it / (samples - 1f)).coerceIn(0f, 1f) }
    } finally {
        render = running
    }

    fun deck(item: MediaItem, analysis: TrackAnalysis, durationMs: Long, analysing: Boolean, from: Double, to: Double) = MixDeck(
        title = item.mediaMetadata.title?.toString().orEmpty(),
        artist = item.mediaMetadata.artist?.toString().orEmpty(),
        artworkUrl = ArtworkContentProvider.resolveOriginal(
            item.mediaMetadata.artworkUri,
            item.mediaMetadata.extras?.getString(EXTRA_ORIGINAL_ARTWORK_URI),
        ),
        bpm = if (analysis.isUsable) analysis.bpm else 0.0,
        key = if (analysis.isUsable) analysis.key else "",
        durationMs = durationMs.takeIf { it > 0L } ?: (analysis.duration * 1000).roundToLong(),
        waveStart = from,
        waveEnd = to,
        analysing = analysing,
    )

    mixPreviewIds = ids
    AppSettings.smartMixPreview.value = withWaves(
        MixTransitionView(
            outgoing = deck(currentItem, currentAnalysis, duration, currentAnalysing, geometry.outFrom, geometry.outTo),
            incoming = deck(nextItem, nextAnalysis, nextDuration, nextAnalysing, geometry.inFrom, geometry.inTo),
            outStart = outStart,
            outEnd = outEnd,
            inStart = geometry.inStart,
            inEnd = geometry.inEnd,
            beats = beats,
            beatMarks = beatMarks(currentAnalysis, outStart, outEnd, beatSeconds),
            fadeOut = fadeOut,
            fadeIn = fadeIn,
            bassSwapAt = when {
                plan.transitionStyle == TransitionStyle.DJ_FILTER &&
                    plan.filterVariant == FilterTransitionVariant.BASS_HANDOFF -> planned.filterSwapAtF
                planned.bassSwap -> planned.swapAtF
                else -> -1f
            },
        ),
        ids,
    )
}

/**
 * Lets the preview go once the popup is closed, a blend has taken over, or
 * nothing has planned the pair for a while — the queue ran out, a party
 * started, Automix was switched off. Only between blends: arming plans
 * nothing, and the preview is still the right picture until the blend
 * replaces it.
 */
internal fun CrossfadeController.expireMixPreview() {
    if (AppSettings.smartMixPreview.value == null) return
    val stale = phase == CrossfadeController.Phase.IDLE && SystemClock.elapsedRealtime() - mixPreviewAt > MIX_PREVIEW_STALE_MS
    if (AppSettings.mixViewOpen.value && AppSettings.smartMixView.value == null && !stale) return
    AppSettings.smartMixPreview.value = null
    mixPreviewIds = null
    mixPreviewKey = ""
}

/** Beats inside [outStart]..[outEnd] on [analysis]'s grid, as fractions of it, for the popup's grid lines. */
internal fun CrossfadeController.beatMarks(analysis: TrackAnalysis, outStart: Double, outEnd: Double, beatSeconds: Double): FloatArray {
    if (beatSeconds <= 0) return FloatArray(0)
    val span = outEnd - outStart
    val anchor = analysis.downbeats.lastOrNull { it <= outStart } ?: outStart
    val first = anchor + ceil((outStart - anchor) / beatSeconds) * beatSeconds
    return generateSequence(first) { it + beatSeconds }
        .takeWhile { it <= outEnd + 1e-6 }
        .map { ((it - outStart) / span).toFloat() }
        .toList().toFloatArray()
}

/**
 * Lays the blend just started out for the mix popup: both tracks' cards,
 * where the overlap sits on each timeline, its beats and the faders it
 * will ride, with whichever waveforms have already been decoded.
 */
internal fun CrossfadeController.publishMixView(out: ExoPlayer, into: ExoPlayer) {
    val plan = planInFlight ?: return
    val outItem = out.currentMediaItem ?: return
    val inItem = into.currentMediaItem ?: return
    val geometry = mixGeometry()
    val outStart = geometry.outStart
    val outEnd = geometry.outEnd
    val outSpan = geometry.outSpan
    val beatSeconds = plan.beatSeconds
    val beats = if (beatSeconds > 0) (outSpan / beatSeconds).roundToInt() else 0
    val marks = beatMarks(outgoingAnalysis, outStart, outEnd, beatSeconds)
    val wallSpan = (fadeMs * if (render.advanced) mediaRatio else 1.0).toFloat()
    val samples = MIX_VIEW_FADER_POINTS
    val fadeOut = FloatArray(samples) { outgoingLevel(it / (samples - 1f), wallSpan).coerceIn(0f, 1f) }
    val fadeIn = FloatArray(samples) { mixRise(it / (samples - 1f)).coerceIn(0f, 1f) }

    fun deck(item: MediaItem, player: ExoPlayer, analysis: TrackAnalysis, from: Double, to: Double) = MixDeck(
        title = item.mediaMetadata.title?.toString().orEmpty(),
        artist = item.mediaMetadata.artist?.toString().orEmpty(),
        artworkUrl = ArtworkContentProvider.resolveOriginal(
            item.mediaMetadata.artworkUri,
            item.mediaMetadata.extras?.getString(EXTRA_ORIGINAL_ARTWORK_URI),
        ),
        bpm = analysis.bpm,
        key = analysis.key,
        durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
            ?: (analysis.duration * 1000).roundToLong(),
        waveStart = from,
        waveEnd = to,
    )

    AppSettings.smartMixProgress.value = 0f
    mixViewIds = outItem.mediaId to inItem.mediaId
    // The blend is the picture from here; a popup opened on the plan moves onto it.
    AppSettings.smartMixPreview.value = null
    mixPreviewIds = null
    mixPreviewKey = ""
    AppSettings.smartMixView.value = MixTransitionView(
        outgoing = deck(outItem, out, outgoingAnalysis, geometry.outFrom, geometry.outTo),
        incoming = deck(inItem, into, incomingAnalysis, geometry.inFrom, geometry.inTo),
        outStart = outStart,
        outEnd = outEnd,
        inStart = geometry.inStart,
        inEnd = geometry.inEnd,
        beats = beats,
        beatMarks = marks,
        fadeOut = fadeOut,
        fadeIn = fadeIn,
        bassSwapAt = when {
            render.style == TransitionStyle.DJ_FILTER && render.filterVariant == FilterTransitionVariant.BASS_HANDOFF ->
                render.filterSwapAtF
            render.bassSwap -> render.swapAtF
            else -> -1f
        },
    )
    republishWaves()
}

internal fun CrossfadeController.clearMixView() {
    mixViewJob?.cancel()
    mixViewJob = null
    mixWavePair = null
    mixViewIds = null
    outgoingWave = null
    incomingWave = null
    pendingWaveIds.clear()
    failedWaveAt.clear()
    AppSettings.smartMixView.value = null
}

/** Whether [beatMs] and [anchor] describe the grid [last] already published, to within a tick's jitter. */
internal fun CrossfadeController.sameGrid(last: MixBlend, beatMs: Float, anchor: Long): Boolean {
    if (beatMs <= 0f || last.beatMs <= 0f) return beatMs <= 0f && last.beatMs <= 0f
    if (abs(beatMs - last.beatMs) > beatMs * TEMPO_TOLERANCE) return false
    val beatNanos = (beatMs * 1_000_000.0).toLong().coerceAtLeast(1L)
    // Distance between the two anchors, the short way round one beat.
    val offset = Math.floorMod(anchor - last.beatAnchorNanos, beatNanos)
    return minOf(offset, beatNanos - offset) <= ANCHOR_TOLERANCE_NANOS
}

/**
 * Starts [CrossfadeController.Phase.SLEEP_FADE]: the track playing right now is faded to
 * silence on its own, over `fade` ms — the same span a real transition
 * into the next track would have spent on this side of the blend — and
 * then paused.
 *
 * Deliberately not [begin] with a no-op standby. [begin] loads the queue
 * onto the idle player and starts it silently so it is ready to take over
 * at the handoff; none of that should happen here; there is no handoff
 * coming, and preparing a second decoder just to throw it away the moment
 * the fade ends wastes exactly the work this exists to skip.
 */
internal fun CrossfadeController.beginSleepFadeOut(fade: Long) {
    val out = active()
    sleepFadeMs = fade.coerceAtLeast(1L)
    sleepFadeStartPositionMs = out.currentPosition
    sleepFadeStartGain = out.volume
    outgoing = out
    incoming = null
    handedOff = false
    Log.d(TAG, "sleep timer due: fading out over ${fade}ms instead of transitioning")
    phase = CrossfadeController.Phase.SLEEP_FADE
}

/**
 * The fade-out proper. Mirrors [driveFade]'s curve on the outgoing side —
 * same [fallGain], same position-driven progress — but there is no
 * incoming track to weigh it against, so the span is simply [sleepFadeMs].
 */
internal fun CrossfadeController.driveSleepFade() {
    val out = outgoing ?: return finishSleepFade()
    // The listener turned the timer off mid-fade — nothing left to do but
    // hand the track back at full volume and let ordinary transition
    // logic resume next tick.
    val outItem = out.currentMediaItem
    if (!SleepTimer.shouldStopAfter(outItem?.mediaId, outItem?.queueEntryId)) {
        out.volume = 1f
        outgoing = null
        phase = CrossfadeController.Phase.IDLE
        return
    }
    val elapsed = (out.currentPosition - sleepFadeStartPositionMs).coerceAtLeast(0L)
    val progress = (elapsed.toFloat() / sleepFadeMs).coerceIn(0f, 1f)
    out.volume = sleepFadeStartGain * fallGain(progress)
    val done = progress >= 1f ||
        out.playbackState == Player.STATE_ENDED ||
        out.playbackState == Player.STATE_IDLE
    if (done) finishSleepFade()
}

/** Pauses the track the fade-out was run on and retires the timer that asked for it. */
internal fun CrossfadeController.finishSleepFade() {
    outgoing?.pause()
    outgoing?.volume = 1f
    SleepTimer.cancel()
    outgoing = null
    phase = CrossfadeController.Phase.IDLE
}

/** Ramps the outgoing track away rather than cutting it, so an interruption has no click in it. */
internal fun CrossfadeController.driveBail() {
    val leaving = leavingOnBail()
    if (leaving == null) {
        finish()
        return
    }
    val progress = (SystemClock.elapsedRealtime() - bailStartedAt).toFloat() / BAIL_MS
    if (progress < 1f) {
        val fall = if (leaving === outgoing && ranOn(leaving)) 0f else bailFromGain * fallGain(progress)
        leaving.volume = fall
        onBlendHeadroom(headroomFor(1f, fall))
        return
    }
    finish()
}


// ---- The loop mix -------------------------------------------------------
//
// Automix's top rung (see [LoopMix]): both songs loop instrumental bars
// while one tempo ramps from the outgoing song's to the incoming one's,
// rendered inside the outgoing player's sink by [LoopMixRenderer] so the
// takeover is sample-exact and the two decks can't drift apart. Tried
// before any blend; a pair it can't do (no grid, no instrumental bars, a
// video, a source-backed copy, a speed other than 1x) gets the planner's
// blend, filter mix or crossfade exactly as before.

