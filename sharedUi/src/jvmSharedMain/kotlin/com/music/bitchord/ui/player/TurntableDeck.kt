package com.music.bitchord.ui.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.music.bitchord.data.settings.VinylAppearance
import com.music.bitchord.data.settings.VinylFinish
import kotlin.math.PI
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Canvas as ComposeCanvas

/** One sheet of the turntable. Each is drawn at the whole deck's size, so they stack without any placing. */
enum class TurntableLayer {
    /** The platter, the record's shadow and the arm's mount. Never moves. */
    DECK,

    /** Wax and cover: the part that turns. */
    RECORD,

    /** Grooves and the light on them, which stay put while the record turns beneath. */
    GLOSS,
    ARM,
}

/**
 * The player's vinyl, drawn to pictures instead of to a screen.
 *
 * For the home-screen widget, where nothing can be composed or drawn live. The
 * painters are the Vinyl layout's own, so a finish looks the same in both.
 *
 * The proportions are fixed, which is what lets the widget's animations (in
 * res/anim) name pivots and angles as constants. [TurntableDeckTest] holds the
 * two together.
 */
object TurntableDeck {
    /** Width over height. */
    const val ASPECT = 1.15f

    /** The record's centre, as fractions of the deck. */
    const val RECORD_PIVOT_X = 0.43f
    const val RECORD_PIVOT_Y = 0.5f

    /** The arm's bearing, as fractions of the deck. */
    const val ARM_PIVOT_X = 0.8796f
    const val ARM_PIVOT_Y = 0.2112f

    /** How far the arm swings between the record and its rest, in degrees. */
    const val ARM_SWING = 14.67f

    private const val PLAYING_AT = 0.30f
    private const val REST_BEYOND_EDGE = 9f
    private const val LABEL = 0.516f

    internal fun geometry(height: Float) =
        RecordGeometry(Size(height * ASPECT, height), landscape = true, wholeDisc = true)

    internal fun armDegrees(g: RecordGeometry, onRecord: Boolean): Float {
        val radians = if (onRecord) g.angle(PLAYING_AT) else g.angle(0f)
        val degrees = radians * (180f / PI.toFloat())
        return if (onRecord) degrees else degrees - REST_BEYOND_EDGE
    }

    /** Draws [layers] over each other into a new transparent picture [heightPx] tall. Any thread. */
    fun render(
        layers: Set<TurntableLayer>,
        heightPx: Int,
        record: VinylAppearance,
        palette: Color,
        seed: String,
        cover: ImageBitmap?,
        armOnRecord: Boolean,
    ): ImageBitmap {
        val height = heightPx.coerceAtLeast(8)
        val width = (height * ASPECT).roundToInt()
        val bitmap = ImageBitmap(width, height)
        val g = geometry(height.toFloat())
        CanvasDrawScope().draw(
            Density(1f), LayoutDirection.Ltr, ComposeCanvas(bitmap), Size(width.toFloat(), height.toFloat()),
        ) {
            for (layer in TurntableLayer.entries) if (layer in layers) when (layer) {
                TurntableLayer.DECK -> drawDeck(g)
                TurntableLayer.RECORD -> drawRecord(g, record, palette, seed, cover)
                TurntableLayer.GLOSS -> drawGloss(g, record, cover)
                TurntableLayer.ARM -> drawArmOver(g, armOnRecord)
            }
        }
        return bitmap
    }

    private fun DrawScope.drawDeck(g: RecordGeometry) {
        val shadowAt = g.center + Offset(g.radius * 0.02f, g.radius * 0.03f)
        val reach = g.radius * 1.07f
        drawCircle(
            Brush.radialGradient(
                0.88f to Color.Black.copy(alpha = 0.55f), 1f to Color.Transparent, center = shadowAt, radius = reach,
            ),
            reach, shadowAt,
        )
        // The platter: seen while a record is being changed, and through clear wax.
        drawCircle(
            Brush.radialGradient(
                0f to Color(0xFF2B2E34), 0.9f to Color(0xFF1B1D21), 1f to Color(0xFF6D747E),
                center = g.center, radius = g.radius * 0.985f,
            ),
            g.radius * 0.985f, g.center,
        )
        drawCircle(Color.White.copy(alpha = 0.06f), g.radius * 0.62f, g.center, style = Stroke(g.radius * 0.012f))
        drawCircle(Color(0xFFC8D0DA), g.radius * 0.03f, g.center)
        drawTonearmMount(g)
    }

    private fun DrawScope.drawRecord(
        g: RecordGeometry,
        record: VinylAppearance,
        palette: Color,
        seed: String,
        cover: ImageBitmap?,
    ) {
        val picture = record.finish == VinylFinish.PICTURE_DISC && cover != null
        if (picture) {
            drawCover(cover!!, g.center, g.radius)
        }
        val colors = resolveVinylColors(record, palette)
        val disc = Path().apply { addOval(Rect(g.center, g.radius)) }
        val wax = buildVinylWaxCache(
            record.finish, seed, g.radius, g.center, colors.base, colors.tint, colors.darkTint, colors.accent,
        )
        clipPath(disc) {
            drawVinylWax(
                record.finish, g.radius, g.center, colors.base, colors.tint, colors.darkTint, colors.accent, picture, wax,
            )
        }
        if (!picture) {
            val label = g.radius * LABEL
            if (cover != null) {
                drawCover(cover, g.center, label)
            } else {
                drawCircle(Color(0xFF3A3D44), label, g.center)
                // A mark off-centre, or a blank label would not show that it turns.
                drawCircle(Color.White.copy(alpha = 0.22f), label * 0.10f, g.center - Offset(0f, label * 0.62f))
            }
            drawCircle(Color.Black.copy(alpha = 0.28f), label, g.center, style = Stroke(g.radius * 0.01f))
        }
        drawCircle(Color(0xFF0E0F12), g.radius * 0.026f, g.center)
        drawCircle(Color(0xFFC8D0DA), g.radius * 0.015f, g.center)
    }

    private fun DrawScope.drawCover(cover: ImageBitmap, center: Offset, radius: Float) {
        val side = minOf(cover.width, cover.height)
        clipPath(Path().apply { addOval(Rect(center, radius)) }) {
            drawImage(
                cover,
                srcOffset = IntOffset((cover.width - side) / 2, (cover.height - side) / 2),
                srcSize = IntSize(side, side),
                dstOffset = IntOffset((center.x - radius).roundToInt(), (center.y - radius).roundToInt()),
                dstSize = IntSize((radius * 2).roundToInt(), (radius * 2).roundToInt()),
                filterQuality = FilterQuality.Medium,
            )
        }
    }

    private fun DrawScope.drawGloss(g: RecordGeometry, record: VinylAppearance, cover: ImageBitmap?) {
        val grooves = buildGrooveOverlayCache(g.center, g.radius, 2.4f, g.radius * 0.02f)
        drawGrooveOverlay(
            g.center, g.radius, record.finish == VinylFinish.PICTURE_DISC && cover != null, grooves,
            g.radius * 0.006f, g.radius * 0.008f,
        )
    }

    private fun DrawScope.drawArmOver(g: RecordGeometry, onRecord: Boolean) {
        val swing = armDegrees(g, onRecord)
        val u = g.unit
        for (i in 0 until 3) {
            val p = g.pivot + Offset(u * (0.014f + i * 0.0035f), u * (0.020f + i * 0.003f))
            rotate(swing, p) { drawArm(p, g.reach, u, Color.Black.copy(alpha = 0.09f)) }
        }
        rotate(swing, g.pivot) { drawArm(g.pivot, g.reach, u, null) }
    }
}
