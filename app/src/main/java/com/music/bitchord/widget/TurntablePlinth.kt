package com.music.bitchord.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import com.music.bitchord.data.settings.TurntableMaterial
import com.music.bitchord.data.settings.TurntableStyle
import com.music.bitchord.data.settings.TurntableTexture
import kotlin.math.sin
import kotlin.random.Random

/**
 * The turntable's body: what the record player, the text and the buttons sit on.
 *
 * Drawn rather than shipped as pictures, so any colour goes with any material and
 * any size has its own proportions. The same style always draws the same grain.
 */
internal object TurntablePlinth {

    /** Whether text on [style] should be dark. Judged on the colour, which the shading stays close to. */
    fun darkInk(style: TurntableStyle): Boolean = ColorUtils.calculateLuminance(style.color or OPAQUE) > 0.36

    fun draw(width: Int, height: Int, cornerPx: Float, style: TurntableStyle): Bitmap {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val bitmap = createBitmap(w, h)
        val canvas = Canvas(bitmap)
        // Pattern sizes follow the widget's, so a scaled-down bitmap looks the same once stretched back.
        val unit = maxOf(w, h) / 400f
        canvas.body(w, h, style)
        canvas.texture(w, h, unit, style)
        canvas.surface(w, h, unit, style.material)
        canvas.edge(w, h, cornerPx, unit)
        return MediaWidgetArt.rounded(bitmap, cornerPx)
    }

    private fun Canvas.body(w: Int, h: Int, style: TurntableStyle) {
        val base = style.color or OPAQUE
        val depth = when (style.material) {
            TurntableMaterial.LACQUER -> 0.26f
            TurntableMaterial.METAL -> 0.20f
            TurntableMaterial.WOOD, TurntableMaterial.LEATHER -> 0.17f
            TurntableMaterial.PLASTIC -> 0.12f
            TurntableMaterial.STONE -> 0.08f
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        paint.shader = LinearGradient(
            0f, 0f, w * 0.35f, h.toFloat(),
            intArrayOf(base.lighter(depth * 0.7f), base, base.darker(depth)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
        )
        drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
    }

    private fun Canvas.texture(w: Int, h: Int, unit: Float, style: TurntableStyle) {
        val random = Random(SEED)
        val base = style.color or OPAQUE
        val dark = base.darker(0.55f)
        val light = base.lighter(0.45f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (style.texture) {
            TurntableTexture.SMOOTH -> Unit
            TurntableTexture.GRAIN -> {
                paint.style = Paint.Style.STROKE
                val path = Path()
                var y = -8f * unit
                while (y < h + 8f * unit) {
                    path.rewind()
                    val phase = random.nextFloat() * 6.28f
                    // Neighbours share the long wave, so the lines bend together as grain does.
                    val sway = 5f * unit
                    var x = 0f
                    path.moveTo(0f, y + sway * sin(y / (46f * unit)))
                    while (x < w) {
                        x += 14f * unit
                        val long = sway * sin(x / (95f * unit) + y / (46f * unit))
                        path.lineTo(x, y + long + 0.9f * unit * sin(x / (21f * unit) + phase))
                    }
                    paint.strokeWidth = unit * (0.5f + random.nextFloat() * 1.5f)
                    paint.color = ColorUtils.setAlphaComponent(
                        if (random.nextInt(4) == 0) light else dark, 18 + random.nextInt(44),
                    )
                    drawPath(path, paint)
                    y += unit * (1.6f + random.nextFloat() * 4.4f)
                }
            }
            TurntableTexture.BRUSHED -> {
                paint.strokeWidth = unit * 0.7f
                var y = 0f
                while (y < h) {
                    val start = -random.nextFloat() * w
                    paint.color = ColorUtils.setAlphaComponent(if (random.nextBoolean()) light else dark, random.nextInt(34))
                    drawLine(start, y, start + w * (1f + random.nextFloat()), y, paint)
                    y += unit * 0.8f
                }
            }
            TurntableTexture.SPECKLED -> {
                val flecks = ((w / unit) * (h / unit) / 90f).toInt()
                repeat(flecks) {
                    paint.color = ColorUtils.setAlphaComponent(
                        if (random.nextInt(3) == 0) light else dark, 24 + random.nextInt(80),
                    )
                    drawCircle(random.nextFloat() * w, random.nextFloat() * h, unit * (0.3f + random.nextFloat() * 1.1f), paint)
                }
            }
        }
    }

    /** What makes a material itself, whichever texture is on it. */
    private fun Canvas.surface(w: Int, h: Int, unit: Float, material: TurntableMaterial) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        val wf = w.toFloat()
        val hf = h.toFloat()
        when (material) {
            TurntableMaterial.LACQUER, TurntableMaterial.PLASTIC -> {
                // One window's reflection, sharp in lacquer and soft in plastic.
                val strength = if (material == TurntableMaterial.LACQUER) 46 else 26
                paint.shader = LinearGradient(
                    0f, 0f, wf * 0.6f, hf * 0.7f,
                    intArrayOf(white(strength), white(strength / 4), white(0)),
                    floatArrayOf(0f, if (material == TurntableMaterial.LACQUER) 0.48f else 0.7f, 0.72f),
                    Shader.TileMode.CLAMP,
                )
                drawRect(0f, 0f, wf, hf, paint)
            }
            TurntableMaterial.METAL -> {
                paint.shader = LinearGradient(
                    0f, 0f, wf, hf * 0.25f,
                    intArrayOf(white(0), white(52), black(16), white(34), black(22)),
                    floatArrayOf(0f, 0.24f, 0.5f, 0.74f, 1f), Shader.TileMode.CLAMP,
                )
                drawRect(0f, 0f, wf, hf, paint)
            }
            TurntableMaterial.STONE -> {
                val random = Random(SEED + 1)
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                val path = Path()
                repeat(7) {
                    path.rewind()
                    var x = random.nextFloat() * wf * 0.7f - wf * 0.1f
                    var y = random.nextFloat() * hf
                    path.moveTo(x, y)
                    repeat(16) {
                        x += unit * (14f + random.nextFloat() * 22f)
                        y += unit * (random.nextFloat() * 30f - 12f)
                        path.lineTo(x, y)
                    }
                    // A soft halo under a fine line, as a vein runs into the stone.
                    paint.color = black(10)
                    paint.strokeWidth = unit * 7f
                    drawPath(path, paint)
                    paint.color = black(30)
                    paint.strokeWidth = unit * (0.6f + random.nextFloat())
                    drawPath(path, paint)
                }
            }
            TurntableMaterial.LEATHER -> {
                val random = Random(SEED + 2)
                val step = unit * 5f
                var y = 0f
                while (y < hf + step) {
                    var x = 0f
                    while (x < wf + step) {
                        val cx = x + random.nextFloat() * step * 0.8f
                        val cy = y + random.nextFloat() * step * 0.8f
                        paint.color = black(26)
                        drawCircle(cx + unit * 0.5f, cy + unit * 0.6f, unit * 2.1f, paint)
                        paint.color = white(16)
                        drawCircle(cx - unit * 0.3f, cy - unit * 0.4f, unit * 1.6f, paint)
                        x += step
                    }
                    y += step
                }
            }
            TurntableMaterial.WOOD -> {
                paint.shader = RadialGradient(
                    wf * 0.3f, hf * 0.2f, maxOf(wf, hf) * 0.9f, white(20), white(0), Shader.TileMode.CLAMP,
                )
                drawRect(0f, 0f, wf, hf, paint)
            }
        }
    }

    /** Light on the upper edge, shade on the lower, so it reads as a solid thing. */
    private fun Canvas.edge(w: Int, h: Int, corner: Float, unit: Float) {
        val stroke = unit * 1.6f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(), intArrayOf(white(96), white(16), black(80)),
                floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP,
            )
        }
        drawRoundRect(stroke / 2, stroke / 2, w - stroke / 2, h - stroke / 2, corner, corner, paint)
    }

    private fun Int.lighter(by: Float) = ColorUtils.blendARGB(this, 0xFFFFFFFF.toInt(), by)
    private fun Int.darker(by: Float) = ColorUtils.blendARGB(this, OPAQUE, by)
    private fun white(alpha: Int) = ColorUtils.setAlphaComponent(0xFFFFFF, alpha)
    private fun black(alpha: Int) = ColorUtils.setAlphaComponent(0, alpha)

    private const val OPAQUE = 0xFF000000.toInt()
    private const val SEED = 33
}
