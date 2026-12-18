package com.celsoazevedo.radiohz.ui.history

import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.focusedLabel
import com.celsoazevedo.radiohz.testing.performServiceAction
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.recordings.RecordingsTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Text that only Listening shows: the session in progress. */
private const val LISTENING_TEXT = "17:50 - now · 2 songs"

/** Text that only Tracks shows: a song's title. */
private const val TRACKS_TEXT = "Low Tide"

/** Text that only Recordings shows: a saved recording's line. */
private const val RECORDINGS_TEXT = "Today, 16:30 · 32:10 · 23MB"

/**
 * History's tabs with a screen reader and a keyboard (docs/features/history.md; docs/quality.md,
 * accessibility): each tab's content, reached by a swipe, is accessible; the tabs stay the labelled
 * way to change tab and follow the content; a screen reader and the keyboard get only the page
 * shown; the pages offer the standard page actions.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class HistoryTabsAccessibilityTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    private fun show() =
        compose.showHistory(graph, recordings = { RecordingsTab(graph, RecordingNavigator()) })

    private fun pages() = compose.onNode(hasTabPages())

    private fun swipeToNext() = pages().performTouchInput { swipeLeft() }

    private fun tab(title: String) = compose.onNode(hasTab(title))

    /** Whether any node, merged or not, holds [text]. */
    private fun shows(text: String) =
        compose
            .onAllNodes(hasText(text, substring = true), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .isNotEmpty()

    @Test
    fun eachTabReachedByASwipeIsAccessible() {
        show()
        compose.assertAccessible()

        swipeToNext()
        tab("Tracks").assertIsSelected()
        compose.onNodeWithText(TRACKS_TEXT).assertIsDisplayed()
        compose.assertAccessible()

        swipeToNext()
        tab("Recordings").assertIsSelected()
        compose.onNodeWithText(RECORDINGS_TEXT).assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun eachTabIsATabAndTheSelectedOneFollowsASwipe() {
        show()
        val titles = listOf("Listening", "Tracks", "Recordings")
        titles.forEach { tab(it).assertIsDisplayed() }

        titles.indices.forEach { shown ->
            if (shown > 0) swipeToNext()
            titles.forEachIndexed { index, title ->
                if (index == shown) tab(title).assertIsSelected()
                else tab(title).assertIsNotSelected()
            }
        }
    }

    @Test
    fun aScreenReaderIsToldNothingOfATabNotShown() {
        show()
        assertTrue(shows(LISTENING_TEXT))
        assertTrue(!shows(TRACKS_TEXT) && !shows(RECORDINGS_TEXT))
        assertEverythingInThePagesIsOnThePageShown()

        swipeToNext()
        assertTrue(shows(TRACKS_TEXT))
        assertTrue(!shows(LISTENING_TEXT) && !shows(RECORDINGS_TEXT))
        assertEverythingInThePagesIsOnThePageShown()

        swipeToNext()
        assertTrue(shows(RECORDINGS_TEXT))
        assertTrue(!shows(LISTENING_TEXT) && !shows(TRACKS_TEXT))
        assertEverythingInThePagesIsOnThePageShown()
    }

    /** Page Right and Page Left, as TalkBack sends them, move a tab at a time, left to right. */
    @Test
    fun thePagesOfferThePageActions() {
        show()

        compose.performServiceAction(pages(), AccessibilityAction.ACTION_PAGE_RIGHT.id)
        tab("Tracks").assertIsSelected()
        compose.onNodeWithText(TRACKS_TEXT).assertIsDisplayed()

        compose.performServiceAction(pages(), AccessibilityAction.ACTION_PAGE_RIGHT.id)
        tab("Recordings").assertIsSelected()
        compose.onNodeWithText(RECORDINGS_TEXT).assertIsDisplayed()

        compose.performServiceAction(pages(), AccessibilityAction.ACTION_PAGE_LEFT.id)
        tab("Tracks").assertIsSelected()

        compose.performServiceAction(pages(), AccessibilityAction.ACTION_PAGE_LEFT.id)
        tab("Listening").assertIsSelected()
        compose.onNodeWithText(LISTENING_TEXT).assertIsDisplayed()
    }

    @Test
    fun scrollingThePagesToATabShowsIt() {
        show()

        pages().performSemanticsAction(SemanticsActions.ScrollToIndex) { scroll ->
            check(scroll(2))
        }

        tab("Recordings").assertIsSelected()
        compose.onNodeWithText(RECORDINGS_TEXT).assertIsDisplayed()
    }

    /**
     * The arrow keys move the focus along the tabs (Compose's own focus search: Material's tab rows
     * handle no keys, TabRow.kt and Tab.kt in Material3 1.5.0), and Enter chooses the tab focused.
     */
    @Test
    fun theArrowKeysMoveAlongTheTabsAndEnterChoosesOne() {
        show()
        compose.useKeyboard()
        tab("Listening").requestFocus()

        compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        assertEquals("Tracks", compose.focusedLabel())
        tab("Listening").assertIsSelected()

        compose.onRoot().performKeyInput { pressKey(Key.Enter) }
        tab("Tracks").assertIsSelected()
        compose.onNodeWithText(TRACKS_TEXT).assertIsDisplayed()
        assertEquals(1f, compose.tabPagesAt())

        compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        assertEquals("Recordings", compose.focusedLabel())
        compose.onRoot().performKeyInput { pressKey(Key.Enter) }
        tab("Recordings").assertIsSelected()
        compose.onNodeWithText(RECORDINGS_TEXT).assertIsDisplayed()
        assertEquals(2f, compose.tabPagesAt())
    }

    @Test fun tabFromTheTabsReachesOnlyThePageShown() = keysReachOnlyThePageShown(Key.Tab)

    @Test
    fun downFromTheTabsReachesOnlyThePageShown() = keysReachOnlyThePageShown(Key.DirectionDown)

    /**
     * On each tab, reached by a swipe, [key] pressed from the selected tab takes the focus into the
     * content, and every element it reaches lies on the page shown, with that page's tab selected.
     */
    private fun keysReachOnlyThePageShown(key: Key) {
        show()
        compose.useKeyboard()
        listOf("Listening", "Tracks", "Recordings").forEachIndexed { index, title ->
            if (index > 0) swipeToNext()
            tab(title).requestFocus()
            var reachedThePage = false
            repeat(PRESSES) {
                compose.onRoot().performKeyInput { pressKey(key) }
                val focused = compose.onNode(isFocused()).fetchSemanticsNode()
                if (focused.isInThePages()) {
                    reachedThePage = true
                    assertTrue(
                        "$title: the focus is on ${compose.focusedLabel()}, off the page shown",
                        focused.isOnThePageShown(),
                    )
                }
                tab(title).assertIsSelected()
            }
            assertTrue("$title: $key never reached the page", reachedThePage)
        }
    }

    /**
     * Every node inside the pages, merged or not, lies within the pages' bounds sideways: no part
     * of another tab is there, laid out off the screen, for a screen reader to reach.
     */
    private fun assertEverythingInThePagesIsOnThePageShown() {
        val outside =
            compose
                .onAllNodes(hasAnyAncestor(hasTabPages()), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .filterNot { it.isOnThePageShown() }
        assertEquals(emptyList<String>(), outside.map { it.config.toString() })
    }

    private fun SemanticsNode.isInThePages(): Boolean {
        val pages = pages().fetchSemanticsNode()
        var parent = this.parent
        while (parent != null) {
            if (parent.id == pages.id) return true
            parent = parent.parent
        }
        return false
    }

    /** Whether this node lies within the pages' bounds sideways, its unclipped place included. */
    private fun SemanticsNode.isOnThePageShown(): Boolean {
        val pages = pages().fetchSemanticsNode()
        val left = pages.positionInRoot.x
        val right = left + pages.size.width
        val start = positionInRoot.x
        return start >= left - 1 && start + size.width <= right + 1
    }

    private companion object {
        /** Presses of a key from a tab: enough to pass the tabs and reach a few rows. */
        const val PRESSES = 6
    }
}

/** Each tab's content reached by a swipe, at 200% text: nothing cut off, every target large. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi", fontScale = 2f)
class HistoryTabsLargeTextTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    @Test
    fun eachTabReachedByASwipeIsAccessible() {
        compose.showHistory(graph, recordings = { RecordingsTab(graph, RecordingNavigator()) })
        compose.assertAccessible()

        compose.onNode(hasTabPages()).performTouchInput { swipeLeft() }
        compose.onNode(hasTab("Tracks")).assertIsSelected()
        compose.onNodeWithText(TRACKS_TEXT).assertIsDisplayed()
        compose.assertAccessible()

        compose.onNode(hasTabPages()).performTouchInput { swipeLeft() }
        compose.onNode(hasTab("Recordings")).assertIsSelected()
        compose.onNodeWithText(RECORDINGS_TEXT).assertIsDisplayed()
        compose.assertAccessible()
    }
}
