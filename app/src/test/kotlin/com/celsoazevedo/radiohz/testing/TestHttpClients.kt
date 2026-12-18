package com.celsoazevedo.radiohz.testing

import com.celsoazevedo.radiohz.data.HttpClientFactory
import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.Dns

/** The User-Agent that clients from [testHttpClientFactory] send. */
const val TEST_USER_AGENT = "RadioHz/test"

/**
 * The HTTP client factory for tests: the app's clients, with the same rules, except that they reach
 * only loopback addresses (a local MockWebServer) and look names up only in [names], never in DNS.
 * So a test cannot touch the network by accident. MockWebServer's addresses use the name
 * `localhost`, which is in the default [names].
 */
fun testHttpClientFactory(
    names: Map<String, List<InetAddress>> = mapOf("localhost" to listOf(localhost)),
): HttpClientFactory =
    HttpClientFactory({ TEST_USER_AGENT }, MapDns(names), InetAddress::isLoopbackAddress)

/** The address MockWebServer listens on by default (MockWebServer.start). */
val localhost: InetAddress = InetAddress.getByName("localhost")

/** A [Dns] that knows only the names it is given. */
class MapDns(private val names: Map<String, List<InetAddress>>) : Dns {
    override fun lookup(hostname: String): List<InetAddress> =
        names[hostname] ?: throw UnknownHostException("$hostname is not a test name")
}
