package com.rechord.extension

import android.app.Activity
import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.media3.common.Player
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.CoroutineScope
import java.io.File

/**
 * An extension's way in: a public class with an empty constructor, named in its
 * manifest. `docs/EXTENSIONS.md` has the whole of it.
 */
interface RechordExtension {
    /**
     * Called on the main thread before ReChord's first screen, or as the
     * extension is turned on. Everything it adds through [host] is taken away
     * by itself when the extension is turned off.
     */
    fun onLoad(host: ExtensionHost)

    /** For whatever was changed other than through the host. Called on the main thread. */
    fun onUnload() {}
}

/**
 * What ReChord hands an extension.
 *
 * These are the parts kept the same from one ReChord version to the next. The
 * rest of the app can be called as well, but may change with any update.
 */
interface ExtensionHost {
    /** The API this ReChord has; an extension names the one it needs in its manifest. */
    val apiVersion: Int
    val application: Application

    /** ReChord's screen, while there is one. */
    val activity: Activity?

    /** The extension's own resources and assets. */
    val context: Context

    /** The extension's own folder. It is kept through updates and deleted with the extension. */
    val dataDir: File

    /** On the main thread, and cancelled as the extension is turned off. */
    val scope: CoroutineScope
    val ui: ExtensionUi
    val playback: ExtensionPlayback
    val hooks: MethodHooks

    companion object {
        const val API_VERSION = 2
    }
}

/** Everything here lasts until its result is closed or the extension is turned off. */
interface ExtensionUi {
    /** Draws [content] in place of what is in [slot], which it can put back with [SlotScope.Original]. */
    fun wrap(slot: UiSlot, content: @Composable SlotScope.() -> Unit): AutoCloseable

    /** A row in every song's menu. The menu closes as it is tapped. */
    fun songAction(title: String, icon: ImageVector? = null, onClick: (Song) -> Unit): AutoCloseable

    /** A page of the extension's own, listed with it in Settings. [content] keeps clear of the bars it is given. */
    fun page(id: String, title: String, content: @Composable (PaddingValues) -> Unit): AutoCloseable

    fun openPage(id: String)

    /**
     * A Now Playing layout, offered with ReChord's own. While the extension is off the one picked before it is
     * shown, and this one comes back along with the extension. Since API 2.
     */
    fun playerLayout(layout: PlayerLayout): AutoCloseable

    /**
     * Shows [layout] in place of ReChord's own [target], which keeps its name and place in the layout picker and is
     * back as soon as the extension is off. Of several for the same one, the one added last is shown. Since API 2.
     */
    fun replacePlayerLayout(target: BuiltInLayout, layout: PlayerLayout): AutoCloseable
}

interface ExtensionPlayback {
    /** The player itself, for the main thread only. Null while nothing has been played. */
    val player: Player?

    fun listen(listener: PlaybackListener): AutoCloseable
}

/** All called on the main thread. */
interface PlaybackListener {
    fun onSongChanged(song: Song?) {}
    fun onPlayingChanged(isPlaying: Boolean) {}

    /** [song] is over: [finished] when it played to its end, or after [playedMs] of being listened to. */
    fun onListened(song: Song, playedMs: Long, finished: Boolean) {}
    fun onQueueEnded() {}
}
