package com.celsoazevedo.radiohz.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.celsoazevedo.radiohz.data.api.ALL_SERVERS
import com.celsoazevedo.radiohz.data.api.RadioBrowserApi
import com.celsoazevedo.radiohz.data.api.ServerDns
import com.celsoazevedo.radiohz.data.api.ServerList
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.model.AlarmChoices
import com.celsoazevedo.radiohz.data.model.BufferBeforePlaying
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.CountryChoice
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.IcecastUpdate
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.KeepTrying
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.data.model.RecordingLimit
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StartPage
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.testing.DamagedTables
import com.celsoazevedo.radiohz.testing.localhost
import com.celsoazevedo.radiohz.testing.stopAndJoin
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.lang.management.ManagementFactory
import java.net.InetAddress
import java.net.UnknownHostException
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.selects.select
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/*
 * Shared helpers for the data layer's tests: an in-memory database, a clock the test moves, the
 * saved radio-browser responses, and a local HTTPS server standing in for radio-browser. None of
 * them reaches the network or looks a name up.
 */

/**
 * The first value of this flow that matches [predicate], collected where the caller runs; fails
 * with [fault] when none has come within 10 seconds on the clock, however a test's virtual time
 * runs. A test whose fault would leave it waiting so names the fault, rather than hanging until the
 * test's own time-out.
 */
suspend fun <T> Flow<T>.firstWithin(fault: String, predicate: suspend (T) -> Boolean): T =
    coroutineScope {
        val found = async { first(predicate) }
        // Dispatchers.Default has no virtual time, so its delay is real.
        val deadline = async(Dispatchers.Default) { delay(10.seconds) }
        select {
            found.onAwait {
                deadline.cancel()
                it
            }
            deadline.onAwait {
                found.cancel()
                throw AssertionError(fault)
            }
        }
    }

/** A clock that moves only when the test moves it. */
class TestTime(var now: Instant = Instant.parse("2026-12-06T12:00:00Z")) {
    fun advance(by: Duration) {
        now += by
    }
}

/**
 * Runs [block] and fails if it took [seconds] or more of this thread's processor time, as work that
 * loops or does far more than its input needs would. Processor time, unlike time on the clock, does
 * not grow when other work loads the machine, so a loose bound holds on any machine.
 */
fun <T> withinProcessorTime(seconds: Double, block: () -> T): T {
    val threads = ManagementFactory.getThreadMXBean()
    val started = threads.currentThreadCpuTime
    val result = block()
    val took = (threads.currentThreadCpuTime - started) / 1e9
    assertTrue("Took $took s of processor time", took < seconds)
    return result
}

/** The app's refresh gate over [database], as a process builds it, on the test's [time]. */
internal fun refreshGate(database: RadioHzDatabase, time: TestTime) =
    RefreshGate(RoomIcecastRepository.keptBackOffs(database.referenceDao())) { time.now }

/**
 * The play reports over [database], as [DataGraph] builds them, on [time]: switched on and online.
 */
internal fun playReports(
    database: RadioHzDatabase,
    api: RadioBrowserApi,
    gate: RefreshGate,
    time: TestTime,
    on: Flow<Boolean> = flowOf(true),
    online: () -> Boolean = { true },
) = PlayReports(database, api, gate, on, online) { time.now }

/**
 * An empty in-memory database with the app's schema. Given [work], the database runs its queries
 * and change tracking in it, so that a test can end them all ([stopAndJoin]) before it closes the
 * database: a query that has started finishes, and none starts after. Given [onStatement], it is
 * told each statement sent to the database, on the thread that sends it. Given [damaged], its
 * tables can be damaged as a test chooses.
 */
fun inMemoryDatabase(
    work: CoroutineScope? = null,
    onStatement: ((String) -> Unit)? = null,
    damaged: DamagedTables? = null,
): RadioHzDatabase =
    Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            RadioHzDatabase::class.java,
        )
        .allowMainThreadQueries()
        .apply { if (damaged != null) openHelperFactory(damaged) }
        .apply { if (work != null) setQueryCoroutineContext(work.coroutineContext) }
        .apply {
            if (onStatement != null) setQueryCallback({ sql, _ -> onStatement(sql) }, Runnable::run)
        }
        .build()

/**
 * Counts, from now on, the rows of [table] that an UPDATE setting [column] writes, by a trigger on
 * the in-memory database's one connection. An UPDATE whose condition matches no row writes nothing
 * and is not counted, as SQLite and Room's change tracking see it.
 */
fun RadioHzDatabase.countWrites(table: String, column: String): () -> Int {
    val db = openHelper.writableDatabase
    val counter = "writes_${table}_$column"
    db.execSQL("CREATE TEMP TABLE $counter (n INTEGER NOT NULL)")
    db.execSQL("INSERT INTO $counter VALUES (0)")
    db.execSQL(
        "CREATE TEMP TRIGGER ${counter}_trigger AFTER UPDATE OF $column ON $table " +
            "BEGIN UPDATE $counter SET n = n + 1; END",
    )
    return {
        db.query("SELECT n FROM $counter").use {
            it.moveToFirst()
            it.getInt(0)
        }
    }
}

/** A saved radio-browser response from app/src/test/resources/radio-browser. */
fun savedResponse(name: String): String =
    checkNotNull(TestTime::class.java.getResource("/radio-browser/$name")) { "No fixture $name" }
        .readText()

/** A stored station with a valid ID made from [n], and a stream address. */
fun stationRow(n: Int, name: String = "Station $n"): StationEntity =
    StationEntity(
        id = testStationId(n),
        name = name,
        url = "https://stream.example/$n",
        urlResolved = "",
        homepage = "",
        favicon = "",
        tags = "",
        countryCode = "",
        state = "",
        codec = "MP3",
        bitrate = 128,
        hls = false,
    )

/** A valid station ID made from [n]. */
fun testStationId(n: Int): String = "00000000-0000-4000-8000-%012d".format(Locale.ROOT, n)

/**
 * Settings with every value other than its default, so that a backup that left one out would show
 * (BackupCoverageTest).
 */
val EVERY_SETTING_CHANGED =
    Settings(
        theme = Theme.Graphite,
        wallpaperColours = true,
        mode = Mode.Light,
        pureBlack = true,
        country = CountryChoice.Chosen(Country("NZ")),
        favouritesSort = FavouritesSort.RecentlyAdded,
        favouritesView = FavouritesView.Grid,
        history = false,
        recording = false,
        continueAfterPause = true,
        alarms = false,
        alarmsTab = true,
        newAlarms = AlarmChoices(20, snoozeLimit = 3, 300, playMinutes = null, vibrate = true),
        startPage = StartPage.History,
        keepHistory = KeepFor.OneMonth,
        keepRecordings = KeepFor.OneYear,
        recordingPlace = RecordingPlace.UsbDrive,
        recordingFolder = "content://com.android.externalstorage.documents/tree/A%3AB",
        recordingConversion = RecordingConversion.AlwaysConvert,
        convertedFormat = ConvertedFormat.Flac,
        opusBitrate = 64,
        aacBitrate = 160,
        recordingLimit = RecordingLimit.SixHours,
        playReports = false,
        icecastDirectory = true,
        icecastUpdate = IcecastUpdate.EveryMonth,
        icecastWifiOnly = true,
        bufferBeforePlaying = BufferBeforePlaying.Longer,
        keepTrying = KeepTrying.UntilStopped,
        songArtwork = true,
        songArtworkWifiOnly = false,
        cast = false,
        castThroughPhone = true,
        castFormat = CastFormat.Flac,
        castAacBitrate = 192,
        castOpusBitrate = 256,
        sleepTimerMinutes = 50,
    )

/** One station in radio-browser's JSON, with the fields the app stores. */
fun stationJson(n: Int, name: String = "Station $n"): String =
    """{"stationuuid":"${testStationId(n)}","name":"$name","url":"https://stream.example/$n",""" +
        """"url_resolved":"https://stream.example/$n","codec":"MP3","bitrate":128,"hls":0}"""

/** A JSON array of the stations made from [numbers]. */
fun stationsJson(numbers: Iterable<Int>): String =
    numbers.joinToString(",", "[", "]") { stationJson(it) }

/**
 * DNS for server discovery that knows only [names]: the addresses of all.api.radio-browser.info are
 * made-up ones, each of which turns back into one of [names]. Nothing is looked up.
 */
internal fun discoveryDns(names: List<String>): ServerDns {
    val addresses =
        names.indices.map { InetAddress.getByAddress(byteArrayOf(10, 0, 0, (it + 1).toByte())) }
    return ServerDns(
        addressesOf = { if (it == ALL_SERVERS) addresses else throw UnknownHostException(it) },
        nameOf = { address -> names[addresses.indexOf(address)] },
    )
}

/**
 * A local HTTPS server standing in for radio-browser. The API clients it makes reach it under the
 * server names in [TestTls.SERVER_NAMES], which the test client factory maps to loopback.
 */
class ApiTestServer : Closeable {
    val server: MockWebServer =
        MockWebServer().apply {
            useHttps(TestTls.shared.serverSockets)
            start()
        }

    /** The app's API client, trusting the test certificate. */
    val client: OkHttpClient =
        testHttpClientFactory(
                TestTls.SERVER_NAMES.associateWith { listOf(localhost) } +
                    ("localhost" to listOf(localhost)),
            )
            .apiClient()
            .newBuilder()
            .sslSocketFactory(TestTls.shared.clientSockets, TestTls.shared.trustManager)
            .build()

    /**
     * An API client for this server. Discovery finds [names], which are tried in the order given:
     * two by default, so that a request that fails is tried on the second at once. With one name it
     * is tried on that name again after `ONE_SERVER_WAIT`, which passes on [dispatcher].
     */
    internal fun api(
        database: RadioHzDatabase,
        time: TestTime,
        online: () -> Boolean = { true },
        names: List<String> = TestTls.SERVER_NAMES.take(2),
        client: OkHttpClient = this.client,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        servers: ServerList =
            ServerList(database.referenceDao(), discoveryDns(names), { time.now }, { it }),
    ): RadioBrowserApi =
        RadioBrowserApi(
            client = client,
            servers = servers,
            isOnline = online,
            port = server.port,
            dispatcher = dispatcher,
        )

    fun enqueue(body: String, code: Int = 200, contentType: String = "application/json") {
        server.enqueue(
            MockResponse.Builder()
                .code(code)
                .addHeader("Content-Type", contentType)
                .body(body)
                .build(),
        )
    }

    fun enqueueSaved(name: String) = enqueue(savedResponse(name))

    /**
     * Answers every request from now on with [response], as a server that always says the same: a
     * request that fails gets the same answer on the next name.
     */
    fun answerEvery(response: MockResponse) {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = response
            }
    }

    /** Answers every request from now on with [body] as JSON. */
    fun answerEvery(body: String) =
        answerEvery(
            MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build(),
        )

    /** The next request the server received, waiting up to 10 seconds. */
    fun takeRequest(): RecordedRequest =
        checkNotNull(server.takeRequest(10, TimeUnit.SECONDS)) { "No request arrived" }

    /** Fails if a request arrived that the test has not taken. */
    fun assertNoMoreRequests() {
        assertNull(server.takeRequest(100, TimeUnit.MILLISECONDS))
    }

    override fun close() = server.close()
}

/** Exports every type a backup can hold, as a backup of everything. */
suspend fun BackupRepository.export(open: () -> OutputStream) =
    export(BackupType.entries.toSet(), open)

/**
 * Reads the file [open] opens, of [size], and imports every type it holds, as an import of
 * everything; gives the reason a file refused is refused.
 */
suspend fun BackupRepository.import(size: Long? = null, open: () -> InputStream): ImportResult =
    when (val read = read(size, open)) {
        is ReadResult.Refused -> read.result
        is ReadResult.Read -> import(read.file, read.file.holds.keys)
    }
