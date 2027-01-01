package com.music.bitchord.extension

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.max
import kotlin.math.roundToInt

/** Drawable [id] with its longer side at most about [maxPx], however large the file is. Null when it can't be read. */
internal fun Resources.picture(id: Int, maxPx: Int): ImageBitmap? {
    if (id == 0 || maxPx <= 0) return null
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true; inScaled = false }
        BitmapFactory.decodeResource(this, id, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching drawn(id, maxPx)
        val options = BitmapFactory.Options().apply {
            inScaled = false
            inSampleSize = sampleSize(max(bounds.outWidth, bounds.outHeight), maxPx)
        }
        BitmapFactory.decodeResource(this, id, options)?.asImageBitmap()
    }.getOrNull()
}

/** The power of two to shrink [longerSide] by for it to come out no smaller than [maxPx], and less than twice that. */
internal fun sampleSize(longerSide: Int, maxPx: Int): Int {
    if (maxPx <= 0 || longerSide <= maxPx) return 1
    var size = 1
    while (longerSide / (size * 2) >= maxPx) size *= 2
    return size
}

/** A vector, or anything else that isn't a picture file. */
private fun Resources.drawn(id: Int, maxPx: Int): ImageBitmap? {
    val drawable = getDrawable(id, null) ?: return null
    val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: return null
    val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: return null
    val scale = maxPx.toFloat() / max(width, height)
    val bitmap = Bitmap.createBitmap(
        (width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1),
        Bitmap.Config.ARGB_8888,
    )
    drawable.setBounds(0, 0, bitmap.width, bitmap.height)
    drawable.draw(Canvas(bitmap))
    return bitmap.asImageBitmap()
}
