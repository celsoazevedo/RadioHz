package com.celsoazevedo.radiohz.ui.stations

import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.view.inputmethod.InputMethodManager
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.requestFocus
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.SearchSort
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.keyboardPansTheWindow
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.util.Locale
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Back on the Stations page with a search showing, in the whole app (docs/features/stations.md,
 * actions; docs/features/frame-and-navigation.md, actions): text in the search bar or a country,
 * language or genre set holds Back, which clears the search and shows the page as it opens, the
 * home page from its top; the next Back leaves the app. The sort alone holds nothing. Back from a
 * page over Stations, or from another tab, returns to the search first. The back gesture clears it
 * when let go, and taken back leaves it.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class StationsBackTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** The search results are a paged list ([UiDispatcherReset]). */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    /** A station only the search for "jazz" finds, so that a row shown is a result. */
    private val found = SampleData.harbourJazz.copy(id = id(98), name = "Found Jazz")

    private fun show() {
        graph.stations.setList(ListKey.Search("jazz"), ListState.Showing(listOf(found)))
        graph.opensOnStations()
        compose.setContent { RadioHzApp(graph) }
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
    }

    private fun bar() = compose.onNode(hasSetTextAction())

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun assertLeft() =
        assertTrue("Back did not leave the app", compose.activity.isFinishing)

    private fun assertStayed() {
        assertFalse("Back left the app", compose.activity.isFinishing)
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
    }

    /** The page as it opens: the bar empty and not focused, the home page from its top. */
    private fun assertAsItOpens() {
        assertStayed()
        bar().assert(hasText("")).assertIsNotFocused()
        compose.onNodeWithContentDescription("Clear search").assertDoesNotExist()
        compose.row(found.name).assertDoesNotExist()
        compose.shortcut("Pop").assertIsDisplayed()
        compose.header("Popular in United Kingdom").assertIsDisplayed()
    }

    private fun search(text: String) {
        compose.searchFor(text)
        compose.awaitRow(found.name)
    }

    @Test
    fun backWithASearchShowingClearsItAndTheNextBackLeavesTheApp() {
        show()
        search("jazz")

        back()

        assertAsItOpens()
        back()
        assertLeft()
    }

    /** The keyboard down, as after Android's own first Back, but the bar still focused. */
    @Test
    fun backWithTheBarFocusedClearsTheSearchAndLetsGoOfTheFocus() {
        show()
        bar().performClick().performTextInput("jazz")
        bar().assertIsFocused()

        back()

        assertAsItOpens()
    }

    /**
     * With the keyboard up, the first Back closes it and nothing else, as Android's own does
     * everywhere, though the first letter typed switched the page's Back on after the keyboard
     * rose; the next Back clears the search.
     */
    @Test
    fun withTheKeyboardUpTheFirstBackClosesItAloneAndTheNextClearsTheSearch() {
        show()
        bar().performClick().performTextInput("jazz")
        keyboardUp(true)
        assertTrue(keyboard().isSoftInputVisible)

        back()

        assertStayed()
        assertFalse("The keyboard is still up", keyboard().isSoftInputVisible)
        bar().assert(hasText("jazz")).assertIsFocused()
        keyboardUp(false)
        back()
        assertAsItOpens()
    }

    /**
     * On Android 10 too, where Android pans the window over the keyboard: the window gets no inset
     * for it, only a visible frame the keyboard cuts, and is laid out again.
     */
    @Test
    @Config(sdk = [29])
    fun onAndroid10WithTheKeyboardUpTheFirstBackClosesItAloneAndTheNextClearsTheSearch() {
        show()
        bar().performClick().performTextInput("jazz")
        compose.keyboardPansTheWindow(true)
        assertTrue(keyboard().isSoftInputVisible)

        back()

        assertStayed()
        assertFalse("The keyboard is still up", keyboard().isSoftInputVisible)
        bar().assert(hasText("jazz")).assertIsFocused()
        compose.keyboardPansTheWindow(false)
        back()
        assertAsItOpens()
    }

    /**
     * With a keyboard, Back with the focus on a result, which the cleared search takes away, puts
     * the focus on the filter button, the last of the bar's controls: let go, Android would give it
     * to the bar, and the phone's keyboard would rise.
     */
    @Test
    fun withAKeyboardBackFromAResultPutsTheFocusOnTheFilterButton() {
        show()
        search("jazz")
        compose.useKeyboard()
        compose.row(found.name).requestFocus().assertIsFocused()

        back()

        assertAsItOpens()
        assertFalse("The phone's keyboard rose", keyboard().isSoftInputVisible)
        compose.onNodeWithContentDescription("Filters").assertIsFocused()
    }

    /** The same from Clear search, which goes as the bar empties. */
    @Test
    fun withAKeyboardBackFromClearSearchPutsTheFocusOnTheFilterButton() {
        show()
        search("jazz")
        compose.useKeyboard()
        compose.onNodeWithContentDescription("Clear search").requestFocus().assertIsFocused()

        back()

        assertAsItOpens()
        assertFalse("The phone's keyboard rose", keyboard().isSoftInputVisible)
        compose.onNodeWithContentDescription("Filters").assertIsFocused()
    }

    /**
     * The next Back clears the search also while the keyboard is still going down from the first:
     * it goes down over a few hundred milliseconds, in which two quick Escapes come.
     */
    @Test
    fun aBackWhileTheKeyboardGoesDownClearsTheSearch() {
        show()
        bar().performClick().performTextInput("jazz")
        keyboardUp(true)
        back()
        assertFalse("The keyboard is still up", keyboard().isSoftInputVisible)

        keyboardGoingDown()
        back()

        assertTrue(
            "A Back while the keyboard went down only closed it again: the search stayed",
            bar().fetchSemanticsNode().config[SemanticsProperties.EditableText].text.isEmpty(),
        )
        assertAsItOpens()
    }

    /** The keyboard's room, as Android gives it to the window: shown or not. */
    private fun keyboardUp(up: Boolean) {
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        compose.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(view, keyboardInsets(up)) }
        compose.waitForIdle()
    }

    /**
     * The keyboard starting to go down, as Android tells the window: the animation is prepared, the
     * insets it ends at are applied, and it starts, but has not ended.
     */
    private fun keyboardGoingDown() {
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        val animation = WindowInsetsAnimation(WindowInsets.Type.ime(), null, 300)
        val bounds =
            WindowInsetsAnimation.Bounds(
                android.graphics.Insets.NONE,
                android.graphics.Insets.of(0, 0, 0, 800),
            )
        compose.runOnUiThread {
            view.dispatchWindowInsetsAnimationPrepare(animation)
            ViewCompat.dispatchApplyWindowInsets(view, keyboardInsets(false))
            view.dispatchWindowInsetsAnimationStart(animation, bounds)
        }
        compose.waitForIdle()
    }

    private fun keyboardInsets(up: Boolean) =
        WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, if (up) 800 else 0))
            .setVisible(WindowInsetsCompat.Type.ime(), up)
            .build()

    private fun keyboard() =
        shadowOf(compose.activity.getSystemService(InputMethodManager::class.java))

    @Test
    fun backWithAFilterAloneClearsItAndItsChip() {
        graph.stations.setList(
            ListKey.Search(country = Country("PT")),
            ListState.Showing(listOf(found)),
        )
        show()
        compose.openFilters("Country")
        compose.scrollChoicesTo("Portugal")
        compose.choice("Portugal").performClick()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.awaitRow(found.name)
        compose.onNodeWithText("Portugal").assertIsDisplayed()

        back()

        assertAsItOpens()
        compose.onNodeWithText("Portugal").assertDoesNotExist()
        compose.openFilters()
        compose.row("Country").assert(hasText("Any"))
        compose.onNodeWithContentDescription("Close").performClick()
        compose.waitForIdle()
        back()
        assertLeft()
    }

    @Test
    fun backClearsTheTextTheFiltersAndTheSortTogether() {
        graph.stations.setList(
            ListKey.Search("jazz", tag = "jazz", sort = SearchSort.Name),
            ListState.Showing(listOf(found)),
        )
        show()
        compose.openFilters("Genre")
        compose.choice("Jazz").performClick()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.sortBy("Name")
        search("jazz")

        back()

        assertAsItOpens()
        compose.openFilters()
        compose.row("Genre").assert(hasText("Any"))
        // The next search is by popularity again.
        compose.row("Genre").performClick()
        compose.choice("Jazz").performClick()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.sortButton("Popular").assertExists()
    }

    /** Text too short for a search still shows in the bar: Back clears it and shows the top. */
    @Test
    fun backWithTextTooShortForASearchClearsItAndShowsTheHomePageFromItsTop() {
        longHome()
        show()
        bar().performTextInput("ja")
        compose.scrollTo(isHeading() and hasText("New stations"))
        compose.header("Popular in United Kingdom").assertIsNotDisplayed()

        back()

        assertStayed()
        bar().assert(hasText(""))
        compose.header("Popular in United Kingdom").assertIsDisplayed()
        compose.shortcut("Pop").assertIsDisplayed()
        back()
        assertLeft()
    }

    /**
     * The sort shows only over the results: with the text cleared by hand it holds no Back of its
     * own, and stays for the next search.
     */
    @Test
    fun theSortAloneShowsNoSearchAndBackLeavesTheApp() {
        show()
        compose.searchFor("jazz")
        compose.sortBy("Name")
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.waitForIdle()
        compose.sortButton("Name").assertDoesNotExist()

        back()

        assertLeft()
    }

    @Test
    fun theSortStaysForTheNextSearchUntilBackClearsIt() {
        show()
        compose.searchFor("jazz")
        compose.sortBy("Name")
        compose.onNodeWithContentDescription("Clear search").performClick()

        compose.searchFor("radio")

        compose.sortButton("Name").assertExists()
    }

    @Test
    fun withNoSearchBackLeavesTheAppAsBefore() {
        show()

        back()

        assertLeft()
    }

    /** Back on a full list opened over a bar with text returns to Stations, text and all. */
    @Test
    fun backFromAFullListReturnsToTheBarsTextBeforeClearingIt() {
        show()
        bar().performTextInput("ja")
        compose.shortcut("Pop").performClick()
        compose
            .onNodeWithTag(Destination.StationList(ListKey.Genre("pop")).toString())
            .assertIsDisplayed()

        back()

        assertStayed()
        bar().assert(hasText("ja"))
        back()
        assertAsItOpens()
        back()
        assertLeft()
    }

    /**
     * A Back pressed while a page opened from Stations is still coming in is that page's: it goes
     * back to Stations, whose search stays as it was. Stations is on screen under the page until
     * the move ends, but it is no longer the page the user is on.
     */
    @Test
    fun backWhileAFullListOpensGoesBackFromItAndLeavesTheSearch() {
        show()
        bar().performTextInput("ja")

        duringTheMove { compose.shortcut("Pop").performClick() }

        assertStayed()
        compose
            .onNodeWithTag(Destination.StationList(ListKey.Genre("pop")).toString())
            .assertDoesNotExist()
        bar().assert(hasText("ja"))
    }

    /** The same from the mini player, while Now playing comes up over Stations. */
    @Test
    fun backWhileNowPlayingOpensGoesBackFromItAndLeavesTheSearch() {
        graph.player.state.value = SampleData.playing
        show()
        search("jazz")

        duringTheMove { compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick() }

        assertStayed()
        compose.onNodeWithTag(Destination.NowPlaying.toString()).assertDoesNotExist()
        bar().assert(hasText("jazz"))
        compose.awaitRow(found.name)
    }

    /**
     * The same with Back in the same frame as the tap, before anything is composed again: the page
     * opened is the top of the back stack at once, so Back is already its.
     */
    @Test
    fun backInTheSameFrameAsTheTapThatOpensAFullListGoesBackFromIt() {
        show()
        bar().performTextInput("ja")

        duringTheMove(frames = 0) { compose.shortcut("Pop").performClick() }

        assertBackWasThePagesOver(Destination.StationList(ListKey.Genre("pop")))
        assertStayed()
        bar().assert(hasText("ja"))
    }

    /** And from the mini player, in the same frame as the tap that opens Now playing. */
    @Test
    fun backInTheSameFrameAsTheTapThatOpensNowPlayingGoesBackFromIt() {
        graph.player.state.value = SampleData.playing
        show()
        search("jazz")

        duringTheMove(frames = 0) { compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick() }

        assertBackWasThePagesOver(Destination.NowPlaying)
        assertStayed()
        bar().assert(hasText("jazz"))
        compose.awaitRow(found.name)
    }

    /** Asserts that Back left [page], opened over Stations, rather than clearing the search. */
    private fun assertBackWasThePagesOver(page: Destination) =
        assertTrue(
            "Back in the same frame as the tap cleared the search and left $page open",
            compose.onAllNodesWithTag(page.toString()).fetchSemanticsNodes().none(),
        )

    /**
     * Opens a page by [open], then presses Back [frames] frames into its move, and lets it all end.
     */
    private fun duringTheMove(frames: Int = 2, open: () -> Unit) {
        compose.mainClock.autoAdvance = false
        open()
        repeat(frames) { compose.mainClock.advanceTimeByFrame() }
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    /** Back from another tab returns to Stations with its search, then clears it. */
    @Test
    fun backFromAnotherTabReturnsToTheSearchBeforeClearingIt() {
        show()
        search("jazz")
        compose
            .onNode(hasText("Favourites") and hasAnyAncestor(hasTestTag(FrameTags.BOTTOM_BAR)))
            .performClick()
        compose.onNodeWithTag(Destination.Favourites.toString()).assertIsDisplayed()

        back()

        assertStayed()
        bar().assert(hasText("jazz"))
        compose.awaitRow(found.name)
        back()
        assertAsItOpens()
        back()
        assertLeft()
    }

    /**
     * Android's back gesture: while it is held the search stays as it is, taken back it leaves the
     * search, and let go it clears it.
     */
    @Test
    fun theBackGestureClearsTheSearchWhenLetGoAndLeavesItWhenTakenBack() {
        show()
        search("jazz")
        val dispatcher = compose.activity.onBackPressedDispatcher

        compose.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 400f, 0f, EDGE))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(100f, 400f, 0.5f, EDGE))
        }
        compose.waitForIdle()
        compose.row(found.name).assertIsDisplayed()
        bar().assert(hasText("jazz"))
        compose.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        compose.waitForIdle()
        assertStayed()
        compose.row(found.name).assertIsDisplayed()
        bar().assert(hasText("jazz"))

        compose.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 400f, 0f, EDGE))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(200f, 400f, 0.9f, EDGE))
            dispatcher.onBackPressed()
        }
        compose.waitForIdle()
        assertAsItOpens()
    }

    /** After Back the bar is as it opens: what is typed next is searched as ever. */
    @Test
    fun aSearchAfterBackIsSearchedAsEver() {
        show()
        search("jazz")
        back()

        search("jazz")

        bar().assert(hasText("jazz"))
        compose.onNodeWithContentDescription("Clear search").assertIsDisplayed()
    }

    /** Home sections of eight stations each, so that the page is several screens long. */
    private fun longHome() {
        val lists =
            listOf(
                ListKey.PopularInCountry(Country("GB")),
                ListKey.PopularWorldwide,
                ListKey.NewStations,
            )
        lists.forEachIndexed { i, list ->
            graph.stations.setList(list, ListState.Showing(stations("Home$i", 8, i * 8 + 1)))
        }
    }

    private fun stations(name: String, count: Int, from: Int): List<Station> =
        (from until from + count).map {
            SampleData.harbourJazz.copy(id = id(it), name = "$name ${it - from + 1}")
        }

    private fun id(n: Int) = "0a1b2c3d-0000-4000-8000-1000000000%02d".format(Locale.ROOT, n)

    private companion object {
        const val EDGE = BackEventCompat.EDGE_LEFT
    }
}
