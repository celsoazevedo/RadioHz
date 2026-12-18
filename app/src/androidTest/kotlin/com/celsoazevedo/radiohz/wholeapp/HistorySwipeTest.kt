package com.celsoazevedo.radiohz.wholeapp

import android.content.res.Resources
import android.provider.Settings
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.testing.assertHistoryTab
import com.celsoazevedo.radiohz.testing.assumeInlinePlayer
import com.celsoazevedo.radiohz.testing.givenPastSession
import com.celsoazevedo.radiohz.testing.historyPage
import com.celsoazevedo.radiohz.testing.inPlayer
import com.celsoazevedo.radiohz.testing.openHistory
import com.celsoazevedo.radiohz.testing.sessionLine
import com.celsoazevedo.radiohz.testing.showsStations
import com.celsoazevedo.radiohz.testing.stored
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.testing.tapWhenShown
import com.celsoazevedo.radiohz.testing.waitForNoNode
import com.celsoazevedo.radiohz.testing.waitForNode
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * History's tabs changed by a sideways swipe on their content, through Android's own touch handling
 * (docs/features/history.md, the History frame): a swipe moves to the neighbouring tab, a short
 * slow drag leaves the tab as it was, and a drag along the inline player's slider moves the slider,
 * not the tab, also while the slider is disabled. The swipes start and end well inside the screen,
 * away from its edges, where the system's back gesture starts and leaves the page.
 */
@RunWith(AndroidJUnit4::class)
class HistorySwipeTest {
    @get:Rule(order = 0) val app = WholeApp()

    @get:Rule(order = 1) val compose = app.composeRule()

    /** A swipe from right to left on Listening shows Tracks, and one back shows Listening. */
    @Test
    fun aSwipeMovesToTheNeighbouringTab() {
        val session = givenHistory()
        compose.openHistory(app, R.string.history_tab_listening)
        compose.waitForNode(session)

        compose.onNode(historyPage()).performTouchInput {
            swipeLeft(startX = width * 0.8f, endX = width * 0.2f)
        }
        compose.waitForIdle()

        compose.assertHistoryTab(app, R.string.history_tab_tracks)
        compose.waitForNode(SONG)
        compose.onNode(SONG).assertIsDisplayed()
        assertTrue("Listening's session hidden", notShown(session))

        compose.onNode(historyPage()).performTouchInput {
            swipeRight(startX = width * 0.2f, endX = width * 0.8f)
        }
        compose.waitForIdle()

        compose.assertHistoryTab(app, R.string.history_tab_listening)
        compose.waitForNode(session)
        compose.onNode(session).assertIsDisplayed()
        assertTrue("Tracks' song hidden", notShown(SONG))
    }

    /** A drag of a tenth of the width, slow enough not to fling, returns to the tab it left. */
    @Test
    fun aShortSlowDragLeavesTheTab() {
        val session = givenHistory()
        compose.openHistory(app, R.string.history_tab_listening)
        compose.waitForNode(session)

        compose.onNode(historyPage()).performTouchInput {
            swipe(
                start = Offset(width * 0.55f, centerY),
                end = Offset(width * 0.45f, centerY),
                durationMillis = 1_000,
            )
        }
        compose.waitForIdle()

        compose.assertHistoryTab(app, R.string.history_tab_listening)
        compose.onNode(session).assertIsDisplayed()
        assertTrue("Tracks' song hidden", notShown(SONG))
    }

    /**
     * With a saved recording loaded in the inline player, and paused so that its position holds, a
     * drag along the slider moves the position there and leaves Recordings chosen
     * (docs/features/recordings.md, actions).
     */
    @Test
    fun aDragAlongTheSliderSeeksAndLeavesTheTab() {
        val length = 8.seconds
        record(length)
        app.assumeInlinePlayer()
        compose.openHistory(app, R.string.history_tab_recordings)
        compose.tapWhenShown(hasText("Tone FM") and hasClickAction() and inList())
        val slider = hasContentDescription(app.string(R.string.recording_position)) and inList()
        compose.tapWhenShown(hasContentDescription(app.string(R.string.play)) and inList())
        app.waitFor("the recording playing") {
            app.player.state.value.item is PlayerItem.SavedRecording &&
                app.status() == PlayerStatus.Playing
        }
        compose.tapWhenShown(hasContentDescription(app.string(R.string.pause)) and inList())
        app.waitFor("paused") { app.status() == PlayerStatus.Paused }
        compose.waitForNode(slider and isEnabled())

        compose.onNode(slider).performTouchInput {
            swipeRight(startX = width * 0.2f, endX = width * 0.8f)
        }
        compose.waitForIdle()

        compose.assertHistoryTab(app, R.string.history_tab_recordings)
        app.waitFor("the position moved past half way") { app.progress().position >= length / 2 }
        compose.onNode(slider).assertIsDisplayed()
    }

    /**
     * With a saved recording open in the inline player but not loaded, its slider disabled at the
     * start, a drag along the slider towards Tracks leaves Recordings chosen and loads nothing.
     */
    @Test
    fun aDragAlongTheSliderOfARecordingNotLoadedLeavesTheTab() {
        record(4.seconds)
        app.assumeInlinePlayer()
        compose.openHistory(app, R.string.history_tab_recordings)
        compose.tapWhenShown(hasText("Tone FM") and hasClickAction() and inList())
        val slider = hasContentDescription(app.string(R.string.recording_position)) and inList()
        compose.waitForNode(slider and !isEnabled())

        compose.onNode(slider).performTouchInput {
            swipeRight(startX = width * 0.2f, endX = width * 0.8f)
        }
        compose.waitForIdle()

        compose.assertHistoryTab(app, R.string.history_tab_recordings)
        compose.onNode(slider).assertIsDisplayed()
        assertTrue(
            "Nothing loaded",
            app.player.state.value.item !is PlayerItem.SavedRecording,
        )
    }

    /**
     * The system's back gesture, a swipe in from the screen's left edge injected through Android's
     * input, as gesture navigation sees a finger, leaves History as Back does, back to Stations,
     * rather than moving to another tab. Skipped where the phone uses buttons for navigation.
     */
    @Test
    fun theBackGestureFromTheEdgeLeavesHistory() {
        val mode = Settings.Secure.getInt(app.application.contentResolver, "navigation_mode", 0)
        assumeTrue("Gesture navigation", mode == GESTURE_NAVIGATION)
        val session = givenHistory()
        compose.openHistory(app, R.string.history_tab_listening)
        compose.waitForNode(session)

        val screen = Resources.getSystem().displayMetrics
        val y = screen.heightPixels / 2
        app.shell("input swipe 1 $y ${screen.widthPixels / 2} $y 300")

        compose.showsStations(app)
        compose.waitForNoNode(historyPage())
    }

    /**
     * Stores a past session of "Second FM" with the song "Song Two", opens the app, and returns
     * Listening's row for the session, known by its second line, which Tracks does not show.
     */
    private fun givenHistory(): SemanticsMatcher {
        app.givenPastSession(app.givenStation(2, "Second FM"))
        val (start, end) = app.rows("SELECT started_at, ended_at FROM sessions").single()
        app.openApp()
        return hasText(app.sessionLine(stored(start), stored(end), true, 1))
    }

    /**
     * Arranges a saved recording of "Tone FM", [length] long, through the player, with the app open
     * and the station still playing.
     */
    private fun record(length: Duration) {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        app.play(station)
        app.waitFor("Record available") {
            app.player.state.value.recording == RecordingState.Available
        }
        app.onMain { app.player.startRecording() }
        app.waitFor("$length recorded") { app.progress().recorded >= length }
        app.onMain { app.player.stopRecording() }
        app.waitFor("the file to be kept") {
            app.rows("SELECT id FROM recordings WHERE in_progress = 0").isNotEmpty()
        }
    }

    /** Whether no node [matcher] finds shows on screen, in whole or in part. */
    private fun notShown(matcher: SemanticsMatcher): Boolean =
        compose.onAllNodes(matcher).fetchSemanticsNodes().isEmpty() ||
            !compose.onNode(matcher).isDisplayed()

    /** In a list, as the recordings are, rather than in the mini player or the pane. */
    private fun inList() = hasAnyAncestor(hasScrollAction()) and !inPlayer()

    private companion object {
        /**
         * Tracks' row for the past session's song, which names its station, as the session's songs
         * beside Listening on a wide window do not.
         */
        val SONG = hasText("Song Two") and hasText("Second FM", substring = true)

        /** `Settings.Secure.NAVIGATION_MODE`'s value for gesture navigation, hidden from apps. */
        const val GESTURE_NAVIGATION = 2
    }
}
