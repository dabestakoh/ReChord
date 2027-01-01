package com.music.bitchord

import com.music.bitchord.extension.ExtensionCrashGuard
import com.music.bitchord.extension.ExtensionCrashGuard.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExtensionCrashGuardTest {
    @get:Rule val folder = TemporaryFolder()
    private var crashed = true

    /** A new process each time: nothing is carried over but the files. */
    private fun start() = ExtensionCrashGuard(folder.root) { crashed }

    private class Killed : Error()

    @Test fun `a good start owes nothing to the next`() {
        start().run {
            assertEquals(Verdict.Fine, review())
            whileLoading("a.b") {}
            opening()
            settled()
        }
        assertEquals(Verdict.Fine, start().review())
        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }

    @Test fun `dying while one loads blames that one, once`() {
        // The process goes without unwinding, so what `finally` would do never happens.
        folder.newFile("loading").writeText("a.b")
        assertEquals(Verdict.Blame("a.b"), start().review())
        assertEquals(Verdict.Fine, start().review())
    }

    @Test fun `one that throws while loading is not left as the culprit`() {
        assertThrows(Killed::class.java) { start().whileLoading("a.b") { throw Killed() } }
        assertEquals(Verdict.Fine, start().review())
    }

    @Test fun `two crashes in a row while opening turn everything off`() {
        start().run { review(); opening() }
        start().run {
            assertEquals(Verdict.Fine, review())
            opening()
        }
        assertEquals(Verdict.TurnAllOff, start().review())
        assertEquals(Verdict.Fine, start().review())
    }

    @Test fun `a start in the background between two crashes doesn't hide them`() {
        start().run { review(); opening() }
        start().review()
        start().run { review(); opening() }
        assertEquals(Verdict.TurnAllOff, start().review())
    }

    @Test fun `being closed by the user soon after opening is not a crash`() {
        crashed = false
        repeat(5) {
            start().run {
                assertEquals(Verdict.Fine, review())
                opening()
            }
        }
    }

    @Test fun `a good start in between starts the count again`() {
        start().run { review(); opening() }
        start().run { review(); opening(); settled() }
        start().run { review(); opening() }
        assertEquals(Verdict.Fine, start().review())
    }

    @Test fun `a crash whose culprit is known doesn't count against the rest`() {
        start().run { review(); opening() }
        start().run { review(); opening(); forgive() }
        start().run { review(); opening() }
        assertEquals(Verdict.Fine, start().review())
    }

    @Test fun `crashing with a layout on screen blames its extension, once`() {
        start().run { review(); opening(); settled(); drawing("a.b") }
        assertEquals(Verdict.Blame("a.b"), start().review())
        assertEquals(Verdict.Fine, start().review())
        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }

    @Test fun `a layout that left the screen is not to blame`() {
        start().run { review(); drawing("a.b"); notDrawing() }
        assertEquals(Verdict.Fine, start().review())
    }

    @Test fun `ending without a crash with a layout on screen blames nobody`() {
        crashed = false
        start().run { review(); drawing("a.b") }
        assertEquals(Verdict.Fine, start().review())
        crashed = true
        assertEquals(Verdict.Fine, start().review())
    }

    @Test fun `one that was loading is blamed before the one on screen`() {
        start().drawing("a.b")
        folder.newFile("loading").writeText("c.d")
        assertEquals(Verdict.Blame("c.d"), start().review())
        assertEquals(Verdict.Fine, start().review())
    }

    @Test fun `the layout on screen is forgiven when another is to blame`() {
        start().run { review(); drawing("a.b"); forgive() }
        assertEquals(Verdict.Fine, start().review())
    }
}
