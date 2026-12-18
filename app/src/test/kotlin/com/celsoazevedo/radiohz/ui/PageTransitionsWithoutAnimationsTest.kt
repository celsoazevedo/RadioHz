package com.celsoazevedo.radiohz.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Moving between pages with Android's Remove animations setting on (docs/quality.md): one page
 * replaces the other at once, with no crossfade. On a phone, Compose reads the setting as a motion
 * duration scale of 0, which the test gives the composition directly.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class PageTransitionsWithoutAnimationsTest {
    @get:Rule
    val compose =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(effectContext = AnimationsRemoved),
        )

    private val graph = TestAppGraph()

    private fun page(key: Any) = compose.onNodeWithTag(key.toString())

    /** Starts a move with the clock stopped, and lets a few frames, 50 ms, pass. */
    private fun move(action: () -> Unit) {
        compose.mainClock.autoAdvance = false
        action()
        repeat(3) {
            compose.waitForIdle()
            compose.mainClock.advanceTimeByFrame()
        }
        compose.waitForIdle()
    }

    private fun showSettingsOverFavourites() {
        compose.setContent { RadioHzApp(graph) }
        compose
            .onNode(hasText("Favourites") and hasAnyAncestor(hasTestTag(FrameTags.BOTTOM_BAR)))
            .performClick()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Settings").performClick()
        page(Destination.Settings).assertIsDisplayed()
    }

    @Test
    fun goingForwardThePageLeftIsGoneAtOnce() {
        showSettingsOverFavourites()

        move { compose.onNodeWithText("Appearance").performClick() }

        page(Destination.Appearance).assertIsDisplayed()
        page(Destination.Settings).assertDoesNotExist()
    }

    @Test
    fun goingBackThePageLeftIsGoneAtOnce() {
        showSettingsOverFavourites()

        move { compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() } }

        page(Destination.Favourites).assertIsDisplayed()
        page(Destination.Settings).assertDoesNotExist()
    }

    /** What Compose reads on a phone with Remove animations on. */
    private object AnimationsRemoved : MotionDurationScale {
        override val scaleFactor = 0f
    }
}
