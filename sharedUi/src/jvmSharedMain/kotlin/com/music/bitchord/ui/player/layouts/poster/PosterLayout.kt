/*
 * Vinyl (black) and Poster skin concepts inspired by Mochy Music by @realidkroo
 * (https://github.com/realidkroo/Mochy-Music, GPL-3.0).
 * Licensed under the GNU General Public License v3.0 (see LICENSE and NOTICE).
 */
package com.music.bitchord.ui.player.layouts.poster

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.ui.player.ArtworkMeshBackdrop
import com.music.bitchord.ui.player.PlayerDock
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.isArtworkMeshLoading
import com.music.bitchord.ui.player.layouts.common.BACKDROP_BASE
import com.music.bitchord.ui.player.layouts.common.LayoutDockAnchor
import com.music.bitchord.ui.player.layouts.common.LayoutDockCover
import com.music.bitchord.ui.player.layouts.common.LayoutFrame
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.common.LayoutTrackSwipe
import com.music.bitchord.ui.player.layouts.common.NeighborCovers
import com.music.bitchord.ui.player.layouts.common.PANE_COVER_CORNER
import com.music.bitchord.ui.player.layouts.common.PortraitMeasures
import com.music.bitchord.ui.player.layouts.common.backdropTint
import com.music.bitchord.ui.player.layouts.common.drawSlidingBackdrop
import com.music.bitchord.ui.player.layouts.common.rememberBackdropTone
import com.music.bitchord.ui.player.layouts.common.rememberLayoutDockAnchor
import com.music.bitchord.ui.player.layouts.common.rememberLayoutInsets
import com.music.bitchord.ui.player.layouts.common.rememberLayoutTrackSwipe
import com.music.bitchord.ui.player.layouts.common.rememberLayoutTransport
import com.music.bitchord.ui.player.layouts.common.rememberNeighborCovers
import com.music.bitchord.ui.player.layouts.common.rememberSliding
import com.music.bitchord.ui.player.layouts.common.roundDockCover
import com.music.bitchord.ui.player.layouts.common.swipeIdentity
import com.music.bitchord.ui.player.rememberArtworkMesh
import com.music.bitchord.ui.player.rememberPlayerOpenSettled
import com.music.bitchord.ui.rememberIsForeground
import kotlin.math.abs

/** How many of its own widths the cover travels when the song changes. */
internal const val POSTER_STRIDE = 1f

/** How strongly the cover's blurred colours show in the background. */
private const val MESH_OPACITY = 0.36f

/** Where the title sits on screen, for the lyrics to land on as they shrink into it. */
internal val LocalPosterTitleTarget = compositionLocalOf<(() -> LayoutCoordinates?)?> { null }

/** The song's cover full-bleed, cut along a curved rim that is also the seek bar. */
@Composable
internal fun PosterLayout(args: LayoutPlayerArgs) {
    val swipe = rememberLayoutTrackSwipe(
        args.song, args.previousSong, args.nextSong,
        animate = args.onMainPane && !args.reduceAnimation,
        lift = false,
    )
    val openSettled = rememberPlayerOpenSettled(args.dock)
    val covers = rememberNeighborCovers(args, openSettled)
    val anchor = rememberLayoutDockAnchor(args)
    val poster = rememberPosterState(args, swipe, covers, anchor, openSettled)
    val transport = rememberLayoutTransport(args, swipe)
    val insets = rememberLayoutInsets()
    val measures = remember { PortraitMeasures() }
    val titleTarget = remember { mutableStateOf<LayoutCoordinates?>(null) }

    LayoutFrame(
        args = args,
        anchor = anchor,
        cover = covers.model(0),
        backdrop = posterBackdrop(args, swipe, covers),
        dockCover = { PosterDockCover(args, poster) },
        insets = insets,
        behind = { PosterMesh(args, poster) },
    ) {
        CompositionLocalProvider(LocalPosterTitleTarget provides { titleTarget.value }) {
            if (args.landscape) PosterLandscape(args, poster, transport, insets) { titleTarget.value = it }
            else PosterPortrait(args, poster, transport, measures) { titleTarget.value = it }
        }
    }
}

/** What the cover, its curved rim and the flying cover need to know about one another. */
@Stable
internal class PosterState(
    val swipe: LayoutTrackSwipe,
    val covers: NeighborCovers,
    val anchor: LayoutDockAnchor,
    val rim: PosterRimShape,
    val visualizer: PosterVisualizerLevels,
    val visualizerOn: Boolean,
    private val sliding: State<Boolean>,
) {
    /** Whether a neighbouring cover is in view. */
    val showsNeighbors: Boolean get() = sliding.value
}

/** The measurements of the rim the cover rests with, for the flying cover to match. */
@Stable
internal class PosterRimShape {
    var curveHeight by mutableStateOf<Dp?>(null)
    var seekFooter by mutableStateOf(POSTER_SEEK_FOOTER)

    /** How far the landscape cover runs past the safe area, to the edge of the screen. */
    var leftBleed by mutableIntStateOf(0)
}

@Composable
private fun rememberPosterState(
    args: LayoutPlayerArgs,
    swipe: LayoutTrackSwipe,
    covers: NeighborCovers,
    anchor: LayoutDockAnchor,
    openSettled: Boolean,
): PosterState {
    val wanted by PlayerSettings.posterVisualizer.collectAsStateWithLifecycle()
    val visualizerOn = wanted && rememberIsForeground() && openSettled && !args.preview &&
        args.onMainPane && !args.showingVideo
    return PosterState(
        swipe = swipe,
        covers = covers,
        anchor = anchor,
        rim = remember { PosterRimShape() },
        visualizer = rememberPosterVisualizer(visualizerOn, args.isPlaying, args.reduceAnimation),
        visualizerOn = visualizerOn,
        sliding = swipe.rememberSliding(args.song),
    )
}

/** The cover's colour from corner to corner; a swipe blends in the next cover's. */
@Composable
private fun posterBackdrop(args: LayoutPlayerArgs, swipe: LayoutTrackSwipe, covers: NeighborCovers): Modifier {
    val tone = rememberBackdropTone(covers.tone, args, swipe)
    return Modifier.drawWithCache {
        fun shade(color: Color): Brush {
            val tint = backdropTint(color)
            return Brush.linearGradient(
                0f to lerp(BACKDROP_BASE, tint, 0.26f),
                0.37f to lerp(BACKDROP_BASE, tint, 0.49f),
                1f to lerp(BACKDROP_BASE, tint, 0.12f),
            )
        }
        val shown = if (swipe.isSwipeCommittedPending(args.song.swipeIdentity)) covers.tone else tone.value
        val current = shade(shown)
        val previous = shade(covers.previousTone(shown))
        val next = shade(covers.nextTone(shown))
        onDrawBehind { drawSlidingBackdrop(current, previous, next, swipe.artworkOffset(args.song)) }
    }
}

/** The covers' own colours, blurred, over the backdrop. */
@Composable
private fun PosterMesh(args: LayoutPlayerArgs, poster: PosterState) {
    val swipe = poster.swipe
    val song = args.song
    // Always composed and never keyed, so one song's colours fade straight into the next one's.
    val current = rememberArtworkMesh(args.artworkUrl, artPx = args.artPx)
    var hadMesh by remember { mutableStateOf(false) }
    if (current != null) hadMesh = true
    ArtworkMeshBackdrop(
        current,
        Modifier.graphicsLayer {
            alpha = if (hadMesh) MESH_OPACITY * (1f - abs(swipe.artworkOffset(song))).coerceIn(0f, 1f) else 0f
        },
        fallback = Color.Transparent,
        hasArtwork = isArtworkMeshLoading(args.artworkUrl),
        snapImmediate = swipe.isSwipeCommittedPending(song.swipeIdentity),
    )
    if (!poster.showsNeighbors) return
    for ((slot, track) in args.tracks()) {
        if (slot == 0) continue
        key(track.swipeIdentity) {
            val url = if (slot < 0) poster.covers.previousUrl else poster.covers.nextUrl
            val mesh = rememberArtworkMesh(url, artPx = args.artPx)
            if (mesh != null) {
                ArtworkMeshBackdrop(
                    mesh,
                    Modifier.graphicsLayer {
                        alpha = MESH_OPACITY * (1f - abs(slot + swipe.artworkOffset(song))).coerceIn(0f, 1f)
                    },
                )
            }
        }
    }
}

/** The covers in view: the song's own, and a neighbour's while a swipe brings it in. */
@Composable
internal fun PosterCovers(args: LayoutPlayerArgs, poster: PosterState, front: Boolean) {
    val song = args.song
    val tracks = remember(song, args.previousSong, args.nextSong) { args.tracks() }
    for ((slot, track) in tracks) {
        val current = slot == 0
        if (!current && !poster.showsNeighbors) continue
        key(track.swipeIdentity) {
            PosterCoverLayer(
                art = poster.covers.model(slot),
                trackId = if (current) song.videoId else null,
                canvas = args.movingCover,
                isPlaying = args.isPlaying,
                showCanvas = current && front && !args.preview && !args.showingVideo && !args.reduceAnimation,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    translationX = (slot + poster.swipe.artworkOffset(song)) * size.width
                    if (current && front) alpha = poster.anchor.coverAlpha()
                },
            )
        }
    }
}

/** The cover flying between the mini player and the poster, its rim curving as it grows. */
@Composable
private fun PosterDockCover(args: LayoutPlayerArgs, poster: PosterState) {
    val toPoster = args.onMainPane
    val rim = poster.rim
    LayoutDockCover(
        poster.anchor, poster.covers.model(0), args.song.videoId,
        leftBleed = { if (toPoster && args.landscape) rim.leftBleed.toFloat() else 0f },
        mask = if (toPoster) Modifier.rimMask(poster.anchor.dock, rim, args.landscape) else Modifier,
    ) { dock ->
        roundDockCover(
            dock,
            corner = if (toPoster) 0.dp else PANE_COVER_CORNER,
            opacity = 1f - poster.anchor.coverAlpha(),
        )
    }
}

private fun Modifier.rimMask(dock: PlayerDock?, rim: PosterRimShape, landscape: Boolean): Modifier = drawWithCache {
    val mask = Path()
    val gutter = 42.dp.toPx()
    val footer = rim.seekFooter.toPx()
    val curveHeight = rim.curveHeight?.toPx()
    val leftBleed = rim.leftBleed.toFloat()
    onDrawWithContent {
        val curved = ((dock?.openFraction() ?: 1f) / 0.85f).coerceIn(0f, 1f)
        mask.rewind()
        if (landscape) mask.addPosterSidewaysMask(size, gutter * curved, leftBleed * curved)
        else mask.addPosterMask(size, footer * curved, curved, curveHeight)
        clipPath(mask) { this@onDrawWithContent.drawContent() }
    }
}
