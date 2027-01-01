package com.music.bitchord.ui.player.layouts.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.model.Song
import com.music.bitchord.ui.player.controls.SleeveNerdStats
import com.music.bitchord.ui.theme.stableStatusBarInsets
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Sizes that depend on how tall the portrait player is. */
internal class PortraitSizes(height: Dp, seekBar: Dp = 0.dp) {
    /** Too low for the buttons to stand in one column. */
    val compact: Boolean = height < 465.dp

    /** The same for a column with a seek bar of [seekBar]'s height under it. */
    val compactColumn: Boolean = height - seekBar < 465.dp

    /** Room for the buttons beside the title. */
    val transportHeight: Dp = if (compactColumn) 144.dp else 240.dp
}

/** The controls' heights as last laid out, for what is placed above them. Kept by the layout through a rotation. */
@Stable
internal class PortraitMeasures {
    var controls by mutableIntStateOf(0)
    var footer by mutableIntStateOf(0)
}

/** How far down a layout's artwork may reach in each size of player, as last measured. */
internal class StageFloorMemory {
    private val floors = object : LinkedHashMap<Long, Float>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Float>?): Boolean = size > 4
    }

    operator fun get(size: Long): Float? = floors[size]
    operator fun set(size: Long, floor: Float) { floors[size] = floor }
}

/** The line the artwork must stay above to clear the title, in pixels from the top of the stage. */
internal class StageFloor(
    private val memory: StageFloorMemory,
    private val sizeKey: Long,
    private val stage: MutableState<LayoutCoordinates?>,
    private val floor: MutableState<Float?>,
) {
    /** Null until the title has been laid out once at this size. */
    val bottom: Float? get() = floor.value

    /** Below this a touch belongs to the title and controls, not the artwork. */
    val touchLimit: () -> Float = { floor.value ?: Float.POSITIVE_INFINITY }

    fun reportStage(coordinates: LayoutCoordinates) {
        stage.value = coordinates
    }

    fun reportTitle(title: LayoutCoordinates, clearance: Float) {
        val root = stage.value ?: return
        if (!root.isAttached || !title.isAttached) return
        val measured = (root.localPositionOf(title, Offset.Zero).y - clearance).coerceAtLeast(1f)
        val last = floor.value
        if (last == null || abs(measured - last) > 1.5f) {
            floor.value = measured
            memory[sizeKey] = measured
        }
    }
}

/**
 * The floor for a stage of [width] by [height]. Starting from the one in [memory], the artwork opens from the
 * mini player at its final size, with nothing to draw again on the way.
 */
@Composable
internal fun rememberStageFloor(memory: StageFloorMemory, width: Dp, height: Dp): StageFloor {
    val sizeKey = (width.value.roundToInt().toLong() shl 32) or (height.value.roundToInt().toLong() and 0xFFFFFFFFL)
    val stage = remember { mutableStateOf<LayoutCoordinates?>(null) }
    val floor = remember(sizeKey) { mutableStateOf(memory[sizeKey]) }
    return remember(memory, sizeKey, floor) { StageFloor(memory, sizeKey, stage, floor) }
}

/** How present the artwork behind the panes is: it fades and slides up as the lyrics or queue open over it. */
internal class StagePresence(private val opacity: State<Float>, private val slide: State<Float>, private val onShow: Boolean) {
    val visible: Boolean get() = onShow || opacity.value > 0.001f

    fun modifier(queuePreview: (() -> Float)?): Modifier = Modifier.graphicsLayer {
        alpha = (opacity.value * (1f - (queuePreview?.invoke() ?: 0f))).coerceIn(0f, 1f)
        translationY = -slide.value * (size.height / 12f)
    }
}

@Composable
internal fun rememberStagePresence(onShow: Boolean, reduced: Boolean): StagePresence {
    val opacity = animateFloatAsState(
        if (onShow) 1f else 0f,
        animationSpec = when {
            reduced -> snap()
            onShow -> tween(durationMillis = 120, delayMillis = 45)
            else -> tween(durationMillis = 85)
        },
        label = "stageOpacity",
    )
    val slide = animateFloatAsState(
        if (onShow) 0f else 1f,
        animationSpec = when {
            reduced -> snap()
            onShow -> spring(dampingRatio = 0.88f, stiffness = 460f)
            else -> spring(dampingRatio = 0.90f, stiffness = 520f)
        },
        label = "stageSlide",
    )
    return StagePresence(opacity, slide, onShow)
}

private fun paneMotion(opening: Boolean, reduced: Boolean): ContentTransform {
    if (reduced) return fadeIn(snap()) togetherWith fadeOut(snap())
    val enter = slideInVertically(spring(dampingRatio = 0.88f, stiffness = 460f)) {
        if (opening) min(it / 4, 132) else -it / 12
    } + fadeIn(tween(durationMillis = 120, delayMillis = 45))
    val exit = slideOutVertically(spring(dampingRatio = 0.90f, stiffness = 520f)) {
        if (opening) -it / 12 else min(it / 4, 132)
    } + fadeOut(tween(durationMillis = 85))
    return enter togetherWith exit
}

/** Keeps a pane that is on its way out from being touched or read aloud. */
private fun Modifier.inertUnless(active: Boolean): Modifier = if (active) this else {
    clearAndSetSemantics {}.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}

/** The upper part of the portrait player: the layout's [main] pane, or the lyrics or queue in its place. */
@Composable
internal fun ColumnScope.PortraitPanes(
    args: LayoutPlayerArgs,
    clip: Boolean,
    main: @Composable BoxScope.(active: Boolean) -> Unit,
) {
    val queuePreview = args.queuePreview
    AnimatedContent(
        targetState = args.pane,
        modifier = Modifier.fillMaxWidth().weight(1f)
            .then(if (clip) Modifier.clipToBounds() else Modifier)
            .onGloballyPositioned { if (args.onMainPane) args.onArtworkBand(it.boundsInRoot()) },
        transitionSpec = { paneMotion(opening = targetState != PlayerPane.Main, args.reduceAnimation) },
        label = "layoutPortraitPane",
    ) { shownPane ->
        val active = shownPane == args.pane
        Box(Modifier.fillMaxSize().inertUnless(active)) {
            when (shownPane) {
                PlayerPane.Main -> main(active)
                PlayerPane.Lyrics, PlayerPane.Queue -> Box(
                    Modifier.fillMaxSize().clipToBounds()
                        .windowInsetsPadding(stableStatusBarInsets())
                        .padding(start = 18.dp, top = 48.dp, end = 18.dp),
                ) {
                    if (shownPane == PlayerPane.Lyrics) args.lyricsPane(active) else args.queuePane(active)
                }
            }
            if (queuePreview != null && shownPane == PlayerPane.Main) {
                Box(
                    Modifier.fillMaxSize().windowInsetsPadding(stableStatusBarInsets())
                        .padding(start = 18.dp, end = 18.dp, top = 48.dp)
                        .graphicsLayer {
                            alpha = ((queuePreview() - 0.45f) / 0.55f).coerceIn(0f, 1f)
                            translationY = (1f - queuePreview()) * 26.dp.toPx()
                        }
                        .clearAndSetSemantics {},
                ) { args.queuePane(false) }
            }
        }
    }
}

/**
 * The lower part of the portrait player: the layout's own [titleRow] (or, above an open pane, the title of
 * [caption] over a row of buttons), then the stats, volume, quality and actions.
 *
 * [stageBehind] is set while the layout's artwork lies behind the controls and takes the touches they leave.
 */
@Composable
internal fun PortraitControls(
    args: LayoutPlayerArgs,
    transport: LayoutTransport,
    sizes: PortraitSizes,
    measures: PortraitMeasures,
    reveal: Animatable<Float, AnimationVector1D>,
    caption: Song,
    stageBehind: Boolean,
    captionModifier: Modifier = Modifier,
    blendCredits: Boolean = false,
    showBestPartInFooter: Boolean = true,
    titleRow: @Composable () -> Unit,
) {
    SlidingPlayerDeck(
        visible = args.controlsVisible,
        reveal = reveal,
        reduced = args.reduceAnimation,
        blockBehindTouches = !stageBehind,
        modifier = Modifier.clipToBounds(),
    ) {
        Column(Modifier.fillMaxWidth().onSizeChanged { measures.controls = it.height }) {
            if (!sizes.compact && !args.onMainPane) {
                Column(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.fillMaxWidth().then(captionModifier)) {
                        LayoutCredits(caption, args.onOpenAlbum, args.onOpenArtist, blendCredits)
                    }
                    transport.SpreadRow()
                }
            } else {
                titleRow()
            }
            Column(
                Modifier.fillMaxWidth()
                    .onSizeChanged { measures.footer = it.height }
                    .then(if (stageBehind) Modifier.pointerInput(Unit) {
                        awaitPointerEventScope { while (true) awaitPointerEvent() }
                    } else Modifier)
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (!args.preview) {
                    SleeveNerdStats(
                        args.song,
                        Modifier.fillMaxWidth(),
                        reserveSpace = true,
                        bestPart = if (showBestPartInFooter) args.bestPart else ({}),
                    )
                }
                args.volume?.invoke()
                args.quality()
                args.actions(false)
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

/** Whether buttons floating over the main pane show, along with the controls below them. */
internal fun floatingControlsShown(args: LayoutPlayerArgs, reveal: Animatable<Float, AnimationVector1D>): Boolean =
    args.onMainPane && args.queuePreview == null && (args.controlsVisible || reveal.value > 0f)

/** Moves and fades buttons floating [above] the footer in step with the controls. */
internal fun Modifier.floatsWithControls(
    reveal: Animatable<Float, AnimationVector1D>,
    measures: PortraitMeasures,
    above: Dp = 0.dp,
): Modifier = this
    .offset { IntOffset(0, -(measures.footer + above.roundToPx())) }
    .graphicsLayer {
        alpha = reveal.value
        translationY = (1f - reveal.value) * measures.footer
    }

/** The controls' reveal: the one the player drives, or a settled one for a preview. */
@Composable
internal fun rememberControlsReveal(args: LayoutPlayerArgs): Animatable<Float, AnimationVector1D> =
    args.controlsReveal ?: remember { Animatable(1f) }
