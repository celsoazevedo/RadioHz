package com.celsoazevedo.radiohz.data

import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.api.storedKey
import com.celsoazevedo.radiohz.data.db.CountryEntity
import com.celsoazevedo.radiohz.data.db.LanguageEntity
import com.celsoazevedo.radiohz.data.db.ListEntity
import com.celsoazevedo.radiohz.data.db.PlayReportEntity
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.RefreshTimeEntity
import com.celsoazevedo.radiohz.data.db.SessionEntity
import com.celsoazevedo.radiohz.data.db.StationEditEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.db.TrackEntity
import com.celsoazevedo.radiohz.data.image.OWN_LOGOS_FOLDER
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * docs/architecture.md, the app graph: every member of the data part is built. Building the graph
 * and opening the app use no network here: with no favourites, the re-check has nothing to ask.
 * Each test stops the graph's background work before it ends.
 */
@RunWith(AndroidJUnit4::class)
class DataGraphTest {
    @get:Rule val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val graph = DataGraph(context)

    @After fun stopTheGraph() = runBlocking { graph.stopBackgroundWork() }

    @Test
    fun everyDataMemberIsBuilt() {
        listOf(
                graph.stations,
                graph.references,
                graph.favourites,
                graph.history,
                graph.recordings,
                graph.settings,
                graph.backup,
                graph.cache,
                graph.stationEdits,
            )
            .forEach(::assertNotNull)
    }

    /**
     * docs/data.md, clear cache: the graph's Clear cache deletes the languages and the countries
     * with stations with the times they were stored, so that each is fetched again when next read.
     */
    @Test
    fun clearCacheDeletesTheLanguagesAndTheCountriesWithStations() = runBlocking {
        // One settings store per file at a time: the class's graph reads it at start-up.
        graph.stopBackgroundWork()
        val database = Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build()
        val graph =
            DataGraph(
                context,
                database,
                testHttpClientFactory(),
                { it.apiClient() },
                discoveryDns(emptyList()),
                443,
            )
        try {
            val dao = database.referenceDao()
            dao.insertLanguages(listOf(LanguageEntity("pt", "portuguese")))
            dao.insertCountries(listOf(CountryEntity("PT")))
            for (name in listOf("languages", "countries")) {
                dao.setRefreshTime(RefreshTimeEntity(name, Instant.now()))
            }

            // Not a cache: the stations to report stay (docs/data.md, play reports).
            givenAReportDue(database)
            val reports = database.playReportDao().reports()
            val turn = dao.refreshTime("play_reports")

            graph.cache.clear()

            assertEquals(reports, database.playReportDao().reports())
            assertEquals(turn, dao.refreshTime("play_reports"))
            assertEquals(emptyList<LanguageEntity>(), dao.languages().first())
            assertEquals(emptyList<CountryEntity>(), dao.countries().first())
            assertNull(dao.refreshTime("languages"))
            assertNull(dao.refreshTime("countries"))
        } finally {
            graph.stopBackgroundWork()
            database.close()
        }
    }

    /**
     * docs/data.md, history: the graph's Delete history of listening history deletes the stored
     * searches, their text with them, and leaves the other lists.
     */
    @Test
    fun deletingListeningHistoryDeletesTheStoredSearches() = runBlocking {
        // One settings store per file at a time: the class's graph reads it at start-up.
        graph.stopBackgroundWork()
        val database = Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build()
        val graph =
            DataGraph(
                context,
                database,
                testHttpClientFactory(),
                { it.apiClient() },
                discoveryDns(emptyList()),
                443,
            )
        try {
            graph.awaitStartUpWork()
            val dao = database.stationDao()
            val search = storedKey(ListKey.Search(text = "jazz"))
            val section = storedKey(ListKey.PopularWorldwide)
            for (key in listOf(search, section)) {
                dao.insertList(ListEntity(0, key, Instant.now(), Instant.now(), null))
            }

            graph.history.clearSessions()

            assertNull(dao.list(search))
            assertNotNull(dao.list(section))
        } finally {
            graph.stopBackgroundWork()
            database.close()
        }
    }

    /**
     * docs/data.md, logos of stations the user added: at start the logos from the phone that no
     * station the user added and no edit of the user's names are removed; those an edit names stay.
     */
    @Test
    fun theLogosFromThePhoneThatEditsNameAreKeptAtStart() = runBlocking {
        // One settings store per file at a time: the class's graph reads it at start-up.
        graph.stopBackgroundWork()
        val logos = File(context.filesDir, OWN_LOGOS_FOLDER).apply { mkdirs() }
        val (mine, edited, unused) =
            listOf("a", "b", "c").map { File(logos, it.repeat(64) + ".webp") }
        listOf(mine, edited, unused).forEach { it.writeText("an image") }
        val database = Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build()
        database
            .stationDao()
            .upsert(
                listOf(
                    stationRow(1)
                        .copy(source = StoredSource.OWN, favicon = "own-logo:" + "a".repeat(64)),
                    stationRow(2),
                ),
            )
        database
            .stationDao()
            .upsertEdit(
                StationEditEntity(testStationId(2), null, "own-logo:" + "b".repeat(64), null),
            )
        val graph =
            DataGraph(
                context,
                database,
                testHttpClientFactory(),
                { it.apiClient() },
                discoveryDns(emptyList()),
                443,
            )
        try {
            graph.awaitStartUpWork()

            assertTrue(mine.exists())
            assertTrue(edited.exists())
            assertFalse(unused.exists())
        } finally {
            graph.stopBackgroundWork()
            database.close()
            logos.deleteRecursively()
        }
    }

    /**
     * docs/data.md, what is stored: a damaged settings file, as a device transfer can leave, gives
     * the defaults instead of an error that would stop the app drawing.
     */
    @Test
    fun aDamagedSettingsFileGivesTheDefaults() = runTest {
        // One settings store per file at a time: the class's graph reads it at start-up.
        graph.stopBackgroundWork()
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.preferencesDataStoreFile(DataGraph.SETTINGS_STORE).apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(0x0a, 0x7f, 0x01, 0x02))
        }
        val graph = DataGraph(context)

        assertEquals(Settings(), graph.settings.settings.first())

        graph.stopBackgroundWork()
    }

    /**
     * docs/data.md, export: a temporary file left by a process that ended during an export or an
     * import is removed when the app starts, and nothing else in the cache folder is.
     */
    @Test
    fun aTransferLeftByAnEndedProcessIsRemovedAtStart() = runTest {
        // One settings store per file at a time: the class's graph reads it at start-up.
        graph.stopBackgroundWork()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val left = File(context.cacheDir, "backup_transfer/left.json")
        val other = File(context.cacheDir, "other.json")
        left.parentFile?.mkdirs()
        left.writeText("[")
        other.writeText("[")
        val graph = DataGraph(context)

        val removed =
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(10_000) {
                    while (left.exists()) delay(10)
                    true
                }
            }

        assertEquals(true, removed)
        assertTrue(other.exists())
        graph.stopBackgroundWork()
    }

    /**
     * docs/testing.md, the start-up work: a test that stores rows first waits for it, which returns
     * only once each job of it has ended, so that none deletes or changes a row the test then
     * stores. Each of these tests holds one job while the others end, at a point that holds none of
     * the others ([StartUpRig]), so that a wait that skips that job returns while it is held.
     *
     * Ending the sessions left in progress is held by none: it is one database transaction from its
     * first step, and Room runs the transactions and writes of the start-up work one at a time, so
     * holding it would hold the pruning and the logo store's pass behind it.
     */
    @Test fun awaitingTheStartUpWorkWaitsForThePruning() = assertTheWaitHolds(StartUpJob.PRUNING)

    @Test
    fun awaitingTheStartUpWorkWaitsForAnExportsLeftovers() =
        assertTheWaitHolds(StartUpJob.EXPORT_LEFTOVERS)

    @Test
    fun awaitingTheStartUpWorkWaitsForTheLogoStoresPass() = assertTheWaitHolds(StartUpJob.LOGO_PASS)

    /**
     * docs/data.md, retention: at start-up, for each period, the sessions that ended before it and
     * the tracks heard before it are deleted, and those after it kept; Forever deletes nothing.
     */
    @Test
    fun keepHistoryDeletesWhatIsOlderAtStartForEachPeriod() = runBlocking {
        graph.stopBackgroundWork()
        for (keep in KeepFor.entries) {
            val (old, recent) = givenHistory(keep, history = true)

            val started = DataGraph(context)
            started.awaitStartUpWork()

            val expected = if (keep == KeepFor.Forever) listOf(old, recent) else listOf(recent)
            assertEquals("$keep", expected.sorted(), started.history.endedSessionIds().sorted())
            assertEquals("$keep", expected.size, started.history.trackIds(null).size)
            started.stopBackgroundWork()
        }
    }

    /** docs/data.md, retention: Keep history deletes what is older while History is off too. */
    @Test
    fun keepHistoryDeletesWhatIsOlderWhileHistoryIsOff() = runBlocking {
        graph.stopBackgroundWork()
        val (_, recent) = givenHistory(KeepFor.OneMonth, history = false)

        val started = DataGraph(context)
        started.awaitStartUpWork()

        assertEquals(listOf(recent), started.history.endedSessionIds())
        assertEquals(1, started.history.trackIds(null).size)
        started.stopBackgroundWork()
    }

    /**
     * A new database with a session, and its track, that ended a day before [keep]'s cutoff, and
     * one that ended a day after it (for Forever, 20 and 19 years ago), and the settings with
     * [keep] and [history]. Returns the two sessions' IDs, the older first.
     */
    private suspend fun givenHistory(keep: KeepFor, history: Boolean): Pair<Long, Long> {
        context.deleteDatabase(RadioHzDatabase.FILE_NAME)
        DataGraph(context).run {
            settings.update { it.copy(keepHistory = keep, history = history) }
            awaitStartUpWork()
            stopBackgroundWork()
        }
        val cutoff = keep.cutoff(PhoneClock) ?: Instant.now().minus(Duration.ofDays(7300))
        val database = RadioHzDatabase.build(context, {})
        val dao = database.historyDao()
        val station = stationRow(1)
        database.stationDao().upsert(listOf(station))
        val ids =
            listOf(cutoff.minus(Duration.ofDays(1)), cutoff.plus(Duration.ofDays(1))).map { end ->
                val start = end.minus(Duration.ofHours(1))
                val id = dao.insertSession(SessionEntity(0, station.id, start, end, end, true))
                dao.insertTrack(TrackEntity(0, station.id, id, start, "Song", null, null))
                id
            }
        database.close()
        return ids[0] to ids[1]
    }

    @Test
    fun openingTheAppTwiceIsSafe() {
        graph.onAppOpened()
        graph.onAppOpened()
    }

    /**
     * docs/data.md, play reports: the graph's list is sent each time the app's screen comes to the
     * front when it is due, not only the first in the process, and waits for the favourites
     * re-check; switching play reports off empties it, and nothing goes on it.
     */
    @Test
    fun thePlayReportsAreSentAsTheAppIsShownAfterTheRecheck() = runBlocking {
        // One settings store per file at a time: the class's graph reads it at start-up.
        graph.stopBackgroundWork()
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        shadowOf(connectivity)
            .setNetworkCapabilities(connectivity.activeNetwork, networkCapabilities(true))
        val server = ApiTestServer()
        // What the server did, in order. It holds the re-check's answer until a report comes, or
        // long enough for one to come, were it not waiting for the re-check.
        val order = CopyOnWriteArrayList<String>()
        val reported = CountDownLatch(1)
        server.server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if ("byuuid" in request.target) {
                        reported.await(MOMENTS_MS, MILLISECONDS)
                        order += "re-check answered"
                    } else {
                        order += "report"
                        reported.countDown()
                    }
                    return MockResponse.Builder()
                        .addHeader("Content-Type", "application/json")
                        .body("[]")
                        .build()
                }
            }
        val database = Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build()
        val graph =
            DataGraph(
                context,
                database,
                testHttpClientFactory(),
                { server.client },
                discoveryDns(TestTls.SERVER_NAMES.take(2)),
                server.server.port,
            )
        try {
            graph.awaitStartUpWork()
            database.stationDao().upsert(listOf(stationRow(1)))
            graph.favourites.add(testStationId(1))
            givenAReportDue(database)

            graph.onAppOpened()
            graph.onAppShown()
            assertTrue("byuuid" in server.takeRequest().target)
            assertEquals("/json/url/${testStationId(1)}", server.takeRequest().target)
            assertEquals(listOf("re-check answered", "report"), order)
            // The turn is the end of the batch, before which the next would find nothing due.
            database.referenceDao().refreshTimeFlow("play_reports").first {
                checkNotNull(it) > Instant.now() - Duration.ofDays(1)
            }

            givenAReportDue(database)
            graph.onAppShown()
            assertEquals("/json/url/${testStationId(1)}", server.takeRequest().target)

            givenAReportDue(database)
            graph.settings.update { it.copy(playReports = false) }
            database.referenceDao().refreshTimeFlow("play_reports").first { it == null }
            assertEquals(emptyList<PlayReportEntity>(), database.playReportDao().reports())
            graph.onAppShown()
            server.assertNoMoreRequests()
        } finally {
            graph.stopBackgroundWork()
            server.close()
            database.close()
        }
    }

    /** A station on the list to report, made ready two days ago. */
    private suspend fun givenAReportDue(database: RadioHzDatabase) {
        database.playReportDao().add(PlayReportEntity(testStationId(1), ready = true))
        val at = Instant.now() - Duration.ofDays(2)
        database.referenceDao().setRefreshTime(RefreshTimeEntity("play_reports", at))
    }

    /**
     * Holds [held] while the other jobs end, then checks that awaitStartUpWork has not returned,
     * and that once [held] is let go it returns only after [held] has ended.
     */
    private fun assertTheWaitHolds(held: StartUpJob) = runBlocking {
        // One settings store per file at a time: the class's graph reads it at start-up.
        graph.stopBackgroundWork()
        val rig = StartUpRig(held, folder)
        try {
            assertTrue(
                "${held.shown} never reached its hold",
                rig.reached.await(LIMIT_MS, MILLISECONDS),
            )
            val waiting = launch(Dispatchers.IO) { rig.graph.awaitStartUpWork() }
            (StartUpJob.entries - held).forEach { other ->
                assertTrue(
                    "${other.shown} did not end while ${held.shown} was held",
                    rig.endsSoon(other),
                )
            }
            assertNotNull(
                "ending the sessions left in progress did not end while ${held.shown} was held",
                withTimeoutOrNull(LIMIT_MS) {
                    (rig.graph.history as RoomHistoryRepository).awaitStartUpWork()
                },
            )

            // Every other job has ended, so a wait that skips this one returns within moments.
            assertNull(
                "awaitStartUpWork returned while ${held.shown} was held",
                withTimeoutOrNull(MOMENTS_MS) { waiting.join() },
            )
            rig.release.countDown()
            assertNotNull(
                "awaitStartUpWork did not return once ${held.shown} was let go",
                withTimeoutOrNull(LIMIT_MS) { waiting.join() },
            )
            assertTrue("awaitStartUpWork returned before ${held.shown} had ended", rig.ended(held))
        } finally {
            rig.stop()
        }
    }
}

/** A job of the start-up work that a test can hold, as it reads in an assertion. */
private enum class StartUpJob(val shown: String) {
    PRUNING("the pruning of old lists"),
    EXPORT_LEFTOVERS("removing an export's leftovers"),
    LOGO_PASS("the logo store's pass"),
}

/**
 * A data graph on an in-memory database, with work for each job of its start-up work: a station
 * nothing refers to for the pruning, an export's leftover file, and a file in the logo folder that
 * no record names. Its [held] job stops at a point of its own, counts down [reached] and waits for
 * [release], holding neither the database nor another job:
 * - the pruning where the API client is built, before its transaction: building the lists it prunes
 *   builds the API, which takes its client then;
 * - removing an export's leftovers where it reads the cache folder, before it removes anything;
 * - the logo store's pass where it reads the logo folder, after its writes and before it removes
 *   the files no record names.
 */
private class StartUpRig(private val held: StartUpJob, folder: TemporaryFolder) {
    val reached = CountDownLatch(1)
    val release = CountDownLatch(1)

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val cache = folder.newFolder()
    private val noBackup = folder.newFolder()
    private val leftover = File(cache, "backup_transfer/left.json").apply { createWithParent() }
    private val unnamedLogo = File(noBackup, "logos/unnamed.webp").apply { createWithParent() }

    private val database =
        Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build().apply {
            runBlocking { stationDao().upsert(listOf(stationRow(1))) }
        }

    val graph =
        DataGraph(
            object : ContextWrapper(context) {
                override fun getCacheDir(): File = cache.also { hold(StartUpJob.EXPORT_LEFTOVERS) }

                override fun getNoBackupFilesDir(): File = noBackup.also {
                    hold(StartUpJob.LOGO_PASS)
                }
            },
            database,
            testHttpClientFactory(),
            { factory -> factory.apiClient().also { hold(StartUpJob.PRUNING) } },
            discoveryDns(emptyList()),
            443,
        )

    /** Whether [job] has done its work. */
    suspend fun ended(job: StartUpJob): Boolean =
        when (job) {
            StartUpJob.PRUNING -> database.stationDao().station(testStationId(1)).first() == null
            StartUpJob.EXPORT_LEFTOVERS -> !leftover.exists()
            StartUpJob.LOGO_PASS -> !unnamedLogo.exists()
        }

    /** Whether [job] does its work within the limit. */
    suspend fun endsSoon(job: StartUpJob): Boolean =
        withTimeoutOrNull(LIMIT_MS) {
            while (!ended(job)) delay(10)
            true
        } == true

    /** Lets the held job go, stops the graph's work and closes the database. */
    suspend fun stop() {
        release.countDown()
        graph.stopBackgroundWork()
        database.close()
    }

    /**
     * Stops here until [release] when [job] is the one held; the limit only frees a lost thread.
     */
    private fun hold(job: StartUpJob) {
        if (job != held) return
        reached.countDown()
        release.await(HOLD_LIMIT_MS, MILLISECONDS)
    }

    private fun File.createWithParent() {
        parentFile!!.mkdirs()
        writeText("[")
    }
}

/**
 * A whole test of the wait takes about 2 seconds when it runs first, and half a second after, most
 * of it the wait that passes once its time is up; this limit only ends a test that hangs.
 */
private const val LIMIT_MS = 20_000L

/**
 * How long a wait that skips the held job is given to return once every other job has ended, which
 * it does as soon as its thread runs: a wait that passes once its time is up.
 */
private const val MOMENTS_MS = 500L

/**
 * Longer than a whole test at its limits, so that a held job is let go by the test, or once it has
 * hung.
 */
private const val HOLD_LIMIT_MS = 120_000L
