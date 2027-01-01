package com.music.bitchord.ui.player.layouts.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import com.music.bitchord.data.canvas.CanvasArtwork
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.ui.player.ART_PX
import com.music.bitchord.ui.player.controls.PlayerDock

/**
 * Everything a Now Playing layout is given: the song, its state, what the buttons do, and the shared
 * panes to place. A layout reads only what it needs. Compared by value, so an unchanged player is not
 * composed again.
 */
@Immutable
internal data class LayoutPlayerArgs(
    val song: Song,
    val previousSong: Song?,
    val nextSong: Song?,
    val durationMs: Long,
    val artwork: Any?,
    val artworkUrl: String? = artwork as? String,
    /** The width, in pixels, covers are decoded at. */
    val artPx: Int = ART_PX,
    /** The background chosen for this layout. */
    val theme: PlayerTheme = PlayerTheme.DEFAULT,
    /** The song's animated cover, for a layout that plays one. */
    val movingCover: CanvasArtwork? = null,
    val isPlaying: Boolean,
    /** Play is pressed, even if nothing is heard yet (buffering). */
    val playRequested: Boolean = isPlaying,
    val isLoading: Boolean,
    val liked: Boolean,
    val canLike: Boolean = true,
    val previousEnabled: Boolean,
    val nextEnabled: Boolean,
    val controlsLocked: Boolean = false,
    val onBlockedControl: () -> Unit = {},
    val onFavorite: () -> Unit,
    val onPrevious: () -> Unit,
    val onSwipePrevious: () -> Unit = onPrevious,
    val onPlayPause: () -> Unit,
    val onNext: () -> Unit,
    val onMenu: () -> Unit,
    /** Rotates the player, when the device can. */
    val onToggleRotate: (() -> Unit)? = null,

    val canSeek: Boolean,
    /** Absolute seek in ms, used for relative seek (hold Prev/Next, double-tap artwork). */
    val onSeek: ((Long) -> Unit)? = null,
    /** How far through the song to show, from 0 to 1. Read while drawing. */
    val shown: () -> Float,
    val onScrub: (Float) -> Unit,
    val onScrubFinished: () -> Unit,
    val onScrubCanceled: () -> Unit,

    val reduceAnimation: Boolean,
    /** The accent of the current song's cover. */
    val coverAccent: Color,
    /** The same accent, or unspecified while the cover is still being read. */
    val coverPalette: Color = coverAccent,
    val statusScrimAlpha: Float,

    val pane: PlayerPane,
    val lyricsPane: @Composable (Boolean) -> Unit,
    val queuePane: @Composable (Boolean) -> Unit,
    /** How far the queue has been dragged into view, while it is being dragged. */
    val queuePreview: (() -> Float)? = null,
    val onDismissPane: () -> Unit = {},
    val panelGestures: Modifier = Modifier,

    /** The lyrics preview on the main pane. */
    val lyrics: @Composable () -> Unit,
    val volume: (@Composable () -> Unit)?,
    val quality: @Composable () -> Unit,
    val bestPart: @Composable () -> Unit = {},
    val actions: @Composable (compactToFit: Boolean) -> Unit,
    val playbackOrigin: String? = null,
    val onOpenPlaybackOrigin: () -> Unit = {},
    val onOpenAlbum: (String) -> Unit = {},
    val onOpenArtist: (String?, String) -> Unit = { _, _ -> },

    val video: (@Composable () -> Unit)? = null,
    val videoAspect: Float = 16f / 9f,
    val videoSquare: Boolean = false,

    val landscape: Boolean = false,
    /** A small still picture of the layout, for the layout picker. */
    val preview: Boolean = false,
    val onOpenPicker: (() -> Unit)?,
    /** The mini player's side of the cover's flight between the two. */
    val dock: PlayerDock? = null,
    val controlsVisible: Boolean = true,
    val controlsReveal: Animatable<Float, AnimationVector1D>? = null,
    /** Reports the band the artwork takes up, where a downward drag closes the player. */
    val onArtworkBand: (Rect) -> Unit = {},
    val modifier: Modifier = Modifier,
) {
    val onMainPane: Boolean get() = pane == PlayerPane.Main
    val showingVideo: Boolean get() = video != null
    val canRotate: Boolean get() = !preview && onToggleRotate != null

    /** What dragging the artwork does: nothing unless seeking is allowed and the artwork is [active]. */
    fun scrubWhen(active: Boolean): ((Float) -> Unit)? = onScrub.takeIf { canSeek && active }

    /** The songs around this one by position: -1 before, 0 current, 1 after. */
    fun tracks(): List<Pair<Int, Song>> =
        listOfNotNull(previousSong?.let { -1 to it }, 0 to song, nextSong?.let { 1 to it })
}
