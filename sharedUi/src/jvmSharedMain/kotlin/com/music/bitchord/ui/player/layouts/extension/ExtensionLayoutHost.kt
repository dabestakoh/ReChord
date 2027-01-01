package com.music.bitchord.ui.player.layouts.extension

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.ui.extension.ExtensionLayouts
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.controls.rememberPlayerOpenSettled
import com.music.bitchord.ui.player.layouts.common.BACKDROP_BASE
import com.music.bitchord.ui.player.layouts.common.LAYOUT_HANDLE_HEIGHT
import com.music.bitchord.ui.player.layouts.common.LandscapeSizes
import com.music.bitchord.ui.player.layouts.common.LandscapeSplit
import com.music.bitchord.ui.player.layouts.common.LandscapeStageVideo
import com.music.bitchord.ui.player.layouts.common.LandscapeStatus
import com.music.bitchord.ui.player.layouts.common.LayoutDockAnchor
import com.music.bitchord.ui.player.layouts.common.LayoutDockCover
import com.music.bitchord.ui.player.layouts.common.LayoutFrame
import com.music.bitchord.ui.player.layouts.common.LayoutInsets
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.common.LayoutTransport
import com.music.bitchord.ui.player.layouts.common.PANE_COVER_CORNER
import com.music.bitchord.ui.player.layouts.common.PortraitControls
import com.music.bitchord.ui.player.layouts.common.PortraitMeasures
import com.music.bitchord.ui.player.layouts.common.PortraitPanes
import com.music.bitchord.ui.player.layouts.common.PortraitSizes
import com.music.bitchord.ui.player.layouts.common.PortraitStageVideo
import com.music.bitchord.ui.player.layouts.common.StageFloorMemory
import com.music.bitchord.ui.player.layouts.common.StatusScrim
import com.music.bitchord.ui.player.layouts.common.floatingControlsShown
import com.music.bitchord.ui.player.layouts.common.floatsWithControls
import com.music.bitchord.ui.player.layouts.common.rememberControlsReveal
import com.music.bitchord.ui.player.layouts.common.rememberLayoutDockAnchor
import com.music.bitchord.ui.player.layouts.common.rememberLayoutInsets
import com.music.bitchord.ui.player.layouts.common.rememberLayoutTrackSwipe
import com.music.bitchord.ui.player.layouts.common.rememberLayoutTransport
import com.music.bitchord.ui.player.layouts.common.rememberNeighborCovers
import com.music.bitchord.ui.player.layouts.common.rememberStageFloor
import com.music.bitchord.ui.player.layouts.common.rememberStagePresence
import com.music.bitchord.ui.player.layouts.common.roundDockCover
import com.music.bitchord.ui.player.layouts.common.trackSwipeAndHold
import com.music.bitchord.ui.theme.stableStatusBarInsets
import com.rechord.extension.PlayerLayout

/** How many of its own widths the stage moves when the song changes. */
internal const val STAGE_STRIDE = 1f

/** How much of the stage's shorter side the cover flies to when the layout doesn't say where it is. */
private const val DEFAULT_COVER_SHARE = 0.6f

/** Room for the standard controls' seek bar, when they have one. */
private val SEEK_BAR_HEIGHT = 48.dp

// Kept while the app runs, so opening the player finds the stage already the right size.
private val floors = StageFloorMemory()

/** The layout of an extension, in the same frame as the built-in ones. */
@Composable
internal fun ExtensionLayout(args: LayoutPlayerArgs) {
    // Without one there is only the frame, for the moment before the built-in layout takes over.
    val entry by PlayerSettings.shownExtensionLayout.collectAsStateWithLifecycle()
    key(entry) {
        // First, so that it is noted before any of the extension's code is run.
        remember { ShowingMark(entry) }
        Framed(args, entry, entry?.layout)
    }
}

/** [entry]'s layout in the picker, as [picture] of its stage in ReChord's own surroundings. */
@Composable
internal fun ExtensionLayoutCard(args: LayoutPlayerArgs, entry: ExtensionLayouts.Entry, picture: ExtensionPicture) {
    key(entry) { Framed(args, entry, remember(picture) { PicturedLayout(picture) }, picture) }
}

@Composable
private fun Framed(
    args: LayoutPlayerArgs,
    entry: ExtensionLayouts.Entry?,
    layout: PlayerLayout?,
    picture: ExtensionPicture? = null,
) {
    val swipe = rememberLayoutTrackSwipe(
        args.song, args.previousSong, args.nextSong,
        animate = (args.onMainPane || args.landscape) && !args.reduceAnimation,
        lift = false,
    )
    val openSettled = rememberPlayerOpenSettled(args.dock)
    val covers = rememberNeighborCovers(args, openSettled)
    val anchor = rememberLayoutDockAnchor(args)
    val transport = rememberLayoutTransport(args, swipe)
    val player = rememberPlayerLayoutScope(args, entry, swipe, covers, anchor, transport, openSettled)
    val measures = remember { PortraitMeasures() }
    val insets = rememberLayoutInsets()
    LaunchedEffect(args.onMainPane) { player.reportCover() }

    LayoutFrame(
        args = args,
        anchor = anchor,
        cover = covers.model(0),
        insets = insets,
        backdrop = Modifier.background(BACKDROP_BASE),
        dockCover = {
            LayoutDockCover(anchor, covers.model(0), args.song.videoId) { dock ->
                roundDockCover(
                    dock,
                    corner = if (args.onMainPane) player.coverCorner else PANE_COVER_CORNER,
                    opacity = 1f - anchor.coverAlpha(),
                )
            }
        },
        behind = { layout?.Background(player) },
    ) {
        if (args.landscape) Landscape(args, layout, player, anchor, insets, picture)
        else Portrait(args, layout, player, anchor, transport, measures, picture)
    }
}

/** The stage over the whole player, going on behind the controls. */
@Composable
private fun BoxWithConstraintsScope.Portrait(
    args: LayoutPlayerArgs,
    layout: PlayerLayout?,
    player: PlayerLayoutAdapter,
    anchor: LayoutDockAnchor,
    transport: LayoutTransport,
    measures: PortraitMeasures,
    picture: ExtensionPicture?,
) {
    val sizes = remember(maxHeight) { PortraitSizes(maxHeight, if (player.seeksOnStage) 0.dp else SEEK_BAR_HEIGHT) }
    val reveal = rememberControlsReveal(args)
    // A card has no status bar, so its floors aren't the player's.
    val floor = rememberStageFloor(if (args.preview) remember { StageFloorMemory() } else floors, maxWidth, maxHeight)
    val front = args.onMainPane && !args.showingVideo
    val presence = rememberStagePresence(front, args.reduceAnimation)
    val density = LocalDensity.current
    val statusBar = if (args.preview) 0.dp else with(density) { stableStatusBarInsets().getTop(this).toDp() }
    val top = statusBar + LAYOUT_HANDLE_HEIGHT
    val bottom = floor.bottom?.let { maxHeight - with(density) { it.toDp() } } ?: (maxHeight / 2)
    val clearance = with(density) { 8.dp.toPx() }
    player.uprightSizes = sizes
    player.onTitlePlaced = { floor.reportTitle(it, clearance) }
    val padding = remember(top, bottom) { PaddingValues(top = top, bottom = bottom.coerceAtLeast(0.dp)) }

    Box(Modifier.fillMaxSize().onGloballyPositioned(floor::reportStage)) {
        if (presence.visible) {
            Box(
                Modifier.fillMaxSize()
                    .then(
                        if (front) Modifier.trackSwipeAndHold(
                            args, player.swipe, STAGE_STRIDE, floor.touchLimit,
                        )
                        else Modifier.clearAndSetSemantics {},
                    )
                    .then(presence.modifier(args.queuePreview)),
            ) {
                Stage(layout, player, anchor, padding, front, picture, settled = floor.bottom != null)
                StatusScrim(args.statusScrimAlpha)
            }
        }
        Column(Modifier.fillMaxSize()) {
            PortraitPanes(args, clip = false) {
                if (args.showingVideo) PortraitStageVideo(args, player.swipe, sizes, STAGE_STRIDE)
                else Spacer(Modifier.fillMaxSize())
            }
            PortraitControls(
                args, transport, sizes, measures, reveal,
                caption = args.song,
                stageBehind = front && args.queuePreview == null,
            ) {
                Box(
                    Modifier.fillMaxWidth()
                        .onGloballyPositioned { if (!player.showsColumn) floor.reportTitle(it, clearance) },
                ) {
                    layout?.Controls(player)
                }
            }
        }
        if (player.showsColumn && !sizes.compactColumn && args.canRotate && floatingControlsShown(args, reveal)) {
            Box(
                Modifier.align(AbsoluteAlignment.BottomRight).absolutePadding(right = 14.dp).floatsWithControls(
                    reveal, measures, above = with(density) { (measures.controls - measures.footer).toDp() },
                ),
            ) { transport.Rotate() }
        }
    }
}

/** The stage on one side, and the controls on the other. */
@Composable
private fun BoxWithConstraintsScope.Landscape(
    args: LayoutPlayerArgs,
    layout: PlayerLayout?,
    player: PlayerLayoutAdapter,
    anchor: LayoutDockAnchor,
    insets: LayoutInsets,
    picture: ExtensionPicture?,
) {
    player.uprightSizes = null
    val reach = stageReach(insets, args.preview)
    val density = LocalDensity.current
    val padding = remember(reach, density) { reach.padding(density) }
    val sizes = LandscapeSizes(maxWidth, maxHeight)
    LandscapeSplit(
        args, sizes,
        controlsTop = LAYOUT_HANDLE_HEIGHT,
        stage = {
            if (args.showingVideo) {
                LandscapeStageVideo(args, player.swipe, STAGE_STRIDE)
            } else {
                Box(Modifier.fillMaxSize().reachPast(reach).trackSwipeAndHold(args, player.swipe, STAGE_STRIDE)) {
                    Stage(layout, player, anchor, padding, front = args.onMainPane, picture)
                }
            }
        },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(sizes.spacing),
            ) {
                layout?.Controls(player)
                LandscapeStatus(args)
            }
        }
    }
}

@Composable
private fun Stage(
    layout: PlayerLayout?,
    player: PlayerLayoutAdapter,
    anchor: LayoutDockAnchor,
    padding: PaddingValues,
    /** The stage is the main thing on screen, so the cover flies to it. */
    front: Boolean,
    picture: ExtensionPicture?,
    /** [padding] is what it will stay. */
    settled: Boolean = true,
) {
    player.stagePadding = padding
    var size by remember { mutableStateOf(IntSize.Zero) }
    if (picture != null) {
        // Read here and not in the effect, which isn't run again for a size alone.
        val room = if (settled && size != IntSize.Zero) ExtensionPicture.Room(size, padding) else null
        SideEffect { picture.room = room }
    }
    DisposableEffect(player) { onDispose(player::forgetCover) }
    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { player.stageWidth = it.width; size = it }) {
        layout?.Stage(player)
        if (!front || player.namesCover || anchor.dock == null) return@Box
        // The player waits for a place for its cover before it opens, so a layout that names none is given one.
        var unnamed by remember { mutableStateOf(false) }
        LaunchedEffect(anchor) {
            withFrameNanos {}
            withFrameNanos {}
            unnamed = true
        }
        if (unnamed) DefaultCoverTarget(anchor, padding)
    }
}

/** An empty square in the middle of the stage. */
@Composable
private fun DefaultCoverTarget(anchor: LayoutDockAnchor, padding: PaddingValues) {
    BoxWithConstraints(
        Modifier.fillMaxSize().padding(padding),
        contentAlignment = Alignment.Center,
    ) {
        Spacer(
            Modifier.size(minOf(maxWidth, maxHeight) * DEFAULT_COVER_SHARE)
                .onGloballyPositioned(anchor::reportArtwork),
        )
    }
}

/** Tells the extension's side of the app that something it draws is on screen, from before it is drawn until it is gone. */
internal class ShowingMark(private val entry: ExtensionLayouts.Entry?) : RememberObserver {
    init {
        entry?.onShowing?.invoke(true)
    }

    override fun onRemembered() = Unit
    override fun onForgotten() = gone()
    override fun onAbandoned() = gone()

    private fun gone() {
        entry?.onShowing?.invoke(false)
    }
}
