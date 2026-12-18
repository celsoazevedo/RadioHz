package com.celsoazevedo.radiohz.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * History's tabs at 200% text on a phone, where each tab takes the width of its label and the row
 * scrolls if it must (docs/design-system.md, typography): every tab in view when they fit, and the
 * underline following the content between tabs of different widths.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi", fontScale = 2f)
class PageTabsTest {
    @get:Rule val compose = createComposeRule()

    private val titles = listOf("Listening", "Tracks", "Recordings")

    @Test
    fun everyTabIsInViewWithTheLastSelected() {
        compose.showComponents { PageTabs(titles, selected = 2, onSelect = {}) }
        // Each tab takes the width of its label, as no label keeps its words whole in a third.
        compose.onNode(hasScrollAction() and hasAnyDescendant(hasText("Recordings"))).assertExists()

        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        titles.forEach {
            val tab = compose.onNode(hasText(it) and hasClickAction()).getUnclippedBoundsInRoot()
            assertTrue("$it lies at $tab on a screen $screen", tab.left >= 0.dp)
            assertTrue("$it lies at $tab on a screen $screen", tab.right <= screen.right)
        }
    }

    /**
     * Under a tab, the underline is centred under its label; between two tabs, its centre and its
     * width lie as far from the one tab's to the other's as the content has moved, also once the
     * tab shown most, the selected one, has changed halfway.
     */
    @Test
    fun theUnderlineFollowsThePositionBetweenTabsOfDifferentWidths() {
        var position by mutableFloatStateOf(0f)
        compose.showComponents {
            PageTabs(
                titles,
                selected = position.roundToInt(),
                onSelect = {},
                position = { position },
            )
        }
        fun moveTo(at: Float) {
            position = at
            compose.waitForIdle()
        }

        val widths =
            titles.indices.map { tab ->
                moveTo(tab.toFloat())
                val (start, end) = underline()
                assertEquals(
                    "The underline's centre under ${titles[tab]}",
                    centre(tab),
                    (start + end) / 2,
                    1.5f,
                )
                end - start
            }
        listOf(0.25f, 0.75f, 1.25f, 1.75f).forEach { at ->
            moveTo(at)
            val from = at.toInt()
            val fraction = at - from
            val (start, end) = underline()
            assertEquals(
                "The underline's centre at $at",
                centre(from) + (centre(from + 1) - centre(from)) * fraction,
                (start + end) / 2,
                1.5f,
            )
            assertEquals(
                "The underline's width at $at",
                widths[from] + (widths[from + 1] - widths[from]) * fraction,
                end - start,
                2f,
            )
        }
    }

    /**
     * The centre of the label of the tab at [index], in pixels from the left. The text measured to
     * choose between the rows, never placed, has no size.
     */
    private fun centre(index: Int): Float =
        compose
            .onAllNodesWithText(titles[index], useUnmergedTree = true)
            .fetchSemanticsNodes()
            .single { it.size.width > 0 }
            .boundsInRoot
            .center
            .x

    /**
     * Where the underline is drawn, in pixels from its first to past its last: the run of pixels,
     * 1.5 dp above the tab row's lower edge, that differ from the background there.
     */
    private fun underline(): Pair<Float, Float> {
        val bottom =
            compose
                .onNode(hasText(titles[0]) and hasClickAction())
                .getUnclippedBoundsInRoot()
                .bottom
        val y = with(compose.density) { (bottom - 1.5.dp).roundToPx() }
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val background = image.getPixel(image.width - 1, y)
        val drawn = (0 until image.width).filter { image.getPixel(it, y) != background }
        assertTrue("No underline drawn", drawn.isNotEmpty())
        return drawn.first().toFloat() to (drawn.last() + 1).toFloat()
    }
}
