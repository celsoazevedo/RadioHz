package com.celsoazevedo.radiohz.data.api

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.TestTime
import com.celsoazevedo.radiohz.data.discoveryDns
import com.celsoazevedo.radiohz.data.inMemoryDatabase
import java.net.InetAddress
import java.net.UnknownHostException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** docs/data.md, servers: finding radio-browser's servers through DNS, and failing over. */
@RunWith(AndroidJUnit4::class)
class ServersTest {
    private val database = inMemoryDatabase()
    private val time = TestTime()

    @After fun close() = database.close()

    @Test
    fun serversAreTheNamesOfTheAddressesOfAllApi() {
        val v4 = address(1)
        val v6 = InetAddress.getByName("2a01:4f8:1c1d:699::1")
        val dns =
            dns(
                mapOf(v4 to "de1.api.radio-browser.info", v6 to "DE2.api.radio-browser.info."),
                lookUp = listOf(v4, v6, v4),
            )

        assertEquals(
            listOf("de1.api.radio-browser.info", "de2.api.radio-browser.info"),
            findServers(dns),
        )
    }

    @Test
    fun namesOutsideTheApiDomainAllApiItselfDuplicatesAndAddressesWithoutANameAreDropped() {
        val names =
            mapOf(
                address(1) to "de1.api.radio-browser.info",
                address(2) to "de1.api.radio-browser.info",
                address(3) to ALL_SERVERS,
                address(4) to "evil.example",
                address(5) to "api.radio-browser.info.evil.example",
                address(6) to "10.0.0.6",
            )

        assertEquals(
            listOf("de1.api.radio-browser.info"),
            findServers(dns(names, names.keys + address(7))),
        )
    }

    /** However many addresses DNS answers, only the first 16 distinct ones are looked up. */
    @Test
    fun atMostSixteenAddressesAreTurnedBackIntoNames() {
        val answer = (1..200).map { address(it) }
        val askedFor = mutableListOf<InetAddress>()
        val dns =
            ServerDns(
                addressesOf = { answer + answer },
                nameOf = {
                    askedFor += it
                    "s${askedFor.size}.api.radio-browser.info"
                },
            )

        val found = findServers(dns)

        assertEquals(answer.take(16), askedFor)
        assertEquals((1..16).map { "s$it.api.radio-browser.info" }, found)
    }

    @Test
    fun withNoNameLeftAllApiItselfIsUsed() {
        assertEquals(listOf(ALL_SERVERS), findServers(dns(emptyMap(), listOf(address(1)))))
    }

    @Test
    fun theListIsStoredAndKeptForADay() = runTest {
        var lookUps = 0
        val dns = discoveryDns(listOf("de1.api.radio-browser.info"))
        val counting =
            ServerDns(
                {
                    lookUps++
                    dns.addressesOf(it)
                },
                dns.nameOf,
            )

        ServerList(database.referenceDao(), counting, { time.now }).namesToTry()
        time.advance(Duration.ofHours(23))
        // A new process: the list in memory is gone, the stored one is used.
        val names = ServerList(database.referenceDao(), counting, { time.now }).namesToTry()

        assertEquals(List(2) { "de1.api.radio-browser.info" }, names)
        assertEquals(1, lookUps)
        assertEquals(listOf("de1.api.radio-browser.info"), database.referenceDao().servers())

        time.advance(Duration.ofHours(1))
        ServerList(database.referenceDao(), counting, { time.now }).namesToTry()
        assertEquals(2, lookUps)
    }

    /** The list held by a process that lives for days is found again after 24 hours, as stored. */
    @Test
    fun theListInMemoryIsFoundAgainAfterADay() = runTest {
        val dns = CountingDns(names("a"))
        val servers = serverList(dns)
        servers.namesToTry()

        time.advance(Duration.ofHours(24).minusMillis(1))
        servers.namesToTry()
        assertEquals(1, dns.lookUps)

        time.advance(Duration.ofMillis(1))
        servers.namesToTry()
        assertEquals(2, dns.lookUps)
    }

    /**
     * Clear cache forgets the list, stored and in memory, within its 24 hours: the next request
     * looks the names up again. A request that had its names goes on with them.
     */
    @Test
    fun aForgottenListIsLookedUpAgainAtTheNextRequest() = runTest {
        val dns = CountingDns(names("a"))
        val servers = serverList(dns)
        val inFlight = servers.namesToTry()

        servers.forget()

        assertEquals(emptyList<String>(), database.referenceDao().servers())
        assertNull(database.referenceDao().refreshTime("servers"))
        servers.failed(inFlight.first())
        assertEquals(1, dns.lookUps)
        assertEquals(List(2) { name("a") }, servers.namesToTry())
        assertEquals(2, dns.lookUps)
        assertEquals(names("a"), database.referenceDao().servers())
    }

    /**
     * A list found with a time ahead of the clock, as before the clock was set back, is not fresh:
     * a gap that is negative is never inside the 24 hours.
     */
    @Test
    fun aListFoundAheadOfTheClockIsFoundAgain() = runTest {
        val dns = CountingDns(names("a"))
        serverList(dns, now = { time.now + Duration.ofDays(365) }).namesToTry()

        serverList(dns).namesToTry()

        assertEquals(2, dns.lookUps)
    }

    /** The fallback used while DNS fails is not kept: the next request looks the names up again. */
    @Test
    fun theFallbackIsReplacedOnceDnsAnswers() = runTest {
        val dns = CountingDns(names("a"))
        dns.failing = true
        val servers = serverList(dns)
        assertEquals(List(2) { ALL_SERVERS }, servers.namesToTry())

        dns.failing = false
        assertEquals(names("a", "a"), servers.namesToTry())
        assertEquals(2, dns.lookUps)
    }

    /**
     * A list in memory found at a time ahead of the clock, as before the clock was set back, is not
     * fresh either: the next request looks the names up again.
     */
    @Test
    fun aListInMemoryFoundAheadOfTheClockIsFoundAgain() = runTest {
        val dns = CountingDns(names("a"))
        val servers = serverList(dns)
        servers.namesToTry()

        time.advance(Duration.ofHours(-1))
        servers.namesToTry()

        assertEquals("Look-ups after the clock went back an hour", 2, dns.lookUps)
    }

    /**
     * With one name, a request whose first try fails and whose second succeeds has not seen every
     * name fail since the last success: the next request keeps the name, with no look-up.
     */
    @Test
    fun aRequestWhoseSecondTrySucceedsKeepsTheOnlyName() = runTest {
        val dns = CountingDns(names("a"))
        val servers = serverList(dns)

        servers.namesToTry()
        servers.failed(name("a"))
        servers.succeeded()

        assertEquals(names("a", "a"), servers.namesToTry())
        assertEquals("Look-ups after a request that succeeded", 1, dns.lookUps)
    }

    /**
     * After every name has failed and DNS then fails, the request uses the fallback; the fallback
     * is not kept, so the next request looks the names up again rather than going back to the
     * stored names that all failed, whether the fallback's request failed or succeeded.
     */
    @Test
    fun afterEveryNameHasFailedAndDnsFailsTheNextRequestLooksAgain() = runTest {
        for (fallbackAnswers in listOf(false, true)) {
            database.referenceDao().deleteServers()
            val dns = CountingDns(names("a"))
            val servers = serverList(dns)
            servers.namesToTry()
            servers.failed(name("a"))
            servers.failed(name("a"))

            dns.failing = true
            assertEquals(List(2) { ALL_SERVERS }, servers.namesToTry())
            if (fallbackAnswers) servers.succeeded() else servers.failed(ALL_SERVERS)

            assertEquals(
                "The stored names, all failed, came back (fallback answered: $fallbackAnswers)",
                List(2) { ALL_SERVERS },
                servers.namesToTry(),
            )
            assertEquals(
                "Look-ups while DNS fails (fallback answered: $fallbackAnswers)",
                3,
                dns.lookUps,
            )
            dns.failing = false
            assertEquals(names("a", "a"), servers.namesToTry())
            assertEquals(
                "Look-ups once DNS answers again (fallback answered: $fallbackAnswers)",
                4,
                dns.lookUps,
            )
        }
    }

    @Test
    fun theNamesAreShuffled() = runTest {
        val names = listOf("a.api.radio-browser.info", "b.api.radio-browser.info")
        val servers =
            ServerList(database.referenceDao(), discoveryDns(names), { time.now }) { it.reversed() }

        assertEquals(names.reversed(), servers.namesToTry())
    }

    /** A request is tried once on the next name, so at most two names per request. */
    @Test
    fun aRequestTriesTheCurrentNameThenTheNext() = runTest {
        val servers = servers("a", "b", "c")

        assertEquals(names("a", "b"), servers.namesToTry())
        servers.failed(name("a"))
        assertEquals(names("b", "c"), servers.namesToTry())
    }

    /** With one name, a request tries it twice (the request waits between the two). */
    @Test
    fun aRequestTriesTheOnlyNameTwice() = runTest {
        assertEquals(names("a", "a"), servers("a").namesToTry())
    }

    @Test
    fun theListIsFoundAgainAtOnceWhenEveryNameHasFailed() = runTest {
        var lookUps = 0
        val dns = discoveryDns(names("a", "b"))
        val servers =
            ServerList(
                database.referenceDao(),
                ServerDns(
                    {
                        lookUps++
                        dns.addressesOf(it)
                    },
                    dns.nameOf,
                ),
                { time.now },
                { it },
            )
        servers.namesToTry()

        servers.failed(name("a"))
        servers.failed(name("b"))
        servers.namesToTry()

        assertEquals(2, lookUps)
    }

    @Test
    fun aSuccessForgetsEarlierFailures() = runTest {
        var lookUps = 0
        val dns = discoveryDns(names("a", "b"))
        val servers =
            ServerList(
                database.referenceDao(),
                ServerDns(
                    {
                        lookUps++
                        dns.addressesOf(it)
                    },
                    dns.nameOf,
                ),
                { time.now },
                { it },
            )
        servers.namesToTry()

        servers.failed(name("a"))
        servers.succeeded()
        servers.failed(name("b"))
        servers.namesToTry()

        assertEquals(1, lookUps)
    }

    @Test
    fun withoutDnsTheFallbackIsUsedAndNothingIsStored() = runTest {
        val offline = ServerDns({ throw UnknownHostException(it) }, { null })

        assertEquals(
            List(2) { ALL_SERVERS },
            ServerList(database.referenceDao(), offline, { time.now }).namesToTry(),
        )
        assertEquals(emptyList<String>(), database.referenceDao().servers())
    }

    /** Discovery that finds [names] and counts its look-ups, or fails while [failing]. */
    private class CountingDns(names: List<String>) {
        private val dns = discoveryDns(names)
        var lookUps = 0
        var failing = false

        val asServerDns =
            ServerDns(
                {
                    lookUps++
                    if (failing) throw UnknownHostException(it)
                    dns.addressesOf(it)
                },
                dns.nameOf,
            )
    }

    private fun serverList(dns: CountingDns, now: () -> Instant = { time.now }) =
        ServerList(database.referenceDao(), dns.asServerDns, now) { it }

    private fun servers(vararg short: String) =
        ServerList(database.referenceDao(), discoveryDns(names(*short)), { time.now }, { it })

    private fun name(short: String) = "$short.api.radio-browser.info"

    private fun names(vararg short: String) = short.map(::name)

    private fun address(n: Int) = InetAddress.getByAddress(byteArrayOf(10, 0, 0, n.toByte()))

    private fun dns(names: Map<InetAddress, String>, lookUp: Collection<InetAddress>) =
        ServerDns(
            addressesOf = { if (it == ALL_SERVERS) lookUp.toList() else error("Looked up $it") },
            nameOf = { names[it] ?: throw UnknownHostException() },
        )
}
