package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.validation.isGloballyRoutable
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import com.celsoazevedo.radiohz.testing.MapDns
import com.celsoazevedo.radiohz.testing.TEST_USER_AGENT
import com.celsoazevedo.radiohz.testing.localhost
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.io.Closeable
import java.net.BindException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.internal.canParseAsIpAddress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The client factory's rules (docs/quality.md, network). Every test uses local servers only.
 *
 * Tests that must show a refused address is never contacted run a second server on that address.
 * They use the two loopback addresses: the "allowed" server listens on ::1, the "blocked" one on
 * 127.0.0.1, and the rule under test allows only IPv6 loopback. The address rule itself is tested
 * address by address in RoutableAddressesTest.
 */
class HttpClientFactoryTest {
    private val servers = mutableListOf<MockWebServer>()
    private val listeners = mutableListOf<Listener>()

    @After
    fun stopServers() {
        servers.forEach { it.close() }
        listeners.forEach { it.close() }
    }

    // User-Agent.

    @Test
    fun everyClientSendsTheUserAgentOnEveryRequestIncludingRedirects() {
        val server = server()
        val factory = testHttpClientFactory()
        for (client in listOf(factory.logoClient(), factory.streamClient())) {
            server.enqueue(redirectTo("/next"))
            server.enqueue(ok())
            val request =
                Request.Builder().url(server.url("/first")).header("User-Agent", "Other").build()

            client.newCall(request).execute().use { assertEquals(200, it.code) }

            assertEquals(TEST_USER_AGENT, server.takeRequest().headers["User-Agent"])
            assertEquals(TEST_USER_AGENT, server.takeRequest().headers["User-Agent"])
        }
        val https = httpsServer()
        https.enqueue(ok())
        call(trusting(factory.apiClient()), https.url("/json/stats")).close()
        assertEquals(TEST_USER_AGENT, https.takeRequest().headers["User-Agent"])
    }

    // Cookies.

    /**
     * No client keeps cookies, so OkHttp never reads the Public Suffix List it ships, which it
     * reads only to check a cookie's domain (docs/release.md, what a release carries).
     */
    @Test
    fun noClientKeepsCookies() {
        val factory = testHttpClientFactory()

        for (client in listOf(factory.apiClient(), factory.logoClient(), factory.streamClient())) {
            assertSame(CookieJar.NO_COOKIES, client.cookieJar)
        }
    }

    // Redirects.

    @Test
    fun redirectsWithinTheRulesAreFollowed() {
        val first = server()
        val second = server()
        first.enqueue(redirectTo(second.url("/elsewhere").toString()))
        second.enqueue(ok())

        call(testHttpClientFactory().streamClient(), first.url("/")).use {
            assertEquals(200, it.code)
            assertEquals("/elsewhere", it.request.url.encodedPath)
        }
    }

    @Test
    fun redirectsToOtherSchemesAreNotFollowed() {
        val server = server()
        for (location in listOf("file:///etc/hosts", "ftp://localhost/x", "content://media/1")) {
            server.enqueue(redirectTo(location))

            call(testHttpClientFactory().streamClient(), server.url("/")).use {
                assertEquals(302, it.code)
            }
        }
        assertEquals(3, server.requestCount)
    }

    @Test
    fun streamAndLogoClientsFollowHttpsToHttpRedirects() {
        val https = httpsServer()
        val http = server()
        val factory = testHttpClientFactory()
        for (client in listOf(factory.streamClient(), factory.logoClient())) {
            https.enqueue(redirectTo(http.url("/plain").toString()))
            http.enqueue(ok())

            call(trusting(client), https.url("/")).use { assertEquals(200, it.code) }
        }
        assertEquals(2, http.requestCount)
    }

    @Test
    fun apiClientRefusesARedirectFromHttpsToHttp() {
        val https = httpsServer()
        val http = server()
        https.enqueue(redirectTo(http.url("/json/stations").toString()))

        assertRefused { call(trusting(testHttpClientFactory().apiClient()), https.url("/")) }
        assertEquals(0, http.requestCount)
    }

    @Test
    fun apiClientFollowsARedirectFromHttpsToHttps() {
        val https = httpsServer()
        https.enqueue(redirectTo("/json/stats"))
        https.enqueue(ok())

        call(trusting(testHttpClientFactory().apiClient()), https.url("/")).use {
            assertEquals(200, it.code)
        }
    }

    @Test
    fun apiClientRefusesHttp() {
        val http = server()

        assertRefused { call(testHttpClientFactory().apiClient(), http.url("/json/stats")) }
        assertEquals(0, http.requestCount)
    }

    @Test
    fun aRedirectToABlockedAddressIsNotFollowed() {
        val (allowed, blocked) = loopbackPair()
        allowed.enqueue(redirectTo("http://127.0.0.1:${blocked.port}/admin"))

        assertRefused { call(v6Factory().streamClient(), allowed.urlAt("::1")) }
        assertEquals(0, blocked.connections())
    }

    @Test
    fun aRedirectToANameThatResolvesToABlockedAddressIsNotFollowed() {
        val (allowed, blocked) = loopbackPair()
        allowed.enqueue(redirectTo("http://router.test:${blocked.port}/admin"))

        assertRefused { call(v6Factory().logoClient(), allowed.urlAt("::1")) }
        assertEquals(0, blocked.connections())
    }

    /**
     * The two servers on one port move to another when that port is taken on the second address, as
     * another build's test on this machine can take it.
     */
    @Test
    fun theServersOnOnePortMoveWhenItIsTakenOnTheSecondAddress() {
        assumeIpv6Loopback()
        ServerSocket(0, 1, V4_LOOPBACK).use { taken ->
            val (allowed, blocked) =
                samePort(InetAddress.getByName("::1"), V4_LOOPBACK, port = taken.localPort)

            assertEquals(allowed.port, blocked.port)
            assertTrue(allowed.port != taken.localPort)
        }
    }

    // Names and numbers.

    @Test
    fun aNumericHostIsRefusedBeforeConnecting() {
        val (_, blocked) = loopbackPair()
        val url = "http://127.0.0.1:${blocked.port}/".toHttpUrl()

        for (client in v6Factory().let { listOf(it.logoClient(), it.streamClient()) }) {
            assertRefused { call(client, url) }
        }
        assertEquals(0, blocked.connections())
    }

    @Test
    fun aNameIsRefusedWhenEveryAddressIsBlocked() {
        val (_, blocked) = loopbackPair()

        assertRefused {
            call(v6Factory().streamClient(), "http://router.test:${blocked.port}/".toHttpUrl())
        }
        assertEquals(0, blocked.connections())
    }

    @Test
    fun aNameWithPublicAndPrivateAddressesReachesOnlyThePublicOnes() {
        // Here the roles are swapped: the allowed server is on 127.0.0.1 and the blocked listener
        // on ::1, because OkHttp tries IPv6 addresses first, so a blocked address left in the
        // answer would be tried first.
        val v6 = InetAddress.getByName("::1")
        assumeIpv6Loopback()
        val (allowed, blocked) = samePort(V4_LOOPBACK, v6)
        allowed.enqueue(ok())
        val names = mapOf("mixed.test" to listOf(v6, V4_LOOPBACK))
        val factory = HttpClientFactory({ TEST_USER_AGENT }, MapDns(names)) { it == V4_LOOPBACK }

        call(factory.streamClient(), "http://mixed.test:${allowed.port}/".toHttpUrl()).use {
            assertEquals(200, it.code)
        }
        assertEquals(1, allowed.requestCount)
        assertEquals(0, blocked.connections())
    }

    @Test
    fun aNameIsCheckedAgainWhenItsAnswerChanges() {
        val (allowed, blocked) = loopbackPair()
        allowed.enqueue(ok())
        val answers = ArrayDeque(listOf(listOf(InetAddress.getByName("::1")), listOf(V4_LOOPBACK)))
        val factory =
            HttpClientFactory({ TEST_USER_AGENT }, { answers.removeFirst() }, ::isV6Loopback)
        val client = factory.streamClient()
        val url = "http://rebind.test:${allowed.port}/".toHttpUrl()

        call(client, url).close()
        client.connectionPool.evictAll()

        assertRefused { call(client, url) }
        assertEquals(1, allowed.requestCount)
        assertEquals(0, blocked.connections())
    }

    // Attempts to get round the rule from code that holds a client.

    /** The connection is made, since the replaced DNS is not checked, but nothing is sent. */
    @Test
    fun aReplacedDnsStillCannotReachABlockedAddress() {
        val (_, blocked) = loopbackPair()
        val client = v6Factory().streamClient().newBuilder().dns { listOf(V4_LOOPBACK) }.build()

        assertRefused { call(client, "http://station.test:${blocked.port}/".toHttpUrl()) }
        assertEquals(1, blocked.connections())
        assertEquals(0, blocked.bytesReceived())
    }

    /** The connection is made, since the new address is not checked first, but nothing is sent. */
    @Test
    fun anAddedInterceptorThatRewritesTheAddressCannotReachABlockedAddress() {
        val (allowed, blocked) = loopbackPair()
        val client =
            v6Factory()
                .logoClient()
                .newBuilder()
                .addInterceptor { chain ->
                    val url =
                        chain
                            .request()
                            .url
                            .newBuilder()
                            .host("127.0.0.1")
                            .port(blocked.port)
                            .build()
                    chain.proceed(chain.request().newBuilder().url(url).build())
                }
                .build()

        assertRefused { call(client, allowed.urlAt("::1")) }
        assertEquals(1, blocked.connections())
        assertEquals(0, blocked.bytesReceived())
    }

    /**
     * Through a proxy, numeric hosts are still refused before anything reaches the proxy. Names
     * pass to the proxy unchecked: the proxy resolves them, the accepted limit.
     */
    @Test
    fun throughAProxyNumericHostsAreRefusedAndNamesPass() {
        val factory = testHttpClientFactory()
        val listener = listener(V4_LOOPBACK)
        val viaListener = factory.streamClient().newBuilder().proxy(listener.proxyAddress).build()

        for (host in listOf("10.0.0.1", "192.168.1.1", "[fd00::1]", "2130706433")) {
            assertRefused { call(viaListener, "http://$host/".toHttpUrl()) }
        }
        assertEquals(0, listener.connections())

        val proxy = server()
        proxy.enqueue(ok())
        val viaProxy = factory.streamClient().newBuilder().proxy(proxy.proxyAddress).build()
        call(viaProxy, "http://station.test/stream".toHttpUrl()).close()
        assertEquals("http://station.test/stream", proxy.takeRequest().target)
    }

    /** Through a proxy, an address changed after the first check is caught before it is sent. */
    @Test
    fun throughAProxyARewrittenNumericHostIsRefusedBeforeSending() {
        val listener = listener(V4_LOOPBACK)
        val client =
            testHttpClientFactory()
                .streamClient()
                .newBuilder()
                .proxy(listener.proxyAddress)
                .addInterceptor { chain ->
                    val url = chain.request().url.newBuilder().host("10.0.0.1").build()
                    chain.proceed(chain.request().newBuilder().url(url).build())
                }
                .build()

        assertRefused { call(client, "http://station.test/".toHttpUrl()) }
        assertEquals(0, listener.bytesReceived())
    }

    @Test
    fun credentialsAndOddPortsDoNotHideTheHost() {
        val factory = productionRuleFactory()
        for (address in
            listOf(
                "http://8.8.8.8@127.0.0.1/",
                "http://user:pass@10.0.0.1:8080/",
                "http://127.0.0.1#@8.8.8.8/",
                "http://192.168.1.1:65535/",
                "http://[::1]:1/",
            )) {
            assertRefused { call(factory.streamClient(), address.toHttpUrl()) }
        }
    }

    /**
     * Hosts spelled to slip past a check. Each is refused before any connection: numbers by the
     * numeric check, names by the DNS check on what a resolver would answer for them.
     */
    @Test
    fun trickySpellingsOfBlockedAddressesAreRefused() {
        val factory = productionRuleFactory()
        for (address in
            listOf(
                "http://127.0.0.1/",
                "http://2130706433/",
                "http://0177.0.0.1/",
                "http://0x7f.0.0.1/",
                "http://0x7f000001/",
                "http://127.1/",
                "http://127.0.0.1./",
                "http://0.0.0.0/",
                "http://[::1]/",
                "http://[::]/",
                "http://[::FFFF:7F00:1]/",
                "http://[0:0:0:0:0:ffff:192.168.1.1]/",
                "http://[64:ff9b::a00:1]/",
                "http://[2002:c0a8:101::1]/",
                "http://[FE80::1]/",
                "http://[fd00::1]/",
                "http://１２７.０.０.１/",
                "http://127。0。0。1/",
                "http://LOCALHOST/",
                "http://localhost./",
                "http://ｌｏｃａｌｈｏｓｔ/",
            )) {
            assertRefused { call(factory.streamClient(), address.toHttpUrl()) }
        }
    }

    /**
     * docs/quality.md, addresses: every refused range, in the notations an address can be written
     * in, is refused before any connection, by every client.
     */
    @Test
    fun everyNotationOfARefusedAddressIsRefusedByEveryClient() {
        val factory = productionRuleFactory()
        val clients = listOf(factory.streamClient(), factory.logoClient(), factory.apiClient())
        for (host in
            listOf(
                "0.0.0.0",
                "10.1.2.3",
                "100.64.0.1",
                "100.127.255.254",
                "127.255.255.255",
                "169.254.169.254",
                "172.16.0.1",
                "172.31.255.255",
                "192.168.0.1",
                "224.0.0.1",
                "239.255.255.250",
                "240.0.0.1",
                "255.255.255.255",
                "127.000.000.001",
                "[0:0:0:0:0:0:0:1]",
                "[0000:0000:0000:0000:0000:0000:0000:0001]",
                "[::127.0.0.1]",
                "[::ffff:127.0.0.1]",
                "[::ffff:a9fe:a9fe]",
                "[::ffff:0:7f00:1]",
                "[64:ff9b::127.0.0.1]",
                "[64:ff9b:1::808:808]",
                "[2002:a00:1::]",
                "[2002:7f00:1:ffff:ffff:ffff:ffff:ffff]",
                "[fe80::1]",
                "[febf:ffff::1]",
                "[fc00::1]",
                "[ff02::1]",
                "[100::1]",
                "[4000::1]",
            )) {
            for (client in clients) {
                assertRefused { call(client, "https://$host/".toHttpUrl()) }
            }
        }
    }

    /** A host OkHttp cannot read as a host never becomes an address the app requests. */
    @Test
    fun hostsThatAreNotHostsGiveNoAddress() {
        for (address in
            listOf(
                "http://[fe80::1%25eth0]/",
                "http://[::1%251]/",
                "http://[::ffff:127.0.0.256]/",
                "http://[1:2:3:4:5:6:7:8:9]/",
                "http://${"a".repeat(64)}.example/",
                "http://${"a.".repeat(127)}example/",
                "http://exa mple.com/",
                "http://exa\u0000mple.com/",
                "http://example.com\u202E/",
                "http://:80/",
            )) {
            assertNull(address, webAddressOrNull(address))
        }
    }

    /** OkHttp decides which hosts skip DNS; the numeric check must agree with it. */
    @Test
    fun theNumericCheckSeesEveryHostThatOkHttpTreatsAsNumeric() {
        for (host in
            listOf(
                "127.0.0.1",
                "2130706433",
                "127.1",
                "1.2.3.4.5",
                "0177.0.0.1",
                "::1",
                "2001:db8::1",
                "0x7f.0.0.1",
                "example.com",
                "xn--n3h.net",
                "1e100.net",
            )) {
            val okHttpSkipsDns = host.canParseAsIpAddress()
            val checked =
                try {
                    numericHost(host) != null
                } catch (_: AddressRefusedException) {
                    true
                }
            assertEquals(host, okHttpSkipsDns, checked)
        }
    }

    @Test
    fun numericHostsInStandardFormAreRead() {
        assertEquals(InetAddress.getByName("93.184.215.14"), numericHost("93.184.215.14"))
        assertEquals(InetAddress.getByName("2001:db8::1"), numericHost("2001:db8::1"))
        assertNull(numericHost("station.example"))
    }

    // Time-outs and sharing.

    @Test
    fun clientsHaveTheirTimeOuts() {
        val factory = testHttpClientFactory()
        with(factory.apiClient()) {
            assertEquals(10_000, connectTimeoutMillis)
            assertEquals(15_000, readTimeoutMillis)
            assertEquals(30_000, callTimeoutMillis)
            assertFalse(followSslRedirects)
        }
        assertEquals(15_000, factory.logoClient().callTimeoutMillis)
        with(factory.streamClient()) {
            assertEquals(10_000, connectTimeoutMillis)
            assertEquals(5_000, readTimeoutMillis)
            assertEquals(0, callTimeoutMillis)
        }
    }

    @Test
    fun clientsAreBuiltOnceAndShareOneConnectionPool() {
        val factory = testHttpClientFactory()
        assertTrue(factory.streamClient() === factory.streamClient())
        assertTrue(factory.logoClient().connectionPool === factory.streamClient().connectionPool)
        assertTrue(factory.apiClient().connectionPool === factory.streamClient().connectionPool)
    }

    // Helpers.

    private fun server(address: InetAddress = localhost, port: Int = 0): MockWebServer =
        MockWebServer().also {
            servers += it
            it.start(address, port)
        }

    /**
     * The address of [path] on this server, with [host] written as given, so no name is looked up.
     */
    private fun MockWebServer.urlAt(host: String, path: String = "/"): HttpUrl =
        HttpUrl.Builder().scheme("http").host(host).port(port).encodedPath(path).build()

    private fun httpsServer(): MockWebServer =
        MockWebServer().also {
            servers += it
            it.useHttps(tls.serverSockets)
            it.start()
        }

    /**
     * An allowed server on ::1 and, on the same port, a blocked listener on 127.0.0.1 that counts
     * what reaches it. Skips the test where IPv6 loopback is not available.
     */
    private fun loopbackPair(): Pair<MockWebServer, Listener> {
        assumeIpv6Loopback()
        return samePort(InetAddress.getByName("::1"), V4_LOOPBACK)
    }

    /**
     * A server on [first] and a counting listener on [second], on one port: [port], or a free one
     * when it is 0. A port free on [first] may be taken on [second], by another process on this
     * machine: then both move to a new port, up to [PORT_TRIES] times.
     */
    private fun samePort(
        first: InetAddress,
        second: InetAddress,
        port: Int = 0,
    ): Pair<MockWebServer, Listener> {
        repeat(PORT_TRIES) { attempt ->
            val server = server(first, if (attempt == 0) port else 0)
            try {
                return server to listener(second, server.port)
            } catch (_: BindException) {
                servers -= server
                server.close()
            }
        }
        error("No port was free on both $first and $second")
    }

    private fun assumeIpv6Loopback() {
        val available = runCatching { ServerSocket(0, 1, InetAddress.getByName("::1")).close() }
        assumeTrue("IPv6 loopback is not available", available.isSuccess)
    }

    private fun listener(address: InetAddress, port: Int = 0) =
        Listener(address, port).also { listeners += it }

    /** A plain socket listener that counts the connections and bytes that reach it. */
    private class Listener(private val address: InetAddress, requestedPort: Int) : Closeable {
        private val socket = ServerSocket(requestedPort, 50, address)
        private val remotePorts = ConcurrentLinkedQueue<Int>()
        private val bytes = AtomicLong()

        val port: Int = socket.localPort
        val proxyAddress = Proxy(Proxy.Type.HTTP, InetSocketAddress(address, port))

        init {
            thread(isDaemon = true) {
                while (true) {
                    val accepted = runCatching { socket.accept() }.getOrNull() ?: break
                    remotePorts += accepted.port
                    thread(isDaemon = true) { accepted.use { count(it) } }
                }
            }
        }

        private fun count(connection: Socket) {
            val buffer = ByteArray(1024)
            while (true) {
                val read = runCatching { connection.getInputStream().read(buffer) }.getOrDefault(-1)
                if (read < 0) return
                bytes.addAndGet(read.toLong())
            }
        }

        /**
         * The connections accepted so far. A last connection of its own, accepted after every
         * earlier one, makes sure none is still waiting to be counted.
         */
        fun connections(): Int {
            val marker = Socket(address, port).use { it.localPort }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (marker !in remotePorts) {
                check(System.nanoTime() < deadline) { "The listener stopped accepting" }
                Thread.sleep(5)
            }
            return remotePorts.size - 1
        }

        fun bytesReceived(): Long = bytes.get()

        override fun close() = socket.close()
    }

    /** A factory whose rule allows only ::1, with the names the tests use. */
    private fun v6Factory(): HttpClientFactory {
        val v6 = InetAddress.getByName("::1")
        val names =
            mapOf(
                "localhost" to listOf(v6),
                "router.test" to listOf(V4_LOOPBACK),
            )
        return HttpClientFactory({ TEST_USER_AGENT }, MapDns(names), ::isV6Loopback)
    }

    /** For an address that a device to cast to would ask for by itself. */
    @Test
    fun theRuleIsAskedWithoutContactingAnyone() = runBlocking {
        val names =
            mapOf(
                "radio.example" to listOf(InetAddress.getByName("8.8.8.8")),
                "router.example" to listOf(InetAddress.getByName("192.168.1.1")),
            )
        val client =
            HttpClientFactory({ TEST_USER_AGENT }, MapDns(names), ::isGloballyRoutable)
                .streamClient()
        suspend fun refused(url: String) = client.refuses(url.toHttpUrl())
        for (url in
            listOf(
                "http://192.168.1.1/reboot",
                "http://127.0.0.1/",
                "http://[fd00::1]/",
                "http://3232235777/",
                "https://router.example/",
            )) assertTrue(url, refused(url))
        for (url in
            listOf("http://8.8.8.8/", "https://radio.example/live", "http://unknown.example/")) {
            assertFalse(url, refused(url))
        }
    }

    /**
     * The app's own address rule, with a resolver that answers as a system resolver would for these
     * names (inet_aton reads `0x7f.0.0.1` as 127.0.0.1). Used only with addresses it refuses.
     */
    private fun productionRuleFactory(): HttpClientFactory {
        val names =
            listOf("localhost", "localhost.", "0x7f.0.0.1", "0x7f000001").associateWith {
                listOf(V4_LOOPBACK)
            }
        return HttpClientFactory({ TEST_USER_AGENT }, MapDns(names), ::isGloballyRoutable)
    }

    /** [client], trusting the test certificate. */
    private fun trusting(client: OkHttpClient): OkHttpClient =
        client.newBuilder().sslSocketFactory(tls.clientSockets, tls.trustManager).build()

    private fun call(client: OkHttpClient, url: HttpUrl): Response =
        client.newCall(Request(url)).execute()

    private fun assertRefused(block: () -> Response) {
        assertThrows(AddressRefusedException::class.java) { block().close() }
    }

    private fun ok() = MockResponse.Builder().body("ok").build()

    private fun redirectTo(location: String) =
        MockResponse.Builder().code(302).addHeader("Location", location).build()

    companion object {
        private val V4_LOOPBACK: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

        /** How many ports [samePort] tries before it gives up. */
        private const val PORT_TRIES = 10

        private val tls = TestTls.shared

        private fun isV6Loopback(address: InetAddress) =
            address is Inet6Address && address.isLoopbackAddress
    }
}
