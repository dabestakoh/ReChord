package com.music.bitchord.extension

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.res.Resources
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.media3.common.Player
import com.music.bitchord.data.AppDiagnostics
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.ui.components.dialogs.ExtensionMenuRow
import com.music.bitchord.ui.extension.ExtensionLayouts
import com.music.bitchord.ui.extension.ExtensionSlots
import com.rechord.extension.AppearanceScope
import com.rechord.extension.BuiltInLayout
import com.rechord.extension.ExtensionHost
import com.rechord.extension.ExtensionPlayback
import com.rechord.extension.ExtensionUi
import com.rechord.extension.LayoutPicture
import com.rechord.extension.MethodHooks
import com.rechord.extension.MethodInterceptor
import com.rechord.extension.PlaybackListener
import com.rechord.extension.PlayerLayout
import com.rechord.extension.PlayerLayoutScope
import com.rechord.extension.SlotScope
import com.rechord.extension.UiSlot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.lang.reflect.Executable
import java.util.concurrent.CopyOnWriteArrayList

/** One extension's side of the app. Remembers everything it was given, to take it back in [close]. */
internal class ExtensionHostImpl(
    private val id: String,
    override val application: Application,
    private val engine: MethodHooks,
    private val currentActivity: () -> Activity?,
    /** [base] with this extension's resources. */
    private val contextOver: (base: Context) -> Context,
    override val dataDir: File,
    /** Changes with the extension's file. */
    private val build: String,
) : ExtensionHost, AutoCloseable {
    private val given = CopyOnWriteArrayList<AutoCloseable>()

    override val apiVersion = ExtensionHost.API_VERSION
    override val activity: Activity? get() = currentActivity()
    override val context: Context = contextOver(application)
    override val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate +
            CoroutineExceptionHandler { _, failure -> ExtensionManager.fault(id, failure) },
    )

    override val ui = object : ExtensionUi {
        override fun wrap(slot: UiSlot, content: @Composable SlotScope.() -> Unit): AutoCloseable =
            give(ExtensionSlots.add(slot) { WithOwnResources(content) })

        override fun songAction(title: String, icon: ImageVector?, onClick: (Song) -> Unit): AutoCloseable =
            give(
                ExtensionSlots.add(UiSlot.SONG_MENU) {
                    Original()
                    song?.let { song ->
                        ExtensionMenuRow(title, icon) {
                            dismiss()
                            guarded { onClick(song) }
                        }
                    }
                },
            )

        override fun page(id: String, title: String, content: @Composable (PaddingValues) -> Unit): AutoCloseable =
            give(
                ExtensionPages.add(ExtensionPage(this@ExtensionHostImpl.id, id, title) { padding ->
                    ProvideOwnResources { content(padding) }
                }),
            )

        override fun playerLayout(layout: PlayerLayout): AutoCloseable = give(ExtensionLayouts.add(entryFor(layout)))

        override fun replacePlayerLayout(target: BuiltInLayout, layout: PlayerLayout): AutoCloseable =
            give(ExtensionLayouts.add(entryFor(layout, replaces = target.layout)))

        override fun openPage(id: String) = ExtensionPages.open(this@ExtensionHostImpl.id, id)
    }

    override val playback = object : ExtensionPlayback {
        override val player: Player? get() = PlaybackEvents.playerSource?.invoke()
        override fun listen(listener: PlaybackListener): AutoCloseable = give(PlaybackEvents.listen(id, listener))
    }

    override val hooks = object : MethodHooks by engine {
        override fun intercept(method: Executable, interceptor: MethodInterceptor): AutoCloseable =
            give(engine.intercept(method, interceptor))
    }

    override fun close() {
        scope.cancel()
        // Newest first, the way they were stacked.
        given.reversed().forEach { runCatching(it::close) }
        given.clear()
    }

    private fun give(what: AutoCloseable): AutoCloseable {
        given += what
        return AutoCloseable { if (given.remove(what)) what.close() }
    }

    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (failure: Throwable) {
            ExtensionManager.fault(id, failure)
        }
    }

    private fun entryFor(layout: PlayerLayout, replaces: NowPlayingLayout? = null): ExtensionLayouts.Entry {
        val portrait = layout.preview
        val landscape = layout.previewLandscape.takeIf { it != 0 } ?: portrait
        return ExtensionLayouts.Entry(
            key = ExtensionLayouts.keyOf(id, layout.id),
            name = layoutName(layout.name).ifEmpty { layout.id },
            seeksOnStage = layout.seeksOnStage,
            layout = LayoutWithOwnResources(layout),
            preview = { sideways, maxPx -> context.resources.picture(if (sideways) landscape else portrait, maxPx) },
            onShowing = { shown -> ExtensionManager.showing(id, shown) },
            replaces = replaces,
            buttonsInColumn = layout.buttonsInColumn,
            build = build,
            pictureKey = { pictureKeyOf(layout) },
            picture = { pictureFrom(layout, it) },
            hasAppearance = layout.hasAppearance,
            onFault = { ExtensionManager.fault(id, it) },
        )
    }

    private fun pictureKeyOf(layout: PlayerLayout): String? = try {
        layout.pictureKey
    } catch (failure: CancellationException) {
        throw failure
    } catch (failure: Exception) {
        AppDiagnostics.record("Extension's picture has no key", failure)
        null
    }

    /** The layout's picture. Failing to make one leaves the extension on: the picker has its drawable to show. */
    private suspend fun pictureFrom(layout: PlayerLayout, of: LayoutPicture): ImageBitmap? {
        ExtensionManager.showing(id, true)
        return try {
            layout.picture(of)
        } catch (failure: Throwable) {
            // Cancelled from here, or only something of its own, such as a time limit.
            currentCoroutineContext().ensureActive()
            AppDiagnostics.record("Extension's picture wasn't made", failure)
            null
        } finally {
            ExtensionManager.showing(id, false)
        }
    }

    /** Like [WithOwnResources], for each part of a player layout. */
    private inner class LayoutWithOwnResources(private val layout: PlayerLayout) : PlayerLayout by layout {
        @Composable
        override fun Stage(player: PlayerLayoutScope) = Inside(player) { layout.Stage(it) }

        @Composable
        override fun Background(player: PlayerLayoutScope) = Inside(player) { layout.Background(it) }

        @Composable
        override fun Controls(player: PlayerLayoutScope) = Inside(player) { layout.Controls(it) }

        @Composable
        override fun Appearance(scope: AppearanceScope) = ProvideOwnResources { layout.Appearance(scope) }

        @Composable
        private fun Inside(player: PlayerLayoutScope, content: @Composable (PlayerLayoutScope) -> Unit) {
            val appContext = LocalContext.current
            val appResources = LocalResources.current
            val own = remember(player, appContext, appResources) {
                ScopeWithAppResources(player, appContext, appResources)
            }
            ProvideOwnResources { content(own) }
        }
    }

    /** The extension's part sees its own resources; the original inside it gets ReChord's back. */
    @Composable
    private fun SlotScope.WithOwnResources(content: @Composable SlotScope.() -> Unit) {
        val slot = this
        val appContext = LocalContext.current
        val appResources = LocalResources.current
        val own = remember(slot, appContext, appResources) {
            object : SlotScope {
                override val song get() = slot.song
                override fun dismiss() = slot.dismiss()

                @Composable
                override fun Original() = CompositionLocalProvider(
                    LocalContext provides appContext,
                    LocalResources provides appResources,
                ) { slot.Original() }
            }
        }
        ProvideOwnResources { own.content() }
    }

    @Composable
    private fun ProvideOwnResources(content: @Composable () -> Unit) {
        val base = LocalContext.current
        val own = remember(base) { contextOver(base) }
        CompositionLocalProvider(LocalContext provides own, LocalResources provides own.resources, content = content)
    }
}

/** ReChord's parts of the player, drawn with its own resources from inside an extension's. */
private class ScopeWithAppResources(
    private val player: PlayerLayoutScope,
    private val context: Context,
    private val resources: Resources,
) : PlayerLayoutScope by player {
    @Composable
    override fun Title(modifier: Modifier) = InApp { player.Title(modifier) }

    @Composable
    override fun Buttons(modifier: Modifier) = InApp { player.Buttons(modifier) }

    @Composable
    override fun SeekBar(modifier: Modifier) = InApp { player.SeekBar(modifier) }

    @Composable
    override fun LyricsLine(modifier: Modifier) = InApp { player.LyricsLine(modifier) }

    @Composable
    override fun StandardControls() = InApp { player.StandardControls() }

    @Composable
    override fun StandardBackground() = InApp { player.StandardBackground() }

    @Composable
    private fun InApp(content: @Composable () -> Unit) =
        CompositionLocalProvider(LocalContext provides context, LocalResources provides resources, content = content)
}

private val BuiltInLayout.layout: NowPlayingLayout
    get() = when (this) {
        BuiltInLayout.DEFAULT -> NowPlayingLayout.DEFAULT
        BuiltInLayout.VINYL -> NowPlayingLayout.VINYL
        BuiltInLayout.POSTER -> NowPlayingLayout.POSTER
        BuiltInLayout.TAPE_DECK -> NowPlayingLayout.TAPE_DECK
        BuiltInLayout.SPEAKER -> NowPlayingLayout.SPEAKER
    }

/** [name], shortened to what fits on a tab of the layout picker. */
internal fun layoutName(name: String): String {
    val trimmed = name.trim()
    if (trimmed.length <= MAX_LAYOUT_NAME) return trimmed
    // An emoji is two characters, and half of one can't be shown.
    return trimmed.take(MAX_LAYOUT_NAME - 1).dropLastWhile(Char::isHighSurrogate).trimEnd() + "…"
}

private const val MAX_LAYOUT_NAME = 24
