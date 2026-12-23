package com.music.bitchord.ui.player.layouts.common

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import coil3.request.crossfade
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.ui.player.PreloadedCoverKeys
import com.music.bitchord.ui.player.playerCoverRequest
import com.music.bitchord.ui.player.rememberRemoteArtworkUrl
import com.music.bitchord.ui.theme.rememberArtworkPlayerAnalysis

private val NO_COVER_TONE = Color(0xFF3E4147)

private fun Color.orNullIfPlain(): Color? = takeUnless { it == Color.Unspecified || it == Color.White }

/** The covers of the current, previous and next songs, and the colours read from them. */
internal class NeighborCovers(
    private val currentModel: Any?,
    private val previousModel: Any?,
    private val nextModel: Any?,
    val previousUrl: String?,
    val nextUrl: String?,
    val previousColor: Color,
    val nextColor: Color,
    private val previousUnreadable: Boolean,
    private val nextUnreadable: Boolean,
    /** The colour the background is heading for with the current song. */
    val tone: Color,
) {
    /** The cover of the song at [slot]: -1 before, 0 current, 1 after. */
    fun model(slot: Int): Any? = when (slot) {
        -1 -> previousModel
        1 -> nextModel
        else -> currentModel
    }

    /** The colour of the song at [slot], [current] being this song's. */
    fun color(slot: Int, current: Color): Color = when (slot) {
        -1 -> previousColor
        1 -> nextColor
        else -> current
    }

    /** The background for the previous song: [current] until its cover has been read. */
    fun previousTone(current: Color): Color =
        if (previousColor == Color.Unspecified && !previousUnreadable) current else previousColor

    /** The background for the next song: [current] until its cover has been read. */
    fun nextTone(current: Color): Color =
        if (nextColor == Color.Unspecified && !nextUnreadable) current else nextColor
}

/** Loads the neighbours' covers for [args]; their colours only once the player has finished opening ([openSettled]). */
@Composable
internal fun rememberNeighborCovers(args: LayoutPlayerArgs, openSettled: Boolean): NeighborCovers {
    val context = coil3.compose.LocalPlatformContext.current
    val artPx = args.artPx
    val previousUrl = rememberRemoteArtworkUrl(args.previousSong)
    val nextUrl = rememberRemoteArtworkUrl(args.nextSong)
    val previousAnalysis = rememberArtworkPlayerAnalysis(previousUrl.takeIf { openSettled }, artPx)
    val nextAnalysis = rememberArtworkPlayerAnalysis(nextUrl.takeIf { openSettled }, artPx)
    fun coverModel(rawUrl: String?, fallback: Any? = null): Any? {
        val sized = rawUrl?.artworkAt(artPx) ?: return fallback
        val preloaded = PreloadedCoverKeys.getIfCached(context, sized, artPx)
        return playerCoverRequest(context, sized, artPx)
            .apply { if (preloaded != null) placeholderMemoryCacheKey(preloaded) }
            .crossfade(false)
            .build()
    }
    val currentModel = remember(context, args.artworkUrl, args.artwork, artPx) {
        coverModel(args.artworkUrl, args.artwork)
    }
    val previousModel = remember(context, previousUrl, artPx) { coverModel(previousUrl) }
    val nextModel = remember(context, nextUrl, artPx) { coverModel(nextUrl) }
    val previousColor = previousAnalysis.accent ?: Color.Unspecified
    val nextColor = nextAnalysis.accent ?: Color.Unspecified
    return NeighborCovers(
        currentModel = currentModel,
        previousModel = previousModel,
        nextModel = nextModel,
        previousUrl = previousUrl,
        nextUrl = nextUrl,
        previousColor = previousColor,
        nextColor = nextColor,
        previousUnreadable = previousAnalysis.unavailable,
        nextUnreadable = nextAnalysis.unavailable,
        tone = rememberCurrentTone(args, previousColor, nextColor),
    )
}

/**
 * The current song's colour. Neighbours' colours are remembered by song, so a skip goes straight to the
 * incoming song's own colour instead of back to the outgoing one's while its cover is being read.
 */
@Composable
private fun rememberCurrentTone(args: LayoutPlayerArgs, previousColor: Color, nextColor: Color): Color {
    val songId = args.song.swipeIdentity
    val known = remember { LinkedHashMap<String, Color>(8) }
    var lastSongId by remember { mutableStateOf<String?>(null) }
    var lastAccent by remember { mutableStateOf<Color?>(null) }
    val resolved = args.coverAccent.orNullIfPlain()
    val justChanged = lastSongId != null && lastSongId != songId
    val stillPreviousAccent = justChanged && resolved == lastAccent
    SideEffect {
        args.previousSong?.let { song -> previousColor.orNullIfPlain()?.let { known[song.swipeIdentity] = it } }
        args.nextSong?.let { song -> nextColor.orNullIfPlain()?.let { known[song.swipeIdentity] = it } }
        if (known.size > 8) {
            known.iterator().let { if (it.hasNext()) { it.next(); it.remove() } }
        }
        if (!stillPreviousAccent && resolved != null) {
            lastSongId = songId
            lastAccent = resolved
        }
    }
    return if (stillPreviousAccent) known[songId] ?: resolved ?: NO_COVER_TONE
    else resolved ?: known[songId] ?: NO_COVER_TONE
}
