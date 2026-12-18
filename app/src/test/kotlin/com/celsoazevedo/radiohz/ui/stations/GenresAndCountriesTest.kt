package com.celsoazevedo.radiohz.ui.stations

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Stations › Genres and Stations › Countries (docs/features/stations.md, genres and countries):
 * every genre in the app's order, every country the device knows in alphabetical order with its
 * search, each opening its full list, and Back.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp")
class GenresAndCountriesTest {
    @get:Rule val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val graph = TestAppGraph()
    private val navigator = RecordingNavigator()

    @Test
    fun theGenresPageListsEveryGenreInOrderAndEachOpensItsList() {
        compose.showGenres(navigator)

        compose.onNode(isHeading() and hasText("Genres")).assertExists()
        assertEquals(Genre.entries.map { context.getString(it.label) }, rows())
        compose.onNode(hasText("Jazz") and hasClickAction()).performClick()
        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(
            listOf(Destination.StationList(ListKey.Genre("jazz")), RecordingNavigator.BACK),
            navigator.calls,
        )
    }

    @Test
    fun theCountriesPageListsEveryCountryByNameAndItsSearchNarrowsThem() {
        val codes = listOf("PT", "GB", "AX", "DE", "CI")
        graph.references.countries = codes.map(::Country)
        compose.showCountries(graph, navigator)

        compose.onNode(isHeading() and hasText("Countries")).assertExists()
        assertEquals(
            listOf("AX", "CI", "DE", "PT", "GB").map { countryName(Country(it), Locale.UK) },
            rows(),
        )

        // Without case or accents, as Settings › Country searches.
        compose.onNode(hasSetTextAction()).performTextInput("cote")
        compose.waitForIdle()
        assertEquals(listOf(countryName(Country("CI"), Locale.UK)), rows())

        compose.onNode(hasSetTextAction()).performTextReplacement("xyzzy")
        compose.waitForIdle()
        compose.onNode(hasText("No country has that name")).assertExists()

        compose.onNode(hasSetTextAction()).performTextReplacement("port")
        compose.waitForIdle()
        compose.onNode(hasText("Portugal") and hasClickAction()).performClick()
        assertEquals(
            listOf(Destination.StationList(ListKey.PopularInCountry(Country("PT")))),
            navigator.calls,
        )
    }

    @Test
    fun theCountriesPageHoldsEveryCountryTheDeviceKnows() {
        compose.showCountries(graph, navigator)

        compose
            .onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText("Zimbabwe") and hasClickAction())
        compose.onNode(hasText("Zimbabwe") and hasClickAction()).assertExists()
    }

    /** The texts of the rows a tap acts on, in order: the genres or the countries shown. */
    private fun rows(): List<String> =
        compose
            .onAllNodes(hasClickAction() and !hasSetTextAction())
            .fetchSemanticsNodes()
            .mapNotNull { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
            }
}
