package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.RecordingLimit
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The questions the player actions ask before a recording starts and stops (docs/playback.md,
 * ending a recording; docs/features/player.md, actions): Record asks "Start recording?", Stop asks
 * "Stop the recording?", and only the answer starts or stops it, so the recording starts from what
 * is heard as the user confirms. Each question stays through a rotation while its reason stands,
 * and goes without acting once it does not.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class RecordingQuestionsTest {
    @get:Rule val compose = createComposeRule()

    /** Read again by the content as it is restored, so a test can give it a new process's. */
    private var player = FakeRadioPlayer().apply { state.value = SampleData.playing }

    /** Settings' Recording switch, as the frame passes it. */
    private var recordingOn by mutableStateOf(true)

    /** Settings' Recording limit, as the frame passes it. */
    private var recordingLimit by mutableStateOf(RecordingLimit.NoLimit)

    private fun show() {
        compose.setContent {
            RadioHzTheme {
                ProvidePlayerActions(player, recordingOn, recordingLimit) { Buttons() }
            }
        }
    }

    private fun showRestorable(): StateRestorationTester {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            RadioHzTheme { ProvidePlayerActions(player, recordingOn) { Buttons() } }
        }
        return restoration
    }

    @Composable
    private fun Buttons() {
        val actions = LocalPlayerActions.current
        Column {
            TextButton(onClick = actions::record) { Text("Press Record") }
            TextButton(onClick = actions::stopRecording) { Text("Press Stop") }
        }
    }

    private fun press(button: String) = compose.onNodeWithText(button).performClick()

    private fun answer(button: String) =
        compose
            .onNode(hasText(button) and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()

    private fun assertAsked(title: String) =
        compose.onNode(hasText(title) and isHeading()).assertIsDisplayed()

    private fun assertNotAsked(title: String) = compose.onNodeWithText(title).assertDoesNotExist()

    @Test
    fun recordAsksFirstAndStartsOnlyWhenConfirmed() {
        show()

        press("Press Record")
        assertAsked(START)
        compose
            .onNodeWithText("Harbour Jazz will be recorded until you stop the recording.")
            .assertIsDisplayed()
        compose.assertAccessible()
        // Asked, not yet recording: the position recorded from is taken only at the answer.
        assertEquals(emptyList<Command>(), player.commands)
        answer("Cancel")
        assertNotAsked(START)
        assertEquals(emptyList<Command>(), player.commands)

        press("Press Record")
        answer("Record")

        assertNotAsked(START)
        assertEquals(listOf(Command.StartRecording), player.commands)
    }

    /**
     * docs/features/player.md, actions: with a recording limit set, "Start recording?" says the
     * recording also stops at the limit, named as Settings › Recording options names it.
     */
    @Test
    fun recordNamesTheRecordingLimitWhenOneIsSet() {
        recordingLimit = RecordingLimit.SixHours
        show()

        press("Press Record")

        assertAsked(START)
        compose
            .onNodeWithText(
                "Harbour Jazz will be recorded until you stop the recording or it reaches your " +
                    "recording limit of 6 hours.",
            )
            .assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun stopAsksFirstAndStopsOnlyWhenConfirmed() {
        player.state.value = SampleData.recording
        show()

        press("Press Stop")
        assertAsked(STOP)
        compose
            .onNodeWithText("The recording in progress will stop. Its file will be kept.")
            .assertIsDisplayed()
        compose.assertAccessible()
        answer("Cancel")
        assertNotAsked(STOP)
        assertEquals(emptyList<Command>(), player.commands)

        press("Press Stop")
        answer("Stop")

        assertNotAsked(STOP)
        assertEquals(listOf(Command.StopRecording), player.commands)
    }

    /** Record before the format is known, or for one that cannot be saved, asks nothing. */
    @Test
    fun nothingIsAskedWithNothingToStartOrStop() {
        show()
        press("Press Stop")
        assertNotAsked(STOP)
        for (recording in listOf(RecordingState.NotKnownYet, RecordingState.UnsupportedFormat)) {
            player.state.value = SampleData.playing.copy(recording = recording)
            press("Press Record")
            assertNotAsked(START)
        }
        player.state.value = SampleData.playingRecording
        press("Press Record")
        press("Press Stop")

        assertNotAsked(START)
        assertNotAsked(STOP)
        assertEquals(emptyList<Command>(), player.commands)
    }

    @Test
    fun eachQuestionIsStillAskedAfterRotation() {
        val restoration = showRestorable()

        press("Press Record")
        restoration.emulateSavedInstanceStateRestore()
        assertAsked(START)
        answer("Record")
        player.state.value = SampleData.recording
        press("Press Stop")
        restoration.emulateSavedInstanceStateRestore()
        assertAsked(STOP)
        answer("Stop")

        assertEquals(listOf(Command.StartRecording, Command.StopRecording), player.commands)
    }

    /**
     * Record's question goes, unanswered, once Record could no longer start on its station: the
     * station stops, another station plays, even one that can be recorded, a saved recording plays,
     * or Recording is switched off.
     */
    @Test
    fun recordsQuestionGoesWhenItsReasonGoes() {
        val reasonsGone: List<Pair<String, () -> Unit>> =
            listOf(
                "the station stopped" to { player.state.value = PlayerState() },
                "another station" to
                    {
                        player.state.value =
                            SampleData.playingNoSongInfo.copy(recording = RecordingState.Available)
                    },
                "a saved recording" to { player.state.value = SampleData.playingRecording },
                "Recording switched off" to { recordingOn = false },
            )
        show()
        for ((what, goes) in reasonsGone) {
            player.state.value = SampleData.playing
            recordingOn = true
            press("Press Record")
            assertAsked(START)

            goes()

            compose.waitForIdle()
            assertNotAsked(START)
            // Back to where it was, the question does not come back by itself.
            player.state.value = SampleData.playing
            recordingOn = true
            assertNotAsked(START)
            assertEquals(what, emptyList<Command>(), player.commands)
        }
        // Pausing does not end its reason: Record can start while paused.
        press("Press Record")
        player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        assertAsked(START)
    }

    /**
     * Stop's question goes, unanswered, once the recording has ended by itself (the sleep timer,
     * low space, storage taken out, the notification's Stop recording, Recording switched off) or
     * with its station (another station played from outside the app, the station stopped).
     */
    @Test
    fun stopsQuestionGoesWhenTheRecordingEnds() {
        val ends =
            listOf(
                SampleData.playing,
                SampleData.playingNoSongInfo.copy(recording = RecordingState.InProgress),
                PlayerState(),
            )
        show()
        for (end in ends) {
            player.state.value = SampleData.recording
            press("Press Stop")
            assertAsked(STOP)

            player.state.value = end

            assertNotAsked(STOP)
            player.state.value = SampleData.recording
            assertNotAsked(STOP)
        }
        assertEquals(emptyList<Command>(), player.commands)
    }

    @Test
    fun recordsQuestionDoesNotComeBackAfterTheProcessEnds() {
        val restoration = showRestorable()
        press("Press Record")
        // A new process has a new player, with nothing loaded.
        player = FakeRadioPlayer()
        restoration.emulateSavedInstanceStateRestore()

        assertNotAsked(START)
        player.state.value = SampleData.playing
        assertNotAsked(START)
        assertEquals(emptyList<Command>(), player.commands)
    }

    @Test
    fun stopsQuestionDoesNotComeBackAfterTheProcessEnds() {
        player.state.value = SampleData.recording
        val restoration = showRestorable()
        press("Press Stop")
        player = FakeRadioPlayer()
        restoration.emulateSavedInstanceStateRestore()

        assertNotAsked(STOP)
        player.state.value = SampleData.recording
        assertNotAsked(STOP)
        assertEquals(emptyList<Command>(), player.commands)
    }

    private companion object {
        const val START = "Start recording?"
        const val STOP = "Stop the recording?"
    }
}
