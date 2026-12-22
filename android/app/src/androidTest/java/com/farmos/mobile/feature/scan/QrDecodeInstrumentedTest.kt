package com.farmos.mobile.feature.scan

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.farmos.mobile.utils.QRGenerator
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

// Step 19 E2E: proves the one link the emulator camera cannot (black frames on every backend
// due to missing opengl32sw + broken window compositing). ML Kit's BarcodeScanning is fed the
// exact bitmap QRGenerator produces for labels via InputImage.fromBitmap — the same ML Kit
// pipeline QrCodeAnalyzer uses for camera frames (docs/04 §5), just with a bitmap source.
@RunWith(AndroidJUnit4::class)
class QrDecodeInstrumentedTest {

    // docs/02 §3 — QR payload is a short public code only. Live DB on the test emulator has
    // JasmineRice with qrCodeId = FARM-CF4A070B; this proves that code round-trips ZXing → ML Kit.
    private val knownAssetCode = "FARM-CF4A070B"

    @Test
    fun qrGeneratorBitmap_decodesViaMlKit_toKnownAssetCode() {
        val bitmap = QRGenerator.generateBitmap(knownAssetCode)
        assertNotNull("QRGenerator should produce a bitmap for a short code", bitmap)
        assertTrue("QR bitmap must be square", bitmap!!.width == bitmap.height)

        val image = InputImage.fromBitmap(bitmap, 0)
        val barcodes = Tasks.await(BarcodeScanning.getClient().process(image))

        assertTrue("ML Kit should detect exactly one barcode, got ${barcodes.size}", barcodes.size == 1)
        assertEquals("Decoded raw value must equal the QR payload", knownAssetCode, barcodes[0].rawValue)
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

        val image = InputImage.fromBitmap(bitmap!!, 0)
        val barcodes = Tasks.await(BarcodeScanning.getClient().process(image))

        assertTrue(barcodes.size == 1)
        assertEquals(code, barcodes[0].rawValue)
    }
}
