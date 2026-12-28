package com.music.bitchord.playback.dsd

import android.net.StubUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.extractor.ts.AdtsExtractor
import com.music.bitchord.playback.aiff.AiffExtractor
import com.music.bitchord.playback.flac.TolerantFlacExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class DsdExtractorsFactoryTest {

    @Test
    fun includesCustomExtractorsAndWrapsFlac() {
        val extractors = DsdExtractorsFactory().createExtractors(StubUri(), emptyMap())
        assertTrue(extractors.any { it is DsdExtractor })
        assertTrue(extractors.any { it is AiffExtractor })
        assertTrue(extractors.any { it is TolerantFlacExtractor })
    }

    @Test
    fun enablesConstantBitrateSeekingForSeekTablelessStreams() {
        val stock = DefaultExtractorsFactory().createExtractors(StubUri(), emptyMap())
        val stockAdts = stock.first { it is AdtsExtractor }
        val stockMp3 = stock.first { it is Mp3Extractor }
        assertEquals(
            "Baseline DefaultExtractorsFactory leaves CBR seeking disabled",
            0,
            readFlags(stockAdts) and AdtsExtractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING,
        )
        assertEquals(
            "Baseline DefaultExtractorsFactory leaves MP3 CBR seeking disabled",
            0,
            readFlags(stockMp3) and Mp3Extractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING,
        )

        val extractors = DsdExtractorsFactory().createExtractors(StubUri(), emptyMap())
        val adts = extractors.first { it is AdtsExtractor }
        val mp3 = extractors.first { it is Mp3Extractor }
        assertTrue(
            "DsdExtractorsFactory must enable CBR seeking on AdtsExtractor",
            (readFlags(adts) and AdtsExtractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING) != 0,
        )
        assertTrue(
            "DsdExtractorsFactory must enable CBR seeking on Mp3Extractor",
            (readFlags(mp3) and Mp3Extractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING) != 0,
        )
    }

    private fun readFlags(extractor: Any): Int {
        val field = extractor.javaClass.getDeclaredField("flags")
        field.isAccessible = true
        return field.getInt(extractor)
    }
}
