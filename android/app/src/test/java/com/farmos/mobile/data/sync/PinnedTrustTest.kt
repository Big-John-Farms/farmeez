package com.farmos.mobile.data.sync

import java.io.IOException
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinnedTrustTest {
    private fun rootCa() = HeldCertificate.Builder()
        .certificateAuthority(0)
        .commonName("Farmeez Test Root")
        .build()

    private fun leafFor(root: HeldCertificate, host: String): HeldCertificate =
        HeldCertificate.Builder()
            .commonName(host)
            .addSubjectAlternativeName(host)
            // A13/R6: MockWebServer may hand out 127.0.0.1 on some hosts (Windows).
            .apply { if (host == "localhost") addSubjectAlternativeName("127.0.0.1") }
            .signedBy(root)
            .build()

    private fun startServer(root: HeldCertificate, leaf: HeldCertificate, body: ByteArray): MockWebServer {
        val serverCerts = HandshakeCertificates.Builder()
            .heldCertificate(leaf, root.certificate)
            .build()
        val server = MockWebServer()
        server.useHttps(serverCerts.sslSocketFactory(), false)
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(body)))
        server.start()
        return server
    }

    @Test
    fun `pinned client trusts only the stored root DER and reads ca bytes`() {
        val root = rootCa()
        val leaf = leafFor(root, "localhost")
        val der = root.certificate.encoded
        val server = startServer(root, leaf, der)
        try {
            val client = PinnedTrust.okHttpClient(der)
            val response = client.newCall(Request.Builder().url(server.url("/ca.crt")).build()).execute()
            response.use {
                assertTrue(it.isSuccessful)
                assertArrayEquals(der, it.body!!.bytes())
                assertEquals("GET", server.takeRequest().method)
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `pinned client rejects a different root`() {
        val root = rootCa()
        val otherRoot = rootCa()
        val leaf = leafFor(root, "localhost")
        val server = startServer(root, leaf, root.certificate.encoded)
        try {
            val client = PinnedTrust.okHttpClient(otherRoot.certificate.encoded)
            val failed = runCatching {
                client.newCall(Request.Builder().url(server.url("/ca.crt")).build()).execute().close()
            }
            assertTrue(failed.exceptionOrNull() is IOException)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `pinned client keeps normal hostname verification`() {
        val root = rootCa()
        val leaf = leafFor(root, "other.example")
        val der = root.certificate.encoded
        val server = startServer(root, leaf, der)
        try {
            val client = PinnedTrust.okHttpClient(der)
            val failed = runCatching {
                client.newCall(Request.Builder().url(server.url("/ca.crt")).build()).execute().close()
            }
            assertTrue(failed.isFailure)
        } finally {
            server.shutdown()
        }
    }
}
