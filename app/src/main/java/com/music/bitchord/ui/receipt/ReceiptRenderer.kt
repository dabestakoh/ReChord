package com.music.bitchord.ui.receipt

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import com.music.bitchord.R
import java.util.Locale
import kotlin.random.Random

private const val RECEIPT_WIDTH = 1080
private const val STORY_HEIGHT = 1920
private const val H_PAD = 54f
private const val BLEED_SHIFT = 0.45f
private const val BLEED_ALPHA = 0.16f

/**
 * Applies seeded print variation to one logical line. The faint bleed copies mimic ink wicking
 * into paper fibers and the main pass carries slight density/baseline variation; offsets stay
 * sub-pixel so text remains crisp at preview scale.
 */
private class ReceiptPrinter(private val seed: Long) {
    private var ruleIndex = 0

    fun ink(role: String, index: Int = 0): PrintInk = printInkFor(seed, role, index)

    fun drawText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        paint: TextPaint,
        role: String,
        index: Int = 0,
    ) = drawText(canvas, text, x, y, paint, ink(role, index))

    fun drawText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        paint: TextPaint,
        ink: PrintInk,
    ) {
        val bleedPaint = TextPaint(paint).apply {
            alpha = (paint.alpha * ink.alpha * BLEED_ALPHA).toInt().coerceAtLeast(1)
        }
        canvas.drawText(
            text,
            x + ink.offsetX - BLEED_SHIFT,
            y + ink.offsetY - BLEED_SHIFT,
            bleedPaint,
        )
        canvas.drawText(
            text,
            x + ink.offsetX + BLEED_SHIFT,
            y + ink.offsetY + BLEED_SHIFT,
            bleedPaint,
        )
        val mainPaint = TextPaint(paint).apply {
            alpha = (paint.alpha * ink.alpha).toInt().coerceIn(1, 255)
        }
        canvas.drawText(text, x + ink.offsetX, y + ink.offsetY, mainPaint)
    }

    fun drawDottedRule(
        canvas: Canvas,
        startX: Float,
        endX: Float,
        y: Float,
        paint: Paint,
    ) {
        val ink = printInkFor(seed, "rule", ruleIndex++)
        val rulePaint = Paint(paint).apply {
            alpha = (paint.alpha * ink.alpha).toInt().coerceIn(1, 255)
        }
        var x = startX + ink.offsetX
        val end = endX + ink.offsetX
        val yy = y + ink.offsetY
        while (x < end) {
            val next = (x + 8f).coerceAtMost(end)
            canvas.drawLine(x, yy, next, yy, rulePaint)
            x += 14f
        }
    }
}

/**
 * Renders [ReceiptData] onto the bundled real CC0 crumpled thermal-paper photograph plus a
 * fully seeded procedural imperfection layer (light, mottle, grain, fibers, stains, folds,
 * diagonal wrinkles, creases and edge wear), then prints everything in one thermal receipt
 * face (`fake_receipt.otf`) with seeded ink density, bleed, jitter, fade bands, and a faint
 * print-head streak. [paperSeed] is owned by the open sheet, so every new sheet gets unique
 * paper while option toggles stay stable.
 */
fun renderReceiptBitmap(
    context: Context,
    data: ReceiptData,
    theme: ReceiptTheme,
    format: ReceiptFormat,
    paperSeed: Long,
): Bitmap {
    val palette = paletteFor(theme)
    val printer = ReceiptPrinter(paperSeed)
    val isStory = format == ReceiptFormat.STORY_9_16
    val mono = runCatching { ResourcesCompat.getFont(context, R.font.fake_receipt) }.getOrNull()
        ?: Typeface.MONOSPACE
    val monoBold = Typeface.create(mono, Typeface.BOLD)
    val multiplyInk = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)

    val rowCount = data.rows.size.coerceAtLeast(1)
    val hasOmitted = data.omittedCount > 0
    val hasDac = data.dacLabel != null

    val headerHeight = 246f
    val tableHeaderHeight = 54f
    val omittedHeight = if (hasOmitted) 40f else 0f
    val totalsHeight = 128f
    val dacHeight = if (hasDac) 76f else 0f
    val footerHeight = 260f
    val fixedChrome = headerHeight + tableHeaderHeight + omittedHeight + totalsHeight + dacHeight + footerHeight

    val rowHeight: Float
    val totalHeight: Int
    val topOffset: Float

    if (isStory) {
        totalHeight = STORY_HEIGHT
        val verticalMargin = 72f
        val availableForRows = (STORY_HEIGHT - fixedChrome - verticalMargin).coerceAtLeast(rowCount * 44f)
        rowHeight = (availableForRows / rowCount).coerceIn(48f, 64f)
        val contentHeight = fixedChrome + rowCount * rowHeight
        topOffset = ((STORY_HEIGHT - contentHeight) / 2f).coerceAtLeast(24f)
    } else {
        rowHeight = 56f
        val computed = (48f + fixedChrome + rowCount * rowHeight + 40f).toInt()
        totalHeight = computed.coerceAtLeast(780)
        topOffset = 48f
    }

    val compactRows = isStory && rowCount > 13
    val rowTextSize = if (compactRows) 29f else 33f

    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = monoBold
        textSize = 82f
        color = palette.inkPrimary
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.05f
        xfermode = multiplyInk
    }
    val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = monoBold
        textSize = 30f
        color = palette.inkSecondary
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.04f
        xfermode = multiplyInk
    }
    val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = mono
        textSize = 27f
        color = palette.inkPrimary
        xfermode = multiplyInk
    }
    val colHeaderPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = monoBold
        textSize = 28f
        color = palette.inkPrimary
        xfermode = multiplyInk
    }
    val rowPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = mono
        textSize = rowTextSize
        color = palette.inkPrimary
        xfermode = multiplyInk
    }
    val rowAmountPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = mono
        textSize = rowTextSize
        color = palette.inkPrimary
        textAlign = Paint.Align.RIGHT
        xfermode = multiplyInk
    }
    val totalPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = monoBold
        textSize = 34f
        color = palette.inkPrimary
        xfermode = multiplyInk
    }
    val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.divider
        strokeWidth = 2.4f
        xfermode = multiplyInk
    }

    val contentWidth = RECEIPT_WIDTH - (H_PAD * 2f)
    val bitmap = Bitmap.createBitmap(RECEIPT_WIDTH, totalHeight, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val decodeOpts = BitmapFactory.Options().apply { inScaled = false }
    val paperTexture = runCatching {
        BitmapFactory.decodeResource(context.resources, R.drawable.receipt_paper_texture, decodeOpts)
    }.getOrNull()

    try {
        // 1. Paper: seeded photo framing + generated light, mottle, grain, fibers, stains and creases
        drawReceiptPaper(
            canvas = canvas,
            width = RECEIPT_WIDTH,
            height = totalHeight,
            theme = theme,
            texture = paperTexture,
            seed = paperSeed,
        )

        // 2. Header
        val centerX = RECEIPT_WIDTH / 2f
        var y = topOffset + 80f
        printer.drawText(canvas, data.headerTitle, centerX, y, titlePaint, "title")
        y += 48f
        val ellipsizedSub = TextUtils.ellipsize(data.subtitle, subtitlePaint, contentWidth, TextUtils.TruncateAt.END).toString()
        printer.drawText(canvas, ellipsizedSub, centerX, y, subtitlePaint, "subtitle")
        y += 50f
        val orderLine = TextUtils.ellipsize(
            "ORDER #${data.orderNumber} FOR ${data.cardholder}",
            metaPaint,
            contentWidth,
            TextUtils.TruncateAt.END,
        ).toString()
        printer.drawText(canvas, orderLine, H_PAD, y, metaPaint, "order")
        y += 36f
        printer.drawText(canvas, data.dateText, H_PAD, y, metaPaint, "date")
        y += 24f
        printer.drawDottedRule(canvas, H_PAD, RECEIPT_WIDTH - H_PAD, y, dividerPaint)

        // 3. Column header
        y += 38f
        val qtyX = H_PAD
        val itemX = H_PAD + 82f
        val amtX = RECEIPT_WIDTH - H_PAD
        val colInk = printer.ink("column-header")
        printer.drawText(canvas, "QTY", qtyX, y, colHeaderPaint, colInk)
        printer.drawText(canvas, "ITEM", itemX, y, colHeaderPaint, colInk)
        val colRight = TextPaint(colHeaderPaint).apply { textAlign = Paint.Align.RIGHT }
        printer.drawText(canvas, "AMT", amtX, y, colRight, colInk)
        y += 16f
        printer.drawDottedRule(canvas, H_PAD, RECEIPT_WIDTH - H_PAD, y, dividerPaint)

        // 4. Compact inline rows: `01  TITLE - ARTIST          3:15`
        y += if (compactRows) 36f else 42f
        if (data.rows.isEmpty()) {
            val emptyPaint = TextPaint(metaPaint).apply { textAlign = Paint.Align.CENTER }
            printer.drawText(canvas, "NO ITEMS", centerX, y + 8f, emptyPaint, "empty")
            y += rowHeight
        } else {
            for (row in data.rows) {
                val amountWidth = rowAmountPaint.measureText(row.amount)
                val maxItemWidth = (amtX - itemX - amountWidth - 24f).coerceAtLeast(140f)
                val qtyText = String.format(Locale.US, "%02d", row.index)
                val rawInline = buildString {
                    append(row.title.uppercase(Locale.ROOT))
                    val sub = row.subtitle?.trim().orEmpty()
                    if (sub.isNotEmpty()) {
                        append(" - ")
                        append(sub.uppercase(Locale.ROOT))
                    }
                }
                val itemText = TextUtils.ellipsize(
                    rawInline,
                    rowPaint,
                    maxItemWidth,
                    TextUtils.TruncateAt.END,
                ).toString()

                val rowInk = printer.ink("row", row.index)
                printer.drawText(canvas, qtyText, qtyX, y, rowPaint, rowInk)
                printer.drawText(canvas, itemText, itemX, y, rowPaint, rowInk)
                printer.drawText(canvas, row.amount, amtX, y, rowAmountPaint, rowInk)
                y += rowHeight
            }
            if (hasOmitted) {
                val morePaint = TextPaint(metaPaint).apply { textAlign = Paint.Align.CENTER }
                printer.drawText(canvas, "+ ${data.omittedCount} MORE TRACKS", centerX, y + 2f, morePaint, "omitted")
                y += omittedHeight
            }
        }

        // 5. Totals
        printer.drawDottedRule(canvas, H_PAD, RECEIPT_WIDTH - H_PAD, y, dividerPaint)
        y += 42f
        val metaRight = TextPaint(metaPaint).apply { textAlign = Paint.Align.RIGHT }
        val totalRight = TextPaint(totalPaint).apply { textAlign = Paint.Align.RIGHT }
        val countInk = printer.ink("item-count")
        printer.drawText(canvas, "ITEM COUNT:", H_PAD, y, metaPaint, countInk)
        printer.drawText(canvas, data.totalItems.toString(), amtX, y, metaRight, countInk)
        y += 46f
        val totalInk = printer.ink("total")
        printer.drawText(canvas, "${data.totalLabel}:", H_PAD, y, totalPaint, totalInk)
        printer.drawText(canvas, data.totalAmount, amtX, y, totalRight, totalInk)
        y += 24f
        printer.drawDottedRule(canvas, H_PAD, RECEIPT_WIDTH - H_PAD, y, dividerPaint)

        // 6. Optional DAC / Output line
        if (hasDac) {
            y += 40f
            val dacValuePaint = TextPaint(colHeaderPaint).apply {
                textSize = 27f
                textAlign = Paint.Align.RIGHT
            }
            val label = "DAC / OUTPUT:"
            val labelWidth = colHeaderPaint.measureText(label)
            val maxDacW = (contentWidth - labelWidth - 20f).coerceAtLeast(160f)
            val dacValue = TextUtils.ellipsize(
                data.dacLabel!!.uppercase(Locale.ROOT),
                dacValuePaint,
                maxDacW,
                TextUtils.TruncateAt.END,
            ).toString()
            val dacInk = printer.ink("dac")
            printer.drawText(canvas, label, H_PAD, y, colHeaderPaint, dacInk)
            printer.drawText(canvas, dacValue, amtX, y, dacValuePaint, dacInk)
            y += 24f
            printer.drawDottedRule(canvas, H_PAD, RECEIPT_WIDTH - H_PAD, y, dividerPaint)
        }

        // 7. Footer + barcode
        y += 40f
        val cardholderLine = TextUtils.ellipsize(
            "CARDHOLDER: ${data.cardholder}",
            metaPaint,
            contentWidth,
            TextUtils.TruncateAt.END,
        ).toString()
        printer.drawText(canvas, cardholderLine, H_PAD, y, metaPaint, "cardholder")
        y += 34f
        printer.drawText(canvas, "AUTH CODE:  ${data.authCode}", H_PAD, y, metaPaint, "auth")
        y += 36f
        val barcodeH = 82f
        drawBarcode(
            canvas = canvas,
            left = H_PAD + 48f,
            top = y,
            width = contentWidth - 96f,
            height = barcodeH,
            color = palette.inkPrimary,
            xfermode = multiplyInk,
            seed = data.barcodeSeed,
            ink = printer.ink("barcode"),
        )
        y += barcodeH + 34f
        val footerCenter = TextPaint(metaPaint).apply {
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.06f
        }
        printer.drawText(canvas, "THANK YOU FOR LISTENING · RECHORD", centerX, y, footerCenter, "footer")

        // 8. Thermal wear sits over every ink element so text, rules and barcode fade together
        drawReceiptPrintWear(
            canvas = canvas,
            width = RECEIPT_WIDTH,
            height = totalHeight,
            palette = palette,
            seed = paperSeed,
        )
    } finally {
        paperTexture?.recycle()
    }
    return bitmap
}

private fun drawBarcode(
    canvas: Canvas,
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    color: Int,
    xfermode: PorterDuffXfermode,
    seed: String,
    ink: PrintInk,
) {
    val rng = Random(seed.hashCode() xor 0x5A3C19)
    val paint = Paint().apply {
        this.color = color
        this.xfermode = xfermode
        this.alpha = (255 * ink.alpha).toInt().coerceIn(1, 255)
    }
    var x = left + ink.offsetX
    val y = top + ink.offsetY
    val bottom = y + height
    val end = x + width
    canvas.drawRect(x, y, x + 5f, bottom, paint)
    x += 9f
    canvas.drawRect(x, y, x + 5f, bottom, paint)
    x += 12f
    while (x < end - 24f) {
        val barW = when (rng.nextInt(4)) {
            0 -> 3f
            1 -> 5f
            2 -> 8f
            else -> 11f
        }
        val gapW = when (rng.nextInt(3)) {
            0 -> 4f
            1 -> 7f
            else -> 10f
        }
        val drawEnd = (x + barW).coerceAtMost(end - 22f)
        if (drawEnd > x) {
            canvas.drawRect(x, y, drawEnd, bottom, paint)
        }
        x += barW + gapW
    }
    canvas.drawRect(end - 16f, y, end - 11f, bottom, paint)
    canvas.drawRect(end - 7f, y, end - 2f, bottom, paint)
}
