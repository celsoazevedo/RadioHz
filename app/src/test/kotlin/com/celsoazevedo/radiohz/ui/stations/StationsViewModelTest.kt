package com.celsoazevedo.radiohz.ui.stations

import androidx.lifecycle.SavedStateHandle
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.CountryChoice
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.SearchSort
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.PagedListReader
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The Stations page's logic against the app graph's fakes (docs/testing.md, view models): the home
 * sections and what they read, the search and its timing, the filters, and the hearts.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StationsViewModelTest {
    private val graph = TestAppGraph().withSampleData()
    private val portugal = Country("PT")
    private val britain = Country("GB")
    private val portuguese = Language("pt", "portuguese")
    private val english = Language("en", "english")
    private val languages =
        listOf(
            english,
            portuguese,
            Language("he", "hebrew"),
            Language("id", "indonesian"),
            Language("no", "norwegian"),
            Language("tl", "tagalog"),
            Language("yue", "cantonese"),
        )

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** The view model, with its state collected as the screen does, until the test ends. */
    private fun TestScope.shown(
        stations: StationRepository = graph.stations,
        favourites: FavouriteRepository = graph.favourites,
        savedState: SavedStateHandle = SavedStateHandle(),
    ): StationsViewModel {
        val model =
            StationsViewModel(
                stations,
                graph.ownStations,
                graph.references,
                favourites,
                graph.settings,
                graph.player,
                savedState,
            )
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        return model
    }

    private fun StationsViewModel.sections() = state.value.home?.sections.orEmpty()

    /**
     * docs/features/stations.md, the home page: the country's, Popular worldwide, the language's,
     * Most voted, then New stations.
     */
    @Test
    fun theHomePageHasTheCountryThenWorldwideThenTheLanguageThenMostVotedThenNewStations() =
        runTest {
            graph.references.languages.value = ListState.Showing(languages)
            val model = shown()
            model.showIn(Locale.forLanguageTag("pt-PT"))
            runCurrent()

            assertEquals(britain, model.state.value.home?.country)
            assertEquals(
                listOf(
                    ListKey.PopularInCountry(britain),
                    ListKey.PopularWorldwide,
                    ListKey.PopularInLanguage(portuguese),
                    ListKey.MostVoted,
                    ListKey.NewStations,
                ),
                model.sections().map { it.list },
            )
            assertEquals(
                homeSections(britain, portuguese),
                model.sections().map { it.list },
            )
        }

    @Test
    fun theHomePageHasTheCountryThenPopularWorldwideThenMostVotedThenNewStations() = runTest {
        val model = shown()

        assertEquals(britain, model.state.value.home?.country)
        assertEquals(
            listOf(
                ListKey.PopularInCountry(britain),
                ListKey.PopularWorldwide,
                ListKey.MostVoted,
                ListKey.NewStations,
            ),
            model.sections().map { it.list },
        )
        assertEquals(ListState.Showing(SampleData.stations), model.sections()[1].state)
        assertEquals(ListState.Loading, model.sections()[0].state)
    }

    @Test
    fun theFirstSectionFollowsTheSettingsCountry() = runTest {
        val model = shown()

        graph.settings.settings.value = Settings(country = CountryChoice.Chosen(portugal))
        runCurrent()

        assertEquals(portugal, model.state.value.home?.country)
        assertEquals(ListKey.PopularInCountry(portugal), model.sections().first().list)
    }

    @Test
    fun withoutACountryThereIsNoCountrySection() = runTest {
        graph.settings.automaticCountry.value = null
        val model = shown()

        assertNull(model.state.value.home?.country)
        assertEquals(ListKey.PopularWorldwide, model.sections().first().list)
    }

    /**
     * docs/features/stations.md, popular in a language: the language of the app is found among
     * radio-browser's by its ISO 639 code, each read as the phone reads a language tag.
     */
    @Test
    fun theLanguageIsRadioBrowsersWithTheCodeOfTheAppsLanguage() {
        fun of(tag: String) = languageOf(Locale.forLanguageTag(tag), languages)

        assertEquals(portuguese, of("pt-BR"))
        assertEquals(portuguese, of("pt-PT"))
        assertEquals(english, of("en-GB"))
        // Hebrew and Indonesian, by their new codes and the old ones Android's locales give.
        assertEquals(Language("he", "hebrew"), of("he-IL"))
        assertEquals(Language("he", "hebrew"), of("iw-IL"))
        assertEquals(Language("id", "indonesian"), of("id-ID"))
        assertEquals(Language("id", "indonesian"), of("in-ID"))
        // Norwegian Bokmål and Nynorsk are radio-browser's Norwegian.
        assertEquals(Language("no", "norwegian"), of("nb-NO"))
        assertEquals(Language("no", "norwegian"), of("nn-NO"))
        assertEquals(Language("no", "norwegian"), of("no-NO"))
        // Filipino is radio-browser's Tagalog.
        assertEquals(Language("tl", "tagalog"), of("fil-PH"))
        assertEquals(Language("tl", "tagalog"), of("tl-PH"))
        // A three-letter code is matched whole, and never by a two-letter one.
        assertEquals(Language("yue", "cantonese"), of("yue-HK"))
        assertNull(of("zh-HK"))
        // A language radio-browser has no stations in.
        assertNull(of("fr-FR"))
        assertNull(languageOf(Locale.forLanguageTag("pt-PT"), emptyList()))
    }

    /**
     * The language's section is left out while the languages are loading, found empty or cannot be
     * loaded, and comes once they arrive; a list that could not be updated still gives it.
     */
    @Test
    fun theLanguageSectionComesOnceTheLanguagesArrive() = runTest {
        val model = shown()
        model.showIn(Locale.forLanguageTag("pt-PT"))
        runCurrent()
        val withLanguage = homeSections(britain, portuguese)
        val without = homeSections(britain, null)
        assertEquals(without, model.sections().map { it.list })

        graph.references.languages.value = ListState.Error
        runCurrent()
        assertEquals(without, model.sections().map { it.list })
        graph.references.languages.value = ListState.Empty
        runCurrent()
        assertEquals(without, model.sections().map { it.list })

        graph.references.languages.value = ListState.Showing(languages)
        runCurrent()
        assertEquals(withLanguage, model.sections().map { it.list })
        graph.references.languages.value = ListState.Showing(languages, refreshFailed = true)
        runCurrent()
        assertEquals(withLanguage, model.sections().map { it.list })
        graph.references.languages.value = ListState.Showing(listOf(english))
        runCurrent()
        assertEquals(without, model.sections().map { it.list })
    }

    /** The language's section follows the language the app is shown in. */
    @Test
    fun theLanguageSectionFollowsTheAppsLanguage() = runTest {
        graph.references.languages.value = ListState.Showing(languages)
        val model = shown()

        model.showIn(Locale.UK)
        runCurrent()
        assertEquals(homeSections(britain, english), model.sections().map { it.list })

        model.showIn(Locale.forLanguageTag("nb-NO"))
        runCurrent()
        assertEquals(
            ListKey.PopularInLanguage(Language("no", "norwegian")),
            model.sections()[2].list,
        )

        model.showIn(Locale.FRANCE)
        runCurrent()
        assertEquals(homeSections(britain, null), model.sections().map { it.list })
    }

    /** The home page reads the languages while it shows, and not during a search. */
    @Test
    fun theHomePageReadsTheLanguagesOnlyWhileItShows() = runTest {
        val model = shown()
        assertEquals(1, graph.references.languages.subscriptionCount.value)

        model.search("jazz")
        runCurrent()
        assertEquals(0, graph.references.languages.subscriptionCount.value)

        model.search("")
        runCurrent()
        assertEquals(1, graph.references.languages.subscriptionCount.value)
    }

    @Test
    fun sectionsShowTheirListsStates() = runTest {
        graph.stations.setList(ListKey.PopularInCountry(britain), ListState.Error)
        graph.stations.setList(ListKey.PopularWorldwide, ListState.Empty)
        val voted = ListState.Showing(listOf(SampleData.harbourJazz))
        graph.stations.setList(ListKey.MostVoted, voted)
        val failed = ListState.Showing(listOf(SampleData.meadowTalk), refreshFailed = true)
        graph.stations.setList(ListKey.NewStations, failed)
        val model = shown()

        assertEquals(
            listOf(ListState.Error, ListState.Empty, voted, failed),
            model.sections().map { it.state },
        )
    }

    /**
     * docs/features/stations.md, countries: the stations country first, then the twelve others with
     * the most stations, of those the phone knows, in radio-browser's order.
     */
    @Test
    fun theCountriesAreTheStationsCountryThenTwelveByStations() = runTest {
        graph.references.countriesByStations.value =
            ListState.Showing(listOf(Country("XX")) + SampleData.countriesByStations)
        val model = shown()

        val expected =
            listOf(britain) + SampleData.countriesByStations.filter { it != britain }.take(12)
        assertEquals(ListState.Showing(expected), model.state.value.home?.countries)

        graph.settings.settings.value = Settings(country = CountryChoice.Chosen(portugal))
        runCurrent()
        assertEquals(
            ListState.Showing(listOf(portugal) + SampleData.countriesByStations.take(12)),
            model.state.value.home?.countries,
        )
    }

    @Test
    fun theCountriesKeepTheirListsStates() {
        val known = SampleData.countriesByStations.map { it.code }.toSet()
        assertEquals(ListState.Loading, countryRow(britain, ListState.Loading, known))
        assertEquals(ListState.Error, countryRow(britain, ListState.Error, known))
        assertEquals(
            ListState.Showing(listOf(britain)),
            countryRow(britain, ListState.Empty, known),
        )
        assertEquals(ListState.Empty, countryRow(null, ListState.Empty, known))
        assertEquals(
            ListState.Showing(listOf(britain, Country("US")), refreshFailed = true),
            countryRow(britain, ListState.Showing(listOf(Country("US")), true), known),
        )
        assertEquals(
            ListState.Showing(SampleData.countriesByStations.take(12)),
            countryRow(null, ListState.Showing(SampleData.countriesByStations), known),
        )
    }

    @Test
    fun retryOnTheCountriesRetriesThem() = runTest {
        val model = shown()

        model.retryCountries()
        runCurrent()

        assertEquals(1, graph.references.countryRetries)
    }

    @Test
    fun theHomePageOpensOnlyItsSectionsAndNoFullList() = runTest {
        val model = shown()

        // Each list is opened once, by its section: a full list would open it a second time.
        assertEquals(homeSections(britain, null), graph.stations.opened)
        // The results read nothing while there is no search.
        PagedListReader.read(model.results) { runCurrent() }
        assertEquals(homeSections(britain, null), graph.stations.opened)
    }

    /**
     * While the page is shown, the home sections' lists are kept fresh, each once each time the
     * page shows, and those of the country chosen meanwhile; during a search, none.
     */
    @Test
    fun theHomeSectionsAreKeptFreshWhileThePageShowsThem() = runTest {
        val model = shown()

        val kept = backgroundScope.launch { model.keepListsFresh() }
        runCurrent()
        assertEquals(homeSections(britain, null), graph.stations.kept)
        kept.cancel()
        backgroundScope.launch { model.keepListsFresh() }
        runCurrent()
        assertEquals(homeSections(britain, null) + homeSections(britain, null), graph.stations.kept)

        assertEquals(2, graph.references.countryKeeps)

        graph.settings.settings.value = Settings(country = CountryChoice.Chosen(portugal))
        runCurrent()
        assertEquals(homeSections(portugal, null), graph.stations.kept.drop(8))
        assertEquals(3, graph.references.countryKeeps)
        model.search("jazz")
        runCurrent()
        assertEquals(12, graph.stations.kept.size)
        assertEquals(3, graph.references.countryKeeps)
        // The languages, for the language's section, as the countries.
        assertEquals(3, graph.references.keeps)
    }

    /** The language's section is kept fresh as the others are, once the languages give it. */
    @Test
    fun theLanguageSectionIsKeptFreshOnceItShows() = runTest {
        val model = shown()
        model.showIn(Locale.forLanguageTag("pt-PT"))
        backgroundScope.launch { model.keepListsFresh() }
        runCurrent()
        assertEquals(homeSections(britain, null), graph.stations.kept)
        assertEquals(1, graph.references.keeps)

        graph.references.languages.value = ListState.Showing(languages)
        runCurrent()

        assertEquals(
            homeSections(britain, null) + homeSections(britain, portuguese),
            graph.stations.kept,
        )
        assertEquals(2, graph.references.keeps)
    }

    /**
     * During a search the languages are kept fresh only while their page of the filters is open;
     * the home page keeps them fresh itself.
     */
    @Test
    fun theLanguagesAreKeptFreshWhileTheirPageIsOpen() = runTest {
        val model = shown()
        model.setGenre(Genre.Jazz)
        backgroundScope.launch { model.keepListsFresh() }
        model.openFilterPage(FilterPage.Filters)
        runCurrent()
        assertEquals(0, graph.references.keeps)

        model.openFilterPage(FilterPage.Language)
        runCurrent()

        assertEquals(1, graph.references.keeps)
        model.closeFilters()
        runCurrent()
        assertEquals(1, graph.references.keeps)
    }

    @Test
    fun retryOnASectionRetriesItsList() = runTest {
        val model = shown()

        model.retrySection(ListKey.NewStations)
        runCurrent()

        assertEquals(listOf(ListKey.NewStations), graph.stations.retried)
    }

    /**
     * docs/features/stations.md, search results: text is searched once it has been left for half a
     * second; each key starts the wait again.
     */
    @Test
    fun typedTextIsSearchedHalfASecondAfterTheLastKey() = runTest {
        val model = shown()

        model.onTextChange("jaz")
        advanceTimeBy(499)
        runCurrent()
        model.onTextChange("jazz")
        advanceTimeBy(499)
        runCurrent()
        assertNull(model.state.value.search)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(ListKey.Search("jazz"), model.state.value.search)
    }

    @Test
    fun submittedTextIsSearchedAtOnceAndTrimmed() = runTest {
        val model = shown()

        model.search("  fip  ")
        runCurrent()

        assertEquals(ListKey.Search("fip"), model.state.value.search)
    }

    @Test
    fun textShorterThanThreeCharactersIsNotASearch() = runTest {
        val model = shown()

        model.search("ja")
        advanceTimeBy(2_000)
        runCurrent()

        assertNull(model.state.value.search)
        assertTrue(model.sections().isNotEmpty())
    }

    @Test
    fun clearingTheTextReturnsToTheHomePage() = runTest {
        val model = shown()
        model.search("jazz")
        runCurrent()
        assertNull(model.state.value.home)

        model.search("")
        runCurrent()

        assertNull(model.state.value.search)
        assertEquals(homeSections(britain, null), model.sections().map { it.list })
    }

    @Test
    fun aFilterAloneIsASearchAndShorterTextNarrowsIt() = runTest {
        val model = shown()

        model.setGenre(Genre.Jazz)
        model.setCountry(portugal)
        runCurrent()
        assertEquals(
            ListKey.Search(country = portugal, tag = "jazz"),
            model.state.value.search,
        )

        model.search("ra")
        model.setLanguage(portuguese)
        runCurrent()
        assertEquals(
            ListKey.Search("ra", portugal, portuguese, "jazz"),
            model.state.value.search,
        )
    }

    @Test
    fun theSortChangesTheSearchButIsNotASearchOnItsOwn() = runTest {
        val model = shown()

        model.setSort(SearchSort.Name)
        runCurrent()
        assertNull(model.state.value.search)

        model.setGenre(Genre.News)
        runCurrent()
        assertEquals(
            ListKey.Search(tag = "news", sort = SearchSort.Name),
            model.state.value.search,
        )
    }

    @Test
    fun theResultsReadTheSearchAndTheSectionsAreNotReadMeanwhile() = runTest {
        val search = ListKey.Search("jazz")
        graph.stations.setList(search, ListState.Showing(listOf(SampleData.harbourJazz)))
        val model = shown()

        model.search("jazz")
        runCurrent()

        assertNull(model.state.value.home)
        PagedListReader.read(model.results) {
            awaitState(ListState.Showing(listOf(SampleData.harbourJazz)))
        }
        assertEquals(homeSections(britain, null) + search, graph.stations.opened)
    }

    /** During a search, the languages are read only while their page of the filters is open. */
    @Test
    fun theLanguagesAreReadOnlyWhileTheirPageIsOpen() = runTest {
        val model = shown()
        model.setGenre(Genre.Jazz)
        model.openFilterPage(FilterPage.Filters)
        runCurrent()
        assertEquals(0, graph.references.languages.subscriptionCount.value)

        model.openFilterPage(FilterPage.Language)
        graph.references.languages.value = ListState.Error
        runCurrent()
        assertEquals(1, graph.references.languages.subscriptionCount.value)
        assertEquals(ListState.Error, model.state.value.languages)

        model.retryLanguages()
        runCurrent()
        assertEquals(1, graph.references.retries)

        model.openFilterPage(FilterPage.Filters)
        runCurrent()
        assertEquals(0, graph.references.languages.subscriptionCount.value)
    }

    @Test
    fun choosingAFilterReturnsToTheFiltersWhichClose() = runTest {
        val model = shown()

        model.openFilterPage(FilterPage.Filters)
        model.openFilterPage(FilterPage.Country)
        runCurrent()
        assertEquals(FilterPage.Country, model.state.value.filterPage)

        model.setCountry(portugal)
        runCurrent()
        assertEquals(FilterPage.Filters, model.state.value.filterPage)
        assertEquals(portugal, model.state.value.filters.country)

        model.closeFilters()
        runCurrent()
        assertNull(model.state.value.filterPage)
    }

    @Test
    fun theSearchItsFiltersAndTheOpenFilterPageOutliveTheViewModel() = runTest {
        val savedState = SavedStateHandle()
        val model = shown(savedState = savedState)
        model.search("radio")
        model.openFilterPage(FilterPage.Filters)
        model.setLanguage(portuguese)
        model.setSort(SearchSort.Name)
        model.openFilterPage(FilterPage.Genre)
        runCurrent()

        // A view model made again from what the saved state keeps, as after the process ended.
        val restored = SavedStateHandle(savedState.keys().associateWith { savedState.get<Any>(it) })
        val again = shown(savedState = restored)
        val search = ListKey.Search("radio", language = portuguese, sort = SearchSort.Name)
        assertEquals(search, again.state.value.search)
        assertEquals(FilterPage.Genre, again.state.value.filterPage)

        // The search bar gives its own restored text back, which changes nothing.
        again.onTextChange("radio")
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(search, again.state.value.search)
    }

    @Test
    fun clearingAFilterFromItsChipKeepsTheFiltersClosed() = runTest {
        val model = shown()
        model.setGenre(Genre.Jazz)

        model.setGenre(null)
        runCurrent()

        assertNull(model.state.value.filterPage)
        assertNull(model.state.value.search)
    }

    @Test
    fun theCountriesAreThePhones() = runTest {
        val model = shown()

        assertEquals(graph.references.countries(), model.countries)
    }

    @Test
    fun withTheFavouritesUnreadTheHeartsAreHidden() = runTest {
        graph.favourites.reads.value = Reads.Hang
        assertNull(shown().state.value.favouriteIds)
    }

    @Test
    fun aFailedReadOfTheFavouritesHidesTheHeartsAndLeavesThePage() = runTest {
        graph.favourites.reads.value = Reads.Fail
        val model = shown()

        assertNull(model.state.value.favouriteIds)
        assertEquals(britain, model.state.value.home?.country)
    }

    /**
     * docs/design-system.md, the playing station: the loaded station while sound is expected from
     * it, connecting as well as playing; none while paused, in error, stopped or playing a saved
     * recording.
     */
    @Test
    fun marksThePlayingStationButNotWhenPausedInErrorStoppedOrARecording() = runTest {
        val model = shown()
        assertNull(model.state.value.playingStationId)

        graph.player.state.value = SampleData.playing
        runCurrent()
        assertEquals(SampleData.harbourJazz.id, model.state.value.playingStationId)

        graph.player.state.value = SampleData.connecting
        runCurrent()
        assertEquals(SampleData.meadowTalk.id, model.state.value.playingStationId)

        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        runCurrent()
        assertNull(model.state.value.playingStationId)

        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Error)
        runCurrent()
        assertNull(model.state.value.playingStationId)

        graph.player.state.value = SampleData.playingRecording
        runCurrent()
        assertNull(model.state.value.playingStationId)

        graph.player.state.value = PlayerState()
        runCurrent()
        assertNull(model.state.value.playingStationId)
    }

    /**
     * The Country page of the filters suggests the stations country, which follows the settings,
     * and it is read only while that page is open.
     */
    @Test
    fun theCountryPageSuggestsTheStationsCountryOnlyWhileOpen() = runTest {
        val model = shown()
        assertNull(model.state.value.suggestedCountry)

        model.openFilterPage(FilterPage.Country)
        runCurrent()
        assertEquals(britain, model.state.value.suggestedCountry)

        graph.settings.settings.value = Settings(country = CountryChoice.Chosen(portugal))
        runCurrent()
        assertEquals(portugal, model.state.value.suggestedCountry)

        model.openFilterPage(FilterPage.Filters)
        runCurrent()
        assertNull(model.state.value.suggestedCountry)
    }

    /**
     * The Language page suggests the app's language, as "Popular in <language>" finds it, once the
     * languages show; none when radio-browser has none of it.
     */
    @Test
    fun theLanguagePageSuggestsTheAppsLanguageWhenTheLanguagesHaveIt() = runTest {
        val model = shown()
        model.showIn(Locale.forLanguageTag("pt-BR"))
        model.openFilterPage(FilterPage.Language)
        runCurrent()
        assertNull(model.state.value.suggestedLanguage)

        graph.references.languages.value = ListState.Showing(languages)
        runCurrent()
        assertEquals(portuguese, model.state.value.suggestedLanguage)

        model.showIn(Locale.forLanguageTag("ja"))
        runCurrent()
        assertNull(model.state.value.suggestedLanguage)
    }

    /** The sort orders a search of any kind, kept until Back clears the search. */
    @Test
    fun theSortOrdersTheSearchAndGoesWithTheSearch() = runTest {
        val model = shown()
        model.search("jazz")
        model.setSort(SearchSort.Name)
        runCurrent()
        assertEquals(ListKey.Search("jazz", sort = SearchSort.Name), model.state.value.search)

        model.search("")
        model.search("radio")
        runCurrent()
        assertEquals(ListKey.Search("radio", sort = SearchSort.Name), model.state.value.search)

        model.clearSearch()
        model.search("radio")
        runCurrent()
        assertEquals(ListKey.Search("radio"), model.state.value.search)
    }

    /**
     * docs/data.md, the Icecast directory, copies: Edit station on an entry of the Icecast
     * directory copies it into the stations, then opens its page; any other station opens at once,
     * with nothing copied.
     */
    @Test
    fun editCopiesAnIcecastEntryBeforeOpeningItsPage() = runTest {
        val entry =
            SampleData.nowherePop.copy(
                id = "0a1b2c3d-0000-4000-8000-100000000092",
                name = "Jazz Stream",
                source = StationSource.Icecast,
            )
        graph.stations.putIcecastEntries(entry)
        val model = shown()
        val opened = mutableListOf<Boolean>()

        model.openStored(SampleData.meadowTalk) { opened += true }
        assertEquals(listOf(true), opened)

        model.openStored(entry) { opened += graph.stations.storedOrNull(entry.id) != null }
        assertEquals(listOf(true), opened)
        runCurrent()
        assertEquals(listOf(true, true), opened)
        assertEquals(entry, graph.stations.storedOrNull(entry.id))
    }

    /** A copy that fails opens the page all the same, which says it could not read the station. */
    @Test
    fun editOpensThePageEvenWhenTheCopyFails() = runTest {
        val failing =
            object : StationRepository by graph.stations {
                override suspend fun copyIcecastEntry(stationId: String) =
                    throw IOException("Disk full")
            }
        val model = shown(stations = failing)
        var opened = 0

        model.openStored(SampleData.nowherePop.copy(source = StationSource.Icecast)) { opened++ }
        runCurrent()

        assertEquals(1, opened)
    }
}
