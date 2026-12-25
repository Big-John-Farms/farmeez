package com.farmos.mobile.feature.scan

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.farmos.mobile.utils.QRGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

// Step 19 E2E: proves the one link the emulator camera cannot (black frames on every backend
// due to missing opengl32sw + broken window compositing). The bitmap QRGenerator produces for
// labels is fed through the same ZXing decode QrCodeAnalyzer uses for camera frames
// (docs/04 §5), just with a bitmap source. G11: ZXing core replaces ML Kit, so no Google
// Play services is needed to run this.
@RunWith(AndroidJUnit4::class)
class QrDecodeInstrumentedTest {

    // docs/02 §3 — QR payload is a short public code only. Live DB on the test emulator has
    // JasmineRice with qrCodeId = FARM-CF4A070B; this proves that code round-trips ZXing.
    private val knownAssetCode = "FARM-CF4A070B"

    /** Decode a QR bitmap the way the analyzer does: pixels in, text out. */
    private fun decode(bitmap: Bitmap): String? {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return QrDecoder.decodeArgb(pixels, bitmap.width, bitmap.height)
    }

    @Test
    fun qrGeneratorBitmap_decodesViaZxing_toKnownAssetCode() {
        val bitmap = QRGenerator.generateBitmap(knownAssetCode)
        assertNotNull("QRGenerator should produce a bitmap for a short code", bitmap)
        assertTrue("QR bitmap must be square", bitmap!!.width == bitmap.height)
        assertEquals("Decoded raw value must equal the QR payload", knownAssetCode, decode(bitmap))
    }

    @Test
    fun qrGenerator_newCode_hasFarmPrefixAnd8HexChars() {
        val code = QRGenerator.newCode()
        assertTrue("code must start with FARM-", code.startsWith("FARM-"))
        val suffix = code.removePrefix("FARM-")
        assertEquals("suffix must be exactly 8 chars", 8, suffix.length)
        assertTrue("suffix must be hex uppercase", suffix.all { it in "0123456789ABCDEF" })
    }

    @Test
    fun qrGenerator_bitmap_decodesSelfGeneratedNewCode() {
        val code = QRGenerator.newCode()
        val bitmap = QRGenerator.generateBitmap(code)
        assertNotNull(bitmap)
        assertEquals(code, decode(bitmap!!))
    }
}
