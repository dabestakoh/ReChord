package com.music.bitchord.ui.screens

import com.music.bitchord.ui.components.uniqueKeys

import com.music.bitchord.sharedui.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.music.bitchord.ui.components.SearchField
import com.music.bitchord.ui.components.glass.ReChordTwoPaneLayout
import com.music.bitchord.ui.components.glass.rechordGlassStickyBar
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import com.music.bitchord.ui.components.ShelfRow
import com.music.bitchord.ui.components.rechordAnimateItem
import com.music.bitchord.ui.player.PlayerSettings
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.LibraryPage
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.UiState
import com.music.bitchord.data.model.ROW_ART_PX
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.data.settings.LibrarySort
import com.music.bitchord.data.settings.LibraryViewType
import com.music.bitchord.ui.AppUi
import com.music.bitchord.ui.components.glass.rechordGlassCard
import com.music.bitchord.ui.components.longPressMenuClickable
import com.music.bitchord.ui.components.thumbnailBorder
import com.music.bitchord.ui.effects.tactileCardPress
import com.music.bitchord.ui.graphics.rememberBrowseArtworkRequest
import com.music.bitchord.ui.icons.BitChordIcons
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.music.bitchord.ui.components.LIBRARY_GRID_SPACING
import com.music.bitchord.ui.components.MessageState
import com.music.bitchord.ui.components.PAGE_GUTTER
import com.music.bitchord.ui.components.PullToRefresh
import com.music.bitchord.ui.components.SHELF_CARD_WIDTH
import com.music.bitchord.ui.components.libraryGrid
import com.music.bitchord.ui.components.librarySkeleton

/**
 * The signed-in library: the saved collections, as shelves of cards.
 *
 * Deliberately only the collections. This page used to end with two runs of
 * track rows — "Liked Music" and "Songs" — which are two overlapping answers
 * to the same question and read as one list that couldn't make up its mind: a
 * track that stopped being liked didn't leave the page, it moved down it, into
 * a section most people had taken for more of the same. Liked Music is a
 * playlist, and it is reached the way every other playlist here is, by opening
 * its card.
 *
 * The liked list is still fetched — it is what the rest of the app reads a
 * track's rating off (see MainViewModel's `likeStatuses`); it just isn't a
 * second place to browse it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    signedIn: Boolean,
    state: UiState<LibraryPage>,
    listState: LazyListState,
    onShelfItemClick: (ShelfItem) -> Unit,
    onShelfItemLongPress: (ShelfItem) -> Unit,
    onNewPlaylist: () -> Unit,
    onImportSpotifyPlaylist: (() -> Unit)? = null,
    /**
     * A shelf's "Show all" — every shelf's row here stops at five cards (see
     * [LibraryGridShelf]), so this is the only way to reach whatever didn't
     * fit.
     */
    onShowAll: (HomeShelf) -> Unit,
    /**
     * The way in to Replay at the head of the page — the row of Replay cards,
     * their placeholders while the history is read, or nothing at all.
     */
    replay: @Composable () -> Unit,
    onSignIn: () -> Unit,
    onRetry: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    pullState: PullToRefreshState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues,
    /**
     * The device's folders — downloads, local files, the remote libraries this
     * build supports — drawn as a list under the Replay cards. Built by the
     * app, since which of those exist is the platform's business.
     */
    links: List<LibraryLink>,
    /**
     * The "On device" shelf under that list: the releases kept on this device
     * whole. Left off the page entirely while there are none.
     */
    deviceItems: List<ShelfItem>,
    /** Favorited Local Music artists pinned to the Library. Omitted when empty. */
    favoriteLocalArtists: List<ShelfItem> = emptyList(),
    /** The big "Library" heading; the desktop's pages carry none. */
    showTitle: Boolean = true,
    /** Purely Local mode hides online YouTube Music shelves and sign-in prompts. */
    localOnly: Boolean = false,
    /** Currently playing artwork URL for the scroll-fading [AmbientScreenAura] wash. */
    currentSongArtworkUrl: String? = null,
    /** Hoisted scroll state for the landscape two-pane start column so active-tab tap scrolls both panes. */
    startPaneScrollState: ScrollState = rememberScrollState(),
) {
    val pinnedPlaylists by AppUi.host.pinnedPlaylists.collectAsStateWithLifecycle()
    val libraryViewType by AppUi.host.libraryViewType.collectAsStateWithLifecycle()
    val onDevice = stringResource(Res.string.on_device)
    val localArtistsTitle = stringResource(Res.string.local_artists)
    val shelvesContent: LazyListScope.() -> Unit = {
        if (deviceItems.isNotEmpty()) {
            item(key = "shelf:$onDevice") {
                val onDeviceShelf = HomeShelf(title = onDevice, items = deviceItems)
                LibraryGridShelf(
                    shelf = onDeviceShelf,
                    onItemClick = onShelfItemClick,
                    onItemLongPress = onShelfItemLongPress,
                    onShowAll = { onShowAll(onDeviceShelf) },
                    viewType = libraryViewType,
                )
            }
        }
        if (favoriteLocalArtists.isNotEmpty()) {
            item(key = "shelf:local_artists") {
                val localArtistsShelf = HomeShelf(title = localArtistsTitle, items = favoriteLocalArtists)
                LibraryGridShelf(
                    shelf = localArtistsShelf,
                    onItemClick = onShelfItemClick,
                    onItemLongPress = onShelfItemLongPress,
                    onShowAll = { onShowAll(localArtistsShelf) },
                    viewType = libraryViewType,
                )
            }
        }
        if (!localOnly) {
            if (!signedIn) {
                item(key = "shelf:$PLAYLISTS") {
                    val emptyPlaylists = HomeShelf(PLAYLISTS, emptyList())
                    PlaylistShelf(
                        shelf = emptyPlaylists,
                        onItemClick = onShelfItemClick,
                        onItemLongPress = onShelfItemLongPress,
                        onNewPlaylist = onNewPlaylist,
                        onImportSpotifyPlaylist = onImportSpotifyPlaylist,
                        onShowAll = { onShowAll(emptyPlaylists) },
                        viewType = libraryViewType,
                    )
                }
                item {
                    MessageState(
                        message = stringResource(Res.string.library_sign_in_description),
                        actionLabel = stringResource(Res.string.sign_in),
                        onAction = onSignIn,
                    )
                }
            } else {
                when (state) {
                    is UiState.Loading -> librarySkeleton()
                    is UiState.Error -> item {
                        MessageState(state.message, actionLabel = stringResource(Res.string.retry), onAction = onRetry)
                    }
                    is UiState.Success -> {
                        val shelves = state.data.shelves
                        if (shelves.none { it.title == PLAYLISTS }) {
                            item(key = "shelf:$PLAYLISTS") {
                                val emptyPlaylists = HomeShelf(PLAYLISTS, emptyList())
                                PlaylistShelf(
                                    shelf = emptyPlaylists,
                                    onItemClick = onShelfItemClick,
                                    onItemLongPress = onShelfItemLongPress,
                                    onNewPlaylist = onNewPlaylist,
                                    onImportSpotifyPlaylist = onImportSpotifyPlaylist,
                                    onShowAll = { onShowAll(emptyPlaylists) },
                                    viewType = libraryViewType,
                                )
                            }
                        }
                        shelves.forEach { shelf ->
                            item(key = "shelf:${shelf.title}", contentType = if (shelf.title == PLAYLISTS) "library:playlists" else "library:shelf") {
                                if (shelf.title == PLAYLISTS) {
                                    val pinnedFirst = shelf.pinnedFirst(pinnedPlaylists)
                                    PlaylistShelf(
                                        shelf = pinnedFirst,
                                        onItemClick = onShelfItemClick,
                                        onItemLongPress = onShelfItemLongPress,
                                        onNewPlaylist = onNewPlaylist,
                                        onImportSpotifyPlaylist = onImportSpotifyPlaylist,
                                        onShowAll = { onShowAll(pinnedFirst) },
                                        pinnedPlaylists = pinnedPlaylists,
                                        viewType = libraryViewType,
                                    )
                                } else {
                                    LibraryGridShelf(
                                        shelf = shelf,
                                        onItemClick = onShelfItemClick,
                                        onItemLongPress = onShelfItemLongPress,
                                        onShowAll = { onShowAll(shelf) },
                                        viewType = libraryViewType,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    com.music.bitchord.ui.components.ProvideShimmerClock(active = !localOnly && signedIn && state is UiState.Loading) {
    PullToRefresh(
        refreshing = refreshing,
        onRefresh = onRefresh,
        state = pullState,
        modifier = modifier,
    ) {
        val headerItemCount = (if (showTitle) 1 else 0) + 1 + (if (links.isNotEmpty()) 1 else 0)
        var lastTwoPane by remember { mutableStateOf<Boolean?>(null) }
        var wasOnSingleHeader by remember { mutableStateOf(true) }
        var wasAtEndPaneTop by remember { mutableStateOf(true) }
        ReChordTwoPaneLayout(
            modifier = Modifier.fillMaxSize(),
            startFraction = 0.38f,
            minStartDp = 256.dp,
            maxStartDp = 340.dp,
            singlePane = {
                LaunchedEffect(Unit) {
                    if (lastTwoPane == true && wasAtEndPaneTop) {
                        listState.scrollToItem(0, 0)
                    }
                    lastTwoPane = false
                }
                LaunchedEffect(listState, headerItemCount) {
                    snapshotFlow { listState.firstVisibleItemIndex < headerItemCount }
                        .collect { wasOnSingleHeader = it }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = contentPadding,
                ) {
                    if (showTitle) {
                        item(key = "title") {
                            Text(
                                text = stringResource(Res.string.library),
                                style = MaterialTheme.typography.displayLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(horizontal = PAGE_GUTTER, vertical = 8.dp),
                            )
                        }
                    }
                    item(key = "replay") { replay() }
                    if (links.isNotEmpty()) {
                        item(key = "links") { LibraryLinkList(links = links, onClick = onShelfItemClick) }
                    }
                    shelvesContent()
                }
            },
            startPane = {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(startPaneScrollState)
                        .padding(contentPadding),
                ) {
                    if (showTitle) {
                        Text(
                            text = stringResource(Res.string.library),
                            style = MaterialTheme.typography.displayLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(horizontal = PAGE_GUTTER, vertical = 8.dp),
                        )
                    }
                    replay()
                    if (links.isNotEmpty()) {
                        LibraryLinkList(links = links, onClick = onShelfItemClick)
                    }
                }
            },
            endPane = {
                LaunchedEffect(Unit) {
                    if (lastTwoPane == false && wasOnSingleHeader) {
                        listState.scrollToItem(0, 0)
                    }
                    lastTwoPane = true
                }
                LaunchedEffect(listState) {
                    snapshotFlow { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 }
                        .collect { wasAtEndPaneTop = it }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = contentPadding,
                    content = shelvesContent,
                )
            },
        )
    }
    }
}

/** One of the Library's folder rows: the page [item] opens, behind [icon]. */
/** [logo], when set, is drawn in place of [icon] — a service's own mark. */
data class LibraryLink(val item: ShelfItem, val icon: ImageVector, val logo: DrawableResource? = null)

/**
 * The folders as a plain list — icon, name, chevron, hairlines between — the
 * way a music app's library has always opened, rather than as cards that all
 * look alike because none of them has artwork.
 */
@Composable
private fun LibraryLinkList(links: List<LibraryLink>, onClick: (ShelfItem) -> Unit) {
    Column(Modifier.padding(top = 4.dp, bottom = 22.dp)) {
        links.forEachIndexed { index, link ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .clickable { onClick(link.item) }
                    .padding(horizontal = PAGE_GUTTER),
            ) {
                if (link.logo != null) {
                    // A mark, not a glyph: white on dark, black on light, with
                    // its cut-outs left clear.
                    Icon(
                        painter = painterResource(link.logo),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(LINK_ICON_SIZE),
                    )
                } else {
                    Icon(
                        imageVector = link.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(LINK_ICON_SIZE),
                    )
                }
                Spacer(Modifier.width(LINK_ICON_GAP))
                Text(
                    text = link.item.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = BitChordIcons.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f),
                    modifier = Modifier.size(20.dp),
                )
            }
            if (index < links.lastIndex) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = PAGE_GUTTER + LINK_ICON_SIZE + LINK_ICON_GAP),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

private val LINK_ICON_SIZE = 24.dp
private val LINK_ICON_GAP = 16.dp

/**
 * The one shelf on this page that can be written to: it leads with the tile
 * that creates a playlist, and holding a card gets rename and delete on top of
 * the queue actions every other shelf's menu offers.
 */
@Composable
private fun PlaylistShelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    onNewPlaylist: () -> Unit,
    onImportSpotifyPlaylist: (() -> Unit)? = null,
    onShowAll: () -> Unit,
    pinnedPlaylists: List<String> = emptyList(),
    viewType: LibraryViewType = LibraryViewType.LIST,
) {
    val isList = viewType == LibraryViewType.LIST
    val creationCards: @Composable () -> Unit = {
        if (isList) {
            Column(Modifier.fillMaxWidth()) {
                NewShelfListRow(
                    icon = BitChordIcons.Plus,
                    label = stringResource(Res.string.new_playlist),
                    subtitle = stringResource(Res.string.saved_to_youtube_music),
                    onClick = onNewPlaylist,
                    showDivider = onImportSpotifyPlaylist != null,
                )
                if (onImportSpotifyPlaylist != null) {
                    NewShelfListRow(
                        icon = BitChordIcons.Download,
                        label = stringResource(Res.string.import_spotify),
                        subtitle = stringResource(Res.string.import_spotify_subtitle),
                        onClick = onImportSpotifyPlaylist,
                        logo = Res.drawable.spotify_logo,
                        showDivider = false,
                    )
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(LIBRARY_GRID_SPACING)) {
                NewShelfCard(
                    icon = BitChordIcons.Plus,
                    label = stringResource(Res.string.new_playlist),
                    subtitle = stringResource(Res.string.saved_to_youtube_music),
                    onClick = onNewPlaylist,
                )
                if (onImportSpotifyPlaylist != null) {
                    NewShelfCard(
                        icon = BitChordIcons.Download,
                        label = stringResource(Res.string.import_spotify),
                        subtitle = stringResource(Res.string.import_spotify_subtitle),
                        onClick = onImportSpotifyPlaylist,
                        logo = Res.drawable.spotify_logo,
                    )
                }
            }
        }
    }

    val hasPlaylists = shelf.items.isNotEmpty()

    LibraryGridShelf(
        shelf = shelf,
        onItemClick = onItemClick,
        onItemLongPress = onItemLongPress,
        onShowAll = onShowAll,
        pinnedPlaylists = pinnedPlaylists,
        leadingCard = if (!hasPlaylists) creationCards else null,
        trailingCard = if (hasPlaylists) creationCards else null,
        viewType = viewType,
    )
}

/** A Library shelf's preview row never swipes past this many cards. */
private const val LIBRARY_ROW_MAX_ITEMS = 5

/**
 * A Library shelf: in [LibraryViewType.GRID], a sideways-scrolling row of
 * [SHELF_CARD_WIDTH] cards stopped at [LIBRARY_ROW_MAX_ITEMS]; in
 * [LibraryViewType.LIST], compact vertical rows capped the same way. In both
 * modes, "Show all" opens the full shelf in [LibraryGridPage].
 */
@Composable
internal fun LibraryGridShelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    onShowAll: () -> Unit,
    leadingCard: (@Composable () -> Unit)? = null,
    trailingCard: (@Composable () -> Unit)? = null,
    pinnedPlaylists: List<String> = emptyList(),
    viewType: LibraryViewType = LibraryViewType.LIST,
) {
    val extraCount = (if (leadingCard != null) 1 else 0) + (if (trailingCard != null) 1 else 0)
    val visibleItems = remember(shelf.items, extraCount) {
        shelf.items.take((LIBRARY_ROW_MAX_ITEMS - extraCount).coerceAtLeast(0))
    }
    val cardKeys = remember(visibleItems) { shelfCardKeys(visibleItems) }
    val reduceAnimation by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
    val artistShelf = remember(shelf) { isArtistShelfCards(shelf) }
    Column(Modifier.padding(bottom = if (viewType == LibraryViewType.LIST) 18.dp else 26.dp)) {
        SectionHeader(
            title = shelf.title,
            subtitle = shelf.subtitle,
            onShowAll = onShowAll.takeIf { shelf.items.size + extraCount > LIBRARY_ROW_MAX_ITEMS },
        )
        if (viewType == LibraryViewType.LIST) {
            Column(Modifier.fillMaxWidth()) {
                leadingCard?.invoke()
                visibleItems.forEachIndexed { index, item ->
                    LibraryListRow(
                        item = item,
                        onClick = { onItemClick(item) },
                        onLongPress = { onItemLongPress(item) },
                        isArtist = artistShelf,
                        isPinned = item.browseId != null && item.browseId in pinnedPlaylists,
                        showDivider = index < visibleItems.lastIndex || trailingCard != null,
                    )
                }
                trailingCard?.invoke()
            }
        } else {
            ShelfRow(
                contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
                horizontalArrangement = Arrangement.spacedBy(LIBRARY_GRID_SPACING),
            ) {
                leadingCard?.let { card -> item(key = "leading") { card() } }
                items(visibleItems.size, key = { cardKeys[it] }, contentType = { "card" }) { index ->
                    val item = visibleItems[index]
                    ShelfCard(
                        item = item,
                        onClick = { onItemClick(item) },
                        onLongPress = { onItemLongPress(item) },
                        modifier = Modifier
                            .width(SHELF_CARD_WIDTH)
                            .then(rechordAnimateItem(reduceAnimation)),
                        isPinned = item.browseId != null && item.browseId in pinnedPlaylists,
                    )
                }
                trailingCard?.let { card -> item(key = "trailing") { card() } }
            }
        }
    }
}

private val LIBRARY_ROW_ART_SIZE = 52.dp
private val LIBRARY_ROW_ART_GAP = 14.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryListRow(
    item: ShelfItem,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    isArtist: Boolean,
    isPinned: Boolean = false,
    showDivider: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val isLocalArtistCard = item.browseId?.let {
        it.startsWith("local:group:artist:") || it.startsWith("local:group:album-artist:")
    } == true
    val circular = isArtist || isLocalArtistCard
    val artShape = if (circular) CircleShape else RoundedCornerShape(8.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val reduceAnimation by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
    val displaySubtitle = localizeCardSubtitle(item.subtitle)
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .tactileCardPress(interactionSource, reduceAnimation)
                .longPressMenuClickable(
                    onClick = onClick,
                    onLongClick = onLongPress,
                    interactionSource = interactionSource,
                )
                .padding(horizontal = PAGE_GUTTER, vertical = 6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(LIBRARY_ROW_ART_SIZE)
                    .clip(artShape)
                    .thumbnailBorder(artShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (circular && item.thumbnailUrl.isNullOrBlank()) {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(24.dp),
                    )
                } else {
                    AsyncImage(
                        model = rememberBrowseArtworkRequest(item.thumbnailUrl.artworkAt(ROW_ART_PX), ROW_ART_PX),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.width(LIBRARY_ROW_ART_GAP))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isPinned) {
                        Icon(
                            imageVector = BitChordIcons.Pin,
                            contentDescription = stringResource(Res.string.pinned),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (displaySubtitle.isNotBlank()) {
                    Text(
                        text = displaySubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = BitChordIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(18.dp),
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = PAGE_GUTTER + LIBRARY_ROW_ART_SIZE + LIBRARY_ROW_ART_GAP, end = PAGE_GUTTER),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
            )
        }
    }
}

@Composable
private fun NewShelfListRow(
    icon: ImageVector,
    label: String,
    subtitle: String,
    onClick: () -> Unit,
    logo: DrawableResource? = null,
    showDivider: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(onClick = onClick)
                .padding(horizontal = PAGE_GUTTER, vertical = 6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(LIBRARY_ROW_ART_SIZE)
                    .rechordGlassCard(RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (logo != null) {
                    Icon(
                        painter = painterResource(logo),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(24.dp),
                    )
                } else {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Spacer(Modifier.width(LIBRARY_ROW_ART_GAP))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = BitChordIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(18.dp),
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = PAGE_GUTTER + LIBRARY_ROW_ART_SIZE + LIBRARY_ROW_ART_GAP, end = PAGE_GUTTER),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
            )
        }
    }
}

/**
 * One key per card in a shelf row, unique however the cards repeat. A lazy row
 * throws on a key it has seen twice, and two cards can share a browse id (a
 * shelf that lists one twice) or, with none, a title. Prefixed so no card's
 * key can be the row's "leading" or "trailing" card's.
 */
internal fun shelfCardKeys(items: List<ShelfItem>): List<String> {
    val seen = HashMap<String, Int>()
    return items.map { item ->
        val base = "card:" + (item.browseId ?: item.videoId ?: item.title)
        val count = (seen[base] ?: 0) + 1
        seen[base] = count
        if (count == 1) base else "$base#$count"
    }
}

/**
 * Everything a Library shelf's "Show all" opens onto — the same cards, at the
 * same [libraryGrid] width, run down the screen instead of stopping at one row.
 */
@Composable
fun LibraryGridPage(
    shelf: HomeShelf,
    gridState: LazyGridState,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    onNewPlaylist: (() -> Unit)? = null,
    sortOverride: LibrarySort? = null,
    viewTypeOverride: LibraryViewType? = null,
    searching: Boolean = false,
    query: String = "",
    onQueryChange: (String) -> Unit = {},
    onCloseSearch: () -> Unit = {},
) {
    // Re-read live rather than trusting [shelf] to already be sorted: this page
    // is opened from a snapshot (see `AppRoute.LibraryShowAll`), and a
    // pin toggled from this page's own long-press menu must move the card
    // immediately rather than waiting for the row underneath to be revisited.
    val pinnedPlaylists by AppUi.host.pinnedPlaylists.collectAsStateWithLifecycle()
    val globalLibrarySort by AppUi.host.librarySort.collectAsStateWithLifecycle()
    val globalLibraryViewType by AppUi.host.libraryViewType.collectAsStateWithLifecycle()
    val librarySort = sortOverride ?: globalLibrarySort
    val activeViewType = viewTypeOverride ?: globalLibraryViewType
    val isList = activeViewType == LibraryViewType.LIST
    val artistShelf = remember(shelf) { isArtistShelfCards(shelf) }
    // Pinning wins over the default order, but an explicit sort is a stronger,
    // more deliberate signal than a pin and is left to reorder the whole grid,
    // pinned cards included.
    val sortedShelf = remember(shelf, pinnedPlaylists, librarySort) {
        shelf.pinnedFirst(pinnedPlaylists).sortedForLibrary(librarySort)
    }
    val displayedItems = remember(sortedShelf.items, searching, query) {
        if (searching && query.isNotBlank()) filterShelfItems(sortedShelf.items, query) else sortedShelf.items
    }
    val keys = remember(displayedItems) {
        uniqueKeys(displayedItems) { it.browseId ?: it.videoId ?: it.title }
    }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(searching) {
        if (searching) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }
    var lastResetQuery by remember { mutableStateOf(query) }
    var lastResetSort by remember { mutableStateOf(librarySort) }
    LaunchedEffect(query, librarySort) {
        if (query == lastResetQuery && librarySort == lastResetSort) return@LaunchedEffect
        lastResetQuery = query
        lastResetSort = librarySort
        if (gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0) {
            gridState.scrollToItem(0)
        }
    }
    val layoutDir = LocalLayoutDirection.current
    val topInset = contentPadding.calculateTopPadding()
    val effectivePadding = PaddingValues(
        start = contentPadding.calculateStartPadding(layoutDir),
        top = topInset + if (searching) 58.dp else 0.dp,
        end = contentPadding.calculateEndPadding(layoutDir),
        bottom = contentPadding.calculateBottomPadding(),
    )
    BoxWithConstraints(modifier.fillMaxSize()) {
        val reduceAnimation by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
        val grid = libraryGrid(maxWidth - PAGE_GUTTER * 2)
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (isList) 1 else grid.columns),
            state = gridState,
            contentPadding = effectivePadding,
            horizontalArrangement = Arrangement.spacedBy(if (isList) 0.dp else LIBRARY_GRID_SPACING),
            verticalArrangement = Arrangement.spacedBy(if (isList) 0.dp else 20.dp),
            modifier = if (isList) Modifier.fillMaxSize() else Modifier.padding(horizontal = PAGE_GUTTER),
        ) {
            if (onNewPlaylist != null && (!searching || query.isBlank())) {
                item(key = "leading") {
                    if (isList) {
                        NewShelfListRow(
                            icon = BitChordIcons.Plus,
                            label = stringResource(Res.string.new_playlist),
                            subtitle = stringResource(Res.string.saved_to_youtube_music),
                            onClick = onNewPlaylist,
                            showDivider = displayedItems.isNotEmpty(),
                            modifier = rechordAnimateItem(reduceAnimation),
                        )
                    } else {
                        NewShelfCard(
                            icon = BitChordIcons.Plus,
                            label = stringResource(Res.string.new_playlist),
                            subtitle = stringResource(Res.string.saved_to_youtube_music),
                            onClick = onNewPlaylist,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(rechordAnimateItem(reduceAnimation)),
                        )
                    }
                }
            }
            items(displayedItems.size, key = { keys[it] }, contentType = { if (isList) "row" else "card" }) { index ->
                val item = displayedItems[index]
                if (isList) {
                    LibraryListRow(
                        item = item,
                        onClick = { onItemClick(item) },
                        onLongPress = { onItemLongPress(item) },
                        isArtist = artistShelf,
                        isPinned = item.browseId != null && item.browseId in pinnedPlaylists,
                        showDivider = index < displayedItems.lastIndex,
                        modifier = rechordAnimateItem(reduceAnimation),
                    )
                } else {
                    ShelfCard(
                        item = item,
                        onClick = { onItemClick(item) },
                        onLongPress = { onItemLongPress(item) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(rechordAnimateItem(reduceAnimation)),
                        isPinned = item.browseId != null && item.browseId in pinnedPlaylists,
                    )
                }
            }
        }
        if (searching) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .rechordGlassStickyBar()
                    .padding(top = topInset, start = PAGE_GUTTER, end = PAGE_GUTTER, bottom = 8.dp),
            ) {
                SearchField(
                    query = query,
                    onQueryChange = onQueryChange,
                    onSubmit = { keyboard?.hide() },
                    focusRequester = focusRequester,
                    placeholder = stringResource(Res.string.search_library_hint),
                )
            }
        }
    }
}

/**
 * Moves whichever of this shelf's cards are in [pinned] to the front, in the
 * order they were pinned, leaving everything else in its existing order behind
 * them.
 *
 * A no-op on any shelf that isn't Playlists: [pinned] only ever holds playlist
 * browse ids, so an album or artist shelf never has a card that matches.
 */
private fun HomeShelf.pinnedFirst(pinned: List<String>): HomeShelf {
    if (pinned.isEmpty()) return this
    val byId = items.filter { it.browseId != null }.associateBy { it.browseId }
    val pinnedItems = pinned.mapNotNull { byId[it] }
    if (pinnedItems.isEmpty()) return this
    val pinnedSet = pinnedItems.toSet()
    return copy(items = pinnedItems + items.filter { it !in pinnedSet })
}

private val SHELF_YEAR_REGEX = Regex("""\b(19|20)\d{2}\b""")
private val SHELF_BULLET_SPLIT = Regex("""\s*[•·]\s*""")
private val SHELF_LEADING_COUNT_REGEX = Regex("""^(\d[\d,]*)\s*(\S.*)$""")
private val SHELF_ABBREV_METRIC_REGEX = Regex("""^\d+(?:[.,]\d+)?\s*[kmbKMB]\b.*""")
private val SHELF_NON_ARTIST_TOKENS = setOf(
    "album", "ep", "single", "playlist", "podcast", "podcasts", "song", "songs",
    "video", "videos", "live", "audio", "explicit", "compilation", "audiobook",
    "episode", "episodes", "artist", "artists", "show", "series",
)
private val SHELF_METRIC_TAIL_WORDS = setOf(
    "subscriber", "subscribers", "view", "views", "play", "plays",
    "listener", "listeners", "monthly", "follower", "followers",
)
private val SHELF_TRACK_COUNT_WORDS = setOf(
    "song", "songs", "track", "tracks", "episode", "episodes", "video", "videos",
    "chanson", "chansons", "titre", "titres", "canción", "canciones", "pista", "pistas",
    "titel", "lieder", "lied", "brano", "brani", "música", "músicas", "faixa", "faixas",
    "песня", "песни", "песен", "трек", "трека", "треков", "曲", "곡", "首", "首歌曲",
    "lagu", "เพลง", "şarkı", "utwór", "utwory", "utworów", "bài", "שיר", "שירים", "गाने",
)

private fun isMetricOrCountSegment(segment: String): Boolean {
    if (SHELF_ABBREV_METRIC_REGEX.matches(segment)) return true
    val match = SHELF_LEADING_COUNT_REGEX.matchEntire(segment) ?: return false
    val tail = match.groupValues[2].trim().lowercase()
    val firstWord = tail.substringBefore(' ')
    return firstWord in SHELF_TRACK_COUNT_WORDS || firstWord in SHELF_METRIC_TAIL_WORDS
}

fun shelfItemReleaseYear(subtitle: String): Int? {
    if (subtitle.isBlank()) return null
    val segments = subtitle.split(SHELF_BULLET_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
    for (segment in segments.asReversed()) {
        if (SHELF_YEAR_REGEX.matches(segment)) {
            return segment.toIntOrNull()
        }
    }
    return null
}

fun shelfItemArtist(subtitle: String): String? {
    if (subtitle.isBlank()) return null
    val segments = subtitle.split(SHELF_BULLET_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
    for (segment in segments) {
        val lower = segment.lowercase()
        if (lower in SHELF_NON_ARTIST_TOKENS) continue
        if (SHELF_YEAR_REGEX.matches(segment)) continue
        if (isMetricOrCountSegment(segment)) continue
        if (segment.all { it.isDigit() || it == ',' || it == '.' }) continue
        return segment
    }
    return null
}

fun shelfItemTrackCount(subtitle: String): Int? {
    if (subtitle.isBlank()) return null
    val segments = subtitle.split(SHELF_BULLET_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
    for (segment in segments) {
        if (SHELF_ABBREV_METRIC_REGEX.matches(segment)) continue
        val match = SHELF_LEADING_COUNT_REGEX.matchEntire(segment) ?: continue
        val firstWord = match.groupValues[2].trim().lowercase().substringBefore(' ')
        if (firstWord !in SHELF_TRACK_COUNT_WORDS) continue
        val count = match.groupValues[1].replace(",", "").toIntOrNull() ?: continue
        if (count > 0) return count
    }
    return null
}

fun isArtistShelfCards(shelf: HomeShelf): Boolean {
    val t = shelf.title.trim().lowercase()
    if (t == "artists" || t == "subscriptions") return true
    val browsable = shelf.items.mapNotNull { it.browseId }
    return browsable.isNotEmpty() && browsable.all { it.startsWith("UC") || it.startsWith("MPLA") }
}

fun filterShelfItems(items: List<ShelfItem>, query: String): List<ShelfItem> {
    val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return items
    return items.filter { item ->
        val haystackTitle = item.title.lowercase()
        val haystackSubtitle = item.subtitle.lowercase()
        tokens.all { token -> token in haystackTitle || token in haystackSubtitle }
    }
}

fun HomeShelf.sortedForLibrary(sort: LibrarySort): HomeShelf = when (sort) {
    LibrarySort.DEFAULT -> this
    LibrarySort.TITLE_ASC -> copy(items = items.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }))
    LibrarySort.TITLE_DESC -> copy(
        items = items.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.title }),
    )
    LibrarySort.ARTIST_ASC -> copy(
        items = items.sortedWith(
            compareBy<ShelfItem> { shelfItemArtist(it.subtitle) == null }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { shelfItemArtist(it.subtitle).orEmpty() }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
        ),
    )
    LibrarySort.ARTIST_DESC -> copy(
        items = items.sortedWith(
            compareBy<ShelfItem> { shelfItemArtist(it.subtitle) == null }
                .thenByDescending(String.CASE_INSENSITIVE_ORDER) { shelfItemArtist(it.subtitle).orEmpty() }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
        ),
    )
    LibrarySort.YEAR_DESC -> copy(
        items = items.withIndex().sortedWith(
            compareBy<IndexedValue<ShelfItem>> { shelfItemReleaseYear(it.value.subtitle) == null }
                .thenByDescending { shelfItemReleaseYear(it.value.subtitle) ?: Int.MIN_VALUE }
                .thenBy { it.index },
        ).map { it.value },
    )
    LibrarySort.YEAR_ASC -> copy(
        items = items.withIndex().sortedWith(
            compareBy<IndexedValue<ShelfItem>> { shelfItemReleaseYear(it.value.subtitle) == null }
                .thenBy { shelfItemReleaseYear(it.value.subtitle) ?: Int.MAX_VALUE }
                .thenBy { it.index },
        ).map { it.value },
    )
    LibrarySort.TRACK_COUNT_DESC -> copy(
        items = items.sortedWith(
            compareBy<ShelfItem> { shelfItemTrackCount(it.subtitle) == null }
                .thenByDescending { shelfItemTrackCount(it.subtitle) ?: Int.MIN_VALUE }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
        ),
    )
    LibrarySort.TRACK_COUNT_ASC -> copy(
        items = items.sortedWith(
            compareBy<ShelfItem> { shelfItemTrackCount(it.subtitle) == null }
                .thenBy { shelfItemTrackCount(it.subtitle) ?: Int.MAX_VALUE }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
        ),
    )
}

/** The library feed whose cards are the account's own — see [PlaylistShelf]. */
private const val PLAYLISTS = YtMusicRepository.PLAYLISTS_SHELF
