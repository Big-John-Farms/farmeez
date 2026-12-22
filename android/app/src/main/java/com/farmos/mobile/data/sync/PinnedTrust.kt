package com.farmos.mobile.data.sync

import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.OkHttpClient

/**
 * Hub TLS trust: an X509TrustManager whose only anchor is the root CA DER stored at
 * pairing time. Hostname verification stays OkHttp's normal verifier (plan 5.3 step 4).
 */
object PinnedTrust {
    fun rootCertificate(caDer: ByteArray): X509Certificate =
        CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(caDer)) as X509Certificate

    fun trustManagerFor(caDer: ByteArray): X509TrustManager {
        val cert = rootCertificate(caDer)
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("farmeez-hub", cert)
        }
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore)
        }
        return factory.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            ?: error("No X509TrustManager available")
    }

    fun sslContext(caDer: ByteArray): SSLContext {
        val trustManager = trustManagerFor(caDer)
        return SSLContext.getInstance("TLS").apply {
            init(null as Array<KeyManager>?, arrayOf<TrustManager>(trustManager), SecureRandom())
        }
    }

    fun okHttpClient(caDer: ByteArray): OkHttpClient {
        val trustManager = trustManagerFor(caDer)
        return OkHttpClient.Builder()
            .sslSocketFactory(sslContext(caDer).socketFactory, trustManager)
            .build()
    }
}
