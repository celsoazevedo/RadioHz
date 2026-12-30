package com.celsoazevedo.radiohz.ui.player

import android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.focusedLabel
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.components.showComponents
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A saved recording's position on Now playing (docs/features/player.md, a saved recording): the
 * slider with the time played and the length, and Back 10 seconds and Forward 10 seconds beside
 * Play or Pause, on the page and in the pane; seeking by the slider, the buttons, the keyboard and
 * a screen reader; not mirrored right to left; the slider above the buttons, and under them on a
 * tabletop; accessible at 200% text on every layout. The recording is 32:10 long.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class NowPlayingRecordingPositionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    private fun show(
        state: PlayerState = SampleData.playingRecording,
        position: Duration = PLAYED,
        layout: WindowLayout = WindowLayout(),
        pane: Boolean = false,
    ) {
        graph.player.state.value = state
        graph.player.progress.value = PlayerProgress(position = position)
        compose.showNowPlaying(graph, layout = layout, pane = pane)
    }

    private fun label(label: String) = compose.onNodeWithContentDescription(label)

    private fun slider() = label("Position")

    private fun bounds(label: String): Rect = label(label).fetchSemanticsNode().boundsInRoot

    private fun hasState(state: String) =
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state)

    private fun seeks() =
        graph.player.commands.filterIsInstance<Command.SeekTo>().map { it.position }

    @Test
    fun thePositionReadsAsTimeAndFollowsThePlayer() {
        show()
        slider().assertIsDisplayed().assert(hasState("16:42 of 32:10"))

        graph.player.progress.value = PlayerProgress(position = 20.minutes)

        slider().assert(hasState("20:00 of 32:10"))
    }

    @Test
    fun theSliderMovesToTheTimeChosen() {
        show()

        slider().performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(600f)) }

        assertEquals(listOf(10.minutes), seeks())
    }

    @Test
    fun theTenSecondButtonsMoveBackAndForward() {
        show()

        label("Back 10 seconds").performClick()
        label("Forward 10 seconds").performClick()

        assertEquals(listOf(16.minutes + 32.seconds, 16.minutes + 52.seconds), seeks())
    }

    /**
     * The player can run past the stored length, as when the file holds more than the row says; the
     * slider then shows the stored end, and Back 10 seconds goes back from there.
     */
    @Test
    fun pastTheStoredEndTheButtonsMoveFromTheEndShown() {
        show(position = 32.minutes + 30.seconds)
        slider().assert(hasState("32:10 of 32:10"))

        label("Back 10 seconds").performClick()

        assertEquals(
            "Back 10 seconds went back from the player's position past the stored end, " +
                "not from the end the slider shows",
            listOf(32.minutes),
            seeks(),
        )
    }

    /**
     * Composed at once, as after a rotation, a theme change or the pane gained, the slider and its
     * times start where the recording is, on the first frame, not at the start.
     */
    @Test
    fun composedAtOnceTheSliderStartsWhereTheRecordingIs() {
        graph.player.state.value = SampleData.playingRecording
        graph.player.progress.value = PlayerProgress(position = PLAYED)
        var round by mutableIntStateOf(0)
        compose.showComponents(player = graph.player) {
            val model = viewModel {
                NowPlayingViewModel(graph.player, graph.favourites, graph.settings)
            }
            key(round) { NowPlayingScreen(model, RecordingNavigator()) }
        }
        slider().assert(hasState("16:42 of 32:10"))
        val before = slider().fetchSemanticsNode().id

        // Frame by frame with the clock stopped, up to the first on which the slider is new.
        compose.mainClock.autoAdvance = false
        round++
        var node = slider().fetchSemanticsNode()
        repeat(FRAMES) {
            if (node.id != before) return@repeat
            compose.mainClock.advanceTimeByFrame()
            node = slider().fetchSemanticsNode()
        }
        val first = node.config[SemanticsProperties.StateDescription]
        compose.mainClock.autoAdvance = true
        assertNotEquals("The player was not composed again", before, node.id)
        assertEquals(
            "The slider's first frame did not read where the recording is",
            "16:42 of 32:10",
            first,
        )
    }

    /** A seek while paused only seeks: the player stays paused. */
    @Test
    fun aSeekWhilePausedLeavesItPaused() {
        show(SampleData.playingRecording.copy(status = PlayerStatus.Paused))

        label("Forward 10 seconds").performClick()
        slider().performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(60f)) }

        assertEquals(
            listOf(Command.SeekTo(16.minutes + 52.seconds), Command.SeekTo(1.minutes)),
            graph.player.commands,
        )
        label("Play").assertIsDisplayed()
    }

    /** Ended: the player pauses at the end, and Play plays it again. */
    @Test
    fun anEndedRecordingShowsItsEndAndOffersPlay() {
        show(
            SampleData.playingRecording.copy(status = PlayerStatus.Paused),
            position = 32.minutes + 10.seconds,
        )

        slider().assert(hasState("32:10 of 32:10"))
        label("Play").performClick()

        assertEquals(listOf(Command.Play), graph.player.commands)
    }

    /**
     * After an error the slider and the 10-second buttons still move the recording: they choose
     * where Play tries again from.
     */
    @Test
    fun afterAnErrorTheSliderAndTheButtonsStillSeek() {
        show(SampleData.playingRecording.copy(status = PlayerStatus.Error))
        compose.onNodeWithText("Could not play this recording").assertIsDisplayed()

        slider().assertIsEnabled()
        label("Forward 10 seconds").assertIsEnabled().performClick()
        slider().performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(600f)) }

        assertEquals(listOf(16.minutes + 52.seconds, 10.minutes), seeks())
        label("Play").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp-xhdpi")
    fun inThePaneTheSliderAndTheButtonsSeek() {
        show(pane = true)
        slider().assert(hasState("16:42 of 32:10"))

        label("Back 10 seconds").performClick()
        slider().performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(600f)) }

        assertEquals(listOf(16.minutes + 32.seconds, 10.minutes), seeks())
    }

    // Keyboard and screen readers

    @Test
    fun theArrowKeysMoveTheSliderByAHundredthOfTheLength() {
        show()

        compose.useKeyboard()
        slider().requestFocus().performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()

        // 32:10 is 1,930 seconds: a hundredth is 19.3 seconds, on from 16:42 (1,002 seconds).
        assertEquals(listOf(1021L), seeks().map { it.inWholeSeconds })
    }

    @Test
    fun aScreenReadersAdjustMovesTheSliderByATwentiethOfTheLength() {
        show()

        // As TalkBack's volume keys or swipe up do: 1,930 seconds over 20 is 96.5, from 1,002.
        val node = slider().fetchSemanticsNode()
        val view = (node.root as ViewRootForTest).view
        assertTrue(
            view.accessibilityNodeProvider!!.performAction(node.id, ACTION_SCROLL_FORWARD, null),
        )
        compose.waitForIdle()

        assertEquals(listOf(1098L), seeks().map { it.inWholeSeconds })
    }

    @Test
    fun screenReadersReadThePositionThenTheControlsInTheirVisualOrder() {
        show()

        val stops = compose.screenReaderStops()

        val order =
            listOf(
                "Close player",
                "More options for Now playing",
                "راديو المدينة",
                "Position",
                "Back 10 seconds",
                "Pause",
                "Forward 10 seconds",
            )
        val positions = order.map { wanted -> stops.indexOfFirst { it.startsWith(wanted) } }
        assertTrue("$order in $stops", positions.none { it < 0 })
        assertEquals(positions.sorted(), positions)
        // The times under the slider are read by it, not again.
        assertTrue(
            stops.toString(),
            stops.none { it.startsWith("16:42") || it.startsWith("32:10") },
        )
        assertTrue(
            stops.toString(),
            stops.any { it.startsWith("Position") && "16:42 of 32:10" in it },
        )
    }

    /** Opened from the mini player with the keyboard, Tab walks the slider and each button. */
    @Test
    fun tabWalksTheSliderAndTheButtonsInTheOrderShown() {
        graph.player.state.value = SampleData.playingRecording
        graph.player.progress.value = PlayerProgress(position = PLAYED)
        compose.setContent { RadioHzApp(graph) }
        compose.useKeyboard()
        compose
            .onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(FrameTags.MINI_PLAYER)))
            .onFirst()
            .requestFocus()
        compose.onRoot().performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        compose.onNodeWithTag(NOW_PLAYING_TAG).fetchSemanticsNode()

        val reached = mutableListOf(compose.focusedLabel())
        repeat(7) {
            compose.onRoot().performKeyInput { pressKey(Key.Tab) }
            compose.waitForIdle()
            reached += compose.focusedLabel()
        }

        assertEquals(
            listOf(
                "Close player",
                "Cast",
                "More options for Now playing",
                "Position",
                "Back 10 seconds",
                "Pause",
                "Forward 10 seconds",
                "Stations",
            ),
            reached,
        )
    }

    // Where the parts are

    @Test
    fun theSliderIsAboveTheButtonsWithPlayOrPauseInTheMiddle() {
        show()

        val slider = bounds("Position")
        val back = bounds("Back 10 seconds")
        val play = bounds("Pause")
        val forward = bounds("Forward 10 seconds")
        assertTrue("$slider, $play", slider.bottom <= play.top)
        assertTrue("$back, $play, $forward", back.right <= play.left && play.right <= forward.left)
        assertEquals(slider.center.x, play.center.x, 1f)
    }

    /** On a tabletop the slider is under the buttons, so Play or Pause keeps its half's middle. */
    @Test
    fun onATabletopTheSliderIsUnderTheButtons() {
        show(layout = WindowLayout(tabletop = true))

        val slider = bounds("Position")
        val play = bounds("Pause")
        assertTrue("$slider, $play", play.bottom <= slider.top)
    }

    /**
     * Media controls follow the direction of the recording played, not of the language: back on the
     * left, forward on the right, the slider filling from the left. The page around them mirrors.
     */
    @Test
    @Config(qualifiers = "+ldrtl")
    fun theSliderAndTheButtonsAreNotMirroredRightToLeft() {
        show()

        val back = bounds("Back 10 seconds")
        val play = bounds("Pause")
        val forward = bounds("Forward 10 seconds")
        assertTrue("$back, $play, $forward", back.right <= play.left && play.right <= forward.left)
        // The page itself mirrors: the close button is on the right.
        assertTrue(bounds("Close player").left > bounds("More options for Now playing").right)
        compose.useKeyboard()
        slider().requestFocus().performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()

        assertEquals(listOf(1021L), seeks().map { it.inWholeSeconds })
    }

    // At 200% text, and in small and short windows

    @Test
    @Config(fontScale = 2f)
    fun onAPhoneItIsAccessibleAtLargeText() {
        show()
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w360dp-h512dp-xhdpi", fontScale = 2f)
    fun onASmallPhoneItIsAccessibleAtLargeText() {
        show()
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp-xhdpi", fontScale = 2f)
    fun inThePaneItIsAccessibleAtLargeText() {
        show(pane = true)
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w700dp-h1000dp-xhdpi", fontScale = 2f)
    fun inTheCentredColumnItIsAccessibleAtLargeText() {
        show(layout = WindowLayout(width = WidthClass.Medium))
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w640dp-h340dp-xhdpi", fontScale = 2f)
    fun inAShortWindowItIsAccessibleAtLargeText() {
        show(layout = WindowLayout(width = WidthClass.Medium, short = true))
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w568dp-h320dp-xhdpi", fontScale = 2f)
    fun inASmallShortWindowItIsAccessibleAtLargeText() {
        show(layout = WindowLayout(short = true))
        compose.assertAccessible()
    }

    @Test
    @Config(fontScale = 2f)
    fun onATabletopItIsAccessibleAtLargeText() {
        show(layout = WindowLayout(tabletop = true))
        compose.assertAccessible()
    }

    private companion object {
        /** 16:42 into the recording. */
        val PLAYED = 16.minutes + 42.seconds

        /** Frames enough for the player to be composed again, and some to spare. */
        const val FRAMES = 10
    }
}
