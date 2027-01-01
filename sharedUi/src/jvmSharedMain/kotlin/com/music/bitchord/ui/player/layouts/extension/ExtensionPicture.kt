package com.music.bitchord.ui.player.layouts.extension

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import coil3.compose.LocalPlatformContext
import com.music.bitchord.ui.effects.LocalGraphicsEffects
import com.music.bitchord.ui.extension.ExtensionLayouts
import com.music.bitchord.ui.player.ART_PX
import com.rechord.extension.LayoutPicture
import com.rechord.extension.PlayerGraphics
import com.rechord.extension.PlayerLayout
import com.rechord.extension.PlayerLayoutScope
import kotlinx.coroutines.delay

/** An extension's picture of its stage, and the room the picker's card has for it. */
@Stable
internal class ExtensionPicture {
    /** The stage as laid out, or null until it has its final size. */
    var room by mutableStateOf<Room?>(null)
    var image by mutableStateOf<ImageBitmap?>(null)
        private set

    /** The picture is of everything it was asked for, so it can be kept. */
    var complete by mutableStateOf(false)
        private set

    /** The extension had no picture to give. */
    var missing by mutableStateOf(false)
        private set

    data class Room(val size: IntSize, val padding: PaddingValues)

    fun asking() {
        complete = false
    }

    fun given(picture: ImageBitmap?, whole: Boolean) {
        image = picture
        missing = picture == null
        complete = picture != null && whole
    }
}

/** Asks for [picture] once all it depends on is known, and again when any of it changes. */
@Composable
internal fun ExtensionPictureRequest(
    picture: ExtensionPicture,
    entry: ExtensionLayouts.Entry,
    /** The song's cover, or null if it has none. */
    artwork: String?,
    /** The cover can't be had now, as when offline. */
    artworkUnavailable: Boolean,
    accent: Color,
    landscape: Boolean,
    progress: Float,
    /** The cover and its colour are known, or known not to come. */
    ready: Boolean,
) {
    val context = LocalPlatformContext.current
    val density = LocalDensity.current
    val graphics = PlayerLayoutAdapter.Graphics(LocalGraphicsEffects.current)
    val room = picture.room
    LaunchedEffect(picture, entry, artwork, artworkUnavailable, accent, graphics, density, room, ready) {
        picture.asking()
        if (room == null || !ready) return@LaunchedEffect
        // The card may still be settling, and a picture can take long to make.
        delay(SETTLE_MS)
        val cover = artwork?.takeIf { !artworkUnavailable }?.let { loadPicture(context, it, ART_PX) }
        val made = entry.picture(
            Request(cover, accent, room.size, room.padding, density, landscape, progress, graphics),
        )
        picture.given(made, whole = artwork == null || cover != null)
    }
}

/** A layout with [picture] for a stage and ReChord's own background and controls, so that none of the extension's are drawn. */
internal class PicturedLayout(private val picture: ExtensionPicture) : PlayerLayout {
    override val id = ""
    override val name = ""

    @Composable
    override fun Stage(player: PlayerLayoutScope) {
        picture.image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
    }
}

private class Request(
    override val cover: ImageBitmap?,
    override val accent: Color,
    size: IntSize,
    override val stagePadding: PaddingValues,
    override val density: Density,
    override val landscape: Boolean,
    override val progress: Float,
    override val graphics: PlayerGraphics,
) : LayoutPicture {
    override val width = size.width
    override val height = size.height
}

private const val SETTLE_MS = 120L
