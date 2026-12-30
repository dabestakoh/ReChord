package com.music.bitchord.ui.screens.settings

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
import com.music.bitchord.ui.theme.skinCorner

private class UsbDacSectionPrefs(
    val dolbyAtmos: Boolean,
    val nerdStats: Boolean,
    val reduceAnimation: Boolean,
    val outputPcmMode: com.music.bitchord.data.settings.OutputPcmMode,
    val bitPerfectMode: BitPerfectMode,
    val usbBitPerfectDriver: BitPerfectMode,
    val wiredHiResDriver: com.music.bitchord.data.settings.WiredHiResDriver,
    val builtInDacMode: com.music.bitchord.data.settings.BuiltInDacMode,
    val bitPerfectStatusState: androidx.compose.runtime.State<BitPerfectOutput.Status>,
    val bitPerfectReady: Boolean,
    val softwareVolumeEnabled: Boolean,
    val softwareVolumeState: androidx.compose.runtime.State<Float?>,
    val dacVolumeState: androidx.compose.runtime.State<com.music.bitchord.playback.audio.bitperfect.HardwareVolumeSnapshot?>,
    val usbHasHardwareVolume: Boolean,
    val fixedVolumeDevice: BitPerfectOutput.FixedVolumeDevice?,
    val convertForLimitedDac: Boolean,
    val outputStatusState: androidx.compose.runtime.State<AudioOutputStatus.Snapshot>,
) {
    val bitPerfectStatus by bitPerfectStatusState
    val softwareVolume by softwareVolumeState
    val dacVolume by dacVolumeState
    val outputStatus by outputStatusState
}

@Composable
private fun rememberUsbDacSectionPrefs(): UsbDacSectionPrefs {
    val dolbyAtmos by AppSettings.dolbyAtmos.collectAsStateWithLifecycle()
    val nerdStats by AppSettings.showNerdStats.collectAsStateWithLifecycle()
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val outputPcmMode by AppSettings.outputPcmMode.collectAsStateWithLifecycle()
    val bitPerfectMode by AppSettings.bitPerfectMode.collectAsStateWithLifecycle()
    val usbBitPerfectDriver by AppSettings.usbBitPerfectDriver.collectAsStateWithLifecycle()
    val wiredHiResDriver by AppSettings.wiredHiResDriver.collectAsStateWithLifecycle()
    val builtInDacMode by AppSettings.builtInDacMode.collectAsStateWithLifecycle()
    val bitPerfectStatusState = BitPerfectOutput.status.collectAsStateWithLifecycle()
    val bitPerfectReady by BitPerfectOutput.ready.collectAsStateWithLifecycle()
    val softwareVolumeEnabled by AppSettings.usbSoftwareVolume.collectAsStateWithLifecycle()
    val softwareVolumeState = com.music.bitchord.playback.audio.bitperfect.DacVolume.softwareLevel.collectAsStateWithLifecycle()
    val dacVolumeState = BitPerfectOutput.hardwareVolume.collectAsStateWithLifecycle()
    val usbHasHardwareVolume by BitPerfectOutput.usbHasHardwareVolume.collectAsStateWithLifecycle()
    val fixedVolumeDevice by BitPerfectOutput.fixedVolumeDevice.collectAsStateWithLifecycle()
    val convertForLimitedDac by AppSettings.convertForLimitedDac.collectAsStateWithLifecycle()
    val outputStatusState = AudioOutputStatus.current.collectAsStateWithLifecycle()
    return UsbDacSectionPrefs(
        dolbyAtmos = dolbyAtmos,
        nerdStats = nerdStats,
        reduceAnimation = reduceAnimation,
        outputPcmMode = outputPcmMode,
        bitPerfectMode = bitPerfectMode,
        usbBitPerfectDriver = usbBitPerfectDriver,
        wiredHiResDriver = wiredHiResDriver,
        builtInDacMode = builtInDacMode,
        bitPerfectStatusState = bitPerfectStatusState,
        bitPerfectReady = bitPerfectReady,
        softwareVolumeEnabled = softwareVolumeEnabled,
        softwareVolumeState = softwareVolumeState,
        dacVolumeState = dacVolumeState,
        usbHasHardwareVolume = usbHasHardwareVolume,
        fixedVolumeDevice = fixedVolumeDevice,
        convertForLimitedDac = convertForLimitedDac,
        outputStatusState = outputStatusState,
    )
}

@Composable
internal fun SettingsUsbDacAudioSection(
    search: SettingsSearch,
    pinFidelityHeader: Boolean,
    onRequestResetDacSettings: () -> Unit,
    onOpenAudioPipeline: () -> Unit = {},
) {
    val context = LocalContext.current
    val rawBlockReason by BitPerfectOutput.directUsbBlockReason.collectAsStateWithLifecycle()
    val currentNerdStats by NerdStats.current.collectAsStateWithLifecycle()
    val prefs = rememberUsbDacSectionPrefs()
    val dacAttached by BitPerfectOutput.dacAttached.collectAsStateWithLifecycle()
    val leadInChoice by BitPerfectOutput.leadInChoice.collectAsStateWithLifecycle()
    val reconnectOnRateChange by BitPerfectOutput.reconnectOnRateChange.collectAsStateWithLifecycle()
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
        val bitPerfectEnabled = bitPerfectMode != BitPerfectMode.OFF
        val hasVerifiedUsbHardwareVolume = dacVolume != null || usbHasHardwareVolume
        // A DAC with its own volume control, or not opened yet, has its own choice; the shared switch is for the rest.
        val softwareVolumeChosen by BitPerfectOutput.usbSoftwareVolumeChoice.collectAsStateWithLifecycle()
        val choosesPerDac = hasVerifiedUsbHardwareVolume || softwareVolumeChosen ||
            (fixedVolumeDevice?.volumeKnown == false && !softwareVolumeEnabled)
        val firstHeaderTop = if (pinFidelityHeader) 12.dp else 16.dp
        val usbSearchAlias = "${stringResource(R.string.playback)} ${stringResource(R.string.usb_dac_audio)}"

        // Group 1: Output & Volume (everyday DAC & ear-safety controls right at top)
        SearchableSettingsGroup(
            search,
            header = stringResource(R.string.usb_group_output_volume),
            alwaysShowHeader = true,
            headerTopPadding = firstHeaderTop,
            searchAlias = usbSearchAlias,
        ) {
            if (!pinFidelityHeader && search.inPage) {
                val fidelityTitle = stringResource(R.string.live_audio_fidelity_title)
                row(fidelityTitle, "fidelity", "score", "pipeline", "bitperfect", "usb", "dac") {
                    LiveAudioFidelitySettingsCard(
                        reduceAnimation = reduceAnimation,
                        onOpenPipeline = onOpenAudioPipeline,
                    )
                }
            }
            if (search.inPage) {
                val bitPerfectTitle = stringResource(R.string.bit_perfect_output)
                row(bitPerfectTitle, "usb", "dac", "exclusive", "hi-res", "bitperfect") {
                    BitPerfectOutputRow(blockReason = blockReason)
                }
            }
            if (bitPerfectMode == BitPerfectMode.USB_DIRECT && blockReason == DirectUsbBlockReason.PERMISSION_NEEDED) {
                val grantTitle = stringResource(R.string.grant_usb_access)
                row(grantTitle, "usb", "permission", "dac", divided = false) {
                    SettingsRow(
                        icon = SfIcons.Usb,
                        title = grantTitle,
                        subtitle = stringResource(R.string.grant_usb_access_subtitle),
                        onClick = { UsbDirectDevices.requestPermission(context, force = true) },
                    )
                }
            }
            if (bitPerfectMode == BitPerfectMode.USB_DIRECT && blockReason == DirectUsbBlockReason.VOLUME_APPROVAL_NEEDED) {
                val fixedTitle = stringResource(R.string.allow_fixed_volume_dac)
                row(fixedTitle, "usb", "volume", "fixed", "dac", divided = false) {
                    SettingsRow(
                        icon = SfIcons.VolumeUp,
                        title = fixedTitle,
                        subtitle = stringResource(R.string.allow_fixed_volume_dac_subtitle),
                        onClick = { BitPerfectOutput.requestCurrentFixedVolumeApproval(context) },
                    )
                }
            }
            if ((fixedVolumeDevice != null || outputStatus.isUsb) && !hasVerifiedUsbHardwareVolume) {
                val level = softwareVolume
                val title = stringResource(R.string.dac_volume)
                row(title, "volume", "usb", "dac") {
                    if (level != null) {
                        SliderRow(
                            icon = SfIcons.VolumeUp,
                            title = title,
                            subtitle = stringResource(
                                if (bitPerfectStatus.driver == BitPerfectDriver.USB_DIRECT.label) {
                                    R.string.usb_volume_software_active
                                } else {
                                    R.string.dac_volume_software
                                },
                            ),
                            value = "${(level * 100).toInt()}%",
                            sliderValue = level,
                            onSliderValue = { com.music.bitchord.playback.audio.bitperfect.DacVolume.set(it) },
                            valueRange = 0f..1f,
                            steps = 0,
                        )
                    } else {
                        SettingsRow(
                            icon = SfIcons.VolumeUp,
                            title = title,
                            subtitle = stringResource(
                                when {
                                    bitPerfectStatus.driver == BitPerfectDriver.USB_DIRECT.label &&
                                        bitPerfectStatus.active -> R.string.usb_volume_fixed
                                    bitPerfectStatus.active -> R.string.usb_volume_android
                                    bitPerfectMode == BitPerfectMode.USB_DIRECT -> R.string.usb_volume_waiting
                                    else -> R.string.usb_volume_android
                                },
                            ),
                        )
                    }
                }
            }
            if (bitPerfectMode == BitPerfectMode.USB_DIRECT && fixedVolumeDevice != null) {
                val title = stringResource(R.string.usb_software_volume)
                row(title, "volume", "usb", "dac", "software", divided = hasVerifiedUsbHardwareVolume) {
                    SettingsSubRow(
                        icon = SfIcons.VolumeUp,
                        title = title,
                        subtitle = stringResource(R.string.usb_software_volume_subtitle),
                        // Its last sentence says what happens to DSD, so it is never cut off.
                        subtitleMaxLines = Int.MAX_VALUE,
                        checked = if (choosesPerDac) softwareVolumeChosen else softwareVolumeEnabled,
                        onCheckedChange = { enabled ->
                            if (choosesPerDac) {
                                BitPerfectOutput.chooseUsbSoftwareVolume(context, enabled)
                            } else {
                                AppSettings.setUsbSoftwareVolume(enabled)
                            }
                        },
                    )
                }
            }
        }

        // Group 2: Driver & Precision
        SearchableSettingsGroup(
            search,
            header = stringResource(R.string.usb_group_driver_precision),
            footer = stringResource(R.string.bit_perfect_bypassed_footer).takeIf { bitPerfectReady && !dolbyAtmos },
            alwaysShowHeader = true,
            searchAlias = usbSearchAlias,
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val usbDriverTitle = stringResource(R.string.usb_dac_driver)
                row(usbDriverTitle, "usb", "driver", "android 14", "direct", "dac") {
                    SettingsRow(
                        icon = SfIcons.Usb,
                        title = usbDriverTitle,
                        subtitle = stringResource(
                            if (dacAttached) R.string.usb_dac_driver_subtitle else R.string.usb_dac_driver_default_subtitle,
                        ),
                    )
                    val usbDrivers = listOf(BitPerfectMode.USB_ANDROID, BitPerfectMode.USB_DIRECT)
                    val usbDriverLabels = listOf(
                        stringResource(R.string.usb_dac_driver_android_14),
                        stringResource(R.string.usb_dac_driver_direct),
                    )
                    SegmentedControl(
                        options = usbDriverLabels,
                        selectedIndex = usbDrivers.indexOf(usbBitPerfectDriver).coerceAtLeast(0),
                        onSelect = { BitPerfectOutput.chooseUsbDriver(context, usbDrivers[it]) },
                        modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                    )
                }
            }
            val wiredHiResTitle = stringResource(R.string.wired_hires_output)
            row(wiredHiResTitle, "wired", "headphone", "jack", "dap", "hi-res", "direct pcm", "quad dac", "fiio") {
                SettingsRow(
                    icon = SfIcons.VolumeUp,
                    title = wiredHiResTitle,
                    subtitle = stringResource(R.string.wired_hires_output_subtitle),
                )
                val supportsDirectPcmOption = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                val wiredModes = if (supportsDirectPcmOption) {
                    listOf(
                        WiredHiResDriver.AUTO,
                        WiredHiResDriver.DIRECT_PCM,
                        WiredHiResDriver.STANDARD_AUDIO_TRACK,
                    )
                } else {
                    listOf(
                        WiredHiResDriver.AUTO,
                        WiredHiResDriver.STANDARD_AUDIO_TRACK,
                    )
                }
                val wiredLabels = if (supportsDirectPcmOption) {
                    listOf(
                        stringResource(R.string.wired_hires_auto),
                        stringResource(R.string.wired_hires_direct_pcm),
                        stringResource(R.string.wired_hires_standard),
                    )
                } else {
                    listOf(
                        stringResource(R.string.wired_hires_auto),
                        stringResource(R.string.wired_hires_standard),
                    )
                }
                SegmentedControl(
                    options = wiredLabels,
                    selectedIndex = wiredModes.indexOf(wiredHiResDriver).coerceAtLeast(0),
                    onSelect = { AppSettings.setWiredHiResDriver(wiredModes[it]) },
                    modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                )
            }
            val builtInDacTitle = stringResource(R.string.built_in_dac_mode_title)
            row(
                builtInDacTitle,
                "jack", "headphone", "built-in", "dac", "dap", "speaker", "detection", "override", "fiio", "hiby",
            ) {
                var outputDevicesRevision by remember { mutableStateOf(0) }
                DisposableEffect(context) {
                    val audio = context.getSystemService(AudioManager::class.java)
                    val cb = object : AudioDeviceCallback() {
                        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                            outputDevicesRevision++
                        }

                        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                            outputDevicesRevision++
                        }
                    }
                    audio?.registerAudioDeviceCallback(cb, Handler(Looper.getMainLooper()))
                    onDispose { audio?.unregisterAudioDeviceCallback(cb) }
                }
                val autoDetection = remember(
                    builtInDacMode,
                    outputDevicesRevision,
                    outputStatus.routeKind,
                    outputStatus.activeDeviceId,
                    dacAttached,
                ) {
                    AudioRouting.detectBuiltInAutoState(context)
                }
                val builtInDacSubtitle = when (builtInDacMode) {
                    BuiltInDacMode.AUTO -> when (autoDetection) {
                        AudioRouting.BuiltInAutoDetection.WIRED_JACK ->
                            stringResource(R.string.built_in_dac_mode_subtitle_auto_wired)
                        AudioRouting.BuiltInAutoDetection.BUILT_IN_JACK ->
                            stringResource(R.string.built_in_dac_mode_subtitle_auto_builtin)
                        AudioRouting.BuiltInAutoDetection.SPEAKER ->
                            stringResource(R.string.built_in_dac_mode_subtitle_auto_speaker)
                    }
                    BuiltInDacMode.BUILT_IN_DAC -> stringResource(R.string.built_in_dac_mode_subtitle_jack)
                    BuiltInDacMode.PHONE_SPEAKER -> stringResource(R.string.built_in_dac_mode_subtitle_speaker)
                }
                SettingsRow(
                    icon = SfIcons.Tune,
                    title = builtInDacTitle,
                    subtitle = builtInDacSubtitle,
                )
                val modes = listOf(
                    BuiltInDacMode.AUTO,
                    BuiltInDacMode.BUILT_IN_DAC,
                    BuiltInDacMode.PHONE_SPEAKER,
                )
                SegmentedControl(
                    options = listOf(
                        stringResource(R.string.built_in_dac_mode_auto),
                        stringResource(R.string.built_in_dac_mode_jack),
                        stringResource(R.string.built_in_dac_mode_speaker),
                    ),
                    selectedIndex = modes.indexOf(builtInDacMode).coerceAtLeast(0),
                    onSelect = { index ->
                        val next = modes[index]
                        if (next != builtInDacMode) {
                            AppSettings.setBuiltInDacMode(next)
                            BitPerfectOutput.onBuiltInDacModeChanged(context)
                        }
                    },
                    modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                )
            }
            val outputPrecisionTitle = stringResource(R.string.output_precision)
            row(outputPrecisionTitle, "precision", "pcm", "bit depth", "float", "audiotrack") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.GraphicEq,
                        title = outputPrecisionTitle,
                        subtitle = when {
                            bitPerfectStatus.dacOutputVerified || bitPerfectStatus.exclusiveOutputVerified ||
                                bitPerfectStatus.androidMixerOutputVerified -> {
                                val activeDsd = bitPerfectStatus.verification?.dsdMode
                                    ?.takeIf { bitPerfectStatus.active && it != DsdTransportMode.NONE }
                                when {
                                    activeDsd != null -> {
                                        val dsdShort = UsbdacTelemetry.dsdRateShortLabel(
                                            bitPerfectStatus.verification?.dsdBitRate ?: bitPerfectStatus.sourceRateHz,
                                        )
                                        val label = if (activeDsd == DsdTransportMode.NATIVE_DSD) "Native $dsdShort" else "DoP $dsdShort"
                                        "$label · ${bitPerfectStatus.driver}"
                                    }
                                    bitPerfectStatus.wireIsFloat ->
                                        "Float32 (${bitPerfectStatus.validOutputBits}-bit) · " +
                                            "${bitPerfectStatus.sampleRateHz / 1000.0} kHz · ${bitPerfectStatus.driver}"
                                    else ->
                                        "${bitPerfectStatus.outputBits}-bit PCM · " +
                                            "${bitPerfectStatus.sampleRateHz / 1000.0} kHz · ${bitPerfectStatus.driver}"
                                }
                            }
                            !bitPerfectStatus.active && outputStatus.actualEncoding != null ->
                                listOfNotNull(
                                    AudioOutputStatus.encodingLabel(outputStatus),
                                    outputStatus.actualSampleRateHz?.let { "${it / 1000.0} kHz" },
                                    outputStatus.deviceName,
                                ).joinToString(" · ")
                            else -> stringResource(R.string.output_precision_subtitle)
                        },
                    )
                    SegmentedControl(
                        options = OutputPcmMode.entries.map(OutputPcmMode::label),
                        selectedIndex = OutputPcmMode.entries.indexOf(outputPcmMode),
                        onSelect = { AppSettings.setOutputPcmMode(OutputPcmMode.entries[it]) },
                        modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                    )
                }
            }
            if (bitPerfectEnabled && bitPerfectMode.isSupported) {
                val convertTitle = stringResource(R.string.convert_for_limited_dac)
                row(convertTitle, "convert", "resample", "sample rate", "dac", "limit") {
                    SettingsSubRow(
                        icon = SfIcons.Tune,
                        title = convertTitle,
                        subtitle = stringResource(R.string.convert_for_limited_dac_subtitle),
                        checked = convertForLimitedDac,
                        onCheckedChange = AppSettings::setConvertForLimitedDac,
                    )
                }
            }
            val leadIn = leadInChoice
            if (bitPerfectEnabled && leadIn != null) {
                val leadInTitle = stringResource(R.string.lead_in_silence)
                row(leadInTitle, "lead-in", "silence", "delay", "start", "pop", "usb", "dac") {
                    SettingsRow(
                        icon = SfIcons.Usb,
                        title = leadInTitle,
                        subtitle = stringResource(R.string.lead_in_silence_subtitle),
                    )
                    val offLabel = stringResource(R.string.off)
                    SegmentedControl(
                        options = DacMemory.LEAD_IN_CHOICES_MS.map { millis ->
                            when {
                                millis == 0 -> offLabel
                                millis % 1_000 == 0 -> "${millis / 1_000} s"
                                else -> "%.1f s".format(millis / 1_000f)
                            }
                        },
                        selectedIndex = DacMemory.LEAD_IN_CHOICES_MS.indexOf(leadIn).coerceAtLeast(0),
                        onSelect = {
                            BitPerfectOutput.chooseLeadIn(context, DacMemory.LEAD_IN_CHOICES_MS[it])
                        },
                        modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                    )
                }
            }
        }

        // Group 3: Direct USB Tuning (only when Direct USB is active)
        if (bitPerfectEnabled && bitPerfectMode == BitPerfectMode.USB_DIRECT) {
            val usbDsdMode by BitPerfectOutput.usbDsdModeChoice.collectAsStateWithLifecycle()
            val usbCompatibility by BitPerfectOutput.usbCompatibilityChoice.collectAsStateWithLifecycle()
            val usbBufferProfile by BitPerfectOutput.usbBufferProfileChoice.collectAsStateWithLifecycle()
            val usbStrictClock by BitPerfectOutput.usbStrictClockChoice.collectAsStateWithLifecycle()

            SearchableSettingsGroup(
                search,
                header = stringResource(R.string.usb_group_direct_tuning),
                alwaysShowHeader = true,
                searchAlias = usbSearchAlias,
            ) {
                val dsdTitle = stringResource(R.string.usb_dsd_mode)
                row(dsdTitle, "dsd", "dop", "native", "usb", "dac") {
                    SettingsRow(
                        icon = SfIcons.Usb,
                        title = dsdTitle,
                        subtitle = stringResource(R.string.usb_dsd_mode_subtitle),
                    )
                    val dsdModes = listOf(
                        UsbDsdMode.AUTO,
                        UsbDsdMode.NATIVE,
                        UsbDsdMode.DOP,
                        UsbDsdMode.PCM,
                    )
                    SegmentedControl(
                        options = listOf(
                            stringResource(R.string.usb_dsd_auto),
                            stringResource(R.string.usb_dsd_native),
                            stringResource(R.string.usb_dsd_dop),
                            stringResource(R.string.usb_dsd_pcm),
                        ),
                        selectedIndex = dsdModes.indexOf(usbDsdMode).coerceAtLeast(0),
                        onSelect = { BitPerfectOutput.chooseUsbDsdMode(context, dsdModes[it]) },
                        modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                    )
                }
                val compatTitle = stringResource(R.string.usb_compatibility_mode)
                row(compatTitle, "usb", "compatibility", "quirk", "alsa", "dac") {
                    SettingsRow(
                        icon = SfIcons.Usb,
                        title = compatTitle,
                        subtitle = stringResource(R.string.usb_compatibility_mode_subtitle),
                    )
                    val compatModes = listOf(
                        UsbCompatibilityMode.STANDARD,
                        UsbCompatibilityMode.EXTENDED,
                    )
                    SegmentedControl(
                        options = listOf(
                            stringResource(R.string.usb_compatibility_standard),
                            stringResource(R.string.usb_compatibility_extended),
                        ),
                        selectedIndex = compatModes.indexOf(usbCompatibility).coerceAtLeast(0),
                        onSelect = { BitPerfectOutput.chooseUsbCompatibilityMode(context, compatModes[it]) },
                        modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                    )
                }
                val bufferTitle = stringResource(R.string.usb_buffer_profile)
                row(bufferTitle, "usb", "buffer", "latency", "cpu", "stutter", "dac") {
                    SettingsRow(
                        icon = SfIcons.Usb,
                        title = bufferTitle,
                        subtitle = stringResource(R.string.usb_buffer_profile_subtitle),
                    )
                    val bufferProfiles = listOf(
                        UsbBufferProfile.BALANCED,
                        UsbBufferProfile.LOW_LATENCY,
                        UsbBufferProfile.LOW_CPU,
                    )
                    SegmentedControl(
                        options = listOf(
                            stringResource(R.string.usb_buffer_balanced),
                            stringResource(R.string.usb_buffer_low_latency),
                            stringResource(R.string.usb_buffer_low_cpu),
                        ),
                        selectedIndex = bufferProfiles.indexOf(usbBufferProfile).coerceAtLeast(0),
                        onSelect = { BitPerfectOutput.chooseUsbBufferProfile(context, bufferProfiles[it]) },
                        modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                    )
                }
                val strictClockTitle = stringResource(R.string.usb_strict_clock_verification)
                row(strictClockTitle, "usb", "clock", "feedback", "strict", "verification", "dac") {
                    SettingsSubRow(
                        icon = SfIcons.Usb,
                        title = strictClockTitle,
                        subtitle = stringResource(R.string.usb_strict_clock_verification_subtitle),
                        checked = usbStrictClock,
                        onCheckedChange = {
                            BitPerfectOutput.chooseUsbStrictClockVerification(context, it)
                        },
                    )
                }
                val reconnect = reconnectOnRateChange
                if (reconnect != null) {
                    val rateSwitchTitle = stringResource(R.string.sample_rate_switching)
                    row(rateSwitchTitle, "rate", "switch", "reconnect", "pop", "usb", "dac") {
                        SettingsRow(
                            icon = SfIcons.Usb,
                            title = rateSwitchTitle,
                            subtitle = stringResource(R.string.sample_rate_switching_subtitle),
                        )
                        SegmentedControl(
                            options = listOf(
                                stringResource(R.string.sample_rate_keep_dac),
                                stringResource(R.string.sample_rate_reconnect),
                            ),
                            selectedIndex = if (reconnect) 1 else 0,
                            onSelect = { BitPerfectOutput.chooseRateSwitching(context, it == 1) },
                            modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                        )
                    }
                }
            }
        }

        // Bottom Reset Card (safely separated at the foot when any DAC is attached)
        if (dacAttached) {
            SearchableSettingsGroup(search, searchAlias = usbSearchAlias) {
                val resetDacTitle = stringResource(R.string.reset_dac_settings)
                row(resetDacTitle, "usb", "dac", "volume", "reset") {
                    SettingsRow(
                        icon = SfIcons.Usb,
                        title = resetDacTitle,
                        subtitle = stringResource(R.string.reset_dac_settings_subtitle),
                        onClick = onRequestResetDacSettings,
                        titleMaxLines = 2,
                    )
                }
            }
        }
    }
}


@Composable
internal fun LiveAudioFidelitySettingsCard(
    reduceAnimation: Boolean,
    onOpenPipeline: () -> Unit,
    compact: Boolean = false,
) {
    val live = rememberLiveAudioFidelity()
    val context = LocalContext.current
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val assessment = live.assessment
    val isBluePath = assessment.outputLabel in BLUE_PATH_LABELS
    val accent = when {
        assessment.verification == AudioFidelity.Verification.VERIFIED ->
            if (darkTheme) Color(0xFF84D9AE) else Color(0xFF0B7A4B)
        assessment.outputLabel == AudioFidelity.LABEL_BLUETOOTH ->
            if (darkTheme) Color(0xFF9DB4FF) else Color(0xFF3B5CCC)
        assessment.verification == AudioFidelity.Verification.MODIFIED ->
            if (darkTheme) Color(0xFFFFB86B) else Color(0xFF9A4D00)
        isBluePath ->
            if (darkTheme) Color(0xFF74C7FF) else Color(0xFF0E63B8)
        else -> MaterialTheme.colorScheme.onSurface
    }
    val warnAccent = if (darkTheme) Color(0xFFFFB86B) else Color(0xFF9A4D00)
    val trackRing = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val animatedTarget by animateFloatAsState(
        targetValue = assessment.score.toFloat(),
        animationSpec = tween(durationMillis = 500),
        label = "settingsFidelityScore",
    )
    val animatedScore = if (reduceAnimation) assessment.score.toFloat() else animatedTarget
    val blockReason = live.blockReason
    if (compact) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClick = onOpenPipeline)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (live.hasActiveTrack) {
                Box(
                    modifier = Modifier
                        .widthIn(min = 34.dp)
                        .background(accent.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                        .border(0.5.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = animatedScore.roundToInt().toString(),
                        maxLines = 1,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.W700,
                        ),
                        color = accent,
                    )
                }
                Text(
                    text = blockReason?.let { directUsbBlockReasonText(it) }
                        ?: live.formatLine
                        ?: "${assessment.outputLabel} · ${assessment.grade}",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        fontWeight = if (blockReason != null) FontWeight.Medium else FontWeight.Normal,
                    ),
                    color = if (blockReason != null) warnAccent else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Icon(
                    imageVector = SfIcons.GraphicEq,
                    contentDescription = null,
                    tint = if (blockReason != null) warnAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = blockReason?.let { directUsbBlockReasonText(it) }
                        ?: "${stringResource(R.string.live_audio_fidelity_title)} · ${stringResource(R.string.live_audio_fidelity_idle)}",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        fontWeight = if (blockReason != null) FontWeight.Medium else FontWeight.Normal,
                    ),
                    color = if (blockReason != null) warnAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = stringResource(R.string.live_audio_fidelity_tap_details),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(18.dp),
            )
        }
        return
    }
    val fixLabel = when (blockReason) {
        DirectUsbBlockReason.DOLBY_ATMOS -> stringResource(R.string.turn_off_dolby_atmos)
        DirectUsbBlockReason.PERMISSION_NEEDED -> stringResource(R.string.grant_usb_access)
        DirectUsbBlockReason.VOLUME_APPROVAL_NEEDED -> stringResource(R.string.usb_allow_fixed_volume_action)
        DirectUsbBlockReason.UNSUPPORTED_FORMAT ->
            if (!live.convertForLimitedDac) stringResource(R.string.bit_perfect_action_match_dac_rate) else null
        DirectUsbBlockReason.TEMPORARY_HOLD ->
            if (live.bitPerfectMode == BitPerfectMode.USB_DIRECT) {
                stringResource(R.string.bit_perfect_action_retry_direct_usb)
            } else {
                null
            }
        else -> null
    }
    val onFix: (() -> Unit)? = when (blockReason) {
        DirectUsbBlockReason.DOLBY_ATMOS -> ({ AppSettings.setDolbyAtmos(false) })
        DirectUsbBlockReason.PERMISSION_NEEDED -> ({ UsbDirectDevices.requestPermission(context, force = true) })
        DirectUsbBlockReason.VOLUME_APPROVAL_NEEDED -> ({ BitPerfectOutput.requestCurrentFixedVolumeApproval(context) })
        DirectUsbBlockReason.UNSUPPORTED_FORMAT ->
            if (!live.convertForLimitedDac) ({ BitPerfectOutput.enableFormatMatching(context) }) else null
        DirectUsbBlockReason.TEMPORARY_HOLD ->
            if (live.bitPerfectMode == BitPerfectMode.USB_DIRECT) ({ BitPerfectOutput.retryDirectUsb(context) }) else null
        else -> null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenPipeline)
            .padding(horizontal = 16.dp, vertical = if (live.hasActiveTrack) 12.dp else 10.dp),
    ) {
        if (live.hasActiveTrack) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(54.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.matchParentSize()) {
                        val stroke = 4.dp.toPx()
                        val inset = stroke / 2f
                        val arcSize = Size(size.width - stroke, size.height - stroke)
                        val topLeft = Offset(inset, inset)
                        drawArc(
                            color = trackRing,
                            startAngle = 135f,
                            sweepAngle = 270f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round),
                        )
                        val sweep = 270f * (animatedScore / 100f).coerceIn(0f, 1f)
                        if (sweep > 0f) {
                            drawArc(
                                color = accent,
                                startAngle = 135f,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(width = stroke, cap = StrokeCap.Round),
                            )
                        }
                    }
                    Text(
                        text = animatedScore.roundToInt().toString(),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.W700,
                        ),
                        color = accent,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .background(accent.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                                .border(0.5.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = assessment.outputLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = accent,
                            )
                        }
                        Text(
                            text = assessment.grade,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    live.formatLine?.let { line ->
                        Text(
                            text = line,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = stringResource(R.string.live_audio_fidelity_tap_details),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(20.dp),
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = SfIcons.GraphicEq,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.live_audio_fidelity_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.live_audio_fidelity_idle),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = stringResource(R.string.live_audio_fidelity_tap_details),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        if (blockReason != null) {
            Spacer(Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(warnAccent.copy(alpha = if (darkTheme) 0.12f else 0.10f), skinCorner(10.dp))
                    .border(0.5.dp, warnAccent.copy(alpha = 0.35f), skinCorner(10.dp))
                    .then(
                        if (onFix != null) {
                            Modifier
                                .heightIn(min = 48.dp)
                                .clickable(onClick = onFix)
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = directUsbBlockReasonText(blockReason),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = warnAccent,
                )
                if (fixLabel != null && onFix != null) {
                    Text(
                        text = fixLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun BypassedByBitPerfect(bypassed: Boolean, content: @Composable () -> Unit) {
    val alpha by animateFloatAsState(if (bypassed) 0.38f else 1f, label = "bypassed")
    // A Column, not a Box: a row can be several stacked pieces (a title row
    // and its control), and a Box would draw them over one another.
    Column(
        Modifier
            .alpha(alpha)
            .then(
                if (bypassed) {
                    Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).consume()
                            var sideways: Boolean? = null
                            var travel = Offset.Zero
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                event.changes.forEach { change ->
                                    when {
                                        change.changedToUpIgnoreConsumed() -> change.consume()
                                        change.positionChanged() -> {
                                            travel += change.positionChange()
                                            if (sideways == null && travel.getDistance() > viewConfiguration.touchSlop / 2) {
                                                sideways = abs(travel.x) > abs(travel.y)
                                            }
                                            if (sideways == true) change.consume()
                                        }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        content()
    }
}

/**
 * What the exclusive output is doing now, rather than what was asked of it:
 * a mode can be on while the playing track still goes through the mixer.
 */
@Composable
internal fun bitPerfectSubtitle(mode: BitPerfectMode, status: BitPerfectOutput.Status): String {
    val dsdMode = status.verification?.dsdMode?.takeIf { status.active && it != DsdTransportMode.NONE }
    return when {
        mode == BitPerfectMode.OFF || !mode.isSupported -> mode.description()
        dsdMode != null -> {
            val dsdShort = UsbdacTelemetry.dsdRateShortLabel(status.verification?.dsdBitRate ?: status.sourceRateHz)
            val prefix = if (dsdMode == DsdTransportMode.NATIVE_DSD) "Native $dsdShort" else "DoP $dsdShort"
            "${status.deviceName.orEmpty()} · $prefix"
        }
        status.active && status.dacLimited -> stringResource(
            R.string.bit_perfect_status_dac_limited,
            status.deviceName.orEmpty(),
            "%.1f".format(status.sampleRateHz / 1000.0),
            status.outputBits,
        )
        status.active && !status.exact -> stringResource(
            if (mode == BitPerfectMode.USB_ANDROID) R.string.bit_perfect_status_usb_pcm_changed
            else R.string.bit_perfect_status_inexact,
            status.deviceName.orEmpty(),
        )
        status.active && status.wireIsFloat ->
            "${status.deviceName.orEmpty()} · ${"%.1f".format(status.sampleRateHz / 1000.0)} kHz · Float32"
        status.active -> stringResource(
            R.string.bit_perfect_status_active,
            status.deviceName.orEmpty(),
            "%.1f".format(status.sampleRateHz / 1000.0),
            status.outputBits,
        )
        mode == BitPerfectMode.USB_ANDROID && status.fallbackReason == BitPerfectOutput.NO_ANDROID_MIXER_PROFILE ->
            stringResource(R.string.bit_perfect_usb_no_profiles)
        mode == BitPerfectMode.USB_ANDROID && status.fallbackReason == BitPerfectOutput.ANDROID_MIXER_FORMAT_MISMATCH ->
            stringResource(R.string.bit_perfect_usb_format_mismatch)
        mode == BitPerfectMode.USB_ANDROID && status.fallbackReason == BitPerfectOutput.ANDROID_MIXER_REJECTED ->
            stringResource(R.string.bit_perfect_usb_request_failed)
        status.fallbackReason == "exclusive_unavailable" ||
            status.fallbackReason == BitPerfectOutput.DIRECT_ROUTED_TO_MIXER ->
            stringResource(R.string.bit_perfect_standard_output)
        status.fallbackReason == UsbdacDirectTransport.CANNOT_OPEN_MESSAGE ->
            stringResource(R.string.bit_perfect_usb_open_failed)
        status.fallbackReason != null -> stringResource(R.string.bit_perfect_status_unavailable, status.fallbackReason)
        mode == BitPerfectMode.USB_ANDROID -> stringResource(R.string.bit_perfect_status_usb_waiting)
        else -> stringResource(R.string.bit_perfect_status_waiting)
    }
}