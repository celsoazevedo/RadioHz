package com.celsoazevedo.radiohz.data.api

import com.celsoazevedo.radiohz.data.DebugLog
import com.celsoazevedo.radiohz.data.db.CountryEntity
import com.celsoazevedo.radiohz.data.db.LanguageEntity
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.fetch
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.RadioBrowserDetails
import com.celsoazevedo.radiohz.data.validation.capped
import java.io.IOException
import java.io.InputStream
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Stations per list request (docs/data.md, numbers). */
internal const val PAGE_SIZE = 50

/** The most API requests in flight at once. */
internal const val MAX_REQUESTS_AT_ONCE = 2

/** The cap on one API response, enforced while reading: 2 MB. */
internal const val MAX_RESPONSE_BYTES = 2L * 1024 * 1024

/**
 * How long a request waits before trying the only server name again (docs/data.md, servers): long
 * enough for a dropped connection or a server's brief fault to pass, short beside a list's loading.
 */
internal val ONE_SERVER_WAIT: Duration = 1.seconds

/** The most station IDs in one favourites re-check request. */
internal const val MAX_IDS_PER_REQUEST = 100

/** The phone has no network; not a server failure, so it starts no back-off. */
internal class OfflineException : IOException("The phone is offline")

/** A response that is not a 200 with a JSON body that parses. */
internal class BadResponseException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

/** A 4xx, [code]: the server's answer to the request, not a failure of the server. */
internal class RefusedRequestException(val code: Int) : IOException("Status $code")

/**
 * What the debug log says of the failed request [e]: the app's own reason, as a status, or the
 * class of the failure. Never its address, which can hold what the user searched for.
 */
internal fun failureOf(e: IOException): String =
    when (e) {
        is OfflineException -> "offline"
        is BadResponseException,
        is RefusedRequestException -> e.message.orEmpty().replaceFirstChar { it.lowercaseChar() }
        else -> e.javaClass.simpleName
    }

/**
 * The kind of [list], for the debug log: never a search's text or what it is of. Named here, as a
 * release build renames its class.
 */
private fun kindOf(list: ListKey): String =
    when (list) {
        is ListKey.PopularInCountry -> "popular in a country"
        ListKey.PopularWorldwide -> "popular worldwide"
        is ListKey.PopularInLanguage -> "popular in a language"
        ListKey.MostVoted -> "most voted"
        ListKey.NewStations -> "new stations"
        is ListKey.Genre -> "genre"
        is ListKey.Search -> "search"
    }

/** One page of a station list: its stations, and how many rows the server sent. */
internal class Page(val stations: List<StationEntity>, val rowCount: Int) {
    /** Whether the server may have more: it sent a full page. */
    val hasMore: Boolean
        get() = rowCount >= PAGE_SIZE
}

/**
 * The radio-browser API (docs/data.md, radio-browser.info). Every request goes over HTTPS through
 * [client], the factory's API client, to a name from [servers]: on failure it is tried once on the
 * next name, or on the only name again after [ONE_SERVER_WAIT]. At most [MAX_REQUESTS_AT_ONCE]
 * requests run at once, the wait included. A request fails on a connection error, a time-out, a
 * status other than 200 that is not a 4xx, a content type other than JSON, or a body that does not
 * parse; the body is capped at [MAX_RESPONSE_BYTES] while it is read. A 4xx is the server's answer,
 * thrown as [RefusedRequestException] without trying another name or marking the server failed. A
 * play report is sent at most once: one that failed may still have been counted, so it is not tried
 * again. When the phone is offline nothing is sent and [OfflineException] is thrown.
 *
 * @param port The servers' port: 443, except in tests, whose local server listens elsewhere.
 * @param dispatcher Where requests run and wait: the IO threads, except in tests, which pass one
 *   with virtual time.
 */
internal class RadioBrowserApi(
    private val client: OkHttpClient,
    private val servers: ServerList,
    private val isOnline: () -> Boolean,
    private val port: Int,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val permits = Semaphore(MAX_REQUESTS_AT_ONCE)

    /**
     * The page of [list] that starts at [offset] (docs/data.md, requests), a search asked with its
     * text as typed when [asTyped] ([hasFallback]).
     */
    suspend fun listPage(list: ListKey, offset: Int, asTyped: Boolean = false): Page =
        request(
            what = "list ${kindOf(list)}",
            url = { base ->
                base
                    .addPathSegments("json/stations/search")
                    .apply {
                        listQuery(list, asTyped).forEach { (name, value) ->
                            addQueryParameter(name, value)
                        }
                    }
                    .addQueryParameter("offset", offset.toString())
                    .addQueryParameter("limit", PAGE_SIZE.toString())
            },
        ) { body ->
            val rows = decode(body, STATIONS)
            Page(rows.mapNotNull(ApiStation::toEntity), rows.size)
        }

    /**
     * The stations with [ids], at most [MAX_IDS_PER_REQUEST], in one form-encoded POST. The server
     * leaves out IDs it does not know and sorts by ID, so only stations asked for are returned, in
     * no particular order.
     */
    suspend fun stationsById(ids: List<String>): List<StationEntity> {
        require(ids.size <= MAX_IDS_PER_REQUEST) { "At most $MAX_IDS_PER_REQUEST IDs" }
        val form = FormBody.Builder().add("uuids", ids.joinToString(",")).build()
        return request(
            what = "stations by ID",
            url = { it.addPathSegments("json/stations/byuuid") },
            form = form,
        ) { body ->
            decode(body, STATIONS).mapNotNull(ApiStation::toEntity).filter { it.id in ids }
        }
    }

    /** The station with [id], or null when the directory no longer has it. */
    suspend fun station(id: String): StationEntity? =
        request(what = "station", url = oneStation(id)) { body ->
            decode(body, STATIONS).mapNotNull(ApiStation::toEntity).firstOrNull { it.id == id }
        }

    /**
     * The fields the app does not store of the station with [id], from the same request as
     * [station], or null when the directory no longer has it.
     */
    suspend fun stationDetails(id: String): RadioBrowserDetails? =
        request(what = "station details", url = oneStation(id)) { body ->
            decode(body, STATION_DETAILS).firstOrNull { it.stationuuid == id }?.toDetails()
        }

    /** The address of the station with [id] alone. */
    private fun oneStation(id: String): (HttpUrl.Builder) -> HttpUrl.Builder = {
        it.addPathSegments("json/stations/byuuid").addQueryParameter("uuids", id)
    }

    /** The languages to store (docs/data.md, reference lists). */
    suspend fun languages(): List<LanguageEntity> =
        request(
            what = "languages",
            url = {
                it.addPathSegments("json/languages")
                    .addQueryParameter("hidebroken", "true")
                    .addQueryParameter("order", "stationcount")
                    .addQueryParameter("reverse", "true")
                    .addQueryParameter("limit", "1000")
            },
        ) { body ->
            decode(body, LANGUAGES).toEntities()
        }

    /** The countries with stations, most stations first (docs/data.md, reference lists). */
    suspend fun countries(): List<CountryEntity> =
        request(
            what = "countries",
            url = {
                it.addPathSegments("json/countries")
                    .addQueryParameter("hidebroken", "true")
                    .addQueryParameter("order", "stationcount")
                    .addQueryParameter("reverse", "true")
                    .addQueryParameter("limit", "1000")
            },
        ) { body ->
            decode(body, COUNTRIES).toEntities()
        }

    /**
     * Reports one play of [stationId] (docs/data.md, play reports), once: a report that failed may
     * have been counted all the same, so it is not tried again. The reply is not read.
     */
    suspend fun reportPlay(stationId: String) {
        request(
            what = "play report",
            url = { it.addPathSegment("json").addPathSegment("url").addPathSegment(stationId) },
            once = true,
        ) {}
    }

    /**
     * Sends the request [url] builds on a server's address, a GET or else a POST of [form], to the
     * current server name and on failure to the next, or to the only one again after a wait, unless
     * it is sent [once], and reads the body with [read]. A failure goes in the debug log as of
     * [what], the kind of request.
     */
    private suspend fun <T> request(
        what: String,
        url: (HttpUrl.Builder) -> HttpUrl.Builder,
        form: FormBody? = null,
        once: Boolean = false,
        read: (InputStream) -> T,
    ): T =
        withContext(dispatcher) {
            if (!isOnline()) {
                DebugLog.add("radio-browser: $what not sent: offline")
                throw OfflineException()
            }
            permits.withPermit {
                var failure: IOException? = null
                var tried: String? = null
                for (name in servers.namesToTry().take(if (once) 1 else 2)) {
                    if (name == tried) delay(ONE_SERVER_WAIT)
                    tried = name
                    val base = HttpUrl.Builder().scheme("https").host(name).port(port)
                    val builder = Request.Builder().url(url(base).build())
                    if (form != null) builder.post(form)
                    try {
                        return@withPermit client
                            .fetch(builder.build()) { readBody(it, read) }
                            .also {
                                servers.succeeded()
                            }
                    } catch (e: RefusedRequestException) {
                        // The server answered: another name would answer the same.
                        DebugLog.add("radio-browser: $what refused by $name: ${failureOf(e)}")
                        throw e
                    } catch (e: IOException) {
                        DebugLog.add("radio-browser: $what failed at $name: ${failureOf(e)}")
                        if (!isOnline()) throw OfflineException()
                        servers.failed(name)
                        failure = e
                    }
                }
                throw checkNotNull(failure)
            }
        }

    private fun <T> readBody(response: Response, read: (InputStream) -> T): T {
        if (response.code in 400..499) throw RefusedRequestException(response.code)
        if (response.code != 200) throw BadResponseException("Status ${response.code}")
        val type = response.body.contentType()
        if (type?.type != "application" || type.subtype != "json") {
            throw BadResponseException("Content type $type")
        }
        return try {
            read(response.body.source().capped(MAX_RESPONSE_BYTES).inputStream())
        } catch (e: IllegalArgumentException) {
            // kotlinx.serialization's SerializationException is an IllegalArgumentException.
            throw BadResponseException("The body does not parse", e)
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun <T> decode(body: InputStream, serializer: KSerializer<T>): T =
        JSON.decodeFromStream(serializer, body)

    private companion object {
        val JSON = Json { ignoreUnknownKeys = true }
        val STATIONS = ListSerializer(ApiStation.serializer())
        val STATION_DETAILS = ListSerializer(ApiStationDetails.serializer())
        val LANGUAGES = ListSerializer(ApiLanguage.serializer())
        val COUNTRIES = ListSerializer(ApiCountry.serializer())
    }
}
