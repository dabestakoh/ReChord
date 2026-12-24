package com.music.bitchord.ui.player.layouts.common

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import coil3.compose.AsyncImage
import com.music.bitchord.sharedui.resources.*
import com.music.bitchord.ui.player.ART_PX
import com.music.bitchord.ui.player.LocalPlayerAccent
import com.music.bitchord.ui.player.LocalPlayerDock
import com.music.bitchord.ui.player.PreloadedCoverKeys
import com.music.bitchord.ui.player.playerCoverRequest
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun Modifier.openLayoutOnHold(
    action: (() -> Unit)?,
    maxStartY: () -> Float = { Float.POSITIVE_INFINITY },
): Modifier {
    if (action == null) return this
    val current by rememberUpdatedState(action)
    val latestMaxStartY by rememberUpdatedState(maxStartY)
    val label = stringResource(Res.string.now_playing_layout)
    return semantics {
        onLongClick(label) { current(); true }
    }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            if (down.position.y > latestMaxStartY()) return@awaitEachGesture
            val held = awaitLongPressOrCancellation(down.id)
            if (held != null) {
                held.consume()
                current()
            }
        }
    }
}

@Composable
internal fun LayoutArtwork(
    artwork: Any?,
    modifier: Modifier,
    placeholder: Painter? = null,
    trackId: String? = null,
) {
    val accent = LocalPlayerAccent.current
    val context = coil3.compose.LocalPlatformContext.current
    val dock = LocalPlayerDock.current
    val model = remember(artwork, context) {
        if (artwork is String) playerCoverRequest(context, artwork, ART_PX).build() else artwork
    }
    Box(modifier.background(Brush.linearGradient(listOf(lerp(Color(0xFF242332), accent, 0.46f), Color(0xFF292023))))) {
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                placeholder = placeholder,
                contentScale = ContentScale.Crop,
                onSuccess = { state ->
                    if (trackId != null) dock?.reportFullImage(trackId, state.painter)
                    val req = state.result.request
                    val dataUrl = req.data as? String
                    val px = req.memoryCacheKeyExtras[com.music.bitchord.data.model.PLAYER_ART_MEMORY_CACHE_KEY_EXTRA]?.toIntOrNull()
                    if (dataUrl != null && px != null) {
                        PreloadedCoverKeys.record(dataUrl, px, state.result.memoryCacheKey)
                    }
                },
            )
        }
    }
}
