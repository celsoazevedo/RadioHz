package com.celsoazevedo.radiohz.ui.stations

import android.content.Context
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.focusedLabel
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.format.countriesByName
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Stations › Genres and Stations › Countries (docs/features/stations.md, genres and countries):
 * every genre in the app's order, every country the device knows in alphabetical order with its
 * search, each opening its full list, and Back; in two columns from medium width, read across, then
 * down, by a screen reader, Tab and the arrow keys.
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

    @Test
    @Config(qualifiers = "en-rGB-w620dp-h1000dp")
    fun inTwoColumnsTheGenresReadAcrossThenDown() {
        compose.showGenres(layout = WindowLayout(WidthClass.Medium))

        assertEquals(Genre.entries.map { context.getString(it.label) }, rows())
        assertAcrossThenDown(Genre.entries.map { context.getString(it.label) })
    }

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w620dp-h1000dp")
    fun inTwoColumnsRightToLeftTheGenresStartOnTheRight() {
        compose.showGenres(layout = WindowLayout(WidthClass.Medium))

        assertAcrossThenDown(Genre.entries.map { context.getString(it.label) }, rtl = true)
    }

    /** The countries, and those a search leaves, an odd number of them, the last alone. */
    @Test
    @Config(qualifiers = "en-rGB-w620dp-h1000dp")
    fun inTwoColumnsTheCountriesAndASearchOfThemReadAcrossThenDown() {
        graph.references.countries = listOf("PT", "GB", "AE", "DE", "US", "PL").map(::Country)
        compose.showCountries(graph, layout = WindowLayout(WidthClass.Medium))
        assertAcrossThenDown(
            listOf(
                "Germany",
                "Poland",
                "Portugal",
                "United Arab Emirates",
                "United Kingdom",
                "United States",
            ),
        )

        compose.onNode(hasSetTextAction()).performTextInput("united")
        compose.waitForIdle()
        assertEquals(listOf("United Arab Emirates", "United Kingdom", "United States"), rows())
        assertAcrossThenDown(rows())
    }

    /**
     * A name of two lines sets the height of the row beside it too, whose name is in its middle.
     */
    @Test
    @Config(qualifiers = "en-rGB-w480dp-h1000dp")
    fun inTwoColumnsTheTwoRowsOfALineAreAsTallAsEachOther() {
        graph.references.countries = listOf("PT", "GS", "ES", "SE").map(::Country)
        compose.showCountries(graph, layout = WindowLayout(WidthClass.Medium))

        val (portugal, islands, spain, sweden) = rows().map(::boundsOf)
        assertEquals(islands.height, portugal.height)
        assertEquals(spain.height, sweden.height)
        assertTrue("${islands.height} over ${spain.height}", islands.height > spain.height)
        val name =
            compose
                .onAllNodes(hasText("Portugal"), useUnmergedTree = true)
                // The row's own, before the room Portugal takes in the row beside it.
                .onFirst()
                .getUnclippedBoundsInRoot()
        assertEquals(
            ((portugal.top + portugal.bottom) / 2).value,
            ((name.top + name.bottom) / 2).value,
            1f,
        )
    }

    /** Where two columns would be too narrow for station rows at the user's text size, one. */
    @Test
    @Config(qualifiers = "en-rGB-w504dp-h1000dp", fontScale = 2f)
    fun atLargeTextOnAMediumWindowThereIsOneColumn() {
        compose.showGenres(
            layout = WindowLayout(WidthClass.Medium, pageWidth = 504.dp, rowTextSize = 26.dp),
        )

        val (first, second) = rows().take(2).map(::boundsOf)
        assertEquals(first.left, second.left)
        assertTrue(second.top >= first.bottom)
    }

    /** From the search bar, and past the rows on screen, which the list brings into view. */
    @Test
    @Config(qualifiers = "en-rGB-w620dp-h1000dp")
    fun inTwoColumnsTabGoesAcrossThenDown() {
        compose.showCountries(graph, layout = WindowLayout(WidthClass.Medium))
        compose.useKeyboard()
        compose.onNode(hasSetTextAction()).requestFocus()

        val names = countriesByName(graph.references.countries(), Locale.UK).map { it.second }
        assertEquals(names.take(50), List(50) { focusedAfter(Key.Tab) })
    }

    @Test
    @Config(qualifiers = "en-rGB-w620dp-h1000dp")
    fun inTwoColumnsTheArrowKeysGoToTheRowOnThatSide() {
        compose.showGenres(layout = WindowLayout(WidthClass.Medium))
        compose.useKeyboard()
        compose.onNode(hasText("Pop") and hasClickAction()).requestFocus()

        assertEquals(
            listOf("Rock", "Talk", "News", "Dance", "Oldies", "Talk"),
            listOf(
                    Key.DirectionRight,
                    Key.DirectionDown,
                    Key.DirectionLeft,
                    Key.DirectionDown,
                    Key.DirectionRight,
                    Key.DirectionUp,
                )
                .map(::focusedAfter),
        )
    }

    private fun boundsOf(name: String): DpRect =
        compose.onNode(hasText(name) and hasClickAction()).getUnclippedBoundsInRoot()

    /**
     * The rows [names] stand in two columns, two to a line, the first at the start: each line under
     * the last, and a last row alone as wide as the others, under the first.
     */
    private fun assertAcrossThenDown(names: List<String>, rtl: Boolean = false) {
        val lines = names.map(::boundsOf).chunked(2)
        lines.zipWithNext().forEach { (line, next) ->
            assertTrue(next[0].top >= line[0].bottom)
            assertEquals(line[0].left, next[0].left)
            assertEquals(line[0].right, next[0].right)
        }
        lines
            .filter { it.size == 2 }
            .forEach { (first, second) ->
                assertEquals(first.top, second.top)
                if (rtl) assertTrue(second.right < first.left)
                else assertTrue(second.left > first.right)
            }
    }

    /** What has the focus once [key] is pressed. */
    private fun focusedAfter(key: Key): String {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
        return compose.focusedLabel()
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
