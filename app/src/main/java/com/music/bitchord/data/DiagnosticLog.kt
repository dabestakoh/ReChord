package com.music.bitchord.data

import java.io.File

/** The last [maxLines] lines of one kind, each with its time in front. */
internal class DiagnosticLog(private val maxLines: Int, private val stamp: () -> String) {
    private val lines = ArrayDeque<String>()
    private var last: String? = null

    /** With [skipRepeat], a line equal to the one before it is not written again. */
    fun add(text: String, skipRepeat: Boolean = false) {
        synchronized(lines) {
            if (skipRepeat && last == text) return
            last = text
            if (lines.size == maxLines) lines.removeFirst()
            lines.addLast("${stamp()} $text")
        }
    }

    fun lines(): List<String> = synchronized(lines) { lines.toList() }

    fun clear() = synchronized(lines) {
        lines.clear()
        last = null
    }

    companion object {
        /** Something that keeps happening is logged ever less often, so it cannot fill the log. */
        fun worthLogging(count: Int): Boolean = when {
            count <= 3 -> count > 0
            count <= 20 -> count % 5 == 0
            count <= 100 -> count % 20 == 0
            else -> count % 200 == 0
        }
    }
}

/**
 * The saved log of this run of the app and of the [KEPT] before it, one file each. A run that logs
 * nothing takes no place, so background starts do not push out the run that matters.
 */
internal class DiagnosticRuns(private val directory: File, private val build: String) {
    private var started = false

    private fun file(age: Int) = File(directory, "playback-log-$age.txt")

    @Synchronized
    fun save(text: String) {
        runCatching {
            if (!started) {
                started = true
                file(KEPT).delete()
                for (age in KEPT - 1 downTo 0) file(age).takeIf(File::exists)?.renameTo(file(age + 1))
            }
            val target = file(0)
            val temp = File(directory, target.name + ".tmp")
            temp.writeText("$build\n" + text.take(MAX_CHARS), Charsets.UTF_8)
            if (!temp.renameTo(target)) {
                target.delete()
                temp.renameTo(target)
            }
        }
    }

    /** Earlier runs of this same build, newest first. Those of another build are removed. */
    @Synchronized
    fun previous(): List<String> {
        val ages = if (started) 1..KEPT else 0 until KEPT
        return ages.mapNotNull { age ->
            val file = file(age)
            val text = runCatching { file.takeIf(File::exists)?.readText(Charsets.UTF_8) }.getOrNull()
                ?: return@mapNotNull null
            if (text.substringBefore('\n') != build) {
                file.delete()
                null
            } else {
                text.substringAfter('\n', "").trim().takeIf(String::isNotEmpty)
            }
        }
    }

    companion object {
        const val KEPT = 2
        const val MAX_CHARS = 64 * 1024
    }
}
