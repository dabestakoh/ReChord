package com.music.bitchord.ui.player

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.ui.player.layouts.common.LayoutArtwork
import com.music.bitchord.ui.player.layouts.common.LayoutTrackSwipe
import com.music.bitchord.ui.player.layouts.common.rememberLayoutTrackSwipe
import com.music.bitchord.ui.player.layouts.common.swipeIdentity
import kotlin.math.abs
import kotlinx.coroutines.launch

@Stable
internal class DefaultCoverSwipeState(
    val swipe: LayoutTrackSwipe,
) {
    var previousSong: Song? by mutableStateOf(null)
    var nextSong: Song? by mutableStateOf(null)
    var previousArt: String? by mutableStateOf(null)
    var nextArt: String? by mutableStateOf(null)
    var previousRequest: coil3.request.ImageRequest? by mutableStateOf(null)
    var nextRequest: coil3.request.ImageRequest? by mutableStateOf(null)
    var artworkWidthPx: Float by mutableFloatStateOf(0f)
}

@Composable
internal fun rememberDefaultCoverSwipeState(
    song: Song,
    queue: List<Song>,
    queueIndex: Int,
    hasPrevious: Boolean,
    hasNext: Boolean,
    animate: Boolean,
    artPx: Int = ART_PX,
    prefetch: Boolean = true,
): DefaultCoverSwipeState {
    val context = coil3.compose.LocalPlatformContext.current
    val prev = queue.getOrNull(queueIndex - 1).takeIf { queueIndex > 0 && hasPrevious }
    val next = queue.getOrNull(queueIndex + 1).takeIf { queueIndex >= 0 && hasNext }
    val prevCoverUrl = rememberRemoteArtworkUrl(prev)?.artworkAt(artPx)
    val nextCoverUrl = rememberRemoteArtworkUrl(next)?.artworkAt(artPx)
    val prevReq = remember(context, prevCoverUrl, artPx) {
        prevCoverUrl?.let { playerCoverRequest(context, it, artPx).build() }
    }
    val nextReq = remember(context, nextCoverUrl, artPx) {
        nextCoverUrl?.let { playerCoverRequest(context, it, artPx).build() }
    }
    LaunchedEffect(context, prefetch, prev?.swipeIdentity, next?.swipeIdentity, prevCoverUrl, nextCoverUrl, artPx) {
        if (!prefetch) return@LaunchedEffect
        if (nextCoverUrl != null) launch { predecodePlayerCover(context, nextCoverUrl, artPx) }
        if (prevCoverUrl != null) launch { predecodePlayerCover(context, prevCoverUrl, artPx) }
    }
    val swipe = rememberLayoutTrackSwipe(
        song = song,
        previous = prev,
        next = next,
        animate = animate,
        lift = false,
    )
    return remember(swipe) { DefaultCoverSwipeState(swipe) }.apply {
        previousSong = prev
        nextSong = next
        previousArt = prevCoverUrl
        nextArt = nextCoverUrl
        previousRequest = prevReq
        nextRequest = nextReq
    }
}

@Composable
internal fun DefaultSwipeNeighborCovers(
    state: DefaultCoverSwipeState,
    offsetFraction: Float,
) {
    if (abs(offsetFraction) <= 0.001f) return
    state.previousSong?.let { prev ->
        key(prev.swipeIdentity) {
            LayoutArtwork(
                state.previousRequest ?: state.previousArt,
                Modifier.fillMaxSize().graphicsLayer {
                    translationX = (-1f + offsetFraction) * size.width
                },
            )
        }
    }
    state.nextSong?.let { next ->
        key(next.swipeIdentity) {
            LayoutArtwork(
                state.nextRequest ?: state.nextArt,
                Modifier.fillMaxSize().graphicsLayer {
                    translationX = (1f + offsetFraction) * size.width
                },
            )
        }
    }
}
