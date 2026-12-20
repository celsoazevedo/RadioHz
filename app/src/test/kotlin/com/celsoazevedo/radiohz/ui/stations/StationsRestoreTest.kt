package com.celsoazevedo.radiohz.ui.stations

import android.os.Handler
import android.os.Looper
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.DataTestRig
import com.celsoazevedo.radiohz.data.RefreshStatus
import com.celsoazevedo.radiohz.data.api.storedKey
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.SearchSort
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.stationRow
import com.celsoazevedo.radiohz.data.testStationId
import com.celsoazevedo.radiohz.data.toModel
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.testing.PagedListReader
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.throughAParcel
import com.celsoazevedo.radiohz.testing.waitWhileTheScreenRuns
import com.celsoazevedo.radiohz.ui.components.LocalAppMenuActions
import com.celsoazevedo.radiohz.ui.components.LocalLogoLoader
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.ProvideFavouriteActions
import com.celsoazevedo.radiohz.ui.components.ProvidePlayerActions
import com.celsoazevedo.radiohz.ui.components.RecordedMenuActions
import com.celsoazevedo.radiohz.ui.components.TEST_CLOCK
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The Stations page and a full list come back as they were after rotation and after Android ends
 * the process in the background (docs/features/stations.md, filters; docs/quality.md): the text in
 * the search bar, the search, the filters, the open page of the filters, and the place in the home
 * page, its chips, a full list and the search results. After the process ends, the view models are
 * new and made from what the saved state kept, written to a parcel and read back as Android does.
 * Also the search results with long lists, read from the real database and fed by a local server
 * standing in for radio-browser, and states and actions of the results.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class StationsRestoreTest {
    private val compose = createComposeRule()
    private val rig = DataTestRig(recordStatements = true)

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(rig).around(UiDispatcherReset()).around(compose)

    private val restoration = StateRestorationTester(compose)
    private val graph = TestAppGraph().withSampleData()
    private val navigator = RecordingNavigator()
    private val snackbars = SnackbarHostState()
    private val menu = RecordedMenuActions().actions

    /** The window's layout, which a resize changes while the screen stays. */
    private var layout by mutableStateOf(WindowLayout())

    /**
     * The window's layout once the screen is made again, as a phone turned on its side gives it:
     * the saved state is written in the old layout and read in the new one.
     */
    private var layoutWhenMadeAgain: WindowLayout? = null

    /** The activity's Back, as the system sends it. */
    private var backDispatcher: OnBackPressedDispatcher? = null

    private fun back() {
        compose.runOnUiThread { checkNotNull(backDispatcher).onBackPressed() }
        compose.waitForIdle()
    }

    private fun show(content: @Composable () -> Unit) {
        restoration.setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            val madeIn = remember { layoutWhenMadeAgain }
            RadioHzTheme(mode = Mode.Light) {
                CompositionLocalProvider(
                    LocalClock provides TEST_CLOCK,
                    LocalLogoLoader provides graph.logoStore.imageLoader,
                    LocalAppMenuActions provides menu,
                    LocalSnackbarHostState provides snackbars,
                    LocalWindowLayout provides (madeIn ?: layout),
                ) {
                    ProvidePlayerActions(graph.player) {
                        ProvideFavouriteActions(graph.favourites) {
                            Surface {
                                Box {
                                    Column { content() }
                                    SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // The Stations page, over the fakes or the rig.

    private var savedState = SavedStateHandle()

    private fun stationsModel(withRig: Boolean = false) =
        if (withRig) {
            StationsViewModel(
                rig.stations,
                graph.ownStations,
                rig.references,
                rig.favourites,
                rig.settings,
                graph.player,
                savedState,
            )
        } else {
            StationsViewModel(
                graph.stations,
                graph.ownStations,
                graph.references,
                graph.favourites,
                graph.settings,
                graph.player,
                savedState,
            )
        }

    /** The Stations page's view model; replaced when the process ends. */
    private var model: StationsViewModel? = null

    private fun showStations(withRig: Boolean = false) {
        model = stationsModel(withRig)
        // One lambda for the life of the test: the saved state is keyed by where it is composed.
        show { StationsScreen(checkNotNull(model), navigator) }
    }

    /** Rotation: the screen is made again; the view model stays. */
    private fun rotate() = restoration.emulateSavedInstanceStateRestore()

    /**
     * The process ends: the screen is made again from its saved state, and the Stations page's view
     * model from what its saved state kept, through a parcel.
     */
    private fun endTheProcess(withRig: Boolean = false) {
        savedState = throughAParcel(savedState)
        model = stationsModel(withRig)
        restoration.emulateSavedInstanceStateRestore()
    }

    private fun bar() =
        compose.onNode(hasSetTextAction() and hasContentDescription("Search stations"))

    private fun type(text: String) = bar().performTextInput(text)

    private fun submit(text: String) {
        bar().performTextReplacement(text)
        bar().performImeAction()
    }

    /** Lets [millis] pass on the main looper, where the search bar's wait runs. */
    private fun pass(millis: Long) {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        compose.waitForIdle()
    }

    private fun stations(name: String, count: Int, from: Int = 1): List<Station> =
        (from until from + count).map {
            SampleData.harbourJazz.copy(id = testStationId(it), name = "$name ${it - from + 1}")
        }

    private fun list() = compose.onNode(hasScrollToIndexAction())

    private fun await(condition: () -> Boolean) = compose.waitUntil(TIMEOUT, condition)

    /** The number of the first station row on screen, as in "Station 12"; null when none shows. */
    private fun firstShown(): Int? =
        compose
            .onAllNodes(hasText(PREFIX, substring = true) and !hasSetTextAction())
            .fetchSemanticsNodes()
            .filter { it.layoutInfo.isPlaced }
            .minByOrNull { it.boundsInRoot.top }
            ?.config
            ?.get(SemanticsProperties.Text)
            ?.first()
            ?.text
            ?.removePrefix(PREFIX)
            ?.toIntOrNull()

    private fun settled(): Int {
        compose.waitForIdle()
        await { firstShown() != null }
        return checkNotNull(firstShown())
    }

    // The search bar, the search, the filters and the open page of the filters.

    @Test
    fun afterRotationTextTypedButNotYetSearchedIsStillInTheBarAndIsSearchedAfterTheWait() {
        graph.stations.setList(ListKey.Search("jazz fm"), ListState.Showing(stations("Fm", 3)))
        showStations()
        type("jazz fm")

        rotate()

        bar().assert(hasText("jazz fm"))
        compose.header("Genres").assertExists()
        pass(1_100)
        compose.awaitRow("Fm 1")
    }

    @Test
    fun afterTheProcessEndsTextTypedButNotYetSearchedIsStillInTheBarAndIsSearchedAfterTheWait() {
        graph.stations.setList(ListKey.Search("jazz fm"), ListState.Showing(stations("Fm", 3)))
        showStations()
        type("jazz fm")

        endTheProcess()

        bar().assert(hasText("jazz fm"))
        pass(1_100)
        compose.awaitRow("Fm 1")
    }

    /** Searches "harbour" with the genre Jazz, and leaves the filters open on the countries. */
    private fun searchWithAFilterAndOpenTheCountries() {
        val search = ListKey.Search("harbour", tag = "jazz", sort = SearchSort.Name)
        graph.stations.setList(search, ListState.Showing(stations("Found", 3)))
        showStations()
        compose.openFilters("Genre")
        compose.choice("Jazz").performClick()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.sortBy("Name")
        submit("harbour")
        compose.awaitRow("Found 1")
        compose.openFilters("Country")
        compose.header("Country").assertExists()
    }

    /**
     * The search with its filter and sort, and the Country page open. What was typed in the page's
     * own search bar is the sheet's window's to keep: [FilterSearchRotationTest].
     */
    private fun assertTheSearchWithItsFilterAndTheCountriesOpen() {
        compose.header("Country").assertExists()
        bar().assert(hasText("harbour"))
        compose.onNodeWithContentDescription("Back").performClick()
        compose.row("Genre").assert(hasText("Jazz"))
        compose.onNodeWithContentDescription("Close").performClick()
        compose.awaitRow("Found 1")
        compose.onNodeWithText("Jazz").assertIsDisplayed()
        compose.sortButton("Name").assertExists()
    }

    @Test
    fun afterRotationTheSearchItsFilterAndTheOpenPageOfTheFiltersComeBack() {
        searchWithAFilterAndOpenTheCountries()

        rotate()

        assertTheSearchWithItsFilterAndTheCountriesOpen()
    }

    @Test
    fun afterTheProcessEndsTheSearchItsFilterAndTheOpenPageOfTheFiltersComeBack() {
        searchWithAFilterAndOpenTheCountries()

        endTheProcess()

        assertTheSearchWithItsFilterAndTheCountriesOpen()
    }

    @Test
    fun afterTheProcessEndsWithASearchDueNoHomeSectionIsRead() {
        graph.stations.setList(ListKey.Search("jazz"), ListState.Showing(stations("Found", 3)))
        showStations()
        submit("jazz")
        compose.awaitRow("Found 1")
        val before = graph.stations.opened.size

        endTheProcess()
        compose.awaitRow("Found 1")

        assertEquals(
            listOf<ListKey>(ListKey.Search("jazz")),
            graph.stations.opened.drop(before),
        )
    }

    // The place in the home page and in its rows of shortcuts.

    /** Home sections of eight stations each, so that the page is several screens long. */
    private fun longHome() {
        val lists =
            listOf(
                ListKey.PopularInCountry(Country("GB")),
                ListKey.PopularWorldwide,
                ListKey.MostVoted,
                ListKey.NewStations,
            )
        lists.forEachIndexed { i, list ->
            graph.stations.setList(list, ListState.Showing(stations("Home$i", 8, from = i * 8 + 1)))
        }
    }

    private fun scrollHomeToNewStations() {
        longHome()
        showStations()
        compose.scrollTo(isHeading() and hasText("New stations"))
        compose.header("New stations").assertIsDisplayed()
        compose.header("Genres").assertIsNotDisplayed()
    }

    private fun assertHomeAtNewStations() {
        compose.waitForIdle()
        compose.header("New stations").assertIsDisplayed()
        compose.header("Genres").assertIsNotDisplayed()
    }

    @Test
    fun afterRotationTheHomePageKeepsItsPlace() {
        scrollHomeToNewStations()

        rotate()

        assertHomeAtNewStations()
    }

    @Test
    fun afterTheProcessEndsTheHomePageKeepsItsPlace() {
        scrollHomeToNewStations()

        endTheProcess()

        assertHomeAtNewStations()
    }

    // Back with a search showing clears it, for the process too.

    @Test
    fun afterBackClearedTheSearchAndTheProcessEndsThePageIsAsItOpens() {
        graph.stations.setList(ListKey.Search("jazz"), ListState.Showing(stations("Found", 3)))
        showStations()
        submit("jazz")
        compose.awaitRow("Found 1")
        back()

        endTheProcess()

        bar().assert(hasText(""))
        compose.header("Genres").assertExists()
        compose.row("Found 1").assertDoesNotExist()
        pass(1_100)
        compose.row("Found 1").assertDoesNotExist()
    }

    @Test
    fun afterBackClearedASearchTheHomePageStillKeepsItsPlaceWhenTheProcessEnds() {
        longHome()
        graph.stations.setList(ListKey.Search("jazz"), ListState.Showing(stations("Found", 3)))
        showStations()
        submit("jazz")
        compose.awaitRow("Found 1")
        back()
        compose.scrollTo(isHeading() and hasText("New stations"))
        compose.header("New stations").assertIsDisplayed()

        endTheProcess()

        assertHomeAtNewStations()
    }

    /**
     * In one column: the genres, the countries, then three sections of a header and eight lines
     * each.
     */
    private fun scrollHomeToNewStationsInOneColumn() {
        longHome()
        showStations()
        list().performScrollToIndex(20)
        compose.header("New stations").assertIsDisplayed()
        compose.header("Genres").assertIsNotDisplayed()
    }

    // A phone turned on its side shows two columns, and the page must come back as it was
    // (docs/features/stations.md, filters); docs/quality.md has no line on rotation yet.
    @Test
    fun afterRotationToTwoColumnsTheHomePageKeepsItsPlace() {
        scrollHomeToNewStationsInOneColumn()

        layoutWhenMadeAgain = WindowLayout(WidthClass.Medium)
        rotate()

        compose.header("New stations").assertIsDisplayed()
    }

    // After the process ends the page comes back as it was (docs/features/stations.md, filters),
    // also when the phone was turned on its side meanwhile.
    @Test
    fun afterTheProcessEndsInTwoColumnsTheHomePageKeepsItsPlace() {
        scrollHomeToNewStationsInOneColumn()

        layoutWhenMadeAgain = WindowLayout(WidthClass.Medium)
        endTheProcess()

        compose.header("New stations").assertIsDisplayed()
    }

    /** The same change of columns without the screen made again keeps the place. */
    @Test
    fun resizingToTwoColumnsKeepsTheHomePagesPlace() {
        scrollHomeToNewStationsInOneColumn()

        layout = WindowLayout(WidthClass.Medium)
        compose.waitForIdle()

        compose.header("New stations").assertIsDisplayed()
        compose.header("Genres").assertIsNotDisplayed()
    }

    @Test
    fun afterRotationToTwoColumnsTheSearchResultsKeepTheirPlace() {
        val shown = searchJazzAndScrollDeep()

        layoutWhenMadeAgain = WindowLayout(WidthClass.Medium)
        rotate()

        assertTrue(settled() in shown - 1..shown)
    }

    /** Scrolls the genres and the countries each to its end. */
    private fun scrollShortcutsToTheEnd() {
        longHome()
        graph.references.countriesByStations.value =
            ListState.Showing(SampleData.countriesByStations)
        showStations()
        compose.shortcut("Country music").performScrollTo()
        compose.shortcut("Canada").performScrollTo()
        assertShortcutsAtTheEnd()
    }

    private fun assertShortcutsAtTheEnd() {
        compose.waitForIdle()
        compose.shortcut("Country music").assertIsDisplayed()
        compose.shortcut("Pop").assertIsNotDisplayed()
        compose.shortcut("Canada").assertIsDisplayed()
        compose.shortcut("United Kingdom").assertIsNotDisplayed()
    }

    @Test
    fun afterRotationTheShortcutsKeepTheirPlace() {
        scrollShortcutsToTheEnd()

        rotate()

        assertShortcutsAtTheEnd()
    }

    @Test
    fun afterTheProcessEndsTheShortcutsKeepTheirPlace() {
        scrollShortcutsToTheEnd()

        endTheProcess()

        assertShortcutsAtTheEnd()
    }

    // The place in a full list and in the search results, read from the real database.

    /** [count] saved rows, "Station 1" to "Station <count>", for [list], fresh. */
    private fun DataTestRig.saved(list: ListKey, count: Int) = runBlocking {
        givenList(list, ListState.Showing((1..count).map { stationRow(it).toModel() }))
    }

    /** The home page's lists, saved and fresh, so that showing it fetches nothing. */
    private fun DataTestRig.savedHome() = runBlocking {
        homeSections(null, null).forEachIndexed { i, list ->
            givenList(list, ListState.Showing(listOf(stationRow(90_000 + i, "Home $i").toModel())))
        }
        givenCountries(ListState.Showing(SampleData.countriesByStations))
    }

    private val drained = mutableListOf<RecordedRequest>()

    /** Every station search the server has had for [text]. */
    private fun DataTestRig.searchesFor(text: String): List<RecordedRequest> {
        while (true) drained += server.server.takeRequest(0, TimeUnit.SECONDS) ?: break
        return drained.filter { it.url.queryParameter("name") == text }
    }

    /** A full list's view model; replaced when the process ends. */
    private var listModel: StationListViewModel? = null

    private fun showFullList(rig: DataTestRig, list: ListKey) {
        listModel = StationListViewModel(list, rig.stations, rig.favourites, graph.player)
        show { StationListScreen(checkNotNull(listModel), list, navigator) }
    }

    private fun scrollTo(index: Int): Int {
        await { firstShown() != null }
        list().performScrollToIndex(index)
        val shown = settled()
        assertTrue("At $shown", shown in index + 1..index + 2)
        return shown
    }

    @Test
    fun afterRotationAFullListKeepsItsPlace() {
        rig.saved(ListKey.PopularWorldwide, 500)
        showFullList(rig, ListKey.PopularWorldwide)
        val shown = scrollTo(300)

        rotate()

        assertEquals(shown, settled())
    }

    @Test
    fun afterTheProcessEndsAFullListKeepsItsPlace() =
        assertAFullListKeepsItsPlaceWhenTheProcessEnds(ListKey.PopularWorldwide)

    @Test
    fun afterTheProcessEndsTheFullListOfTheAppsLanguageKeepsItsPlace() =
        assertAFullListKeepsItsPlaceWhenTheProcessEnds(
            ListKey.PopularInLanguage(Language("en", "english")),
        )

    @Test
    fun afterTheProcessEndsTheFullListOfTheMostVotedKeepsItsPlace() =
        assertAFullListKeepsItsPlaceWhenTheProcessEnds(ListKey.MostVoted)

    private fun assertAFullListKeepsItsPlaceWhenTheProcessEnds(list: ListKey) {
        rig.saved(list, 500)
        showFullList(rig, list)
        val shown = scrollTo(300)

        listModel = StationListViewModel(list, rig.stations, rig.favourites, graph.player)
        restoration.emulateSavedInstanceStateRestore()

        assertEquals("$list", shown, settled())
    }

    private fun searchJazzAndScrollDeep(): Int {
        rig.savedHome()
        rig.saved(ListKey.Search("jazz"), 500)
        showStations(withRig = true)
        submit("jazz")
        return scrollTo(300)
    }

    @Test
    fun afterRotationTheSearchResultsKeepTheirPlace() {
        val shown = searchJazzAndScrollDeep()

        rotate()

        assertEquals(shown, settled())
    }

    @Test
    fun afterTheProcessEndsTheSearchResultsKeepTheirPlaceAndAreNotFetchedAgain() {
        val shown = searchJazzAndScrollDeep()

        endTheProcess(withRig = true)

        assertEquals(shown, settled())
        assertEquals(emptyList<RecordedRequest>(), rig.searchesFor("jazz"))
    }

    @Test
    fun theSameSearchAgainKeepsThePlaceAndFetchesNothing() {
        val shown = searchJazzAndScrollDeep()

        bar().performImeAction()
        assertEquals(shown, firstShown())
        compose.onNodeWithContentDescription("Loading").assertDoesNotExist()
        submit(" jazz ")

        assertEquals(shown, settled())
        assertEquals(emptyList<RecordedRequest>(), rig.searchesFor("jazz"))
    }

    // Long search results.

    /**
     * Search results fed by radio-browser as the user scrolls keep the user's place each time a
     * page is added, down to the end of the list and back, as a full list does
     * (StationListPlaceTest).
     */
    @Test
    fun theStationShownInTheResultsStaysWhereItIsAsPagesAreAdded() {
        rig.savedHome()
        rig.saved(ListKey.Search("jazz"), ROWS)
        // The server has every row; the phone has none, so they are fetched a page at a time.
        rig.database.openHelper.writableDatabase.execSQL(
            "DELETE FROM lists WHERE key LIKE 'name=jazz%'",
        )
        showStations(withRig = true)
        submit("jazz")
        await { firstShown() != null }

        var shown = checkNotNull(firstShown())
        var swipes = 0
        while (shown < ROWS - SCREEN) {
            assertTrue("Stuck at $shown", ++swipes < MAX_SWIPES)
            assertEquals("Moved while still, at $shown", shown, firstShown())
            list().performTouchInput { swipeUp(durationMillis = 1_000) }
            val now = settled()
            assertTrue("Jumped from $shown to $now", now in shown..shown + SCREEN)
            shown = now
        }
        // The end: the last row shows, and the page of fewer than 50 rows ended the list.
        list().performScrollToIndex(ROWS - 1)
        compose.awaitRow("Station $ROWS")
        list().performTouchInput { swipeUp(durationMillis = 300) }
        compose.waitForIdle()
        assertEquals(ROWS / 50 + 1, rig.searchesFor("jazz").size)

        while (shown > SCREEN) {
            assertTrue("Stuck at $shown", ++swipes < MAX_SWIPES)
            list().performTouchInput { swipeDown(durationMillis = 1_000) }
            val now = settled()
            assertTrue("Jumped from $shown to $now", now in shown - SCREEN..shown)
            shown = now
        }
    }

    /**
     * Another search opens at its first row, not at the place reached in the last: a search with a
     * saved copy shows at once, in the same grid.
     */
    @Test
    fun anotherSearchOpensAtItsFirstRow() {
        rig.savedHome()
        rig.saved(ListKey.Search("jazz"), 500)
        rig.saved(ListKey.Search("rock"), 500)
        showStations(withRig = true)
        submit("jazz")
        scrollTo(300)

        submit("rock")

        assertEquals(1, settled())
    }

    /**
     * A search that starts as the test ends, as one whose wait ends then would, reads an open
     * database: the screen and its view models are gone before the database closes (DataTestRig).
     */
    @Test
    fun aSearchStartingAsTheTestEndsReadsAnOpenDatabase() {
        rig.savedHome()
        rig.saved(ListKey.Search("jazz"), 50)
        rig.saved(ListKey.Search("rock"), 50)
        showStations(withRig = true)
        submit("jazz")
        settled()

        Handler(Looper.getMainLooper()).post { checkNotNull(model).search("rock") }
    }

    /**
     * [SAVED_PAGES] saved pages of 50 rows: the results reach the end and come back to the top.
     * Paging reads every page on the way to the last (no jump threshold), one read of the database
     * at a time, each in a frame of its own of the rule's wait, which sleeps 10 ms of real time
     * between frames, and each read steps over every row before it: so the work grows faster than
     * the pages. 300 pages take 14 seconds on a recent Mac; 30 prove the same in well under one.
     */
    @Test
    fun savedPagesScrollToTheEndAndBack() {
        val rows = SAVED_PAGES * 50
        rig.savedHome()
        rig.saved(ListKey.Search("jazz"), rows)
        showStations(withRig = true)
        submit("jazz")
        await { firstShown() != null }

        list().performScrollToIndex(rows - 1)
        compose.waitUntilExactlyOneExists(hasClickAction() and hasText("Station $rows"), TO_THE_END)
        list().performScrollToIndex(rows / 2)
        assertTrue(settled() in rows / 2 + 1..rows / 2 + 2)
        list().performScrollToIndex(0)
        assertEquals(1, settled())
        assertEquals(emptyList<RecordedRequest>(), rig.searchesFor("jazz"))
    }

    /**
     * Results whose refresh failed keep their rows and the user's place under "Could not update"; a
     * Retry that fails again changes neither.
     */
    @Test
    fun resultsWhoseRefreshFailedKeepTheirRowsAndPlaceThroughAFailedRetry() {
        searchJazzWhoseRefreshFails()
        val shown = scrollTo(300)
        val before = rig.searchesFor("jazz").size

        compose.onNodeWithText("Retry").performClick()
        // The server's requests, which the screen's own work starts.
        assertTrue(
            "Retry did not ask again",
            compose.waitWhileTheScreenRuns(TIMEOUT) { rig.searchesFor("jazz").size > before },
        )

        compose.awaitText("Could not update")
        assertEquals(shown, settled())
    }

    /** Searches "jazz", whose 500 saved rows are not fresh and whose refresh fails. */
    private fun searchJazzWhoseRefreshFails() {
        rig.savedHome()
        runBlocking {
            rig.givenList(
                ListKey.Search("jazz"),
                ListState.Showing((1..500).map { stationRow(it).toModel() }, refreshFailed = true),
            )
        }
        showStations(withRig = true)
        submit("jazz")
        compose.awaitText("Could not update")
    }

    /**
     * A jump made as the results' refresh fails lands on rows. Were the results read again as it
     * fails, the jump, made while that read runs, would ask the read being replaced for its rows,
     * and the new read, finding the same rows, would not ask again: the rows would stay unloaded
     * until the user scrolled. So a read of the results that starts once the refresh has failed is
     * held until the jump is made; the first read, which brings the rows, never is.
     */
    @Test
    fun aJumpMadeAsTheRefreshFailsLandsOnRows() {
        val search = storedKey(ListKey.Search("jazz"))
        val reads = AtomicInteger()
        val jumped = CountDownLatch(1)
        rig.beforeStatement = { sql ->
            // Each read of a paged list from the database starts by counting its rows.
            if (sql.startsWith("SELECT COUNT(*)") && "icecast_search" in sql) {
                val failed = rig.gate.status(search).value == RefreshStatus.Failed
                if (reads.incrementAndGet() > 1 && failed) {
                    jumped.await(TIMEOUT, TimeUnit.MILLISECONDS)
                }
            }
        }
        searchJazzWhoseRefreshFails()
        await { firstShown() != null }

        list().performScrollToIndex(300)
        compose.waitForIdle()
        jumped.countDown()

        assertTrue(settled() in 301..302)
    }

    /**
     * A search still fetching is let go when a newer one starts, so the older ones never keep the
     * newer waiting (two API requests at a time, docs/data.md, numbers). The results are read as
     * the view model reads them, the newest search's list taking the place of the older
     * (`flatMapLatest`), from the real repository, without a screen.
     */
    @Test
    fun olderSearchesStillFetchingDoNotKeepTheNewerWaiting() {
        val found = stationRow(1, "Found").toModel()
        runBlocking {
            listOf("aaa", "bbb", "ccc").forEach {
                rig.givenList(ListKey.Search(it), ListState.Loading)
            }
            rig.givenList(ListKey.Search("ddd"), ListState.Showing(listOf(found)))
            rig.database.openHelper.writableDatabase.execSQL(
                "DELETE FROM lists WHERE key LIKE 'name=ddd%'",
            )
        }
        val search = MutableStateFlow(ListKey.Search("aaa"))

        runBlocking(Dispatchers.Default) {
            PagedListReader.read(search.flatMapLatest { rig.stations.stations(it) }) {
                listOf("aaa", "bbb", "ccc").forEach {
                    search.value = ListKey.Search(it)
                    // Held by the server until the test ends.
                    withTimeout(TIMEOUT) {
                        while (rig.searchesFor(it).isEmpty()) delay(10)
                    }
                }
                search.value = ListKey.Search("ddd")

                withTimeout(5_000) { awaitState(ListState.Showing(listOf(found))) }
            }
        }
    }

    // States and actions of the search results the screen tests do not cover.

    @Test
    fun retryOnResultsWhoseRefreshFailedIsThePagedItemsOwn() {
        val search = ListKey.Search("jazz")
        graph.stations.setList(
            search,
            ListState.Showing(stations("Found", 2), refreshFailed = true),
        )
        showStations()
        submit("jazz")

        compose.awaitText("Could not update")
        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()

        assertEquals(listOf<ListKey>(search), graph.stations.retried)
        compose.row("Found 1").assertExists()
    }

    @Test
    fun tappingAResultPlaysItAndItsHeartAddsItToFavourites() {
        val found = stations("Found", 2)
        graph.stations.setList(ListKey.Search("jazz"), ListState.Showing(found))
        showStations()
        submit("jazz")
        compose.awaitRow("Found 1")

        compose.row("Found 1").performClick()
        compose.onNodeWithContentDescription("Add Found 2 to favourites").performClick()
        compose.waitForIdle()

        assertEquals(listOf(Command.PlayStation(found[0].id)), graph.player.commands)
        assertTrue(graph.favourites.current.any { it.station.id == found[1].id })
    }

    @Test
    fun retryOnTheLanguagesWhoseRefreshFailedRetriesThem() {
        graph.references.languages.value =
            ListState.Showing(
                listOf(Language("pt", "portuguese")),
                refreshFailed = true,
            )
        showStations()
        compose.openFilters("Language")

        compose.onNodeWithText("Could not update").assertExists()
        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()

        assertEquals(1, graph.references.retries)
    }

    private companion object {
        const val PREFIX = "Station "
        const val ROWS = 300
        const val TIMEOUT = 10_000L

        /** Enough pages to read in turn on the way to the last for a list of many pages. */
        const val SAVED_PAGES = 30

        /** The guard over reading [SAVED_PAGES] in turn (docs/testing.md, limits on time). */
        const val TO_THE_END = 30_000L

        /** More rows than one screen holds. */
        const val SCREEN = 20

        const val MAX_SWIPES = 500
    }
}
