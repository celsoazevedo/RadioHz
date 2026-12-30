package com.celsoazevedo.radiohz.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.db.PlayReportEntity
import com.celsoazevedo.radiohz.data.db.RefreshTimeEntity
import com.celsoazevedo.radiohz.testing.DebugLogLines
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/data.md, play reports: what puts a station on the list, when the list is sent, and what a
 * failure, the switch and Delete history do to it. When a listen counts is in ListeningHistoryTest.
 */
@RunWith(AndroidJUnit4::class)
class PlayReportsTest {
    @get:Rule val log = DebugLogLines(fromTheStart = true)

    private val database = inMemoryDatabase()
    private val dao = database.playReportDao()
    private val references = database.referenceDao()
    private val time = TestTime()
    private val server = ApiTestServer()
    private val scope = backgroundWorkScope()
    private val on = MutableStateFlow(true)
    private var online = true
    private val reports = process()

    /** The play reports as a process builds them, its back-off with it. */
    private fun process() =
        playReports(
            database,
            server.api(database, time, online = { online }),
            refreshGate(database, time),
            time,
            on,
            { online },
        )

    @After
    fun close() {
        scope.stopAndJoin()
        server.close()
        database.close()
    }

    /** The paths asked for since the last call, in order. */
    private fun asked() = buildList {
        while (server.server.requestCount > taken) {
            add(server.takeRequest().target)
            taken++
        }
    }

    private var taken = 0

    private fun paths(vararg stations: Int) = stations.map { "/json/url/${testStationId(it)}" }

    private fun ids(vararg stations: Int) = stations.map(::testStationId)

    /** The stations on the list that wait. */
    private suspend fun waiting() = dao.reports().filterNot { it.ready }.map { it.stationId }

    /** The stations on the list that are ready. */
    private suspend fun ready() = dao.reports().filter { it.ready }.map { it.stationId }

    private suspend fun turn() = references.refreshTime("play_reports")

    /** Lists [stations], and makes the turn that has them ready, a day before now. */
    private suspend fun givenDue(vararg stations: Int) {
        for (n in stations) reports.add(testStationId(n))
        references.setRefreshTime(RefreshTimeEntity("play_reports", time.now))
        dao.makeReady()
        time.advance(DAY)
    }

    /** Answers each request with [answer]'s status for its station. */
    private fun answer(answer: (Int) -> Int = { 200 }) {
        server.server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val station = request.target.takeLast(12).toInt()
                    return MockResponse.Builder()
                        .code(answer(station))
                        .addHeader("Content-Type", "application/json")
                        .body("{}")
                        .build()
                }
            }
    }

    /**
     * A station listed waits for a turn, is ready from it, and is sent with the others that are, by
     * their IDs, a day after it at the earliest; the batch makes the next turn.
     */
    @Test
    fun aStationIsSentADayAfterTheTurnThatMadeItReady() = runTest {
        answer()
        for (n in listOf(3, 1, 3)) reports.add(testStationId(n))
        assertEquals(emptyList<String>(), ready())
        reports.sendIfDue()
        assertEquals(ids(1, 3), ready())
        assertEquals(time.now, turn())

        time.advance(DAY - Duration.ofMillis(1))
        reports.add(testStationId(2))
        reports.sendIfDue()
        assertEquals(emptyList<String>(), asked())
        assertEquals(ids(1, 3), ready())

        time.advance(Duration.ofMillis(1))
        reports.sendIfDue()
        assertEquals(paths(1, 3), asked())
        assertEquals(ids(2), ready())
        assertEquals(time.now, turn())
        assertEquals(
            listOf(
                "radio-browser: play reports listed, 1 waiting, 0 ready",
                "radio-browser: play reports listed, 2 waiting, 0 ready",
                "radio-browser: play reports listed, 2 waiting, 0 ready",
                "radio-browser: play reports made ready, 2 stations",
                "radio-browser: play reports listed, 1 waiting, 2 ready",
                "radio-browser: play reports sent, 2 of 2",
                "radio-browser: play reports made ready, 1 station",
            ),
            log.lines("radio-browser: play reports"),
        )
    }

    /** With nothing listed there is no turn; a batch makes one though nothing waits. */
    @Test
    fun anEmptyListMakesNoTurnAndABatchAlwaysDoes() = runTest {
        answer()
        reports.sendIfDue()
        assertNull(turn())

        givenDue(1)
        reports.sendIfDue()

        assertEquals(emptyList<PlayReportEntity>(), dao.reports())
        assertEquals(time.now, turn())
    }

    /**
     * Someone who opens the app and plays the same station every day for a week. The first play is
     * listed on day 1 and made ready on day 2; from day 3 on it is reported once a day, each time
     * for the play of two days before.
     */
    @Test
    fun aStationPlayedEveryDayIsReportedEveryDayFromTheThird() = runTest {
        answer()
        val days = buildMap {
            for (day in 1..7) {
                reports.sendIfDue()
                put(day, asked())
                reports.add(testStationId(1))
                assertEquals("Day $day", ids(1), waiting())
                assertEquals("Day $day", if (day > 1) ids(1) else emptyList(), ready())
                time.advance(DAY)
            }
        }

        assertEquals((1..7).associateWith { if (it < 3) emptyList() else paths(1) }, days)
    }

    /**
     * A turn finds no ready report left, so none of the same station to run into. Were there one,
     * the one made ready takes its place, which only has the station wait longer.
     */
    @Test
    fun aReportMadeReadyTakesThePlaceOfAReadyOneOfItsStation() = runTest {
        dao.add(PlayReportEntity(testStationId(1), ready = true))
        dao.add(PlayReportEntity(testStationId(1)))

        assertEquals(1, dao.makeReady())

        assertEquals(listOf(PlayReportEntity(testStationId(1), ready = true)), dao.reports())
    }

    // The cases in which a list with one time for all its stations sent one too soon.

    /** Someone who listens at the same time each day: today's station does not go as it plays. */
    @Test
    fun aStationListedWhenABatchIsNearlyDueIsNotInIt() = runTest {
        answer()
        reports.add(testStationId(1))
        reports.sendIfDue()
        time.advance(DAY - Duration.ofMinutes(1))
        reports.add(testStationId(2))
        time.advance(Duration.ofMinutes(1))

        reports.sendIfDue()
        assertEquals(paths(1), asked())

        time.advance(DAY - Duration.ofMillis(1))
        reports.sendIfDue()
        assertEquals(emptyList<String>(), asked())
        time.advance(Duration.ofMillis(1))
        reports.sendIfDue()
        assertEquals(paths(2), asked())
    }

    /** After a batch that failed, a station played, new or sent already, waits for its own day. */
    @Test
    fun aStationListedAfterAFailedBatchDoesNotGoWithTheRest() = runTest {
        var failing = true
        answer { if (failing && it == 2) 503 else 200 }
        givenDue(1, 2, 3)
        reports.sendIfDue()
        assertEquals(paths(1, 2), asked())
        failing = false

        for (n in listOf(1, 4)) reports.add(testStationId(n))
        time.advance(FIRST_BACK_OFF)
        reports.sendIfDue()
        assertEquals(paths(3), asked())

        time.advance(DAY - Duration.ofMillis(1))
        reports.sendIfDue()
        assertEquals(emptyList<String>(), asked())
        time.advance(Duration.ofMillis(1))
        reports.sendIfDue()
        assertEquals(paths(1, 4), asked())
    }

    /** A list emptied and started again while a batch runs: the batch takes nothing of the new. */
    @Test
    fun aStationListedAgainWhileABatchRunsIsNotInIt() = runTest {
        answer {
            if (it == 1) {
                runBlocking {
                    database.clearPlayReports()
                    reports.add(testStationId(2))
                }
            }
            200
        }
        givenDue(1, 2, 3)

        reports.sendIfDue()

        assertEquals(paths(1), asked())
        assertEquals(ids(2), waiting())
        assertEquals(emptyList<String>(), ready())
    }

    /**
     * The guarantee: whatever the order of plays, unlocks, failures, the network going, Delete
     * history, the switch and new processes, some in the middle of a batch, with the clock going
     * forward, no station is sent within a day of the play that listed that report of it, and no
     * two batches start within a day of each other. A batch that stopped with stations ready and
     * the one that sends them are one.
     */
    @Test
    fun noStationIsSentWithinADayOfBeingListedNorTwoBatchesWithinADay() = runBlocking {
        val clearing = scope.launch { reports.clearWhileOff() }
        val history = RoomHistoryRepository(database, scope) { null }
        var sent = 0
        var batches = 0
        for (seed in 1..SEEDS) {
            val random = Random(seed)
            val steps = mutableListOf<String>()
            // When the play was made that listed each station's report, waiting and ready.
            val waitingFrom = mutableMapOf<String, Instant>()
            val readyFrom = mutableMapOf<String, Instant>()
            val requests = CopyOnWriteArrayList<Pair<String, Instant>>()
            var lastBatch: Instant? = null
            var unfinished = false
            var process = process()
            var batch: Job? = null

            suspend fun play() {
                val station = testStationId(random.nextInt(1, 7))
                if (station !in waiting()) waitingFrom[station] = time.now
                process.add(station)
                steps += "${time.now} play $station"
            }

            suspend fun empty() {
                if (random.nextBoolean()) {
                    history.clearSessions()
                } else {
                    on.value = false
                    withTimeout(10_000) {
                        while (dao.reports().isNotEmpty() || turn() != null) delay(1)
                    }
                    on.value = true
                }
                waitingFrom.clear()
                readyFrom.clear()
                unfinished = false
                steps += "${time.now} emptied"
            }

            server.server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val station = request.target.substringAfterLast('/')
                        requests += station to time.now
                        val listed = readyFrom[station]
                        steps += "${time.now} sent $station"
                        time.advance(Duration.ofSeconds(random.nextLong(20)))
                        when (random.nextInt(12)) {
                            0,
                            1 -> runBlocking { play() }
                            2 ->
                                runBlocking {
                                    empty()
                                    repeat(random.nextInt(4)) { play() }
                                }
                            3 -> online = false
                            4 -> {
                                batch?.cancel()
                                process = process()
                                steps += "${time.now} ended"
                            }
                        }
                        val at = requests.last().second
                        // A report with no play a turn has made ready was sent out of turn.
                        if (listed == null || Duration.between(listed, at) < DAY) {
                            tooSoon += "Seed $seed, $station listed $listed: $steps"
                        }
                        val status = if (random.nextInt(5) > 0) 200 else STATUSES.random(random)
                        return MockResponse.Builder()
                            .code(status)
                            .addHeader("Content-Type", "application/json")
                            .body("{}")
                            .build()
                    }
                }

            repeat(STEPS) {
                time.advance(Duration.ofMinutes(random.nextLong(1, 60 * 14)))
                when (random.nextInt(12)) {
                    in 0..4 -> play()
                    5 -> if (random.nextInt(3) == 0) empty()
                    6 -> process = process()
                    else -> {
                        online = random.nextInt(8) > 0
                        steps += "${time.now} shown"
                        requests.clear()
                        // Before the batch, which may itself empty the list.
                        val continues = unfinished
                        val before = turn()
                        val shown = process
                        val job = scope.launch(start = CoroutineStart.LAZY) { shown.sendIfDue() }
                        batch = job
                        job.join()
                        if (turn() != null && turn() != before) {
                            readyFrom.clear()
                            readyFrom += waitingFrom
                            waitingFrom.clear()
                        }
                        val start = requests.firstOrNull()?.second
                        if (start != null) {
                            val since = lastBatch
                            if (!continues) {
                                batches++
                                if (since != null && Duration.between(since, start) < DAY) {
                                    tooSoon += "Seed $seed, a batch at $since: $steps"
                                }
                                lastBatch = start
                            }
                            unfinished = ready().isNotEmpty() && turn() != time.now
                            sent += requests.size
                        }
                    }
                }
            }
            assertEquals(emptyList<String>(), tooSoon)
            online = true
            database.clearPlayReports()
            time.advance(DAY.multipliedBy(2))
        }
        clearing.cancel()
        // Enough went for the days to be tried, not a list that never sends.
        assertTrue("$sent sent in $batches batches", sent > 3 * SEEDS && batches > 2 * SEEDS)
    }

    private val tooSoon = CopyOnWriteArrayList<String>()

    /**
     * A failure ends the batch with no turn: the station tried is not tried again, the others stay
     * ready and wait out the back-off, the one that waits goes on waiting, and once the rest has
     * gone the turn is made.
     */
    @Test
    fun aFailureKeepsTheStationsNotTriedForLater() = runTest {
        for (status in listOf(503, 429)) {
            answer { if (it == 2) status else 200 }
            givenDue(1, 2, 3, 4)
            val turn = turn()
            reports.add(testStationId(5))

            reports.sendIfDue()
            assertEquals(paths(1, 2), asked())
            assertEquals(ids(3, 4), ready())
            assertEquals(ids(5), waiting())
            assertEquals(turn, turn())
            assertEquals(
                "radio-browser: play reports ended early, 1 of 4 sent: status $status",
                log.lines().last(),
            )

            time.advance(FIRST_BACK_OFF - Duration.ofMillis(1))
            reports.sendIfDue()
            assertEquals(emptyList<String>(), asked())

            time.advance(Duration.ofMillis(1))
            reports.sendIfDue()
            assertEquals(paths(3, 4), asked())
            assertEquals(ids(5), ready())
            assertEquals(time.now, turn())
            database.clearPlayReports()
        }
    }

    /** The batch's last station failing leaves none ready; the turn comes after the back-off. */
    @Test
    fun aFailureOfTheLastStationMakesNoTurnUntilTheBackOffEnds() = runTest {
        answer { 503 }
        givenDue(1)
        val turn = turn()
        reports.add(testStationId(2))
        reports.sendIfDue()
        reports.sendIfDue()
        assertEquals(emptyList<String>(), ready())
        assertEquals(turn, turn())

        time.advance(FIRST_BACK_OFF)
        reports.sendIfDue()

        assertEquals(paths(1), asked())
        assertEquals(ids(2), ready())
        assertEquals(time.now, turn())
    }

    /** A 4xx but 429 is the server's answer, as for a station that has left the directory. */
    @Test
    fun aRefusedReportDoesNotEndTheBatch() = runTest {
        answer { if (it == 1) 404 else 200 }
        givenDue(1, 2)

        reports.sendIfDue()

        assertEquals(paths(1, 2), asked())
        assertEquals(emptyList<PlayReportEntity>(), dao.reports())
    }

    /**
     * Offline there is no batch and no turn; the network going in the middle of a batch ends it,
     * and the stations not yet tried go the next time, with no back-off.
     */
    @Test
    fun offlineNothingLeavesTheListAndThereIsNoBackOff() = runTest {
        answer {
            if (it == 1) online = false
            200
        }
        givenDue(1, 2)
        val turn = turn()
        online = false
        reports.sendIfDue()
        assertEquals(ids(1, 2), ready())

        online = true
        reports.sendIfDue()
        assertEquals(paths(1), asked())
        assertEquals(ids(2), ready())
        assertEquals(turn, turn())

        online = true
        reports.sendIfDue()
        assertEquals(paths(2), asked())
    }

    /** Off, nothing is put on the list or sent; going off empties it at once, with its time. */
    @Test
    fun switchedOffTheListIsEmptiedAndStaysEmpty() = runTest {
        answer()
        givenDue(1)
        val clearing = scope.launch { reports.clearWhileOff() }

        on.value = false
        reports.sendIfDue()
        references.refreshTimeFlow("play_reports").first { it == null }
        assertEquals(emptyList<PlayReportEntity>(), dao.reports())
        reports.add(testStationId(2))
        assertEquals(emptyList<PlayReportEntity>(), dao.reports())

        on.value = true
        reports.sendIfDue()
        assertEquals(emptyList<String>(), asked())
        clearing.cancel()
    }

    /** Switched off, or the history deleted, in the middle of a batch: nothing more is sent. */
    @Test
    fun aListEmptiedWhileItIsSentEndsTheBatch() = runTest {
        val endings =
            listOf<suspend () -> Unit>(
                { on.value = false },
                { RoomHistoryRepository(database, scope) { null }.clearSessions() },
            )
        for (end in endings) {
            on.value = true
            answer {
                runBlocking { end() }
                200
            }
            givenDue(1, 2, 3)

            reports.sendIfDue()

            assertEquals(paths(1), asked())
            assertEquals(
                "radio-browser: play reports ended early, 1 of 3 sent: the list was emptied",
                log.lines().last(),
            )
            database.clearPlayReports()
        }
    }

    /**
     * Asked for again while a batch runs, as when the screen comes to the front again, the list is
     * sent once, one request at a time.
     */
    @Test
    fun oneRequestIsOnItsWayAtATime() = runTest {
        val underWay = AtomicInteger()
        val most = AtomicInteger()
        answer {
            most.accumulateAndGet(underWay.incrementAndGet(), ::maxOf)
            // Long enough for a second batch, were there one, to send its request meanwhile.
            Thread.sleep(50)
            underWay.decrementAndGet()
            200
        }
        givenDue(1, 2, 3, 4, 5, 6)

        List(4) { scope.launch { reports.sendIfDue() } }.joinAll()

        assertEquals(paths(1, 2, 3, 4, 5, 6), asked())
        assertEquals(1, most.get())
    }

    /** A turn ahead of the clock, as after the clock was set back, is not waited for. */
    @Test
    fun aTurnAheadOfTheClockIsNotWaitedFor() = runTest {
        answer()
        givenDue(1)
        references.setRefreshTime(RefreshTimeEntity("play_reports", time.now.plusSeconds(1)))

        reports.sendIfDue()

        assertEquals(paths(1), asked())
        assertEquals(time.now, turn())
    }

    /**
     * The process ends while a report is on its way: its station has left the list as stored, so
     * the next process sends the others alone, and then makes the turn.
     */
    @Test
    fun theProcessEndingInTheMiddleOfABatchSendsNothingTwice() = runTest {
        val first = CompletableDeferred<Unit>()
        val end = CompletableDeferred<Unit>()
        answer {
            if (it == 1) {
                first.complete(Unit)
                runBlocking { end.await() }
            }
            200
        }
        givenDue(1, 2, 3)
        reports.add(testStationId(4))
        val batch = scope.launch { reports.sendIfDue() }
        first.await()
        batch.cancelAndJoin()
        end.complete(Unit)
        assertEquals(ids(2, 3), ready())
        assertEquals(paths(1), asked())

        process().sendIfDue()

        assertEquals(paths(2, 3), asked())
        assertEquals(ids(4), ready())
        assertEquals(time.now, turn())
    }

    /** Deleting single sessions, single tracks or all tracks, or old history, keeps the list. */
    @Test
    fun onlyDeleteHistorysListeningHistoryEmptiesTheList() = runTest {
        val history = RoomHistoryRepository(database, scope) { null }
        givenDue(1)

        history.deleteSessions(listOf(1))
        history.deleteTracks(listOf(1))
        history.clearTracks()
        history.deleteOlderThan(time.now)
        assertEquals(ids(1), ready())

        history.clearSessions()
        assertEquals(emptyList<PlayReportEntity>(), dao.reports())
        assertNull(turn())
    }

    private companion object {
        val DAY: Duration = Duration.ofDays(1)

        /** The guarantee's runs, each of its own order, and the steps of each. */
        const val SEEDS = 40
        const val STEPS = 60

        /** What a server that does not take a report answers. */
        val STATUSES = listOf(404, 429, 503)
    }
}
