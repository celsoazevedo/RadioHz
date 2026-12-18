package com.celsoazevedo.radiohz.testing

import android.content.res.AssetManager
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * The local radio-browser's certificate, from the test APK's assets: the build makes it with the
 * JDK's keytool (the emulatorTestCertificate task in app/build.gradle.kts), as the JVM tests'
 * TestTls does when they run. The server uses [serverSockets]; the tests' API client trusts it, and
 * nothing else, with [clientSockets] and [trustManager].
 */
class TestCertificate(assets: AssetManager) {
    val serverSockets: SSLSocketFactory
    val clientSockets: SSLSocketFactory
    val trustManager: X509TrustManager

    init {
        val keys = KeyStore.getInstance("PKCS12")
        assets.open(FILE).use { keys.load(it, PASSWORD) }
        val keyManagers =
            KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(keys, PASSWORD)
            }
        serverSockets =
            SSLContext.getInstance("TLS")
                .apply { init(keyManagers.keyManagers, null, null) }
                .socketFactory

        val trusted = KeyStore.getInstance(KeyStore.getDefaultType())
        trusted.load(null, null)
        trusted.setCertificateEntry("test", keys.getCertificate(ALIAS))
        val trustManagers =
            TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
                init(trusted)
            }
        trustManager = trustManagers.trustManagers.single() as X509TrustManager
        clientSockets =
            SSLContext.getInstance("TLS")
                .apply { init(null, arrayOf(trustManager), null) }
                .socketFactory
    }

    private companion object {
        const val FILE = "test-certificate.p12"
        const val ALIAS = "test"
        val PASSWORD = "password".toCharArray()
    }
}
