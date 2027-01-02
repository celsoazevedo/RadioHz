package com.celsoazevedo.radiohz.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.favourites.favourite
import com.celsoazevedo.radiohz.ui.favourites.showFavourites
import com.celsoazevedo.radiohz.ui.history.showHistory
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import com.celsoazevedo.radiohz.ui.recordings.showRecordings
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.themeColorScheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Everything on a highlighted row, its text and its icons, is in the highlight's own colour
 * (docs/design-system.md, which colour roles to use): none of it is in a colour of the page, which
 * falls short on a highlight at medium and high contrast. Each page's rows, in each state that
 * highlights them: playing, playing while others are selected, and selected.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class HighlightedRowsTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()
    private val scheme = themeColorScheme(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Light)
    private val pageColours =
        mapOf(
            "onSurface" to scheme.onSurface,
            "onSurfaceVariant" to scheme.onSurfaceVariant,
            "primary" to scheme.primary,
        )

    /** Fails unless [row] is filled with [highlight] and draws nothing in a colour of the page. */
    private fun assertHighlighted(row: SemanticsMatcher, highlight: Color) {
        val pixels = compose.onNode(row).captureToImage().toPixelMap()
        assertEquals(highlight, pixels[4, pixels.height / 2])
        val drawn = buildSet {
            for (y in 0 until pixels.height) for (x in 0 until pixels.width) add(pixels[x, y])
        }
        assertEquals(emptySet<String>(), pageColours.filterValues { it in drawn }.keys)
    }

    private fun hold(row: SemanticsMatcher) = compose.onNode(row).performTouchInput { longClick() }

    @Test
    fun aFavourite() {
        graph.player.state.value = SampleData.playing
        compose.showFavourites(graph)
        val playing = favourite(SampleData.harbourJazz)
        assertHighlighted(playing, scheme.primaryContainer)

        hold(favourite(SampleData.nowherePop))
        compose.onNode(hasText("Select")).performClick()
        assertHighlighted(playing, scheme.primaryContainer)
        compose.onNode(playing).performClick()
        assertHighlighted(playing, scheme.secondaryContainer)
    }

    @Test
    fun aSession() {
        compose.showHistory(graph)
        val inProgress = hasText("17:50 - now · 2 songs")
        assertHighlighted(inProgress, scheme.primaryContainer)

        val ended = hasText("13:30 - 14:30 · No song info")
        hold(ended)
        assertHighlighted(inProgress, scheme.primaryContainer)
        assertHighlighted(ended, scheme.secondaryContainer)
    }

    @Test
    fun aSong() {
        compose.showHistory(graph, tab = HistoryTab.Tracks)
        val song = hasText("Low Tide")
        hold(song)
        assertHighlighted(song, scheme.secondaryContainer)
    }

    @Test
    @Config(qualifiers = "en-rGB-w1184dp-h800dp-xxhdpi")
    fun aRecordingBesideThePane() {
        graph.player.state.value = SampleData.playingRecording
        compose.showRecordings(
            graph,
            layout = WindowLayout(width = WidthClass.Expanded, large = true),
        )
        val playing = hasText("Playing now")
        assertHighlighted(playing, scheme.primaryContainer)

        hold(hasText(SampleData.recordingLongName.station.name))
        assertHighlighted(playing, scheme.primaryContainer)
        compose.onNode(playing).performClick()
        assertHighlighted(playing, scheme.secondaryContainer)
    }
}
