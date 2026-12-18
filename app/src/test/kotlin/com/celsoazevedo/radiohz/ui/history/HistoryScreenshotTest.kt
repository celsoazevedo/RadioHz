package com.celsoazevedo.radiohz.ui.history

import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import com.celsoazevedo.radiohz.ui.recordings.RecordingsTab
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * History's key screens (docs/testing.md, screenshots): each state on a phone in light, Listening
 * in dark, at 200% and right to left, Tracks in pure black, and Listening beside a session's songs
 * at the width of the content area of an expanded window (1280 dp less the rail and the Now playing
 * pane). The data is [SampleData], with Harbour Jazz's session in progress; the clock is at
 * [SampleData.NOW] in UTC and times are 24-hour.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class HistoryScreenshotTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    private fun capture(name: String) {
        compose.onRoot().captureRoboImage("history/$name.png")
        compose.assertNoTextCutOff()
    }

    @Test
    fun listening() {
        compose.showHistory(graph)
        capture("listening")
    }

    @Test
    fun listeningLoading() {
        graph.history.reads.value = Reads.Hang
        compose.showHistory(graph)
        capture("listening_loading")
    }

    @Test
    fun listeningEmpty() {
        compose.showHistory(TestAppGraph())
        capture("listening_empty")
    }

    @Test
    fun listeningError() {
        graph.history.reads.value = Reads.Fail
        compose.showHistory(graph)
        capture("listening_error")
    }

    @Test
    fun session() {
        compose.showSession(graph, SampleData.sessionWithSongs.id)
        capture("session")
    }

    @Test
    fun tracks() {
        compose.showHistory(graph, tab = HistoryTab.Tracks)
        capture("tracks")
    }

    @Test
    fun tracksFiltered() {
        compose.showHistory(graph, tab = HistoryTab.Tracks, stationId = SampleData.harbourJazz.id)
        compose.onNodeWithText("Low Tide").assertExists()
        capture("tracks_filtered")
    }

    @Test
    fun tracksFilteredEmpty() {
        compose.showHistory(graph, tab = HistoryTab.Tracks, stationId = SampleData.quietHours.id)
        capture("tracks_filtered_empty")
    }

    @Test
    fun listeningDark() {
        compose.showHistory(graph, style = SchemeStyle.Dark)
        capture("listening_dark")
    }

    @Test
    fun tracksPureBlack() {
        compose.showHistory(graph, tab = HistoryTab.Tracks, style = SchemeStyle.Black)
        capture("tracks_black")
    }

    @Test
    @Config(fontScale = 2f)
    fun listeningLargeText() {
        compose.showHistory(graph)
        capture("listening_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun listeningRightToLeft() {
        compose.showHistory(graph)
        capture("listening_rtl")
    }

    @Test
    @Config(qualifiers = "+w776dp-h800dp")
    fun listeningExpanded() {
        compose.showHistory(graph, width = WidthClass.Expanded)
        capture("listening_expanded")
    }

    /**
     * Selects the session on Quiet Hours by press and hold, and the one on Meadow Talk by a tap.
     */
    private fun selectTwoSessions() {
        compose.onNode(hasText(SampleData.quietHours.name) and hasClickAction()).performTouchInput {
            longClick()
        }
        compose.onNode(hasText(SampleData.meadowTalk.name) and hasClickAction()).performClick()
        compose.onNodeWithText("2 selected").assertExists()
        compose.waitForIdle()
    }

    @Test
    fun listeningSelecting() {
        compose.showHistory(graph)
        selectTwoSessions()
        capture("listening_selecting")
    }

    @Test
    fun listeningSelectingDark() {
        compose.showHistory(graph, style = SchemeStyle.Dark)
        selectTwoSessions()
        capture("listening_selecting_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun listeningSelectingLargeText() {
        compose.showHistory(graph)
        selectTwoSessions()
        capture("listening_selecting_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun listeningSelectingRightToLeft() {
        compose.showHistory(graph)
        selectTwoSessions()
        capture("listening_selecting_rtl")
    }

    @Test
    fun tracksSelecting() {
        compose.showHistory(graph, tab = HistoryTab.Tracks)
        compose.onNodeWithText("Low Tide").performTouchInput { longClick() }
        compose.onNodeWithText("Night Ferry").performTouchInput { click() }
        compose.onNodeWithText("2 selected").assertExists()
        compose.waitForIdle()
        capture("tracks_selecting")
    }

    @Test
    fun recordingsSelecting() {
        graph.player.progress.value = SampleData.recordingProgress
        compose.showHistory(
            graph,
            tab = HistoryTab.Recordings,
            recordings = { RecordingsTab(graph, RecordingNavigator()) },
        )
        compose.onNodeWithText("Today, 16:30 · 32:10 · 23MB").performTouchInput { longClick() }
        compose.onNodeWithText("1 selected").assertExists()
        compose.waitForIdle()
        capture("recordings_selecting")
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureScreen(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("history/$name.png")
        compose.assertNoTextCutOff()
    }

    @Test
    fun deleteHistoryWindow() {
        compose.showHistory(graph)
        compose.onNodeWithContentDescription("Delete history").performClick()
        captureScreen("delete_history")
    }

    @Test
    @Config(fontScale = 2f)
    fun deleteHistoryWindowLargeText() {
        compose.showHistory(graph)
        compose.onNodeWithContentDescription("Delete history").performClick()
        captureScreen("delete_history_200")
    }

    @Test
    fun deleteHistoryWindowDark() {
        compose.showHistory(graph, style = SchemeStyle.Dark)
        compose.onNodeWithContentDescription("Delete history").performClick()
        captureScreen("delete_history_dark")
    }

    @Test
    fun deleteHistoryQuestion() {
        compose.showHistory(graph)
        compose.onNodeWithContentDescription("Delete history").performClick()
        compose.onNode(hasText("Recordings") and hasAnyAncestor(isDialog())).performClick()
        compose
            .onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()
        compose.onNodeWithText("Delete forever?").assertExists()
        captureScreen("delete_history_question")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun deleteSelectedQuestionRightToLeft() {
        compose.showHistory(graph)
        selectTwoSessions()
        compose.onNodeWithContentDescription("Delete").performClick()
        compose.onNodeWithText("Delete 2 items from listening history?").assertExists()
        captureScreen("delete_selected_question_rtl")
    }

    /**
     * Selects Low Tide and Night Ferry in Tracks and deletes them, answering the question with
     * Delete, which leaves "2 songs deleted" in the snackbar.
     */
    private fun deleteTwoSongs() {
        compose.onNodeWithText("Low Tide").performTouchInput { longClick() }
        compose.onNodeWithText("Night Ferry").performTouchInput { click() }
        compose.onNodeWithContentDescription("Delete").performClick()
        compose
            .onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()
        compose.onNodeWithText("2 songs deleted").assertExists()
        compose.waitForIdle()
    }

    @Test
    fun tracksDeleted() {
        compose.showHistory(graph, tab = HistoryTab.Tracks)
        deleteTwoSongs()
        capture("tracks_deleted")
    }

    @Test
    fun tracksDeletedDark() {
        compose.showHistory(graph, tab = HistoryTab.Tracks, style = SchemeStyle.Dark)
        deleteTwoSongs()
        capture("tracks_deleted_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun tracksDeletedLargeText() {
        compose.showHistory(graph, tab = HistoryTab.Tracks)
        deleteTwoSongs()
        capture("tracks_deleted_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun tracksDeletedRightToLeft() {
        compose.showHistory(graph, tab = HistoryTab.Tracks)
        deleteTwoSongs()
        capture("tracks_deleted_rtl")
    }
}
