package com.music.bitchord

import com.music.bitchord.data.AppDiagnostics
import com.music.bitchord.data.DiagnosticAttachment
import com.music.bitchord.data.DiagnosticCategory
import com.music.bitchord.data.DiagnosticLogSharer
import com.music.bitchord.data.DiagnosticOutputOption
import com.music.bitchord.data.DiagnosticSubmitResult
import com.music.bitchord.data.DiagnosticUserReport
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticLogSharerTest {

    @Test
    fun `canSubmitToDeveloper allows only clean https base URLs`() {
        assertTrue(DiagnosticLogSharer.canSubmitToDeveloper("https://diagnostics.example.workers.dev"))
        assertTrue(DiagnosticLogSharer.canSubmitToDeveloper("https://diagnostics.example.workers.dev/"))
        assertFalse(DiagnosticLogSharer.canSubmitToDeveloper(""))
        assertFalse(DiagnosticLogSharer.canSubmitToDeveloper("   "))
        assertFalse(DiagnosticLogSharer.canSubmitToDeveloper("http://diagnostics.example.workers.dev"))
        assertFalse(DiagnosticLogSharer.canSubmitToDeveloper("https://user:pass@diagnostics.example.workers.dev"))
        assertFalse(DiagnosticLogSharer.canSubmitToDeveloper("https://diagnostics.example.workers.dev?foo=bar"))
        assertFalse(DiagnosticLogSharer.canSubmitToDeveloper("https://diagnostics.example.workers.dev#frag"))
    }

    @Test
    fun `formatPhoneModel deduplicates manufacturer prefix`() {
        assertEquals("Google Pixel 9", DiagnosticLogSharer.formatPhoneModel("Google", "Pixel 9"))
        assertEquals("Xiaomi Poco F9 Ultra", DiagnosticLogSharer.formatPhoneModel("Xiaomi", "Xiaomi Poco F9 Ultra"))
        assertEquals("FiiO M21", DiagnosticLogSharer.formatPhoneModel("fiio", "FiiO M21"))
        assertEquals("M21", DiagnosticLogSharer.formatPhoneModel("", "M21"))
    }

    @Test
    fun `isReadyToSend requires description and otherOutput when Others is selected`() {
        val base = DiagnosticUserReport(
            phoneModel = "Poco F9 Ultra",
            androidVersion = "Android 15 (SDK 35)",
            outputUsed = DiagnosticOutputOption.USB_DAC,
            category = DiagnosticCategory.USB_DAC,
            description = "Crackling on 192 kHz FLAC",
        )
        assertTrue(DiagnosticLogSharer.isReadyToSend(base))
        assertFalse(DiagnosticLogSharer.isReadyToSend(base.copy(description = "   ")))
        assertFalse(
            DiagnosticLogSharer.isReadyToSend(
                base.copy(outputUsed = DiagnosticOutputOption.OTHER, otherOutput = "  "),
            ),
        )
        assertTrue(
            DiagnosticLogSharer.isReadyToSend(
                base.copy(outputUsed = DiagnosticOutputOption.OTHER, otherOutput = "Android Auto"),
            ),
        )
    }

    @Test
    fun `formatUserReportHeader includes structured fields and redacts sensitive tokens`() {
        val header = DiagnosticLogSharer.formatUserReportHeader(
            DiagnosticUserReport(
                phoneModel = "Poco F9 Ultra",
                androidVersion = "Android 15 (SDK 35)",
                outputUsed = DiagnosticOutputOption.OTHER,
                otherOutput = "Android Auto",
                category = DiagnosticCategory.PLAYBACK_AUDIO,
                description = "Failed on https://user:secret@nas.local/a?token=ABC email me@example.com",
                reporter = "@marlon",
            ),
        )
        assertTrue(header.contains("=== User Report ==="))
        assertTrue(header.contains("Reporter: @marlon"))
        assertTrue(header.contains("Category: Playback / Audio"))
        assertTrue(header.contains("Phone Model: Poco F9 Ultra"))
        assertTrue(header.contains("Android Version: Android 15 (SDK 35)"))
        assertTrue(header.contains("Output Used: Others: Android Auto"))
        assertFalse(header.contains("secret"))
        assertFalse(header.contains("ABC"))
        assertFalse(header.contains("me@example.com"))
    }

    @Test
    fun `diagnosticFileName produces stable UTC timestamp name`() {
        assertEquals(
            "rechord-diagnostics-19700101-000000.txt",
            DiagnosticLogSharer.diagnosticFileName(0L),
        )
    }

    @Test
    fun `capUtf8Bytes enforces byte budget cleanly on multi-byte emojis and CJK`() {
        val input = "ReChord 音乐 🎧 ".repeat(50)
        val capped = DiagnosticLogSharer.capUtf8Bytes(input, 120)
        assertTrue(capped.toByteArray(Charsets.UTF_8).size <= 120)
        assertTrue(capped.endsWith("...(truncated)"))
        // Re-encoding round-trips cleanly without replacement characters.
        assertFalse(capped.contains('\uFFFD'))
    }

    @Test
    fun `buildSubmitPayload serializes all structured fields and caps report`() {
        val userReport = DiagnosticUserReport(
            phoneModel = "Poco F9 Ultra",
            androidVersion = "Android 15 (SDK 35)",
            outputUsed = DiagnosticOutputOption.USB_DAC,
            category = DiagnosticCategory.USB_DAC,
            description = "Drops out after 2 minutes",
            reporter = "marlon",
        )
        val bytes = DiagnosticLogSharer.buildSubmitPayload(
            userReport = userReport,
            reportText = "log line\n".repeat(40_000),
            appVersion = "1.32.6",
            buildType = "debug",
            buildNumber = "42",
            androidSdk = 35,
        )
        val obj = Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
        assertEquals("Poco F9 Ultra", obj["phoneModel"]?.jsonPrimitive?.content)
        assertEquals("Android 15 (SDK 35)", obj["androidVersion"]?.jsonPrimitive?.content)
        assertEquals("USB DAC", obj["outputUsed"]?.jsonPrimitive?.content)
        assertEquals("USB DAC", obj["category"]?.jsonPrimitive?.content)
        assertEquals("usb_dac", obj["categoryKey"]?.jsonPrimitive?.content)
        assertEquals("marlon", obj["reporter"]?.jsonPrimitive?.content)
        assertEquals("Drops out after 2 minutes", obj["description"]?.jsonPrimitive?.content)
        assertEquals("1.32.6", obj["appVersion"]?.jsonPrimitive?.content)
        assertEquals("debug", obj["buildType"]?.jsonPrimitive?.content)
        assertEquals("42", obj["buildNumber"]?.jsonPrimitive?.content)
        assertEquals("35", obj["androidSdk"]?.jsonPrimitive?.content)
        val reportBytes = obj["report"]!!.jsonPrimitive.content.toByteArray(Charsets.UTF_8).size
        assertTrue("report bytes $reportBytes exceeded cap", reportBytes <= DiagnosticLogSharer.MAX_REPORT_UTF8_BYTES)
    }

    @Test
    fun `buildSubmitPayload redacts sensitive URLs and tokens inside report text`() {
        val userReport = DiagnosticUserReport(
            phoneModel = "Poco F9 Ultra",
            androidVersion = "Android 15 (SDK 35)",
            outputUsed = DiagnosticOutputOption.USB_DAC,
            category = DiagnosticCategory.STREAMING_SOURCES,
            description = "Stream failed",
        )
        val bytes = DiagnosticLogSharer.buildSubmitPayload(
            userReport = userReport,
            reportText = "URL https://me@example.com:hunter2@nas.local/a?sig=SECRET123 Authorization: Bearer JWT999",
            appVersion = "1.32.6",
            buildType = "debug",
            buildNumber = "",
            androidSdk = 35,
        )
        val report = Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject["report"]!!.jsonPrimitive.content
        assertFalse(report.contains("hunter2"))
        assertFalse(report.contains("SECRET123"))
        assertFalse(report.contains("JWT999"))
        assertTrue(report.contains("https://<redacted>@nas.local/a?sig=<redacted>"))
    }

    @Test
    fun `parseSubmitResponse maps status codes and reference IDs`() {
        assertEquals(
            DiagnosticSubmitResult.Success("RC-4F9K2M"),
            DiagnosticLogSharer.parseSubmitResponse(200, """{"ok":true,"referenceId":"RC-4F9K2M"}"""),
        )
        assertEquals(
            DiagnosticSubmitResult.Failure(DiagnosticSubmitResult.FailureKind.SERVER_ERROR, 200),
            DiagnosticLogSharer.parseSubmitResponse(200, """{"ok":true}"""),
        )
        assertEquals(
            DiagnosticSubmitResult.Failure(DiagnosticSubmitResult.FailureKind.RATE_LIMITED, 429),
            DiagnosticLogSharer.parseSubmitResponse(429, """{"error":"rate_limited"}"""),
        )
        assertEquals(
            DiagnosticSubmitResult.Failure(DiagnosticSubmitResult.FailureKind.TOO_LARGE, 413),
            DiagnosticLogSharer.parseSubmitResponse(413, ""),
        )
        assertEquals(
            DiagnosticSubmitResult.Failure(DiagnosticSubmitResult.FailureKind.UNAVAILABLE, 503),
            DiagnosticLogSharer.parseSubmitResponse(503, ""),
        )
        assertEquals(
            DiagnosticSubmitResult.Failure(DiagnosticSubmitResult.FailureKind.INVALID_REQUEST, 422),
            DiagnosticLogSharer.parseSubmitResponse(422, ""),
        )
    }

    @Test
    fun `assembleFullReport preserves user header, USB section, and newest multi-byte playback tail within UTF-8 byte cap`() {
        val hugeDiagnostics = "Phone\nmodel: Test\n" +
            "playback-event-line-音乐-ไทย\n".repeat(12_000) +
            "\n\nRecent USB events\n04-01 12:00:00 +5s usb-drop-marker\n"
        val playbackCalls = mutableListOf<Int>()
        val assembled = AppDiagnostics.assembleFullReport(
            userHeader = "=== User Report ===\nDescription:\n  Audio stutter\n===================",
            diagnosticsBody = hugeDiagnostics,
            playbackLogProvider = { budget ->
                playbackCalls += budget
                buildString {
                    for (i in 1..600) {
                        appendLine("12:00:00.000 D track-$i 音乐播放错误 — ไทย → final-line-$i")
                    }
                }.trimEnd()
            },
            maxUtf8Bytes = 40_000,
        )
        val utf8Bytes = assembled.toByteArray(Charsets.UTF_8).size
        assertTrue("expected <= 40_000 UTF-8 bytes, got $utf8Bytes", utf8Bytes <= 40_000)
        assertTrue("expected second narrower playbackLogProvider call, got $playbackCalls", playbackCalls.size == 2)
        assertTrue(assembled.startsWith("=== User Report ==="))
        assertTrue(assembled.contains("Phone\nmodel: Test"))
        assertTrue(assembled.contains("diagnostics truncated to fit report limit"))
        assertTrue("USB section must survive body truncation", assembled.contains("usb-drop-marker"))
        assertTrue("newest playback line must survive byte cap", assembled.endsWith("final-line-600"))
    }

    @Test
    fun `resolveAttachmentMime allows screenshots and mp4 or webm videos only`() {
        assertEquals("0 KB", DiagnosticLogSharer.formatAttachmentSize(0L))
        assertEquals("1 KB", DiagnosticLogSharer.formatAttachmentSize(400L))
        assertEquals("7.5 MB", DiagnosticLogSharer.formatAttachmentSize(DiagnosticLogSharer.MAX_TOTAL_ATTACHMENT_BYTES))
        assertEquals("image/png", DiagnosticLogSharer.resolveAttachmentMime("image/png", "shot.png"))
        assertEquals("image/jpeg", DiagnosticLogSharer.resolveAttachmentMime(null, "photo.JPG"))
        assertEquals("video/mp4", DiagnosticLogSharer.resolveAttachmentMime("video/mp4", "clip.mp4"))
        assertEquals("video/webm", DiagnosticLogSharer.resolveAttachmentMime(null, "clip.webm"))
        assertEquals(null, DiagnosticLogSharer.resolveAttachmentMime("video/quicktime", "clip.mov"))
        assertEquals(null, DiagnosticLogSharer.resolveAttachmentMime("application/pdf", "doc.pdf"))
    }

    @Test
    fun `hasCompleteImageContainer rejects truncated PNG, JPEG, and WebP while allowing complete files`() {
        val dir = File(System.getProperty("java.io.tmpdir"), "rechord-img-test-${System.nanoTime()}").apply { mkdirs() }
        try {
            val pngSig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            val pngIhdr = byteArrayOf(0, 0, 0, 13) + "IHDR".toByteArray() + ByteArray(13) + ByteArray(4)
            val pngIdat = byteArrayOf(0, 0, 0, 16) + "IDAT".toByteArray() + ByteArray(16) + ByteArray(4)
            val pngIend = byteArrayOf(0, 0, 0, 0) + "IEND".toByteArray() + byteArrayOf(0xAE.toByte(), 0x42, 0x60, 0x82.toByte())

            val truncatedPng = File(dir, "truncated.png").apply {
                writeBytes(pngSig + pngIhdr + byteArrayOf(0, 0, 0x20, 0) + "IDAT".toByteArray() + ByteArray(64))
            }
            val completePng = File(dir, "complete.png").apply {
                writeBytes(pngSig + pngIhdr + pngIdat + pngIend)
            }
            val pngWithLargeTrailer = File(dir, "trailer.png").apply {
                writeBytes(pngSig + pngIhdr + pngIdat + pngIend + ByteArray(256) { 0x33 })
            }
            assertFalse(DiagnosticLogSharer.hasCompleteImageContainer(truncatedPng))
            assertTrue(DiagnosticLogSharer.hasCompleteImageContainer(completePng))
            assertTrue(DiagnosticLogSharer.hasCompleteImageContainer(pngWithLargeTrailer))

            // APP1 EXIF segment embedding a thumbnail JPEG (with its own FF D9), followed by SOS (FF DA).
            val app1WithThumb = byteArrayOf(
                0xFF.toByte(), 0xE1.toByte(), 0x00, 0x0A,
                0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02, 0xFF.toByte(), 0xD9.toByte(), 0x00, 0x00,
            )
            val sosHeader = byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x04, 0x01, 0x00)
            val truncatedJpgWithThumb = File(dir, "truncated_thumb.jpg").apply {
                writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + app1WithThumb + sosHeader + ByteArray(32) { 0x44 })
            }
            val completeJpg = File(dir, "complete.jpg").apply {
                writeBytes(
                    byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + app1WithThumb + sosHeader +
                        byteArrayOf(0x01, 0x02, 0xFF.toByte(), 0xD9.toByte()),
                )
            }
            val motionPhotoJpg = File(dir, "motion.jpg").apply {
                writeBytes(
                    byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + app1WithThumb + sosHeader +
                        byteArrayOf(0x01, 0x02, 0xFF.toByte(), 0xD9.toByte()) + ByteArray(256) { 0x55 },
                )
            }
            assertFalse(DiagnosticLogSharer.hasCompleteImageContainer(truncatedJpgWithThumb))
            assertFalse(DiagnosticLogSharer.isCompleteJpegFile(truncatedJpgWithThumb))
            assertTrue(DiagnosticLogSharer.hasCompleteImageContainer(completeJpg))
            assertTrue(DiagnosticLogSharer.isCompleteJpegFile(completeJpg))
            assertTrue(DiagnosticLogSharer.hasCompleteImageContainer(motionPhotoJpg))
            assertFalse(DiagnosticLogSharer.isCompleteJpegFile(motionPhotoJpg))

            // WebP header declaring 200 bytes payload (208 total) but file only has 32 bytes.
            val truncatedWebp = File(dir, "truncated.webp").apply {
                writeBytes(
                    "RIFF".toByteArray() +
                        byteArrayOf(200.toByte(), 0, 0, 0) +
                        "WEBP".toByteArray() +
                        ByteArray(20),
                )
            }
            val completeWebp = File(dir, "complete.webp").apply {
                writeBytes(
                    "RIFF".toByteArray() +
                        byteArrayOf(24, 0, 0, 0) +
                        "WEBP".toByteArray() +
                        ByteArray(20),
                )
            }
            assertFalse(DiagnosticLogSharer.hasCompleteImageContainer(truncatedWebp))
            assertTrue(DiagnosticLogSharer.hasCompleteImageContainer(completeWebp))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `hasValidVideoContainer validates complete MP4 boxes and WebM EBML headers`() {
        val dir = File(System.getProperty("java.io.tmpdir"), "rechord-vid-test-${System.nanoTime()}").apply { mkdirs() }
        try {
            val ftypBox = byteArrayOf(0, 0, 0, 12) + "ftypisom".toByteArray()
            val moovBox = byteArrayOf(0, 0, 0, 8) + "moov".toByteArray()
            val mdatBox = byteArrayOf(0, 0, 0, 16) + "mdat".toByteArray() + ByteArray(8)
            val validMp4 = File(dir, "ok.mp4").apply {
                writeBytes(ftypBox + mdatBox + moovBox)
            }
            val leadingFreeMp4 = File(dir, "free.mp4").apply {
                writeBytes(byteArrayOf(0, 0, 0, 8) + "free".toByteArray() + ftypBox + moovBox)
            }
            val missingMoovMp4 = File(dir, "no_moov.mp4").apply {
                writeBytes(ftypBox + mdatBox)
            }
            val truncatedMdatMp4 = File(dir, "trunc_mdat.mp4").apply {
                writeBytes(ftypBox + byteArrayOf(0, 0, 0x10, 0) + "mdat".toByteArray() + ByteArray(12))
            }
            val badMp4 = File(dir, "bad.mp4").apply {
                writeBytes("not a video file at all".toByteArray())
            }
            val validWebm = File(dir, "ok.webm").apply {
                writeBytes(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x01, 0x02))
            }
            val badWebm = File(dir, "bad.webm").apply {
                writeBytes(byteArrayOf(0x00, 0x01, 0x02, 0x03))
            }
            assertTrue(DiagnosticLogSharer.hasValidVideoContainer(validMp4, "video/mp4"))
            assertTrue(DiagnosticLogSharer.hasValidVideoContainer(leadingFreeMp4, "video/mp4"))
            assertFalse(DiagnosticLogSharer.hasValidVideoContainer(missingMoovMp4, "video/mp4"))
            assertFalse(DiagnosticLogSharer.hasValidVideoContainer(truncatedMdatMp4, "video/mp4"))
            assertFalse(DiagnosticLogSharer.hasValidVideoContainer(badMp4, "video/mp4"))
            assertTrue(DiagnosticLogSharer.hasValidVideoContainer(validWebm, "video/webm"))
            assertFalse(DiagnosticLogSharer.hasValidVideoContainer(badWebm, "video/webm"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `computeMultipartLength matches exact written multipart byte count`() {
        val tmp = File.createTempFile("diag-att", ".jpg")
        try {
            val fakeImage = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02, 0x03)
            tmp.writeBytes(fakeImage)
            val att = DiagnosticAttachment(
                id = "a1",
                displayName = "shot.jpg",
                mimeType = "image/jpeg",
                sizeBytes = fakeImage.size.toLong(),
                stagedPath = tmp.absolutePath,
            )
            val userReport = DiagnosticUserReport(
                phoneModel = "Poco F9 Ultra",
                androidVersion = "Android 15 (SDK 35)",
                outputUsed = DiagnosticOutputOption.USB_DAC,
                category = DiagnosticCategory.USB_DAC,
                description = "Attached screenshot",
            )
            val metadata = DiagnosticLogSharer.buildMetadataJson(userReport, "1.32.6", "debug", "42", 35)
            val report = "ReChord 1.32.6\nlog line".toByteArray(Charsets.UTF_8)
            val boundary = "ReChordDiag-TestBoundary"

            val expectedLen = DiagnosticLogSharer.computeMultipartLength(
                boundary = boundary,
                metadataBytes = metadata,
                reportBytes = report,
                attachments = listOf(att to tmp),
            )
            val out = ByteArrayOutputStream()
            DiagnosticLogSharer.writeMultipartBody(
                out = out,
                boundary = boundary,
                metadataBytes = metadata,
                reportBytes = report,
                attachments = listOf(att to tmp),
            )
            val written = out.toByteArray()
            assertEquals(expectedLen, written.size.toLong())
            val asText = written.toString(Charsets.ISO_8859_1)
            assertTrue(asText.contains("name=\"metadata\""))
            assertTrue(asText.contains("name=\"report\"; filename=\"rechord-diagnostics.txt\""))
            assertTrue(asText.contains("name=\"attachment\"; filename=\"attachment-1.jpg\""))
            assertTrue(asText.endsWith("--$boundary--\r\n"))
        } finally {
            tmp.delete()
        }
    }
}
