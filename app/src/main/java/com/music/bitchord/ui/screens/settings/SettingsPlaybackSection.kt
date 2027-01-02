package com.music.bitchord.ui.screens.settings

import com.music.bitchord.data.settings.AutomixStylePreset
import com.music.bitchord.ui.icons.SfIcons
import com.music.bitchord.wear.WatchInstaller
import android.content.Context
import androidx.annotation.StringRes
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.ScrollState
import androidx.compose.material.icons.Icons
import com.music.bitchord.ui.icons.rounded.LightMode
import com.music.bitchord.data.settings.KeepScreenOnMode
import com.music.bitchord.ui.icons.automirrored.rounded.Notes
import com.music.bitchord.ui.icons.automirrored.rounded.VolumeOff
import com.music.bitchord.ui.icons.rounded.Animation
import com.music.bitchord.ui.icons.rounded.Apps
import com.music.bitchord.ui.icons.rounded.BarChart
import com.music.bitchord.ui.icons.rounded.AutoAwesome
import com.music.bitchord.ui.icons.rounded.BlurOff
import com.music.bitchord.ui.icons.rounded.BlurOn
import com.music.bitchord.ui.icons.rounded.Brightness4
import com.music.bitchord.ui.icons.rounded.Cached
import androidx.compose.material.icons.rounded.Check
import com.music.bitchord.ui.icons.rounded.ChevronRight
import com.music.bitchord.ui.icons.rounded.DeleteSweep
import com.music.bitchord.ui.icons.rounded.Download
import com.music.bitchord.ui.icons.rounded.FileDownload
import com.music.bitchord.ui.icons.rounded.FileUpload
import com.music.bitchord.ui.icons.rounded.FilterAlt
import com.music.bitchord.ui.icons.rounded.Folder
import com.music.bitchord.ui.icons.rounded.Fullscreen
import com.music.bitchord.ui.icons.rounded.Gradient
import com.music.bitchord.ui.icons.rounded.GraphicEq
import com.music.bitchord.ui.icons.rounded.Groups
import com.music.bitchord.ui.icons.rounded.History
import com.music.bitchord.ui.icons.rounded.Language
import com.music.bitchord.ui.icons.rounded.Translate
import com.music.bitchord.ui.icons.rounded.VisibilityOff
import com.music.bitchord.ui.icons.rounded.LibraryMusic
import com.music.bitchord.ui.icons.rounded.LocalOffer
import com.music.bitchord.ui.icons.rounded.MusicOff
import com.music.bitchord.ui.icons.rounded.MotionPhotosOff
import com.music.bitchord.ui.icons.rounded.Extension
import com.music.bitchord.ui.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Person
import com.music.bitchord.ui.icons.rounded.PlaylistPlay
import com.music.bitchord.ui.icons.rounded.SignalCellularAlt
import com.music.bitchord.ui.icons.rounded.Speed
import com.music.bitchord.ui.icons.rounded.Storage
import com.music.bitchord.ui.icons.rounded.SurroundSound
import com.music.bitchord.ui.icons.rounded.Tune
import com.music.bitchord.ui.icons.rounded.Usb
import com.music.bitchord.ui.icons.rounded.VolumeOff
import com.music.bitchord.ui.icons.rounded.WebAssetOff
import com.music.bitchord.ui.icons.rounded.VolumeUp
import com.music.bitchord.ui.icons.rounded.Waves
import com.music.bitchord.ui.icons.rounded.Wifi
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import com.music.bitchord.data.lyrics.translationLanguageName
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import com.music.bitchord.ui.components.chrome.IosSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.music.bitchord.data.model.HomeSections
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import kotlin.math.abs
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import com.music.bitchord.ui.components.PillSegmentedControl
import com.music.bitchord.ui.components.chrome.isGlassSupported
import com.music.bitchord.ui.components.glass.GlassSurfaceRole
import com.music.bitchord.ui.components.glass.rememberGlassSurfaceSpec
import com.music.bitchord.ui.components.languageDisplayNameRes
import com.music.bitchord.ui.components.MessageState
import com.music.bitchord.ui.components.SearchField
import com.music.bitchord.ui.components.thumbnailBorder
import com.music.bitchord.ui.performance.resolvePerformanceRefreshRate
import com.music.bitchord.ui.performance.supportedPerformanceRefreshRates
import com.music.bitchord.data.model.Account
import com.music.bitchord.data.local.LocalMediaRepository
import com.music.bitchord.data.NerdStats
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.MAX_SEEK_INCREMENT_SECONDS
import com.music.bitchord.data.settings.MIN_SEEK_INCREMENT_SECONDS
import com.music.bitchord.data.settings.setDoubleTapArtworkToSeek
import com.music.bitchord.data.settings.setSeekIncrementSeconds
import com.music.bitchord.data.settings.OutputPcmMode
import com.music.bitchord.data.settings.BitPerfectMode
import com.music.bitchord.data.settings.BuiltInDacMode
import com.music.bitchord.data.settings.UsbBufferProfile
import com.music.bitchord.data.settings.UsbCompatibilityMode
import com.music.bitchord.data.settings.UsbDsdMode
import com.music.bitchord.data.settings.WiredHiResDriver
import com.music.bitchord.playback.output.AudioOutputStatus
import com.music.bitchord.playback.output.AudioRouting
import com.music.bitchord.playback.audio.AudioFidelity
import com.music.bitchord.playback.audio.bitperfect.BitPerfectDriver
import com.music.bitchord.playback.audio.bitperfect.BitPerfectOutput
import com.music.bitchord.playback.audio.bitperfect.DacMemory
import com.music.bitchord.playback.audio.bitperfect.DirectUsbBlockReason
import com.music.bitchord.playback.audio.bitperfect.DsdTransportMode
import com.music.bitchord.playback.audio.bitperfect.usb.UsbDirectDevices
import com.music.bitchord.playback.audio.bitperfect.usb.UsbdacDirectTransport
import com.music.bitchord.playback.audio.bitperfect.usb.UsbdacTelemetry
import com.music.bitchord.ui.components.dialogs.BLUE_PATH_LABELS
import com.music.bitchord.ui.components.dialogs.directUsbBlockReasonText
import com.music.bitchord.ui.components.dialogs.rememberLiveAudioFidelity
import com.music.bitchord.data.settings.AutomixPerformanceMode
import com.music.bitchord.R
import com.music.bitchord.data.sources.DeviceCodecs
import com.music.bitchord.data.settings.AudioQuality
import com.music.bitchord.data.settings.DownloadQuality
import com.music.bitchord.data.settings.ThemeMode
import com.music.bitchord.data.settings.AppFont
import com.music.bitchord.data.settings.LyricsStyle
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.data.stats.Backup
import com.music.bitchord.playback.cache.AudioCache
import com.music.bitchord.ui.player.lyrics.LyricsStyleSample
import com.music.bitchord.ui.player.NowPlayingLayoutPicker
import com.music.bitchord.ui.player.lyricsStyleLabel
import com.music.bitchord.ui.player.nowPlayingLayoutLabel
import com.music.bitchord.ui.player.VinylAppearanceEditor
import com.music.bitchord.ui.player.fullBleedArtworkAvailable
import com.music.bitchord.data.AppDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import java.util.Locale
import com.music.bitchord.ui.screens.local.label
import com.music.bitchord.ui.screens.local.localizedLabel
import com.music.bitchord.ui.screens.localizedLabel

private class PlaybackSectionPrefs(
    val crossfade: Int,
    val playbackFadeMs: Int,
    val smartFade: Boolean,
    val automixStyle: AutomixStylePreset,
    val skipSilence: Boolean,
    val sleepTimerFadeOut: Boolean,
    val dolbyAtmos: Boolean,
    val spatialAudio: Boolean,
    val nerdStats: Boolean,
    val reduceAnimation: Boolean,
    val bitPerfectMode: BitPerfectMode,
    val wiredHiResDriver: com.music.bitchord.data.settings.WiredHiResDriver,
    val builtInDacMode: com.music.bitchord.data.settings.BuiltInDacMode,
    val bitPerfectStatusState: androidx.compose.runtime.State<BitPerfectOutput.Status>,
    val bitPerfectReady: Boolean,
    val softwareVolumeEnabled: Boolean,
    val loudnessNormalization: Boolean,
    val loudnessOffOnSpeaker: Boolean,
    val playResetsShuffle: Boolean,
    val continueNextAlbum: Boolean,
    val stopOnTaskRemoved: Boolean,
    val playAlongsideOtherApps: Boolean,
    val seekIncrementSeconds: Int,
    val doubleTapArtworkToSeek: Boolean,
    val outputStatusState: androidx.compose.runtime.State<AudioOutputStatus.Snapshot>,
) {
    val bitPerfectStatus by bitPerfectStatusState
    val outputStatus by outputStatusState
}

@Composable
private fun rememberPlaybackSectionPrefs(): PlaybackSectionPrefs {
    val crossfade by AppSettings.crossfadeSeconds.collectAsStateWithLifecycle()
    val playbackFadeMs by AppSettings.playbackFadeMs.collectAsStateWithLifecycle()
    val smartFade by AppSettings.smartFadeEnabled.collectAsStateWithLifecycle()
    val automixStyle by AppSettings.automixStylePreset.collectAsStateWithLifecycle()
    val skipSilence by AppSettings.skipSilence.collectAsStateWithLifecycle()
    val sleepTimerFadeOut by AppSettings.sleepTimerFadeOut.collectAsStateWithLifecycle()
    val dolbyAtmos by AppSettings.dolbyAtmos.collectAsStateWithLifecycle()
    val spatialAudio by AppSettings.spatialAudio.collectAsStateWithLifecycle()
    val nerdStats by AppSettings.showNerdStats.collectAsStateWithLifecycle()
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val bitPerfectMode by AppSettings.bitPerfectMode.collectAsStateWithLifecycle()
    val wiredHiResDriver by AppSettings.wiredHiResDriver.collectAsStateWithLifecycle()
    val builtInDacMode by AppSettings.builtInDacMode.collectAsStateWithLifecycle()
    val bitPerfectStatusState = BitPerfectOutput.status.collectAsStateWithLifecycle()
    val bitPerfectReady by BitPerfectOutput.ready.collectAsStateWithLifecycle()
    val softwareVolumeEnabled by AppSettings.usbSoftwareVolume.collectAsStateWithLifecycle()
    val loudnessNormalization by AppSettings.loudnessNormalization.collectAsStateWithLifecycle()
    val loudnessOffOnSpeaker by AppSettings.loudnessOffOnSpeaker.collectAsStateWithLifecycle()
    val playResetsShuffle by AppSettings.playResetsShuffle.collectAsStateWithLifecycle()
    val continueNextAlbum by AppSettings.continueNextAlbum.collectAsStateWithLifecycle()
    val stopOnTaskRemoved by AppSettings.stopOnTaskRemoved.collectAsStateWithLifecycle()
    val playAlongsideOtherApps by AppSettings.playAlongsideOtherApps.collectAsStateWithLifecycle()
    val seekIncrementSeconds by AppSettings.seekIncrementSeconds.collectAsStateWithLifecycle()
    val doubleTapArtworkToSeek by AppSettings.doubleTapArtworkToSeek.collectAsStateWithLifecycle()
    val outputStatusState = AudioOutputStatus.current.collectAsStateWithLifecycle()
    return PlaybackSectionPrefs(
        crossfade = crossfade,
        playbackFadeMs = playbackFadeMs,
        smartFade = smartFade,
        automixStyle = automixStyle,
        skipSilence = skipSilence,
        sleepTimerFadeOut = sleepTimerFadeOut,
        dolbyAtmos = dolbyAtmos,
        spatialAudio = spatialAudio,
        nerdStats = nerdStats,
        reduceAnimation = reduceAnimation,
        bitPerfectMode = bitPerfectMode,
        wiredHiResDriver = wiredHiResDriver,
        builtInDacMode = builtInDacMode,
        bitPerfectStatusState = bitPerfectStatusState,
        bitPerfectReady = bitPerfectReady,
        softwareVolumeEnabled = softwareVolumeEnabled,
        loudnessNormalization = loudnessNormalization,
        loudnessOffOnSpeaker = loudnessOffOnSpeaker,
        playResetsShuffle = playResetsShuffle,
        continueNextAlbum = continueNextAlbum,
        stopOnTaskRemoved = stopOnTaskRemoved,
        playAlongsideOtherApps = playAlongsideOtherApps,
        seekIncrementSeconds = seekIncrementSeconds,
        doubleTapArtworkToSeek = doubleTapArtworkToSeek,
        outputStatusState = outputStatusState,
    )
}

@Composable
internal fun PinnedAudioFidelityScaffold(
    title: String,
    scrollState: ScrollState,
    contentPadding: PaddingValues,
    reduceAnimation: Boolean,
    onOpenAudioPipeline: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.(pinned: Boolean) -> Unit,
) {
    val layoutDirection = LocalLayoutDirection.current
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // Pin on portrait phones and tablets (>= 460dp tall). On short landscape / DAP / Car
        // screens (< 460dp), let the whole page scroll cleanly so floating top/bottom bars
        // never squeeze the settings viewport.
        val pinFidelity = maxHeight >= 460.dp
        if (pinFidelity) {
            val startPad = contentPadding.calculateStartPadding(layoutDirection)
            val endPad = contentPadding.calculateEndPadding(layoutDirection)
            val isScrolled by remember(scrollState) { derivedStateOf { scrollState.value > 0 } }
            val dividerAlpha by animateFloatAsState(
                targetValue = if (isScrolled) 1f else 0f,
                animationSpec = tween(durationMillis = if (reduceAnimation) 0 else 160),
                label = "pinnedFidelityDividerAlpha",
            )
            val stickySpec = rememberGlassSurfaceSpec(role = GlassSurfaceRole.BANNER)
            val stickyBorderColor = stickySpec.borderColor.takeIf { it.alpha > 0.001f }
                ?: MaterialTheme.colorScheme.outline
            Column(Modifier.fillMaxSize()) {
                // Stacked above the scrolling Column (not overlaid), so keeping this pinned header
                // transparent lets AppAmbientBackdrop flow seamlessly top-to-bottom while the
                // fading divider separates it once the list scrolls.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            top = contentPadding.calculateTopPadding() + 4.dp,
                            start = startPad,
                            end = endPad,
                        ),
                ) {
                    Text(
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(
                            start = GROUP_INSET + 4.dp,
                            end = GROUP_INSET,
                            bottom = 10.dp,
                        ),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = GROUP_INSET)
                            .settingsCardSurface(GroupShape),
                    ) {
                        LiveAudioFidelitySettingsCard(
                            reduceAnimation = reduceAnimation,
                            onOpenPipeline = onOpenAudioPipeline,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = stickyBorderColor,
                        modifier = Modifier.graphicsLayer { alpha = dividerAlpha },
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(
                            start = startPad,
                            end = endPad,
                            bottom = contentPadding.calculateBottomPadding(),
                        ),
                ) {
                    content(true)
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(contentPadding),
            ) {
                content(false)
            }
        }
    }
}

@Composable
internal fun BitPerfectOutputRow(
    blockReason: DirectUsbBlockReason?,
) {
    val bitPerfectMode by AppSettings.bitPerfectMode.collectAsStateWithLifecycle()
    val bitPerfectStatus by BitPerfectOutput.status.collectAsStateWithLifecycle()
    val outputStatus by AudioOutputStatus.current.collectAsStateWithLifecycle()
    val softwareVolume by com.music.bitchord.playback.audio.bitperfect.DacVolume.softwareLevel.collectAsStateWithLifecycle()
    run {
        val bitPerfectEnabled = bitPerfectMode != BitPerfectMode.OFF
        SettingsRow(
            icon = SfIcons.Usb,
            title = stringResource(R.string.bit_perfect_output),
            subtitle = when {
                !bitPerfectEnabled -> stringResource(R.string.bit_perfect_off_summary)
                blockReason != null -> directUsbBlockReasonText(blockReason)
                softwareVolume != null && bitPerfectStatus.driver == BitPerfectDriver.USB_DIRECT.label ->
                    stringResource(R.string.usb_volume_software_inexact)
                bitPerfectStatus.dacOutputVerified || bitPerfectStatus.exclusiveOutputVerified ||
                    bitPerfectStatus.androidMixerOutputVerified ->
                    bitPerfectSubtitle(bitPerfectMode, bitPerfectStatus)
                bitPerfectStatus.fallbackReason != null ->
                    bitPerfectSubtitle(bitPerfectMode, bitPerfectStatus)
                outputStatus.deviceName.isNotBlank() ->
                    "${stringResource(R.string.bit_perfect_standard_output)} · ${outputStatus.deviceName}"
                else -> bitPerfectSubtitle(bitPerfectMode, bitPerfectStatus)
            },
            trailing = {
                IosSwitch(
                    checked = bitPerfectEnabled,
                    onCheckedChange = AppSettings::setBitPerfectEnabled,
                )
            },
            onClick = { AppSettings.setBitPerfectEnabled(!bitPerfectEnabled) },
        )
    }
}

@Composable
internal fun SettingsPlaybackSection(
    search: SettingsSearch,
    searching: Boolean,
    pinFidelityHeader: Boolean,
    onOpenChoice: (SettingsChoiceKind) -> Unit,
    onEqualizer: () -> Unit,
    onOpenUsbDacAudio: () -> Unit,
    onOpenAudioPipeline: () -> Unit = {},
) {
    val context = LocalContext.current
    val rawBlockReason by BitPerfectOutput.directUsbBlockReason.collectAsStateWithLifecycle()
    val currentNerdStats by NerdStats.current.collectAsStateWithLifecycle()
    val prefs = rememberPlaybackSectionPrefs()
    val playingFormat by NerdStats.current.collectAsStateWithLifecycle()
    val playingDolbyAtmos = playingFormat?.isDolbyAtmos == true
    val dacAttached by BitPerfectOutput.dacAttached.collectAsStateWithLifecycle()
    with(prefs) {
        LaunchedEffect(bitPerfectMode, dolbyAtmos, wiredHiResDriver, builtInDacMode, softwareVolumeEnabled) {
            BitPerfectOutput.refreshDacAttached(context)
        }
        val hasActiveTrack = currentNerdStats != null || bitPerfectStatus.active ||
            outputStatus.actualSampleRateHz != null
        val blockReason = BitPerfectOutput.visibleBlockReason(
            reason = rawBlockReason,
            bitPerfectMode = bitPerfectMode,
            hasActiveTrack = hasActiveTrack,
        )
        val firstHeaderTop = if (pinFidelityHeader) 12.dp else 16.dp
        val playbackAlias = stringResource(R.string.playback)

        // Group 1: Audio Output
        SearchableSettingsGroup(
            search,
            header = stringResource(R.string.playback_group_audio_output),
            alwaysShowHeader = true,
            headerTopPadding = firstHeaderTop,
            searchAlias = playbackAlias,
        ) {
            if (!pinFidelityHeader) {
                val fidelityTitle = stringResource(R.string.live_audio_fidelity_title)
                row(fidelityTitle, "fidelity", "score", "pipeline", "bitperfect", "usb", "dac") {
                    LiveAudioFidelitySettingsCard(
                        reduceAnimation = reduceAnimation,
                        onOpenPipeline = onOpenAudioPipeline,
                    )
                }
            }
            val bitPerfectTitle = stringResource(R.string.bit_perfect_output)
            row(bitPerfectTitle, "usb", "dac", "exclusive", "hi-res", "bitperfect") {
                BitPerfectOutputRow(blockReason = blockReason)
            }
            val usbDacAudioTitle = stringResource(R.string.usb_dac_audio)
            row(usbDacAudioTitle, "usb", "dac", "driver", "dsd", "wired", "quad dac", "volume", "advanced") {
                val driverSummary = when {
                    bitPerfectMode == BitPerfectMode.USB_DIRECT -> stringResource(R.string.usb_dac_driver_direct)
                    bitPerfectMode == BitPerfectMode.USB_ANDROID -> stringResource(R.string.usb_dac_driver_android_14)
                    dacAttached -> outputStatus.deviceName.takeIf { it.isNotBlank() }
                    else -> null
                }
                SettingsRow(
                    icon = SfIcons.Usb,
                    title = usbDacAudioTitle,
                    subtitle = driverSummary?.let { "$it · ${stringResource(R.string.usb_dac_audio_subtitle)}" }
                        ?: stringResource(R.string.usb_dac_audio_subtitle),
                    onClick = onOpenUsbDacAudio,
                )
            }
        }

        // Group 2: Sound & Effects (all bypassed when Bit-Perfect is active)
        SearchableSettingsGroup(
            search,
            header = stringResource(R.string.playback_group_sound_effects),
            footer = stringResource(R.string.bit_perfect_bypassed_footer).takeIf { bitPerfectReady && !dolbyAtmos },
            alwaysShowHeader = true,
            searchAlias = playbackAlias,
        ) {
            // The system panel is not listed here as well. A device with a
            // Dolby or Dirac panel has something BitChord cannot reproduce and
            // keeps its row — but one level in, at the foot of the equaliser
            // screen, rather than as a second equaliser entry alongside ours.
            val equalizerTitle = stringResource(R.string.equalizer)
            row(equalizerTitle, "eq", "bass", "treble") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.Tune,
                        title = equalizerTitle,
                        subtitle = stringResource(R.string.equalizer_subtitle),
                        onClick = onEqualizer,
                    )
                }
            }
            var showSpeedPitchDialog by remember { mutableStateOf(false) }
            val playbackSpeed by AppSettings.playbackSpeed.collectAsStateWithLifecycle()
            val playbackPitch by AppSettings.playbackPitchSemitones.collectAsStateWithLifecycle()
            val concertTuning by AppSettings.concertTuning.collectAsStateWithLifecycle()
            val speedPitchTitle = stringResource(R.string.speed_pitch_title)
            row(speedPitchTitle, "tempo", "speed", "pitch", "432", "432hz", "528", "528hz", "tuning") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = Icons.Rounded.Speed,
                        title = speedPitchTitle,
                        subtitle = stringResource(R.string.speed_pitch_subtitle),
                        value = com.music.bitchord.playback.PlaybackTuning.formatSummary(
                            playbackSpeed,
                            playbackPitch,
                            concertTuning,
                        ),
                        onClick = { showSpeedPitchDialog = true },
                    )
                }
            }
            if (showSpeedPitchDialog) {
                com.music.bitchord.ui.components.dialogs.SpeedPitchDialog(
                    onDismiss = { showSpeedPitchDialog = false },
                )
            }
            val spatialAudioTitle = stringResource(R.string.spatial_audio)
            row(spatialAudioTitle, "surround", "3d") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.SurroundSound,
                        title = spatialAudioTitle,
                        subtitle = if (playingDolbyAtmos) {
                            stringResource(R.string.spatial_audio_atmos_subtitle)
                        } else {
                            stringResource(R.string.spatial_audio_subtitle)
                        },
                        trailing = {
                            IosSwitch(
                                checked = spatialAudio,
                                onCheckedChange = AppSettings::setSpatialAudio,
                            )
                        },
                        onClick = { AppSettings.setSpatialAudio(!spatialAudio) },
                    )
                }
            }
            val loudnessTitle = stringResource(R.string.loudness_normalization)
            row(loudnessTitle, "loudness", "volume", "normalize", "replaygain", "lufs") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.VolumeUp,
                        title = loudnessTitle,
                        subtitle = stringResource(R.string.loudness_normalization_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = loudnessNormalization,
                                onCheckedChange = AppSettings::setLoudnessNormalization,
                            )
                        },
                        onClick = { AppSettings.setLoudnessNormalization(!loudnessNormalization) },
                    )
                }
            }
            if (loudnessNormalization) {
                val loudnessSpeakerTitle = stringResource(R.string.loudness_off_on_speaker)
                row(loudnessSpeakerTitle, "loudness", "speaker", "normalize", divided = false) {
                    BypassedByBitPerfect(bitPerfectReady) {
                        SettingsSubRow(
                            icon = SfIcons.VolumeOff,
                            title = loudnessSpeakerTitle,
                            subtitle = stringResource(R.string.loudness_off_on_speaker_subtitle),
                            checked = loudnessOffOnSpeaker,
                            onCheckedChange = AppSettings::setLoudnessOffOnSpeaker,
                            titleMaxLines = 2,
                        )
                    }
                }
            }
            val replayGainTitle = stringResource(R.string.replaygain_title)
            row(replayGainTitle, "replaygain", "gain", "preamp", "clipping", "local", "album", "track", "volume") {
                ReplayGainSettingsControls(bitPerfectReady = bitPerfectReady)
            }
        }

        // Group 3: Transitions & Mixing
        SearchableSettingsGroup(
            search,
            header = stringResource(R.string.playback_group_transitions),
            alwaysShowHeader = true,
            searchAlias = playbackAlias,
        ) {
            val automixTitle = stringResource(R.string.automix)
            val artTransitionTitle = stringResource(R.string.automix_art_transition)
            val miniArtTransitionTitle = stringResource(R.string.automix_mini_art_transition)
            val loudnessMatchTitle = stringResource(R.string.automix_loudness_match)
            val harmonicAwareTitle = stringResource(R.string.automix_harmonic_aware)
            val liveBadgeTitle = stringResource(R.string.automix_live_badge)
            val smartQueueOrderTitle = stringResource(R.string.automix_smart_queue_order)
            val automixStyleTitle = stringResource(R.string.automix_style)
            val automixPerformanceTitle = stringResource(R.string.automix_performance)
            row(
                automixTitle, "crossfade", "smart fade", "mix",
                artTransitionTitle, miniArtTransitionTitle,
                loudnessMatchTitle, harmonicAwareTitle,
                liveBadgeTitle, smartQueueOrderTitle,
                automixStyleTitle, automixPerformanceTitle,
                "style", "preset", "smooth", "rise", "fade", "club", "cpu", "battery",
                key = "automix",
            ) {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.AutoAwesome,
                        title = automixTitle,
                        subtitle = stringResource(
                            if (smartFade) R.string.automix_enabled_subtitle else R.string.automix_disabled_subtitle,
                        ),
                        value = if (smartFade) automixStyle.localizedLabel() else stringResource(R.string.off),
                        onClick = { onOpenChoice(SettingsChoiceKind.AUTOMIX) },
                    )
                }
            }
            if (!smartFade) {
                val crossfadeTitle = stringResource(R.string.crossfade)
                row(crossfadeTitle, "fade", "gapless") {
                    BypassedByBitPerfect(bitPerfectReady) {
                        SliderRow(
                            icon = SfIcons.Waves,
                            title = crossfadeTitle,
                            subtitle = stringResource(R.string.crossfade_subtitle),
                            value = if (crossfade == 0) stringResource(R.string.off) else "${crossfade}s",
                            sliderValue = crossfade.toFloat(),
                            onSliderValue = { AppSettings.setCrossfadeSeconds(it.roundToInt()) },
                            valueRange = 0f..12f,
                            steps = 11,
                        )
                    }
                }
            }
            val playbackFadeTitle = stringResource(R.string.playback_fade)
            row(playbackFadeTitle, "fade", "play", "pause", "skip", "next", "previous") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SliderRow(
                        icon = SfIcons.Waves,
                        title = playbackFadeTitle,
                        subtitle = stringResource(R.string.playback_fade_subtitle),
                        value = if (playbackFadeMs == 0) stringResource(R.string.off) else "${playbackFadeMs} ms",
                        sliderValue = (playbackFadeMs / 100).toFloat(),
                        onSliderValue = { AppSettings.setPlaybackFadeMs(it.roundToInt() * 100) },
                        valueRange = 0f..10f,
                        steps = 9,
                    )
                }
            }
            val skipSilenceTitle = stringResource(R.string.skip_silence)
            row(skipSilenceTitle, "silence") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.VolumeOff,
                        title = skipSilenceTitle,
                        subtitle = if (outputStatus.actualEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                            stringResource(R.string.skip_silence_float_subtitle)
                        } else {
                            stringResource(R.string.skip_silence_subtitle)
                        },
                        trailing = {
                            IosSwitch(
                                checked = skipSilence,
                                onCheckedChange = AppSettings::setSkipSilence,
                            )
                        },
                        onClick = { AppSettings.setSkipSilence(!skipSilence) },
                    )
                }
            }
        }

        // Group 4: Queue & Behavior
        SearchableSettingsGroup(
            search,
            header = stringResource(R.string.playback_group_queue_behavior),
            alwaysShowHeader = true,
            searchAlias = playbackAlias,
        ) {
            val playResetsShuffleTitle = stringResource(R.string.play_resets_shuffle)
            row(playResetsShuffleTitle, "shuffle", "play", "album", "playlist", "order", "reset") {
                SettingsRow(
                    icon = SfIcons.Tune,
                    title = playResetsShuffleTitle,
                    subtitle = stringResource(R.string.play_resets_shuffle_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = playResetsShuffle,
                            onCheckedChange = AppSettings::setPlayResetsShuffle,
                        )
                    },
                    onClick = { AppSettings.setPlayResetsShuffle(!playResetsShuffle) },
                    titleMaxLines = 2,
                )
            }
            val continueNextAlbumTitle = stringResource(R.string.continue_next_album)
            row(continueNextAlbumTitle, "album", "next", "continue", "autoplay", "queue", "advance") {
                SettingsRow(
                    icon = SfIcons.Album,
                    title = continueNextAlbumTitle,
                    subtitle = stringResource(R.string.continue_next_album_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = continueNextAlbum,
                            onCheckedChange = AppSettings::setContinueNextAlbum,
                        )
                    },
                    onClick = { AppSettings.setContinueNextAlbum(!continueNextAlbum) },
                    titleMaxLines = 2,
                )
            }
            val sleepTimerFadeOutTitle = stringResource(R.string.sleep_timer_fade_out)
            row(sleepTimerFadeOutTitle, "sleep", "timer", "fade") {
                SettingsRow(
                    icon = SfIcons.SleepTimer,
                    title = sleepTimerFadeOutTitle,
                    subtitle = stringResource(R.string.sleep_timer_fade_out_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = sleepTimerFadeOut,
                            onCheckedChange = AppSettings::setSleepTimerFadeOut,
                        )
                    },
                    onClick = { AppSettings.setSleepTimerFadeOut(!sleepTimerFadeOut) },
                )
            }
            PlaybackNotificationsRow()
            val stopMusicOnCloseTitle = stringResource(R.string.stop_music_on_close)
            row(stopMusicOnCloseTitle, "notification", "background", "close", "recents", "swipe") {
                SettingsRow(
                    icon = SfIcons.MusicOff,
                    title = stopMusicOnCloseTitle,
                    subtitle = stringResource(R.string.stop_music_on_close_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = stopOnTaskRemoved,
                            onCheckedChange = AppSettings::setStopOnTaskRemoved,
                        )
                    },
                    onClick = { AppSettings.setStopOnTaskRemoved(!stopOnTaskRemoved) },
                    titleMaxLines = 2,
                )
            }
            val playAlongsideTitle = stringResource(R.string.play_alongside_other_apps)
            row(playAlongsideTitle, "audio focus", "focus", "notifications", "other apps", "mix", "pause", "duck", "alongside") {
                SettingsRow(
                    icon = SfIcons.VolumeUp,
                    title = playAlongsideTitle,
                    subtitle = stringResource(R.string.play_alongside_other_apps_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = playAlongsideOtherApps,
                            onCheckedChange = AppSettings::setPlayAlongsideOtherApps,
                        )
                    },
                    onClick = { AppSettings.setPlayAlongsideOtherApps(!playAlongsideOtherApps) },
                    titleMaxLines = 2,
                )
            }
            val seekIntervalTitle = stringResource(R.string.seek_interval)
            row(seekIntervalTitle, "seek", "skip", "rewind", "forward", "seconds", "scrub", "jump", "interval") {
                SliderRow(
                    icon = SfIcons.History,
                    title = seekIntervalTitle,
                    subtitle = stringResource(R.string.seek_interval_subtitle),
                    value = stringResource(R.string.seek_interval_seconds_value, seekIncrementSeconds),
                    sliderValue = seekIncrementSeconds.toFloat(),
                    onSliderValue = { AppSettings.setSeekIncrementSeconds(it.roundToInt()) },
                    valueRange = MIN_SEEK_INCREMENT_SECONDS.toFloat()..MAX_SEEK_INCREMENT_SECONDS.toFloat(),
                    steps = MAX_SEEK_INCREMENT_SECONDS - MIN_SEEK_INCREMENT_SECONDS - 1,
                )
            }
            val doubleTapSeekTitle = stringResource(R.string.double_tap_artwork_to_seek)
            row(doubleTapSeekTitle, "seek", "double tap", "tap twice", "artwork", "rewind", "forward", "gesture") {
                SettingsRow(
                    icon = SfIcons.History,
                    title = doubleTapSeekTitle,
                    subtitle = stringResource(R.string.double_tap_artwork_to_seek_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = doubleTapArtworkToSeek,
                            onCheckedChange = AppSettings::setDoubleTapArtworkToSeek,
                        )
                    },
                    onClick = { AppSettings.setDoubleTapArtworkToSeek(!doubleTapArtworkToSeek) },
                    titleMaxLines = 2,
                )
            }
        }
    }
}


@Composable
private fun ReplayGainSettingsControls(bitPerfectReady: Boolean) {
    val mode by AppSettings.replayGainMode.collectAsStateWithLifecycle()
    val preampDb by AppSettings.replayGainPreampDb.collectAsStateWithLifecycle()
    val preventClipping by AppSettings.replayGainPreventClipping.collectAsStateWithLifecycle()
    val outputStatus by AudioOutputStatus.current.collectAsStateWithLifecycle()
    val activeRgGainLabel = outputStatus.loudnessGainDb
        ?.takeIf {
            !bitPerfectReady &&
                mode != com.music.bitchord.data.settings.ReplayGainMode.OFF &&
                outputStatus.loudnessKind.isReplayGain
        }
        ?.let { gain ->
            stringResource(R.string.loudness_gain_db, "%+.1f".format(Locale.ROOT, gain))
        }
    val modes = listOf(
        com.music.bitchord.data.settings.ReplayGainMode.OFF,
        com.music.bitchord.data.settings.ReplayGainMode.TRACK,
        com.music.bitchord.data.settings.ReplayGainMode.ALBUM,
        com.music.bitchord.data.settings.ReplayGainMode.SMART,
    )
    val labels = listOf(
        stringResource(R.string.replaygain_mode_off),
        stringResource(R.string.replaygain_mode_track),
        stringResource(R.string.replaygain_mode_album),
        stringResource(R.string.replaygain_mode_smart),
    )
    BypassedByBitPerfect(bitPerfectReady) {
        Column(Modifier.fillMaxWidth()) {
            SettingsRow(
                icon = SfIcons.GraphicEq,
                title = stringResource(R.string.replaygain_title),
                subtitle = stringResource(R.string.replaygain_subtitle),
                trailing = activeRgGainLabel?.let { label ->
                    {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                },
            )
            SegmentedControl(
                options = labels,
                selectedIndex = modes.indexOf(mode).coerceAtLeast(0),
                onSelect = { AppSettings.setReplayGainMode(modes[it]) },
                modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
            )
            if (mode != com.music.bitchord.data.settings.ReplayGainMode.OFF) {
                val formattedPreamp = if (preampDb >= 0f) {
                    String.format(java.util.Locale.US, "+%.1f dB", preampDb)
                } else {
                    String.format(java.util.Locale.US, "%.1f dB", preampDb)
                }
                SliderRow(
                    icon = SfIcons.Tune,
                    title = stringResource(R.string.replaygain_preamp),
                    subtitle = stringResource(R.string.replaygain_preamp_subtitle),
                    value = formattedPreamp,
                    sliderValue = preampDb,
                    onSliderValue = AppSettings::setReplayGainPreampDb,
                    valueRange = -6f..6f,
                    steps = 23,
                )
                SettingsSubRow(
                    icon = SfIcons.VolumeUp,
                    title = stringResource(R.string.replaygain_prevent_clipping),
                    subtitle = stringResource(R.string.replaygain_prevent_clipping_subtitle),
                    checked = preventClipping,
                    onCheckedChange = AppSettings::setReplayGainPreventClipping,
                    titleMaxLines = 2,
                )
            }
        }
    }
}

/**
 * Hands the device's own effect panel this app's audio session.
 *
 * Shared with [EqualizerScreen], which offers the same escape hatch a second
 * time next to the equaliser it might be an alternative to.
 */
internal fun openEqualizer(context: Context, sessionId: Int) {
    val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
        putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
        putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
        putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
    }
    runCatching { context.startActivity(intent) }.onFailure {
        Toast.makeText(context, context.getString(R.string.no_equalizer), Toast.LENGTH_SHORT).show()
    }
}