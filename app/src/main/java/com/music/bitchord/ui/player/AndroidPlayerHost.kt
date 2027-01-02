package com.music.bitchord.ui.player

import com.music.bitchord.wear.WearBridge
import android.content.Context
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.music.bitchord.R
import com.music.bitchord.data.NerdStats
import com.music.bitchord.ui.extension.ExtensionLayouts
import com.music.bitchord.ui.icons.SfIcons
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.data.canvas.CanvasArtwork
import com.music.bitchord.data.canvas.CanvasRepository
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.lyrics.LyricsTranslation
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.StopAfterTrack
import com.music.bitchord.data.settings.AppMode
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.extensionLayoutHideVolume
import com.music.bitchord.data.settings.extensionLayoutThemes
import com.music.bitchord.data.sources.SourceRegistry
import com.music.bitchord.data.settings.LyricsStyle
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.data.settings.ShownPlayerLayout
import com.music.bitchord.data.settings.VinylAppearance
import com.music.bitchord.data.settings.LastPlayerScreen
import com.music.bitchord.playback.MusicOnlyPlayback
import com.music.bitchord.playback.output.AudioOutputStatus
import com.music.bitchord.playback.output.AudioRouting
import com.music.bitchord.playback.AutoMixVisualFeed
import com.music.bitchord.playback.SleepTimer
import com.music.bitchord.playback.audio.bitperfect.BitPerfectOutput
import com.music.bitchord.playback.audio.bitperfect.DacVolume
import com.music.bitchord.playback.cast.CastController
import com.music.bitchord.ui.components.backdrop.backdrops.SnapshotBackdrop
import com.music.bitchord.ui.components.backdrop.backdrops.rememberSnapshotBackdrop
import com.music.bitchord.ui.components.backdrop.backdrops.snapshotBackdropSource
import com.music.bitchord.ui.components.chrome.isGlassSupported
import com.music.bitchord.ui.components.chrome.menuBackdropFrost
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.util.Locale
import kotlin.math.roundToInt
import com.music.bitchord.ui.player.controls.PlayerFrost
import com.music.bitchord.ui.player.lyrics.LyricsShareRequest
import com.music.bitchord.ui.player.lyrics.lyricsShareAvailable
import com.music.bitchord.ui.player.panels.AudioOutputOptionRow

/**
 * The phone's answers to [PlayerHost]: AppSettings, the Media3 Canvas decoder,
 * AudioRouting and the music stream's volume, the party, and the lyric
 * translation endpoint — each exactly what the player read directly before it
 * moved into the shared module.
 */
class AndroidPlayerHost(context: Context) : PlayerHost {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val main = Handler(Looper.getMainLooper())

    private val autoSyncEngine = com.music.bitchord.playback.audio.LyricsAutoSyncEngine(
        saveOffset = { songId, detectedTotalOffsetMs ->
            val adjustedPerSong = (detectedTotalOffsetMs - AppSettings.lyricsOffsetMs.value)
                .coerceIn(AppSettings.MIN_LYRICS_OFFSET_MS, AppSettings.MAX_LYRICS_OFFSET_MS)
            AppSettings.setLyricsOffsetFor(songId, adjustedPerSong)
        },
    )

    private val visualizerConsumers = java.util.concurrent.atomic.AtomicInteger(0)

    override fun setVisualizerActive(active: Boolean) {
        val count = if (active) {
            visualizerConsumers.incrementAndGet()
        } else {
            visualizerConsumers.updateAndGet { (it - 1).coerceAtLeast(0) }
        }
        com.music.bitchord.playback.audio.PosterSpectrumTap.active = count > 0
    }

    override fun readVisualizerSpectrum(out: FloatArray): Boolean =
        com.music.bitchord.playback.audio.PosterSpectrumTap.read(out)

    override fun readVisualizerBass(): Float =
        com.music.bitchord.playback.audio.PosterSpectrumTap.readBass()

    override val lyricsAutoSync get() = autoSyncEngine.state

    override val stopAfterCurrentTrack: StateFlow<Boolean> get() = SleepTimer.afterTrack

    override val stopAfterTrack: StateFlow<StopAfterTrack?> get() = SleepTimer.stopAfterTrack

    override fun cancelStopAfterTrack() = SleepTimer.cancel()

    override fun startLyricsAutoSync(
        songId: String,
        lines: List<LyricLine>,
        isPlaying: () -> Boolean,
        currentPositionMs: () -> Long,
        previousOffsetMs: Int,
    ) {
        autoSyncEngine.start(songId, lines, isPlaying, currentPositionMs, previousOffsetMs)
    }

    override fun cancelLyricsAutoSync() {
        autoSyncEngine.cancel()
    }

    override val autoMixVisualState get() = AutoMixVisualFeed.state

    override fun onAutoMixScrubIntent() = AutoMixVisualFeed.cancel()

    @Composable
    override fun autoMixIncomingReveal(
        eased: () -> Float,
        reducedMotion: () -> Boolean,
        generation: Long,
        blur: Boolean,
    ): Modifier = androidAutoMixIncomingReveal(eased, reducedMotion, generation, blur)

    override val supportsAutoMixCanvas: Boolean get() = true

    private val localOnlyModeFlow: StateFlow<Boolean> by lazy {
        AppSettings.appMode
            .map { it == AppMode.LOCAL_ONLY }
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.Eagerly, AppSettings.appMode.value == AppMode.LOCAL_ONLY)
    }

    private val hasLosslessSourceFlow: StateFlow<Boolean> by lazy {
        SourceRegistry.configs
            .map(SourceRegistry::hasLosslessSource)
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.Eagerly, SourceRegistry.hasLosslessSource())
    }

    override val settings: PlayerSettingsSource = object : PlayerSettingsSource {
        override val animatedCanvas get() = AppSettings.animatedCanvas
        override val audioQualityCellular get() = AppSettings.audioQualityCellular
        override val audioQualityWifi get() = AppSettings.audioQualityWifi
        override val canvasOverCellular get() = AppSettings.canvasOverCellular
        override val fullBleedArtwork get() = AppSettings.fullBleedArtwork
        override val nativeAspectArtwork get() = AppSettings.nativeAspectArtwork
        override val seekbarStyle get() = AppSettings.seekbarStyle
        override val seekIncrementSeconds get() = AppSettings.seekIncrementSeconds
        override val doubleTapArtworkToSeek get() = AppSettings.doubleTapArtworkToSeek
        override val showTotalDuration get() = AppSettings.showTotalDuration
        override val hideSongStatus get() = AppSettings.hideSongStatus
        override val hideLyricsPreview get() = AppSettings.hideLyricsPreview
        override val showQueueHistory get() = AppSettings.showQueueHistory
        override val hideVolumeBar get() = AppSettings.hideVolumeBar
        private val extensionHidesVolumeBar: StateFlow<Boolean> by lazy {
            ofShownExtension(::hideVolumeBarFor, AppSettings.extensionLayoutHideVolume) { entry, own, usual ->
                entry?.hidesVolumeBar(own, usual) ?: usual
            }
        }
        private val extensionTheme: StateFlow<PlayerTheme> by lazy {
            ofShownExtension(::playerThemeFor, AppSettings.extensionLayoutThemes) { entry, own, replaced ->
                entry?.playerTheme(own, replaced) ?: PlayerTheme.DEFAULT
            }
        }
        override fun hideVolumeBarFor(layout: NowPlayingLayout): StateFlow<Boolean> = when (layout) {
            NowPlayingLayout.DEFAULT -> AppSettings.hideVolumeBar
            NowPlayingLayout.VINYL -> AppSettings.hideVinylVolumeBar
            NowPlayingLayout.POSTER -> AppSettings.hidePosterVolumeBar
            NowPlayingLayout.TAPE_DECK -> AppSettings.hideTapeDeckVolumeBar
            NowPlayingLayout.SPEAKER -> AppSettings.hideSpeakerVolumeBar
            NowPlayingLayout.SPECTRUM -> AppSettings.hideSpectrumVolumeBar
            NowPlayingLayout.EXTENSION -> extensionHidesVolumeBar
        }
        override val hideStatusBar get() = AppSettings.hideStatusBarInPlayer
        override val lastPlayerScreen get() = AppSettings.lastPlayerScreen
        override val lyricsStyle get() = AppSettings.lyricsStyle
        override val vinylAppearance get() = AppSettings.vinylAppearance
        override val posterVisualizer get() = AppSettings.posterVisualizer
        override val posterInteractiveLyrics get() = AppSettings.posterInteractiveLyrics
        override val posterWordZoom get() = AppSettings.posterWordZoom
        override val posterAnimatedArtwork get() = AppSettings.posterAnimatedArtwork
        override val vinylLandscapeFullDisc get() = AppSettings.vinylLandscapeFullDisc
        override val tapeDeckAppearance get() = AppSettings.tapeDeckAppearance
        override val speakerAppearance get() = AppSettings.speakerAppearance
        override val spectrumAppearance get() = AppSettings.spectrumAppearance
        override val tapeDeckWholeReels get() = AppSettings.tapeDeckWholeReels
        override val tapeDeckReelsLevel get() = AppSettings.tapeDeckReelsLevel
        override val shownExtensionLayout get() = ShownPlayerLayout.entry
        override val extensionLayoutThemes get() = AppSettings.extensionLayoutThemes
        override val extensionLayoutHideVolume get() = AppSettings.extensionLayoutHideVolume
        override val playerTheme get() = AppSettings.playerTheme
        override fun playerThemeFor(layout: NowPlayingLayout): StateFlow<PlayerTheme> = when (layout) {
            NowPlayingLayout.DEFAULT -> AppSettings.playerTheme
            NowPlayingLayout.VINYL -> AppSettings.vinylPlayerTheme
            NowPlayingLayout.POSTER -> AppSettings.posterPlayerTheme
            NowPlayingLayout.TAPE_DECK -> AppSettings.tapeDeckPlayerTheme
            NowPlayingLayout.SPEAKER -> AppSettings.speakerPlayerTheme
            NowPlayingLayout.SPECTRUM -> AppSettings.spectrumPlayerTheme
            NowPlayingLayout.EXTENSION -> extensionTheme
        }
        override val lyricsBlur get() = AppSettings.lyricsBlur
        override val lyricsOffsetMs get() = AppSettings.lyricsOffsetMs
        override val perSongLyricsOffsets get() = AppSettings.perSongLyricsOffsets
        override val lyricsSourceOrder get() = AppSettings.lyricsSourceOrder
        override val meteredConnection get() = AppSettings.meteredConnection
        override val streamCeilingOverride get() = AppSettings.streamCeilingOverride
        override val hasLosslessSource get() = hasLosslessSourceFlow
        override val disableSpotifyCanvas get() = AppSettings.disableSpotifyCanvas
        override val prioritizeSpotifyCanvas get() = AppSettings.effectivePrioritizeSpotifyCanvas
        override val reduceAnimation get() = AppSettings.reduceAnimation
        override val reduceDynamicBlur get() = AppSettings.reduceDynamicBlur
        override val disableBlendEffects get() = AppSettings.disableBlendEffects
        override val showNerdStats get() = AppSettings.showNerdStats
        override val showBestPart get() = AppSettings.showBestPart
        override val showListenTogetherButton get() = AppSettings.showListenTogetherButton
        override val localOnlyMode get() = localOnlyModeFlow
        override val smartAnalysis get() = AppSettings.smartAnalysis
        override val automixDetail get() = AppSettings.automixDetail
        override val smartFadeEnabled get() = AppSettings.smartFadeEnabled
        override val autoMixArtwork get() = AppSettings.autoMixArtwork
        override val automixLiveBadge get() = AppSettings.automixLiveBadge
        override val smartMixInProgress get() = AppSettings.smartMixInProgress
        override val smartMixBlend get() = AppSettings.smartMixBlend
        override val smartMixView get() = AppSettings.smartMixView
        override val smartMixProgress get() = AppSettings.smartMixProgress
        override val smartMixStatus get() = AppSettings.smartMixStatus
        override val smartMixPreview get() = AppSettings.smartMixPreview
        override val smartTransitionWindow get() = AppSettings.smartTransitionWindow
        override val spotifyCanvasAutoHide get() = AppSettings.effectiveSpotifyCanvasAutoHide
        override val syncedLyrics get() = AppSettings.syncedLyrics
        override val autoTranslateLyrics get() = AppSettings.autoTranslateLyrics
        override val autoRomanizeLyrics get() = AppSettings.autoRomanizeLyrics
        override val swapTranslatedLyrics get() = AppSettings.swapTranslatedLyrics
        override val translationLanguage get() = AppSettings.translationLanguage
        override val versionAlignmentInProgress get() = AppSettings.versionAlignmentInProgress

        override fun setLastPlayerScreen(value: LastPlayerScreen) = AppSettings.setLastPlayerScreen(value)
        override fun setLyricsOffsetMs(value: Int) = AppSettings.setLyricsOffsetMs(value)
        override fun setLyricsOffsetFor(songId: String, value: Int) = AppSettings.setLyricsOffsetFor(songId, value)
        override fun setMixViewOpen(open: Boolean) {
            AppSettings.mixViewOpen.value = open
        }
    }

    override fun cachedCanvas(song: Song): CanvasArtwork? = CanvasRepository.cached(song)

    override suspend fun canvasFor(song: Song): CanvasArtwork? = CanvasRepository.canvasFor(song)

    override suspend fun bestPartMs(song: Song): Long? =
        com.music.bitchord.ui.replay.year.BestParts.startFor(app, song)
            .takeIf { it.source != com.music.bitchord.ui.replay.year.BestPartStart.Source.FALLBACK }
            ?.startMs

    @Composable
    override fun CanvasVideo(spec: CanvasVideoSpec, modifier: Modifier) = AndroidCanvasVideo(spec, modifier)

    override val musicVideoSupported: Boolean get() = true

    @Composable
    override fun MusicVideo(videoId: String, fit: Boolean, onRenderedChanged: (Boolean) -> Unit, modifier: Modifier) =
        AndroidMusicVideo(videoId, fit, onRenderedChanged, modifier)

    private val videoVisibilityVersion = androidx.compose.runtime.mutableIntStateOf(0)

    init {
        scope.launch {
            combine(
                AppSettings.preferMusicOnly,
                ListenTogether.state,
                MusicOnlyPlayback.keptVideoIds,
                MusicOnlyPlayback.hiddenVideoIds,
                MusicVideoEngine.noPictureIds,
            ) { _, _, _, _, _ -> Unit }.collect {
                main.post { videoVisibilityVersion.intValue += 1 }
            }
        }
        scope.launch(Dispatchers.Main.immediate) {
            AppSettings.appMode.collect { mode ->
                if (CastController.shouldDisconnectForLocalOnly(
                        mode = mode,
                        casting = CastController.state.value.casting,
                    )
                ) {
                    CastController.disconnect(resumeHere = true)
                }
            }
        }
    }

    override fun showsMusicVideoPicture(videoId: String): Boolean {
        // Reading the Compose Snapshot state subscribes callers like NowPlayingScreen
        // without adding any locals or state collectors to those composables.
        videoVisibilityVersion.intValue
        return MusicOnlyPlayback.showsPicture(videoId) && videoId !in MusicVideoEngine.noPictureIds.value
    }

    override val musicVideoAspect: StateFlow<Float> get() = MusicVideoEngine.aspect

    override val musicVideoQuality: StateFlow<MusicVideoQualityUi> get() = MusicVideoEngine.quality

    override fun setMusicVideoQuality(height: Int?) = MusicVideoEngine.setQuality(height)

    override val musicVideoSquareAspect: StateFlow<Boolean> get() = AppSettings.videoSquareAspect

    override fun setMusicVideoSquareAspect(square: Boolean) = AppSettings.setVideoSquareAspect(square)

    @Composable
    override fun rememberRemoteArtworkUrl(song: Song?): String? =
        com.music.bitchord.ui.components.rememberRemoteArtworkUrl(song)

    // Lazy, all three: the player is not the first thing the process does, and
    // none of these objects should be woken for a launch that never opens it.
    override val volume: SystemVolume by lazy { CastAwareVolume(MusicStreamVolume(app), scope) }

    @Composable
    override fun rememberAudioOutputs(): List<AudioOutputDevice> {
        val outputs = rememberAndroidAudioOutputs()
        val cast by CastController.state.collectAsStateWithLifecycle()
        val watch by WearBridge.watchOutput.collectAsStateWithLifecycle()
        val tv by tvCompanion.collectAsStateWithLifecycle()
        // While a receiver is the speaker no output of this phone is the one
        // playing, so none of them is lit; the Cast, watch, or TV row is.
        return if (cast.casting || watch.active || tv.connectedDevice != null) {
            outputs.map { it.copy(isActive = false) }
        } else {
            outputs
        }
    }

    @Composable
    override fun rememberOutputPicker(onOpen: () -> Unit): () -> Unit = rememberAndroidOutputPicker(onOpen)

    override fun selectAudioOutput(id: Int?) {
        // Picking an output of this phone is picking this phone: the receiver
        // is let go of, and the music carries on here if it was playing.
        if (CastController.state.value.casting) CastController.disconnect(resumeHere = true)
        if (com.music.bitchord.playback.companion.TvCompanionClient.isConnected()) switchTvToPhone()
        AudioRouting.select(id)
        WearBridge.leaveWatchOutput()
    }

    override val watchOutput: StateFlow<WatchOutputUi> by lazy {
        WearBridge.watchOutput
            .map { WatchOutputUi(available = it.available, name = it.name, active = it.active) }
            .stateIn(scope, SharingStarted.Eagerly, WatchOutputUi())
    }

    override fun refreshWatchOutput() = WearBridge.refreshWatchOutput(app)

    override fun selectWatchOutput() {
        // One speaker at a time: a receiver lets go first, quietly, and the
        // watch picks the queue up from where the phone's player is.
        if (CastController.state.value.casting) CastController.disconnect(resumeHere = false)
        if (com.music.bitchord.playback.companion.TvCompanionClient.isConnected()) {
            com.music.bitchord.playback.companion.TvCompanionClient.disconnect()
        }
        WearBridge.selectWatchOutput()
    }

    private val tvPromptDevice = MutableStateFlow<TvCompanionDeviceUi?>(null)

    override val tvCompanion: StateFlow<TvCompanionUi> by lazy {
        combine(
            com.music.bitchord.playback.companion.TvCompanionClient.devices,
            com.music.bitchord.playback.companion.TvCompanionClient.connectionState,
            com.music.bitchord.playback.companion.TvCompanionClient.discovering,
            com.music.bitchord.playback.companion.TvCompanionClient.volume,
            tvPromptDevice,
        ) { devices, conn, discovering, vol, prompt ->
            val connectedDev = (conn as? com.music.bitchord.data.companion.TvCompanionConnectionState.Connected)?.device
            val connectingId = (conn as? com.music.bitchord.data.companion.TvCompanionConnectionState.Connecting)?.target?.deviceId
            val disconnected = conn as? com.music.bitchord.data.companion.TvCompanionConnectionState.Disconnected
            val failed = conn as? com.music.bitchord.data.companion.TvCompanionConnectionState.Error
            val uiDevices = devices.map { d ->
                TvCompanionDeviceUi(
                    id = d.deviceId,
                    name = d.displayName,
                    isPlaying = d.isPlaying,
                    currentTitle = d.currentTitle,
                    currentArtist = d.currentArtist,
                    isConnected = connectedDev?.deviceId == d.deviceId,
                    isConnecting = connectingId == d.deviceId,
                )
            }
            val activeUi = connectedDev?.let { d ->
                uiDevices.firstOrNull { it.id == d.deviceId } ?: TvCompanionDeviceUi(
                    id = d.deviceId,
                    name = d.displayName,
                    isPlaying = d.isPlaying,
                    currentTitle = d.currentTitle,
                    currentArtist = d.currentArtist,
                    isConnected = true,
                )
            }
            TvCompanionUi(
                supported = true,
                discovering = discovering,
                connectedDevice = activeUi,
                devices = uiDevices,
                promptDevice = prompt,
                disconnectedMessage = disconnected?.reason ?: failed?.message,
                lastDeviceId = disconnected?.lastDevice?.deviceId ?: failed?.lastDevice?.deviceId,
                volume = vol,
            )
        }.stateIn(scope, SharingStarted.Eagerly, TvCompanionUi(supported = true))
    }

    override fun refreshTvDevices() {
        if (localOnlyModeFlow.value) return
        com.music.bitchord.playback.companion.TvCompanionClient.startDiscovery(app)
    }

    override fun stopTvDiscovery() {
        com.music.bitchord.playback.companion.TvCompanionClient.stopDiscovery()
    }

    override fun onTvDeviceTapped(id: String) {
        val device = com.music.bitchord.playback.companion.TvCompanionClient.devices.value
            .firstOrNull { it.deviceId == id } ?: return
        val currentConnected = com.music.bitchord.playback.companion.TvCompanionClient.activeDevice()
        if (currentConnected?.deviceId == id) return
        val localPlayer = com.music.bitchord.playback.companion.TvCompanionBridge.currentLocalPlayer()
        val phonePlaying = currentConnected == null && (
            localPlayer?.isPlaying == true ||
                CastController.state.value.casting ||
                WearBridge.watchOutput.value.active
            )
        val phoneHasQueue = (localPlayer?.mediaItemCount ?: 0) > 0
        when (
            com.music.bitchord.data.companion.TvTapPolicy.resolveTvTapAction(
                tvIsPlaying = device.isPlaying,
                phoneIsPlaying = phonePlaying,
                phoneHasQueue = phoneHasQueue,
            )
        ) {
            com.music.bitchord.data.companion.TvTapAction.CAST_FROM_PHONE -> castToTv(id)
            com.music.bitchord.data.companion.TvTapAction.CONNECT_REMOTE -> connectTv(id)
            com.music.bitchord.data.companion.TvTapAction.PROMPT_CHOOSE -> {
                tvPromptDevice.value = TvCompanionDeviceUi(
                    id = device.deviceId,
                    name = device.displayName,
                    isPlaying = device.isPlaying,
                    currentTitle = device.currentTitle,
                    currentArtist = device.currentArtist,
                )
            }
        }
    }

    override fun connectTv(id: String) {
        tvPromptDevice.value = null
        if (CastController.state.value.casting) CastController.disconnect(resumeHere = false)
        if (WearBridge.watchOutput.value.active) WearBridge.leaveWatchOutput()
        com.music.bitchord.playback.companion.TvCompanionClient.connect(id)
    }

    override fun castToTv(id: String) {
        tvPromptDevice.value = null
        val localPlayer = com.music.bitchord.playback.companion.TvCompanionBridge.currentLocalPlayer()
        if (localPlayer == null || localPlayer.mediaItemCount == 0) {
            connectTv(id)
            return
        }
        val items = ArrayList<Pair<com.music.bitchord.data.companion.QueueTrackItem, String?>>()
        for (i in 0 until localPlayer.mediaItemCount) {
            val item = localPlayer.getMediaItemAt(i)
            val meta = item.mediaMetadata
            val uriStr = item.localConfiguration?.uri?.toString()
                ?: item.requestMetadata.mediaUri?.toString()
            val vid = item.mediaId.substringBefore('#').takeIf { it.isNotBlank() }
                ?: item.requestMetadata.mediaUri?.lastPathSegment.orEmpty()
            items.add(
                com.music.bitchord.data.companion.QueueTrackItem(
                    videoId = vid,
                    title = meta.title?.toString().orEmpty(),
                    artist = meta.artist?.toString().orEmpty(),
                    album = meta.albumTitle?.toString(),
                    artworkUrl = com.music.bitchord.playback.ArtworkContentProvider.resolveOriginal(
                        meta.artworkUri,
                        meta.extras?.getString(com.music.bitchord.playback.EXTRA_ORIGINAL_ARTWORK_URI),
                    )?.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) },
                    durationMs = if (i == localPlayer.currentMediaItemIndex && localPlayer.duration > 0L) localPlayer.duration else 0L,
                    queueEntryId = item.mediaId.ifBlank { "${vid}_$i" },
                ) to uriStr,
            )
        }
        val activeIdx = localPlayer.currentMediaItemIndex.coerceAtLeast(0)
        val posMs = localPlayer.currentPosition.coerceAtLeast(0L)
        val wasCasting = CastController.state.value.casting
        val wasWatching = WearBridge.watchOutput.value.active
        val playIntent = wasCasting || wasWatching || localPlayer.playWhenReady || localPlayer.isPlaying
        val shuffle = localPlayer.shuffleModeEnabled
        val repeat = localPlayer.repeatMode
        scope.launch {
            val result = com.music.bitchord.playback.companion.TvCompanionClient.castQueueToTv(
                deviceId = id,
                items = items,
                activeIndex = activeIdx,
                positionMs = posMs,
                playWhenReady = playIntent,
                shuffleEnabled = shuffle,
                repeatMode = repeat,
                onAccepted = {
                    scope.launch(Dispatchers.Main) {
                        if (wasCasting && CastController.state.value.casting) {
                            CastController.disconnect(resumeHere = false)
                        }
                        if (wasWatching && WearBridge.watchOutput.value.active) {
                            WearBridge.leaveWatchOutput()
                        }
                        localPlayer.pause()
                    }
                },
            )
            result.onFailure { err ->
                showMessage(err.message ?: "Couldn't cast to TV.")
            }
        }
    }

    override fun dismissTvPrompt() {
        tvPromptDevice.value = null
    }

    override fun switchTvToPhone() {
        scope.launch {
            com.music.bitchord.playback.companion.TvCompanionClient.switchToThisPhone()
                .onFailure { showMessage(it.message ?: "Couldn't switch back to this phone.") }
        }
    }

    override fun disconnectTv() {
        com.music.bitchord.playback.companion.TvCompanionClient.disconnect()
    }

    override fun setTvVolume(fraction: Float) {
        com.music.bitchord.playback.companion.TvCompanionClient.setVolume(fraction)
    }

    override val outputFormat: StateFlow<OutputFormatUi> by lazy {
        combine(
            AudioOutputStatus.current,
            BitPerfectOutput.status,
            NerdStats.current.map { it.isDsd() }.distinctUntilChanged(),
            CastController.state.map { it.casting }.distinctUntilChanged(),
            combine(
                WearBridge.watchOutput.map { it.active }.distinctUntilChanged(),
                com.music.bitchord.playback.companion.TvCompanionClient.connectionState
                    .map { it is com.music.bitchord.data.companion.TvCompanionConnectionState.Connected }
                    .distinctUntilChanged(),
            ) { watch, tv -> watch || tv },
        ) { status, bitPerfect, dsd, casting, remote ->
            status.toOutputFormat(bitPerfect, dsd, playingElsewhere = casting || remote)
        }.stateIn(
            scope,
            SharingStarted.Eagerly,
            AudioOutputStatus.current.value.toOutputFormat(
                BitPerfectOutput.status.value,
                dsd = NerdStats.current.value.isDsd(),
                playingElsewhere = CastController.state.value.casting ||
                    WearBridge.watchOutput.value.active ||
                    com.music.bitchord.playback.companion.TvCompanionClient.isConnected(),
            ),
        )
    }

    override val party: StateFlow<PartyUi> by lazy {
        combine(ListenTogether.state, localOnlyModeFlow) { state, localOnly ->
            if (localOnly) PartyUi() else state.toPartyUi()
        }.stateIn(
            scope,
            SharingStarted.Eagerly,
            if (localOnlyModeFlow.value) PartyUi() else ListenTogether.state.value.toPartyUi(),
        )
    }

    override suspend fun translateLyrics(
        trackId: String,
        lines: List<LyricLine>,
        targetLanguageTag: String,
    ): LyricsTranslationResult =
        when (val result = LyricsTranslation.translate(trackId, lines, targetLanguageTag)) {
            is LyricsTranslation.Result.Translated -> LyricsTranslationResult.Translated(result.lines)
            is LyricsTranslation.Result.SameLanguage -> LyricsTranslationResult.SameLanguage(result.language)
            LyricsTranslation.Result.Unavailable -> LyricsTranslationResult.Unavailable
        }

    override suspend fun romanizeLyrics(
        trackId: String,
        lines: List<LyricLine>,
        targetLanguageTag: String,
    ): LyricsRomanizationResult =
        when (val result = LyricsTranslation.romanize(trackId, lines, targetLanguageTag)) {
            is LyricsTranslation.RomanizationResult.Romanized -> LyricsRomanizationResult.Romanized(result.lines)
            LyricsTranslation.RomanizationResult.AlreadyRomanized -> LyricsRomanizationResult.AlreadyRomanized
            LyricsTranslation.RomanizationResult.Unavailable -> LyricsRomanizationResult.Unavailable
        }

    override fun showMessage(message: String) {
        main.post { Toast.makeText(app, message, Toast.LENGTH_SHORT).show() }
    }

    @Composable
    override fun SpatialAudioControl() {
        val spatial by AppSettings.spatialAudio.collectAsStateWithLifecycle()
        val bypassed by BitPerfectOutput.ready.collectAsStateWithLifecycle()
        val format by NerdStats.current.collectAsStateWithLifecycle()
        val isActive = spatial && !bypassed
        AudioOutputOptionRow(
            icon = SfIcons.SurroundSound,
            title = stringResource(R.string.spatial_audio),
            subtitle = stringResource(
                when {
                    format?.isDolbyAtmos == true -> R.string.spatial_audio_atmos_subtitle
                    isActive -> R.string.spatial_audio_on_subtitle
                    else -> R.string.spatial_audio_subtitle
                },
            ),
            enabled = !bypassed,
            active = isActive,
            showChevronWhenNoTrailing = false,
            onClick = { AppSettings.setSpatialAudio(!spatial) },
            trailing = if (isActive) {
                {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            } else null,
        )
    }

    override val castState: StateFlow<CastUi> by lazy {
        CastController.ensureStarted(app)
        CastController.state
            .map { CastUi(supported = it.supported, connectedName = it.connectedName, connecting = it.connecting) }
            .stateIn(scope, SharingStarted.Eagerly, CastUi())
    }

    @Composable
    override fun CastDialog(hazeState: HazeState, onDismiss: () -> Unit) =
        com.music.bitchord.ui.components.dialogs.CastDialog(hazeState = hazeState, onDismiss = onDismiss)

    @Composable
    override fun AudioPipelineDialog(hazeState: HazeState, isPlaying: Boolean, onDismiss: () -> Unit) =
        com.music.bitchord.ui.components.dialogs.AudioPipelineDialog(
            hazeState = hazeState,
            onDismiss = onDismiss,
            isPlaying = isPlaying,
        )

    // The ⋯ menu's own material: a still of the player, blurred under each
    // panel exactly as [menuBackdropFrost] blurs it under the menu. Below
    // Android 12 there is no RenderEffect to blur it with.
    @Composable
    override fun rememberPlayerFrost(): PlayerFrost? {
        if (!isGlassSupported()) return null
        val backdrop = rememberSnapshotBackdrop()
        return remember(backdrop) { BackdropPlayerFrost(backdrop) }
    }

    // The phone is the platform that can turn picked lyrics into a picture: a
    // bitmap, a canvas, the gallery and the chooser are all Android's here. The
    // desktop has no answer to it, so it never sees the pick mode at all.
    override val lyricsShareAvailable: Boolean get() = true

    @Composable
    override fun LyricsShareSheet(
        hazeState: HazeState,
        request: LyricsShareRequest,
        onDismiss: () -> Unit,
    ) = AndroidLyricsShareSheet(hazeState = hazeState, request = request, onDismiss = onDismiss)
}

/**
 * The output's format line, and whether the track is reaching the DAC
 * bit-perfect. On the exclusive output the format is the one written to
 * the DAC, not the ordinary AudioTrack's, which is idle meanwhile.
 */
private fun AudioOutputStatus.Snapshot.toOutputFormat(
    bitPerfect: BitPerfectOutput.Status,
    dsd: Boolean,
    playingElsewhere: Boolean,
): OutputFormatUi {
    val dsdMode = bitPerfect.verification?.dsdMode
        ?.takeIf { bitPerfect.active && it != com.music.bitchord.playback.audio.bitperfect.DsdTransportMode.NONE }
    val format = if (dsdMode != null) {
        val dsdBitRate = bitPerfect.verification?.dsdBitRate ?: bitPerfect.sourceRateHz
        val dsdShort = com.music.bitchord.playback.audio.bitperfect.usb.UsbdacTelemetry.dsdRateShortLabel(dsdBitRate)
        val prefix = when (dsdMode) {
            com.music.bitchord.playback.audio.bitperfect.DsdTransportMode.NATIVE_DSD -> "Native $dsdShort"
            com.music.bitchord.playback.audio.bitperfect.DsdTransportMode.DOP -> "DoP $dsdShort"
            com.music.bitchord.playback.audio.bitperfect.DsdTransportMode.NONE -> dsdShort
        }
        val mhz = NerdStats.megahertzLabel(dsdBitRate)
        if (mhz != null) "$prefix · $mhz" else prefix
    } else {
        val encoding = when {
            bitPerfect.active && bitPerfect.wireIsFloat -> "32-bit Float"
            bitPerfect.active -> "${bitPerfect.outputBits}-bit PCM"
            else -> AudioOutputStatus.encodingLabel(this)
        }
        val rate = (if (bitPerfect.active) bitPerfect.sampleRateHz else actualSampleRateHz)?.takeIf { it > 0 }
        if (rate == null) {
            encoding
        } else {
            "$encoding · ${"%.1f".format(Locale.ROOT, rate / 1000f).removeSuffix(".0")} kHz"
        }
    }
    val dacLimited = bitPerfect.active && bitPerfect.dacLimited && dsdMode == null
    return outputPathUi(routeKind, deviceName, bitPerfect, dsd, playingElsewhere)
        .copy(summary = if (dacLimited) "$format · DAC max" else format)
}

private fun NerdStats.Snapshot?.isDsd(): Boolean = this?.mimeType?.startsWith("audio/dsd") == true

private fun ListenTogether.State.toPartyUi() = PartyUi(
    inParty = inParty,
    controlsLocked = controlsLocked,
    members = members,
    you = you,
    code = code,
)

/**
 * The volume bar's level: the receiver's while the music is on one, the DAC's
 * own while direct USB output drives it, the music stream's otherwise. The two are different numbers on different devices, and
 * the bar must never show one while moving the other.
 */
private class CastAwareVolume(
    private val system: SystemVolume,
    scope: CoroutineScope,
) : SystemVolume {
    init {
        // The output moved, or a volume in force changed: Android's is read again.
        VolumeFollowsRoute(
            scope,
            combine(
                AudioOutputStatus.current,
                BitPerfectOutput.status,
                AudioRouting.selectedId,
                AudioRouting.newest,
                BitPerfectOutput.volumeEvents,
            ) { _, _, _, _, _ -> },
            system::refresh,
        )
    }

    override val level: StateFlow<Float> = combine(
        system.level,
        CastController.volume,
        CastController.state.map { it.casting },
        WearBridge.watchOutput,
        combine(
            DacVolume.level,
            com.music.bitchord.playback.companion.TvCompanionClient.volume,
            com.music.bitchord.playback.companion.TvCompanionClient.connectionState
                .map { it is com.music.bitchord.data.companion.TvCompanionConnectionState.Connected }
                .distinctUntilChanged(),
            AppSettings.tvCompanionVolumeControl,
        ) { dac, tvVol, tvConnected, tvVolControl ->
            Triple(dac, tvVol, tvConnected && tvVolControl)
        },
    ) { phone, receiver, casting, watch, (dac, tvVol, tvControlsVol) ->
        when {
            casting -> receiver
            tvControlsVol -> tvVol
            watch.active -> watch.volume
            // Direct USB / Android 14+ bit-perfect mixer: ReChord owns the volume.
            dac != null -> dac
            else -> phone
        }
    }
        .stateIn(scope, SharingStarted.Eagerly, system.level.value)

    override fun set(level: Float) {
        when {
            CastController.state.value.casting -> CastController.setVolume(level)
            com.music.bitchord.playback.companion.TvCompanionClient.isConnected() &&
                AppSettings.tvCompanionVolumeControl.value ->
                com.music.bitchord.playback.companion.TvCompanionClient.setVolume(level)
            WearBridge.watchOutput.value.active -> WearBridge.setWatchVolume(level)
            DacVolume.level.value != null -> DacVolume.set(level)
            else -> system.set(level)
        }
    }

    override fun refresh() = system.refresh()
}

/** Normalizes `STREAM_MUSIC` volume to `0f..1f`, returning `0f` when the stream is muted. */
internal fun resolveMusicStreamLevel(
    volume: Int,
    maxVolume: Int,
    isMuted: Boolean,
): Float {
    if (isMuted) return 0f
    val max = maxVolume.coerceAtLeast(1)
    return (volume.toFloat() / max).coerceIn(0f, 1f)
}

/**
 * Resolves the integer `STREAM_MUSIC` index to write for a slider drag [level], or `null`
 * when the step has not changed (preventing 60-120 Hz redundant Bluetooth AVRCP writes while
 * still allowing a write to unmute a muted stream).
 */
internal fun resolveMusicStreamWriteIndex(
    level: Float,
    maxVolume: Int,
    currentVolume: Int,
    isMuted: Boolean,
): Int? {
    val max = maxVolume.coerceAtLeast(1)
    val clamped = if (level.isFinite()) level.coerceIn(0f, 1f) else 0f
    val wanted = (clamped * max).roundToInt().coerceIn(0, max)
    if (wanted == currentVolume && !(isMuted && wanted > 0)) return null
    return wanted
}

/**
 * The music stream's volume. Hardware keys, Bluetooth AVRCP/LE Audio volume
 * updates, mute changes, and route swaps all move it behind the app's back, so
 * Settings, audio broadcasts, and [android.media.AudioDeviceCallback] are
 * watched together.
 */
private class MusicStreamVolume(private val context: Context) : SystemVolume {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val settleToken = Any()
    private val _level = MutableStateFlow(read())
    override val level: StateFlow<Float> = _level.asStateFlow()

    init {
        context.contentResolver.registerContentObserver(
            Settings.System.CONTENT_URI,
            true,
            object : ContentObserver(mainHandler) {
                override fun onChange(selfChange: Boolean) = refresh()
            },
        )
        // System volume, mute, Android 14+ volume-group (LE Audio), and Bluetooth
        // route/active-device notices. Route changes schedule settled re-reads because
        // Android swaps the per-device Bluetooth index a beat after announcing the route.
        val filter = android.content.IntentFilter().apply {
            addAction(VOLUME_CHANGED_ACTION)
            addAction(STREAM_DEVICES_CHANGED_ACTION)
            addAction(STREAM_MUTE_CHANGED_ACTION)
            addAction(VOLUME_GROUP_CHANGED_ACTION)
            addAction(BT_A2DP_ACTIVE_DEVICE_CHANGED_ACTION)
        }
        androidx.core.content.ContextCompat.registerReceiver(
            context,
            object : android.content.BroadcastReceiver() {
                override fun onReceive(context: Context, intent: android.content.Intent) {
                    when (intent.action) {
                        VOLUME_CHANGED_ACTION, STREAM_MUTE_CHANGED_ACTION -> {
                            val stream = intent.getIntExtra(EXTRA_STREAM_TYPE, -1)
                            if (stream == AudioManager.STREAM_MUSIC || stream == -1) refresh()
                        }
                        STREAM_DEVICES_CHANGED_ACTION -> {
                            val stream = intent.getIntExtra(EXTRA_STREAM_TYPE, -1)
                            if (stream == AudioManager.STREAM_MUSIC || stream == -1) scheduleSettleRefresh()
                        }
                        VOLUME_GROUP_CHANGED_ACTION -> refresh()
                        BT_A2DP_ACTIVE_DEVICE_CHANGED_ACTION -> scheduleSettleRefresh()
                    }
                }
            },
            filter,
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
        )
        manager?.registerAudioDeviceCallback(
            object : android.media.AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out android.media.AudioDeviceInfo>?) {
                    scheduleSettleRefresh()
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out android.media.AudioDeviceInfo>?) {
                    scheduleSettleRefresh()
                }
            },
            mainHandler,
        )
    }

    private fun scheduleSettleRefresh() {
        mainHandler.removeCallbacksAndMessages(settleToken)
        VolumeFollowsRoute.READS_AT_MS.forEach { delayMs ->
            if (delayMs == 0L) {
                refresh()
            } else {
                mainHandler.postAtTime(
                    { refresh() },
                    settleToken,
                    android.os.SystemClock.uptimeMillis() + delayMs,
                )
            }
        }
    }

    private companion object {
        const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
        const val STREAM_DEVICES_CHANGED_ACTION = "android.media.STREAM_DEVICES_CHANGED_ACTION"
        const val STREAM_MUTE_CHANGED_ACTION = "android.media.STREAM_MUTE_CHANGED_ACTION"
        const val VOLUME_GROUP_CHANGED_ACTION = "android.media.VOLUME_GROUP_CHANGED_ACTION"
        const val BT_A2DP_ACTIVE_DEVICE_CHANGED_ACTION =
            "android.bluetooth.a2dp.profile.action.ACTIVE_DEVICE_CHANGED"
        const val EXTRA_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
    }

    private fun max(): Int = manager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15

    private fun isMuted(): Boolean =
        runCatching { manager?.isStreamMute(AudioManager.STREAM_MUSIC) == true }.getOrDefault(false)

    private fun read(): Float {
        val audio = manager ?: return 0f
        return resolveMusicStreamLevel(
            volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC),
            maxVolume = max(),
            isMuted = isMuted(),
        )
    }

    override fun set(level: Float) {
        val audio = manager ?: return
        val maxVolume = max()
        val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val wanted = resolveMusicStreamWriteIndex(
            level = level,
            maxVolume = maxVolume,
            currentVolume = current,
            isMuted = isMuted(),
        ) ?: return
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, wanted, 0)
        _level.value = read()
    }

    override fun refresh() {
        _level.value = read()
    }
}

private class BackdropPlayerFrost(private val backdrop: SnapshotBackdrop) : PlayerFrost {
    @Composable
    override fun Modifier.frostSource(): Modifier = snapshotBackdropSource(backdrop)

    override fun capture() = backdrop.capture()

    override fun release() = backdrop.release()

    override fun Modifier.frostPanel(shape: Shape, fill: Color): Modifier = menuBackdropFrost(backdrop, shape, fill)
}

/**
 * A setting of the extension's layout the player has now, from what [own] has for it and what [builtIn] is for the
 * layout it is in place of, or else for Default.
 */
@OptIn(ExperimentalCoroutinesApi::class)
private fun <T> ofShownExtension(
    builtIn: (NowPlayingLayout) -> StateFlow<T>,
    own: StateFlow<Map<String, T>>,
    resolve: (ExtensionLayouts.Entry?, Map<String, T>, T) -> T,
): StateFlow<T> {
    fun under(entry: ExtensionLayouts.Entry?) = builtIn(entry?.replaces ?: NowPlayingLayout.DEFAULT)
    val shown = ShownPlayerLayout.entry
    return shown.flatMapLatest { entry -> combine(own, under(entry)) { set, usual -> resolve(entry, set, usual) } }
        .stateIn(
            CoroutineScope(SupervisorJob() + Dispatchers.Default),
            SharingStarted.Eagerly,
            shown.value.let { resolve(it, own.value, under(it).value) },
        )
}
