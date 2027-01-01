package com.music.bitchord.ui.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.ui.extension.ExtensionLayouts
import com.music.bitchord.ui.extension.inPlaceOf
import com.rechord.extension.PlayerGraphics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Something to pick in the layout picker: a built-in [layout], maybe with a [replacement], or one of an [extension]. */
class PlayerLayoutChoice internal constructor(
    val layout: NowPlayingLayout,
    internal val extension: ExtensionLayouts.Entry? = null,
    internal val replacement: ExtensionLayouts.Entry? = null,
) {
    /** Whether an extension's layout is shown in place of the built-in one, which then has little left to set. */
    val isReplaced: Boolean get() = replacement != null

    /** What the choice of an extension's layout is saved as, or null for a built-in one. */
    val extensionKey: String? get() = extension?.key

    /** The extension's layout on the card, if it has an appearance page: what the page is opened by. */
    val appearanceKey: String? get() = (extension ?: replacement)?.takeIf { it.hasAppearance }?.key

    @Composable
    internal fun label(): String = extension?.name ?: nowPlayingLayoutLabel(layout)
}

/** ReChord's layouts, then those of extensions by name. */
internal fun layoutChoices(
    extensions: Collection<ExtensionLayouts.Entry>,
    replacements: List<ExtensionLayouts.Entry> = emptyList(),
): List<PlayerLayoutChoice> =
    NowPlayingLayout.builtIn.map { PlayerLayoutChoice(it, replacement = replacements.inPlaceOf(it)) } +
        extensions.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, ExtensionLayouts.Entry::name).thenBy { it.key })
            .map { PlayerLayoutChoice(NowPlayingLayout.EXTENSION, it) }

@Composable
internal fun rememberLayoutChoices(): List<PlayerLayoutChoice> {
    val extensions by ExtensionLayouts.entries.collectAsStateWithLifecycle()
    val replacements by ExtensionLayouts.replacements.collectAsStateWithLifecycle()
    return remember(extensions, replacements) { layoutChoices(extensions.values, replacements) }
}

/** The pager can be a frame behind when an extension goes away while the picker is open. */
internal fun List<PlayerLayoutChoice>.at(page: Int): PlayerLayoutChoice = this[page.coerceIn(indices)]

/** The page of [layout], which for [NowPlayingLayout.EXTENSION] is that of [shown] or the one it is in place of. */
internal fun List<PlayerLayoutChoice>.pageOf(layout: NowPlayingLayout, shown: ExtensionLayouts.Entry?): Int {
    val target = if (layout == NowPlayingLayout.EXTENSION) shown?.replaces ?: layout else layout
    return indexOfFirst { it.layout == target && (target != NowPlayingLayout.EXTENSION || it.extensionKey == shown?.key) }
        .coerceAtLeast(0)
}

/** The name of the layout the player has, for a line under the setting. */
@Composable
fun shownLayoutLabel(shown: NowPlayingLayout): String {
    val entry by PlayerSettings.shownExtensionLayout.collectAsStateWithLifecycle()
    val extension = entry.takeIf { shown == NowPlayingLayout.EXTENSION } ?: return nowPlayingLayoutLabel(shown)
    // One in place of a built-in layout goes by its name, as in the picker.
    return extension.replaces?.let { nowPlayingLayoutLabel(it) } ?: extension.name
}

private class PreviewPicture(val image: ImageBitmap?)

/**
 * What tells the kept pictures of an extension's layout apart, beside the song and theme: the extension and its
 * version, and everything its own picture is made from.
 */
internal fun extensionPictureSignature(extension: ExtensionLayouts.Entry, pictureKey: String, graphics: PlayerGraphics): String =
    listOf(extension.key, extension.build, graphics.shadows, graphics.blur, graphics.detailedTextures, pictureKey).joinToString("|")

/** Where the last picture of a card is kept, to show until there is a new one. Each extension's layout has its own. */
internal fun previewSlot(layout: NowPlayingLayout, extension: ExtensionLayouts.Entry?, landscape: Boolean, artworkKey: String): String {
    val name = if (extension == null) layout.name else "${layout.name}_${extension.replaces?.name.orEmpty()}_${extension.key}"
    return "theme-v5_${name}_${if (landscape) "landscape" else "portrait"}_$artworkKey"
}

/** The drawable an extension has of its layout, or the song's cover and the layout's name. None of its code is run. */
@Composable
internal fun ExtensionLayoutPreview(
    extension: ExtensionLayouts.Entry,
    artwork: Any?,
    landscape: Boolean,
    modifier: Modifier,
) {
    val read by produceState<PreviewPicture?>(null, extension, landscape) {
        value = PreviewPicture(
            // An extension's file can hold anything, down to a picture too large for the memory there is.
            withContext(Dispatchers.IO) { runCatching { extension.preview(landscape, PREVIEW_PX) }.getOrNull() },
        )
    }
    val picture = read ?: return Box(modifier)
    Box(modifier) {
        if (picture.image != null) {
            Image(picture.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            AsyncImage(artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Text(
                extension.name,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
                    .padding(start = 12.dp, end = 12.dp, top = 32.dp, bottom = 16.dp),
            )
        }
    }
}

/** The longer side a preview is read at, about that of its card on a sharp screen. */
private const val PREVIEW_PX = 1_200
