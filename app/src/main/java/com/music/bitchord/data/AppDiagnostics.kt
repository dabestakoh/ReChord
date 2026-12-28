package com.music.bitchord.data

import android.app.ActivityManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.util.AtomicFile
import com.music.bitchord.BuildConfig
import com.music.bitchord.playback.AudioRouting
import com.music.bitchord.playback.diagnostics.PhoneFacts
import com.music.bitchord.playback.diagnostics.PlaybackSettingsLog
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Collects bounded diagnostics for an explicit user export or submission. */
internal object AppDiagnostics {
    private const val MAX_EVENTS = 40
    private const val MAX_MEMORY_EVENTS = 12
    private const val MAX_PLAYBACK_EVENTS = 300
    private const val MAX_EVENT_CHARS = 20 * 1024
    private const val SAVE_DELAY_MS = 1_000L
    private const val MAX_FRAMES = 32
    private val events = DiagnosticLog(MAX_EVENTS, ::stamp)
    private val memoryEvents = DiagnosticLog(MAX_MEMORY_EVENTS, ::stamp)
    private val playbackEvents = DiagnosticLog(MAX_PLAYBACK_EVENTS, ::stamp)
    @Volatile private var runs: DiagnosticRuns? = null
    private val savePending = AtomicBoolean()
    private val handlingCrash = AtomicBoolean()

    private const val MAX_USB_EVENTS = 64
    private const val MAX_USB_FILE_CHARS = 16 * 1024
    private const val MAX_FEEDBACK_TRACE_CHARS = 128 * 1024
    internal const val MAX_FULL_REPORT_BYTES = 220_000
    private const val MAX_PLAYBACK_LOG_CHARS = 64_000
    private const val RESERVED_PLAYBACK_LOG_BYTES = 32_000
    private const val MAX_USER_HEADER_BYTES = 6_000

    /** A healthy trace is only kept as a comparison: about the last 50 seconds. */
    private const val MAX_HEALTHY_TRACE_CHARS = 48 * 1024
    private val usbEvents = ArrayDeque<String>()
    private val shownLayouts = HashSet<String>()
    private var pendingOpen: String? = null
    private var pendingLayoutKey: String? = null
    private var pendingLayout: (() -> String)? = null
    private var usbFile: File? = null
    private var previousUsb: String = ""
    private data class RetainedTrace(val json: String, val truncated: Boolean)

    @Volatile private var retainedFeedbackTrace: RetainedTrace? = null
    @Volatile private var retainedFailureFeedbackTrace: RetainedTrace? = null
    @Volatile private var liveFeedbackTraceProvider: (() -> String?)? = null
    private val startMs = System.nanoTime() / 1_000_000
    @Volatile private var snapshot: (() -> String)? = null
    private val writer by lazy {
        Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "usb-diagnostics").apply { isDaemon = true } }
    }

    // Tests run the file write inline.
    internal var runOffThread: (Runnable) -> Unit = { task -> writer.execute(task) }
    internal var runLater: (Runnable, Long) -> Unit = { task, delayMs ->
        writer.schedule(task, delayMs, TimeUnit.MILLISECONDS)
    }
    internal var nowMs: () -> Long = { System.nanoTime() / 1_000_000 }
    private val clockFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss", Locale.ROOT)
    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss XXX", Locale.ROOT)
    private val runStarted = ZonedDateTime.now()

    /** The clock on the listener's phone, and the seconds since the app started. */
    private fun stamp(): String =
        "${clockFormat.format(ZonedDateTime.now())} +${(nowMs() - startMs) / 1000}s"

    fun install(context: Context) {
        dropStaleCrash(File(context.noBackupFilesDir, "last-app-crash.txt"), reportHeader().lineSequence().first())
        val crash = crashFile(context)
        configureUsbStore(File(context.noBackupFilesDir, "usb-events.txt"))
        runs = DiagnosticRuns(context.noBackupFilesDir, currentBuildHeaderLine())
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                if (handlingCrash.compareAndSet(false, true)) {
                    runCatching {
                        playbackEvents.add("app crashed: ${safeSymbol(error.javaClass.name)}")
                        runs?.save(runText())
                    }
                    runCatching {
                        val snapshot = reportHeader() + "\n\n" +
                            formatEvent("Uncaught exception", error) + "\n" +
                            recentEvents() + usbSection(includePrevious = false)
                        val stream = crash.startWrite()
                        try {
                            stream.write(snapshot.toByteArray(Charsets.UTF_8))
                            crash.finishWrite(stream)
                        } catch (failure: Throwable) {
                            crash.failWrite(stream)
                            throw failure
                        }
                    }
                }
            } finally {
                previous?.uncaughtException(thread, error)
            }
        }
    }

    // Callers provide fixed labels. Exception messages and filenames can contain
    // paths, account data or signed URLs, so only code symbols are included.
    fun record(label: String, error: Throwable? = null) {
        events.add(formatEvent(label, error), skipRepeat = true)
        requestSave(urgent = error != null)
    }

    /** Memory readings come often, so they have their own place and never push out an error. */
    fun recordMemory(label: String) {
        memoryEvents.add(safeText(label), skipRepeat = true)
        requestSave(urgent = false)
    }

    /**
     * One step in the story of playback: healthy ones too, so a stop can be told from a pause. Never a
     * title, a file name, an address or a device name. [urgent] saves it at once, for when the app may
     * not live much longer.
     */
    fun recordPlayback(label: String, urgent: Boolean = false) {
        playbackEvents.add(safeText(label))
        requestSave(urgent)
    }

    private fun requestSave(urgent: Boolean) {
        val store = runs ?: return
        if (urgent) {
            runOffThread(Runnable { store.save(runText()) })
        } else if (savePending.compareAndSet(false, true)) {
            runLater(
                Runnable {
                    savePending.set(false)
                    store.save(runText())
                },
                SAVE_DELAY_MS,
            )
        }
    }

    internal fun configureRuns(store: DiagnosticRuns?) {
        runs = store
        savePending.set(false)
        listOf(events, memoryEvents, playbackEvents).forEach(DiagnosticLog::clear)
    }

    /** This run as it is saved. Errors and memory come first: the cap cuts the oldest playback lines. */
    internal fun runText(): String {
        val start = buildString {
            appendLine("Run started ${dateFormat.format(runStarted)}")
            recentEvents().takeIf(String::isNotBlank)?.let {
                appendLine("App events, newest first")
                appendLine(it.take(MAX_EVENT_CHARS))
            }
            memoryEvents.lines().takeIf { it.isNotEmpty() }?.let {
                appendLine("Memory")
                appendLine(it.joinToString("\n"))
            }
            appendLine("Playback")
        }
        val room = (DiagnosticRuns.MAX_CHARS - start.length).coerceAtLeast(0)
        return start + capTail(playbackEvents.lines().joinToString("\n"), room)
    }

    /**
     * Records a Direct USB or output-route issue in its own ring. Call only when something went wrong,
     * never per playback. The first issue after an open carries that open's context (and the DAC layout
     * once per DAC), then the ring is saved so it survives a restart.
     */
    fun recordUsb(label: String) {
        val text: String
        synchronized(usbEvents) {
            val line = buildString {
                append(stamp()).append(' ').append(safeText(label))
                pendingOpen?.let { append("\n  open: ").append(it) }
                pendingOpen = null
                val key = pendingLayoutKey
                val layout = pendingLayout
                if (key != null && layout != null && shownLayouts.add(key)) {
                    runCatching(layout).getOrNull()?.let { append("\n  dac: ").append(safeText(it)) }
                }
                pendingLayoutKey = null
                pendingLayout = null
            }
            if (usbEvents.size == MAX_USB_EVENTS) usbEvents.removeFirst()
            usbEvents.addLast(line)
            text = persistText()
        }
        val file = usbFile ?: return
        runOffThread(Runnable { writeUsbFile(file, text) })
    }

    /** Remembers how the last Direct USB open went; nothing is written until an issue is recorded. */
    fun noteUsbOpen(open: String, dacKey: String, layout: () -> String) {
        synchronized(usbEvents) {
            pendingOpen = safeText(open)
            pendingLayoutKey = dacKey
            pendingLayout = layout
        }
    }

    /** Replaces the remembered open context, keeping the DAC layout that is still waiting to be shown. */
    fun updateUsbOpen(open: String) {
        synchronized(usbEvents) { pendingOpen = safeText(open) }
    }

    /** A snapshot of in-memory counters, built only when the user exports. */
    fun setSnapshot(provider: (() -> String)?) {
        snapshot = provider
    }

    /** Optional live feedback-trace reader queried when exporting diagnostics. */
    fun setLiveFeedbackTraceProvider(provider: (() -> String?)?) {
        liveFeedbackTraceProvider = provider
    }

    /**
     * Retains the latest non-empty USB feedback trace JSON across disconnects and stops.
     * Traces captured on failure are stored in a dedicated slot so a subsequent healthy
     * session never overwrites the failing session's clock/feedback evidence.
     */
    fun retainUsbFeedbackTrace(json: String?, isFailure: Boolean = false) {
        val trimmed = json?.trim().orEmpty()
        if (trimmed.isEmpty()) return
        val limit = if (isFailure) MAX_FEEDBACK_TRACE_CHARS else MAX_HEALTHY_TRACE_CHARS
        val truncated = trimmed.length > limit
        val entry = RetainedTrace(
            json = if (truncated) capTail(trimmed, limit) else trimmed,
            truncated = truncated,
        )
        if (isFailure) {
            retainedFailureFeedbackTrace = entry
        } else {
            retainedFeedbackTrace = entry
        }
    }

    fun clearUsbFeedbackTrace() {
        retainedFeedbackTrace = null
        retainedFailureFeedbackTrace = null
    }

    internal fun currentUsbFeedbackTrace(): String? = retainedFeedbackTrace?.json

    internal fun currentBuildHeaderLine(): String = reportHeader().lineSequence().first()

    internal fun configureUsbStore(
        file: File?,
        currentHeaderLine: String = currentBuildHeaderLine(),
    ) {
        usbFile = file
        val raw = file?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }.orEmpty().trim()
        if (raw.isEmpty()) {
            previousUsb = ""
            return
        }
        val firstLine = raw.lineSequence().firstOrNull().orEmpty()
        if (firstLine != currentHeaderLine) {
            runCatching { file?.delete() }
            previousUsb = ""
            return
        }
        previousUsb = raw.substringAfter('\n', "").trim()
    }

    internal fun resetUsbForTest() {
        synchronized(usbEvents) {
            usbEvents.clear()
            shownLayouts.clear()
            pendingOpen = null
            pendingLayoutKey = null
            pendingLayout = null
        }
        usbFile = null
        previousUsb = ""
        snapshot = null
        liveFeedbackTraceProvider = null
        clearUsbFeedbackTrace()
    }

    internal fun usbSection(includePrevious: Boolean = true): String = buildString {
        val current = synchronized(usbEvents) { usbEvents.toList() }
        if (includePrevious && previousUsb.isNotBlank()) {
            appendLine()
            appendLine("USB events from the previous runs")
            appendLine(previousUsb)
        }
        if (current.isNotEmpty()) {
            appendLine()
            appendLine("Recent USB events")
            appendLine(current.joinToString("\n"))
        }
        val summary = runCatching { snapshot?.invoke() }.getOrNull()
        if (!summary.isNullOrBlank()) {
            appendLine()
            appendLine("Output snapshot")
            appendLine(summary)
        }
        if (includePrevious) {
            runCatching { liveFeedbackTraceProvider?.invoke() }.getOrNull()
                ?.let { retainUsbFeedbackTrace(it, isFailure = false) }
            val failureTrace = retainedFailureFeedbackTrace
            if (failureTrace != null && failureTrace.json.isNotBlank()) {
                appendLine()
                appendLine(
                    if (failureTrace.truncated) {
                        "USB feedback trace (last failure, truncated)"
                    } else {
                        "USB feedback trace (last failure)"
                    },
                )
                appendLine(failureTrace.json)
            }
            val trace = retainedFeedbackTrace
            if (trace != null && trace.json.isNotBlank() && trace.json != failureTrace?.json) {
                appendLine()
                appendLine(
                    if (trace.truncated) "USB feedback trace (truncated)" else "USB feedback trace (JSON)",
                )
                appendLine(trace.json)
            }
        }
    }

    // Caller holds the usbEvents lock. Build header stays on line 1; body is trimmed to fit the file cap.
    private fun persistText(): String {
        val header = currentBuildHeaderLine()
        val border = "--- run started ${dateFormat.format(runStarted)} ---"
        val body = listOf(previousUsb, border, usbEvents.joinToString("\n"))
            .filter { it.isNotBlank() }
            .joinToString("\n")
        val bodyCap = (MAX_USB_FILE_CHARS - header.length - 1).coerceAtLeast(0)
        val cappedBody = capTail(body, bodyCap)
        return if (cappedBody.isBlank()) header else "$header\n$cappedBody"
    }

    internal fun capTail(text: String, max: Int): String {
        if (text.length <= max) return text
        val tail = text.takeLast(max)
        val newline = tail.indexOf('\n')
        return if (newline in 0 until tail.length - 1) tail.substring(newline + 1) else tail
    }

    private fun writeUsbFile(file: File, text: String) {
        runCatching {
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(text, Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        }
    }

    // USB labels carry only fixed codes and numbers, but keep the line printable and bounded anyway.
    private fun safeText(text: String): String = text.filter { it == '\n' || it >= ' ' }.take(1200)

    fun report(context: Context): String = buildString {
        appendLine(reportHeader())
        appendLine("Exported ${dateFormat.format(ZonedDateTime.now())}, run started ${dateFormat.format(runStarted)}")
        section("Phone") { PhoneFacts.describe(context) }
        section("Sound settings") { PlaybackSettingsLog.describe() }
        val crash = runCatching { crashFile(context).readFully().toString(Charsets.UTF_8) }.getOrNull()
        if (!crash.isNullOrBlank()) {
            appendLine()
            appendLine("Last recorded crash")
            appendLine(crash)
        }
        val exits = systemExits(context)
        if (exits.isNotEmpty()) {
            appendLine()
            appendLine("Recent Android process exits")
            exits.forEach { appendLine(it) }
        }
        val recent = recentEvents()
        if (recent.isNotBlank()) {
            appendLine()
            appendLine("Recent app events")
            appendLine(recent)
        }
        section("Memory") { memoryEvents.lines().joinToString("\n") }
        section("Playback in this run") { playbackEvents.lines().joinToString("\n") }
        runs?.previous().orEmpty().forEachIndexed { index, text ->
            section(if (index == 0) "The run before this one" else "The run before that") { text }
        }
        val sinks = runCatching {
            AudioRouting.diagnosticSinkSummary(context, context.getSystemService(AudioManager::class.java))
        }.getOrNull()
        if (!sinks.isNullOrBlank()) {
            appendLine()
            appendLine("Audio outputs")
            appendLine(sinks)
        }
        append(usbSection())
    }

    /**
     * Full diagnostic export for direct developer submission, share sheet, and Save to file:
     * optional structured user report header + [report] + recent [TrackLog] playback history,
     * budgeted in UTF-8 bytes so multi-byte titles/notes never push the playback tail past
     * the upload byte limit, and passed through [redactSensitive].
     */
    fun fullReport(
        context: Context,
        userReportHeader: String? = null,
        maxUtf8Bytes: Int = MAX_FULL_REPORT_BYTES,
    ): String {
        // Redact before byte-budgeting so truncation can never bisect a secret or grow past the cap.
        val safeHeader = userReportHeader?.let(::redactSensitive)
        val safeBase = redactSensitive(report(context).trimEnd())
        return assembleFullReport(
            userHeader = safeHeader,
            diagnosticsBody = safeBase,
            playbackLogProvider = { budget -> redactSensitive(TrackLog.recentLog(budget)) },
            maxUtf8Bytes = maxUtf8Bytes,
        )
    }

    internal fun assembleFullReport(
        userHeader: String?,
        diagnosticsBody: String,
        playbackLogProvider: (Int) -> String,
        maxUtf8Bytes: Int = MAX_FULL_REPORT_BYTES,
    ): String {
        if (maxUtf8Bytes <= 0) return ""
        val cleanHeader = userHeader?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { takeUtf8Prefix(it, MAX_USER_HEADER_BYTES) }
        val headerPrefix = if (cleanHeader != null) "$cleanHeader\n\n" else ""
        val body = diagnosticsBody.trimEnd()
        val playbackHeader = "\n\nRecent playback log\n"
        val initialPlayback = playbackLogProvider(MAX_PLAYBACK_LOG_CHARS).trim()
        val initialPlaybackSection = if (initialPlayback.isNotEmpty()) playbackHeader + initialPlayback else ""

        val headerBytes = utf8Length(headerPrefix)
        val bodyBytes = utf8Length(body)
        val initialPlaybackBytes = utf8Length(initialPlaybackSection)
        if (headerBytes + bodyBytes + initialPlaybackBytes <= maxUtf8Bytes) {
            return headerPrefix + body + initialPlaybackSection
        }

        val truncationMarker = "\n... (diagnostics truncated to fit report limit)"
        val markerBytes = utf8Length(truncationMarker)
        val remainingAfterHeader = (maxUtf8Bytes - headerBytes).coerceAtLeast(0)
        if (remainingAfterHeader == 0) return takeUtf8Prefix(headerPrefix, maxUtf8Bytes)

        val playbackHeaderBytes = utf8Length(playbackHeader)
        val playbackTargetBytes = if (initialPlayback.isEmpty()) {
            0
        } else {
            val roomLeftByBody = (remainingAfterHeader - bodyBytes - playbackHeaderBytes).coerceAtLeast(0)
            val reserved = minOf(
                RESERVED_PLAYBACK_LOG_BYTES,
                (remainingAfterHeader - playbackHeaderBytes).coerceAtLeast(0),
            )
            minOf(
                utf8Length(initialPlayback),
                maxOf(reserved, roomLeftByBody),
                (remainingAfterHeader - playbackHeaderBytes).coerceAtLeast(0),
            )
        }
        val playbackText = if (playbackTargetBytes > 0) {
            val candidate = if (utf8Length(initialPlayback) <= playbackTargetBytes) {
                initialPlayback
            } else {
                playbackLogProvider(playbackTargetBytes).trim()
            }
            takeUtf8Tail(candidate, playbackTargetBytes)
        } else {
            ""
        }
        val playbackSection = if (playbackText.isNotEmpty()) playbackHeader + playbackText else ""
        val playbackSectionBytes = utf8Length(playbackSection)
        val bodyRoomBytes = (remainingAfterHeader - playbackSectionBytes).coerceAtLeast(0)
        val trimmedBody = trimDiagnosticsBody(body, bodyBytes, bodyRoomBytes, truncationMarker, markerBytes)
        return headerPrefix + trimmedBody + playbackSection
    }

    // Keeps both the diagnostic head (Phone/Sound/Crash/Exits) and USB evidence suffix when a large
    // trace or multi-run log exceeds the byte budget.
    private fun trimDiagnosticsBody(
        body: String,
        bodyBytes: Int,
        bodyRoomBytes: Int,
        truncationMarker: String,
        markerBytes: Int,
    ): String {
        if (bodyBytes <= bodyRoomBytes) return body
        if (bodyRoomBytes <= markerBytes) return takeUtf8Prefix(body, bodyRoomBytes)

        val usbStart = findUsbSectionStart(body)
        if (usbStart > 0) {
            val beforeUsb = body.substring(0, usbStart).trimEnd()
            val usbPart = body.substring(usbStart)
            val usable = bodyRoomBytes - markerBytes - 2
            if (usable > 2_000) {
                val usbBytes = utf8Length(usbPart)
                val headBytes = utf8Length(beforeUsb)
                val usbBudget = minOf(usbBytes, maxOf(usable / 3, usable - headBytes))
                val headBudget = (usable - usbBudget).coerceAtLeast(0)
                val keptHead = if (headBytes <= headBudget) {
                    beforeUsb
                } else {
                    cutAtLineEnd(takeUtf8Prefix(beforeUsb, headBudget))
                }
                val keptUsb = if (usbBytes <= usbBudget) {
                    usbPart
                } else {
                    cutAtLineEnd(takeUtf8Prefix(usbPart, usbBudget))
                }
                return "$keptHead$truncationMarker\n\n$keptUsb"
            }
        }
        return cutAtLineEnd(takeUtf8Prefix(body, bodyRoomBytes - markerBytes)) + truncationMarker
    }

    private fun findUsbSectionStart(body: String): Int {
        val markers = listOf(
            "\n\nUSB events from the previous runs\n",
            "\n\nRecent USB events\n",
            "\n\nOutput snapshot\n",
            "\n\nUSB feedback trace",
        )
        return markers
            .map { body.indexOf(it) }
            .filter { it >= 0 }
            .minOrNull()
            ?.plus(2)
            ?: -1
    }

    private fun cutAtLineEnd(slice: String): String {
        val lastNewline = slice.lastIndexOf('\n')
        return if (lastNewline > 0) slice.substring(0, lastNewline) else slice
    }

    private fun utf8Length(text: String): Int = text.toByteArray(Charsets.UTF_8).size

    private fun takeUtf8Prefix(text: String, maxBytes: Int): String {
        if (maxBytes <= 0 || text.isEmpty()) return ""
        if (utf8Length(text) <= maxBytes) return text
        val out = StringBuilder(minOf(text.length, maxBytes))
        var used = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val count = Character.charCount(cp)
            val bytes = utf8CharBytes(cp)
            if (used + bytes > maxBytes) break
            out.appendCodePoint(cp)
            used += bytes
            i += count
        }
        return out.toString()
    }

    private fun takeUtf8Tail(text: String, maxBytes: Int): String {
        if (maxBytes <= 0 || text.isEmpty()) return ""
        if (utf8Length(text) <= maxBytes) return text
        var used = 0
        var start = text.length
        while (start > 0) {
            val cp = text.codePointBefore(start)
            val count = Character.charCount(cp)
            val bytes = utf8CharBytes(cp)
            if (used + bytes > maxBytes) break
            used += bytes
            start -= count
        }
        val tail = text.substring(start)
        val newline = tail.indexOf('\n')
        return if (newline in 0 until tail.length - 1) tail.substring(newline + 1) else tail
    }

    private fun utf8CharBytes(cp: Int): Int = when {
        cp <= 0x7F -> 1
        cp <= 0x7FF -> 2
        cp <= 0xFFFF -> 3
        else -> 4
    }

    private fun StringBuilder.section(title: String, text: () -> String) {
        val body = runCatching(text).getOrNull()
        if (body.isNullOrBlank()) return
        appendLine()
        appendLine(title)
        appendLine(body)
    }

    internal fun formatEvent(label: String, error: Throwable?): String = buildString {
        appendLine(label)
        var cause = error
        repeat(3) {
            val current = cause ?: return@buildString
            appendLine(safeSymbol(current.javaClass.name))
            current.stackTrace.take(MAX_FRAMES).forEach { frame ->
                appendLine("  ${safeSymbol(frame.className)}.${safeSymbol(frame.methodName)}:${frame.lineNumber}")
            }
            cause = current.cause?.takeUnless { it === current }
        }
    }.trimEnd()

    private fun recentEvents(): String = events.lines().asReversed().joinToString("\n\n")

    /**
     * A stored crash belongs to the build that wrote it: its first line is that build's header. Once the
     * app is another build (a newer release, or a newer Preview) the record is removed, so an export shows
     * only crashes of the build in use.
     */
    internal fun dropStaleCrash(file: File, currentHeaderLine: String) {
        runCatching {
            if (!file.exists()) {
                File(file.parentFile, "${file.name}.bak").delete()
                return
            }
            val first = file.bufferedReader(Charsets.UTF_8).use { it.readLine() }.orEmpty()
            if (first != currentHeaderLine) {
                file.delete()
                File(file.parentFile, "${file.name}.bak").delete()
            }
        }
    }

    private fun crashFile(context: Context) = AtomicFile(File(context.noBackupFilesDir, "last-app-crash.txt"))

    private fun reportHeader(): String = header(BuildConfig.BUILD_NUMBER, Build.VERSION.SDK_INT)

    // Preview builds carry the CI run number; release builds leave it empty.
    internal fun header(buildNumber: String, sdk: Int): String {
        val build = if (buildNumber.isNotEmpty()) " build $buildNumber" else ""
        return "ReChord ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}, ${BuildConfig.BUILD_TYPE})$build\n" +
            "Android SDK $sdk"
    }

    /** Sizes are in kB, 0 when Android did not measure them; a low importance number is an app in use. */
    internal fun exitLine(reason: String, time: String, pssKb: Long, rssKb: Long, importance: Int): String {
        val memory = listOfNotNull(
            pssKb.takeIf { it > 0 }?.let { "pss: ${it / 1024} MB" },
            rssKb.takeIf { it > 0 }?.let { "rss: ${it / 1024} MB" },
        )
        return "$reason (${(listOf("time: $time") + memory + "importance: $importance").joinToString(", ")})"
    }

    /** The numbers of `ApplicationExitInfo`, written out so newer ones work with every SDK. */
    internal fun exitReason(code: Int): String = when (code) {
        1 -> "App closed itself"
        2 -> "Killed by a signal"
        3 -> "Low memory kill"
        4 -> "App crash"
        5 -> "Native crash"
        6 -> "App not responding"
        7 -> "Failed to start"
        8 -> "Permission changed"
        9 -> "Killed for using too many resources"
        10 -> "Closed by the user or the system"
        11 -> "User profile stopped"
        12 -> "A part it depends on died"
        13 -> "Killed by the system"
        14 -> "Killed while frozen"
        15 -> "App state changed"
        16 -> "App updated"
        else -> "Exit reason $code"
    }

    private fun systemExits(context: Context): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        return runCatching {
            context.getSystemService(ActivityManager::class.java)
                ?.getHistoricalProcessExitReasons(context.packageName, 0, 10).orEmpty().map { exit ->
                    val time = clockFormat.format(Instant.ofEpochMilli(exit.timestamp).atZone(ZoneId.systemDefault()))
                    exitLine(exitReason(exit.reason), time, exit.pss, exit.rss, exit.importance)
                }
        }.getOrDefault(emptyList())
    }

    private val symbol = Regex("[a-zA-Z0-9_.$<>-]{1,180}")

    private fun safeSymbol(name: String): String = if (symbol.matches(name)) name else "unknown"
}
