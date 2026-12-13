package com.safestitch.business.ui

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.oned.Code128Writer
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The scanner's decoding, with real ZXing images laid out as a phone camera delivers them. */
class ScannerTest {
    private fun reader() = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to SCAN_FORMATS)) }

    /** Grey-scale bytes (0 = black, 255 = white) of a code, with [padding] spare bytes at the end of each row. */
    private fun pixels(m: BitMatrix, padding: Int = 0): Pair<ByteArray, Int> {
        val stride = m.width + padding
        val out = ByteArray(stride * m.height) { 0x7F }
        for (y in 0 until m.height) for (x in 0 until m.width) out[y * stride + x] = if (m[x, y]) 0 else 0xFF.toByte()
        return out to stride
    }

    /** The same picture turned a quarter turn the other way: how the sensor sees a code held level in front of an upright phone. */
    private fun sideways(m: BitMatrix): BitMatrix {
        val out = BitMatrix(m.height, m.width)
        for (y in 0 until m.height) for (x in 0 until m.width) if (m[x, y]) out.set(y, m.width - 1 - x)
        return out
    }

    private fun decode(data: ByteArray, stride: Int, width: Int, height: Int): String =
        reader().decode(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(data, stride, height, 0, 0, width, height, false)))).text

    @Test
    fun rotationTurnsAQuarterClockwiseAndDropsRowPadding() {
        // 3 wide x 2 high, each row padded by 1 byte:  a b c | d e f
        val data = byteArrayOf(1, 2, 3, 9, 4, 5, 6, 9)
        // clockwise: d a / e b / f c
        assertArrayEquals(byteArrayOf(4, 1, 5, 2, 6, 3), rotateLuminance(data, 3, 2, 4))
    }

    @Test
    fun aSidewaysBarcodeIsOnlyReadableAfterTheTurn() {
        val code = sideways(Code128Writer().encode("FE-001", BarcodeFormat.CODE_128, 400, 120, mapOf(EncodeHintType.MARGIN to 20)))
        val (data, stride) = pixels(code, padding = 16)
        assertThrows(NotFoundException::class.java) { decode(data, stride, code.width, code.height) }
        val turned = rotateLuminance(data, code.width, code.height, stride)
        assertEquals("FE-001", decode(turned, code.height, code.height, code.width))
    }

    @Test
    fun aSafeStitchQrLabelIsReadAsIs() {
        val label = "SAFESTITCH:EQ:ALP:FE-001"
        val code = QRCodeWriter().encode(label, BarcodeFormat.QR_CODE, 300, 300)
        val (data, stride) = pixels(code, padding = 8)
        assertEquals(label, decode(data, stride, code.width, code.height))
    }

    @Test
    fun theScannerAcceptsQrAndCommonBarcodes() {
        assertTrue(BarcodeFormat.QR_CODE in SCAN_FORMATS)
        assertTrue(listOf(BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.EAN_13, BarcodeFormat.DATA_MATRIX).all { it in SCAN_FORMATS })
    }
}
