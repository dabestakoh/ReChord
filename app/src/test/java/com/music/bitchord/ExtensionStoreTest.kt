package com.music.bitchord

import com.music.bitchord.extension.ExtensionPackage
import com.music.bitchord.extension.ExtensionProblem
import com.music.bitchord.extension.ExtensionStore
import com.music.bitchord.extension.InstallException
import com.music.bitchord.extension.InstallProblem
import com.music.bitchord.extension.InstalledExtension
import com.music.bitchord.extension.sampleSize
import com.music.bitchord.extension.sha256
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class ExtensionStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var root: File
    private lateinit var store: ExtensionStore

    @Before fun setUp() {
        root = File(folder.root, "extensions")
        store = ExtensionStore(root)
    }

    private fun item(id: String = "com.example.hello", content: String = "one") = InstalledExtension(
        id = id, name = "Hello", version = "1", entry = "$id.Hello", file = "$content.apk",
        sha256 = content.byteInputStream().sha256(), signers = setOf("aa"),
    )

    private fun install(item: InstalledExtension, content: String = "one") =
        store.install(item, store.stage { it.write(content.toByteArray()) })

    @Test fun `it starts off, and looking leaves nothing behind`() {
        assertFalse(store.isOn)
        assertEquals(emptyList<InstalledExtension>(), store.read())
        assertFalse(root.exists())
    }

    @Test fun `the switch and the list outlive the process`() {
        store.isOn = true
        install(item())
        val again = ExtensionStore(root)
        assertTrue(again.isOn)
        assertEquals(listOf(item()), again.read())
        again.isOn = false
        assertFalse(ExtensionStore(root).isOn)
        assertEquals(listOf(item()), again.read())
    }

    @Test fun `an update takes the place of the old file and keeps what was saved`() {
        install(item())
        File(store.dataDir("com.example.hello"), "saved").writeText("mine")
        val next = item(content = "two").copy(version = "2")
        install(next, "two")
        assertEquals(listOf(next), store.read())
        assertEquals("two", store.file(next).readText())
        assertFalse(store.file(item()).exists())
        assertEquals("mine", File(store.dataDir("com.example.hello"), "saved").readText())
    }

    @Test fun `installed code can't be written to`() {
        install(item())
        assertFalse(store.file(item()).canWrite())
        assertEquals(item().sha256, store.file(item()).sha256())
    }

    @Test fun `adding one again replaces a file that was changed`() {
        install(item())
        store.file(item()).run { setWritable(true); writeText("changed") }
        install(item())
        assertEquals("one", store.file(item()).readText())
        assertFalse(store.file(item()).canWrite())
    }

    @Test fun `removing one takes its files and leaves the others`() {
        install(item())
        install(item("com.example.other"))
        store.dataDir("com.example.hello")
        store.remove("com.example.hello")
        assertEquals(listOf("com.example.other"), store.read().map { it.id })
        assertFalse(File(root, "com.example.hello").exists())
    }

    @Test fun `a download that fails leaves no file`() {
        assertThrows(IOException::class.java) { store.stage { throw IOException() } }
        assertEquals(0, File(root, "new files").list().orEmpty().size)
    }

    @Test fun `a damaged list reads as empty`() {
        root.mkdirs()
        File(root, "installed.json").writeText("{")
        assertEquals(emptyList<InstalledExtension>(), store.read())
    }

    @Test fun `only one entry changes in an update`() {
        install(item())
        install(item("com.example.other"))
        store.update("com.example.hello") { it.copy(enabled = false, problem = ExtensionProblem.CRASHED) }
        assertEquals(listOf(false, true), store.read().map { it.enabled })
    }

    @Test fun `concurrent updates do not lose entries or collide on temp file`() {
        val ids = (1..8).map { "com.example.ext$it" }
        ids.forEach { install(item(it)) }
        val threads = ids.map { id ->
            Thread {
                repeat(20) {
                    store.update(id) { it.copy(enabled = !it.enabled) }
                }
            }.apply { start() }
        }
        threads.forEach { it.join() }
        val after = store.read().associateBy { it.id }
        assertEquals(ids.toSet(), after.keys)
        ids.forEach { assertTrue(it, after.getValue(it).enabled) }
    }

    @Test fun `a name that could be a path is refused`() {
        listOf("..", "a", "a..b", "a/b.c", "a.b/../c", "a.b\\c", "new files", "1a.b", "").forEach {
            assertFalse(it, ExtensionStore.isUsableId(it))
        }
        assertTrue(ExtensionStore.isUsableId("com.example.Hello_2"))
    }

    private fun checked(
        id: String = "com.example.hello",
        entry: String? = ".Hello",
        api: Int = 1,
        minApp: Int = 0,
        maxApp: Int = Int.MAX_VALUE,
        signers: Set<String> = setOf("aa"),
    ) = ExtensionPackage.checked(id, "Hello", "1", entry, api, minApp, maxApp, signers, appVersion = 92)

    private fun refusal(block: () -> Unit) = assertThrows(InstallException::class.java) { block() }.problem

    @Test fun `what a file says about itself is checked before any of it runs`() {
        assertEquals("com.example.hello.Hello", checked().entry)
        assertEquals("org.other.Start", checked(entry = "org.other.Start").entry)
        assertEquals(InstallProblem.NOT_AN_EXTENSION, refusal { checked(entry = null) })
        assertEquals(InstallProblem.NOT_AN_EXTENSION, refusal { checked(api = 0) })
        assertEquals(InstallProblem.NOT_AN_EXTENSION, refusal { checked(id = "../../x") })
        assertEquals(InstallProblem.UNSIGNED, refusal { checked(signers = emptySet()) })
        checked(api = 1)
        checked(api = 2)
        assertEquals(InstallProblem.TOO_NEW, refusal { checked(api = 3) })
        assertEquals(InstallProblem.WRONG_VERSION, refusal { checked(minApp = 93) })
        assertEquals(InstallProblem.WRONG_VERSION, refusal { checked(maxApp = 91) })
        assertTrue(checked(minApp = 92, maxApp = 92).runsOn(92))
    }

    @Test fun `extension preview sampleSize handles non-positive bounds safely`() {
        assertEquals(1, sampleSize(1024, 0))
        assertEquals(1, sampleSize(1024, -10))
        assertEquals(1, sampleSize(256, 512))
        assertEquals(2, sampleSize(1024, 512))
        assertEquals(4, sampleSize(2048, 512))
    }
}
