package com.music.bitchord.data.skin

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SkinPackageTest {
    private val json = """{"id":"test.skin","name":"Test","dark":{"background":"#0B1020"},"background":{"image":"img/bg.webp"}}"""

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun problem(bytes: ByteArray) =
        assertFailsWith<SkinException> { SkinPackage.read(bytes.inputStream()) }.problem

    @Test
    fun `reads the spec and the files it names, and drops the rest`() {
        val image = byteArrayOf(1, 2, 3)
        val skin = SkinPackage.read(
            zip("img/bg.webp" to image, "__MACOSX/._skin.json" to byteArrayOf(9), "skin.json" to json.toByteArray()).inputStream(),
        )
        assertEquals("test.skin", skin.spec.id)
        assertEquals(setOf("img/bg.webp"), skin.files.keys)
        assertContentEquals(image, skin.files["img/bg.webp"])
    }

    @Test
    fun `a missing file is named`() {
        val error = assertFailsWith<SkinException> { SkinPackage.read(zip("skin.json" to json.toByteArray()).inputStream()) }
        assertEquals(SkinProblem.MISSING_FILE, error.problem)
        assertEquals("img/bg.webp", error.detail)
    }

    @Test
    fun `paths out of the folder are refused`() {
        listOf("../evil", "img/../../evil", "/etc/evil", "..\\evil").forEach { name ->
            assertEquals(SkinProblem.NOT_A_SKIN, problem(zip("skin.json" to json.toByteArray(), name to byteArrayOf(1))), name)
        }
        val named = """{"id":"test.skin","dark":{},"background":{"image":"../bg.webp"}}"""
        assertEquals(SkinProblem.MISSING_FILE, problem(zip("skin.json" to named.toByteArray())))
    }

    @Test
    fun `too many entries are refused`() {
        val entries = (0..SkinPackage.MAX_ENTRIES).map { "f$it" to byteArrayOf(1) }.toTypedArray()
        assertEquals(SkinProblem.TOO_LARGE, problem(zip(*entries)))
    }

    @Test
    fun `a small zip that unpacks huge is refused`() {
        val packed = zip("bomb" to ByteArray(SkinPackage.MAX_UNPACKED_BYTES.toInt() + 1))
        check(packed.size < SkinPackage.MAX_PACKED_BYTES)
        assertEquals(SkinProblem.TOO_LARGE, problem(packed))
    }

    @Test
    fun `a zip over the packed limit is refused`() {
        assertEquals(SkinProblem.TOO_LARGE, problem(zip("noise" to Random(1).nextBytes(SkinPackage.MAX_PACKED_BYTES.toInt() + 1024))))
    }

    @Test
    fun `an oversized spec is refused`() {
        assertEquals(SkinProblem.TOO_LARGE, problem(zip("skin.json" to ByteArray(SkinPackage.MAX_SPEC_BYTES.toInt() + 1))))
    }

    @Test
    fun `things that are not skins are refused`() {
        val good = zip("img/bg.webp" to Random(2).nextBytes(4096), "skin.json" to json.toByteArray())
        assertEquals(SkinProblem.NOT_A_SKIN, problem(ByteArray(0)))
        assertEquals(SkinProblem.NOT_A_SKIN, problem("hello".toByteArray()))
        assertEquals(SkinProblem.NOT_A_SKIN, problem(good.copyOf(2000)))
        assertEquals(SkinProblem.NOT_A_SKIN, problem(zip("skin.json" to "{".toByteArray())))
        assertEquals(SkinProblem.NOT_A_SKIN, problem(zip("skin.json" to "[]".toByteArray())))
        assertEquals(SkinProblem.NOT_A_SKIN, problem(zip("other.json" to json.toByteArray())))
    }
}
