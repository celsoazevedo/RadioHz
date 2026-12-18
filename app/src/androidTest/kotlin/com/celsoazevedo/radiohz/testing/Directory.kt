package com.celsoazevedo.radiohz.testing

import com.celsoazevedo.radiohz.testing.WholeApp.Companion.LC_BYTES_PER_SECOND
import com.celsoazevedo.radiohz.testing.WholeApp.Companion.image
import com.celsoazevedo.radiohz.testing.WholeApp.Companion.json
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject

/**
 * A station directory on the local radio-browser of [network], made up as it is asked: every
 * station list and search the app requests gets stations of its own, with streams (the live tone
 * `lc.aac`, as [WholeApp.givenStation]'s) and logos on [network]'s streams server. The same request
 * always gets the same stations, so a test can name what it expects to see.
 *
 * A station's name says which list it is in, and its place there, counting from 1:
 * - popular in a country: "GB Radio 1", "GB Radio 2" and so on, by the country code;
 * - popular worldwide: "World Radio 1";
 * - popular in a language: the language with a capital, "English Radio 1";
 * - most voted: "Voted Radio 1";
 * - new stations: "New Radio 1";
 * - a genre: the tag with a capital, "Jazz Radio 1";
 * - a search: each part of it that is set, in the order text, country, language, genre, then
 *   "Radio": "Harbour Radio 1", "Harbour PT Radio 1", "PT Jazz Radio 1" (a genre and a country, no
 *   text), "Harbour PT Portuguese Jazz Radio 1".
 *
 * Every list has [size] stations, sent in pages as the request's offset and limit ask. The
 * languages and the countries with stations are radio-browser's own, saved; the favourites re-check
 * and a station refresh answer with the stations asked for that the directory has made; every play
 * report is answered.
 *
 * Set [failing] to make every list, search, language and country request fail with a server error,
 * as when radio-browser is broken; [LocalNetwork.radioBrowserReachable] takes it away altogether.
 */
class Directory internal constructor(private val network: LocalNetwork) {
    private val radioBrowser = network.radioBrowser
    private val streams = network.streams

    /** How many stations each list has, from its query (`countrycode`, `tag`, `name` and so on). */
    @Volatile var size: (query: Map<String, String>) -> Int = { DEFAULT_SIZE }

    /** Whether list, search and language requests fail with 500. */
    @Volatile var failing = false

    /**
     * The song information each directory station's stream sends, by station name; null for none.
     */
    @Volatile var title: (name: String) -> String? = { null }

    private val numbers = ConcurrentHashMap<String, Int>()
    private val stations = ConcurrentHashMap<String, JSONObject>()
    private val next = AtomicInteger(1)

    init {
        radioBrowser.answer(SEARCH) { if (failing) FAILURE else search(it) }
        radioBrowser.answer(LANGUAGES) {
            if (failing) FAILURE else json(network.savedResponse("languages-top200.json"))
        }
        radioBrowser.answer(COUNTRIES) {
            if (failing) FAILURE else json(network.savedResponse("countries.json"))
        }
        radioBrowser.answer(BY_UUID) { byUuid(it) }
        radioBrowser.answerPrefix(PLAY_REPORT) { json(network.savedResponse("click.json")) }
        streams.answerPrefix(STREAM) { request ->
            val number = request.url.encodedPath.removePrefix(STREAM).substringBefore('.')
            val name = stations.values.firstOrNull { it.getString("stationuuid") == id(number) }
            liveStream(
                request,
                AUDIO,
                LC_BYTES_PER_SECOND,
                title = { name?.let { title(it.getString("name")) } },
            )
        }
        streams.answerPrefix(LOGO) { request ->
            val number = request.url.encodedPath.removePrefix(LOGO).substringBefore('.').toInt()
            image(PALETTE[number % PALETTE.size])
        }
    }

    /**
     * The station at [position] (from 1) in the list that [query] asks for, as the app stores it,
     * made now if no request has made it yet: its ID, name and addresses.
     */
    fun station(query: Map<String, String>, position: Int): DirectoryStation =
        stationOf(prefixOf(query), position).let {
            DirectoryStation(it.getString("stationuuid"), it.getString("name"), it.getString("url"))
        }

    /** The query of popular in [country], by its code. */
    fun popularIn(country: String): Map<String, String> =
        mapOf("countrycode" to country.uppercase(Locale.ROOT))

    /** The query of popular worldwide. */
    fun popularWorldwide(): Map<String, String> = emptyMap()

    /** The query of popular in a language, by radio-browser's lower-case [name] for it. */
    fun popularInLanguage(name: String): Map<String, String> = mapOf("language" to name)

    /** The query of most voted, the one list ordered by votes. */
    fun mostVoted(): Map<String, String> = mapOf("order" to VOTES)

    /** The query of new stations, the one list ordered by when stations changed. */
    fun newStations(): Map<String, String> = mapOf("order" to NEWEST)

    /** The query of a genre, by its tag. */
    fun genre(tag: String): Map<String, String> = mapOf("tag" to tag)

    private fun search(request: RecordedRequest): MockResponse {
        val url = request.url
        val query =
            url.queryParameterNames.associateWith { url.queryParameter(it).orEmpty() } -
                setOf(
                    "hidebroken",
                    "order",
                    "reverse",
                    "offset",
                    "limit",
                    "tagExact",
                    "languageExact",
                ) +
                listOfNotNull(
                    url.queryParameter("order")
                        ?.takeIf { it == NEWEST || it == VOTES }
                        ?.let {
                            "order" to it
                        },
                )
        val offset = url.queryParameter("offset")?.toIntOrNull() ?: 0
        val limit = url.queryParameter("limit")?.toIntOrNull() ?: 0
        val total = size(query)
        val prefix = prefixOf(query)
        val page = JSONArray()
        for (position in offset + 1..minOf(total, offset + limit)) {
            page.put(stationOf(prefix, position))
        }
        return json(page.toString())
    }

    /** The favourites re-check (POST, the IDs in the body) and one station's refresh (GET). */
    private fun byUuid(request: RecordedRequest): MockResponse {
        val asked =
            if (request.method == "POST") {
                request.body?.utf8().orEmpty().substringAfter("uuids=").replace("%2C", ",")
            } else {
                request.url.queryParameter("uuids").orEmpty()
            }
        val ids = asked.split(',').toSet()
        val known = JSONArray()
        stations.values.filter { it.getString("stationuuid") in ids }.forEach { known.put(it) }
        return json(known.toString())
    }

    /** The start of the names in the list [query] asks for, as the class's comment says. */
    private fun prefixOf(query: Map<String, String>): String =
        if (query["order"] == NEWEST) {
            "New"
        } else if (query["order"] == VOTES) {
            "Voted"
        } else if ("name" in query || "language" in query || query.size > 1) {
            listOfNotNull(
                    query["name"]?.trim()?.capitalized(),
                    query["countrycode"],
                    query["language"]?.capitalized(),
                    query["tag"]?.capitalized(),
                )
                .joinToString(" ")
        } else {
            query["countrycode"] ?: query["tag"]?.capitalized() ?: "World"
        }

    private fun stationOf(prefix: String, position: Int): JSONObject {
        val name = "$prefix Radio $position"
        return stations.getOrPut(name) {
            val number = numbers.getOrPut(name) { next.getAndIncrement() }
            JSONObject()
                .put("stationuuid", id(number.toString()))
                .put("name", name)
                .put("url", streams.url("$STREAM$number.aac"))
                .put("url_resolved", streams.url("$STREAM$number.aac"))
                .put("homepage", "https://station-$number.example/")
                .put("favicon", streams.url("$LOGO$number.png"))
                .put("tags", "")
                .put("countrycode", "GB")
                .put("state", "")
                .put("codec", "AAC")
                .put("bitrate", 96)
                .put("hls", 0)
        }
    }

    private fun String.capitalized() = replaceFirstChar { it.titlecase(Locale.ROOT) }

    companion object {
        /** Stations in each list unless [size] says otherwise: three pages, the last one short. */
        const val DEFAULT_SIZE = 120

        const val SEARCH = "/json/stations/search"
        const val LANGUAGES = "/json/languages"
        const val COUNTRIES = "/json/countries"
        const val BY_UUID = "/json/stations/byuuid"
        const val PLAY_REPORT = "/json/url/"
        const val STREAM = "/directory/station-"
        const val LOGO = "/directory/logo-"

        /** The order of new stations' requests. */
        private const val NEWEST = "changetimestamp"

        /** The order of most voted's requests. */
        private const val VOTES = "votes"

        private val FAILURE = MockResponse.Builder().code(500).build()

        private val AUDIO by lazy { fixture("lc.aac") }

        private val PALETTE =
            intArrayOf(
                0xFF1E88E5.toInt(),
                0xFF43A047.toInt(),
                0xFFE53935.toInt(),
                0xFF8E24AA.toInt(),
            )

        /**
         * A directory station's ID: a version 4 UUID with the variant digit 9, which
         * [WholeApp.givenStation]'s IDs (variant 8) never have.
         */
        private fun id(number: String) =
            "00000000-0000-4000-9000-%012d".format(Locale.ROOT, number.toLong())
    }
}

/** A station the [Directory] has made, as the app stores it. */
data class DirectoryStation(val id: String, val name: String, val url: String)
