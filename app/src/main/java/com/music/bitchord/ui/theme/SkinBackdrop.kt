package com.music.bitchord.ui.theme

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.music.bitchord.data.skin.ActiveSkin
import com.music.bitchord.ui.components.boxBlurPixels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The skin's background picture, held once for every page that paints it. Blurred and dimmed as it is loaded, so
 * drawing it afterwards is a single opaque bitmap however many pages are stacked up.
 */
object SkinBackdrop {
    private const val MAX_PIXELS = 4_000_000
    private const val MAX_PIXELS_LOW_RAM = 1_500_000
    private const val MAX_SIDE = 4096
    private const val BLUR_PASSES = 3

    /** Everything the baked picture depends on. */
    data class Key(val file: File, val stamp: Long, val dim: Float, val blur: Float, val page: Color)

    private class Baked(val key: Key, val image: ImageBitmap)

    private var baked by mutableStateOf<Baked?>(null)

    fun keyFor(skin: ActiveSkin?, page: Color): Key? =
        skin?.background?.let { Key(it, skin.stamp, skin.dim, skin.blur, page) }

    /** The picture for [key], or null until [load] has made it. */
    fun image(key: Key?): ImageBitmap? = baked?.takeIf { it.key == key }?.image

    /** Makes [key]'s picture, or lets go of the last one for null. A file that won't decode leaves the plain page. */
    suspend fun load(context: Context, key: Key?) {
        if (baked?.key == key) return
        baked = key?.let { withContext(Dispatchers.Default) { runCatching { bake(context, it) }.getOrNull() } }
            ?.let { Baked(key, it) }
    }

    /** Whoever is on screen loads it again. */
    fun trimMemory() {
        baked = null
    }

    private fun bake(context: Context, key: Key): ImageBitmap? {
        val path = key.file.path
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val metrics = context.resources.displayMetrics
        val lowRam = context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
        // Enough to fill the screen whichever way up it is held, within what the picture may cost in memory.
        val long = maxOf(metrics.widthPixels, metrics.heightPixels).toFloat()
        val fill = long / minOf(bounds.outWidth, bounds.outHeight)
        val budget = sqrt((if (lowRam) MAX_PIXELS_LOW_RAM else MAX_PIXELS) / (bounds.outWidth.toFloat() * bounds.outHeight))
        val side = MAX_SIDE.toFloat() / maxOf(bounds.outWidth, bounds.outHeight)
        val blurPx = key.blur * metrics.density
        // A blur hides the detail a smaller picture is missing, and costs that much less to make.
        val shrink = (blurPx / 8f).coerceAtLeast(1f)
        val scale = minOf(1f, fill, budget, side)
        val width = (bounds.outWidth * scale / shrink).roundToInt().coerceAtLeast(1)
        val height = (bounds.outHeight * scale / shrink).roundToInt().coerceAtLeast(1)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= width && bounds.outHeight / (sample * 2) >= height) sample *= 2
        val decoded = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null

        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        // Under a picture with see-through parts, the page's own colour.
        canvas.drawColor(key.page.toArgb())
        val scaled = Bitmap.createScaledBitmap(decoded, width, height, true)
        canvas.drawBitmap(scaled, 0f, 0f, null)
        if (blurPx >= 1f) {
            val radius = (blurPx / shrink / 2f).roundToInt().coerceAtLeast(1)
            val pixels = IntArray(width * height)
            out.getPixels(pixels, 0, width, 0, 0, width, height)
            repeat(BLUR_PASSES) {
                boxBlurPixels(pixels, width, height, radius, horizontal = true)
                boxBlurPixels(pixels, width, height, radius, horizontal = false)
            }
            out.setPixels(pixels, 0, width, 0, 0, width, height)
        }
        canvas.drawColor(key.page.copy(alpha = key.dim).toArgb())
        return out.asImageBitmap()
    }
}
