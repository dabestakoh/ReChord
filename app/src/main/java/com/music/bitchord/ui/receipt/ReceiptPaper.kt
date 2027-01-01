package com.music.bitchord.ui.receipt

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

internal data class ReceiptPalette(
    val fallbackPaper: Int,
    val paperTint: Int?,
    val inkPrimary: Int,
    val inkSecondary: Int,
    val divider: Int,
    val paperHighlight: Int,
)

internal fun paletteFor(theme: ReceiptTheme): ReceiptPalette = when (theme) {
    ReceiptTheme.CLASSIC -> ReceiptPalette(
        fallbackPaper = Color.parseColor("#EFEFED"),
        paperTint = null,
        inkPrimary = Color.parseColor("#202024"),
        inkSecondary = Color.parseColor("#44444C"),
        divider = Color.parseColor("#66666E"),
        paperHighlight = Color.parseColor("#FCFCF9"),
    )
    ReceiptTheme.VINTAGE -> ReceiptPalette(
        fallbackPaper = Color.parseColor("#EFE2C6"),
        paperTint = Color.parseColor("#F5E8CE"),
        inkPrimary = Color.parseColor("#2B2015"),
        inkSecondary = Color.parseColor("#574636"),
        divider = Color.parseColor("#806D56"),
        paperHighlight = Color.parseColor("#FFF4DC"),
    )
}

internal const val MAX_LINE_JITTER_X = 0.55f
internal const val MAX_LINE_JITTER_Y = 0.45f
internal const val MIN_LINE_INK_ALPHA = 0.90f
internal const val MAX_LINE_INK_ALPHA = 1.0f
internal const val MIN_FADE_BAND_ALPHA = 0.025f
internal const val MAX_FADE_BAND_ALPHA = 0.06f
internal const val MIN_HEAD_STREAK_ALPHA = 0.018f
internal const val MAX_HEAD_STREAK_ALPHA = 0.04f
internal const val PAPER_NOISE_TILE_SIZE = 192

internal data class PaperFold(
    val position: Float,
    val tilt: Float,
    val strength: Float,
)

internal data class PaperVerticalCrease(
    val position: Float,
    val tilt: Float,
    val strength: Float,
)

internal data class PaperWrinkle(
    val centerX: Float,
    val centerY: Float,
    val angleDeg: Float,
    val length: Float,
    val strength: Float,
)

internal data class PaperStain(
    val x: Float,
    val y: Float,
    val radius: Float,
    val alpha: Float,
)

internal data class PaperMottle(
    val x: Float,
    val y: Float,
    val radius: Float,
    val alpha: Float,
    val light: Boolean,
)

internal data class PaperFiber(
    val x: Float,
    val y: Float,
    val length: Float,
    val angle: Float,
    val bend: Float,
    val alpha: Float,
    val dark: Boolean,
)

internal data class PaperPlan(
    val cropShiftX: Float,
    val cropShiftY: Float,
    val mirror: Boolean,
    val toneDelta: Float,
    val lightCenterX: Float,
    val lightCenterY: Float,
    val lightStrength: Float,
    val edgeDarkness: Float,
    val noiseSeed: Long,
    val noiseScale: Float,
    val noiseAngle: Float,
    val noiseOffsetX: Float,
    val noiseOffsetY: Float,
    val mottles: List<PaperMottle>,
    val fibers: List<PaperFiber>,
    val folds: List<PaperFold>,
    val wrinkles: List<PaperWrinkle>,
    val verticalCrease: PaperVerticalCrease,
    val stains: List<PaperStain>,
)

internal data class PrintFadeBand(
    val position: Float,
    val height: Float,
    val alpha: Float,
)

internal data class PrintHeadStreak(
    val position: Float,
    val width: Float,
    val alpha: Float,
)

internal data class PrintPlan(
    val fadeBands: List<PrintFadeBand>,
    val headStreak: PrintHeadStreak,
)

internal data class PrintInk(
    val offsetX: Float,
    val offsetY: Float,
    val alpha: Float,
)

/** Pure, deterministic paper look derived from the one seed owned by an open sheet. */
internal fun buildPaperPlan(seed: Long, theme: ReceiptTheme): PaperPlan {
    val rng = Random(seed xor 0x50415045524C4F4CL)
    // Shared base fields are consumed before the theme-only stain branch so Classic/Vintage
    // share the exact same base paper and overlays for one seed.
    val cropShiftX = rng.nextFloat()
    val cropShiftY = rng.nextFloat()
    val mirror = rng.nextBoolean()
    val toneDelta = (rng.nextFloat() * 2f - 1f) * 0.018f
    val lightCenterX = rng.nextFloat()
    val lightCenterY = rng.nextFloat()
    val lightStrength = 0.06f + rng.nextFloat() * 0.06f
    val edgeDarkness = 0.025f + rng.nextFloat() * 0.035f
    val noiseSeed = seed xor 0x4E4F495345534545L
    val noiseScale = 2.4f + rng.nextFloat() * 1.8f
    val noiseAngle = (rng.nextFloat() * 2f - 1f) * 16f
    val noiseOffsetX = rng.nextFloat() * PAPER_NOISE_TILE_SIZE
    val noiseOffsetY = rng.nextFloat() * PAPER_NOISE_TILE_SIZE
    val mottleCount = 3 + rng.nextInt(3)
    val mottles = (0 until mottleCount).map {
        val light = rng.nextBoolean()
        PaperMottle(
            x = 0.08f + rng.nextFloat() * 0.84f,
            y = 0.06f + rng.nextFloat() * 0.88f,
            radius = 0.12f + rng.nextFloat() * 0.18f,
            alpha = if (light) 0.02f + rng.nextFloat() * 0.02f else 0.012f + rng.nextFloat() * 0.013f,
            light = light,
        )
    }
    val fiberCount = 24 + rng.nextInt(17)
    val fibers = (0 until fiberCount).map {
        PaperFiber(
            x = rng.nextFloat(),
            y = rng.nextFloat(),
            length = 0.008f + rng.nextFloat() * 0.024f,
            angle = rng.nextFloat() * (2f * PI.toFloat()),
            bend = (rng.nextFloat() * 2f - 1f) * 0.8f,
            alpha = 0.02f + rng.nextFloat() * 0.04f,
            dark = rng.nextBoolean(),
        )
    }
    val foldCount = 2 + rng.nextInt(3)
    val folds = (0 until foldCount)
        .map {
            PaperFold(
                position = 0.10f + rng.nextFloat() * 0.80f,
                tilt = (rng.nextFloat() * 2f - 1f) * 0.012f,
                strength = 0.55f + rng.nextFloat() * 0.45f,
            )
        }
        .sortedBy { it.position }
    val wrinkleCount = 2 + rng.nextInt(2)
    val wrinkles = (0 until wrinkleCount).map {
        val baseAngle = if (rng.nextBoolean()) 1f else -1f
        PaperWrinkle(
            centerX = 0.15f + rng.nextFloat() * 0.70f,
            centerY = 0.10f + rng.nextFloat() * 0.80f,
            angleDeg = baseAngle * (18f + rng.nextFloat() * 34f),
            length = 0.35f + rng.nextFloat() * 0.50f,
            strength = 0.35f + rng.nextFloat() * 0.45f,
        )
    }
    val verticalCrease = PaperVerticalCrease(
        position = 0.18f + rng.nextFloat() * 0.64f,
        tilt = (rng.nextFloat() * 2f - 1f) * 0.003f,
        strength = 0.35f + rng.nextFloat() * 0.35f,
    )
    val stains = if (theme == ReceiptTheme.VINTAGE) {
        (0 until (1 + rng.nextInt(2))).map {
            PaperStain(
                x = 0.18f + rng.nextFloat() * 0.64f,
                y = 0.20f + rng.nextFloat() * 0.68f,
                radius = 0.09f + rng.nextFloat() * 0.12f,
                alpha = 0.04f + rng.nextFloat() * 0.035f,
            )
        }
    } else {
        emptyList()
    }
    return PaperPlan(
        cropShiftX = cropShiftX,
        cropShiftY = cropShiftY,
        mirror = mirror,
        toneDelta = toneDelta,
        lightCenterX = lightCenterX,
        lightCenterY = lightCenterY,
        lightStrength = lightStrength,
        edgeDarkness = edgeDarkness,
        noiseSeed = noiseSeed,
        noiseScale = noiseScale,
        noiseAngle = noiseAngle,
        noiseOffsetX = noiseOffsetX,
        noiseOffsetY = noiseOffsetY,
        mottles = mottles,
        fibers = fibers,
        folds = folds,
        wrinkles = wrinkles,
        verticalCrease = verticalCrease,
        stains = stains,
    )
}

/**
 * Deterministic generated-paper grain. Pure Kotlin so JVM tests can verify that different
 * seeds really produce different micro-texture; drawn as a small mirrored shader tile.
 */
internal fun buildPaperNoisePixels(seed: Long, size: Int = PAPER_NOISE_TILE_SIZE): IntArray {
    require(size > 0) { "size must be positive" }
    val rng = Random(seed)
    val pixels = IntArray(size * size)
    for (index in pixels.indices) {
        val value = rng.nextFloat()
        if (value < 0.5f) {
            val amount = (0.5f - value) * 2f
            pixels[index] = packArgb((amount * 24f).toInt(), 58, 54, 48)
        } else {
            val amount = (value - 0.5f) * 2f
            pixels[index] = packArgb((amount * 30f).toInt(), 255, 253, 247)
        }
    }
    return pixels
}

private fun packArgb(alpha: Int, red: Int, green: Int, blue: Int): Int =
    (alpha.coerceIn(0, 255) shl 24) or
        (red.coerceIn(0, 255) shl 16) or
        (green.coerceIn(0, 255) shl 8) or
        blue.coerceIn(0, 255)

/** Pure, deterministic thermal-wear parameters shared by every ink element on the sheet. */
internal fun buildPrintPlan(seed: Long): PrintPlan {
    val rng = Random(seed xor 0x5052494E54L)
    val fadeBands = (0 until (2 + rng.nextInt(2)))
        .map {
            PrintFadeBand(
                position = 0.14f + rng.nextFloat() * 0.72f,
                height = 0.018f + rng.nextFloat() * 0.030f,
                alpha = MIN_FADE_BAND_ALPHA + rng.nextFloat() * (MAX_FADE_BAND_ALPHA - MIN_FADE_BAND_ALPHA),
            )
        }
        .sortedBy { it.position }
    val headStreak = PrintHeadStreak(
        position = 0.08f + rng.nextFloat() * 0.84f,
        width = 0.0015f + rng.nextFloat() * 0.0035f,
        alpha = MIN_HEAD_STREAK_ALPHA + rng.nextFloat() * (MAX_HEAD_STREAK_ALPHA - MIN_HEAD_STREAK_ALPHA),
    )
    return PrintPlan(fadeBands = fadeBands, headStreak = headStreak)
}

/** Per-line offset and ink density, stable for the same seed/role/index. */
internal fun printInkFor(seed: Long, role: String, index: Int): PrintInk {
    val rng = Random(elementSeed(seed, role, index))
    return PrintInk(
        offsetX = (rng.nextFloat() * 2f - 1f) * MAX_LINE_JITTER_X,
        offsetY = (rng.nextFloat() * 2f - 1f) * MAX_LINE_JITTER_Y,
        alpha = MIN_LINE_INK_ALPHA + rng.nextFloat() * (MAX_LINE_INK_ALPHA - MIN_LINE_INK_ALPHA),
    )
}

private fun elementSeed(seed: Long, role: String, index: Int): Long {
    var hash = seed
    for (char in role) hash = hash * 31L + char.code
    hash = hash * 31L + index
    hash = hash * 6364136223846793005L + 1442695040888963407L
    hash = hash xor (hash ushr 33)
    return hash
}

/**
 * Draws the receipt paper directly onto the destination bitmap. The real crumpled thermal-paper
 * photograph is the base, framed by a seeded crop/mirror and Vintage tint; every extra layer —
 * light, mottled clouds, generated grain, fibers, stains, folds, diagonal wrinkles, creases and
 * edge wear — also derives from [seed], so no two opened sheets share the same paper.
 */
internal fun drawReceiptPaper(
    canvas: Canvas,
    width: Int,
    height: Int,
    theme: ReceiptTheme,
    texture: Bitmap?,
    seed: Long,
) {
    val palette = paletteFor(theme)
    val plan = buildPaperPlan(seed, theme)
    val fullRect = RectF(0f, 0f, width.toFloat(), height.toFloat())

    if (texture != null) {
        val src = centerCropRect(
            srcW = texture.width,
            srcH = texture.height,
            dstW = width,
            dstH = height,
            shiftX = plan.cropShiftX,
            shiftY = plan.cropShiftY,
        )
        val texPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            palette.paperTint?.let { tint ->
                colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.MULTIPLY)
            }
        }
        if (plan.mirror) {
            canvas.save()
            canvas.scale(-1f, 1f, width / 2f, 0f)
            canvas.drawBitmap(texture, src, fullRect, texPaint)
            canvas.restore()
        } else {
            canvas.drawBitmap(texture, src, fullRect, texPaint)
        }
    } else {
        canvas.drawRect(fullRect, Paint().apply { color = palette.fallbackPaper })
    }

    drawCenterLight(canvas, width, height, fullRect, plan, palette)
    drawToneOverlay(canvas, fullRect, plan.toneDelta)
    drawMottles(canvas, width, height, plan.mottles, palette)
    drawGrain(canvas, fullRect, plan)
    drawFibers(canvas, width, height, plan.fibers, palette)
    for (stain in plan.stains) {
        drawStain(canvas, width, height, stain)
    }
    for (fold in plan.folds) {
        drawFold(canvas, width, height, fold, palette)
    }
    for (wrinkle in plan.wrinkles) {
        drawWrinkle(canvas, width, height, wrinkle, palette)
    }
    drawVerticalCrease(canvas, width, height, plan.verticalCrease, palette)
    drawEdgeWear(canvas, width, height, plan.edgeDarkness, palette)
}

private fun drawCenterLight(
    canvas: Canvas,
    width: Int,
    height: Int,
    fullRect: RectF,
    plan: PaperPlan,
    palette: ReceiptPalette,
) {
    val hr = Color.red(palette.paperHighlight)
    val hg = Color.green(palette.paperHighlight)
    val hb = Color.blue(palette.paperHighlight)
    val cx = width * plan.lightCenterX
    val cy = height * plan.lightCenterY
    val radius = sqrt(width.toFloat() * width + height.toFloat() * height) * 0.68f
    val alpha = (plan.lightStrength * 255f).toInt().coerceIn(1, 255)
    val shader = RadialGradient(
        cx,
        cy,
        radius,
        intArrayOf(Color.argb(alpha, hr, hg, hb), Color.argb(0, hr, hg, hb)),
        floatArrayOf(0f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawRect(
        fullRect,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.shader = shader
            isDither = true
        },
    )
}

private fun drawToneOverlay(canvas: Canvas, fullRect: RectF, toneDelta: Float) {
    val alpha = (abs(toneDelta) * 255f).toInt().coerceIn(0, 6)
    if (alpha <= 0) return
    canvas.drawRect(
        fullRect,
        Paint().apply {
            color = if (toneDelta > 0f) Color.WHITE else Color.BLACK
            this.alpha = alpha
        },
    )
}

private fun drawMottles(
    canvas: Canvas,
    width: Int,
    height: Int,
    mottles: List<PaperMottle>,
    palette: ReceiptPalette,
) {
    for (mottle in mottles) {
        val cx = width * mottle.x
        val cy = height * mottle.y
        val radius = (width * mottle.radius).coerceAtLeast(24f)
        val color = if (mottle.light) palette.paperHighlight else palette.inkSecondary
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val alpha = (mottle.alpha * 255f).toInt().coerceAtLeast(1)
        val shader = RadialGradient(
            cx,
            cy,
            radius,
            intArrayOf(
                Color.argb(alpha, r, g, b),
                Color.argb((alpha * 0.6f).toInt().coerceAtLeast(1), r, g, b),
                Color.argb(0, r, g, b),
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(
            cx,
            cy,
            radius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.shader = shader
                isDither = true
            },
        )
    }
}

private fun drawGrain(canvas: Canvas, fullRect: RectF, plan: PaperPlan) {
    val size = PAPER_NOISE_TILE_SIZE
    val tile = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    try {
        tile.setPixels(buildPaperNoisePixels(plan.noiseSeed, size), 0, size, 0, 0, size, size)
        val shader = BitmapShader(tile, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
        shader.setLocalMatrix(
            Matrix().apply {
                setScale(plan.noiseScale, plan.noiseScale)
                postRotate(plan.noiseAngle)
                postTranslate(plan.noiseOffsetX, plan.noiseOffsetY)
            },
        )
        canvas.drawRect(
            fullRect,
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader },
        )
    } finally {
        tile.recycle()
    }
}

private fun drawFibers(
    canvas: Canvas,
    width: Int,
    height: Int,
    fibers: List<PaperFiber>,
    palette: ReceiptPalette,
) {
    for (fiber in fibers) {
        val length = width * fiber.length
        val x = width * fiber.x
        val y = height * fiber.y
        val dx = cos(fiber.angle) * length
        val dy = sin(fiber.angle) * length
        val endX = x + dx
        val endY = y + dy
        val bendOffset = fiber.bend * length * 0.45f
        val controlX = x + dx * 0.5f - sin(fiber.angle) * bendOffset
        val controlY = y + dy * 0.5f + cos(fiber.angle) * bendOffset
        val path = Path().apply {
            moveTo(x, y)
            quadTo(controlX, controlY, endX, endY)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = (0.7f + length * 0.03f).coerceIn(0.8f, 2.0f)
            color = if (fiber.dark) palette.inkSecondary else Color.WHITE
            alpha = (fiber.alpha * 255f).toInt().coerceAtLeast(1)
        }
        canvas.drawPath(path, paint)
    }
}

private fun drawEdgeWear(
    canvas: Canvas,
    width: Int,
    height: Int,
    edgeDarkness: Float,
    palette: ReceiptPalette,
) {
    val ink = palette.inkSecondary
    val r = Color.red(ink)
    val g = Color.green(ink)
    val b = Color.blue(ink)
    val alpha = (edgeDarkness * 255f).toInt().coerceIn(1, 255)
    val colored = Color.argb(alpha, r, g, b)
    val clear = Color.argb(0, r, g, b)
    val w = width.toFloat()
    val h = height.toFloat()
    val bandW = width * 0.10f
    val bandH = height * 0.10f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isDither = true }

    paint.shader = LinearGradient(
        0f, 0f, 0f, bandH,
        intArrayOf(colored, clear), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, w, bandH, paint)

    paint.shader = LinearGradient(
        0f, h - bandH, 0f, h,
        intArrayOf(clear, colored), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, h - bandH, w, h, paint)

    paint.shader = LinearGradient(
        0f, 0f, bandW, 0f,
        intArrayOf(colored, clear), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, bandW, h, paint)

    paint.shader = LinearGradient(
        w - bandW, 0f, w, 0f,
        intArrayOf(clear, colored), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
    )
    canvas.drawRect(w - bandW, 0f, w, h, paint)
}

/** Soft thermal fade bands and a faint vertical print-head streak, applied after all ink. */
internal fun drawReceiptPrintWear(
    canvas: Canvas,
    width: Int,
    height: Int,
    palette: ReceiptPalette,
    seed: Long,
) {
    val plan = buildPrintPlan(seed)
    val highlight = palette.paperHighlight
    val hr = Color.red(highlight)
    val hg = Color.green(highlight)
    val hb = Color.blue(highlight)
    val clearHighlight = Color.argb(0, hr, hg, hb)

    for (band in plan.fadeBands) {
        val top = height * band.position
        val bottom = top + (height * band.height).coerceAtLeast(8f)
        val alpha = (band.alpha * 255f).toInt().coerceIn(1, 255)
        val shader = LinearGradient(
            0f,
            top,
            0f,
            bottom,
            intArrayOf(clearHighlight, Color.argb(alpha, hr, hg, hb), clearHighlight),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(
            0f,
            top,
            width.toFloat(),
            bottom,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.shader = shader
                isDither = true
            },
        )
    }

    val streak = plan.headStreak
    val cx = width * streak.position
    val halfWidth = (width * streak.width / 2f).coerceAtLeast(1f)
    val alpha = (streak.alpha * 255f).toInt().coerceIn(1, 255)
    val shader = LinearGradient(
        cx - halfWidth,
        0f,
        cx + halfWidth,
        0f,
        intArrayOf(clearHighlight, Color.argb(alpha, hr, hg, hb), clearHighlight),
        floatArrayOf(0f, 0.5f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawRect(
        cx - halfWidth,
        0f,
        cx + halfWidth,
        height.toFloat(),
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.shader = shader
            isDither = true
        },
    )
}

private fun drawFold(
    canvas: Canvas,
    width: Int,
    height: Int,
    fold: PaperFold,
    palette: ReceiptPalette,
) {
    val angleDeg = Math.toDegrees(Math.atan(fold.tilt.toDouble())).toFloat()
    drawCreaseBand(
        canvas = canvas,
        centerX = width / 2f,
        centerY = height * fold.position,
        length = width * 2f,
        angleDeg = angleDeg,
        halfWidth = 10f + 6f * fold.strength,
        shadowAlpha = 22f * fold.strength,
        highlightAlpha = 40f * fold.strength,
        lineAlpha = 10f * fold.strength,
        palette = palette,
    )
}

private fun drawWrinkle(
    canvas: Canvas,
    width: Int,
    height: Int,
    wrinkle: PaperWrinkle,
    palette: ReceiptPalette,
) {
    drawCreaseBand(
        canvas = canvas,
        centerX = width * wrinkle.centerX,
        centerY = height * wrinkle.centerY,
        length = width * wrinkle.length,
        angleDeg = wrinkle.angleDeg,
        halfWidth = 7f + 5f * wrinkle.strength,
        shadowAlpha = 16f * wrinkle.strength,
        highlightAlpha = 30f * wrinkle.strength,
        lineAlpha = 8f * wrinkle.strength,
        palette = palette,
    )
}

private fun drawVerticalCrease(
    canvas: Canvas,
    width: Int,
    height: Int,
    crease: PaperVerticalCrease,
    palette: ReceiptPalette,
) {
    val angleDeg = 90f - Math.toDegrees(Math.atan((crease.tilt * 2f).toDouble())).toFloat()
    drawCreaseBand(
        canvas = canvas,
        centerX = width * crease.position,
        centerY = height / 2f,
        length = height * 2f,
        angleDeg = angleDeg,
        halfWidth = 8f + 6f * crease.strength,
        shadowAlpha = 16f * crease.strength,
        highlightAlpha = 28f * crease.strength,
        lineAlpha = 8f * crease.strength,
        palette = palette,
    )
}

private fun drawCreaseBand(
    canvas: Canvas,
    centerX: Float,
    centerY: Float,
    length: Float,
    angleDeg: Float,
    halfWidth: Float,
    shadowAlpha: Float,
    highlightAlpha: Float,
    lineAlpha: Float,
    palette: ReceiptPalette,
) {
    val ink = palette.inkSecondary
    val r = Color.red(ink)
    val g = Color.green(ink)
    val b = Color.blue(ink)
    val clearInk = Color.argb(0, r, g, b)
    val clearWhite = Color.argb(0, 255, 255, 255)
    val shadow = Color.argb(shadowAlpha.toInt().coerceIn(1, 255), r, g, b)
    val highlight = Color.argb(highlightAlpha.toInt().coerceIn(1, 255), 255, 255, 255)
    // Tight shadow ramp above the fold and a crisp highlight just below it keep creases
    // reading like a folded paper ridge rather than a broad airbrushed smudge.
    val shader = LinearGradient(
        0f,
        -halfWidth,
        0f,
        halfWidth,
        intArrayOf(clearInk, clearInk, shadow, clearWhite, highlight, clearWhite, clearWhite),
        floatArrayOf(0f, 0.36f, 0.46f, 0.50f, 0.55f, 0.72f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.save()
    canvas.translate(centerX, centerY)
    canvas.rotate(angleDeg)
    canvas.drawRect(
        -length / 2f,
        -halfWidth,
        length / 2f,
        halfWidth,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.shader = shader
            isDither = true
        },
    )
    canvas.drawLine(
        -length / 2f,
        -0.3f,
        length / 2f,
        -0.3f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            alpha = lineAlpha.toInt().coerceIn(1, 255)
            strokeWidth = 1.3f
        },
    )
    canvas.drawLine(
        -length / 2f,
        1.3f,
        length / 2f,
        1.3f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            alpha = (highlightAlpha * 1.15f).toInt().coerceIn(1, 255)
            strokeWidth = 1.2f
        },
    )
    canvas.restore()
}

private fun drawStain(canvas: Canvas, width: Int, height: Int, stain: PaperStain) {
    val cx = width * stain.x
    val cy = height * stain.y
    val radius = (width * stain.radius).coerceAtLeast(12f)
    val r = 126
    val g = 92
    val b = 52
    val alpha = (stain.alpha * 255f).toInt().coerceAtLeast(1)
    val shader = RadialGradient(
        cx,
        cy,
        radius,
        intArrayOf(
            Color.argb(alpha, r, g, b),
            Color.argb((alpha * 0.55f).toInt().coerceAtLeast(1), r, g, b),
            Color.argb(0, r, g, b),
        ),
        floatArrayOf(0f, 0.72f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawCircle(
        cx,
        cy,
        radius,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader },
    )
    val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (radius * 0.045f).coerceAtLeast(2f)
        color = Color.rgb(r, g, b)
        this.alpha = (alpha * 0.55f).toInt().coerceAtLeast(1)
    }
    canvas.drawCircle(cx, cy, radius * 0.78f, ring)
}

/** Aspect-preserving center crop with a seeded shift so each sheet frames the photo differently. */
private fun centerCropRect(
    srcW: Int,
    srcH: Int,
    dstW: Int,
    dstH: Int,
    shiftX: Float,
    shiftY: Float,
): Rect {
    val srcAspect = srcW.toFloat() / srcH.toFloat().coerceAtLeast(1f)
    val dstAspect = dstW.toFloat() / dstH.toFloat().coerceAtLeast(1f)
    return if (dstAspect > srcAspect) {
        val cropH = (srcW / dstAspect).toInt().coerceIn(1, srcH)
        val slack = srcH - cropH
        val top = (slack * shiftY.coerceIn(0f, 1f)).roundToInt().coerceIn(0, slack)
        Rect(0, top, srcW, top + cropH)
    } else {
        val cropW = (srcH * dstAspect).toInt().coerceIn(1, srcW)
        val slack = srcW - cropW
        val left = (slack * shiftX.coerceIn(0f, 1f)).roundToInt().coerceIn(0, slack)
        Rect(left, 0, left + cropW, srcH)
    }
}
