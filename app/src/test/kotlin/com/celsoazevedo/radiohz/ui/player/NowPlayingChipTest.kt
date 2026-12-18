package com.celsoazevedo.radiohz.ui.player

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The chip on Now playing's artwork, "LIVE" or "REC" (docs/features/player.md, layout): on every
 * layout, the page, a medium window, the pane, two columns and the tabletop, it lies over the
 * middle of the logo's lower edge, inside the artwork, its lower half under the logo, its label
 * whole, and covers no text.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
open class NowPlayingChipTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()

    private fun show(
        state: PlayerState = SampleData.playing,
        layout: WindowLayout = WindowLayout(),
        pane: Boolean = false,
    ) {
        graph.player.state.value = state
        compose.showNowPlaying(graph, layout = layout, pane = pane)
        assertTheChipIsOnTheLogosLowerEdge()
    }

    @Test fun onThePage() = show()

    /** At 200% text the artwork is at its smallest, 96 dp, narrower than the chip. */
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun onTheSmallestPhone() = show()

    @Test fun onThePageForASavedRecording() = show(SampleData.playingRecording)

    @Test
    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    fun inAMediumWindow() = show(layout = WindowLayout(width = WidthClass.Medium))

    @Test @Config(qualifiers = "w400dp-h800dp-xhdpi") fun inThePane() = show(pane = true)

    @Test
    @Config(qualifiers = "w640dp-h340dp-xhdpi")
    fun inTwoColumns() = show(layout = WindowLayout(short = true))

    @Test
    @Config(qualifiers = "w819dp-h412dp-xhdpi")
    fun inTwoColumnsOfAnExpandedWindow() =
        show(layout = WindowLayout(width = WidthClass.Expanded, short = true))

    @Test fun onTheTabletop() = show(layout = WindowLayout(tabletop = true))

    @Test
    @Config(qualifiers = "w840dp-h720dp-xhdpi")
    fun onAWideTabletop() =
        show(layout = WindowLayout(width = WidthClass.Expanded, tabletop = true))

    private fun bounds(tag: String): Rect =
        compose.onNode(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    /**
     * Asserts that the chip lies inside the artwork, centred across it, at its lower edge, so that
     * its lower half is in the room kept for it under the logo, and over no text of the page.
     */
    private fun assertTheChipIsOnTheLogosLowerEdge() {
        val artwork = bounds(ARTWORK_TAG)
        val chip = bounds(ARTWORK_CHIP_TAG)
        assertTrue("the chip $chip has no size", chip.width > 0f && chip.height > 0f)
        // Its label whole, never broken across lines, however large the text.
        compose.assertNoWordBroken()
        assertTrue("the chip $chip outside the artwork $artwork", artwork.intersect(chip) == chip)
        assertEquals("the chip across the artwork", artwork.center.x, chip.center.x, 1f)
        assertEquals("the chip at the artwork's lower edge", artwork.bottom, chip.bottom, 1f)
        val texts =
            compose
                .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), true)
                .fetchSemanticsNodes()
                .map { it.boundsInRoot }
                .filter { it.width > 0f && it.height > 0f && chip.intersect(it) != it }
        // The texts of the page, not the chip's own label.
        assertTrue("no text found", texts.isNotEmpty())
        texts.forEach { assertTrue("the chip $chip over a text at $it", !chip.overlaps(it)) }
    }
}

/** The same at 200% text, where the chip's label is twice as large. */
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi", fontScale = 2f)
class NowPlayingChipAtLargeTextTest : NowPlayingChipTest()
