package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.image.FakeLogoStore
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.textLayouts
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.themeColorScheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The station row and the station logo, in the ways only some lists use them. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class StationRowTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun aLogoThatFailedOnThePageShowsTheRadioIconWithoutAskingAgain() {
        // As a row whose logo failed scrolls away and back, it shows the radio icon at once,
        // rather than ask again, wait for the error, and recompose.
        val stations =
            (1..100).map { SampleData.harbourJazz.copy(id = id(it), name = "Station $it") }
        val logos = FakeLogoStore().apply { failing += stations.map { it.id } }
        compose.showComponents(logos = logos) {
            ProvideFailedLogos {
                LazyColumn {
                    items(stations, key = { it.id }) { StationLogo(it, Modifier.size(40.dp)) }
                }
            }
        }
        compose.waitForIdle()

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(stations.lastIndex)
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.waitForIdle()

        assertEquals(stations.first(), logos.requested.first())
        assertEquals(logos.requested.distinct(), logos.requested)
    }

    /**
     * docs/design-system.md, station logos: after Clear cache ([LocalLogoClears] changing) every
     * logo shown is asked for again, as if shown for the first time, one that failed on the page
     * too; until then, neither is asked again.
     */
    @Test
    fun afterClearCacheEveryLogoShownIsAskedForAgainAndOneThatFailedToo() {
        val shown = SampleData.harbourJazz
        val failed = SampleData.nowherePop
        val logos = FakeLogoStore().apply { failing += failed.id }
        var clears by mutableIntStateOf(0)
        compose.showComponents(logos = logos) {
            CompositionLocalProvider(LocalLogoClears provides clears) {
                ProvideFailedLogos {
                    StationLogo(shown, Modifier.size(40.dp))
                    StationLogo(failed, Modifier.size(40.dp))
                }
            }
        }
        compose.waitForIdle()
        assertEquals(1, logos.requested.count { it == shown })
        assertEquals(1, logos.requested.count { it == failed })

        clears++
        compose.waitForIdle()

        assertEquals(2, logos.requested.count { it == shown })
        assertEquals(2, logos.requested.count { it == failed })
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals(4, logos.requested.size)
    }

    @Test
    fun aRowsTapCanSayWhatItDoes() {
        compose.showComponents {
            StationRow(SampleData.harbourJazz, false, {}, {}, onClickLabel = "Play")
        }

        compose
            .onNode(hasClickAction() and hasText("Harbour Jazz"))
            .assert(
                SemanticsMatcher("tap named Play") {
                    it.config[SemanticsActions.OnClick].label == "Play"
                },
            )
    }

    /**
     * docs/features/stations.md, station row: a saved station's second line starts with the label
     * of where it came from, which the row reads with the rest, only where the list asks for it, as
     * the search results do; radio-browser's stations show none.
     */
    @Test
    fun aSavedStationsRowSaysWhereItCameFrom() {
        val mine = SampleData.harbourJazz.copy(source = StationSource.Own)
        val copy = SampleData.meadowTalk.copy(source = StationSource.Icecast)
        compose.showComponents {
            Column {
                StationRow(mine, false, {}, {}, showSource = true)
                StationRow(copy, false, {}, {}, showSource = true)
                StationRow(SampleData.nowherePop, false, {}, {}, showSource = true)
                StationRow(mine.copy(name = "Harbour Jazz elsewhere"), false, {}, {})
                StationRow(copy.copy(name = "Meadow Talk elsewhere"), false, {}, {})
            }
        }

        compose
            .onNode(hasClickAction() and hasText("Harbour Jazz"))
            .assert(hasText("Your station") and hasText("Bristol", substring = true))
        compose.onNode(hasClickAction() and hasText("Meadow Talk")).assert(hasText("Icecast"))
        compose
            .onNode(hasClickAction() and hasText("Harbour Jazz elsewhere"))
            .assert(hasText("Bristol", substring = true) and hasText("Your station").not())
        compose
            .onNode(hasClickAction() and hasText("Meadow Talk elsewhere"))
            .assert(hasText("Icecast").not())
        compose.onAllNodes(hasText("Your station")).assertCountEquals(1)
        compose.onAllNodes(hasText("Icecast")).assertCountEquals(1)
    }

    /**
     * docs/design-system.md, which colour roles to use: on a highlighted row, the playing station
     * in its group and a ticked row, the format and bitrate labels take the row's own text colour,
     * for their text and their outline, as the rest of the row does; elsewhere their text is the
     * secondary text colour and their outline the outline variant.
     */
    @Test
    fun aHighlightedRowsLabelsTakeItsTextColour() {
        val playing = SampleData.harbourJazz.copy(bitrate = 128)
        val ticked = SampleData.harbourJazz.copy(id = id(1), name = "Ticked", bitrate = 64)
        val plain = SampleData.harbourJazz.copy(id = id(2), name = "Plain", bitrate = 320)
        compose.showComponents {
            GroupItem(GroupPlace.First) { StationRow(playing, false, {}, {}, playing = true) }
            GroupItem(GroupPlace.Middle) { StationRow(ticked, false, {}, {}, ticked = true) }
            GroupItem(GroupPlace.Last) { StationRow(plain, false, {}, {}) }
        }
        val scheme = themeColorScheme(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Light)
        val image = compose.onRoot().captureToImage().toPixelMap()
        /** The colours of the text of [label] and of its outline, half way down its start. */
        fun colours(label: String): Pair<Color, Color> {
            val node = compose.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
            // The text's bounds are inside the label's padding, 5 dp, 10 px at xhdpi; the outline,
            // 1 dp, is the label's first 2 px.
            val bounds = node.boundsInRoot
            val outline = image[bounds.left.toInt() - 9, bounds.center.y.toInt()]
            return textLayouts(node).single().layoutInput.style.color to outline
        }

        assertEquals(scheme.onPrimaryContainer to scheme.onPrimaryContainer, colours("128 kbps"))
        assertEquals(
            scheme.onSecondaryContainer to scheme.onSecondaryContainer,
            colours("64 kbps"),
        )
        assertEquals(scheme.onSurfaceVariant to scheme.outlineVariant, colours("320 kbps"))
    }

    /**
     * docs/design-system.md, which colour roles to use: while selecting, a playing row that is not
     * ticked keeps its highlight, and its empty tick takes the highlight's own colour, as the rest
     * of the row does; the secondary text colour, which the tick of a row on the group's colour
     * takes, falls short on it. A station's row, as in Favourites, and a list row, as Recordings'.
     */
    @Test
    fun aPlayingRowsEmptyTickTakesTheHighlightsColour() {
        compose.showComponents {
            GroupItem(GroupPlace.First, Modifier.testTag("station")) {
                StationRow(SampleData.harbourJazz, true, {}, {}, playing = true, ticked = false)
            }
            GroupItem(GroupPlace.Middle, Modifier.testTag("recording")) {
                ListRow("FIP", supporting = "Playing now", accent = true, ticked = false)
            }
            GroupItem(GroupPlace.Last, Modifier.testTag("plain")) {
                StationRow(SampleData.nowherePop, true, {}, {}, ticked = false)
            }
        }
        val scheme = themeColorScheme(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Light)
        /** The fill of the row tagged [row] and the colour of its tick, the darkest at its end. */
        fun colours(row: String): Pair<Color, Color> {
            val pixels = compose.onNodeWithTag(row).captureToImage().toPixelMap()
            val middle = pixels.height / 2
            // The tick is within the last 72 dp of the item, 144 px at xhdpi.
            val end = (pixels.width - 144 until pixels.width).map { pixels[it, middle] }
            return pixels[pixels.width / 2, 8] to end.minBy { it.luminance() }
        }

        val highlighted = scheme.primaryContainer to scheme.onPrimaryContainer
        assertEquals(highlighted, colours("station"))
        assertEquals(highlighted, colours("recording"))
        assertEquals(scheme.surfaceContainer to scheme.onSurfaceVariant, colours("plain"))
    }

    private fun id(n: Int) = "0a1b2c3d-0000-4000-8000-400000000%03d".format(Locale.ROOT, n)
}
