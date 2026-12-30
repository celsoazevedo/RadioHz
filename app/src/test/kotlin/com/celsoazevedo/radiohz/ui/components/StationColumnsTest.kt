package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.isWholeOnOneLine
import com.celsoazevedo.radiohz.ui.stations.StationGrid
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The station lists' columns at every text size (docs/design-system.md, adaptive layout): a station
 * row's least width keeps its text whole, and the pages show one column where two would be narrower
 * than that.
 */
@RunWith(AndroidJUnit4::class)
class StationColumnsTest {
    @get:Rule val compose = createComposeRule()

    /**
     * Every station row the lists show, each in its group's item, as the lists show them: the
     * sample stations, with their labels, and the playing one.
     */
    @Composable
    private fun EveryRow(row: @Composable (Station, @Composable () -> Unit) -> Unit) {
        SampleData.stations.forEach { station ->
            row(station) { GroupItem(GroupPlace.Alone) { StationRow(station, false, {}, {}) } }
        }
        // As Favourites shows the playing station: no labels, the heart, "Playing now".
        val playing = SampleData.longName.copy(id = "playing", name = "Playing Station")
        row(playing) {
            GroupItem(GroupPlace.Alone) {
                StationRow(
                    playing,
                    isFavourite = true,
                    onClick = {},
                    onFavouriteClick = {},
                    showLabels = false,
                    playing = true,
                )
            }
        }
    }

    /** No word broken, and "Playing now" and the format and bitrate labels each on one line. */
    private fun assertRowsWhole() {
        compose.waitForIdle()
        compose.assertNoWordBroken()
        val labels =
            SemanticsMatcher("a format or bitrate label") { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any {
                    it.text in setOf("MP3", "AAC", "AAC+") || it.text.endsWith(" kbps")
                }
            }
        compose.onAllNodes(labels, useUnmergedTree = true).assertAll(isWholeOnOneLine())
        compose.onNode(hasText("Playing now"), useUnmergedTree = true).assert(isWholeOnOneLine())
    }

    /** Every row at the least width [stationRowLeastWidth] gives at the current text size. */
    private fun checkLeastWidth() {
        compose.showComponents {
            val textSize =
                with(LocalDensity.current) { MaterialTheme.typography.bodyMedium.fontSize.toDp() }
            Column(Modifier.width(stationRowLeastWidth(textSize))) { EveryRow { _, row -> row() } }
        }
        assertRowsWhole()
    }

    @Test
    @Config(qualifiers = "en-rGB-w600dp-h2000dp", fontScale = 1f)
    fun aRowAtItsLeastWidthAt100Percent() = checkLeastWidth()

    @Test
    @Config(qualifiers = "en-rGB-w600dp-h2000dp", fontScale = 1.15f)
    fun aRowAtItsLeastWidthAt115Percent() = checkLeastWidth()

    @Test
    @Config(qualifiers = "en-rGB-w600dp-h2000dp", fontScale = 1.3f)
    fun aRowAtItsLeastWidthAt130Percent() = checkLeastWidth()

    @Test
    @Config(qualifiers = "en-rGB-w600dp-h2000dp", fontScale = 1.5f)
    fun aRowAtItsLeastWidthAt150Percent() = checkLeastWidth()

    @Test
    @Config(qualifiers = "en-rGB-w600dp-h2000dp", fontScale = 1.8f)
    fun aRowAtItsLeastWidthAt180Percent() = checkLeastWidth()

    @Test
    @Config(qualifiers = "en-rGB-w600dp-h2000dp", fontScale = 2f)
    fun aRowAtItsLeastWidthAt200Percent() = checkLeastWidth()

    /**
     * Every row in a station grid, on a page [page] wide beside the rail in a medium window, as the
     * frame lays its pages out; the number of columns the rows show in.
     */
    private fun showPage(page: Dp): Int {
        compose.showComponents {
            CompositionLocalProvider(LocalWindowLayout provides WindowLayout(WidthClass.Medium)) {
                Box(Modifier.width(page)) {
                    ProvidePageLayout {
                        val rows = mutableListOf<Pair<Station, @Composable () -> Unit>>()
                        EveryRow { station, row -> rows += station to row }
                        StationGrid { items(rows, key = { it.first.id }) { it.second() } }
                    }
                }
            }
        }
        compose.waitForIdle()
        // The rows, which read their text; the hearts read only their labels.
        return compose
            .onAllNodes(hasClickAction() and hasText("", substring = true))
            .fetchSemanticsNodes()
            .map { it.boundsInRoot.left }
            .distinct()
            .size
    }

    // At 600 dp and 200%, the 96 dp rail leaves the page 504 dp: two columns of 252 dp, less
    // their groups' margins, would break names and "Playing now".
    @Test
    @Config(qualifiers = "en-rGB-w600dp-h2000dp", fontScale = 2f)
    fun oneColumnWhereTwoWouldBreakTheRows() {
        assertEquals("columns", 1, showPage(504.dp))
        assertRowsWhole()
    }

    // Two columns of 252 dp would break most names of two words, as "Riverside Classical".
    @Test
    @Config(qualifiers = "en-rGB-w600dp-h2000dp")
    fun oneColumnOnTheNarrowestMediumPage() {
        assertEquals("columns", 1, showPage(504.dp))
        assertRowsWhole()
    }

    /** A foldable open, 673 dp wide, at the default text size. */
    @Test
    @Config(qualifiers = "en-rGB-w600dp-h2000dp")
    fun twoColumnsOnAnOpenFoldable() {
        assertEquals("columns", 2, showPage(577.dp))
        assertRowsWhole()
        compose
            .onNode(hasText("Riverside Classical"), useUnmergedTree = true)
            .assert(isWholeOnOneLine())
    }

    @Test
    fun theColumnsFollowThePagesWidthAndTheTextSize() {
        fun columns(width: WidthClass, page: Dp = Dp.Unspecified, text: Dp = Dp.Unspecified) =
            WindowLayout(width, pageWidth = page, rowTextSize = text).stationColumns
        // Not known outside the frame: the width class alone.
        assertEquals(listOf(1, 2, 2), WidthClass.entries.map { columns(it) })
        // The default text size (13 dp) at 600, 840 and 1,200 dp, beside the rail and the pane.
        assertEquals(1, columns(WidthClass.Medium, 504.dp, 13.dp))
        assertEquals(2, columns(WidthClass.Expanded, 744.dp, 13.dp))
        assertEquals(2, columns(WidthClass.Expanded, 696.dp, 13.dp))
        // Two columns of 276 dp on a page of 552 dp, a window of 648 dp beside the rail.
        assertEquals(1, columns(WidthClass.Medium, 551.dp, 13.dp))
        assertEquals(2, columns(WidthClass.Medium, 552.dp, 13.dp))
        // 200% (25 dp): two columns of 372 dp on a page of 744 dp, a window of 840 dp.
        assertEquals(1, columns(WidthClass.Medium, 743.dp, 25.dp))
        assertEquals(2, columns(WidthClass.Expanded, 744.dp, 25.dp))
        assertEquals(1, columns(WidthClass.Expanded, 696.dp, 25.dp))
        // Never more than one on a compact window, however much room.
        assertEquals(1, columns(WidthClass.Compact, 599.dp, 13.dp))
    }
}
