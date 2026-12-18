package com.celsoazevedo.radiohz.ui.player

import androidx.activity.ComponentActivity
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Now playing with Android's Remove animations setting on (docs/features/player.md, opening and
 * closing): it opens and closes at once, with no slide, and a swipe down still closes it. On a
 * phone, Compose reads the setting as a motion duration scale of 0, which the test gives the
 * composition directly.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class NowPlayingSwipeWithoutAnimationsTest {
    @get:Rule
    val compose =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(effectContext = AnimationsRemoved),
        )

    private val graph = TestAppGraph()

    private fun show() {
        graph.player.state.value = SampleData.recording
        graph.player.progress.value = SampleData.recordingProgress
        compose.setContent { RadioHzApp(graph) }
        compose.waitForIdle()
    }

    private fun player() = compose.onNodeWithTag(NOW_PLAYING_TAG)

    /** Starts [action] with the clock stopped, and lets a few frames, 50 ms, pass. */
    private fun withinAFewFrames(action: () -> Unit) {
        compose.mainClock.autoAdvance = false
        action()
        repeat(3) {
            compose.waitForIdle()
            compose.mainClock.advanceTimeByFrame()
        }
        compose.waitForIdle()
    }

    private fun assertOpen() {
        player().assertIsDisplayed()
        assertEquals(0f, player().fetchSemanticsNode().positionInRoot.y)
        compose.onNodeWithTag(Destination.Stations.toString()).assertDoesNotExist()
    }

    private fun assertClosed() {
        assertEquals(0, compose.onAllNodesWithTag(NOW_PLAYING_TAG).fetchSemanticsNodes().size)
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
    }

    private fun open() {
        show()
        withinAFewFrames { compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick() }
    }

    @Test
    fun itOpensAtOnce() {
        open()
        assertOpen()
    }

    @Test
    fun theCloseButtonClosesItAtOnce() {
        open()
        withinAFewFrames { compose.onNodeWithContentDescription("Close player").performClick() }
        assertClosed()
    }

    @Test
    fun aSwipeDownStillClosesIt() {
        open()
        withinAFewFrames {
            player().performTouchInput {
                down(Offset(centerX, height / 3f))
                repeat(10) { moveBy(Offset(0f, 30f), delayMillis = 16) }
                up()
            }
        }
        assertClosed()
    }

    /** What Compose reads on a phone with Remove animations on. */
    private object AnimationsRemoved : MotionDurationScale {
        override val scaleFactor = 0f
    }
}
