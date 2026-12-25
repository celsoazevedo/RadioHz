package com.celsoazevedo.radiohz.ui.stations

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.DataTestRig
import com.celsoazevedo.radiohz.data.api.PAGE_SIZE
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.stationRow
import com.celsoazevedo.radiohz.data.toModel
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.rowsAfterPlaceholders
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.components.showComponents
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A full list read from the real database and fed by radio-browser as the user scrolls keeps the
 * user's place each time a page is added (docs/data.md, paging): every page added changes the
 * list's rows, so Room reads the list again around where the user is.
 *
 * The test's clock is not the server's: a swipe of a second on the test's clock takes a few
 * milliseconds, while a page and each read of the database take real time. So the user here always
 * outruns the reads, as a slow phone or network would make them: they reach rows not loaded yet,
 * which show as rows with nothing in them, and the end of the stored rows, where they wait for the
 * next page.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class StationListPlaceTest {
    private val compose = createComposeRule()
    private val rig = DataTestRig()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(rig).around(UiDispatcherReset()).around(compose)

    private val list = ListKey.PopularWorldwide

    @Test
    fun theStationShownStaysWhereItIsAsPagesAreAdded() {
        givenTheServerHasEveryRowAndThePhoneNone()
        val model = StationListViewModel(list, rig.stations, rig.favourites, FakeRadioPlayer())
        compose.showComponents {
            CompositionLocalProvider(LocalWindowLayout provides WindowLayout()) {
                StationListScreen(model, list, RecordingNavigator())
            }
        }
        compose.waitUntil(TIMEOUT) { rowsShown().isNotEmpty() }

        // The user scrolls down a screen at a time; pages are fetched and added on the way. The
        // list moves only with the user: never while still, never back, never past a screen. At
        // the end of the stored rows the user waits for the next page.
        var shown = settled()
        var swipes = 0
        while (shown < ROWS - SCREEN) {
            assertTrue("Stuck at $shown", ++swipes < MAX_SWIPES)
            list().performTouchInput { swipeUp(durationMillis = 1_000) }
            val now = settled()
            assertTrue("Jumped from $shown to $now", now in shown..shown + SCREEN)
            if (now == shown) assertTrue("Stuck at $shown", waitFor { canScrollForward() })
            shown = now
        }

        // Back to the top: rows the last reads left out load as the user reaches them, each in
        // its place, so the list moves up a screen at a time.
        while (shown > SCREEN) {
            assertTrue("Stuck at $shown", ++swipes < MAX_SWIPES)
            list().performTouchInput { swipeDown(durationMillis = 1_000) }
            val now = settled()
            assertTrue("Jumped from $shown to $now", now in shown - SCREEN..shown)
            shown = now
        }
    }

    /**
     * Each way a page and the reads it causes can meet the user's finger: the page arrives, Room
     * reads the list again around the user and the screen shows that read, while the user holds the
     * list mid-swipe, while they hold it at the end of the stored rows, and while it slides after
     * they let go; and rows the last read left out load while the user holds the list over them.
     * None of them moves the list.
     */
    @Test
    fun pagesAndRowsArrivingMoveNothingTheUserHolds() {
        givenTheServerHasEveryRowAndThePhoneNone()
        val pages = HeldPages()
        val model = StationListViewModel(list, rig.stations, rig.favourites, FakeRadioPlayer())
        val grid = LazyGridState()
        lateinit var items: LazyPagingItems<Station>
        compose.showComponents {
            items = model.stations.collectAsLazyPagingItems()
            PagedStations(items, emptySet(), null, onEdit = {}, onSetAlarm = {}, state = grid)
        }
        compose.waitUntil(TIMEOUT) { rowsShown().isNotEmpty() }
        compose.mainClock.autoAdvance = false

        // Mid-swipe: the user drags until the next page is asked for, and holds on.
        list().performTouchInput { down(center) }
        dragUntil(grid) { pages.asked == 1 }
        holdsWhile(grid, items, until = { items.itemCount == 2 * PAGE_SIZE }) { pages.release() }

        // At the end: the user drags on to the end of the stored rows and holds on there.
        dragUntil(grid) { pages.asked == 2 && !grid.canScrollForward }
        holdsWhile(grid, items, until = { items.itemCount == 3 * PAGE_SIZE }) { pages.release() }

        // Sliding: the user drags on until the next page is asked for, then back a little and lets
        // go. The page arrives while the list slides back; it slides on, never the other way.
        dragUntil(grid) { pages.asked == 3 }
        repeat(BACK_STEPS) {
            list().performTouchInput { moveBy(Offset(0f, DRAG_STEP)) }
            compose.mainClock.advanceTimeByFrame()
        }
        list().performTouchInput { up() }
        assertTrue("Sliding", grid.isScrollInProgress)
        pages.release()
        // No frame runs until the paged items hold the page, so the list shows it while it
        // slides.
        idleUntil { items.itemCount == 4 * PAGE_SIZE }
        var last = position(grid)
        frames {
            val now = position(grid)
            assertTrue("Moved the other way, from $last to $now", now <= last)
            last = now
            !grid.isScrollInProgress
        }

        // Back up: the last read around the user left out the rows above. While the database is
        // busy, the user drags up into them, and holds on while they load in their places.
        list().performTouchInput { down(center) }
        val reads = HeldReads()
        until({ visibleRowsNotLoaded(grid, items) }) {
            check(grid.canScrollBackward) { "Every row above was read" }
            list().performTouchInput { moveBy(Offset(0f, QUICK_STEP)) }
            compose.mainClock.advanceTimeByFrame()
        }
        holdsWhile(grid, items, until = { true }) { reads.release() }
        list().performTouchInput { up() }
    }

    @Test
    fun aRowNotLoadedYetHoldsTheHeightOfARowAndIsNotRead() {
        val rows = rowsAfterPlaceholders(listOf(usualRow(1)), before = 2)
        compose.showComponents {
            PagedStations(
                rows.collectAsLazyPagingItems(),
                emptySet(),
                null,
                onEdit = {},
                onSetAlarm = {},
            )
        }
        compose.waitUntil(TIMEOUT) { rowsShown().isNotEmpty() }

        // Each of the two holds the height of the row after them, a row with its labels, in its
        // group's item, with the gap under it.
        val top = list().getUnclippedBoundsInRoot().top
        val row =
            compose.onNode(hasClickAction() and hasText("Station 1")).getUnclippedBoundsInRoot()
        assertEquals(top + (row.bottom - row.top + ListItemDefaults.SegmentedGap) * 2, row.top)
        // They have nothing to read, nothing to do and take no focus: screen readers pass over
        // them.
        compose.onAllNodes(isRow() and !isEmpty()).assertCountEquals(1)
        assertEquals(listOf(null, null, 1), rowsShown())
    }

    /**
     * The server has [ROWS] rows of the most usual kind, as tall as a row not loaded yet; the phone
     * has none, so they are fetched a page at a time.
     */
    private fun givenTheServerHasEveryRowAndThePhoneNone() {
        runBlocking { rig.givenList(list, ListState.Showing((1..ROWS).map(::usualRow))) }
        rig.database.openHelper.writableDatabase.execSQL("DELETE FROM lists")
    }

    /**
     * The number of the first station on screen once the user has stopped and the rows on screen
     * have loaded. The list does not move while they load.
     */
    private fun settled(): Int {
        compose.waitForIdle()
        val place = place()
        compose.waitUntil(TIMEOUT) { rowsShown().let { it.isNotEmpty() && null !in it } }
        assertEquals("Moved while its rows loaded", place, place())
        return checkNotNull(rowsShown().first())
    }

    /**
     * Holds the list still while [event] happens, until [until] and every read it causes has been
     * shown: the list's place, and the station at its top, stay as they were.
     */
    private fun holdsWhile(
        grid: LazyGridState,
        items: LazyPagingItems<Station>,
        until: () -> Boolean,
        event: () -> Unit,
    ) {
        val before = position(grid)
        event()
        frames { until() && !visibleRowsNotLoaded(grid, items) && items.loadState.isIdle }
        assertEquals("Moved while held", before, position(grid))
        assertEquals(grid.firstVisibleItemIndex + 1, rowsShown().first())
    }

    /** Drags the list slowly towards its end until [done], keeping the finger down. */
    private fun dragUntil(grid: LazyGridState, done: () -> Boolean) = frames {
        if (!done() && grid.canScrollForward) {
            list().performTouchInput { moveBy(Offset(0f, -DRAG_STEP)) }
        }
        done()
    }

    /** Runs frames until [done], or fails after [TIMEOUT] of real time. */
    private fun frames(done: () -> Boolean) =
        until(done) {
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

    /** Whether a row on screen, by the grid's own count, has not loaded yet. */
    private fun visibleRowsNotLoaded(grid: LazyGridState, items: LazyPagingItems<Station>) =
        grid.layoutInfo.visibleItemsInfo.any { items.peek(it.index) == null }

    /** The first item on screen and how far it is scrolled off. */
    private fun position(grid: LazyGridState) =
        grid.firstVisibleItemIndex.toLong() * Int.MAX_VALUE + grid.firstVisibleItemScrollOffset

    /**
     * Holds each request for a page after the first until [release] lets it through, or [TIMEOUT]
     * passes, so that none is left waiting when the test ends.
     */
    private inner class HeldPages {
        private val held = Semaphore(0)
        private val count = AtomicInteger()
        val asked
            get() = count.get()

        init {
            val answer = rig.server.server.dispatcher
            rig.server.server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        if ((request.url.queryParameter("offset")?.toInt() ?: 0) > 0) {
                            count.incrementAndGet()
                            held.tryAcquire(TIMEOUT, TimeUnit.MILLISECONDS)
                        }
                        return answer.dispatch(request)
                    }
                }
        }

        fun release() = held.release()
    }

    /**
     * Keeps the database busy, as a slow phone's can be: a transaction stays open until [release],
     * so no read of the list can run.
     */
    private inner class HeldReads {
        private val open = CountDownLatch(1)
        private val held = CountDownLatch(1)

        init {
            thread {
                rig.database.runInTransaction {
                    open.countDown()
                    held.await(TIMEOUT, TimeUnit.MILLISECONDS)
                }
            }
            open.await()
        }

        fun release() = held.countDown()
    }

    private fun waitFor(condition: () -> Boolean): Boolean =
        try {
            compose.waitUntil(TIMEOUT, condition)
            true
        } catch (_: ComposeTimeoutException) {
            false
        }

    private fun list() = compose.onNode(hasScrollToIndexAction())

    /** Where the list is scrolled to, as it tells accessibility services. */
    private fun place() =
        list().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    /** Whether the list can scroll further towards its end, as it tells accessibility services. */
    private fun canScrollForward() =
        list().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].let {
            it.maxValue() > it.value()
        }

    /** A row or a row not loaded yet: the content of an item of the list's group. */
    private fun isRow() = hasParent(hasParent(hasScrollToIndexAction()))

    /** A node whose semantics hold nothing: no text, no action, no focus. */
    private fun isEmpty() = SemanticsMatcher("is empty") { node -> node.config.none() }

    /**
     * The rows on screen from the top, each the number of its station, as in "Station 12", or null
     * for a row not loaded yet; none before the list shows.
     */
    private fun rowsShown(): List<Int?> =
        compose
            .onAllNodes(hasScrollToIndexAction())
            .fetchSemanticsNodes()
            .firstOrNull()
            ?.children
            .orEmpty()
            .filter { it.layoutInfo.isPlaced }
            .sortedBy { it.boundsInRoot.top }
            // Each the content of its item of the group.
            .map { item -> item.children.single() }
            .map { node ->
                node.config
                    .getOrNull(SemanticsProperties.Text)
                    ?.first()
                    ?.text
                    ?.removePrefix("Station ")
                    ?.toInt()
            }

    /** A row of the most usual kind: a one-line name, its place and tags, and its labels. */
    private fun usualRow(n: Int) = stationRow(n).toModel().copy(countryCode = "GB", tags = "jazz")

    private companion object {
        const val ROWS = 500
        const val TIMEOUT = 10_000L

        /** More rows than one screen holds. */
        const val SCREEN = 20

        const val MAX_SWIPES = 500

        /** How far a slow drag moves the finger each frame, in pixels: under a third of a row. */
        const val DRAG_STEP = 60f

        /** How far a quick drag moves the finger each frame, in pixels: more than a screen. */
        const val QUICK_STEP = 4_000f

        /** The frames of a slow drag back before letting go. */
        const val BACK_STEPS = 10
    }
}
