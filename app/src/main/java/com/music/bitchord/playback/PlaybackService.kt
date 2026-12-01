package com.music.bitchord.playback

import android.app.ActivityManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.widget.Toast
import android.os.Bundle
import android.os.SystemClock
import com.music.bitchord.data.AppDiagnostics
import android.util.Log
import android.util.LruCache
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.core.net.toUri
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.datasource.DataSpec
import androidx.media3.session.CommandButton
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.music.bitchord.playback.audio.DspChain
import com.music.bitchord.playback.cast.CastController
import com.music.bitchord.playback.cast.CastPlayback
import com.music.bitchord.playback.cast.Speakers
import com.music.bitchord.playback.cast.CastStream
import com.music.bitchord.playback.audio.PrecisionAudioSink
import com.music.bitchord.playback.dsd.DsdExtractorsFactory
import com.music.bitchord.playback.audio.bitperfect.BitPerfectAudioSink
import com.music.bitchord.playback.audio.bitperfect.BitPerfectOutput
import com.music.bitchord.playback.audio.bitperfect.UsbHandback
import com.music.bitchord.playback.output.AudioErrorRecovery
import com.music.bitchord.playback.output.OutputCoordinator
import com.music.bitchord.playback.output.MeasuredStream
import com.music.bitchord.playback.output.OutputRouter
import com.music.bitchord.playback.output.BluetoothLossGuard
import com.music.bitchord.playback.output.OutputTriggers
import com.music.bitchord.playback.output.PlayerRebuilder
import com.music.bitchord.playback.audio.bitperfect.BitPerfectRoutingSink
import com.music.bitchord.playback.audio.bitperfect.DacVolume
import com.music.bitchord.playback.audio.bluetooth.BluetoothAudioTracker
import com.music.bitchord.MainActivity
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.R
import com.music.bitchord.data.OfflinePlaylists
import com.music.bitchord.data.canvas.CanvasRepository
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.lyrics.EmbeddedLyrics
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.lyrics.LyricsRepository
import com.music.bitchord.data.lyrics.LyricsSource
import com.music.bitchord.data.lyrics.lyricsArtist
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.model.QueueTier
import com.music.bitchord.data.sources.SourceRegistry
import com.music.bitchord.download.Downloads
import java.util.concurrent.ConcurrentHashMap
import com.music.bitchord.data.Http
import com.music.bitchord.auth.SignedIn
import com.music.bitchord.data.LikeState
import com.music.bitchord.data.NerdStats
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.innertube.PlaybackTracker
import com.music.bitchord.data.stats.ListeningRecorder
import com.music.bitchord.data.innertube.PlayerClient
import com.music.bitchord.data.innertube.StreamResolver
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.remote.RemoteArtworkStore
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.BitPerfectMode
import com.music.bitchord.data.settings.permits
import com.music.bitchord.data.sources.SourceKind
import com.music.bitchord.playback.smart.AutomixAnalysisSource
import com.music.bitchord.playback.smart.VersionAudioAligner
import com.music.bitchord.ui.player.discardBlockedAutoMixAmbient
import com.music.bitchord.ui.player.prefetchAutoMixArtwork
import com.music.bitchord.widget.MediaWidget
import com.music.bitchord.widget.MediaWidgetSnapshot
import com.music.bitchord.wear.WearBridge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import java.util.Locale
import com.music.bitchord.playback.render.FfmpegFallbackRenderersFactory
import com.music.bitchord.playback.session.SessionPlayer
import com.music.bitchord.playback.recovery.PermanentAwareLoadErrorPolicy
import com.music.bitchord.playback.resolve.measure
import com.music.bitchord.playback.presence.ScrobblePresence
import com.music.bitchord.playback.lyrics.SessionLyrics
import com.music.bitchord.playback.library.AutoBrowseCatalog
import com.music.bitchord.playback.audio.SessionDsp
import com.music.bitchord.playback.session.AudioEffectSessionAdvertiser
import com.music.bitchord.playback.resolve.PlaybackStreamResolver
import com.music.bitchord.playback.diagnostics.NerdStatsPublisher
import com.music.bitchord.playback.cache.ReadAheadController
import com.music.bitchord.playback.progress.ProgressReporter
import com.music.bitchord.playback.queue.SessionQueue
import com.music.bitchord.playback.queue.saveQueueSnapshot
import com.music.bitchord.playback.queue.saveQueueSnapshotImmediately
import com.music.bitchord.playback.queue.saveBoundedContextSnapshot
import com.music.bitchord.playback.queue.beginRadioQueue
import com.music.bitchord.playback.queue.savePlaybackState
import com.music.bitchord.playback.queue.restoreLastQueue
import com.music.bitchord.playback.queue.restoreBoundedQueueOrLast
import com.music.bitchord.playback.queue.invalidateQueueUndo
import com.music.bitchord.playback.queue.checkQueueUndoValidity
import com.music.bitchord.playback.queue.isQueueUndoRestoring
import com.music.bitchord.playback.queue.toggleShuffleFromSession
import com.music.bitchord.playback.queue.applyDeferredBoundedQueueEdit
import com.music.bitchord.playback.queue.resetAutoplayRadio
import com.music.bitchord.playback.queue.scheduleBoundedContextTopUp
import com.music.bitchord.playback.queue.syncBoundedContextCursor
import com.music.bitchord.playback.queue.rebuildBoundedContextAfterParty
import com.music.bitchord.playback.queue.loadAutoplayForCurrentTrack
import com.music.bitchord.playback.queue.refreshAutoplayIfQueueEmpty
import com.music.bitchord.playback.queue.autoplayEnabled
import com.music.bitchord.playback.queue.stashAutoplayTracks
import com.music.bitchord.playback.queue.restoreAutoplayTracks
import com.music.bitchord.playback.cast.RemoteSpeaker
import com.music.bitchord.playback.library.LibraryCallback
import com.music.bitchord.playback.session.SessionCommands
import com.music.bitchord.playback.library.MEDIA_RECENTS_ID
import com.music.bitchord.playback.library.MEDIA_PLAYLISTS_ID
import com.music.bitchord.playback.library.MEDIA_QUICK_PICKS_ID
import com.music.bitchord.playback.library.MEDIA_LIKED_ID
import com.music.bitchord.playback.library.MEDIA_MORE_ID
import com.music.bitchord.playback.upgrade.QualityUpgradeController
import com.music.bitchord.playback.upgrade.QualityUpgradeControllerHost


/** Session command used by the media notification's and the 4×1 widget's Favorite button. */
/** How long the service may stay in the foreground, paused, while the watch plays. */
private const val WATCH_SESSION_FOREGROUND_MS = 6 * 60 * 60 * 1000L

/**
 * App-side gate for explicit quality retries.
 *
 * Automatic upgrades never pass through this object. Returning the remaining
 * wait rather than a Boolean gives the log enough information to distinguish
 * a deliberate throttle from a search which failed to start.
 */
internal class ManualUpgradeThrottle(private val cooldownMs: Long) {
    private var lastAcceptedAtMs: Long? = null

    @Synchronized
    fun tryAcquire(nowMs: Long): Long {
        val previous = lastAcceptedAtMs
        if (previous != null) {
            val remaining = cooldownMs - (nowMs - previous)
            if (remaining > 0) return remaining
        }
        lastAcceptedAtMs = nowMs
        return 0L
    }
}


/** A full first page for an explicitly requested station. */
private const val INITIAL_STATION_TRACKS = 24

/**
 * How long a version switch will sit on a not-yet-downloaded opening before
 * it gives up on the head — [com.music.bitchord.playback.AudioCache.awaitAnalysisHead]
 * both starts the fetch and waits on it, so this is the wait a listener sees
 * with the bar running. Shared by the two heads, which are fetched in
 * parallel, so it bounds the pair rather than being paid twice.
 */
private const val ALIGNMENT_HEAD_TIMEOUT_MS = 20_000L

/**
 * How long the cross-correlation itself may take once both heads are on disk.
 * It is pure computation over two forty-five second windows, so a run that
 * takes this long has run into contention rather than hard work, and the
 * caller swaps without a shift instead of holding the track any longer.
 *
 * The margin exists because a result that arrives *after* this deadline is
 * discarded whole: the field log showed a measurement succeed 10 ms past a
 * tighter budget, and the swap still went out with no shift even though the
 * offset had been computed and cached. Better a longer bar than a wrong
 * second.
 */
private const val ALIGNMENT_MEASURE_TIMEOUT_MS = 30_000L

private fun Song.canStartStation(): Boolean =
    videoId.isNotBlank() &&
        !videoId.startsWith("content://") &&
        !videoId.startsWith("file://")

/**
 * Background playback via Media3. A [MediaLibraryService] gives us the media
 * notification, lockscreen/Bluetooth controls, and Android Auto surface for
 * free; UI processes attach with a MediaController.
 *
 * Queue items carry a `bitchord://watch?v=<videoId>` URI. The actual stream
 * URL is resolved lazily by [ResolvingDataSource] the moment ExoPlayer opens
 * the item — stream URLs expire after a few hours, so resolving at play time
 * (on Media3's loader thread, hence runBlocking is safe) keeps queues valid.
 *
 * A single ExoPlayer owns the queue and backs the session for the service's
 * whole life; [CrossfadeController] rides on top of it as volume automation.
 */
@UnstableApi
class PlaybackService : MediaLibraryService() {

    private var mediaSession: MediaLibrarySession? = null
    private val runtime = Runtime.getRuntime()
    private val memoryBudget by lazy {
        PlaybackMemoryBudget(runtime.maxMemory(), getSystemService(ActivityManager::class.java)?.isLowRamDevice == true)
    }
    private val songCache by lazy { LruCache<String, Song>(memoryBudget.browseCacheEntries) }
    private val bitPerfectPlayerTokens = mutableMapOf<ExoPlayer, Any>()
    private val bufferControls = mutableMapOf<ExoPlayer, PlaybackBufferControl>()
    private var qualityCheckPlayer: ExoPlayer? = null

    private fun usedHeapBytes(): Long = runtime.totalMemory() - runtime.freeMemory()

    private fun memoryUnderPressure(): Boolean = memoryBudget.isUnderPressure(usedHeapBytes())

    private fun recordPlaybackMemory(reason: String) {
        val active = bufferControls[player]?.allocatedBytes ?: 0
        val standby = bufferControls[spare]?.allocatedBytes ?: 0
        val quality = bufferControls[qualityCheckPlayer]?.allocatedBytes ?: 0
        val output = AudioOutputStatus.current.value
        AppDiagnostics.record(
            "Playback memory ($reason): heap ${usedHeapBytes()}/${runtime.maxMemory()} B, " +
                "active $active B, standby $standby B, quality $quality B, " +
                "route ${output.routeKind.name}, " +
                "transport ${output.transportType.name}, mode ${configuredBitPerfectMode.name}",
        )
    }

    private fun releaseBufferedPlayer(target: ExoPlayer) {
        bitPerfectPlayerTokens.remove(target)
        if (bufferControls.remove(target) == null) return
        if (qualityCheckPlayer === target) qualityCheckPlayer = null
        target.release()
    }

    private fun updatePlayerBufferRoles(outgoing: ExoPlayer, incoming: ExoPlayer) {
        bufferControls[outgoing]?.role = PlaybackBufferRole.STANDBY
        bufferControls[incoming]?.role = PlaybackBufferRole.ACTIVE
    }

    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private val bluetoothTracker by lazy { BluetoothAudioTracker(this) }
    private var currentAudioInputFormat: Format? = null

    private val outputRouter: OutputRouter by lazy {
        OutputRouter(
            context = this,
            audioManager = audioManager,
            bluetooth = bluetoothTracker,
            players = { listOfNotNull(player, spare) },
            inputFormat = { currentAudioInputFormat },
            measure = { format ->
                val measured = format.measure()
                MeasuredStream(measured.sampleRateHz, measured.channels, measured.bitDepth)
            },
            onRouteKind = { bluetoothLoss.onRoute(it == AudioRouting.Kind.BLUETOOTH) },
        )
    }
    @Volatile private var measuredOutputSource: Pair<String, Format>? = null
    /**
     * The player the session is on. Swaps with [spare] at every crossfade — see
     * [adoptPlayer] — so anything reading it must read it *now* rather than
     * capturing it.
     */
    private var player: ExoPlayer? = null

    /**
     * The idle player. Between transitions it holds nothing; to arm one,
     * [CrossfadeController] loads it with the queue positioned on the incoming
     * track.
     */
    private var spare: ExoPlayer? = null

    private var crossfade: CrossfadeController? = null

    /**
     * What the players currently in hand were built for.
     *
     * Read at construction rather than per buffer because it decides whether
     * Media3 may open a float AudioTrack at all, which cannot be changed under
     * a running renderer. Moving the setting therefore rebuilds both players.
     */
    private var configuredFloatOutput = false
    private var configuredBitPerfectMode = BitPerfectMode.OFF
    private val outputCoordinator: OutputCoordinator by lazy { OutputCoordinator(scope, outputHost) }
    private val audioErrorRecovery = AudioErrorRecovery(SystemClock::elapsedRealtime)

    /** Counts output changes asked for. */
    private var outputRevision = 0

    /** A device or pick has changed, so earlier output failures no longer count. */
    /**
     * Applies the route again, unless the players are being replaced: a rebuild
     * applies it to the new ones when it starts them.
     */
    private fun refreshRoute() {
        if (!playerRebuilder.isBusy) outputRouter.apply()
    }

    private fun forgetOutputFailures() {
        outputRouter.useSystemOutput = false
        audioErrorRecovery.reset()
    }

    private val playerRebuilder: PlayerRebuilder<ExoPlayer, MediaItem> by lazy { PlayerRebuilder(rebuildHost) }

    private val outputHost = object : OutputCoordinator.Host {
        override fun isSettled() = crossfade?.isTransitioning() != true && !upgrade.qualityUpgradeFadeActive &&
            versionSwapJob?.isActive != true

        override suspend fun stopSettling() {
            versionSwapJob?.cancel()
            if (upgrade.qualityUpgradeFadeActive) upgrade.upgradeJob?.cancel()
            versionSwapJob?.join()
            while (upgrade.qualityUpgradeFadeActive) delay(16L)
        }

        override fun needsRebuild() = outputRouter.floatOutput() != configuredFloatOutput

        override fun reroute() {
            refreshRoute()
            // A player an earlier output failure stopped gets another go here.
            player?.takeIf(::stoppedByOutput)?.prepare()
        }

        override suspend fun rebuild() = playerRebuilder.rebuild()

        override fun onFailure(error: Exception) {
            AppDiagnostics.record("Output change failed", error)
        }
    }

    private val bluetoothLoss = BluetoothLossGuard(
        bluetoothListed = {
            audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                ?.any { AudioRouting.kindOf(it.type) == AudioRouting.Kind.BLUETOOTH } == true
        },
        pause = {
            playerRebuilder.onPlayIntent(false)
            player?.pause()
        },
    )

    private val outputTriggers: OutputTriggers by lazy {
        OutputTriggers(
            context = this,
            scope = scope,
            audioManager = audioManager,
            router = outputRouter,
            bluetooth = bluetoothTracker,
            bluetoothLoss = bluetoothLoss,
            listener = object : OutputTriggers.Listener {
                override fun onDevicesChanging() {
                    queue.queueUndoRouteRevision++
                    queue.invalidateQueueUndo()
                }

                override fun forgetOutputFailures() = this@PlaybackService.forgetOutputFailures()

                override fun request(rebuild: Boolean) = requestOutputReconfiguration(rebuild)

                override fun reroute() = refreshRoute()
            },
        )
    }

    private fun stoppedByOutput(target: Player): Boolean {
        val error = target.playerError ?: return false
        return target.playbackState == Player.STATE_IDLE && AudioErrorRecovery.isOutputError(error.errorCode)
    }

    /** The output failed, not the track: no cache, retry budget or skip is spent on it. */
    private fun recoverFromOutputError(failed: ExoPlayer) {
        val step = audioErrorRecovery.next()
        if (step == AudioErrorRecovery.Step.STOP) return
        val failedOn = outputRevision
        scope.launch {
            delay(RECOVERY_DELAY_MS)
            // A newer output change reroutes and prepares the player itself.
            if (failedOn != outputRevision || failed !== player || !stoppedByOutput(failed)) return@launch
            // A new round of failures begins with the wanted output again.
            outputRouter.useSystemOutput = step == AudioErrorRecovery.Step.SYSTEM_DEFAULT
            refreshRoute()
            failed.prepare()
        }
    }

    /** Automix's DSP analyzer — see [com.music.bitchord.playback.smart.TrackAnalyzer]. */
    private val trackAnalyzer = com.music.bitchord.playback.smart.TrackAnalyzer(this, AudioCache)

    /** Shared with the crossfade's tail player, so both read the same disk cache. */
    private var mediaSourceFactory: DefaultMediaSourceFactory? = null

    /** Last sampled position of the playing track, in seconds. */
    private var lastPositionSeconds = 0L

    /** When the current track was chosen, for the time-to-first-audio log. */
    private var trackSelectedAt: Long? = null

    /**
     * The last track that actually made a sound, which is how [recoverFrom]
     * tells "this never started" from "this died in the middle".
     *
     * Deliberately a mediaId rather than a flag that gets cleared on every
     * transition. A retry *is* a seek, so a transition fires for it — the same
     * trap [recoveries] fell into — and a flag cleared there would make a track
     * that failed twenty seconds in look like a track that never began, which is
     * precisely the case that must not be skipped past. Holding the id instead
     * means the queue moving to a different track invalidates it for free, and
     * nothing has to be cleared anywhere.
     *
     * The one thing it is deliberately wrong about: a track played earlier in
     * the session and returned to — by repeat-one, by the previous button —
     * still counts as audible, so a later failure to start it is only retried
     * and not skipped. That errs towards leaving the listener where they are,
     * which is the safe direction for a queue.
     */
    private var audibleMediaId: String? = null

    /**
     * How many tracks in a row have been skipped for a plain playback error,
     * reset the moment anything actually plays — see [MAX_CONSECUTIVE_SKIPS].
     */
    private var consecutiveErrorSkips = 0

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private val effectSession by lazy { AudioEffectSessionAdvertiser(this) }

    private val dsp: SessionDsp = SessionDsp(scope) { player }

    private val nerdStats: NerdStatsPublisher by lazy {
        NerdStatsPublisher(this, scope, { player }, { currentAudioInputFormat })
    }

    private val readAhead: ReadAheadController by lazy { ReadAheadController(scope, nerdStats, readAheadHost) }

    private val readAheadHost: ReadAheadController.Host = object : ReadAheadController.Host {
        override val player: ExoPlayer?
            get() = this@PlaybackService.player
        override val spare: ExoPlayer?
            get() = this@PlaybackService.spare
        override val upgradeLengthSlackMs: Long
            get() = upgrade.upgradeLengthSlackMs

        override fun isBlending() = crossfade?.isTransitioning() == true

        override fun isSwappingVersion() = versionSwapJob?.isActive == true

        override fun swapVersion(replacement: MediaItem) = smoothSwapCurrentTrackVersion(replacement)

        override fun cancelStaleUpgrade() = upgrade.cancelStaleUpgradeJob()

        override fun lookForBetterCopy(player: ExoPlayer) = upgrade.lookForBetterCopy(player)

        override fun replaceWithYouTube(
            item: MediaItem,
            playbackUri: Uri,
            position: Long,
            keepComplete: Boolean,
            why: String,
        ) = this@PlaybackService.replaceWithYouTube(item, playbackUri, position, keepComplete, why)
    }

    private val progress: ProgressReporter by lazy { ProgressReporter(scope, speakers, nerdStats, progressHost) }

    private val progressHost: ProgressReporter.Host = object : ProgressReporter.Host {
        override val player: ExoPlayer?
            get() = this@PlaybackService.player
        override var lastPositionSeconds: Long
            get() = this@PlaybackService.lastPositionSeconds
            set(value) {
                this@PlaybackService.lastPositionSeconds = value
            }

        override fun memoryUnderPressure() = this@PlaybackService.memoryUnderPressure()

        override fun recordMemoryPressure() = recordPlaybackMemory("pressure")

        override fun savePlaybackState(player: ExoPlayer) = queue.savePlaybackState(player)

        override fun lookForBetterCopy(player: ExoPlayer) = upgrade.lookForBetterCopy(player)
    }

    private val queue: SessionQueue by lazy { SessionQueue(this, scope, queueHost) }

    private val queueHost: SessionQueue.Host = object : SessionQueue.Host {
        override val player: ExoPlayer?
            get() = this@PlaybackService.player
        override val crossfade: CrossfadeController?
            get() = this@PlaybackService.crossfade
        override val mediaSession: MediaLibrarySession?
            get() = this@PlaybackService.mediaSession
        override val partySync: PartySync?
            get() = this@PlaybackService.partySync
        override val versionSwapJob: Job?
            get() = this@PlaybackService.versionSwapJob
        override val outputRouter: OutputRouter
            get() = this@PlaybackService.outputRouter
        override val castPlayback: CastPlayback
            get() = this@PlaybackService.castPlayback
        override val watchSpeaker: RemoteSpeaker
            get() = this@PlaybackService.watchSpeaker
        override val speakers: Speakers
            get() = this@PlaybackService.speakers

        override fun refreshCustomLayouts() = this@PlaybackService.refreshCustomLayouts()
    }

    private val libraryHost: LibraryCallback.Host = object : LibraryCallback.Host {
        override val mediaSession: MediaLibrarySession?
            get() = this@PlaybackService.mediaSession
        override val player: ExoPlayer?
            get() = this@PlaybackService.player
        override val partySync: PartySync?
            get() = this@PlaybackService.partySync
        override val castPlayback: CastPlayback
            get() = this@PlaybackService.castPlayback
        override val carControllers: MutableSet<MediaSession.ControllerInfo>
            get() = this@PlaybackService.carControllers

        override fun canLike(item: MediaItem?) = this@PlaybackService.canLike(item)

        override fun refreshCustomLayouts() = this@PlaybackService.refreshCustomLayouts()

        override fun startStationFromSession() = this@PlaybackService.startStationFromSession()

        override fun swapVersion(replacement: MediaItem, onSwapCommitted: (() -> Unit)?) =
            smoothSwapCurrentTrackVersion(replacement, onSwapCommitted)

        override fun revertCurrentToOriginal() = this@PlaybackService.revertCurrentToOriginal()

        override fun swapCurrentToVersion(args: Bundle) = this@PlaybackService.swapCurrentToVersion(args)

        override fun toggleFavorite(videoId: String) = toggleFavoriteFromNotification(videoId)

        override fun upgradeQualityNow() = upgrade.upgradeQualityNow()
    }

    private val upgrade: QualityUpgradeController by lazy { QualityUpgradeController(upgradeHost) }

    private val upgradeHost: QualityUpgradeControllerHost = object : QualityUpgradeControllerHost {
        override val context: Context
            get() = this@PlaybackService

        override val scope: CoroutineScope
            get() = this@PlaybackService.scope

        override var player: ExoPlayer?
            get() = this@PlaybackService.player
            set(value) {
                this@PlaybackService.player = value
            }

        override var spare: ExoPlayer?
            get() = this@PlaybackService.spare
            set(value) {
                this@PlaybackService.spare = value
            }

        override val crossfade: CrossfadeController?
            get() = this@PlaybackService.crossfade

        override val mediaSession: MediaLibrarySession?
            get() = this@PlaybackService.mediaSession

        override val bitPerfectPlayerTokens: MutableMap<ExoPlayer, Any>
            get() = this@PlaybackService.bitPerfectPlayerTokens

        override val bufferControls: MutableMap<ExoPlayer, PlaybackBufferControl>
            get() = this@PlaybackService.bufferControls

        override var qualityCheckPlayer: ExoPlayer?
            get() = this@PlaybackService.qualityCheckPlayer
            set(value) {
                this@PlaybackService.qualityCheckPlayer = value
            }

        override var currentAudioInputFormat: Format?
            get() = this@PlaybackService.currentAudioInputFormat
            set(value) {
                this@PlaybackService.currentAudioInputFormat = value
            }

        override val mediaSourceFactory: DefaultMediaSourceFactory?
            get() = this@PlaybackService.mediaSourceFactory

        override var swappingMediaId: String?
            get() = this@PlaybackService.swappingMediaId
            set(value) {
                this@PlaybackService.swappingMediaId = value
            }

        override val versionSwapJob: Job?
            get() = this@PlaybackService.versionSwapJob

        override val playerRebuilder: PlayerRebuilder<ExoPlayer, MediaItem>
            get() = this@PlaybackService.playerRebuilder

        override val dsp: SessionDsp
            get() = this@PlaybackService.dsp

        override val nerdStats: NerdStatsPublisher
            get() = this@PlaybackService.nerdStats

        override val queue: SessionQueue
            get() = this@PlaybackService.queue

        override val catalog: AutoBrowseCatalog
            get() = this@PlaybackService.catalog

        override val castPlayback: CastPlayback
            get() = this@PlaybackService.castPlayback

        override val playbackListener: Player.Listener
            get() = this@PlaybackService.playbackListener

        override val formatListener: AnalyticsListener
            get() = this@PlaybackService.formatListener

        override fun memoryUnderPressure(): Boolean =
            this@PlaybackService.memoryUnderPressure()

        override fun recordPlaybackMemory(reason: String): Unit =
            this@PlaybackService.recordPlaybackMemory(reason)

        override fun releaseBufferedPlayer(target: ExoPlayer): Unit =
            this@PlaybackService.releaseBufferedPlayer(target)

        override fun updatePlayerBufferRoles(outgoing: ExoPlayer, incoming: ExoPlayer): Unit =
            this@PlaybackService.updatePlayerBufferRoles(outgoing, incoming)

        override fun refreshRoute(): Unit =
            this@PlaybackService.refreshRoute()

        override fun newSessionPlayer(player: Player, crossfade: CrossfadeController): SessionPlayer =
            this@PlaybackService.newSessionPlayer(player, crossfade)

        override fun refreshCustomLayouts(): Unit =
            this@PlaybackService.refreshCustomLayouts()

        override fun adoptFormatOf(incoming: ExoPlayer): Unit =
            this@PlaybackService.adoptFormatOf(incoming)

        override fun adoptPlayer(outgoing: ExoPlayer, incoming: ExoPlayer): Unit =
            this@PlaybackService.adoptPlayer(outgoing, incoming)

        override fun setSessionOwner(target: ExoPlayer, owns: Boolean): Unit =
            this@PlaybackService.setSessionOwner(target, owns)

        override fun publishWidgetState(playing: Boolean?): Unit =
            this@PlaybackService.publishWidgetState(playing)

        override fun playbackLoadControl(role: PlaybackBufferRole): PlaybackBufferControl =
            this@PlaybackService.playbackLoadControl(role)
    }

    private val lyrics: SessionLyrics by lazy {
        SessionLyrics(this, scope, { player }, { crossfade?.loopPositionMs() })
    }

    private val catalog: AutoBrowseCatalog by lazy {
        AutoBrowseCatalog(this, scope, songCache) { mediaSession }
    }

    private val presence: ScrobblePresence by lazy { ScrobblePresence(this, scope) { player } }

    /**
     * The stream resolver the player's own data source runs, kept so a Cast
     * receiver can be handed the URL it would have produced — see
     * [resolveForCast]. Null until [onCreate] has built it.
     */
    private var streamResolver: ResolvingDataSource.Resolver? = null

    /**
     * What plays on a Cast receiver, when the music is on one. The phone's
     * player keeps the queue and is held paused; this is what the session
     * player answers with in the meantime. See [CastPlayback].
     */
    private val castPlayback = CastPlayback(
        scope = scope,
        localPlayer = { player },
        resolve = ::resolveForCast,
        say = { message -> Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show() },
    )

    /**
     * The BitChord watch app as the speaker — the same model as Cast: the phone
     * keeps the queue paused, the watch plays it and owns the clock. See
     * [WearBridge.createSpeaker].
     */
    private val watchSpeaker by lazy {
        WearBridge.createSpeaker(this, scope, localPlayer = { player }, onChanged = { publishWidgetState() })
    }

    /** Every remote speaker, as the one the session player reports. */
    private val speakers by lazy { Speakers(listOf(castPlayback, watchSpeaker)) }

    /**
     * Binds playback to a Listen Together party, when there is one.
     *
     * Here rather than in the UI because a party has to outlive the app
     * being backgrounded and the screen going off — see [PartySync].
     */
    private var partySync: PartySync? = null


    private var favoriteActionJob: Job? = null
    private var stationActionJob: Job? = null

    /**
     * Everything the service books against the player it is currently on.
     *
     * A field rather than an anonymous object registered once, because the
     * session moves between two players at every crossfade — see [adoptPlayer]
     * — and this has to move with it. It is attached to exactly one player at a
     * time: the one [player] names.
     */

    private val playbackListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            val activePlayer = this@PlaybackService.player ?: return
            if (player === activePlayer) effectSession.update(activePlayer)
            if (player === activePlayer) {
                queue.queueUndoMutationSettled?.complete(Unit)
                queue.queueUndoRestoreBatch?.takeIf { it.matches(activePlayer) }?.settled?.complete(Unit)
            }
            queue.checkQueueUndoValidity()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // The player this fired on, which is by definition the one the
            // session is currently pointed at.
            val exoPlayer = player ?: return
            // The only number that describes what a listener actually
            // waits through. Every other timing in this app measures one
            // leg of getting a track started — a resolve, a client walk, an
            // extraction — and a leg being fast has repeatedly turned out
            // to say nothing about whether sound arrived quickly, because
            // the legs that were measured were the ones running in the
            // background for tracks nobody was waiting on.
            if (isPlaying) {
                trackSelectedAt?.let {
                    TrackLog.d(
                        "BitChord",
                        "TIMING first audio: ${SystemClock.elapsedRealtime() - it}ms since track selected",
                        about = exoPlayer.currentMediaItem?.mediaId,
                    )
                    trackSelectedAt = null
                }
                // Sound is out of the speaker, so whatever happens to this track
                // from here is a failure mid-song. Also the one thing that can
                // say the queue is not simply unplayable end to end.
                audibleMediaId = exoPlayer.currentMediaItem?.mediaId
                consecutiveErrorSkips = 0
            }
            if (isPlaying) registerCurrentPlay()
            // Nothing to read ahead for while paused, and a pause is often
            // the last thing that happens before the process goes idle.
            if (isPlaying) readAhead.prefetchAround(exoPlayer) else readAhead.cancelPrefetch()
            if (isPlaying) upgrade.lookForBetterCopy(exoPlayer)
            queue.savePlaybackState(exoPlayer)
            // Not strictly needed for the glyph — onPlayWhenReadyChanged has
            // already flipped that — but this is where hasNext/hasPrevious and
            // the artwork are known to be settled.
            publishWidgetState()

            // The listening record has to be told a pause happened, not merely
            // stop being told about play: its sampler measures the gap between
            // ticks, and an unclosed one across a pause is an afternoon on the
            // lock screen arriving as an afternoon of listening.
            if (!isPlaying) ListeningRecorder.onStopped()

            presence.onPlayingChanged(isPlaying, exoPlayer)
            if (isPlaying) lyrics.start() else lyrics.stop()
        }

        /**
         * The one callback the home-screen widget can be driven from.
         *
         * `onIsPlayingChanged` is too late by seconds: this app resolves a
         * stream before it can buffer one, and for a YouTube track that means a
         * NewPipe extraction, all of which happens with `isPlaying` still false.
         * A widget keyed on that answers a tap on play by leaving the play glyph
         * exactly where it was — the control reads as broken, and the obvious
         * response is to tap it again. `playWhenReady` flips on the command, not
         * on the audio, which is what the media notification shows too.
         */
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // The audio controller may use an end-of-item hold to hand off late.
            if (!playWhenReady && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                crossfade?.cancelAutoMixVisual()
            }
            // Something started the phone's own player while a receiver is the
            // speaker — an internal path, since the session player's door
            // already sends a listener's play to the receiver. The phone goes
            // quiet again and the receiver is asked instead.
            if (playWhenReady) player?.let(speakers::onLocalStartedPlaying)
            publishWidgetState(playing = playWhenReady)
            // The only place the *reason* can be read. A party has to tell a
            // pause the listener asked for from one another app imposed, and
            // [Player] does not keep the answer around to be asked later.
            partySync?.onPlayWhenReadyChanged(playWhenReady, reason)
        }

        /**
         * A seek is the one change to a playing track that no other callback
         * reports, and the only one Discord cannot work out for itself: its bar
         * is drawn from two absolute instants, so moving the playhead without
         * sending new ones leaves the profile counting down from where the
         * listener no longer is.
         */
        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            val exoPlayer = player ?: return
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                queue.invalidateQueueUndo()
                presence.pushIfPlaying(exoPlayer)
                lyrics.update()
                // The watch extrapolates its progress ring from the last
                // position it was given, the same way Discord does.
                WearBridge.republish(this@PlaybackService, exoPlayer)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            queue.invalidateQueueUndo()
            // The player this fired on, which is by definition the one the
            // session is currently pointed at.
            val exoPlayer = player ?: return
            // A quality swap replaces the playing item, which Media3
            // reports here as a playlist change — indistinguishable, from
            // this callback's point of view, from the queue moving on. It
            // is not the queue moving on: it is the same song, at the same
            // position, from a better source. Letting the bookkeeping below
            // run for it scrobbled the track twice, wrote a second history
            // entry, resubmitted it to ListenBrainz and closed out its
            // play count mid-play — all of which happened, and all of which
            // are invisible until someone reads their listening history.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
                mediaItem?.mediaId != null &&
                mediaItem.mediaId == swappingMediaId
            ) {
                swappingMediaId = null
                return
            }

            // A receiver, if it is the speaker, is put on whatever became
            // current — or it is the one that moved, and this is the phone
            // catching up, which [CastPlayback] tells apart by track.
            // A queue inverse loads the receiver explicitly with the saved clock/play state.
            // Do not let the ordinary transition path race it with a zero-position load.
            if (!queue.isQueueUndoRestoring(exoPlayer)) speakers.onLocalTransition(mediaItem, reason)

            // No crossfade case to allow for here any more. A blended advance
            // never reaches this callback — the incoming track starts as the
            // *first* item of the other player — so it is booked by
            // [adoptPlayer] instead, and what is left arriving here is only ever
            // ExoPlayer moving the queue on by itself, a repeat, or a skip.
            onTrackBecameCurrent(
                mediaItem,
                previousEnded = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT,
                reason = reason,
            )
            // Prune consumed USER_QUEUE entries when playback enters CONTEXT,
            // keeping the timeline clean and ensuring REPEAT_MODE_ALL loops only CONTEXT items.
            if (!queue.isQueueUndoRestoring(exoPlayer)) QueueCoordinator.consumePlayedUserQueue(exoPlayer)

            // The queue moving on by itself. Nobody pressed anything, but it
            // is still this device deciding what the party plays next, and no
            // other path reports it: an automatic advance never passes through
            // the session wrapper. A skip does pass through it, and is reported
            // there; publishing is debounced, so being told twice costs nothing.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                partySync?.onLocalIntent()
            }
            queue.autoplayLoadJob?.cancel()
            queue.autoplayLoadJob = null
            queue.autoplaySeed = null
            queue.loadAutoplayForCurrentTrack()
            lyrics.load()
            if (exoPlayer.isPlaying) lyrics.start()
            refreshCustomLayouts()
        }

        /**
         * A failed stream is not a failed track: nothing else in this
         * service ever calls [Player.prepare] again, so before this
         * existed a single read error left the player in `STATE_IDLE` for
         * good. The notification kept the song on it, the play button kept
         * being pressed, and nothing happened — which is exactly what a
         * broken app looks like from the outside.
         */
        override fun onPlayerError(error: PlaybackException) {
            recordPlaybackMemory("error")
            AppDiagnostics.record("Playback error ${error.errorCode}", error)
            crossfade?.cancelAutoMixVisual()
            // The player this fired on, which is by definition the one the
            // session is currently pointed at.
            val exoPlayer = player ?: return
            recoverFrom(error, exoPlayer)
        }

        // Nothing follows the last track, so there is no transition to
        // pause on — the queue simply runs out and the timer is spent.
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_IDLE) crossfade?.cancelAutoMixVisual()
            // The player this fired on, which is by definition the one the
            // session is currently pointed at.
            val exoPlayer = player ?: return
            if (state == Player.STATE_ENDED) {
                if (SleepTimer.afterTrack.value) exoPlayer.pause()
                SleepTimer.cancel()
                // The queue ran dry, so no transition will ever close the last
                // track out. Without this its history entry keeps whatever
                // watchtime the 30-second sampler happened to have reported and
                // is never marked finished — so the one play most likely to be
                // a full, deliberate listen is the one recorded as abandoned.
                PlaybackTracker.onPlaybackFinished(lastPositionSeconds)
                lastPositionSeconds = 0
                presence.onQueueEnded(exoPlayer)
                // A missed/empty AutoPlay response can let the last queued
                // track finish before anything is appended. There will be no
                // item transition to run the ordinary refill path, so give the
                // still-enabled empty queue another chance here.
                queue.refreshAutoplayIfQueueEmpty()
            }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            queue.invalidateQueueUndo()
            val previous = queue.lastRepeatMode
            queue.lastRepeatMode = repeatMode
            // Repeat can also be changed through the media session (headsets, widgets,
            // other controllers). Persist those changes, not just taps in Now Playing.
            // A listening party can impose its own mode; don't replace the local choice.
            if (!ListenTogether.state.value.inParty &&
                AppSettings.repeatMode.value != repeatMode
            ) {
                AppSettings.setRepeatMode(repeatMode)
            }
            speakers.onLocalRepeatChanged(repeatMode)
            player?.let { WearBridge.republish(this@PlaybackService, it) }
            // Repeat-one makes the "next" track this one again.
            player?.let { dsp.followQueue(it) }
            // Repeat-all loops the queue as it stands; AutoPlay's tracks are the
            // opposite of that — an endless supply of new ones — so they come
            // back out first, and native REPEAT_MODE_ALL then wraps a plain
            // queue exactly as it should. [loadAutoplayForCurrentTrack] leaves
            // it alone for as long as repeat-all stays on.
            //
            // Done here rather than in the UI that used to do it because this is
            // the only place that sees the *previous* mode, and taking the
            // tracks back is only half the job: they have to go in again when
            // the loop ends, or a listener who cycles repeat on and straight
            // back off is left with a queue that simply stops after the playing
            // track.
            when {
                repeatMode == Player.REPEAT_MODE_ALL -> {
                    queue.stashAutoplayTracks()
                    // A bounded context may retain physical history before its
                    // final current item. Materialise the logical next cycle
                    // before native repeat-all can wrap into that history.
                    // The scheduler defers this append while crossfade owns
                    // the players and applies it at settlement.
                    if (queue.boundedContextWindow != null) queue.scheduleBoundedContextTopUp()
                }
                previous == Player.REPEAT_MODE_ALL -> queue.restoreAutoplayTracks()
            }
            // Turning repeat-all back off can leave the current item at the end
            // of the queue, which is the same trigger as a normal transition.
            queue.loadAutoplayForCurrentTrack()
        }

        /**
         * AutoPlay appends to the queue after the transition that ran it
         * dry, so the track to read ahead for often only exists once the
         * timeline has changed.
         */
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            // The player this fired on, which is by definition the one the
            // session is currently pointed at.
            val exoPlayer = player ?: return
            queue.checkQueueUndoValidity()
            // Whether or not it is playing: a held video buffers until this answers.
            readAhead.convertVideosAround(exoPlayer)
            if (exoPlayer.isPlaying) readAhead.prefetchAround(exoPlayer)
            // A queue edit can change what follows gaplessly, and the loudness
            // stage switches to that track on its own at the boundary.
            dsp.followQueue(exoPlayer)
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                crossfade?.checkAutoMixVisualTimeline(exoPlayer)
                speakers.onLocalQueueChanged()
                queue.saveQueueSnapshot(exoPlayer)
                refreshCustomLayouts()
                // Queue edits can remove AutoPlay's whole tail while leaving
                // its old seed memoized. Detect that state at its source and
                // make the current track eligible for a fresh load.
                queue.refreshAutoplayIfQueueEmpty()
            }
        }
    }

    /** Registered alongside [playbackListener], and moved with it. */
    private val formatListener = object : AnalyticsListener {
        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            // Taken off the event's own window rather than off the player,
            // so it names the track this format arrived for even if the
            // queue has moved on again since. See [audioFormatFor].
            nerdStats.audioFormatFor = eventTime.mediaId()
            // Ground truth for a real-device listening test: this is the
            // renderer's own Format, straight off the decoder with none of
            // the app's caching/upgrade logic in between, so it's the one
            // line that can prove a "hi-res" session never quietly slid
            // onto a lower-rate stream mid-track. `adb logcat -s DECODE:I`.
            val measured = format.measure()
            val khz = measured.sampleRateHz
                ?.let { "%.1fkHz".format(Locale.ROOT, it / 1000.0) } ?: "?kHz"
            val kbps = format.bitrate.takeIf { it > 0 }
                ?.let { "${it / 1000}kbps" } ?: "bitrate n/a"
            val depth = measured.bitDepth?.let { "${it}-bit" } ?: "?-bit"
            val channels = measured.channels?.let { "${it}ch" } ?: "?ch"
            TrackLog.i(
                "DECODE",
                "$nerdStats.audioFormatFor <- ${format.sampleMimeType} $khz $kbps $depth $channels",
                about = nerdStats.audioFormatFor,
            )
            dsp.activeTrackIsDolbyAtmos = NerdStats.isDolbyAtmosMime(format.sampleMimeType)
            dsp.applySpatialAudioEnabled()
            nerdStats.publishNerdStats()
            currentAudioInputFormat = format
            measuredOutputSource = nerdStats.audioFormatFor?.let { it to format }
            refreshRoute()
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            AudioOutputStatus.publishDecoder(decoderName)
            TrackLog.i(
                "AUDIO_OUT",
                "decoder=$decoderName initialized in ${initializationDurationMs}ms",
                about = eventTime.mediaId(),
            )
        }

        override fun onAudioTrackInitialized(
            eventTime: AnalyticsListener.EventTime,
            audioTrackConfig: AudioSink.AudioTrackConfig,
        ) {
            AudioOutputStatus.publishAudioTrack(
                encoding = audioTrackConfig.encoding,
                sampleRateHz = audioTrackConfig.sampleRate,
                bufferSize = audioTrackConfig.bufferSize,
                channelCount = Integer.bitCount(audioTrackConfig.channelConfig),
                mediaId = eventTime.mediaId(),
            )
            TrackLog.i(
                "AUDIO_OUT",
                "AudioTrack ${audioTrackConfig.sampleRate}Hz encoding=${audioTrackConfig.encoding}",
                about = eventTime.mediaId(),
            )
        }

    }

    /**
     * Which track an analytics event is about, taken off the event's own window.
     *
     * The player has moved on by the time some of these arrive — a format
     * change for the outgoing track lands after the transition — so its
     * `currentMediaItem` names the wrong one. The event carries the timeline it
     * was raised against, which does not.
     */
    private fun AnalyticsListener.EventTime.mediaId(): String? = timeline
        .takeIf { windowIndex < it.windowCount }
        ?.getWindow(windowIndex, Timeline.Window())
        ?.mediaItem
        ?.mediaId

    override fun onCreate() {
        super.onCreate()

        if (com.music.bitchord.data.innertube.Innertube.cookie == null) {
            com.music.bitchord.data.innertube.Innertube.cookie = com.music.bitchord.auth.AuthStore(this).cookie
        }

        // First, because everything below assumes it is standing up fresh and
        // one of the two ways this service starts does not give it that.
        //
        // A cold start runs in a new process, where the session-scoped state
        // these two hold is empty anyway. A *warm* one doesn't: closing the app
        // destroys the service while Android keeps the process to reuse, so
        // without this a second service inherits the first one's idea of what
        // was playing and what has already been asked about. That cost the
        // reported bug all three of its symptoms — a badge reading "Lossless"
        // over a player holding no bytes, and a track that had been upgraded to
        // FLAC playing its cached Opus with no second look, permanently, because
        // its id was still recorded as answered. Both are documented where the
        // state lives.
        NerdStats.forgetLastSession()
        nerdStats.localBitrateCache.clear()
        nerdStats.measuredBitrateCache.clear()
        QualityUpgrade.forgetLastSession()
        DirectSourceGate.reset()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelId(CHANNEL_ID)
                .setChannelName(R.string.playback_channel_name)
                .build()
                .apply { setSmallIcon(R.drawable.ic_notification_logo) },
        )

        // Both the player screen and notification route their Shuffle command
        // here. Observe its state so either surface's icon follows the queue
        // edit once that single service-side transaction has completed.
        scope.launch {
            QueueShuffle.enabled
                .collectLatest { enabled ->
                    refreshCustomLayouts()
                    publishWidgetState()
                    (mediaSession?.player as? SessionPlayer)?.onShuffleChanged(enabled)
                }
        }
        // While the watch is the speaker this process serves its audio, and a
        // paused service drops out of the foreground after ten minutes — after
        // which Android may freeze the process mid-stream. Held up for the
        // length of the session instead.
        scope.launch {
            WearBridge.watchSession.collect { onWatch ->
                setForegroundServiceTimeoutMs(
                    if (onWatch) WATCH_SESSION_FOREGROUND_MS else DEFAULT_FOREGROUND_SERVICE_TIMEOUT_MS,
                )
            }
        }
        // Signing in or out adds or removes Like everywhere at once.
        scope.launch {
            SignedIn.state(this@PlaybackService)
                .drop(1)
                .collectLatest {
                    refreshCustomLayouts()
                    publishWidgetState()
                }
        }
        scope.launch {
            LikeState.overrides
                .map { it[player?.currentMediaItem?.mediaId] }
                .distinctUntilChanged()
                .collectLatest {
                    refreshCustomLayouts()
                    publishWidgetState()
                }
        }
        // A device file's heart, liked from the app, the notification or a widget.
        scope.launch {
            OfflinePlaylists.liked
                .map { liked -> player?.currentMediaItem?.toSong()?.localUri?.let { it in liked } }
                .distinctUntilChanged()
                .collectLatest {
                    refreshCustomLayouts()
                    publishWidgetState()
                }
        }

        bluetoothTracker.start()
        outputTriggers.observeBluetooth()
        scope.launch {
            // Every resolve reads the ceiling afresh, but not everything that
            // plays is resolved afresh — see [onCeilingLowered].
            var previous = AppSettings.effectiveAudioQuality
            combine(
                AppSettings.audioQualityWifi,
                AppSettings.audioQualityCellular,
                AppSettings.meteredConnection,
                AppSettings.streamCeilingOverride,
            ) { _, _, _, _ -> AppSettings.effectiveAudioQuality }
                .distinctUntilChanged()
                .collect { ceiling ->
                    val lost = SourceKind.entries.filter { previous.permits(it) && !ceiling.permits(it) }
                    previous = ceiling
                    if (lost.isNotEmpty()) readAhead.onCeilingLowered(ceiling, lost)
                }
        }

        val streamResolver = PlaybackStreamResolver(scope).resolver

        this.streamResolver = streamResolver

        // No user agent on the factory: the right one depends on which client
        // minted the URL, so it is set per request below. Setting it here as
        // well would not override that — OkHttpDataSource *appends* the
        // factory's agent after the request's, and the fetch would go out
        // carrying two contradictory User-Agent headers.
        val resolvingFactory = ResolvingDataSource.Factory(
            // Innermost, so it chunks the real googlevideo URL the resolver
            // above has already substituted in — see [ChunkedDataSource] for
            // why an open-ended read of one is worth avoiding.
            ChunkedDataSource.Factory(OkHttpDataSource.Factory(Http.client), STREAM_CHUNK_BYTES),
        ) { dataSpec ->
            // Wrapped rather than folded into the resolver above so the record
            // is made in one place for every branch of it, and made from what
            // the resolver *returned* rather than from what each branch meant
            // to return. Nothing above this line knows what is really on the
            // end of a `bitchord://` URI and nothing below it knows which
            // track's bytes it is fetching; this is the seam where both are in
            // hand. See [StreamContainer].
            streamResolver.resolveDataSpec(dataSpec).also { resolved ->
                mediaIdIn(dataSpec.uri)?.let { StreamContainer.served(it, resolved.uri.toString()) }
                // The same seam tells the cache whose file it is writing, which
                // decides whether the entry outlives the track — see
                // [AudioCache.Origin].
                AudioCache.recordServed(dataSpec, resolved.uri.toString())
            }
        }
        // Read-ahead resolves streams through the same chain the player does.
        // smb:// tracks read straight off the share below the cache (so they
        // cache and seek like HTTP); everything else flows as before, and the
        // YouTube resolver never sees a scheme it cannot answer.
        val defaultDataSourceFactory = SmbDataSource.RoutingFactory(
            DefaultDataSource.Factory(this, resolvingFactory),
        )
        AudioCache.setUpstream(defaultDataSourceFactory)
        // DsdExtractorsFactory: the stock extractors plus DSF/DFF, which Media3
        // cannot open at all. A DSD file leaves the extractor as float PCM.
        mediaSourceFactory = DefaultMediaSourceFactory(
            MusicOnlyPlayback.holdingFactory(AudioCache.playbackFactory(defaultDataSourceFactory)),
            DsdExtractorsFactory(),
        )
            .setLoadErrorHandlingPolicy(PermanentAwareLoadErrorPolicy())
        // The watch, when it is the speaker, reads tracks through this same chain.
        WearBridge.attachStreams(AudioCache.playbackFactory(defaultDataSourceFactory))

        configuredFloatOutput = outputRouter.floatOutput()
        configuredBitPerfectMode = AppSettings.bitPerfectMode.value
        val exoPlayer = buildPlayer(
            dsp.first,
            ownsSession = true,
        )
        val sparePlayer = buildPlayer(
            dsp.second,
            ownsSession = false,
        )
        player = exoPlayer
        BitPerfectOutput.setAudiblePlayer(bitPerfectPlayerTokens[exoPlayer])
        spare = sparePlayer
        // Both sinks feed the same session id, so the system equalizer and any
        // other effect attached to the app applies to whichever player happens
        // to be audible. Without it a crossfade would audibly change EQ halfway
        // through, and again at every handoff.
        sparePlayer.audioSessionId = exoPlayer.audioSessionId
        outputTriggers.registerDevices()
        outputRouter.apply()

        AppSettings.audioSessionId.value = exoPlayer.audioSessionId
        applySettings(exoPlayer)
        applySettings(sparePlayer)
        observeSettings()
        presence.observe()
        progress.watchSleepTimer()
        val restored = if (PartyPersonalQueueStash.hasStash()) {
            val stashed = PartyPersonalQueueStash.load()
            PartyPersonalQueueStash.clear()
            if (stashed != null && stashed.songs.isNotEmpty()) {
                queue.persistedQueueStart = 0
                exoPlayer.setMediaItems(stashed.songs.map { it.toMediaItem() }, stashed.index, stashed.positionMs)
                true
            } else {
                queue.restoreLastQueue(exoPlayer)
            }
        } else {
            queue.restoreBoundedQueueOrLast(exoPlayer)
        }
        if (restored) {
            readAhead.prepareDirectCurrent(exoPlayer)
            publishWidgetState()
        } else {
            MediaWidgetSnapshot.save(this, MediaWidgetSnapshot.EMPTY)
            MediaWidget.refresh(this)
        }
        // History pings fire once a track is actually audible — both when
        // playback starts and when the queue moves on while already playing.
        queue.lastRepeatMode = exoPlayer.repeatMode
        exoPlayer.addListener(playbackListener)
        // After the player exists and before the session is built: the
        // session's wrapper reports the user's actions to it.
        partySync = PartySync(scope) { player }.also { it.start() }
        // AutoPlay has one shared supplier in a party. The host supplies it
        // while connected; if they disappear, the lowest stable connected member
        // ID takes over. That election is deterministic on every phone, so two
        // listeners never append different recommendations at once.
        scope.launch {
            ListenTogether.state
                .map { state -> Triple(state.code, state.playback.autoplayEnabled, autoplaySupplierId(state)) }
                .distinctUntilChanged()
                .collectLatest { (code, enabled, supplierId) ->
                    if (code != null) {
                        queue.resetAutoplayRadio()
                        if (enabled && supplierId == ListenTogether.state.value.you?.memberId) {
                            queue.loadAutoplayForCurrentTrack()
                        }
                    }
                }
        }
        scope.launch {
            var wasInParty = ListenTogether.state.value.inParty
            ListenTogether.state
                .map { it.inParty }
                .distinctUntilChanged()
                .collect { inParty ->
                    if (wasInParty && !inParty) queue.rebuildBoundedContextAfterParty()
                    wasInParty = inParty
                }
        }
        queue.loadAutoplayForCurrentTrack()

        // Only the analytics listener reports the format the audio renderer was
        // configured with. Treated as a trigger rather than a source: the
        // publisher reads the format off the player, so it can't go stale
        // against the track the bitrate is looked up for.
        exoPlayer.addAnalyticsListener(formatListener)

        progress.reportProgress()
        readAhead.watchDirectWindow()

        val controller = createCrossfadeController()
        crossfade = controller
        QueueShuffle.isCrossfadeTransitioning = { crossfade?.isTransitioning() == true }
        controller.start()

        mediaSession = MediaLibrarySession.Builder(
            this,
            newSessionPlayer(exoPlayer, controller),
            LibraryCallback(this, scope, songCache, catalog, queue, libraryHost),
        )
            .setId(SESSION_ID)
            .setBitmapLoader(CacheBitmapLoader(SessionArtworkLoader(this, scope)))
            .setSessionActivity(sessionActivity())
            .setSessionExtras(transportSlotReservations())
            .build()
        refreshCustomLayouts()

        // Last, so a receiver that outlived the app is adopted by a service
        // whose queue is already restored.
        CastController.ensureStarted(this)
        CastController.attach(castPlayback)
    }

    /**
     * Keeps Previous and Next in their places even while there is nowhere to go.
     *
     * Without these, Media3 converts the custom layout by moving its first
     * button into the Back slot when Previous is unavailable, and into the
     * Forward slot when Next is: on the last song of a queue, or a single song
     * opened from a link, that was Favorite, sitting exactly where Next was.
     * System UI follows the same two keys when it lays out the platform
     * session. Phones whose panels hold their button positions turned a tap on
     * "Next" into a Like on YouTube Music. With them set, an unavailable
     * Previous or Next just leaves its slot empty or disabled.
     *
     * Queue edits copy [MediaSession.getSessionExtras] before adding to them,
     * so these stay set for the life of the session.
     */
    private fun transportSlotReservations() = Bundle().apply {
        putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_PREV, true)
        putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_NEXT, true)
    }

    private fun newSessionPlayer(player: Player, crossfade: CrossfadeController) = SessionPlayer(
        player,
        crossfade,
        onUserIntent = { queue.invalidateQueueUndo(); partySync?.onLocalIntent() },
        onQueueUndoRouteChanged = { queue.queueUndoRouteRevision++; queue.invalidateQueueUndo() },
        onQueueReplaced = { items ->
            queue.resetAutoplayRadio()
            items.firstNotNullOfOrNull { item ->
                val extras = item.mediaMetadata.extras ?: return@firstNotNullOfOrNull null
                val cursor = extras.getString(EXTRA_ARTIST_RADIO_CURSOR) ?: return@firstNotNullOfOrNull null
                queue.autoplayRadio.continueArtistRadio(
                    item.toSong(), cursor, extras.getString(EXTRA_ARTIST_RADIO_NAME), extras.getString(EXTRA_ARTIST_RADIO_ID),
                )
            }
        },
        deferPlayToParty = { partySync?.shouldDeferPlay() == true },
        lockedTransport = { playing -> partySync?.onLockedTransport(playing) == true },
        cast = speakers,
        onShuffleRequest = queue::toggleShuffleFromSession,
        onPlayIntent = { playing -> playerRebuilder.onPlayIntent(playing) },
        stoppedByOutput = ::stoppedByOutput,
    ) { lyrics.subtitle }

    /**
     * The stream a Cast receiver can open for [item], or null when there is none
     * it can: a file on this phone, or a source that needs headers the
     * receiver cannot send. Runs the same resolver the player's own data source
     * does, so the receiver is handed the URL the phone would have played.
     */
    private suspend fun resolveForCast(item: MediaItem): CastStream? = withContext(Dispatchers.IO) {
        val uri = item.localConfiguration?.uri ?: return@withContext null
        val resolver = streamResolver ?: return@withContext null
        // Ungated: the receiver plays items this player is not on.
        val resolved = DirectSourceGate.ungated { resolver.resolveDataSpec(DataSpec(uri)) }.uri
        if (resolved.scheme == "http" || resolved.scheme == "https") {
            CastStream(resolved.toString(), CastPlayback.mimeTypeOf(resolved))
        } else {
            // The item's URI may be a local/offline path for a downloaded track.
            // Fall back to resolving the remote stream URL using the same path
            // non-downloaded tracks use, so the receiver gets an HTTP URL it can
            // reach — see #1085. Only allow this when the videoId is a known
            // downloaded YouTube id (key in Downloads.saved); reject external
            // local files whose videoId is a content:// URI that cannot resolve.
            val fallback = if (uri.scheme == "content" || uri.scheme == "file") {
                item.mediaId.takeIf { it.isNotBlank() }?.let { vid ->
                    if (Downloads.saved.value.containsKey(vid)) "bitchord://watch?v=$vid" else null
                }
            } else null
            if (fallback != null) {
                runCatching {
                    DirectSourceGate.ungated { resolver.resolveDataSpec(DataSpec(fallback.toUri())) }.uri
                        .takeIf { it.scheme == "http" || it.scheme == "https" }
                }.getOrNull()?.let { url ->
                    CastStream(url.toString(), CastPlayback.mimeTypeOf(url))
                }
            } else null
        }
    }

    private var autoMixArtworkJob: Job? = null
    private var autoMixArtworkGeneration: Long? = null

    private fun allowsAutoMixArtwork(generation: Long, mini: Boolean = false): Boolean =
        AppSettings.nowPlayingLayout.value == NowPlayingLayout.DEFAULT &&
            AppSettings.autoMixArtwork.value.allows(AppSettings.smartFadeEnabled.value, generation, mini)

    private fun allowsAnyAutoMixArtwork(generation: Long): Boolean =
        allowsAutoMixArtwork(generation) || allowsAutoMixArtwork(generation, mini = true)

    private fun prefetchAutoMixIncoming(item: MediaItem) {
        autoMixArtworkJob?.cancel()
        val coverGeneration = AutoMixVisualFeed.state.value?.takeIf {
            it.phase == AutoMixVisualPhase.ARMED && allowsAnyAutoMixArtwork(it.generation)
        }?.generation
        autoMixArtworkGeneration = coverGeneration
        if (coverGeneration == null) return
        autoMixArtworkJob = scope.launch {
            val song = item.toSong()
            // Canvas resolution is independent of still-art extraction and decoding.
            launch {
                if (allowsAutoMixArtwork(coverGeneration) &&
                    AppSettings.animatedCanvas.value &&
                    (AppSettings.meteredConnection.value != true || AppSettings.canvasOverCellular.value)
                ) {
                    // The repository handles provider settings and caches both hits and settled misses.
                    CanvasRepository.canvasFor(song)
                }
            }

            try {
                val artUrl = song.thumbnailUrl ?: if (
                    song.videoId.startsWith("webdav:") || song.videoId.startsWith("smb:")
                ) {
                    withContext(Dispatchers.IO) { RemoteArtworkStore.resolveArt(this@PlaybackService, song) }
                } else {
                    null
                }
                if (artUrl != null) {
                    prefetchAutoMixArtwork(
                        this@PlaybackService, artUrl, coverGeneration,
                        prepareCover = { allowsAutoMixArtwork(it) },
                        prepareMiniCover = { allowsAutoMixArtwork(it, mini = true) },
                    ) { generation ->
                        AutoMixVisualFeed.pending(generation)?.phase == AutoMixVisualPhase.ARMED
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("BitChord", "AutoMix artwork prefetch failed", e)
            }
        }
    }

    private fun createCrossfadeController() = CrossfadeController(
            scope,
            active = { requireNotNull(player) },
            standby = { requireNotNull(spare) },
            onHandoff = ::adoptPlayer,
            analysisFor = { item -> trackAnalyzer.analysisFor(item.mediaId) },
            requestAnalysis = { item, durationMs ->
                item.localConfiguration?.uri?.takeUnless { memoryUnderPressure() }?.let { uri ->
                    trackAnalyzer.request(item.mediaId, uri, durationMs / 1000.0)
                }
            },
            // "Incoming" and "outgoing" here are session roles, not players:
            // the session player's sink and the spare's. The controller maps
            // its two tracks onto them according to which side of the
            // mid-blend handoff it is on — so these read the role fields fresh
            // on every call rather than closing over an instance that will
            // have changed hands.
            filters = object : TransitionFilters {
                override fun incoming(lowPassHz: Float, highPassHz: Float) =
                    dsp.activeFilter.setCutoffs(lowPassHz, highPassHz)

                override fun outgoing(lowPassHz: Float, highPassHz: Float) =
                    dsp.spareFilter.setCutoffs(lowPassHz, highPassHz)

                override fun incomingLeadMs(): Long = dsp.activeFilter.leadUs / 1000

                override fun outgoingLeadMs(): Long = dsp.spareFilter.leadUs / 1000

                override fun incomingEcho(delaySeconds: Float, send: Float, dry: Float) =
                    dsp.activeFilter.setEcho(delaySeconds, send, dry)

                override fun outgoingEcho(delaySeconds: Float, send: Float, dry: Float) =
                    dsp.spareFilter.setEcho(delaySeconds, send, dry)

                override fun parkEchoes() {
                    dsp.parkEchoes()
                }
            },
            analysisRunningFor = { item -> trackAnalyzer.isAnalysing(item.mediaId) },
            // The standby is still the spare when this runs — it only becomes
            // the session player at the handoff — so the incoming track is
            // levelled on its own sink before it renders a frame, and the
            // outgoing track keeps its own gain for the rest of the blend.
            onArmIncoming = { item, nextId -> dsp.armSpare(item.mediaId, nextId) },
            onArmAutoMixIncoming = ::prefetchAutoMixIncoming,
            // Both sinks, not a role: the trim is about what the pair sums to.
            onBlendHeadroom = { trim ->
                dsp.setBlendTrim(trim)
            },
            onSettled = {
                if (queue.boundedEditState.hasPendingEdits) {
                    scope.launch {
                        queue.applyDeferredBoundedQueueEdit()
                    }
                }
            },
            versionSwapActive = { versionSwapJob?.isActive == true || upgrade.qualityUpgradeFadeActive },
            // Direct Source Stream fetches the next track only in the last
            // seconds before the blend, so the marker waits for its audio:
            // a window shown over a track that may still fall back to YouTube
            // promises a blend that could start late or not at all.
            // The same for a next track still waiting to become its audio version.
            nextStreamReady = { item ->
                !MusicOnlyPlayback.wants(item) &&
                    (!DirectSourceGate.isActive() || DirectSourceGate.isStreamReady(item))
            },
            mixWaveform = { item, durationMs, from, to, bins ->
                item.localConfiguration?.uri?.takeUnless { memoryUnderPressure() }?.let { uri ->
                    trackAnalyzer.mixWaveform(item.mediaId, uri, durationMs / 1000.0, from, to, bins)
                }
            },
            // Each sink's loop-mix port rides on its transition filter, so the
            // player and the port trade roles together at every handoff.
            loopPortOf = { target ->
                when {
                    target === player -> dsp.activeFilter.loop
                    target === spare -> dsp.spareFilter.loop
                    else -> null
                }
            },
            loopRegion = { item, durationMs, from, to, rate ->
                item.localConfiguration?.uri?.takeUnless { memoryUnderPressure() }?.let { uri ->
                    trackAnalyzer.loopRegion(item.mediaId, uri, durationMs / 1000.0, from, to, rate)
                }
            },
            syncedLines = ::loopMixLyrics,
            loudnessGain = dsp::loudnessGainFor,
            onMixPositionJump = { wrapped -> (mediaSession?.player as? SessionPlayer)?.announceMixPosition(wrapped) },
        )

    /**
     * A track's synced lyrics for the loop mix, which lets a loop be vouched
     * instrumental by when its lines are sung rather than by the vocal model.
     * Only with synced lyrics switched on, and never for longer than
     * [LOOP_MIX_LYRICS_TIMEOUT_MS]: the mask stands in for whatever doesn't come.
     */
    private suspend fun loopMixLyrics(item: MediaItem, durationMs: Long): List<LyricLine>? {
        if (!AppSettings.syncedLyrics.value) return null
        val song = item.toSong()
        return kotlinx.coroutines.withTimeoutOrNull(LOOP_MIX_LYRICS_TIMEOUT_MS) {
            // Only timed lines say when a loop is sung; the file's plain words can't.
            song.localUri?.let { EmbeddedLyrics.forUri(this@PlaybackService, it) }
                ?.takeIf(EmbeddedLyrics::isSynced)
                ?: LyricsRepository.lyrics(
                    videoId = song.videoId,
                    title = song.title,
                    artist = song.lyricsArtist(),
                    durationMs = durationMs,
                    album = song.albumName,
                    sources = AppSettings.lyricsSources.value,
                    order = AppSettings.lyricsSourceOrder.value,
                )?.lines
        }
    }

    /**
     * Whether Like is offered for [item] — the player's own rule, so no surface
     * shows a heart the player doesn't: there has to be an account to record it
     * against, unless it is a local file or a download, which is liked into the
     * device's own Liked playlist instead (see [OfflinePlaylists]).
     */
    private fun canLike(item: MediaItem?): Boolean =
        item != null && (item.toSong().localUri != null || SignedIn.state(this).value)

    /** Whether [item] is liked, by whichever of the two records owns it. */
    private fun isLiked(item: MediaItem?): Boolean {
        val song = item?.toSong() ?: return false
        return if (song.localUri != null) {
            OfflinePlaylists.isLiked(song)
        } else {
            LikeState.overrides.value[song.videoId] == LikeStatus.LIKE
        }
    }

    /** Favorite and Shuffle: the only actions shown on the phone notification. */
    private fun notificationButtons(): List<CommandButton> {
        val liked = isLiked(player?.currentMediaItem)
        // The icon constant tells controllers like Android Auto what the button
        // means; the custom drawable swaps Material's sharp star for the
        // player's rounded one on the notification itself.
        val favorite = if (!canLike(player?.currentMediaItem)) null else CommandButton.Builder(
            if (liked) CommandButton.ICON_STAR_FILLED else CommandButton.ICON_STAR_UNFILLED,
        )
            .setCustomIconResId(if (liked) R.drawable.ic_notification_star_filled else R.drawable.ic_notification_star)
            .setSessionCommand(SessionCommands.favoriteCommand)
            .setDisplayName("Favorite")
            .build()
        val shuffleEnabled = QueueShuffle.enabled.value
        val shuffle = CommandButton.Builder(
            if (shuffleEnabled) {
                CommandButton.ICON_SHUFFLE_ON
            } else {
                CommandButton.ICON_SHUFFLE_OFF
            },
        )
            // The player's own crossed strands, as with the star above; Previous
            // and Next follow it through res/drawable-anydpi-v4/media3_icon_*.
            .setCustomIconResId(
                if (shuffleEnabled) R.drawable.ic_notification_shuffle else R.drawable.ic_notification_shuffle_off,
            )
            .setSessionCommand(SessionCommands.shuffleCommand)
            .setDisplayName(if (shuffleEnabled) "Shuffle off" else "Shuffle on")
            .build()
        return listOfNotNull(favorite, shuffle)
    }

    /** Adds Radio/Revert for controllers with room for them, e.g. Android Auto. */
    private fun carButtons(): List<CommandButton> {
        val current = player?.currentMediaItem?.toSong()
        val station = current
            ?.takeIf { it.canStartStation() }
            ?.let {
                CommandButton.Builder(CommandButton.ICON_RADIO)
                    .setSessionCommand(SessionCommands.startStationCommand)
                    .setDisplayName(getString(R.string.start_radio))
                    .build()
            }
        val revert = current
            ?.takeIf {
                it.hasYouTubeOriginal() &&
                    it.localUri == null &&
                    !OriginalVersion.isPinned(it.videoId)
            }
            ?.let {
                CommandButton.Builder(CommandButton.ICON_SYNC)
                    .setSessionCommand(SessionCommands.revertToOriginalCommand)
                    .setDisplayName(getString(R.string.revert_to_original))
                    .build()
            }
        return notificationButtons() + listOfNotNull(station, revert)
    }

    /** Android Auto / Automotive controllers currently connected to the session. */
    private val carControllers = mutableSetOf<MediaSession.ControllerInfo>()

    /**
     * Pushes the current button state to every surface: Favorite/Shuffle on
     * the phone, plus Radio/Revert while a car is connected.
     *
     * The phone's media panel, Android Auto and a car's own media centre all
     * read the platform session's custom actions, and Media3 has one slot for
     * those that both the broadcast layout and the notification controller's
     * override write into: whichever lands last wins. So both get the same
     * list. A broadcast that always carried the car buttons put Start radio
     * and Revert on the phone's panel and made its buttons flicker between
     * two and four, depending on which write a playback update caught.
     */
    private fun refreshCustomLayouts() {
        val session = mediaSession ?: return
        val buttons = if (carControllers.isEmpty()) notificationButtons() else carButtons()
        session.setCustomLayout(buttons)
        // The broadcast reaches the notification controller and the platform
        // session too, but only this per-controller call republishes the
        // platform playback state straight away.
        session.getMediaNotificationControllerInfo()?.let { session.setCustomLayout(it, buttons) }
    }

    /**
     * Replaces everything around the current track with its YouTube Music
     * radio. The playing item itself is retained, so asking from Android Auto
     * does not restart the song or lose the current position.
     */
    private fun startStationFromSession() {
        val originalPlayer = player ?: return
        val currentItem = originalPlayer.currentMediaItem ?: return
        val seed = currentItem.toSong().takeIf { it.canStartStation() } ?: return
        val originalManualQueue = (0 until originalPlayer.mediaItemCount)
            .map { originalPlayer.getMediaItemAt(it) }
            .filterNot { it.fromAutoplay }
            .map { it.mediaId }

        stationActionJob?.cancel()
        stationActionJob = scope.launch {
            val radioSeed = seed.copy(radioName = seed.title)
            val related = loadAutoplayTracks(
                existing = listOf(radioSeed),
                seedSong = radioSeed,
                limit = INITIAL_STATION_TRACKS,
            ).getOrElse {
                TrackLog.w(
                    "BitChord",
                    "Android Auto station failed: ${it.message}",
                    about = seed.videoId,
                )
                return@launch
            }
            if (related.isEmpty()) return@launch

            val activePlayer = player ?: return@launch
            val activeManualQueue = (0 until activePlayer.mediaItemCount)
                .map { activePlayer.getMediaItemAt(it) }
                .filterNot { it.fromAutoplay }
                .map { it.mediaId }
            if (activePlayer.currentMediaItem?.mediaId != currentItem.mediaId ||
                activeManualQueue != originalManualQueue
            ) {
                return@launch
            }

            queue.beginRadioQueue()
            val currentIndex = activePlayer.currentMediaItemIndex
            // Station first, old tail after, so the current track is never
            // briefly last and AutoPlay does not append this radio again.
            activePlayer.addMediaItems(currentIndex + 1, related.map { it.toMediaItem() })
            val oldTail = currentIndex + 1 + related.size
            if (oldTail < activePlayer.mediaItemCount) {
                activePlayer.removeMediaItems(oldTail, activePlayer.mediaItemCount)
            }
            if (currentIndex > 0) activePlayer.removeMediaItems(0, currentIndex)
            queue.saveQueueSnapshotImmediately(activePlayer)
        }
    }

    private var versionSwapJob: Job? = null
    private var versionSwapGeneration = 0

    /**
     * Seamlessly transitions between two versions/sources of the same track
     * (e.g. switching between YouTube film/video audio and release FLAC/streaming audio)
     * using a smooth equal-power crossfade across the two ExoPlayers so there is zero
     * audible stutter, gap, pause or loading hiccup.
     */
    private fun smoothSwapCurrentTrackVersion(
        targetMediaItem: MediaItem,
        onSwapCommitted: (() -> Unit)? = null,
    ) {
        val activePlayer = player ?: return
        val currentIndex = activePlayer.currentMediaItemIndex
        if (currentIndex !in 0 until activePlayer.mediaItemCount) return
        val currentItem = activePlayer.currentMediaItem ?: return
        // Listen Together plays the one track every member has, and a version
        // swap is a purely local choice about which cut of it to hear — see
        // [ListenTogether]'s own note on why Automix stays off in a party for
        // the same reason. The toggle is hidden client-side for this, but the
        // command can still arrive from a controller that predates the hide.
        if (ListenTogether.state.value.inParty) {
            TrackLog.d("BitChord", "version swap ignored: in a Listen Together party", about = currentItem.mediaId)
            return
        }
        // Never while Automix is mid-blend: both fades share the same
        // active/standby pair, and starting a version swap here would tear
        // the standby player away from a transition already using it. The
        // reverse — Automix arming while a version swap is running — is
        // guarded symmetrically in [createCrossfadeController].
        if (crossfade?.isTransitioning() == true || upgrade.qualityUpgradeFadeActive || playerRebuilder.isBusy) {
            TrackLog.d("BitChord", "version swap deferred: audio transition is in progress", about = currentItem.mediaId)
            return
        }

        val sourceSong = currentItem.toSong()
        val targetSong = targetMediaItem.toSong()
        // YouTube's own map for an officially paired cut, which needs nothing
        // fetched or measured — so it is used whether or not smart alignment
        // is on, and the measurement is skipped.
        val officialMap = YtMusicRepository.versionTimeMap(sourceSong.videoId, targetSong.videoId)
        val measureAlignment = officialMap == null && AppSettings.smartVersionAlignment.value
        // The bar's sheen still covers the whole swap — standby buffering and
        // the fade — for a mapped cut. Switching back to the version a switch
        // came from has no resolve in front of it, so without this the only
        // thing on the bar would be the fade, too short to read as a switch.
        val holdsSwitchBar = measureAlignment || officialMap != null

        versionSwapJob?.cancel()
        val generation = ++versionSwapGeneration
        versionSwapJob = scope.launch(Dispatchers.Main) {
            val mediaId = targetMediaItem.mediaId
            swappingMediaId = mediaId
            if (holdsSwitchBar) {
                AppSettings.versionAlignmentInProgress.value = true
            }
            try {
                val startPosition = activePlayer.currentPosition
                val alignmentOffsetMs = if (measureAlignment) {
                    prepareVersionAlignment(sourceSong, targetSong, startPosition)
                } else {
                    0L
                }
                // Where a moment of the playing cut lands in the other one. A
                // measured offset is one shift for the whole track; YouTube's
                // map is per stretch, so a skit mid-video maps correctly too.
                val alignedPosition: (Long) -> Long = if (officialMap != null) {
                    { pos -> officialMap.map(pos).coerceAtLeast(0L) }
                } else {
                    { pos -> (pos + alignmentOffsetMs).coerceAtLeast(0L) }
                }
                if (officialMap != null) {
                    val mapped = alignedPosition(startPosition)
                    VersionAudioAligner.publishPhase(
                        VersionAudioAligner.beginAttempt(sourceSong.videoId, targetSong.videoId),
                        VersionAudioAligner.CutPhase.ALIGNED,
                        mapped - startPosition,
                    )
                    TrackLog.d(
                        "BitChord",
                        "version swap using YouTube's time map: ${startPosition}ms -> ${mapped}ms",
                        about = sourceSong.videoId,
                    )
                }

                if (player !== activePlayer ||
                    activePlayer.currentMediaItemIndex != currentIndex ||
                    activePlayer.currentMediaItem?.mediaId != sourceSong.videoId
                ) {
                    swappingMediaId = null
                    return@launch
                }

                val standbyPlayer = spare
                // Crossfade is unconditional: the setting that used to gate it
                // is gone, so the only thing that can decline the fade is having
                // no standby player to fade with.
                // The exclusive DAC can carry only one stream. A version swap
                // must not start a second player while bit-perfect is available;
                // use the existing single-player replacement path instead.
                val exclusiveOutputReady =
                    BitPerfectOutput.ready.value || BitPerfectOutput.status.value.active
                val canCrossfade = standbyPlayer != null && !exclusiveOutputReady &&
                    (activePlayer.isPlaying || activePlayer.playbackState == Player.STATE_READY)

                if (!canCrossfade || standbyPlayer == null) {
                    val pos = alignedPosition(activePlayer.currentPosition)
                    val wasPlaying = activePlayer.playWhenReady
                    activePlayer.replaceMediaItem(currentIndex, targetMediaItem)
                    activePlayer.seekTo(currentIndex, pos)
                    if (PlaybackResumePolicy.shouldResume(wasPlaying, activePlayer.playWhenReady)) activePlayer.play()
                    onSwapCommitted?.invoke()
                    refreshCustomLayouts()
                    swappingMediaId = null
                    return@launch
                }

                // Build replacement playlist for standby player
                val newItems = (0 until activePlayer.mediaItemCount).map { i ->
                    if (i == currentIndex) targetMediaItem else activePlayer.getMediaItemAt(i)
                }
                val wasPlaying = activePlayer.playWhenReady
                val alignedStartPos = alignedPosition(activePlayer.currentPosition)

            // Reset and configure standby player
            standbyPlayer.stop()
            standbyPlayer.clearMediaItems()
            standbyPlayer.skipSilenceEnabled = activePlayer.skipSilenceEnabled
            standbyPlayer.repeatMode = activePlayer.repeatMode
            standbyPlayer.shuffleModeEnabled = false
            // The listener's speed, not the active player's: straight after an
            // Advanced Automix blend the active player is still easing off its
            // beatmatch stretch, and copying that would keep it for good.
            standbyPlayer.setPlaybackSpeed(AppSettings.playbackSpeed.value)
            standbyPlayer.volume = 0f
            standbyPlayer.setMediaItems(newItems, currentIndex, alignedStartPos)
            dsp.armSpare(mediaId, standbyPlayer)
            standbyPlayer.playWhenReady = false
            standbyPlayer.prepare()

            // Wait for standby to buffer and reach STATE_READY in the background
            val timeoutAt = SystemClock.elapsedRealtime() + 7_000L
            var isReady = false
            while (isActive && SystemClock.elapsedRealtime() < timeoutAt) {
                if (player !== activePlayer ||
                    activePlayer.currentMediaItemIndex != currentIndex
                ) {
                    // Active player moved to another track or was changed
                    standbyPlayer.stop()
                    standbyPlayer.clearMediaItems()
                    standbyPlayer.volume = 1f
                    swappingMediaId = null
                    return@launch
                }

                if (standbyPlayer.playbackState == Player.STATE_READY) {
                    isReady = true
                    break
                }
                if (standbyPlayer.playbackState == Player.STATE_IDLE && standbyPlayer.playerError != null) {
                    break
                }
                delay(20)
            }

            if (!isReady) {
                TrackLog.w("BitChord", "version swap standby player failed to prepare, applying directly", about = mediaId)
                standbyPlayer.stop()
                standbyPlayer.clearMediaItems()
                standbyPlayer.volume = 1f
                swappingMediaId = null
                val pos = alignedPosition(activePlayer.currentPosition)
                activePlayer.replaceMediaItem(currentIndex, targetMediaItem)
                activePlayer.seekTo(currentIndex, pos)
                if (PlaybackResumePolicy.shouldResume(wasPlaying, activePlayer.playWhenReady)) activePlayer.play()
                onSwapCommitted?.invoke()
                onTrackBecameCurrent(
                    targetMediaItem,
                    previousEnded = false,
                    reason = Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED,
                    alreadyAudible = true,
                )
                refreshCustomLayouts()
                return@launch
            }

            // Sync playback position with exact live position right before starting playback on standby
            standbyPlayer.seekTo(currentIndex, alignedPosition(activePlayer.currentPosition))

            val willPlay = PlaybackResumePolicy.shouldResume(wasPlaying, activePlayer.playWhenReady)
            if (willPlay) {
                // Start it right away rather than waiting the seek out first:
                // the outgoing player keeps running through every one of these
                // steps, so each moment the incoming one spends frozen before
                // its audio actually starts is a moment it enters the fade
                // behind — a few hundred reads as a doubled word rather than
                // as an alignment.
                standbyPlayer.play()
                val runningTimeout = SystemClock.elapsedRealtime() + 600L
                while (isActive && !standbyPlayer.isPlaying && SystemClock.elapsedRealtime() < runningTimeout) {
                    delay(10)
                }
                if (standbyPlayer.isPlaying) {
                    // Now that it is producing audio — still at zero volume —
                    // put it exactly where the outgoing player is *now*. The
                    // near-seek lands inside the buffer it already holds, so
                    // the drift accumulated above collapses to this seek's own
                    // resume time, which is the one part that cannot go.
                    standbyPlayer.seekTo(currentIndex, alignedPosition(activePlayer.currentPosition))
                    val resyncTimeout = SystemClock.elapsedRealtime() + 300L
                    while (isActive && standbyPlayer.playbackState != Player.STATE_READY && SystemClock.elapsedRealtime() < resyncTimeout) {
                        delay(10)
                    }
                }
            } else {
                // Paused swap: nothing is running on either side, so the first
                // seek is already exact — it only has to finish before the
                // fade adopts the player.
                val seekTimeout = SystemClock.elapsedRealtime() + 400L
                while (isActive && standbyPlayer.playbackState != Player.STATE_READY && SystemClock.elapsedRealtime() < seekTimeout) {
                    delay(10)
                }
            }

            // Smooth equal-power crossfade transition (~550ms audio morph)
            val swapCrossfadeMs = 550L
            val fadeStart = SystemClock.elapsedRealtime()
            if (!holdsSwitchBar) {
                AppSettings.smartMixInProgress.value = true
            }

            try {
                while (isActive) {
                    val elapsed = SystemClock.elapsedRealtime() - fadeStart
                    val progress = (elapsed.toFloat() / swapCrossfadeMs).coerceIn(0f, 1f)

                    if (player !== activePlayer || activePlayer.currentMediaItemIndex != currentIndex) {
                        standbyPlayer.stop()
                        standbyPlayer.clearMediaItems()
                        standbyPlayer.volume = 1f
                        activePlayer.volume = 1f
                        swappingMediaId = null
                        return@launch
                    }

                    if (standbyPlayer.playWhenReady != activePlayer.playWhenReady) {
                        standbyPlayer.playWhenReady = activePlayer.playWhenReady
                    }

                    val inGain = sin(progress * (PI / 2.0)).toFloat()
                    val outGain = cos(progress * (PI / 2.0)).toFloat()
                    standbyPlayer.volume = inGain
                    activePlayer.volume = outGain
                    // The same headroom a crossfade takes, and for the same
                    // reason — see [LoudnessProcessor]. More so here: two
                    // versions of one song line up peak for peak.
                    val swapTrim = 1f / sqrt((inGain + outGain).coerceAtLeast(1f))
                    dsp.setBlendTrim(swapTrim)

                    if (progress >= 1f) break
                    delay(16)
                }

                // Adopt incoming player cleanly
                adoptPlayerForVersionSwap(outgoing = activePlayer, incoming = standbyPlayer)
                onSwapCommitted?.invoke()
            } finally {
                dsp.setBlendTrim(1f)
                if (!holdsSwitchBar) {
                    AppSettings.smartMixInProgress.value = false
                }
            }
            } finally {
                if (generation == versionSwapGeneration) {
                    AppSettings.versionAlignmentInProgress.value = false
                }
            }
        }
    }

    /**
     * Fetches the other cut's opening and measures its offset against the
     * playing one. Playback stays on the current version until this returns.
     *
     * Returns `0` — no shift — rather than refusing the switch: a swap landing
     * on the wrong second beats staying put. What it never does is return `0`
     * silently. [VersionAudioAligner.status] walks fetch → measure → result
     * the whole way through and stays at the result once the swap lands, so
     * stats for nerds can say which of the three happened and what the shift
     * came out as.
     */
    /**
     * One measurement per pair, shared by every caller that asks for it, and
     * launched on [scope] rather than on whichever caller asked first.
     *
     * That is the whole point: [versionSwapJob] gets cancelled every time a
     * newer switch outranks it or the listener backs out, and before this the
     * FFT pass cancelled with it — so backing out of a switch and asking for
     * it again a moment later paid for the decode and the correlation twice.
     * A caller that stops waiting now only stops *waiting*; the pass keeps
     * running here and still lands in [VersionAudioAligner]'s cache for
     * whoever asks next, including a caller that never existed yet when this
     * was started.
     */
    private val versionAlignmentMeasurements = ConcurrentHashMap<Pair<String, String>, Deferred<Long?>>()

    private fun measureVersionAlignmentAsync(sourceSong: Song, targetSong: Song): Deferred<Long?> {
        val sourceId = sourceSong.videoId
        val targetId = targetSong.videoId
        val key = sourceId to targetId
        VersionAudioAligner.getCachedOffsetMs(sourceId, targetId)?.let { return CompletableDeferred(it) }
        versionAlignmentMeasurements[key]?.let { return it }
        val deferred = scope.async(Dispatchers.Main) {
            try {
                val sourceUri = Uri.parse(sourceSong.localUri ?: AutomixAnalysisSource.opusUri(sourceId))
                val targetUri = Uri.parse(targetSong.localUri ?: AutomixAnalysisSource.opusUri(targetId))
                withContext(Dispatchers.IO) {
                    // Together rather than one after the other: two independent
                    // range reads that the sequential version made the listener pay
                    // for in series, on top of a wait they were already in.
                    val sourceHead = async {
                        sourceSong.localUri != null ||
                            AudioCache.awaitAnalysisHead(sourceUri, ALIGNMENT_HEAD_TIMEOUT_MS)
                    }
                    val targetHead = async {
                        targetSong.localUri != null ||
                            AudioCache.awaitAnalysisHead(targetUri, ALIGNMENT_HEAD_TIMEOUT_MS)
                    }
                    val sourceReady = sourceHead.await()
                    val targetReady = targetHead.await()
                    if (!sourceReady || !targetReady) {
                        // Carried on to the measurement anyway: the aligner opens
                        // whatever opening is largest on disk, and a short one
                        // still correlates better than not trying at all.
                        TrackLog.w(
                            "BitChord",
                            "version alignment head short on disk (source=$sourceReady, " +
                                "target=$targetReady) for '${sourceSong.title}'",
                            sourceId,
                        )
                    }
                }
                withTimeoutOrNull(ALIGNMENT_MEASURE_TIMEOUT_MS) {
                    VersionAudioAligner.findOffsetMs(
                        context = this@PlaybackService,
                        sourceSong = sourceSong,
                        targetSong = targetSong,
                    )
                }
            } finally {
                // The cache entry [VersionAudioAligner] wrote on success is the
                // one that matters from here on; this map only exists to fold
                // concurrent askers into the one pass actually running.
                versionAlignmentMeasurements.remove(key)
            }
        }
        versionAlignmentMeasurements[key] = deferred
        return deferred
    }

    private suspend fun prepareVersionAlignment(
        sourceSong: Song,
        targetSong: Song,
        currentPosMs: Long,
    ): Long {
        val sourceId = sourceSong.videoId
        val targetId = targetSong.videoId

        VersionAudioAligner.getCachedOffsetMs(sourceId, targetId)?.let { cached ->
            val cachedToken = VersionAudioAligner.beginAttempt(sourceId, targetId)
            VersionAudioAligner.publishPhase(
                cachedToken,
                VersionAudioAligner.CutPhase.ALIGNED,
                cached,
                fromCache = true,
            )
            return cached
        }

        val token = VersionAudioAligner.beginAttempt(sourceId, targetId)
        try {
            VersionAudioAligner.publishPhase(token, VersionAudioAligner.CutPhase.FETCHING)
            val deferred = measureVersionAlignmentAsync(sourceSong, targetSong)
            VersionAudioAligner.publishPhase(token, VersionAudioAligner.CutPhase.MEASURING)
            val measured = deferred.await()
            if (measured == null) {
                TrackLog.w(
                    "BitChord",
                    "version alignment found nothing to measure for '${sourceSong.title}'; switching with no shift",
                    sourceId,
                )
                VersionAudioAligner.publishPhase(token, VersionAudioAligner.CutPhase.FAILED)
                return 0L
            }
            VersionAudioAligner.publishPhase(token, VersionAudioAligner.CutPhase.ALIGNED, measured)
            return measured
        } catch (e: CancellationException) {
            // Outranked by a second switch, or the service went away mid-measure.
            // Left as it stands, the status line would keep reporting a swap
            // that is never going to land. The measurement itself is
            // unaffected — see [measureVersionAlignmentAsync].
            VersionAudioAligner.publishPhase(token, VersionAudioAligner.CutPhase.FAILED)
            throw e
        }
    }

    /**
     * Credits [incoming]'s configured audio format to its own current track,
     * for a player taken over mid-play.
     *
     * [formatListener] reports a format once, when the renderer is configured,
     * and the incoming player configured its renderer during the blend, while
     * the listener was still on the outgoing one. So [audioFormatFor] went on
     * naming the outgoing track for the whole of the incoming one, and
     * [adoptCachedTrack] — which refuses any format not credited to the track
     * asking — never got past it: a track crossfaded into from the disk cache
     * never had its second look, and never showed "Upgrading quality".
     *
     * A renderer that has no format yet credits nothing; its callback is still
     * to come, and now there is a listener to hear it.
     */
    private fun adoptFormatOf(incoming: ExoPlayer) {
        if (incoming.audioFormat == null) return
        nerdStats.audioFormatFor = incoming.currentMediaItem?.mediaId
    }

    private fun adoptPlayerForVersionSwap(outgoing: ExoPlayer, incoming: ExoPlayer) {
        setSessionOwner(outgoing, owns = false)
        setSessionOwner(incoming, owns = true)

        outgoing.removeListener(playbackListener)
        outgoing.removeAnalyticsListener(formatListener)

        player = incoming
        BitPerfectOutput.setAudiblePlayer(bitPerfectPlayerTokens[incoming])
        spare = outgoing
        updatePlayerBufferRoles(outgoing, incoming)

        dsp.swapRoles()

        incoming.addListener(playbackListener)
        incoming.addAnalyticsListener(formatListener)
        adoptFormatOf(incoming)

        mediaSession?.player = newSessionPlayer(incoming, requireNotNull(crossfade))

        incoming.volume = 1f
        outgoing.stop()
        outgoing.clearMediaItems()
        outgoing.volume = 1f

        swappingMediaId = null
        refreshCustomLayouts()

        onTrackBecameCurrent(
            incoming.currentMediaItem,
            previousEnded = false,
            reason = Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED,
            alreadyAudible = true,
        )
    }

    /** Reopens the current song through YouTube and remembers that choice. */
    private fun revertCurrentToOriginal() {
        val activePlayer = player ?: return
        val index = activePlayer.currentMediaItemIndex
        if (index !in 0 until activePlayer.mediaItemCount) return
        val song = activePlayer.currentMediaItem?.toSong() ?: return
        if (!song.hasYouTubeOriginal() ||
            song.localUri != null ||
            OriginalVersion.isPinned(song.videoId)
        ) {
            return
        }

        OriginalVersion.pin(song.videoId)
        val position = activePlayer.currentPosition
        val wasPlaying = activePlayer.isPlaying
        swappingMediaId = song.videoId
        activePlayer.replaceMediaItem(index, song.toDirectYouTubeMediaItem())
        activePlayer.seekTo(index, position)
        if (PlaybackResumePolicy.shouldResume(wasPlaying, activePlayer.playWhenReady)) activePlayer.play()
        refreshCustomLayouts()
    }

    /**
     * Swaps the current track to an alternate version (video/audio).
     * This is called from the UI when the user wants to switch between
     * video and audio versions of a track.
     */
    private fun swapCurrentToVersion(args: Bundle) {
        val activePlayer = player ?: return
        val index = activePlayer.currentMediaItemIndex
        if (index !in 0 until activePlayer.mediaItemCount) return
        val song = activePlayer.currentMediaItem?.toSong() ?: return

        val targetVideoId = args.getString("targetVideoId")
        val targetIsVideo = args.getBoolean("targetIsVideo", false)

        if (targetVideoId == null || targetVideoId == song.videoId) return
        if (targetIsVideo) {
            TrackLog.w("BitChord", "blocked legacy video request from replacing the audio item", song.videoId)
            return
        }

        val position = activePlayer.currentPosition
        val wasPlaying = activePlayer.isPlaying
        // The new item has a different id, so the transition callback must be
        // told to treat it as the same listen, not a new track to record.
        swappingMediaId = targetVideoId
        PlaybackTracker.onVersionSwapped(song.videoId, targetVideoId)

        // Create the target song with the appropriate flags
        val targetSong = song.copy(
            videoId = targetVideoId,
            isVideo = targetIsVideo,
            isVideoOrigin = if (targetIsVideo) false else song.isVideoOrigin,
        )

        activePlayer.replaceMediaItem(index, targetSong.toMediaItem())
        activePlayer.seekTo(index, position)
        if (PlaybackResumePolicy.shouldResume(wasPlaying, activePlayer.playWhenReady)) activePlayer.play()
        refreshCustomLayouts()
    }

    private fun toggleFavoriteFromNotification(videoId: String) {
        favoriteActionJob?.cancel()
        val previous = LikeState.overrides.value[videoId] ?: LikeStatus.INDIFFERENT
        val target = if (previous == LikeStatus.LIKE) {
            LikeStatus.INDIFFERENT
        } else {
            LikeStatus.LIKE
        }

        // Match the player UI: update both surfaces immediately, then reconcile
        // the optimistic state with YouTube in the background.
        LikeState.set(videoId, target)
        refreshCustomLayouts()
        val currentSong = player?.currentMediaItem?.toSong()?.takeIf { it.videoId == videoId }
        favoriteActionJob = scope.launch {
            YtMusicRepository.rate(videoId, target)
                .onSuccess {
                    com.music.bitchord.data.PlaylistSnapshotCache.mutateActive(
                        this@PlaybackService,
                        YtMusicRepository.LIKED_MUSIC,
                    ) { rows ->
                        if (target == LikeStatus.LIKE) {
                            if (currentSong == null || rows.any { it.videoId == videoId }) rows
                            else listOf(currentSong) + rows
                        } else {
                            rows.filterNot { it.videoId == videoId }
                        }
                    }
                }
                .onFailure {
                    LikeState.set(videoId, previous)
                    refreshCustomLayouts()
                    TrackLog.w("BitChord", "notification favorite failed: ${it.message}", about = videoId)
                }
        }
    }

    /**
     * Both players, built identically. Only [ownsSession] differs, and only at
     * construction — it moves at every handoff, see [setSessionOwner].
     *
     * They share the media source factory, so whichever one is arming reads from
     * the same on-disk cache the other is playing out of rather than
     * re-resolving a stream URL for audio that is already local.
     */
    private fun buildPlayer(
        stages: SessionDsp.Chain,
        ownsSession: Boolean,
    ): ExoPlayer {
        val playerToken = Any()
        val role = if (ownsSession) PlaybackBufferRole.ACTIVE else PlaybackBufferRole.STANDBY
        val loadControl = playbackLoadControl(role)
        return ExoPlayer.Builder(this)
            .setRenderersFactory(silenceSkippingRenderers(stages.spatial, stages.equalizer, stages.filter, stages.loudness, playerToken))
            .setMediaSourceFactory(requireNotNull(mediaSourceFactory))
            .setLoadControl(loadControl)
            .setAudioAttributes(AUDIO_ATTRIBUTES, /* handleAudioFocus = */ ownsSession)
            // Direct USB and AAudio exclusive feed the DAC from this process.
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setMaxSeekToPreviousPositionMs(BACK_RESTARTS_AFTER_MS)
            .build().also {
                bufferControls[it] = loadControl
                bitPerfectPlayerTokens[it] = playerToken
            }
    }

    /**
     * Moves the session onto the player the crossfade has just started the
     * incoming track on. This is the whole of the handoff: no seek, no
     * re-buffer, and no audio rendered twice.
     *
     * Order matters in one place — focus is released on the outgoing player
     * *before* the incoming one asks for it, so the app never holds two focus
     * requests at once and never briefly holds none.
     */
    private fun adoptPlayer(outgoing: ExoPlayer, incoming: ExoPlayer) {
        setSessionOwner(outgoing, owns = false)
        setSessionOwner(incoming, owns = true)

        outgoing.removeListener(playbackListener)
        outgoing.removeAnalyticsListener(formatListener)
        // The fields move before the listeners are attached, so anything the
        // first callback reads already describes the new arrangement.
        player = incoming
        BitPerfectOutput.setAudiblePlayer(bitPerfectPlayerTokens[incoming])
        spare = outgoing
        updatePlayerBufferRoles(outgoing, incoming)
        dsp.swapRoles()
        incoming.addListener(playbackListener)
        incoming.addAnalyticsListener(formatListener)
        adoptFormatOf(incoming)

        mediaSession?.player = newSessionPlayer(incoming, requireNotNull(crossfade))

        // The queue moving on used to arrive here as an item transition on the
        // one player that owned the queue. It cannot any more — the incoming
        // track started as its own player's *first* item, which fires on a
        // player nothing was listening to yet — so the bookkeeping that hung off
        // that callback is driven explicitly instead. Without this the crossfade
        // would silently stop scrobbling, stop writing history, stop honouring
        // "sleep after this song" and stop reading ahead.
        onTrackBecameCurrent(
            incoming.currentMediaItem,
            previousEnded = true,
            reason = Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
            alreadyAudible = true,
        )

        // A crossfade starts the incoming item on the player that was idle, so
        // it never delivers onMediaItemTransition to playbackListener. Keep
        // AutoPlay's refill on the same track-change path as the ordinary
        // player transition: otherwise the initial suggestions are consumed
        // one by one and a long background session eventually runs dry.
        queue.autoplayLoadJob?.cancel()
        queue.autoplayLoadJob = null
        queue.autoplaySeed = null
        queue.loadAutoplayForCurrentTrack()
    }

    /**
     * Only one player may handle audio focus at a time.
     *
     * Two focus-handling players in one process fight each other: the standby
     * taking focus as it starts would have Media3 pause the player that lost it,
     * cutting the outgoing track dead instead of fading it. Focus follows the
     * session. "Becoming noisy" is [outputTriggers]' to hear: only Bluetooth loss pauses.
     */
    private fun setSessionOwner(target: ExoPlayer, owns: Boolean) {
        target.setAudioAttributes(AUDIO_ATTRIBUTES, /* handleAudioFocus = */ owns)
    }

    /**
     * Where a tap on the session lands. Media3 uses this both as the media
     * notification's contentIntent and as the session activity handed to the
     * platform MediaSession.
     *
     * This is not cosmetic on One UI: Samsung's Now Bar / Live Notification
     * chip is a launcher for the session, so a session that advertises nowhere
     * to go is skipped and only the plain shade notification survives. Same
     * reason the notification itself was previously un-tappable.
     */
    private fun sessionActivity(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            // MainActivity is singleTask, so this resumes the existing task
            // rather than stacking a second copy of the UI.
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun registerCurrentPlay() {
        player?.currentMediaItem?.mediaId?.let(PlaybackTracker::onPlaying)
    }

    /**
     * Everything that has to happen when a different song becomes the one
     * playing: history, scrobbles, ListenBrainz, the sleep timer, read-ahead
     * and the second look for a better copy.
     *
     * Called from two places, and it has to be, because there are now two ways
     * for the current song to change. ExoPlayer's own item transition covers
     * the ordinary ones — the queue advancing, a skip, a repeat. A crossfade
     * covers none of them: the incoming track starts life as the *first* item
     * of the other player, which fires a transition on a player nothing is
     * listening to yet, so [adoptPlayer] calls this by hand at the handoff.
     * Before that split existed this logic lived inside the callback, and
     * moving to two players would have silently stopped every crossfaded track
     * from being scrobbled, recorded, or read ahead for.
     *
     * @param previousEnded whether the song being replaced ran to its end, as
     *   opposed to being skipped past. Only an ended song is a listen.
     * @param alreadyAudible whether the track was already sounding when it
     *   became current, which is only true of a crossfade handoff.
     */
    private fun onTrackBecameCurrent(
        mediaItem: MediaItem?,
        previousEnded: Boolean,
        reason: Int,
        alreadyAudible: Boolean = false,
    ) {
        val exoPlayer = player ?: return
        if (mediaItem != null) recordPlaybackMemory("track")
        queue.syncBoundedContextCursor(exoPlayer, mediaItem)
        if (queue.boundedContextWindow != null && !ListenTogether.state.value.inParty) {
            queue.saveBoundedContextSnapshot(exoPlayer)
        }
        currentAudioInputFormat = null
        NerdStats.onTrackTransition(mediaItem?.mediaId)
        // A rendition discarded and fetched again comes back under the same
        // URI, so a size measured for the last track isn't kept past it.
        nerdStats.measuredBitrateCache.clear()
        AudioOutputStatus.onTrackTransition()
        // The entry this track is read from now counts as played — the only
        // kind the Cached songs folder lists. See [AudioCache.Origin].
        mediaItem?.let { AudioCache.notePlayed(it.toSong(), it.localConfiguration?.uri) }
        readAhead.scheduleForeignCachePurge()
        mediaItem?.mediaId?.let { id ->
            nerdStats.resolveLocalBitrate(id, mediaItem)
        }

        // A crossfade handoff never fires [formatListener] for the entering
        // track — [CrossfadeController] starts its decoder during ARMING,
        // while the listener is still on the outgoing player, and it isn't
        // reattached until this handoff, by which point the format has
        // already been reported once and won't be again. The claim from
        // source resolution stands in until the decoder itself confirms or
        // corrects it — see [formatListener]'s onAudioInputFormatChanged.
        dsp.activeTrackIsDolbyAtmos = NerdStats.declaredFormat(mediaItem?.mediaId)?.isDolbyAtmos == true
        dsp.applySpatialAudioEnabled()

        // A genuinely different track, so the gain is re-read for it. A
        // quality upgrade never reaches here — it returns early in
        // [Player.Listener.onMediaItemTransition] via [swappingMediaId] — which
        // is precisely what carries the applied gain across the swap.
        dsp.setupLoudness(mediaItem?.mediaId)
        if (mediaItem == null || !nerdStats.isLocalPlayback(mediaItem.mediaId, mediaItem)) {
            dsp.scheduleLoudnessRetry(mediaItem?.mediaId)
        }

        // Keep a real, bounded history in the player rather than merely hiding
        // old rows in Compose. MediaController mirrors the playlist across the
        // session boundary, persistence snapshots it, and crossfade duplicates
        // it onto the standby player, so letting completed entries accumulate
        // made every one of those paths progressively more expensive.
        val expiredHistory = queueHistoryTrimCount(exoPlayer.currentMediaItemIndex)
        if (expiredHistory > 0 && !queue.isQueueUndoRestoring(exoPlayer)) {
            if (queue.boundedContextWindow != null) {
                // In bounded mode the logical QueueWindow owns repeat/cycle
                // state. The player timeline only retains the recent history;
                // rotating expired rows would reintroduce them ahead of the
                // logical cursor and make a cycle look unconsumed.
                exoPlayer.removeMediaItems(0, expiredHistory)
            } else if (exoPlayer.repeatMode == Player.REPEAT_MODE_ALL) {
                // Repeat-all still means the whole queue. Rotate history that
                // has fallen out of the visible 25-song window to the end
                // instead of deleting it; it becomes upcoming again in the
                // same order and the loop can continue indefinitely.
                exoPlayer.rotateExpiredHistory(expiredHistory)
            } else {
                exoPlayer.removeMediaItems(0, expiredHistory)
            }
        }
        queue.scheduleBoundedContextTopUp()
        // A *different* track is a clean slate for [recoverFrom], and so is the
        // same track becoming current for any reason other than that method's
        // own retry. The distinction is the whole of the reported loading loop.
        //
        // This was an unconditional clear, on the reasoning that the count exists
        // to stop one broken stream looping rather than to hold a grudge for the
        // session — and that reasoning is right about the listener pressing play
        // again, which is why it is kept below. What it missed is that "a track
        // became current" is not the same event as "something other than the
        // retry happened": ExoPlayer fires a transition for PLAYLIST_CHANGED and
        // for SEEK, and [recoverFrom]'s recovery *is* a seek — so the counter was
        // reset by the very retries it was counting. The report shows four resets
        // in 2m41s, each followed by a fresh "attempt 1", eight failures against
        // a budget of two, and roughly twenty-seven full resolve walks for one
        // unplayable track. [retryingMediaId] is the one case that must not
        // reset; everything else still does.
        val becameCurrent = mediaItem?.mediaId
        if (becameCurrent == null || becameCurrent != retryingMediaId) {
            recoveries.clear()
        }
        retryingMediaId = null

        // Where the wait starts, for the log in onIsPlayingChanged — unless
        // there was no wait. A crossfaded track has been audible for as long as
        // it has been current, so `onIsPlayingChanged` will never fire for it
        // and an armed timer would sit there until some unrelated buffering
        // blip tripped it, reporting a wait of seconds for a track that started
        // instantly. Measured one at 16871ms.
        trackSelectedAt = if (alreadyAudible) null else SystemClock.elapsedRealtime()
        if (alreadyAudible) {
            TrackLog.d(
                "BitChord",
                "TIMING first audio: 0ms, the crossfade covered it",
                about = mediaItem?.mediaId,
            )
            // The other way a track becomes audible. `onIsPlayingChanged` never
            // fires across a crossfade handoff — the incoming track has been
            // sounding since before it was current — so without this a blended
            // advance would leave every track looking like it never started.
            audibleMediaId = mediaItem?.mediaId
            consecutiveErrorSkips = 0
        }
        // And the same instant on the wall clock, which is the one
        // logcat stamps its lines with — see [TrackLog].
        mediaItem?.mediaId?.let(TrackLog::onTrackStarted)
        // A play beginning is what ends the last one's upgrade verdict. Here
        // rather than in [QualityUpgrade.forget] because that runs on the
        // failure and rollback paths, where a previous "no" is exactly what
        // should be kept.
        mediaItem?.mediaId?.let {
            QualityUpgrade.onPlaybackStarted(
                it,
                mediaItem.localConfiguration?.uri?.let(QualityUpgrade::cacheTag),
            )
        }
        TrackLog.d(
            "BitChord",
            "TIMING track selected: ${mediaItem?.mediaId} (reason=$reason)",
            about = mediaItem?.mediaId,
        )

        // currentPosition already belongs to the new item by now, so
        // the outgoing track is closed out on the last sampled value.
        val prevPlayedMs = lastPositionSeconds * 1000L
        PlaybackTracker.onTrackChanged(lastPositionSeconds)
        lastPositionSeconds = 0

        // And the local record, which needs the transition even when the track
        // id doesn't change: repeat-one plays the same song again, and without
        // this the second play through is a continuation of the first and is
        // never counted.
        ListeningRecorder.onStopped()
        val newSong = mediaItem?.toSong()
        val durationMs = exoPlayer.duration.takeIf { it > 0 }
        presence.onTrackStarting(newSong, durationMs, exoPlayer.isPlaying)

        // ListenBrainz: submit finished for old song, playing_now for new song.
        // The finished listen only counts when the track actually ended —
        // an auto-advance, a repeat, or a crossfade at the very end. A
        // manual skip (SEEK) means the song wasn't listened to, so it must
        // not be scrobbled.
        val ended = previousEnded
        val prevSong = presence.listeningSong
        val prevDurMs = presence.listeningDurationMs
        if (prevSong != null) {
            if (ended || prevPlayedMs >= 30_000L || (prevDurMs != null && prevDurMs > 0L && prevPlayedMs * 2L >= prevDurMs)) {
                SessionTasteFeedback.recordCompletedOrLiked(prevSong)
            } else if (
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK &&
                prevPlayedMs < SessionTasteFeedback.EARLY_SKIP_THRESHOLD_MS &&
                prevSong.queueTier != com.music.bitchord.data.model.QueueTier.USER_QUEUE
            ) {
                if (SessionTasteFeedback.recordEarlySkip(prevSong)) {
                    val cooledArtist = SessionTasteFeedback.primaryArtistKey(prevSong)
                    if (cooledArtist.isNotBlank()) {
                        val currentIdx = exoPlayer.currentMediaItemIndex
                        for (i in exoPlayer.mediaItemCount - 1 downTo currentIdx + 1) {
                            val upcoming = exoPlayer.getMediaItemAt(i).toSong()
                            if (upcoming.queueTier == com.music.bitchord.data.model.QueueTier.AUTOPLAY &&
                                SessionTasteFeedback.primaryArtistKey(upcoming) == cooledArtist
                            ) {
                                exoPlayer.removeMediaItem(i)
                            }
                        }
                    }
                }
            }
        }
        presence.onTrackListen(newSong, durationMs, exoPlayer.isPlaying, ended)

        // The renderer is still configured for the track that just ended at
        // this point. Clear its measurements before Discord takes its snapshot
        // too, otherwise a new lossy track briefly inherits the previous
        // track's Lossless/Atmos line and that stale network push can win the
        // race against the decoder's correction.
        NerdStats.current.value = null

        // Discord: the whole of "live updating" for a card whose bar Discord
        // draws itself. Only a track change needs a new presence; the countdown
        // in between is Discord's own arithmetic.
        presence.pushIfPlaying(exoPlayer)

        // "Sleep after this song": the queue moving on by itself is the
        // moment the track the user meant has finished. REPEAT counts
        // too, or the timer would never fire with repeat-one on.
        if (ended && SleepTimer.afterTrack.value) {
            exoPlayer.pause()
            SleepTimer.cancel()
        }
        if (exoPlayer.isPlaying) registerCurrentPlay()
        queue.savePlaybackState(exoPlayer)
        readAhead.convertVideosAround(exoPlayer)
        readAhead.prefetchAround(exoPlayer)
        // The second look belongs to the track it was started for; the
        // queue moving on ends it — unless it is already proving what it
        // found, see [cancelStaleUpgradeJob] — and starts the new
        // track's own, which nothing else here would. The
        // track arriving has usually been resolved already, by
        // ExoPlayer preparing the next item while this one played, so
        // it is pending by now; the ones that aren't are picked up by
        // the sampler in [reportProgress].
        upgrade.cancelStaleUpgradeJob()
        upgrade.lookForBetterCopy(exoPlayer)
        // Covers crossfades too: a blended advance never reaches
        // onMediaItemTransition, and [adoptPlayer] calls this handler by hand.
        publishWidgetState()
        lyrics.load()
        if (exoPlayer.isPlaying) lyrics.start()
    }

    /**
     * How many times each track has been picked up off the floor, so a stream
     * that fails the same way every time stops rather than loops. Reset when
     * the queue genuinely moves on, not when a track merely re-prepares.
     */
    private val recoveries = mutableMapOf<String, Int>()

    /**
     * The track [recoverFrom] is about to seek-and-prepare, so that the
     * transition its own retry may fire can be told from the queue moving on or
     * the listener asking again — see [onTrackBecameCurrent]. Cleared by the
     * transition it describes, the same way [swappingMediaId] is.
     */
    private var retryingMediaId: String? = null

    /**
     * Whether [error] was the connection's fault rather than the bytes': the
     * network failed or timed out, a URL had expired, or there was no
     * connection to begin with. Such a failure says nothing against what is
     * cached, so recovery keeps every complete entry — see [AudioCache.discard].
     */
    private fun isNetworkFault(error: PlaybackException): Boolean =
        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
            AudioCache.isOffline()

    /**
     * Puts a track that died mid-read back on its feet.
     *
     * Two things get thrown away before trying again, because both have been
     * seen to be the actual fault and neither is visible from the exception:
     *
     *  - The cached bytes. An entry filled from two different files reads
     *    fine until playback reaches the seam and then throws forever, and no
     *    number of retries against the same entry will do anything else.
     *  - The choice of who serves the track. If the source that was picked is
     *    the one handing over something unreadable, resolving again from
     *    scratch is the only way to land anywhere else.
     *
     * The position is kept: this should look like a hiccup, not like the song
     * starting over.
     */
    private fun recoverFrom(error: PlaybackException, player: ExoPlayer) {
        if (AudioErrorRecovery.isOutputError(error.errorCode)) {
            recoverFromOutputError(player)
            return
        }
        val item = player.currentMediaItem ?: return
        val mediaId = item.mediaId
        val uri = item.localConfiguration?.uri
        val position = player.currentPosition.coerceAtLeast(0L)
        val attempts = recoveries.getOrDefault(mediaId, 0) + 1
        recoveries[mediaId] = attempts
        TrackLog.w(
            "BitChord",
            "playback failed for $mediaId at ${position}ms (${error.errorCodeName}), attempt $attempts",
            error,
            about = mediaId,
        )
        // A local file that is not there is the one failure retrying cannot
        // touch, and the only one where the fix is to stop asking for the file.
        //
        // Everything below this point recovers a *stream*: it discards cached
        // bytes, releases the choice of who serves the track, and prepares the
        // same item again. Against `file:///…/Drake - Janice STFU.m4a` that is
        // all wasted — the uri is baked into the item already in the timeline,
        // so `prepare()` reopens the identical dead path and fails identically.
        // Observed as eight `ERROR_CODE_IO_FILE_NOT_FOUND`s in three seconds
        // against a download whose file had been deleted from a file manager,
        // ending in a track that simply refused to play.
        //
        // Rebuilding the item without its local uri is what turns that into a
        // stream, and dropping the record is what stops the next play walking
        // into the same hole. Deliberately ahead of the verdict and the attempt
        // budget below: this is not an attempt spent, it is a different source.
        if (error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND &&
            restreamMissingLocalFile(player, item, uri, position)
        ) {
            return
        }
        // A manifest read as audio is not a broken stream, and everything below
        // this line would treat it as one. Ahead of the verdict and the attempt
        // budget for the same reason as the local-file case above: this is not
        // an attempt spent on the same stream, it is the same stream opened
        // correctly for the first time.
        if (error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED &&
            replayAsManifest(player, item, uri, position)
        ) {
            return
        }
        // An addon/JioSaavn stream gets one chance. If it fails after selection,
        // retrying the ordinary item only lets the same deterministic lookup win
        // again. Rebuild it as an explicit YouTube request instead. This also
        // clears a DASH/HLS MIME left on an upgraded item, which otherwise makes
        // Media3 parse YouTube's WebM bytes as a manifest forever.
        if (fallbackFailedAlternativeToYouTube(item, uri, position, error)) return
        // Giving up on the *retry*, not on everything below it.
        //
        // A track that has exhausted its attempts is not finished with.
        // [recoveries] is cleared the moment any track becomes current, so the
        // listener who presses play again gets a fresh count — and used to get,
        // along with it, the exact URL that had just failed three times.
        // [StreamChoice] outlives this method by [StreamChoice.TTL_MS], and the
        // resolving factory reads it *before* it resolves anything, so the
        // replay failed instantly and in silence: no resolve logged, no lookup
        // attempted, and none of the refusals recorded below ever consulted,
        // because reaching them means getting as far as resolving. Fifteen
        // minutes of a track that cannot be played and does not even try, which
        // to the listener is a track that is permanently broken. Reported as
        // "sometimes songs don't play even if I've played it before", and the
        // 1.4 log of one shows it exactly — a selection, five seconds, a 404,
        // and not one resolver line in between.
        //
        // So everything from here to the discard runs either way, and only the
        // seek-and-prepare at the end is skipped.
        //
        // A verdict counts as exhausting the attempts immediately. The resolver
        // only throws [StreamResolver.PermanentlyUnplayableException] once it has
        // established that no client, no session and no extraction can serve the
        // track, so the two further attempts this would otherwise spend are two
        // more full walks for an answer already in hand — and in the report they
        // were exactly that, at roughly seventeen youtubei requests each.
        val verdict = permanentReason(error)
        val givingUp = verdict != null || attempts > MAX_RECOVERIES
        // A track that has never made a sound has *failed to start*, whatever
        // the error was, and the queue should move past it once the attempts are
        // spent — see [skipReason]. Read here rather than after the delay below,
        // because the seek-and-prepare of an unrelated recovery could move the
        // player on in between.
        val neverStarted = audibleMediaId != mediaId
        if (verdict != null) {
            TrackLog.w("BitChord", "$mediaId cannot be played: $verdict", about = mediaId)
        } else if (givingUp) {
            TrackLog.w("BitChord", "$mediaId has failed $attempts times; leaving it alone", about = mediaId)
        }
        // The upgraded rendition goes with the cache entry it lived in, so the
        // marker on the URI would otherwise point at nothing.
        QualityUpgrade.forget(mediaId)
        // A track that died on an upgraded URI died on the *upgrade*, and it
        // must not be offered that same swap again the moment it recovers.
        // Left unrecorded, the second look starts over on the retry, finds the
        // same FLAC at the same dead URL, cuts the audio for it again, and
        // fails again — twice more before [MAX_RECOVERIES] stops it. Observed
        // on a Tidal URL answering ERROR_CODE_IO_BAD_HTTP_STATUS.
        //
        // This is also the other half of what [StreamChoice.isSubstitute]
        // cannot see below: a track that started on YouTube and swapped to a
        // module mid-song (see [QualityUpgrade]) was remembered by
        // [StreamChoice] as an *un*substituted YouTube choice — the swap
        // never went through [StreamChoice.remember] at all — so a die on
        // this URI is invisible to the `isSubstitute` check even though it is
        // exactly the same failure: a module handed over a URL it cannot
        // actually serve. Left as it was, [resolveWithModulePriority] — the
        // only place that reads [StreamChoice.substitutesRefused] — kept
        // racing the same broken module on every single retry, because
        // nothing had ever told it to stop. Observed on a Tidal DASH manifest
        // that came back malformed 23 times in two minutes, once for every
        // tap of the play button.
        val diedOnModuleStream = uri?.let(QualityUpgrade::cacheTag)
            ?.let { it == "hifi" || it.startsWith("hifi-") } == true
        if (diedOnModuleStream) {
            QualityUpgrade.refuseUpgrades(mediaId)
        }
        // Whatever failed took its claimed format with it. The stream that
        // recovers is a different one and has not promised anything yet, so
        // leaving the old claim behind is how a badge earned by a FLAC ends up
        // sitting over the Opus that replaced it.
        NerdStats.clearDeclared(mediaId)
        // A track that died on a substituted stream died on the *substitution*,
        // and the retry must not be free to make the same one again. The lookup
        // behind it is deterministic and, by the second attempt, cached — so it
        // wins the race against YouTube by the same margin it won it the first
        // time and hands back the identical dead URL, until [MAX_RECOVERIES]
        // stops trying. That is a track that never plays at all while a working
        // YouTube URL sits in [StreamResolver]'s cache, resolved and unused.
        // The same reasoning as [QualityUpgrade.refuseUpgrades] above, for the
        // substitution that happens *before* the first note rather than after.
        // Read before the forget below, which is what clears the evidence.
        uri?.getQueryParameter("v")
            ?.takeIf { diedOnModuleStream || StreamChoice.isSubstitute(it) }
            ?.let { videoId ->
                StreamChoice.refuseSubstitutes(videoId)
                TrackLog.w(
                    "BitChord",
                    "$videoId broke on a substituted stream; YouTube serves it for now",
                    about = mediaId,
                )
                // And no swapping back to it mid-song either: the second look asks
                // the same catalogues the same question and would cut the audio that
                // just recovered to land on the same refusal.
                QualityUpgrade.refuseUpgrades(videoId)
            }
        uri?.getQueryParameter("v")?.let(StreamChoice::forget)
        // Read now, not after the delay: it describes the failure, and the
        // connection may be back by then.
        val networkFault = isNetworkFault(error)
        scope.launch(TrackLog.about(mediaId)) {
            // Long enough for the released source to let go of the cache keys
            // about to be removed, short enough to read as a stutter.
            delay(RECOVERY_DELAY_MS)
            uri?.let { withContext(Dispatchers.IO) { AudioCache.discard(it, keepComplete = networkFault) } }
            // The bytes go even when nothing is going to be prepared after
            // them. A half-filled entry whose owner has just been forgotten is
            // the seam this file's [StreamChoice] note is about: the next play
            // resolves freely, lands on a different source, and streams it into
            // the middle of the last one. Releasing the choice without dropping
            // the bytes would trade one stuck track for a corrupt one.
            if (givingUp) {
                // A track nobody can play must not leave the player parked in
                // IDLE on it. Nothing else in this service calls prepare() again,
                // so before this the queue simply stopped: the notification kept
                // showing the song, the play button kept doing nothing, and from
                // the outside that is indistinguishable from a hung app — which
                // is what the report describes and what "it was stuck on my
                // phone too" means. Moving on is the only honest answer.
                skipReason(verdict, error, neverStarted, attempts)?.let { reason ->
                    withContext(Dispatchers.Main) { skipPastUnplayable(mediaId, reason) }
                }
                return@launch
            }
            withContext(Dispatchers.Main) {
                val player = this@PlaybackService.player ?: return@withContext
                if (player.currentMediaItem?.mediaId != mediaId) return@withContext
                TrackLog.d("BitChord", "retrying $mediaId from ${position}ms")
                // Claimed before the seek, so the transition it may fire is
                // recognised as this retry rather than read as a fresh start and
                // handed a fresh attempt budget.
                retryingMediaId = mediaId
                player.seekTo(player.currentMediaItemIndex, position)
                player.prepare()
            }
        }
    }

    /**
     * Replaces a failed addon/JioSaavn/quality-upgrade rendition with YouTube
     * audio and never offers the failed source again during this playback.
     */
    private fun fallbackFailedAlternativeToYouTube(
        item: MediaItem,
        uri: Uri?,
        position: Long,
        error: PlaybackException,
    ): Boolean {
        val playbackUri = uri ?: return false
        // A track the listener picked from an addon is that addon's or nothing:
        // a YouTube Opus copy under it is a different, lesser recording they
        // did not ask for. Let the ordinary retry/skip path deal with it.
        if (playbackUri.authority == "source") return false
        val videoId = playbackUri.getQueryParameter("v")
        val substituted = videoId?.let(StreamChoice::isSubstitute) == true
        if (!PlaybackFallback.isAlternative(playbackUri.toString(), substituted)) return false
        return replaceWithYouTube(
            item = item,
            playbackUri = playbackUri,
            position = position,
            keepComplete = isNetworkFault(error),
            why = "failed on a higher-quality source",
        )
    }

    /**
     * Puts [item] back on YouTube's own audio at [position], and never offers
     * the source it was on again during this playback. Shared by a stream that
     * failed and one that opened fine and turned out to be the wrong length —
     * see [checkSubstituteLength].
     *
     * @param keepComplete see [AudioCache.discard]: true only when the fault
     *   was the network's, so the bytes on disk are not to blame.
     */
    private fun replaceWithYouTube(
        item: MediaItem,
        playbackUri: Uri,
        position: Long,
        keepComplete: Boolean,
        why: String,
    ): Boolean {
        val videoId = playbackUri.getQueryParameter("v")
        val fallback = item.toYouTubeFallbackMediaItem() ?: return false
        val mediaId = item.mediaId

        QualityUpgrade.forget(mediaId)
        QualityUpgrade.refuseUpgrades(mediaId)
        videoId?.let {
            StreamChoice.refuseSubstitutes(it)
            StreamChoice.forget(it)
        }
        NerdStats.clearDeclared(mediaId)
        recoveries.remove(mediaId)
        TrackLog.w(
            "BitChord",
            "$mediaId $why; falling back to YouTube audio",
            about = mediaId,
        )

        scope.launch(TrackLog.about(mediaId)) {
            delay(RECOVERY_DELAY_MS)
            withContext(Dispatchers.IO) { AudioCache.discard(playbackUri, keepComplete = keepComplete) }
            withContext(Dispatchers.Main) {
                val live = this@PlaybackService.player ?: return@withContext
                if (live.currentMediaItem?.mediaId != mediaId) return@withContext
                swappingMediaId = mediaId
                live.replaceMediaItem(live.currentMediaItemIndex, fallback)
                live.seekTo(live.currentMediaItemIndex, position)
                live.prepare()
            }
        }
        return true
    }

    /**
     * Swaps a track whose downloaded file has gone missing back onto a stream,
     * in place and at the same position.
     *
     * The file was downloaded and then deleted from under the app — a file
     * manager, a cleaner, a wiped SD card — leaving [Downloads]' record pointing
     * at nothing. [Song.toMediaItem] checks that record before it builds an
     * item, but only at build time: an item already sitting in the timeline was
     * built when the file was still there can retain that stale URI while it
     * waits in the live queue. This is the other end of that, and the only one
     * that can see the file is gone rather than guess.
     *
     * The record goes first, then the item is rebuilt from its own metadata with
     * the local uri stripped, which sends [Song.toMediaItem] down its streaming
     * branch. Position is kept, so this reads as the hiccup [recoverFrom] is
     * written around rather than the song starting over.
     *
     * @return false when this is not that situation and the caller should carry
     *   on with its ordinary stream recovery — including the case where stripping
     *   the local uri changes nothing, which is a device-library track whose
     *   mediaId *is* the missing file and for which there is no stream to fall
     *   back to. Returning true there would be a swap that fixes nothing, on a
     *   loop.
     */
    private fun restreamMissingLocalFile(
        player: ExoPlayer,
        item: MediaItem,
        uri: Uri?,
        position: Long,
    ): Boolean {
        val scheme = uri?.scheme
        if (scheme != "file" && scheme != "content") return false
        val mediaId = item.mediaId

        Downloads.forgetMissing(mediaId)
        val restreamed = item.toSong().copy(localUri = null, localPath = null).toMediaItem()
        if (restreamed.localConfiguration?.uri == uri) {
            TrackLog.w(
                "BitChord",
                "$mediaId is a local file that is gone and has no stream behind it",
                about = mediaId,
            )
            return false
        }

        TrackLog.w(
            "BitChord",
            "$mediaId was downloaded but $uri is gone; streaming it instead",
            about = mediaId,
        )
        // Not claimed as [retryingMediaId], unlike the seek-and-prepare retry
        // below: that flag exists to stop a retry against the *same* stream
        // refilling its own attempt budget, and this is a different source
        // entirely. Letting the transition clear the count is the right answer
        // here — a stream that has never been tried deserves the full budget.
        recoveries.remove(mediaId)
        player.replaceMediaItem(player.currentMediaItemIndex, restreamed)
        player.seekTo(player.currentMediaItemIndex, position)
        player.prepare()
        return true
    }

    /**
     * Reopens a track whose stream turned out to be a manifest, with the type
     * declared this time.
     *
     * The net under everything else in this file that tries not to reach a
     * manifest through a progressive source — [StreamContainer] has the full
     * account of why one cannot be played that way and how it happens anyway.
     * The live path now declines to substitute one at all, but that is only the
     * `bitchord://watch?v=…` half: a track queued from a module's own search
     * results plays through `bitchord://source?…`, is resolved by that module
     * and by nothing else, and has no YouTube copy to start on. For those there
     * is no choice to make in advance, and this is the only place that can see
     * what actually came back.
     *
     * What makes it safe to act on is that the URL is not in doubt. The
     * resolving data source records what it served ([StreamContainer.served]),
     * so this is not an inference from an error code — the error only says
     * "nothing could read these bytes", and the record says the bytes were an
     * `.mpd`. Declaring the type is then most of the fix: same resolved URL,
     * same position, a `DashMediaSource` instead of a progressive one. The
     * virtual playback URI must also differ, because Media3 otherwise updates
     * the existing progressive source in place and never asks
     * [DefaultMediaSourceFactory] to build the DASH source.
     *
     * The cached bytes go first. They are the manifest, written under the
     * track's ordinary key by the read that failed, and leaving them there
     * invites the segments that follow to be appended to an index — the seam
     * this file's [StreamChoice] note is about, reached from a new direction.
     * [StreamChoice] itself is deliberately left alone: the whole point is to
     * come back to the *same* stream, and forgetting the pin would send the
     * reopen off to race for a different one.
     *
     * @return false when this is not that situation — no record, nothing
     *   manifest-shaped, or an item that already declares its type and so has
     *   failed for some other reason — and the caller should carry on with its
     *   ordinary stream recovery.
     */
    private fun replayAsManifest(
        player: ExoPlayer,
        item: MediaItem,
        uri: Uri?,
        position: Long,
    ): Boolean {
        val mediaId = item.mediaId
        // Already declared, and still unreadable: this is a real failure and
        // re-preparing the identical item would only spend the budget on it.
        if (item.localConfiguration?.mimeType != null) return false
        val mime = StreamContainer.manifestServing(mediaId) ?: return false
        val playbackUri = uri ?: return false
        val reopenedUri = StreamContainer.markedForManifestReopen(playbackUri.toString(), mime)
        if (reopenedUri == playbackUri.toString()) return false

        TrackLog.w(
            "BitChord",
            "$mediaId was served a manifest through a progressive source; reopening it as $mime",
            about = mediaId,
        )
        // Not claimed as [retryingMediaId], on the same reasoning as
        // [restreamMissingLocalFile]: that flag stops a retry against the same
        // stream refilling its own budget, and this is the first attempt this
        // stream has had that could possibly work.
        recoveries.remove(mediaId)
        val declared = item.buildUpon()
            // MIME selects DashMediaSource/HlsMediaSource; the marker makes
            // Media3 actually rebuild rather than update ProgressiveMediaSource.
            .setUri(reopenedUri)
            .setMimeType(mime)
            .build()
        scope.launch(TrackLog.about(mediaId)) {
            withContext(Dispatchers.IO) { AudioCache.discard(playbackUri) }
            withContext(Dispatchers.Main) {
                val live = this@PlaybackService.player ?: return@withContext
                // The queue can move while the discard runs, and replacing the
                // current item then would rewrite whatever the listener skipped
                // to instead.
                if (live.currentMediaItem?.mediaId != mediaId) return@withContext
                live.replaceMediaItem(live.currentMediaItemIndex, declared)
                live.seekTo(live.currentMediaItemIndex, position)
                live.prepare()
            }
        }
        return true
    }

    /**
     * Why a track that has run out of attempts should be left behind, or null
     * to park on it as the queue used to.
     *
     * Two things get past here.
     *
     * A [verdict] always does, unconditionally and exactly as it did before this
     * function existed: the resolver has established the track cannot be served
     * by anyone, and a playlist with a run of age-gated or region-locked tracks
     * in it should walk straight through them.
     *
     * Everything else gets past only when the track never made a sound. The
     * error itself is not consulted — a 403, a dead socket, a codec that will
     * not initialise and a cache entry that will not open are all, from the
     * listener's side, the same event: they pressed play and nothing happened.
     * Waiting for a *classification* of that is what left the queue parked on
     * tracks whose only sin was an error nobody had taught the service to name.
     * What is consulted is [neverStarted], because the one failure that must not
     * move the queue is the one in the middle of a song someone is listening to:
     * the attempts are spent, the recovery has already put them back where they
     * were twice, and jumping to the next track at that point would take the
     * song away rather than rescue it.
     *
     * [MAX_CONSECUTIVE_SKIPS] is the floor under the rest. Nothing here can tell
     * a broken track from a broken network, and offline every track in the queue
     * fails identically — so without a limit a dropped connection would quietly
     * walk to the end of the queue, spending a full attempt budget per track,
     * and hand back a queue the listener no longer recognises. Stopping instead
     * leaves the error on the player, which is what puts a message on screen,
     * and leaves the queue where it was. The count only resets when something
     * actually plays, so a working track anywhere in a bad patch restores the
     * full allowance. Verdicts are exempt: they are a statement about one track
     * rather than a guess, and their skipping is behaviour that already works.
     */
    private fun skipReason(
        verdict: String?,
        error: PlaybackException,
        neverStarted: Boolean,
        attempts: Int,
    ): String? {
        if (verdict != null) return verdict
        if (!neverStarted) return null
        if (consecutiveErrorSkips >= MAX_CONSECUTIVE_SKIPS) {
            TrackLog.w(
                "BitChord",
                "$MAX_CONSECUTIVE_SKIPS tracks in a row failed to start; " +
                    "this is the queue or the connection, not the track — stopping here",
            )
            return null
        }
        consecutiveErrorSkips++
        return "failed to start after $attempts attempts (${error.errorCodeName})"
    }

    /**
     * Leave a track the resolver has ruled out and carry on down the queue.
     *
     * The item is left in place rather than removed: the listener queued it, and
     * the reason it cannot be played is usually temporary in a way this service
     * cannot see the end of — signing in clears an age gate, travelling clears a
     * region block, and a stream that 403s now resolves again in an hour.
     * Removing it would quietly rewrite a queue on the strength of a ten-minute
     * verdict.
     *
     * Whether a failure has earned this at all is [skipReason]'s decision, not
     * this method's; by here the answer is yes.
     *
     * With nothing after it there is nowhere to go, and stopping is then the
     * correct end state rather than a failure to recover: the error stays on the
     * player, which is what puts a message in front of the listener — see
     * `rememberPlayerState` in
     * [PlayerConnection][com.music.bitchord.playback.PlayerConnection].
     */
    private fun skipPastUnplayable(mediaId: String, reason: String) {
        val exoPlayer = player ?: return
        if (exoPlayer.currentMediaItem?.mediaId != mediaId) return
        if (!exoPlayer.hasNextMediaItem()) {
            TrackLog.w("BitChord", "$reason — and nothing after it in the queue", about = mediaId)
            return
        }
        TrackLog.w("BitChord", "$reason — skipping to the next track", about = mediaId)
        exoPlayer.seekToNextMediaItem()
        // No play() here: an error does not clear playWhenReady, so prepare()
        // resumes exactly as far as the listener had asked for. Calling play()
        // would un-pause a queue they had paused.
        exoPlayer.prepare()
    }

    /**
     * Why [error] means "never", or null if it only means "not just now".
     *
     * Unwrapped by hand because the classification is the resolver's and the
     * exception has been through Media3's loader by the time it arrives:
     * `ExoPlaybackException` wrapping `Loader.UnexpectedLoaderException` wrapping
     * what the resolver actually threw. A shallow `is` check sees only the
     * outermost of those three.
     */
    private fun permanentReason(error: Throwable?): String? {
        var cause = error
        var depth = 0
        while (cause != null && depth++ < PERMANENT_CAUSE_DEPTH) {
            if (cause is StreamResolver.PermanentlyUnplayableException) {
                return cause.message ?: "This track cannot be played"
            }
            cause = cause.cause?.takeIf { it !== cause }
        }
        return null
    }

    /**
     * The track whose item this service is about to replace under it, so that
     * [Player.Listener.onMediaItemTransition] can tell a quality swap from the
     * queue actually moving on. Cleared by the transition it describes.
     */
    private var swappingMediaId: String? = null

    /**
     * Replaces the playing track's audio with [stream], keeping the position.
     *
     * The break this causes is the whole cost of the feature, so the guards
     * are worth more than the swap is:
     *
     *  - The track must still be the one the search was started for. A skip
     *    during the lookup makes the answer worthless, not merely late.
     *  - There has to be enough of it left to be worth interrupting. Cutting
     *    the last few seconds of a song to improve the last few seconds of a
     *    song is a straight loss.
     *  - **The replacement has to be ready before anything is taken away.**
     *    See [auditionUpgrade]; this is what the break costs, so it is what
     *    the cut is bought against.
     *
     * The mechanism is [MediaItem.buildUpon] with a marked URI rather than a
     * new item: Media3 only rebuilds a media source when the replacement's
     * playback URI differs, so an item rebuilt identically would be accepted
     * and quietly keep playing the old stream.
     */


    /**
     * Tell the home-screen widgets what is playing.
     *
     * Kept out of [saveQueue] even though every caller does both: that one also
     * runs from the per-second sampler in [reportProgress], and pushing a bitmap
     * to the launcher once a second would be a lot of work to redraw the same
     * picture.
     *
     * [playing] overrides what the player reports, for the one caller that knows
     * better than it does — teardown, where the player is still nominally set to
     * play right up to the moment it is released.
     */
    private fun publishWidgetState(playing: Boolean? = null) {
        val exoPlayer = player ?: return
        val song = exoPlayer.currentMediaItem?.toSong() ?: return
        // LikeState only knows ratings this process has seen: a fresh service
        // started from the widget or a restart has none until something seeds
        // it. Unknown is not "not liked", so keep what was last published for
        // this same track rather than emptying a heart that was right.
        val liked = (if (song.localUri != null) OfflinePlaylists.isLiked(song) else null)
            ?: LikeState.overrides.value[song.videoId]?.let { it == LikeStatus.LIKE }
            ?: MediaWidgetSnapshot.load(this).takeIf { it.mediaId == song.videoId }?.isLiked
            ?: false
        val reported: Player = mediaSession?.player ?: exoPlayer
        val snapshot = MediaWidgetSnapshot(
            mediaId = song.videoId,
            title = song.title,
            artist = song.artist,
            artworkUrl = song.thumbnailUrl,
            // playWhenReady, not isPlaying — see MediaWidgetSnapshot.isPlaying.
            // Through the session player, which answers for Cast or the watch
            // while one of them is the speaker.
            isPlaying = playing ?: reported.playWhenReady,
            hasPrevious = exoPlayer.hasPreviousMediaItem(),
            hasNext = exoPlayer.hasNextMediaItem(),
            isLiked = liked,
            canLike = canLike(exoPlayer.currentMediaItem),
            shuffleEnabled = QueueShuffle.enabled.value,
        )
        MediaWidgetSnapshot.save(this, snapshot)
        MediaWidget.refresh(this)
        // The watch app follows the widget — same moments, same snapshot.
        WearBridge.publish(this, snapshot, reported, playing)
    }

    /**
     * Buffers as far ahead as a whole track rather than a rolling window.
     *
     * Media3's audio default stops loading at 13 buffer segments — around 830kB,
     * or 40 seconds of a 160kbps stream — and everything past that is fetched
     * only as playback consumes it. Since the data source writes through to
     * [AudioCache], how far ahead the player loads is also how much of the
     * track ends up on disk, and a seek past the buffered part is the one that
     * has to wait on the network.
     *
     * This matters for the track playback *starts* on. Everything after it is
     * on disk in full before it is reached, read ahead while it was still the
     * queued track — a first track has had no such chance.
     *
     * The byte ceiling is what governs; the duration is set past any song so
     * that it never becomes the binding constraint.
     *
     * Two further departures from the defaults, both about how long the
     * listener waits for sound:
     *
     *  - **Back buffer.** Media3 keeps nothing behind the playhead, so a seek
     *    *backwards* drops the buffer and reloads, while a seek forwards lands
     *    in samples already held. Half a minute of history closes that gap for
     *    the seek people actually make — nudging back a few seconds to catch a
     *    lyric — and it is deliberately no longer than that. The byte ceiling
     *    above counts *everything* the player holds, history included, so a
     *    back buffer wide enough to keep a whole track would spend the entire
     *    read-ahead budget on audio already heard: past the ceiling, loading
     *    stops, and since every second played moves a second from the front of
     *    the buffer to the back, the total never falls again and it never
     *    restarts. Read-ahead collapses and the track stalls every couple of
     *    seconds for the rest of its length. Seeking further back than this
     *    window is a disk read anyway, not a network one — [AudioCache] has
     *    written every byte already played.
     *  - **Thresholds to (re)start playback.** The defaults — 2.5s of audio
     *    before starting, 5s before resuming after a rebuffer — are sized for
     *    streaming video over a network that might stall again. Here the bytes
     *    are usually already on disk, so those seconds are spent waiting on a
     *    buffer that fills instantly and are simply dead air after a seek.
     *    Resuming is given more room than starting: a stall means the network
     *    is genuinely struggling, and coming back with a second of audio in
     *    hand only buys the next stall.
     */
    private fun playbackLoadControl(role: PlaybackBufferRole): PlaybackBufferControl {
        val checkingQuality = role == PlaybackBufferRole.QUALITY_CHECK
        return PlaybackBufferControl(
            budget = memoryBudget,
            role = role,
            minBufferMs = (memoryBudget.minimumReadAheadUs(role) / 1000).toInt(),
            maxBufferMs = if (checkingQuality) AUDITION_BUFFER_MS else FAR_BUFFER_MS,
            startBufferMs = START_PLAYBACK_MS,
            rebufferMs = if (checkingQuality) START_PLAYBACK_MS else RESUME_PLAYBACK_MS,
            backBufferMs = if (checkingQuality) 0 else memoryBudget.backBufferMs,
            underPressure = ::memoryUnderPressure,
        )
    }

    /**
     * Renderers whose audio sink only skips silence worth skipping.
     *
     * Media3's stock threshold is 100ms, which eats the breaths, rests and
     * pre-chorus beats *inside* a song — the setting reads as "make the music
     * sound rushed" rather than "trim dead air". A second-long floor leaves
     * musical pauses alone and still collapses the run-in and run-out of a
     * track. Everything else about the chain stays default, so
     * `skipSilenceEnabled` keeps driving it as before.
     */
    private fun silenceSkippingRenderers(
        spatial: SpatialAudioProcessor,
        equalizer: EqualizerProcessor,
        transition: TransitionFilterProcessor,
        loudness: LoudnessProcessor,
        playerToken: Any,
    ) = object : FfmpegFallbackRenderersFactory(this) {
        private var rendererSourceFormat: Format? = null

        override fun onSourceFormat(format: Format) {
            rendererSourceFormat = format
        }

        init {
            // Do not force PCM_FLOAT onto an OEM speaker mixer merely because
            // the preference asks for it. The selected route must advertise
            // the format; otherwise Media3 uses its stable PCM16 path.
            //
            // Which way this cuts is worth stating, because it reads backwards:
            // float is what *preserves* a hi-res source rather than what
            // embellishes it, since it is the only AudioTrack encoding Media3
            // will open that carries a 24-bit sample intact.
            setEnableAudioFloatOutput(configuredFloatOutput)
            // c2.sec.flac.decoder produces one extra 232.2ms timestamp
            // advance per decoded buffer when Media3 requests float PCM.
            // Decode FLAC through the platform software codec on affected Samsung devices.
            setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                val selector = if (mimeType == MimeTypes.AUDIO_FLAC) {
                    MediaCodecSelector.PREFER_SOFTWARE
                } else {
                    MediaCodecSelector.DEFAULT
                }
                val candidates = selector.getDecoderInfos(
                    mimeType,
                    requiresSecureDecoder,
                    requiresTunnelingDecoder,
                )
                if (mimeType == MimeTypes.AUDIO_FLAC) {
                    candidates.filterNot { AudioOutputPolicy.isUnsafeFloatFlacDecoder(it.name) }
                } else {
                    candidates
                }
            }
        }

        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean,
        ): AudioSink {
            val defaultBufferSizeProvider = DefaultAudioTrackBufferSizeProvider.Builder().build()
            val cappedBufferSizeProvider = DefaultAudioSink.AudioTrackBufferSizeProvider {
                minBufferSizeInBytes, encoding, outputMode, pcmFrameSize, sampleRate, bitrate,
                maxAudioTrackPlaybackSpeed ->
                defaultBufferSizeProvider.getBufferSizeInBytes(
                    minBufferSizeInBytes,
                    encoding,
                    outputMode,
                    pcmFrameSize,
                    sampleRate,
                    bitrate,
                    minOf(maxAudioTrackPlaybackSpeed, 2.0),
                )
            }
            val defaultSink = DefaultAudioSink.Builder(context)
                .setAudioTrackBufferSizeProvider(cappedBufferSizeProvider)
                .setEnableFloatOutput(enableFloatOutput)
                // Speed handled by the AudioTrack itself on a float-capable
                // route, rather than by Sonic. `DefaultAudioSink.configure`
                // appends `audioProcessorChain.getAudioProcessors()` — which is
                // where Sonic lives — only on its 16-bit branch; the float
                // branch gets the format converter and nothing else. With the
                // stock flag, changing speed on a float route therefore left
                // the audio playing at 1x while `getMediaDuration` went on
                // scaling, so the position clock drifted away from the sound.
                // AudioTrack's own playback params work on either branch.
                //
                // Silence skipping is in that same dropped chain and has no
                // such escape hatch; the equaliser screen says so, and the
                // equaliser itself is unaffected because it runs upstream in
                // [PrecisionAudioSink], not here.
                .setEnableAudioTrackPlaybackParams(
                    enableAudioTrackPlaybackParams || enableFloatOutput,
                )
                .setAudioProcessorChain(
                    DefaultAudioSink.DefaultAudioProcessorChain(
                        emptyArray<AudioProcessor>(),
                        SilenceSkippingAudioProcessor(
                            MIN_SILENCE_US,
                            SilenceSkippingAudioProcessor.DEFAULT_SILENCE_RETENTION_RATIO,
                            SilenceSkippingAudioProcessor.DEFAULT_MAX_SILENCE_TO_KEEP_DURATION_US,
                            SilenceSkippingAudioProcessor.DEFAULT_MIN_VOLUME_TO_KEEP_PERCENTAGE,
                            SilenceSkippingAudioProcessor.DEFAULT_SILENCE_THRESHOLD_LEVEL,
                        ),
                        SonicAudioProcessor(),
                    ),
                )
                .build()

            // Transition filtering last of the three: widening is a
            // property of the track, and a bass swap that ran before it
            // would have its own low end fed back in by the crossfeed —
            // or, once the equaliser is in the chain, by whatever the
            // listener's low band was set to. The equaliser sits between
            // them for the same reason: it belongs to the listener and
            // the whole session, while the transition filter belongs to
            // one handoff and has to have the last word on it.
            val dspChain = DspChain(spatial, equalizer, transition, loudness)
            val precision = PrecisionAudioSink(
                delegate = defaultSink,
                dspChain = dspChain,
                enableFloatOutput = enableFloatOutput,
                preferredOutputEncodingProvider = { config ->
                    val mediaId = config.mediaPeriodId?.let { id ->
                        val period = config.timeline.getIndexOfPeriod(id.periodUid)
                        if (period == C.INDEX_UNSET) null
                        else config.timeline.getWindow(
                            config.timeline.getPeriod(period, Timeline.Period()).windowIndex, Timeline.Window(),
                        ).mediaItem.mediaId
                    }
                    val source = rendererSourceFormat ?: measuredOutputSource?.takeIf { it.first == mediaId }?.second
                    outputRouter.preferredEncoding(config.format, source, publishTelemetry = transition === dsp.activeFilter)
                },
                // Which of the two sinks the listener can hear, told by the
                // role its transition filter currently holds — [activeFilter]
                // and [spareFilter] trade places at every handoff. Only the
                // audible one writes telemetry, so the idle player's reset
                // cannot publish "not exact" over the playing track's verdict.
                isAudible = { transition === dsp.activeFilter },
            )
            // In front of everything above: a track the bit-perfect output can
            // carry skips the DSP chain and Media3's sink altogether.
            return BitPerfectRoutingSink(precision, BitPerfectAudioSink(BitPerfectOutput.forContext(context, playerToken)))
        }
    }

    /**
     * Push current settings onto a player. Called for both: whichever one is
     * idle right now is the one the next transition will start a song on, so it
     * cannot be left on stale settings.
     */
    private fun applySettings(player: ExoPlayer) {
        player.skipSilenceEnabled = AppSettings.skipSilence.value
        player.setPlaybackSpeed(AppSettings.playbackSpeed.value)
        // Restore persisted shuffle and repeat states on startup. Assign both
        // values: Android can destroy and recreate the service while retaining
        // this process, so QueueShuffle's process-wide object may still hold
        // the previous service instance's value. Only assigning `true` made a
        // stale enabled state consume the first tap meant to enable Shuffle.
        QueueShuffle.setEnabled(AppSettings.shuffleEnabled.value)
        // ExoPlayer's own shuffle stays off: the app shuffles by reordering the
        // queue, and this mode would play that queue in a hidden random order.
        player.shuffleModeEnabled = false
        // The session reports the app's shuffle to controllers (see
        // SessionPlayer.getShuffleModeEnabled), and a controller predicting
        // Next walks the timeline's shuffle order. Unshuffled, that order is
        // the queue itself, which is what the app's shuffle plays.
        player.setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(player.mediaItemCount))
        player.repeatMode = AppSettings.repeatMode.value
    }

    private fun requestOutputReconfiguration(rebuild: Boolean = false) {
        outputRevision++
        outputCoordinator.request(rebuild)
    }

    /**
     * The service's side of [playerRebuilder], which orders these steps and runs
     * them again after a failure. The old AudioTrack is released only after the
     * MediaSession points at the new player, unless Direct USB is being left.
     */
    private val rebuildHost: PlayerRebuilder.Host<ExoPlayer, MediaItem> = object : PlayerRebuilder.Host<ExoPlayer, MediaItem> {
        private var retiringActive: ExoPlayer? = null
        private var retiringSpare: ExoPlayer? = null
        private var nextMode = BitPerfectMode.OFF

        override fun activePlayer(): ExoPlayer? {
            val active = player ?: return null
            retiringActive = active
            retiringSpare = spare ?: return null
            recordPlaybackMemory("rebuild")
            return active
        }

        override fun isReadable(player: ExoPlayer) = player in bufferControls

        override fun capture(player: ExoPlayer) = PlayerRebuilder.Snapshot(
            items = List(player.mediaItemCount) { player.getMediaItemAt(it) },
            index = player.currentMediaItemIndex.takeIf { it != C.INDEX_UNSET } ?: 0,
            position = player.currentPosition.coerceAtLeast(0L),
            playWhenReady = player.playWhenReady,
            repeatMode = player.repeatMode,
        )

        override fun detach(player: ExoPlayer) {
            player.playWhenReady = false
            crossfade?.release()
            player.removeListener(playbackListener)
            player.removeAnalyticsListener(formatListener)
        }

        override fun leavingDirect(): Boolean {
            nextMode = AppSettings.bitPerfectMode.value
            return (configuredBitPerfectMode == BitPerfectMode.USB_DIRECT ||
                BitPerfectOutput.status.value.dacOutputVerified) &&
                (nextMode != BitPerfectMode.USB_DIRECT || !BitPerfectOutput.targetsDirectUsb)
        }

        override fun releaseOld() {
            retiringActive?.let(::releaseBufferedPlayer)
            retiringSpare?.let(::releaseBufferedPlayer)
            qualityCheckPlayer?.let(::releaseBufferedPlayer)
            // Released players are not held on to until the next rebuild.
            retiringActive = null
            retiringSpare = null
        }

        override suspend fun awaitNormalOutput() {
            withTimeoutOrNull(HANDBACK_WAIT_MS) {
                while (BitPerfectOutput.normalOutputPending(this@PlaybackService)) delay(50)
            }
            BitPerfectOutput.refreshReady(this@PlaybackService)
        }

        override fun build(afterDirect: Boolean): ExoPlayer {
            configuredBitPerfectMode = nextMode
            configuredFloatOutput = outputRouter.floatOutput()
            dsp.resetRoles()
            val newActive = buildPlayer(
                dsp.first,
                ownsSession = true,
            )
            val newSpare = try {
                buildPlayer(
                    dsp.second,
                    ownsSession = false,
                )
            } catch (error: Exception) {
                releaseBufferedPlayer(newActive)
                throw error
            }
            player = newActive
            BitPerfectOutput.setAudiblePlayer(bitPerfectPlayerTokens[newActive])
            spare = newSpare
            return newActive
        }

        override fun restore(player: ExoPlayer, snapshot: PlayerRebuilder.Snapshot<MediaItem>) {
            val newSpare = requireNotNull(spare)
            newSpare.audioSessionId = player.audioSessionId
            AppSettings.audioSessionId.value = player.audioSessionId
            applySettings(player)
            applySettings(newSpare)
            player.repeatMode = snapshot.repeatMode
            dsp.applyEqualizer()
            dsp.applySpatialAudioEnabled()
            val items = snapshot.items
            if (items.isNotEmpty()) {
                val index = snapshot.index.coerceIn(items.indices)
                player.setMediaItems(items, index, snapshot.position)
                // By hand, because the listener is attached below this: the
                // transition `setMediaItems` fires lands before anything is
                // listening, so the ordinary setup path in [onTrackBecameCurrent]
                // never runs for the track the rebuild resumes on.
                dsp.setupLoudness(items.getOrNull(index)?.mediaId)
            }
            player.addListener(playbackListener)
            player.addAnalyticsListener(formatListener)

            val newCrossfade = createCrossfadeController()
            crossfade = newCrossfade
            newCrossfade.start()
            mediaSession?.player = newSessionPlayer(player, newCrossfade)
        }

        override fun applyRoute() = outputRouter.apply()

        override fun start(player: ExoPlayer, playWhenReady: Boolean) {
            player.playWhenReady = playWhenReady
            if (player.mediaItemCount > 0) player.prepare()
            TrackLog.i(
                "AUDIO_OUT",
                "live output switch: ${if (configuredFloatOutput) "PCM_FLOAT" else "PCM_16BIT"}",
                about = player.currentMediaItem?.mediaId,
            )
        }
    }

    /** Runs [body] against both players, in whichever roles they currently hold. */
    private inline fun eachPlayer(body: (ExoPlayer) -> Unit) {
        player?.let(body)
        spare?.let(body)
    }

    private fun observeSettings() {
        scope.launch {
            combine(
                AppSettings.directSourceStream,
                SourceRegistry.configs,
                combine(
                    AppSettings.audioQualityWifi,
                    AppSettings.audioQualityCellular,
                    AppSettings.meteredConnection,
                    AppSettings.streamCeilingOverride,
                ) { _, _, _, _ -> AppSettings.effectiveAudioQuality }.distinctUntilChanged(),
            ) { direct, sources, ceiling -> Triple(direct, sources, ceiling) }
                .drop(1)
                .collect {
                    readAhead.cancelPrefetch()
                    AudioCache.cancelDirect()
                    DirectSourceGate.reset()
                    readAhead.driveDirectWindow()
                }
        }
        scope.launch {
            combine(AppSettings.autoMixArtwork, AppSettings.nowPlayingLayout) { art, layout ->
                art to layout
            }.collect {
                if (autoMixArtworkGeneration?.let { !allowsAnyAutoMixArtwork(it) } == true) {
                    autoMixArtworkJob?.cancel()
                    autoMixArtworkGeneration = null
                }
                discardBlockedAutoMixAmbient { allowsAutoMixArtwork(it) }
            }
        }
        scope.launch {
            AppSettings.smartFadeEnabled.collect { enabled ->
                if (!enabled) crossfade?.cancelAutoMixVisual()
            }
        }
        scope.launch {
            AppSettings.skipSilence.collect { on -> eachPlayer { it.skipSilenceEnabled = on } }
        }
        scope.launch {
            // The queue as it stands is re-judged at once, rather than at the
            // next track, and read-ahead may have been warming a video.
            AppSettings.preferMusicOnly.drop(1).collect {
                MusicOnlyPlayback.reset()
                readAhead.cancelPrefetch()
                player?.let { live ->
                    readAhead.convertVideosAround(live)
                    if (live.isPlaying) readAhead.prefetchAround(live)
                }
            }
        }
        outputTriggers.observe()
        scope.launch {
            var available = false
            DacVolume.level.collect { level ->
                val now = level != null
                (mediaSession?.player as? SessionPlayer)?.onDacVolumeChanged(routeChanged = now != available)
                available = now
            }
        }
        scope.launch {
            // Not applied to a player mid-transition: [CrossfadeController]
            // stacks a beatmatch stretch on top of this setting, and writing the
            // raw value over it would drop the incoming track back to its own
            // tempo halfway through a blend. The controller re-reads the setting
            // when it restores the rate, so the change still lands.
            AppSettings.playbackSpeed.collect { speed ->
                if (crossfade?.isTransitioning() == true) return@collect
                crossfade?.applyPlaybackSpeed(speed) ?: eachPlayer { it.setPlaybackSpeed(speed) }
            }
        }
        scope.launch {
            lyricsSettingChanges(
                AppSettings.syncedLyrics,
                AppSettings.lyricsSources,
                AppSettings.lyricsSourceOrder,
            ).collect {
                lyrics.load()
            }
        }
        scope.launch {
            AppSettings.spatialAudio.collect { dsp.applySpatialAudioEnabled() }
        }
        scope.launch {
            AppSettings.loudnessNormalization.collect {
                dsp.setupLoudness(player?.currentMediaItem?.mediaId)
            }
        }
        scope.launch {
            // Same route the player's output caption reads, so "on speaker"
            // means the same thing here as there.
            combine(
                AppSettings.loudnessOffOnSpeaker,
                AudioOutputStatus.current.map { it.routeKind == AudioRouting.Kind.PHONE }.distinctUntilChanged(),
            ) { off, onSpeaker -> off && onSpeaker }
                .distinctUntilChanged()
                .drop(1)
                .collect { dsp.setupLoudness(player?.currentMediaItem?.mediaId) }
        }
        scope.launch {
            // Explicit <Any, _>: these flows have mixed element types, and
            // letting the reified vararg combine() infer T lands on an
            // intersection type. Nothing is read out of the array — the
            // equaliser reads the settings it wants directly — because seven
            // sources of one curve is seven chances to destructure them in the
            // wrong order.
            combine<Any, Unit>(
                AppSettings.equalizerEnabled,
                AppSettings.equalizerMode,
                AppSettings.equalizerToneX,
                AppSettings.equalizerToneY,
                AppSettings.equalizerFocused,
                AppSettings.equalizerBalance,
                AppSettings.equalizerBands,
            ) { }.collect { dsp.applyEqualizer() }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaSession

    /**
     * Called by Android when the user swipes this app's task away from the
     * recent apps screen.
     *
     * When [AppSettings.stopOnTaskRemoved] is on we stop the player and let the
     * service die naturally; otherwise we leave it running in the background so
     * music continues past the swipe, which is the default Android behaviour for
     * a foreground-service-backed media session.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (AppSettings.stopOnTaskRemoved.value) {
            crossfade?.cancelAutoMixVisual()
            // A receiver left playing with nothing on the phone to drive it
            // would run out its few queued tracks and stop on its own anyway;
            // better to say so now than leave the TV on a casting screen.
            if (castPlayback.active) CastController.disconnect(resumeHere = false)
            // Both, or a swipe-away mid-crossfade leaves the outgoing track
            // playing on its own out of a service that is on its way out.
            eachPlayer { it.stop() }
            stopSelf()
        }
    }


    override fun onDestroy() {
        DirectSourceGate.reset()
        crossfade?.cancelAutoMixVisual()
        queue.invalidateQueueUndo()
        queue.queueUndoRestoreBatch = null
        queue.queueUndoMutationSettled = null
        WearBridge.attachStreams(null)
        WearBridge.releaseSpeaker()
        // Let go of the receiver's player but leave its session alone: a
        // service that idles out while casting is not the listener choosing to
        // stop, and the next one picks the session up where it was.
        CastController.detach(castPlayback)
        castPlayback.release()
        effectSession.close()
        bluetoothTracker.stop()
        outputTriggers.close()
        outputRouter.useSystemOutput = false
        partySync?.stop()
        partySync = null
        player?.let { queue.saveQueueSnapshotImmediately(it) }
        // And to leave the widgets showing a play button. Nothing else reports a
        // swipe-away, so a widget left on the home screen would sit there with a
        // pause glyph on a service that no longer exists.
        publishWidgetState(playing = false)
        lyrics.close()
        readAhead.cancelPrefetch()
        trackAnalyzer.release()
        dsp.close()
        // The YouTube Music history entry for whatever was playing, closed out
        // on the same terms as the ListenBrainz submit below: a swipe-away never
        // fires STATE_ENDED, and the tracker's own scope outlives this service,
        // so the ping still goes out after the service scope is cancelled.
        PlaybackTracker.onPlaybackFinished(
            player?.currentPosition?.div(1000) ?: lastPositionSeconds,
        )
        // Before the scope is cancelled: the last scrobble and the Discord teardown.
        presence.close()
        // Last chance to get the current track's minutes onto disk: the scope is
        // cancelled a few lines down and the sampler goes with it.
        ListeningRecorder.onStopped()
        scope.cancel()
        QueueShuffle.isCrossfadeTransitioning = null
        crossfade?.release()
        crossfade = null
        mediaSession?.release()
        mediaSession = null
        player?.removeListener(playbackListener)
        player?.removeAnalyticsListener(formatListener)
        player?.let(::releaseBufferedPlayer)
        player = null
        BitPerfectOutput.setAudiblePlayer(null)
        // Released too, and not conditionally: mid-crossfade it is holding a
        // decoder and an open audio track of its own, and the service going away
        // is not a reason to leave either behind.
        spare?.let(::releaseBufferedPlayer)
        spare = null
        qualityCheckPlayer?.let(::releaseBufferedPlayer)
        AudioOutputStatus.reset()
        NerdStats.forgetLastSession()
        nerdStats.localBitrateCache.clear()
        nerdStats.measuredBitrateCache.clear()
        super.onDestroy()
    }

    internal companion object {

        val ROOT_CHILDREN: List<String> = listOf(
            MEDIA_QUICK_PICKS_ID,
            MEDIA_RECENTS_ID,
            MEDIA_PLAYLISTS_ID,
            MEDIA_LIKED_ID,
            MEDIA_MORE_ID,
        )

        /**
         * Shared by both players. Identical on purpose: they take turns being
         * the session, and a difference here would be an audible change of
         * routing at the handoff.
         */
        val AUDIO_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()


        const val CHANNEL_ID = "bitchord_playback"
        const val SESSION_ID = "BitChordPlayback"






        /** Upper bound per range; [PlayerClient.rangeBytesFor] narrows it per client. */
        const val STREAM_CHUNK_BYTES = 1L * 1024 * 1024

        /** Shortest gap "skip silence" is allowed to touch. */
        const val MIN_SILENCE_US = 1_000_000L

        /** How long the loop mix waits for a song's synced lyrics before planning on the vocal mask. */
        const val LOOP_MIX_LYRICS_TIMEOUT_MS = 10_000L

        /** Outer time ceiling for low-bitrate audio that fits in the byte budget. */
        const val FAR_BUFFER_MS = 15 * 60 * 1000

        /** Enough to cover the decoder's own latency, not seconds of dead air. */
        const val START_PLAYBACK_MS = 500

        /** More room after a stall than at the start — see the load control. */
        const val RESUME_PLAYBACK_MS = 2_000











        /**
         * How much of the upgraded file's opening is fetched before the
         * audition starts — see [AudioCache.warmRange] for why the audition
         * cannot be relied on to leave it behind.
         *
         * A megabyte because a FLAC header is not a header: STREAMINFO is 34
         * bytes, but the seek table, the tags and an embedded cover in front of
         * the first audio frame routinely run to hundreds of kilobytes, and a
         * range that stops short of the first frame buys nothing at all.
         */
        const val UPGRADE_HEADER_BYTES = 1L * 1024 * 1024



        /** Time ceiling for proving a quality upgrade on the silent player. */
        const val AUDITION_BUFFER_MS = 40_000




        /** How many times one track is picked up off the floor — see [recoverFrom]. */
        const val MAX_RECOVERIES = 2

        /**
         * How many tracks in a row may be skipped for a plain playback error
         * before the queue is left alone — see [skipReason]. Sized to walk a
         * short run of broken tracks without walking an entire queue that is
         * only failing because there is no connection behind it.
         */
        const val MAX_CONSECUTIVE_SKIPS = 4

        /**
         * How far into an exception's causes a resolver verdict is looked for.
         * Media3 wraps twice on this path and the coroutine machinery may add
         * one; nothing nests deeper. See [permanentReason].
         */
        const val PERMANENT_CAUSE_DEPTH = 8

        /**
         * The pause before a retry. Media3 refuses to remove a cache entry a
         * reader still holds, and the reader is let go asynchronously as the
         * failed source is released, so the discard needs a moment to land
         * before the same track is asked for again.
         */
        const val RECOVERY_DELAY_MS = 350L

        /** The longest a rebuild waits for Android to list a released DAC again. */
        const val HANDBACK_WAIT_MS = UsbHandback.LIMIT_MS + 500L




    }
}

/**
 * Every lyric setting the service's lyrics depend on, emitting once per real
 * change. The order and the syllable preference pick a different answer from
 * the same providers, so each of them is a reload as much as the switch is.
 */
internal fun lyricsSettingChanges(
    synced: Flow<Boolean>,
    sources: Flow<Set<LyricsSource>>,
    order: Flow<List<LyricsSource>>,
    prioritizeSyllableSync: Flow<Boolean> = kotlinx.coroutines.flow.flowOf(false),
): Flow<List<Any>> = combine(synced, sources, order, prioritizeSyllableSync) { s, src, o, p ->
    listOf(s, src, o, p)
}.distinctUntilChanged()
