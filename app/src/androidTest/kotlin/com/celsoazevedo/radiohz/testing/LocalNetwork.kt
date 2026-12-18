package com.celsoazevedo.radiohz.testing

import android.content.res.AssetManager
import com.celsoazevedo.radiohz.data.HttpClientFactory
import com.celsoazevedo.radiohz.data.api.ALL_SERVERS
import com.celsoazevedo.radiohz.data.api.ServerDns
import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.Dns
import okhttp3.OkHttpClient

/**
 * Everything the app reaches in emulator tests, all on 127.0.0.1: [radioBrowser], an HTTPS server
 * that the app finds and names as radio-browser, and [streams], a plain HTTP server for station
 * streams and logos. No name is looked up in the real DNS and no address but loopback can be
 * reached, so a test cannot touch the network by accident.
 */
class LocalNetwork(private val assets: AssetManager) {
    private val certificate = TestCertificate(assets)

    val radioBrowser = LocalServer(https = certificate.serverSockets)
    val streams = LocalServer()

    /**
     * Whether radio-browser can be reached. When false its names have no address, as when it is
     * down or blocked: server discovery fails, and so does every request.
     */
    @Volatile var radioBrowserReachable = true

    /**
     * The app's clients with the app's rules, except that they reach only loopback and know only
     * [SERVER_NAME] and `localhost`, as the JVM tests' testHttpClientFactory.
     */
    val httpClients =
        HttpClientFactory(
            { "RadioHz/test" },
            Dns { name ->
                val known = name == "localhost" || (name == SERVER_NAME && radioBrowserReachable)
                if (known) listOf(LocalServer.LOOPBACK)
                else throw UnknownHostException("$name is not a test name")
            },
            InetAddress::isLoopbackAddress,
        )

    /** The app's API client from [factory], trusting the local radio-browser's certificate. */
    fun apiClient(factory: HttpClientFactory): OkHttpClient =
        factory
            .apiClient()
            .newBuilder()
            .sslSocketFactory(certificate.clientSockets, certificate.trustManager)
            .build()

    /**
     * Server discovery's DNS: all.api.radio-browser.info has one made-up address, which turns back
     * into [SERVER_NAME], as the JVM tests' discoveryDns.
     */
    internal val serverDns =
        ServerDns(
            addressesOf = {
                if (it == ALL_SERVERS && radioBrowserReachable) listOf(DISCOVERED)
                else throw UnknownHostException(it)
            },
            nameOf = { if (it == DISCOVERED) SERVER_NAME else null },
        )

    /** A saved radio-browser response, from app/src/test/resources/radio-browser. */
    fun savedResponse(name: String): String =
        assets.open(name).use { it.readBytes().decodeToString() }

    companion object {
        /** The name the app knows the local radio-browser by; its certificate is valid for it. */
        const val SERVER_NAME = "de1.api.radio-browser.info"

        private val DISCOVERED = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 1))
    }
}
