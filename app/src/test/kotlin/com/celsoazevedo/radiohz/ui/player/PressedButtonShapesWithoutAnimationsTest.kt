package com.celsoazevedo.radiohz.ui.player

import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performMouseInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.AnimationsRemoved
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A button pressed with Android's Remove animations setting on (docs/design-system.md, controls):
 * it takes its pressed shape at once, with no morph to wait for. On a phone, Compose reads the
 * setting as a motion duration scale of 0, which the test gives the composition directly. The shape
 * is seen as in [PressedButtonShapesTest], through the layer drawn under a mouse.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class PressedButtonShapesWithoutAnimationsTest {
    @get:Rule
    val compose =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(effectContext = AnimationsRemoved),
        )

    private val graph = TestAppGraph().withSampleData()

    @Test
    fun aButtonTakesItsPressedShapeAtOnce() {
        graph.player.state.value = SampleData.playing
        compose.showNowPlaying(graph)
        val close = compose.onNodeWithContentDescription("Close player")
        close.performMouseInput { moveTo(center) }
        compose.waitForIdle()
        val resting = close.pixelsInside(compose.density)

        compose.mainClock.autoAdvance = false
        close.performMouseInput { press() }
        // A press inside what scrolls shows only after Android's tap time-out.
        compose.mainClock.advanceTimeBy(ViewConfiguration.getTapTimeout().toLong())
        // Compose starts an animation on the third frame after a change (testing/MotionCheck.kt).
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        val atOnce = close.pixelsInside(compose.density)
        compose.mainClock.advanceTimeBy(1_000)
        val settled = close.pixelsInside(compose.density)

        assertTrue("pressed it covers $atOnce pixels, at rest $resting", atOnce > resting)
        assertEquals(settled, atOnce)
    }
}
