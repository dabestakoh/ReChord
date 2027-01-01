package com.music.bitchord

import com.music.bitchord.data.lyrics.EmbeddedLyrics
import com.music.bitchord.data.lyrics.providers.LrcLib
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.lyrics.LyricWord
import com.music.bitchord.data.lyrics.format.toEnhancedLrc
import com.music.bitchord.data.lyrics.format.toLrc
import com.music.bitchord.data.tags.CoverArtSpec
import com.music.bitchord.data.tags.EditableTags
import com.music.bitchord.data.tags.ExtraTagPayload
import com.music.bitchord.data.tags.toFfi
import com.music.bitchord.rust.ReChordNative
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

/**
 * The reader and the three taggers have to agree, and nothing else checks that
 * they do: a download writes the file on a device and the player reads it back
 * on another run, so a disagreement between the two shows up as a downloaded
 * song that silently has no lyrics — which is exactly the bug this pair was
 * written for.
 *
 * Each test writes with the real tagger and reads with the real reader, so a
 * change to either side that breaks the pairing fails here rather than on a
 * phone. Placeholder text throughout; no real lyric appears in this file.
 */
class EmbeddedLyricsTest {

    private val lrc = "[00:01.00]first line\n[00:05.00]second line"

    /** An ID3v2 tag holding one USLT frame, as an MP3 tagger writes it. */
    private fun id3(major: Int, encoding: Int, lyrics: String, description: String = ""): ByteArray {
        val charset = when (encoding) { 1 -> Charsets.UTF_16; 3 -> Charsets.UTF_8; else -> Charsets.ISO_8859_1 }
        val terminator = if (encoding == 1) byteArrayOf(0, 0) else byteArrayOf(0)
        val frameBody = byteArrayOf(encoding.toByte()) + "eng".toByteArray() +
            description.toByteArray(charset) + terminator + lyrics.toByteArray(charset)
        val size = frameBody.size
        val frameSize = if (major == 4) syncsafe(size) else byteArrayOf((size ushr 24).toByte(), (size ushr 16).toByte(), (size ushr 8).toByte(), size.toByte())
        val frame = "USLT".toByteArray() + frameSize + byteArrayOf(0, 0) + frameBody
        val tag = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), major.toByte(), 0, 0) +
            syncsafe(frame.size + 16) + frame + ByteArray(16)
        return tag + byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00) // an MPEG frame header after it
    }

    private fun syncsafe(v: Int) = byteArrayOf(
        ((v ushr 21) and 0x7F).toByte(), ((v ushr 14) and 0x7F).toByte(), ((v ushr 7) and 0x7F).toByte(), (v and 0x7F).toByte(),
    )

    @Test
    fun `an mp3's USLT lyrics are read, in every ID3 version and encoding`() {
        assertEquals(lrc, EmbeddedLyrics.fromBytes(id3(major = 3, encoding = 0, lyrics = lrc)))
        assertEquals(lrc, EmbeddedLyrics.fromBytes(id3(major = 4, encoding = 3, lyrics = lrc, description = "desc")))
        assertEquals("слова песни", EmbeddedLyrics.fromBytes(id3(major = 3, encoding = 1, lyrics = "слова песни")))
    }

    @Test
    fun `an mp3 without lyrics has none`() {
        assertNull(EmbeddedLyrics.fromBytes(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0, 0, 0, 0, 16) + ByteArray(16)))
    }

    @Test
    fun `lyrics with no timestamps show as plain lines`() {
        assertEquals(
            listOf(LyricLine(0L, "first line"), LyricLine(0L, "second line")),
            EmbeddedLyrics.linesOf("first line\n\nsecond line\n"),
        )
        assertEquals(2, EmbeddedLyrics.linesOf(lrc)!!.size)
        assertNull(EmbeddedLyrics.linesOf("  \n"))
    }

    @Test
    fun `an lrc header over plain words is not sung`() {
        assertEquals(
            listOf(LyricLine(0L, "first line")),
            EmbeddedLyrics.linesOf("[ar:Artist]\n[ti:Title]\nfirst line"),
        )
        assertNull(EmbeddedLyrics.linesOf("[ar:Artist]\n[length:03:20]"))
    }

    @Test
    fun `only timed lyrics count as synced`() {
        assertTrue(EmbeddedLyrics.isSynced(EmbeddedLyrics.linesOf(lrc)!!))
        assertFalse(EmbeddedLyrics.isSynced(EmbeddedLyrics.linesOf("first line\nsecond line")!!))
    }

    private fun tagBytes(
        bytes: ByteArray,
        ext: String,
        title: String,
        artist: String,
        album: String?,
        lyrics: String?,
        cover: ByteArray?,
        coverIsPng: Boolean = false,
        wordLyrics: String? = null,
    ): ByteArray {
        val tags = EditableTags(title, artist, album.orEmpty(), "", null, null, "", "")
        val art = cover?.let { CoverArtSpec(it, if (coverIsPng) "image/png" else "image/jpeg", coverIsPng) }
        val extras = ExtraTagPayload(
            plainLyrics = lyrics,
            wordLyrics = wordLyrics,
            coverArt = art,
            replaceCover = art != null,
            preserveBlankTags = true,
        )
        return requireNotNull(ReChordNative.rewriteTagsBytes(bytes, ext, tags.toFfi(), extras.toFfi())) {
            "Expected Rust tag write to succeed for $ext"
        }
    }

    @Test
    fun `an m4a written by the tagger reads back`() {
        val tagged = tagBytes(minimalMp4(), "m4a", "t", "a", null, lrc, null)
        assertEquals(lrc, EmbeddedLyrics.fromBytes(tagged))
    }

    @Test
    fun `a flac written by the tagger reads back`() {
        val tagged = tagBytes(minimalFlac(), "flac", "t", "a", null, lrc, null)
        assertEquals(lrc, EmbeddedLyrics.fromBytes(tagged))
    }

    @Test
    fun `a webm written by the tagger reads back`() {
        val tagged = tagBytes(minimalWebm(), "webm", "t", "a", null, lrc, null)
        assertEquals(lrc, EmbeddedLyrics.fromBytes(tagged))
    }

    /**
     * A cover is a `data` box too, and it sits in the same `ilst` as the lyrics.
     * Reading the first one that turns up rather than the lyrics' own would
     * hand a JPEG back as a string.
     */
    @Test
    fun `a cover alongside the lyrics is not mistaken for them`() {
        val tagged = tagBytes(minimalMp4(), "m4a", "t", "a", null, lrc, ByteArray(64) { 0x7F })
        assertEquals(lrc, EmbeddedLyrics.fromBytes(tagged))
    }

    /**
     * The whole point of the second field: a word-synced download has to come
     * back word-synced, or a downloaded song silently drops to whole-line
     * highlighting while a streamed one keeps its syllables.
     */
    @Test
    fun `word timings survive the write and the read, in all three containers`() {
        val words = listOf(
            LyricLine(
                timeMs = 1_000L,
                text = "two words",
                words = listOf(
                    LyricWord(startMs = 1_000L, endMs = 1_400L, text = "two"),
                    LyricWord(startMs = 1_400L, endMs = 2_000L, text = "words"),
                ),
            ),
        )
        val plain = words.toLrc()
        val enhanced = words.toEnhancedLrc()

        val written = listOf(
            tagBytes(minimalMp4(), "m4a", "t", "a", null, plain, null, wordLyrics = enhanced),
            tagBytes(minimalFlac(), "flac", "t", "a", null, plain, null, wordLyrics = enhanced),
            tagBytes(minimalWebm(), "webm", "t", "a", null, plain, null, wordLyrics = enhanced),
        )
        for (bytes in written) {
            // The word-timed field wins over the plain one sitting beside it.
            val read = LrcLib.parseLrc(requireNotNull(EmbeddedLyrics.fromBytes(bytes)))
            assertEquals(1, read.size)
            assertEquals("two words", read[0].text)
            assertEquals(listOf("two", "words"), read[0].words.map { it.text })
            assertEquals(listOf(1_000L, 1_400L), read[0].words.map { it.startMs })
            assertEquals(2_000L, read[0].endMs)
        }
    }

    /**
     * The standard field must stay plain whatever else is written beside it —
     * a reader without A2 shows `<00:01.00>` rather than skipping it, which is
     * the reason there are two fields at all.
     */
    @Test
    fun `the portable field never carries word stamps`() {
        val words = listOf(
            LyricLine(
                timeMs = 1_000L,
                text = "two words",
                words = listOf(
                    LyricWord(1_000L, 1_400L, "two"),
                    LyricWord(1_400L, 2_000L, "words"),
                ),
            ),
        )
        assertEquals("[00:01.00]two words", words.toLrc())
    }

    @Test
    fun `a file with no lyrics at all reads back as nothing`() {
        val tagged = tagBytes(minimalMp4(), "m4a", "t", "a", null, null, null)
        assertNull(EmbeddedLyrics.fromBytes(tagged))
    }

    @Test
    fun `something that is none of the three containers is not guessed at`() {
        assertNull(EmbeddedLyrics.fromBytes(ByteArray(512) { it.toByte() }))
    }

    // ---- Offline packages ---------------------------------------------------

    /**
     * The one download with no container to read: an HLS or DASH package is a
     * playlist over a directory of segments, so its lyrics are written beside
     * it. They were written and never read for as long as offline packages have
     * existed — a downloaded Tidal track showed no lyrics offline and went to
     * the network for them online, which looks like a lyrics bug rather than a
     * download one and so stayed hidden.
     */
    @Test
    fun `a package's lyrics come from the sidecar beside its playlist`() {
        val root = packageDir("lyrics.lrc" to lrc)
        assertEquals(lrc, EmbeddedLyrics.sidecar(File(root, "playlist.m3u8").path))
    }

    /** The A2 form is what the writers save, and it has to survive the trip whole. */
    @Test
    fun `word timings survive a sidecar too`() {
        val words = listOf(
            LyricLine(
                timeMs = 1_000L,
                text = "two words",
                words = listOf(
                    LyricWord(1_000L, 1_400L, "two"),
                    LyricWord(1_400L, 2_000L, "words"),
                ),
            ),
        )
        val root = packageDir("lyrics.lrc" to words.toEnhancedLrc())
        val read = LrcLib.parseLrc(requireNotNull(EmbeddedLyrics.sidecar(File(root, "playlist.m3u8").path)))
        assertEquals(listOf("two", "words"), read.single().words.map { it.text })
        assertEquals(listOf(1_000L, 1_400L), read.single().words.map { it.startMs })
    }

    @Test
    fun `a package with no lyrics, and an ordinary file, are left to the container reader`() {
        // Saved without lyrics — the empty file the writer leaves behind must
        // not read as "there are lyrics, they are blank".
        assertNull(EmbeddedLyrics.sidecar(File(packageDir("lyrics.lrc" to "  \n"), "playlist.m3u8").path))
        assertNull(EmbeddedLyrics.sidecar(File(packageDir(), "playlist.m3u8").path))
        // A downloaded .flac has no sidecar and never should be given one.
        assertNull(EmbeddedLyrics.sidecar(File(packageDir("lyrics.lrc" to lrc), "song.flac").path))
        assertNull(EmbeddedLyrics.sidecar(null))
    }

    @Test
    fun `embedded lyrics win when synced, but a synced sidecar still beats plain embedded`() {
        val syncedEmbedded = "[00:01.00]<00:01.00>hello <00:01.50>world"
        val syncedSidecar = "[00:01.00]hello world"
        val plainEmbedded = "hello world\nsecond line"
        val plainSidecar = "sidecar plain text"

        assertEquals(syncedEmbedded, EmbeddedLyrics.pickPreferred(syncedEmbedded, syncedSidecar))
        assertEquals(syncedSidecar, EmbeddedLyrics.pickPreferred(plainEmbedded, syncedSidecar))
        assertEquals(plainEmbedded, EmbeddedLyrics.pickPreferred(plainEmbedded, plainSidecar))
        assertEquals(syncedSidecar, EmbeddedLyrics.pickPreferred(null, syncedSidecar))
        assertEquals(plainEmbedded, EmbeddedLyrics.pickPreferred(plainEmbedded, null))
        assertNull(EmbeddedLyrics.pickPreferred(null, null))
    }

    /** A package directory holding a playlist plus whatever [files] the case needs. */
    private fun packageDir(vararg files: Pair<String, String>): File {
        val root = createTempDirectory("offline").toFile().also(File::deleteOnExit)
        File(root, "playlist.m3u8").writeText("#EXTM3U\n#EXT-X-ENDLIST\n")
        files.forEach { (name, text) -> File(root, name).writeText(text) }
        return root
    }

    // ---- Minimal containers, just enough shape for each tagger to accept ----

    /** `ftyp` then an empty `moov`, which is all [Mp4Tagger] looks for. */
    private fun minimalMp4(): ByteArray = box("ftyp", "isom".toByteArray()) + box("moov", ByteArray(0))

    private fun box(type: String, payload: ByteArray): ByteArray {
        val size = 8 + payload.size
        return byteArrayOf(
            (size ushr 24).toByte(), (size ushr 16).toByte(),
            (size ushr 8).toByte(), size.toByte(),
        ) + type.toByteArray(Charsets.ISO_8859_1) + payload
    }

    /** `fLaC`, a last-block STREAMINFO, then a byte standing in for the frames. */
    private fun minimalFlac(): ByteArray {
        val streamInfo = ByteArray(34)
        return "fLaC".toByteArray() +
            byteArrayOf(0x80.toByte(), 0, 0, streamInfo.size.toByte()) + streamInfo +
            byteArrayOf(0xFF.toByte())
    }

    /** An EBML header and a Segment whose declared size covers a minimal Cluster. */
    private fun minimalWebm(): ByteArray {
        val header = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) +
            byteArrayOf(0x84.toByte()) + ByteArray(4)
        val body = byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75, 0x83.toByte(), 0xE7.toByte(), 0x81.toByte(), 0x00)
        val segment = byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67) +
            // An 8-byte length so there is room to grow it when tags are appended.
            byteArrayOf(0x01, 0, 0, 0, 0, 0, 0, body.size.toByte()) + body
        return header + segment
    }
}
