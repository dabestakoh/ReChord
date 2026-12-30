package com.music.bitchord.ui.screens.detail

import com.music.bitchord.ui.components.uniqueKeys

import com.music.bitchord.ui.components.trackArtSize
import android.os.Build
import com.music.bitchord.R

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import com.music.bitchord.ui.components.chrome.horizontalSafeInsets
import com.music.bitchord.ui.components.chrome.liquidGlassRim
import com.music.bitchord.ui.components.chrome.continuous
import com.music.bitchord.ui.components.FadingText
import com.music.bitchord.ui.components.longPressMenuClickable
import com.music.bitchord.ui.components.menuAnchor
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import com.music.bitchord.ui.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import com.music.bitchord.ui.icons.rounded.ChevronRight
import com.music.bitchord.data.model.LibraryState
import androidx.compose.material.icons.rounded.Close
import com.music.bitchord.ui.icons.rounded.Download
import com.music.bitchord.ui.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Favorite
import com.music.bitchord.ui.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Star
import com.music.bitchord.ui.icons.rounded.StarBorder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import com.music.bitchord.ui.components.PullToRefresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.music.bitchord.ui.effects.effectShadow
import com.music.bitchord.ui.graphics.rememberCompactArtworkRequest
import com.music.bitchord.ui.graphics.takeIfKnownArtwork
import coil3.request.transformations
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import com.music.bitchord.ui.icons.automirrored.rounded.QueueMusic
import com.music.bitchord.ui.icons.rounded.Album
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material3.Surface
import com.music.bitchord.data.local.LocalAlphabet
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.local.LocalGroups
import com.music.bitchord.data.playlists.OfflinePlaylists
import com.music.bitchord.data.local.matchesSearch
import com.music.bitchord.data.settings.LocalMusicSort
import com.music.bitchord.data.local.recentlyAddedTracks
import com.music.bitchord.data.local.sortedForDetailPage
import com.music.bitchord.data.local.sortedForLibrary
import com.music.bitchord.data.local.sortedLocalGroups
import com.music.bitchord.data.local.useTrackTags
import com.music.bitchord.ui.components.CoverPlaceholder
import com.music.bitchord.ui.components.rememberRemoteArtworkUrl
import com.music.bitchord.ui.components.rememberRemoteGroupArtworkUrl
import com.music.bitchord.data.canvas.AppleArtistArt
import com.music.bitchord.data.DebugLog as Log
import com.music.bitchord.data.canvas.AppleArtistArtRepository
import com.music.bitchord.data.canvas.appleCatalogue
import com.music.bitchord.data.canvas.ArtistSignature
import com.music.bitchord.data.canvas.ArtistSignatureRepository
import com.music.bitchord.data.canvas.SignatureInkTransformation
import com.music.bitchord.data.canvas.keyColors
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import dev.chrisbanes.haze.materials.HazeMaterials
import com.music.bitchord.data.canvas.CanvasArtwork
import com.music.bitchord.data.canvas.CanvasSource
import com.music.bitchord.data.canvas.CanvasRepository
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.DetailPage
import com.music.bitchord.data.model.CARD_ART_PX
import com.music.bitchord.data.model.HEADER_ART_PX
import com.music.bitchord.data.model.PLAYER_ART_MEMORY_CACHE_KEY_EXTRA
import com.music.bitchord.data.model.PLAYER_ART_PX
import com.music.bitchord.data.model.ROW_ART_PX
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.settings.SongSort
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.SubscriptionState
import com.music.bitchord.data.model.UiState
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.data.model.durationMillis
import com.music.bitchord.data.model.playingRowMatcher
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.ui.components.DownloadedBadge
import com.music.bitchord.ui.components.ExplicitSongTitle
import com.music.bitchord.ui.components.LIBRARY_GRID_SPACING
import com.music.bitchord.ui.components.MessageState
import com.music.bitchord.ui.components.PAGE_GUTTER
import com.music.bitchord.ui.components.NUMBERED_ROW_DIVIDER_INSET
import com.music.bitchord.ui.components.RowMoreButton
import com.music.bitchord.ui.components.ROW_DIVIDER_INSET
import com.music.bitchord.ui.components.SHELF_CARD_WIDTH
import com.music.bitchord.ui.components.SongRow
import com.music.bitchord.ui.components.SearchPlayingBars
import com.music.bitchord.ui.components.libraryGrid
import com.music.bitchord.ui.components.chrome.LocalAppBackdrop
import com.music.bitchord.ui.components.chrome.LocalLiquidGlassEnabled
import com.music.bitchord.ui.components.backdrop.backdrops.layerBackdrop
import com.music.bitchord.ui.components.backdrop.backdrops.rememberLayerBackdrop
import com.music.bitchord.ui.components.chrome.glassIndicatorColor
import com.music.bitchord.ui.components.chrome.isGlassSupported
import com.music.bitchord.ui.components.chrome.lightweightLiquidGlass
import com.music.bitchord.ui.components.chrome.liquidGlass
import com.music.bitchord.ui.components.thumbnailBorder
import com.music.bitchord.ui.components.detailSkeleton
import com.music.bitchord.ui.components.chrome.topBarContentPadding
import com.music.bitchord.ui.components.trackColumnWidth
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics
import com.music.bitchord.ui.icons.BitChordIcons
import com.music.bitchord.ui.graphics.FADE_CURVE_STOPS
import com.music.bitchord.ui.graphics.smootherStep
import com.music.bitchord.ui.player.CanvasArtworkPlayer
import com.music.bitchord.ui.theme.ArtworkPalette
import com.music.bitchord.ui.theme.rememberArtworkPalette
import kotlin.math.roundToInt
import java.util.Locale
import com.music.bitchord.ui.screens.local.label
import com.music.bitchord.ui.theme.skinCorner

@Composable
internal fun ReleaseHeader(
    page: DetailPage,
    palette: ArtworkPalette,
    sleeveSize: Dp,
    /**
     * Runs the sleeve the page's width off the top of the screen, dissolving
     * into the page colour like the player's banner, in place of the framed
     * one. Everything under it is unchanged.
     */
    fullBleed: Boolean,
    fullBleedMaxHeight: Dp = Dp.Unspecified,
    showSleeve: Boolean,
    allowFallbackBestCover: Boolean = true,
    localArtistPhoto: String?,
    collageCovers: List<String> = emptyList(),
    fallbackRemoteCover: String? = null,
    artistAlbumCount: Int?,
    canvas: CanvasArtwork?,
    songs: List<Song>,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onArtistClick: ((String, String) -> Unit)?,
    onToggleLibrary: (() -> Unit)?,
    /** The Cached songs folder's: saves every track on it to Downloads. Null hides it. */
    onDownloadAll: (() -> Unit)? = null,
    compactLandscape: Boolean = false,
    isSyncing: Boolean = false,
    manualRefreshing: Boolean = false,
    /** Play and Shuffle fold away while a local page is being searched. */
    showActions: Boolean = true,
) {
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val sleeveMaxPx = with(LocalDensity.current) {
        val targetDp = if (fullBleed) LocalConfiguration.current.screenWidthDp.dp else sleeveSize
        targetDp.roundToPx().coerceIn(HEADER_ART_PX, PLAYER_ART_PX)
    }
    val actionsEnter = if (reduceAnimation) EnterTransition.None else expandVertically(tween(220)) + fadeIn(tween(180))
    val actionsExit = if (reduceAnimation) ExitTransition.None else shrinkVertically(tween(200)) + fadeOut(tween(140))
    var showUpdating by remember(page.browseId) { mutableStateOf(false) }
    LaunchedEffect(isSyncing, manualRefreshing) {
        if (!isSyncing) {
            showUpdating = false
        } else if (manualRefreshing) {
            showUpdating = true
        } else {
            delay(250)
            showUpdating = true
        }
    }
    val (credit, details) = page.headerLines(songs.size, songs.playtime())
    val meta = artistAlbumCount?.let { count ->
        listOf(pluralStringResource(R.plurals.album_count, count, count), details)
            .filter { it.isNotBlank() }.joinToString(" · ")
    } ?: details
    // Every row on a release carries the same credit — see [pageCredit] — so
    // the first one speaks for the whole page, the same source the rows'
    // own long-press "Open artist" already reads from.
    val artist = songs.firstOrNull()
    val localRoot = LocalGroups.folderOf(page.browseId)
    val artistTargetId = if (localRoot != null && page.type == BrowseType.ALBUM && credit.isNotBlank()) {
        if (credit.equals(LocalGroups.VARIOUS_ARTISTS, ignoreCase = true)) {
            LocalGroups.albumArtistPageId(localRoot, LocalGroups.VARIOUS_ARTISTS)
        } else {
            LocalGroups.artistPageId(localRoot, credit)
        }
    } else {
        artist?.artistId
    }
    val artistTargetName = if (localRoot != null && page.type == BrowseType.ALBUM) {
        credit
    } else {
        artist?.artist?.takeIf { artist.artistId != null } ?: credit
    }
    val negativeRev by com.music.bitchord.data.local.LocalArtwork.negativeCacheRevision.collectAsStateWithLifecycle()
    val effectivePageThumb = remember(page.thumbnailUrl, negativeRev) { page.thumbnailUrl.takeIfKnownArtwork() }
    val effectiveArtistPhoto = remember(localArtistPhoto, negativeRev) { localArtistPhoto.takeIfKnownArtwork() }
    val isLikedOffline = OfflinePlaylists.isLikedPage(page.browseId)
    val fallbackBestCover = remember(allowFallbackBestCover, effectivePageThumb, collageCovers, songs, isLikedOffline, negativeRev) {
        if (!allowFallbackBestCover || collageCovers.isNotEmpty() || effectivePageThumb != null || isLikedOffline) null
        else LocalGroups.bestCover(songs)
    }
    val singleCoverUrl = remember(collageCovers, isLikedOffline, effectivePageThumb, fallbackBestCover, fallbackRemoteCover, negativeRev) {
        if (collageCovers.isNotEmpty()) {
            collageCovers.first().takeIfKnownArtwork()
        } else if (isLikedOffline) {
            null
        } else {
            effectivePageThumb ?: fallbackBestCover ?: fallbackRemoteCover
        }
    }
    var artFailed by remember(effectivePageThumb, singleCoverUrl, effectiveArtistPhoto) { mutableStateOf(false) }
    // A placeholder is a sleeve or it is nothing, as on the player: blown out
    // to the page's width it would only tint the top of the screen. Every page
    // that has real artwork (single cover, fallback cover, 4-cover collage, or
    // the Offline Liked Songs gradient + heart) honors the full-bleed toggle.
    val hasBleedArt = isLikedOffline || collageCovers.size >= 4 || singleCoverUrl != null
    val bleed = showSleeve && fullBleed && hasBleedArt && !artFailed

    if (compactLandscape && showSleeve && !bleed && page.browseId.startsWith("local:")) {
        val sideSleeveSize = 96.dp
        val buttonSize = 42.dp
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    top = topBarContentPadding(),
                    start = HEADER_GUTTER,
                    end = HEADER_GUTTER,
                    bottom = 12.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(sideSleeveSize)
                    .effectShadow(10.dp, SLEEVE_SHAPE)
                    .background(palette.elevated)
                    .thumbnailBorder(SLEEVE_SHAPE),
            ) {
                when {
                    isLikedOffline -> {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFFE91E63), Color(0xFF8E24AA)),
                                    ),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(sideSleeveSize * 0.42f),
                            )
                        }
                    }
                    collageCovers.size >= 4 -> {
                        ArtworkCollageSleeve(
                            covers = collageCovers,
                            decodePx = 192,
                            modifier = Modifier.matchParentSize(),
                            fallback = {
                                CoverPlaceholder(
                                    icon = page.placeholderIcon(),
                                    base = palette.elevated,
                                    tint = palette.onBackgroundVariant,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            },
                        )
                    }
                    else -> {
                        CoverPlaceholder(
                            icon = page.placeholderIcon(),
                            base = palette.elevated,
                            tint = palette.onBackgroundVariant,
                            modifier = Modifier.matchParentSize(),
                        )
                        if (singleCoverUrl != null && !artFailed) {
                            AsyncImage(
                                model = rememberHighResArtRequest(singleCoverUrl, maxPx = sleeveMaxPx),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                onState = {
                                    artFailed = nextArtFailedState(
                                        currentFailed = artFailed,
                                        isError = it is AsyncImagePainter.State.Error,
                                        isSuccess = it is AsyncImagePainter.State.Success,
                                    )
                                },
                                modifier = Modifier.matchParentSize(),
                            )
                        }
                    }
                }
                canvas?.let { clip ->
                    CanvasArtworkPlayer(
                        canvas = clip,
                        isPlaying = true,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = page.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = palette.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (credit.isNotBlank()) {
                    Text(
                        text = credit,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.onBackgroundVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.let { m ->
                            if (artistTargetId == null || onArtistClick == null) m
                            else m.clip(skinCorner(6.dp)).clickable { onArtistClick(artistTargetId, artistTargetName) }
                        },
                    )
                }
                if (meta.isNotBlank() || showUpdating) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (meta.isNotBlank()) {
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.onBackgroundVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        AnimatedVisibility(
                            visible = showUpdating,
                            enter = fadeIn(tween(180)),
                            exit = fadeOut(tween(220)),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(11.dp),
                                    strokeWidth = 1.5.dp,
                                    color = palette.accent,
                                )
                                Text(
                                    text = stringResource(R.string.playlist_updating),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.onBackgroundVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                // Visible from the start, so a page whose songs arrive late draws
                // its pills as before; only a search opening or closing animates.
                AnimatedVisibility(
                    visible = showActions,
                    enter = actionsEnter,
                    exit = actionsExit,
                ) {
                    if (songs.isNotEmpty()) Column {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(RELEASE_ACTION_GAP),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ActionPill(
                                icon = BitChordIcons.Play,
                                label = stringResource(R.string.play),
                                onClick = onPlay,
                                filled = true,
                                size = buttonSize,
                                modifier = Modifier.weight(1f),
                            )
                            ActionPill(
                                icon = BitChordIcons.Shuffle,
                                label = stringResource(R.string.shuffle),
                                onClick = onShuffle,
                                filled = false,
                                size = buttonSize,
                                modifier = Modifier.weight(1f),
                            )
                            onDownloadAll?.let {
                                CircleIconButton(
                                    icon = Icons.Rounded.Download,
                                    contentDescription = stringResource(R.string.download_all),
                                    onClick = it,
                                    size = buttonSize,
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    val actionButtonSize = if (compactLandscape) 42.dp else RELEASE_SIDE_BUTTON

    Column(
        modifier = Modifier
            .fillMaxWidth()
            // Clear of the floating bar, which only a full-bleed sleeve runs under.
            .padding(
                top = if (bleed) 0.dp else topBarContentPadding(),
                bottom = if (compactLandscape) 10.dp else 18.dp,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (bleed) {
            Box(
                Modifier
                    .fillMaxWidth()
                    // Laid out shorter than it draws, so the title rides up into
                    // the dissolve rather than starting under a band of page
                    // colour where the sleeve has already gone. Capped against
                    // [fullBleedMaxHeight] so wide and landscape windows keep
                    // the title, actions, and tracks above the fold.
                    .layout { measurable, constraints ->
                        val maxH = if (fullBleedMaxHeight != Dp.Unspecified) {
                            fullBleedMaxHeight.roundToPx().coerceAtLeast(1)
                        } else {
                            constraints.maxWidth
                        }
                        val boxHeight = minOf(constraints.maxWidth, maxH)
                        val placeable = measurable.measure(
                            constraints.copy(minHeight = boxHeight, maxHeight = boxHeight),
                        )
                        val height = (placeable.height - FULL_BLEED_TITLE_OVERLAP.roundToPx()).coerceAtLeast(0)
                        layout(placeable.width, height) { placeable.place(0, 0) }
                    },
            ) {
                var canvasCover by remember(canvas) { mutableStateOf(0f) }
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        // The mask below erases part of what this layer drew,
                        // which it can only do in a buffer of its own.
                        .graphicsLayer {
                            compositingStrategy = CompositingStrategy.Offscreen
                            // Hand off to the clip so its dissolve reveals the
                            // page colour, not the still sleeve underneath.
                            alpha = 1f - canvasCover
                        }
                        .drawWithContent {
                            drawContent()
                            // The player banner's dissolve, along smootherstep so
                            // neither end of it shows as a line.
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colorStops = Array(FADE_CURVE_STOPS + 1) { i ->
                                        val t = i / FADE_CURVE_STOPS.toFloat()
                                        t to Color.Black.copy(alpha = 1f - smootherStep(t))
                                    },
                                    startY = size.height * (1f - FULL_BLEED_FADE_FRACTION),
                                    endY = size.height,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                        .background(palette.elevated),
                ) {
                    when {
                        isLikedOffline -> {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .background(
                                        Brush.linearGradient(
                                            listOf(Color(0xFFE91E63), Color(0xFF8E24AA)),
                                        ),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Favorite,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier
                                        .padding(bottom = if (compactLandscape) 14.dp else FULL_BLEED_TITLE_OVERLAP * 0.5f)
                                        .size(minOf(sleeveSize * 0.45f, if (compactLandscape) 64.dp else 104.dp)),
                                )
                            }
                        }
                        collageCovers.size >= 4 -> {
                            ArtworkCollageSleeve(
                                covers = collageCovers,
                                decodePx = (sleeveMaxPx / 2).coerceAtLeast(CARD_ART_PX),
                                modifier = Modifier.matchParentSize(),
                                onAllFailed = { artFailed = true },
                                fallback = {
                                    Box(Modifier.fillMaxSize().background(palette.elevated))
                                },
                            )
                        }
                        else -> {
                            AsyncImage(
                                model = rememberHighResArtRequest(singleCoverUrl, maxPx = sleeveMaxPx),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                onState = {
                                    artFailed = nextArtFailedState(
                                        currentFailed = artFailed,
                                        isError = it is AsyncImagePainter.State.Error,
                                        isSuccess = it is AsyncImagePainter.State.Success,
                                    )
                                },
                                modifier = Modifier.matchParentSize(),
                            )
                        }
                    }
                }
                // Beside the still rather than inside its layer: a clip's
                // TextureView takes no Compose mask, so it dissolves itself.
                canvas?.let { clip ->
                    CanvasArtworkPlayer(
                        canvas = clip,
                        isPlaying = true,
                        bottomFade = FULL_BLEED_FADE_FRACTION,
                        onCoverChanged = { canvasCover = it },
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
        } else if (showSleeve) Box(
            Modifier
                .size(sleeveSize)
                .effectShadow(SLEEVE_SHADOW, SLEEVE_SHAPE)
                .background(palette.elevated)
                .thumbnailBorder(SLEEVE_SHAPE),
        ) {
            when {
                isLikedOffline -> {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFFE91E63), Color(0xFF8E24AA)),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(sleeveSize * 0.42f),
                        )
                    }
                }
                collageCovers.size >= 4 -> {
                    ArtworkCollageSleeve(
                        covers = collageCovers,
                        modifier = Modifier.matchParentSize(),
                        fallback = {
                            CoverPlaceholder(
                                icon = page.placeholderIcon(),
                                base = palette.elevated,
                                tint = palette.onBackgroundVariant,
                                modifier = Modifier.fillMaxSize(),
                            )
                        },
                    )
                }
                else -> {
                    CoverPlaceholder(
                        icon = page.placeholderIcon(),
                        base = palette.elevated,
                        tint = palette.onBackgroundVariant,
                        modifier = Modifier.matchParentSize(),
                    )
                    if (singleCoverUrl != null && !artFailed) {
                        AsyncImage(
                            model = rememberHighResArtRequest(singleCoverUrl, maxPx = sleeveMaxPx),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            onState = {
                                artFailed = nextArtFailedState(
                                    currentFailed = artFailed,
                                    isError = it is AsyncImagePainter.State.Error,
                                    isSuccess = it is AsyncImagePainter.State.Success,
                                )
                            },
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                }
            }
            // Animated cover art, inside the same frame. Always running:
            // unlike the player's sleeve there is no transport here to follow,
            // and the page is only up while it's being read.
            canvas?.let { clip ->
                CanvasArtworkPlayer(
                    canvas = clip,
                    isPlaying = true,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }

        if (!showSleeve && effectiveArtistPhoto != null && !artFailed) {
            AsyncImage(
                model = rememberHighResArtRequest(effectiveArtistPhoto, maxPx = HEADER_ART_PX),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onState = {
                    artFailed = nextArtFailedState(
                        currentFailed = artFailed,
                        isError = it is AsyncImagePainter.State.Error,
                        isSuccess = it is AsyncImagePainter.State.Success,
                    )
                },
                modifier = Modifier.size(if (compactLandscape) 48.dp else 64.dp).clip(CircleShape),
            )
        }
        Spacer(Modifier.height(if (showSleeve) 20.dp else if (compactLandscape) 4.dp else 8.dp))
        Text(
            text = page.title,
            style = if (compactLandscape) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
            color = palette.onBackground,
            textAlign = TextAlign.Center,
            maxLines = if (compactLandscape) 1 else 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = HEADER_GUTTER),
        )
        if (credit.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = credit,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Normal,
                    fontSize = if (compactLandscape) 15.sp else 19.sp,
                ),
                color = palette.onBackgroundVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(horizontal = HEADER_GUTTER)
                    .let { m ->
                        if (artistTargetId == null || onArtistClick == null) {
                            m
                        } else {
                            m.clip(skinCorner(6.dp))
                                .clickable { onArtistClick(artistTargetId, artistTargetName) }
                        }
                    },
            )
        }
        if (meta.isNotBlank() || showUpdating) {
            Spacer(Modifier.height(if (compactLandscape) 2.dp else 4.dp))
            Row(
                modifier = Modifier.padding(horizontal = HEADER_GUTTER),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            ) {
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.onBackgroundVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                AnimatedVisibility(
                    visible = showUpdating,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(220)),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(11.dp),
                            strokeWidth = 1.5.dp,
                            color = palette.accent,
                        )
                        Text(
                            text = stringResource(R.string.playlist_updating),
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.onBackgroundVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showActions,
            enter = actionsEnter,
            exit = actionsExit,
        ) {
            val emptySaveableLibrary = if (songs.isEmpty()) page.library?.takeIf { onToggleLibrary != null } else null
            if (songs.isEmpty() && emptySaveableLibrary != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(if (compactLandscape) 10.dp else 18.dp))
                    CircleIconButton(
                        icon = if (emptySaveableLibrary.saved) BitChordIcons.Check else BitChordIcons.Plus,
                        contentDescription = if (emptySaveableLibrary.saved) {
                            stringResource(R.string.remove_from_library)
                        } else {
                            stringResource(R.string.add_to_library)
                        },
                        onClick = { onToggleLibrary?.invoke() },
                        haptic = if (emptySaveableLibrary.saved) Haptic.ToggleOff else Haptic.ToggleOn,
                        size = actionButtonSize,
                    )
                }
            } else if (songs.isNotEmpty()) Column {
                // Only where YouTube said the release can be saved and the caller
                // is willing to take the write — see [onToggleLibrary].
                val library = page.library?.takeIf { onToggleLibrary != null }
                Spacer(Modifier.height(if (compactLandscape) 10.dp else 18.dp))
                Row(
                    modifier = Modifier
                        .widthIn(max = RELEASE_ACTIONS_MAX_WIDTH)
                        .fillMaxWidth()
                        .padding(horizontal = HEADER_GUTTER),
                    horizontalArrangement = Arrangement.spacedBy(RELEASE_ACTION_GAP),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (page.browseId.startsWith("local:") || (onToggleLibrary != null && page.library == null)) {
                        // Either already on this device (folder, download, local playlist) or a
                        // signed-in view that YouTube never offered to bookmark (own playlists,
                        // Liked Music, auto-playlists, Spotify/WebDAV/SMB): show Play and Shuffle
                        // cleanly side by side instead of a dead greyed-out plus button.
                        ActionPill(
                            icon = BitChordIcons.Play,
                            label = stringResource(R.string.play),
                            onClick = onPlay,
                            filled = true,
                            size = actionButtonSize,
                            modifier = Modifier.weight(1f),
                        )
                        ActionPill(
                            icon = BitChordIcons.Shuffle,
                            label = stringResource(R.string.shuffle),
                            onClick = onShuffle,
                            filled = false,
                            size = actionButtonSize,
                            modifier = Modifier.weight(1f),
                        )
                        // The song cache's copies, saved to Downloads in one go —
                        // from disk, so it works offline. See [LocalFolder.onDownload].
                        onDownloadAll?.let {
                            CircleIconButton(
                                icon = Icons.Rounded.Download,
                                contentDescription = stringResource(R.string.download_all),
                                onClick = it,
                                size = actionButtonSize,
                            )
                        }
                        return@Row
                    }
                    CircleIconButton(
                        icon = BitChordIcons.Shuffle,
                        contentDescription = stringResource(R.string.shuffle),
                        onClick = onShuffle,
                        haptic = Haptic.Resume,
                        size = actionButtonSize,
                    )
                    ActionPill(
                        icon = BitChordIcons.Play,
                        label = stringResource(R.string.play),
                        onClick = onPlay,
                        filled = true,
                        size = actionButtonSize,
                        modifier = Modifier.weight(1f),
                    )
                    if (library != null) {
                        CircleIconButton(
                            // A tick, not a filled-in plus: the pair reads as
                            // "not yet / done", which is what the state is.
                            icon = if (library.saved) BitChordIcons.Check else BitChordIcons.Plus,
                            contentDescription = if (library.saved) {
                                stringResource(R.string.remove_from_library)
                            } else {
                                stringResource(R.string.add_to_library)
                            },
                            onClick = { onToggleLibrary?.invoke() },
                            haptic = if (library.saved) Haptic.ToggleOff else Haptic.ToggleOn,
                            size = actionButtonSize,
                        )
                    } else {
                        // Shown but greyed out for a guest, rather than leaving a
                        // hole beside Play.
                        CircleIconButton(
                            icon = BitChordIcons.Plus,
                            contentDescription = stringResource(R.string.add_to_library),
                            onClick = {},
                            size = actionButtonSize,
                            enabled = false,
                        )
                    }
                }
            }
        }
    }
}


