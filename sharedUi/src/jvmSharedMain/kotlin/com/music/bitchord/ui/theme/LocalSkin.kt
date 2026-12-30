package com.music.bitchord.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.InspectableValue
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * What a skin changes beyond Material's colours and type. Null is the app's own look for that part, so with no
 * skin on every reader falls through to the value it always had.
 */
@Immutable
data class SkinLook(
    val menuFill: Color? = null,
    val glassTint: Color? = null,
    val switchOn: Color? = null,
    /** The picture behind the pages, with its blur and dimming already in it, and opaque. */
    val backdrop: ImageBitmap? = null,
)

val LocalSkin = staticCompositionLocalOf { SkinLook() }

/** The skin's picture for a page in [color], or null where the page has taken a tint of its own from its artwork. */
@Composable
private fun pageBackdrop(color: Color): ImageBitmap? =
    LocalSkin.current.backdrop?.takeIf { color == MaterialTheme.colorScheme.background }

/**
 * Draws the floor of a page: its [color], or the skin's picture. Pages paint this themselves, over whatever is
 * under them, so that one sliding across another hides it.
 */
@Composable
fun rememberSkinPage(color: Color = MaterialTheme.colorScheme.background): DrawScope.() -> Unit {
    val backdrop = pageBackdrop(color)
    return remember(color, backdrop) {
        { if (backdrop == null) drawRect(color) else drawCropped(backdrop) }
    }
}

/** [rememberSkinPage] as the background of a page. */
@Composable
fun Modifier.skinBackground(color: Color = MaterialTheme.colorScheme.background): Modifier =
    if (pageBackdrop(color) == null) background(color) else drawBehind(rememberSkinPage(color))

/**
 * An edge of the screen fading into the floor of the page: [fade] laid down in the page's colour, or where the
 * skin has a picture, that much of the picture as it stands in the window behind it. [atTop] is for a strip
 * drawn upside down along the top edge.
 */
@Composable
fun Modifier.skinEdgeFade(fade: Brush, atTop: Boolean): Modifier {
    val backdrop = LocalSkin.current.backdrop ?: return background(fade)
    val window = LocalWindowInfo.current.containerSize
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawBehind {
        val page = Size(window.width.toFloat(), window.height.toFloat())
        clipRect {
            rotate(if (atTop) 180f else 0f) {
                translate(left = (size.width - page.width) / 2f, top = if (atTop) 0f else size.height - page.height) {
                    drawCropped(backdrop, page)
                }
            }
        }
        drawRect(fade, blendMode = BlendMode.DstIn)
    }
}

/**
 * A header pinned across the top of a page, with rows passing under it: the page's own colour, or where the skin
 * has a picture, the part of it the header covers. [top] is how far down the page the header starts, and [alpha]
 * is read as it draws, for one that fades in.
 */
@Composable
fun Modifier.skinPinnedHeader(
    color: Color = MaterialTheme.colorScheme.background,
    top: Dp = 0.dp,
    alpha: () -> Float = { 1f },
): Modifier {
    val backdrop = pageBackdrop(color)
    val window = LocalWindowInfo.current.containerSize
    return drawBehind {
        val shown = alpha()
        if (shown <= 0f) return@drawBehind
        if (backdrop == null) {
            drawRect(color.copy(alpha = shown))
            return@drawBehind
        }
        val page = Size(window.width.toFloat(), window.height.toFloat())
        clipRect {
            translate(left = (size.width - page.width) / 2f, top = -top.toPx()) { drawCropped(backdrop, page, shown) }
        }
    }
}

/** The fill of a row that hides nothing: the page's own colour, or nothing where a picture has to show through. */
@Composable
fun skinRowFill(): Color =
    if (LocalSkin.current.backdrop == null) MaterialTheme.colorScheme.background else Color.Transparent

private fun DrawScope.drawCropped(image: ImageBitmap, size: Size = this.size, alpha: Float = 1f) {
    if (size.width < 1f || size.height < 1f) return
    val scale = maxOf(size.width / image.width, size.height / image.height)
    val source = IntSize(
        (size.width / scale).roundToInt().coerceIn(1, image.width),
        (size.height / scale).roundToInt().coerceIn(1, image.height),
    )
    drawImage(
        image = image,
        srcOffset = IntOffset((image.width - source.width) / 2, (image.height - source.height) / 2),
        srcSize = source,
        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
        alpha = alpha,
        filterQuality = FilterQuality.Medium,
    )
}

/**
 * How round the skin makes the app's corners, as a multiple of their own radius. A plain value rather than a
 * composition local because most shapes are constants outside any composition; whoever changes it also has to
 * redraw what is on screen, as Compose keeps the outlines it has already cut.
 */
object SkinCorners {
    @Volatile
    var scale: Float = 1f
}

private data class SkinCornerSize(private val size: Dp) : CornerSize, InspectableValue {
    override fun toPx(shapeSize: Size, density: Density): Float = with(density) { size.toPx() } * SkinCorners.scale
    override val valueOverride: Any get() = size
}

/** [size] as a radius the skin in force would draw it at, for a corner that is animated or handed on as a number. */
fun skinRadius(size: Dp): Dp = size * SkinCorners.scale

/** [RoundedCornerShape] of [size], as round as the skin in force wants it. */
fun skinCorner(size: Dp): RoundedCornerShape = RoundedCornerShape(SkinCornerSize(size))
