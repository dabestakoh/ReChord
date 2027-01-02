package com.music.bitchord.ui.player.controls

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.isSpecified
import com.music.bitchord.data.model.ArtistCredit
import com.music.bitchord.data.model.CreditSegment
import com.music.bitchord.data.model.creditSegments
import com.music.bitchord.sharedui.resources.*

import org.jetbrains.compose.resources.DrawableResource
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.draw.alpha
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import com.music.bitchord.ui.icons.automirrored.rounded.VolumeDown
import com.music.bitchord.ui.icons.automirrored.rounded.VolumeUp
import com.music.bitchord.ui.icons.rounded.Cast
import com.music.bitchord.ui.icons.rounded.CastConnected
import com.music.bitchord.ui.icons.rounded.DirectionsCar
import com.music.bitchord.ui.icons.rounded.Headphones
import com.music.bitchord.ui.icons.rounded.Tv
import com.music.bitchord.ui.icons.rounded.Watch
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.vectorResource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.playback.AutoMixVisualPhase
import com.music.bitchord.playback.PlaybackPosition
import com.music.bitchord.ui.components.LINE_FADE
import com.music.bitchord.ui.components.MenuFrostDark
import com.music.bitchord.ui.components.liveMenuFrost
import com.music.bitchord.ui.graphics.fadingEdges
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics
import com.music.bitchord.ui.icons.BitChordIcons
import dev.chrisbanes.haze.HazeState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.data.NerdStats
import com.music.bitchord.data.listentogether.PartyMember
import com.music.bitchord.data.settings.TrackAnalysisState
import com.music.bitchord.data.settings.AudioQuality
import com.music.bitchord.data.settings.SeekbarStyle
import com.music.bitchord.data.model.Song
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import com.music.bitchord.ui.player.PlayerPlatform
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.automix.automixPhaseText
import com.music.bitchord.ui.player.panels.MixViewRequest
import com.music.bitchord.ui.player.panels.fadingEdges

/**
 * "Mixing", in the quality badge's place while an Automix blend runs, breathing on the same
 * beat as the bar above it. Its opacity is read in a graphics layer, so the pulse redraws the
 * label every frame without recomposing it. Plain text in the badge's own type, no icon and
 * no glow: over artwork, a white haze reads as grey fog rather than light.
 */
@Composable
internal fun MixingLabel(pulse: MixPulse, modifier: Modifier = Modifier) {
    val liveBadgeEnabled by PlayerSettings.automixLiveBadge.collectAsStateWithLifecycle()
    val liveStatus by PlayerSettings.smartMixStatus.collectAsStateWithLifecycle()
    val reduceAnimation by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
    val status = liveStatus
    val labelText = if (liveBadgeEnabled && status != null) {
        automixPhaseText(status)
    } else {
        stringResource(Res.string.mixing)
    }
    AnimatedContent(
        targetState = labelText,
        modifier = modifier
            // Opens the mix view. Plain text that takes taps: no padding, no
            // ripple, so it lays out exactly as the label always did and
            // nothing around it moves when it appears.
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { MixViewRequest.open = true }
            .graphicsLayer {
                alpha = pulse.cover * pulse.alpha(1f, restShare = MIXING_LABEL_REST)
                // A buffer to fade through would cut the blend below off from the backdrop.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .additiveChrome(LocalPlayerChrome.current),
        transitionSpec = {
            if (reduceAnimation) {
                (fadeIn(androidx.compose.animation.core.snap()) togetherWith
                    fadeOut(androidx.compose.animation.core.snap())).using(null)
            } else {
                ((fadeIn(tween(300, easing = FastOutSlowInEasing)) +
                    androidx.compose.animation.slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it / 3 }) togetherWith
                    (fadeOut(tween(180)) +
                        androidx.compose.animation.slideOutVertically(tween(180)) { -it / 3 }))
                    .using(SizeTransform(clip = false))
            }
        },
        contentAlignment = Alignment.Center,
        label = "automixInlineLabel",
    ) { shownText ->
        Text(
            text = shownText,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Medium,
                fontSize = (MaterialTheme.typography.labelMedium.fontSize.value + BADGE_SIZE_BUMP).sp,
            ),
            color = LocalPlayerAccent.current.copy(alpha = 0.85f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** How far "Upgrading quality" fades between breaths, and how long each half takes. */
private const val UPGRADING_PULSE_LOW = 0.4f
private const val UPGRADING_PULSE_MS = 900

/** The label dips only to half between beats: text fading further stops reading as a word. */
private const val MIXING_LABEL_REST = 0.5f

/**
 * Sp over labelMedium for the quality badge and what stands in for it. Was a
 * whole point at SemiBold, which shouted next to the timestamps either side.
 */
private const val BADGE_SIZE_BUMP = 0.5f

/**
 * The quality badge between the timestamps — "Lossless", "Hi-Res", a loading
 * shimmer while a lossless source is still being looked for.
 */
@Composable
internal fun PlaybackQualityLabel(
    song: Song,
    isLoading: Boolean,
    modifier: Modifier = Modifier,
    reserveSpace: Boolean = false,
) {
    val wifiQuality by PlayerSettings.audioQualityWifi.collectAsStateWithLifecycle()
    val cellularQuality by PlayerSettings.audioQualityCellular.collectAsStateWithLifecycle()
    val metered by PlayerSettings.meteredConnection.collectAsStateWithLifecycle()
    val ceilingOverride by PlayerSettings.streamCeilingOverride.collectAsStateWithLifecycle()
    val nerdStats by NerdStats.current.collectAsStateWithLifecycle()
    // Whether this playback session is even asking for a lossless stream — the
    // same computation SourceResolver.requestForNow() makes, mirrored here so
    // "Loading lossless" only appears when a lossless fetch is actually in
    // flight, not on every buffering YouTube track. Override included: while
    // the watch caps the stream nothing lossless is being looked for.
    val chosenQuality = if (metered == true) cellularQuality else wifiQuality
    val effectiveQuality = ceilingOverride
        ?.takeIf { it.ordinal < chosenQuality.ordinal }
        ?: chosenQuality
    // Whether a module is still racing YouTube for this exact track — see
    // [NerdStats.racingLossless]. YouTube can win that race and already be
    // playing while the module lookup is still running detached, and the badge
    // should keep saying "loading" through that stretch rather than going
    // blank only to possibly say "loading" again a moment later.
    val racingLossless by NerdStats.racingLossless.collectAsStateWithLifecycle()
    val hasLosslessSource by PlayerSettings.hasLosslessSource.collectAsStateWithLifecycle()
    val directFile = song.isDirectFilePlayback
    val matchingStats = matchingNerdStatsForSong(nerdStats, song.videoId)
    val badge: @Composable (Modifier) -> Unit = { placement -> LosslessOrStats(
        isLoading = isLoading,
        stillRacing = !directFile && song.videoId in racingLossless,
        losslessRequested = !directFile && effectiveQuality == AudioQuality.LOSSLESS,
        hasLosslessSource = hasLosslessSource,
        nerdStats = matchingStats,
        modifier = placement,
    ) }
    if (reserveSpace) {
        val lossless = painterResource(Res.drawable.ic_lossless).intrinsicSize.height
        val atmos = painterResource(Res.drawable.ic_dolby_atmos).intrinsicSize.height
        val iconHeight = with(LocalDensity.current) { maxOf(lossless, atmos, 13.dp.toPx()).toDp() }
        Box(modifier, contentAlignment = Alignment.Center) {
            Spacer(Modifier.height(iconHeight))
            Text(
                text = "",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = (MaterialTheme.typography.labelMedium.fontSize.value + BADGE_SIZE_BUMP).sp,
                ),
                minLines = 1,
                modifier = Modifier.clearAndSetSemantics {},
            )
            badge(Modifier)
        }
    } else {
        badge(modifier)
    }
}

/**
 * Stats for nerds (measured stream info + Automix analysis status) without any
 * sleeve overlay pill. Renders nothing while [PlayerSettings.showNerdStats] is off.
 */
@Composable
internal fun NerdAndAutomixStats(
    song: Song,
    modifier: Modifier = Modifier,
    reserveSpace: Boolean = false,
) {
    val showNerdStats by PlayerSettings.showNerdStats.collectAsStateWithLifecycle()
    if (!showNerdStats) return
    val nerdStats by NerdStats.current.collectAsStateWithLifecycle()
    val onRemoteTv by remember {
        PlayerPlatform.host.tvCompanion.map { it.connectedDevice != null }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = PlayerPlatform.host.tvCompanion.value.connectedDevice != null)
    val matchingStats = if (onRemoteTv) null else matchingNerdStatsForSong(nerdStats, song.videoId)
    val smartFadeOn by PlayerSettings.smartFadeEnabled.collectAsStateWithLifecycle()
    val smartAnalysis by PlayerSettings.smartAnalysis.collectAsStateWithLifecycle()
    val automixDetail by PlayerSettings.automixDetail.collectAsStateWithLifecycle()
    val inParty by remember {
        PlayerPlatform.host.party.map { it.inParty }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = PlayerPlatform.host.party.value.inParty)
    val nerdStyle = MaterialTheme.typography.labelSmall.copy(
        shadow = Shadow(
            color = Color.Black.copy(alpha = 0.55f),
            offset = Offset(0f, 1f),
            blurRadius = 4f,
        ),
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier,
    ) {
        val stats = matchingStats?.describe()
        if (stats != null || reserveSpace) {
            val slotHeight = with(LocalDensity.current) {
                nerdStatsSlotHeightDp(
                    lineHeightSp = nerdStyle.lineHeight.takeIf { it.isSp }?.value ?: 0f,
                    fontScale = fontScale,
                )
            }
            Text(
                text = stats.orEmpty(),
                modifier = (if (stats == null) Modifier.clearAndSetSemantics {} else Modifier)
                    .then(if (reserveSpace) Modifier.height(slotHeight) else Modifier),
                style = nerdStyle,
                color = Color.White.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
        if (smartFadeOn) {
            val summary = when {
                inParty -> stringResource(Res.string.automix_stopped_in_party)
                song.isVideoOrigin ->
                    stringResource(Res.string.automix_not_supported_video)
                automixDetail != null -> automixDetail!!
                else -> stringResource(
                    Res.string.automix_analysis_status,
                    smartAnalysis.current.localizedLabel(),
                    smartAnalysis.next.localizedLabel(),
                )
            }
            val measurer = rememberTextMeasurer()
            val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val overflows = measurer.measure(
                    summary, nerdStyle, softWrap = false, maxLines = 1, constraints = constraints,
                ).hasVisualOverflow
                Text(
                    text = summary,
                    style = nerdStyle,
                    color = Color.White.copy(alpha = 0.5f),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    textAlign = if (overflows) TextAlign.Left else TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().then(
                        if (overflows) Modifier.fadingEdges(16.dp, start = { if (rtl) 1f else 0f },
                            end = { if (rtl) 0f else 1f }) else Modifier,
                    ),
                )
            }
        }
    }
}

/**
 * Stats for nerds, on the foot of the sleeve: the measured stream, and under
 * it what Automix's analysis is doing. Nothing at all while the setting is off.
 */
@Composable
internal fun SleeveNerdStats(
    song: Song,
    modifier: Modifier = Modifier,
    reserveSpace: Boolean = false,
    bestPart: @Composable () -> Unit = {},
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier,
    ) {
        NerdAndAutomixStats(
            song = song,
            modifier = Modifier.fillMaxWidth(),
            reserveSpace = reserveSpace,
        )
        bestPart()
    }
}

/**
 * "Best Part": a glass pill on the artwork that skips to the part of the song
 * people replay most, or failing that to its chorus.
 */
@Composable
internal fun BestPartPill(
    song: Song,
    position: PlaybackPosition,
    hazeState: HazeState?,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    overlayOpen: () -> Boolean = { false },
) {
    val mixing by PlayerSettings.smartMixInProgress.collectAsStateWithLifecycle()
    val reduceDynamicBlur by PlayerSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val autoMixHold = rememberAutoMixFrostHold()

    val enabled by PlayerSettings.showBestPart.collectAsStateWithLifecycle()
    if (!enabled) return
    val start by produceState<Long?>(null, song.videoId) {
        value = runCatching { PlayerPlatform.host.bestPartMs(song) }.getOrNull()
    }
    var heard by remember(song.videoId) { mutableStateOf(false) }
    val at = start
    val ahead by remember(at, position) {
        derivedStateOf { at != null && position.positionMs < at - AHEAD_SLACK_MS }
    }
    val reaching by remember(at, position) {
        derivedStateOf { at != null && position.positionMs in (at - AHEAD_SLACK_MS)..(at + HEARD_WINDOW_MS) }
    }
    LaunchedEffect(reaching) { if (reaching) heard = true }

    val haptics = rememberHaptics()
    AnimatedVisibility(
        visible = at != null && ahead && !heard && !mixing,
        enter = expandVertically(tween(BEST_PART_FADE_MS)) +
            fadeIn(tween(BEST_PART_FADE_MS, delayMillis = BEST_PART_FADE_MS / 2)),
        exit = fadeOut(tween(BEST_PART_FADE_MS)) +
            shrinkVertically(tween(BEST_PART_FADE_MS, delayMillis = BEST_PART_FADE_MS / 2)),
        modifier = modifier,
    ) {
        val shape = CircleShape
        val label = stringResource(Res.string.best_part)
        val description = stringResource(Res.string.best_part_description)
        val chrome = LocalPlayerChrome.current
        Box(
            modifier = Modifier
                .padding(top = 8.dp)
                .clip(shape)
                .glassFrost(hazeState, flat = reduceDynamicBlur || overlayOpen() || autoMixHold())
                .clickable(role = Role.Button) {
                    val target = at ?: return@clickable
                    haptics.play(Haptic.Tap)
                    heard = true
                    onSeek(target)
                }
                .semantics { contentDescription = description },
        ) {
            Box(
                Modifier
                    .matchParentSize()
                    .vibrantChrome(chrome)
                    .background(discFill(chrome)),
            )
            Box(Modifier.matchParentSize().glassRim(shape))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 12.dp, end = 15.dp, top = 7.dp, bottom = 7.dp),
            ) {
                Icon(
                    imageVector = BitChordIcons.MusicNote,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.W700,
                    color = Color.White,
                    maxLines = 1,
                )
            }
        }
    }
}

private const val AHEAD_SLACK_MS = 400L
private const val HEARD_WINDOW_MS = 20_000L
private const val BEST_PART_FADE_MS = 280
internal const val GLASS_SLAB_ALPHA = 0.38f
internal const val GLASS_FLAT_ALPHA = 0.72f

/** Fixed height of the stats line so the deck layout stays stable when stats arrive. */
internal fun nerdStatsSlotHeightDp(lineHeightSp: Float, fontScale: Float): Dp =
    if (lineHeightSp > 0f) (lineHeightSp * fontScale).dp else 16.dp

/**
 * The gap between the two timestamps under the seek bar: just the "Lossless"
 * badge when one applies, and nothing otherwise. The stats line that used to
 * fall back to lives inside the sleeve now (see the bottom-centre overlay on
 * the artwork Box above), so there is no tap here to swap it in — the two say
 * the same thing at different resolutions, both read off the stream being
 * decoded rather than off what a source offered to send.
 */
internal fun matchingNerdStatsForSong(
    stats: NerdStats.Snapshot?,
    songVideoId: String,
): NerdStats.Snapshot? = stats?.takeIf { it.mediaId == null || it.mediaId == songVideoId }

internal fun shouldShowUpgradingQualityBadge(
    isDirectFilePlayback: Boolean,
    isLoading: Boolean,
    stillRacing: Boolean,
    losslessRequested: Boolean,
    nerdStats: NerdStats.Snapshot?,
    hasLosslessSource: Boolean = true,
): Boolean {
    if (isDirectFilePlayback) return false
    return (stillRacing && nerdStats?.isLossless != true) ||
        (isLoading && losslessRequested && hasLosslessSource && nerdStats == null)
}

@Composable
private fun LosslessOrStats(
    isLoading: Boolean,
    stillRacing: Boolean,
    losslessRequested: Boolean,
    hasLosslessSource: Boolean,
    nerdStats: NerdStats.Snapshot?,
    modifier: Modifier = Modifier,
) {
    when {
        // Still resolving — either the player itself is buffering, or a
        // module is still racing YouTube for this track in the background
        // (see [NerdStats.racingLossless]) even though YouTube already won
        // and is audible. Either way nothing measured yet to confirm with,
        // so this is a statement of intent, not a result — no shimmer, so
        // it never reads as "confirmed" before it is.
        // [stillRacing] on its own, not gated on the lossless preference: a
        // module outranks YouTube on the strength of the source order alone,
        // so the lookup runs — and can come back lossless — with that switch
        // off. Gating this on it left the badge blank through the wait and
        // then jumped straight to "Hi-Res Lossless".
        // The [isLoading] half is gated on `nerdStats == null` rather than
        // `nerdStats?.isLossless != true`: `isLoading` is just
        // `STATE_BUFFERING`, which a seek trips for a track whose quality
        // question was already settled — swallowing back into cache still
        // rebuffers. Gating on `!= true` read that rebuffer as "resolving"
        // again and flashed "Upgrading Quality" over a track already known
        // to be, say, Hi-Quality with no lossless copy anywhere. Once
        // [nerdStats] exists there is something measured to show instead, so
        // only a genuinely unmeasured track — or a real race via
        // [stillRacing] — earns this label.
        shouldShowUpgradingQualityBadge(
            isDirectFilePlayback = false,
            isLoading = isLoading,
            stillRacing = stillRacing,
            losslessRequested = losslessRequested,
            nerdStats = nerdStats,
            hasLosslessSource = hasLosslessSource,
        ) -> LosslessLabel(
            text = stringResource(Res.string.upgrading_quality),
            iconPainter = painterResource(Res.drawable.ic_lossless),
            // Breathes for as long as the search runs: a wait, not a result,
            // and the one badge state that is still going to change.
            pulsing = true,
            animated = false,
            modifier = modifier,
        )
        nerdStats?.isLossless == true -> LosslessLabel(
            // Same line Tidal, Qobuz and Apple Music draw it at — see
            // [NerdStats.Snapshot.isHiRes].
            text = stringResource(if (nerdStats.isHiRes) Res.string.hi_res_lossless else Res.string.lossless),
            iconPainter = painterResource(Res.drawable.ic_lossless),
            // Shimmer is reserved for the thing that was asked for and
            // confirmed. It is what makes the badge read as an achievement
            // rather than a label, which only one of these two is.
            animated = true,
            modifier = modifier,
        )
        nerdStats?.isDolbyAtmos == true -> LosslessLabel(
            text = "Dolby Atmos",
            animated = true,
            iconPainter = painterResource(Res.drawable.ic_dolby_atmos),
            modifier = modifier,
        )
        // Lossy, but the good end of lossy — a module's 320kbps tier, which
        // for a great many tracks is the best copy that exists anywhere the
        // app can reach. See [NerdStats.Snapshot.isHiQuality].
        nerdStats?.isHiQuality == true -> LosslessLabel(
            text = stringResource(Res.string.high_quality),
            animated = false,
            iconPainter = rememberVectorPainter(Icons.Rounded.Headphones),
            // A Material glyph's own size is 24dp; the badge's are drawn small.
            iconSize = 13.dp,
            modifier = modifier,
        )
        // Below that, no badge: "Medium Quality" and "Data Saver" are gone.
        // The space under the bar is kept for what is worth announcing.
        else -> {}
    }
}

/** A quality glyph ahead of the status label. */
@Composable
private fun LosslessLabel(
    text: String,
    animated: Boolean,
    iconPainter: Painter,
    modifier: Modifier = Modifier,
    /** Fades the whole label in and out, for a state that is still in progress. */
    pulsing: Boolean = false,
    /** Unspecified draws [iconPainter] at its own size. */
    iconSize: Dp = Dp.Unspecified,
) {
    // Only while asked for, and not at all under "Reduce animation": the
    // label then just holds still, which says "waiting" well enough.
    val reduceAnimation by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
    val pulse = if (pulsing && !reduceAnimation) {
        rememberInfiniteTransition(label = "upgradingPulse").animateFloat(
            initialValue = 1f,
            targetValue = UPGRADING_PULSE_LOW,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = UPGRADING_PULSE_MS, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "upgradingPulseAlpha",
        )
    } else {
        null
    }
    Row(
        // Read in the layer, so a frame of the pulse is a redraw of this one
        // label — no recomposition, no relayout. ModulateAlpha fades each draw
        // call in place rather than through an offscreen buffer: the glyph and
        // the word never overlap, so there is nothing a buffer would fix.
        modifier = modifier
            .graphicsLayer {
                alpha = pulse?.value ?: 1f
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .additiveChrome(LocalPlayerChrome.current),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tint = chromeWhite(if (animated) 0.7f else 0.45f)
        // At the drawable's own size — the wave is wide, the double-D
        // nearly square, and one box squashed one of them.
        Icon(
            painter = iconPainter,
            contentDescription = null,
            tint = tint,
            modifier = if (iconSize.isSpecified) Modifier.size(iconSize) else Modifier,
        )
        Spacer(Modifier.width(4.dp))
        if (animated) {
            ShimmerText(text = text)
        } else {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = (MaterialTheme.typography.labelMedium.fontSize.value + BADGE_SIZE_BUMP).sp,
                ),
                color = chromeWhite(0.45f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * "Lossless", with a highlight band sweeping left to right across it every
 * three seconds — confirmed, not just claimed, so it's worth the shine.
 *
 * The band's width is measured off the text itself via [onSizeChanged]
 * rather than assumed, so the sweep always clears the word fully at both
 * ends instead of being sized for whatever length happened to be typical.
 *
 * [style] and [baseAlpha] default to the quality badge's own look; the output
 * caption under the transport passes its own so the same sweep can run across
 * a differently-sized, centred line without the badge's styling leaking in.
 */
@Composable
internal fun ShimmerText(
    text: String,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    style: TextStyle = MaterialTheme.typography.labelMedium.copy(
        fontWeight = FontWeight.Medium,
        fontSize = (MaterialTheme.typography.labelMedium.fontSize.value + BADGE_SIZE_BUMP).sp,
    ),
    baseAlpha: Float = 0.55f,
) {
    val reduceAnimation by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
    val tint = LocalPlayerAccent.current.copy(alpha = if (LocalPlayerChrome.current) CHROME_FULL_ALPHA else 1f)
    val baseColor = chromeWhite(baseAlpha)
    val allowMotion = active && !reduceAnimation
    val progress = remember { Animatable(0f) }
    var sweeping by remember { mutableStateOf(false) }
    LaunchedEffect(allowMotion) {
        if (!allowMotion) {
            sweeping = false
            progress.snapTo(0f)
            return@LaunchedEffect
        }
        while (true) {
            sweeping = true
            progress.snapTo(0f)
            progress.animateTo(1f, tween(durationMillis = 1_400, easing = LinearEasing))
            sweeping = false
            delay(4_600L)
        }
    }
    val colorStops = remember(baseColor, tint) {
        arrayOf(0f to baseColor, 0.5f to tint, 1f to baseColor)
    }
    // Only allocate an Offscreen compositing layer and draw the moving highlight
    // during the 1.4s sweep. During the 4.6s rest (and whenever paused or Reduce
    // animation is enabled), zero animation frames run so LTPO displays and GPUs rest.
    val shimmerModifier = if (sweeping) {
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val width = size.width
                val band = width * 0.6f
                val center = -band + progress.value * (width + 2 * band)
                drawRect(
                    brush = Brush.linearGradient(
                        colorStops = colorStops,
                        start = Offset(center - band, 0f),
                        end = Offset(center + band, 0f),
                    ),
                    blendMode = BlendMode.SrcIn,
                )
            }
    } else {
        modifier
    }
    Text(
        text = text,
        style = style,
        color = if (sweeping) tint else baseColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = shimmerModifier,
    )
}

/**
 * "FLAC · 24-bit · 96.0 kHz · 4608 kbps · Stereo" — whichever of those the
 * player has actually reported. A figure it hasn't is dropped rather than
 * filled in, so a short line means little was known, never that something was
 * invented.
 *
 * Bitrate is stated for a lossless stream too, and is the rate its samples
 * decode to — 1411 for 16-bit/44.1kHz, 4608 for 24-bit/96kHz. It is the same
 * figure Tidal, Qobuz and Apple Music print next to a lossless track, and the
 * one a listener can carry from track to track; a FLAC's compressed rate
 * cannot, because it says more about how compressible that recording was than
 * about the copy being played.
 */
@Composable
private fun NerdStats.Snapshot.describe(): String? {
    val parts = buildList {
        val label = codecLabel(mimeType)?.let { if (isMqa) "$it (MQA)" else it }
            ?: if (isMqa) "MQA" else null
        label?.let(::add)
        bitDepth?.let { add(stringResource(Res.string.bit_depth, it)) }
        sampleRateHz?.let { add(NerdStats.megahertzLabel(it) ?: "%.1f kHz".format(Locale.ROOT, it / 1000f)) }
        bitrateKbps?.let { add("$it kbps") }
        channels?.let {
            add(
                when (it) {
                    1 -> stringResource(Res.string.mono)
                    2 -> stringResource(Res.string.stereo)
                    else -> stringResource(Res.string.channel_count, it)
                },
            )
        }
    }
    return parts.joinToString(" · ").takeIf { it.isNotEmpty() }
}

/** The codec under its usual name rather than its MIME type. */
private fun codecLabel(mimeType: String?): String? = when {
    mimeType == null -> null
    mimeType.endsWith("opus") -> "Opus"
    mimeType.endsWith("mp4a-latm") -> "AAC"
    mimeType.endsWith("vorbis") -> "Vorbis"
    mimeType.endsWith("mpeg") -> "MP3"
    mimeType.endsWith("flac") -> "FLAC"
    mimeType.endsWith("alac") -> "ALAC"
    else -> mimeType.substringAfter('/').uppercase(Locale.ROOT)
}

/** Wording for the stats line; see [TrackAnalysisState]. */
@Composable
private fun TrackAnalysisState.localizedLabel(): String = when (this) {
    TrackAnalysisState.ANALYSED -> stringResource(Res.string.analysis_complete)
    TrackAnalysisState.REFINING -> stringResource(Res.string.analysis_refining)
    TrackAnalysisState.ANALYSING -> stringResource(Res.string.analysis_in_progress)
    TrackAnalysisState.WAITING -> stringResource(Res.string.waiting)
    TrackAnalysisState.FAILED -> stringResource(Res.string.failed)
}
