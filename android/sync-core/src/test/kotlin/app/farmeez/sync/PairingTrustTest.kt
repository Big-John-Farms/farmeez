package app.farmeez.sync

import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingTrustTest {
    private fun payloadUri(json: String): String =
        "farmeez://pair?d=" + Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())

    @Test
    fun `parses valid v1 pairing payload and rejects other versions`() {
        val json = """{"v":1,"hub":"https://farm.test","hid":"h1","ca":"${"a".repeat(64)}","pc":"ABCD2345"}"""
        val parsed = parsePairingUri(payloadUri(json))
        assertEquals("https://farm.test", parsed.hub)
        assertEquals("h1", parsed.hid)
        assertEquals("ABCD2345", parsed.pc)
        val bad = runCatching {
            parsePairingUri(payloadUri(json.replace("\"v\":1", "\"v\":2")))
        }.exceptionOrNull()
        assertTrue(bad is PairingPayloadException)
        assertTrue(runCatching { parsePairingUri("https://example.com") }.exceptionOrNull() is PairingPayloadException)
    }

    @Test
    fun `parses optional target user and single scan flag and ignores unknown fields`() {
        val base = """{"v":1,"hub":"https://farm.test","hid":"h1","ca":"${"a".repeat(64)}","pc":"ABCD2345"}"""
        val plain = parsePairingUri(payloadUri(base))
        assertNull(plain.u)
        assertNull(plain.p)
        val json = """{"v":1,"hub":"https://farm.test","hid":"h1","ca":"${"a".repeat(64)}","pc":"ABCD2345","u":"Somchai","p":1,"future":"ignored"}"""
        val parsed = parsePairingUri(payloadUri(json))
        assertEquals("Somchai", parsed.u)
        assertEquals(1, parsed.p)
        assertEquals("ABCD2345", parsed.pc)
    }

    @Test
    fun `sha256 and constant time compare`() {
        val hash = sha256Hex("abc".toByteArray())
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hash)
        assertTrue(constantTimeEqualsHex(hash.uppercase(), hash))
        assertTrue(!constantTimeEqualsHex(hash, "00".repeat(32)))
    }

    @Test
    fun `fingerprint groups show first four groups`() {
        assertEquals("ba78-16bf-8f01-cfea", fingerprintGroups(sha256Hex("abc".toByteArray())))
    }

    private fun fixtureBytes(name: String): ByteArray =
        javaClass.classLoader.getResourceAsStream("fixtures/$name")?.use { it.readBytes() }
            ?: error("missing test fixture fixtures/$name")

    @Test
    fun `fingerprint mismatch refuses and PEM DER hashes the same`() {
        val pem = fixtureBytes("ca.pem")
        val derBytes = fixtureBytes("ca.der")
        val expected = sha256Hex(derBytes)
        val der = verifyRootCa(pem, expected)
        assertArrayEquals(derBytes, der)
        val failed = runCatching { verifyRootCa(pem, "0".repeat(64)) }.exceptionOrNull()
        assertTrue(failed is FingerprintMismatchException)
        val fakeBytes = "not a cert".toByteArray()
        assertTrue(runCatching { verifyRootCa(fakeBytes, sha256Hex(fakeBytes)) }.isFailure)
    }
}
