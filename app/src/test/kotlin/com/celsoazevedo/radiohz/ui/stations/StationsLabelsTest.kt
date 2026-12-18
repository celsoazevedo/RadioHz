package com.celsoazevedo.radiohz.ui.stations

import android.graphics.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.testing.serviceInfo
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.ui.format.countryName
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * What the Stations page's labels say (docs/features/stations.md, accessibility; docs/text.md,
 * translation): a shortcut is named by its genre or country alone, each filter says what a tap on
 * it does, and the filters' sheet is named by its page's title.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class StationsLabelsTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    /**
     * Right to left, a shortcut is named by its genre or its country, in the device's language,
     * alone: no sentence to set it apart in, and its flag read as nothing.
     */
    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h891dp-xhdpi")
    fun rightToLeftEachShortcutIsNamedByItsGenreOrCountryAlone() {
        val arabic = Locale.forLanguageTag("ar-EG")
        graph.withHomeSections()
        compose.showStations(graph)
        compose.waitForIdle()

        listOf(
                countryName(Country("GB"), arabic),
                countryName(Country("DE"), arabic),
                string(Genre.Jazz.label),
            )
            .forEach { name ->
                compose
                    .onNode(hasText(name) and hasRole(Role.Button))
                    .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
            }
    }

    /** Each filter says what a tap on it does, after the filter and what it is set to. */
    @Test
    fun eachFilterSaysATapChangesIt() {
        compose.showStations(graph)
        compose.openFilters()

        val stops = compose.screenReaderStops()

        listOf("Country, Any", "Language, Any", "Genre, Any").forEach { filter ->
            assertTrue("$filter in $stops", "$filter {click: Change}" in stops)
        }
    }

    /**
     * Every stop on the home page that a tap acts on names what the tap does, or has a role whose
     * action screen readers already word, as a button.
     */
    @Test
    fun everyRowOfTheHomePageSaysWhatATapDoes() {
        graph.withHomeSections()
        compose.showStations(graph)

        val unnamed = compose.screenReaderStops().filter { it.endsWith("{click}") && "[" !in it }

        assertEquals("Rows whose tap is not named", emptyList<String>(), unnamed)
    }

    /** The sheet is named by its page's title, not Material's "Bottom sheet". */
    @Test
    fun theSheetIsNamedByItsPagesTitle() {
        compose.showStations(graph)
        compose.openFilters()

        assertEquals(listOf("Filters"), paneTitles())

        compose.row("Country").performClick()
        assertEquals(listOf("Country"), paneTitles())
    }

    /**
     * Named, the sheet keeps the bounds it shows at, which services get: it starts where the scrim
     * above it, "Close sheet", ends, so that the scrim keeps its own part of the screen.
     */
    @Test
    fun theNamedSheetKeepsItsPlaceUnderTheScrim() {
        compose.showStations(graph)
        compose.openFilters()
        compose.waitForIdle()

        val sheet = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))
        val scrim = compose.onNode(hasContentDescription("Close sheet"))
        val sheetBounds = Rect().also(sheet.serviceInfo()::getBoundsInScreen)
        val scrimBounds = Rect().also(scrim.serviceInfo()::getBoundsInScreen)

        assertTrue("The scrim: $scrimBounds", scrimBounds.height() > 0)
        assertEquals("The sheet: $sheetBounds", scrimBounds.bottom, sheetBounds.top)
    }

    /** The pane titles accessibility services get, from each node that has one. */
    private fun paneTitles(): List<String> {
        compose.waitForIdle()
        return compose
            .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))
            .fetchSemanticsNodes()
            .map { node ->
                val title = node.config.getOrNull(SemanticsProperties.PaneTitle)
                assertEquals(title, node.serviceInfo().paneTitle?.toString())
                title.orEmpty()
            }
    }
}
