package com.music.bitchord.ui.player.layouts

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Keeps every Now Playing layout readable on its own: it may use its own folder and `common`, and nothing else. */
class LayoutIsolationTest {
    private val root = listOf("", "sharedUi/")
        .map { File(it + "src/jvmSharedMain/kotlin/com/music/bitchord/ui/player/layouts") }
        .first { it.isDirectory }
    private val layouts = listOf("vinyl", "poster", "tapedeck", "speaker")

    private fun sources(folder: File) = folder.walkTopDown().filter { it.extension == "kt" }.toList()

    @Test
    fun everyLayoutHasAFolder() {
        val folders = root.listFiles { file -> file.isDirectory }.orEmpty().map { it.name }.toSet()
        assertEquals("Add a new layout's folder to this test", layouts.toSet() + "common", folders)
        for (layout in layouts) assertTrue(layout, sources(File(root, layout)).isNotEmpty())
    }

    @Test
    fun noLayoutUsesAnother() {
        for (layout in layouts) {
            val others = layouts - layout
            for (file in sources(File(root, layout))) {
                val text = file.readText()
                for (other in others) assertTrue("${file.name} uses $other", "layouts.$other" !in text)
            }
        }
    }

    @Test
    fun whatTheyShareNamesNone() {
        val names = Regex("vinyl|tonearm|turntable|poster|tape|reel|speaker", RegexOption.IGNORE_CASE)
        for (file in sources(File(root, "common"))) {
            val found = file.readLines().firstOrNull { names.containsMatchIn(it) }
            assertEquals("${file.name} is about one layout", null, found)
        }
    }

    @Test
    fun filesStayShortEnoughToRead() {
        for (file in sources(root)) {
            val lines = file.readLines().size
            assertTrue("${file.name} has $lines lines", lines <= 800)
        }
    }
}
