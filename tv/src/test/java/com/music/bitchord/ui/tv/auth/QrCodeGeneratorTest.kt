package com.music.bitchord.ui.tv.auth

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Test

class QrCodeGeneratorTest {

    @Test
    fun encodesAndDecodesLongTvPairUri() {
        val pairUri = "rechord://tv-pair" +
            "?host=192.168.1.50&port=8765" +
            "&token=0123456789abcdef0123456789abcdef" +
            "&code=363512" +
            "&name=sdk_google_atv64_x86_64" +
            "&id=a21c0136-9093-46a4-ae68-3beb0a6f7d82"

        val matrix = QrCodeGenerator.encode(pairUri)
        assertEquals(pairUri, decodeMatrix(matrix))
    }

    @Test
    fun encodesAndDecodesReleaseUrl() {
        val url = "https://github.com/example/ReChord/releases/tag/v2.0.0-rc1"
        val matrix = QrCodeGenerator.encode(url)
        assertEquals(url, decodeMatrix(matrix))
    }

    private fun decodeMatrix(matrix: Array<BooleanArray>): String {
        val quietZone = 4
        val scale = 4
        val size = matrix.size
        val side = (size + quietZone * 2) * scale
        val pixels = IntArray(side * side) { 0xFFFFFFFF.toInt() }
        for (r in 0 until size) {
            for (c in 0 until size) {
                if (matrix[r][c]) {
                    val baseY = (r + quietZone) * scale
                    val baseX = (c + quietZone) * scale
                    for (dy in 0 until scale) {
                        val rowOffset = (baseY + dy) * side + baseX
                        for (dx in 0 until scale) {
                            pixels[rowOffset + dx] = 0xFF000000.toInt()
                        }
                    }
                }
            }
        }
        val source = RGBLuminanceSource(side, side, pixels)
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        val hints = mapOf(DecodeHintType.TRY_HARDER to true)
        return QRCodeReader().decode(bitmap, hints).text
    }
}
