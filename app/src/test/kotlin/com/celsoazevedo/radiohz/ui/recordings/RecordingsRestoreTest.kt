package com.celsoazevedo.radiohz.ui.recordings

import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.components.LocalLogoLoader
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.components.ProvidePlayerActions
import com.celsoazevedo.radiohz.ui.components.TEST_CLOCK
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The Recordings tab comes back as it was after rotation and after Android ends the process in the
 * background: the scroll place, the open recording, its open menu and the delete question. After
 * the process ends, the view model is new and the list is read again, so the tab passes through
 * Loading first.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp")
class RecordingsRestoreTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph()
    private val restoration = StateRestorationTester(compose)

    /** 60 saved recordings, an hour apart, newest first from SampleData.NOW: "Recording n". */
    private val saved: List<Recording> =
        List(60) {
            SampleData.recordingAac.copy(
                id = 100L + it,
                station = SampleData.harbourJazz.copy(id = "rec-$it", name = "Recording $it"),
                startedAt = SampleData.NOW.minusSeconds(3600L * (it + 1)),
                uri = "content://media/external/audio/media/${100 + it}",
            )
        }

    private var model = newModel()

    private fun newModel() = RecordingsViewModel(graph.recordings, graph.player)

    private fun show() {
        graph.recordingIndex.put(*saved.toTypedArray())
        val snackbars = SnackbarHostState()
        restoration.setContent {
            RadioHzTheme {
                CompositionLocalProvider(
                    LocalClock provides TEST_CLOCK,
                    LocalLogoLoader provides graph.logoStore.imageLoader,
                    LocalSnackbarHostState provides snackbars,
                ) {
                    ProvidePlayerActions(graph.player) {
                        Surface { RecordingsScreen(model, RecordingNavigator()) }
                    }
                }
            }
        }
    }

    /** Scrolls to "Recording 40", opens it, opens its menu and asks to delete it. */
    private fun askToDeleteRecording40() {
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(42)
        compose.onNodeWithText("Recording 40").performClick()
        compose
            .onNodeWithContentDescription(
                "More options for the recording of Recording 40",
                substring = true,
            )
            .performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete this recording?").assertIsDisplayed()
    }

    private fun assertAsLeft() {
        compose
            .onNodeWithText("The recording of Recording 40", substring = true)
            .assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithContentDescription("Position").assertIsDisplayed()
        compose.onNodeWithText("Recording 40").assertIsDisplayed()
    }

    @Test
    fun afterRotationTheTabIsAsItWas() {
        show()
        askToDeleteRecording40()

        restoration.emulateSavedInstanceStateRestore()

        assertAsLeft()
    }

    @Test
    fun afterTheProcessEndsTheTabIsAsItWas() {
        show()
        askToDeleteRecording40()

        graph.recordingIndex.reads.value = Reads.Hang
        model = newModel()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithContentDescription("Loading").assertIsDisplayed()
        graph.recordingIndex.reads.value = Reads.Answer

        assertAsLeft()
    }

    @Test
    fun theOpenMenuComesBack() {
        show()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(42)
        compose.onNodeWithText("Recording 40").performClick()
        compose
            .onNodeWithContentDescription(
                "More options for the recording of Recording 40",
                substring = true,
            )
            .performClick()

        model = newModel()
        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Open with another app").assertIsDisplayed()
    }
}
