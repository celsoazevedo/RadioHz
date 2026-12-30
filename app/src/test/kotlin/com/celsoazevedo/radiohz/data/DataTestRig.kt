package com.celsoazevedo.radiohz.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.celsoazevedo.radiohz.data.api.ApiCountry
import com.celsoazevedo.radiohz.data.api.ApiLanguage
import com.celsoazevedo.radiohz.data.api.ApiStation
import com.celsoazevedo.radiohz.data.api.IcecastList
import com.celsoazevedo.radiohz.data.api.PAGE_SIZE
import com.celsoazevedo.radiohz.data.api.ServerList
import com.celsoazevedo.radiohz.data.api.storedKey
import com.celsoazevedo.radiohz.data.api.toApiStation
import com.celsoazevedo.radiohz.data.db.CountryEntity
import com.celsoazevedo.radiohz.data.db.IcecastEntryEntity
import com.celsoazevedo.radiohz.data.db.LanguageEntity
import com.celsoazevedo.radiohz.data.db.ListEntity
import com.celsoazevedo.radiohz.data.db.ListEntryEntity
import com.celsoazevedo.radiohz.data.db.RefreshTimeEntity
import com.celsoazevedo.radiohz.data.image.LogoStore
import com.celsoazevedo.radiohz.data.image.OwnLogos
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.plus
import kotlinx.serialization.json.Json
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * The data layer wired as [DataGraph] wires it, over an in-memory database, a test clock and a
 * local server standing in for radio-browser, with ways to arrange what a list shows. The contract
 * tests of each repository (docs/testing.md) build their real repository from one of these, one per
 * test.
 *
 * It is a rule, and closes when the test and the rules inside it have ended: in a test that shows a
 * screen, the outermost rule,
 * `RuleChain.outerRule(rig).around(UiDispatcherReset()).around(compose)`. The screen is then gone
 * and what it left on the main looper has run before the database closes, and closing first ends
 * the work in flight on the database, so that none of it meets a closed one. The view models a test
 * made over it stay, but the main looper, which would run them, does not run again in the test.
 */
class DataTestRig(recordStatements: Boolean = false) : TestRule {
    val time = TestTime(Instant.parse("2026-12-06T18:30:00Z"))

    /** With `recordStatements`, each statement sent to the database, in order, to count reads. */
    val statements = CopyOnWriteArrayList<String>()

    /**
     * With `recordStatements`, run with each statement on the thread that sends it, before it is
     * sent, so that a test can make other work happen between two statements.
     */
    @Volatile var beforeStatement: (String) -> Unit = {}

    /** Runs the database's own work, counting what waits to run or runs ([databaseIdle]). */
    private val databaseDispatcher = CountingDispatcher(Dispatchers.IO)

    /** The database's own work, its queries and change tracking, ended before it closes. */
    private val databaseWork = backgroundWorkScope() + databaseDispatcher
    val database =
        inMemoryDatabase(
            databaseWork,
            if (recordStatements) {
                { sql ->
                    statements += sql
                    beforeStatement(sql)
                }
            } else null,
        )
    val server = ApiTestServer()

    /** The station in use ([DataGraph.stationInUse]). */
    @Volatile var stationInUse: String? = null

    /** The SIM's, network's or phone's country, the one Automatic gives ([phoneCountry]). */
    @Volatile var phoneCountry: Country? = null

    private val scope = backgroundWorkScope()
    private val folder = createTempDirectory("settings").toFile()

    /** Whether the phone is online ([DefaultNetwork]); offline, nothing reaches the server. */
    val online = MutableStateFlow(true)

    /** The refresh gate the repositories share, whose status a test may read. */
    internal val gate = refreshGate(database, time)
    /** The server names requests go to, which Clear cache forgets. */
    internal val servers =
        ServerList(
            database.referenceDao(),
            discoveryDns(TestTls.SERVER_NAMES.take(2)),
            { time.now },
            { it },
        )
    private val api = server.api(database, time, online = { online.value }, servers = servers)
    private val lists = StationLists(database, api, gate, { time.now }) { stationInUse }

    val stations: StationRepository =
        RoomStationRepository(
            database,
            api,
            lists,
            gate,
            playReports(database, api, gate, time),
            scope,
            online,
        )
    private val referenceRepository =
        RoomReferenceRepository(database, api, gate, { time.now }, scope, online)
    val references: ReferenceRepository = referenceRepository
    val favourites: FavouriteRepository =
        RoomFavouriteRepository(database, api, { stationInUse }) { time.now }
    private val historyRepository =
        RoomHistoryRepository(database, scope, { lists.deleteSearches() }) { stationInUse }
    val history: HistoryRepository = historyRepository
    val recordings: RecordingIndex = RoomRecordingIndex(database, { stationInUse })
    val stationEdits: StationEditRepository = RoomStationEditRepository(database)
    val settings: SettingsRepository =
        DataStoreSettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope) {
                folder.resolve("settings.preferences_pb")
            },
            wallpaperAvailable = true,
        ) {
            phoneCountry
        }
    val backup: BackupRepository =
        JsonBackupRepository(
            database,
            settings,
            historyRepository::endSessionsInProgress,
            { folder.resolve("export") },
            OwnLogos({ folder.resolve("own_logos") }),
        ) {
            time.now
        }

    /**
     * Clear cache over these lists, [servers], an Icecast directory's list that is switched off and
     * offline, so never downloaded, and [logos].
     */
    fun cache(logos: LogoStore): CacheRepository {
        val icecast =
            RoomIcecastRepository(
                database,
                IcecastList(testHttpClientFactory().icecastClient(), isOnline = { false }),
                gate,
                settings = flowOf(Settings()),
                online = flowOf(false),
                unmetered = flowOf(false),
                scope,
            ) {
                time.now
            }
        return RoomCacheRepository(lists, referenceRepository, servers, { icecast }) { logos }
    }

    /**
     * What the server answers for each list (by its stored key), for the languages and for the
     * countries.
     */
    private val answers = ConcurrentHashMap<String, Answer>()

    private sealed interface Answer {
        /** Holds the request until the test arranges something else, then answers that. */
        data object Wait : Answer

        data object Fail : Answer

        data class Rows(val json: List<String>) : Answer
    }

    init {
        server.server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val name =
                        when (request.url.encodedPath) {
                            LANGUAGES_PATH -> LANGUAGES
                            COUNTRIES_PATH -> COUNTRIES
                            else -> listKey(request)
                        }
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
                    while (answers[name] == Answer.Wait && System.nanoTime() < deadline) {
                        Thread.sleep(10)
                    }
                    return when (val answer = answers[name]) {
                        is Answer.Rows -> {
                            val offset = request.url.queryParameter("offset")?.toInt() ?: 0
                            val page = answer.json.drop(offset).take(PAGE_SIZE)
                            json(page.joinToString(",", "[", "]"))
                        }
                        else -> MockResponse.Builder().code(500).build()
                    }
                }
            }
    }

    /**
     * Whether none of the database's work waits to run or runs. A screen asks for a read on the
     * main thread and the read runs on a thread of the database's, later on a busy machine; once
     * the main looper is idle and this holds, every read the screen has asked for has reached the
     * database. So a test that counts statements starts counting then (docs/testing.md).
     */
    fun databaseIdle() = databaseDispatcher.idle

    /**
     * Returns once the start-up work of what the rig builds has ended (history's ending of the
     * sessions left in progress), as `awaitStartUpWork` of the app's graph does for a test that
     * writes rows itself (docs/testing.md).
     */
    suspend fun awaitStartUpWork() = historyRepository.awaitStartUpWork()

    suspend fun givenStored(vararg stations: Station) =
        database.stationDao().upsert(stations.map { it.toEntity() })

    /** Puts [station] in the Icecast directory's list, after the entries there, as an entry. */
    suspend fun givenIcecastEntry(station: Station) {
        val count =
            database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM icecast_entries").use {
                it.moveToFirst()
                it.getInt(0)
            }
        database
            .icecastDao()
            .insertEntries(
                listOf(
                    IcecastEntryEntity(
                        position = count,
                        id = station.id,
                        name = station.name,
                        url = station.url,
                        tags = station.tags,
                        codec = station.codec,
                        bitrate = station.bitrate,
                    ),
                ),
            )
    }

    /**
     * Arranges [list] to show [state] when opened: Loading is a first fetch the server holds, Empty
     * a fetch that finds nothing, Showing saved rows (with `refreshFailed`, rows older than 24
     * hours whose refresh fails), Error a first fetch that fails. A refresh of saved rows finds the
     * same rows. Arranging a list again changes only what the server answers when its rows are to
     * be fetched, so they show after a Retry, as on a phone.
     */
    suspend fun givenList(list: ListKey, state: ListState<List<Station>>) {
        val key = storedKey(list)
        val again = answers.containsKey(key)
        val dao = database.stationDao()
        val keepSaved = again && state is ListState.Showing && !state.refreshFailed
        val answer =
            when (state) {
                ListState.Loading -> Answer.Wait
                ListState.Empty -> Answer.Rows(emptyList())
                ListState.Error -> Answer.Fail
                is ListState.Showing ->
                    if (state.refreshFailed) Answer.Fail
                    else
                        Answer.Rows(
                            state.items.map {
                                JSON.encodeToString(
                                    ApiStation.serializer(),
                                    it.toEntity().toApiStation(),
                                )
                            },
                        )
            }
        alone(listOf(key)) {
            if (!keepSaved) {
                dao.list(key)?.let {
                    database.openHelper.writableDatabase.execSQL(
                        "DELETE FROM lists WHERE id = ${it.id}",
                    )
                }
            }
            if (state is ListState.Showing && !keepSaved) {
                val fetchedAt = if (state.refreshFailed) time.now - LIST_FRESHNESS else time.now
                givenStored(*state.items.toTypedArray())
                val id = dao.insertList(ListEntity(0, key, fetchedAt, time.now, nextOffset = null))
                dao.insertEntries(
                    state.items.mapIndexed { i, station -> ListEntryEntity(id, i, station.id) },
                )
            }
            answers[key] = answer
        }
    }

    /**
     * Deletes every list, as Clear cache does. A list fetched after that is held, as one opened for
     * the first time is while it loads, until [givenList] arranges it again.
     */
    suspend fun givenListsDeleted() {
        alone(answers.keys.filter { it !in REFERENCE_LISTS }) {
            lists.deleteAll()
            answers.replaceAll { name, answer ->
                if (name in REFERENCE_LISTS) answer else Answer.Wait
            }
        }
    }

    /** Arranges the languages to show [state] when opened, as [givenList] does for a list. */
    suspend fun givenLanguages(state: ListState<List<Language>>) {
        val dao = database.referenceDao()
        val answer =
            when (state) {
                ListState.Loading -> Answer.Wait
                ListState.Empty -> Answer.Rows(emptyList())
                ListState.Error -> Answer.Fail
                is ListState.Showing ->
                    if (state.refreshFailed) Answer.Fail
                    else
                        Answer.Rows(
                            state.items.map {
                                JSON.encodeToString(
                                    ApiLanguage.serializer(),
                                    ApiLanguage(it.name, it.code, 1),
                                )
                            },
                        )
            }
        alone(listOf(LANGUAGES)) {
            dao.deleteLanguages()
            database.openHelper.writableDatabase.execSQL(
                "DELETE FROM refresh_times WHERE name = '$LANGUAGES'",
            )
            if (state is ListState.Showing) {
                dao.insertLanguages(state.items.map { LanguageEntity(it.code, it.name) })
                val fetchedAt =
                    if (state.refreshFailed) time.now - REFERENCE_FRESHNESS else time.now
                dao.setRefreshTime(RefreshTimeEntity(LANGUAGES, fetchedAt))
            }
            answers[LANGUAGES] = answer
        }
    }

    /**
     * Arranges radio-browser's countries, most stations first, to show [state] when opened, as
     * [givenList] does for a list: arranged to show after a failure, they show after a fetch, as on
     * a phone.
     */
    suspend fun givenCountries(state: ListState<List<Country>>) {
        val dao = database.referenceDao()
        // After a failure, as offline, the countries come as a fetch brings them.
        val keepSaved =
            answers[COUNTRIES] == Answer.Fail && state is ListState.Showing && !state.refreshFailed
        val answer =
            when (state) {
                ListState.Loading -> Answer.Wait
                ListState.Empty -> Answer.Rows(emptyList())
                ListState.Error -> Answer.Fail
                is ListState.Showing ->
                    if (state.refreshFailed) Answer.Fail
                    else
                        Answer.Rows(
                            state.items.map {
                                JSON.encodeToString(ApiCountry.serializer(), ApiCountry(it.code))
                            },
                        )
            }
        alone(listOf(COUNTRIES)) {
            if (!keepSaved) {
                dao.deleteCountries()
                database.openHelper.writableDatabase.execSQL(
                    "DELETE FROM refresh_times WHERE name = '$COUNTRIES'",
                )
            }
            if (state is ListState.Showing && !keepSaved) {
                dao.insertCountries(state.items.map { CountryEntity(it.code) })
                val fetchedAt =
                    if (state.refreshFailed) time.now - REFERENCE_FRESHNESS else time.now
                dao.setRefreshTime(RefreshTimeEntity(COUNTRIES, fetchedAt))
            }
            answers[COUNTRIES] = answer
        }
    }

    /**
     * Runs [arrange], which writes what [names] show and then sets the server's answers for them,
     * with no refresh of any of them running between its writes (docs/testing.md, the rig arranges
     * alone). A refresh on its way, such as one the repository started for an earlier state, ends
     * first; one that starts meanwhile waits for its turn at the gate, and then finds what was
     * arranged. A refresh the server holds keeps its turn, so a name whose answer is to wait is not
     * waited for: what the server holds writes nothing until [arrange] sets another answer, last.
     * Every answer to wait is set here, so no refresh that got another answer is still on its way.
     */
    private suspend fun alone(names: List<String>, arrange: suspend () -> Unit) {
        val name = names.firstOrNull() ?: return arrange()
        val rest = names.drop(1)
        if (answers[name] == Answer.Wait) alone(rest, arrange)
        else gate.exclusive(name) { alone(rest, arrange) }
    }

    /** Records that [stationId] was played at [time], as History does when sound starts. */
    suspend fun givenPlayed(stationId: String, time: Instant) =
        database.favouriteDao().setPlayedAt(stationId, time)

    /** Deletes the stored row of [stationId], as Clear cache does once nothing refers to it. */
    fun givenRowDeleted(stationId: String) =
        database.openHelper.writableDatabase.execSQL(
            "DELETE FROM stations WHERE id = ?",
            arrayOf(stationId),
        )

    override fun apply(base: Statement, description: Description) =
        object : Statement() {
            override fun evaluate() {
                try {
                    base.evaluate()
                } finally {
                    close()
                }
            }
        }

    /**
     * Lets go of requests the server holds, ends the repositories' work and then the database's,
     * which lets a query already running finish and starts no other, and only then closes.
     */
    private fun close() {
        answers.clear()
        scope.stopAndJoin()
        databaseWork.stopAndJoin()
        server.close()
        database.close()
        folder.deleteRecursively()
    }

    /** The stored key of the list a station search asks for: its query before offset and limit. */
    private fun listKey(request: RecordedRequest): String {
        val url = request.url
        return (0 until url.querySize)
            .map { url.queryParameterName(it) to url.queryParameterValue(it) }
            .filter { (name, _) -> name != "offset" && name != "limit" }
            .joinToString("&") { (name, value) -> "$name=$value" }
    }

    private fun json(body: String) =
        MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build()

    private companion object {
        const val LANGUAGES = "languages"
        const val LANGUAGES_PATH = "/json/languages"
        const val COUNTRIES = "countries"
        const val COUNTRIES_PATH = "/json/countries"
        val REFERENCE_LISTS = setOf(LANGUAGES, COUNTRIES)
        val JSON = Json
    }
}

/** [base], counting the blocks given to it that have not finished running. */
private class CountingDispatcher(private val base: CoroutineDispatcher) : CoroutineDispatcher() {
    private val pending = AtomicInteger()

    val idle
        get() = pending.get() == 0

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        pending.incrementAndGet()
        base.dispatch(context) {
            try {
                block.run()
            } finally {
                pending.decrementAndGet()
            }
        }
    }
}
