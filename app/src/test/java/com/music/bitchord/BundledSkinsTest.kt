package com.music.bitchord

import com.music.bitchord.data.skin.SkinPackage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A bundled skin that didn't pass its own checks would just be missing from the page. */
class BundledSkinsTest {

    private val folders = listOf("app/src/main/assets/skins", "src/main/assets/skins")
        .map(::File).first(File::isDirectory).listFiles()!!.filter(File::isDirectory)

    @Test
    fun `every bundled skin can be used and sits under its own id`() {
        assertTrue(folders.isNotEmpty())
        folders.forEach { folder ->
            val spec = SkinPackage.parseSpec(File(folder, SkinPackage.SPEC_FILE).readBytes())
            assertEquals(folder.name, spec.id)
            // Only skin.json is read out of the app's assets.
            assertTrue("${spec.id} names files", spec.files.isEmpty())
        }
    }

    @Test
    fun `the guide's example is a skin that works`() {
        val guide = listOf("docs/SKINS.md", "../docs/SKINS.md").map(::File).first(File::isFile).readText()
        val example = guide.substringAfter("```json").substringBefore("```")

        val spec = SkinPackage.parseSpec(example.toByteArray())

        assertEquals(listOf("font/Regular.ttf", "font/Bold.ttf", "background.webp"), spec.files)
    }
}
