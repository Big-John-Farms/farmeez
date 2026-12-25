package com.farmos.mobile.feature.scan

import android.graphics.ImageFormat
import android.os.Handler
import android.os.Looper
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

// docs/04 §5 — QR analyzer: stops analyzing after the first match, and the caller must
// unbind the camera + call close() in onDispose so a matched scan stops the camera, not
// just the frame processing. reset() re-arms for a not-found retry.
//
// Decoding is ZXing core (com.google.zxing), already a dependency for label generation —
// no Google Play services and no ML Kit. The pure decode rules live in QrDecoder below so
// they are unit-testable on the JVM without a camera or a device. QR codes are
// orientation-invariant (finder patterns), so no rotation handling is needed here.
//
// G11 review P2/P1: the heavy ZXing decode never runs on the caller's (main) thread, and the
// work queue is BOUNDED. analyze() copies the frame's pixels and closes the ImageProxy on the
// calling thread (cheap), then decodes on a single background thread with a queue of 1 — a
// frame still in flight means later frames are dropped, so a slow phone cannot pile frames up
// and run out of memory. close() marks the analyzer closed, drops any callback already posted
// and shuts the thread down, so nothing posts to a disposed screen.
class QrCodeAnalyzer(
    private val onQrCodeDetected: (String) -> Unit
) : ImageAnalysis.Analyzer {

    @Volatile private var hasMatched = false
    @Volatile private var closed = false

    // One worker, a queue of exactly one frame, and drop the frame when that is full:
    // at most one frame decoding plus one waiting, never an unbounded backlog.
    private val decoder = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS,
        LinkedBlockingQueue(1),
        { r -> Thread(r, "qr-decode").apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardPolicy()
    )
    private val main = Handler(Looper.getMainLooper())

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        if (hasMatched || closed) { imageProxy.close(); return } // stop after first hit / after close
        val frame = extractFrame(imageProxy) // copy the pixels off the proxy (cheap), then close
        imageProxy.close()
        if (frame == null) return
        try {
            decoder.execute {
                val code = try {
                    when (frame) {
                        is Frame.Yuv -> QrDecoder.decodeLuminance(frame.data, frame.width, frame.height, frame.rowStride)
                        is Frame.Rgba -> QrDecoder.decodeArgb(frame.argb, frame.width, frame.height)
                    }
                } catch (_: Exception) {
                    null // a bad frame is not a match; keep scanning
                }
                if (code != null && !hasMatched && !closed) {
                    hasMatched = true
                    main.post { if (!closed) onQrCodeDetected(code) } // callback stays on the UI thread
                }
            }
        } catch (_: RejectedExecutionException) {
            // close() ran between the check above and the submit; the frame is simply dropped.
        }
    }

    /** A frame's pixels copied out of the ImageProxy, so the proxy can be closed at once. */
    private sealed interface Frame {
        class Yuv(val data: ByteArray, val width: Int, val height: Int, val rowStride: Int) : Frame
        class Rgba(val argb: IntArray, val width: Int, val height: Int) : Frame
    }

    private fun extractFrame(imageProxy: ImageProxy): Frame? {
        val width = imageProxy.width
        val height = imageProxy.height
        if (width <= 0 || height <= 0) return null
        return when {
            // CameraX ImageAnalysis delivers YUV_420_888 by default.
            imageProxy.format == ImageFormat.YUV_420_888 -> {
                val plane = imageProxy.planes[0]
                val data = ByteArray(plane.buffer.remaining())
                plane.buffer.get(data)
                Frame.Yuv(data, width, height, plane.rowStride)
            }
            // Some devices/configs give a single-plane RGBA frame. ImageFormat.RGBA_8888 is
            // not part of the public SDK, so the single-plane layout is the test.
            imageProxy.planes.size == 1 -> {
                val plane = imageProxy.planes[0]
                val argb = IntArray(width * height)
                readArgb(plane.buffer, argb, width, height, plane.rowStride)
                Frame.Rgba(argb, width, height)
            }
            else -> null
        }
    }

    private fun readArgb(
        buffer: java.nio.ByteBuffer,
        argb: IntArray,
        width: Int,
        height: Int,
        rowStride: Int
    ) {
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        for (y in 0 until height) {
            val rowStart = y * rowStride
            for (x in 0 until width) {
                val i = rowStart + x * 4
                if (i + 3 < bytes.size) {
                    val r = bytes[i].toInt() and 0xFF
                    val g = bytes[i + 1].toInt() and 0xFF
                    val b = bytes[i + 2].toInt() and 0xFF
                    argb[y * width + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
    }

    /**
     * Call from the screen's DisposableEffect/onDispose. Marks the analyzer closed (so a frame
     * already decoding never posts), drops any callback already posted to the main thread, and
     * shuts the decode thread down. The camera itself is stopped by the caller's unbind.
     */
    fun close() {
        closed = true
        main.removeCallbacksAndMessages(null)
        decoder.shutdown()
    }

    /** Re-arm after a not-found result so the user can try another label. */
    fun reset() { hasMatched = false }
}

/**
 * Pure-JVM QR decode on ZXing core: no Android, no camera and no Play services types, so the
 * decode rules run in a plain unit test. Returns the decoded text, or null when nothing is a
 * readable QR code (the caller shows "not found", never a crash).
 */
object QrDecoder {

    /** Decode a QR code from ARGB pixels (alpha ignored), e.g. a camera RGBA frame. */
    fun decodeArgb(argb: IntArray, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0 || argb.size < width * height) return null
        return decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(width, height, argb))))
    }

    /**
     * Decode a QR code from a single-channel luminance plane, e.g. the Y plane of a camera
     * YUV_420_888 frame. [rowStride] is the plane's bytes per row; it may be wider than the
     * image, so the plane is copied tight when needed.
     */
    fun decodeLuminance(plane: ByteArray, width: Int, height: Int, rowStride: Int): String? {
        if (width <= 0 || height <= 0 || rowStride < width) return null
        val data = if (rowStride == width) plane else tight(plane, width, height, rowStride)
        if (data.size < width * height) return null
        val source = PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false)
        return decode(BinaryBitmap(HybridBinarizer(source)))
    }

    private fun tight(plane: ByteArray, width: Int, height: Int, rowStride: Int): ByteArray {
        val out = ByteArray(width * height)
        for (y in 0 until height) {
            val src = y * rowStride
            if (src + width <= plane.size) System.arraycopy(plane, src, out, y * width, width)
        }
        return out
    }

    private fun decode(bitmap: BinaryBitmap): String? {
        val reader = QRCodeReader()
        return try {
            reader.decode(bitmap).text
        } catch (_: ReaderException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
