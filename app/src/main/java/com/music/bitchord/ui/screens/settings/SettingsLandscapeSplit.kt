package com.music.bitchord.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.data.model.Account
import com.music.bitchord.data.settings.AppMode
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.ui.components.glass.ReChordTwoPaneLayout

/**
 * Provides the currently displayed detail [SettingsCategory] when Settings is rendered in a
 * 2-pane landscape or unfolded-foldable layout so [SettingsCategoryList] highlights the active
 * row with a frosted accent pill. Null in single-pane portrait layouts.
 */
internal val LocalSelectedSettingsCategory = compositionLocalOf<SettingsCategory?> { null }

/**
 * Resolves the detail [SettingsCategory] shown in the right pane.
 * Preserves nested sub-sections (`USB_DAC_AUDIO`, `LANGUAGE`) so clicking USB DAC Audio inside
 * Playback opens it cleanly in 2-pane mode, while guarding against categories unavailable in
 * `LOCAL_ONLY` mode (`DOWNLOADS`, `CONTENT_PREFERENCES`).
 */
internal fun resolveDetailSettingsCategory(
    selected: SettingsCategory?,
    localOnly: Boolean,
): SettingsCategory {
    val candidate = selected ?: SettingsCategory.APPEARANCE
    return when {
        localOnly && (candidate == SettingsCategory.DOWNLOADS || candidate == SettingsCategory.CONTENT_PREFERENCES) ->
            SettingsCategory.PLAYBACK
        else -> candidate
    }
}

/**
 * Resolves which top-level category row in the left index should receive the active highlight
 * for a given [detail] category (e.g. `USB_DAC_AUDIO` highlights its parent `PLAYBACK`).
 */
internal fun resolveHighlightedSettingsCategory(
    detail: SettingsCategory,
): SettingsCategory = when (detail) {
    SettingsCategory.USB_DAC_AUDIO -> SettingsCategory.PLAYBACK
    SettingsCategory.LANGUAGE -> SettingsCategory.APPEARANCE
    else -> detail
}

/**
 * Adaptive 2-pane Settings host hooked from `AppRoutePages.kt` so `SettingsSheet.kt` stays
 * strictly untouched within its 830-line zero-growth budget.
 *
 * - Portrait phones & Galaxy Z Flip outer covers (`!isTwoPane`): delegates directly to
 *   [SettingsScreen] with zero behavior change.
 * - Landscape phones, unfolded Samsung Z Fold inner screens, and tablets (`isTwoPane`):
 *   mounts the searchable Settings index on the left (`38%`, `240..340dp`) and the live
 *   selected category content on the right (`62%`) with a subtle frosted glass divider.
 */
@Composable
fun SettingsAdaptiveHost(
    windowWidth: Dp,
    signedIn: Boolean,
    account: Account?,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onAccountScrobbling: () -> Unit,
    onEqualizer: () -> Unit,
    onOpenReplay: () -> Unit,
    onDriveBackup: () -> Unit,
    onLyricsSources: () -> Unit,
    onTranslationLanguage: () -> Unit,
    onSources: () -> Unit,
    onListenTogether: () -> Unit,
    onWearOs: () -> Unit,
    onTvCompanion: () -> Unit = {},
    onExtensions: () -> Unit,
    onSpotifyCanvasAuth: () -> Unit,
    onAppLanguage: () -> Unit,
    onEditSignatureApi: () -> Unit,
    onOpenAudioPipeline: () -> Unit = {},
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    section: SettingsCategory? = null,
    onOpenSection: (SettingsCategory) -> Unit = {},
    onOpenChoice: (SettingsChoiceKind) -> Unit = {},
    onConfirmJioSaavn: () -> Unit = {},
) {
    val appMode by AppSettings.appMode.collectAsStateWithLifecycle()
    val localOnly = appMode == AppMode.LOCAL_ONLY
    var selectedCategory by rememberSaveable {
        mutableStateOf(resolveDetailSettingsCategory(section, localOnly))
    }
    var lastAppliedSection by rememberSaveable { mutableStateOf(section) }
    LaunchedEffect(section) {
        if (section != lastAppliedSection) {
            lastAppliedSection = section
            if (section != null) {
                selectedCategory = section
            }
        }
    }
    val activeDetailCategory = resolveDetailSettingsCategory(selectedCategory, localOnly)
    val highlightedCategory = resolveHighlightedSettingsCategory(activeDetailCategory)
    val layoutDir = LocalLayoutDirection.current
    val startPadding = PaddingValues(
        start = contentPadding.calculateStartPadding(layoutDir),
        top = contentPadding.calculateTopPadding(),
        end = 0.dp,
        bottom = contentPadding.calculateBottomPadding(),
    )
    val endPadding = PaddingValues(
        start = 0.dp,
        top = contentPadding.calculateTopPadding(),
        end = contentPadding.calculateEndPadding(layoutDir),
        bottom = contentPadding.calculateBottomPadding(),
    )

    ReChordTwoPaneLayout(
        modifier = modifier.fillMaxSize(),
        startFraction = 0.38f,
        minStartDp = 240.dp,
        maxStartDp = 340.dp,
        singlePane = {
            SettingsScreen(
                windowWidth = windowWidth,
                signedIn = signedIn,
                account = account,
                onSignIn = onSignIn,
                onSignOut = onSignOut,
                onAccountScrobbling = onAccountScrobbling,
                onEqualizer = onEqualizer,
                onOpenReplay = onOpenReplay,
                onDriveBackup = onDriveBackup,
                onLyricsSources = onLyricsSources,
                onTranslationLanguage = onTranslationLanguage,
                onSources = onSources,
                onListenTogether = onListenTogether,
                onWearOs = onWearOs,
                onTvCompanion = onTvCompanion,
                onExtensions = onExtensions,
                onSpotifyCanvasAuth = onSpotifyCanvasAuth,
                onAppLanguage = onAppLanguage,
                onEditSignatureApi = onEditSignatureApi,
                onOpenAudioPipeline = onOpenAudioPipeline,
                contentPadding = contentPadding,
                section = section,
                onOpenSection = onOpenSection,
                onOpenChoice = onOpenChoice,
                onConfirmJioSaavn = onConfirmJioSaavn,
            )
        },
        startPane = {
            CompositionLocalProvider(LocalSelectedSettingsCategory provides highlightedCategory) {
                SettingsScreen(
                    windowWidth = windowWidth,
                    signedIn = signedIn,
                    account = account,
                    onSignIn = onSignIn,
                    onSignOut = onSignOut,
                    onAccountScrobbling = onAccountScrobbling,
                    onEqualizer = onEqualizer,
                    onOpenReplay = onOpenReplay,
                    onDriveBackup = onDriveBackup,
                    onLyricsSources = onLyricsSources,
                    onTranslationLanguage = onTranslationLanguage,
                    onSources = onSources,
                    onListenTogether = onListenTogether,
                    onWearOs = onWearOs,
                    onTvCompanion = onTvCompanion,
                    onExtensions = onExtensions,
                    onSpotifyCanvasAuth = onSpotifyCanvasAuth,
                    onAppLanguage = onAppLanguage,
                    onEditSignatureApi = onEditSignatureApi,
                    onOpenAudioPipeline = onOpenAudioPipeline,
                    contentPadding = startPadding,
                    section = null,
                    onOpenSection = { selectedCategory = it },
                    onOpenChoice = onOpenChoice,
                    onConfirmJioSaavn = onConfirmJioSaavn,
                )
            }
        },
        endPane = {
            BackHandler(enabled = activeDetailCategory == SettingsCategory.USB_DAC_AUDIO) {
                selectedCategory = SettingsCategory.PLAYBACK
            }
            key(activeDetailCategory) {
                SettingsScreen(
                    windowWidth = windowWidth,
                    signedIn = signedIn,
                    account = account,
                    onSignIn = onSignIn,
                    onSignOut = onSignOut,
                    onAccountScrobbling = onAccountScrobbling,
                    onEqualizer = onEqualizer,
                    onOpenReplay = onOpenReplay,
                    onDriveBackup = onDriveBackup,
                    onLyricsSources = onLyricsSources,
                    onTranslationLanguage = onTranslationLanguage,
                    onSources = onSources,
                    onListenTogether = onListenTogether,
                    onWearOs = onWearOs,
                    onTvCompanion = onTvCompanion,
                    onExtensions = onExtensions,
                    onSpotifyCanvasAuth = onSpotifyCanvasAuth,
                    onAppLanguage = onAppLanguage,
                    onEditSignatureApi = onEditSignatureApi,
                    onOpenAudioPipeline = onOpenAudioPipeline,
                    contentPadding = endPadding,
                    section = activeDetailCategory,
                    onOpenSection = { selectedCategory = it },
                    onOpenChoice = onOpenChoice,
                    onConfirmJioSaavn = onConfirmJioSaavn,
                )
            }
        },
    )
}
