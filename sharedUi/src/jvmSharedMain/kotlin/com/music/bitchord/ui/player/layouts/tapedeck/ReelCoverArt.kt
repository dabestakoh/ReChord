package com.music.bitchord.ui.player.layouts.tapedeck

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import com.music.bitchord.data.settings.ReelCover
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.layouts.common.LayoutArtwork

/** A cover cut to a reel's flange: the disc inside the rim, less the windows. It turns with its reel. */
private object FlangeCoverShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = size.minDimension / 2f
        if (r <= 0f) return Outline.Rectangle(Rect.Zero)
        val full = r / WINDOW_OUTER_FRACTION
        // The windows reach a little past the disc, so no sliver of cover is left along the rim.
        return Outline.Generic(flangePath(Offset(r, r), r, full * WINDOW_INNER_FRACTION, r * 1.01f))
    }
}

/**
 * How far open the player is when a reel-filling cover flying between it and the mini player lands on its
 * reel. Further open than this the cover does not leave the reel, so pulling the player down a little
 * moves the whole deck as one.
 */
internal const val REEL_COVER_LANDS = 0.6f

/** The flying cover fades in over the reel it is about to leave: the player is see-through by then, and it is not. */
internal fun flyingReelCoverAlpha(openFraction: Float): Float =
    ((0.8f - openFraction) / (0.8f - REEL_COVER_LANDS)).coerceIn(0f, 1f)

/** How open the flying cover's holes are: fully as it leaves the reel, closed soon after. */
internal fun flyingReelCoverHoles(landed: Float): Float = ((landed - 0.65f) / 0.35f).coerceIn(0f, 1f)

/**
 * The shape of a reel-filling cover on its way to the mini player, [landed] of the way back to its reel. It
 * leaves cut like the cover on the reel, with holes for the windows and the spindle, and closes to a plain cover.
 */
internal fun flyingReelCover(landed: Float, miniCorner: Dp): Shape =
    FlyingReelCoverShape(landed, miniCorner, PlayerSettings.tapeDeckAppearance.value.cover)

/** Lets what lies under this show through it, [ink] (0 to 1) covering it, and fades it out toward its round edge. */
private fun Modifier.printed(ink: Float): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
        val r = (size.minDimension / 2f).coerceAtLeast(1f)
        val mask = Brush.radialGradient(
            0f to Color.Black.copy(alpha = ink), 0.84f to Color.Black.copy(alpha = ink),
            0.93f to Color.Black.copy(alpha = ink * 0.6f), 1f to Color.Transparent,
            center = Offset(size.width / 2f, size.height / 2f), radius = r,
        )
        onDrawWithContent {
            if (size.minDimension <= 0f) return@onDrawWithContent
            drawContent()
            drawRect(mask, blendMode = BlendMode.DstIn)
        }
    }

private data class FlyingReelCoverShape(val landed: Float, val miniCorner: Dp, val cover: ReelCover) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = size.minDimension / 2f
        if (r <= 0f) return Outline.Rectangle(Rect.Zero)
        val corner = with(density) { miniCorner.toPx() }.let { it + (r - it) * landed }
        val whole = RoundRect(Rect(Offset.Zero, size), CornerRadius(corner))
        val holes = flyingReelCoverHoles(landed)
        if (holes <= 0f) return Outline.Rounded(whole)
        val c = Offset(size.width / 2f, size.height / 2f)
        val full = r / WINDOW_OUTER_FRACTION
        val cut = Path().apply { addOval(Rect(c, full * REEL_HUB_FRACTION * 0.2f * holes)) }
        if (cover == ReelCover.WHOLE_REEL) cut.addPath(flangeWindows(c, full * WINDOW_INNER_FRACTION, r * 1.01f, 84f * holes))
        return Outline.Generic(Path.combine(PathOperation.Difference, Path().apply { addRoundRect(whole) }, cut))
    }
}

/**
 * An album cover of [radius] on the reel at [center], cut to suit [cover] and moved with its reel by [place].
 * One that fills the reel is printed into it: [ink] deep, and fading into the rim.
 */
@Composable
internal fun ReelCoverArt(
    artwork: Any?,
    center: Offset,
    radius: Float,
    cover: ReelCover,
    ink: Float,
    modifier: Modifier = Modifier,
    place: GraphicsLayerScope.() -> Unit,
) {
    with(LocalDensity.current) {
        Box(
            Modifier
                .absoluteOffset(x = (center.x - radius).toDp(), y = (center.y - radius).toDp())
                .wrapContentSize(AbsoluteAlignment.TopLeft, unbounded = true)
                .requiredSize((radius * 2f).toDp())
                .then(modifier)
                .graphicsLayer(place)
                .clip(if (cover == ReelCover.WHOLE_REEL) FlangeCoverShape else CircleShape)
                .then(if (cover == ReelCover.CENTER) Modifier else Modifier.printed(ink)),
        ) {
            LayoutArtwork(artwork, Modifier.fillMaxSize())
        }
    }
}
