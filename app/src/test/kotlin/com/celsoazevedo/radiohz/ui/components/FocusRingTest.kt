package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.focusedLabel
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.testing.useTouch
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The keyboard's focus (docs/design-system.md, the keyboard's focus): what has it shows Material's
 * ring, whole and in its own rounded shape, whatever the app or Material makes it from, and a touch
 * shows none.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w600dp-h900dp-xhdpi")
class FocusRingTest {
    @get:Rule val compose = createComposeRule()

    /** The two lines of the ring: the outer and the one inside it. */
    private var lines = Color.Unspecified to Color.Unspecified

    /** The inset of the page's groups from its sides. */
    private var groupMargin = 0.dp

    private var place by mutableStateOf(GroupPlace.Alone)
    private var chosen by mutableStateOf(false)

    @Test
    fun aHeadingShowsTheRingAsWideAsItsGroup() {
        showAll()
        // Not from edge to edge, as the heading that is tapped is.
        ringOnlyFromTheKeyboard(compose.onNodeWithText(HEADING), sides = groupMargin)
    }

    @Test
    fun aRowShowsTheRingInItsItemsShape() {
        showAll()
        ringOnlyFromTheKeyboard(compose.onNodeWithText(ROW))
    }

    @Test
    fun aRowThatIsOnlyHeldShowsTheRing() {
        showAll()
        ringOnlyFromTheKeyboard(compose.onNodeWithText(HELD))
    }

    @Test
    fun aTileShowsTheRingRoundItsLogo() {
        showAll()
        ringOnlyFromTheKeyboard(
            compose.onNodeWithContentDescription(tile.name),
            sides = (-4).dp,
            ends = (-4).dp,
        )
    }

    @Test
    fun aButtonShowsTheRing() {
        showAll()
        ringOnlyFromTheKeyboard(compose.onNodeWithText(BUTTON))
    }

    @Test
    fun aTabShowsTheRingClearOfItsUnderline() {
        showAll()
        ringOnlyFromTheKeyboard(compose.onNodeWithText(TAB), sides = 4.dp, ends = 4.dp)
    }

    /** A touch gives a field the focus too, for the phone's keyboard, but no ring. */
    @Test
    fun theSearchBarShowsTheRingFromTheKeyboardOnly() {
        showAll()
        val field = compose.onNode(hasSetTextAction())
        field.performClick()
        compose.waitForIdle()
        assertEquals(SEARCH, compose.focusedLabel())
        assertNoRing()

        compose.useKeyboard()
        assertRing(field)
    }

    /** A new row before it squares its top corners, and the ring follows them. */
    @Test
    fun aRowKeepsItsRingAsItsPlaceInTheGroupChanges() {
        showAll()
        // One that is tapped, and one that is only held, whose ring is drawn another way.
        listOf(ROW, HELD).forEach {
            place = GroupPlace.Alone
            val row = compose.onNodeWithText(it)
            focus(row)
            assertRing(row)

            place = GroupPlace.Last
            assertRing(row)
        }
    }

    /** The outline of the row chosen beside the list is at its edge: the ring is inside it. */
    @Test
    fun aRowThatIsOutlinedAsItIsPressedKeepsItsRingInsideTheOutline() {
        showAll()
        val row = compose.onNodeWithText(ROW)
        focus(row)

        chosen = true
        assertRing(row, sides = 3.dp, ends = 3.dp)
    }

    private fun showAll() {
        compose.showComponents {
            val scheme = MaterialTheme.colorScheme
            lines = scheme.secondary to scheme.onSecondary
            groupMargin = LocalWindowLayout.current.groupMargin
            Column(Modifier.width(600.dp)) {
                PageTabs(listOf(TAB, "Tracks"), selected = 0, onSelect = {})
                SearchBar(rememberTextFieldState(), SEARCH)
                SectionHeader(HEADING, onClick = {})
                GroupItem(place) { ListRow(ROW, onClick = {}, selected = chosen, outlined = true) }
                GroupItem(place) { ListRow(HELD, onLongClick = {}) }
                Button(onClick = {}) { Text(BUTTON) }
                Spacer(Modifier.height(16.dp))
                StationTile(tile, onClick = {}, Modifier.padding(16.dp).width(160.dp))
            }
        }
    }

    private fun focus(node: SemanticsNodeInteraction) {
        compose.useKeyboard()
        node.performSemanticsAction(SemanticsActions.RequestFocus)
    }

    /** No ring on [node] once tapped, the ring by the keyboard, and none once the user touches. */
    private fun ringOnlyFromTheKeyboard(
        node: SemanticsNodeInteraction,
        sides: Dp = 0.dp,
        ends: Dp = 0.dp,
    ) {
        node.performClick()
        compose.waitForIdle()
        assertNoRing()

        focus(node)
        assertRing(node, sides, ends)

        compose.useTouch()
        assertNoRing()
    }

    private fun assertNoRing() {
        val image = image()
        for (y in 0 until image.height) {
            for (x in 0 until image.width) assertNotEquals("$x, $y", lines.first, image[x, y])
        }
    }

    /**
     * Fails unless the ring is round [node], [sides] and [ends] from its edges: each of its lines
     * whole along the four sides, but for their last [CORNER], and nothing at the square corners.
     */
    private fun assertRing(
        node: SemanticsNodeInteraction,
        sides: Dp = 0.dp,
        ends: Dp = 0.dp,
    ) {
        compose.waitForIdle()
        val image = image()
        fun px(dp: Dp) = with(compose.density) { dp.toPx() }
        val bounds = node.fetchSemanticsNode().boundsInRoot
        val ring =
            Rect(
                bounds.left + px(sides),
                bounds.top + px(ends),
                bounds.right - px(sides),
                bounds.bottom - px(ends),
            )
        listOf(1.dp to lines.first, 3.dp to lines.second).forEach { (inside, colour) ->
            val line = ring.deflate(px(inside))
            val along = px(CORNER)
            for (x in (line.left + along).toInt()..(line.right - along).toInt()) {
                assertEquals("above, $x", colour, image[x, line.top.roundToInt()])
                assertEquals("below, $x", colour, image[x, line.bottom.roundToInt() - 1])
            }
            for (y in (line.top + along).toInt()..(line.bottom - along).toInt()) {
                assertEquals("left, $y", colour, image[line.left.roundToInt(), y])
                assertEquals("right, $y", colour, image[line.right.roundToInt() - 1, y])
            }
        }
        assertNotEquals(lines.first, image[ring.left.roundToInt(), ring.top.roundToInt()])
        assertNotEquals(lines.first, image[ring.right.toInt() - 1, ring.bottom.toInt() - 1])
    }

    private fun image(): PixelMap = compose.onRoot().captureToImage().toPixelMap()

    private companion object {
        /** More than any corner here is rounded by. */
        val CORNER = 28.dp
        const val HEADING = "Popular worldwide"
        const val ROW = "Night Ferry"
        const val HELD = "Low Tide"
        const val BUTTON = "Listen"
        const val TAB = "Listening"
        const val SEARCH = "Search stations"
        val tile = SampleData.stations.first()
    }
}
