package com.farmos.mobile.utils

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

// docs/02 §3 — QR payload is a short public code only, never raw farm data; the code is a
// separate mutable unique-indexed column, not the primary key (regenerable label).
object QRGenerator {

    /** docs/02 §3 — e.g. "FARM-9F2C84E1": 8 random hex chars, regenerable label code. */
    fun newCode(): String {
        val chars = "0123456789ABCDEF"
        val suffix = buildString { repeat(8) { append(chars.random()) } }
        return "FARM-$suffix"
    }

    /** Render the code as a square black-on-white QR bitmap (built-in quiet zone). */
    fun generateBitmap(content: String, sizePx: Int = 512): Bitmap? = try {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            for (x in 0 until sizePx) {
                pixels[y * sizePx + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
            }
        }
        Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
    } catch (_: IllegalArgumentException) {
        null // content too long for the requested matrix size
    }
}
