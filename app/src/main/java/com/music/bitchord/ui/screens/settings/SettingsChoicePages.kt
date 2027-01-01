package com.music.bitchord.ui.screens.settings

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
import com.music.bitchord.ui.components.chrome.LocalStartRailClearance
import com.music.bitchord.ui.components.glass.resolveSideBySideChrome
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.core.os.LocaleListCompat
import com.music.bitchord.data.LocaleTags
import com.music.bitchord.data.lyrics.translationLanguageName
import com.music.bitchord.ui.components.SUPPORTED_LANGUAGES
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.music.bitchord.ui.components.glass.ReChordPrimaryButton
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.music.bitchord.data.SecureDns
import com.music.bitchord.data.SecureDnsMode
import com.music.bitchord.ui.components.glass.ReChordGlassTextField
import com.music.bitchord.ui.components.glass.rechordGlassCard
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import com.music.bitchord.ui.components.chrome.IosSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.music.bitchord.data.model.HomeSections
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import com.music.bitchord.data.settings.AutomixStylePreset
import com.music.bitchord.R
import com.music.bitchord.data.sources.DeviceCodecs
import com.music.bitchord.data.settings.AudioQuality
import com.music.bitchord.data.settings.DownloadQuality
import com.music.bitchord.data.settings.ThemeMode
import com.music.bitchord.data.settings.AppFont
import com.music.bitchord.data.settings.LyricsStyle
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.ShownPlayerLayout
import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.data.settings.SeekbarStyle
import com.music.bitchord.data.stats.Backup
import com.music.bitchord.playback.cache.AudioCache
import com.music.bitchord.ui.player.lyrics.LyricsStyleSample
import com.music.bitchord.ui.player.NowPlayingLayoutPicker
import com.music.bitchord.ui.player.PlayerLayoutChoice
import com.music.bitchord.ui.player.rememberLayoutPreviewCache
import com.music.bitchord.ui.player.lyricsStyleLabel
import com.music.bitchord.ui.player.nowPlayingLayoutLabel
import com.music.bitchord.ui.player.VinylAppearanceEditor
import com.music.bitchord.ui.player.SpeakerAppearanceEditor
import com.music.bitchord.ui.player.TapeDeckAppearanceEditor
import com.music.bitchord.ui.player.fullBleedArtworkAvailable
import com.music.bitchord.data.AppDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import java.util.Locale
import com.music.bitchord.ui.screens.detail.PlayCircle
import com.music.bitchord.ui.screens.local.label
import com.music.bitchord.ui.screens.local.localizedLabel
import com.music.bitchord.ui.screens.localizedLabel


@Composable
private fun HomeSectionSettings() {
    val overrides by AppSettings.homeSectionOverrides.collectAsStateWithLifecycle()
    val catalog by AppSettings.homeShelfCatalog.collectAsStateWithLifecycle()
    val featured = linkedMapOf(
        HomeSections.CAROUSEL to stringResource(R.string.home_show_carousel),
        HomeSections.CONTINUE to stringResource(R.string.home_continue_listening),
        HomeSections.RELEASE to stringResource(R.string.home_new_from_artists),
        HomeSections.SONG to stringResource(R.string.home_song_recommendations),
        HomeSections.ARTIST to stringResource(R.string.home_artist_recommendations),
    )
    val shelves = linkedMapOf(
        HomeSections.FLOW to stringResource(R.string.home_flow),
        HomeSections.SPEED_DIAL to stringResource(R.string.home_speed_dial),
        HomeSections.RECENTS to stringResource(R.string.home_recently_played),
        HomeSections.EXPLORE to stringResource(R.string.explore),
        HomeSections.RADIO to stringResource(R.string.radio),
        HomeSections.QUICK_PICKS to stringResource(R.string.shelf_quick_picks),
        HomeSections.MOODS to stringResource(R.string.find_your_mood),
        HomeSections.TOP_SONGS to stringResource(R.string.top_songs),
        HomeSections.TRENDING to stringResource(R.string.home_trending),
    )
    catalog.entries.sortedBy { it.value.lowercase(Locale.ROOT) }.forEach { (key, title) ->
        shelves.putIfAbsent(key, title)
    }
    HomeSectionSwitches(stringResource(R.string.home_featured_carousel), featured, overrides)
    HomeSectionSwitches(stringResource(R.string.home_shelves), shelves, overrides)
}

@Composable
private fun HomeSectionSwitches(title: String, sections: Map<String, String>, overrides: Map<String, Boolean>) {
    SettingsGroup(header = title) {
        sections.entries.forEachIndexed { index, (key, label) ->
            if (index > 0) RowDivider()
            val checked = HomeSections.visible(key, overrides)
            val sectionIcon = when (key) {
                HomeSections.CAROUSEL -> SfIcons.Appearance
                HomeSections.CONTINUE -> SfIcons.PlayCircle
                HomeSections.RELEASE -> SfIcons.AutoAwesome
                HomeSections.SONG -> SfIcons.MusicNote
                HomeSections.ARTIST -> SfIcons.Artist
                HomeSections.FLOW -> SfIcons.AutoAwesome
                HomeSections.SPEED_DIAL -> SfIcons.Apps
                HomeSections.RECENTS -> SfIcons.History
                HomeSections.EXPLORE -> SfIcons.Apps
                HomeSections.RADIO -> SfIcons.Radio
                HomeSections.QUICK_PICKS -> SfIcons.PlaylistPlay
                HomeSections.MOODS -> SfIcons.Label
                HomeSections.TOP_SONGS -> SfIcons.BarChart
                HomeSections.TRENDING -> SfIcons.ShowChart
                else -> SfIcons.LibraryMusic
            }
            SettingsRow(
                icon = sectionIcon,
                title = label,
                titleMaxLines = Int.MAX_VALUE,
                trailing = { IosSwitch(checked = checked, onCheckedChange = { AppSettings.setHomeSectionVisible(key, it) }) },
                onClick = { AppSettings.setHomeSectionVisible(key, !checked) },
            )
        }
    }
}

/** The main page's list of categories: a glyph and a name each, and a chevron into it. */
@Composable
internal fun SettingsCategoryList(
    localOnly: Boolean = false,
    onAppLanguage: () -> Unit = {},
    onOpen: (SettingsCategory) -> Unit,
) {
    val visibleCategories = SettingsCategory.entries.filterNot { category ->
        category == SettingsCategory.USB_DAC_AUDIO ||
            category == SettingsCategory.LANGUAGE ||
            (localOnly && (category == SettingsCategory.DOWNLOADS || category == SettingsCategory.CONTENT_PREFERENCES))
    }
    SettingsGroup {
        var first = true
        visibleCategories.forEach { category ->
            if (category == SettingsCategory.CREDITS) {
                if (!first) RowDivider()
                first = false
                val selectedLanguage = AppCompatDelegate.getApplicationLocales().get(0)?.toLanguageTag()
                    ?: Locale.getDefault().toLanguageTag()
                SettingsRow(
                    icon = SfIcons.Language,
                    title = stringResource(R.string.app_language),
                    subtitle = stringResource(languageDisplayNameRes(selectedLanguage)),
                    onClick = onAppLanguage,
                )
            }
            if (!first) RowDivider()
            first = false
            SettingsRow(
                icon = category.icon,
                title = stringResource(category.title),
                selected = LocalSelectedSettingsCategory.current == category,
                onClick = { onOpen(category) },
            )
        }
    }
}

private const val SUPPORT_DEVELOPER_URL = "https://buymeacoffee.com/dabestakoh"
private const val REPO_URL = "https://github.com/dabestakoh/ReChord"
private const val LICENSE_URL = "$REPO_URL/blob/main/LICENSE"
private const val NOTICE_URL = "$REPO_URL/blob/main/NOTICE"

@Composable
internal fun SettingsColophon(version: String, onOpenCredits: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    val creditsLabel = stringResource(R.string.credits)
    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = MaterialTheme.colorScheme.primary,
            textDecoration = TextDecoration.Underline,
        ),
    )
    val safeOpen: (LinkAnnotation) -> Unit = { link ->
        (link as? LinkAnnotation.Url)?.url?.let { url ->
            runCatching { uriHandler.openUri(url) }
        }
    }
    Text(
        text = buildAnnotatedString {
            val build = com.music.bitchord.BuildConfig.BUILD_NUMBER
            append("ReChord $version${if (build.isEmpty()) "" else " (b$build)"}  ·  ")
            withLink(LinkAnnotation.Url(REPO_URL, linkStyles, safeOpen)) { append("GitHub") }
            append("  ·  ")
            withLink(LinkAnnotation.Url(LICENSE_URL, linkStyles, safeOpen)) { append("GPL-3.0") }
            append("  ·  ")
            withLink(LinkAnnotation.Clickable("credits", linkStyles) { onOpenCredits() }) { append(creditsLabel) }
        },
        style = MaterialTheme.typography.labelSmall.copy(lineHeight = 20.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = GROUP_INSET, end = GROUP_INSET, top = 24.dp, bottom = 8.dp),
    )
}

@Composable
internal fun CreditsSearchGroup(search: SettingsSearch, onOpenSection: (SettingsCategory) -> Unit) {
    SearchableSettingsGroup(search) {
        val creditsTitle = stringResource(R.string.credits)
        row(creditsTitle, "license", "gpl", "open source", "notice", "attribution", "bitchord", "mochy", "auris") {
            SettingsRow(
                icon = SfIcons.Groups,
                title = creditsTitle,
                onClick = { onOpenSection(SettingsCategory.CREDITS) },
            )
        }
    }
}

@Composable
internal fun SupportDeveloperGroup(search: SettingsSearch) {
    val uriHandler = LocalUriHandler.current
    SearchableSettingsGroup(search) {
        val title = stringResource(R.string.support_developer)
        row(title, "support", "developer", "coffee", "buy me a coffee", "donate", "tip") {
            SettingsRow(
                icon = SfIcons.Heart,
                title = title,
                subtitle = stringResource(R.string.support_developer_subtitle),
                onClick = { runCatching { uriHandler.openUri(SUPPORT_DEVELOPER_URL) } },
            )
        }
    }
}

@Composable
internal fun StorageSettingsSection(
    search: SettingsSearch,
    localOnly: Boolean,
    cacheLimitBytes: Long,
    showCacheFolder: Boolean,
    onRequestClearSongCache: () -> Unit,
) {
    val context = LocalContext.current
    val cacheRevision by AudioCache.contentsChanged.collectAsStateWithLifecycle()
    val hasCachedSongs by produceState(initialValue = false, localOnly, cacheRevision) {
        value = if (localOnly) {
            withContext(Dispatchers.IO) { AudioCache.hasCachedData() }
        } else {
            true
        }
    }
    val cacheUnlimited = cacheLimitBytes == AppSettings.UNLIMITED_CACHE_LIMIT_BYTES
    val cacheLimitMb = if (cacheUnlimited) CACHE_UNLIMITED_STOP_MB else (cacheLimitBytes / (1024 * 1024)).toInt()
    val unlimitedLabel = stringResource(R.string.song_cache_unlimited)
    val cacheLimitLabel = if (cacheUnlimited) unlimitedLabel else formatCacheSize(cacheLimitMb)
    SearchableSettingsGroup(search, header = stringResource(R.string.storage)) {
        if (!localOnly) {
            val showCacheFolderTitle = stringResource(R.string.show_cache_folder)
            row(showCacheFolderTitle, "cache", "cached songs", "library", "folder") {
                SettingsRow(
                    icon = SfIcons.Cached,
                    title = showCacheFolderTitle,
                    subtitle = stringResource(R.string.show_cache_folder_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = showCacheFolder,
                            onCheckedChange = AppSettings::setShowCacheFolder,
                        )
                    },
                    onClick = { AppSettings.setShowCacheFolder(!showCacheFolder) },
                )
            }
            val songCacheLimitTitle = stringResource(R.string.song_cache_limit)
            row(songCacheLimitTitle, "cache", "space", "unlimited") {
                SliderRow(
                    icon = SfIcons.Storage,
                    title = songCacheLimitTitle,
                    subtitle = when {
                        cacheUnlimited -> stringResource(R.string.song_cache_unlimited_subtitle)
                        cacheLimitMb > CACHE_WARNING_MB ->
                            stringResource(R.string.song_cache_large_subtitle, cacheLimitLabel)
                        else -> stringResource(R.string.song_cache_limit_subtitle)
                    },
                    value = cacheLimitLabel,
                    sliderValue = cacheLimitMb.toFloat(),
                    onSliderValue = {
                        AppSettings.setAudioCacheLimitBytes(it.roundToInt().toLong() * 1024 * 1024)
                    },
                    valueRange = (AppSettings.DEFAULT_CACHE_LIMIT_BYTES / (1024 * 1024)).toFloat()..
                        CACHE_UNLIMITED_STOP_MB.toFloat(),
                    steps = 19,
                )
            }
        }
        if (!localOnly || hasCachedSongs) {
            val clearSongCacheTitle = stringResource(R.string.clear_song_cache)
            row(clearSongCacheTitle, "cache", "free space") {
                SettingsRow(
                    icon = SfIcons.DeleteSweep,
                    title = clearSongCacheTitle,
                    subtitle = stringResource(R.string.clear_song_cache_subtitle),
                    onClick = onRequestClearSongCache,
                )
            }
        }
        val clearImageCacheTitle = stringResource(R.string.clear_image_cache)
        row(clearImageCacheTitle, "cache", "artwork", "free space") {
            SettingsRow(
                icon = SfIcons.DeleteSweep,
                title = clearImageCacheTitle,
                subtitle = stringResource(R.string.clear_image_cache_subtitle),
                onClick = {
                    val loader = SingletonImageLoader.get(context)
                    loader.memoryCache?.clear()
                    loader.diskCache?.clear()
                    com.music.bitchord.ui.player.LayoutPreviewDiskCache.clearAllAsync(context)
                    Toast.makeText(context, context.getString(R.string.image_cache_cleared), Toast.LENGTH_SHORT).show()
                },
            )
        }
    }
}

/**
 * One of [SettingsChoiceKind]'s settings as a page: its options in a card,
 * the one in force ticked, and what the choice is about in the footer. A pick
 * is saved at once and [onChosen] then leaves the page, as the drawer this
 * replaces closed on one.
 */
@Composable
fun SettingsChoicePage(
    choice: SettingsChoiceKind,
    onChosen: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    currentArtwork: String? = null,
    windowWidth: Dp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp,
    windowHeight: Dp = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp,
    onOpenChoice: (SettingsChoiceKind) -> Unit = {},
    onOpenLayoutAppearance: (layoutKey: String) -> Unit = {},
    onSpotifyCanvasAuth: () -> Unit = {},
) {
    // The vinyl editor, and the skin picker in landscape, keep their preview on
    // screen and scroll their own options, so the page around them must not.
    val appMode by AppSettings.appMode.collectAsStateWithLifecycle()
    val localOnly = appMode == com.music.bitchord.data.settings.AppMode.LOCAL_ONLY
    val railActive = LocalStartRailClearance.current > 0.dp
    val landscapeWindow = railActive || resolveSideBySideChrome(windowWidth.value, windowHeight.value)
    val editorPage = choice == SettingsChoiceKind.VINYL_APPEARANCE || choice == SettingsChoiceKind.TAPE_DECK_APPEARANCE ||
        choice == SettingsChoiceKind.SPEAKER_APPEARANCE
    val fixedPage = editorPage || (
        landscapeWindow && choice in listOf(
            SettingsChoiceKind.NOW_PLAYING_LAYOUT,
            SettingsChoiceKind.DEFAULT_LAYOUT_SETTINGS,
            SettingsChoiceKind.VINYL_LAYOUT_SETTINGS,
            SettingsChoiceKind.POSTER_LAYOUT_SETTINGS,
            SettingsChoiceKind.TAPE_DECK_LAYOUT_SETTINGS,
            SettingsChoiceKind.SPEAKER_LAYOUT_SETTINGS,
        )
        )
    val pageScroll = rememberScrollState()
    // In landscape the tabs and mini player share one row, so a fixed page
    // reserves only that much instead of the scrolling pages' deeper clearance.
    val pagePadding = if (editorPage && !landscapeWindow) {
        val direction = LocalLayoutDirection.current
        PaddingValues(
            start = contentPadding.calculateStartPadding(direction),
            top = contentPadding.calculateTopPadding(),
            end = contentPadding.calculateEndPadding(direction),
            bottom = 0.dp,
        )
    } else if (fixedPage && landscapeWindow && !railActive) {
        val direction = LocalLayoutDirection.current
        val oneRow = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 96.dp
        PaddingValues(
            start = contentPadding.calculateStartPadding(direction),
            top = contentPadding.calculateTopPadding(),
            end = contentPadding.calculateEndPadding(direction),
            bottom = minOf(contentPadding.calculateBottomPadding(), oneRow),
        )
    } else contentPadding
    Column(
        modifier
            .fillMaxWidth()
            .then(if (fixedPage) Modifier.fillMaxHeight() else Modifier.verticalScroll(pageScroll))
            .padding(pagePadding),
    ) {
        // A short fixed page gives its title's room to the preview.
        if (!fixedPage || windowHeight >= 480.dp) SettingsPageTitle(stringResource(choice.title))
        when (choice) {
            SettingsChoiceKind.AUDIO_QUALITY_WIFI, SettingsChoiceKind.AUDIO_QUALITY_CELLULAR -> {
                val wifi = choice == SettingsChoiceKind.AUDIO_QUALITY_WIFI
                val wifiQuality by AppSettings.audioQualityWifi.collectAsStateWithLifecycle()
                val cellularQuality by AppSettings.audioQualityCellular.collectAsStateWithLifecycle()
                ChoiceGroup(
                    // Best first — the option most people want shouldn't be last.
                    options = AudioQuality.entries.reversed(),
                    selected = if (wifi) wifiQuality else cellularQuality,
                    label = { it.settingsLocalizedLabel() },
                    detail = { stringResource(R.string.quality_hourly, it.detail, it.hourly) },
                    footer = stringResource(
                        R.string.audio_quality_connection,
                        stringResource(if (wifi) R.string.wifi else R.string.mobile_data).lowercase(Locale.getDefault()),
                    ),
                ) { quality ->
                    // Writes the one ceiling being edited and nothing else —
                    // which sources a rung consults is read per stream off the
                    // connection in force; see [AudioQuality.permits].
                    if (wifi) AppSettings.setAudioQualityWifi(quality) else AppSettings.setAudioQualityCellular(quality)
                    onChosen()
                }
            }

            // Priced per track rather than per hour, unlike the streaming
            // ceilings: a stream is paid for again on every replay, a download
            // once. Same list, different question.
            SettingsChoiceKind.DOWNLOAD_QUALITY -> {
                val selected by AppSettings.downloadQuality.collectAsStateWithLifecycle()
                ChoiceGroup(
                    options = DownloadQuality.entries.reversed(),
                    selected = selected,
                    label = { it.localizedLabel() },
                    detail = { stringResource(R.string.quality_per_track, it.detail, it.perTrack) },
                    footer = stringResource(R.string.download_quality_dialog_subtitle),
                ) { quality ->
                    AppSettings.setDownloadQuality(quality)
                    onChosen()
                }
            }

            SettingsChoiceKind.DOWNLOAD_SAVE_TO -> {
                DownloadSaveToChoicePage(onChosen = onChosen)
            }

            SettingsChoiceKind.DOWNLOAD_TEMPLATE -> {
                DownloadTemplateEditorPage(isPlaylist = false, onSaved = onChosen)
            }

            SettingsChoiceKind.DOWNLOAD_PLAYLIST_TEMPLATE -> {
                DownloadTemplateEditorPage(isPlaylist = true, onSaved = onChosen)
            }

            SettingsChoiceKind.AUTOMIX -> {
                AutomixSettingsPage(onOpenChoice = onOpenChoice)
            }

            SettingsChoiceKind.AUTOMIX_PERFORMANCE -> {
                val selected by AppSettings.automixPerformanceMode.collectAsStateWithLifecycle()
                ChoiceGroup(
                    options = AutomixPerformanceMode.entries,
                    selected = selected,
                    label = { it.localizedLabel() },
                    detail = {
                        stringResource(
                            when (it) {
                                AutomixPerformanceMode.EFFICIENT -> R.string.automix_mode_efficient_subtitle
                                AutomixPerformanceMode.BALANCED -> R.string.automix_mode_balanced_subtitle
                                AutomixPerformanceMode.PERFORMANCE -> R.string.automix_mode_performance_subtitle
                            },
                        )
                    },
                    preview = { mode -> AutomixPerformancePreview(mode = mode, compact = true) },
                    footer = stringResource(R.string.automix_performance_warning),
                ) { mode ->
                    AppSettings.setAutomixPerformanceMode(mode)
                    onChosen()
                }
            }

            SettingsChoiceKind.AUTOMIX_STYLE -> {
                val selected by AppSettings.automixStylePreset.collectAsStateWithLifecycle()
                val smartFade by AppSettings.smartFadeEnabled.collectAsStateWithLifecycle()
                val bitPerfectReady by BitPerfectOutput.ready.collectAsStateWithLifecycle()
                val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
                val stylePreviewPhase = rememberAutomixPreviewPhase(
                    active = smartFade && !bitPerfectReady && !reduceAnimation,
                )
                ChoiceGroup(
                    options = AutomixStylePreset.entries,
                    selected = selected,
                    label = { it.localizedLabel() },
                    detail = {
                        stringResource(
                            when (it) {
                                AutomixStylePreset.AUTO -> R.string.automix_style_auto_subtitle
                                AutomixStylePreset.SMOOTH -> R.string.automix_style_smooth_subtitle
                                AutomixStylePreset.RISE -> R.string.automix_style_rise_subtitle
                                AutomixStylePreset.CLUB_BLEND -> R.string.automix_style_club_blend_subtitle
                                AutomixStylePreset.FADE -> R.string.automix_style_fade_subtitle
                            },
                        )
                    },
                    preview = { preset ->
                        AutomixStylePreview(
                            preset = preset,
                            phase = stylePreviewPhase,
                            compact = true,
                        )
                    },
                    footer = stringResource(R.string.automix_style_footer),
                ) { preset ->
                    AppSettings.setAutomixStylePreset(preset)
                    onChosen()
                }
            }

            SettingsChoiceKind.BIT_PERFECT -> {
                val context = LocalContext.current
                val selected by AppSettings.bitPerfectMode.collectAsStateWithLifecycle()
                ChoiceGroup(
                    options = listOf(BitPerfectMode.OFF, BitPerfectMode.USB_ANDROID, BitPerfectMode.USB_DIRECT),
                    selected = selected,
                    label = { it.localizedLabel() },
                    detail = { it.description() },
                    footer = stringResource(R.string.bit_perfect_sheet_warning),
                    enabled = { it.isSupported },
                ) { mode ->
                    onChosen()
                    if (mode == BitPerfectMode.USB_DIRECT || mode == BitPerfectMode.USB_ANDROID) {
                        BitPerfectOutput.chooseUsbDriver(context, mode)
                    }
                    AppSettings.setBitPerfectMode(mode)
                }
            }

            SettingsChoiceKind.HOME -> HomeSectionSettings()
            SettingsChoiceKind.NOW_PLAYING_LAYOUT,
            SettingsChoiceKind.DEFAULT_LAYOUT_SETTINGS,
            SettingsChoiceKind.VINYL_LAYOUT_SETTINGS,
            SettingsChoiceKind.POSTER_LAYOUT_SETTINGS,
            SettingsChoiceKind.TAPE_DECK_LAYOUT_SETTINGS,
            SettingsChoiceKind.SPEAKER_LAYOUT_SETTINGS -> NowPlayingLayoutChoiceSection(
                choice = choice,
                fixedPage = fixedPage,
                localOnly = localOnly,
                currentArtwork = currentArtwork,
                windowWidth = windowWidth,
                windowHeight = windowHeight,
                onChosen = onChosen,
                onOpenChoice = onOpenChoice,
                onOpenLayoutAppearance = onOpenLayoutAppearance,
                onSpotifyCanvasAuth = onSpotifyCanvasAuth,
            )
            SettingsChoiceKind.VINYL_APPEARANCE -> {
                val appearance by AppSettings.vinylAppearance.collectAsStateWithLifecycle()
                val bottomClearance = if (landscapeWindow) 0.dp else contentPadding.calculateBottomPadding()
                VinylAppearanceEditor(
                    appearance, AppSettings::setVinylAppearance, currentArtwork,
                    Modifier.fillMaxWidth().weight(1f).padding(horizontal = ROW_INSET),
                    availableHeight = windowHeight,
                    bottomContentPadding = bottomClearance,
                )
            }
            SettingsChoiceKind.TAPE_DECK_APPEARANCE -> TapeDeckAppearancePage(
                currentArtwork, windowHeight, if (landscapeWindow) 0.dp else contentPadding.calculateBottomPadding(),
            )
            SettingsChoiceKind.SPEAKER_APPEARANCE -> SpeakerAppearancePage(
                currentArtwork, windowHeight, if (landscapeWindow) 0.dp else contentPadding.calculateBottomPadding(),
            )
            SettingsChoiceKind.LYRICS_STYLE -> {
                val style by AppSettings.lyricsStyle.collectAsStateWithLifecycle()
                LyricsStyleSample(style, Modifier.fillMaxWidth().padding(ROW_INSET))
                ChoiceGroup(
                    options = LyricsStyle.entries - LyricsStyle.DEFAULT,
                    selected = style,
                    label = { lyricsStyleLabel(it) },
                    footer = stringResource(R.string.lyrics_style_scope),
                    onSelect = AppSettings::setLyricsStyle,
                )
            }
            SettingsChoiceKind.FONT -> {
                val selected by AppSettings.appFont.collectAsStateWithLifecycle()
                ChoiceGroup(
                    options = AppFont.entries,
                    selected = selected,
                    label = { it.localizedLabel() },
                    detail = { it.description() },
                    footer = stringResource(R.string.font_footer),
                ) { font ->
                    AppSettings.setAppFont(font)
                    onChosen()
                }
            }

            SettingsChoiceKind.SECURE_DNS -> {
                SecureDnsChoiceSection(onChosen = onChosen)
            }
            SettingsChoiceKind.APP_LANGUAGE -> {
                AppLanguageChoiceSection(onChosen = onChosen)
            }

            SettingsChoiceKind.GRAPHICS_QUALITY -> GraphicsQualityPage(localOnly)
        }
        if (!fixedPage) Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun AppLanguageChoiceSection(onChosen: () -> Unit) {
    val currentLanguage = LocaleTags.normalizeAppTag(
        AppCompatDelegate.getApplicationLocales().get(0)?.toLanguageTag()
            ?: Locale.getDefault().toLanguageTag(),
    )
    val selected = SUPPORTED_LANGUAGES.firstOrNull {
        LocaleTags.normalizeAppTag(it.tag) == currentLanguage
    } ?: SUPPORTED_LANGUAGES.first()
    ChoiceGroup(
        options = SUPPORTED_LANGUAGES,
        selected = selected,
        label = { stringResource(it.nameRes) },
        footer = stringResource(R.string.app_language_description),
    ) { language ->
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language.tag))
        onChosen()
    }
}

@Composable
private fun SecureDnsChoiceSection(onChosen: () -> Unit) {
    val savedMode by AppSettings.secureDnsMode.collectAsStateWithLifecycle()
    val savedCustomUrl by AppSettings.secureDnsCustomUrl.collectAsStateWithLifecycle()
    var customExpanded by rememberSaveable { mutableStateOf(savedMode == SecureDnsMode.CUSTOM) }
    var draftUrl by rememberSaveable(savedCustomUrl) { mutableStateOf(savedCustomUrl) }
    var showError by rememberSaveable { mutableStateOf(false) }

    val saveCustom: () -> Unit = {
        val normalized = SecureDns.normalizeCustomUrl(draftUrl)
        if (normalized != null) {
            showError = false
            AppSettings.setSecureDns(SecureDnsMode.CUSTOM, normalized)
            onChosen()
        } else {
            showError = true
        }
    }

    ChoiceGroup(
        options = SecureDnsMode.entries,
        selected = if (customExpanded) SecureDnsMode.CUSTOM else savedMode,
        label = { it.localizedLabel() },
        detail = { mode ->
            when (mode) {
                SecureDnsMode.OFF -> stringResource(R.string.secure_dns_off_detail)
                SecureDnsMode.CUSTOM -> savedCustomUrl.ifBlank { stringResource(R.string.secure_dns_custom_detail) }
                else -> mode.endpointUrl.orEmpty().removePrefix("https://")
            }
        },
        footer = if (customExpanded) null else stringResource(R.string.secure_dns_footer),
    ) { picked ->
        if (picked == SecureDnsMode.CUSTOM) {
            customExpanded = true
            showError = false
        } else {
            customExpanded = false
            showError = false
            AppSettings.setSecureDnsMode(picked)
            onChosen()
        }
    }

    if (customExpanded) {
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ROW_INSET)
                .rechordGlassCard(RoundedCornerShape(16.dp)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ReChordGlassTextField(
                    value = draftUrl,
                    onValueChange = {
                        draftUrl = it
                        if (showError) showError = false
                    },
                    label = stringResource(R.string.secure_dns_custom_url_label),
                    placeholder = stringResource(R.string.secure_dns_custom_url_placeholder),
                    singleLine = true,
                    isError = showError,
                    errorText = if (showError) stringResource(R.string.secure_dns_custom_url_invalid) else null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { saveCustom() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    ReChordPrimaryButton(
                        text = stringResource(R.string.save),
                        onClick = saveCustom,
                    )
                }
            }
        }
        Text(
            text = stringResource(R.string.secure_dns_footer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = ROW_INSET + 4.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.NowPlayingLayoutChoiceSection(
    choice: SettingsChoiceKind,
    fixedPage: Boolean,
    localOnly: Boolean,
    currentArtwork: String?,
    windowWidth: Dp,
    windowHeight: Dp,
    onChosen: () -> Unit,
    onOpenChoice: (SettingsChoiceKind) -> Unit,
    onOpenLayoutAppearance: (layoutKey: String) -> Unit,
    onSpotifyCanvasAuth: () -> Unit,
) {
    val layout by ShownPlayerLayout.layout.collectAsStateWithLifecycle()
    var defaultHide by rememberSaveable { mutableStateOf(AppSettings.hideVolumeBar.value) }
    var vinylHide by rememberSaveable { mutableStateOf(AppSettings.hideVinylVolumeBar.value) }
    var posterHide by rememberSaveable { mutableStateOf(AppSettings.hidePosterVolumeBar.value) }
    var tapeDeckHide by rememberSaveable { mutableStateOf(AppSettings.hideTapeDeckVolumeBar.value) }
    var speakerHide by rememberSaveable { mutableStateOf(AppSettings.hideSpeakerVolumeBar.value) }
    var extensionHide by rememberSaveable { mutableStateOf(AppSettings.extensionLayoutHideVolume.value) }
    val extensionThemes by AppSettings.extensionLayoutThemes.collectAsStateWithLifecycle()
    var fullBleed by rememberSaveable { mutableStateOf(AppSettings.fullBleedArtwork.value) }
    var nativeAspect by rememberSaveable { mutableStateOf(AppSettings.nativeAspectArtwork.value) }
    var defaultTheme by rememberSaveable { mutableStateOf(AppSettings.playerTheme.value) }
    var vinylTheme by rememberSaveable { mutableStateOf(AppSettings.vinylPlayerTheme.value) }
    var posterTheme by rememberSaveable { mutableStateOf(AppSettings.posterPlayerTheme.value) }
    var tapeDeckTheme by rememberSaveable { mutableStateOf(AppSettings.tapeDeckPlayerTheme.value) }
    var speakerTheme by rememberSaveable { mutableStateOf(AppSettings.speakerPlayerTheme.value) }
    var seekbarStyle by rememberSaveable { mutableStateOf(AppSettings.seekbarStyle.value) }
    var cellular by rememberSaveable { mutableStateOf(AppSettings.canvasOverCellular.value) }
    var autoHide by rememberSaveable { mutableStateOf(AppSettings.spotifyCanvasAutoHide.value) }
    val coversEnabled by AppSettings.animatedCanvas.collectAsStateWithLifecycle()
    val syncedLyrics by AppSettings.syncedLyrics.collectAsStateWithLifecycle()
    val posterVisualizer by AppSettings.posterVisualizer.collectAsStateWithLifecycle()
    val posterInteractiveLyrics by AppSettings.posterInteractiveLyrics.collectAsStateWithLifecycle()
    val posterWordZoom by AppSettings.posterWordZoom.collectAsStateWithLifecycle()
    val posterAnimatedArtwork by AppSettings.posterAnimatedArtwork.collectAsStateWithLifecycle()
    val vinylLandscapeFullDisc by AppSettings.vinylLandscapeFullDisc.collectAsStateWithLifecycle()
    val hideVolume: (PlayerLayoutChoice) -> Boolean = { card ->
        when (card.layout) {
            NowPlayingLayout.DEFAULT -> defaultHide
            NowPlayingLayout.EXTENSION -> extensionHide[card.extensionKey] ?: defaultHide
            NowPlayingLayout.VINYL -> vinylHide
            NowPlayingLayout.POSTER -> posterHide
            NowPlayingLayout.TAPE_DECK -> tapeDeckHide
            NowPlayingLayout.SPEAKER -> speakerHide
        }
    }
    val setHideVolume: (PlayerLayoutChoice, Boolean) -> Unit = { card, hidden ->
        when (card.layout) {
            NowPlayingLayout.DEFAULT -> defaultHide = hidden
            NowPlayingLayout.EXTENSION -> card.extensionKey?.let { extensionHide = extensionHide + (it to hidden) }
            NowPlayingLayout.VINYL -> vinylHide = hidden
            NowPlayingLayout.POSTER -> posterHide = hidden
            NowPlayingLayout.TAPE_DECK -> tapeDeckHide = hidden
            NowPlayingLayout.SPEAKER -> speakerHide = hidden
        }
    }
    val previewCache = rememberLayoutPreviewCache()
    val themeFor: (PlayerLayoutChoice) -> PlayerTheme = { card ->
        when (card.layout) {
            NowPlayingLayout.DEFAULT -> defaultTheme
            NowPlayingLayout.EXTENSION -> extensionThemes[card.extensionKey] ?: PlayerTheme.DEFAULT
            NowPlayingLayout.VINYL -> vinylTheme
            NowPlayingLayout.POSTER -> posterTheme
            NowPlayingLayout.TAPE_DECK -> tapeDeckTheme
            NowPlayingLayout.SPEAKER -> speakerTheme
        }
    }
    NowPlayingLayoutPicker(
        selected = layout,
        initialPage = when (choice) {
            SettingsChoiceKind.DEFAULT_LAYOUT_SETTINGS -> NowPlayingLayout.DEFAULT
            SettingsChoiceKind.VINYL_LAYOUT_SETTINGS -> NowPlayingLayout.VINYL
            SettingsChoiceKind.POSTER_LAYOUT_SETTINGS -> NowPlayingLayout.POSTER
            SettingsChoiceKind.TAPE_DECK_LAYOUT_SETTINGS -> NowPlayingLayout.TAPE_DECK
            SettingsChoiceKind.SPEAKER_LAYOUT_SETTINGS -> NowPlayingLayout.SPEAKER
            else -> layout
        },
        onApply = {
            AppSettings.applyNowPlayingLayoutSettings(
                // Under an extension's layout the built-in one stays what it was.
                if (it.extensionKey == null) it.layout else AppSettings.nowPlayingLayout.value,
                defaultHide, vinylHide, posterHide, fullBleed, defaultTheme, cellular, autoHide, tapeDeckHide,
                speakerHide, nativeAspect, seekbarStyle, vinylTheme, posterTheme, tapeDeckTheme, speakerTheme,
                extensionLayout = it.extensionKey ?: ShownPlayerLayout.keptExtension(it.layout),
                extensionHideVolume = extensionHide,
            )
            onChosen()
        },
        onDismiss = onChosen,
        modifier = if (fixedPage) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth(),
        showTitle = false,
        artwork = currentArtwork,
        hideVolumeFor = hideVolume,
        playerThemeFor = themeFor,
        defaultArtworkFullBleed = fullBleed,
        defaultArtworkNativeAspect = nativeAspect,
        defaultPlayerTheme = defaultTheme,
        defaultSeekbarStyle = seekbarStyle,
        availableHeight = windowHeight,
        previewCache = previewCache,
        options = { choice ->
            val skin = choice.layout
            Column(Modifier.fillMaxWidth()) {
                choice.appearanceKey?.let { key -> LayoutAppearanceRow { onOpenLayoutAppearance(key) } }
                // What only the built-in layout has to set does nothing for an extension's in its place.
                if (skin == NowPlayingLayout.VINYL && !choice.isReplaced) {
                    SettingsRow(
                        icon = SfIcons.Appearance,
                        title = stringResource(R.string.vinyl_appearance),
                        trailing = { Chevron() },
                        onClick = { onOpenChoice(SettingsChoiceKind.VINYL_APPEARANCE) },
                    )
                }
                if (skin == NowPlayingLayout.TAPE_DECK && !choice.isReplaced) {
                    TapeDeckAppearanceRow { onOpenChoice(SettingsChoiceKind.TAPE_DECK_APPEARANCE) }
                }
                if (skin == NowPlayingLayout.SPEAKER && !choice.isReplaced) {
                    SettingsRow(
                        icon = SfIcons.Appearance,
                        title = stringResource(R.string.speaker_appearance),
                        trailing = { Chevron() },
                        onClick = { onOpenChoice(SettingsChoiceKind.SPEAKER_APPEARANCE) },
                    )
                }
                HideVolumeBarRow(hideVolume(choice)) { setHideVolume(choice, it) }
                val themeOptions = if (skin == NowPlayingLayout.DEFAULT) {
                    listOf(PlayerTheme.DEFAULT, PlayerTheme.LEGACY, PlayerTheme.SIMPLE)
                } else {
                    listOf(PlayerTheme.SOLID, PlayerTheme.DEFAULT, PlayerTheme.LEGACY, PlayerTheme.SIMPLE)
                }
                val skinTheme = themeFor(choice).let { current ->
                    if (current in themeOptions) current else themeOptions.first()
                }
                val setSkinTheme: (PlayerTheme) -> Unit = { selectedTheme ->
                    when (skin) {
                        NowPlayingLayout.DEFAULT -> defaultTheme = selectedTheme
                        NowPlayingLayout.EXTENSION ->
                            choice.extensionKey?.let { AppSettings.setExtensionLayoutTheme(it, selectedTheme) }
                        NowPlayingLayout.VINYL -> vinylTheme = selectedTheme
                        NowPlayingLayout.POSTER -> posterTheme = selectedTheme
                        NowPlayingLayout.TAPE_DECK -> tapeDeckTheme = selectedTheme
                        NowPlayingLayout.SPEAKER -> speakerTheme = selectedTheme
                    }
                    AppSettings.setPlayerThemeFor(skin, selectedTheme)
                }
                SettingsRow(
                    icon = SfIcons.Gradient,
                    title = stringResource(R.string.player_theme),
                    subtitle = skinTheme.description(),
                )
                SegmentedControl(
                    options = themeOptions.map { it.localizedLabel() },
                    selectedIndex = themeOptions.indexOf(skinTheme).coerceAtLeast(0),
                    onSelect = { setSkinTheme(themeOptions[it]) },
                    modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, top = 4.dp, bottom = 8.dp),
                )
                if (choice.isReplaced) return@Column
                if (skin == NowPlayingLayout.VINYL) {
                    SettingsRow(
                        icon = SfIcons.Album,
                        title = stringResource(R.string.vinyl_landscape_full_disc),
                        subtitle = stringResource(R.string.vinyl_landscape_full_disc_subtitle),
                        trailing = { IosSwitch(checked = vinylLandscapeFullDisc, onCheckedChange = AppSettings::setVinylLandscapeFullDisc) },
                        onClick = { AppSettings.setVinylLandscapeFullDisc(!vinylLandscapeFullDisc) },
                    )
                }
                if (skin == NowPlayingLayout.TAPE_DECK) TapeDeckWholeReelsRow()
                if (skin == NowPlayingLayout.POSTER) {
                    SettingsRow(
                        icon = SfIcons.GraphicEq,
                        title = stringResource(R.string.poster_visualizer),
                        subtitle = stringResource(R.string.poster_visualizer_subtitle),
                        trailing = { IosSwitch(checked = posterVisualizer, onCheckedChange = AppSettings::setPosterVisualizer) },
                        onClick = { AppSettings.setPosterVisualizer(!posterVisualizer) },
                    )
                    SettingsRow(
                        icon = SfIcons.Notes,
                        title = stringResource(R.string.synced_lyrics),
                        subtitle = stringResource(R.string.poster_live_lyrics_subtitle),
                        trailing = { IosSwitch(checked = syncedLyrics, onCheckedChange = AppSettings::setSyncedLyrics) },
                        onClick = { AppSettings.setSyncedLyrics(!syncedLyrics) },
                    )
                    SettingsRow(
                        icon = SfIcons.AutoAwesome,
                        title = stringResource(R.string.poster_interactive_lyrics),
                        subtitle = stringResource(R.string.poster_interactive_lyrics_subtitle),
                        titleMaxLines = 2,
                        trailing = { IosSwitch(checked = posterInteractiveLyrics, onCheckedChange = AppSettings::setPosterInteractiveLyrics) },
                        onClick = { AppSettings.setPosterInteractiveLyrics(!posterInteractiveLyrics) },
                    )
                    if (posterInteractiveLyrics) {
                        SettingsRow(
                            icon = SfIcons.AutoAwesome,
                            title = stringResource(R.string.poster_word_zoom),
                            subtitle = stringResource(R.string.poster_word_zoom_subtitle),
                            titleMaxLines = 2,
                            trailing = { IosSwitch(checked = posterWordZoom, onCheckedChange = AppSettings::setPosterWordZoom) },
                            onClick = { AppSettings.setPosterWordZoom(!posterWordZoom) },
                        )
                    }
                    if (!localOnly) {
                        SettingsRow(
                            icon = SfIcons.AutoAwesome,
                            title = stringResource(R.string.poster_animated_artwork),
                            subtitle = stringResource(R.string.poster_animated_artwork_subtitle),
                            titleMaxLines = 2,
                            trailing = { IosSwitch(checked = posterAnimatedArtwork, onCheckedChange = AppSettings::setPosterAnimatedArtwork) },
                            onClick = { AppSettings.setPosterAnimatedArtwork(!posterAnimatedArtwork) },
                        )
                    }
                }
                if (skin == NowPlayingLayout.DEFAULT) {
                    if (fullBleedArtworkAvailable(windowWidth)) {
                        SettingsRow(
                            icon = SfIcons.Fullscreen,
                            title = stringResource(R.string.full_screen_cover_art),
                            subtitle = stringResource(R.string.full_screen_cover_art_subtitle),
                            trailing = { IosSwitch(checked = fullBleed, onCheckedChange = { fullBleed = it }) },
                            onClick = { fullBleed = !fullBleed },
                        )
                    }
                    if (!fullBleed || !fullBleedArtworkAvailable(windowWidth)) {
                        SettingsRow(
                            icon = SfIcons.Appearance,
                            title = stringResource(R.string.native_aspect_cover_art),
                            subtitle = stringResource(R.string.native_aspect_cover_art_subtitle),
                            trailing = { IosSwitch(checked = nativeAspect, onCheckedChange = { nativeAspect = it }) },
                            onClick = { nativeAspect = !nativeAspect },
                        )
                    }
                    SettingsRow(
                        icon = SfIcons.Tune,
                        title = stringResource(R.string.seekbar_style),
                        subtitle = stringResource(R.string.seekbar_style_subtitle),
                    )
                    SegmentedControl(
                        options = SeekbarStyle.entries.map { it.localizedLabel() },
                        selectedIndex = seekbarStyle.ordinal,
                        onSelect = { seekbarStyle = SeekbarStyle.entries[it] },
                        modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, top = 4.dp, bottom = 8.dp),
                    )
                    if (!localOnly) {
                        SettingsRow(
                            icon = SfIcons.AutoAwesome,
                            title = stringResource(R.string.animated_cover_art),
                            subtitle = stringResource(R.string.animated_cover_art_subtitle),
                            trailing = { IosSwitch(checked = coversEnabled, onCheckedChange = AppSettings::setAnimatedCanvas) },
                            onClick = { AppSettings.setAnimatedCanvas(!coversEnabled) },
                        )
                        if (coversEnabled) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onSpotifyCanvasAuth)
                                    .padding(start = TEXT_INSET, end = ROW_INSET, top = 4.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.integrate_spotify_canvas),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.width(16.dp))
                                Chevron()
                            }
                            SettingsSubRow(
                                stringResource(R.string.animated_cover_cellular),
                                checked = cellular,
                                onCheckedChange = { cellular = it },
                                icon = SfIcons.SignalCellularAlt,
                            )
                            SettingsSubRow(
                                stringResource(R.string.spotify_canvas_auto_hide),
                                checked = autoHide,
                                onCheckedChange = { autoHide = it },
                                subtitle = stringResource(R.string.spotify_canvas_auto_hide_subtitle),
                                icon = SfIcons.VisibilityOff,
                            )
                        }
                    }
                }
            }
        },
    )
}

/** An extension's layout options: opens its own appearance page. */
@Composable
private fun LayoutAppearanceRow(onOpen: () -> Unit) {
    SettingsRow(
        icon = SfIcons.Appearance,
        title = stringResource(R.string.appearance),
        trailing = { Chevron() },
        onClick = onOpen,
    )
}

/** Tape Deck layout options: opens the Tape Deck appearance page. */
@Composable
private fun TapeDeckAppearanceRow(onOpen: () -> Unit) {
    SettingsRow(
        icon = SfIcons.Appearance,
        title = stringResource(R.string.tape_deck_appearance),
        trailing = { Chevron() },
        onClick = onOpen,
    )
}

/**
 * Tape Deck layout options for landscape: whole reels instead of cropped by the screen edges and, with
 * whole reels, whether they sit level with each other instead of staggered. Portrait always keeps the
 * original cropped reels.
 */
@Composable
private fun TapeDeckWholeReelsRow() {
    val whole by AppSettings.tapeDeckWholeReels.collectAsStateWithLifecycle()
    val level by AppSettings.tapeDeckReelsLevel.collectAsStateWithLifecycle()
    SettingsRow(
        icon = SfIcons.Album,
        title = stringResource(R.string.tape_deck_whole_reels),
        subtitle = stringResource(R.string.tape_deck_whole_reels_subtitle),
        trailing = { IosSwitch(checked = whole, onCheckedChange = AppSettings::setTapeDeckWholeReels) },
        onClick = { AppSettings.setTapeDeckWholeReels(!whole) },
    )
    if (whole) {
        SettingsRow(
            icon = SfIcons.Album,
            title = stringResource(R.string.tape_deck_reels_level),
            subtitle = stringResource(R.string.tape_deck_reels_level_subtitle),
            trailing = { IosSwitch(checked = level, onCheckedChange = AppSettings::setTapeDeckReelsLevel) },
            onClick = { AppSettings.setTapeDeckReelsLevel(!level) },
        )
    }
}

/** The Tape Deck appearance page, laid out as the Vinyl one is. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.TapeDeckAppearancePage(
    artwork: String?,
    windowHeight: androidx.compose.ui.unit.Dp,
    bottomClearance: androidx.compose.ui.unit.Dp,
) {
    val appearance by AppSettings.tapeDeckAppearance.collectAsStateWithLifecycle()
    TapeDeckAppearanceEditor(
        appearance, AppSettings::setTapeDeckAppearance, artwork,
        Modifier.fillMaxWidth().weight(1f).padding(horizontal = ROW_INSET),
        availableHeight = windowHeight,
        bottomContentPadding = bottomClearance,
    )
}

/** The Speaker appearance page, laid out as the Tape Deck one is, with the cone's "Move with the music" switch. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SpeakerAppearancePage(
    artwork: String?,
    windowHeight: androidx.compose.ui.unit.Dp,
    bottomClearance: androidx.compose.ui.unit.Dp,
) {
    val appearance by AppSettings.speakerAppearance.collectAsStateWithLifecycle()
    SpeakerAppearanceEditor(
        appearance, AppSettings::setSpeakerAppearance, artwork,
        Modifier.fillMaxWidth().weight(1f).padding(horizontal = ROW_INSET),
        availableHeight = windowHeight,
        bottomContentPadding = bottomClearance,
    ) {
        val full = appearance.fullSpeaker
        SettingsRow(
            icon = SfIcons.Fullscreen,
            title = stringResource(R.string.speaker_show_whole),
            subtitle = stringResource(R.string.speaker_show_whole_subtitle),
            trailing = {
                IosSwitch(checked = full, onCheckedChange = { AppSettings.setSpeakerAppearance(appearance.copy(fullSpeaker = it)) })
            },
            onClick = { AppSettings.setSpeakerAppearance(appearance.copy(fullSpeaker = !full)) },
        )
        val moving = appearance.moveWithMusic
        SettingsRow(
            icon = SfIcons.GraphicEq,
            title = stringResource(R.string.speaker_move_with_music),
            subtitle = stringResource(R.string.speaker_move_with_music_subtitle),
            trailing = {
                IosSwitch(checked = moving, onCheckedChange = { AppSettings.setSpeakerAppearance(appearance.copy(moveWithMusic = it)) })
            },
            onClick = { AppSettings.setSpeakerAppearance(appearance.copy(moveWithMusic = !moving)) },
        )
    }
}

@Composable
private fun HideVolumeBarRow(hidden: Boolean, onChange: (Boolean) -> Unit) {
    SettingsRow(
        icon = SfIcons.VolumeOff,
        title = stringResource(R.string.hide_volume_bar),
        trailing = { IosSwitch(checked = hidden, onCheckedChange = onChange) },
        onClick = { onChange(!hidden) },
    )
}
