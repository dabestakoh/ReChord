package com.music.bitchord.data

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticLogTest {
    private val folder: File = Files.createTempDirectory("runs").toFile()

    @After
    fun tearDown() {
        folder.deleteRecursively()
        AppDiagnostics.configureRuns(null)
        AppDiagnostics.resetUsbForTest()
    }

    private fun run(build: String = "build 1") = DiagnosticRuns(folder, build)

    @Test
    fun theOldestLinesGoFirstAndEachHasItsTime() {
        val log = DiagnosticLog(2) { "12-27 10:00:00 +1s" }
        listOf("a", "b", "c").forEach { log.add(it) }
        assertEquals(listOf("12-27 10:00:00 +1s b", "12-27 10:00:00 +1s c"), log.lines())
    }

    @Test
    fun aRepeatIsLeftOutOnlyWhenAsked() {
        var time = 0
        val log = DiagnosticLog(5) { "${time++}" }
        log.add("a", skipRepeat = true)
        log.add("a", skipRepeat = true)
        log.add("a")
        assertEquals(2, log.lines().size)
    }

    @Test
    fun whatKeepsHappeningIsLoggedLessOften() {
        assertEquals(listOf(1, 2, 3, 5, 10, 15, 20, 40), (0..40).filter(DiagnosticLog::worthLogging))
        assertEquals(12, (1..1_000).count(DiagnosticLog::worthLogging) - 4)
    }

    @Test
    fun thisRunAndTheTwoBeforeItAreKept() {
        for (name in listOf("one", "two", "three")) run().save(name)
        val now = run()
        now.save("four")
        now.save("four again")
        assertEquals(listOf("three", "two"), now.previous())
    }

    @Test
    fun aRunThatLoggedNothingTakesNoPlace() {
        run().save("one")
        run()
        assertEquals(listOf("one"), run().previous())
    }

    @Test
    fun anotherBuildAndDamagedFilesAreDropped() {
        run("build 1").save("old")
        assertEquals(emptyList<String>(), run("build 2").previous())
        File(folder, "playback-log-0.txt").writeText("")
        assertEquals(emptyList<String>(), run().previous())
    }

    @Test
    fun playbackIsSavedOnceForManyLinesAndAtOnceWhenItIsUrgent() {
        val waiting = mutableListOf<Runnable>()
        val later = AppDiagnostics.runLater
        AppDiagnostics.runLater = { task, _ -> waiting += task }
        AppDiagnostics.runOffThread = { it.run() }
        try {
            AppDiagnostics.configureRuns(run())
            AppDiagnostics.recordPlayback("play")
            AppDiagnostics.recordPlayback("seek")
            assertEquals(1, waiting.size)
            val file = File(folder, "playback-log-0.txt")
            assertFalse(file.exists())
            waiting.single().run()
            assertTrue(file.readText().contains("seek"))
            AppDiagnostics.recordPlayback("pause", urgent = true)
            assertTrue(file.readText().contains("pause"))
        } finally {
            AppDiagnostics.runLater = later
        }
    }

    @Test
    fun memoryLinesNeverPushOutAnError() {
        AppDiagnostics.configureRuns(null)
        AppDiagnostics.record("Playback error 1001", IllegalStateException("/music/secret.flac"))
        repeat(100) { AppDiagnostics.recordMemory("memory $it") }
        repeat(400) { AppDiagnostics.recordPlayback("line $it " + "x".repeat(400)) }
        val text = AppDiagnostics.runText()
        assertTrue(text.contains("Playback error 1001"))
        assertTrue(text.contains("line 399"))
        assertFalse(text.contains("secret"))
        assertTrue(text.length <= DiagnosticRuns.MAX_CHARS)
    }
}
