package com.celsoazevedo.radiohz.ui.stations

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.SearchSort
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.isScrolledToTheTop
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.util.Locale
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The Stations tab tapped while the Stations page shows, in the whole app
 * (docs/features/stations.md, actions; docs/features/frame-and-navigation.md, actions): a search
 * showing is cleared as Back clears it, the sort with it, the results giving way to the home page
 * from its top; text too short for a search is cleared and the home page scrolls to its top; with
 * no search the home page scrolls to its top, the rows of shortcuts keeping their place. The bar
 * lets go of its focus, and so the keyboard, in touch mode; with a keyboard the focus stays on the
 * tab. The app stays open throughout.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class StationsTabAgainTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** The search results are a paged list ([UiDispatcherReset]). */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData().withHomeSections()

    /** A station only the search for "jazz" finds, so that a row shown is a result. */
    private val found = SampleData.harbourJazz.copy(id = id(98), name = "Found Jazz")

    private fun show() {
        graph.stations.setList(ListKey.Search("jazz"), ListState.Showing(listOf(found)))
        graph.opensOnStations()
        compose.setContent { RadioHzApp(graph) }
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
    }

    private fun bar() = compose.onNode(hasSetTextAction())

    private fun tab() =
        compose.onNode(
            hasText("Stations") and hasAnyAncestor(hasTestTag(FrameTags.BOTTOM_BAR)),
        )

    private fun tapTheTab() {
        tab().performClick()
        compose.waitForIdle()
    }

    /** The home page: the list that scrolls up and down, not a row of shortcuts. */
    private val homePage =
        SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

    /** The page as it opens: the bar empty, the home page from its top, the app still open. */
    private fun assertAsItOpens() {
        assertFalse("The tab left the app", compose.activity.isFinishing)
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
        bar().assert(hasText(""))
        compose.onNodeWithContentDescription("Clear search").assertDoesNotExist()
        compose.row(found.name).assertDoesNotExist()
        compose.onNode(homePage).assert(isScrolledToTheTop())
        compose.shortcut("Pop").assertIsDisplayed()
    }

    private fun keyboard() =
        shadowOf(
            ApplicationProvider.getApplicationContext<Context>()
                .getSystemService(InputMethodManager::class.java),
        )

    @Test
    fun withResultsShowingTheSearchIsClearedAndTheHomePageShowsFromItsTop() {
        show()
        compose.searchFor("jazz")
        compose.awaitRow(found.name)

        tapTheTab()

        assertAsItOpens()
        bar().assertIsNotFocused()
    }

    /** The text, the filters and the sort go together, as with Back. */
    @Test
    fun theTextTheFiltersAndTheSortAreClearedTogether() {
        graph.stations.setList(
            ListKey.Search("jazz", tag = "jazz", sort = SearchSort.Name),
            ListState.Showing(listOf(found)),
        )
        show()
        compose.openFilters("Genre")
        compose.choice("Jazz").performClick()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.sortBy("Name")
        compose.searchFor("jazz")
        compose.awaitRow(found.name)

        tapTheTab()

        assertAsItOpens()
        compose.openFilters()
        compose.row("Genre").assert(hasText("Any"))
        // The next search is by popularity again.
        compose.row("Genre").performClick()
        compose.choice("Jazz").performClick()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.sortButton("Popular").assertExists()
    }

    /** Text too short for a search over a scrolled home page: it goes, and the page scrolls up. */
    @Test
    fun textTooShortForASearchIsClearedAndTheHomePageScrollsToItsTop() {
        show()
        bar().performTextInput("ja")
        compose.scrollTo(isHeading() and hasText("New stations"))
        compose.shortcut("Pop").assertIsNotDisplayed()

        tapTheTab()

        assertAsItOpens()
    }

    /** With no search, the home page scrolls to its top, and a row of shortcuts keeps its place. */
    @Test
    fun withNoSearchTheHomePageScrollsToItsTopAndTheShortcutsStay() {
        show()
        compose
            .onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("Pop")))
            .performScrollToNode(hasText("Country music"))
        compose.shortcut("Pop").assertIsNotDisplayed()
        compose.scrollTo(isHeading() and hasText("New stations"))

        tapTheTab()

        assertFalse("The tab left the app", compose.activity.isFinishing)
        compose.onNode(homePage).assert(isScrolledToTheTop())
        compose.header("Genres").assertIsDisplayed()
        compose.shortcut("Country music").assertIsDisplayed()
        compose.shortcut("Pop").assertIsNotDisplayed()
    }

    /** In touch mode the bar lets go of its focus, so the keyboard goes down. */
    @Test
    fun aFocusedBarLetsGoOfItsFocusAndTheKeyboard() {
        show()
        bar().performClick().performTextInput("ja")
        bar().assertIsFocused()

        tapTheTab()

        bar().assertIsNotFocused().assert(hasText(""))
        assertFalse("The keyboard stayed up", keyboard().isSoftInputVisible)
    }

    /** With a keyboard, the tab chosen with Enter keeps the focus, and the search is cleared. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun withAKeyboardTheFocusStaysOnTheTab() {
        show()
        compose.searchFor("jazz")
        compose.awaitRow(found.name)
        compose.useKeyboard()
        tab().requestFocus().assertIsFocused()

        tab().performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()

        tab().assertIsFocused()
        assertAsItOpens()
    }

    private fun id(n: Int) = "0a1b2c3d-0000-4000-8000-1000000000%02d".format(Locale.ROOT, n)
}
