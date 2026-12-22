package com.farmos.mobile.feature.scan

import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage

// docs/04 §5 — QR analyzer (bug-fixed): stops analyzing after the first match, and the
// caller must unbind the camera + call close() in onDispose so a matched scan stops the
// camera, not just the frame processing. reset() re-arms for a not-found retry.
class QrCodeAnalyzer(
    private val onQrCodeDetected: (String) -> Unit
) : ImageAnalysis.Analyzer {

    private val scanner = BarcodeScanning.getClient()
    @Volatile private var hasMatched = false

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        if (hasMatched) { imageProxy.close(); return } // stop processing after first hit
        val mediaImage = imageProxy.image
        if (mediaImage == null) { imageProxy.close(); return }
        val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        scanner.process(image)
            .addOnSuccessListener { barcodes ->
                val code = barcodes.firstOrNull()?.rawValue
                if (code != null && !hasMatched) {
                    hasMatched = true
                    onQrCodeDetected(code)
                }
            }
            .addOnCompleteListener { imageProxy.close() }
    }

    /** Call from the screen's DisposableEffect/onDispose to release the ML Kit client. */
    fun close() = scanner.close()

    /** Re-arm after a not-found result so the user can try another label. */
    fun reset() { hasMatched = false }
}
