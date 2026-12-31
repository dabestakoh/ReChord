package com.rechord.extension

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Dp
import com.music.bitchord.data.model.Song

/**
 * A whole Now Playing layout, picked next to ReChord's own. Since API 2.
 *
 * It draws the [Stage], where the artwork goes, and may replace the [Background] and [Controls]. ReChord keeps
 * the rest: opening and closing, the lyrics and queue, swiping to another song, video, volume and the buttons
 * at the bottom.
 *
 * Everything but the composables is read once, as the layout is added.
 */
interface PlayerLayout {
    /** Lowercase letters, digits, `-` and `_`, up to 40. Keep it: it is what the user's choice is saved as. */
    val id: String

    /** What the user picks it by, already in their language. */
    val name: String

    /** A drawable of the extension's own showing the layout, for the picker. With 0 it shows the song's cover. */
    val preview: Int get() = 0

    /** The same for a player on its side, or 0 to use [preview] there too. */
    val previewLandscape: Int get() = 0

    /** Whether the [Stage] can be used to seek. If not, the standard controls have a seek bar. */
    val seeksOnStage: Boolean get() = false

    /**
     * Whether the standard controls have the buttons in a column beside the title, as Vinyl and Tape deck do, and
     * not in a row under it. Only upright. The column stands over the right side of the [Stage].
     */
    val buttonsInColumn: Boolean get() = false

    /**
     * What is played, drawn large. Upright it fills the whole player and goes on behind the controls; on its
     * side it has a half of its own. [PlayerLayoutScope.stagePadding] is what to keep clear of.
     */
    @Composable
    fun Stage(player: PlayerLayoutScope)

    /** Behind everything, over the full screen. */
    @Composable
    fun Background(player: PlayerLayoutScope) {
        player.StandardBackground()
    }

    /** The title, the buttons and whatever goes with them. */
    @Composable
    fun Controls(player: PlayerLayoutScope) {
        player.StandardControls()
    }
}

/** ReChord's own Now Playing layouts, for [PlayerLayout]s shown in place of one. Since API 2. */
enum class BuiltInLayout { DEFAULT, VINYL, POSTER, TAPE_DECK, SPEAKER }

/**
 * The player as a [PlayerLayout] sees it. ReChord makes this; an extension only reads it.
 *
 * The properties are Compose state: read in a composable, they compose it again when they change. The functions
 * that return a number change on every frame, so read those while drawing or in a layer.
 */
interface PlayerLayoutScope {
    val song: Song
    val previousSong: Song?
    val nextSong: Song?

    /** The songs' covers, or null while one is being read and where there is none. */
    val cover: ImageBitmap?
    val previousCover: ImageBitmap?
    val nextCover: ImageBitmap?

    /** The colour ReChord takes from the cover for text and buttons. */
    val accent: Color
    val durationMs: Long

    /** Sound is coming out. */
    val isPlaying: Boolean

    /** Play is pressed, even if nothing is heard yet. */
    val playRequested: Boolean
    val isLoading: Boolean
    val canSeek: Boolean
    val hasPrevious: Boolean
    val hasNext: Boolean

    /** The player is on its side, with the stage beside the controls. */
    val landscape: Boolean

    /** The stage is in view. Stop moving things while it isn't. */
    val active: Boolean

    /** The user asked for less movement: keep still what doesn't have to move. */
    val reduceAnimation: Boolean
    val graphics: PlayerGraphics

    /** The parts of the stage under the status bar, the drag handle and the controls. */
    val stagePadding: PaddingValues

    /** How far through the song it is, or the user has dragged to, from 0 to 1. */
    fun progress(): Float

    /** From 0, down at the mini player, to 1, fully open. */
    fun openFraction(): Float

    /** How far the song has been swiped to the side, in pixels. Its neighbours are a stage's width away. */
    fun swipeOffset(): Float

    /** The opacity to draw the cover with. ReChord draws it while it flies to or from the mini player. */
    fun coverAlpha(): Float

    fun playPause()
    fun next()
    fun previous()

    /** Shows the song at [to], from 0 to 1, while the user is dragging. End with [finishScrub] or [cancelScrub]. */
    fun scrub(to: Float)
    fun finishScrub()
    fun cancelScrub()

    /** Marks where the cover is, for it to fly there from the mini player as the player opens. */
    fun Modifier.coverTarget(corner: Dp): Modifier

    /** The title and artist, and where the song is played from. */
    @Composable
    fun Title(modifier: Modifier)

    /** Previous, play, next, like and more. */
    @Composable
    fun Buttons(modifier: Modifier)

    @Composable
    fun SeekBar(modifier: Modifier)

    /** The line being sung. It takes no room when there is none or the user has turned it off. */
    @Composable
    fun LyricsLine(modifier: Modifier)

    @Composable
    fun StandardControls()

    @Composable
    fun StandardBackground()
}

/** What the user's graphics quality allows. */
interface PlayerGraphics {
    val shadows: Boolean
    val blur: Boolean
    val detailedTextures: Boolean

    /** The most pictures a second to draw something that moves all the time, or 0 for as many as the screen shows. */
    val maxFps: Int
}
