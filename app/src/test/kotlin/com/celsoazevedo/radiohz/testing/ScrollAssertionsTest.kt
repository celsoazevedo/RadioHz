package com.celsoazevedo.radiohz.testing

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.ui.theme.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Proves that assertScrollsClear() passes a list clipped under its header and clear of what is
 * below, and a last item taller than the list, or than its room at the list's end, whose end shows,
 * and fails on content drawn under the header or the status bar, on a last item under what is below
 * or under the navigation bar, on a last item that never shows whole or, taller than the list,
 * whose end never shows, and on a page with nothing to scroll; and that setContentUnder() gives the
 * page the system bars.
 */
@RunWith(AndroidJUnit4::class)
class ScrollAssertionsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun passesAListPaddedUnderItsHeader() {
        compose.setContent { Page { padding -> Rows(Modifier.padding(padding)) } }

        compose.assertScrollsClear()
    }

    @Test
    fun failsOnRowsDrawnUnderTheHeader() {
        compose.setContent { Page { padding -> Rows(contentPadding = padding) } }

        assertFails("in the header or the status bar")
    }

    @Test
    fun failsOnRowsDrawnUnderTheStatusBar() {
        compose.setContentUnder(PHONE_SYSTEM_BARS) { Rows() }

        assertFails("in the header or the status bar", PHONE_SYSTEM_BARS)
    }

    @Test
    fun passesAListClearOfTheSystemBars() {
        compose.setContentUnder(PHONE_SYSTEM_BARS) {
            Rows(Modifier.windowInsetsPadding(WindowInsets.systemBars))
        }

        compose.assertScrollsClear(bars = PHONE_SYSTEM_BARS)
    }

    @Test
    fun failsOnALastRowUnderTheNavigationBar() {
        compose.setContentUnder(PHONE_SYSTEM_BARS) {
            Rows(Modifier.windowInsetsPadding(WindowInsets(top = PHONE_SYSTEM_BARS.statusBar)))
        }

        assertFails("under the navigation bar", PHONE_SYSTEM_BARS)
    }

    @Test
    fun failsOnALastRowUnderWhatIsBelowTheList() {
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                Rows()
                Text(BELOW, Modifier.align(Alignment.BottomCenter).height(64.dp))
            }
        }

        assertFails("is under node")
    }

    /** A row shorter than the list, laid out past the content's end, which the list's edge cuts. */
    @Test
    fun failsOnALastRowThatNeverShowsWhole() {
        compose.setContent {
            Column(Modifier.height(100.dp).verticalScroll(rememberScrollState())) {
                repeat(4) { Text("Row $it", Modifier.height(48.dp)) }
                Text(BELOW, Modifier.offset(y = 24.dp).height(48.dp))
            }
        }

        assertFails("is not whole")
    }

    /** A row taller than the list cannot show whole: its end shows at the end of the list. */
    @Test
    fun passesALastRowTallerThanTheListWhoseEndShows() {
        compose.setContent {
            Page { padding -> Rows(Modifier.padding(padding).height(100.dp), rowHeight = 150.dp) }
        }

        compose.assertScrollsClear()
    }

    /**
     * A row shorter than the list but taller than its room at the list's end, the list's height
     * less the space the list keeps under its last row, cannot show whole either: a row of 90 dp,
     * in a list of 100 dp that keeps 16 dp under it. Its end shows above that space.
     */
    @Test
    fun passesALastRowTallerThanItsRoomAtTheEndWhoseEndShows() {
        compose.setContent {
            Page { padding ->
                Rows(
                    Modifier.padding(padding).height(100.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    rowHeight = 90.dp,
                )
            }
        }

        compose.assertScrollsClear()
    }

    /** A row taller than the list, laid out past the content's end: its end never shows. */
    @Test
    fun failsOnALastRowTallerThanTheListWhoseEndNeverShows() {
        compose.setContent {
            Column(Modifier.height(100.dp).verticalScroll(rememberScrollState())) {
                repeat(4) { Text("Row $it", Modifier.height(48.dp)) }
                Text(BELOW, Modifier.offset(y = 24.dp).height(150.dp))
            }
        }

        assertFails("its end does not show")
    }

    /** A row taller than the list whose end lies under what is below the list. */
    @Test
    fun failsOnALastRowTallerThanTheListUnderWhatIsBelowIt() {
        compose.setContent {
            Box(Modifier.height(200.dp)) {
                Rows(rowHeight = 300.dp)
                Text(BELOW, Modifier.align(Alignment.BottomCenter).height(64.dp))
            }
        }

        assertFails("is under node")
    }

    @Test
    fun failsOnAPageWithNothingToScroll() {
        compose.setContent { Rows(count = 2) }

        assertFails("Nothing on the page scrolls")
    }

    @Test
    fun aListIsScrolledToTheTopOnlyAtItsTop() {
        compose.setContent { Rows() }
        val list = compose.onNode(hasScrollToIndexAction())
        list.assert(isScrolledToTheTop())

        list.performScrollToIndex(1)

        list.assert(!isScrolledToTheTop())
        // Not a list at all.
        compose.onNodeWithText("Row 5").assert(!isScrolledToTheTop())
    }

    /** A header over a list scrolled well down, and a way to take the list to its top. */
    private fun showScrolled(
        header: () -> String = { HEADER },
    ): (suspend (LazyListState) -> Unit) -> Unit {
        lateinit var list: LazyListState
        lateinit var scope: CoroutineScope
        compose.setContent {
            list = rememberLazyListState(initialFirstVisibleItemIndex = 40)
            scope = rememberCoroutineScope()
            Column {
                Text(header(), Modifier.fillMaxWidth().height(56.dp))
                LazyColumn(Modifier.fillMaxSize(), state = list) {
                    items(50) { Text("Row $it", Modifier.fillMaxWidth().height(48.dp)) }
                }
            }
        }
        return { scroll -> scope.launch { scroll(list) } }
    }

    private val theList = hasScrollToIndexAction()

    @Test
    fun scrollingToTheTopByMotionPasses() {
        val scroll = showScrolled()

        compose.assertScrollsToTheTop(theList, limitMillis = 300) { scroll(Motion::scrollToTop) }
    }

    @Test
    fun scrollingToTheTopFailsWhenItIsThereAtOnce() {
        val scroll = showScrolled()

        assertScrollFails("At the top on the first frame") { scroll { it.scrollToItem(0) } }
    }

    @Test
    fun scrollingToTheTopFailsWhenItTakesLongerThanTheLimit() {
        val scroll = showScrolled()

        assertScrollFails("Not at its top", limitMillis = 48) { scroll(Motion::scrollToTop) }
    }

    @Test
    fun scrollingToTheTopFailsWhenSomethingOutsideTheListChanges() {
        var header by mutableStateOf(HEADER)
        val scroll = showScrolled { header }

        assertScrollFails("outside it changed") {
            header = "Another"
            scroll(Motion::scrollToTop)
        }
    }

    @Test
    fun scrollingToTheTopFailsWhenTheListGoesDown() {
        val scroll = showScrolled()

        assertScrollFails("it went down") {
            scroll { it.animateScrollBy(2_000f, Motion.spatial()) }
        }
    }

    private fun assertScrollFails(problem: String, limitMillis: Long = 300, change: () -> Unit) {
        val error =
            assertThrows(AssertionError::class.java) {
                compose.assertScrollsToTheTop(theList, limitMillis, change)
            }
        assertTrue(error.message, error.message!!.contains(problem))
    }

    private fun assertFails(problem: String, bars: SystemBars = SystemBars(0.dp, 0.dp)) {
        val error =
            assertThrows(AssertionError::class.java) { compose.assertScrollsClear(bars = bars) }
        assertTrue(error.message, error.message!!.contains(problem))
    }

    /** A page with a header 56 dp tall as its Scaffold's top bar, over [content]. */
    @Composable
    private fun Page(content: @Composable (PaddingValues) -> Unit) {
        Scaffold(topBar = { Text(HEADER, Modifier.fillMaxWidth().height(56.dp)) }) { content(it) }
    }

    @Composable
    private fun Rows(
        modifier: Modifier = Modifier,
        contentPadding: PaddingValues = PaddingValues(),
        count: Int = 50,
        rowHeight: Dp = 48.dp,
    ) {
        LazyColumn(modifier.fillMaxSize(), contentPadding = contentPadding) {
            items(count) { Text("Row $it", Modifier.fillMaxWidth().height(rowHeight)) }
        }
    }

    private companion object {
        const val HEADER = "Header"
        const val BELOW = "Below"
    }
}
