package com.music.bitchord

import com.music.bitchord.data.skin.SkinFiles
import com.music.bitchord.data.skin.SkinPackage
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SkinFilesTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var files: SkinFiles

    @Before
    fun setUp() {
        root = File(temp.root, "skins")
        files = SkinFiles(root)
    }

    private fun skin(id: String, picture: ByteArray? = null): SkinPackage {
        val background = if (picture == null) "" else ""","background":{"image":"img/bg.webp"}"""
        val json = """{"id":"$id","dark":{}$background}""".toByteArray()
        return SkinPackage(
            SkinPackage.parseSpec(json),
            json,
            if (picture == null) emptyMap() else mapOf("img/bg.webp" to picture),
        )
    }

    @Test
    fun `an installed skin is listed with everything it carries`() {
        files.install(skin("test.one", byteArrayOf(1, 2, 3)))

        assertEquals(listOf("test.one"), files.ids())
        assertArrayEquals(byteArrayOf(1, 2, 3), File(files.folder("test.one"), "img/bg.webp").readBytes())
    }

    @Test
    fun `a new copy replaces the old one whole`() {
        files.install(skin("test.one", byteArrayOf(1)))
        files.install(skin("test.one"))

        assertEquals(listOf("test.one"), files.ids())
        assertFalse(File(files.folder("test.one"), "img").exists())
        assertEquals(listOf("test.one"), root.list()!!.toList())
    }

    @Test
    fun `an install that never finished is cleared away`() {
        File(root, ".tmp-123").mkdirs()
        File(root, ".tmp-123/skin.json").writeText("{}")

        files.recover()

        assertTrue(files.ids().isEmpty())
        assertTrue(root.list()!!.isEmpty())
    }

    @Test
    fun `the old copy comes back when its replacement never landed`() {
        files.install(skin("test.one"))
        assertTrue(File(root, "test.one").renameTo(File(root, ".old-test.one")))

        files.recover()

        assertEquals(listOf("test.one"), files.ids())
    }

    @Test
    fun `the old copy goes once its replacement is in place`() {
        files.install(skin("test.one"))
        File(root, ".old-test.one").mkdirs()

        files.recover()

        assertEquals(listOf("test.one"), root.list()!!.toList())
    }

    @Test
    fun `removing one skin leaves the others`() {
        files.install(skin("test.one"))
        files.install(skin("test.two"))

        files.remove("test.one")

        assertEquals(listOf("test.two"), files.ids())
    }

    @Test
    fun `an id that points outside the folder is never followed`() {
        root.mkdirs()
        val outside = File(temp.root, "skin.json").apply { writeText("{}") }

        assertNull(files.folder(".."))
        files.remove("..")

        assertTrue(outside.exists())
    }
}
