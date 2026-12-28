package com.music.bitchord.ui.player

import com.music.bitchord.data.lyrics.LyricAlignment
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.lyrics.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricStripSplitTest {

    @Test
    fun singleRangeOrGapPassesThroughUnchanged() {
        val line = LyricLine(10_000L, "Short line")
        assertEquals(listOf(line), splitLyricLineByCharRanges(line, 14_000L, listOf(0 until line.text.length)))

        val gap = LyricLine(10_000L, "")
        assertEquals(listOf(gap), splitLyricLineByCharRanges(gap, 14_000L, listOf(0..0, 1..1)))
    }

    @Test
    fun lineSyncedSplitInterpolatesTimestampsProportionally() {
        val text = "First half of line Second half of line"
        val line = LyricLine(10_000L, text, alignment = LyricAlignment.End)
        val splitIdx = text.indexOf("Second")
        val chunks = splitLyricLineByCharRanges(
            line = line,
            lineEndMs = 14_000L,
            ranges = listOf(0 until splitIdx, splitIdx until text.length),
        )
        assertEquals(2, chunks.size)
        assertEquals("First half of line", chunks[0].text)
        assertEquals("Second half of line", chunks[1].text)
        assertEquals(10_000L, chunks[0].timeMs)
        assertTrue("Second chunk should start between start and end", chunks[1].timeMs in 11_500L..12_500L)
        assertEquals(LyricAlignment.End, chunks[1].alignment)
    }

    @Test
    fun wordSyncedSplitPreservesExactWordTimingAndStartsAtChunkFirstWord() {
        val words = listOf(
            LyricWord(10_000L, 10_500L, "We"),
            LyricWord(10_500L, 11_200L, "dance"),
            LyricWord(11_400L, 12_000L, "through"),
            LyricWord(12_000L, 13_000L, "midnight"),
        )
        val text = "We dance through midnight"
        val line = LyricLine(10_000L, text, words = words)
        val splitIdx = text.indexOf("through")
        val chunks = splitLyricLineByCharRanges(
            line = line,
            lineEndMs = 14_000L,
            ranges = listOf(0 until splitIdx, splitIdx until text.length),
        )
        assertEquals(2, chunks.size)
        assertEquals("We dance", chunks[0].text)
        assertEquals(listOf("We", "dance"), chunks[0].words.map { it.text })
        assertEquals(10_000L, chunks[0].timeMs)
        assertEquals(11_200L, chunks[0].sungUntilMs)

        assertEquals("through midnight", chunks[1].text)
        assertEquals(listOf("through", "midnight"), chunks[1].words.map { it.text })
        assertEquals(11_400L, chunks[1].timeMs)
        assertEquals(13_000L, chunks[1].sungUntilMs)
    }

    @Test
    fun finalLineWithoutEndUsesFallbackDurationAndKeepsMonotonicTimestamps() {
        val text = "One two three"
        val line = LyricLine(50_000L, text)
        val chunks = splitLyricLineByCharRanges(
            line = line,
            lineEndMs = null,
            ranges = listOf(0 until 4, 4 until 8, 8 until text.length),
        )
        assertEquals(3, chunks.size)
        assertEquals(50_000L, chunks[0].timeMs)
        assertTrue(chunks[1].timeMs > chunks[0].timeMs)
        assertTrue(chunks[2].timeMs > chunks[1].timeMs)
        assertTrue(chunks[2].timeMs < 54_000L)
    }

    @Test
    fun wordStraddlingWrapFallsBackToProportionalTimingInsteadOfCorruptingWordBounds() {
        val text = "Supercalifragilistic"
        val line = LyricLine(
            timeMs = 10_000L,
            text = text,
            words = listOf(LyricWord(10_000L, 14_000L, text)),
        )
        val chunks = splitLyricLineByCharRanges(
            line = line,
            lineEndMs = 14_000L,
            ranges = listOf(0 until 10, 10 until text.length),
        )
        assertEquals(2, chunks.size)
        assertEquals("Supercalif", chunks[0].text)
        assertEquals("ragilistic", chunks[1].text)
        assertTrue("Straddled word must not stay whole on chunk 0", chunks[0].words.isEmpty())
        assertTrue(chunks[1].words.isEmpty())
        assertEquals(10_000L, chunks[0].timeMs)
        assertEquals(12_000L, chunks[1].timeMs)
    }
}
