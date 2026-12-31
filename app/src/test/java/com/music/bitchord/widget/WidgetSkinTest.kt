package com.music.bitchord.widget

import com.music.bitchord.R
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.ui.player.WidgetSkinForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class WidgetSkinTest {

    @Test
    fun `layout selection picks correct RemoteViews across all four size classes and five skins`() {
        assertEquals(R.layout.widget_media_wide_split, MediaWidget.layoutResFor(WidgetSizeClass.WIDE, NowPlayingLayout.VINYL))
        assertEquals(R.layout.widget_media_wide_split, MediaWidget.layoutResFor(WidgetSizeClass.WIDE, NowPlayingLayout.POSTER))
        assertEquals(R.layout.widget_media_wide_split, MediaWidget.layoutResFor(WidgetSizeClass.WIDE, NowPlayingLayout.SPEAKER))
        assertEquals(R.layout.widget_media_wide, MediaWidget.layoutResFor(WidgetSizeClass.WIDE, NowPlayingLayout.DEFAULT))
        assertEquals(R.layout.widget_media_wide, MediaWidget.layoutResFor(WidgetSizeClass.WIDE, NowPlayingLayout.TAPE_DECK))

        for (skin in NowPlayingLayout.builtIn) {
            assertEquals(R.layout.widget_media_pill, MediaWidget.layoutResFor(WidgetSizeClass.PILL, skin))
            assertEquals(R.layout.widget_media_compact, MediaWidget.layoutResFor(WidgetSizeClass.COMPACT, skin))
            assertEquals(R.layout.widget_media_large, MediaWidget.layoutResFor(WidgetSizeClass.LARGE, skin))
        }
    }

    @Test
    fun `sizeClassFor classifies 4x1 2x2 4x2 4x3 and 4x4 across compact phones tall launchers and tablets`() {
        // Compact 4-column phone (70n - 30 dp)
        assertEquals(WidgetSizeClass.PILL, MediaWidget.sizeClassFor(widthDp = 250, heightDp = 64))
        assertEquals(WidgetSizeClass.COMPACT, MediaWidget.sizeClassFor(widthDp = 110, heightDp = 56))
        assertEquals(WidgetSizeClass.COMPACT, MediaWidget.sizeClassFor(widthDp = 110, heightDp = 110))
        assertEquals(WidgetSizeClass.WIDE, MediaWidget.sizeClassFor(widthDp = 250, heightDp = 110))
        assertEquals(WidgetSizeClass.WIDE, MediaWidget.sizeClassFor(widthDp = 280, heightDp = 110))
        assertEquals(WidgetSizeClass.LARGE, MediaWidget.sizeClassFor(widthDp = 215, heightDp = 180))
        assertEquals(WidgetSizeClass.LARGE, MediaWidget.sizeClassFor(widthDp = 250, heightDp = 180))
        assertEquals(WidgetSizeClass.LARGE, MediaWidget.sizeClassFor(widthDp = 250, heightDp = 250))

        // Tall 5-column Pixel Launcher (rechord_api36: ~355dp wide for 4 cols, ~112dp per row)
        assertEquals(WidgetSizeClass.PILL, MediaWidget.sizeClassFor(widthDp = 355, heightDp = 105))
        assertEquals(WidgetSizeClass.PILL, MediaWidget.sizeClassFor(widthDp = 355, heightDp = 112))
        assertEquals(WidgetSizeClass.COMPACT, MediaWidget.sizeClassFor(widthDp = 175, heightDp = 224))
        assertEquals(WidgetSizeClass.WIDE, MediaWidget.sizeClassFor(widthDp = 355, heightDp = 224))
        assertEquals(WidgetSizeClass.LARGE, MediaWidget.sizeClassFor(widthDp = 355, heightDp = 336))
        assertEquals(WidgetSizeClass.LARGE, MediaWidget.sizeClassFor(widthDp = 355, heightDp = 448))

        // Narrow tall 2×3 never squeezes 5 horizontal buttons into 2 columns
        assertEquals(WidgetSizeClass.COMPACT, MediaWidget.sizeClassFor(widthDp = 160, heightDp = 336))

        // Tablet wide vs full showcase
        assertEquals(WidgetSizeClass.WIDE, MediaWidget.sizeClassFor(widthDp = 480, heightDp = 200))
        assertEquals(WidgetSizeClass.LARGE, MediaWidget.sizeClassFor(widthDp = 480, heightDp = 420))
    }

    @Test
    fun `pill body plus disc caps stay strictly below Binder IPC budget and blur routing matches themes`() {
        assertTrue(
            MediaWidgetArt.MAX_PILL_BODY_BYTES + MediaWidgetArt.MAX_PILL_DISC_BYTES <= MediaWidgetArt.MAX_WIDGET_BITMAP_BYTES,
        )
        assertTrue(MediaWidgetArt.shouldBlurBackdrop(PlayerTheme.SIMPLE, isMonochrome = false))
        assertTrue(MediaWidgetArt.shouldBlurBackdrop(PlayerTheme.SIMPLE, isMonochrome = true))
        assertTrue(MediaWidgetArt.shouldBlurBackdrop(PlayerTheme.DEFAULT, isMonochrome = false))
        assertEquals(false, MediaWidgetArt.shouldBlurBackdrop(PlayerTheme.DEFAULT, isMonochrome = true))
        assertEquals(false, MediaWidgetArt.shouldBlurBackdrop(PlayerTheme.SOLID, isMonochrome = false))
        assertEquals(false, MediaWidgetArt.shouldBlurBackdrop(PlayerTheme.LEGACY, isMonochrome = false))
    }

    @Test
    fun `binder budget scaler leaves normal widgets untouched and clamps 4x4 and tablet bitmaps`() {
        assertEquals(1f, MediaWidgetArt.scaleForBinderBudget(330, 330), 0.0001f)

        // Large 4×4 square on high-DPI phone (1400×1400 ARGB_8888 = 7.84 MB) must scale under 750 KB
        val largeScale = MediaWidgetArt.scaleForBinderBudget(1400, 1400)
        assertTrue("Expected downscale < 1f for 4x4, got $largeScale", largeScale < 1f)
        val largeSide = (1400 * largeScale).roundToInt()
        assertTrue(largeSide.toLong() * largeSide.toLong() * 4L <= MediaWidgetArt.MAX_WIDGET_BITMAP_BYTES + 16_384)

        // Wide tablet 2400×1200 preserves 2:1 aspect ratio under Binder cap
        val scale = MediaWidgetArt.scaleForBinderBudget(2400, 1200)
        assertTrue("Expected downscale < 1f, got $scale", scale < 1f)
        val scaledW = (2400 * scale).roundToInt()
        val scaledH = (1200 * scale).roundToInt()
        val scaledBytes = scaledW.toLong() * scaledH.toLong() * 4L
        assertTrue(
            "Scaled bitmap ($scaledW x $scaledH = $scaledBytes B) must stay within Binder cap",
            scaledBytes <= MediaWidgetArt.MAX_WIDGET_BITMAP_BYTES + 16_384,
        )
        assertEquals(2.0, scaledW.toDouble() / scaledH.toDouble(), 0.05)

        // Zero or negative dimensions safely return 1f
        assertEquals(1f, MediaWidgetArt.scaleForBinderBudget(0, 100), 0.0001f)
        assertEquals(1f, MediaWidgetArt.scaleForBinderBudget(100, -5), 0.0001f)
    }

    @Test
    fun `WidgetVisualSnapshot maps per-skin PlayerTheme and framing flags into WidgetSkinSpec`() {
        val snap = WidgetVisualSnapshot(
            defaultTheme = PlayerTheme.DEFAULT,
            vinylTheme = PlayerTheme.SIMPLE,
            posterTheme = PlayerTheme.LEGACY,
            tapeDeckTheme = PlayerTheme.SOLID,
            speakerTheme = PlayerTheme.DEFAULT,
            vinylLandscapeFullDisc = true,
            tapeDeckWholeReels = false,
            tapeDeckReelsLevel = true,
        )
        assertEquals(PlayerTheme.SIMPLE, snap.themeFor(NowPlayingLayout.VINYL))
        assertEquals(PlayerTheme.LEGACY, snap.themeFor(NowPlayingLayout.POSTER))
        assertEquals(PlayerTheme.SOLID, snap.themeFor(NowPlayingLayout.TAPE_DECK))
        assertEquals(PlayerTheme.DEFAULT, snap.themeFor(NowPlayingLayout.SPEAKER))

        val spec = snap.toSpec(
            skin = NowPlayingLayout.VINYL,
            form = WidgetSkinForm.LARGE,
            widthPx = 420,
            heightPx = 420,
            bandPx = 180,
            density = 2f,
            isPlaying = true,
            isRtl = false,
        )
        assertEquals(PlayerTheme.SIMPLE, spec.playerTheme)
        assertTrue(spec.vinylLandscapeFullDisc)
        assertEquals(false, spec.tapeDeckWholeReels)
        assertTrue(spec.tapeDeckReelsLevel)
    }

    @Test
    fun `dedicated skin providers bind to matching NowPlayingLayout`() {
        assertEquals(NowPlayingLayout.VINYL, MediaWidgetVinyl().skinForTest())
        assertEquals(NowPlayingLayout.POSTER, MediaWidgetPoster().skinForTest())
        assertEquals(NowPlayingLayout.TAPE_DECK, MediaWidgetTapeDeck().skinForTest())
        assertEquals(NowPlayingLayout.SPEAKER, MediaWidgetSpeaker().skinForTest())
        assertEquals(NowPlayingLayout.DEFAULT, MediaWidgetSquare().skinForTest())
        assertEquals(NowPlayingLayout.DEFAULT, MediaWidgetWide().skinForTest())
    }

    private fun MediaWidget.skinForTest(): NowPlayingLayout {
        val field = MediaWidget::class.java.getDeclaredMethod("getSkin")
        field.isAccessible = true
        return field.invoke(this) as NowPlayingLayout
    }
}
