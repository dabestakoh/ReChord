package com.music.bitchord.widget

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.music.bitchord.R
import com.music.bitchord.data.settings.TurntableStyle
import com.music.bitchord.data.settings.VinylAppearance
import com.music.bitchord.data.settings.VinylFinish
import com.music.bitchord.ui.player.TurntableDeck
import com.music.bitchord.ui.player.TurntableLayer
import com.music.bitchord.ui.player.artworkMeshColors
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A record and the light on it. Two pictures, because the light stays put while the record turns. */
internal class RecordArt(val record: Bitmap, val gloss: Bitmap, val hasCover: Boolean)

/** Every picture the vinyl widget is made of, and the sizes they are allowed to be. */
internal object VinylWidgetArt {

    /**
     * How tall the deck's pictures are.
     *
     * One size whatever the widget's, so a resize redraws nothing. Android drops an
     * update whose pictures come to more than one and a half screens, and the deck
     * carries six while a record is being changed, so a small screen gets smaller ones.
     */
    fun deckHeightPx(context: Context): Int {
        val perPicture = budgetBytes(context) * DECK_SHARE / DECK_PICTURES
        return sqrt(perPicture / BYTES_PER_PIXEL / TurntableDeck.ASPECT).roundToInt().coerceIn(120, MAX_DECK_PX)
    }

    fun base(heightPx: Int): Bitmap = cached("base|$heightPx") { layer(TurntableLayer.DECK, heightPx) }

    fun arm(heightPx: Int, down: Boolean): Bitmap =
        cached("arm|$heightPx|$down") { layer(TurntableLayer.ARM, heightPx, armDown = down) }

    /** The cover for a record's label, or null if it can't be had at the moment. Never remembered as missing. */
    suspend fun cover(context: Context, url: String?): Bitmap? = MediaWidgetArt.loadArtwork(context, url, COVER_PX)

    /** A record already drawn with its cover on, if there is one. */
    fun peekRecord(heightPx: Int, record: VinylAppearance, url: String?, trackId: String?): RecordArt? {
        val picture = cache.get(recordKey(heightPx, record, url, trackId)) ?: return null
        return RecordArt(picture, gloss(heightPx, record, hasCover = true), hasCover = true)
    }

    /** Draws a record. Without its [cover] it has a plain label, and is not kept. */
    fun record(heightPx: Int, record: VinylAppearance, url: String?, trackId: String?, cover: Bitmap?): RecordArt {
        val image = cover?.asImageBitmap()
        val palette = image?.let { artworkMeshColors(it).firstOrNull() } ?: NO_COVER
        val draw = {
            TurntableDeck.render(
                setOf(TurntableLayer.RECORD), heightPx, record, palette, seed(url, trackId), image, armOnRecord = false,
            ).asAndroidBitmap()
        }
        val picture = if (cover == null) draw() else cached(recordKey(heightPx, record, url, trackId), draw)
        return RecordArt(picture, gloss(heightPx, record, cover != null), cover != null)
    }

    /** The turntable's body at a widget's own size, in dp. */
    fun plinth(context: Context, widthDp: Float, heightDp: Float, style: TurntableStyle): Bitmap {
        val density = context.resources.displayMetrics.density
        val width = (widthDp * density).coerceAtLeast(1f)
        val height = (heightDp * density).coerceAtLeast(1f)
        // Portrait's and landscape's are sent together.
        val pixels = budgetBytes(context) * (1f - DECK_SHARE) / 2 / BYTES_PER_PIXEL
        val scale = minOf(1f, MAX_PLINTH_PX / maxOf(width, height), sqrt(pixels / (width * height)))
        val w = (width * scale).roundToInt().coerceAtLeast(1)
        val h = (height * scale).roundToInt().coerceAtLeast(1)
        return cached("plinth|$w|$h|${style.material}|${style.texture}|${style.color}") {
            TurntablePlinth.draw(w, h, context.resources.getDimension(R.dimen.widget_corner_radius) * scale, style)
        }
    }

    fun clear() = cache.evictAll()

    private fun gloss(heightPx: Int, record: VinylAppearance, hasCover: Boolean): Bitmap {
        // The one finish whose cover is under the grooves, which lie lighter on it.
        val picture = hasCover && record.finish == VinylFinish.PICTURE_DISC
        return cached("gloss|$heightPx|$picture") {
            TurntableDeck.render(
                setOf(TurntableLayer.GLOSS), heightPx,
                if (picture) VinylAppearance(finish = VinylFinish.PICTURE_DISC) else VinylAppearance(),
                NO_COVER, "", if (picture) BLANK.asImageBitmap() else null, armOnRecord = false,
            ).asAndroidBitmap()
        }
    }

    private fun layer(layer: TurntableLayer, heightPx: Int, armDown: Boolean = false): Bitmap =
        TurntableDeck.render(setOf(layer), heightPx, VinylAppearance(), NO_COVER, "", null, armDown).asAndroidBitmap()

    private fun cached(key: String, draw: () -> Bitmap): Bitmap = cache.get(key) ?: draw().also { cache.put(key, it) }

    private fun recordKey(heightPx: Int, record: VinylAppearance, url: String?, trackId: String?) =
        "record|$heightPx|$record|${seed(url, trackId)}"

    /** Patterned finishes are drawn from this, so an album's records match. */
    private fun seed(url: String?, trackId: String?) = url ?: trackId.orEmpty()

    /** Half of what Android allows, leaving the rest to everything else in the update. */
    private fun budgetBytes(context: Context): Float = context.resources.displayMetrics.let {
        it.widthPixels.toFloat() * it.heightPixels * BYTES_PER_PIXEL * 1.5f / 2f
    }

    private val BLANK: Bitmap by lazy { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }
    private val NO_COVER = Color(0xFF4A4E57)
    private const val BYTES_PER_PIXEL = 4
    private const val DECK_SHARE = 0.65f
    private const val DECK_PICTURES = 6
    private const val MAX_DECK_PX = 480
    private const val MAX_PLINTH_PX = 900f
    private const val COVER_PX = 360

    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
}
