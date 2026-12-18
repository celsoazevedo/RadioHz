package com.celsoazevedo.radiohz.ui.player

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.testing.PHONE_SYSTEM_BARS
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.setContentUnder
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The room Now playing keeps for the frame's snackbars (docs/features/frame-and-navigation.md,
 * accessibility): above the player's controls while they show, and none once they have gone.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class NowPlayingSnackbarRoomTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph()

    /**
     * Once what was loaded goes while Now playing is open, as after the media session's Stop, the
     * page shows "Nothing is playing" and has no controls: a message sits at the bottom of the
     * page, as on any page, not above an empty area where the controls were.
     */
    @Test fun withNothingPlayingAMessageSitsAtTheBottom() = messageWithNothingPlaying()

    /** The same in two columns, on a phone held sideways. */
    @Test
    @Config(qualifiers = "w915dp-h411dp-xhdpi")
    fun inTwoColumnsWithNothingPlayingAMessageSitsAtTheBottom() = messageWithNothingPlaying()

    private fun messageWithNothingPlaying() {
        graph.player.state.value = SampleData.recording
        graph.player.progress.value = SampleData.recordingProgress
        compose.setContentUnder(PHONE_SYSTEM_BARS) { RadioHzApp(graph) }
        // On the mini player's text: its node reaches over the navigation bar's inset.
        compose
            .onNode(
                hasClickAction() and
                    hasText(SampleData.harbourJazz.name, substring = true) and
                    hasAnyAncestor(hasTestTag(FrameTags.MINI_PLAYER)),
            )
            .performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag(FrameTags.MINI_PLAYER).assertCountEquals(0)

        graph.player.state.value = PlayerState()
        compose.waitForIdle()
        compose.onNodeWithText("Nothing is playing").assertIsDisplayed()
        graph.player.send(PlayerMessage.LowSpace)

        val text = compose.onNodeWithText("low on space", substring = true).bounds()
        // The page's bottom, above the bottom bar on a phone, and clear of the navigation bar.
        val window = compose.onRoot().bounds()
        val navigationBar = with(compose.density) { PHONE_SYSTEM_BARS.navigationBar.toPx() }
        val bottom =
            minOf(
                compose.onNodeWithTag(NOW_PLAYING_TAG).bounds().bottom,
                window.bottom - navigationBar,
            )
        val gap = bottom - text.bottom
        // No more than the snackbar's own margin and padding below its text.
        val margin = with(compose.density) { 40.dp.toPx() }
        assertTrue(
            "The message ends $gap px above the page's bottom, over room kept for controls gone",
            gap in 0f..margin,
        )
    }

    private fun SemanticsNodeInteraction.bounds() = fetchSemanticsNode().boundsInRoot
}
