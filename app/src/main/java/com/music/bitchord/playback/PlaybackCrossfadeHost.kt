@file:OptIn(androidx.media3.common.util.UnstableApi::class)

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
import com.music.bitchord.data.settings.ShownPlayerLayout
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
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import com.music.bitchord.playback.PlaybackService.Companion.LOOP_MIX_LYRICS_TIMEOUT_MS
import com.music.bitchord.playback.crossfade.CrossfadeController
import com.music.bitchord.playback.crossfade.CrossfadeHost
import com.music.bitchord.playback.crossfade.TransitionFilters
import com.music.bitchord.playback.resolve.DirectSourceGate
import com.music.bitchord.playback.session.asSessionPlayer

internal fun PlaybackService.allowsAutoMixArtwork(generation: Long, mini: Boolean = false): Boolean =
    allowsAutoMixArtworkForLayout(ShownPlayerLayout.layout.value) &&
        AppSettings.autoMixArtwork.value.allows(AppSettings.smartFadeEnabled.value, generation, mini)

internal fun PlaybackService.allowsAnyAutoMixArtwork(generation: Long): Boolean =
    allowsAutoMixArtwork(generation) || allowsAutoMixArtwork(generation, mini = true)

internal fun PlaybackService.prefetchAutoMixIncoming(item: MediaItem) {
    val service = this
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
                AppSettings.appMode.value != com.music.bitchord.data.settings.AppMode.LOCAL_ONLY && AppSettings.animatedCanvas.value &&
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
                withContext(Dispatchers.IO) { RemoteArtworkStore.resolveArt(service, song) }
            } else {
                null
            }
            if (artUrl != null) {
                prefetchAutoMixArtwork(
                    service, artUrl, coverGeneration,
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

internal fun PlaybackService.createCrossfadeController(): CrossfadeController {
    val service = this
    return CrossfadeController(
        scope = scope,
        host = object : CrossfadeHost {
            override fun active() = requireNotNull(service.player)
            override fun standby() = requireNotNull(service.spare)
            override fun onHandoff(outgoing: ExoPlayer, incoming: ExoPlayer) =
                service.adoptPlayer(outgoing, incoming)
            override fun mayMoveFocus() = BackgroundFocusGate.mayMoveFocus(service)
            override fun mayMoveFocusFresh() = BackgroundFocusGate.mayMoveFocus(service, fresh = true)
            override fun usesSonicSpeed() = !service.configuredFloatOutput
            override fun analysisFor(item: MediaItem) = service.trackAnalyzer.analysisFor(item.mediaId)
            override fun requestAnalysis(item: MediaItem, durationMs: Long) {
                item.localConfiguration?.uri?.takeUnless { service.memoryUnderPressure() }?.let { uri ->
                    service.trackAnalyzer.request(item.mediaId, uri, durationMs / 1000.0)
                }
            }
            override val filters: TransitionFilters = object : TransitionFilters {
                override fun incoming(lowPassHz: Float, highPassHz: Float) =
                    service.dsp.activeFilter.setCutoffs(lowPassHz, highPassHz)

                override fun outgoing(lowPassHz: Float, highPassHz: Float) =
                    service.dsp.spareFilter.setCutoffs(lowPassHz, highPassHz)

                override fun incomingLeadMs(): Long = service.dsp.activeFilter.leadUs / 1000

                override fun outgoingLeadMs(): Long = service.dsp.spareFilter.leadUs / 1000

                override fun incomingEcho(delaySeconds: Float, send: Float, dry: Float) =
                    service.dsp.activeFilter.setEcho(delaySeconds, send, dry)

                override fun outgoingEcho(delaySeconds: Float, send: Float, dry: Float) =
                    service.dsp.spareFilter.setEcho(delaySeconds, send, dry)

                override fun parkEchoes() {
                    service.dsp.parkEchoes()
                }
            }
            override fun analysisRunningFor(item: MediaItem) = service.trackAnalyzer.isAnalysing(item.mediaId)
            override fun onArmIncoming(item: MediaItem, nextMediaId: String?) =
                service.dsp.armSpare(item.mediaId, nextMediaId)
            override fun onArmAutoMixIncoming(item: MediaItem) = service.prefetchAutoMixIncoming(item)
            override fun onBlendHeadroom(gain: Float) = service.dsp.setBlendTrim(gain)
            override fun onSettled() {
                service.syncSpatialAudioAttributes()
                if (service.queue.boundedEditState.hasPendingEdits) {
                    service.scope.launch {
                        service.queue.applyDeferredBoundedQueueEdit()
                    }
                }
            }
            override fun versionSwapActive() =
                service.versions.versionSwapJob?.isActive == true || service.upgrade.qualityUpgradeFadeActive
            override fun nextStreamReady(item: MediaItem) =
                !MusicOnlyPlayback.wants(item) &&
                    (!DirectSourceGate.isActive() || DirectSourceGate.isStreamReady(item))
            override fun mixWaveform(
                item: MediaItem,
                durationMs: Long,
                fromSeconds: Double,
                toSeconds: Double,
                bins: Int,
            ) = item.localConfiguration?.uri?.takeUnless { service.memoryUnderPressure() }?.let { uri ->
                service.trackAnalyzer.mixWaveform(item.mediaId, uri, durationMs / 1000.0, fromSeconds, toSeconds, bins)
            }
            override fun loopPortOf(player: ExoPlayer) = when {
                player === service.player -> service.dsp.activeFilter.loop
                player === service.spare -> service.dsp.spareFilter.loop
                else -> null
            }
            override fun loopRegion(
                item: MediaItem,
                durationMs: Long,
                fromSeconds: Double,
                toSeconds: Double,
                sampleRate: Int,
            ) = item.localConfiguration?.uri?.takeUnless { service.memoryUnderPressure() }?.let { uri ->
                service.trackAnalyzer.loopRegion(item.mediaId, uri, durationMs / 1000.0, fromSeconds, toSeconds, sampleRate)
            }
            override suspend fun syncedLines(item: MediaItem, durationMs: Long) =
                service.loopMixLyrics(item, durationMs)
            override fun loudnessGain(mediaId: String) = service.dsp.loudnessGainFor(mediaId)
            override fun onMixPositionJump(wrapped: Boolean) {
                service.mediaSession?.player.asSessionPlayer()?.announceMixPosition(wrapped)
            }
        },
    )
}

/**
 * A track's synced lyrics for the loop mix, which lets a loop be vouched
 * instrumental by when its lines are sung rather than by the vocal model.
 * Only with synced lyrics switched on, and never for longer than
 * [LOOP_MIX_LYRICS_TIMEOUT_MS]: the mask stands in for whatever doesn't come.
 */
internal suspend fun PlaybackService.loopMixLyrics(item: MediaItem, durationMs: Long): List<LyricLine>? {
    if (!AppSettings.syncedLyrics.value) return null
    val service = this
    val song = item.toSong()
    return kotlinx.coroutines.withTimeoutOrNull(LOOP_MIX_LYRICS_TIMEOUT_MS) {
        // Only timed lines say when a loop is sung; the file's plain words can't.
        song.localUri?.let { EmbeddedLyrics.forUri(service, it) }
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
internal fun PlaybackService.adoptFormatOf(incoming: ExoPlayer) {
    if (incoming.audioFormat == null) return
    nerdStats.audioFormatFor = incoming.currentMediaItem?.mediaId
}


/**
 * Pre-warms the next track's cover art into Coil's cache ~18s before the current track ends
 * (P5), bounded to 512px so low-RAM / DAP devices avoid decoding oversized bitmaps.
 */
internal fun PlaybackService.prefetchNextArtwork(item: MediaItem) {
    val song = item.toSong()
    val artUrl = item.mediaMetadata.artworkUri?.toString()
        ?: song.thumbnailUrl
        ?: return
    if (artUrl.isBlank()) return
    val request = ImageRequest.Builder(this)
        .data(artUrl)
        .size(512)
        .build()
    SingletonImageLoader.get(this).enqueue(request)
}
