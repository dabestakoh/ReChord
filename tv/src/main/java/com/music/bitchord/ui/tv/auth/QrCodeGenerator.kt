package com.music.bitchord.ui.tv.auth

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Generates ISO/IEC 18004 QR matrices using ZXing (bundled in `:tv`) for TV pairing
 * deep links and update URLs.
 */
object QrCodeGenerator {

    /**
     * Generates a 2D boolean array representing the QR code matrix (true = dark, false = light).
     */
    fun encode(text: String): Array<BooleanArray> {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 0,
            EncodeHintType.CHARACTER_SET to "UTF-8",
        )
        val bitMatrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        return Array(bitMatrix.height) { r ->
            BooleanArray(bitMatrix.width) { c ->
                bitMatrix.get(c, r)
            }
        }
    }
}
