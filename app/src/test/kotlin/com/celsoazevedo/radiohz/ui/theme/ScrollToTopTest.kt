package com.celsoazevedo.radiohz.ui.theme

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.AnimationsRemoved
import com.celsoazevedo.radiohz.ui.navigation.LocalTabReselections
import com.celsoazevedo.radiohz.ui.navigation.Tab
import com.celsoazevedo.radiohz.ui.navigation.TabReselectHandler
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A list or grid taken back to its top by `Motion.scrollToTop`, as a tab tapped while its first
 * page shows does (docs/design-system.md, the changes): from near the top it scrolls there by the
 * spring and ends exactly at the top; from further down than the rows on screen it first jumps to
 * as many rows from the top, then scrolls the rest; a touch on the list stops it where it is, and
 * the next tap still takes it to the top. Each is asked for through [TabReselectHandler], as the
 * pages ask for it. The rows are 48 dp, in a window 891 dp tall.
 */
abstract class ScrollToTopWalks {
    protected abstract val compose: ComposeContentTestRule

    private val reselections = MutableSharedFlow<Tab>(extraBufferCapacity = 1)
    private lateinit var position: () -> Pair<Int, Int>
    private lateinit var shown: () -> Int
    private lateinit var jumpTo: suspend (Int) -> Unit

    /** How much taller than the others the first row is, in rows. */
    private var firstTaller = 0f

    /**
     * A list of 300 rows, taken to its top on each reselect of Favourites; the first [first] tall,
     * as a row under a heading is.
     */
    protected fun showList(first: Dp = 48.dp) {
        firstTaller = first / 48.dp - 1
        lateinit var list: LazyListState
        compose.setContent {
            list = rememberLazyListState()
            CompositionLocalProvider(LocalTabReselections provides reselections) {
                TabReselectHandler(Tab.Favourites) { Motion.scrollToTop(list) }
                LazyColumn(Modifier.fillMaxSize().testTag(LIST), state = list) {
                    items(300) {
                        Text(
                            "Row $it",
                            Modifier.fillMaxWidth().height(if (it == 0) first else 48.dp),
                        )
                    }
                }
            }
        }
        position = { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }
        shown = { list.layoutInfo.visibleItemsInfo.size }
        jumpTo = { list.scrollToItem(it) }
    }

    /** A grid of two columns of 300 tiles, taken to its top on each reselect of Favourites. */
    protected fun showGrid() {
        lateinit var grid: LazyGridState
        compose.setContent {
            grid = rememberLazyGridState()
            CompositionLocalProvider(LocalTabReselections provides reselections) {
                TabReselectHandler(Tab.Favourites) { Motion.scrollToTop(grid) }
                LazyVerticalGrid(
                    GridCells.Fixed(2),
                    Modifier.fillMaxSize().testTag(LIST),
                    state = grid,
                ) {
                    items(300) { Text("Tile $it", Modifier.fillMaxWidth().height(48.dp)) }
                }
            }
        }
        position = { grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset }
        shown = { grid.layoutInfo.visibleItemsInfo.size }
        jumpTo = { grid.scrollToItem(it) }
    }

    /** Scrolls to [index] at once, and gives how many items show there. */
    protected fun scrollTo(index: Int): Int {
        compose.runOnIdle { runBlocking { jumpTo(index) } }
        compose.waitForIdle()
        assertEquals(index, position().first)
        return shown()
    }

    /**
     * Taps the tab again, with the clock stopped, and gives each frame's position until settled.
     */
    protected fun reselect(frames: Int = 120): List<Pair<Int, Int>> {
        compose.mainClock.autoAdvance = false
        reselections.tryEmit(Tab.Favourites)
        val seen = mutableListOf<Pair<Int, Int>>()
        repeat(frames) {
            compose.mainClock.advanceTimeByFrame()
            seen += compose.runOnIdle { position() }
        }
        compose.mainClock.autoAdvance = true
        return seen
    }

    /** How far down [at] is, in rows of the first column, from the list's top. */
    private fun depth(at: Pair<Int, Int>, columns: Int): Float =
        at.first / columns +
            at.second / (48f * compose.density.density) +
            if (at.first > 0) firstTaller else 0f

    protected fun assertScrolledSteadilyToTheTop(seen: List<Pair<Int, Int>>, columns: Int) {
        assertEquals("Not at the top", 0 to 0, seen.last())
        val depths = seen.map { depth(it, columns) }
        assertTrue(
            "It went down on its way up: $seen",
            depths.zipWithNext().all { (a, b) -> b <= a },
        )
        assertTrue("It did not move over several frames: $seen", seen.count { it != 0 to 0 } >= 5)
    }

    protected fun nearTheTopEndsExactlyAtTheTop(columns: Int) {
        scrollTo(6 * columns)

        val seen = reselect()

        assertTrue("It jumped from row 6: $seen", seen.first().first >= 4 * columns)
        assertScrolledSteadilyToTheTop(seen, columns)
    }

    protected fun farDownJumpsOnceToAScreenFromTheTopThenScrolls(columns: Int) {
        val count = scrollTo(200)

        val seen = reselect()

        // The first frame shows the jump to [count] items from the top, and the spring's first
        // step from there; it never passes through the rows in between.
        val first = seen.first().first
        assertTrue(
            "First frame at $first, not near $count: $seen",
            first in count - 2 * columns..count,
        )
        assertScrolledSteadilyToTheTop(seen, columns)
    }

    /**
     * The rows above are not laid out, so their height is taken as that of those shown; once the
     * first shows, taller, the spring is aimed at the top from where it is, so the list arrives
     * there by the spring and not by a jump of the difference at the end.
     */
    protected fun aTallerFirstRowEndsAtTheTopWithoutAJump() {
        scrollTo(6)

        val seen = reselect()

        assertScrolledSteadilyToTheTop(seen, columns = 1)
        val lastBeforeTop = seen.last { it != 0 to 0 }
        assertEquals("A jump to the top from $lastBeforeTop: $seen", 0, lastBeforeTop.first)
        assertTrue(
            "A jump to the top from $lastBeforeTop: $seen",
            lastBeforeTop.second <= 2 * compose.density.density,
        )
    }

    protected fun aTouchStopsItAndTheNextTapStillWorks(columns: Int) {
        scrollTo(200)
        compose.mainClock.autoAdvance = false
        reselections.tryEmit(Tab.Favourites)
        repeat(4) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithTag(LIST).performTouchInput { down(center) }
        compose.mainClock.advanceTimeByFrame()
        val stopped = compose.runOnIdle { position() }
        assertTrue("It had not moved off the top yet", stopped != 0 to 0)
        repeat(30) { compose.mainClock.advanceTimeByFrame() }
        assertEquals("A touch did not stop it", stopped, compose.runOnIdle { position() })
        compose.onNodeWithTag(LIST).performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(stopped, position())

        assertScrolledSteadilyToTheTop(reselect(), columns)
    }

    private companion object {
        const val LIST = "list"
    }
}

/** With the motion Android's animation settings give by default. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class ScrollToTopTest : ScrollToTopWalks() {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    override val compose: ComposeContentTestRule = rule

    @Test
    fun aListNearTheTopEndsExactlyAtTheTop() {
        showList()
        nearTheTopEndsExactlyAtTheTop(columns = 1)
    }

    @Test
    fun aGridNearTheTopEndsExactlyAtTheTop() {
        showGrid()
        nearTheTopEndsExactlyAtTheTop(columns = 2)
    }

    @Test
    fun aListFarDownJumpsOnceToAScreenFromTheTopThenScrolls() {
        showList()
        farDownJumpsOnceToAScreenFromTheTopThenScrolls(columns = 1)
    }

    @Test
    fun aGridFarDownJumpsOnceToAScreenFromTheTopThenScrolls() {
        showGrid()
        farDownJumpsOnceToAScreenFromTheTopThenScrolls(columns = 2)
    }

    @Test
    fun aListWhoseFirstRowIsTallerEndsAtTheTopWithoutAJump() {
        showList(first = 200.dp)
        aTallerFirstRowEndsAtTheTopWithoutAJump()
    }

    @Test
    fun aTouchStopsAListAndTheNextTapStillTakesItToTheTop() {
        showList()
        aTouchStopsItAndTheNextTapStillWorks(columns = 1)
    }

    @Test
    fun aTouchStopsAGridAndTheNextTapStillTakesItToTheTop() {
        showGrid()
        aTouchStopsItAndTheNextTapStillWorks(columns = 2)
    }
}

/** With Android's Remove animations setting: at the top on the first frame, from anywhere. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class ScrollToTopWithoutAnimationsTest : ScrollToTopWalks() {
    @get:Rule
    val rule =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(effectContext = AnimationsRemoved),
        )

    override val compose: ComposeContentTestRule = rule

    @Test
    fun aListIsAtTheTopAtOnce() {
        showList()
        for (from in listOf(6, 200)) {
            scrollTo(from)
            assertEquals("From row $from", listOf(0 to 0), reselect(frames = 1))
        }
    }

    @Test
    fun aGridIsAtTheTopAtOnce() {
        showGrid()
        for (from in listOf(12, 200)) {
            scrollTo(from)
            assertEquals("From tile $from", listOf(0 to 0), reselect(frames = 1))
        }
    }
}
