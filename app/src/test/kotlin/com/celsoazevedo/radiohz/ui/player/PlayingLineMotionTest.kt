package com.celsoazevedo.radiohz.ui.player

import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The playing line's motion (docs/features/player.md, states): it moves on the Now playing page
 * while playing, and is still when paused and in the pane, which is always on screen, so that the
 * pane does not redraw the window on every frame.
 *
 * Compose's test rule cancels infinite animations, the line's wave among them, while its clock
 * advances by itself, so each test stops the clock before the line first shows, then compares the
 * player drawn before and after time passes. The station has no logo, so nothing else in the player
 * changes meanwhile: the radio icon shows at once.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class PlayingLineMotionTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph()

    private val playing =
        SampleData.playing.copy(
            item = PlayerItem.LiveStation(SampleData.harbourJazz.copy(favicon = "")),
        )

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun inThePaneTheLineIsStillWhilePlaying() {
        compose.setContent { RadioHzApp(graph) }
        compose.waitForIdle()

        startWithTheClockStopped(playing)
        val pane = compose.onNodeWithTag(FrameTags.PANE)
        compose
            .onNode(hasText("Low Tide") and hasAnyAncestor(hasTestTag(FrameTags.PANE)))
            .assertIsDisplayed()

        assertNull("the pane changed as time passed", changeOver(pane))
    }

    @Test
    fun onTheNowPlayingPageTheLineMovesWhilePlaying() {
        compose.showNowPlaying(graph)

        startWithTheClockStopped(playing)

        val change = changeOver(page())
        assertNotNull("the page did not change as time passed", change)
        // Only the line moved: the rows that changed fit in its height, 10 dp at xhdpi.
        assertTrue("$change is more than the line", change!!.count() <= 20)
    }

    @Test
    fun onTheNowPlayingPageTheLineIsStillWhenPaused() {
        compose.showNowPlaying(graph)

        startWithTheClockStopped(playing.copy(status = PlayerStatus.Paused))

        assertNull("the page changed as time passed", changeOver(page()))
    }

    private fun page() = compose.onNodeWithTag(NOW_PLAYING_TAG)

    /** Stops the clock, then loads [state], so that the line shows first with the clock stopped. */
    private fun startWithTheClockStopped(state: PlayerState) {
        compose.mainClock.autoAdvance = false
        graph.player.state.value = state
        advance(1000)
    }

    /**
     * Captures [node], lets 250 ms pass, a twelfth of the wave's period, and captures it again: the
     * rows of pixels from the first that changed to the last, or null when none did.
     */
    private fun changeOver(node: SemanticsNodeInteraction): IntRange? {
        val before = node.captureToImage().toPixelMap()
        advance(250)
        val after = node.captureToImage().toPixelMap()
        val rows = (0 until before.height).filter { y -> rowChanged(before, after, y) }
        return if (rows.isEmpty()) null else rows.first()..rows.last()
    }

    private fun rowChanged(before: PixelMap, after: PixelMap, y: Int): Boolean =
        (0 until before.width).any { x -> before[x, y] != after[x, y] }

    /**
     * Advances the stopped clock by [millis] a frame at a time, letting the player read its state.
     */
    private fun advance(millis: Long) {
        compose.waitForIdle()
        val end = compose.mainClock.currentTime + millis
        while (compose.mainClock.currentTime < end) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
    }
}
