package com.farmos.mobile.data.sync

import java.io.IOException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Fetches only the root CA certificate bytes from a Hub before it is pinned. */
interface RootCaFetcher {
    suspend fun fetch(hubUrl: String): ByteArray
}

/**
 * One-off bootstrap fetch for `GET /ca.crt` before the Hub root is known.
 *
 * This is the ONLY place that accepts an untrusted chain: it exists solely to
 * download the certificate bytes so the QR fingerprint can be checked. It never
 * makes API calls and is never reused after pairing; all real traffic uses
 * [PinnedTrust]. Returns bytes only.
 */
internal object OneOffCaFetch : RootCaFetcher {
    private const val MAX_CA_BYTES = 64 * 1024

    // Accept any server chain just for this bootstrap download of public certificate bytes.
    private val bootstrapTls = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private val client: OkHttpClient by lazy {
        val ssl = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(bootstrapTls), SecureRandom())
        }
        OkHttpClient.Builder()
            .sslSocketFactory(ssl.socketFactory, bootstrapTls)
            .hostnameVerifier { _, _ -> true }
            .build()
    }

    override suspend fun fetch(hubUrl: String): ByteArray = withContext(Dispatchers.IO) {
        val base = hubUrl.trimEnd('/')
        if (!base.startsWith("https://")) throw IOException("Hub URL must use HTTPS")
        val request = Request.Builder().url("$base/ca.crt").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("ca.crt fetch failed (${response.code})")
            val body = response.body?.bytes() ?: throw IOException("empty ca.crt")
            if (body.isEmpty() || body.size > MAX_CA_BYTES) throw IOException("invalid ca.crt size")
            body
        }
    }
}
