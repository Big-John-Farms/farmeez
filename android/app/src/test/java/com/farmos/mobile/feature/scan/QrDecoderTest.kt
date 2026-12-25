package com.farmos.mobile.feature.scan

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// G11 proof: the ZXing decode (QrDecoder, the same code QrCodeAnalyzer uses for camera
// frames) is fed 30 made-up pictures — small, dark, turned, a Hub pairing code and item
// labels — and the decode table is printed for the lane log. QR codes are orientation-
// invariant, so every turned picture must decode; the deliberately dark and tiny ones are
// reported honestly (poor light is hard for any decoder, Google's included).
class QrDecoderTest {

    private data class Pic(
        val label: String,
        val content: String,
        val sizePx: Int,
        val rotate: Int,
        val brightness: Double
    )

    private fun pairingUri(): String {
        val ca = "0123456789abcdef".repeat(4) // 64 hex chars, like a real pairing payload
        val json = "{" +
            "\"v\":1," +
            "\"hub\":\"https://farm.example.com\"," +
            "\"hid\":\"hub-9F2C84E1\"," +
            "\"ca\":\"$ca\"," +
            "\"pc\":\"PAIR-7K3M\"," +
            "\"p\":1," +
            "\"u\":\"Suan Thong Farm\"" +
            "}"
        val token = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(json.toByteArray(Charsets.UTF_8))
        return "farmeez://pair?d=$token"
    }

    /** Render [content] as a square QR, apply [brightness], rotate by [rotate] degrees. */
    private fun render(content: String, sizePx: Int, rotate: Int, brightness: Double): Pair<Int, IntArray> {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val n = matrix.width
        assertEquals("QR must be square for this test", n, matrix.height)
        val out = IntArray(n * n)
        for (y in 0 until n) {
            for (x in 0 until n) {
                val level = (if (matrix[x, y]) 0 else 255) * brightness
                val v = level.toInt().coerceIn(0, 255)
                out[y * n + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
        }
        var cur = out
        repeat(((rotate / 90) % 4 + 4) % 4) { cur = rotate90(cur, n) }
        return n to cur
    }

    private fun rotate90(p: IntArray, n: Int): IntArray {
        val out = IntArray(n * n)
        for (r in 0 until n) for (c in 0 until n) out[c * n + (n - 1 - r)] = p[r * n + c]
        return out
    }

    @Test
    fun thirtyPictures_decodeTable() {
        val item = { i: Int -> "FARM-%08X".format(i) }
        val hub = { i: Int -> "HUB-%08X".format(i) }
        val pics = listOf(
            Pic("item normal", item(1), 512, 0, 1.0),
            Pic("item small", item(2), 110, 0, 1.0),
            Pic("item tiny", item(3), 76, 0, 1.0),
            Pic("item turn90", item(4), 220, 90, 1.0),
            Pic("item turn180", item(5), 220, 180, 1.0),
            Pic("item turn270", item(6), 220, 270, 1.0),
            Pic("item dark", item(7), 220, 0, 0.5),
            Pic("item very dark", item(8), 220, 0, 0.35),
            Pic("pair normal", pairingUri(), 320, 0, 1.0),
            Pic("pair small", pairingUri(), 200, 0, 1.0),
            Pic("pair turn90", pairingUri(), 320, 90, 1.0),
            Pic("pair turn180", pairingUri(), 320, 180, 1.0),
            Pic("pair turn270", pairingUri(), 320, 270, 1.0),
            Pic("pair dark", pairingUri(), 320, 0, 0.5),
            Pic("pair very dark", pairingUri(), 320, 0, 0.35),
            Pic("hub normal", hub(1), 320, 0, 1.0),
            Pic("hub small", hub(2), 200, 0, 1.0),
            Pic("hub turn90", hub(3), 320, 90, 1.0),
            Pic("hub turn180", hub(4), 320, 180, 1.0),
            Pic("hub dark", hub(5), 320, 0, 0.5),
            Pic("item2 normal", item(11), 300, 0, 1.0),
            Pic("item2 turn90", item(12), 300, 90, 1.0),
            Pic("item2 dark", item(13), 300, 0, 0.6),
            Pic("item2 small", item(14), 130, 0, 1.0),
            Pic("pair2 normal", pairingUri(), 260, 0, 1.0),
            Pic("pair2 turn90", pairingUri(), 260, 90, 1.0),
            Pic("hub2 normal", hub(21), 260, 0, 1.0),
            Pic("hub2 small", hub(22), 170, 0, 1.0),
            Pic("hub2 turn180", hub(23), 260, 180, 1.0),
            Pic("hub2 dark", hub(24), 260, 0, 0.55)
        )
        assertEquals("the packet asks for 30 pictures", 30, pics.size)

        val rows = StringBuilder()
        var decoded = 0
        var reasonableFailed = 0
        pics.forEachIndexed { i, p ->
            val (side, px) = render(p.content, p.sizePx, p.rotate, p.brightness)
            val ok = QrDecoder.decodeArgb(px, side, side) != null
            if (ok) decoded++
            // G11 review P2: the "reasonable" threshold is stated up front, not fitted after
            // the fact. A picture is reasonable when brightness > 0.4 and size > 80 px;
            // rotation must never matter. The hard cases (<= 80 px or <= 0.4 brightness) are
            // reported, not asserted. Density note: a long payload (a pairing URI) has more QR
            // modules, so it needs more pixels — an 80 px pairing code can fail even though a
            // short item code at 80 px decodes. That is a property of QR density, not a ZXing
            // regression; the 30 pictures above keep pairing codes at >= 200 px.
            val reasonable = p.brightness > 0.4 && p.sizePx > 80
            if (reasonable && !ok) reasonableFailed++
            rows.append(String.format("%2d  %-16s size=%3d rot=%3d bright=%.2f  %s%n",
                i + 1, p.label, p.sizePx, p.rotate, p.brightness, if (ok) "decoded" else "NOT decoded"))
        }
        println("G11 QR decode table (30 pictures):")
        print(rows)
        println("G11 decoded=$decoded/30 reasonableFailures=$reasonableFailed")

        // Rotation must never break a decode, and no reasonable picture may fail.
        assertEquals("every reasonable picture must decode", 0, reasonableFailed)
        assertTrue("ZXing must decode the large majority", decoded >= 24)
        // A frame that is not a QR code decodes to null, not a crash.
        assertNull(QrDecoder.decodeArgb(IntArray(64 * 64), 64, 64))
    }

    @Test
    fun luminancePlane_decodes_withRowStridePadding() {
        // G11 review P2: the production camera path reads the Y plane (QrDecoder.decodeLuminance),
        // not decodeArgb. Build a Y plane wider than the image (rowStride > width) with garbage
        // padding, and prove the tight() copy still decodes it.
        val content = "FARM-DEADBEEF"
        val size = 220
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
        val n = matrix.width
        val rowStride = n + 7
        val plane = ByteArray(rowStride * n)
        for (y in 0 until n) {
            for (x in 0 until n) {
                plane[y * rowStride + x] = (if (matrix[x, y]) 0 else 255).toByte()
            }
            for (x in n until rowStride) plane[y * rowStride + x] = 127 // garbage padding
        }
        assertEquals(content, QrDecoder.decodeLuminance(plane, n, n, rowStride))
    }

    @Test
    fun luminancePlane_tightRowStride_decodes() {
        // rowStride == width: the direct path (no copy).
        val content = "FARM-12345678"
        val size = 200
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
        val n = matrix.width
        val plane = ByteArray(n * n)
        for (y in 0 until n) {
            for (x in 0 until n) plane[y * n + x] = (if (matrix[x, y]) 0 else 255).toByte()
        }
        assertEquals(content, QrDecoder.decodeLuminance(plane, n, n, n))
    }
}
