package com.celsoazevedo.radiohz.ui.history

import androidx.activity.ComponentActivity
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * History's tabs with Android's Remove animations setting on (docs/quality.md): a tap on a tab
 * shows its content at once, with the pages standing on it, and a swipe still moves to the next
 * tab. On a phone, Compose reads the setting as a motion duration scale of 0, which the test gives
 * the composition directly.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class HistoryTabsWithoutAnimationsTest {
    private val compose =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(effectContext = AnimationsRemoved),
        )

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    private fun pages() = compose.onNode(hasTabPages())

    @Test
    fun aTapOnATabShowsItsContentAtOnce() {
        compose.showHistory(graph)
        compose.onNodeWithText("17:50 - now · 2 songs").assertIsDisplayed()

        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Tracks").performClick()
        repeat(2) {
            compose.waitForIdle()
            compose.mainClock.advanceTimeByFrame()
        }
        compose.waitForIdle()

        compose.onNodeWithText("Tracks").assertIsSelected()
        assertEquals(1f, compose.tabPagesAt())
        compose.onNodeWithText("Low Tide").assertIsDisplayed()
        compose.onNodeWithText("17:50 - now · 2 songs").assertDoesNotExist()
    }

    @Test
    fun aSwipeStillMovesToTheNextTab() {
        compose.showHistory(graph)

        pages().performTouchInput { swipeLeft() }

        compose.onNodeWithText("Tracks").assertIsSelected()
        assertEquals(1f, compose.tabPagesAt())
        compose.onNodeWithText("Low Tide").assertIsDisplayed()
    }

    /** What Compose reads on a phone with Remove animations on. */
    private object AnimationsRemoved : MotionDurationScale {
        override val scaleFactor = 0f
    }
}
