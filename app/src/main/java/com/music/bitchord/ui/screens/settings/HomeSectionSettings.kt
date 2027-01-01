package com.music.bitchord.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.music.bitchord.ui.icons.rounded.ExpandLess
import com.music.bitchord.ui.icons.rounded.ExpandMore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.model.HomeSections
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.ui.components.chrome.IosSwitch
import com.music.bitchord.ui.icons.SfIcons
import com.music.bitchord.ui.icons.rounded.Apps
import com.music.bitchord.ui.icons.rounded.AutoAwesome
import com.music.bitchord.ui.icons.rounded.BarChart
import com.music.bitchord.ui.icons.rounded.DragHandle
import com.music.bitchord.ui.icons.rounded.History
import com.music.bitchord.ui.icons.rounded.LibraryMusic
import com.music.bitchord.ui.icons.rounded.LocalOffer
import com.music.bitchord.ui.icons.rounded.PlaylistPlay
import com.music.bitchord.ui.player.panels.edgeScrollSpeed
import java.util.Locale

internal const val HOME_DRAG_SWAP_THRESHOLD = 0.6f
private val HOME_EDGE_SCROLL_ZONE = 72.dp
private val HOME_EDGE_SCROLL_SPEED = 360.dp

internal data class HomeDragStep(
    val order: List<String>,
    val totalDrag: Float,
    val slotShift: Float,
    val swapped: Boolean,
)

/**
 * Pure step function for variable-height vertical drag reordering.
 *
 * Mirrors [SourcesScreen][com.music.bitchord.ui.screens.integrations.SourcesScreen]'s drag math so
 * expanded rows (such as Explore & Radio with its two child toggles) drag as one block without
 * swap drift or threshold oscillation.
 */
internal fun stepVariableHeightDrag(
    order: List<String>,
    draggedKey: String,
    startIndex: Int,
    currentTotalDrag: Float,
    currentSlotShift: Float,
    deltaY: Float,
    heights: Map<String, Float>,
    swapThreshold: Float = HOME_DRAG_SWAP_THRESHOLD,
): HomeDragStep {
    var at = order.indexOf(draggedKey)
    if (at < 0 || startIndex !in order.indices || heights.isEmpty()) {
        return HomeDragStep(order, currentTotalDrag, currentSlotShift, swapped = false)
    }
    val heightOf: (String) -> Float = { id -> heights[id] ?: 0f }
    val others = order.filterNot { it == draggedKey }
    val minDrag = -others.take(startIndex).sumOf { heightOf(it).toDouble() }.toFloat()
    val maxDrag = others.drop(startIndex).sumOf { heightOf(it).toDouble() }.toFloat()
    val totalDrag = (currentTotalDrag + deltaY).coerceIn(minDrag, maxDrag)

    var nextOrder = order
    var slotShift = currentSlotShift
    var swapped = false
    while (true) {
        val offset = totalDrag - slotShift
        val below = nextOrder.getOrNull(at + 1)?.let(heightOf)
        val above = nextOrder.getOrNull(at - 1)?.let(heightOf)
        if (below != null && below > 0f && offset > below * swapThreshold) {
            nextOrder = nextOrder.toMutableList().apply { add(at + 1, removeAt(at)) }
            slotShift += below
            at++
            swapped = true
        } else if (above != null && above > 0f && offset < -above * swapThreshold) {
            nextOrder = nextOrder.toMutableList().apply { add(at - 1, removeAt(at)) }
            slotShift -= above
            at--
            swapped = true
        } else {
            break
        }
    }
    return HomeDragStep(nextOrder, totalDrag, slotShift, swapped)
}

@Composable
internal fun HomeSectionSettings(
    scrollState: ScrollState,
    viewportTopInWindow: Float,
    viewportHeightPx: Float,
) {
    val overrides by AppSettings.homeSectionOverrides.collectAsStateWithLifecycle()
    val homeOrder by AppSettings.homeSectionOrder.collectAsStateWithLifecycle()
    val liveShelves by AppSettings.liveHomeShelves.collectAsStateWithLifecycle()
    val hiddenCatalog by AppSettings.homeShelfCatalog.collectAsStateWithLifecycle()
    val order = HomeSections.normalizeOrder(homeOrder)
    val isDefaultOrder = order == HomeSections.DEFAULT_ORDER
    val isYtmOrder = order == HomeSections.YTM_CLASSIC_ORDER
    var showLiveShelves by rememberSaveable { mutableStateOf(false) }

    val featured = linkedMapOf(
        HomeSections.CONTINUE to stringResource(R.string.home_continue_listening),
        HomeSections.RELEASE to stringResource(R.string.home_new_from_artists),
        HomeSections.SONG to stringResource(R.string.home_song_recommendations),
        HomeSections.ARTIST to stringResource(R.string.home_artist_recommendations),
    )
    val sectionLabels = mapOf(
        HomeSections.CAROUSEL to stringResource(R.string.home_show_carousel),
        HomeSections.FLOW to stringResource(R.string.home_flow),
        HomeSections.SPEED_DIAL to stringResource(R.string.home_speed_dial),
        HomeSections.RECENTS to stringResource(R.string.home_recently_played),
        HomeSections.QUICK_PICKS to stringResource(R.string.shelf_quick_picks),
        HomeSections.SHORTCUTS to stringResource(R.string.home_shortcuts_group),
        HomeSections.MOODS to stringResource(R.string.find_your_mood),
        HomeSections.MORE_FEEDS to stringResource(R.string.home_more_ytm_feeds),
        HomeSections.TOP_SONGS to stringResource(R.string.top_songs),
        HomeSections.TRENDING to stringResource(R.string.home_trending),
    )

    SettingsGroup(header = stringResource(R.string.home_layout_presets)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HomeOrderPresetPill(
                label = stringResource(R.string.home_preset_default),
                selected = isDefaultOrder,
                onClick = { AppSettings.setHomeSectionOrder(HomeSections.DEFAULT_ORDER) },
            )
            HomeOrderPresetPill(
                label = stringResource(R.string.home_preset_ytm),
                selected = isYtmOrder,
                onClick = { AppSettings.setHomeSectionOrder(HomeSections.YTM_CLASSIC_ORDER) },
            )
            if (!isDefaultOrder && !isYtmOrder) {
                HomeOrderPresetPill(
                    label = stringResource(R.string.home_reset_order),
                    selected = false,
                    onClick = { AppSettings.resetHomeSectionOrder() },
                )
            }
        }
    }

    val latestOrder by rememberUpdatedState(order)
    val latestViewportTop by rememberUpdatedState(viewportTopInWindow)
    val latestViewportHeight by rememberUpdatedState(viewportHeightPx)
    var liveOrder by remember { mutableStateOf(order) }
    var draggedKey by remember { mutableStateOf<String?>(null) }
    var totalDrag by remember { mutableFloatStateOf(0f) }
    var slotShift by remember { mutableFloatStateOf(0f) }
    var startIndex by remember { mutableIntStateOf(0) }
    var startTopInViewport by remember { mutableFloatStateOf(0f) }
    var startScrollY by remember { mutableIntStateOf(0) }
    val heights = remember { mutableStateMapOf<String, Float>() }
    val itemTopsInWindow = remember { mutableStateMapOf<String, Float>() }
    var lockedHeights by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }
    val autoScroll = remember { HomeDragAutoScroll() }
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val edgeZonePx = with(density) { HOME_EDGE_SCROLL_ZONE.toPx() }
    val edgeSpeedPx = with(density) { HOME_EDGE_SCROLL_SPEED.toPx() }
    val moveUpLabel = stringResource(R.string.home_move_up)
    val moveDownLabel = stringResource(R.string.home_move_down)

    // Keep liveOrder synced with persisted order without interrupting an active drag.
    LaunchedEffect(order) {
        if (draggedKey == null) liveOrder = order
    }

    fun resetDrag() {
        draggedKey = null
        totalDrag = 0f
        slotShift = 0f
        autoScroll.setSpeed(0f)
    }

    fun advanceDrag(deltaY: Float) {
        val activeKey = draggedKey ?: return
        val step = stepVariableHeightDrag(
            order = liveOrder,
            draggedKey = activeKey,
            startIndex = startIndex,
            currentTotalDrag = totalDrag,
            currentSlotShift = slotShift,
            deltaY = deltaY,
            heights = lockedHeights,
        )
        liveOrder = step.order
        totalDrag = step.totalDrag
        slotShift = step.slotShift
        if (step.swapped) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        val activeIndex = liveOrder.indexOf(activeKey)
        val draggedHeight = lockedHeights[activeKey] ?: 0f
        val top = startTopInViewport + totalDrag - (scrollState.value - startScrollY)
        val vpHeight = latestViewportHeight
        val speed = if (vpHeight > 0f) {
            edgeScrollSpeed(
                top = top,
                bottom = top + draggedHeight,
                viewportStart = 0,
                viewportEnd = vpHeight.toInt(),
                zone = edgeZonePx,
                speed = edgeSpeedPx,
            )
        } else {
            0f
        }
        val blocked = when {
            speed < 0f -> activeIndex <= 0 || !scrollState.canScrollBackward
            speed > 0f -> activeIndex >= liveOrder.lastIndex || !scrollState.canScrollForward
            else -> true
        }
        autoScroll.setSpeed(if (blocked) 0f else speed)
    }

    LaunchedEffect(autoScroll.dir) {
        if (autoScroll.dir == 0) return@LaunchedEffect
        scrollState.scroll {
            var previous = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val seconds = ((now - previous) / 1_000_000_000f).coerceAtMost(1f / 30f)
                previous = now
                val scrolled = scrollBy(autoScroll.speed * seconds)
                if (scrolled == 0f) break
                advanceDrag(scrolled)
            }
        }
    }

    SettingsGroup(header = stringResource(R.string.home_layout_and_order)) {
        liveOrder.forEachIndexed { index, sectionKey ->
            key(sectionKey) {
                val isDragging = sectionKey == draggedKey
                val label = sectionLabels[sectionKey] ?: sectionKey
                val checked = when (sectionKey) {
                    HomeSections.SHORTCUTS ->
                        HomeSections.visible(HomeSections.EXPLORE, overrides) ||
                            HomeSections.visible(HomeSections.RADIO, overrides)
                    else -> HomeSections.visible(sectionKey, overrides)
                }
                val onToggle: (Boolean) -> Unit = { visible ->
                    if (sectionKey == HomeSections.SHORTCUTS) {
                        AppSettings.setHomeSectionVisible(HomeSections.EXPLORE, visible)
                        AppSettings.setHomeSectionVisible(HomeSections.RADIO, visible)
                    } else {
                        AppSettings.setHomeSectionVisible(sectionKey, visible)
                    }
                }
                val sectionIcon = when (sectionKey) {
                    HomeSections.CAROUSEL -> SfIcons.Appearance
                    HomeSections.FLOW -> SfIcons.AutoAwesome
                    HomeSections.SPEED_DIAL -> SfIcons.Apps
                    HomeSections.RECENTS -> SfIcons.History
                    HomeSections.SHORTCUTS -> SfIcons.Apps
                    HomeSections.QUICK_PICKS -> SfIcons.PlaylistPlay
                    HomeSections.MOODS -> SfIcons.Label
                    HomeSections.MORE_FEEDS -> SfIcons.LibraryMusic
                    HomeSections.TOP_SONGS -> SfIcons.BarChart
                    HomeSections.TRENDING -> SfIcons.ShowChart
                    else -> SfIcons.LibraryMusic
                }
                val lastIndex = liveOrder.lastIndex
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDragging) 1f else 0f)
                        .onGloballyPositioned { coords ->
                            heights[sectionKey] = coords.size.height.toFloat()
                            itemTopsInWindow[sectionKey] = coords.positionInWindow().y
                        }
                        .graphicsLayer {
                            translationY = if (isDragging) totalDrag - slotShift else 0f
                            scaleX = if (isDragging) 1.01f else 1f
                            scaleY = if (isDragging) 1.01f else 1f
                            shadowElevation = if (isDragging) 10f else 0f
                        }
                        .background(
                            if (isDragging) {
                                MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.95f)
                            } else {
                                Color.Transparent
                            },
                        ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .padding(end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .clickable(enabled = draggedKey == null) { onToggle(!checked) }
                                .semantics {
                                    customActions = buildList {
                                        if (index > 0) {
                                            add(
                                                CustomAccessibilityAction(moveUpLabel) {
                                                    val currentIdx = liveOrder.indexOf(sectionKey)
                                                    if (currentIdx <= 0) return@CustomAccessibilityAction false
                                                    val next = liveOrder.toMutableList().apply {
                                                        add(currentIdx - 1, removeAt(currentIdx))
                                                    }
                                                    liveOrder = next
                                                    AppSettings.setHomeSectionOrder(next)
                                                    true
                                                },
                                            )
                                        }
                                        if (index < lastIndex) {
                                            add(
                                                CustomAccessibilityAction(moveDownLabel) {
                                                    val currentIdx = liveOrder.indexOf(sectionKey)
                                                    if (currentIdx < 0 || currentIdx >= liveOrder.lastIndex) {
                                                        return@CustomAccessibilityAction false
                                                    }
                                                    val next = liveOrder.toMutableList().apply {
                                                        add(currentIdx + 1, removeAt(currentIdx))
                                                    }
                                                    liveOrder = next
                                                    AppSettings.setHomeSectionOrder(next)
                                                    true
                                                },
                                            )
                                        }
                                    }
                                }
                                .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = sectionIcon,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                            )
                        }
                        IosSwitch(checked = checked, onCheckedChange = onToggle)
                        Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(width = 40.dp, height = 44.dp)
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = {
                                            val idx = liveOrder.indexOf(sectionKey)
                                            if (idx < 0) return@detectDragGestures
                                            draggedKey = sectionKey
                                            totalDrag = 0f
                                            slotShift = 0f
                                            startIndex = idx
                                            startScrollY = scrollState.value
                                            val vpTop = latestViewportTop
                                            startTopInViewport =
                                                (itemTopsInWindow[sectionKey] ?: vpTop) - vpTop
                                            lockedHeights = heights.toMap()
                                            autoScroll.setSpeed(0f)
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        },
                                        onDrag = { change, delta ->
                                            change.consume()
                                            advanceDrag(delta.y)
                                        },
                                        onDragEnd = {
                                            val finalOrder = liveOrder
                                            resetDrag()
                                            if (finalOrder != latestOrder) {
                                                AppSettings.setHomeSectionOrder(finalOrder)
                                            }
                                        },
                                        onDragCancel = {
                                            resetDrag()
                                            liveOrder = latestOrder
                                        },
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = SfIcons.DragHandle,
                                contentDescription = stringResource(R.string.drag_to_reorder),
                                tint = MaterialTheme.colorScheme.onSurface.copy(
                                    alpha = if (isDragging) 0.85f else 0.38f,
                                ),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    if (sectionKey == HomeSections.SHORTCUTS && checked) {
                        RowDivider()
                        HomeShortcutSubToggle(
                            label = stringResource(R.string.explore),
                            checked = HomeSections.visible(HomeSections.EXPLORE, overrides),
                            onToggle = { AppSettings.setHomeSectionVisible(HomeSections.EXPLORE, it) },
                        )
                        RowDivider()
                        HomeShortcutSubToggle(
                            label = stringResource(R.string.radio),
                            checked = HomeSections.visible(HomeSections.RADIO, overrides),
                            onToggle = { AppSettings.setHomeSectionVisible(HomeSections.RADIO, it) },
                        )
                    }
                    if (index < liveOrder.lastIndex) {
                        Box(Modifier.alpha(if (isDragging) 0f else 1f)) {
                            RowDivider()
                        }
                    }
                }
            }
        }
    }

    HomeSectionSwitches(stringResource(R.string.home_featured_carousel), featured, overrides)

    val dynamicEntries = remember(liveShelves, hiddenCatalog) {
        (hiddenCatalog + liveShelves).entries.sortedBy { it.value.lowercase(Locale.ROOT) }
    }
    val hasHiddenDynamic = hiddenCatalog.isNotEmpty() || overrides.any { HomeSections.isDynamicFeedKey(it.key) && !it.value }
    if (dynamicEntries.isNotEmpty() || hasHiddenDynamic) {
        SettingsGroup(header = stringResource(R.string.home_current_ytm_shelves)) {
            SettingsRow(
                icon = SfIcons.LibraryMusic,
                title = stringResource(R.string.home_current_ytm_shelves_count, dynamicEntries.size),
                trailing = {
                    Icon(
                        imageVector = if (showLiveShelves) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                    )
                },
                onClick = { showLiveShelves = !showLiveShelves },
            )
            AnimatedVisibility(
                visible = showLiveShelves,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    dynamicEntries.forEach { (shelfKey, title) ->
                        RowDivider()
                        val checked = HomeSections.visible(shelfKey, overrides)
                        SettingsRow(
                            icon = SfIcons.LibraryMusic,
                            title = title,
                            titleMaxLines = Int.MAX_VALUE,
                            trailing = {
                                IosSwitch(
                                    checked = checked,
                                    onCheckedChange = { AppSettings.setHomeSectionVisible(shelfKey, it) },
                                )
                            },
                            onClick = { AppSettings.setHomeSectionVisible(shelfKey, !checked) },
                        )
                    }
                    if (hasHiddenDynamic) {
                        RowDivider()
                        SettingsRow(
                            icon = SfIcons.History,
                            title = stringResource(R.string.home_clear_hidden_feeds),
                            onClick = { AppSettings.clearHiddenDynamicHomeShelves() },
                        )
                    }
                }
            }
        }
    }
}

private class HomeDragAutoScroll {
    var dir by mutableIntStateOf(0)
        private set
    var speed: Float = 0f
        private set

    fun setSpeed(value: Float) {
        speed = value
        val next = when {
            value > 0f -> 1
            value < 0f -> -1
            else -> 0
        }
        if (dir != next) dir = next
    }
}

@Composable
private fun HomeOrderPresetPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    }
    val fg = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun HomeShortcutSubToggle(
    label: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clickable { onToggle(!checked) }
            .padding(start = 48.dp, end = 50.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        IosSwitch(checked = checked, onCheckedChange = onToggle)
    }
}

@Composable
private fun HomeSectionSwitches(title: String, sections: Map<String, String>, overrides: Map<String, Boolean>) {
    SettingsGroup(header = title) {
        sections.entries.forEachIndexed { index, (sectionKey, label) ->
            if (index > 0) RowDivider()
            val checked = HomeSections.visible(sectionKey, overrides)
            val sectionIcon = when (sectionKey) {
                HomeSections.CAROUSEL -> SfIcons.Appearance
                HomeSections.CONTINUE -> SfIcons.PlayCircle
                HomeSections.RELEASE -> SfIcons.AutoAwesome
                HomeSections.SONG -> SfIcons.MusicNote
                HomeSections.ARTIST -> SfIcons.Artist
                HomeSections.FLOW -> SfIcons.AutoAwesome
                HomeSections.SPEED_DIAL -> SfIcons.Apps
                HomeSections.RECENTS -> SfIcons.History
                HomeSections.EXPLORE -> SfIcons.Apps
                HomeSections.RADIO -> SfIcons.Radio
                HomeSections.QUICK_PICKS -> SfIcons.PlaylistPlay
                HomeSections.MOODS -> SfIcons.Label
                HomeSections.TOP_SONGS -> SfIcons.BarChart
                HomeSections.TRENDING -> SfIcons.ShowChart
                else -> SfIcons.LibraryMusic
            }
            SettingsRow(
                icon = sectionIcon,
                title = label,
                titleMaxLines = Int.MAX_VALUE,
                trailing = {
                    IosSwitch(
                        checked = checked,
                        onCheckedChange = { AppSettings.setHomeSectionVisible(sectionKey, it) },
                    )
                },
                onClick = { AppSettings.setHomeSectionVisible(sectionKey, !checked) },
            )
        }
    }
}
