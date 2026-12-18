package com.celsoazevedo.radiohz.ui.history

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.Dp
import androidx.paging.Pager
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.map
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.DataTestRig
import com.celsoazevedo.radiohz.data.ROWS_PER_PAGE
import com.celsoazevedo.radiohz.data.db.SessionEntity
import com.celsoazevedo.radiohz.data.db.TrackEntity
import com.celsoazevedo.radiohz.data.db.TrackRow
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.data.onePageAtATime
import com.celsoazevedo.radiohz.data.stationRow
import com.celsoazevedo.radiohz.data.testStationId
import com.celsoazevedo.radiohz.data.toModel
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.letTheScreenRun
import com.celsoazevedo.radiohz.testing.waitWhileTheScreenRuns
import com.celsoazevedo.radiohz.ui.components.loaded
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.history.HistoryQueries.TRACKS
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Nothing in History's paged lists moves that did not change: rows the user sees stay where they
 * are when rows above them load, with the day headings that come with them, and when a song is
 * written at the top while the row at the top of the screen has not loaded yet, in Tracks and on a
 * session's page. A jump made while the list is read again lands on rows, and a read again asks for
 * no more than the rows on screen it lacks. Read from the real database with the real paging, each
 * page held until the test lets it through, and the frames run by the test (`mainClock.autoAdvance
 * = false`), as `StationListPlaceTest` does for station lists.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class HistoryListMovesTest {
    private val compose = createComposeRule()
    private val rig = DataTestRig(recordStatements = true)

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(rig).around(UiDispatcherReset()).around(compose)

    private val database = rig.database
    private val statements = rig.statements
    private val pages = HeldPages()
    private val state = LazyListState()
    private lateinit var items: LazyPagingItems<Track>

    /**
     * The user drags back up past the rows read, so the rows at the top of the screen are not
     * loaded, and holds the list there while they load. Each row is of a day of its own, so each
     * that loads comes with its day heading, and the first row the user saw gains its own.
     */
    @Test
    fun rowsLoadingAboveWithTheirDayHeadingsMoveNothingTheUserHolds() {
        showTracks(apart = Duration.ofDays(1))
        val first = scrollDeepAndHoldPages()
        compose.runOnIdle { state.requestScrollToItem(first) }
        compose.mainClock.autoAdvance = false

        list().performTouchInput { down(center) }
        frames {
            if (state.firstVisibleItemIndex >= first - 1) {
                list().performTouchInput { moveBy(Offset(0f, DRAG_STEP)) }
            }
            state.firstVisibleItemIndex < first - 1
        }
        val shown = listOf(first, first + 1, first + 2)
        val before = shown.map(::topOf)

        pages.release()
        loaded { items.loadState.isIdle && rowsOnScreenLoaded() }
        assertEquals("Moved while held", before, shown.map(::topOf))
        list().performTouchInput { up() }
    }

    /**
     * The row at the top of the screen has loaded, the one above it, out of view, has not: when it
     * loads, the row at the top gains its day heading, above it, out of view.
     */
    @Test
    fun theRowAboveLoadingLeavesTheRowAtTheTopWhereItIs() {
        showTracks(apart = Duration.ofDays(1))
        val first = scrollDeepAndHoldPages()
        compose.runOnIdle { state.requestScrollToItem(first, PART_OF_A_ROW) }
        compose.mainClock.autoAdvance = false
        frames { true }
        val before = topOf(first)

        pages.release()
        loaded { items.loadState.isIdle && rowsOnScreenLoaded() }
        assertEquals(before, topOf(first))
    }

    /**
     * A song is heard while the rows at the top of the screen have not loaded yet: the list is read
     * again with the new song at its top, one row more above the rows on screen.
     */
    @Test
    fun aSongWrittenWhileTheTopRowIsNotLoadedMovesNothingShown() {
        showTracks(apart = Duration.ofMinutes(1))
        val first = scrollDeepAndHoldPages()
        compose.runOnIdle { state.requestScrollToItem(first - 2, PART_OF_A_ROW) }
        compose.mainClock.autoAdvance = false
        frames { true }
        val before = topOf(first)

        runBlocking { track(-1, "New song") }
        // The pages after the new read's first stay held: its first holds the rows on screen.
        loaded { items.itemCount == ROWS + 1 && rowsOnScreenLoaded() }
        assertEquals(before, topOf(first))
    }

    /**
     * The same on a session's page: a song is heard on the session in progress while the rows at
     * the top of the screen have not loaded yet, and its songs are read again with the new song at
     * their top. The page is scrolled through its list's own action, which accessibility services
     * use, as the page keeps its list's place to itself.
     */
    @Test
    fun aSongWrittenWhileTheTopRowIsNotLoadedMovesNothingShownOnTheSessionsPage() {
        showSessionSongs()
        compose.waitUntil(TIMEOUT) { compose.runOnIdle { items.itemCount == ROWS } }
        list().performScrollToIndex(DEEP)
        compose.waitUntil(TIMEOUT) {
            compose.runOnIdle { items.loadState.isIdle && loadedFrom(DEEP) }
        }
        pages.hold()
        val first = compose.runOnIdle { items.itemSnapshotList.placeholdersBefore }
        list().performScrollToIndex(first - 2)
        compose.mainClock.autoAdvance = false
        frames { true }
        val before = topOf(first)

        runBlocking { track(-1, "New song", session = SESSION) }
        loaded { items.itemCount == ROWS + 1 && loadedFrom(first + 1) }
        assertEquals(before, topOf(first))
    }

    /**
     * A jump made while the list is read again lands on rows. A write that changes no row, here the
     * station rewritten as it is, makes Room read the list again; the jump, made while that read
     * runs, asks the read being replaced for its rows, and the new read, finding the rows the list
     * holds, redraws nothing (PagingDataPresenter.kt and LazyPagingItems.kt in Paging 3.5.3). So
     * the list asks the new read for the rows on screen, which reads the list again there: one
     * count and one page more. The first read's second page is held, so that it holds only the rows
     * the new read finds (holding more, the new read would change the rows shown, and the rows on
     * screen would ask it again by themselves), and the new read is held until the jump is made.
     */
    @Test
    fun aJumpMadeWhileTheListIsReadAgainLandsOnRows() {
        showTopReadOnce()
        val counts = counts()
        val pagesRead = pagesRead()

        pages.holdNextRead()
        rewriteTheStation()
        compose.waitUntil(TIMEOUT) { compose.runOnIdle { pages.readWaiting.isCompleted } }
        list().performScrollToIndex(DEEP)
        compose.waitForIdle()
        pages.releaseRead()

        compose.waitUntil(TIMEOUT) { compose.runOnIdle { rowsOnScreenLoaded() } }
        assertEquals(DEEP, compose.runOnIdle { state.firstVisibleItemIndex })
        assertTrue(compose.waitWhileTheScreenRuns(TIMEOUT) { rig.databaseIdle() })
        // The new read, then the read at the jump; the pages beyond each stay held.
        assertEquals(counts + 2, counts())
        assertEquals(pagesRead + 2, pagesRead())
    }

    /**
     * A read again that finds the rows on screen loaded asks for nothing more: the list asks only
     * for rows on screen that are not loaded. Asking for those loaded too would ask for the next
     * page, which the top of the list is within reach of.
     */
    @Test
    fun aReadAgainWithTheRowsOnScreenAsksForNothingMore() {
        showTopReadOnce()
        val counts = counts()
        val pagesRead = pagesRead()
        val asked = pages.asked.get()

        rewriteTheStation()
        assertTrue(compose.waitWhileTheScreenRuns(TIMEOUT) { pagesRead() == pagesRead + 1 })
        assertTrue(compose.waitWhileTheScreenRuns(TIMEOUT) { rig.databaseIdle() })
        // The new read shows, and a read it asked for would reach the source.
        compose.letTheScreenRun(QUIET)

        assertEquals(counts + 1, counts())
        assertEquals(pagesRead + 1, pagesRead())
        assertEquals(asked, pages.asked.get())
        assertTrue(compose.runOnIdle { rowsOnScreenLoaded() })
    }

    /**
     * Shows Tracks at its top with its first page read and its second asked for and held, and waits
     * until the database has run every read the list asked for.
     */
    private fun showTopReadOnce() {
        pages.hold()
        showTracks(apart = Duration.ofMinutes(1))
        compose.waitUntil(TIMEOUT) { compose.runOnIdle { items.loaded(0) != null } }
        assertTrue(compose.waitWhileTheScreenRuns(TIMEOUT) { pages.asked.get() == 1 })
        assertTrue(compose.waitWhileTheScreenRuns(TIMEOUT) { rig.databaseIdle() })
    }

    /** Writes the station of every song as it is: a change to a table Tracks reads, to no row. */
    private fun rewriteTheStation() = runBlocking {
        database.stationDao().upsert(listOf(stationRow(1)))
    }

    /** The counts of Tracks sent to the database: one for each read of the list. */
    private fun counts() = statements.count {
        it.startsWith("SELECT COUNT(*) FROM (") && TRACKS in it
    }

    /** The pages of Tracks read from the database. */
    private fun pagesRead() = statements.count {
        it.startsWith("SELECT * FROM (") && TRACKS in it && " LIMIT " in it
    }

    /** Rows that load while the list flings back up leave it flinging the same way. */
    @Test
    fun rowsLoadingWhileTheListFlingsLeaveItFlinging() {
        showTracks(apart = Duration.ofDays(1))
        val first = scrollDeepAndHoldPages()
        compose.runOnIdle { state.requestScrollToItem(first + 20) }
        compose.mainClock.autoAdvance = false

        list().performTouchInput { swipeDown(durationMillis = 100) }
        frames { state.firstVisibleItemIndex < first }
        assertTrue("Flinging", state.isScrollInProgress)
        pages.release()
        // No frame runs until the rows have loaded, so the list shows them while it flings.
        idleUntil { items.loadState.isIdle }
        var last = position()
        compose.mainClock.advanceTimeByFrame()
        assertTrue("Stopped when the rows loaded", state.isScrollInProgress)
        frames {
            val now = position()
            assertTrue("Moved the other way, from $last to $now", now <= last)
            last = now
            !state.isScrollInProgress
        }
    }

    /**
     * Shows Tracks with [ROWS] songs, "Song 0" the newest, [apart] from each other, read from the
     * database a page at a time as the app reads them, through [pages].
     */
    private fun showTracks(apart: Duration) {
        runBlocking {
            database.stationDao().upsert(listOf(stationRow(1)))
            database.withTransaction {
                repeat(ROWS) { track(it, "Song $it", apart) }
            }
        }
        val tracks =
            Pager(onePageAtATime(ROWS_PER_PAGE)) {
                    HeldSource(database.historyDao().tracks(), pages)
                }
                .flow
                .map { page -> page.map(TrackRow::toModel) }
        compose.showComponents {
            items = tracks.collectAsLazyPagingItems()
            TrackList(items, state)
        }
    }

    /**
     * Shows the page of a session in progress with [ROWS] songs, "Song 0" the newest, a minute
     * apart, read from the database a page at a time as the app reads them, through [pages].
     */
    private fun showSessionSongs() {
        runBlocking {
            rig.awaitStartUpWork()
            database.stationDao().upsert(listOf(stationRow(1)))
            database
                .historyDao()
                .insertSession(
                    SessionEntity(SESSION, testStationId(1), started, null, SampleData.NOW, true),
                )
            database.withTransaction { repeat(ROWS) { track(it, "Song $it", session = SESSION) } }
        }
        val tracks =
            Pager(onePageAtATime(ROWS_PER_PAGE)) {
                    HeldSource(database.historyDao().sessionTracks(SESSION), pages)
                }
                .flow
                .map { page -> page.map(TrackRow::toModel) }
        val session = Session(SESSION, stationRow(1).toModel(), started, null, ROWS, true)
        compose.showComponents {
            items = tracks.collectAsLazyPagingItems()
            SessionDetail(SessionState.Showing(session), items, onRetry = {})
        }
    }

    /** Whether the rows from [index], as many as a screen shows, have loaded. */
    private fun loadedFrom(index: Int) =
        (index..<minOf(index + SCREEN_ROWS, items.itemCount)).all { items.peek(it) != null }

    /**
     * Scrolls to row [DEEP], which makes the list read again there, waits for the rows around it to
     * load, then holds every later page. Returns the first row read.
     */
    private fun scrollDeepAndHoldPages(): Int {
        compose.waitUntil(TIMEOUT) { compose.runOnIdle { items.itemCount == ROWS } }
        compose.runOnIdle { state.requestScrollToItem(DEEP) }
        compose.waitUntil(TIMEOUT) {
            compose.runOnIdle { items.loadState.isIdle && rowsOnScreenLoaded() }
        }
        pages.hold()
        return compose.runOnIdle { items.itemSnapshotList.placeholdersBefore }
    }

    /** Whether every row on screen has loaded. */
    private fun rowsOnScreenLoaded() =
        state.layoutInfo.visibleItemsInfo.all { items.peek(it.index) != null }

    /** Where the title of "Song [n]" is on screen, from the top. */
    private fun topOf(n: Int): Dp = compose.onNodeWithText("Song $n").getUnclippedBoundsInRoot().top

    /** How far down the list is scrolled, as the first row on screen and how far it is off. */
    private fun position() =
        state.firstVisibleItemIndex.toLong() * Int.MAX_VALUE + state.firstVisibleItemScrollOffset

    private fun list() = compose.onNode(hasVerticalList())

    /** Runs frames until [done], or fails after [TIMEOUT] of real time. */
    private fun frames(done: () -> Boolean) =
        until(done) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }

    /**
     * Runs frames until [done], then one more, in which the rows recompose with what has loaded:
     * the paged items hold it as soon as it arrives, but the rows show it only in the next frame.
     */
    private fun loaded(done: () -> Boolean) {
        frames(done)
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    /**
     * Lets the work waiting on the main thread run, without a frame, until [done], or fails after
     * [TIMEOUT] of real time.
     */
    private fun idleUntil(done: () -> Boolean) =
        until(done) {
            compose.waitForIdle()
            Thread.sleep(1)
        }

    private fun until(done: () -> Boolean, step: () -> Unit) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT)
        while (!done()) {
            check(System.nanoTime() < deadline) { "Timed out" }
            step()
        }
    }

    /**
     * A song, [ago] times [apart] before now, of [session] if given; negative for a song after now.
     */
    private suspend fun track(
        ago: Int,
        text: String,
        apart: Duration = Duration.ofMinutes(1),
        session: Long? = null,
    ) {
        val at = SampleData.NOW - apart.multipliedBy(ago.toLong())
        database
            .historyDao()
            .insertTrack(TrackEntity(0, testStationId(1), session, at, text, null, text))
    }

    /**
     * Holds each page after the first of a read, until [release]: a refresh, the first page of a
     * read, goes through, so a change to the list shows at once, as on the phone, unless
     * [holdNextRead] holds it.
     */
    private class HeldPages {
        @Volatile private var gate = CompletableDeferred(Unit)
        @Volatile private var readGate = CompletableDeferred(Unit)

        /** Completed once the read held by [holdNextRead] waits. */
        @Volatile var readWaiting = CompletableDeferred<Unit>()

        /** How many pages after a read's first have been asked for, held or not. */
        val asked = AtomicInteger()

        fun hold() {
            gate = CompletableDeferred()
        }

        fun release() = gate.complete(Unit)

        /** Holds the first page of the next read until [releaseRead]. */
        fun holdNextRead() {
            readWaiting = CompletableDeferred()
            readGate = CompletableDeferred()
        }

        fun releaseRead() = readGate.complete(Unit)

        suspend fun pass(params: PagingSource.LoadParams<Int>) {
            if (params !is PagingSource.LoadParams.Refresh) {
                asked.incrementAndGet()
                return gate.await()
            }
            readWaiting.complete(Unit)
            readGate.await()
        }
    }

    /** Room's paging source, its pages after the first held by [pages]. */
    private class HeldSource<T : Any>(
        private val source: PagingSource<Int, T>,
        private val pages: HeldPages,
    ) : PagingSource<Int, T>() {
        init {
            source.registerInvalidatedCallback(::invalidate)
            registerInvalidatedCallback(source::invalidate)
        }

        override val jumpingSupported
            get() = source.jumpingSupported

        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, T> {
            pages.pass(params)
            return source.load(params)
        }

        override fun getRefreshKey(state: PagingState<Int, T>) = source.getRefreshKey(state)
    }

    private companion object {
        const val ROWS = 1_000
        const val DEEP = 600
        const val TIMEOUT = 10_000L

        /** Real time in which a read asked for when none should be would reach the source. */
        const val QUIET = 500L

        /** How far a slow drag moves the finger each frame, in pixels: under a third of a row. */
        const val DRAG_STEP = 60f

        /** Part of a row, in pixels: how far the row at the top is scrolled out of view. */
        const val PART_OF_A_ROW = 50

        /** More rows than the screen shows. */
        const val SCREEN_ROWS = 20

        /** The session whose page is shown. */
        const val SESSION = 1L

        /** When the session started: before its oldest song. */
        val started: Instant = SampleData.NOW - Duration.ofMinutes(ROWS + 1L)
    }
}
