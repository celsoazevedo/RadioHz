package com.celsoazevedo.radiohz.data.api

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.ApiTestServer
import com.celsoazevedo.radiohz.data.TestTime
import com.celsoazevedo.radiohz.data.TestTls
import com.celsoazevedo.radiohz.data.discoveryDns
import com.celsoazevedo.radiohz.data.inMemoryDatabase
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.savedResponse
import com.celsoazevedo.radiohz.data.stationsJson
import com.celsoazevedo.radiohz.data.testStationId
import com.celsoazevedo.radiohz.data.validation.TooLargeException
import com.celsoazevedo.radiohz.testing.DebugLogLines
import com.celsoazevedo.radiohz.testing.TEST_USER_AGENT
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.Call
import okhttp3.EventListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The radio-browser client against a local HTTPS server (docs/data.md, radio-browser.info): the
 * exact requests, failover, the checks on every response, the size cap and two requests at a time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class RadioBrowserApiTest {
    @get:Rule val log = DebugLogLines()

    private val database = inMemoryDatabase()
    private val time = TestTime()
    private val server = ApiTestServer()
    private var online = true
    private val api = server.api(database, time, online = { online })

    @After
    fun close() {
        server.close()
        database.close()
    }

    @Test
    fun aListPageIsOneGetOfTheStationSearchWithItsQueryInTheFixedOrder() = runTest {
        server.enqueueSaved("stations-country-gb-popular-p2.json")

        val page = api.listPage(ListKey.PopularInCountry(Country("GB")), offset = 50)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals(
            "/json/stations/search?countrycode=GB&hidebroken=true&order=clickcount&reverse=true" +
                "&offset=50&limit=50",
            request.target,
        )
        assertEquals(50, page.stations.size)
        assertTrue(page.hasMore)
    }

    @Test
    fun everyRequestIsHttpsToAServerNameWithTheUserAgent() = runTest {
        server.enqueueSaved("stations-tag-jazz.json")

        api.listPage(ListKey.Genre("jazz"), offset = 0)

        val request = server.takeRequest()
        assertEquals("https", request.url.scheme)
        assertEquals("de1.api.radio-browser.info", request.url.host)
        assertEquals(TEST_USER_AGENT, request.headers["User-Agent"])
    }

    @Test
    fun searchValuesArePercentEncodedAsUtf8() = runTest {
        server.enqueue("[]")
        server.enqueue("[]")
        val search =
            ListKey.Search(text = "são paulo & co", language = Language("pt", "portuguese"))

        api.listPage(search, offset = 0)
        api.listPage(search, offset = 0, asTyped = true)

        assertEquals(
            "/json/stations/search?name=s%C3%A3o%25paulo%25%26%25co&language=portuguese" +
                "&languageExact=true&hidebroken=true&order=clickcount&reverse=true&offset=0&limit=50",
            server.takeRequest().target,
        )
        assertEquals(
            "/json/stations/search?name=s%C3%A3o%20paulo%20%26%20co&language=portuguese" +
                "&languageExact=true&hidebroken=true&order=clickcount&reverse=true&offset=0&limit=50",
            server.takeRequest().target,
        )
    }

    @Test
    fun aShortPageMeansTheServerHasNoMore() = runTest {
        server.enqueue(stationsJson(1..49))

        assertFalse(api.listPage(ListKey.PopularWorldwide, 0).hasMore)
    }

    /** The server's row count, not the rows kept, decides the next offset. */
    @Test
    fun refusedRowsStillCountTowardsAFullPage() = runTest {
        val rows = (1..50).joinToString(",", "[", "]") { """{"stationuuid":"bad-$it"}""" }
        server.enqueue(rows)

        val page = api.listPage(ListKey.PopularWorldwide, 0)

        assertEquals(0, page.stations.size)
        assertTrue(page.hasMore)
    }

    @Test
    fun theFavouritesReCheckIsOneFormPostOfTheIds() = runTest {
        server.enqueueSaved("stations-byuuid-batch.json")
        val ids =
            savedResponse("stations-byuuid-batch.json").let { json ->
                Regex(""""stationuuid":"([^"]+)"""")
                    .findAll(json)
                    .map { it.groupValues[1] }
                    .toList()
            } + "00000000-0000-0000-0000-000000000000"

        val stations = api.stationsById(ids)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/json/stations/byuuid", request.target)
        assertEquals(
            "application/x-www-form-urlencoded",
            request.headers["Content-Type"]?.substringBefore(';'),
        )
        assertEquals("uuids=" + ids.joinToString("%2C"), request.body?.utf8())
        // The server leaves out the ID it does not know, and sorts by ID.
        assertEquals(ids.dropLast(1).toSet(), stations.map { it.id }.toSet())
    }

    @Test
    fun aReCheckKeepsOnlyTheStationsAskedFor() = runTest {
        server.enqueue(stationsJson(1..3))

        val stations = api.stationsById(listOf(testStationId(2)))

        assertEquals(listOf(testStationId(2)), stations.map { it.id })
    }

    @Test
    fun aReCheckAsksForAtMostOneHundredIds() = runTest {
        val failure = runCatching { api.stationsById((1..101).map(::testStationId)) }

        assertTrue(failure.exceptionOrNull() is IllegalArgumentException)
        assertEquals(0, server.server.requestCount)
    }

    @Test
    fun oneStationIsAGetByItsId() = runTest {
        server.enqueueSaved("stations-byuuid-unknown.json")

        assertNull(api.station("00000000-0000-0000-0000-000000000000"))
        assertEquals(
            "/json/stations/byuuid?uuids=00000000-0000-0000-0000-000000000000",
            server.takeRequest().target,
        )
    }

    /**
     * A station's details are the same GET by its ID as one station's, and are read from the record
     * of the station asked for alone, as byuuid may send others.
     */
    @Test
    fun aStationsDetailsAreAGetByItsIdFromItsOwnRecord() = runTest {
        server.enqueueSaved("stations-byuuid-batch.json")

        val details = api.stationDetails("d1a54d2e-623e-4970-ab11-35f7b56c5ec3")

        assertEquals(
            "/json/stations/byuuid?uuids=d1a54d2e-623e-4970-ab11-35f7b56c5ec3",
            server.takeRequest().target,
        )
        assertEquals(314716, details?.votes)
        assertEquals(2898, details?.clicks)
        assertEquals(40.75166, details?.latitude)
    }

    @Test
    fun aStationTheDirectoryNoLongerHasHasNoDetails() = runTest {
        server.enqueueSaved("stations-byuuid-unknown.json")

        assertNull(api.stationDetails("00000000-0000-0000-0000-000000000000"))
    }

    @Test
    fun theLanguagesAreOneGetOfTheLanguageList() = runTest {
        server.enqueueSaved("languages-top200.json")

        val languages = api.languages()

        assertEquals(
            "/json/languages?hidebroken=true&order=stationcount&reverse=true&limit=1000",
            server.takeRequest().target,
        )
        assertTrue(languages.isNotEmpty())
    }

    @Test
    fun theCountriesAreOneGetOfTheCountryListMostStationsFirst() = runTest {
        server.enqueueSaved("countries.json")

        val countries = api.countries()

        assertEquals(
            "/json/countries?hidebroken=true&order=stationcount&reverse=true&limit=1000",
            server.takeRequest().target,
        )
        assertEquals("US", countries.first().code)
    }

    @Test
    fun newStationsAreTheStationSearchChangedLastFirst() = runTest {
        server.enqueueSaved("stations-new.json")

        val page = api.listPage(ListKey.NewStations, 0)

        assertEquals(
            "/json/stations/search?hidebroken=true&order=changetimestamp&reverse=true" +
                "&offset=0&limit=50",
            server.takeRequest().target,
        )
        assertEquals(50, page.rowCount)
        assertEquals(50, page.stations.size)
    }

    @Test
    fun aPlayReportIsAGetOfTheStationsClickAddress() = runTest {
        server.enqueueSaved("click.json")

        api.reportPlay("d1a54d2e-623e-4970-ab11-35f7b56c5ec3")

        assertEquals("/json/url/d1a54d2e-623e-4970-ab11-35f7b56c5ec3", server.takeRequest().target)
    }

    // Failures and failover.

    @Test
    fun aServerErrorIsAFailureAndTheNextNameIsTried() = runTest {
        val api = server.api(database, time, names = listOf(DE1, DE2))
        server.enqueue(
            savedResponse("error-500-bad-order-tags.txt"),
            code = 500,
            contentType = "text/plain",
        )
        server.enqueue("[]")

        api.listPage(ListKey.PopularWorldwide, 0)

        assertEquals(DE1, server.takeRequest().url.host)
        assertEquals(DE2, server.takeRequest().url.host)
    }

    /** A 4xx is the server's answer: the request fails there, and the server list is kept. */
    @Test
    fun a4xxIsTheServersAnswerAndNoOtherNameIsTried() = runTest {
        val api = server.api(database, time, names = listOf(DE1, DE2))
        server.enqueue("", code = 400, contentType = "text/plain")
        server.enqueue("[]")

        assertFailsWith<RefusedRequestException> { api.listPage(ListKey.PopularWorldwide, 0) }
        api.listPage(ListKey.PopularWorldwide, 0)

        assertEquals(DE1, server.takeRequest().url.host)
        assertEquals("The same name answers next", DE1, server.takeRequest().url.host)
    }

    /**
     * radio-browser answers a play report for a station that has left the directory with 404: it is
     * sent once, and the next request goes to the same name.
     */
    @Test
    fun aPlayReportThatGets404IsDoneOnOneServer() = runTest {
        val api = server.api(database, time, names = listOf(DE1, DE2))
        server.enqueue("", code = 404, contentType = "text/plain")
        server.enqueue("[]")

        assertFailsWith<RefusedRequestException> {
            api.reportPlay("d1a54d2e-623e-4970-ab11-35f7b56c5ec3")
        }
        api.listPage(ListKey.PopularWorldwide, 0)

        assertEquals("/json/url/d1a54d2e-623e-4970-ab11-35f7b56c5ec3", server.takeRequest().target)
        assertEquals(DE1, server.takeRequest().url.host)
        assertEquals(2, server.server.requestCount)
    }

    /**
     * A play report that fails may still have been counted, so it is not tried again, on another
     * name or on the same: it is sent at most once. The server still counts as failed, so the next
     * request starts on the next name.
     */
    @Test
    fun aPlayReportThatFailsIsNotTriedAgain() = runTest {
        val api = server.api(database, time, names = listOf(DE1, DE2))
        server.enqueue("", code = 503)
        server.enqueue("[]")

        assertFailsWith<BadResponseException>("A play report that failed was tried again") {
            api.reportPlay(testStationId(1))
        }
        assertEquals("Requests for one play report", 1, server.server.requestCount)
        api.listPage(ListKey.PopularWorldwide, 0)

        assertEquals(DE1, server.takeRequest().url.host)
        assertEquals("The next request starts on the next name", DE2, server.takeRequest().url.host)
    }

    /** With one name, a play report whose connection drops is not tried on it again either. */
    @Test
    fun aPlayReportIsNotTriedAgainOnTheOnlyName() = runTest {
        val api =
            server.api(
                database,
                time,
                names = listOf(DE1),
                dispatcher = StandardTestDispatcher(testScheduler),
            )
        server.server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build()
            }

        assertFailsWith<IOException> { api.reportPlay(testStationId(1)) }

        assertEquals("Requests for one play report", 1, server.server.requestCount)
        assertEquals("No wait for a second try", 0L, currentTime)
    }

    @Test
    fun aContentTypeOtherThanJsonIsAFailure() = runTest {
        for (type in
            listOf("text/html", "text/plain", "application/xml", "application/jsonp", null)) {
            server.server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse =
                        MockResponse.Builder()
                            .apply { if (type != null) addHeader("Content-Type", type) }
                            .body("[]")
                            .build()
                }

            assertFailsWith<BadResponseException>("$type") {
                api.listPage(ListKey.PopularWorldwide, 0)
            }
        }
    }

    @Test
    fun aBodyThatDoesNotParseIsAFailure() = runTest {
        for (body in
            listOf(
                "[{\"stationuuid\":",
                "{\"a\":1}",
                "[{\"bitrate\":\"fast\"}]",
                "null",
                "[] []",
            )) {
            repeat(2) { server.enqueue(body) }

            assertFailsWith<BadResponseException>(body) {
                api.listPage(ListKey.PopularWorldwide, 0)
            }
        }
    }

    @Test
    fun aConnectionErrorIsAFailureAndTheNextNameIsTried() = runTest {
        val api = server.api(database, time, names = listOf(DE1, DE2))
        server.server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.url.host == DE1) {
                        MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build()
                    } else {
                        json("[]")
                    }
            }

        assertEquals(0, api.listPage(ListKey.PopularWorldwide, 0).rowCount)
    }

    /** A name that failed is left: the next request starts on the name that answered. */
    @Test
    fun theNextRequestStartsOnTheNameThatAnswered() = runTest {
        val api = server.api(database, time, names = listOf(DE1, DE2))
        server.enqueue("", code = 503)
        server.enqueue("[]")
        server.enqueue("[]")

        api.listPage(ListKey.PopularWorldwide, 0)
        api.listPage(ListKey.PopularWorldwide, 0)

        assertEquals(listOf(DE1, DE2, DE2), List(3) { server.takeRequest().url.host })
    }

    /** When every name has failed, the next request looks the names up again first. */
    @Test
    fun afterEveryNameHasFailedTheNamesAreLookedUpAgain() = runTest {
        var lookUps = 0
        val dns = discoveryDns(listOf(DE1, DE2))
        val counting =
            ServerDns(
                {
                    lookUps++
                    dns.addressesOf(it)
                },
                dns.nameOf,
            )
        val servers = ServerList(database.referenceDao(), counting, { time.now }) { it }
        val api = RadioBrowserApi(server.client, servers, { true }, server.server.port)
        repeat(2) { server.enqueue("", code = 503) }
        server.enqueue("[]")

        assertFailsWith<BadResponseException> { api.listPage(ListKey.PopularWorldwide, 0) }
        api.listPage(ListKey.PopularWorldwide, 0)

        assertEquals(2, lookUps)
    }

    /**
     * With one server name, as radio-browser lists today, a request that fails on the connection or
     * the server is tried on that name again after a second, and fails only when that fails too.
     */
    @Test
    fun theOnlyNameIsTriedAgainAfterASecond() = runTest {
        val api =
            server.api(
                database,
                time,
                names = listOf(DE1),
                dispatcher = StandardTestDispatcher(testScheduler),
            )
        var dropped = false
        server.server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.target.startsWith("/json/stations/search")) {
                        // A dropped connection, then an answer.
                        if (dropped) {
                            json("[]")
                        } else {
                            dropped = true
                            MockResponse.Builder()
                                .onRequestStart(SocketEffect.CloseSocket())
                                .build()
                        }
                    } else {
                        // A server that keeps failing.
                        MockResponse.Builder().code(503).build()
                    }
            }

        var start = currentTime
        assertEquals(0, api.listPage(ListKey.PopularWorldwide, 0).rowCount)
        assertEquals("The wait before the second try", 1_000L, currentTime - start)

        start = currentTime
        assertFailsWith<BadResponseException> { api.languages() }
        assertEquals(1_000L, currentTime - start)
        assertEquals(4, server.server.requestCount)
        assertTrue(List(4) { server.takeRequest().url.host }.all { it == DE1 })
    }

    /** A 4xx is the server's answer, so the only name is not tried again. */
    @Test
    fun theOnlyNameIsNotTriedAgainAfterA4xx() = runTest {
        val api =
            server.api(
                database,
                time,
                names = listOf(DE1),
                dispatcher = StandardTestDispatcher(testScheduler),
            )
        server.enqueue("", code = 404, contentType = "text/plain")

        assertFailsWith<RefusedRequestException> { api.reportPlay(testStationId(1)) }

        assertEquals(0L, currentTime)
        assertEquals(1, server.server.requestCount)
    }

    /** A request is tried once on the next name; when both fail, it fails. */
    @Test
    fun aRequestFailsAfterTwoNamesHaveFailed() = runTest {
        val api = server.api(database, time, names = listOf(DE1, DE2, FI1))
        repeat(3) { server.enqueue("", code = 503) }

        assertFailsWith<BadResponseException> { api.listPage(ListKey.PopularWorldwide, 0) }

        assertEquals(2, server.server.requestCount)
    }

    @Test
    fun aSlowServerTimesOutAndTheNextNameIsTried() = runTest {
        val impatient = server.client.newBuilder().readTimeout(1, TimeUnit.SECONDS).build()
        val api = server.api(database, time, names = listOf(DE1, DE2), client = impatient)
        server.server.enqueue(
            MockResponse.Builder().headersDelay(5, TimeUnit.SECONDS).body("[]").build(),
        )
        server.enqueue("[]")

        api.listPage(ListKey.PopularWorldwide, 0)

        server.takeRequest()
        assertEquals(DE2, server.takeRequest().url.host)
    }

    @Test
    fun aSlowRequestIsCancelledWithItsCoroutine() = runTest {
        server.server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build())

        val request = launch { api.listPage(ListKey.PopularWorldwide, 0) }
        runCurrent()
        server.takeRequest()

        // Without the call's cancellation this would wait for ever; runTest fails it in time.
        request.cancel()
        request.join()
        assertTrue(request.isCancelled)
    }

    // The size cap.

    @Test
    fun aResponseOfExactlyTwoMegabytesIsRead() = runTest {
        server.enqueue("[" + " ".repeat(TWO_MEGABYTES - 2) + "]")

        assertEquals(0, api.listPage(ListKey.PopularWorldwide, 0).rowCount)
    }

    @Test
    fun aLargerResponseFailsWhileItIsRead() = runTest {
        repeat(2) { server.enqueue("[" + " ".repeat(TWO_MEGABYTES - 1) + "]") }

        val failure = runCatching { api.listPage(ListKey.PopularWorldwide, 0) }.exceptionOrNull()

        assertTrue("$failure", failure is TooLargeException || failure?.cause is TooLargeException)
    }

    // Offline.

    @Test
    fun offlineNothingIsSent() = runTest {
        online = false

        assertFailsWith<OfflineException> { api.listPage(ListKey.PopularWorldwide, 0) }
        assertEquals(0, server.server.requestCount)
    }

    /** Losing the network during a request is not a server failure: the next name is not tried. */
    @Test
    fun aFailureWhileOfflineIsNotAServerFailure() = runTest {
        val api = server.api(database, time, online = { online }, names = listOf(DE1, DE2))
        server.server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    online = false
                    return MockResponse.Builder().code(503).build()
                }
            }

        assertFailsWith<OfflineException> { api.listPage(ListKey.PopularWorldwide, 0) }
        assertEquals(1, server.server.requestCount)
    }

    // Two at a time.

    /**
     * The requests run on the test's dispatcher, so once it is idle each has either started its
     * call or is waiting for its turn: counting the calls started then needs no wait on the clock.
     */
    @Test
    fun atMostTwoRequestsRunAtOnce() = runTest {
        val started = AtomicInteger()
        val counting =
            server.client
                .newBuilder()
                .eventListener(
                    object : EventListener() {
                        override fun callStart(call: Call) {
                            started.incrementAndGet()
                        }
                    },
                )
                .build()
        val api =
            server.api(
                database,
                time,
                client = counting,
                dispatcher = StandardTestDispatcher(testScheduler),
            )
        // The server list is read first, so that the requests below run on the dispatcher only.
        server.enqueue("[]")
        api.listPage(ListKey.PopularWorldwide, 0)
        started.set(0)
        val release = CountDownLatch(1)
        server.server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    release.await(10, TimeUnit.SECONDS)
                    return json("[]")
                }
            }

        val requests = List(4) { async { api.listPage(ListKey.Genre("g$it"), 0) } }
        runCurrent()
        assertEquals(2, started.get())
        release.countDown()
        requests.awaitAll()

        assertEquals(4, started.get())
    }

    // The debug log.

    /**
     * docs/features/settings-and-menu.md, the debug log: the kind of request, the server, why it
     * failed and the switch to the next server; never what was searched for.
     */
    @Test
    fun aFailedRequestGoesInTheDebugLogWithoutTheSearch() = runTest {
        log.on()
        val api = server.api(database, time, names = listOf(DE1, DE2))
        server.enqueue("", code = 500, contentType = "text/plain")
        server.enqueue("", code = 400, contentType = "text/plain")

        assertFailsWith<RefusedRequestException> {
            api.listPage(ListKey.Search(text = "harbour jazz"), 0)
        }
        online = false
        assertFailsWith<OfflineException> { this@RadioBrowserApiTest.api.countries() }

        assertEquals(
            listOf(
                "radio-browser: 2 server(s) found",
                "radio-browser: list search failed at $DE1: Status 500",
                "radio-browser: next server $DE2",
                "radio-browser: list search refused by $DE2: Status 400",
                "radio-browser: countries not sent: offline",
            ),
            log.lines("radio-browser: "),
        )
    }

    @Test
    fun whileTheDebugLogIsOffAFailedRequestLogsNothing() = runTest {
        val api = server.api(database, time, names = listOf(DE1, DE2))
        server.enqueue("", code = 500, contentType = "text/plain")
        server.enqueue("", code = 500, contentType = "text/plain")

        assertFailsWith<BadResponseException> { api.listPage(ListKey.PopularWorldwide, 0) }

        assertEquals(emptyList<String>(), log.lines())
    }

    private fun json(body: String) =
        MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build()

    private suspend inline fun <reified T : IOException> assertFailsWith(
        message: String = "",
        block: suspend () -> Unit,
    ) {
        val failure = runCatching { block() }.exceptionOrNull()
        assertTrue("$message: expected ${T::class.simpleName}, got $failure", failure is T)
    }

    private companion object {
        val DE1 = TestTls.SERVER_NAMES[0]
        val DE2 = TestTls.SERVER_NAMES[1]
        val FI1 = TestTls.SERVER_NAMES[2]

        /** The response cap of docs/data.md (caps and time-outs): 2 MB. */
        const val TWO_MEGABYTES = 2 * 1024 * 1024
    }
}
