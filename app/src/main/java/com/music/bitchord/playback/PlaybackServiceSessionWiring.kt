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
import com.music.bitchord.playback.cache.AudioCache
import com.music.bitchord.playback.crossfade.CrossfadeController
import com.music.bitchord.playback.output.AudioOutputPolicy
import com.music.bitchord.playback.queue.QueueCoordinator
import com.music.bitchord.playback.resolve.DirectSourceGate
import com.music.bitchord.playback.session.StableSessionPlayer
import com.music.bitchord.playback.session.asSessionPlayer

internal fun PlaybackService.attachListenTogetherSync() {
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
internal fun PlaybackService.transportSlotReservations() = Bundle().apply {
    putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_PREV, true)
    putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_NEXT, true)
}

/** Points the media session at the player that now owns playback. */
internal fun PlaybackService.switchSessionPlayer(player: Player, crossfade: CrossfadeController) {
    val next = newSessionPlayer(player, crossfade)
    sessionFacade?.switchTo(next) ?: StableSessionPlayer(next).also { sessionFacade = it; mediaSession?.player = it }
}

internal fun PlaybackService.newSessionPlayer(player: Player, crossfade: CrossfadeController) = SessionPlayer(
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
    stoppedByOutput = { OutputErrorRecoverer.isStoppedByOutput(it) },
    onStationPivot = { queue.clearBoundedContext() },
    onRemoteSpeakerActiveChanged = { outputTriggers.onRemoteSpeakerActiveChanged(it) },
) { lyrics.subtitle }

/**
 * The stream a Cast receiver can open for [item], or null when there is none
 * it can: a file on this phone, or a source that needs headers the
 * receiver cannot send. Runs the same resolver the player's own data source
 * does, so the receiver is handed the URL the phone would have played.
 */
internal suspend fun PlaybackService.resolveForCast(item: MediaItem): CastStream? = withContext(Dispatchers.IO) {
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
                if (Downloads.hasSavedId(vid)) "bitchord://watch?v=$vid" else null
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



/**
 * Moves the session onto the player the crossfade has just started the
 * incoming track on. This is the whole of the handoff: no seek, no
 * re-buffer, and no audio rendered twice.
 *
 * Order matters in one place — focus is released on the outgoing player
 * *before* the incoming one asks for it, so the app never holds two focus
 * requests at once and never briefly holds none.
 */
internal fun PlaybackService.adoptPlayer(outgoing: ExoPlayer, incoming: ExoPlayer) {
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

    switchSessionPlayer(incoming, requireNotNull(crossfade))

    // The queue moving on used to arrive here as an item transition on the
    // one player that owned the queue. It cannot any more — the incoming
    // track started as its own player's *first* item, which fires on a
    // player nothing was listening to yet — so the bookkeeping that hung off
    // that callback is driven explicitly instead. Without this the crossfade
    // would silently stop scrobbling, stop writing history, stop honouring
    // "sleep after this song" and stop reading ahead.
    tracks.onTrackBecameCurrent(
        incoming.currentMediaItem,
        previousEnded = true,
        reason = Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
        alreadyAudible = true,
    )
    // A blended advance never reaches the listener-driven prune above: do
    // it here so consumed USER_QUEUE rows cannot be replayed by repeat-all.
    QueueCoordinator.consumePlayedUserQueue(incoming)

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

internal fun PlaybackService.currentAudioAttributes() = AudioOutputPolicy.playbackAudioAttributes(AppSettings.spatialAudio.value, AppSettings.dolbyAtmos.value)

internal fun PlaybackService.syncSpatialAudioAttributes() {
    if (serviceDestroyed || !outputHost.isSettled()) return
    val attrs = currentAudioAttributes()
    val playAlongside = AppSettings.playAlongsideOtherApps.value
    eachPlayer {
        if (AudioOutputPolicy.shouldSyncAudioAttributes(true, attrs, it.audioAttributes)) {
            it.setAudioAttributes(
                attrs,
                AudioOutputPolicy.shouldHandleAudioFocus(it === player, playAlongside),
            )
        }
    }
}

/**
 * Only one player may handle audio focus at a time.
 *
 * Two focus-handling players in one process fight each other: the standby
 * taking focus as it starts would have Media3 pause the player that lost it,
 * cutting the outgoing track dead instead of fading it. Focus follows the
 * session unless the listener asked to play alongside other apps. "Becoming
 * noisy" is [outputTriggers]' to hear: only Bluetooth loss pauses.
 */
internal fun PlaybackService.setSessionOwner(target: ExoPlayer, owns: Boolean) {
    val attrs = AudioOutputPolicy.sessionOwnerAudioAttributes(outputHost.isSettled(), currentAudioAttributes(), target.audioAttributes)
    target.setAudioAttributes(
        attrs,
        /* handleAudioFocus = */ AudioOutputPolicy.shouldHandleAudioFocus(owns, AppSettings.playAlongsideOtherApps.value),
    )
}

/**
 * Updates audio-focus handling live when [AppSettings.playAlongsideOtherApps] changes.
 * Passing each player's current [ExoPlayer.getAudioAttributes] keeps Media3 from sending
 * `MSG_SET_AUDIO_ATTRIBUTES` to renderers (no AudioTrack flush, even mid-blend) while
 * still updating `AudioFocusManager` immediately.
 */
internal fun PlaybackService.syncAudioFocusPolicy(playAlongside: Boolean) {
    if (serviceDestroyed) return
    if (playAlongside) rebuildFocusBridge.release(audioManager)
    eachPlayer { target ->
        target.setAudioAttributes(
            target.audioAttributes,
            AudioOutputPolicy.shouldHandleAudioFocus(
                ownsSession = target === player,
                playAlongsideOtherApps = playAlongside,
            ),
        )
    }
}


internal fun PlaybackService.observeSettings() {
    scope.launch {
        combine(
            AppSettings.directSourceStream,
            SourceRegistry.configs,
            AppSettings.dolbyAtmos,
            combine(
                AppSettings.audioQualityWifi,
                AppSettings.audioQualityCellular,
                AppSettings.meteredConnection,
                AppSettings.streamCeilingOverride,
            ) { _, _, _, _ -> AppSettings.effectiveAudioQuality }.distinctUntilChanged(),
        ) { direct, sources, atmos, ceiling -> listOf(direct, sources, atmos, ceiling) }
            .drop(1)
            .collect {
                readAhead.cancelPrefetch()
                AudioCache.cancelDirect()
                DirectSourceGate.reset()
                readAhead.driveDirectWindow()
            }
    }
    scope.launch {
        combine(AppSettings.autoMixArtwork, ShownPlayerLayout.layout) { art, layout ->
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
        AppSettings.automixSmartQueueOrder.collect { on -> if (on && AppSettings.smartFadeEnabled.value) com.music.bitchord.playback.queue.SmartQueueOrderingHelper.reorderUpcoming(queue, trackAnalyzer::analysisFor) }
    }
    scope.launch {
        AppSettings.skipSilence.collect { on -> eachPlayer { it.skipSilenceEnabled = on } }
    }
    scope.launch {
        AppSettings.playAlongsideOtherApps.drop(1).collect(::syncAudioFocusPolicy)
    }
    scope.launch {
        AppSettings.seekIncrementSeconds.drop(1).collect {
            mediaSession?.player.asSessionPlayer()?.onSeekIncrementChanged()
        }
    }
    scope.launch {
        AppSettings.preferMusicOnly.drop(1).collect { on -> readAhead.onPreferMusicOnlyToggled(player, on) }
    }
    outputTriggers.observe()
    scope.launch {
        var available = false
        kotlinx.coroutines.flow.combine(DacVolume.level, DacVolume.muted) { level, muted -> level to muted }
            .collect { (level, _) ->
                val now = level != null
                mediaSession?.player.asSessionPlayer()?.onDacVolumeChanged(routeChanged = now != available)
                available = now
            }
    }
    scope.launch {
        // Not applied to a player mid-transition: [CrossfadeController]
        // stacks a beatmatch stretch on top of this setting, and writing the
        // raw value over it would drop the incoming track back to its own
        // tempo halfway through a blend. The controller re-reads the setting
        // when it restores the rate, so the change still lands.
        playbackParametersFlow(AppSettings.playbackSpeed, AppSettings.playbackPitchSemitones, AppSettings.concertTuning)
            .collect { params ->
                if (crossfade?.isTransitioning() == true) return@collect
                crossfade?.applyPlaybackParameters(params) ?: eachPlayer { if (it.playbackParameters != params) it.playbackParameters = params }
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
    dsp.observeSettings()
}
