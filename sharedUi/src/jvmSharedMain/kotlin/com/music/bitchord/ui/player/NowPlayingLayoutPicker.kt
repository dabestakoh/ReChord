package com.music.bitchord.ui.player

import com.music.bitchord.ui.components.glass.LANDSCAPE_ASPECT_TOLERANCE

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import com.music.bitchord.ui.components.glass.ReChordPrimaryButton
import com.music.bitchord.ui.components.glass.ReChordTextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.ui.input.pointer.pointerInput
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.playback.PlaybackPosition
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import com.music.bitchord.data.model.Song
import com.music.bitchord.ui.player.layouts.NowPlayingLayoutHost
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.showsLyricsLine
import com.music.bitchord.ui.player.layouts.extension.ExtensionLayoutCard
import com.music.bitchord.ui.player.layouts.extension.ExtensionPicture
import com.music.bitchord.ui.player.layouts.extension.ExtensionPictureRequest
import com.music.bitchord.ui.player.layouts.extension.PlayerLayoutAdapter
import com.music.bitchord.ui.effects.LocalGraphicsEffects
import com.music.bitchord.ui.extension.ExtensionLayouts
import com.music.bitchord.ui.theme.rememberArtworkPlayerAnalysis
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.settings.LyricsStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.SeekbarStyle
import com.music.bitchord.sharedui.resources.*
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.SuccessResult
import coil3.request.crossfade
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.data.model.youTubeThumbnailFallback
import com.music.bitchord.ui.components.ProvideShimmerClock
import com.music.bitchord.ui.components.ShimmerBox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import com.music.bitchord.ui.player.controls.LocalPlayerAccent
import com.music.bitchord.ui.player.controls.VolumeRow
import com.music.bitchord.ui.player.layouts.common.PlayerPane

@Composable
fun nowPlayingLayoutLabel(layout: NowPlayingLayout): String = stringResource(
    when (layout) {
        // The name of an extension's layout is its own; see [PlayerLayoutChoice].
        NowPlayingLayout.DEFAULT, NowPlayingLayout.EXTENSION -> Res.string.layout_default
        NowPlayingLayout.VINYL -> Res.string.layout_vinyl
        NowPlayingLayout.POSTER -> Res.string.layout_poster
        NowPlayingLayout.TAPE_DECK -> Res.string.layout_tape_deck
        NowPlayingLayout.SPEAKER -> Res.string.layout_speaker
        NowPlayingLayout.SPECTRUM -> Res.string.layout_spectrum
    },
)

@Composable
fun lyricsStyleLabel(style: LyricsStyle): String = stringResource(
    when (style) {
        LyricsStyle.DEFAULT -> Res.string.lyrics_style_default
        LyricsStyle.MOTION -> Res.string.lyrics_style_motion
        LyricsStyle.WAVE -> Res.string.lyrics_style_wave
        LyricsStyle.LIFT -> Res.string.lyrics_style_lift
        LyricsStyle.PLAIN -> Res.string.lyrics_style_plain
    },
)

@Composable
fun NowPlayingLayoutPicker(
    selected: NowPlayingLayout,
    onApply: (PlayerLayoutChoice) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    artwork: Any? = null,
    showTitle: Boolean = true,
    initialPage: NowPlayingLayout = selected,
    /** The extension's layout to open on, over [initialPage]. */
    initialExtension: String? = null,
    hideVolumeFor: ((PlayerLayoutChoice) -> Boolean)? = null,
    playerThemeFor: ((PlayerLayoutChoice) -> PlayerTheme)? = null,
    options: (@Composable (PlayerLayoutChoice) -> Unit)? = null,
    defaultArtworkFullBleed: Boolean? = null,
    defaultArtworkNativeAspect: Boolean? = null,
    defaultPlayerTheme: PlayerTheme? = null,
    defaultSeekbarStyle: SeekbarStyle? = null,
    availableHeight: androidx.compose.ui.unit.Dp? = null,
    previewCache: LayoutPreviewCache? = null,
) {
    val layouts = rememberLayoutChoices()
    val pages = rememberPagerState(
        initialPage = remember {
            layouts.indexOfFirst { initialExtension != null && it.extensionKey == initialExtension }.takeIf { it >= 0 }
                ?: layouts.pageOf(initialPage, PlayerSettings.shownExtensionLayout.value)
        },
    ) { layouts.size }
    val beyondPageCount = (layouts.size - 1).coerceIn(1, 8)
    val scope = rememberCoroutineScope()
    // One artwork read shared by every layout card; cards no longer each run their
    // own palette analysis when they enter composition during a swipe.
    val artworkAnalysis = rememberArtworkPlayerAnalysis(artwork as? String)
    val sharedArtworkAccent = artworkAnalysis.accent
    val accentKnown = sharedArtworkAccent != null || artworkAnalysis.unavailable || (artwork as? String).isNullOrBlank()
    val platformContext = LocalPlatformContext.current
    val artworkUrl = artwork as? String
    val previewArtworkBase = remember(artworkUrl) { artworkUrl?.artworkAt(ART_PX) }
    var previewArtwork by remember(artworkUrl) { mutableStateOf(previewArtworkBase) }
    var artworkLoaded by remember(artworkUrl, previewCache) {
        mutableStateOf(previewCache == null || previewArtworkBase.isNullOrBlank())
    }
    var artworkUnavailable by remember(artworkUrl, previewCache) { mutableStateOf(false) }
    LaunchedEffect(artworkUrl, previewCache, previewArtworkBase) {
        previewArtwork = previewArtworkBase
        if (previewCache == null || previewArtworkBase.isNullOrBlank()) {
            artworkLoaded = true
            artworkUnavailable = false
            return@LaunchedEffect
        }
        artworkLoaded = false
        artworkUnavailable = false
        val fallbackUrl = youTubeThumbnailFallback(previewArtworkBase)
        var useFallback = false
        var retries = 0
        while (isActive && !artworkLoaded && retries < MAX_ARTWORK_RETRIES) {
            val url = if (useFallback) fallbackUrl else previewArtworkBase
            if (url != null) {
                val result = try {
                    val request = playerCoverRequest(platformContext, url, ART_PX)
                        .crossfade(false).build()
                    SingletonImageLoader.get(platformContext).execute(request)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
                if (result is SuccessResult) {
                    previewArtwork = url
                    artworkLoaded = true
                    artworkUnavailable = false
                    break
                }
            }
            if (!useFallback && fallbackUrl != null) {
                useFallback = true
            } else {
                useFallback = false
                artworkUnavailable = true
                retries++
                if (retries < MAX_ARTWORK_RETRIES) delay(ARTWORK_RETRY_MS)
            }
        }
    }

    val layoutLabels = layouts.map { it.label() }
    val layoutTabs: @Composable (Modifier) -> Unit = { tabModifier ->
        LayoutTabs(pages, layoutLabels, tabModifier)
    }

    val actionButtons: @Composable (Modifier) -> Unit = { rowModifier ->
        Row(
            modifier = rowModifier,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ReChordTextButton(
                text = stringResource(Res.string.cancel),
                onClick = onDismiss,
            )
            ReChordPrimaryButton(
                text = stringResource(Res.string.apply_layout),
                onClick = { onApply(layouts.at(pages.targetPage)) },
            )
        }
    }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val hostMaxHeight = maxHeight
        val viewportHeight = availableHeight ?: if (hostMaxHeight != androidx.compose.ui.unit.Dp.Infinity) hostMaxHeight else null
        val minWideWidth = if (options == null) 460.dp else 520.dp
        val useWideLandscape = maxWidth >= minWideWidth && (
            viewportHeight == null ||
                (viewportHeight > 0.dp && maxWidth.value / viewportHeight.value >= LANDSCAPE_ASPECT_TOLERANCE) ||
                viewportHeight < 520.dp
            )
        LaunchedEffect(previewCache, layouts, useWideLandscape) {
            if (previewCache != null) {
                val slots = layouts.mapNotNull { choice ->
                    val extension = choice.extension ?: choice.replacement
                    when {
                        extension == null -> previewSlot(choice.layout, null, useWideLandscape)
                        extension.pictureKey() == null -> null
                        else -> previewSlot(NowPlayingLayout.EXTENSION, extension, useWideLandscape)
                    }
                }
                previewCache.preloadSlots(slots)
            }
            preloadExtensionPreviews(layouts, useWideLandscape)
        }

        if (useWideLandscape && options == null) {
            // In-player landscape picker (no per-layout options): full-width centered
            // horizontal pager + compact bottom bar (pill tabs + Cancel/Apply), zero wasted space.
            val paneHeight = if (maxHeight != androidx.compose.ui.unit.Dp.Infinity) maxHeight
            else ((viewportHeight ?: 360.dp) - 32.dp).coerceAtLeast(220.dp)
            Column(
                Modifier.fillMaxWidth().height(paneHeight).padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    val cardHeight = minOf(maxHeight, (maxWidth * 0.76f) / LANDSCAPE_PREVIEW_RATIO).coerceAtLeast(120.dp)
                    val cardWidth = (cardHeight * LANDSCAPE_PREVIEW_RATIO).coerceAtMost((maxWidth - 24.dp).coerceAtLeast(180.dp))
                    HorizontalPager(
                        state = pages,
                        pageSize = PageSize.Fixed(cardWidth),
                        contentPadding = PaddingValues(horizontal = ((maxWidth - cardWidth) / 2).coerceAtLeast(0.dp)),
                        pageSpacing = 14.dp,
                        beyondViewportPageCount = beyondPageCount,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxSize(),
                    ) { page ->
                        Box(
                            Modifier.size(cardWidth, cardHeight)
                                .clickable { scope.launch { pages.animateScrollToPage(page) } },
                        ) {
                            LayoutPreview(
                                choice = layouts.at(page),
                                artwork = previewArtwork,
                                artworkAccent = sharedArtworkAccent,
                                hideVolume = hideVolumeFor?.invoke(layouts.at(page)),
                                fullBleed = defaultArtworkFullBleed,
                                nativeAspect = defaultArtworkNativeAspect,
                                playerTheme = playerThemeFor?.invoke(layouts.at(page)) ?: defaultPlayerTheme,
                                seekbarStyle = defaultSeekbarStyle,
                                modifier = Modifier.fillMaxSize(),
                                landscape = true,
                                highlighted = { pages.currentPage == page },
                                pagerState = pages,
                                pageIndex = page,
                                previewCache = previewCache,
                                artworkReady = artworkLoaded,
                                artworkUnavailable = artworkUnavailable,
                                accentKnown = accentKnown,
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    layoutTabs(Modifier.weight(1f))
                    actionButtons(Modifier)
                }
                Text(
                    text = stringResource(Res.string.now_playing_layout_settings_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                )
            }
        } else if (useWideLandscape) {
            // Settings landscape picker (with per-layout options): balanced 2-pane layout.
            val paneHeight = if (maxHeight != androidx.compose.ui.unit.Dp.Infinity) maxHeight
            else ((viewportHeight ?: 360.dp) - 40.dp).coerceAtLeast(220.dp)
            Column(
                Modifier.fillMaxWidth().height(paneHeight).padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (showTitle && paneHeight >= 480.dp) {
                    Text(
                        stringResource(Res.string.now_playing_layout),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(top = 6.dp, bottom = 8.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    BoxWithConstraints(Modifier.weight(0.54f).fillMaxHeight()) {
                        // Short of the full height, so the neighbouring skins peek in.
                        val cardHeight = minOf(maxWidth / LANDSCAPE_PREVIEW_RATIO, maxHeight * 0.78f)
                        val cardWidth = cardHeight * LANDSCAPE_PREVIEW_RATIO
                        VerticalPager(
                            state = pages,
                            pageSize = PageSize.Fixed(cardHeight),
                            contentPadding = PaddingValues(vertical = ((maxHeight - cardHeight) / 2).coerceAtLeast(0.dp)),
                            pageSpacing = 10.dp,
                            beyondViewportPageCount = beyondPageCount,
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxSize(),
                        ) { page ->
                            Box(
                                Modifier.size(cardWidth, cardHeight)
                                    .clickable { scope.launch { pages.animateScrollToPage(page) } },
                            ) {
                                LayoutPreview(
                                    choice = layouts.at(page),
                                    artwork = previewArtwork,
                                    artworkAccent = sharedArtworkAccent,
                                    hideVolume = hideVolumeFor?.invoke(layouts.at(page)),
                                    fullBleed = defaultArtworkFullBleed,
                                    nativeAspect = defaultArtworkNativeAspect,
                                    playerTheme = playerThemeFor?.invoke(layouts.at(page)) ?: defaultPlayerTheme,
                                    seekbarStyle = defaultSeekbarStyle,
                                    modifier = Modifier.fillMaxSize(),
                                    landscape = true,
                                    highlighted = { pages.currentPage == page },
                                    pagerState = pages,
                                    pageIndex = page,
                                    previewCache = previewCache,
                                    artworkReady = artworkLoaded,
                                    artworkUnavailable = artworkUnavailable,
                                    accentKnown = accentKnown,
                                )
                            }
                        }
                    }
                    Column(
                        Modifier.weight(0.46f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val optionsScroll = rememberScrollState()
                        LaunchedEffect(pages.currentPage) { optionsScroll.scrollTo(0) }
                        layoutTabs(Modifier.fillMaxWidth())
                        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(optionsScroll)) {
                            options?.let { CurrentLayoutOptions(pages, layouts, it) }
                        }
                        actionButtons(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp))
                    }
                }
            }
        } else {
            // A host that bounds the height cannot scroll this for us; one that
            // leaves it unbounded already scrolls. When options are shown inside
            // a bounded portrait host with enough vertical room, lock header,
            // preview pager, pill tabs, and Apply/Cancel so switching skins never
            // jumps — only the middle options region scrolls and resets on change.
            val portraitOptions = options
            val pinnedPortraitWithOptions =
                hostMaxHeight != androidx.compose.ui.unit.Dp.Infinity && portraitOptions != null && hostMaxHeight >= 520.dp
            if (pinnedPortraitWithOptions && portraitOptions != null) {
                val optionsScroll = rememberScrollState()
                LaunchedEffect(pages.currentPage) { optionsScroll.scrollTo(0) }
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (showTitle) {
                        Text(
                            stringResource(Res.string.now_playing_layout),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(top = 14.dp, bottom = 10.dp),
                        )
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val widthBasedHeight = (maxWidth * 0.90f).coerceIn(190.dp, 340.dp)
                        val maxCardForSplit = (hostMaxHeight * 0.40f).coerceIn(160.dp, 300.dp)
                        val cardHeight = if (viewportHeight != null) {
                            minOf(widthBasedHeight, maxCardForSplit, (viewportHeight * 0.40f).coerceAtLeast(160.dp))
                        } else {
                            minOf(widthBasedHeight, maxCardForSplit)
                        }
                        val cardWidth = (cardHeight * PORTRAIT_PREVIEW_RATIO).coerceAtMost((maxWidth - 24.dp).coerceAtLeast(120.dp))
                        HorizontalPager(
                            state = pages,
                            pageSize = PageSize.Fixed(cardWidth),
                            contentPadding = PaddingValues(horizontal = ((maxWidth - cardWidth) / 2).coerceAtLeast(0.dp)),
                            pageSpacing = 12.dp,
                            beyondViewportPageCount = beyondPageCount,
                            modifier = Modifier.fillMaxWidth(),
                        ) { page ->
                            LayoutPreview(
                                choice = layouts.at(page),
                                artwork = previewArtwork,
                                artworkAccent = sharedArtworkAccent,
                                hideVolume = hideVolumeFor?.invoke(layouts.at(page)),
                                fullBleed = defaultArtworkFullBleed,
                                nativeAspect = defaultArtworkNativeAspect,
                                playerTheme = playerThemeFor?.invoke(layouts.at(page)) ?: defaultPlayerTheme,
                                seekbarStyle = defaultSeekbarStyle,
                                modifier = Modifier.fillMaxWidth().height(cardHeight),
                                highlighted = { pages.currentPage == page },
                                pagerState = pages,
                                pageIndex = page,
                                previewCache = previewCache,
                                artworkReady = artworkLoaded,
                                artworkUnavailable = artworkUnavailable,
                                accentKnown = accentKnown,
                            )
                        }
                    }
                    layoutTabs(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(optionsScroll)
                            .padding(top = 6.dp, bottom = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CurrentLayoutOptions(pages, layouts, portraitOptions)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                    actionButtons(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp))
                }
            } else {
                val boundedWithOptions = maxHeight != androidx.compose.ui.unit.Dp.Infinity && options != null
                val bodyContent: @Composable () -> Unit = {
                    if (showTitle) {
                        Text(
                            stringResource(Res.string.now_playing_layout),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(top = 18.dp, bottom = 12.dp),
                        )
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val widthBasedHeight = (maxWidth * 0.90f).coerceIn(200.dp, 370.dp)
                        val cardHeight = if (viewportHeight != null) {
                            minOf(widthBasedHeight, (viewportHeight * 0.48f).coerceAtLeast(180.dp))
                        } else {
                            widthBasedHeight
                        }
                        val cardWidth = (cardHeight * PORTRAIT_PREVIEW_RATIO).coerceAtMost((maxWidth - 24.dp).coerceAtLeast(120.dp))
                        HorizontalPager(
                            state = pages,
                            pageSize = PageSize.Fixed(cardWidth),
                            contentPadding = PaddingValues(horizontal = ((maxWidth - cardWidth) / 2).coerceAtLeast(0.dp)),
                            pageSpacing = 12.dp,
                            beyondViewportPageCount = beyondPageCount,
                            modifier = Modifier.fillMaxWidth(),
                        ) { page ->
                            LayoutPreview(
                                choice = layouts.at(page),
                                artwork = previewArtwork,
                                artworkAccent = sharedArtworkAccent,
                                hideVolume = hideVolumeFor?.invoke(layouts.at(page)),
                                fullBleed = defaultArtworkFullBleed,
                                nativeAspect = defaultArtworkNativeAspect,
                                playerTheme = playerThemeFor?.invoke(layouts.at(page)) ?: defaultPlayerTheme,
                                seekbarStyle = defaultSeekbarStyle,
                                modifier = Modifier.fillMaxWidth().height(cardHeight),
                                highlighted = { pages.currentPage == page },
                                pagerState = pages,
                                pageIndex = page,
                                previewCache = previewCache,
                                artworkReady = artworkLoaded,
                                artworkUnavailable = artworkUnavailable,
                                accentKnown = accentKnown,
                            )
                        }
                    }
                    layoutTabs(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp))
                    if (options == null) {
                        Text(
                            text = stringResource(Res.string.now_playing_layout_settings_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
                        )
                    } else {
                        CurrentLayoutOptions(pages, layouts, options)
                    }
                }
                if (boundedWithOptions) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            bodyContent()
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                        actionButtons(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp))
                    }
                } else {
                    val ownScroll = if (maxHeight != androidx.compose.ui.unit.Dp.Infinity) {
                        Modifier.verticalScroll(rememberScrollState())
                    } else {
                        Modifier
                    }
                    Column(Modifier.fillMaxWidth().then(ownScroll), horizontalAlignment = Alignment.CenterHorizontally) {
                        bodyContent()
                        actionButtons(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 16.dp))
                    }
                }
            }
        }
        if (previewCache != null) {
            HiddenLayoutPrewarm(
                // An extension's picture is read, or made by it once its card is looked at.
                allChoices = layouts,
                layouts = layouts.filter { it.extension == null && !it.isReplaced }.map { it.layout },
                pages = pages,
                artwork = previewArtwork,
                artworkAccent = sharedArtworkAccent,
                hideVolumeFor = hideVolumeFor,
                fullBleed = defaultArtworkFullBleed,
                nativeAspect = defaultArtworkNativeAspect,
                playerThemeFor = playerThemeFor,
                playerTheme = defaultPlayerTheme,
                seekbarStyle = defaultSeekbarStyle,
                landscape = useWideLandscape,
                artworkReady = artworkLoaded,
                previewCache = previewCache,
                modifier = Modifier.matchParentSize().graphicsLayer { alpha = 0f },
            )
        }
    }
}

/**
 * Reads the pager's current page only inside this small scope, so a page
 * crossing during a swipe recomposes the tabs alone — not the whole picker
 * and every preview in it.
 */
@Composable
private fun LayoutTabs(pages: PagerState, labels: List<String>, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    com.music.bitchord.ui.components.PillSegmentedControl(
        options = labels,
        selectedIndex = pages.currentPage,
        onSelect = { index -> scope.launch { pages.animateScrollToPage(index) } },
        modifier = modifier,
    )
}

/** Reads the current page inside this small scope for the same reason as [LayoutTabs]. */
@Composable
private fun CurrentLayoutOptions(
    pages: PagerState,
    layouts: List<PlayerLayoutChoice>,
    options: @Composable (PlayerLayoutChoice) -> Unit,
) {
    options(layouts.at(pages.currentPage))
}

/** The phone-sized screen a preview draws before scaling it into its card. */
private val STAGE_SHORT_SIDE = 408.dp
private val STAGE_LONG_SIDE = 776.dp
private val PORTRAIT_PREVIEW_RATIO = STAGE_SHORT_SIDE / STAGE_LONG_SIDE
private val LANDSCAPE_PREVIEW_RATIO = STAGE_LONG_SIDE / STAGE_SHORT_SIDE
private const val PREVIEW_CAPTURE_DELAY_MS = 350L
private const val PREWARM_STEP_TIMEOUT_MS = 2_500L
private const val PREVIEW_PROGRESS = 0.38f
private const val ARTWORK_RETRY_MS = 1000L
private const val MAX_ARTWORK_RETRIES = 4
private val NoPreviewCacheChanges = MutableStateFlow(0L)
private val PreviewCardShape = RoundedCornerShape(22.dp)

@Composable
private fun HiddenLayoutPrewarm(
    allChoices: List<PlayerLayoutChoice>,
    layouts: List<NowPlayingLayout>,
    pages: PagerState,
    artwork: Any?,
    artworkAccent: Color?,
    hideVolumeFor: ((PlayerLayoutChoice) -> Boolean)?,
    fullBleed: Boolean?,
    nativeAspect: Boolean?,
    playerThemeFor: ((PlayerLayoutChoice) -> PlayerTheme)?,
    playerTheme: PlayerTheme?,
    seekbarStyle: SeekbarStyle?,
    landscape: Boolean,
    artworkReady: Boolean,
    previewCache: LayoutPreviewCache,
    modifier: Modifier,
) {
    val current = allChoices.getOrNull(pages.currentPage)
        ?.takeIf { it.extension == null && !it.isReplaced }
        ?.layout
    val queue = remember(layouts, current) { layouts.filter { it != current } }
    var activeIndex by remember(queue, artwork, landscape) { mutableIntStateOf(0) }
    val activeLayout = queue.getOrNull(activeIndex)
    val activeChoice = allChoices.firstOrNull { it.layout == activeLayout }
    LaunchedEffect(activeLayout, artworkReady) {
        if (activeLayout == null || !artworkReady) return@LaunchedEffect
        delay(PREWARM_STEP_TIMEOUT_MS)
        if (activeIndex < queue.size) activeIndex += 1
    }
    BoxWithConstraints(modifier) {
        val ratio = if (landscape) LANDSCAPE_PREVIEW_RATIO else PORTRAIT_PREVIEW_RATIO
        val maxW = maxWidth.takeIf { it != androidx.compose.ui.unit.Dp.Infinity } ?: 240.dp
        val maxH = maxHeight.takeIf { it != androidx.compose.ui.unit.Dp.Infinity } ?: 456.dp
        val cardHeight = minOf(maxH, maxW / ratio).coerceAtLeast(1.dp)
        val cardWidth = cardHeight * ratio
        Box(Modifier.size(cardWidth, cardHeight)) {
            if (activeLayout != null) {
                key(activeLayout) {
                    LayoutPreview(
                        layout = activeLayout,
                        artwork = artwork,
                        artworkAccent = artworkAccent,
                        hideVolume = activeChoice?.let { hideVolumeFor?.invoke(it) },
                        fullBleed = fullBleed,
                        nativeAspect = nativeAspect,
                        playerTheme = activeChoice?.let { playerThemeFor?.invoke(it) } ?: playerTheme,
                        seekbarStyle = seekbarStyle,
                        modifier = Modifier.fillMaxSize(),
                        landscape = landscape,
                        pagerState = null,
                        pageIndex = 0,
                        previewCache = previewCache,
                        artworkReady = artworkReady,
                        prewarm = true,
                        onPrewarmDone = {
                            if (queue.getOrNull(activeIndex) == activeLayout) {
                                activeIndex += 1
                            }
                        },
                    )
                }
            }
        }
    }
}

/** One layout's card: a built-in one drawn, or an extension's with the picture it has or makes of its own. */
@Composable
private fun LayoutPreview(
    choice: PlayerLayoutChoice, artwork: Any?, artworkAccent: Color?, hideVolume: Boolean?,
    fullBleed: Boolean?, nativeAspect: Boolean?, playerTheme: PlayerTheme?, modifier: Modifier,
    seekbarStyle: SeekbarStyle?, highlighted: () -> Boolean, pagerState: PagerState, pageIndex: Int,
    previewCache: LayoutPreviewCache?, artworkReady: Boolean, artworkUnavailable: Boolean, accentKnown: Boolean,
    landscape: Boolean = false,
) {
    val extension = choice.extension ?: choice.replacement
    if (extension != null) {
        val pictureKey = extension.pictureKey()
        // Asked for again when the cover does come after all: without it there may have been no picture.
        val coverless = !artworkReady && artworkUnavailable
        val picture = remember(extension, pictureKey, artwork, landscape, coverless) { ExtensionPicture() }
        if (pictureKey == null || picture.missing) {
            ExtensionLayoutPreview(extension, artwork, landscape, modifier.previewCard(highlighted))
            return
        }
        val under = extension.replaces ?: NowPlayingLayout.DEFAULT
        val usualHideVolume by PlayerSettings.hideVolumeBarFor(under).collectAsStateWithLifecycle()
        val replacedTheme by PlayerSettings.playerThemeFor(under).collectAsStateWithLifecycle()
        val ownHideVolume by PlayerSettings.extensionLayoutHideVolume.collectAsStateWithLifecycle()
        val ownThemes by PlayerSettings.extensionLayoutThemes.collectAsStateWithLifecycle()
        LayoutPreview(
            layout = NowPlayingLayout.EXTENSION, artwork = artwork, artworkAccent = artworkAccent,
            hideVolume = hideVolume ?: extension.hidesVolumeBar(ownHideVolume, usualHideVolume),
            fullBleed = null, nativeAspect = null,
            playerTheme = playerTheme ?: extension.playerTheme(ownThemes, replacedTheme),
            modifier = modifier, landscape = landscape, highlighted = highlighted, pagerState = pagerState,
            pageIndex = pageIndex, previewCache = previewCache, artworkReady = artworkReady,
            artworkUnavailable = artworkUnavailable,
            drawn = ExtensionDrawn(extension, pictureKey, picture, choice.label(), accentKnown),
        )
        return
    }
    LayoutPreview(
        layout = choice.layout, artwork = artwork, artworkAccent = artworkAccent, hideVolume = hideVolume,
        fullBleed = fullBleed, nativeAspect = nativeAspect, playerTheme = playerTheme, modifier = modifier,
        seekbarStyle = seekbarStyle, landscape = landscape, highlighted = highlighted, pagerState = pagerState,
        pageIndex = pageIndex, previewCache = previewCache, artworkReady = artworkReady,
        artworkUnavailable = artworkUnavailable,
    )
}

/** What the card of an extension's layout is drawn from. */
private class ExtensionDrawn(
    val entry: ExtensionLayouts.Entry,
    val pictureKey: String,
    val picture: ExtensionPicture,
    val label: String,
    /** The cover's colour is known, or there is none to wait for. */
    val accentKnown: Boolean,
)

/** The shape and border of a card, marked while [highlighted]. */
@Composable
private fun Modifier.previewCard(highlighted: () -> Boolean): Modifier {
    val tint = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onSurface
    return clip(PreviewCardShape).background(MaterialTheme.colorScheme.surface)
        // Read in the draw pass: swiping across a page changes the border
        // without recomposing the preview inside it.
        .drawWithContent {
            drawContent()
            val active = highlighted()
            val stroke = (if (active) 2.dp else 1.dp).toPx()
            drawRoundRect(
                color = if (active) tint else ink.copy(alpha = 0.16f),
                topLeft = Offset(stroke / 2f, stroke / 2f),
                size = Size(size.width - stroke, size.height - stroke),
                cornerRadius = CornerRadius(22.dp.toPx(), 22.dp.toPx()),
                style = Stroke(width = stroke),
            )
        }.clearAndSetSemantics {}
}

@Composable
private fun LayoutPreview(
    layout: NowPlayingLayout, artwork: Any?, artworkAccent: Color?, hideVolume: Boolean?,
    fullBleed: Boolean?, nativeAspect: Boolean?, playerTheme: PlayerTheme?, modifier: Modifier,
    seekbarStyle: SeekbarStyle? = null,
    landscape: Boolean = false, highlighted: () -> Boolean = { false },
    pagerState: PagerState? = null,
    pageIndex: Int = 0,
    previewCache: LayoutPreviewCache? = null,
    artworkReady: Boolean = true,
    artworkUnavailable: Boolean = false,
    prewarm: Boolean = false,
    onPrewarmDone: (() -> Unit)? = null,
    drawn: ExtensionDrawn? = null,
) {
    val savedHideVolume by PlayerSettings.hideVolumeBarFor(layout).collectAsStateWithLifecycle()
    val savedFullBleed by PlayerSettings.fullBleedArtwork.collectAsStateWithLifecycle()
    val savedNativeAspect by PlayerSettings.nativeAspectArtwork.collectAsStateWithLifecycle()
    val savedPlayerTheme by PlayerSettings.playerThemeFor(layout).collectAsStateWithLifecycle()
    val savedSeekbarStyle by PlayerSettings.seekbarStyle.collectAsStateWithLifecycle()
    val savedVinylAppearance by PlayerSettings.vinylAppearance.collectAsStateWithLifecycle()
    val savedVinylLandscapeFullDisc by PlayerSettings.vinylLandscapeFullDisc.collectAsStateWithLifecycle()
    val savedTapeDeckAppearance by PlayerSettings.tapeDeckAppearance.collectAsStateWithLifecycle()
    val savedTapeDeckWholeReels by PlayerSettings.tapeDeckWholeReels.collectAsStateWithLifecycle()
    val savedTapeDeckReelsLevel by PlayerSettings.tapeDeckReelsLevel.collectAsStateWithLifecycle()
    val savedSpeakerAppearance by PlayerSettings.speakerAppearance.collectAsStateWithLifecycle()
    val savedSpectrumAppearance by PlayerSettings.spectrumAppearance.collectAsStateWithLifecycle()
    val volumeHidden = hideVolume ?: savedHideVolume
    val effectiveFullBleed = fullBleed ?: savedFullBleed
    val effectiveNativeAspect = nativeAspect ?: savedNativeAspect
    val effectiveTheme = playerTheme ?: savedPlayerTheme
    val effectiveSeekbar = seekbarStyle ?: savedSeekbarStyle
    val tint = MaterialTheme.colorScheme.primary
    val track = Song("layout-preview", drawn?.label ?: nowPlayingLayoutLabel(layout), "", artwork as? String)
    val palette = artworkAccent ?: tint
    val line = stringResource(Res.string.lyrics_style_sample)
    val artworkKey = artwork?.toString() ?: "none"
    val themeSignature = "${MaterialTheme.colorScheme.surface.value}-" +
        "${MaterialTheme.colorScheme.primary.value}-" +
        "${MaterialTheme.colorScheme.onSurface.value}-" +
        "${MaterialTheme.colorScheme.onSurfaceVariant.value}"
    val materialSignature = when (layout) {
        NowPlayingLayout.EXTENSION -> drawn?.let {
            val graphics = PlayerLayoutAdapter.Graphics(LocalGraphicsEffects.current)
            "$effectiveTheme|${it.label}|${extensionPictureSignature(it.entry, it.pictureKey, graphics)}"
        }.orEmpty()
        NowPlayingLayout.DEFAULT -> listOf(
            effectiveFullBleed, effectiveNativeAspect, effectiveTheme, effectiveSeekbar,
        ).joinToString("|")
        NowPlayingLayout.VINYL -> listOf(
            effectiveTheme, savedVinylAppearance,
            if (landscape) savedVinylLandscapeFullDisc else null,
        ).joinToString("|")
        // Poster's visualizer, lyrics and animated-artwork switches do not change
        // the frozen preview, so they must not create another cached picture.
        NowPlayingLayout.POSTER -> effectiveTheme.toString()
        NowPlayingLayout.TAPE_DECK -> listOf(
            effectiveTheme, savedTapeDeckAppearance,
            if (landscape) savedTapeDeckWholeReels else null,
            if (landscape) savedTapeDeckReelsLevel else null,
        ).joinToString("|")
        NowPlayingLayout.SPEAKER -> listOf(effectiveTheme, savedSpeakerAppearance).joinToString("|")
        NowPlayingLayout.SPECTRUM -> listOf("v3", effectiveTheme, savedSpectrumAppearance).joinToString("|")
    }
    val cache = previewCache
    val key = remember(
        layout, artworkKey, landscape, volumeHidden, line, themeSignature, materialSignature,
    ) {
        listOf(
            "theme-v5", artworkKey, layout.name, if (landscape) "landscape" else "portrait",
            volumeHidden, line, themeSignature, materialSignature,
        ).joinToString("|")
    }
    val slot = remember(layout, drawn?.entry, landscape) {
        previewSlot(layout, drawn?.entry, landscape)
    }
    var exact by remember(key, cache) { mutableStateOf(cache?.memory(key)) }
    var stale by remember(slot, cache) { mutableStateOf(cache?.memoryLatest(slot)) }
    var lookupDone by remember(key, cache) { mutableStateOf(cache == null || exact != null) }
    var settled by remember(cache, pagerState, pageIndex) { mutableStateOf(false) }
    val cacheVersion by (cache?.changes ?: NoPreviewCacheChanges).collectAsStateWithLifecycle()

    LaunchedEffect(cache, key, slot) {
        val activeCache = cache
        if (activeCache == null) {
            lookupDone = true
            return@LaunchedEffect
        }
        try {
            if (exact == null) {
                if (stale == null) stale = activeCache.memoryLatest(slot)
                val loaded = activeCache.load(key)
                if (loaded != null) {
                    exact = loaded
                } else if (stale == null) {
                    stale = activeCache.loadLatest(slot)
                }
            }
        } finally {
            lookupDone = true
        }
    }
    LaunchedEffect(cache, key, cacheVersion) {
        val activeCache = cache ?: return@LaunchedEffect
        if (exact == null) {
            val ready = activeCache.memory(key)
            if (ready != null) {
                exact = ready
                lookupDone = true
            }
        }
        if (stale == null) {
            val fallback = activeCache.memoryLatest(slot)
            if (fallback != null) stale = fallback
        }
    }
    LaunchedEffect(cache, pagerState, pageIndex, prewarm) {
        if (cache == null || pagerState == null || prewarm) {
            settled = true
            return@LaunchedEffect
        }
        snapshotFlow { !pagerState.isScrollInProgress && pagerState.settledPage == pageIndex }
            .collectLatest { settled = it }
    }

    LaunchedEffect(prewarm, exact, lookupDone) {
        if (prewarm && cache != null && lookupDone && exact != null) {
            onPrewarmDone?.invoke()
        }
    }
    if (prewarm && cache != null && exact != null) return
    val picture = exact ?: stale
    // Never gate first-ever render behind shimmer; show cached exact/stale instantly when present,
    // and capture live frames smoothly once artwork is ready.
    val isActivePage = prewarm || pagerState == null || pagerState.currentPage == pageIndex
    val showLive = cache == null || (
        exact == null && lookupDone && (
            (picture == null && isActivePage) ||
                (picture != null && (artworkReady || artworkUnavailable) && (prewarm || settled))
            )
        )
    Box(
        modifier = modifier.previewCard(highlighted),
    ) {
        if (showLive) {
            val captureLayer = if (cache != null) rememberGraphicsLayer() else null
            val scope = rememberCoroutineScope()
            var captureRequest by remember(key) { mutableIntStateOf(0) }
            var captured by remember(key) { mutableStateOf(false) }
            val handledRequest = remember(key) { intArrayOf(0) }
            // Without the extension's picture there is only an empty stage, which isn't to be kept.
            val whole = drawn == null || drawn.picture.complete
            LaunchedEffect(cache, key, slot, settled, exact, captured, lookupDone, artworkReady, prewarm, whole) {
                val ready = artworkReady && whole && (prewarm || settled)
                if (cache != null && ready && exact == null && lookupDone && !captured) {
                    delay(PREVIEW_CAPTURE_DELAY_MS)
                    if (prewarm || (pagerState?.isScrollInProgress != true &&
                        (pagerState == null || pagerState.settledPage == pageIndex))
                    ) {
                        captureRequest += 1
                    }
                }
            }
            val liveModifier = if (captureLayer != null) {
                Modifier.fillMaxSize().drawWithContent {
                    drawContent()
                    val request = captureRequest
                    if (request > 0 && request != handledRequest[0]) {
                        handledRequest[0] = request
                        captureLayer.record { this@drawWithContent.drawContent() }
                        scope.launch {
                            val picture = try {
                                captureLayer.toImageBitmap()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                null
                            } ?: return@launch
                            try {
                                cache?.store(key, slot, picture)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // Keep the live frame as the preview if the disk write failed.
                            }
                            exact = cache?.memory(key) ?: picture
                            captured = true
                            onPrewarmDone?.invoke()
                        }
                    }
                }
            } else Modifier.fillMaxSize()
            Box(liveModifier) {
                Layout(
                    modifier = Modifier.fillMaxSize(),
                    content = {
                        BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
                if (layout == NowPlayingLayout.DEFAULT) {
                    val position = remember { PlaybackPosition().apply { report(85_500L) } }
                    NowPlayingScreen(
                        song = track, isPlaying = false, isLoading = false, position = position,
                        durationMs = 225_000L, audioVersionSwitching = false, qualityUpgraded = false,
                        queue = listOf(track), queueIndex = 0, hasPrevious = true, hasNext = true,
                        repeatMode = 0, shuffleEnabled = false, autoplayEnabled = false,
                        signedIn = false, accountName = null, likeStatus = LikeStatus.INDIFFERENT,
                        onToggleLike = {}, onPlayPause = {}, onNext = {}, onPrevious = {},
                        onBlockedControl = {}, onSeek = {}, onSeekFraction = {},
                        onToggleShuffle = {}, onCycleRepeat = {}, onToggleAutoplay = {},
                        onJumpTo = {}, onRemoveFromQueue = {}, onMoveInQueue = { _, _ -> },
                        onClearQueue = {}, onOpenMenu = {}, onOpenAlbum = {}, onOpenArtist = { _, _ -> },
                        onOpenPlaybackSource = {}, onListenTogether = {},
                        lyrics = remember(line) { listOf(LyricLine(0L, line)) },
                        lyricsSource = null, lyricsProviderStates = emptyMap(), onSelectLyricsProvider = {},
                        lyricsUnavailable = false, lyricsOffsetOpen = false, onDismissLyricsOffset = {},
                        windowWidth = maxWidth, windowHeight = maxHeight, layoutPreview = true,
                        previewHideVolume = volumeHidden,
                        previewFullBleedArtwork = effectiveFullBleed,
                        previewNativeAspectArtwork = effectiveNativeAspect,
                        previewPlayerTheme = effectiveTheme,
                        previewSeekbarStyle = effectiveSeekbar,
                        previewArtworkUrl = artwork as? String,
                        previewArtPx = ART_PX,
                    )
                } else androidx.compose.runtime.CompositionLocalProvider(LocalPlayerAccent provides palette) {
                    val args =
                        LayoutPlayerArgs(
                            song = track, previousSong = null, nextSong = null,
                            artwork = artwork, durationMs = 225_000L, isPlaying = false, isLoading = false,
                            liked = false, previousEnabled = true, nextEnabled = true, canSeek = false,
                            shown = { PREVIEW_PROGRESS }, onScrub = {}, onScrubFinished = {}, onScrubCanceled = {},
                            onFavorite = {}, onPrevious = {}, onPlayPause = {}, onNext = {}, onMenu = {},
                            onOpenPicker = null, reduceAnimation = true, coverAccent = palette,
                            statusScrimAlpha = 0f, pane = PlayerPane.Main, lyricsPane = {}, queuePane = {},
                            lyrics = {
                                Text(
                                    line, color = palette, maxLines = if (showsLyricsLine(layout)) 1 else 3,
                                    style = if (showsLyricsLine(layout)) MaterialTheme.typography.titleMedium
                                    else MaterialTheme.typography.headlineLarge,
                                )
                            },
                            volume = if (volumeHidden) null else {
                                { VolumeRow({ 0.5f }, {}, {}) }
                            },
                            quality = {},
                            actions = { Box(Modifier.height(44.dp)) },
                            preview = true,
                            landscape = landscape,
                            theme = effectiveTheme,
                        )
                    if (drawn == null) NowPlayingLayoutHost(layout, args)
                    else ExtensionLayoutCard(args, drawn.entry, drawn.picture)
                }
                // Keep the preview inert while leaving horizontal paging to its parent.
                Box(Modifier.matchParentSize().pointerInput(Unit) {
                    awaitPointerEventScope { while (true) awaitPointerEvent() }
                })
                        }
                    },
                ) { children, bounds ->
                    val height = (if (landscape) STAGE_SHORT_SIDE else STAGE_LONG_SIDE).roundToPx()
                    val longestWidth = (if (landscape) STAGE_LONG_SIDE else STAGE_SHORT_SIDE).roundToPx()
                    val width = minOf(
                        longestWidth,
                        (height * bounds.maxWidth.toFloat() / bounds.maxHeight).toInt(),
                    ).coerceAtLeast(1)
                    val stage = children.single().measure(Constraints.fixed(width, height))
                    val factor = minOf(
                        bounds.maxWidth.toFloat() / width,
                        bounds.maxHeight.toFloat() / height,
                    )
                    layout(bounds.maxWidth, bounds.maxHeight) {
                        stage.placeRelativeWithLayer(((bounds.maxWidth - width * factor) / 2f).toInt(), 0) {
                            scaleX = factor
                            scaleY = factor
                            transformOrigin = TransformOrigin(0f, 0f)
                        }
                    }
                }
            }
            if (drawn != null) {
                ExtensionPictureRequest(
                    drawn.picture, drawn.entry, (artwork as? String)?.takeIf(String::isNotBlank),
                    artworkUnavailable = !artworkReady && artworkUnavailable,
                    accent = palette, landscape = landscape, progress = PREVIEW_PROGRESS,
                    ready = settled && drawn.accentKnown && (artworkReady || artworkUnavailable),
                )
            }
        }
        // An extension's picture can take a while. Its card has to be laid out meanwhile to know the stage's size.
        val waiting = showLive && drawn != null && drawn.picture.image == null
        if (waiting) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
        if (picture != null && (!showLive || waiting || (!prewarm && exact == null && !artworkUnavailable))) {
            Image(
                bitmap = picture,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else if (picture == null && (!showLive || waiting) && !prewarm) {
            ProvideShimmerClock(active = true) {
                ShimmerBox(Modifier.fillMaxSize(), PreviewCardShape)
            }
        }
    }
}
