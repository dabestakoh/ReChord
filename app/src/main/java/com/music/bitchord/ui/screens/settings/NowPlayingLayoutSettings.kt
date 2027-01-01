package com.music.bitchord.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.extensionLayoutHideVolume
import com.music.bitchord.data.settings.extensionLayoutThemes
import com.music.bitchord.data.settings.setExtensionLayoutTheme
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.data.settings.SeekbarStyle
import com.music.bitchord.data.settings.ShownPlayerLayout
import com.music.bitchord.ui.components.chrome.IosSwitch
import com.music.bitchord.ui.icons.SfIcons
import com.music.bitchord.ui.icons.automirrored.rounded.Notes
import com.music.bitchord.ui.icons.rounded.AutoAwesome
import com.music.bitchord.ui.icons.rounded.Fullscreen
import com.music.bitchord.ui.icons.rounded.Gradient
import com.music.bitchord.ui.icons.rounded.GraphicEq
import com.music.bitchord.ui.icons.rounded.SignalCellularAlt
import com.music.bitchord.ui.icons.rounded.Tune
import com.music.bitchord.ui.icons.rounded.VisibilityOff
import com.music.bitchord.ui.icons.rounded.VolumeOff
import com.music.bitchord.ui.player.NowPlayingLayoutPicker
import com.music.bitchord.ui.player.PlayerLayoutChoice
import com.music.bitchord.ui.player.SpeakerAppearanceEditor
import com.music.bitchord.ui.player.SpectrumAppearanceEditor
import com.music.bitchord.ui.player.TapeDeckAppearanceEditor
import com.music.bitchord.ui.player.VinylAppearanceEditor
import com.music.bitchord.ui.player.fullBleedArtworkAvailable
import com.music.bitchord.ui.player.rememberLayoutPreviewCache

/**
 * Unsaved draft values for the Now Playing layout picker, hoisted so entering and returning from
 * an in-place skin appearance sub-editor preserves pending toggles and survives rotation.
 */
@Stable
internal class NowPlayingLayoutDraft(
    defaultHide: MutableState<Boolean>,
    vinylHide: MutableState<Boolean>,
    posterHide: MutableState<Boolean>,
    tapeDeckHide: MutableState<Boolean>,
    speakerHide: MutableState<Boolean>,
    spectrumHide: MutableState<Boolean>,
    extensionHide: MutableState<Map<String, Boolean>>,
    fullBleed: MutableState<Boolean>,
    nativeAspect: MutableState<Boolean>,
    defaultTheme: MutableState<PlayerTheme>,
    vinylTheme: MutableState<PlayerTheme>,
    posterTheme: MutableState<PlayerTheme>,
    tapeDeckTheme: MutableState<PlayerTheme>,
    speakerTheme: MutableState<PlayerTheme>,
    spectrumTheme: MutableState<PlayerTheme>,
    seekbarStyle: MutableState<SeekbarStyle>,
    cellular: MutableState<Boolean>,
    autoHide: MutableState<Boolean>,
) {
    var defaultHide by defaultHide
    var vinylHide by vinylHide
    var posterHide by posterHide
    var tapeDeckHide by tapeDeckHide
    var speakerHide by speakerHide
    var spectrumHide by spectrumHide
    /** For the extensions' own layouts, by key. */
    var extensionHide by extensionHide
    var fullBleed by fullBleed
    var nativeAspect by nativeAspect
    var defaultTheme by defaultTheme
    var vinylTheme by vinylTheme
    var posterTheme by posterTheme
    var tapeDeckTheme by tapeDeckTheme
    var speakerTheme by speakerTheme
    var spectrumTheme by spectrumTheme
    var seekbarStyle by seekbarStyle
    var cellular by cellular
    var autoHide by autoHide

    fun hideVolumeFor(card: PlayerLayoutChoice): Boolean = when (card.layout) {
        NowPlayingLayout.DEFAULT -> defaultHide
        NowPlayingLayout.EXTENSION -> extensionHide[card.extensionKey] ?: defaultHide
        NowPlayingLayout.VINYL -> vinylHide
        NowPlayingLayout.POSTER -> posterHide
        NowPlayingLayout.TAPE_DECK -> tapeDeckHide
        NowPlayingLayout.SPEAKER -> speakerHide
        NowPlayingLayout.SPECTRUM -> spectrumHide
    }

    fun setHideVolumeFor(card: PlayerLayoutChoice, hidden: Boolean) {
        when (card.layout) {
            NowPlayingLayout.DEFAULT -> defaultHide = hidden
            NowPlayingLayout.EXTENSION -> card.extensionKey?.let { extensionHide = extensionHide + (it to hidden) }
            NowPlayingLayout.VINYL -> vinylHide = hidden
            NowPlayingLayout.POSTER -> posterHide = hidden
            NowPlayingLayout.TAPE_DECK -> tapeDeckHide = hidden
            NowPlayingLayout.SPEAKER -> speakerHide = hidden
            NowPlayingLayout.SPECTRUM -> spectrumHide = hidden
        }
    }

    /** The theme of one of ReChord's own layouts. An extension's is saved as it is picked. */
    fun themeFor(skin: NowPlayingLayout): PlayerTheme = when (skin) {
        NowPlayingLayout.DEFAULT, NowPlayingLayout.EXTENSION -> defaultTheme
        NowPlayingLayout.VINYL -> vinylTheme
        NowPlayingLayout.POSTER -> posterTheme
        NowPlayingLayout.TAPE_DECK -> tapeDeckTheme
        NowPlayingLayout.SPEAKER -> speakerTheme
        NowPlayingLayout.SPECTRUM -> spectrumTheme
    }

    fun setThemeFor(skin: NowPlayingLayout, selectedTheme: PlayerTheme) {
        when (skin) {
            NowPlayingLayout.DEFAULT -> defaultTheme = selectedTheme
            NowPlayingLayout.EXTENSION -> Unit
            NowPlayingLayout.VINYL -> vinylTheme = selectedTheme
            NowPlayingLayout.POSTER -> posterTheme = selectedTheme
            NowPlayingLayout.TAPE_DECK -> tapeDeckTheme = selectedTheme
            NowPlayingLayout.SPEAKER -> speakerTheme = selectedTheme
            NowPlayingLayout.SPECTRUM -> spectrumTheme = selectedTheme
        }
    }

    fun commit(layout: NowPlayingLayout, extensionKey: String?) {
        AppSettings.applyNowPlayingLayoutSettings(
            // Under an extension's layout the built-in one stays what it was.
            if (extensionKey == null) layout else AppSettings.nowPlayingLayout.value,
            defaultHide,
            vinylHide,
            posterHide,
            fullBleed,
            defaultTheme,
            cellular,
            autoHide,
            tapeDeckHide,
            speakerHide,
            nativeAspect,
            seekbarStyle,
            vinylTheme,
            posterTheme,
            tapeDeckTheme,
            speakerTheme,
            extensionLayout = extensionKey ?: ShownPlayerLayout.keptExtension(layout),
            extensionHideVolume = extensionHide,
            spectrumHideVolume = spectrumHide,
            spectrumTheme = spectrumTheme,
        )
    }
}

@Composable
internal fun rememberNowPlayingLayoutDraft(): NowPlayingLayoutDraft {
    val defaultHide = rememberSaveable { mutableStateOf(AppSettings.hideVolumeBar.value) }
    val vinylHide = rememberSaveable { mutableStateOf(AppSettings.hideVinylVolumeBar.value) }
    val posterHide = rememberSaveable { mutableStateOf(AppSettings.hidePosterVolumeBar.value) }
    val tapeDeckHide = rememberSaveable { mutableStateOf(AppSettings.hideTapeDeckVolumeBar.value) }
    val speakerHide = rememberSaveable { mutableStateOf(AppSettings.hideSpeakerVolumeBar.value) }
    val spectrumHide = rememberSaveable { mutableStateOf(AppSettings.hideSpectrumVolumeBar.value) }
    val extensionHide = rememberSaveable { mutableStateOf(AppSettings.extensionLayoutHideVolume.value) }
    val fullBleed = rememberSaveable { mutableStateOf(AppSettings.fullBleedArtwork.value) }
    val nativeAspect = rememberSaveable { mutableStateOf(AppSettings.nativeAspectArtwork.value) }
    val defaultTheme = rememberSaveable { mutableStateOf(AppSettings.playerTheme.value) }
    val vinylTheme = rememberSaveable { mutableStateOf(AppSettings.vinylPlayerTheme.value) }
    val posterTheme = rememberSaveable { mutableStateOf(AppSettings.posterPlayerTheme.value) }
    val tapeDeckTheme = rememberSaveable { mutableStateOf(AppSettings.tapeDeckPlayerTheme.value) }
    val speakerTheme = rememberSaveable { mutableStateOf(AppSettings.speakerPlayerTheme.value) }
    val spectrumTheme = rememberSaveable { mutableStateOf(AppSettings.spectrumPlayerTheme.value) }
    val seekbarStyle = rememberSaveable { mutableStateOf(AppSettings.seekbarStyle.value) }
    val cellular = rememberSaveable { mutableStateOf(AppSettings.canvasOverCellular.value) }
    val autoHide = rememberSaveable { mutableStateOf(AppSettings.spotifyCanvasAutoHide.value) }
    return remember(
        defaultHide, vinylHide, posterHide, tapeDeckHide, speakerHide, spectrumHide, extensionHide,
        fullBleed, nativeAspect, defaultTheme, vinylTheme, posterTheme, tapeDeckTheme,
        speakerTheme, spectrumTheme, seekbarStyle, cellular, autoHide,
    ) {
        NowPlayingLayoutDraft(
            defaultHide = defaultHide,
            vinylHide = vinylHide,
            posterHide = posterHide,
            tapeDeckHide = tapeDeckHide,
            speakerHide = speakerHide,
            spectrumHide = spectrumHide,
            extensionHide = extensionHide,
            fullBleed = fullBleed,
            nativeAspect = nativeAspect,
            defaultTheme = defaultTheme,
            vinylTheme = vinylTheme,
            posterTheme = posterTheme,
            tapeDeckTheme = tapeDeckTheme,
            speakerTheme = speakerTheme,
            spectrumTheme = spectrumTheme,
            seekbarStyle = seekbarStyle,
            cellular = cellular,
            autoHide = autoHide,
        )
    }
}

@Composable
internal fun NowPlayingLayoutSettingsContent(
    initialPage: NowPlayingLayout,
    localOnly: Boolean,
    currentArtwork: String?,
    windowWidth: Dp,
    windowHeight: Dp,
    showTitle: Boolean,
    onApplied: () -> Unit,
    onDismiss: () -> Unit,
    onOpenAppearance: (SettingsChoiceKind) -> Unit,
    /** Opens the appearance page an extension's layout has of its own. */
    onOpenLayoutAppearance: (PlayerLayoutChoice) -> Unit,
    onSpotifyCanvasAuth: () -> Unit,
    modifier: Modifier = Modifier,
    draft: NowPlayingLayoutDraft = rememberNowPlayingLayoutDraft(),
    /** The extension's layout to open on, over [initialPage]. */
    initialExtension: String? = null,
) {
    val layout by ShownPlayerLayout.layout.collectAsStateWithLifecycle()
    val extensionThemes by AppSettings.extensionLayoutThemes.collectAsStateWithLifecycle()
    val themeOf: (PlayerLayoutChoice) -> PlayerTheme = { card ->
        if (card.layout != NowPlayingLayout.EXTENSION) draft.themeFor(card.layout)
        else extensionThemes[card.extensionKey] ?: PlayerTheme.DEFAULT
    }
    val coversEnabled by AppSettings.animatedCanvas.collectAsStateWithLifecycle()
    val audioVisualizer by AppSettings.audioVisualizer.collectAsStateWithLifecycle()
    val syncedLyrics by AppSettings.syncedLyrics.collectAsStateWithLifecycle()
    val posterVisualizer by AppSettings.posterVisualizer.collectAsStateWithLifecycle()
    val posterInteractiveLyrics by AppSettings.posterInteractiveLyrics.collectAsStateWithLifecycle()
    val posterWordZoom by AppSettings.posterWordZoom.collectAsStateWithLifecycle()
    val posterAnimatedArtwork by AppSettings.posterAnimatedArtwork.collectAsStateWithLifecycle()
    val vinylLandscapeFullDisc by AppSettings.vinylLandscapeFullDisc.collectAsStateWithLifecycle()
    val previewCache = rememberLayoutPreviewCache()

    NowPlayingLayoutPicker(
        selected = layout,
        initialPage = initialPage,
        initialExtension = initialExtension,
        onApply = { choice ->
            draft.commit(choice.layout, choice.extensionKey)
            onApplied()
        },
        onDismiss = onDismiss,
        modifier = modifier,
        showTitle = showTitle,
        artwork = currentArtwork,
        hideVolumeFor = draft::hideVolumeFor,
        playerThemeFor = themeOf,
        defaultArtworkFullBleed = draft.fullBleed,
        defaultArtworkNativeAspect = draft.nativeAspect,
        defaultPlayerTheme = draft.defaultTheme,
        defaultSeekbarStyle = draft.seekbarStyle,
        availableHeight = windowHeight,
        previewCache = previewCache,
        options = { choice ->
            val skin = choice.layout
            Column(Modifier.fillMaxWidth()) {
                if (choice.appearanceKey != null) LayoutAppearanceRow { onOpenLayoutAppearance(choice) }
                // What only the built-in layout has to set does nothing for an extension's in its place.
                if (skin == NowPlayingLayout.VINYL && !choice.isReplaced) {
                    SettingsRow(
                        icon = SfIcons.Appearance,
                        title = stringResource(R.string.vinyl_appearance),
                        trailing = { Chevron() },
                        onClick = { onOpenAppearance(SettingsChoiceKind.VINYL_APPEARANCE) },
                    )
                }
                if (skin == NowPlayingLayout.TAPE_DECK && !choice.isReplaced) {
                    TapeDeckAppearanceRow { onOpenAppearance(SettingsChoiceKind.TAPE_DECK_APPEARANCE) }
                }
                if (skin == NowPlayingLayout.SPEAKER && !choice.isReplaced) {
                    SettingsRow(
                        icon = SfIcons.Appearance,
                        title = stringResource(R.string.speaker_appearance),
                        trailing = { Chevron() },
                        onClick = { onOpenAppearance(SettingsChoiceKind.SPEAKER_APPEARANCE) },
                    )
                }
                if (skin == NowPlayingLayout.SPECTRUM && !choice.isReplaced) {
                    SettingsRow(
                        icon = SfIcons.Appearance,
                        title = stringResource(R.string.spectrum_appearance),
                        trailing = { Chevron() },
                        onClick = { onOpenAppearance(SettingsChoiceKind.SPECTRUM_APPEARANCE) },
                    )
                }
                HideVolumeBarRow(draft.hideVolumeFor(choice)) { draft.setHideVolumeFor(choice, it) }
                val themeOptions = if (skin == NowPlayingLayout.DEFAULT) {
                    listOf(PlayerTheme.DEFAULT, PlayerTheme.LEGACY, PlayerTheme.SIMPLE, PlayerTheme.APP_THEME)
                } else {
                    listOf(PlayerTheme.SOLID, PlayerTheme.DEFAULT, PlayerTheme.LEGACY, PlayerTheme.SIMPLE, PlayerTheme.APP_THEME)
                }
                val skinTheme = themeOf(choice).let { current ->
                    if (current in themeOptions) current else themeOptions.first()
                }
                SettingsRow(
                    icon = SfIcons.Gradient,
                    title = stringResource(R.string.player_theme),
                    subtitle = skinTheme.description(),
                )
                SegmentedControl(
                    options = themeOptions.map { it.localizedLabel() },
                    selectedIndex = themeOptions.indexOf(skinTheme).coerceAtLeast(0),
                    onSelect = {
                        val picked = themeOptions[it]
                        val extension = choice.extensionKey
                        if (extension != null) {
                            AppSettings.setExtensionLayoutTheme(extension, picked)
                        } else {
                            draft.setThemeFor(skin, picked)
                            AppSettings.setPlayerThemeFor(skin, picked)
                        }
                    },
                    modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, top = 4.dp, bottom = 8.dp),
                )
                if (choice.isReplaced) return@Column
                if (skin == NowPlayingLayout.VINYL) {
                    SettingsRow(
                        icon = SfIcons.Album,
                        title = stringResource(R.string.vinyl_landscape_full_disc),
                        subtitle = stringResource(R.string.vinyl_landscape_full_disc_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = vinylLandscapeFullDisc,
                                onCheckedChange = AppSettings::setVinylLandscapeFullDisc,
                            )
                        },
                        onClick = { AppSettings.setVinylLandscapeFullDisc(!vinylLandscapeFullDisc) },
                    )
                }
                if (skin == NowPlayingLayout.TAPE_DECK) TapeDeckWholeReelsRow()
                if (skin == NowPlayingLayout.POSTER) {
                    SettingsRow(
                        icon = SfIcons.GraphicEq,
                        title = stringResource(R.string.poster_visualizer),
                        subtitle = stringResource(R.string.poster_visualizer_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = posterVisualizer,
                                onCheckedChange = AppSettings::setPosterVisualizer,
                            )
                        },
                        onClick = { AppSettings.setPosterVisualizer(!posterVisualizer) },
                    )
                    SettingsRow(
                        icon = SfIcons.Notes,
                        title = stringResource(R.string.synced_lyrics),
                        subtitle = stringResource(R.string.poster_live_lyrics_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = syncedLyrics,
                                onCheckedChange = AppSettings::setSyncedLyrics,
                            )
                        },
                        onClick = { AppSettings.setSyncedLyrics(!syncedLyrics) },
                    )
                    SettingsRow(
                        icon = SfIcons.AutoAwesome,
                        title = stringResource(R.string.poster_interactive_lyrics),
                        subtitle = stringResource(R.string.poster_interactive_lyrics_subtitle),
                        titleMaxLines = 2,
                        trailing = {
                            IosSwitch(
                                checked = posterInteractiveLyrics,
                                onCheckedChange = AppSettings::setPosterInteractiveLyrics,
                            )
                        },
                        onClick = { AppSettings.setPosterInteractiveLyrics(!posterInteractiveLyrics) },
                    )
                    if (posterInteractiveLyrics) {
                        SettingsRow(
                            icon = SfIcons.AutoAwesome,
                            title = stringResource(R.string.poster_word_zoom),
                            subtitle = stringResource(R.string.poster_word_zoom_subtitle),
                            titleMaxLines = 2,
                            trailing = {
                                IosSwitch(
                                    checked = posterWordZoom,
                                    onCheckedChange = AppSettings::setPosterWordZoom,
                                )
                            },
                            onClick = { AppSettings.setPosterWordZoom(!posterWordZoom) },
                        )
                    }
                    if (!localOnly) {
                        SettingsRow(
                            icon = SfIcons.AutoAwesome,
                            title = stringResource(R.string.poster_animated_artwork),
                            subtitle = stringResource(R.string.poster_animated_artwork_subtitle),
                            titleMaxLines = 2,
                            trailing = {
                                IosSwitch(
                                    checked = posterAnimatedArtwork,
                                    onCheckedChange = AppSettings::setPosterAnimatedArtwork,
                                )
                            },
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
                            trailing = {
                                IosSwitch(
                                    checked = draft.fullBleed,
                                    onCheckedChange = { draft.fullBleed = it },
                                )
                            },
                            onClick = { draft.fullBleed = !draft.fullBleed },
                        )
                    }
                    if (!draft.fullBleed || !fullBleedArtworkAvailable(windowWidth)) {
                        SettingsRow(
                            icon = SfIcons.Appearance,
                            title = stringResource(R.string.native_aspect_cover_art),
                            subtitle = stringResource(R.string.native_aspect_cover_art_subtitle),
                            trailing = {
                                IosSwitch(
                                    checked = draft.nativeAspect,
                                    onCheckedChange = { draft.nativeAspect = it },
                                )
                            },
                            onClick = { draft.nativeAspect = !draft.nativeAspect },
                        )
                    }
                    SettingsRow(
                        icon = SfIcons.GraphicEq,
                        title = stringResource(R.string.graphics_audio_visualizer),
                        subtitle = stringResource(R.string.graphics_audio_visualizer_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = audioVisualizer,
                                onCheckedChange = AppSettings::setAudioVisualizer,
                            )
                        },
                        onClick = { AppSettings.setAudioVisualizer(!audioVisualizer) },
                    )
                    SettingsRow(
                        icon = SfIcons.Tune,
                        title = stringResource(R.string.seekbar_style),
                        subtitle = stringResource(R.string.seekbar_style_subtitle),
                    )
                    SegmentedControl(
                        options = SeekbarStyle.entries.map { it.localizedLabel() },
                        selectedIndex = draft.seekbarStyle.ordinal,
                        onSelect = { draft.seekbarStyle = SeekbarStyle.entries[it] },
                        modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, top = 4.dp, bottom = 8.dp),
                    )
                    if (!localOnly) {
                        SettingsRow(
                            icon = SfIcons.AutoAwesome,
                            title = stringResource(R.string.animated_cover_art),
                            subtitle = stringResource(R.string.animated_cover_art_subtitle),
                            trailing = {
                                IosSwitch(
                                    checked = coversEnabled,
                                    onCheckedChange = AppSettings::setAnimatedCanvas,
                                )
                            },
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
                                checked = draft.cellular,
                                onCheckedChange = { draft.cellular = it },
                                icon = SfIcons.SignalCellularAlt,
                            )
                            SettingsSubRow(
                                stringResource(R.string.spotify_canvas_auto_hide),
                                checked = draft.autoHide,
                                onCheckedChange = { draft.autoHide = it },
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

@Composable
internal fun NowPlayingAppearanceEditorPage(
    choice: SettingsChoiceKind,
    artwork: String?,
    windowHeight: Dp,
    bottomClearance: Dp,
    modifier: Modifier = Modifier,
) {
    when (choice) {
        SettingsChoiceKind.VINYL_APPEARANCE -> {
            val appearance by AppSettings.vinylAppearance.collectAsStateWithLifecycle()
            VinylAppearanceEditor(
                appearance,
                AppSettings::setVinylAppearance,
                artwork,
                modifier,
                availableHeight = windowHeight,
                bottomContentPadding = bottomClearance,
            )
        }
        SettingsChoiceKind.TAPE_DECK_APPEARANCE -> {
            val appearance by AppSettings.tapeDeckAppearance.collectAsStateWithLifecycle()
            TapeDeckAppearanceEditor(
                appearance,
                AppSettings::setTapeDeckAppearance,
                artwork,
                modifier,
                availableHeight = windowHeight,
                bottomContentPadding = bottomClearance,
            )
        }
        SettingsChoiceKind.SPEAKER_APPEARANCE -> {
            val appearance by AppSettings.speakerAppearance.collectAsStateWithLifecycle()
            SpeakerAppearanceEditor(
                appearance,
                AppSettings::setSpeakerAppearance,
                artwork,
                modifier,
                availableHeight = windowHeight,
                bottomContentPadding = bottomClearance,
            ) {
                val full = appearance.fullSpeaker
                SettingsRow(
                    icon = SfIcons.Fullscreen,
                    title = stringResource(R.string.speaker_show_whole),
                    subtitle = stringResource(R.string.speaker_show_whole_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = full,
                            onCheckedChange = { AppSettings.setSpeakerAppearance(appearance.copy(fullSpeaker = it)) },
                        )
                    },
                    onClick = { AppSettings.setSpeakerAppearance(appearance.copy(fullSpeaker = !full)) },
                )
                val moving = appearance.moveWithMusic
                SettingsRow(
                    icon = SfIcons.GraphicEq,
                    title = stringResource(R.string.speaker_move_with_music),
                    subtitle = stringResource(R.string.speaker_move_with_music_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = moving,
                            onCheckedChange = { AppSettings.setSpeakerAppearance(appearance.copy(moveWithMusic = it)) },
                        )
                    },
                    onClick = { AppSettings.setSpeakerAppearance(appearance.copy(moveWithMusic = !moving)) },
                )
            }
        }
        SettingsChoiceKind.SPECTRUM_APPEARANCE -> {
            val appearance by AppSettings.spectrumAppearance.collectAsStateWithLifecycle()
            SpectrumAppearanceEditor(
                appearance,
                AppSettings::setSpectrumAppearance,
                artwork,
                modifier,
                availableHeight = windowHeight,
                bottomContentPadding = bottomClearance,
            )
        }
        else -> Unit
    }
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

@Composable
private fun HideVolumeBarRow(hidden: Boolean, onChange: (Boolean) -> Unit) {
    SettingsRow(
        icon = SfIcons.VolumeOff,
        title = stringResource(R.string.hide_volume_bar),
        trailing = { IosSwitch(checked = hidden, onCheckedChange = onChange) },
        onClick = { onChange(!hidden) },
    )
}
