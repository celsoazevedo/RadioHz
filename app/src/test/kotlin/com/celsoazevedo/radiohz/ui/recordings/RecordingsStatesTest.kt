package com.celsoazevedo.radiohz.ui.recordings

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.format.isolated
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The Recordings tab against the player and against an index that no longer matches the files: a
 * station played elsewhere, playback that ends or fails, rows that go while they are open or asked
 * about, a recording of no length, and a row a stopped app left marked in progress
 * (docs/features/recordings.md, docs/playback.md, recovery and missing files). The rows and their
 * actions stay coherent, and nothing fails.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp")
class RecordingsStatesTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()

    private val aac = SampleData.recordingAac
    private val aacLine = "Today, 16:30 · 32:10 · 23MB"
    private val aacMenu =
        "More options for the recording of ${isolated(aac.station.name, Locale.UK)} from Today, 16:30"

    private fun show() {
        graph.player.progress.value = SampleData.recordingProgress
        compose.showRecordings(graph)
    }

    private fun text(text: String) = compose.onNodeWithText(text)

    private fun label(label: String) = compose.onNodeWithContentDescription(label)

    private fun slider() = label("Position")

    private fun hasState(state: String) =
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state)

    private fun openAac() {
        text(aacLine).performClick()
        compose.waitForIdle()
    }

    private fun remove(id: Long) {
        runBlocking { graph.recordingIndex.remove(id) }
        compose.waitForIdle()
    }

    // The player

    @Test
    fun playWhileAStationPlaysPlaysTheRecordingWithoutAsking() {
        graph.player.state.value = SampleData.playing
        show()
        openAac()

        label("Play").performClick()

        text("Stop the recording?").assertDoesNotExist()
        assertEquals(Command.PlayRecording(aac.id), graph.player.commands.last())
    }

    @Test
    fun cancellingTheQuestionWhileRecordingLeavesEverythingAsItWas() {
        graph.player.state.value = SampleData.recording
        show()
        openAac()

        label("Play").performClick()
        text("Cancel").performClick()

        text("Stop the recording?").assertDoesNotExist()
        assertTrue(graph.player.commands.none { it is Command.PlayRecording })
        text("Recording · 12:48").assertIsDisplayed()
        slider().assertIsNotEnabled()
    }

    @Test
    fun aStationPlayedElsewhereUnloadsTheOpenRecording() {
        graph.player.state.value = SampleData.playingRecording
        show()
        graph.player.progress.value = PlayerProgress(position = 16.minutes + 42.seconds)
        openAac()
        slider().assertIsEnabled()

        graph.player.state.value = SampleData.playing
        graph.player.progress.value = PlayerProgress()

        slider().assertIsNotEnabled().assert(hasState("0:00 of 32:10"))
        label("Back 10 seconds").assertIsNotEnabled()
        label("Forward 10 seconds").assertIsNotEnabled()
        label("Play").performClick()
        assertEquals(Command.PlayRecording(aac.id), graph.player.commands.last())
    }

    @Test
    fun aRecordingPlayedToTheEndOffersPlayAgain() {
        graph.player.state.value = SampleData.playingRecording.copy(status = PlayerStatus.Paused)
        show()
        graph.player.progress.value = PlayerProgress(position = aac.duration)
        openAac()

        slider().assert(hasState("32:10 of 32:10"))
        label("Play").performClick()

        // The player plays an ended recording from the start (docs/playback.md).
        assertEquals(Command.Play, graph.player.commands.last())
    }

    @Test
    fun aRecordingThePlayerCannotPlayOffersPlayAgain() {
        graph.player.state.value = SampleData.playingRecording.copy(status = PlayerStatus.Error)
        show()
        openAac()

        slider().assertIsEnabled()
        label("Play").performClick()

        assertEquals(Command.Play, graph.player.commands.last())
    }

    @Test
    fun deletingTheRecordingThatPlaysDeletesItThroughThePlayer() {
        graph.player.state.value = SampleData.playingRecording
        show()
        openAac()

        label(aacMenu).performClick()
        text("Delete").performClick()
        text("Delete").performClick()
        compose.waitForIdle()

        // The player stops it first (ExoRadioPlayer.deleteRecording); the row goes.
        assertEquals(Command.DeleteRecording(aac.id), graph.player.commands.last())
        text(aacLine).assertDoesNotExist()
        slider().assertDoesNotExist()
        text("2 files · 2\u00A0hrs, 25\u00A0mins").assertIsDisplayed()
    }

    @Test
    fun theRecordingInProgressCanOnlyBeStopped() {
        show()

        val card = text("Recording · 12:48").fetchSemanticsNode()
        assertFalse(card.config.contains(SemanticsActions.OnClick))
        val named = hasContentDescription(SampleData.harbourJazz.name, substring = true)
        compose.onAllNodes(named and hasClickAction()).assertCountEquals(0)
    }

    @Test
    fun withOnlyTheRecordingInProgressThereIsNoSavedHeading() {
        val graph = TestAppGraph()
        graph.recordingIndex.put(SampleData.recordingInProgress)
        graph.player.progress.value = SampleData.recordingProgress
        compose.showRecordings(graph)

        text("Recording · 12:48").assertIsDisplayed()
        text("1 file · 12\u00A0mins").assertIsDisplayed()
        text("Saved").assertDoesNotExist()
    }

    // The index and the files

    /** Its Stop asks nothing and sends nothing: the player has no recording to stop. */
    @Test
    fun aRowLeftInProgressByAStoppedAppShowsItsOwnTime() {
        // The player is not recording, so its count is zero, until recovery publishes the file.
        graph.player.progress.value = PlayerProgress()
        compose.showRecordings(graph)

        text("Recording · 12:48").assertIsDisplayed()
        text("3 files · 2\u00A0hrs, 58\u00A0mins").assertIsDisplayed()
        label("Stop recording").performClick()
        text("Stop the recording?").assertDoesNotExist()
        assertTrue(graph.player.commands.none { it == Command.StopRecording })
    }

    @Test
    fun aRecordingOfNoLengthOpensAndStaysAtTheStart() {
        val empty = aac.copy(duration = Duration.ZERO, sizeBytes = 0)
        val graph = TestAppGraph()
        graph.recordingIndex.put(empty)
        graph.player.state.value =
            PlayerState(item = PlayerItem.SavedRecording(empty), status = PlayerStatus.Paused)
        compose.showRecordings(graph)

        text("1 file · 0\u00A0secs").assertIsDisplayed()
        text("Today, 16:30 · 0:00 · 0B").performClick()
        slider().assert(hasState("0:00 of 0:00"))
        label("Forward 10 seconds").performClick()

        assertEquals(Command.SeekTo(Duration.ZERO), graph.player.commands.last())
    }

    @Test
    fun aRowThatGoesWhileItIsAskedAboutTakesTheQuestionWithIt() {
        show()
        openAac()
        label(aacMenu).performClick()
        text("Delete").performClick()
        text("Delete this recording?").assertIsDisplayed()

        // As when the tab drops a file another app deleted.
        remove(aac.id)

        text("Delete this recording?").assertDoesNotExist()
        text("Delete").assertDoesNotExist()
        assertTrue(graph.player.commands.none { it is Command.DeleteRecording })
    }

    @Test
    fun aRowThatGoesWhileItIsOpenTakesTheInlinePlayerWithIt() {
        graph.player.state.value = SampleData.playingRecording
        show()
        openAac()

        remove(aac.id)

        slider().assertDoesNotExist()
        text("2 files · 2\u00A0hrs, 25\u00A0mins").assertIsDisplayed()
    }

    @Test
    fun theOpenRecordingStaysOpenAfterTheListIsReadAgain() {
        show()
        openAac()

        graph.recordingIndex.reads.value = Reads.Fail
        text("Could not read your recordings").assertIsDisplayed()
        graph.recordingIndex.reads.value = Reads.Answer
        text("Retry").performClick()

        slider().assertIsDisplayed().assert(hasState("0:00 of 32:10"))
    }
}
