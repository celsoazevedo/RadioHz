package com.celsoazevedo.radiohz.ui.components

import androidx.compose.material3.adaptive.Posture
import androidx.compose.material3.adaptive.WindowAdaptiveInfo
import androidx.paging.CombinedLoadStates
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.testing.listStateOf
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The paged list rule (StationRepository.stations) and the window layout, as tables. The rule must
 * agree with the test helper `listStateOf`, which the data layer's tests use.
 */
class PagedListStateTest {
    private val loading = LoadState.Loading
    private val done = LoadState.NotLoading(endOfPaginationReached = true)
    private val notDone = LoadState.NotLoading(endOfPaginationReached = false)
    private val error = LoadState.Error(IOException("offline"))

    private fun states(
        source: LoadState,
        mediator: LoadState?,
        sourceAppend: LoadState = notDone,
        mediatorAppend: LoadState = notDone,
    ) =
        CombinedLoadStates(
            refresh = mediator ?: source,
            prepend = notDone,
            append = if (mediator == null) sourceAppend else mediatorAppend,
            source = LoadStates(source, notDone, sourceAppend),
            mediator = mediator?.let { LoadStates(it, notDone, mediatorAppend) },
        )

    @Test
    fun followsTheRuleAndAgreesWithTheTestHelper() {
        // rows, source refresh, mediator refresh, expected
        val table =
            listOf(
                Row(0, loading, null, ListState.Loading),
                Row(0, done, null, ListState.Empty),
                Row(0, error, null, ListState.Error),
                Row(3, done, null, ListState.Showing(3)),
                Row(0, done, loading, ListState.Loading),
                Row(0, loading, done, ListState.Loading),
                Row(0, done, done, ListState.Empty),
                Row(0, done, error, ListState.Error),
                Row(3, done, error, ListState.Showing(3, refreshFailed = true)),
                Row(3, done, loading, ListState.Showing(3)),
                Row(3, error, null, ListState.Showing(3, refreshFailed = true)),
            )
        table.forEach { (rows, source, mediator, expected) ->
            val loadStates = states(source, mediator)
            assertEquals("$source / $mediator", expected, pagedListState(rows, rows, loadStates))
            val helper = listStateOf(List(rows) { it }, loadStates)
            val asCount =
                if (helper is ListState.Showing) {
                    ListState.Showing(helper.items.size, helper.refreshFailed)
                } else {
                    helper
                }
            assertEquals("helper: $source / $mediator", expected, asCount)
        }
    }

    private data class Row(
        val rows: Int,
        val source: LoadState,
        val mediator: LoadState?,
        val expected: ListState<Int>,
    )

    /**
     * docs/data.md, paging: a next page that failed, the database's or radio-browser's, ends the
     * rows with "Could not load more"; while the refresh is in error, "Could not update" says it
     * alone, as no next page is fetched until a refresh succeeds.
     */
    @Test
    fun aNextPageThatFailedIsSaidUnlessTheRefreshFailed() {
        // load states, rows, expected
        val table =
            listOf(
                Triple(states(done, null, sourceAppend = error), 3, nextPage(3)),
                Triple(states(done, done, sourceAppend = error), 3, nextPage(3)),
                Triple(states(done, done, mediatorAppend = error), 3, nextPage(3)),
                Triple(states(done, done, mediatorAppend = loading), 3, ListState.Showing(3)),
                Triple(
                    states(done, error, mediatorAppend = error),
                    3,
                    ListState.Showing(3, refreshFailed = true),
                ),
                Triple(states(done, done, mediatorAppend = error), 0, ListState.Empty),
            )
        table.forEach { (loadStates, rows, expected) ->
            assertEquals("$loadStates", expected, pagedListState(rows, rows, loadStates))
            val helper = listStateOf(List(rows) { it }, loadStates)
            val asCount =
                if (helper is ListState.Showing) {
                    ListState.Showing(
                        helper.items.size,
                        helper.refreshFailed,
                        helper.nextPageFailed,
                    )
                } else {
                    helper
                }
            assertEquals("helper: $loadStates", expected, asCount)
        }
    }

    private fun nextPage(rows: Int) = ListState.Showing(rows, nextPageFailed = true)

    @Test
    fun windowLayoutFollowsTheSizeClassesAndPosture() {
        // width, height, tabletop, expected
        val table =
            listOf(
                Triple(411f to 891f, false, WindowLayout(WidthClass.Compact)),
                Triple(700f to 1000f, false, WindowLayout(WidthClass.Medium)),
                Triple(840f to 610f, false, WindowLayout(WidthClass.Expanded)),
                Triple(1000f to 800f, false, WindowLayout(WidthClass.Expanded)),
                Triple(1199f to 800f, false, WindowLayout(WidthClass.Expanded)),
                Triple(1200f to 800f, false, WindowLayout(WidthClass.Expanded, large = true)),
                Triple(1400f to 900f, false, WindowLayout(WidthClass.Expanded, large = true)),
                Triple(1800f to 1000f, false, WindowLayout(WidthClass.Expanded, large = true)),
                Triple(800f to 400f, false, WindowLayout(WidthClass.Medium, short = true)),
                Triple(915f to 412f, false, WindowLayout(WidthClass.Expanded, short = true)),
                Triple(
                    1280f to 400f,
                    false,
                    WindowLayout(WidthClass.Expanded, large = true, short = true),
                ),
                Triple(800f to 360f, false, WindowLayout(WidthClass.Medium, short = true)),
                Triple(400f to 300f, false, WindowLayout(WidthClass.Compact, short = true)),
                Triple(840f to 720f, true, WindowLayout(WidthClass.Expanded, tabletop = true)),
            )
        table.forEach { (size, tabletop, expected) ->
            val info =
                WindowAdaptiveInfo(
                    WindowSizeClass.BREAKPOINTS_V2.computeWindowSizeClass(size.first, size.second),
                    Posture(isTabletop = tabletop),
                )
            assertEquals("$size", expected, WindowLayout.of(info))
        }
        assertEquals(listOf(1, 2, 2), WidthClass.entries.map { WindowLayout(it).stationColumns })
        assertEquals(listOf(3, 4, 5), WidthClass.entries.map { WindowLayout(it).gridColumns })
        assertEquals(
            listOf(false, true, true, true),
            listOf(
                    WindowLayout(WidthClass.Compact),
                    WindowLayout(WidthClass.Medium),
                    WindowLayout(WidthClass.Expanded),
                    WindowLayout(WidthClass.Compact, short = true),
                )
                .map { it.rail },
        )
        // The pane only on large windows that are not short: never on a narrower expanded window,
        // which would leave the pages too little room, nor on a short one, however wide.
        assertEquals(
            listOf(false, false, false, true, false, false, false),
            listOf(
                    WindowLayout(WidthClass.Compact),
                    WindowLayout(WidthClass.Medium),
                    WindowLayout(WidthClass.Expanded),
                    WindowLayout(WidthClass.Expanded, large = true),
                    WindowLayout(WidthClass.Expanded, large = true, short = true),
                    WindowLayout(WidthClass.Expanded, short = true),
                    WindowLayout(WidthClass.Medium, short = true),
                )
                .map { it.pane },
        )
    }
}
