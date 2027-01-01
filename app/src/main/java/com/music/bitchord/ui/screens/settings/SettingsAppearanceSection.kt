package com.music.bitchord.ui.screens.settings

import com.music.bitchord.AppIcon
import com.music.bitchord.ui.icons.SfIcons
import com.music.bitchord.wear.WatchInstaller
import android.content.Context
import androidx.annotation.StringRes
import android.content.Intent
import android.media.AudioFormat
import android.media.audiofx.AudioEffect
import android.net.Uri
import android.os.Build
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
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
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import kotlin.math.abs
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import com.music.bitchord.playback.output.AudioOutputStatus
import com.music.bitchord.playback.audio.bitperfect.BitPerfectDriver
import com.music.bitchord.playback.audio.bitperfect.BitPerfectOutput
import com.music.bitchord.playback.audio.bitperfect.DacMemory
import com.music.bitchord.data.settings.AutomixPerformanceMode
import com.music.bitchord.R
import com.music.bitchord.data.sources.DeviceCodecs
import com.music.bitchord.data.settings.AudioQuality
import com.music.bitchord.data.settings.DownloadQuality
import com.music.bitchord.data.settings.AccentStyle
import com.music.bitchord.data.settings.AppBackdropStyle
import com.music.bitchord.data.settings.ThemeMode
import com.music.bitchord.ui.effects.LocalGraphicsEffects
import com.music.bitchord.data.settings.AppFont
import com.music.bitchord.data.settings.LyricsStyle
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.ShownPlayerLayout
import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.data.stats.Backup
import com.music.bitchord.playback.cache.AudioCache
import com.music.bitchord.ui.player.lyrics.LyricsStyleSample
import com.music.bitchord.ui.player.NowPlayingLayoutPicker
import com.music.bitchord.ui.player.lyricsStyleLabel
import com.music.bitchord.ui.player.nowPlayingLayoutLabel
import com.music.bitchord.ui.player.shownLayoutLabel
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

private class AppearanceSectionPrefs(
    val theme: ThemeMode,
    val accentStyle: AccentStyle,
    val appBackdropStyle: AppBackdropStyle,
    val appFont: AppFont,
    val reduceAnimation: Boolean,
    val lyricsBlur: Boolean,
    val signatureApiEnabled: Boolean,
    val signatureApiUrl: String,
    val fullBleedDetailArtwork: Boolean,
    val detailMeshBackground: Boolean,
    val nowPlayingLayout: com.music.bitchord.data.settings.NowPlayingLayout,
    val lyricsStyle: com.music.bitchord.data.settings.LyricsStyle,
    val showTotalDuration: Boolean,
    val syncedLyrics: Boolean,
    val hideLyricsPreview: Boolean,
    val lyricsSources: Set<com.music.bitchord.data.lyrics.LyricsSource>,
    val translationLanguage: String,
    val autoTranslateLyrics: Boolean,
    val autoRomanizeLyrics: Boolean,
    val swapTranslatedLyrics: Boolean,
    val partyState: androidx.compose.runtime.State<ListenTogether.State>,
) {
    val party by partyState
}

@Composable
private fun rememberAppearanceSectionPrefs(): AppearanceSectionPrefs {
    val theme by AppSettings.themeMode.collectAsStateWithLifecycle()
    val accentStyle by AppSettings.accentStyle.collectAsStateWithLifecycle()
    val appBackdropStyle by AppSettings.appBackdropStyle.collectAsStateWithLifecycle()
    val appFont by AppSettings.appFont.collectAsStateWithLifecycle()
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val lyricsBlur by AppSettings.lyricsBlur.collectAsStateWithLifecycle()
    val signatureApiEnabled by AppSettings.signatureApiEnabled.collectAsStateWithLifecycle()
    val signatureApiUrl by AppSettings.signatureApiUrl.collectAsStateWithLifecycle()
    val fullBleedDetailArtwork by AppSettings.fullBleedDetailArtwork.collectAsStateWithLifecycle()
    val detailMeshBackground by AppSettings.detailMeshBackground.collectAsStateWithLifecycle()
    val nowPlayingLayout by ShownPlayerLayout.layout.collectAsStateWithLifecycle()
    val lyricsStyle by AppSettings.lyricsStyle.collectAsStateWithLifecycle()
    val showTotalDuration by AppSettings.showTotalDuration.collectAsStateWithLifecycle()
    val syncedLyrics by AppSettings.syncedLyrics.collectAsStateWithLifecycle()
    val hideLyricsPreview by AppSettings.hideLyricsPreview.collectAsStateWithLifecycle()
    val lyricsSources by AppSettings.lyricsSources.collectAsStateWithLifecycle()
    val translationLanguage by AppSettings.translationLanguage.collectAsStateWithLifecycle()
    val autoTranslateLyrics by AppSettings.autoTranslateLyrics.collectAsStateWithLifecycle()
    val autoRomanizeLyrics by AppSettings.autoRomanizeLyrics.collectAsStateWithLifecycle()
    val swapTranslatedLyrics by AppSettings.swapTranslatedLyrics.collectAsStateWithLifecycle()
    val partyState = ListenTogether.state.collectAsStateWithLifecycle()
    return AppearanceSectionPrefs(
        theme = theme,
        accentStyle = accentStyle,
        appBackdropStyle = appBackdropStyle,
        appFont = appFont,
        reduceAnimation = reduceAnimation,
        lyricsBlur = lyricsBlur,
        signatureApiEnabled = signatureApiEnabled,
        signatureApiUrl = signatureApiUrl,
        fullBleedDetailArtwork = fullBleedDetailArtwork,
        detailMeshBackground = detailMeshBackground,
        nowPlayingLayout = nowPlayingLayout,
        lyricsStyle = lyricsStyle,
        showTotalDuration = showTotalDuration,
        syncedLyrics = syncedLyrics,
        hideLyricsPreview = hideLyricsPreview,
        lyricsSources = lyricsSources,
        translationLanguage = translationLanguage,
        autoTranslateLyrics = autoTranslateLyrics,
        autoRomanizeLyrics = autoRomanizeLyrics,
        swapTranslatedLyrics = swapTranslatedLyrics,
        partyState = partyState,
    )
}

@Composable
internal fun SettingsAppearanceSection(
    search: SettingsSearch,
    searching: Boolean,
    localOnly: Boolean,
    onOpenChoice: (SettingsChoiceKind) -> Unit,
    onEditSignatureApi: () -> Unit,
    onSpotifyCanvasAuth: () -> Unit,
    onLyricsSources: () -> Unit,
    onTranslationLanguage: () -> Unit,
) {
    val prefs = rememberAppearanceSectionPrefs()
    with(prefs) {
            SearchableSettingsGroup(search, header = stringResource(R.string.appearance)) {
                val themeTitle = stringResource(R.string.theme)
                row(themeTitle, "dark mode", "light mode") {
                    SettingsRow(icon = Icons.Rounded.Brightness4, title = themeTitle)
                    SegmentedControl(
                        options = ThemeMode.entries.map { it.localizedLabel() },
                        selectedIndex = ThemeMode.entries.indexOf(theme),
                        onSelect = { AppSettings.setThemeMode(ThemeMode.entries[it]) },
                        modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
                    )
                }
                val accentTitle = stringResource(R.string.accent_color)
                row(accentTitle, "accent", "color", "colour", "palette", "rechord", "dynamic", "monochrome") {
                    AccentStylePickerRow(
                        selected = accentStyle,
                        onSelect = AppSettings::setAccentStyle,
                    )
                }
                val backdropTitle = stringResource(R.string.app_backdrop)
                row(backdropTitle, "backdrop", "background", "gradient", "ambient", "mesh", "wash") {
                    val ambientEnabled = LocalGraphicsEffects.current.ambientChrome
                    val backdropSuppressed = appBackdropStyle != AppBackdropStyle.NONE &&
                        (theme == ThemeMode.AMOLED || accentStyle == AccentStyle.MONOCHROME || !ambientEnabled)
                    val backdropSubtitle = if (backdropSuppressed) {
                        stringResource(R.string.app_backdrop_suppressed_note)
                    } else {
                        appBackdropStyle.localizedSubtitle()
                    }
                    SettingsRow(
                        icon = SfIcons.Gradient,
                        title = backdropTitle,
                        subtitle = backdropSubtitle,
                    )
                    SegmentedControl(
                        options = AppBackdropStyle.entries.map { it.localizedLabel() },
                        selectedIndex = AppBackdropStyle.entries.indexOf(appBackdropStyle),
                        onSelect = { AppSettings.setAppBackdropStyle(AppBackdropStyle.entries[it]) },
                        modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
                    )
                }
                val keepScreenOnTitle = stringResource(R.string.keep_screen_on)
                row(keepScreenOnTitle, "awake", "sleep", "timeout", "display", "now playing", "screen") {
                    KeepScreenOnSettingsRow(keepScreenOnTitle)
                }
                val fontTitle = stringResource(R.string.font)
                row(fontTitle, "typeface", "sf pro", "legacy", "siglo") {
                    SettingsRow(
                        icon = SfIcons.Font,
                        title = fontTitle,
                        subtitle = appFont.description(),
                        value = appFont.localizedLabel(),
                        onClick = { onOpenChoice(SettingsChoiceKind.FONT) },
                    )
                }
                val reduceAnimationTitle = stringResource(R.string.reduce_animation)
                row(reduceAnimationTitle, "motion") {
                    SettingsRow(
                        icon = SfIcons.MotionPhotosOff,
                        title = reduceAnimationTitle,
                        subtitle = stringResource(R.string.reduce_animation_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = reduceAnimation,
                                onCheckedChange = AppSettings::setReduceAnimation,
                            )
                        },
                        onClick = { AppSettings.setReduceAnimation(!reduceAnimation) },
                    )
                }
                // Listed at every width: the page itself keeps the framed sleeve
                // wherever a square the window's width wouldn't fit — see
                // [ReleaseHeader].
                val fullScreenDetailCoverTitle = stringResource(R.string.full_screen_detail_cover)
                row(fullScreenDetailCoverTitle, "artwork", "album", "playlist", "cover") {
                    SettingsRow(
                        icon = SfIcons.Fullscreen,
                        title = fullScreenDetailCoverTitle,
                        subtitle = stringResource(R.string.full_screen_detail_cover_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = fullBleedDetailArtwork,
                                onCheckedChange = AppSettings::setFullBleedDetailArtwork,
                            )
                        },
                        onClick = { AppSettings.setFullBleedDetailArtwork(!fullBleedDetailArtwork) },
                    )
                }
                val detailMeshBackgroundTitle = stringResource(R.string.detail_mesh_background)
                row(detailMeshBackgroundTitle, "mesh", "artwork", "album", "artist", "gradient", "blend") {
                    SettingsRow(
                        icon = SfIcons.Gradient,
                        title = detailMeshBackgroundTitle,
                        subtitle = stringResource(R.string.detail_mesh_background_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = detailMeshBackground,
                                onCheckedChange = AppSettings::setDetailMeshBackground,
                            )
                        },
                        onClick = { AppSettings.setDetailMeshBackground(!detailMeshBackground) },
                    )
                }
                if (!localOnly) {
                    val artistSignaturesTitle = stringResource(R.string.artist_signatures)
                    row(artistSignaturesTitle, "signature", "artist", "logo") {
                        SettingsRow(
                            icon = SfIcons.Draw,
                            title = artistSignaturesTitle,
                            subtitle = stringResource(R.string.artist_signatures_subtitle),
                            trailing = {
                                IosSwitch(
                                    checked = signatureApiEnabled,
                                    onCheckedChange = AppSettings::setSignatureApiEnabled,
                                )
                            },
                            onClick = { AppSettings.setSignatureApiEnabled(!signatureApiEnabled) },
                        )
                    }
                    if (signatureApiEnabled) {
                        val signatureUrlTitle = stringResource(R.string.artist_signatures_url)
                        row(signatureUrlTitle, "signature", "api", "url", divided = false) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onEditSignatureApi)
                                    .padding(start = TEXT_INSET, end = ROW_INSET, top = 4.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = signatureApiUrl.ifBlank {
                                        stringResource(R.string.artist_signatures_unconfigured)
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.width(16.dp))
                                Chevron()
                            }
                        }
                    }
                    val homeTitle = stringResource(R.string.home)
                    row(homeTitle, "carousel", "recommendations", "shelves", "home", "trending", "quick picks") {
                        SettingsRow(
                            icon = SfIcons.AutoAwesome,
                            title = homeTitle,
                            onClick = { onOpenChoice(SettingsChoiceKind.HOME) },
                        )
                    }
                }
                val layoutTitle = stringResource(R.string.now_playing_layout)
                row(layoutTitle, "player", "skin", "vinyl", "poster", "tape deck", "tape", "reel", "default") {
                    SettingsRow(
                        icon = SfIcons.Appearance,
                        title = layoutTitle,
                        subtitle = shownLayoutLabel(nowPlayingLayout),
                        onClick = { onOpenChoice(SettingsChoiceKind.NOW_PLAYING_LAYOUT) },
                    )
                }
                if (searching) {
                    val playerThemeLabel = stringResource(R.string.player_theme)
                    row(
                        playerThemeLabel,
                        "theme", "blend", "aura", "blur", "player", "background", "backdrop",
                        "default", "vinyl", "poster", "tape deck", "speaker",
                        key = "player_theme_opt",
                    ) {
                        SettingsRow(
                            icon = SfIcons.Gradient,
                            title = playerThemeLabel,
                            subtitle = shownLayoutLabel(nowPlayingLayout),
                            onClick = { onOpenChoice(SettingsChoiceKind.NOW_PLAYING_LAYOUT) },
                        )
                    }
                    DefaultLayoutSearchRows(
                        localOnly = localOnly,
                        onSpotifyCanvasAuth = onSpotifyCanvasAuth,
                        onOpenChoice = onOpenChoice,
                    )
                    val vinylTitle = stringResource(R.string.vinyl_appearance)
                    row(vinylTitle, "vinyl", "record", "color", "finish", "disc", "pinwheel", "gold") {
                        SettingsRow(
                            icon = SfIcons.Appearance,
                            title = vinylTitle,
                            subtitle = nowPlayingLayoutLabel(NowPlayingLayout.VINYL),
                            onClick = { onOpenChoice(SettingsChoiceKind.VINYL_APPEARANCE) },
                        )
                    }
                    val vinylFullDiscTitle = stringResource(R.string.vinyl_landscape_full_disc)
                    row(vinylFullDiscTitle, "vinyl", "landscape", "full disc", "record", "centered", "rotate") {
                        SettingsRow(
                            icon = SfIcons.Album,
                            title = vinylFullDiscTitle,
                            subtitle = nowPlayingLayoutLabel(NowPlayingLayout.VINYL),
                            onClick = { onOpenChoice(SettingsChoiceKind.VINYL_LAYOUT_SETTINGS) },
                        )
                    }
                    val posterVisTitle = stringResource(R.string.poster_visualizer)
                    row(posterVisTitle, "poster", "visualizer", "bars", "equalizer", "spectrum") {
                        SettingsRow(
                            icon = SfIcons.Appearance,
                            title = posterVisTitle,
                            subtitle = nowPlayingLayoutLabel(NowPlayingLayout.POSTER),
                            onClick = { onOpenChoice(SettingsChoiceKind.POSTER_LAYOUT_SETTINGS) },
                        )
                    }
                    TapeDeckSearchRows(onOpenChoice)
                    SpeakerSearchRows(onOpenChoice)
                    val posterInteractiveLyricsTitle = stringResource(R.string.poster_interactive_lyrics)
                    row(posterInteractiveLyricsTitle, "poster", "interactive", "lyrics", "animated", "spotlight") {
                        SettingsRow(
                            icon = SfIcons.AutoAwesome,
                            title = posterInteractiveLyricsTitle,
                            subtitle = nowPlayingLayoutLabel(NowPlayingLayout.POSTER),
                            onClick = { onOpenChoice(SettingsChoiceKind.POSTER_LAYOUT_SETTINGS) },
                        )
                    }
                    if (AppSettings.posterInteractiveLyrics.collectAsStateWithLifecycle().value) {
                        val posterWordZoomTitle = stringResource(R.string.poster_word_zoom)
                        row(posterWordZoomTitle, "poster", "word", "zoom", "lyrics", "interactive", "scale") {
                            SettingsRow(
                                icon = SfIcons.AutoAwesome,
                                title = posterWordZoomTitle,
                                subtitle = nowPlayingLayoutLabel(NowPlayingLayout.POSTER),
                                onClick = { onOpenChoice(SettingsChoiceKind.POSTER_LAYOUT_SETTINGS) },
                            )
                        }
                    }
                    if (!localOnly) {
                        val posterAnimatedArtworkTitle = stringResource(R.string.poster_animated_artwork)
                        row(posterAnimatedArtworkTitle, "poster", "animated", "motion", "artwork", "canvas", "spotify") {
                            SettingsRow(
                                icon = SfIcons.AutoAwesome,
                                title = posterAnimatedArtworkTitle,
                                subtitle = nowPlayingLayoutLabel(NowPlayingLayout.POSTER),
                                onClick = { onOpenChoice(SettingsChoiceKind.POSTER_LAYOUT_SETTINGS) },
                            )
                        }
                    }
                    HideVolumeBarSearchRows(onOpenChoice)
                }
                val showTotalDurationTitle = stringResource(R.string.show_total_duration)
                row(showTotalDurationTitle, "seek bar", "remaining time", "duration", "song length") {
                    SettingsRow(
                        icon = SfIcons.Clock,
                        title = showTotalDurationTitle,
                        subtitle = stringResource(R.string.show_total_duration_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = showTotalDuration,
                                onCheckedChange = AppSettings::setShowTotalDuration,
                            )
                        },
                        onClick = { AppSettings.setShowTotalDuration(!showTotalDuration) },
                    )
                }
                val syncedLyricsTitle = stringResource(R.string.synced_lyrics)
                // Carries the keywords of the rows that only appear once it is on,
                // so searching "lrclib" or "translation" while off still finds the toggle.
                row(syncedLyricsTitle, "lyrics", "translation", "lrclib", "poster") {
                    SettingsRow(
                        icon = SfIcons.Notes,
                        title = syncedLyricsTitle,
                        subtitle = stringResource(R.string.synced_lyrics_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = syncedLyrics,
                                onCheckedChange = AppSettings::setSyncedLyrics,
                            )
                        },
                        onClick = { AppSettings.setSyncedLyrics(!syncedLyrics) },
                    )
                }
                if (syncedLyrics) {
                    val hideLyricsTitle = stringResource(R.string.hide_lyrics_preview)
                    row(hideLyricsTitle, "lyrics", "hide", "preview") {
                        SettingsRow(
                            icon = SfIcons.VisibilityOff,
                            title = hideLyricsTitle,
                            subtitle = stringResource(R.string.hide_lyrics_preview_subtitle),
                            trailing = {
                                IosSwitch(
                                    checked = hideLyricsPreview,
                                    onCheckedChange = AppSettings::setHideLyricsPreview,
                                )
                            },
                            onClick = { AppSettings.setHideLyricsPreview(!hideLyricsPreview) },
                        )
                    }
                }
                val lyricsStyleTitle = stringResource(R.string.lyrics_style)
                row(lyricsStyleTitle, "lyrics", "motion", "karaoke") {
                    SettingsRow(
                        icon = SfIcons.MusicNote,
                        title = lyricsStyleTitle,
                        subtitle = lyricsStyleLabel(lyricsStyle),
                        onClick = { onOpenChoice(SettingsChoiceKind.LYRICS_STYLE) },
                    )
                }
                // Nothing to choose between while the feature is off, and the
                // sources are third-party services being reached on the user's
                // connection — which is the part worth being able to narrow.
                if (syncedLyrics) {
                    val lyricsBlurTitle = stringResource(R.string.blur_unfocused_lyrics)
                    row(lyricsBlurTitle, "lyrics", "blur") {
                        SettingsRow(
                            icon = SfIcons.BlurOn,
                            title = lyricsBlurTitle,
                            subtitle = stringResource(R.string.blur_unfocused_lyrics_subtitle),
                            trailing = {
                                IosSwitch(
                                    checked = lyricsBlur,
                                    onCheckedChange = AppSettings::setLyricsBlur,
                                )
                            },
                            onClick = { AppSettings.setLyricsBlur(!lyricsBlur) },
                        )
                    }
                    val lyricsSourcesTitle = stringResource(R.string.lyrics_sources)
                    row(lyricsSourcesTitle, "lyrics", "lrclib") {
                        SettingsRow(
                            icon = SfIcons.Language,
                            title = lyricsSourcesTitle,
                            subtitle = lyricsSources
                                .sortedBy { it.ordinal }
                                .joinToString(", ") { it.label }
                                .ifEmpty { stringResource(R.string.no_lyrics_sources_enabled) },
                            trailing = { Chevron() },
                            onClick = onLyricsSources,
                        )
                    }
                    val translationLanguageTitle = stringResource(R.string.translation_language)
                    row(translationLanguageTitle, "lyrics", "translate") {
                        SettingsRow(
                            icon = SfIcons.Translate,
                            title = translationLanguageTitle,
                            subtitle = if (translationLanguage.isBlank()) {
                                stringResource(R.string.translation_language_subtitle)
                            } else {
                                translationLanguageName(
                                    translationLanguage,
                                    AppCompatDelegate.getApplicationLocales().get(0) ?: Locale.getDefault(),
                                )
                            },
                            trailing = { Chevron() },
                            onClick = onTranslationLanguage,
                        )
                    }
                    val autoTranslateTitle = stringResource(R.string.auto_translate_lyrics)
                    row(autoTranslateTitle, "lyrics", "translate", "translation", "auto") {
                        SettingsRow(
                            icon = SfIcons.Language,
                            title = autoTranslateTitle,
                            subtitle = stringResource(R.string.auto_translate_lyrics_subtitle),
                            trailing = {
                                IosSwitch(
                                    checked = autoTranslateLyrics,
                                    onCheckedChange = AppSettings::setAutoTranslateLyrics,
                                )
                            },
                            onClick = { AppSettings.setAutoTranslateLyrics(!autoTranslateLyrics) },
                        )
                    }
                    val autoRomanizeTitle = stringResource(R.string.auto_romanize_lyrics)
                    row(autoRomanizeTitle, "lyrics", "romanize", "pronunciation") {
                        SettingsRow(
                            icon = SfIcons.Language,
                            title = autoRomanizeTitle,
                            subtitle = stringResource(R.string.auto_romanize_lyrics_subtitle),
                            trailing = {
                                IosSwitch(
                                    checked = autoRomanizeLyrics,
                                    onCheckedChange = AppSettings::setAutoRomanizeLyrics,
                                )
                            },
                            onClick = { AppSettings.setAutoRomanizeLyrics(!autoRomanizeLyrics) },
                        )
                    }
                    val swapTranslatedTitle = stringResource(R.string.swap_translated_lyrics)
                    row(swapTranslatedTitle, "lyrics", "swap", "translated", "romanized", "original", "primary") {
                        SettingsRow(
                            icon = SfIcons.Language,
                            title = swapTranslatedTitle,
                            subtitle = stringResource(R.string.swap_translated_lyrics_subtitle),
                            trailing = {
                                IosSwitch(
                                    checked = swapTranslatedLyrics,
                                    onCheckedChange = AppSettings::setSwapTranslatedLyrics,
                                )
                            },
                            onClick = { AppSettings.setSwapTranslatedLyrics(!swapTranslatedLyrics) },
                        )
                    }
                }
                val appIconTitle = stringResource(R.string.app_icon)
                row(appIconTitle, "icon", "launcher", "logo") {
                    val context = LocalContext.current
                    var selectedIcon by remember { mutableStateOf(AppIcon.current(context)) }
                    SettingsRow(icon = SfIcons.Apps, title = appIconTitle)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AppIcon.entries.forEach { option ->
                            val selected = option == selectedIcon
                            Column(
                                modifier = Modifier
                                    .width(84.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .then(
                                        if (selected) {
                                            Modifier
                                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                                                .border(
                                                    1.5.dp,
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                                                    RoundedCornerShape(16.dp),
                                                )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable {
                                        if (selectedIcon != option) {
                                            selectedIcon = option
                                            AppIcon.apply(context, option)
                                        }
                                    }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                // A glass/neon foreground holds the finished icon in its own shape on the
                                // central 72 of 108 dp: drawing natively at 96 dp inside a clipped 64 dp box
                                // keeps full bitmap sharpness without downscaling then stretching 1.5x.
                                val preview = option.previewRes
                                if (preview == null) {
                                    AndroidView(
                                        factory = { ctx ->
                                            android.widget.ImageView(ctx).apply {
                                                setImageResource(option.iconRes)
                                            }
                                        },
                                        update = { it.setImageResource(option.iconRes) },
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(RoundedCornerShape(18.dp)),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clipToBounds(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Image(
                                            painter = painterResource(preview),
                                            contentDescription = null,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.requiredSize(96.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(option.labelRes),
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                    }
                }
            }

    }
}

@Composable
private fun SettingsGroupScope.DefaultLayoutSearchRows(
    localOnly: Boolean,
    onSpotifyCanvasAuth: () -> Unit,
    onOpenChoice: (SettingsChoiceKind) -> Unit,
) {
    val defaultLabel = nowPlayingLayoutLabel(NowPlayingLayout.DEFAULT)
    val defaultOptions = buildList {
        add(R.string.full_screen_cover_art to listOf("artwork", "cover", "player", "default"))
        add(R.string.native_aspect_cover_art to listOf("artwork", "cover", "aspect", "ratio", "native", "scale", "square", "player", "default"))
        add(R.string.player_theme to listOf("theme", "player", "default"))
        add(R.string.seekbar_style to listOf("seek bar", "progress bar", "slider", "style", "default"))
        if (!localOnly) {
            add(R.string.animated_cover_art to listOf("canvas", "video", "spotify", "default"))
            add(R.string.integrate_spotify_canvas to listOf("spotify", "canvas", "default"))
            add(R.string.animated_cover_cellular to listOf("canvas", "cellular", "mobile data", "default"))
            add(R.string.spotify_canvas_auto_hide to listOf("spotify", "canvas", "auto hide", "default"))
        }
    }
    for ((option, keywords) in defaultOptions) {
        key(option) {
            val label = stringResource(option)
            row(
                label,
                *keywords.toTypedArray(),
                key = "default_layout_opt_$option",
            ) {
                SettingsRow(
                    icon = SfIcons.Appearance,
                    title = label,
                    subtitle = defaultLabel,
                    onClick = {
                        if (option == R.string.integrate_spotify_canvas) {
                            onSpotifyCanvasAuth()
                        } else {
                            onOpenChoice(SettingsChoiceKind.DEFAULT_LAYOUT_SETTINGS)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun SettingsGroupScope.HideVolumeBarSearchRows(
    onOpenChoice: (SettingsChoiceKind) -> Unit,
) {
    val label = stringResource(R.string.hide_volume_bar)
    for ((layout, page) in listOf(
        NowPlayingLayout.DEFAULT to SettingsChoiceKind.DEFAULT_LAYOUT_SETTINGS,
        NowPlayingLayout.VINYL to SettingsChoiceKind.VINYL_LAYOUT_SETTINGS,
        NowPlayingLayout.POSTER to SettingsChoiceKind.POSTER_LAYOUT_SETTINGS,
        NowPlayingLayout.TAPE_DECK to SettingsChoiceKind.TAPE_DECK_LAYOUT_SETTINGS,
        NowPlayingLayout.SPEAKER to SettingsChoiceKind.SPEAKER_LAYOUT_SETTINGS,
        NowPlayingLayout.SPECTRUM to SettingsChoiceKind.SPECTRUM_LAYOUT_SETTINGS,
    )) {
        key(layout) {
            val skin = nowPlayingLayoutLabel(layout)
            row(
                label,
                skin,
                "$label $skin",
                "$skin $label",
                "volume",
                key = "hide_volume_bar_${layout.name}",
            ) {
                SettingsRow(
                    icon = SfIcons.VolumeOff,
                    title = label,
                    subtitle = skin,
                    onClick = { onOpenChoice(page) },
                )
            }
        }
    }
}

@Composable
private fun SettingsGroupScope.SpeakerSearchRows(onOpenChoice: (SettingsChoiceKind) -> Unit) {
    val speakerLabel = nowPlayingLayoutLabel(NowPlayingLayout.SPEAKER)
    for (titleRes in listOf(R.string.speaker_appearance, R.string.speaker_show_whole, R.string.speaker_move_with_music)) {
        key(titleRes) {
            val title = stringResource(titleRes)
            row(
                title, "speaker", "cone", "woofer", "bass", "beat", "driver", "whole", "full", "screen",
                key = "speaker_opt_$titleRes",
            ) {
                SettingsRow(
                    icon = SfIcons.Appearance,
                    title = title,
                    subtitle = speakerLabel,
                    onClick = { onOpenChoice(SettingsChoiceKind.SPEAKER_APPEARANCE) },
                )
            }
        }
    }
}

@Composable
private fun SettingsGroupScope.TapeDeckSearchRows(onOpenChoice: (SettingsChoiceKind) -> Unit) {
    val wholeReels by AppSettings.tapeDeckWholeReels.collectAsStateWithLifecycle()
    val tapeDeckLabel = nowPlayingLayoutLabel(NowPlayingLayout.TAPE_DECK)
    val items = buildList {
        add(R.string.tape_deck_appearance to SettingsChoiceKind.TAPE_DECK_APPEARANCE)
        add(R.string.tape_deck_whole_reels to SettingsChoiceKind.TAPE_DECK_LAYOUT_SETTINGS)
        if (wholeReels) {
            add(R.string.tape_deck_reels_level to SettingsChoiceKind.TAPE_DECK_LAYOUT_SETTINGS)
        }
    }
    for ((titleRes, page) in items) {
        key(titleRes) {
            val title = stringResource(titleRes)
            row(
                title,
                "tape deck",
                "tape",
                "reel",
                "reels",
                "finish",
                "whole",
                "cover",
                key = "tape_deck_opt_$titleRes",
            ) {
                SettingsRow(
                    icon = SfIcons.Appearance,
                    title = title,
                    subtitle = tapeDeckLabel,
                    onClick = { onOpenChoice(page) },
                )
            }
        }
    }
}

@Composable
private fun AppBackdropStyle.localizedLabel(): String = stringResource(
    when (this) {
        AppBackdropStyle.AMBIENT_MESH -> R.string.app_backdrop_ambient
        AppBackdropStyle.GRADIENT -> R.string.app_backdrop_gradient
        AppBackdropStyle.NONE -> R.string.app_backdrop_none
    },
)

@Composable
private fun AppBackdropStyle.localizedSubtitle(): String = stringResource(
    when (this) {
        AppBackdropStyle.AMBIENT_MESH -> R.string.app_backdrop_subtitle_ambient
        AppBackdropStyle.GRADIENT -> R.string.app_backdrop_subtitle_gradient
        AppBackdropStyle.NONE -> R.string.app_backdrop_subtitle_none
    },
)
