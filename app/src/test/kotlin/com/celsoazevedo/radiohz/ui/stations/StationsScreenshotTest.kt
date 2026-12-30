package com.celsoazevedo.radiohz.ui.stations

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.util.Locale
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The Stations feature's key screens (docs/testing.md, screenshots), recorded as
 * `stations/<screen>_<state>.png` on a phone in light unless the name says otherwise. Medium and
 * expanded show the content area the frame leaves beside the rail, and the pane on expanded
 * screens.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class StationsScreenshotTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph()
    private val britain = ListKey.PopularInCountry(Country("GB"))
    private val jazz = ListKey.Genre("jazz")
    private val search = ListKey.Search("radio")

    /** The home page's lists, each with different stations, as a phone that has opened it. */
    private fun withSections(refreshFailed: Boolean = false) {
        graph.favourites.put(SampleData.favourites)
        graph.withHomeSections(refreshFailed)
    }

    private fun home(name: String, style: SchemeStyle = SchemeStyle.Light) {
        compose.showStations(graph, style = style)
        compose.onRoot().captureRoboImage("stations/$name.png")
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun screen(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("stations/$name.png")
    }

    @Test
    fun homeSections() {
        withSections()
        home("home_sections")
    }

    /**
     * Every section, the app's language's and Most voted among them, in a window that holds them
     * all.
     */
    @Test
    @Config(qualifiers = "+h2600dp")
    fun homeEverySection() {
        withSections()
        val english = Language("en", "english")
        graph.references.languages.value = ListState.Showing(listOf(english))
        graph.stations.setList(
            ListKey.PopularInLanguage(english),
            ListState.Showing(SampleData.stations.takeLast(3)),
        )
        home("home_every_section")
    }

    @Test fun homeLoading() = home("home_loading")

    @Test
    fun homeCouldNotUpdate() {
        withSections(refreshFailed = true)
        home("home_could_not_update")
    }

    @Test
    fun homeError() {
        withSections()
        graph.stations.setList(britain, ListState.Error)
        home("home_error")
    }

    @Test
    fun homeDark() {
        withSections()
        home("home_dark", SchemeStyle.Dark)
    }

    @Test
    fun homeBlack() {
        withSections()
        home("home_black", SchemeStyle.Black)
    }

    @Test
    @Config(fontScale = 2f)
    fun homeLargeText() {
        withSections()
        home("home_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun homeRightToLeft() {
        withSections()
        home("home_rtl")
    }

    @Test
    @Config(qualifiers = "w620dp-h1000dp")
    fun homeMedium() {
        withSections()
        compose.showStations(graph, layout = WindowLayout(WidthClass.Medium))
        compose.onRoot().captureRoboImage("stations/home_medium.png")
    }

    @Test
    @Config(qualifiers = "w800dp-h800dp")
    fun homeExpanded() {
        withSections()
        compose.showStations(graph, layout = WindowLayout(WidthClass.Expanded))
        compose.onRoot().captureRoboImage("stations/home_expanded.png")
    }

    /** Harbour Jazz playing: marked in each section it is in, as Favourites marks it. */
    @Test
    fun homePlaying() {
        withSections()
        graph.player.state.value = SampleData.playing
        home("home_playing")
    }

    @Test
    fun homePlayingDark() {
        withSections()
        graph.player.state.value = SampleData.playing
        home("home_playing_dark", SchemeStyle.Dark)
    }

    @Test
    @Config(fontScale = 2f)
    fun homePlayingLargeText() {
        withSections()
        graph.player.state.value = SampleData.playing
        home("home_playing_200")
    }

    @Test
    @Config(qualifiers = "w620dp-h1000dp")
    fun homePlayingMedium() {
        withSections()
        graph.player.state.value = SampleData.playing
        compose.showStations(graph, layout = WindowLayout(WidthClass.Medium))
        compose.onRoot().captureRoboImage("stations/home_playing_medium.png")
    }

    /** Stations › Genres and Stations › Countries, recorded as `genres_*` and `countries_*`. */
    /** The home page's lists, and three stations the user added, stored in no order of names. */
    private fun withYourStations() {
        withSections()
        val mine =
            listOf("Porch Radio", "Kitchen Jazz", "Night Desk").mapIndexed { i, name ->
                SampleData.meadowTalk.copy(
                    id = "0a1b2c3d-0000-4000-8000-40000000000$i",
                    name = name,
                    tags = "",
                    countryCode = "",
                    state = "",
                    codec = "",
                    bitrate = 0,
                    source = StationSource.Own,
                )
            }
        graph.stations.put(*mine.toTypedArray())
    }

    /** The home page scrolled to its end: the stations the user added, under their header. */
    private fun homeYourStations(name: String, style: SchemeStyle = SchemeStyle.Light) {
        withYourStations()
        compose.showStations(graph, style = style)
        compose.scrollTo(hasText("Porch Radio") and hasClickAction())
        compose.onRoot().captureRoboImage("stations/$name.png")
    }

    @Test fun homeYourStations() = homeYourStations("home_your_stations")

    @Test fun homeYourStationsDark() = homeYourStations("home_your_stations_dark", SchemeStyle.Dark)

    @Test
    @Config(fontScale = 2f)
    fun homeYourStationsLargeText() = homeYourStations("home_your_stations_200")

    @Test
    @Config(qualifiers = "+ldrtl")
    fun homeYourStationsRightToLeft() = homeYourStations("home_your_stations_rtl")

    @Test
    fun yourStations() {
        withYourStations()
        compose.showYourStations(graph)
        compose.awaitRow("Porch Radio")
        compose.onRoot().captureRoboImage("stations/your_stations.png")
    }

    private fun pages(
        state: String,
        style: SchemeStyle = SchemeStyle.Light,
        width: WidthClass = WidthClass.Compact,
    ) {
        compose.showGenres(style = style, layout = WindowLayout(width))
        compose.onRoot().captureRoboImage("stations/genres_$state.png")
    }

    private fun countries(
        state: String,
        style: SchemeStyle = SchemeStyle.Light,
        width: WidthClass = WidthClass.Compact,
    ) {
        compose.showCountries(graph, style = style, layout = WindowLayout(width))
        compose.onRoot().captureRoboImage("stations/countries_$state.png")
    }

    @Test fun genres() = pages("light")

    @Test fun genresDark() = pages("dark", SchemeStyle.Dark)

    @Test fun genresBlack() = pages("black", SchemeStyle.Black)

    @Test @Config(fontScale = 2f) fun genresLargeText() = pages("200")

    @Test @Config(qualifiers = "+ldrtl") fun genresRightToLeft() = pages("rtl")

    @Test
    @Config(qualifiers = "w620dp-h1000dp")
    fun genresMedium() = pages("medium", width = WidthClass.Medium)

    @Test
    @Config(qualifiers = "w800dp-h800dp")
    fun genresExpanded() = pages("expanded", width = WidthClass.Expanded)

    @Test fun countries() = countries("light")

    @Test fun countriesDark() = countries("dark", SchemeStyle.Dark)

    @Test fun countriesBlack() = countries("black", SchemeStyle.Black)

    @Test @Config(fontScale = 2f) fun countriesLargeText() = countries("200")

    @Test @Config(qualifiers = "+ldrtl") fun countriesRightToLeft() = countries("rtl")

    @Test
    @Config(qualifiers = "w620dp-h1000dp")
    fun countriesMedium() = countries("medium", width = WidthClass.Medium)

    @Test
    @Config(qualifiers = "w800dp-h800dp")
    fun countriesExpanded() = countries("expanded", width = WidthClass.Expanded)

    /** A search on the Countries page, its countries narrowed to those whose names hold it. */
    @Test
    fun countriesSearched() {
        compose.showCountries(graph)
        compose.onNode(hasSetTextAction()).performTextInput("united")
        compose.onRoot().captureRoboImage("stations/countries_searched.png")
    }

    @Test
    fun fullList() {
        graph.favourites.put(SampleData.favourites)
        graph.stations.setList(jazz, ListState.Showing(SampleData.stations))
        compose.showStationList(graph, jazz)
        compose.awaitRow("Quiet Hours Ambient")
        compose.onRoot().captureRoboImage("stations/list.png")
    }

    /**
     * A full list's row's press-and-hold menu, opened beside the finger: Play, Edit station, then
     * Remove from favourites in a section of its own, as Harbour Jazz is a favourite.
     */
    private fun fullListMenu(name: String, style: SchemeStyle = SchemeStyle.Light) {
        graph.favourites.put(SampleData.favourites)
        graph.stations.setList(jazz, ListState.Showing(SampleData.stations))
        compose.showStationList(graph, jazz, style = style)
        compose.awaitRow("Harbour Jazz")
        compose.row("Harbour Jazz").performTouchInput { longClick() }
        compose.onNodeWithText("Remove from favourites").assertExists()
        screen(name)
    }

    @Test fun fullListMenu() = fullListMenu("list_menu")

    @Test fun fullListMenuDark() = fullListMenu("list_menu_dark", SchemeStyle.Dark)

    @Test @Config(fontScale = 2f) fun fullListMenuLargeText() = fullListMenu("list_menu_200")

    @Test
    @Config(qualifiers = "+ldrtl")
    fun fullListMenuRightToLeft() = fullListMenu("list_menu_rtl")

    private fun fullListCouldNotLoadMore(name: String, layout: WindowLayout = WindowLayout()) {
        graph.favourites.put(SampleData.favourites)
        graph.stations.setList(jazz, ListState.Showing(SampleData.stations, nextPageFailed = true))
        compose.showStationList(graph, jazz, layout = layout)
        compose.awaitText("Could not load more")
        compose.onRoot().captureRoboImage("stations/$name.png")
    }

    @Test fun fullListCouldNotLoadMore() = fullListCouldNotLoadMore("list_could_not_load_more")

    /** In two columns, the row across both. */
    @Test
    @Config(qualifiers = "w620dp-h1000dp")
    fun fullListCouldNotLoadMoreMedium() =
        fullListCouldNotLoadMore(
            "list_could_not_load_more_medium",
            WindowLayout(WidthClass.Medium),
        )

    @Test
    fun fullListError() {
        graph.stations.setList(jazz, ListState.Error)
        compose.showStationList(graph, jazz)
        compose.awaitText("Could not load stations")
        compose.onRoot().captureRoboImage("stations/list_error.png")
    }

    @Test
    fun searchResults() {
        withSections()
        graph.stations.setList(search, ListState.Showing(SampleData.stations.drop(2)))
        compose.showStations(graph)
        compose.searchFor("radio")
        compose.awaitRow("Quiet Hours Ambient")
        compose.onRoot().captureRoboImage("stations/search_results.png")
    }

    /** The bar with its text, Clear search and the filter button, mirrored. */
    @Test
    @Config(qualifiers = "+ldrtl")
    fun searchResultsRightToLeft() {
        withSections()
        graph.stations.setList(search, ListState.Showing(SampleData.stations.drop(2)))
        compose.showStations(graph)
        compose.searchFor("radio")
        compose.awaitRow("Quiet Hours Ambient")
        compose.onRoot().captureRoboImage("stations/search_results_rtl.png")
    }

    @Test
    fun searchResultsWithFilters() {
        val filtered = ListKey.Search(country = Country("PT"), tag = "classical")
        graph.stations.setList(filtered, ListState.Showing(listOf(SampleData.riversideClassical)))
        graph.references.countries = listOf(Country("PT"))
        compose.showStations(graph)
        compose.openFilters("Country")
        compose.choice("Portugal").performClick()
        compose.row("Genre").performClick()
        compose.choice("Classical").performClick()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.awaitRow("Riverside Classical")
        compose.onRoot().captureRoboImage("stations/search_filters.png")
    }

    @Test
    fun searchNoResults() {
        graph.stations.setList(search, ListState.Empty)
        compose.showStations(graph)
        compose.searchFor("radio")
        compose.awaitText("No stations found")
        compose.onRoot().captureRoboImage("stations/search_empty.png")
    }

    @Test
    fun filters() {
        withSections()
        compose.showStations(graph)
        compose.openFilters()
        screen("filters")
    }

    @Test
    @Config(qualifiers = "+w320dp-h640dp", fontScale = 2f)
    fun filtersNarrowLargeText() {
        withSections()
        compose.showStations(graph)
        compose.openFilters()
        screen("filters_320_200")
    }

    /**
     * Every country, too many for the window: the sheet stops short of the window's top. Under the
     * search bar, Any, the stations country suggested, then every country.
     */
    private fun everyCountry(name: String, style: SchemeStyle = SchemeStyle.Light) {
        withSections()
        graph.references.countries = Locale.getISOCountries().map(::Country)
        compose.showStations(graph, style = style)
        compose.openFilters("Country")
        screen(name)
    }

    @Test fun filtersEveryCountry() = everyCountry("filters_countries")

    @Test fun filtersEveryCountryDark() = everyCountry("filters_countries_dark", SchemeStyle.Dark)

    @Test
    @Config(fontScale = 2f)
    fun filtersEveryCountryLargeText() = everyCountry("filters_countries_200")

    @Test
    @Config(qualifiers = "+ldrtl")
    fun filtersEveryCountryRightToLeft() = everyCountry("filters_countries_rtl")

    /** Text typed: only the countries whose names hold it, ignoring case and accents. */
    @Test
    fun filtersCountriesSearched() {
        withSections()
        graph.references.countries = Locale.getISOCountries().map(::Country)
        compose.showStations(graph)
        compose.openFilters("Country")
        compose
            .onNode(hasSetTextAction() and hasContentDescription("Search countries"))
            .performTextInput("uni")
        screen("filters_countries_searched")
    }

    @Test
    fun filtersCountriesNoMatch() {
        withSections()
        compose.showStations(graph)
        compose.openFilters("Country")
        compose
            .onNode(hasSetTextAction() and hasContentDescription("Search countries"))
            .performTextInput("klingon")
        compose.awaitText("No country has that name")
        screen("filters_countries_no_match")
    }

    /** The sort button's menu over the results, the current sort ticked. */
    private fun sortMenu(name: String) {
        withSections()
        graph.stations.setList(search, ListState.Showing(SampleData.stations.drop(2)))
        compose.showStations(graph)
        compose.searchFor("radio")
        compose.awaitRow("Quiet Hours Ambient")
        compose.sortButton("Popular").performClick()
        screen(name)
    }

    @Test fun searchSortMenu() = sortMenu("search_sort_menu")

    @Test
    @Config(qualifiers = "+ldrtl")
    fun searchSortMenuRightToLeft() = sortMenu("search_sort_menu_rtl")

    @Test
    fun filtersLanguages() {
        withSections()
        val languages =
            listOf(
                Language("en", "english"),
                Language("es", "spanish"),
                Language("de", "german"),
                Language("fr", "french"),
                Language("pt", "portuguese"),
            )
        graph.references.languages.value = ListState.Showing(languages)
        compose.showStations(graph)
        compose.openFilters("Language")
        screen("filters_languages")
    }

    @Test
    fun filtersLanguagesError() {
        withSections()
        graph.references.languages.value = ListState.Error
        compose.showStations(graph)
        compose.openFilters("Language")
        screen("filters_languages_error")
    }
}
