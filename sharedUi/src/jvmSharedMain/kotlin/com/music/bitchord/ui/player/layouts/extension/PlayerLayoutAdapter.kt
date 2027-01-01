package com.music.bitchord.ui.player.layouts.extension

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.SuccessResult
import com.music.bitchord.data.settings.GraphicsEffects
import com.music.bitchord.ui.effects.LocalGraphicsEffects
import com.music.bitchord.ui.extension.ExtensionLayouts
import com.music.bitchord.ui.graphics.toImageBitmap
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.automix.artworkPixelsRequest
import com.music.bitchord.ui.player.controls.LocalPlayerAccent
import com.music.bitchord.ui.player.controls.PlayerScrubber
import com.music.bitchord.ui.player.controls.rememberAutoMixTransitionActive
import com.music.bitchord.ui.player.layouts.common.LayoutCredits
import com.music.bitchord.ui.player.layouts.common.LayoutDockAnchor
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.common.LayoutThemeBackdrop
import com.music.bitchord.ui.player.layouts.common.LayoutTrackSwipe
import com.music.bitchord.ui.player.layouts.common.LayoutTransport
import com.music.bitchord.ui.player.layouts.common.NeighborCovers
import com.music.bitchord.ui.player.layouts.common.PlaybackOrigin
import com.music.bitchord.ui.player.layouts.common.PortraitSizes
import com.music.bitchord.ui.player.layouts.common.coverToneBackdrop
import com.music.bitchord.ui.player.layouts.common.rememberSliding
import com.music.bitchord.ui.player.layouts.common.swipeIdentity
import com.music.bitchord.ui.player.layouts.common.titleOpacity
import com.rechord.extension.PlayerGraphics
import com.rechord.extension.PlayerLayoutScope
import kotlinx.coroutines.delay

/** What ReChord's own layouts are given, as the unchanging [PlayerLayoutScope] an extension is. */
@Stable
internal class PlayerLayoutAdapter(
    args: LayoutPlayerArgs,
    val swipe: LayoutTrackSwipe,
    private val anchor: LayoutDockAnchor,
    val seeksOnStage: Boolean,
    private val buttonsInColumn: Boolean,
    val flyingCover: FlyingCover,
) : PlayerLayoutScope {
    /** Set as the player is composed, before the extension's parts of it are. */
    var args by mutableStateOf(args)
    var transport by mutableStateOf<LayoutTransport?>(null)
    var neighbors by mutableStateOf<NeighborCovers?>(null)
    var inView by mutableStateOf(true)
    var stageWidth by mutableStateOf(0)
    /** The upright player's sizes, or null on its side. */
    var uprightSizes by mutableStateOf<PortraitSizes?>(null)

    /** Whether the standard controls are shown with their buttons in a column, and say where the title is themselves. */
    var showsColumn by mutableStateOf(false)
        private set
    var onTitlePlaced: (LayoutCoordinates) -> Unit = {}

    // A state for each, so that a change to one doesn't compose what only reads another.
    override var song by mutableStateOf(args.song)
    override var previousSong by mutableStateOf(args.previousSong)
    override var nextSong by mutableStateOf(args.nextSong)
    override var cover by mutableStateOf<ImageBitmap?>(null)
    override var previousCover by mutableStateOf<ImageBitmap?>(null)
    override var nextCover by mutableStateOf<ImageBitmap?>(null)
    override var accent by mutableStateOf(Color.White)
    override var durationMs by mutableStateOf(args.durationMs)
    override var isPlaying by mutableStateOf(args.isPlaying)
    override var playRequested by mutableStateOf(args.playRequested)
    override var isLoading by mutableStateOf(args.isLoading)
    override var canSeek by mutableStateOf(args.canSeek)
    override var hasPrevious by mutableStateOf(args.previousEnabled)
    override var hasNext by mutableStateOf(args.nextEnabled)
    override var landscape by mutableStateOf(args.landscape)
    override var active by mutableStateOf(false)
    override var reduceAnimation by mutableStateOf(args.reduceAnimation)
    override var graphics by mutableStateOf<PlayerGraphics>(Graphics(GraphicsEffects()))
    override var stagePadding by mutableStateOf(PaddingValues(0.dp))

    fun update(args: LayoutPlayerArgs) {
        this.args = args
        song = args.song
        previousSong = args.previousSong
        nextSong = args.nextSong
        durationMs = args.durationMs
        isPlaying = args.isPlaying
        playRequested = args.playRequested
        isLoading = args.isLoading
        canSeek = args.canSeek
        hasPrevious = args.previousEnabled
        hasNext = args.nextEnabled
        landscape = args.landscape
        // On its side the stage stays in view beside the lyrics and queue.
        active = inView && (args.onMainPane || args.landscape) && !args.showingVideo
        reduceAnimation = args.reduceAnimation
    }

    override fun progress(): Float = args.shown()
    override fun openFraction(): Float = args.dock?.openFraction() ?: 1f
    override fun swipeOffset(): Float = swipe.artworkOffset(args.song) * STAGE_STRIDE * stageWidth
    override fun coverAlpha(): Float = if (args.onMainPane) anchor.coverAlpha() else 1f

    override fun playPause() = args.onPlayPause()

    override fun next() {
        if (hasNext) args.onNext() else blocked()
    }

    override fun previous() {
        if (hasPrevious) args.onPrevious() else blocked()
    }

    private fun blocked() {
        if (args.controlsLocked) args.onBlockedControl()
    }

    override fun scrub(to: Float) {
        if (canSeek && !to.isNaN()) args.onScrub(to.coerceIn(0f, 1f))
    }

    override fun finishScrub() {
        if (canSeek) args.onScrubFinished() else blocked()
    }

    override fun cancelScrub() = args.onScrubCanceled()

    /** Whether the layout says where its cover is. */
    var namesCover by mutableStateOf(false)
        private set
    private var coverAt: LayoutCoordinates? = null

    override fun Modifier.coverTarget(corner: Dp): Modifier = target(corner, null)

    override fun Modifier.coverTarget(corner: Dp, look: GraphicsLayerScope.(open: Float) -> Unit): Modifier =
        target(corner, look)

    private fun Modifier.target(corner: Dp, look: (GraphicsLayerScope.(Float) -> Unit)?) = onGloballyPositioned {
        flyingCover.set(corner, look)
        coverAt = it
        namesCover = true
        reportCover()
    }

    /** Also for a return from the lyrics or queue, which have a place of their own for it: a stage beside them hasn't moved. */
    fun reportCover() {
        if (args.onMainPane) coverAt?.let(anchor::reportArtwork)
    }

    /** The stage is gone, and the next one may be for the other orientation and name no cover. */
    fun forgetCover() {
        namesCover = false
        coverAt = null
        flyingCover.forgetLook()
    }

    @Composable
    override fun Title(modifier: Modifier) {
        val args = args
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                Modifier.fillMaxWidth()
                    .graphicsLayer { alpha = if (args.onMainPane) swipe.titleOpacity(args.song) else 1f },
            ) { LayoutCredits(args.song, args.onOpenAlbum, args.onOpenArtist) }
            if (args.onMainPane) PlaybackOrigin(args)
        }
    }

    @Composable
    override fun Buttons(modifier: Modifier) {
        transport?.FittedRow(modifier)
    }

    @Composable
    override fun SeekBar(modifier: Modifier) {
        val aligning by PlayerSettings.versionAlignmentInProgress.collectAsStateWithLifecycle()
        val transition by PlayerSettings.smartTransitionWindow.collectAsStateWithLifecycle()
        Box(modifier) {
            PlayerScrubber(
                shown = ::progress,
                durationMs = durationMs,
                loading = aligning,
                mixing = rememberAutoMixTransitionActive(),
                transitionWindow = transition?.takeIf { it.end > it.start }?.let { it.start..it.end },
                onScrub = ::scrub,
                onScrubFinished = ::finishScrub,
            )
        }
    }

    @Composable
    override fun LyricsLine(modifier: Modifier) {
        val args = args
        Box(modifier.clipToBounds().graphicsLayer { alpha = swipe.titleOpacity(args.song) }) {
            if (args.onMainPane) key(args.song.swipeIdentity) { args.lyrics() }
        }
    }

    @Composable
    override fun StandardControls() {
        val sizes = uprightSizes
        if (buttonsInColumn && sizes != null) return ColumnControls(sizes)
        val sideways = landscape
        Column(
            Modifier.fillMaxWidth().then(if (sideways) Modifier else Modifier.padding(horizontal = 20.dp)),
            verticalArrangement = Arrangement.spacedBy(if (sideways) 2.dp else 6.dp),
        ) {
            Title(Modifier.fillMaxWidth())
            LyricsLine(Modifier.fillMaxWidth())
            if (!seeksOnStage) SeekBar(Modifier.fillMaxWidth())
            Buttons(Modifier.fillMaxWidth())
        }
    }

    /** As in the built-in layouts: the title at the bottom left, and the buttons beside it. Never mirrored, like them. */
    @Composable
    private fun ColumnControls(sizes: PortraitSizes) {
        // Known before anything is placed, or the stage would first end above the whole column.
        if (!showsColumn) showsColumn = true
        DisposableEffect(Unit) { onDispose { showsColumn = false } }
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().height(sizes.transportHeight).absolutePadding(left = 20.dp, right = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Absolute.spacedBy(10.dp),
            ) {
                Column(
                    Modifier.weight(1f).align(Alignment.Bottom).padding(bottom = 10.dp)
                        .onGloballyPositioned { onTitlePlaced(it) },
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Title(Modifier.fillMaxWidth())
                    // Always this high, so the title never moves.
                    Box(Modifier.fillMaxWidth().height(32.dp), contentAlignment = Alignment.CenterStart) {
                        LyricsLine(Modifier.fillMaxWidth())
                    }
                }
                if (sizes.compactColumn) transport?.CompactStacks() else transport?.Stack()
            }
            if (!seeksOnStage) SeekBar(Modifier.fillMaxWidth().padding(horizontal = 20.dp))
        }
    }

    @Composable
    override fun StandardBackground() {
        val covers = neighbors ?: return
        val sliding by swipe.rememberSliding(song)
        LayoutThemeBackdrop(args, swipe, covers, showsNeighbors = sliding) {
            Box(Modifier.fillMaxSize().then(coverToneBackdrop(args, swipe, covers)))
        }
    }

    data class Graphics(private val effects: GraphicsEffects) : PlayerGraphics {
        override val shadows get() = effects.shadows
        override val blur get() = effects.blur
        override val detailedTextures get() = effects.detailedTextures
        override val maxFps get() = effects.motionFrameRate.maxFps
    }
}

@Composable
internal fun rememberPlayerLayoutScope(
    args: LayoutPlayerArgs,
    entry: ExtensionLayouts.Entry?,
    swipe: LayoutTrackSwipe,
    covers: NeighborCovers,
    anchor: LayoutDockAnchor,
    transport: LayoutTransport,
    openSettled: Boolean,
): PlayerLayoutAdapter {
    val player = remember(swipe, anchor) {
        PlayerLayoutAdapter(args, swipe, anchor, entry?.seeksOnStage == true, entry?.buttonsInColumn == true, FlyingCover { entry?.onFault?.invoke(it) })
    }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    player.inView = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    player.transport = transport
    player.neighbors = covers
    player.accent = LocalPlayerAccent.current
    player.graphics = PlayerLayoutAdapter.Graphics(LocalGraphicsEffects.current)
    val pictures = rememberPictures(
        // A card in the picker shows a picture, made with a cover of its own.
        wanted = if (args.preview) emptyList() else listOfNotNull(
            args.artworkUrl,
            covers.nextUrl.takeIf { openSettled },
            covers.previousUrl.takeIf { openSettled },
        ),
        artPx = args.artPx,
    )
    player.cover = args.artworkUrl?.let(pictures::get)
    player.previousCover = covers.previousUrl?.let(pictures::get)
    player.nextCover = covers.nextUrl?.let(pictures::get)
    player.update(args)
    return player
}

/** The pictures at [wanted], the first one first. Those read stay while they are wanted, so a skip has its cover ready. */
@Composable
private fun rememberPictures(wanted: List<String>, artPx: Int): Map<String, ImageBitmap> {
    val context = LocalPlatformContext.current
    val read = remember(artPx) { mutableStateMapOf<String, ImageBitmap>() }
    LaunchedEffect(context, wanted, read) {
        read.keys.retainAll(wanted.toSet())
        for (url in wanted) {
            if (url !in read) loadPicture(context, url, artPx)?.let { read[url] = it }
        }
    }
    return read
}

internal suspend fun loadPicture(context: PlatformContext, url: String, artPx: Int): ImageBitmap? {
    // In plain memory rather than the graphics chip's, for an extension that reads its pixels.
    val request = artworkPixelsRequest(context, url, artPx, artPx)
    repeat(PICTURE_ATTEMPTS) { attempt ->
        if (attempt > 0) delay(PICTURE_RETRY_MS)
        val result = SingletonImageLoader.get(context).execute(request)
        if (result is SuccessResult) return result.image.toImageBitmap()
    }
    return null
}

private const val PICTURE_ATTEMPTS = 3
private const val PICTURE_RETRY_MS = 1_500L
