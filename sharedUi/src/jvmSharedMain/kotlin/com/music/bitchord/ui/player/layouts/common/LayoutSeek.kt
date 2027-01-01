package com.music.bitchord.ui.player.layouts.common

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.music.bitchord.ui.player.controls.formatTime
import com.music.bitchord.ui.player.controls.safeSeekIncrementMs

internal fun Modifier.artworkSeekControls(
    shown: () -> Float,
    durationMs: Long,
    onScrub: ((Float) -> Unit)?,
    onFinish: () -> Unit,
): Modifier {
    if (onScrub == null || durationMs <= 0L) return this
    fun seek(value: Float): Boolean {
        onScrub(value.coerceIn(0f, 1f))
        onFinish()
        return true
    }
    return semantics {
        val fraction = shown().coerceIn(0f, 1f)
        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
        stateDescription = "${formatTime((fraction * durationMs).toLong())} / ${formatTime(durationMs)}"
        setProgress(action = ::seek)
    }.onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
        val step = safeSeekIncrementMs().toFloat() / durationMs
        when (event.key) {
            Key.DirectionLeft -> seek(shown() - step)
            Key.DirectionRight -> seek(shown() + step)
            else -> false
        }
    }.focusable()
}

@Composable
internal fun Modifier.seekArtwork(
    shown: () -> Float,
    onScrub: ((Float) -> Unit)?,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
    accepts: (Size, Offset, Float, Float) -> Boolean,
    along: (Size, Offset, Offset) -> Boolean,
    fraction: (Size, Offset, Offset, Float) -> Float,
    claimDown: Boolean = false,
    onDragging: (Boolean) -> Unit = {},
    touchToleranceDp: Float = 23f,
): Modifier {
    if (onScrub == null) return this
    val currentShown by rememberUpdatedState(shown)
    val currentScrub by rememberUpdatedState(onScrub)
    val finish by rememberUpdatedState(onFinish)
    val cancel by rememberUpdatedState(onCancel)
    val currentAccepts by rememberUpdatedState(accepts)
    val currentAlong by rememberUpdatedState(along)
    val currentFraction by rememberUpdatedState(fraction)
    val reportDragging by rememberUpdatedState(onDragging)
    val currentToleranceDp by rememberUpdatedState(touchToleranceDp)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val bounds = Size(size.width.toFloat(), size.height.toFloat())
            if (bounds.isEmpty()) return@awaitEachGesture
            val initial = currentShown()
            if (!currentAccepts(bounds, down.position, currentToleranceDp.dp.toPx(), initial)) return@awaitEachGesture
            if (claimDown) down.consume()

            var dragging = false
            var committed = false
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed) break
                    if (!change.pressed) {
                        if (dragging) {
                            finish()
                            committed = true
                        }
                        break
                    }
                    if (!dragging) {
                        val delta = change.position - down.position
                        if (delta.getDistance() < viewConfiguration.touchSlop) {
                            if (claimDown) change.consume()
                            continue
                        }
                        if (!currentAlong(bounds, down.position, delta)) break
                        dragging = true
                        reportDragging(true)
                    }
                    change.consume()
                    currentScrub(currentFraction(bounds, down.position, change.position, initial).coerceIn(0f, 1f))
                }
            } finally {
                if (dragging) {
                    reportDragging(false)
                    if (!committed) cancel()
                }
            }
        }
    }
}
