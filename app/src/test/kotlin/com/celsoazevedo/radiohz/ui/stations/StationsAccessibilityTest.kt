package com.celsoazevedo.radiohz.ui.stations

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import java.util.Locale
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The accessibility of every state of the Stations page and a full list, with the filters, the app
 * menu and the end-recording question open (docs/quality.md): labels, touch targets, text not cut
 * off, and the Accessibility Test Framework's checks.
 *
 * So that every target is measured as it is drawn, rather than where scrolling would bring it,
 * everything fits on screen: the window is wide enough for every genre and country and tall enough
 * for every section, the layout still follows the window layout each test gives, and the lists of
 * choices are short. StationsScreenTest shows the same states on a phone.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w1600dp-h2400dp-xhdpi")
open class StationsAccessibilityTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()
    private val britain = ListKey.PopularInCountry(Country("GB"))
    private val search = ListKey.Search("jazz")

    private fun show(layout: WindowLayout = WindowLayout()) =
        compose.showStations(graph, layout = layout)

    /**
     * Puts different stations in each section: the framework's checks count a station shown in two
     * sections as two items that read the same.
     */
    private fun showingDifferentStations() {
        val (first, second, third) = SampleData.stations.chunked(3)
        graph.stations.setList(britain, ListState.Showing(first))
        graph.stations.setList(ListKey.PopularWorldwide, ListState.Showing(second))
        graph.stations.setList(ListKey.NewStations, ListState.Showing(third))
        graph.references.countriesByStations.value =
            ListState.Showing(SampleData.countriesByStations)
    }

    @Test
    fun homeWithItsSections() {
        showingDifferentStations()
        show()

        compose.assertAccessible()
    }

    @Test
    fun homeWithSectionsLoadingEmptyAndFailed() {
        showingDifferentStations()
        graph.stations.setList(britain, ListState.Error)
        graph.stations.setList(ListKey.NewStations, ListState.Empty)
        graph.references.countriesByStations.value = ListState.Error
        show()

        compose.assertAccessible()
    }

    /** The section of the app's language and Most voted, each failed with its own Retry. */
    @Test
    fun homeWithTheLanguagesSectionAndMostVotedFailed() {
        showingDifferentStations()
        val english = Language("en", "english")
        graph.references.languages.value = ListState.Showing(listOf(english))
        graph.stations.setList(ListKey.PopularInLanguage(english), ListState.Error)
        graph.stations.setList(ListKey.MostVoted, ListState.Error)
        show()

        compose.onNode(hasContentDescription("Retry Popular in English")).assertExists()
        compose.onNode(hasContentDescription("Retry Most voted")).assertExists()
        compose.assertAccessible()
    }

    @Test
    fun homeWithTheCountriesLoading() {
        showingDifferentStations()
        graph.references.countriesByStations.value = ListState.Loading
        show()

        compose.assertAccessible()
    }

    @Test
    fun homeWithTheCountriesNotUpdated() {
        showingDifferentStations()
        graph.references.countriesByStations.value =
            ListState.Showing(SampleData.countriesByStations, refreshFailed = true)
        show()

        compose.assertAccessible()
    }

    @Test
    fun theGenresPage() {
        compose.showGenres()

        compose.assertAccessible()
    }

    @Test
    fun theCountriesPage() {
        compose.showCountries(graph)

        compose.assertAccessible()
    }

    @Test
    fun theCountriesPageWithNoCountryOfThatName() {
        compose.showCountries(graph)
        compose.onNode(hasSetTextAction()).performTextInput("xyzzy")
        compose.awaitText("No country has that name")

        compose.assertAccessible()
    }

    @Test
    fun homeWithASectionNotUpdated() {
        showingDifferentStations()
        val failed = ListState.Showing(SampleData.stations.take(3), refreshFailed = true)
        graph.stations.setList(britain, failed)
        show()

        compose.assertAccessible()
    }

    @Test
    fun homeInTwoColumns() {
        showingDifferentStations()
        show(WindowLayout(WidthClass.Medium))

        compose.assertAccessible()
    }

    /** The playing row's highlight and "Playing now" in the playing colour, in two columns. */
    @Test
    fun homeInTwoColumnsWithAStationPlaying() {
        showingDifferentStations()
        graph.player.state.value = SampleData.playing
        show(WindowLayout(WidthClass.Medium))

        compose.assertAccessible()
    }

    @Test
    fun theAppMenu() {
        showingDifferentStations()
        show()
        compose.onNodeWithContentDescription("More options").performClick()

        compose.assertAccessible()
    }

    @Test
    fun theQuestionBeforeARecordingEnds() {
        showingDifferentStations()
        graph.player.state.value = SampleData.recording
        show()
        compose.row("Meadow Talk").performClick()
        compose.onNodeWithText("Stop the recording?").assertExists()

        compose.assertAccessible()
    }

    @Test
    fun searchResults() {
        graph.stations.setList(search, ListState.Showing(SampleData.stations))
        show(WindowLayout(WidthClass.Expanded))
        compose.searchFor("jazz")
        compose.awaitRow("Quiet Hours Ambient")

        compose.assertAccessible()
    }

    @Test
    fun searchResultsWithFiltersSetAndARefreshThatFailed() {
        val filtered = ListKey.Search(country = Country("PT"), tag = "jazz")
        val failed = ListState.Showing(listOf(SampleData.riversideClassical), refreshFailed = true)
        graph.stations.setList(filtered, failed)
        graph.references.countries = listOf(Country("PT"))
        show()
        compose.openFilters("Country")
        compose.choice("Portugal").performClick()
        compose.row("Genre").performClick()
        compose.choice("Jazz").performClick()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.awaitText("Could not update")

        compose.assertAccessible()
    }

    @Test
    fun aSearchWithNoResults() {
        graph.stations.setList(search, ListState.Empty)
        show()
        compose.searchFor("jazz")
        compose.awaitText("No stations found")

        compose.assertAccessible()
    }

    @Test
    fun aSearchThatFailed() {
        graph.stations.setList(search, ListState.Error)
        show()
        compose.searchFor("jazz")
        compose.awaitText("Could not load stations")

        compose.assertAccessible()
    }

    @Test
    fun theFilters() {
        show()
        compose.openFilters()

        compose.assertAccessible()
    }

    @Test
    fun theCountries() {
        graph.references.countries = listOf(Country("PT"), Country("GB"), Country("IE"))
        show()
        compose.openFilters("Country")

        compose.assertAccessible()
    }

    @Test
    fun theCountriesWithNoCountryOfThatName() {
        show()
        compose.openFilters("Country")
        compose
            .onNode(hasSetTextAction() and hasContentDescription("Search countries"))
            .performTextInput("xyzzy")
        compose.awaitText("No country has that name")

        compose.assertAccessible()
    }

    @Test
    fun theLanguagesWithTheAppsSuggested() {
        val languages = listOf(Language("de", "german"), Language("en", "english"))
        graph.references.languages.value = ListState.Showing(languages)
        show()
        compose.openFilters("Language")
        compose.awaitText("Your language")

        compose.assertAccessible()
    }

    @Test
    fun theSortMenuOverTheResults() {
        graph.stations.setList(search, ListState.Showing(SampleData.stations))
        show()
        compose.searchFor("jazz")
        compose.awaitRow("Quiet Hours Ambient")
        compose.sortButton("Popular").performClick()

        compose.assertAccessible()
    }

    @Test
    fun theLanguages() {
        val languages = listOf(Language("pt", "portuguese"), Language("de", "german"))
        graph.references.languages.value = ListState.Showing(languages, refreshFailed = true)
        show()
        compose.openFilters("Language")

        compose.assertAccessible()
    }

    @Test
    fun theLanguagesLoadingAndFailed() {
        show()
        compose.openFilters("Language")
        compose.assertAccessible()

        graph.references.languages.value = ListState.Error
        compose.onNodeWithText("Could not load languages").assertExists()
        compose.assertAccessible()
    }

    @Test
    fun theGenres() {
        show()
        compose.openFilters("Genre")

        compose.assertAccessible()
    }

    @Test
    fun aFullList() {
        graph.stations.setList(ListKey.Genre("jazz"), ListState.Showing(SampleData.stations))
        compose.showStationList(graph, ListKey.Genre("jazz"))
        compose.awaitRow("Quiet Hours Ambient")

        compose.assertAccessible()
    }

    @Test
    fun aFullListInTwoColumnsWhoseRefreshFailed() {
        val failed = ListState.Showing(SampleData.stations, refreshFailed = true)
        graph.stations.setList(ListKey.PopularWorldwide, failed)
        val layout = WindowLayout(WidthClass.Medium)
        compose.showStationList(graph, ListKey.PopularWorldwide, layout = layout)
        compose.awaitText("Could not update")

        compose.assertAccessible()
    }

    @Test
    fun aFullListLoading() {
        compose.showStationList(graph, ListKey.Genre("jazz"))

        compose.assertAccessible()
    }

    @Test
    fun aFullListEmptyAndFailed() {
        graph.stations.setList(ListKey.Genre("jazz"), ListState.Empty)
        compose.showStationList(graph, ListKey.Genre("jazz"))
        compose.awaitText("No stations found")
        compose.assertAccessible()

        graph.stations.setList(ListKey.Genre("jazz"), ListState.Error)
        compose.awaitText("Could not load stations")
        compose.assertAccessible()
    }
}

/** The same at 200% text, in a window that fits the larger shortcuts and sections. */
@Config(qualifiers = "en-rGB-w2800dp-h4000dp-xhdpi", fontScale = 2f)
class StationsLargeTextAccessibilityTest : StationsAccessibilityTest()

/**
 * The filters on short phones at 200% text, and every country on a phone, too many for the window:
 * the sheet stops short of the window's top, so that a tap above it, "Close sheet", still closes
 * it, however tall its content.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
class StationsSheetOnShortPhonesAccessibilityTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    @Test
    fun theFiltersOn320dp() {
        compose.showStations(graph)
        compose.openFilters()

        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp-xhdpi", fontScale = 2f)
    fun theFiltersOn360dp() {
        compose.showStations(graph)
        compose.openFilters()

        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi", fontScale = 1f)
    fun everyCountryOnAPhone() {
        graph.references.countries = Locale.getISOCountries().map(::Country)
        compose.showStations(graph)
        compose.openFilters("Country")

        compose.assertAccessible()
    }
}
