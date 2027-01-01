package com.music.bitchord.ui.player

import androidx.compose.ui.graphics.ImageBitmap
import com.music.bitchord.data.settings.NowPlayingLayout
import kotlinx.coroutines.flow.StateFlow

/** Song-independent fallback slot so changing tracks still shows an instant cached preview. */
internal fun layoutPreviewSlot(layout: NowPlayingLayout, landscape: Boolean): String =
    "theme-v5_${layout.name}_${if (landscape) "landscape" else "portrait"}"

interface LayoutPreviewCache {
    /** Bumped whenever a thumbnail enters memory, so visible pages can refresh. */
    val changes: StateFlow<Long>
    fun memory(key: String): ImageBitmap?
    fun memoryLatest(slot: String): ImageBitmap?
    suspend fun load(key: String): ImageBitmap?
    suspend fun loadLatest(slot: String): ImageBitmap?
    suspend fun preloadSlots(slots: List<String>) {}
    suspend fun store(key: String, slot: String, image: ImageBitmap)
}
