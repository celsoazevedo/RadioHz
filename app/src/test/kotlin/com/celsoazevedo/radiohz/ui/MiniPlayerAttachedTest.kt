package com.celsoazevedo.radiohz.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.PHONE_SYSTEM_BARS
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.SidewaysBars
import com.celsoazevedo.radiohz.testing.SystemBars
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.setContentUnder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The mini player attached to what lies below it (docs/features/frame-and-navigation.md): on a
 * phone it spans the window and sits on the bottom bar; beside the rail it spans the pages and
 * reaches the window's lower edge, its content above the navigation bar. With gesture and
 * three-button navigation, and right to left. Only its top corners are rounded.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class MiniPlayerAttachedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph()

    @Test fun onAPhoneWithGestureNavigation() = assertOnTheBottomBar(GESTURE_SYSTEM_BARS)

    @Test fun onAPhoneWithThreeButtonNavigation() = assertOnTheBottomBar(PHONE_SYSTEM_BARS)

    @Test
    @Config(qualifiers = "+ldrtl")
    fun onAPhoneRightToLeft() = assertOnTheBottomBar(PHONE_SYSTEM_BARS)

    @Test
    @Config(qualifiers = "w700dp-h1000dp")
    fun besideTheRailWithGestureNavigation() = assertAtTheBottomBesideTheRail(GESTURE_SYSTEM_BARS)

    @Test
    @Config(qualifiers = "w700dp-h1000dp")
    fun besideTheRailWithThreeButtonNavigation() = assertAtTheBottomBesideTheRail(PHONE_SYSTEM_BARS)

    @Test
    @Config(qualifiers = "+ldrtl-w700dp-h1000dp")
    fun besideTheRailRightToLeft() = assertAtTheBottomBesideTheRail(PHONE_SYSTEM_BARS, rtl = true)

    /**
     * A phone held sideways with the navigation bar at the end: the mini player's colour reaches
     * the window's edge under it, and its content keeps clear of it.
     */
    @Test
    @Config(qualifiers = "w915dp-h411dp")
    fun sidewaysItReachesTheEdgeUnderTheNavigationBar() {
        val bars = SidewaysBars(navigationBarLeft = false)
        graph.player.state.value = SampleData.playing
        compose.setContentUnder(bars) { RadioHzApp(graph) }
        compose.waitUntilAtLeastOneExists(hasText(SampleData.harbourJazz.name, substring = true))

        val window = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val rail = tagged(FrameTags.RAIL)
        val mini = tagged(FrameTags.MINI_PLAYER)
        val content = content()
        assertNear("its start on the rail's edge", rail.right, mini.left)
        assertNear("its end on the window's edge", window.right, mini.right)
        assertNear("its bottom on the window's edge", window.bottom, mini.bottom)
        assertTrue(
            "$content clear of the navigation bar",
            content.right <= window.right - px(bars.navigationBar) + TOLERANCE,
        )
        assertTopCornersRounded()
    }

    private fun assertOnTheBottomBar(bars: SystemBars) {
        graph.player.state.value = SampleData.playing
        compose.setContentUnder(bars) { RadioHzApp(graph) }

        val window = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val mini = tagged(FrameTags.MINI_PLAYER)
        val bar = tagged(FrameTags.BOTTOM_BAR)
        assertNear("its left on the window's edge", window.left, mini.left)
        assertNear("its right on the window's edge", window.right, mini.right)
        assertNear("its bottom on the bar's top", bar.top, mini.bottom)
        assertEquals("Its content is the whole of it", mini, content())
        assertTopCornersRounded()
    }

    private fun assertAtTheBottomBesideTheRail(bars: SystemBars, rtl: Boolean = false) {
        graph.player.state.value = SampleData.playing
        compose.setContentUnder(bars) { RadioHzApp(graph) }

        val window = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val rail = tagged(FrameTags.RAIL)
        val mini = tagged(FrameTags.MINI_PLAYER)
        val pages = tagged(FrameTags.PAGES)
        if (rtl) {
            assertNear("its left on the window's edge", window.left, mini.left)
            assertNear("its right on the rail's edge", rail.left, mini.right)
        } else {
            assertNear("its left on the rail's edge", rail.right, mini.left)
            assertNear("its right on the window's edge", window.right, mini.right)
        }
        assertNear("its bottom on the window's edge", window.bottom, mini.bottom)
        assertNear("its top where the pages end", pages.bottom, mini.top)
        val content = content()
        assertNear(
            "its content just above the navigation bar",
            window.bottom - px(bars.navigationBar),
            content.bottom,
        )
        assertTopCornersRounded()
    }

    /**
     * The mini player's top corners show what is behind it, and its bottom corners are its own
     * colour, as at the middle of its start edge.
     */
    private fun assertTopCornersRounded() {
        val image = compose.onNodeWithTag(FrameTags.MINI_PLAYER).captureToImage().toPixelMap()
        val right = image.width - 1
        val bottom = image.height - 1
        val colour = image[0, image.height / 2]
        assertNotEquals("Its top start corner", colour, image[0, 0])
        assertNotEquals("Its top end corner", colour, image[right, 0])
        assertEquals("Its bottom start corner", colour, image[0, bottom])
        assertEquals("Its bottom end corner", colour, image[right, bottom])
    }

    private fun tagged(tag: String): Rect =
        compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    /** What the user touches in the mini player, which opens the player. */
    private fun content(): Rect =
        compose
            .onNode(
                hasClickAction() and
                    hasText(SampleData.harbourJazz.name) and
                    hasAnyAncestor(hasTestTag(FrameTags.MINI_PLAYER)),
            )
            .fetchSemanticsNode()
            .boundsInRoot

    private fun assertNear(what: String, expected: Float, actual: Float) =
        assertEquals(what, expected, actual, TOLERANCE)

    private fun px(dp: Dp) = with(compose.density) { dp.toPx() }

    private companion object {
        /** A phone's system bars with gesture navigation: a thin navigation bar. */
        val GESTURE_SYSTEM_BARS = SystemBars(statusBar = 24.dp, navigationBar = 24.dp)

        /** A pixel, as bounds are rounded to whole pixels. */
        const val TOLERANCE = 1f
    }
}
