package com.music.bitchord.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import androidx.glance.appwidget.GlanceAppWidgetManager
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.TurntableStyle
import com.music.bitchord.playback.session.WidgetPublisher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The pictures on the deck, and which of its layouts they go in. */
internal class DeckFrame(
    val state: DeckState,
    val base: Bitmap,
    val arm: Bitmap,
    val art: RecordArt,
    /** Set while this frame is a change of record. */
    val oldArt: RecordArt? = null,
)

/** Everything [VinylWidget] draws. Immutable: a new one replaces the last. */
internal class VinylWidgetModel(
    val snapshot: MediaWidgetSnapshot,
    val style: TurntableStyle,
    val deck: DeckFrame,
)

/**
 * Works out what the vinyl widgets show, and tells Glance when it changes.
 *
 * One at a time and only ever the newest: a fresh request abandons the one before
 * it, so holding Next loads one cover and changes one record, not ten.
 */
internal object VinylWidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val requests = Channel<Context>(Channel.CONFLATED)

    @Volatile
    private var model: VinylWidgetModel? = null

    /** Set when the launcher has likely dropped the turning. See [onResized]. */
    @Volatile
    private var respin = false
    private var resizeJob: Job? = null

    /** When the last movement is over. One is never cut off by the next. */
    @Volatile
    private var settlesAt = 0L

    init {
        scope.launch {
            requests.receiveAsFlow().collectLatest { context ->
                // A failure costs one redraw, never the collector.
                runCatching { update(context) }.onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    android.util.Log.w("VinylWidget", "Update failed", it)
                }
            }
        }
    }

    /** Redraws for a change of look or movement, whether it came from a screen or from a restored backup. */
    @OptIn(FlowPreview::class)
    fun followSettings(context: Context) {
        val app = context.applicationContext
        scope.launch {
            combine(
                AppSettings.turntableStyle, AppSettings.turntableMotion, AppSettings.reduceAnimation, ::Triple,
            ).drop(1).debounce(SETTINGS_SETTLE_MS).collect { refresh(app) }
        }
    }

    /** Redraws every vinyl widget, if there are any. Returns at once. */
    fun refresh(context: Context) {
        requests.trySend(context.applicationContext)
    }

    /**
     * A launcher takes a widget off the screen to resize it, and Android ends a view's
     * animation there. The new size is the only word of it that reaches us, and comes
     * many times over in one drag.
     */
    @Synchronized
    fun onResized(context: Context) {
        val app = context.applicationContext
        resizeJob?.cancel()
        resizeJob = scope.launch {
            delay(RESIZE_SETTLE_MS)
            respin = true
            refresh(app)
        }
    }

    /**
     * What to draw for a widget nothing has been worked out for yet: just placed, or
     * the first thing to wake this process. Only what is at hand; [refresh] brings the cover.
     */
    fun current(context: Context): VinylWidgetModel = model ?: run {
        refresh(context)
        val snapshot = liveSnapshot(context)
        val height = VinylWidgetArt.deckHeightPx(context)
        val style = AppSettings.turntableStyle.value
        val state = nextDeck(null, snapshot.mediaId, snapshot.phase, WidgetMotion.STILL)
        val art = VinylWidgetArt.peekRecord(height, style.record, snapshot.artworkUrl, snapshot.mediaId)
            ?: VinylWidgetArt.record(height, style.record, snapshot.artworkUrl, snapshot.mediaId, null)
        frame(snapshot, style, height, state, art)
    }

    /** The model stays: it is what the widgets are showing, and the next change lifts its record off. */
    fun trimMemory() = VinylWidgetArt.clear()

    private suspend fun update(context: Context) {
        val ids = runCatching {
            AppWidgetManager.getInstance(context)
                .getAppWidgetIds(ComponentName(context, VinylWidgetReceiver::class.java))
        }.getOrNull()
        if (ids == null || ids.isEmpty()) {
            WidgetMotionMonitor.stop(context)
            model = null
            return
        }
        val snapshot = liveSnapshot(context)
        val style = AppSettings.turntableStyle.value
        val height = VinylWidgetArt.deckHeightPx(context)
        WidgetMotionMonitor.watch(context, snapshot.phase != PlaybackPhase.STOPPED)

        var shown = model
        // A seek or a hiccup is over before a real record would have slowed down.
        if (snapshot.phase == PlaybackPhase.BUFFERING &&
            shown?.deck?.state?.phase == PlaybackPhase.PLAYING &&
            shown.snapshot.mediaId == snapshot.mediaId
        ) {
            shown = pushControls(context, ids, shown, snapshot)
            delay(BUFFERING_HOLD_MS)
        }

        val record = style.record
        val url = snapshot.artworkUrl
        coroutineScope {
            val loading = async {
                VinylWidgetArt.peekRecord(height, record, url, snapshot.mediaId)
                    ?: VinylWidgetArt.record(
                        height, record, url, snapshot.mediaId,
                        withTimeoutOrNull(COVER_TIMEOUT_MS) { VinylWidgetArt.cover(context, url) },
                    )
            }
            // The text and buttons answer now and the record follows with its cover. One update does
            // for both when the cover is at hand, which it nearly always is.
            var art = withTimeoutOrNull(AT_HAND_MS) { loading.await() }
            val settling = settlesAt - SystemClock.elapsedRealtime()
            if (art == null || settling > 0) {
                shown = shown?.let { pushControls(context, ids, it, snapshot) }
                art = art ?: withTimeoutOrNull(COVER_PATIENCE_MS) { loading.await() }
                delay(settlesAt - SystemClock.elapsedRealtime())
            }

            val before = shown?.deck?.state
            val next = nextDeck(before, snapshot.mediaId, snapshot.phase, WidgetMotionMonitor.allowed(context))
            val state = if (respin && next.variant == before?.variant) next.copy(variant = next.variant.restarted()) else next
            respin = false
            val ready = art ?: VinylWidgetArt.record(height, record, url, snapshot.mediaId, null)
            push(context, ids, frame(snapshot, style, height, state, ready, shown?.deck))
            if (art == null) {
                val full = loading.await()
                val now = model
                // Filled in where it lies, without changing the record again.
                if (full.hasCover && now != null) {
                    push(context, ids, frame(snapshot, style, height, now.deck.state, full, now.deck))
                }
            }
        }
    }

    /** New text and buttons over the record already there. */
    private suspend fun pushControls(
        context: Context,
        ids: IntArray,
        shown: VinylWidgetModel,
        snapshot: MediaWidgetSnapshot,
    ): VinylWidgetModel {
        if (shown.snapshot == snapshot) return shown
        return VinylWidgetModel(snapshot, shown.style, shown.deck).also { push(context, ids, it) }
    }

    private suspend fun push(context: Context, ids: IntArray, next: VinylWidgetModel) {
        // Not to be abandoned half way: the model has to be what was last sent.
        withContext(NonCancellable) {
            val before = model
            if (before != null && before.sameAs(next)) return@withContext
            val moved = before?.deck?.state?.variant != next.deck.state.variant
            model = next
            val manager = GlanceAppWidgetManager(context)
            for (id in ids) runCatching { VinylWidget.update(context, manager.getGlanceIdBy(id)) }
            if (moved) settlesAt = SystemClock.elapsedRealtime() + settleMs(next.deck.state.variant)
        }
        // Before Android 12 a launcher rebuilds the deck on every update, and would change the record
        // again for each Like. So the next one is sent with the plain layout.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && next.deck.state.variant != next.deck.state.variant.settled()) {
            scope.launch {
                delay(settlesAt - SystemClock.elapsedRealtime())
                val now = model ?: return@launch
                if (now !== next) return@launch
                val state = now.deck.state.copy(variant = now.deck.state.variant.settled())
                model = VinylWidgetModel(
                    now.snapshot, now.style, DeckFrame(state, now.deck.base, now.deck.arm, now.deck.art),
                )
            }
        }
    }

    private fun settleMs(variant: DeckVariant): Long = when {
        variant.change -> CHANGE_MS
        variant == DeckVariant.REST || variant == DeckVariant.TURN -> 0L
        else -> ARM_MS
    }

    private fun frame(
        snapshot: MediaWidgetSnapshot,
        style: TurntableStyle,
        heightPx: Int,
        state: DeckState,
        art: RecordArt,
        before: DeckFrame? = null,
    ): VinylWidgetModel {
        // The record lifted off is the one that was on, and stays so for as long as that layout is shown.
        val oldArt = when {
            !state.variant.change || before == null -> null
            before.state.variant == state.variant -> before.oldArt
            else -> before.art
        }
        return VinylWidgetModel(
            snapshot, style,
            DeckFrame(
                state = state,
                base = VinylWidgetArt.base(heightPx),
                arm = VinylWidgetArt.arm(heightPx, down = state.phase == PlaybackPhase.PLAYING),
                art = art,
                oldArt = oldArt,
            ),
        )
    }

    private fun VinylWidgetModel.sameAs(other: VinylWidgetModel): Boolean =
        snapshot == other.snapshot && style == other.style && deck.state == other.deck.state &&
            deck.art.record === other.deck.art.record

    /**
     * What was last saved, less any claim that it is playing once nothing is left to play it.
     * Android may stop ReChord without warning, and then nobody wrote "paused".
     */
    private fun liveSnapshot(context: Context): MediaWidgetSnapshot {
        val saved = MediaWidgetSnapshot.load(context)
        return if (WidgetPublisher.alive) saved else saved.copy(isPlaying = false, phase = PlaybackPhase.STOPPED)
    }

    /** Long enough to find a picture that is already drawn or on the device. */
    private const val AT_HAND_MS = 120L

    /** How long the old record is left on for the new one's cover. Past it, a plain label goes on. */
    private const val COVER_PATIENCE_MS = 2_500L
    private const val COVER_TIMEOUT_MS = 10_000L
    private const val BUFFERING_HOLD_MS = 500L
    private const val SETTINGS_SETTLE_MS = 250L
    private const val RESIZE_SETTLE_MS = 600L

    /** As long as res/anim/widget_vinyl_arm_change and widget_vinyl_arm_land. */
    private const val CHANGE_MS = 1_300L
    private const val ARM_MS = 450L
}
