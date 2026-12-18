package com.celsoazevedo.radiohz.data

import java.io.File
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.io.path.createTempDirectory

/**
 * A self-signed certificate, made with the JDK's keytool, for local HTTPS servers in tests: valid
 * for `localhost` and for the radio-browser server names the API tests map to loopback. A local
 * server uses [serverSockets]; a client trusts it with [clientSockets] and [trustManager].
 */
class TestTls private constructor(folder: File) {
    val serverSockets: SSLSocketFactory
    val clientSockets: SSLSocketFactory
    val trustManager: X509TrustManager

    init {
        val store = File(folder, "test.p12")
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        val names = (listOf("localhost") + SERVER_NAMES).joinToString(",") { "dns:$it" }
        val process =
            ProcessBuilder(
                    keytool,
                    "-genkeypair",
                    "-alias",
                    "test",
                    "-keyalg",
                    "EC",
                    "-groupname",
                    "secp256r1",
                    "-dname",
                    "CN=localhost",
                    "-ext",
                    "SAN=$names",
                    "-validity",
                    "2",
                    "-storetype",
                    "PKCS12",
                    "-keystore",
                    store.path,
                    "-storepass",
                    PASSWORD,
                    "-keypass",
                    PASSWORD,
                )
                .redirectErrorStream(true)
                .start()
        val output = process.inputStream.readBytes().decodeToString()
        check(process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0) { output }

        val keys = KeyStore.getInstance("PKCS12")
        store.inputStream().use { keys.load(it, PASSWORD.toCharArray()) }
        store.delete()
        val keyManagers =
            KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(keys, PASSWORD.toCharArray())
            }
        serverSockets =
            SSLContext.getInstance("TLS")
                .apply { init(keyManagers.keyManagers, null, null) }
                .socketFactory

        val trusted = KeyStore.getInstance(KeyStore.getDefaultType())
        trusted.load(null, null)
        trusted.setCertificateEntry("test", keys.getCertificate("test") as X509Certificate)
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

    companion object {
        private const val PASSWORD = "password"

        /** Server names the API tests use, all mapped to loopback. */
        val SERVER_NAMES =
            listOf(
                "de1.api.radio-browser.info",
                "de2.api.radio-browser.info",
                "fi1.api.radio-browser.info",
                "all.api.radio-browser.info",
            )

        /** One certificate for the whole test run; its key store is deleted once read. */
        val shared: TestTls by lazy {
            val folder = createTempDirectory("tls").toFile()
            try {
                TestTls(folder)
            } finally {
                folder.deleteRecursively()
            }
        }
    }
}
