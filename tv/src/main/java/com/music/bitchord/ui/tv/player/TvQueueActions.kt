package com.music.bitchord.ui.tv.player

import androidx.compose.runtime.Immutable
import java.util.Locale

/**
 * UI projection of `SleepTimer` matching `data-model.md`:
 * `isActive`, `selectedMinutes`, `afterTrack`, `remainingMs`, `label`.
 */
@Immutable
data class TvSleepTimerViewState(
    val isActive: Boolean,
    val selectedMinutes: Int?,
    val afterTrack: Boolean,
    val remainingMs: Long?,
    val label: String?,
)

/**
 * Pure bounds for upcoming queue mutations matching `data-model.md`:
 * `canMoveUp`, `canMoveDown`, `canRemove`.
 */
@Immutable
data class TvQueueMutationBounds(
    val canMoveUp: Boolean,
    val canMoveDown: Boolean,
    val canRemove: Boolean,
)

internal fun formatSleepRemaining(
    remainingMs: Long?,
    afterTrack: Boolean,
    compact: Boolean = false,
): String? {
    if (afterTrack) return if (compact) "End" else "End of song"
    val ms = remainingMs ?: return null
    val totalSeconds = (ms.coerceAtLeast(0L) + 999L) / 1_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%dh %02dm", hours, minutes)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

internal fun buildSleepTimerViewState(
    deadlineMs: Long?,
    selectedMinutes: Int?,
    afterTrack: Boolean,
    nowElapsedMs: Long,
): TvSleepTimerViewState {
    val remaining = deadlineMs?.let { (it - nowElapsedMs).coerceAtLeast(0L) }
    val active = deadlineMs != null || afterTrack
    return TvSleepTimerViewState(
        isActive = active,
        selectedMinutes = if (active && !afterTrack) selectedMinutes else null,
        afterTrack = afterTrack,
        remainingMs = remaining,
        label = if (active) formatSleepRemaining(remaining, afterTrack, compact = true) else null,
    )
}

internal fun upcomingCount(queueSize: Int, currentIndex: Int): Int {
    if (queueSize <= 0) return 0
    val safeCurrent = currentIndex.coerceAtLeast(-1)
    return (queueSize - safeCurrent - 1).coerceAtLeast(0)
}

internal fun boundsForUpcoming(
    index: Int,
    currentIndex: Int,
    queueSize: Int,
): TvQueueMutationBounds {
    val firstUpcoming = currentIndex.coerceAtLeast(-1) + 1
    val isValidUpcoming = index in firstUpcoming until queueSize
    return TvQueueMutationBounds(
        canMoveUp = isValidUpcoming && index > firstUpcoming,
        canMoveDown = isValidUpcoming && index < queueSize - 1,
        canRemove = isValidUpcoming,
    )
}

/**
 * Returns the queue index that should receive D-pad focus after removing [removedIndex],
 * or null if no upcoming items remain (caller should focus Clear/Close control).
 */
internal fun nextFocusAfterRemove(
    removedIndex: Int,
    currentIndex: Int,
    oldSize: Int,
): Int? {
    val newSize = (oldSize - 1).coerceAtLeast(0)
    val firstUpcoming = currentIndex.coerceAtLeast(-1) + 1
    if (newSize <= firstUpcoming) return null
    return removedIndex.coerceIn(firstUpcoming, newSize - 1)
}
