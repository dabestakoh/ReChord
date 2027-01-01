package com.music.bitchord.extension

import java.io.File

/**
 * Keeps an extension from locking the user out of the app.
 *
 * What is about to be risky is written down before it is tried. If the process
 * then dies, the note is still there at the next start and says what to leave
 * out. This also catches the ways of dying no code gets to see, such as a crash
 * in native code or being closed while frozen.
 */
internal class ExtensionCrashGuard(
    private val folder: File,
    /** Whether the app's last process ended in a crash. True when that can't be told. */
    private val lastRunCrashed: () -> Boolean,
) {
    sealed interface Verdict {
        data object Fine : Verdict
        data class Blame(val id: String) : Verdict

        /** ReChord keeps closing as it opens and nothing says which extension it is. */
        data object TurnAllOff : Verdict
    }

    private val loading = File(folder, "loading")
    private val opening = File(folder, "opening")
    private val crashes = File(folder, "crashes")
    private val drawing = File(folder, "drawing")

    /** What the last run says about this one. Asked once, before anything is loaded. */
    fun review(): Verdict {
        val culprit = loading.takeIf(File::exists)?.readText()
        if (culprit != null) {
            forgive()
            return Verdict.Blame(culprit)
        }
        val drawn = drawing.takeIf(File::exists)?.readText()
        drawing.delete()
        if (drawn != null && lastRunCrashed()) {
            forgive()
            return Verdict.Blame(drawn)
        }
        if (!opening.exists()) return Verdict.Fine
        opening.delete()
        if (!lastRunCrashed()) {
            crashes.delete()
            return Verdict.Fine
        }
        val inARow = (crashes.takeIf(File::exists)?.readText()?.toIntOrNull() ?: 0) + 1
        if (inARow >= CRASHES_ALLOWED) {
            forgive()
            return Verdict.TurnAllOff
        }
        crashes.writeText(inARow.toString())
        return Verdict.Fine
    }

    fun <T> whileLoading(id: String, block: () -> T): T {
        folder.mkdirs()
        loading.writeText(id)
        return try {
            block()
        } finally {
            loading.delete()
        }
    }

    /** What [id] draws is about to be on screen. It is to blame if the app crashes with nothing else to go by. */
    fun drawing(id: String) {
        folder.mkdirs()
        drawing.writeText(id)
    }

    /** It is off the screen again, or the app is. */
    fun notDrawing() {
        drawing.delete()
    }

    /** The first screen is coming up, or extensions were started with one already there. */
    fun opening() {
        folder.mkdirs()
        opening.createNewFile()
    }

    /** Nothing has gone wrong for a while, so this start was a good one. */
    fun settled() {
        opening.delete()
        crashes.delete()
    }

    /** The one to blame is known and turned off, so the next start owes nothing. */
    fun forgive() {
        loading.delete()
        drawing.delete()
        settled()
    }

    companion object {
        const val CRASHES_ALLOWED = 2
    }
}
