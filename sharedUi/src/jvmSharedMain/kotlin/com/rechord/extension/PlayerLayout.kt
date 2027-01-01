package com.rechord.extension

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import com.music.bitchord.data.model.Song

/**
 * A whole Now Playing layout, picked next to ReChord's own. Since API 2.
 *
 * It draws the [Stage], where the artwork goes, and may replace the [Background] and [Controls]. ReChord keeps
 * the rest: opening and closing, the lyrics and queue, swiping to another song, video, volume and the buttons
 * at the bottom.
 *
 * Everything but [pictureKey] and the functions is read once, as the layout is added.
 */
interface PlayerLayout {
    /** Lowercase letters, digits, `-` and `_`, up to 40. Keep it: it is what the user's choice is saved as. */
    val id: String

    /** What the user picks it by, already in their language. */
    val name: String

    /**
     * A drawable of the extension's own showing the layout, for the picker. With 0 it shows the song's cover. Shown
     * when there is no [picture].
     */
    val preview: Int get() = 0

    /** The same for a player on its side, or 0 to use [preview] there too. */
    val previewLandscape: Int get() = 0

    /**
     * What [picture] depends on besides what it is given, such as the layout's own settings, or null to have the
     * picker show [preview]. Read as Compose state: when it changes, the picker asks for a new picture. Pictures are
     * kept by it, so the same key has to mean the same look.
     */
    val pictureKey: String? get() = null

    /** Whether the layout has an [Appearance] page. */
    val hasAppearance: Boolean get() = false

    /** Whether the [Stage] can be used to seek. If not, the standard controls have a seek bar. */
    val seeksOnStage: Boolean get() = false

    /**
     * Whether the standard controls have the buttons in a column beside the title, as Vinyl and Tape deck do, and
     * not in a row under it. Only upright. The column stands over the right side of the [Stage].
     */
    val buttonsInColumn: Boolean get() = false

    /**
     * What is played, drawn large. Upright it fills the whole player and goes on behind the controls; on its
     * side it has a half of its own, to the edges of the screen. [PlayerLayoutScope.stagePadding] is what to keep
     * clear of.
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

    /**
     * The [Stage] as a picture, for the layout's card in the picker, with nothing drawn where the background is to
     * show. ReChord adds its own background and controls. It is called on the main thread and may take its time
     * elsewhere; it is cancelled when the picture is no longer wanted. Null, or an exception, shows [preview].
     */
    suspend fun picture(of: LayoutPicture): ImageBitmap? = null

    /** A page of settings for how the layout looks, opened from the layout's options. It scrolls by itself. */
    @Composable
    fun Appearance(scope: AppearanceScope) {
    }
}

/** What [PlayerLayout.picture] is to show. Since API 2. */
interface LayoutPicture {
    /** The song's cover, or null where there is none. */
    val cover: ImageBitmap?
    val accent: Color

    /** The size of the stage in pixels, and so of the picture. */
    val width: Int
    val height: Int

    /** The parts of the stage under the drag handle and the controls. */
    val stagePadding: PaddingValues
    val density: Density
    val landscape: Boolean

    /** How far through the song to show it, from 0 to 1. */
    val progress: Float
    val graphics: PlayerGraphics
}

/** ReChord's side of a [PlayerLayout.Appearance] page. The properties are Compose state. Since API 2. */
interface AppearanceScope {
    /** The cover of the song that is playing, or null while it is being read and where there is none. */
    val cover: ImageBitmap?
    val accent: Color
    val graphics: PlayerGraphics
    val reduceAnimation: Boolean

    /** What to keep clear of: the edges of the screen, and ReChord's bars at the bottom. Scroll under those. */
    val contentPadding: PaddingValues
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

    /**
     * The parts of the stage under the status bar, the drag handle and the controls. On its side, those under the
     * camera cutout and the navigation bar.
     */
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

    /**
     * Like the other one, for a cover that is more than a rounded square on the stage. [look] runs on every frame of
     * the flight, after ReChord has set its rounded shape, clip and opacity, and can turn, scale, shade, reshape or
     * fade the flying cover. `open` is the same as [openFraction].
     */
    fun Modifier.coverTarget(corner: Dp, look: GraphicsLayerScope.(open: Float) -> Unit): Modifier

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
