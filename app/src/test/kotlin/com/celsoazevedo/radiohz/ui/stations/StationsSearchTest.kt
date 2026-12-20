package com.celsoazevedo.radiohz.ui.stations

import androidx.lifecycle.SavedStateHandle
import androidx.paging.PagingData
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.SearchSort
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.PagedListReader
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * When the Stations page searches, and what it shows for each search, against the app graph's fakes
 * (docs/features/stations.md, search results and actions; docs/data.md, search): trimmed text, the
 * wait after typing, a search replaced by a newer one, the same search again, a filter alone, the
 * sort, each state of the results, and the search after the process ends.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StationsSearchTest {
    private val graph = TestAppGraph().withSampleData()
    private val portugal = Country("PT")
    private val portuguese = Language("pt", "portuguese")
    private val jazz = ListKey.Search("jazz")
    private val rock = ListKey.Search("rock")

    /** Stations only searches find, so that a result is not a home section's. */
    private val found = SampleData.harbourJazz.copy(id = id(98), name = "Found Jazz")
    private val alsoFound = SampleData.meadowTalk.copy(id = id(99), name = "Also Found")

    /** The stations repository, recording each paged list asked for and when it is let go. */
    private val watched = Watched(graph.stations)

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.shown(savedState: SavedStateHandle = SavedStateHandle()) =
        StationsViewModel(
                watched,
                graph.ownStations,
                graph.references,
                graph.favourites,
                graph.settings,
                graph.player,
                savedState,
            )
            .also {
                backgroundScope.launch { it.state.collect {} }
                runCurrent()
            }

    /** A saved state made again from what [savedState] keeps, as after the process ended. */
    private fun again(savedState: SavedStateHandle) =
        SavedStateHandle(savedState.keys().associateWith { savedState.get<Any>(it) })

    private fun StationsViewModel.search() = state.value.search

    @Test
    fun theTextIsTrimmedBeforeItsLengthIsCounted() = runTest {
        val model = shown()

        listOf("   ab", "ab   ", "   ", " a ").forEach {
            model.search(it)
            runCurrent()
            assertNull("\"$it\" is a search", model.search())
        }

        model.onTextChange("  ab  ")
        advanceTimeBy(500)
        runCurrent()
        assertNull(model.search())

        model.onTextChange("  abc  ")
        advanceTimeBy(500)
        runCurrent()
        assertEquals(ListKey.Search("abc"), model.search())
    }

    @Test
    fun aNewerSearchLetsGoOfTheOlderWhoseResultsNeverShowOverIt() = runTest {
        val model = shown()

        PagedListReader.read(model.results) {
            model.search("jazz")
            runCurrent()
            model.search("rock")
            runCurrent()
            assertEquals(listOf("open $jazz", "close $jazz", "open $rock"), watched.events)

            // The older search's rows arrive late: they are not shown.
            graph.stations.setList(jazz, ListState.Showing(listOf(found)))
            runCurrent()
            assertTrue(snapshot().items.isEmpty())

            graph.stations.setList(rock, ListState.Showing(listOf(alsoFound)))
            awaitState(ListState.Showing(listOf(alsoFound)))
        }
    }

    @Test
    fun theSameSearchAgainIsNotReadAgainAndTheResultsDoNotFlashLoading() = runTest {
        graph.stations.setList(jazz, ListState.Showing(listOf(found)))
        val model = shown()

        PagedListReader.read(model.results) {
            val seen = CopyOnWriteArrayList<ListState<List<Station>>>()
            backgroundScope.launch { states.collect { seen += it } }
            model.search("jazz")
            awaitState(ListState.Showing(listOf(found)))
            seen.clear()

            model.search("jazz")
            runCurrent()
            model.search(" jazz ")
            runCurrent()
            advanceTimeBy(2_000)
            runCurrent()

            assertTrue("Shown again: $seen", seen.none { it != ListState.Showing(listOf(found)) })
        }
        assertEquals(listOf<ListKey>(jazz), watched.asked)
        assertEquals(1, graph.stations.opened.count { it == jazz })
    }

    @Test
    fun submittingTheTextTheWaitHasSearchedChangesNothing() = runTest {
        val model = shown()
        PagedListReader.read(model.results) {
            model.onTextChange("jazz")
            advanceTimeBy(500)
            runCurrent()
            assertEquals(jazz, model.search())

            model.search("jazz")
            advanceTimeBy(2_000)
            runCurrent()
        }

        assertEquals(listOf<ListKey>(jazz), watched.asked)
    }

    @Test
    fun submittingBeforeTheWaitEndsSearchesAtOnceAndOnlyOnce() = runTest {
        val model = shown()
        PagedListReader.read(model.results) {
            model.onTextChange("jazz")
            advanceTimeBy(499)
            runCurrent()
            assertNull(model.search())
            model.search("jazz")
            runCurrent()
            assertEquals(jazz, model.search())

            advanceTimeBy(2_000)
            runCurrent()
        }

        assertEquals(listOf<ListKey>(jazz), watched.asked)
    }

    @Test
    fun clearingTheTextWithAFilterSetSearchesTheFilterAloneAtOnce() = runTest {
        val model = shown()
        model.setGenre(Genre.Jazz)
        model.onTextChange("harbour")
        model.search("harbour")
        runCurrent()
        assertEquals(ListKey.Search("harbour", tag = "jazz"), model.search())

        model.onTextChange("")
        runCurrent()

        assertEquals(ListKey.Search(tag = "jazz"), model.search())
        assertNull(model.state.value.home)
    }

    @Test
    fun clearingTheTextShowsTheHomePageAtOnceWithoutTheWaitForTyping() = runTest {
        val model = shown()
        model.onTextChange("jazz")
        model.search("jazz")
        runCurrent()
        assertEquals(jazz, model.search())

        model.onTextChange("")
        runCurrent()

        assertNull("The old search still shows with the field empty", model.search())
        assertEquals(
            homeSections(Country("GB"), null),
            model.state.value.home?.sections?.map { it.list },
        )
    }

    @Test
    fun textTooShortForASearchWaitsAsTypingDoesBeforeTheHomePageShows() = runTest {
        val model = shown()
        model.onTextChange("jazz")
        model.search("jazz")
        runCurrent()

        model.onTextChange("ja")
        advanceTimeBy(499)
        runCurrent()
        assertEquals(jazz, model.search())

        advanceTimeBy(1)
        runCurrent()
        assertNull(model.search())
    }

    @Test
    fun clearingTheSearchClearsTheTextTheFiltersAndTheSortAtOnceAndForTheProcessToo() = runTest {
        val savedState = SavedStateHandle()
        val model = shown(savedState)
        model.onTextChange("harbour")
        model.search("harbour")
        model.setCountry(portugal)
        model.setLanguage(portuguese)
        model.setGenre(Genre.Jazz)
        model.setSort(SearchSort.Name)
        runCurrent()

        model.clearSearch()
        runCurrent()

        assertNull(model.search())
        assertEquals(SearchFilters(), model.state.value.filters)
        assertEquals(
            homeSections(Country("GB"), null),
            model.state.value.home?.sections?.map { it.list },
        )
        // Text typed just before, which the wait would otherwise search half a second later.
        advanceTimeBy(2_000)
        runCurrent()
        assertNull(model.search())

        val restored = shown(again(savedState))
        assertNull(restored.search())
        assertEquals(SearchFilters(), restored.state.value.filters)
    }

    @Test
    fun clearingTheSearchCancelsTextStillWaitingToBeSearched() = runTest {
        val model = shown()
        model.onTextChange("jazz")
        advanceTimeBy(499)
        runCurrent()

        model.clearSearch()
        advanceTimeBy(2_000)
        runCurrent()

        assertNull("The text typed before searched after all", model.search())
    }

    @Test
    fun theSortAloneChangesASearchThatIsDueAndBackAgain() = runTest {
        val model = shown()
        model.search("jazz")
        runCurrent()

        model.setSort(SearchSort.Name)
        runCurrent()
        assertEquals(ListKey.Search("jazz", sort = SearchSort.Name), model.search())

        model.setSort(SearchSort.Popular)
        runCurrent()
        assertEquals(jazz, model.search())
    }

    @Test
    fun theResultsShowEachStateAndRetryIsThePagedItemsOwn() = runTest {
        val model = shown()
        model.search("jazz")
        runCurrent()

        PagedListReader.read(model.results) {
            awaitState(ListState.Loading)

            graph.stations.setList(jazz, ListState.Empty)
            awaitState(ListState.Empty)

            graph.stations.setList(jazz, ListState.Error)
            awaitState(ListState.Error)
            retry()
            runCurrent()

            val failed = ListState.Showing(listOf(found), refreshFailed = true)
            graph.stations.setList(jazz, failed)
            awaitState(failed)
            retry()
            runCurrent()

            graph.stations.setList(jazz, ListState.Showing(listOf(found, alsoFound)))
            awaitState(ListState.Showing(listOf(found, alsoFound)))
        }
        assertEquals(listOf<ListKey>(jazz, jazz), graph.stations.retried)
    }

    @Test
    fun afterTheProcessEndsAFilterAloneItsSortAndTheLanguagesPageComeBack() = runTest {
        val savedState = SavedStateHandle()
        val model = shown(savedState)
        model.setCountry(portugal)
        model.setSort(SearchSort.Name)
        model.openFilterPage(FilterPage.Filters)
        model.openFilterPage(FilterPage.Language)
        graph.references.languages.value = ListState.Showing(listOf(portuguese))
        runCurrent()

        val restored = shown(again(savedState))

        assertEquals(ListKey.Search(country = portugal, sort = SearchSort.Name), restored.search())
        assertEquals(FilterPage.Language, restored.state.value.filterPage)
        assertEquals(ListState.Showing(listOf(portuguese)), restored.state.value.languages)
    }

    @Test
    fun afterTheProcessEndsTheSearchIsReadOnceAndTextTypedSinceIsSearchedAfterTheWait() = runTest {
        val savedState = SavedStateHandle()
        val model = shown(savedState)
        model.onTextChange("jazz")
        model.search("jazz")
        // Typed after the search, and the process ended within the wait.
        model.onTextChange("jazz f")
        runCurrent()

        val restored = shown(again(savedState))
        PagedListReader.read(restored.results) {
            runCurrent()
            assertEquals(jazz, restored.search())

            // The search bar gives back the text it kept.
            restored.onTextChange("jazz f")
            advanceTimeBy(499)
            runCurrent()
            assertEquals(jazz, restored.search())
            advanceTimeBy(1)
            runCurrent()
            assertEquals(ListKey.Search("jazz f"), restored.search())
        }
        // The first view model's results were never read; the second reads the search once.
        assertEquals(listOf(jazz, ListKey.Search("jazz f")), watched.asked)
    }

    @Test
    fun aSearchThatIsDueReadsNoHomeSectionAndClearingItReadsThemAgain() = runTest {
        val model = shown()
        val before = graph.stations.opened.size
        model.search("jazz")
        runCurrent()
        assertFalse(graph.stations.opened.drop(before).any { it !is ListKey.Search })

        model.search("")
        runCurrent()
        assertEquals(
            homeSections(Country("GB"), null),
            model.state.value.home?.sections?.map { it.list },
        )
    }

    /** [delegate], recording each paged list asked for ([asked]) and when it is read and let go. */
    private class Watched(private val delegate: StationRepository) : StationRepository by delegate {
        val asked = CopyOnWriteArrayList<ListKey>()
        val events = CopyOnWriteArrayList<String>()

        override fun stations(list: ListKey): Flow<PagingData<Station>> {
            asked += list
            return delegate
                .stations(list)
                .onStart { events += "open $list" }
                .onCompletion { events += "close $list" }
        }
    }

    private fun id(n: Int) = "0a1b2c3d-0000-4000-8000-1000000000%02d".format(Locale.ROOT, n)
}
