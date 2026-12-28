package com.celsoazevedo.radiohz.ui.player

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.focusedLabel
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Now playing with a keyboard, in the whole frame (docs/features/player.md, accessibility): opened
 * from the mini player with Enter, focus starts at the close button and Tab walks its controls in
 * the order they show; the close button closes it, and focus goes to the page underneath.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class NowPlayingKeyboardTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph()

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    /** Opens the page from the mini player with the keyboard, the player in [state]. */
    private fun openWithTheKeyboard(state: PlayerState = SampleData.recording) {
        graph.player.state.value = state
        graph.player.progress.value = SampleData.recordingProgress
        compose.setContent { RadioHzApp(graph) }
        compose.useKeyboard()
        // The mini player's own button, the first that takes a click inside it.
        compose
            .onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(FrameTags.MINI_PLAYER)))
            .onFirst()
            .requestFocus()
        press(Key.Enter)
        compose.onNodeWithTag(NOW_PLAYING_TAG).fetchSemanticsNode()
    }

    @Test
    fun openedFromTheMiniPlayerFocusStartsAtTheCloseButtonAndTabWalksTheControls() {
        openWithTheKeyboard()

        val reached = mutableListOf(compose.focusedLabel())
        repeat(8) {
            press(Key.Tab)
            reached += compose.focusedLabel()
        }

        assertEquals(
            listOf(
                "Close player",
                "Cast",
                "More options for Now playing",
                "Add to favourites",
                "Low Tide, Blue Pier Quartet",
                "Stop recording",
                "Pause",
                "Sleep timer",
                // Then on to the bottom bar, kept under the page on a phone.
                "Stations",
            ),
            reached,
        )
    }

    /** With Cast off in Settings, Tab goes from the close button to the menu. */
    @Test
    fun withCastOffTabPassesFromTheCloseButtonToTheMenu() {
        graph.settings.settings.value = Settings(cast = false)
        openWithTheKeyboard()

        val reached = mutableListOf(compose.focusedLabel())
        repeat(2) {
            press(Key.Tab)
            reached += compose.focusedLabel()
        }

        assertEquals(
            listOf("Close player", "More options for Now playing", "Add to favourites"),
            reached,
        )
    }

    /**
     * [button], pressed with the keyboard, asks first (docs/features/player.md, accessibility): Tab
     * moves between the question's buttons, Cancel and [confirm], and Cancel leaves the focus on
     * [button], as it was, and the player as it was.
     */
    private fun assertTheQuestionByKeyboard(button: String, confirm: String) {
        repeat(5) { press(Key.Tab) }
        assertEquals(button, compose.focusedLabel())

        press(Key.Enter)
        val dialog = compose.onNode(isDialog())
        compose.useKeyboard(dialog)
        val reached =
            (1..2).map {
                dialog.performKeyInput { pressKey(Key.Tab) }
                compose.waitForIdle()
                focusedInTheDialog()
            }
        assertEquals(setOf(confirm, "Cancel"), reached.toSet())
        compose
            .onNode(hasText("Cancel") and hasAnyAncestor(isDialog()))
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(button, compose.focusedLabel())
        assertEquals(emptyList<FakeRadioPlayer.Command>(), graph.player.commands)
    }

    @Test
    fun recordsQuestionIsReachedByTabAndCancelLeavesTheFocusOnRecord() {
        openWithTheKeyboard(SampleData.playing)
        assertTheQuestionByKeyboard("Record", "Record")
    }

    @Test
    fun stopsQuestionIsReachedByTabAndCancelLeavesTheFocusOnStop() {
        openWithTheKeyboard()
        assertTheQuestionByKeyboard("Stop recording", "Stop")
    }

    /** The text of the element in the dialog that has the focus. */
    private fun focusedInTheDialog(): String =
        compose
            .onAllNodes(isFocused() and hasAnyAncestor(isDialog()))
            .fetchSemanticsNodes()
            .joinToString { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }
            }

    @Test
    fun theCloseButtonClosesThePage() {
        openWithTheKeyboard()
        assertEquals("Close player", compose.focusedLabel())

        press(Key.Enter)

        compose.onNodeWithTag(NOW_PLAYING_TAG).assertDoesNotExist()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).fetchSemanticsNode()
        // Focus goes back to the page underneath, at its first control.
        compose
            .onNode(isFocused() and hasAnyAncestor(hasTestTag(Destination.Stations.toString())))
            .assertExists()
    }
}
