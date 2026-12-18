package com.celsoazevedo.radiohz.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.SidewaysBars
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.setContentUnder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Beside the rail, the rail keeps clear of the window's start inset, a navigation bar or a display
 * cut-out on a phone held sideways, and the pages and the mini player beside it do not keep clear
 * of it again (docs/design-system.md, adaptive layout): their content starts its own margin from
 * the rail's edge, not an inset further.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w915dp-h411dp-xhdpi")
class StartInsetBesideTheRailTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph()

    /** Turned with its top to the right: the navigation bar at the start, beside the rail. */
    @Test
    fun withTheNavigationBarAtTheStart() =
        check(SidewaysBars(navigationBarLeft = true), rtl = false)

    /** Turned with its top to the left: the camera's cut-out at the start, beside the rail. */
    @Test
    fun withTheCutOutAtTheStart() = check(SidewaysBars(navigationBarLeft = false), rtl = false)

    /** Right to left the rail is at the right, beside the navigation bar there. */
    @Test
    @Config(qualifiers = "+ldrtl")
    fun rightToLeftWithTheNavigationBarAtTheStart() =
        check(SidewaysBars(navigationBarLeft = false), rtl = true)

    private fun check(bars: SidewaysBars, rtl: Boolean) {
        graph.player.state.value = SampleData.playing
        compose.setContentUnder(bars) { RadioHzApp(graph) }
        compose.waitUntilAtLeastOneExists(hasText(SampleData.harbourJazz.name, substring = true))

        val inset = px(if (rtl) bars.right else bars.left)
        val rail = compose.onNodeWithTag(FrameTags.RAIL).fetchSemanticsNode().boundsInRoot
        val railEdge = if (rtl) rail.left else rail.right
        val gap = { content: Rect ->
            if (rtl) railEdge - content.right else content.left - railEdge
        }

        val problems =
            listOf(
                    "the page's content" to FrameTags.PAGES,
                    "the mini player" to FrameTags.MINI_PLAYER,
                )
                .mapNotNull { (name, tag) ->
                    val from = gap(content(within = tag, rtl))
                    if (from in 0f..<inset) null
                    else
                        "$name starts $from px from the rail's edge, the start inset of " +
                            "$inset px kept clear of a second time"
                }
        assertEquals(emptyList<String>(), problems)
    }

    /**
     * The bounds of what the user reads or touches within the part tagged [within] that lies
     * nearest the rail: the leftmost, or right to left the rightmost.
     */
    private fun content(within: String, rtl: Boolean): Rect {
        val readOrTouched =
            SemanticsMatcher("read or touched") {
                it.config.contains(SemanticsProperties.Text) ||
                    it.config.contains(SemanticsProperties.ContentDescription) ||
                    it.config.contains(SemanticsActions.OnClick)
            }
        val bounds =
            compose
                .onAllNodes(readOrTouched and hasAnyAncestor(hasTestTag(within)))
                .fetchSemanticsNodes()
                .map { it.boundsInRoot }
                .filter { it.width > 0f && it.height > 0f }
        assertTrue("Nothing to read or touch in $within", bounds.isNotEmpty())
        return if (rtl) bounds.maxBy { it.right } else bounds.minBy { it.left }
    }

    private fun px(dp: Dp) = with(compose.density) { dp.toPx() }
}
