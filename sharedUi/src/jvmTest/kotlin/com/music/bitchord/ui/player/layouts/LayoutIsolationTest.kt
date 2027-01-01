package com.music.bitchord.ui.player.layouts

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Keeps every Now Playing layout readable on its own: it may use its own folder and `common`, and nothing else. */
class LayoutIsolationTest {
    private val root = listOf("", "sharedUi/")
        .map { File(it + "src/jvmSharedMain/kotlin/com/music/bitchord/ui/player/layouts") }
        .first { it.isDirectory }
    private val layouts = listOf("standard", "vinyl", "poster", "tapedeck", "speaker", "spectrum", "extension")

    private val comments = Regex("""/\*.*?\*/|//[^\n]*""", RegexOption.DOT_MATCHES_ALL)

    /** A layout's folder, its entry in the setting, or a type or composable that is its own. */
    private val layoutNames: Regex by lazy {
        val declared = Regex("""^(?:internal )?(?:data )?(?:class|object|fun) ([A-Z]\w+)(?![\w.])""", RegexOption.MULTILINE)
        val own = layouts.flatMap { sources(File(root, it)) }
            .flatMap { file -> declared.findAll(file.readText()).map { it.groupValues[1] } }
        val appearances = listOf("VinylAppearance", "TapeDeckAppearance", "SpeakerAppearance", "SpectrumAppearance")
        Regex("""layouts\.(?:${layouts.joinToString("|")})\b|\bNowPlayingLayout\.|\b(?:${(own + appearances).joinToString("|")})\b""")
    }

    /** The first place [code] names one layout, comments aside. */
    private fun namesALayout(code: String): String? = layoutNames.find(code.replace(comments, ""))?.value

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
        for (file in sources(File(root, "common"))) {
            assertEquals("${file.name} is about one layout", null, namesALayout(file.readText()))
        }
    }

    @Test
    fun ordinaryWordsAreNotLayoutNames() {
        for (fine in listOf(
            "val speaker = output.isSpeaker",
            "Icon(Icons.Rounded.SpeakerPhone, null)",
            "VideoSurface(poster = cover)",
            "/** Sits where [SpeakerLayout] once did. */",
            "// see NowPlayingLayout.POSTER",
        )) assertNull(fine, namesALayout(fine))
        for (named in listOf(
            "import com.music.bitchord.ui.player.layouts.vinyl.VinylDisc",
            "if (layout == NowPlayingLayout.POSTER) return",
            "SpeakerLayout(args)",
            "val look: TapeDeckAppearance",
        )) assertNotNull(named, namesALayout(named))
    }

    @Test
    fun filesStayShortEnoughToRead() {
        for (file in sources(root)) {
            val lines = file.readLines().size
            val limit = if (file.parentFile?.name == "standard") 1_300 else 800
            assertTrue("${file.name} has $lines lines (limit $limit)", lines <= limit)
        }
    }
}
