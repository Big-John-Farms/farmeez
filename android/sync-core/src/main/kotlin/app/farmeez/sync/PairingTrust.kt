package app.farmeez.sync

import app.farmeez.model.PairQrPayload
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import kotlinx.serialization.json.Json

class PairingPayloadException(message: String) : Exception(message)
class FingerprintMismatchException(message: String) : Exception(message)

private val pairingJson = Json { ignoreUnknownKeys = true }

/** Parse `farmeez://pair?d=<base64url(json)>`; reject other versions. */
fun parsePairingUri(uri: String): PairQrPayload {
    val prefix = "farmeez://pair?d="
    if (!uri.startsWith(prefix)) throw PairingPayloadException("Not a Farmeez pairing code")
    val token = uri.removePrefix(prefix).trim()
    if (token.isEmpty()) throw PairingPayloadException("Missing pairing payload")
    val padded = token + "=".repeat((4 - token.length % 4) % 4)
    val bytes = try {
        Base64.getUrlDecoder().decode(padded)
    } catch (e: IllegalArgumentException) {
        throw PairingPayloadException("Invalid pairing code encoding")
    }
    val payload = try {
        pairingJson.decodeFromString(PairQrPayload.serializer(), bytes.decodeToString())
    } catch (e: Exception) {
        throw PairingPayloadException("Invalid pairing payload")
    }
    if (payload.v != 1) throw PairingPayloadException("Unsupported pairing payload version ${payload.v}")
    if (!payload.hub.startsWith("https://")) throw PairingPayloadException("Hub URL must use HTTPS")
    if (payload.hid.isBlank() || payload.ca.length != 64 || payload.pc.isBlank()) {
        throw PairingPayloadException("Pairing payload is missing Hub details")
    }
    return payload
}

fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

fun constantTimeEqualsHex(a: String, b: String): Boolean {
    val left = a.lowercase().toByteArray()
    val right = b.lowercase().toByteArray()
    return MessageDigest.isEqual(left, right)
}

/** Decode a PEM certificate (as served by /ca.crt) to DER bytes. */
fun pemToDer(pem: ByteArray): ByteArray {
    val text = pem.decodeToString()
    val match = Regex("-----BEGIN CERTIFICATE-----([\\s\\S]*?)-----END CERTIFICATE-----").find(text)
        ?: throw IllegalArgumentException("No certificate in PEM")
    val der = Base64.getMimeDecoder().decode(match.groupValues[1])
    // Round-trip through X.509 parser to reject garbage early.
    CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate
    return der
}

/** Normalize a PEM or DER root certificate to validated DER bytes. */
fun rootCaDer(caBytes: ByteArray): ByteArray {
    val der = if (caBytes.decodeToString().contains("BEGIN CERTIFICATE")) pemToDer(caBytes) else caBytes
    // Round-trip through the X.509 parser to reject garbage early.
    CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate
    return der
}

/**
 * Verify the Hub root CA fingerprint from /ca.crt (PEM or DER) against the QR `ca`.
 * Returns the DER bytes to pin; throws FingerprintMismatchException on mismatch.
 */
fun verifyRootCa(caBytes: ByteArray, expectedSha256: String): ByteArray {
    val der = rootCaDer(caBytes)
    val actual = sha256Hex(der)
    if (!constantTimeEqualsHex(actual, expectedSha256)) {
        throw FingerprintMismatchException("This is not your Hub")
    }
    return der
}

/** First four groups of four hex characters, as shown beside the Hub console fingerprint. */
fun fingerprintGroups(sha256Hex: String, groups: Int = 4): String =
    sha256Hex.lowercase().take(groups * 4).chunked(4).joinToString("-")
