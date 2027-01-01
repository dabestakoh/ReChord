package com.music.bitchord.ui.extension

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.ui.player.at
import com.music.bitchord.ui.player.extensionPictureSignature
import com.music.bitchord.ui.player.layoutChoices
import com.music.bitchord.ui.player.layoutPreviewSlot
import com.music.bitchord.ui.player.layouts.extension.ExtensionPicture
import com.music.bitchord.ui.player.pageOf
import com.music.bitchord.ui.player.previewSlot
import com.rechord.extension.PlayerGraphics
import com.rechord.extension.PlayerLayout
import com.rechord.extension.PlayerLayoutScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionLayoutsTest {
    private object Empty : PlayerLayout {
        override val id = "empty"
        override val name = "Empty"

        @Composable
        override fun Stage(player: PlayerLayoutScope) = Unit
    }

    /** A real one needs the native drawing library. */
    private object Picture : ImageBitmap {
        override val width = 1
        override val height = 1
        override val colorSpace = ColorSpaces.Srgb
        override val hasAlpha = true
        override val config = ImageBitmapConfig.Argb8888
        override fun readPixels(
            buffer: IntArray, startX: Int, startY: Int, width: Int, height: Int, bufferOffset: Int, stride: Int,
        ) = Unit
        override fun prepareToDraw() = Unit
    }

    private class Graphics(override val shadows: Boolean = true, override val maxFps: Int = 60) : PlayerGraphics {
        override val blur = true
        override val detailedTextures = true
    }

    private fun entry(
        id: String, name: String = id, replaces: NowPlayingLayout? = null,
        extension: String = "a.b", build: String = "1", hasAppearance: Boolean = false,
    ) = ExtensionLayouts.Entry(
        key = ExtensionLayouts.keyOf(extension, id), name = name, seeksOnStage = false, layout = Empty,
        preview = { _, _ -> null }, onShowing = {}, replaces = replaces,
        build = build, hasAppearance = hasAppearance,
    )

    @Test fun `a layout is there until its registration is closed`() {
        val entry = entry("one")
        val added = ExtensionLayouts.add(entry)
        assertSame(entry, ExtensionLayouts.entries.value["a.b/one"])
        assertThrows(IllegalArgumentException::class.java) { ExtensionLayouts.add(entry("one")) }
        added.close()
        assertTrue(ExtensionLayouts.entries.value.isEmpty())
    }

    @Test fun `closing an old registration leaves the new one`() {
        val old = ExtensionLayouts.add(entry("one"))
        old.close()
        val entry = entry("one")
        val new = ExtensionLayouts.add(entry)
        old.close()
        assertSame(entry, ExtensionLayouts.entries.value["a.b/one"])
        new.close()
    }

    @Test fun `an id has to be one that can be saved`() {
        for (bad in listOf("", "Ring", "a/b", "a b", "a".repeat(41))) {
            assertThrows(bad, IllegalArgumentException::class.java) { ExtensionLayouts.keyOf("a.b", bad) }
        }
        assertTrue(ExtensionLayouts.isKey(ExtensionLayouts.keyOf("com.example.layout", "ring_2-b")))
        for (bad in listOf("", "ring", "/ring", "a.b/", "a.b/Ring", "a.b/c/d")) assertFalse(bad, ExtensionLayouts.isKey(bad))
    }

    @Test fun `the picker has the built-in layouts first, then the others by name`() {
        val choices = layoutChoices(listOf(entry("one", "Zebra"), entry("two", "apple")))
        assertEquals(NowPlayingLayout.builtIn, choices.dropLast(2).map { it.layout })
        assertTrue(choices.dropLast(2).all { it.extensionKey == null })
        assertEquals(listOf("a.b/two", "a.b/one"), choices.takeLast(2).map { it.extensionKey })
    }

    @Test fun `the picker opens at the choice, and stays in range when an extension goes`() {
        val choices = layoutChoices(listOf(entry("one")))
        assertEquals(NowPlayingLayout.VINYL, choices.at(choices.pageOf(NowPlayingLayout.VINYL, null)).layout)
        val page = choices.pageOf(NowPlayingLayout.EXTENSION, entry("one"))
        assertEquals("a.b/one", choices.at(page).extensionKey)
        assertEquals(0, choices.pageOf(NowPlayingLayout.EXTENSION, entry("gone")))
        assertNull(layoutChoices(emptyList()).at(page).extensionKey)
    }

    @Test fun `of several in place of one layout the last added is shown`() {
        val vinyl = NowPlayingLayout.VINYL
        fun shown() = ExtensionLayouts.replacements.value.inPlaceOf(vinyl)
        val first = entry("one", replaces = vinyl)
        val second = entry("two", replaces = vinyl)
        val added = listOf(first, second).map(ExtensionLayouts::add)
        assertSame(second, shown())
        assertNull(ExtensionLayouts.replacements.value.inPlaceOf(NowPlayingLayout.POSTER))
        assertTrue(ExtensionLayouts.entries.value.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { ExtensionLayouts.add(entry("one", replaces = vinyl)) }
        added[1].close()
        assertSame(first, shown())
        added[0].close()
        assertNull(shown())
    }

    @Test fun `a replaced layout keeps its place in the picker`() {
        val ring = entry("ring", replaces = NowPlayingLayout.VINYL)
        val choices = layoutChoices(emptyList(), listOf(ring))
        assertEquals(NowPlayingLayout.builtIn, choices.map { it.layout })
        assertEquals(listOf(NowPlayingLayout.VINYL), choices.filter { it.isReplaced }.map { it.layout })
        assertTrue(choices.all { it.extensionKey == null })
        assertEquals(NowPlayingLayout.VINYL, choices.at(choices.pageOf(NowPlayingLayout.EXTENSION, ring)).layout)
    }

    @Test fun `a layout has a drawable and no page of its own unless it says so`() {
        assertNull(Empty.pictureKey)
        assertFalse(Empty.hasAppearance)
        assertNull(entry("one").pictureKey())
        assertFalse(entry("one").hasAppearance)
    }

    @Test fun `a kept picture is of one extension, version, look and quality`() {
        fun signature(entry: ExtensionLayouts.Entry = entry("one"), key: String = "gold", graphics: Graphics = Graphics()) =
            extensionPictureSignature(entry, key, graphics)
        assertEquals(signature(), signature())
        // How fast it moves can't be seen in a picture.
        assertEquals(signature(), signature(graphics = Graphics(maxFps = 30)))
        val others = listOf(
            signature(entry("two")), signature(entry("one", extension = "c.d")), signature(entry("one", build = "2")),
            signature(key = "black"), signature(graphics = Graphics(shadows = false)),
        )
        assertEquals(others.size + 1, (others + signature()).toSet().size)
    }

    @Test fun `extensions never share the place of their last picture`() {
        val layout = NowPlayingLayout.EXTENSION
        val slots = listOf(
            previewSlot(layout, entry("one"), false),
            previewSlot(layout, entry("one"), true),
            previewSlot(layout, entry("two"), false),
            previewSlot(layout, entry("one", extension = "c.d"), false),
            previewSlot(layout, entry("one", replaces = NowPlayingLayout.VINYL), false),
            previewSlot(NowPlayingLayout.VINYL, null, false),
        )
        assertEquals(slots.size, slots.toSet().size)
        assertEquals(layoutPreviewSlot(NowPlayingLayout.VINYL, false), slots.last())
    }

    @Test fun `no picture shows the drawable, and one without its cover isn't kept`() {
        val picture = ExtensionPicture()
        assertFalse(picture.missing || picture.complete)
        picture.given(Picture, whole = false)
        assertFalse(picture.missing || picture.complete)
        picture.given(Picture, whole = true)
        assertTrue(picture.complete)
        picture.asking()
        assertFalse(picture.complete)
        picture.given(null, whole = true)
        assertTrue(picture.missing)
        assertFalse(picture.complete)
    }

    @Test fun `the appearance row is for the extension's layout on the card`() {
        val plain = entry("plain")
        val own = entry("own", hasAppearance = true)
        val inPlace = entry("vinyl", replaces = NowPlayingLayout.VINYL, hasAppearance = true)
        val choices = layoutChoices(listOf(plain, own), listOf(inPlace))
        assertEquals(listOf("a.b/vinyl", "a.b/own"), choices.mapNotNull { it.appearanceKey })
        assertEquals(NowPlayingLayout.VINYL, choices.first { it.appearanceKey == "a.b/vinyl" }.layout)
    }

    @Test fun `a layout is found by its key wherever it is shown`() {
        val own = entry("one")
        val inPlace = entry("two", replaces = NowPlayingLayout.VINYL)
        val entries = mapOf(own.key to own)
        assertSame(own, ExtensionLayouts.find("a.b/one", entries, listOf(inPlace)))
        assertSame(inPlace, ExtensionLayouts.find("a.b/two", entries, listOf(inPlace)))
        assertNull(ExtensionLayouts.find("a.b/three", entries, listOf(inPlace)))
    }
}
