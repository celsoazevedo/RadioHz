package com.celsoazevedo.radiohz.ui.history

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.PagingDataEvent
import androidx.paging.PagingDataPresenter
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.DataTestRig
import com.celsoazevedo.radiohz.data.FakeStationRepository
import com.celsoazevedo.radiohz.data.db.SessionEntity
import com.celsoazevedo.radiohz.data.db.StationDao
import com.celsoazevedo.radiohz.data.db.TrackEntity
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.data.songOf
import com.celsoazevedo.radiohz.data.stationRow
import com.celsoazevedo.radiohz.data.testStationId
import com.celsoazevedo.radiohz.testing.stopAndJoin
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/quality.md, performance: when History's paged lists are read again. Each change to a table a
 * list reads makes Room count the whole list and read a page, but only while something collects the
 * list: a generation of the list made while nothing collects it is not loaded, and Room's paging
 * source reacts to changes only after its first load (CachedPageEventFlow.kt in Paging 3.5.3;
 * LimitOffsetPagingSource.kt in Room 2.8.5). Run on the real repository and the real view model,
 * counting the statements Room's paging source sends to the database.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class HistoryRereadsTest {
    @get:Rule val rig = DataTestRig(recordStatements = true)
    private val statements = rig.statements
    private val database = rig.database
    private val history = rig.history
    private val main = Executors.newSingleThreadExecutor()

    /** The presenters' collectors and what watches the database, on the main dispatcher. */
    private val presenting = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val start = Instant.parse("2026-12-06T18:00:00Z")
    private lateinit var model: HistoryViewModel
    private var live = 0L

    /** Presents a paged list as `LazyPagingItems` does, without a screen. */
    private class Presenter<T : Any>(cached: PagingData<T>? = null) :
        PagingDataPresenter<T>(Dispatchers.Main, cached) {
        override suspend fun presentPagingDataEvent(event: PagingDataEvent<T>) = Unit
    }

    @Before
    fun fill() = runBlocking {
        // The view model's scope and the presenters run on one thread of their own, as on the
        // phone's main thread, while Room works on its own threads.
        Dispatchers.setMain(main.asCoroutineDispatcher())
        database.stationDao().upsert(listOf(stationRow(1), stationRow(2)))
        val dao = database.historyDao()
        repeat(ROWS) { i ->
            val at = start.minusSeconds(3600L * (ROWS - i) * 24)
            val id = dao.insertSession(SessionEntity(0, ONE, at, at.plusSeconds(600), at, true))
            dao.insertTrack(TrackEntity(0, ONE, id, at.plusSeconds(60), "A - Song $i", "A", "S"))
        }
        live = history.startSession(ONE, start).id
        model = HistoryViewModel(history, FakeStationRepository(), SavedStateHandle(), null)
    }

    /**
     * Ends the work on the main dispatcher and waits for it before the dispatcher is reset: work
     * cancelled but still running resumes on it from Room's threads, and kotlinx-coroutines-test
     * fails a reset that meets such a dispatch. Each wait is bounded, failing by the name of what
     * did not end. The data rig closes the database after.
     */
    @After
    fun close() {
        presenting.stopAndJoin("The presenters' work")
        model.viewModelScope.stopAndJoin("The view model's work")
        Dispatchers.resetMain()
        main.shutdown()
        check(main.awaitTermination(10, TimeUnit.SECONDS)) { "The main thread still runs" }
    }

    @Test
    fun whileTheListsAreCollectedEachWriteCountsTheListAndReadsAPage() = runBlocking {
        val sessions = Presenter<Session>()
        val tracks = Presenter<Track>()
        val collecting = listOf(collect(model.sessions, sessions), collect(model.tracks, tracks))
        awaitReads(sessionCounts = 1, trackCounts = 1)
        assertEquals(listOf(1, 1), listOf(sessionPages(), trackPages()))

        repeat(WRITES) { i ->
            history.heard(live, start.plusSeconds(60L * (i + 1)))
            awaitReads(sessionCounts = 2 + 2 * i, trackCounts = 1 + i)
            history.addTrack(
                live,
                start.plusSeconds(60L * (i + 1) + 30),
                songOf("B - Song $i", "", "")!!,
            )
            awaitReads(sessionCounts = 3 + 2 * i, trackCounts = 2 + i)
        }

        // Each last-heard time reads Listening again; each song reads both lists again.
        assertEquals(1 + 2 * WRITES, sessionCounts())
        assertEquals(1 + 2 * WRITES, sessionPages())
        assertEquals(1 + WRITES, trackCounts())
        assertEquals(1 + WRITES, trackPages())
        collecting.forEach { it.cancelAndJoin() }
    }

    @Test
    fun withNothingCollectingWritesReadNothingAndTheNextLookReadsOnceFromThePlace() = runBlocking {
        val sessions = Presenter<Session>()
        val collecting = collect(model.sessions, sessions)
        awaitReads(sessionCounts = 1, trackCounts = 0)
        await("the first page") { withContext(Dispatchers.Main) { sessions.size } == ROWS + 1 }
        // The user scrolls to row 100, as the screen asks for the rows it shows: pages load up to
        // half a page ahead of it, to row 199.
        withContext(Dispatchers.Main) { sessions[100] }
        await("rows to 199") {
            withContext(Dispatchers.Main) {
                sessions.snapshot().items.size == 200 &&
                    sessions.loadStateFlow.value?.append is LoadState.NotLoading
            }
        }
        val size = withContext(Dispatchers.Main) { sessions.size }
        val pages = sessionPages()
        assertEquals(4, pages)
        collecting.cancelAndJoin()

        // A Room flow over the same tables tells when the last write has been seen.
        val songCounts = CopyOnWriteArrayList<Int>()
        val watching = presenting.launch {
            history.session(live).collect { songCounts += it!!.songCount }
        }
        await("the watcher") { songCounts.isNotEmpty() }
        history.startSession(TWO, start.plusSeconds(3600))
        repeat(WRITES) { i ->
            history.heard(live, start.plusSeconds(60L * (i + 1)))
            history.addTrack(
                live,
                start.plusSeconds(60L * (i + 1) + 30),
                songOf("B - Song $i", "", "")!!,
            )
        }
        await("the last song seen") { songCounts.lastOrNull() == WRITES }
        watching.cancelAndJoin()

        assertEquals(1, sessionCounts())
        assertEquals(pages, sessionPages())
        assertEquals(0, trackCounts())
        // The presenter keeps its rows until a new list arrives, so the place is not lost.
        assertEquals(size, withContext(Dispatchers.Main) { sessions.size })
        assertNotNull(withContext(Dispatchers.Main) { sessions.peek(100) })

        val again = collect(model.sessions, sessions)
        await("the new session") { withContext(Dispatchers.Main) { sessions.size } == size + 1 }

        assertEquals(2, sessionCounts())
        assertEquals(pages + 1, sessionPages())
        // Read from where the user was: half a page above row 100.
        assertEquals(
            "LIMIT 50 OFFSET 75",
            statements.last { it.isPage(SESSIONS) }.substringAfterLast(") "),
        )
        assertNotNull(withContext(Dispatchers.Main) { sessions.peek(100) })
        assertEquals(0, trackCounts())
        again.cancelAndJoin()
    }

    /** Collects [flow] into [presenter] as `collectAsLazyPagingItems` does, until cancelled. */
    private fun <T : Any> collect(flow: Flow<PagingData<T>>, presenter: Presenter<T>): Job =
        presenting.launch {
            flow.collectLatest { presenter.collectFrom(it) }
        }

    /**
     * Waits until the lists have been read this often, and the last reads have ended. A statement
     * is counted as it is sent, and Room's paging source passes over a change it is told of before
     * its first load has ended, on the main thread (`refreshComplete`, LimitOffsetPagingSource.kt
     * in Room 2.8.5): a write made as soon as the page is asked for could be one the list never
     * reads. Once the database's work has ended, the load's end is on the main thread already, so
     * what is run there next runs after it.
     */
    private suspend fun awaitReads(sessionCounts: Int, trackCounts: Int) {
        await("$sessionCounts and $trackCounts counts") {
            sessionCounts() == sessionCounts &&
                trackCounts() == trackCounts &&
                sessionPages() == sessionCounts &&
                trackPages() == trackCounts &&
                rig.databaseIdle()
        }
        withContext(Dispatchers.Main) {}
    }

    /** Waits for [condition], checked again and again; a guard ends a test that hangs. */
    private suspend fun await(what: String, condition: suspend () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (!condition()) {
            check(System.nanoTime() < end) { "Gave up waiting for $what: $statements" }
            Thread.sleep(5)
        }
    }

    private fun String.isCount(list: String) = startsWith("SELECT COUNT(*) FROM ( $list")

    private fun String.isPage(list: String) =
        startsWith("SELECT * FROM ( $list") && contains(" LIMIT ")

    private fun sessionCounts() = statements.count { it.isCount(SESSIONS) }

    private fun sessionPages() = statements.count { it.isPage(SESSIONS) }

    private fun trackCounts() = statements.count { it.isCount(TRACKS) }

    private fun trackPages() = statements.count { it.isPage(TRACKS) }

    private companion object {
        const val ROWS = 300
        const val WRITES = 5
        val ONE = testStationId(1)
        val TWO = testStationId(2)

        /** How the sessions' and the tracks' queries begin (HistoryDao). */
        const val SESSIONS = "SELECT ${StationDao.SHOWN}, se.id AS session_id"
        const val TRACKS = "SELECT t.id, t.played_at"
    }
}
