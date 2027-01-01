package com.music.bitchord.ui.tv.dialogs

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import com.music.bitchord.ui.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import com.music.bitchord.ui.icons.rounded.LockOpen
import com.music.bitchord.ui.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.Person
import com.music.bitchord.ui.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Settings
import com.music.bitchord.ui.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.music.bitchord.BuildConfig
import com.music.bitchord.auth.GoogleAccountSession
import com.music.bitchord.auth.WebSessionMode
import com.music.bitchord.auth.YouTubeProfile
import com.music.bitchord.data.lyrics.LyricsSource
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.ReplayGainMode
import com.music.bitchord.data.settings.TvPinThrottle
import com.music.bitchord.data.settings.TvSettings
import java.util.Locale
import kotlin.math.ceil
import kotlinx.coroutines.delay
import com.music.bitchord.ui.MainViewModel
import com.music.bitchord.ui.configureTvSignInWebView
import com.music.bitchord.ui.onSignedIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.res.stringResource
import com.music.bitchord.R
import com.music.bitchord.data.settings.AccentStyle
import com.music.bitchord.data.settings.AppBackdropStyle
import com.music.bitchord.data.settings.AppFont
import com.music.bitchord.ui.tv.theme.LocalTvGraphicsBudget
import com.music.bitchord.ui.tv.TvAppMark
import com.music.bitchord.ui.tv.auth.TvAuthServer
import com.music.bitchord.ui.tv.auth.TvQrCodeView
import com.music.bitchord.ui.tv.components.TvActivityIndicator
import com.music.bitchord.ui.tv.components.TvArtwork
import com.music.bitchord.ui.tv.components.TvButton
import com.music.bitchord.ui.tv.components.TvDialog
import com.music.bitchord.ui.tv.components.TvDialogButton
import com.music.bitchord.ui.tv.components.TvListRow
import com.music.bitchord.ui.tv.components.TvTextField
import com.music.bitchord.ui.tv.components.tvClick
import com.music.bitchord.ui.tv.components.tvInitialFocus
import com.music.bitchord.ui.tv.components.tvLift
import com.music.bitchord.ui.tv.components.tvPlatter
import com.music.bitchord.ui.tv.display.TvRefreshRateController
import com.music.bitchord.ui.tv.display.TvRefreshRatePreference
import com.music.bitchord.ui.tv.personalization.AppThemeOption
import com.music.bitchord.ui.tv.theme.TvGlass
import com.music.bitchord.ui.tv.theme.TvType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun TvDiscordDialog(onDismiss: () -> Unit) {
    val enabled by AppSettings.discordRpcEnabled.collectAsState()
    val savedToken by AppSettings.discordToken.collectAsState()
    val sessionExpired by AppSettings.discordSessionExpired.collectAsState()
    var token by remember { mutableStateOf(savedToken) }
    val active = enabled && savedToken.isNotBlank()
    val cleanedSaved = savedToken.trim().trim('"').trim()
    val cleanedToken = token.trim().trim('"').trim()
    val tokenChanged = cleanedToken.isNotBlank() && cleanedToken != cleanedSaved

    TvDialog(
        title = "Discord",
        message = if (sessionExpired && savedToken.isNotBlank()) {
            "Session expired — paste a new Discord token to reconnect."
        } else {
            "Show what you're listening to in your Discord status."
        },
        onDismissRequest = onDismiss,
    ) {
        TvTextField(
            value = token,
            onValueChange = { token = it },
            placeholder = "Discord Token",
            modifier = Modifier.tvInitialFocus(),
        )
        Spacer(modifier = Modifier.height(16.dp))
        if (active && (tokenChanged || sessionExpired)) {
            TvDialogButton(
                text = if (sessionExpired) "Reconnect" else "Save Token",
                enabled = cleanedToken.isNotBlank() && (!sessionExpired || tokenChanged),
                onClick = {
                    AppSettings.setDiscordToken(cleanedToken)
                    AppSettings.setDiscordRpcEnabled(true)
                    onDismiss()
                },
            )
            Spacer(modifier = Modifier.height(6.dp))
            TvDialogButton(
                text = "Turn Off",
                onClick = {
                    AppSettings.setDiscordRpcEnabled(false)
                    onDismiss()
                },
            )
        } else {
            TvDialogButton(
                text = if (active) "Turn Off" else "Turn On",
                enabled = active || cleanedToken.isNotBlank(),
                onClick = {
                    if (active) {
                        AppSettings.setDiscordRpcEnabled(false)
                    } else {
                        AppSettings.setDiscordToken(cleanedToken)
                        AppSettings.setDiscordRpcEnabled(true)
                    }
                    onDismiss()
                },
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        TvDialogButton(text = "Cancel", onClick = onDismiss)
    }
}

@Composable
fun TvScrobbleDialog(onDismiss: () -> Unit) {
    val listenBrainzEnabled by AppSettings.listenBrainzEnabled.collectAsState()
    val listenBrainzToken by AppSettings.listenBrainzToken.collectAsState()

    TvDialog(
        title = "Scrobbling",
        message = "Connect these on the ReChord phone app; the TV uses the same accounts.",
        onDismissRequest = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            TvListRow(
                title = "ListenBrainz",
                value = if (listenBrainzEnabled && listenBrainzToken.isNotBlank()) "Connected" else "Not Connected",
                enabled = false,
                onClick = {},
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        TvDialogButton(text = "OK", onClick = onDismiss, initialFocus = true)
    }
}

internal fun buildVersionLabel(versionName: String, buildNumber: String): String =
    if (buildNumber.isBlank()) versionName else "$versionName (b$buildNumber)"

internal fun replayGainSummary(mode: ReplayGainMode, preampDb: Float): String {
    val label = when (mode) {
        ReplayGainMode.OFF -> return "Off"
        ReplayGainMode.TRACK -> "Track"
        ReplayGainMode.ALBUM -> "Album"
        ReplayGainMode.SMART -> "Smart"
    }
    return if (preampDb == 0f) label else "$label · ${formatSignedDb(preampDb)}"
}

private fun formatSignedDb(db: Float): String =
    if (db >= 0f) String.format(Locale.US, "+%.1f dB", db) else String.format(Locale.US, "%.1f dB", db)

@Composable
fun TvReplayGainDialog(onDismiss: () -> Unit) {
    val mode by AppSettings.replayGainMode.collectAsState()
    val preampDb by AppSettings.replayGainPreampDb.collectAsState()
    val preventClipping by AppSettings.replayGainPreventClipping.collectAsState()

    val modes = remember {
        listOf(
            Triple(ReplayGainMode.OFF, "Off", "Do not apply ReplayGain tags."),
            Triple(ReplayGainMode.TRACK, "Track", "Normalize each song to its own track gain."),
            Triple(ReplayGainMode.ALBUM, "Album", "Keep an album's relative loudness between tracks."),
            Triple(ReplayGainMode.SMART, "Smart", "Use album gain for albums and track gain elsewhere."),
        )
    }

    TvDialog(
        title = "ReplayGain",
        message = "Applies embedded ReplayGain tags to balance loudness across tracks and albums.",
        width = 512.dp,
        onDismissRequest = onDismiss,
    ) {
        LazyColumn(
            modifier = Modifier
                .weight(1f, fill = false)
                .heightIn(max = 304.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            modes.forEach { (option, label, detail) ->
                item(key = option.name) {
                    TvListRow(
                        title = label,
                        subtitle = detail,
                        trailingIcon = if (option == mode) Icons.Rounded.Check else null,
                        modifier = if (option == mode) Modifier.tvInitialFocus() else Modifier,
                        onClick = { AppSettings.setReplayGainMode(option) },
                    )
                }
            }
            if (mode != ReplayGainMode.OFF) {
                item(key = "preamp") {
                    TvListRow(
                        title = "Preamp",
                        subtitle = "Press Left or Right to adjust (−6.0 to +6.0 dB).",
                        value = formatSignedDb(preampDb),
                        modifier = Modifier.onKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                            val delta = when (event.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_DPAD_LEFT -> -0.5f
                                KeyEvent.KEYCODE_DPAD_RIGHT -> 0.5f
                                else -> return@onKeyEvent false
                            }
                            AppSettings.setReplayGainPreampDb((preampDb + delta).coerceIn(-6f, 6f))
                            true
                        },
                        onClick = {
                            val next = if (preampDb >= 6f) -6f else (preampDb + 1f).coerceIn(-6f, 6f)
                            AppSettings.setReplayGainPreampDb(next)
                        },
                    )
                }
                item(key = "prevent_clipping") {
                    TvListRow(
                        title = "Prevent Clipping",
                        subtitle = "Limits gain using peak tags so loud passages do not distort.",
                        value = if (preventClipping) "On" else "Off",
                        onClick = { AppSettings.setReplayGainPreventClipping(!preventClipping) },
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        TvDialogButton(text = "Done", onClick = onDismiss)
    }
}

@Composable
fun TvAboutDialog(onDismiss: () -> Unit) {
    TvDialog(
        title = "ReChord",
        message = "Version ${buildVersionLabel(BuildConfig.VERSION_NAME, BuildConfig.BUILD_NUMBER)}",
        width = 480.dp,
        onDismissRequest = onDismiss,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                TvAppMark(size = 44.dp, modifier = Modifier.padding(bottom = 8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TvListRow(title = "BitChord", value = "Kushagra Singh", enabled = false, onClick = {})
                    TvListRow(title = "TV App", value = "Nithyanantha", enabled = false, onClick = {})
                    TvListRow(title = "ReChord", value = "@dabestakoh", enabled = false, onClick = {})
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Free software under GNU GPL-3.0 (no warranty). Credits: Mochy Music, Auris. Not affiliated with YouTube or Google.",
                    style = TvType.Caption,
                    color = TvGlass.TextTertiary,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            TvDialogButton(text = "OK", onClick = onDismiss, initialFocus = true)
        }
    }
}

@Composable
fun TvRefreshRateDialog(onDismiss: () -> Unit) {
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    val capabilities by TvRefreshRateController.capabilities.collectAsState()
    val current by TvRefreshRateController.preference.collectAsState()

    TvDialog(
        title = "Refresh Rate",
        message = "Now ${capabilities.currentPhysicalWidth} × ${capabilities.currentPhysicalHeight} at " +
            String.format(java.util.Locale.US, "%.0f Hz", capabilities.actualRefreshRateHz),
        onDismissRequest = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            TvRefreshRatePreference.entries.forEach { preference ->
                val supported = preference != TvRefreshRatePreference.SMOOTH_60 || capabilities.is60HzSupported
                TvListRow(
                    title = preference.label,
                    subtitle = preference.description,
                    trailingIcon = if (preference == current) Icons.Rounded.Check else null,
                    enabled = supported,
                    modifier = if (preference == current) Modifier.tvInitialFocus() else Modifier,
                    onClick = {
                        activity?.let { TvRefreshRateController.setPreference(it, preference) }
                        onDismiss()
                    },
                )
            }
        }
    }
}

@Composable
fun TvThemeDialog(onDismiss: () -> Unit) {
    val currentId by TvSettings.tvTheme.collectAsState()
    val current = AppThemeOption.fromId(currentId)

    TvDialog(title = "Appearance", onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.heightIn(min = 160.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            AppThemeOption.entries.forEach { theme ->
                TvListRow(
                    title = theme.title,
                    subtitle = theme.description,
                    trailingIcon = if (theme == current) Icons.Rounded.Check else null,
                    modifier = if (theme == current) Modifier.tvInitialFocus() else Modifier,
                    onClick = {
                        TvSettings.setTvTheme(theme.id)
                        onDismiss()
                    },
                )
            }
        }
    }
}

@Composable
fun TvAccentStyleDialog(onDismiss: () -> Unit) {
    val current by AppSettings.accentStyle.collectAsState()

    TvDialog(title = stringResource(R.string.accent_color), onDismissRequest = onDismiss) {
        LazyColumn(
            modifier = Modifier.heightIn(min = 340.dp, max = 380.dp),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            items(AccentStyle.entries, key = { it.name }) { style ->
                TvListRow(
                    title = stringResource(accentStyleLabelRes(style)),
                    subtitle = stringResource(accentStyleSubtitleRes(style)),
                    leading = {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(Color(style.swatchArgb)),
                        )
                    },
                    trailingIcon = if (style == current) Icons.Rounded.Check else null,
                    modifier = if (style == current) Modifier.tvInitialFocus() else Modifier,
                    onClick = {
                        AppSettings.setAccentStyle(style)
                        onDismiss()
                    },
                )
            }
        }
    }
}

@Composable
fun TvBackdropDialog(onDismiss: () -> Unit) {
    val current by AppSettings.appBackdropStyle.collectAsState()
    val budget = LocalTvGraphicsBudget.current

    TvDialog(title = stringResource(R.string.app_backdrop), onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.heightIn(min = 240.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            AppBackdropStyle.entries.forEach { style ->
                val subtitle = stringResource(appBackdropSubtitleRes(style)) +
                    if (style == AppBackdropStyle.AMBIENT_MESH && !budget.allowAmbientDrift) {
                        " (Static on this TV / Reduce Motion)"
                    } else {
                        ""
                    }
                TvListRow(
                    title = stringResource(appBackdropLabelRes(style)),
                    subtitle = subtitle,
                    trailingIcon = if (style == current) Icons.Rounded.Check else null,
                    modifier = if (style == current) Modifier.tvInitialFocus() else Modifier,
                    onClick = {
                        AppSettings.setAppBackdropStyle(style)
                        onDismiss()
                    },
                )
            }
        }
    }
}

@Composable
fun TvFontDialog(onDismiss: () -> Unit) {
    val current by AppSettings.appFont.collectAsState()

    TvDialog(title = "Font", onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.heightIn(min = 210.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            AppFont.entries.forEach { font ->
                TvListRow(
                    title = tvFontLabel(font),
                    subtitle = tvFontSubtitle(font),
                    trailingIcon = if (font == current) Icons.Rounded.Check else null,
                    modifier = if (font == current) Modifier.tvInitialFocus() else Modifier,
                    onClick = {
                        AppSettings.setAppFont(font)
                        onDismiss()
                    },
                )
            }
        }
    }
}

fun accentStyleLabelRes(style: AccentStyle): Int = when (style) {
    AccentStyle.RECHORD -> R.string.accent_style_rechord
    AccentStyle.DYNAMIC -> R.string.accent_style_dynamic
    AccentStyle.MONOCHROME -> R.string.accent_style_monochrome
    AccentStyle.WARM_AMBER -> R.string.accent_style_amber
    AccentStyle.STUDIO_COBALT -> R.string.accent_style_cobalt
    AccentStyle.CRIMSON -> R.string.accent_style_crimson
    AccentStyle.EMERALD -> R.string.accent_style_emerald
    AccentStyle.PASTEL_ROSE -> R.string.accent_style_pastel_rose
    AccentStyle.PASTEL_LAVENDER -> R.string.accent_style_pastel_lavender
    AccentStyle.PASTEL_SAGE -> R.string.accent_style_pastel_sage
    AccentStyle.PASTEL_SKY -> R.string.accent_style_pastel_sky
}

fun accentStyleSubtitleRes(style: AccentStyle): Int = when (style) {
    AccentStyle.RECHORD -> R.string.accent_style_rechord_subtitle
    AccentStyle.DYNAMIC -> R.string.accent_style_dynamic_subtitle
    AccentStyle.MONOCHROME -> R.string.accent_style_monochrome_subtitle
    AccentStyle.WARM_AMBER -> R.string.accent_style_amber_subtitle
    AccentStyle.STUDIO_COBALT -> R.string.accent_style_cobalt_subtitle
    AccentStyle.CRIMSON -> R.string.accent_style_crimson_subtitle
    AccentStyle.EMERALD -> R.string.accent_style_emerald_subtitle
    AccentStyle.PASTEL_ROSE -> R.string.accent_style_pastel_rose_subtitle
    AccentStyle.PASTEL_LAVENDER -> R.string.accent_style_pastel_lavender_subtitle
    AccentStyle.PASTEL_SAGE -> R.string.accent_style_pastel_sage_subtitle
    AccentStyle.PASTEL_SKY -> R.string.accent_style_pastel_sky_subtitle
}

fun appBackdropLabelRes(style: AppBackdropStyle): Int = when (style) {
    AppBackdropStyle.AMBIENT_MESH -> R.string.app_backdrop_ambient
    AppBackdropStyle.GRADIENT -> R.string.app_backdrop_gradient
    AppBackdropStyle.NONE -> R.string.app_backdrop_none
}

fun appBackdropSubtitleRes(style: AppBackdropStyle): Int = when (style) {
    AppBackdropStyle.AMBIENT_MESH -> R.string.app_backdrop_subtitle_ambient
    AppBackdropStyle.GRADIENT -> R.string.app_backdrop_subtitle_gradient
    AppBackdropStyle.NONE -> R.string.app_backdrop_subtitle_none
}

fun tvFontLabel(font: AppFont): String = when (font) {
    AppFont.DEFAULT -> "Default"
    AppFont.LEGACY -> "Legacy"
    AppFont.SIGLO -> "Siglo"
}

private fun tvFontSubtitle(font: AppFont): String = when (font) {
    AppFont.DEFAULT -> "SF Pro Display · Balanced spacing"
    AppFont.LEGACY -> "SF Pro Display · Heavier, tighter cut"
    AppFont.SIGLO -> "Siglo · Neogrotesk sans serif"
}

/**
 * Which lyric databases the player may ask, and in what order. Select turns a
 * source on or off; Left and Right move the focused one up or down the list,
 * since a remote has no way to drag. The last source left on can't be turned off.
 */
@Composable
fun TvLyricsSourcesDialog(onDismiss: () -> Unit) {
    val selected by AppSettings.lyricsSources.collectAsState()
    val savedOrder by AppSettings.lyricsSourceOrder.collectAsState()
    val order = remember(savedOrder) { LyricsSource.ordered(savedOrder) }

    TvDialog(
        title = "Lyrics Sources",
        message = "Select to turn a source on or off. Press Left or Right to change its priority for equally suitable lyrics.",
        width = 512.dp,
        onDismissRequest = onDismiss,
    ) {
        LazyColumn(
            modifier = Modifier
                .weight(1f, fill = false)
                .heightIn(max = 304.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            itemsIndexed(order, key = { _, source -> source.name }) { index, source ->
                val checked = source in selected
                TvListRow(
                    title = source.label,
                    subtitle = source.detail,
                    value = "${index + 1}",
                    leadingIcon = if (checked) Icons.Rounded.Check else null,
                    modifier = Modifier
                        .tvInitialFocus(enabled = index == 0)
                        .onKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                            val target = when (event.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_DPAD_LEFT -> index - 1
                                KeyEvent.KEYCODE_DPAD_RIGHT -> index + 1
                                else -> return@onKeyEvent false
                            }
                            if (target in order.indices) {
                                AppSettings.setLyricsSourceOrder(
                                    order.toMutableList().apply { add(target, removeAt(index)) },
                                )
                            }
                            true
                        },
                    onClick = {
                        if (checked && selected.size <= 1) return@TvListRow
                        AppSettings.setLyricsSources(if (checked) selected - source else selected + source)
                    },
                )
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        TvDialogButton(text = "Reset to Default", onClick = AppSettings::resetLyricsSourceSettings)
        Spacer(modifier = Modifier.height(6.dp))
        TvDialogButton(text = "Done", onClick = onDismiss)
    }
}
