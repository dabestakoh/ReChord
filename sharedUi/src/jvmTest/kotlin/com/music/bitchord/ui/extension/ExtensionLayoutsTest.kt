package com.music.bitchord.ui.extension

import androidx.compose.runtime.Composable
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.ui.player.at
import com.music.bitchord.ui.player.layoutChoices
import com.music.bitchord.ui.player.pageOf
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

    private fun entry(id: String, name: String = id, replaces: NowPlayingLayout? = null) = ExtensionLayouts.Entry(
        key = ExtensionLayouts.keyOf("a.b", id), name = name, seeksOnStage = false, layout = Empty,
        preview = { _, _ -> null }, onShowing = {}, replaces = replaces,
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
}
