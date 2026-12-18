package com.celsoazevedo.radiohz.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.github.takahirom.roborazzi.captureRoboImage
import java.util.Locale
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Station rows in two columns, in the whole frame of a tablet held sideways and of a foldable open,
 * with rows of one line and of several side by side (docs/design-system.md, the grouped list): in
 * the search results the two rows of each line are as tall as each other, the lines as tall as
 * their rows need; in Favourites' list every row is as tall as a row can be. So neither column has
 * a gap under a row shorter than its neighbour. Each is also recorded as a screenshot.
 */
@RunWith(AndroidJUnit4::class)
class StationColumnLinesTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph()

    /**
     * Stations whose rows differ in height: in some lines a name of two lines beside one of one, a
     * row without labels beside one with them; in another two rows alike, so that the lines
     * themselves differ.
     */
    private val uneven =
        (1..8).map { n ->
            val long = n == 2 || n == 5
            SampleData.harbourJazz.copy(
                id = "0a1b2c3d-0000-4000-8000-4000000%05d".format(Locale.ROOT, n),
                name =
                    if (long)
                        "Found $n, a station whose name is long enough to take two lines in its column " +
                            "of a wide window, whatever the font"
                    else "Found $n",
                codec = if (n == 3) "" else SampleData.harbourJazz.codec,
                bitrate = if (n == 3) 0 else SampleData.harbourJazz.bitrate,
            )
        }

    @Test
    @Config(qualifiers = "en-rGB-w1280dp-h800dp")
    fun favouritesOnATabletSideways() = checkFavourites("tablet")

    @Test
    @Config(qualifiers = "en-rGB-w900dp-h1000dp")
    fun favouritesOnAFoldable() = checkFavourites("foldable")

    @Test
    @Config(qualifiers = "en-rGB-w1280dp-h800dp")
    fun searchResultsOnATabletSideways() = checkSearchResults("tablet")

    @Test
    @Config(qualifiers = "en-rGB-w900dp-h1000dp")
    fun searchResultsOnAFoldable() = checkSearchResults("foldable")

    /** Favourites as a list, and its screenshot in the [window] named. */
    private fun checkFavourites(window: String) {
        graph.stations.put(*uneven.toTypedArray())
        graph.favourites.put(
            uneven.mapIndexed { i, station ->
                Favourite(station, position = i, addedAt = SampleData.NOW, playedAt = null)
            },
        )
        compose.setContent { RadioHzApp(graph) }
        compose
            .onNode(
                hasText("Favourites") and
                    hasClickAction() and
                    hasAnyAncestor(hasTestTag(FrameTags.RAIL)),
            )
            .performClick()
        val page = hasTestTag(Destination.Favourites.toString())
        compose.waitUntilAtLeastOneExists(row(uneven.first(), page), WAIT)
        val heights = assertLinesEven(page)
        assertEquals("every row as tall: $heights", 1, heights.size)
        compose.onRoot().captureRoboImage("favourites/list_uneven_$window.png")
    }

    /** The search results, and their screenshot in the [window] named. */
    private fun checkSearchResults(window: String) {
        graph.stations.put(*uneven.toTypedArray())
        graph.stations.setList(ListKey.Search(SEARCH), ListState.Showing(uneven))
        compose.setContent { RadioHzApp(graph) }
        compose.onNode(hasSetTextAction()).performTextInput(SEARCH)
        compose.onNode(hasSetTextAction()).performImeAction()
        val page = hasTestTag(Destination.Stations.toString())
        compose.waitUntilAtLeastOneExists(row(uneven.first(), page), WAIT)
        val heights = assertLinesEven(page)
        // The lines themselves differ, so the rows were matched, not all made the same.
        assertTrue("the lines differ in height: $heights", heights.size > 1)
        compose.onRoot().captureRoboImage("stations/search_uneven_$window.png")
    }

    private fun row(station: Station, page: SemanticsMatcher) =
        hasClickAction() and hasText(station.name) and hasAnyAncestor(page)

    /**
     * Each line's two rows side by side, at the same top and as tall as each other; returns the
     * heights of the rows.
     */
    private fun assertLinesEven(page: SemanticsMatcher): Set<Float> {
        val rows: List<Rect> = uneven.mapNotNull { station ->
            compose.onAllNodes(row(station, page)).fetchSemanticsNodes().firstOrNull()?.boundsInRoot
        }
        assertTrue("the first three lines show", rows.size >= 6)
        val heights = rows.map { it.height }.toSet()
        rows
            .chunked(2)
            .filter { it.size == 2 }
            .forEachIndexed { line, (start, end) ->
                assertTrue(
                    "line $line is two columns",
                    abs(start.left - end.left) > start.width / 2,
                )
                assertEquals("line $line's top", start.top, end.top, 0.5f)
                assertEquals("line $line's heights", start.height, end.height, 0.5f)
            }
        return heights
    }

    private companion object {
        const val SEARCH = "found"
        const val WAIT = 5_000L
    }
}
