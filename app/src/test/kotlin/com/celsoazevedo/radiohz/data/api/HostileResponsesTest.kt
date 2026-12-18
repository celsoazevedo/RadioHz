package com.celsoazevedo.radiohz.data.api

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.ApiTestServer
import com.celsoazevedo.radiohz.data.TestTime
import com.celsoazevedo.radiohz.data.TestTls
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.inMemoryDatabase
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.savedResponse
import com.celsoazevedo.radiohz.data.stationJson
import com.celsoazevedo.radiohz.data.testStationId
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.TooLargeException
import com.celsoazevedo.radiohz.data.validation.cleanText
import com.celsoazevedo.radiohz.data.validation.stationIdOrNull
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import com.celsoazevedo.radiohz.data.withinProcessorTime
import java.io.IOException
import java.net.InetAddress
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import okio.BufferedSink
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A radio-browser server that sends what it likes (docs/quality.md, untrusted data): every answer
 * either fails as a response that does not parse, or gives only rows that passed the checks of
 * docs/data.md (untidy data, station IDs), and never fails in any other way.
 */
@RunWith(AndroidJUnit4::class)
class HostileResponsesTest {
    private val database = inMemoryDatabase()
    private val server = ApiTestServer()
    private val api = server.api(database, TestTime())

    @After
    fun close() {
        server.close()
        database.close()
    }

    @Test
    fun aBodyThatNeverEndsFailsAtTheCapWhileItIsRead() = runTest {
        val ended = CountDownLatch(1)
        server.answerEvery(
            MockResponse.Builder()
                .addHeader("Content-Type", "application/json")
                .body(EndlessBody("[", " ", ended))
                .build(),
        )

        val failure = failureOf { api.listPage(ListKey.PopularWorldwide, 0) }

        assertTrue("$failure", failure is TooLargeException || failure?.cause is TooLargeException)
        // The client hung up: the server's writes end, past what the sockets' buffers held.
        assertTrue(ended.await(10, TimeUnit.SECONDS))
    }

    /**
     * The parser skips an unknown value without recursion, and refuses nesting where a text is
     * expected at its first bracket, so no depth the cap allows overflows the stack.
     */
    @Test
    fun nestingAsDeepAsTheCapAllowsNeverOverflowsTheStack() = runTest {
        val depth = 900_000
        val deep = "[".repeat(depth) + "]".repeat(depth)
        val station = stationJson(1).removeSuffix("}")

        server.answerEvery("[$station,\"note\":$deep}]")
        assertEquals(
            listOf(testStationId(1)),
            api.listPage(ListKey.PopularWorldwide, 0).stations.map { it.id },
        )

        for (body in
            listOf(
                "[$station,\"name\":$deep}]",
                "[{\"note\":${"[".repeat(2 * depth)}",
                "[{\"note\":${"{\"a\":".repeat(depth / 3)}1${"}".repeat(depth / 3)}," +
                    "${stationJson(2).removePrefix("{")}]",
            )) {
            server.answerEvery(body)

            val failure = failureOf { api.listPage(ListKey.PopularWorldwide, 0) }

            assertTrue("$failure", failure == null || failure is IOException)
        }
    }

    /** Numbers too large for their field, and values of the wrong type, are a body that fails. */
    @Test
    fun extremeNumbersAndWrongTypesFailAsABodyThatDoesNotParse() = runTest {
        val station = stationJson(1).substringBefore(",\"bitrate\"")
        val values =
            listOf(
                "\"bitrate\":1e999999",
                "\"bitrate\":99999999999999999999",
                "\"bitrate\":2147483648",
                "\"bitrate\":-2147483649",
                "\"bitrate\":1.5",
                "\"bitrate\":true",
                "\"bitrate\":[128]",
                "\"bitrate\":{}",
                "\"hls\":\"yes\"",
                "\"name\":{\"a\":1}",
                "\"name\":[\"a\"]",
                "\"stationuuid\":12345",
                "\"bitrate\":${"9".repeat(1_000_000)}",
            )
        for (value in values) {
            server.answerEvery("[$station,$value}]")

            val failure = failureOf { api.listPage(ListKey.PopularWorldwide, 0) }

            assertTrue("$value: $failure", failure is BadResponseException)
        }
    }

    @Test
    fun negativeAndExtremeCountsAreHeldWithinTheirRange() = runTest {
        val station = stationJson(1).substringBefore(",\"bitrate\"")
        server.enqueue(
            "[$station,\"bitrate\":-2147483648,\"hls\":-1}," +
                "${stationJson(2).substringBefore(",\"bitrate\"")},\"bitrate\":2147483647,\"hls\":2}]",
        )
        val stations = api.listPage(ListKey.PopularWorldwide, 0).stations

        assertEquals(listOf(0, Int.MAX_VALUE), stations.map { it.bitrate })
        assertEquals(listOf(false, false), stations.map { it.hls })

        server.enqueue(
            """[{"name":"English","iso_639":"en","stationcount":-5},""" +
                """{"name":"Inglés","iso_639":"en","stationcount":-2147483648}]""",
        )
        assertEquals(listOf("english"), api.languages().map { it.name })
    }

    /**
     * A name of nearly the whole response, made of what is costliest to clean, is cleaned and cut
     * quickly: timed by processor time where the row is checked, and stored checked.
     */
    @Test
    fun aNameOfNearlyTwoMegabytesIsCleanedAndCutQuickly() = runTest {
        val pieces =
            listOf(
                "a\u0301",
                "\u202E",
                " ",
                "\\u0000",
                "\uD83D\uDC69\u200D\uD83D\uDC69\u200D\uD83D\uDC67",
                "\u0301",
            )
        for (piece in pieces) {
            val name = piece.repeat(1_900_000 / piece.toByteArray().size)
            val row = ApiStation(testStationId(1), name, "https://a.example/")
            withinProcessorTime(5.0) { checkNotNull(row.toEntity()) }
            server.enqueue("[${stationJson(1, name)}]")

            assertStoredStationIsChecked(
                api.listPage(ListKey.PopularWorldwide, 0).stations.single(),
            )
        }
    }

    /** With a key twice, one value is taken, and it passes the same checks as any other. */
    @Test
    fun aKeyGivenTwiceIsStillChecked() = runTest {
        val good = testStationId(1)
        server.enqueue(
            """[{"stationuuid":"$good","stationuuid":"../json/vote","url":"https://a.example/"},""" +
                """{"stationuuid":"../json/vote","stationuuid":"$good","url":"https://a.example/",""" +
                """"url":"javascript:alert(1)","name":"A","name":"\u202Eevil"}]""",
        )

        val page = api.listPage(ListKey.PopularWorldwide, 0)

        assertEquals(2, page.rowCount)
        page.stations.forEach(::assertStoredStationIsChecked)
        assertTrue(page.stations.none { it.url.startsWith("javascript") })
    }

    /**
     * Deterministic fuzzing (fixed seeds): saved responses damaged at random either fail as a
     * response, or give rows that each passed the checks. Nothing else escapes.
     */
    @Test
    fun damagedResponsesFailAsResponsesOrGiveOnlyCheckedRows() = runTest {
        val saved = savedResponse("stations-random-100-with-broken.json")
        for (seed in 1..150) {
            val random = Random(seed)
            server.answerEvery(damage(saved, random))

            val result = runCatching { api.listPage(ListKey.PopularWorldwide, 0) }

            val failure = result.exceptionOrNull()
            assertTrue("Seed $seed: $failure", failure == null || failure is IOException)
            result.getOrNull()?.stations?.forEach(::assertStoredStationIsChecked)
        }
    }

    /**
     * Every regular expression that untrusted text reaches here takes time in proportion to the
     * text: none can be made to backtrack without end.
     */
    @Test
    fun regularExpressionsTakeLittleTimeOnLongHostileText() {
        val long = 2_000_000
        val texts =
            listOf(
                "0".repeat(long),
                "00000000-".repeat(long / 9),
                "a".repeat(long),
                "a-".repeat(long / 2),
                "a.".repeat(long / 2),
                " ".repeat(long) + "x",
            )
        for (text in texts) {
            withinProcessorTime(2.0) {
                stationIdOrNull(text)
                countryCodeOrEmpty(text)
                listOf(ApiLanguage(name = "x", iso639 = text)).toEntities()
                findServers(ServerDns({ listOf(address(1)) }, { text }))
                findServers(ServerDns({ listOf(address(1)) }, { text.take(240) + "!" }))
            }
        }
    }

    // Server discovery: the reverse look-up's answers are untrusted too.

    /**
     * A reverse look-up may answer any text that ends in the servers' suffix. Only host names made
     * of DNS labels are kept, so every kept name can be put in a request address.
     */
    @Test
    fun namesThatAreNotHostNamesAreDropped() {
        val hostile =
            listOf(
                ".api.radio-browser.info",
                "de1..api.radio-browser.info",
                "de 1.api.radio-browser.info",
                "de1/x.api.radio-browser.info",
                "evil.example:443#.api.radio-browser.info",
                "user@evil.example/.api.radio-browser.info",
                "evil.example?.api.radio-browser.info",
                "de1\u0000.api.radio-browser.info",
                "dé1.api.radio-browser.info",
                "${"a".repeat(64)}.api.radio-browser.info",
                "${"a.".repeat(120)}api.radio-browser.info",
                "${"a".repeat(1_000_000)}.api.radio-browser.info",
            )
        val names = hostile + "de1.api.radio-browser.info"
        val addresses = names.indices.map { address(it) }
        val dns =
            ServerDns(
                addressesOf = { addresses },
                nameOf = { names[addresses.indexOf(it)] },
            )

        assertEquals(listOf("de1.api.radio-browser.info"), findServers(dns))
    }

    @Test
    fun aRequestNeverFailsOnAServerNameItCannotUse() = runTest {
        val api =
            server.api(
                database,
                TestTime(),
                names = listOf(".api.radio-browser.info", TestTls.SERVER_NAMES[0]),
            )
        server.enqueue("[]")

        assertEquals(0, api.listPage(ListKey.PopularWorldwide, 0).rowCount)
        assertEquals(TestTls.SERVER_NAMES[0], server.takeRequest().url.host)
    }

    private fun address(n: Int) =
        InetAddress.getByAddress(byteArrayOf(10, 1, (n shr 8).toByte(), n.toByte()))

    /** What a hostile server sends may be anything; one of a few damages at a time. */
    private fun damage(json: String, random: Random): String {
        val text = StringBuilder(json)
        repeat(1 + random.nextInt(8)) {
            val at = random.nextInt(text.length + 1)
            when (random.nextInt(6)) {
                0 -> if (text.isNotEmpty()) text.deleteCharAt(at.coerceAtMost(text.length - 1))
                1 -> text.insert(at, HOSTILE.random(random))
                2 -> text.setLength(at)
                3 -> {
                    val end = (at + random.nextInt(200)).coerceAtMost(text.length)
                    text.insert(end, text.substring(at, end))
                }
                4 -> if (at < text.length) text.setCharAt(at, (random.nextInt(0x3000)).toChar())
                else -> text.insert(at, HOSTILE.random(random).repeat(random.nextInt(2000)))
            }
        }
        return text.toString()
    }

    private suspend fun failureOf(block: suspend () -> Unit): Throwable? = runCatching {
        block()
    }
        .exceptionOrNull()

    /**
     * A body of [start], then [repeated] for as long as the client reads; then counts [ended] down.
     */
    private class EndlessBody(start: String, repeated: String, private val ended: CountDownLatch) :
        MockResponseBody {
        private val start = start.toByteArray()
        private val repeated = repeated.repeat(8192).toByteArray()

        override val contentLength = -1L

        override fun writeTo(sink: BufferedSink) {
            try {
                sink.write(start)
                while (true) {
                    sink.write(repeated)
                    sink.flush()
                }
            } catch (_: IOException) {
                ended.countDown()
            }
        }
    }

    private companion object {
        val HOSTILE =
            listOf(
                "\"",
                "\\",
                "[",
                "]",
                "{",
                "}",
                ",",
                ":",
                "null",
                "1e999999",
                "-1",
                "99999999999999999999",
                "\"stationuuid\":\"../x\"",
                "\"url\":\"file:///etc/passwd\"",
                "\"favicon\":\"http://127.0.0.1/\"",
                "\\u0000",
                "\\u202E",
                "\\uD800",
                "\uD800",
                "\u0000",
                "🎵",
            )
    }
}

/**
 * Fails unless [station] is what the checks of docs/data.md (untidy data, station IDs) let into the
 * database: a station ID, addresses empty or canonical web addresses within their cap, at least one
 * stream address, text cleaned and within its cap, a two-letter country code or none, and a bitrate
 * that is not negative.
 */
internal fun assertStoredStationIsChecked(station: StationEntity) {
    val where = "Station ${station.id}"
    assertEquals(where, station.id, stationIdOrNull(station.id))
    for (address in listOf(station.url, station.urlResolved, station.homepage, station.favicon)) {
        assertTrue(
            "$where: address ${address.take(100)}",
            address.isEmpty() || webAddressOrNull(address)?.toString() == address,
        )
    }
    assertTrue(where, station.url.isNotEmpty() || station.urlResolved.isNotEmpty())
    assertEquals(where, cleanText(station.name, TextCap.StationName), station.name)
    assertEquals(where, cleanText(station.tags, TextCap.Tags).lowercase(Locale.ROOT), station.tags)
    assertEquals(where, cleanText(station.state, TextCap.State), station.state)
    assertEquals(where, cleanText(station.codec, TextCap.Format), station.codec)
    assertTrue(
        where,
        station.countryCode.isEmpty() || station.countryCode.matches(Regex("[A-Z]{2}")),
    )
    assertTrue(where, station.bitrate >= 0)
}
