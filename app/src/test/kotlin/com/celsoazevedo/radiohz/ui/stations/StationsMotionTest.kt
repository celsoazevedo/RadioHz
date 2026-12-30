package com.celsoazevedo.radiohz.ui.stations

import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.lifecycle.SavedStateHandle
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.SearchSort
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.AFTER_MOVE_MILLIS
import com.celsoazevedo.radiohz.testing.AnimationsRemoved
import com.celsoazevedo.radiohz.testing.MotionRule
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertInstant
import com.celsoazevedo.radiohz.testing.assertMotion
import com.celsoazevedo.radiohz.testing.assertScrollsToTheTop
import com.celsoazevedo.radiohz.testing.isScrolledToTheTop
import com.celsoazevedo.radiohz.ui.components.COUNTRIES_TAG
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.ProvideFailedLogos
import com.celsoazevedo.radiohz.ui.components.StationRow
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.navigation.LocalTabReselections
import com.celsoazevedo.radiohz.ui.navigation.Tab
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Every change of state on the Stations page, its full lists and its filters keeps the motion rules
 * (docs/design-system.md, motion; docs/features/stations.md, motion), each walked in the real
 * screen with its view model over the app graph's fakes: the home sections arriving, failing and
 * failing to update; the hearts arriving and filling; a search replacing the home page, its results
 * arriving, finding nothing or failing, another sort's and more text's results replacing them, and
 * the home page coming back; Clear search coming and going; Back clearing a search, the results or
 * a home page scrolled replaced by a new home page; the filters' chips coming and going; a page of
 * the filters replacing another, and a sort chosen there; a full list's rows arriving; a row
 * loading in the place its placeholder held; and "Playing now" replacing a row's second line.
 * [StationsMotionTest] checks each with the motion check; and [StationsMotionWithoutAnimationsTest]
 * checks that each is instant with animations removed.
 *
 * Each data arrival is held by the test: the fakes answer on the main thread, so a change lands on
 * the first frames after the test makes it, never by real time.
 */
abstract class StationsWalks {
    protected abstract val compose: ComposeContentTestRule

    /** Runs [change] and checks it against [rule]: with the motion check, or as instant. */
    protected abstract fun check(rule: MotionRule, change: () -> Unit)

    private val graph = TestAppGraph()
    private lateinit var model: StationsViewModel

    /** The activity's Back, as the system sends it, captured from the page's composition. */
    private var backDispatcher: OnBackPressedDispatcher? = null

    private val britain = ListKey.PopularInCountry(Country("GB"))
    private val worldwide = ListKey.PopularWorldwide
    private val mostVoted = ListKey.MostVoted
    private val newStations = ListKey.NewStations
    private val english = Language("en", "english")
    private val inEnglish = ListKey.PopularInLanguage(english)
    private val titles =
        mapOf(
            britain to BRITAIN,
            worldwide to "Popular worldwide",
            inEnglish to "Popular in English",
            mostVoted to "Most voted",
            newStations to "New stations",
        )

    /** The tabs tapped while their first page shows, as the frame sends them. */
    private val reselections = MutableSharedFlow<Tab>(extraBufferCapacity = 1)

    /** As many stations as a home section shows, each with a one-line name. */
    private val full =
        (1..8).map { SampleData.harbourJazz.copy(id = id(it + 200), name = "Station $it") }
    private val jazz = ListKey.Search("jazz")
    private val jazzFm = ListKey.Search("jazz fm")
    private val genreJazz = ListKey.Search(tag = "jazz")
    private val portugueseJazz = ListKey.Search(country = Country("PT"), tag = "jazz")

    /** The results of a search: stations no home section shows. */
    private val found = (1..3).map { SampleData.harbourJazz.copy(id = id(it), name = "Found $it") }
    private val alsoFound =
        (4..6).map { SampleData.meadowTalk.copy(id = id(it), name = "Also found $it") }

    /**
     * The Stations page in [layout], tagged as the replaced area, with its view model kept as
     * [model], reading the stations country from [settings].
     */
    private fun showStations(
        settings: SettingsRepository = graph.settings,
        layout: WindowLayout = WindowLayout(),
    ) {
        model =
            StationsViewModel(
                graph.stations,
                graph.ownStations,
                graph.references,
                graph.favourites,
                settings,
                graph.player,
                SavedStateHandle(),
            )
        compose.showComponents(
            player = graph.player,
            logos = graph.logoStore,
            favourites = graph.favourites,
        ) {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            CompositionLocalProvider(
                LocalWindowLayout provides layout,
                LocalTabReselections provides reselections,
            ) {
                Box(Modifier.testTag(PAGE)) {
                    ProvideFailedLogos { StationsScreen(model, RecordingNavigator()) }
                }
            }
        }
        compose.waitForIdle()
    }

    /** [list]'s full list, tagged as the replaced area. */
    private fun showList(list: ListKey) {
        val model = StationListViewModel(list, graph.stations, graph.favourites, graph.player)
        compose.showComponents(
            player = graph.player,
            logos = graph.logoStore,
            favourites = graph.favourites,
        ) {
            CompositionLocalProvider(LocalWindowLayout provides WindowLayout()) {
                Box(Modifier.testTag(PAGE)) {
                    ProvideFailedLogos { StationListScreen(model, list, RecordingNavigator()) }
                }
            }
        }
        compose.waitForIdle()
    }

    /**
     * Checks [change], named [what] in a failure. The view model's state reaches the screen through
     * work the main thread runs between frames, which the test's stopped clock leaves until the
     * next frame has drawn; it runs here, with the change, so that the screen composes the change
     * on its first frame, as a phone does.
     */
    private fun walk(what: String, rule: MotionRule, change: () -> Unit) {
        try {
            check(rule) {
                change()
                compose.waitForIdle()
            }
        } catch (failure: AssertionError) {
            throw AssertionError("$what: ${failure.message}", failure)
        }
    }

    // ---------------------------------------------------------------------------------------
    // The home page.
    // ---------------------------------------------------------------------------------------

    /**
     * The home page, read once the stations country is, replaces its loading indicator in place.
     */
    @Test
    fun theHomePageReplacesItsIndicatorInPlace() {
        graph.withHomeSections()
        val read = MutableStateFlow(false)
        val settings =
            object : SettingsRepository by graph.settings {
                override val stationsCountry =
                    combine(read.filter { it }, graph.settings.stationsCountry) { _, country ->
                        country
                    }
            }
        showStations(settings)
        val indicator = compose.onNode(hasContentDescription("Loading")).getBoundsInRoot()
        val page = compose.onRoot().getBoundsInRoot()
        val middle = (indicator.left + indicator.right) / 2
        assertEquals("In the middle", (page.width / 2).value, middle.value, 1f)

        walk("The home page read", fadeThrough()) { read.value = true }
    }

    /**
     * The first launch: every section loading, then each arriving full in each order (the one above
     * first, the one below first, the middle ones last). Each arriving section's stations fade in
     * in the room it kept, and nothing on the page moves, so no text is drawn over another.
     */
    @Test
    @Config(qualifiers = WHOLE_PAGE)
    fun sectionsArrivingFullFromTheTopMoveNothing() {
        showStations()

        arrive(britain, full)
        arrive(worldwide, full)
        arrive(mostVoted, full)
        arrive(newStations, full)
    }

    @Test
    @Config(qualifiers = WHOLE_PAGE)
    fun sectionsArrivingFullFromTheBottomMoveNothing() {
        showStations()

        arrive(newStations, full)
        arrive(mostVoted, full)
        arrive(worldwide, full)
        arrive(britain, full)
    }

    @Test
    @Config(qualifiers = WHOLE_PAGE)
    fun aSectionArrivingFullBetweenTwoThatHaveMovesNothing() {
        showStations()

        arrive(britain, full)
        arrive(newStations, full)
        arrive(mostVoted, full)
        arrive(worldwide, full)
    }

    /**
     * A section arriving with fewer stations than its room holds, after the one below it has
     * arrived: its stations show in place and its room closes, what is below it moving up after it,
     * across nothing that shows; the next section arriving full moves nothing.
     */
    @Test
    @Config(qualifiers = WHOLE_PAGE)
    fun aSectionArrivingWithFewerClosesItsRoom() {
        showStations()

        arrive(worldwide, full)
        arrive(britain, SampleData.stations.take(3))
        arrive(newStations, full)
    }

    /**
     * The same in two columns, from 600 dp wide, where a section's room holds four lines of two
     * stations: a section arriving full after the one below it moves nothing; one arriving with
     * three, which take two lines, and one found empty close their room.
     */
    @Test
    @Config(qualifiers = TWO_COLUMNS)
    fun inTwoColumnsSectionsArrivingFullMoveNothingAndOthersCloseTheirRoom() {
        showStations(layout = WindowLayout(WidthClass.Expanded))

        arrive(newStations, full)
        arrive(britain, full)
        arrive(worldwide, SampleData.stations.take(3))
        arrive(newStations, ListState.Empty)
    }

    /**
     * A section whose stations are taller than the rows its room holds, with a name of two lines:
     * what is below it moves down to make room, and no text is drawn over another.
     */
    @Test
    @Config(qualifiers = WHOLE_PAGE)
    fun aSectionArrivingTallerThanItsRoomDrawsNoTextOverAnother() {
        showStations()

        arrive(newStations, full)
        arrive(worldwide, ListState.Showing(full.take(7) + SampleData.longName))
    }

    /**
     * A section found empty, and one failing, show their message in place, and their room closes,
     * what is below each moving up after it. Retry gives the failed section its room back while it
     * loads, so that its stations then arrive moving nothing.
     */
    @Test
    @Config(qualifiers = WHOLE_PAGE)
    fun aSectionFoundEmptyOrFailingClosesItsRoomAndRetryOpensItAgain() {
        showStations()

        arrive(worldwide, ListState.Empty)
        arrive(britain, ListState.Error)
        walk("Retrying Popular in", movesBelow(BRITAIN, limits.room)) {
            compose.onNode(hasContentDescription("Retry $BRITAIN")).performClick()
            // As the repository's state goes while the list is fetched again.
            graph.stations.setList(britain, ListState.Loading)
        }
        assertEquals(listOf(britain), graph.stations.retried)
        arrive(britain, full)
    }

    /**
     * The country section coming when a country is found, and going when none is: what is below it
     * moves down or up steadily, across no text that shows.
     */
    @Test
    @Config(qualifiers = TALLER_THAN_THE_PAGE)
    fun theCountrySectionComingAndGoingDrawsNoTextOverAnother() {
        graph.settings.automaticCountry.value = null
        graph.references.countriesByStations.value =
            ListState.Showing(SampleData.countriesByStations)
        showStations()
        arrive(worldwide, full)
        // The countries' row, led by the country found, replaces the last in place.
        val countries = compose.header("Countries").fetchSemanticsNode().boundsInRoot.top
        val moves = SemanticsMatcher("the countries and below") { it.boundsInRoot.top >= countries }

        walk("A country found", MotionRule(AFTER_MOVE_MILLIS, mayMove = moves)) {
            graph.settings.automaticCountry.value = Country("GB")
        }
        walk("No country", MotionRule(limits.room, mayMove = moves)) {
            graph.settings.automaticCountry.value = null
        }
    }

    /**
     * The section of the app's language coming once the languages arrive, and going when the app is
     * shown in a language radio-browser has no stations in: what is below it moves down or up
     * steadily, across no text that shows (docs/features/stations.md, motion).
     */
    @Test
    @Config(qualifiers = TALLER_THAN_THE_PAGE)
    fun theLanguageSectionComingAndGoingDrawsNoTextOverAnother() {
        graph.settings.automaticCountry.value = null
        showStations()
        arrive(worldwide, full)
        val moves = below(compose.header("Popular worldwide"))

        walk("The languages arriving", MotionRule(AFTER_MOVE_MILLIS, mayMove = moves)) {
            graph.references.languages.value = ListState.Showing(listOf(english))
        }
        compose.header("Popular in English").assertExists()
        walk("No stations in the app's language", MotionRule(limits.room, mayMove = moves)) {
            model.showIn(Locale.FRANCE)
        }
        compose.onNode(isHeading() and hasText("Popular in English")).assertDoesNotExist()
    }

    /**
     * Gives [list] its [stations] and checks the change: no text drawn over another, nothing above
     * the section moving, and, when the stations fill the room the section kept, nothing on the
     * page moving at all.
     */
    private fun arrive(list: ListKey, stations: List<Station>) {
        val state = ListState.Showing(stations)
        if (stations.size < full.size) return arrive(list, state)
        val headings = headings()
        arrive(list, state)
        assertEquals("Moved by ${titles.getValue(list)} arriving", headings, headings())
    }

    /** Gives [list] its [state] and checks the change: what is below the section may move. */
    private fun arrive(list: ListKey, state: ListState<List<Station>>) {
        val title = titles.getValue(list)
        val what = (state as? ListState.Showing)?.let { "${it.items.size} stations" } ?: state
        walk("$title arriving: $what", movesBelow(title, AFTER_MOVE_MILLIS)) {
            graph.stations.setList(list, state)
        }
    }

    /** The headings of the sections shown, each with its bounds. */
    private fun headings(): Map<String, Rect> =
        compose.onAllNodes(isHeading() and !hasText("Stations")).fetchSemanticsNodes().associate {
            node ->
            node.config[SemanticsProperties.Text].joinToString() to node.boundsInRoot
        }

    /** "Could not update" opens its room over a section's rows, and closes it again. */
    @Test
    fun couldNotUpdateOpensAndClosesOverASection() {
        graph.withHomeSections()
        showStations()
        val showing = ListState.Showing(listOf(SampleData.stations[0], SampleData.stations[1]))
        graph.stations.setList(britain, showing)
        compose.waitForIdle()

        walk("Could not update", movesBelow(BRITAIN, AFTER_MOVE_MILLIS)) {
            graph.stations.setList(britain, showing.copy(refreshFailed = true))
        }
        walk("Updated", movesBelow(BRITAIN, limits.homeCollapse)) {
            graph.stations.setList(britain, showing)
        }
    }

    /** The favourites read after the rows show: each heart comes in its place, moving nothing. */
    @Test
    fun theHeartsArrivingMoveNothing() {
        graph.withHomeSections()
        graph.favourites.reads.value = Reads.Hang
        showStations()

        walk("The hearts arriving", MotionRule(CROSSFADE_MILLIS)) {
            graph.favourites.reads.value = Reads.Answer
        }
    }

    /**
     * A heart on the page fills and empties in place as the station is added and removed. The
     * change is made as the heart's tap and the question's Remove make it, in the favourites, so
     * that the walk holds the heart alone: the tap's message is Material's snackbar, and the
     * question Material's dialog, each with Material's own motion (docs/features/stations.md,
     * motion), which FavouritesMotionTest walks with the motion check.
     */
    @Test
    fun theHeartFillsAndEmptiesInPlace() {
        graph.withHomeSections()
        showStations()
        val station = SampleData.stations.first()

        heart("Add ${station.name} to favourites").assertExists()
        walk("Adding", MotionRule(CROSSFADE_MILLIS)) {
            runBlocking { graph.favourites.add(station.id) }
        }
        heart("Remove ${station.name} from favourites").assertExists()
        walk("Removing", MotionRule(CROSSFADE_MILLIS)) {
            runBlocking { graph.favourites.remove(station.id) }
        }
        heart("Add ${station.name} to favourites").assertExists()
    }

    /**
     * The Stations tab tapped while the home page shows, near its top and far down: the home page
     * scrolls to its top, and nothing outside it changes (docs/features/stations.md, motion).
     */
    @Test
    fun theTabTappedAgainScrollsTheHomePageToItsTop() {
        graph.withHomeSections()
        showStations()
        for ((what, rows) in listOf("Near the top" to 1, "Far down" to 0)) {
            if (rows == 0) {
                compose.scrollTo(isHeading() and hasText("New stations"))
            } else {
                compose.onNode(homePage).performScrollToIndex(2)
            }
            compose.waitForIdle()
            try {
                checkScrollToTop(homePage, limits.top) { reselections.tryEmit(Tab.Stations) }
            } catch (failure: AssertionError) {
                throw AssertionError("$what, the tab tapped again: ${failure.message}", failure)
            }
            compose.onNode(homePage).assert(isScrolledToTheTop())
        }
    }

    /**
     * The Stations tab tapped with results showing clears the search as Back does: the results go
     * at once and the home page fades in from its top.
     */
    @Test
    fun theTabTappedAgainWithResultsShowingBringsTheHomePageBackInPlace() {
        graph.withHomeSections()
        graph.stations.setList(jazz, ListState.Showing(found))
        showStations()
        type("jazz")
        submit()
        compose.waitForIdle()
        compose.onNode(hasText(found.first().name)).assertIsDisplayed()

        walk("The tab tapped again", fadeThrough()) { reselections.tryEmit(Tab.Stations) }
        compose.shortcut("Pop").assertIsDisplayed()
    }

    /** The home page: the list that scrolls up and down, not a row of shortcuts. */
    private val homePage =
        SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

    /**
     * Checks [change], which takes [list] back to its top, frame by frame, as the motion check
     * cannot ([assertScrollsToTheTop]).
     */
    protected open fun checkScrollToTop(
        list: SemanticsMatcher,
        limitMillis: Long,
        change: () -> Unit,
    ) = compose.assertScrollsToTheTop(list, limitMillis, change)

    // ---------------------------------------------------------------------------------------
    // Search.
    // ---------------------------------------------------------------------------------------

    /**
     * A search replaces the home page in place, by fade-through, and its results replace its
     * loading indicator; "Could not update" opens its room over them; another sort's results, then
     * those of more text, replace them; and the home page comes back in place of the results when
     * the bar is emptied by hand: at once, the results going at once and the home page fading in.
     */
    @Test
    fun aSearchItsResultsAndTheHomePageReplaceOneAnotherInPlace() {
        graph.withHomeSections()
        showStations()
        type("jazz")

        // Searching shows a loading indicator, which moves by itself: no replaced area to settle.
        walk("Searching", MotionRule(FADE_THROUGH_MILLIS)) { submit() }
        walk("The results arriving", fadeThrough()) {
            graph.stations.setList(jazz, ListState.Showing(found))
        }
        walk("Could not update", MotionRule(limits.expand, mayMove = hasTestTag(PAGE))) {
            graph.stations.setList(jazz, ListState.Showing(found, refreshFailed = true))
        }
        walk("Updated", MotionRule(limits.collapse, mayMove = hasTestTag(PAGE))) {
            graph.stations.setList(jazz, ListState.Showing(found))
        }
        // Rows replaced by rows change in place, at once, each on its group's item, where the page
        // never shows between them: no replaced area to judge.
        graph.stations.setList(jazz.copy(sort = SearchSort.Name), ListState.Showing(alsoFound))
        walk("Another sort's results", MotionRule(FADE_THROUGH_MILLIS)) {
            model.setSort(SearchSort.Name)
        }
        type(" fm")
        graph.stations.setList(jazzFm.copy(sort = SearchSort.Name), ListState.Showing(found))
        walk("More text's results", MotionRule(FADE_THROUGH_MILLIS)) { submit() }
        walk("Clearing the search", fadeThrough()) {
            compose.onNode(hasSetTextAction()).performTextClearance()
        }
    }

    /**
     * Clear search comes with the first character typed and goes when tapped, cross-fading in the
     * room the bar keeps for it while it is empty: the bar's text and the filter button keep their
     * places, and the title and the home page stay as they were, to the pixel. One character is too
     * short for a search, so the home page shows throughout, searched for or not, and is no part of
     * either change.
     */
    @Test
    fun clearSearchComesAndGoesInItsKeptRoom() {
        graph.withHomeSections()
        showStations()

        walk("Typing", MotionRule(CROSSFADE_MILLIS)) { type("j") }
        walk("Clearing", MotionRule(CROSSFADE_MILLIS)) {
            compose.onNode(hasContentDescription("Clear search")).performClick()
        }
    }

    /**
     * Back with results showing clears the search: the results go at once and the home page fades
     * in, from its top, as the page opens; Clear search fades out in its room.
     */
    @Test
    fun backWithResultsShowingBringsTheHomePageBackInPlace() {
        graph.withHomeSections()
        graph.stations.setList(jazz, ListState.Showing(found))
        showStations()
        type("jazz")
        submit()
        compose.waitForIdle()
        compose.onNode(hasText(found.first().name)).assertIsDisplayed()

        walk("Back", fadeThrough()) { back() }
        compose.shortcut("Pop").assertIsDisplayed()
    }

    /**
     * Back with text too short for a search, while the home page is scrolled: the home page fades
     * through to a new one at its top, as the page opens.
     */
    @Test
    fun backWithTextTooShortForASearchBringsANewHomePageAtItsTop() {
        graph.withHomeSections()
        showStations()
        type("j")
        compose.scrollTo(isHeading() and hasText("New stations"))
        compose.waitForIdle()
        compose.shortcut("Pop").assertIsNotDisplayed()

        walk("Back", fadeThrough()) { back() }
        compose.shortcut("Pop").assertIsDisplayed()
    }

    /** "No stations found" and the error replace the loading indicator in place. */
    @Test
    fun noResultsAndAnErrorReplaceTheIndicatorInPlace() {
        graph.withHomeSections()
        showStations()
        type("jazz")
        submit()
        compose.waitForIdle()

        walk("No results", fadeThrough()) { graph.stations.setList(jazz, ListState.Empty) }
        walk("Loading again", MotionRule(FADE_THROUGH_MILLIS)) {
            graph.stations.setList(jazz, ListState.Loading)
        }
        walk("An error", fadeThrough()) { graph.stations.setList(jazz, ListState.Error) }
    }

    // ---------------------------------------------------------------------------------------
    // Filters.
    // ---------------------------------------------------------------------------------------

    /**
     * A filter set replaces the home page with its results under its chip; the chip stays where it
     * is, the same, while the results arrive under it.
     */
    @Test
    fun aFiltersChipStaysWhileItsResultsArrive() {
        graph.withHomeSections()
        showStations()

        // Its results are loading, under an indicator that moves by itself: no replaced area.
        walk("Setting a filter", MotionRule(FADE_THROUGH_MILLIS)) { model.setGenre(Genre.Jazz) }
        val chip = chipNode("Jazz")
        walk("The results arriving under the chip", fadeThrough()) {
            graph.stations.setList(genreJazz, ListState.Showing(found))
        }
        assertEquals("The chip is replaced by another", chip.id, chipNode("Jazz").id)
    }

    /**
     * Clearing one of two filters replaces the chips and the results in place; clearing the last
     * brings the home page back in place.
     */
    @Test
    fun clearingFiltersReplacesTheChipsAndResultsInPlace() {
        graph.withHomeSections()
        graph.stations.setList(portugueseJazz, ListState.Showing(found))
        graph.stations.setList(genreJazz, ListState.Showing(alsoFound))
        showStations()
        model.setCountry(Country("PT"))
        model.setGenre(Genre.Jazz)
        compose.waitForIdle()

        // The chips fade through while the results under them change at once, as new rows do: no
        // node holds the chips alone, to be the area they replace.
        walk("Clearing Portugal", MotionRule(FADE_THROUGH_MILLIS)) {
            chip("Portugal").performClick()
        }
        walk("Clearing Jazz", fadeThrough()) { chip("Jazz").performClick() }
    }

    /**
     * A page of the filters replaces another at once, in place, the sheet taking its new height in
     * one step.
     */
    @Test
    fun aPageOfTheFiltersReplacesAnotherAtOnce() {
        graph.withHomeSections()
        showStations()
        compose.openFilters()
        compose.waitForIdle()

        walk("Opening Country", MotionRule(AT_ONCE)) { compose.row("Country").performClick() }
        walk("Choosing Any", MotionRule(AT_ONCE)) { compose.choice("Any").performClick() }
    }

    /**
     * On the Country page of the filters, "No country has that name" and the countries replace one
     * another in place, by fade-through, under the search bar, which shows what is typed at once.
     */
    @Test
    fun noCountryAndTheCountriesReplaceOneAnotherInTheFilters() {
        graph.withHomeSections()
        showStations()
        compose.openFilters("Country")
        val search =
            compose.onNode(hasSetTextAction() and hasContentDescription("Search countries"))
        search.performTextInput("x")
        compose.waitForIdle()
        val countries = MotionRule(FADE_THROUGH_MILLIS, replacedArea = hasTestTag(COUNTRIES_TAG))

        walk("No match", countries) { search.performTextInput("x") }
        walk("A match again", countries) { search.performTextReplacement("x") }
    }

    // ---------------------------------------------------------------------------------------
    // A full list.
    // ---------------------------------------------------------------------------------------

    /** A full list's rows replace its loading indicator, and "Could not update" opens over them. */
    @Test
    fun aFullListsRowsArriveInPlace() {
        showList(worldwide)

        // The indicator goes at once, and the rows' items cover where it was, so the rows only
        // come: no replaced area to judge (docs/testing.md, the motion check).
        walk("The rows arriving", MotionRule(FADE_THROUGH_MILLIS)) {
            graph.stations.setList(worldwide, ListState.Showing(SampleData.stations))
        }
        walk("Could not update", MotionRule(limits.expand, mayMove = hasTestTag(PAGE))) {
            graph.stations.setList(
                worldwide,
                ListState.Showing(SampleData.stations, refreshFailed = true),
            )
        }
    }

    /**
     * Rows loading in the places their placeholders held, above rows read already, as when the user
     * scrolls back up into rows the last read left out: each has its placeholder's height, whatever
     * it holds, so nothing below it moves, and nothing is animated.
     */
    @Test
    fun rowsLoadingInTheirPlaceholdersMoveNothing() {
        val source = HeldSource(placeholderRows)
        compose.showComponents(logos = graph.logoStore) {
            val pages = remember { Pager(HELD_PAGES, initialKey = HELD_FROM) { source }.flow }
            PagedStations(
                pages.collectAsLazyPagingItems(),
                emptySet(),
                null,
                onEdit = {},
                onSetAlarm = {},
            )
        }
        compose.waitUntilAtLeastOneExists(hasText("Station ${HELD_FROM + 1}"), WAIT)
        compose.onNode(hasText("Station $HELD_FROM")).assertDoesNotExist()

        walk("Rows loading", MotionRule(AT_ONCE)) { source.release() }
        compose.onNode(hasText("Station 1")).assertExists()
    }

    // ---------------------------------------------------------------------------------------
    // The station row.
    // ---------------------------------------------------------------------------------------

    /**
     * "Playing now" replaces a row's second line in place, as Favourites shows the playing station,
     * and the line comes back in place; a second line of two lines gives its room up, and takes it
     * back, steadily, the row below moving with it.
     */
    @Test
    fun playingNowReplacesTheSecondLineInPlace() {
        var playing by mutableStateOf(false)
        compose.showComponents(logos = graph.logoStore) {
            StationRow(SampleData.harbourJazz, true, {}, {}, showLabels = false, playing = playing)
            Box(Modifier.width(240.dp)) {
                StationRow(SampleData.longName, true, {}, {}, showLabels = false, playing = playing)
            }
            StationRow(SampleData.meadowTalk, true, {}, {}, showLabels = false)
        }
        compose.waitForIdle()
        // The long name's row changes its height: what is in it, centred, moves with it.
        val long = compose.onNode(hasClickAction() and hasText(SampleData.longName.name))
        val moves =
            (hasClickAction() and hasAnyDescendant(hasText(SampleData.longName.name))) or
                below(long)

        // The first row keeps its height: its second line and "Playing now" replace each other.
        val first = hasClickAction() and hasAnyDescendant(hasText(SampleData.harbourJazz.name))
        val rule = MotionRule(FADE_THROUGH_MILLIS, mayMove = moves, replacedArea = first)

        walk("Playing", rule) { playing = true }
        walk("Not playing", rule) { playing = false }
    }

    /**
     * In two columns, as on the Stations page, a row beside another keeps the room of its place and
     * tags while "Playing now", of one line, replaces their two, so that the two rows of the line
     * stay as tall as each other and nothing in the line moves. Its neighbour's lines are fewer, so
     * that the long row's own lines set the height of both.
     */
    @Test
    @Config(qualifiers = TWO_COLUMNS)
    fun inTwoColumnsAPlayingRowKeepsItsHeightAndItsNeighbours() {
        var playing by mutableStateOf(false)
        val short = SampleData.meadowTalk.copy(name = "Talk", tags = "")
        // A place long enough that its line takes two lines.
        val long = SampleData.longName.copy(state = "Northern Rockies and the Upper Yukon Valleys")
        compose.showComponents(logos = graph.logoStore) {
            Row {
                Box(Modifier.width(320.dp).testTag(LONG_ROW)) {
                    StationRow(
                        long,
                        true,
                        {},
                        {},
                        playing = playing,
                        beside = short,
                    )
                }
                Box(Modifier.width(320.dp)) {
                    StationRow(short, true, {}, {}, beside = long)
                }
            }
        }
        compose.waitForIdle()
        fun height(name: String) =
            compose.onNode(hasClickAction() and hasText(name)).getBoundsInRoot().height
        val before = height(long.name)
        assertEquals(before, height(short.name))
        val rule = MotionRule(FADE_THROUGH_MILLIS, replacedArea = hasTestTag(LONG_ROW))

        walk("Playing", rule) { playing = true }
        assertEquals(before, height(long.name))
        assertEquals(before, height(short.name))
        walk("Not playing", rule) { playing = false }
        assertEquals(before, height(long.name))
    }

    // ---------------------------------------------------------------------------------------

    private fun fadeThrough() = MotionRule(FADE_THROUGH_MILLIS, replacedArea = hasTestTag(PAGE))

    /** The rule for a change of [millis] that may move what is below the header [title]. */
    private fun movesBelow(title: String, millis: Long) =
        MotionRule(millis, mayMove = below(compose.header(title)))

    /** Nodes that start below [node]'s lower edge. */
    private fun below(node: SemanticsNodeInteraction): SemanticsMatcher {
        val edge = node.fetchSemanticsNode().boundsInRoot.bottom
        return SemanticsMatcher("below ${node.getBoundsInRoot().bottom}") {
            it.boundsInRoot.top >= edge
        }
    }

    /** The heart labelled [label] in the first section that shows its station. */
    private fun heart(label: String) = compose.onAllNodes(hasContentDescription(label)).onFirst()

    private fun chip(label: String) = compose.onNode(hasClickAction() and hasText(label))

    private fun chipNode(label: String): SemanticsNode = chip(label).fetchSemanticsNode()

    private fun type(text: String) = compose.onNode(hasSetTextAction()).performTextInput(text)

    private fun submit() = compose.onNode(hasSetTextAction()).performImeAction()

    private fun back() = compose.runOnUiThread { checkNotNull(backDispatcher).onBackPressed() }

    /**
     * [rows] a page at a time, from the place a refresh asks for; the pages before it wait for
     * [release].
     */
    private class HeldSource(private val rows: List<Station>) : PagingSource<Int, Station>() {
        private val held = CompletableDeferred<Unit>()

        fun release() = held.complete(Unit)

        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Station> {
            val key = params.key ?: 0
            val start: Int
            val end: Int
            if (params is LoadParams.Prepend) {
                held.await()
                start = maxOf(key - params.loadSize, 0)
                end = key
            } else {
                start = key
                end = minOf(key + params.loadSize, rows.size)
            }
            return LoadResult.Page(
                rows.subList(start, end),
                prevKey = start.takeIf { it > 0 },
                nextKey = end.takeIf { it < rows.size },
                itemsBefore = start,
                itemsAfter = rows.size - end,
            )
        }

        override fun getRefreshKey(state: PagingState<Int, Station>): Int? = null
    }

    /** The limits of the changes whose length differs by density and text size. */
    protected open val limits =
        Limits(
            room = 352,
            expand = 200,
            collapse = 284,
            homeCollapse = 200,
            top = 304,
        )

    /**
     * Each limit is the smallest, on the test clock's 16 ms frames, by which the change has ended
     * at the class's density and text size; the check adds the frames before an animation starts.
     *
     * @property room A home section's room opening or closing, as far as the room its stations
     *   take, what is below it moving at the default spatial spring.
     * @property expand "Could not update" opening its room over a full list or the results at the
     *   default spatial spring.
     * @property collapse "Could not update" closing its room over the results at the fast spatial
     *   spring, which ends only once the spring itself does, since what leaves is there until then.
     * @property homeCollapse "Could not update" gone at once with its room over a home section, its
     *   stations moving up into it.
     * @property top The home page scrolled back to its top by the tab tapped again.
     */
    protected data class Limits(
        val room: Long,
        val expand: Long,
        val collapse: Long,
        val homeCollapse: Long,
        val top: Long,
    )

    protected companion object {
        const val PAGE = "page"
        const val BRITAIN = "Popular in United Kingdom"
        const val WAIT = 5_000L

        /** The tag of the playing row in the two-column motion test. */
        const val LONG_ROW = "long row"

        /** Pages of three, with placeholders for the rows not loaded. */
        val HELD_PAGES =
            PagingConfig(
                pageSize = 3,
                initialLoadSize = 6,
                prefetchDistance = 1,
                enablePlaceholders = true,
            )

        /** The first row read: the six before it are placeholders until they load. */
        const val HELD_FROM = 6

        /**
         * Rows of every kind a row may be: with its place and tags and its labels, with neither a
         * place nor tags, with no labels, with neither.
         */
        val placeholderRows: List<Station> =
            (1..12).map { n ->
                val usual = SampleData.harbourJazz.copy(id = id(n + 100), name = "Station $n")
                when (n % 4) {
                    0 -> usual
                    1 -> usual.copy(countryCode = "", state = "", tags = "")
                    2 -> usual.copy(codec = "", bitrate = 0)
                    else ->
                        usual.copy(countryCode = "", state = "", tags = "", codec = "", bitrate = 0)
                }
            }

        // Limits the same at every density and text size; the others are [limits].

        /** Material's fade-through. */
        const val FADE_THROUGH_MILLIS = 300L

        /** An icon's cross-fade at the fast effects spring. */
        const val CROSSFADE_MILLIS = 100L

        /** A change with no animation: over by the first frame an animation would start on. */
        const val AT_ONCE = 0L

        /**
         * A window that holds the whole home page at the class's density and text size: an item
         * pushed past the end of the list leaves the semantics tree as it passes the edge, so the
         * check would see only the first frames of its move and take them for a jump.
         */
        const val WHOLE_PAGE = "+h3600dp"

        /**
         * A window that holds more than the whole home page with a section added at its top, at
         * every density and text size: an item that leaves the end of the window as it moves would
         * be taken for a jump ([WHOLE_PAGE]).
         */
        const val TALLER_THAN_THE_PAGE = "+h4000dp"

        /**
         * [WHOLE_PAGE] in a window wide enough for two columns of stations whose second line keeps
         * to one line at every text size, as the walks' stations do in a section's room.
         */
        const val TWO_COLUMNS = "+w1000dp-h2400dp"

        private fun id(n: Int) = "00000000-0000-4000-8000-%012d".format(Locale.ROOT, n)
    }
}

/** The walks with the motion check. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
open class StationsMotionTest : StationsWalks() {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    override val compose: ComposeContentTestRule = rule

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(rule)

    override fun check(rule: MotionRule, change: () -> Unit) = compose.assertMotion(rule, change)
}

/**
 * The same walks with Android's Remove animations setting on (docs/quality.md): each change is
 * instant, pixels too where a page's content is replaced.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class StationsMotionWithoutAnimationsTest : StationsWalks() {
    private val rule =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(effectContext = AnimationsRemoved),
        )

    override val compose: ComposeContentTestRule = rule

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(rule)

    override fun check(rule: MotionRule, change: () -> Unit) =
        compose.assertInstant(rule.replacedArea, change)

    override fun checkScrollToTop(list: SemanticsMatcher, limitMillis: Long, change: () -> Unit) =
        compose.assertInstant(change = change)
}

/**
 * The walks with the motion check at 420 dpi, a density of 2.625, where sizes in dp round to the
 * pixel unlike text.
 */
@Config(qualifiers = "en-rGB-w411dp-h891dp-420dpi")
class StationsMotionAt420DpiTest : StationsMotionTest() {
    override val limits =
        Limits(
            room = 368,
            expand = 216,
            collapse = 300,
            homeCollapse = 216,
            top = 304,
        )
}

/** The walks with the motion check with text at 200%, where every line takes more room. */
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi", fontScale = 2f)
class StationsMotionAtLargeTextTest : StationsMotionTest() {
    override val limits =
        Limits(
            room = 384,
            expand = 200,
            collapse = 284,
            homeCollapse = 200,
            top = 288,
        )
}
