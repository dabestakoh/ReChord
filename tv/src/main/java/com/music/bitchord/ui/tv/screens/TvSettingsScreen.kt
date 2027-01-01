package com.music.bitchord.ui.tv.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.session.MediaController
import com.music.bitchord.BuildConfig
import com.music.bitchord.data.AppUpdateChecker
import com.music.bitchord.data.model.AutoplayMode
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.ReplayGainMode
import com.music.bitchord.data.settings.TvLyricsMode
import com.music.bitchord.data.settings.TvSettings
import com.music.bitchord.data.settings.setSeekIncrementSeconds
import com.music.bitchord.data.settings.effectiveTvLyricsMode
import com.music.bitchord.data.settings.nextTvLyricsStyle
import com.music.bitchord.data.settings.tvLyricsStyleLabel
import com.music.bitchord.data.settings.tvPlayerLayoutSummary
import com.music.bitchord.playback.refreshAutoplayMode
import com.music.bitchord.ui.MainViewModel
import com.music.bitchord.ui.tv.TvAppMark
import com.music.bitchord.ui.tv.components.TvChromePinned
import com.music.bitchord.ui.tv.components.TvListHeader
import com.music.bitchord.ui.tv.components.TvListRow
import com.music.bitchord.ui.tv.dialogs.TvAboutDialog
import com.music.bitchord.ui.tv.dialogs.TvEqualizerDialog
import com.music.bitchord.ui.tv.dialogs.TvLyricsSourcesDialog
import com.music.bitchord.ui.tv.dialogs.TvPlayerLayoutDialog
import com.music.bitchord.ui.tv.dialogs.TvRefreshRateDialog
import com.music.bitchord.ui.tv.dialogs.TvReplayGainDialog
import com.music.bitchord.ui.tv.dialogs.TvScrobbleDialog
import com.music.bitchord.ui.tv.dialogs.buildVersionLabel
import com.music.bitchord.ui.tv.dialogs.replayGainSummary
import androidx.compose.ui.res.stringResource
import com.music.bitchord.R
import com.music.bitchord.data.settings.TvPlayerStyle
import com.music.bitchord.ui.tv.dialogs.TvAccentStyleDialog
import com.music.bitchord.ui.tv.dialogs.TvBackdropDialog
import com.music.bitchord.ui.tv.dialogs.TvFontDialog
import com.music.bitchord.ui.tv.dialogs.TvThemeDialog
import com.music.bitchord.ui.tv.dialogs.TvUpdateDialog
import com.music.bitchord.ui.tv.dialogs.accentStyleLabelRes
import com.music.bitchord.ui.tv.dialogs.appBackdropLabelRes
import com.music.bitchord.ui.tv.dialogs.tvFontLabel
import com.music.bitchord.ui.tv.display.TvRefreshRateController
import com.music.bitchord.ui.tv.personalization.AppThemeOption
import com.music.bitchord.ui.tv.theme.LocalTvGraphicsBudget
import com.music.bitchord.ui.tv.theme.TvDimensions
import com.music.bitchord.ui.tv.theme.TvGlass
import com.music.bitchord.ui.tv.theme.TvType

// Discord Rich Presence is hidden on TV for now; TvDiscordDialog is kept for when it returns.
private enum class SettingsSheet { Theme, AccentStyle, AppBackdrop, Font, RefreshRate, Equalizer, ReplayGain, PlayerLayout, Scrobbling, LyricsSources, Update, About }

private const val DefaultBlurb = "Playback, sound and display preferences for ReChord on this TV."

/**
 * Settings, as tvOS lays it out: the app on the left with a plain description of
 * whatever row has focus, the grouped rows on the right. Values are written out
 * ("On", "6 s") and change in place on select; rows that need a choice open one.
 */
@Composable
fun TvSettingsScreen(
    viewModel: MainViewModel,
    mediaController: MediaController? = null,
    onOpenAccount: () -> Unit,
    onRunSetupAgain: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TvChromePinned()
    val blurbState = remember { TvSettingsBlurbState() }
    var sheet by remember { mutableStateOf<SettingsSheet?>(null) }
    val update by AppUpdateChecker.available.collectAsState()

    Row(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(top = TvDimensions.ContentTop),
    ) {
        TvSettingsBrandColumn(
            blurbState = blurbState,
            modifier = Modifier
                .weight(0.42f)
                .fillMaxHeight()
                .padding(start = 32.dp, end = 16.dp),
        )

        val settingsListState = rememberLazyListState()
        val fadeSettingsTop by remember { derivedStateOf { settingsListState.canScrollBackward } }
        LazyColumn(
            state = settingsListState,
            modifier = Modifier
                .weight(0.58f)
                .fillMaxHeight()
                .graphicsLayer {
                    compositingStrategy = if (fadeSettingsTop) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                }
                .drawWithContent {
                    drawContent()
                    if (fadeSettingsTop) {
                        val frac = (22.dp.toPx() / size.height.coerceAtLeast(1f)).coerceAtMost(0.10f)
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                frac to Color.Black,
                                1f to Color.Black,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                },
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = TvDimensions.SafeMarginHorizontal, bottom = 38.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            item { TvListHeader("Account") }
            item {
                val signedIn by viewModel.signedIn.collectAsState()
                val account by viewModel.account.collectAsState()
                TvListRow(
                    title = "YouTube Music",
                    value = if (signedIn) account?.name ?: "Signed In" else "Sign In",
                    onFocused = { blurbState.text = "Your library, playlists and recommendations come from this account." },
                    onClick = onOpenAccount,
                )
            }

            item { TvListHeader("Playback") }
            item {
                val automix by AppSettings.smartFadeEnabled.collectAsState()
                TvListRow(
                    title = "Automix",
                    value = onOff(automix),
                    onFocused = { blurbState.text = "Blends one song into the next, matched to their tempo." },
                    onClick = { AppSettings.setSmartFadeEnabled(!automix) },
                )
            }
            item {
                val crossfade by AppSettings.crossfadeSeconds.collectAsState()
                TvListRow(
                    title = "Crossfade",
                    value = if (crossfade > 0) "$crossfade s" else "Off",
                    onFocused = { blurbState.text = "Fades each song out as the next one fades in. Select to change the length." },
                    onClick = {
                        AppSettings.setCrossfadeSeconds(
                            when (crossfade) {
                                0 -> 3
                                3 -> 6
                                6 -> 10
                                else -> 0
                            },
                        )
                    },
                )
            }
            item {
                val seekSeconds by AppSettings.seekIncrementSeconds.collectAsState()
                TvListRow(
                    title = "Seek interval",
                    value = "$seekSeconds s",
                    onFocused = { blurbState.text = "How far D-pad left and right jump when scrubbing on the player bar." },
                    onClick = {
                        val steps = listOf(1, 3, 5, 10, 15, 20)
                        val next = steps.firstOrNull { it > seekSeconds } ?: steps.first()
                        AppSettings.setSeekIncrementSeconds(next)
                    },
                )
            }
            item {
                val autoplay by AppSettings.autoplay.collectAsState()
                TvListRow(
                    title = "Autoplay",
                    value = onOff(autoplay),
                    onFocused = { blurbState.text = "When the queue ends, keeps playing music similar to what you were listening to." },
                    onClick = { AppSettings.setAutoplay(!autoplay) },
                )
            }
            item {
                val autoplayMode by AppSettings.autoplayMode.collectAsState()
                TvListRow(
                    title = "Autoplay Algorithm",
                    value = if (autoplayMode == AutoplayMode.FAMILIAR) "Familiar" else "Discovery",
                    onFocused = { blurbState.text = "Familiar favors artists and tracks you already love. Discovery branches out to fresh similar music." },
                    onClick = {
                        val next = if (autoplayMode == AutoplayMode.FAMILIAR) {
                            AutoplayMode.DISCOVERY
                        } else {
                            AutoplayMode.FAMILIAR
                        }
                        AppSettings.setAutoplayMode(next)
                        mediaController?.refreshAutoplayMode()
                    },
                )
            }
            item {
                val filterAiMusic by AppSettings.filterAiMusic.collectAsState()
                TvListRow(
                    title = "Filter AI Music",
                    value = onOff(filterAiMusic),
                    onFocused = { blurbState.text = "Hides AI-generated YouTube songs from Home, Search, and Radio." },
                    onClick = { AppSettings.setFilterAiMusic(!filterAiMusic) },
                )
            }
            item {
                val skipSilence by AppSettings.skipSilence.collectAsState()
                TvListRow(
                    title = "Skip Silence",
                    value = onOff(skipSilence),
                    onFocused = { blurbState.text = "Skips over silent stretches at the start and end of songs." },
                    onClick = { AppSettings.setSkipSilence(!skipSilence) },
                )
            }

            item { TvListHeader("Sound") }
            item {
                val eqEnabled by AppSettings.equalizerEnabled.collectAsState()
                TvListRow(
                    title = "Equalizer",
                    value = onOff(eqEnabled),
                    onFocused = { blurbState.text = "Shape the sound with presets or seven bands of your own." },
                    onClick = { sheet = SettingsSheet.Equalizer },
                )
            }
            item {
                val spatial by AppSettings.spatialAudio.collectAsState()
                TvListRow(
                    title = "Spatial Audio",
                    value = onOff(spatial),
                    onFocused = { blurbState.text = "Expands stereo music into a wider soundstage. Automatically bypassed for Dolby Atmos." },
                    onClick = { AppSettings.setSpatialAudio(!spatial) },
                )
            }
            item {
                val loudness by AppSettings.loudnessNormalization.collectAsState()
                TvListRow(
                    title = "Sound Check",
                    value = onOff(loudness),
                    onFocused = { blurbState.text = "Plays every song at the same perceived loudness." },
                    onClick = { AppSettings.setLoudnessNormalization(!loudness) },
                )
            }
            item {
                val replayGainMode by AppSettings.replayGainMode.collectAsState()
                val replayGainPreamp by AppSettings.replayGainPreampDb.collectAsState()
                TvListRow(
                    title = "ReplayGain",
                    value = replayGainSummary(replayGainMode, replayGainPreamp),
                    onFocused = { blurbState.text = "Balances track or album loudness using embedded ReplayGain tags and preamp." },
                    onClick = { sheet = SettingsSheet.ReplayGain },
                )
            }

            item { TvListHeader("Now Playing") }
            item {
                val playerLayout by TvSettings.tvPlayerLayout.collectAsState()
                val vinylFullDisc by TvSettings.tvVinylFullDisc.collectAsState()
                val tapeDeckWholeReels by TvSettings.tvTapeDeckWholeReels.collectAsState()
                val tapeDeckReelsLevel by TvSettings.tvTapeDeckReelsLevel.collectAsState()
                val speakerFull by TvSettings.tvSpeakerFull.collectAsState()
                val spectrumStyle by TvSettings.tvSpectrumStyle.collectAsState()
                TvListRow(
                    title = "Player Layout",
                    value = tvPlayerLayoutSummary(
                        playerLayout,
                        vinylFullDisc,
                        tapeDeckWholeReels,
                        tapeDeckReelsLevel,
                        speakerFull,
                        spectrumStyle,
                    ),
                    onFocused = { blurbState.text = "Choose Default, Spectrum, Vinyl turntable, Poster artwork, Tape deck, or Speaker layout for Now Playing." },
                    onClick = { sheet = SettingsSheet.PlayerLayout },
                )
            }
            item {
                val playerLayout by TvSettings.tvPlayerLayout.collectAsState()
                val explicitLyricsMode by TvSettings.tvLyricsMode.collectAsState()
                val effectiveLyrics = effectiveTvLyricsMode(playerLayout, explicitLyricsMode)
                TvListRow(
                    title = "Lyrics Display",
                    value = effectiveLyrics.label,
                    onFocused = { blurbState.text = "Switch right-side lyrics between Normal scrolling and large Interactive lyrics on any layout." },
                    onClick = {
                        TvSettings.setTvLyricsMode(
                            if (effectiveLyrics == TvLyricsMode.NORMAL) TvLyricsMode.INTERACTIVE else TvLyricsMode.NORMAL,
                        )
                    },
                )
            }
            item {
                val lyricsStyle by AppSettings.lyricsStyle.collectAsState()
                TvListRow(
                    title = "Lyrics Style",
                    value = tvLyricsStyleLabel(lyricsStyle),
                    onFocused = { blurbState.text = "Choose the highlight effect for Normal scrolling lyrics: Rise & Glow, Wave, Word Lift, or Plain." },
                    onClick = { AppSettings.setLyricsStyle(nextTvLyricsStyle(lyricsStyle, 1)) },
                )
            }
            item {
                val autoTranslateLyrics by AppSettings.autoTranslateLyrics.collectAsState()
                TvListRow(
                    title = "Auto-Translate Lyrics",
                    value = onOff(autoTranslateLyrics),
                    onFocused = { blurbState.text = "Automatically translates foreign-language lyrics when a song loads." },
                    onClick = { AppSettings.setAutoTranslateLyrics(!autoTranslateLyrics) },
                )
            }
            item {
                val autoRomanizeLyrics by AppSettings.autoRomanizeLyrics.collectAsState()
                TvListRow(
                    title = "Auto-Romanize Lyrics",
                    value = onOff(autoRomanizeLyrics),
                    onFocused = { blurbState.text = "Automatically shows romanized pronunciation for non-Latin lyrics." },
                    onClick = { AppSettings.setAutoRomanizeLyrics(!autoRomanizeLyrics) },
                )
            }
            item {
                val swapTranslatedLyrics by AppSettings.swapTranslatedLyrics.collectAsState()
                TvListRow(
                    title = "Swap Translated Lyrics",
                    value = onOff(swapTranslatedLyrics),
                    onFocused = { blurbState.text = "Shows translated or romanized lyrics large as the main text with the original smaller underneath." },
                    onClick = { AppSettings.setSwapTranslatedLyrics(!swapTranslatedLyrics) },
                )
            }
            item {
                val syncedLyrics by AppSettings.syncedLyrics.collectAsState()
                TvListRow(
                    title = "Synced Lyrics",
                    value = onOff(syncedLyrics),
                    onFocused = { blurbState.text = "Lyrics that follow along with the song, line by line." },
                    onClick = { AppSettings.setSyncedLyrics(!syncedLyrics) },
                )
            }
            item {
                val lyricsSources by AppSettings.lyricsSources.collectAsState()
                TvListRow(
                    title = "Lyrics Sources",
                    value = "${lyricsSources.size} On",
                    onFocused = { blurbState.text = "Choose which lyric databases to ask, and in what order." },
                    onClick = { sheet = SettingsSheet.LyricsSources },
                )
            }
            item {
                val canvas by AppSettings.animatedCanvas.collectAsState()
                TvListRow(
                    title = "Motion Artwork",
                    value = onOff(canvas),
                    onFocused = { blurbState.text = "Plays a song's looping video artwork behind the player, when it has one." },
                    onClick = { AppSettings.setAnimatedCanvas(!canvas) },
                )
            }
            item {
                val lyricsCanvas by TvSettings.tvLyricsCanvasEnabled.collectAsState()
                TvListRow(
                    title = "Motion Artwork in Lyrics",
                    value = onOff(lyricsCanvas),
                    onFocused = { blurbState.text = "Keeps the video artwork playing behind full-screen lyrics." },
                    onClick = { TvSettings.setTvLyricsCanvasEnabled(!lyricsCanvas) },
                )
            }
            item {
                val nerdStats by AppSettings.showNerdStats.collectAsState()
                TvListRow(
                    title = "Stats for Nerds",
                    value = onOff(nerdStats),
                    onFocused = { blurbState.text = "Shows the codec, bitrate and sample rate of what's playing." },
                    onClick = { AppSettings.setShowNerdStats(!nerdStats) },
                )
            }

            item { TvListHeader("Display") }
            item {
                val themeId by TvSettings.tvTheme.collectAsState()
                TvListRow(
                    title = "Appearance",
                    value = AppThemeOption.fromId(themeId).title,
                    onFocused = { blurbState.text = "The background behind ReChord's pages." },
                    onClick = { sheet = SettingsSheet.Theme },
                )
            }
            item {
                val accentStyle by AppSettings.accentStyle.collectAsState()
                TvListRow(
                    title = stringResource(R.string.accent_color),
                    value = stringResource(accentStyleLabelRes(accentStyle)),
                    onFocused = { blurbState.text = "Changes highlights and surface tint across ReChord on this TV." },
                    onClick = { sheet = SettingsSheet.AccentStyle },
                )
            }
            item {
                val appBackdrop by AppSettings.appBackdropStyle.collectAsState()
                TvListRow(
                    title = stringResource(R.string.app_backdrop),
                    value = stringResource(appBackdropLabelRes(appBackdrop)),
                    onFocused = { blurbState.text = "Choose ambient glow, static gradient, or solid background behind pages." },
                    onClick = { sheet = SettingsSheet.AppBackdrop },
                )
            }
            item {
                val appFont by AppSettings.appFont.collectAsState()
                TvListRow(
                    title = "Font",
                    value = tvFontLabel(appFont),
                    onFocused = { blurbState.text = "Switches between Default SF Pro, Legacy cut, and Siglo." },
                    onClick = { sheet = SettingsSheet.Font },
                )
            }
            item {
                val playerStyle by TvSettings.tvPlayerStyle.collectAsState()
                TvListRow(
                    title = "Player Background",
                    value = playerStyle.label,
                    onFocused = { blurbState.text = "What Now Playing shows behind the song: Artwork colors, App Theme, or AMOLED black." },
                    onClick = {
                        val styles = TvPlayerStyle.entries
                        TvSettings.setTvPlayerStyle(styles[(playerStyle.ordinal + 1) % styles.size])
                    },
                )
            }
            item {
                val showTotal by AppSettings.showTotalDuration.collectAsState()
                val showTotalSubtitle = stringResource(R.string.show_total_duration_subtitle)
                TvListRow(
                    title = stringResource(R.string.show_total_duration),
                    value = onOff(showTotal),
                    onFocused = { blurbState.text = showTotalSubtitle },
                    onClick = { AppSettings.setShowTotalDuration(!showTotal) },
                )
            }
            item {
                val uiScale by TvSettings.tvUiScale.collectAsState()
                TvListRow(
                    title = "Interface Size",
                    value = "${(uiScale * 100).toInt()}%",
                    onFocused = { blurbState.text = "Makes everything larger or smaller. Select to step through sizes." },
                    onClick = {
                        val steps = listOf(0.8f, 0.9f, 1f, 1.1f, 1.2f, 1.3f)
                        val next = steps.firstOrNull { it > uiScale + 0.01f } ?: steps.first()
                        TvSettings.setTvUiScale(next)
                    },
                )
            }
            item {
                val refreshRate by TvRefreshRateController.preference.collectAsState()
                TvListRow(
                    title = "Refresh Rate",
                    value = refreshRate.label.substringBefore(" ("),
                    onFocused = { blurbState.text = "How often the screen redraws while you browse." },
                    onClick = { sheet = SettingsSheet.RefreshRate },
                )
            }
            item {
                val reduceMotion by AppSettings.reduceAnimation.collectAsState()
                TvListRow(
                    title = "Reduce Motion",
                    value = onOff(reduceMotion),
                    onFocused = { blurbState.text = "Calms the moving background and other decorative animation." },
                    onClick = { AppSettings.setReduceAnimation(!reduceMotion) },
                )
            }
            item {
                val reduceTransparency by AppSettings.reduceDynamicBlur.collectAsState()
                val budget = LocalTvGraphicsBudget.current
                val hardwareCapped = budget.apiLevel < 31 || budget.isLowRamDevice
                TvListRow(
                    title = "Reduce Transparency",
                    value = if (hardwareCapped) "Auto-off" else onOff(reduceTransparency),
                    onFocused = {
                        blurbState.text = if (hardwareCapped) {
                            "Live blur is automatically turned off on this TV to keep navigation smooth."
                        } else {
                            "Replaces blurred backgrounds with crisp solid surfaces. Helps on slower TVs."
                        }
                    },
                    onClick = { AppSettings.setReduceDynamicBlur(!reduceTransparency) },
                )
            }

            item { TvListHeader("Connections") }
            item {
                TvListRow(
                    title = "Scrobbling",
                    onFocused = { blurbState.text = "ListenBrainz." },
                    onClick = { sheet = SettingsSheet.Scrobbling },
                )
            }

            item { TvListHeader("General") }
            if (update != null) {
                item {
                    TvListRow(
                        title = "Software Update",
                        value = "${update?.version.orEmpty()} Available",
                        onFocused = { blurbState.text = "Download and install the new version of ReChord for TV." },
                        onClick = { sheet = SettingsSheet.Update },
                    )
                }
            }
            item {
                TvListRow(
                    title = "Set Up Again",
                    onFocused = { blurbState.text = "Go through the first-time setup again." },
                    onClick = onRunSetupAgain,
                )
            }
            item {
                TvListRow(
                    title = "About",
                    value = buildVersionLabel(BuildConfig.VERSION_NAME, BuildConfig.BUILD_NUMBER),
                    onFocused = { blurbState.text = DefaultBlurb },
                    onClick = { sheet = SettingsSheet.About },
                )
            }
        }
    }

    when (sheet) {
        SettingsSheet.Theme -> TvThemeDialog(onDismiss = { sheet = null })
        SettingsSheet.AccentStyle -> TvAccentStyleDialog(onDismiss = { sheet = null })
        SettingsSheet.AppBackdrop -> TvBackdropDialog(onDismiss = { sheet = null })
        SettingsSheet.Font -> TvFontDialog(onDismiss = { sheet = null })
        SettingsSheet.RefreshRate -> TvRefreshRateDialog(onDismiss = { sheet = null })
        SettingsSheet.Equalizer -> TvEqualizerDialog(onDismiss = { sheet = null })
        SettingsSheet.ReplayGain -> TvReplayGainDialog(onDismiss = { sheet = null })
        SettingsSheet.PlayerLayout -> TvPlayerLayoutDialog(onDismiss = { sheet = null })
        SettingsSheet.Scrobbling -> TvScrobbleDialog(onDismiss = { sheet = null })
        SettingsSheet.LyricsSources -> TvLyricsSourcesDialog(onDismiss = { sheet = null })
        SettingsSheet.Update -> update?.let { TvUpdateDialog(update = it, onDismiss = { sheet = null }) }
        SettingsSheet.About -> TvAboutDialog(onDismiss = { sheet = null })
        null -> Unit
    }
}

private class TvSettingsBlurbState {
    var text by mutableStateOf(DefaultBlurb)
}

@Composable
private fun TvSettingsBrandColumn(
    blurbState: TvSettingsBlurbState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        TvAppMark(size = 120.dp)
        Spacer(modifier = Modifier.height(22.dp))
        AnimatedContent(
            targetState = blurbState.text,
            transitionSpec = { fadeIn().togetherWith(fadeOut()) },
            label = "settingsBlurb",
        ) { text ->
            Text(
                text = text,
                style = TvType.Callout,
                color = TvGlass.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 272.dp),
            )
        }
    }
}

private fun onOff(value: Boolean) = if (value) "On" else "Off"
