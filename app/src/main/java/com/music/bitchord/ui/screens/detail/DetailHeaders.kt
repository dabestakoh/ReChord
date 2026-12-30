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
import androidx.compose.ui.draw.shadow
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
import com.music.bitchord.ui.theme.skinCorner
import kotlin.math.roundToInt
import java.util.Locale


/** The artist photo, very slightly taller than it is wide. */
internal const val ARTIST_PHOTO_RATIO = 0.95f

/** The framed sleeve on a release page, as a fraction of the page width. */
internal const val SLEEVE_FRACTION = 0.76f

/** ...and of its height, so a landscape window still shows the title under it. */
internal const val SLEEVE_MAX_HEIGHT = 0.5f

internal val SLEEVE_SHAPE = skinCorner(12.dp)
internal val SLEEVE_SHADOW = 18.dp

/**
 * The tallest a full-bleed sleeve may be, as a fraction of the page's height.
 * Wide and landscape windows cap the hero height here so the title, actions,
 * and opening tracks stay visible above the fold while still running full-bleed.
 */
internal const val FULL_BLEED_MAX_HEIGHT = 0.62f

/** Tighter hero height cap on compact phone landscape screens (< 480dp tall). */
internal const val FULL_BLEED_COMPACT_MAX_HEIGHT = 0.48f

/** How much of a full-bleed sleeve's foot dissolves into the page — the player's banner's share. */
internal const val FULL_BLEED_FADE_FRACTION = 0.42f

/** How far the title rides up into that dissolve, where the sleeve has all but gone. */
internal val FULL_BLEED_TITLE_OVERLAP = 44.dp

/** Shuffle and Add to Library either side of the release page's Play pill. */
internal val RELEASE_SIDE_BUTTON = 50.dp
internal val RELEASE_ACTION_GAP = 14.dp

/**
 * The height of the local search's filter row (the 46.dp field and the 10.dp under
 * it), in the list and pinned under the top bar alike. The pinned copy sits this
 * far above the tabs, so every place that compares the real tabs row with the pin
 * line adds it.
 */
internal val SEARCH_FIELD_HEIGHT = 46.dp
internal val SEARCH_FIELD_GAP = 10.dp
internal val SEARCH_BAR_HEIGHT = SEARCH_FIELD_HEIGHT + SEARCH_FIELD_GAP

/** Past this the Play pill stops growing, so a tablet doesn't get a bar. */
internal val RELEASE_ACTIONS_MAX_WIDTH = 420.dp
internal val PILL_SHAPE = skinCorner(12.dp)

/**
 * Where the search field sits once it is open — directly under the header,
 * which is item zero. The one place that has to know, so that opening the
 * search can carry the page up to it.
 */
internal const val SEARCH_ITEM_INDEX = 1

/** How long the header's Play and Shuffle take to fold away, with a little to settle. */
internal const val HEADER_COLLAPSE_MS = 240L

/** The inset the header text and the action pills share. */
internal val HEADER_GUTTER = PAGE_GUTTER + 8.dp

/** Extra breathing room for the editorial copy on album and artist pages. */
internal val ABOUT_GUTTER = PAGE_GUTTER + 6.dp

/** The artist bio and everything below it: the page edge every page shares. */
internal val ARTIST_CONTENT_GUTTER = PAGE_GUTTER

/**
 * How far past the foot of the artist photo the name is allowed to hang.
 *
 * Sat flush to the bottom of the picture it lands wherever the picture happens
 * to be busy, and on a photo with anything going on down there the name reads
 * as part of it rather than as a caption to it. Dropped clear, it sits on the
 * blurred colour instead, which has nothing in it to compete.
 */
internal val HEADER_DROP = 44.dp

/** How far the artist name/logo and everything under it sit above the usual [HEADER_DROP]. */
internal val ARTIST_HEADER_LIFT = 64.dp

/** The artist action row: a large Play flanked by two smaller glass circles. */
internal val ARTIST_PLAY_BUTTON = 70.dp

/** A larger share of a smaller circle than the release headers' 0.44. */
internal const val ARTIST_PLAY_ICON_SCALE = 0.56f
internal val ARTIST_SIDE_BUTTON = 52.dp
internal val ARTIST_ACTION_GAP = 24.dp

/** The title logo's widest share of the page, and tallest share of the photo. */
internal const val ARTIST_LOGO_WIDTH = 0.82f

/** The signature closing the About section. */
internal val ABOUT_LOGO_HEIGHT = 56.dp

/** A signature is drawn at this share of a title logo's size. */
internal const val SIGNATURE_SCALE = 0.7f
internal const val ARTIST_LOGO_MAX_HEIGHT = 0.30f

internal const val LOGO_RETRIES = 2
internal const val LOGO_RETRY_DELAY_MS = 800L

/** Vector signatures decode at this width so small files stay crisp laid out large. */
internal const val SVG_DECODE_WIDTH = 1600

internal val CREDIT_SEPARATOR = Regex(""",\s|\s&\s|\s(?:x|and|feat\.?|ft\.?|with)\s""", RegexOption.IGNORE_CASE)

/** Whether this reads as several artists credited together rather than one name. */
internal fun String.looksLikeCredit() = CREDIT_SEPARATOR.containsMatchIn(this)


/**
 * An album or playlist, laid out as Apple Music does: the sleeve framed in the
 * middle of the page, the title, credit and meta under it, then Shuffle, a
 * labelled Play pill and Add to Library across one row.
 *
 * One flat page colour behind all of it — the sleeve is a picture *on* the
 * page, not the page's top edge, so there is nothing to blend into and no
 * layer drawn behind the list. Search, sort and the overflow menu are the top
 * bar's, not this header's.
 */
internal class DetailHeaderBundle(
    val isArtistLayout: Boolean,
    val page: DetailPage,
    val palette: ArtworkPalette,
    val artHeight: Dp,
    val appleArt: AppleArtistArt?,
    val signature: ArtistSignature?,
    val appleChecked: Boolean,
    val sleeveSize: Dp,
    val fullBleed: Boolean,
    val fullBleedMaxHeight: Dp = Dp.Unspecified,
    val showSleeve: Boolean,
    val allowFallbackBestCover: Boolean = true,
    val heroUrl: String? = null,
    val compactLandscape: Boolean,
    val isSyncing: Boolean,
    val manualRefreshing: Boolean,
    val collageCovers: List<String>,
    val fallbackRemoteCover: String?,
    val canvas: CanvasArtwork?,
    val songs: List<Song>,
    val onPlay: () -> Unit,
    val onShuffle: () -> Unit,
    val showActions: Boolean,
    val onArtistClick: ((String, String) -> Unit)?,
    val onToggleLibrary: (() -> Unit)?,
    val onDownloadAll: (() -> Unit)?,
)

@Composable
internal fun DetailHeaderSlot(bundle: DetailHeaderBundle) {
    if (bundle.isArtistLayout) {
        ArtistHeader(
            page = bundle.page,
            palette = bundle.palette,
            artHeight = bundle.artHeight,
            appleArt = bundle.appleArt,
            signature = bundle.signature,
            appleChecked = bundle.appleChecked,
            fullBleed = bundle.fullBleed,
            sleeveSize = bundle.sleeveSize,
            heroUrl = bundle.heroUrl,
            canvas = bundle.canvas,
        )
    } else {
        ReleaseHeader(
            page = bundle.page,
            palette = bundle.palette,
            sleeveSize = bundle.sleeveSize,
            fullBleed = bundle.fullBleed,
            fullBleedMaxHeight = bundle.fullBleedMaxHeight,
            showSleeve = bundle.showSleeve,
            allowFallbackBestCover = bundle.allowFallbackBestCover,
            compactLandscape = bundle.compactLandscape,
            isSyncing = bundle.isSyncing,
            manualRefreshing = bundle.manualRefreshing,
            localArtistPhoto = null,
            collageCovers = bundle.collageCovers,
            fallbackRemoteCover = bundle.fallbackRemoteCover,
            artistAlbumCount = null,
            canvas = bundle.canvas,
            songs = bundle.songs,
            onPlay = bundle.onPlay,
            onShuffle = bundle.onShuffle,
            showActions = bundle.showActions,
            onArtistClick = bundle.onArtistClick,
            onToggleLibrary = bundle.onToggleLibrary,
            onDownloadAll = bundle.onDownloadAll,
        )
    }
}


internal class DetailPaletteState(
    val palette: ArtworkPalette,
    val useMesh: Boolean,
)

@Composable
internal fun rememberDetailPalette(
    imageUrl: String?,
    keyColors: com.music.bitchord.ui.theme.ArtworkKeyColors?,
    canUseMesh: Boolean,
): DetailPaletteState {
    val meshEnabled by AppSettings.detailMeshBackground.collectAsStateWithLifecycle()
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val negativeRev by com.music.bitchord.data.local.LocalArtwork.negativeCacheRevision.collectAsStateWithLifecycle()
    val effectiveUrl = remember(meshEnabled, imageUrl, negativeRev) {
        if (meshEnabled) imageUrl.takeIfKnownArtwork() else null
    }
    val useMesh = canUseMesh && meshEnabled && !reduceDynamicBlur && effectiveUrl != null
    val darkScheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val palette = rememberArtworkPalette(
        imageUrl = effectiveUrl,
        dark = darkScheme || useMesh,
        keyColors = if (meshEnabled) keyColors else null,
    )
    return DetailPaletteState(palette = palette, useMesh = useMesh)
}

@Composable
internal fun DetailMeshBackdrop(
    imageUrl: String?,
    fallback: Color,
    modifier: Modifier = Modifier,
) {
    val mesh = com.music.bitchord.ui.player.automix.rememberArtworkMesh(
        imageUrl = imageUrl,
        artPx = HEADER_ART_PX,
    )
    Box(modifier) {
        com.music.bitchord.ui.player.automix.ArtworkMeshBackdrop(
            mesh = mesh,
            fallback = fallback,
            modifier = Modifier.matchParentSize(),
        )
        // Keeps white text/icons above WCAG contrast even on pure-white dominant covers
        // (ArtworkMeshBackdrop already caps mesh cells at MESH_CEILING = 0.46).
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0.00f to Color.Black.copy(alpha = 0.18f),
                        0.45f to Color.Black.copy(alpha = 0.24f),
                        1.00f to Color.Black.copy(alpha = 0.36f),
                    ),
                ),
        )
    }
}

/**
 * Everything on an artist page that is colour rather than words: the photo,
 * with its foot dissolved into the solid [ArtworkPalette.wash] the page is
 * painted in. A release page has no such layer — its sleeve is framed.
 *
 * A layer of its own so the list can be scrolled over it rather than carry it.
 * It follows the scroll instead of being scrolled: the list owns the gesture
 * and reserves the room, and the picture is offset to follow whatever the list
 * did with item zero. Read in a placement block, so a scroll moves it without
 * recomposing anything.
 *
 * The join used to be hidden by a live blur laid across it, re-run on every
 * frame of every scroll. A blurred copy of the sleeve does the same job here
 * drawn once: nothing about it changes as the page moves, so it is rasterised
 * on the first frame and only composited after that.
 */
@Composable
internal fun PageBackground(
    page: DetailPage,
    palette: ArtworkPalette,
    canvas: CanvasArtwork?,
    artHeight: Dp,
    listState: LazyListState,
    heroUrl: String? = null,
    overMesh: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    // Not under a canvas: a still blurred over the foot of a moving clip would
    // freeze the bottom of the video into the wrong picture.
    val softenFoot = !overMesh && canvas == null && !reduceDynamicBlur &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val heroMaxPx = with(LocalDensity.current) {
        maxOf(LocalConfiguration.current.screenWidthDp.dp.roundToPx(), artHeight.roundToPx())
            .coerceIn(HEADER_ART_PX, 1600)
    }
    val art = rememberHighResArtRequest(heroUrl ?: page.thumbnailUrl, maxPx = heroMaxPx)

    Box(modifier.clipToBounds()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(artHeight)
                .offset { IntOffset(0, listState.headerTop(artHeight.toPx()).roundToInt()) },
        ) {
            var canvasCover by remember(canvas) { mutableStateOf(0f) }
            AsyncImage(
                model = art,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .then(
                        if (overMesh) {
                            Modifier
                                .graphicsLayer {
                                    compositingStrategy = CompositingStrategy.Offscreen
                                    // Hand off to the motion clip so its bottom fade
                                    // reveals the mesh, not the still photo underneath.
                                    alpha = 1f - canvasCover
                                }
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        Brush.verticalGradient(
                                            0.00f to Color.Black,
                                            0.48f to Color.Black,
                                            0.74f to Color.Black.copy(alpha = 0.55f),
                                            0.90f to Color.Black.copy(alpha = 0.14f),
                                            1.00f to Color.Transparent,
                                        ),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                        } else {
                            Modifier
                                .graphicsLayer { alpha = 1f - canvasCover }
                                .background(palette.elevated)
                        },
                    ),
            )

            // Above the still art but below the scrim, so the scrim that
            // settles the header into the page still sits over it. Always
            // running: unlike the player's sleeve there is no transport here
            // to follow, and the page is only up while it's being read.
            canvas?.let { clip ->
                CanvasArtworkPlayer(
                    canvas = clip,
                    isPlaying = true,
                    bottomFade = if (overMesh) 0.52f else 0f,
                    onCoverChanged = { canvasCover = it },
                    modifier = Modifier.matchParentSize(),
                )
            }

            // The same sleeve, blurred and faded in over the lower half, so the
            // picture loses its detail before it loses its colour — a merge
            // rather than a fade to a flat tint. The same request as the sharp
            // copy, so it is a memory-cache hit and lands on the same frame.
            if (softenFoot) {
                AsyncImage(
                    model = art,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        // Offscreen so the mask cuts the blurred result rather
                        // than each draw beneath it.
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(SOFT_FOOT_MASK, blendMode = BlendMode.DstIn)
                        }
                        // Rectangle keeps the edges clamped to the picture's own
                        // colour rather than fading to transparent at the foot.
                        .blur(SOFT_FOOT_BLUR, BlurredEdgeTreatment.Rectangle),
                )
            }

            if (!overMesh) {
                // Ends on the page colour at full strength, so there is no edge
                // left where the artwork stops. Eased rather than run straight: a
                // gradient that changes slope at a stop shows a line at that stop,
                // however close the colours either side of it are.
                Box(
                    Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                0.45f to Color.Transparent,
                                0.65f to palette.wash.copy(alpha = 0.30f),
                                0.82f to palette.wash.copy(alpha = 0.72f),
                                0.94f to palette.wash.copy(alpha = 0.95f),
                                1.00f to palette.wash,
                            ),
                        ),
                )
            }
        }
    }
}

/**
 * Where the top of the artwork currently is.
 *
 * The list is the one being scrolled; the background only has to agree with it.
 * While the header is item zero and on screen, how far it has been scrolled off
 * the top is exactly the offset the picture behind it needs. Once it isn't,
 * there is nothing to agree with, and the picture parks two artwork-heights up
 * — far enough that no part of it comes back down.
 */
internal fun LazyListState.headerTop(artHeightPx: Float): Float =
    if (firstVisibleItemIndex == 0) -firstVisibleItemScrollOffset.toFloat() else -artHeightPx * 2f

/** Where the blurred copy starts to show and where it has fully taken over. */
internal val SOFT_FOOT_MASK = Brush.verticalGradient(
    0.55f to Color.Transparent,
    0.85f to Color.Black,
)

/**
 * Wide enough that no shapes survive where the blurred copy is at full
 * strength — a blur that leaves them reads as a blurred photograph, and a
 * blurred photograph next to a flat colour is still two surfaces.
 */
internal val SOFT_FOOT_BLUR = 48.dp


/**
 * Keeps [currentFailed] latched across Loading/Empty transitions so swapping from a
 * full-bleed AsyncImage to the fallback sleeve cannot bounce artFailed back to false
 * and trigger an infinite flicker loop when an album has no artwork.
 */
internal fun nextArtFailedState(
    currentFailed: Boolean,
    isError: Boolean,
    isSuccess: Boolean,
): Boolean = when {
    isError -> true
    isSuccess -> false
    else -> currentFailed
}

