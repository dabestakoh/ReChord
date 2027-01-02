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
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.datasource.DataSpec
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.music.bitchord.playback.cast.CastController
import com.music.bitchord.playback.cast.CastPlayback
import com.music.bitchord.playback.cast.Speakers
import com.music.bitchord.playback.cast.CastStream
import com.music.bitchord.playback.dsd.DsdExtractorsFactory
import com.music.bitchord.playback.audio.bitperfect.BitPerfectOutput
import com.music.bitchord.playback.output.OutputErrorRecoverer
import com.music.bitchord.playback.output.PlayerOutputErrorHost
import com.music.bitchord.playback.output.RecoveryWakeLease
import com.music.bitchord.playback.output.OutputCoordinator
import com.music.bitchord.playback.output.MeasuredStream
import com.music.bitchord.playback.output.OutputRouter
import com.music.bitchord.playback.output.BackgroundFocusGate
import com.music.bitchord.playback.output.BluetoothLossGuard
import com.music.bitchord.playback.output.OutputTriggers
import com.music.bitchord.playback.output.PlayerRebuilder
import com.music.bitchord.playback.output.AudioOutputPolicy
import com.music.bitchord.playback.output.RebuildAudioFocusBridge
import com.music.bitchord.playback.recovery.checkDirectManifestReopen
import com.music.bitchord.playback.audio.bitperfect.DacVolume
import com.music.bitchord.playback.audio.bluetooth.BluetoothAudioTracker
import com.music.bitchord.MainActivity
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.R
import com.music.bitchord.data.playlists.OfflinePlaylists
import com.music.bitchord.data.canvas.CanvasRepository
import com.music.bitchord.data.lyrics.EmbeddedLyrics
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.lyrics.LyricsRepository
import com.music.bitchord.data.lyrics.LyricsSource
import com.music.bitchord.data.lyrics.lyricsArtist
import com.music.bitchord.data.sources.SourceRegistry
import com.music.bitchord.download.Downloads
import com.music.bitchord.data.Http
import com.music.bitchord.auth.SignedIn
import com.music.bitchord.data.LikeState
import com.music.bitchord.data.NerdStats
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.innertube.PlaybackTracker
import com.music.bitchord.data.stats.ListeningRecorder
import com.music.bitchord.data.innertube.PlayerClient
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.remote.RemoteArtworkStore
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.BitPerfectMode
import com.music.bitchord.data.settings.permits
import com.music.bitchord.data.sources.SourceKind
import com.music.bitchord.playback.queue.clearBoundedContext
import com.music.bitchord.ui.player.automix.discardBlockedAutoMixAmbient
import com.music.bitchord.ui.player.automix.prefetchAutoMixArtwork
import com.music.bitchord.widget.MediaWidget
import com.music.bitchord.widget.MediaWidgetSnapshot
import com.music.bitchord.wear.WearBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
import kotlinx.coroutines.CancellationException
import java.util.Locale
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
import com.music.bitchord.playback.diagnostics.PlaybackDiagnostics
import com.music.bitchord.playback.diagnostics.PlaybackMemoryReport
import com.music.bitchord.playback.cache.ReadAheadController
import com.music.bitchord.playback.progress.ProgressReporter
import com.music.bitchord.playback.queue.SessionQueue
import com.music.bitchord.playback.queue.saveQueueSnapshot
import com.music.bitchord.playback.queue.saveQueueSnapshotImmediately
import com.music.bitchord.playback.queue.savePlaybackState
import com.music.bitchord.playback.queue.startInitialRestore
import com.music.bitchord.playback.queue.invalidateQueueUndo
import com.music.bitchord.playback.queue.checkQueueUndoValidity
import com.music.bitchord.playback.queue.isQueueUndoRestoring
import com.music.bitchord.playback.queue.toggleShuffleFromSession
import com.music.bitchord.playback.queue.applyDeferredBoundedQueueEdit
import com.music.bitchord.playback.queue.refreshBoundedUpcomingIfActive
import com.music.bitchord.playback.queue.resetAutoplayRadio
import com.music.bitchord.playback.queue.scheduleBoundedContextTopUp
import com.music.bitchord.playback.queue.rebuildBoundedContextAfterParty
import com.music.bitchord.playback.queue.loadAutoplayForCurrentTrack
import com.music.bitchord.playback.queue.observeAppModeForLocalOnly
import com.music.bitchord.playback.queue.refreshAutoplayIfQueueEmpty
import com.music.bitchord.playback.queue.autoplayEnabled
import com.music.bitchord.playback.cast.RemoteSpeaker
import com.music.bitchord.playback.library.LibraryCallback
import com.music.bitchord.playback.library.MEDIA_RECENTS_ID
import com.music.bitchord.playback.library.MEDIA_PLAYLISTS_ID
import com.music.bitchord.playback.library.MEDIA_QUICK_PICKS_ID
import com.music.bitchord.playback.library.MEDIA_LIKED_ID
import com.music.bitchord.playback.library.MEDIA_MORE_ID
import com.music.bitchord.playback.upgrade.QualityUpgradeController
import com.music.bitchord.playback.upgrade.QualityUpgradeControllerHost
import com.music.bitchord.playback.version.VersionSwapController
import com.music.bitchord.playback.version.VersionSwapControllerHost
import com.music.bitchord.playback.recovery.PlaybackErrorRecovery
import com.music.bitchord.playback.recovery.PlaybackErrorRecoveryHost
import com.music.bitchord.playback.player.PlayerFactory
import com.music.bitchord.playback.player.PlayerFactoryHost
import com.music.bitchord.playback.player.TrackChangeDispatcher
import com.music.bitchord.playback.player.TrackChangeDispatcherHost
import com.music.bitchord.playback.session.SessionButtons
import com.music.bitchord.playback.session.SessionButtonsHost
import com.music.bitchord.playback.cache.AudioCache
import com.music.bitchord.playback.cache.ChunkedDataSource
import com.music.bitchord.playback.cache.SmbDataSource
import com.music.bitchord.playback.crossfade.CrossfadeController
import com.music.bitchord.playback.output.AudioOutputStatus
import com.music.bitchord.playback.output.AudioRouting
import com.music.bitchord.playback.queue.QueueShuffle
import com.music.bitchord.playback.resolve.DirectSourceGate
import com.music.bitchord.playback.resolve.StreamContainer
import com.music.bitchord.playback.session.SessionArtworkLoader
import com.music.bitchord.playback.session.StableSessionPlayer
import com.music.bitchord.playback.session.asSessionPlayer
import com.music.bitchord.playback.upgrade.QualityUpgrade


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
    internal var lastAcceptedAtMs: Long? = null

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

    internal var mediaSession: MediaLibrarySession? = null
    internal var sessionFacade: StableSessionPlayer? = null
    internal val runtime = Runtime.getRuntime()
    internal val memoryBudget by lazy {
        PlaybackMemoryBudget(runtime.maxMemory(), getSystemService(ActivityManager::class.java)?.isLowRamDevice == true)
    }
    internal val songCache by lazy { LruCache<String, Song>(memoryBudget.browseCacheEntries) }
    internal val bitPerfectPlayerTokens = mutableMapOf<ExoPlayer, Any>()
    internal val bufferControls = mutableMapOf<ExoPlayer, PlaybackBufferControl>()
    internal var qualityCheckPlayer: ExoPlayer? = null

    internal fun usedHeapBytes(): Long = runtime.totalMemory() - runtime.freeMemory()

    internal fun memoryUnderPressure(): Boolean = memoryBudget.isUnderPressure(usedHeapBytes())

    internal val memoryReport by lazy { PlaybackMemoryReport(scope, { trackAnalyzer.loadedModels }) }

    internal val diagnostics by lazy { PlaybackDiagnostics(this, scope) }

    internal fun recordPlaybackMemory(reason: String) {
        val active = bufferControls[player]?.allocatedBytes ?: 0
        val standby = bufferControls[spare]?.allocatedBytes ?: 0
        val quality = bufferControls[qualityCheckPlayer]?.allocatedBytes ?: 0
        val output = AudioOutputStatus.current.value
        // Where the rest of the process memory sits: the artwork cache and the native heap.
        val artwork = runCatching { coil3.SingletonImageLoader.get(this).memoryCache?.size }.getOrNull() ?: 0L
        memoryReport.record(
            reason, usedHeapBytes(), runtime.maxMemory(), artwork, PlaybackMemoryReport.Buffers(active, standby, quality),
            "route ${output.routeKind.name}, " +
                "transport ${output.transportType.name}, mode ${configuredBitPerfectMode.name}, " +
                "effective ${AppSettings.effectiveBitPerfectMode().name}, atmos ${if (AppSettings.dolbyAtmos.value) "on" else "off"}",
        )
    }

    internal fun releaseBufferedPlayer(target: ExoPlayer) {
        bitPerfectPlayerTokens.remove(target)
        if (bufferControls.remove(target) == null) return
        if (qualityCheckPlayer === target) qualityCheckPlayer = null
        target.release()
    }

    internal fun updatePlayerBufferRoles(outgoing: ExoPlayer, incoming: ExoPlayer) {
        bufferControls[outgoing]?.role = PlaybackBufferRole.STANDBY
        bufferControls[incoming]?.role = PlaybackBufferRole.ACTIVE
    }

    internal val audioManager by lazy { getSystemService(AudioManager::class.java) }
    internal val bluetoothTracker by lazy { BluetoothAudioTracker(applicationContext) }
    internal var currentAudioInputFormat: Format? = null

    internal val outputRouter: OutputRouter by lazy {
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
            onRouteKind = { bluetoothLoss.onRouteKind(it) },
        )
    }
    @Volatile internal var measuredOutputSource: Pair<String, Format>? = null
    /**
     * The player the session is on. Swaps with [spare] at every crossfade — see
     * [adoptPlayer] — so anything reading it must read it *now* rather than
     * capturing it.
     */
    internal var player: ExoPlayer? = null

    /**
     * The idle player. Between transitions it holds nothing; to arm one,
     * [CrossfadeController] loads it with the queue positioned on the incoming
     * track.
     */
    internal var spare: ExoPlayer? = null

    internal var crossfade: CrossfadeController? = null

    /**
     * What the players currently in hand were built for.
     *
     * Read at construction rather than per buffer because it decides whether
     * Media3 may open a float AudioTrack at all, which cannot be changed under
     * a running renderer. Moving the setting therefore rebuilds both players.
     */
    internal var configuredFloatOutput = false
    internal var configuredBitPerfectMode = BitPerfectMode.OFF
    internal val outputCoordinator: OutputCoordinator by lazy { OutputCoordinator(scope, outputHost) }
    internal val recoveryWake by lazy { RecoveryWakeLease(this) }
    internal val outputErrors by lazy {
        val host = PlayerOutputErrorHost(this, { outputRouter }, { player }, { outputRevision }, ::refreshRoute)
        OutputErrorRecoverer(host, scope, recoveryWake, SystemClock::elapsedRealtime)
    }

    /** Counts output changes asked for. */
    internal var outputRevision = 0

    /** A device or pick has changed, so earlier output failures no longer count. */
    /**
     * Applies the route again, unless the players are being replaced: a rebuild
     * applies it to the new ones when it starts them.
     */
    internal fun refreshRoute() {
        if (!playerRebuilder.isBusy) outputRouter.apply()
    }

    internal fun forgetOutputFailures() {
        outputRouter.useSystemOutput = false
        outputErrors.reset()
    }

    internal val rebuildFocusBridge = RebuildAudioFocusBridge()

    internal val playerRebuilder: PlayerRebuilder<ExoPlayer, MediaItem> by lazy { PlayerRebuilder(rebuildHost) }

    internal val outputHost = object : OutputCoordinator.Host {
        override fun isSettled() = crossfade?.isTransitioning() != true && !upgrade.qualityUpgradeFadeActive &&
            versions.versionSwapJob?.isActive != true

        override suspend fun stopSettling() {
            versions.versionSwapJob?.cancel()
            if (upgrade.qualityUpgradeFadeActive) upgrade.upgradeJob?.cancel()
            versions.versionSwapJob?.join()
            while (upgrade.qualityUpgradeFadeActive) delay(16L)
        }

        override fun needsRebuild() = outputRouter.floatOutput() != configuredFloatOutput

        override fun reroute() {
            refreshRoute()
            // A player an earlier output failure stopped gets another go here.
            player?.takeIf { OutputErrorRecoverer.isStoppedByOutput(it) }?.prepare()
        }

        override suspend fun rebuild() = try {
            playerRebuilder.rebuild()
        } finally {
            rebuildFocusBridge.release(audioManager)
        }

        override fun onFailure(error: Exception) {
            AppDiagnostics.record("Output change failed", error)
        }
    }

    internal val bluetoothLoss = BluetoothLossGuard(
        outputListed = { kind ->
            val allOutputs = audioManager?.let(AudioRouting::outputDevices)
            (kind == AudioRouting.Kind.USB && (BitPerfectOutput.awaitingDacReturn || BitPerfectOutput.isUsbAttached(this))) ||
                allOutputs?.any { AudioRouting.kindOf(it, allOutputs) == kind } == true
        },
        pause = {
            playerRebuilder.onPlayIntent(false)
            player?.pause()
        },
    )

    internal val outputTriggers: OutputTriggers by lazy {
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

    /** Automix's DSP analyzer — see [com.music.bitchord.playback.smart.TrackAnalyzer]. */
    internal val trackAnalyzer = com.music.bitchord.playback.smart.TrackAnalyzer(this, AudioCache)

    /** Shared with the crossfade's tail player, so both read the same disk cache. */
    internal var mediaSourceFactory: DefaultMediaSourceFactory? = null

    /** Last sampled position of the playing track, in seconds. */
    internal var lastPositionSeconds = 0L

    /** When the current track was chosen, for the time-to-first-audio log. */
    internal var trackSelectedAt: Long? = null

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
    internal var audibleMediaId: String? = null

    /**
     * How many tracks in a row have been skipped for a plain playback error,
     * reset the moment anything actually plays — see [MAX_CONSECUTIVE_SKIPS].
     */
    internal var consecutiveErrorSkips = 0

    internal val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    internal val effectSession by lazy { AudioEffectSessionAdvertiser(this) }

    internal val dsp: SessionDsp = SessionDsp(scope, this, { player }, ::syncSpatialAudioAttributes)

    internal val nerdStats: NerdStatsPublisher by lazy {
        NerdStatsPublisher(this, scope, { player }, { currentAudioInputFormat })
    }

    internal var autoMixArtworkJob: Job? = null
    internal var autoMixArtworkGeneration: Long? = null

    internal val readAhead: ReadAheadController by lazy { ReadAheadController(scope, nerdStats, readAheadHost) }

    internal val readAheadHost: ReadAheadController.Host = object : ReadAheadController.Host {
        override val player: ExoPlayer?
            get() = this@PlaybackService.player
        override val spare: ExoPlayer?
            get() = this@PlaybackService.spare
        override val upgradeLengthSlackMs: Long
            get() = upgrade.upgradeLengthSlackMs

        override fun isBlending() = crossfade?.isTransitioning() == true

        override fun isSwappingVersion() = versions.versionSwapJob?.isActive == true

        override fun memoryUnderPressure() = this@PlaybackService.memoryUnderPressure()

        override fun isAutoMixArtworkArmedFor(mediaId: String): Boolean {
            val gen = autoMixArtworkGeneration ?: return false
            val state = AutoMixVisualFeed.pending(gen) ?: return false
            return state.phase == AutoMixVisualPhase.ARMED && state.incoming.identity.mediaId == mediaId
        }

        override fun prefetchNextArtwork(item: MediaItem) = this@PlaybackService.prefetchNextArtwork(item)

        override fun swapVersion(replacement: MediaItem) = versions.smoothSwapCurrentTrackVersion(replacement)

        override fun cancelStaleUpgrade() = upgrade.cancelStaleUpgradeJob()

        override fun lookForBetterCopy(player: ExoPlayer) = upgrade.lookForBetterCopy(player)

        override fun replaceWithYouTube(
            item: MediaItem,
            playbackUri: Uri,
            position: Long,
            keepComplete: Boolean,
            why: String,
        ) = recovery.replaceWithYouTube(item, playbackUri, position, keepComplete, why)
    }

    internal val progress: ProgressReporter by lazy { ProgressReporter(scope, speakers, nerdStats, progressHost) }

    internal val progressHost: ProgressReporter.Host = object : ProgressReporter.Host {
        override val player: ExoPlayer?
            get() = this@PlaybackService.player
        override val sessionPlayer: Player?
            get() = this@PlaybackService.mediaSession?.player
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

    internal val queue: SessionQueue by lazy { SessionQueue(this, scope, queueHost) }
    internal var isApplyingInitialRestore = false
    internal var serviceDestroyed = false

    internal val queueHost: SessionQueue.Host = object : SessionQueue.Host {
        override val player: ExoPlayer?
            get() = this@PlaybackService.player
        override val crossfade: CrossfadeController?
            get() = this@PlaybackService.crossfade
        override val mediaSession: MediaLibrarySession?
            get() = this@PlaybackService.mediaSession
        override val partySync: PartySync?
            get() = this@PlaybackService.partySync
        override val versionSwapJob: Job?
            get() = versions.versionSwapJob
        override val outputRouter: OutputRouter
            get() = this@PlaybackService.outputRouter
        override val castPlayback: CastPlayback
            get() = this@PlaybackService.castPlayback
        override val watchSpeaker: RemoteSpeaker
            get() = this@PlaybackService.watchSpeaker
        override val speakers: Speakers
            get() = this@PlaybackService.speakers

        override fun refreshCustomLayouts() = buttons.refreshCustomLayouts()
    }

    internal val libraryHost: LibraryCallback.Host = object : LibraryCallback.Host {
        override val mediaSession: MediaLibrarySession?
            get() = this@PlaybackService.mediaSession
        override val player: ExoPlayer?
            get() = this@PlaybackService.player
        override val partySync: PartySync?
            get() = this@PlaybackService.partySync
        override val castPlayback: CastPlayback
            get() = this@PlaybackService.castPlayback
        override val carControllers: MutableSet<MediaSession.ControllerInfo>
            get() = buttons.carControllers
        override val autoCompanionControllers: MutableSet<MediaSession.ControllerInfo>
            get() = buttons.autoCompanionControllers

        override fun onAutoProjectionChanged(connected: Boolean) = outputTriggers.onAutoProjectionChanged(connected)
        override fun canLike(item: MediaItem?) = buttons.canLike(item)

        override fun refreshCustomLayouts() = buttons.refreshCustomLayouts()

        override fun startStationFromSession() = buttons.startStationFromSession()

        override fun swapVersion(replacement: MediaItem, onSwapCommitted: (() -> Unit)?) =
            versions.smoothSwapCurrentTrackVersion(replacement, onSwapCommitted)

        override fun revertCurrentToOriginal() = versions.revertCurrentToOriginal()

        override fun swapCurrentToVersion(args: Bundle) = versions.swapCurrentToVersion(args)

        override fun toggleFavorite(videoId: String) = buttons.toggleFavoriteFromNotification(videoId)

        override fun upgradeQualityNow() = upgrade.upgradeQualityNow()
    }

    internal val upgrade: QualityUpgradeController by lazy { QualityUpgradeController(upgradeHost) }

    internal val upgradeHost: QualityUpgradeControllerHost = object : QualityUpgradeControllerHost {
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
            get() = versions.versionSwapJob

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

        override fun switchSessionPlayer(player: Player, crossfade: CrossfadeController) =
            this@PlaybackService.switchSessionPlayer(player, crossfade)

        override fun refreshCustomLayouts(): Unit =
            buttons.refreshCustomLayouts()

        override fun adoptFormatOf(incoming: ExoPlayer): Unit =
            this@PlaybackService.adoptFormatOf(incoming)

        override fun adoptPlayer(outgoing: ExoPlayer, incoming: ExoPlayer): Unit =
            this@PlaybackService.adoptPlayer(outgoing, incoming)

        override fun setSessionOwner(target: ExoPlayer, owns: Boolean): Unit =
            this@PlaybackService.setSessionOwner(target, owns)

        override fun onTransitionSettled(): Unit = syncSpatialAudioAttributes()

        override fun publishWidgetState(playing: Boolean?): Unit =
            this@PlaybackService.publishWidgetState(playing)

        override fun playbackLoadControl(role: PlaybackBufferRole): PlaybackBufferControl =
            playerFactory.playbackLoadControl(role)
    }

    internal val versions: VersionSwapController by lazy { VersionSwapController(versionsHost) }

    internal val versionsHost: VersionSwapControllerHost = object : VersionSwapControllerHost {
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

        override val remoteSpeakerActive: Boolean
            get() = this@PlaybackService.speakers.active

        override val bitPerfectPlayerTokens: MutableMap<ExoPlayer, Any>
            get() = this@PlaybackService.bitPerfectPlayerTokens

        override var swappingMediaId: String?
            get() = this@PlaybackService.swappingMediaId
            set(value) {
                this@PlaybackService.swappingMediaId = value
            }

        override val playerRebuilder: PlayerRebuilder<ExoPlayer, MediaItem>
            get() = this@PlaybackService.playerRebuilder

        override val dsp: SessionDsp
            get() = this@PlaybackService.dsp

        override val progress: ProgressReporter
            get() = this@PlaybackService.progress

        override val upgrade: QualityUpgradeController
            get() = this@PlaybackService.upgrade

        override val playbackListener: Player.Listener
            get() = this@PlaybackService.playbackListener

        override val formatListener: AnalyticsListener
            get() = this@PlaybackService.formatListener

        override fun updatePlayerBufferRoles(outgoing: ExoPlayer, incoming: ExoPlayer): Unit =
            this@PlaybackService.updatePlayerBufferRoles(outgoing, incoming)

        override fun switchSessionPlayer(player: Player, crossfade: CrossfadeController) =
            this@PlaybackService.switchSessionPlayer(player, crossfade)

        override fun refreshCustomLayouts(): Unit =
            buttons.refreshCustomLayouts()

        override fun adoptFormatOf(incoming: ExoPlayer): Unit =
            this@PlaybackService.adoptFormatOf(incoming)

        override fun adoptPlayer(outgoing: ExoPlayer, incoming: ExoPlayer): Unit =
            this@PlaybackService.adoptPlayer(outgoing, incoming)

        override fun setSessionOwner(target: ExoPlayer, owns: Boolean): Unit =
            this@PlaybackService.setSessionOwner(target, owns)

        override fun onTransitionSettled(): Unit = syncSpatialAudioAttributes()

        override fun onTrackBecameCurrent(
            mediaItem: MediaItem?,
            previousEnded: Boolean,
            reason: Int,
            alreadyAudible: Boolean,
        ): Unit =
            tracks.onTrackBecameCurrent(mediaItem, previousEnded, reason, alreadyAudible)
    }

    internal val recovery: PlaybackErrorRecovery by lazy { PlaybackErrorRecovery(recoveryHost) }

    internal val recoveryHost: PlaybackErrorRecoveryHost = object : PlaybackErrorRecoveryHost {
        override val context: Context
            get() = this@PlaybackService

        override val scope: CoroutineScope
            get() = this@PlaybackService.scope

        override val player: ExoPlayer?
            get() = this@PlaybackService.player

        override val audibleMediaId: String?
            get() = this@PlaybackService.audibleMediaId

        override var consecutiveErrorSkips: Int
            get() = this@PlaybackService.consecutiveErrorSkips
            set(value) {
                this@PlaybackService.consecutiveErrorSkips = value
            }

        override var swappingMediaId: String?
            get() = this@PlaybackService.swappingMediaId
            set(value) {
                this@PlaybackService.swappingMediaId = value
            }

        override val queue: SessionQueue
            get() = this@PlaybackService.queue

        override val progress: ProgressReporter
            get() = this@PlaybackService.progress

        override fun recoverFromOutputError(failed: ExoPlayer): Unit = outputErrors.recover(failed)
    }

    internal val playerFactory: PlayerFactory by lazy { PlayerFactory(playerFactoryHost) }

    internal val playerFactoryHost: PlayerFactoryHost = object : PlayerFactoryHost {
        override val context: Context
            get() = this@PlaybackService

        override val memoryBudget: PlaybackMemoryBudget
            get() = this@PlaybackService.memoryBudget

        override val bitPerfectPlayerTokens: MutableMap<ExoPlayer, Any>
            get() = this@PlaybackService.bitPerfectPlayerTokens

        override val bufferControls: MutableMap<ExoPlayer, PlaybackBufferControl>
            get() = this@PlaybackService.bufferControls

        override val outputRouter: OutputRouter
            get() = this@PlaybackService.outputRouter

        override var measuredOutputSource: Pair<String, Format>?
            get() = this@PlaybackService.measuredOutputSource
            set(value) {
                this@PlaybackService.measuredOutputSource = value
            }

        override val configuredFloatOutput: Boolean
            get() = this@PlaybackService.configuredFloatOutput

        override val mediaSourceFactory: DefaultMediaSourceFactory?
            get() = this@PlaybackService.mediaSourceFactory

        override val dsp: SessionDsp
            get() = this@PlaybackService.dsp

        override fun memoryUnderPressure(): Boolean =
            this@PlaybackService.memoryUnderPressure()
    }

    internal val tracks: TrackChangeDispatcher by lazy { TrackChangeDispatcher(tracksHost) }

    internal val tracksHost: TrackChangeDispatcherHost = object : TrackChangeDispatcherHost {
        override val context: Context
            get() = this@PlaybackService

        override val scope: CoroutineScope
            get() = this@PlaybackService.scope

        override val player: ExoPlayer?
            get() = this@PlaybackService.player
        override val sessionPlayer: Player?
            get() = this@PlaybackService.mediaSession?.player

        override val crossfade: CrossfadeController?
            get() = this@PlaybackService.crossfade

        override var currentAudioInputFormat: Format?
            get() = this@PlaybackService.currentAudioInputFormat
            set(value) {
                this@PlaybackService.currentAudioInputFormat = value
            }

        override var lastPositionSeconds: Long
            get() = this@PlaybackService.lastPositionSeconds
            set(value) {
                this@PlaybackService.lastPositionSeconds = value
            }

        override var trackSelectedAt: Long?
            get() = this@PlaybackService.trackSelectedAt
            set(value) {
                this@PlaybackService.trackSelectedAt = value
            }

        override var audibleMediaId: String?
            get() = this@PlaybackService.audibleMediaId
            set(value) {
                this@PlaybackService.audibleMediaId = value
            }

        override var consecutiveErrorSkips: Int
            get() = this@PlaybackService.consecutiveErrorSkips
            set(value) {
                this@PlaybackService.consecutiveErrorSkips = value
            }

        override var swappingMediaId: String?
            get() = this@PlaybackService.swappingMediaId
            set(value) {
                this@PlaybackService.swappingMediaId = value
            }

        override val dsp: SessionDsp
            get() = this@PlaybackService.dsp

        override val nerdStats: NerdStatsPublisher
            get() = this@PlaybackService.nerdStats

        override val readAhead: ReadAheadController
            get() = this@PlaybackService.readAhead

        override val queue: SessionQueue
            get() = this@PlaybackService.queue

        override val upgrade: QualityUpgradeController
            get() = this@PlaybackService.upgrade

        override val recovery: PlaybackErrorRecovery
            get() = this@PlaybackService.recovery

        override val lyrics: SessionLyrics
            get() = this@PlaybackService.lyrics

        override val presence: ScrobblePresence
            get() = this@PlaybackService.presence

        override fun recordPlaybackMemory(reason: String): Unit =
            this@PlaybackService.recordPlaybackMemory(reason)

        override fun publishWidgetState(playing: Boolean?): Unit =
            this@PlaybackService.publishWidgetState(playing)
    }

    internal val buttons: SessionButtons by lazy { SessionButtons(buttonsHost) }

    internal val buttonsHost: SessionButtonsHost = object : SessionButtonsHost {
        override val context: Context
            get() = this@PlaybackService

        override val scope: CoroutineScope
            get() = this@PlaybackService.scope

        override val player: ExoPlayer?
            get() = this@PlaybackService.player

        override val mediaSession: MediaLibrarySession?
            get() = this@PlaybackService.mediaSession

        override val queue: SessionQueue
            get() = this@PlaybackService.queue
    }

    internal val lyrics: SessionLyrics by lazy {
        SessionLyrics(this, scope, { player }, { crossfade?.loopPositionMs() })
    }

    internal val catalog: AutoBrowseCatalog by lazy {
        AutoBrowseCatalog(this, scope, songCache) { mediaSession }
    }

    internal val presence: ScrobblePresence by lazy { ScrobblePresence(this, scope) { player } }

    /**
     * The stream resolver the player's own data source runs, kept so a Cast
     * receiver can be handed the URL it would have produced — see
     * [resolveForCast]. Null until [onCreate] has built it.
     */
    internal var streamResolver: ResolvingDataSource.Resolver? = null

    /**
     * What plays on a Cast receiver, when the music is on one. The phone's
     * player keeps the queue and is held paused; this is what the session
     * player answers with in the meantime. See [CastPlayback].
     */
    internal val castPlayback = CastPlayback(
        scope = scope,
        localPlayer = { player },
        resolve = ::resolveForCast,
        say = { message -> Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show() },
        onStationPivot = { queue.clearBoundedContext() },
    )

    /**
     * The BitChord watch app as the speaker — the same model as Cast: the phone
     * keeps the queue paused, the watch plays it and owns the clock. See
     * [WearBridge.createSpeaker].
     */
    internal val watchSpeaker by lazy {
        WearBridge.createSpeaker(this, scope, localPlayer = { player }, onChanged = { publishWidgetState() }, onStationPivot = { queue.clearBoundedContext() })
    }

    internal val tvCompanionSpeaker by lazy {
        com.music.bitchord.playback.companion.TvCompanionBridge.createSpeaker(scope, localPlayer = { player }, onChanged = { publishWidgetState() }, onStationPivot = { queue.clearBoundedContext() })
    }

    /** Every remote speaker, as the one the session player reports. */
    internal val speakers by lazy { Speakers(listOf(castPlayback, watchSpeaker, tvCompanionSpeaker)) }

    /**
     * Binds playback to a Listen Together party, when there is one.
     *
     * Here rather than in the UI because a party has to outlive the app
     * being backgrounded and the screen going off — see [PartySync].
     */
    internal var partySync: PartySync? = null


    internal val playbackListener: Player.Listener by lazy { buildPlaybackListener() }
    internal val formatListener: AnalyticsListener by lazy { buildFormatListener() }
    override fun onCreate() {
        super.onCreate()
        exitingForAppExit = false
        activeInstance = this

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
        nerdStats.localMqaCache.clear()
        QualityUpgrade.forgetLastSession()
        DirectSourceGate.reset()

        setListener(createForegroundServiceGuardListener())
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
                    buttons.refreshCustomLayouts()
                    publishWidgetState()
                    mediaSession?.player.asSessionPlayer()?.onShuffleChanged(enabled)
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
        scope.launch { BitPerfectOutput.holdsDirectUsb.drop(1).collect { triggerNotificationUpdate() } }
        // Signing in or out adds or removes Like everywhere at once.
        scope.launch {
            SignedIn.state(this@PlaybackService)
                .drop(1)
                .collectLatest {
                    buttons.refreshCustomLayouts()
                    publishWidgetState()
                }
        }
        scope.launch {
            LikeState.overrides
                .map { it[player?.currentMediaItem?.mediaId] }
                .distinctUntilChanged()
                .collectLatest {
                    buttons.refreshCustomLayouts()
                    publishWidgetState()
                }
        }
        // A device file's heart, liked from the app, the notification or a widget.
        scope.launch {
            OfflinePlaylists.liked
                .map { liked -> player?.currentMediaItem?.toSong()?.let(OfflinePlaylists::likeKey)?.let { it in liked } }
                .distinctUntilChanged()
                .collectLatest {
                    buttons.refreshCustomLayouts()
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
        fun buildResolvingFactory(reopenManifests: Boolean) = ResolvingDataSource.Factory(
            // Innermost, so it chunks the real googlevideo URL the resolver
            // above has already substituted in — see [ChunkedDataSource] for
            // why an open-ended read of one is worth avoiding.
            ChunkedDataSource.Factory(OkHttpDataSource.Factory(Http.client), STREAM_CHUNK_BYTES),
        ) { dataSpec ->
            // Record the real resolved URL at this seam for [StreamContainer]
            // and [AudioCache.Origin]; direct playback aborts before reading
            // manifest bytes so recovery reopens as Dash/HlsMediaSource.
            streamResolver.resolveDataSpec(dataSpec).also { resolved ->
                mediaIdIn(dataSpec.uri)?.let { StreamContainer.served(it, resolved.uri.toString()) }
                checkDirectManifestReopen(dataSpec.uri, resolved.uri.toString(), reopenManifests)
                AudioCache.recordServed(dataSpec, resolved.uri.toString())
            }
        }
        // smb:// reads directly off the share below the cache; read-ahead and
        // watch streams keep reopenManifests=false while player mediaSourceFactory enables it.
        val upstreamDataSourceFactory = SmbDataSource.RoutingFactory(
            DefaultDataSource.Factory(this, buildResolvingFactory(reopenManifests = false)),
        )
        val playbackDataSourceFactory = SmbDataSource.RoutingFactory(
            DefaultDataSource.Factory(this, buildResolvingFactory(reopenManifests = true)),
        )
        AudioCache.setUpstream(upstreamDataSourceFactory)
        // DsdExtractorsFactory: the stock extractors plus DSF/DFF, which Media3
        // cannot open at all. A DSD file leaves the extractor as float PCM.
        mediaSourceFactory = DefaultMediaSourceFactory(
            MusicOnlyPlayback.holdingFactory(AudioCache.playbackFactory(playbackDataSourceFactory)),
            DsdExtractorsFactory(),
        )
            .setLoadErrorHandlingPolicy(PermanentAwareLoadErrorPolicy())
        // The watch, when it is the speaker, reads tracks through this same chain.
        WearBridge.attachStreams(AudioCache.playbackFactory(upstreamDataSourceFactory))
        AudioRouting.setAutoCompanionConnected(false); AudioRouting.setRemoteSpeakerActive(false)

        configuredFloatOutput = outputRouter.floatOutput()
        configuredBitPerfectMode = AppSettings.bitPerfectMode.value
        val exoPlayer = playerFactory.buildPlayer(
            dsp.first,
            ownsSession = true,
        )
        val sparePlayer = playerFactory.buildPlayer(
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
        // History pings fire once a track is actually audible — both when
        // playback starts and when the queue moves on while already playing.
        exoPlayer.addListener(playbackListener)
        // After the player exists and before the session is built: the
        // session's wrapper reports the user's actions to it.
        partySync = PartySync(
            scope,
            player = { player },
            stoppedByOutput = { OutputErrorRecoverer.isStoppedByOutput(it) && !outputErrors.retryPending },
        ).also { it.start() }
        attachListenTogetherSync()
        queue.observeAppModeForLocalOnly()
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
            StableSessionPlayer(newSessionPlayer(exoPlayer, controller)).also { sessionFacade = it },
            LibraryCallback(this, scope, songCache, catalog, queue, libraryHost),
        )
            .setId(SESSION_ID)
            .setBitmapLoader(CacheBitmapLoader(SessionArtworkLoader(this, scope)))
            .setSessionActivity(sessionActivity())
            .setSessionExtras(transportSlotReservations())
            .build()
        sessionFacade?.let(diagnostics::start)
        buttons.refreshCustomLayouts()

        // Restore the last queue off the main thread, then attach Cast once
        // settled so an outlived receiver adopts a service with its queue ready.
        CastController.ensureStarted(this)
        queue.startInitialRestore(
            exoPlayer = exoPlayer,
            awaitPlayerReady = { playerRebuilder.awaitIdle() },
            onCommit = { activePlayer, items, index, positionMs ->
                isApplyingInitialRestore = true
                try { activePlayer.setMediaItems(items, index, positionMs) } finally { isApplyingInitialRestore = false }
                dsp.setupLoudness(activePlayer.currentMediaItem?.mediaId)
                readAhead.prepareDirectCurrent(activePlayer)
                readAhead.convertVideosAround(activePlayer)
                publishWidgetState()
                buttons.refreshCustomLayouts()
                WearBridge.republish(this, activePlayer)
                queue.loadAutoplayForCurrentTrack()
            },
            onEmpty = {
                MediaWidgetSnapshot.save(this, MediaWidgetSnapshot.EMPTY)
                MediaWidget.refresh(this)
            },
            onFinished = { if (!serviceDestroyed) CastController.attach(castPlayback) },
        )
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
    internal fun sessionActivity(): PendingIntent = PendingIntent.getActivity(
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

    /**
     * The track whose item this service is about to replace under it, so that
     * [Player.Listener.onMediaItemTransition] can tell a quality swap from the
     * queue actually moving on. Cleared by the transition it describes.
     */
    internal var swappingMediaId: String? = null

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
    internal fun refreshWidgetState(playing: Boolean? = null) = publishWidgetState(playing)

    private fun publishWidgetState(playing: Boolean? = null) {
        val exoPlayer = player
        val song = exoPlayer?.currentMediaItem?.toSong()
        if (song == null) {
            // Clearing the queue is a real state: do not leave the launcher
            // and the watch showing the last track's controls forever.
            MediaWidgetSnapshot.save(this, MediaWidgetSnapshot.EMPTY)
            return
        }
        // LikeState only knows ratings this process has seen: a fresh service
        // started from the widget or a restart has none until something seeds
        // it. Unknown is not "not liked", so keep what was last published for
        // this same track rather than emptying a heart that was right.
        val liked = buttons.resolveLiked(song)
            ?: MediaWidgetSnapshot.load(this)
                .takeIf { it.mediaId == song.videoId && LikeState.sessionGeneration == 0L }?.isLiked
            ?: false
        // Behind the facade, not the facade: its snapshot is only refreshed in
        // onEvents, after the callbacks this runs from, so it would still say
        // "not playing" as sound starts — and the watch never hears otherwise.
        val reported: Player = sessionFacade?.currentDelegate ?: exoPlayer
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
            canLike = buttons.canLike(exoPlayer.currentMediaItem),
            shuffleEnabled = QueueShuffle.enabled.value,
        )
        MediaWidgetSnapshot.save(this, snapshot)
        MediaWidget.refresh(this)
        // The watch app follows the widget — same moments, same snapshot.
        WearBridge.publish(this, snapshot, reported, playing)
    }

    /**
     * Push current settings onto a player. Called for both: whichever one is
     * idle right now is the one the next transition will start a song on, so it
     * cannot be left on stale settings.
     */
    internal fun applySettings(player: ExoPlayer) {
        player.skipSilenceEnabled = AppSettings.skipSilence.value
        player.playbackParameters = androidx.media3.common.PlaybackParameters(AppSettings.playbackSpeed.value, AppSettings.effectivePlaybackPitch())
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

    internal fun requestOutputReconfiguration(rebuild: Boolean = false) {
        outputRevision++
        outputCoordinator.request(rebuild)
    }

    /**
     * The service's side of [playerRebuilder], which orders these steps and runs
     * them again after a failure. The old AudioTrack is released only after the
     * MediaSession points at the new player, unless Direct USB is active or being left.
     */
    internal val rebuildHost: PlayerRebuilder.Host<ExoPlayer, MediaItem> = object : PlayerRebuilder.Host<ExoPlayer, MediaItem> {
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
            val resumes = player.playWhenReady
            if (AudioOutputPolicy.shouldAcquireRebuildFocusBridge(resumes, AppSettings.playAlongsideOtherApps.value)) {
                rebuildFocusBridge.acquire(audioManager)
            }
            player.playWhenReady = false
            crossfade?.release()
            player.removeListener(playbackListener)
            if (resumes) recoveryWake.acquire()
            player.removeAnalyticsListener(formatListener)
        }

        override fun leavingDirect(): Boolean {
            nextMode = AppSettings.bitPerfectMode.value
            return (configuredBitPerfectMode == BitPerfectMode.USB_DIRECT ||
                BitPerfectOutput.status.value.dacOutputVerified) &&
                (nextMode != BitPerfectMode.USB_DIRECT || !BitPerfectOutput.targetsDirectUsb)
        }

        override fun releasesDirectBeforeBuild(): Boolean =
            configuredBitPerfectMode == BitPerfectMode.USB_DIRECT || BitPerfectOutput.hasActiveDirectUsb

        override fun releaseOld() {
            retiringActive?.let(::releaseBufferedPlayer)
            retiringSpare?.let(::releaseBufferedPlayer)
            qualityCheckPlayer?.let(::releaseBufferedPlayer)
            // Released players are not held on to until the next rebuild.
            retiringActive = null
            retiringSpare = null
        }

        override suspend fun awaitNormalOutput() {
            withTimeoutOrNull(OutputErrorRecoverer.HANDBACK_WAIT_MS) {
                while (BitPerfectOutput.normalOutputPending(this@PlaybackService)) delay(50)
            }
            BitPerfectOutput.refreshReady(this@PlaybackService)
        }

        override fun build(afterDirect: Boolean): ExoPlayer {
            configuredBitPerfectMode = nextMode
            configuredFloatOutput = outputRouter.floatOutput()
            dsp.resetRoles()
            val newActive = playerFactory.buildPlayer(
                dsp.first,
                ownsSession = true,
            )
            val newSpare = try {
                playerFactory.buildPlayer(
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
            switchSessionPlayer(player, newCrossfade)
        }

        override fun applyRoute() = outputRouter.apply()

        override fun start(player: ExoPlayer, playWhenReady: Boolean) {
            player.playWhenReady = playWhenReady
            if (player.mediaItemCount > 0) player.prepare()
            rebuildFocusBridge.release(audioManager)
            TrackLog.i(
                "AUDIO_OUT",
                "live output switch: ${if (configuredFloatOutput) "PCM_FLOAT" else "PCM_16BIT"}",
                about = player.currentMediaItem?.mediaId,
            )
        }
    }

    /** Runs [body] against both players, in whichever roles they currently hold. */
    internal inline fun eachPlayer(body: (ExoPlayer) -> Unit) {
        player?.let(body)
        spare?.let(body)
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
        if (!playerRebuilder.isBusy) player?.let { queue.saveQueueSnapshotImmediately(it) }
        BitPerfectOutput.onAppClosed()
        super.onTaskRemoved(rootIntent)
        com.music.bitchord.data.AppDiagnostics.recordPlayback("app swiped away", urgent = true)
        if (AppSettings.stopOnTaskRemoved.value) {
            stopPlaybackAndService(removeForeground = false)
        }
    }

    /**
     * Unconditional clean shutdown invoked when the user confirms "Exit app" in Settings.
     * Releases USB DAC before stopping playback/removing the foreground notification so
     * [onUpdateNotificationAsync] cannot re-promote it during teardown.
     */
    @Volatile
    private var exitingForAppExit = false

    internal fun shutdownForAppExit() {
        exitingForAppExit = true
        if (!playerRebuilder.isBusy) player?.let { queue.saveQueueSnapshotImmediately(it) }
        BitPerfectOutput.onAppClosed()
        com.music.bitchord.data.AppDiagnostics.recordPlayback("app exit requested", urgent = true)
        stopPlaybackAndService(removeForeground = true)
    }

    private fun stopPlaybackAndService(removeForeground: Boolean) {
        crossfade?.cancelAutoMixVisual()
        // A receiver left playing with nothing on the phone to drive it
        // would run out its few queued tracks and stop on its own anyway;
        // better to say so now than leave the TV on a casting screen.
        if (castPlayback.active) CastController.disconnect(resumeHere = false)
        // Both, or a swipe-away mid-crossfade leaves the outgoing track
        // playing on its own out of a service that is on its way out.
        eachPlayer { it.stop() }
        if (removeForeground) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            getSystemService(android.app.NotificationManager::class.java)
                ?.cancel(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID)
        }
        stopSelf()
    }


    // Frozen in the background, this process could not hand a held DAC to another app.
    override fun onUpdateNotificationAsync(
        session: MediaSession,
        startInForegroundRequired: Boolean,
    ): com.google.common.util.concurrent.ListenableFuture<Void?> {
        if (exitingForAppExit) {
            if (player?.playbackState == Player.STATE_IDLE) {
                return com.google.common.util.concurrent.Futures.immediateVoidFuture()
            }
            exitingForAppExit = false
        }
        return super.onUpdateNotificationAsync(session, startInForegroundRequired || BitPerfectOutput.holdsDirectUsb.value)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig); outputTriggers.onCarUiModeChanged()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (com.music.bitchord.shouldTrimUiMemory(level)) {
            trackAnalyzer.trimMemory()
        }
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        DirectSourceGate.reset()
        crossfade?.cancelAutoMixVisual()
        queue.invalidateQueueUndo()
        queue.queueUndoRestoreBatch = null
        queue.queueUndoMutationSettled = null
        WearBridge.attachStreams(null)
        WearBridge.releaseSpeaker()
        com.music.bitchord.playback.companion.TvCompanionBridge.releaseSpeaker()
        // Let go of the receiver's player but leave its session alone: a
        // service that idles out while casting is not the listener choosing to
        // stop, and the next one picks the session up where it was.
        CastController.detach(castPlayback)
        castPlayback.release()
        effectSession.close()
        diagnostics.stop()
        bluetoothTracker.stop()
        outputTriggers.close()
        outputRouter.useSystemOutput = false
        partySync?.stop()
        serviceDestroyed = true
        partySync = null
        player?.let { queue.saveQueueSnapshotImmediately(it) }
        queue.cancelInitialRestore()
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
        buttons.autoCompanionControllers.clear(); AudioRouting.setAutoCompanionConnected(false); AudioRouting.setRemoteSpeakerActive(false); AudioRouting.refreshCarMode(this); com.music.bitchord.playback.audio.bitperfect.usb.UsbDirectDevices.syncAttachPrompt(this)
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
        rebuildHost.releaseOld()
        rebuildFocusBridge.release(audioManager)
        recoveryWake.release()
        qualityCheckPlayer?.let(::releaseBufferedPlayer)
        AudioOutputStatus.reset()
        NerdStats.forgetLastSession()
        nerdStats.localBitrateCache.clear()
        nerdStats.measuredBitrateCache.clear()
        nerdStats.localMqaCache.clear()
        super.onDestroy()
    }

    internal companion object {

        @Volatile
        private var activeInstance: PlaybackService? = null

        internal fun requestAppExit(context: Context) {
            val instance = activeInstance
            if (instance != null) {
                instance.shutdownForAppExit()
            } else {
                BitPerfectOutput.onAppClosed()
                runCatching { context.stopService(Intent(context, PlaybackService::class.java)) }
            }
        }

        val ROOT_CHILDREN: List<String> = listOf(
            MEDIA_QUICK_PICKS_ID,
            MEDIA_RECENTS_ID,
            MEDIA_PLAYLISTS_ID,
            MEDIA_LIKED_ID,
            MEDIA_MORE_ID,
        )

        const val CHANNEL_ID = "bitchord_playback"
        const val SESSION_ID = "BitChordPlayback"






        /** Upper bound per range; [PlayerClient.rangeBytesFor] narrows it per client. */
        const val STREAM_CHUNK_BYTES = 1L * 1024 * 1024


        /** How long the loop mix waits for a song's synced lyrics before planning on the vocal mask. */
        const val LOOP_MIX_LYRICS_TIMEOUT_MS = 10_000L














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

        /**
         * The pause before a retry. Media3 refuses to remove a cache entry a
         * reader still holds, and the reader is let go asynchronously as the
         * failed source is released, so the discard needs a moment to land
         * before the same track is asked for again.
         */
        const val RECOVERY_DELAY_MS = 350L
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
