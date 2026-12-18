package com.celsoazevedo.radiohz.ui.history

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.throughAParcel
import com.celsoazevedo.radiohz.ui.components.DeleteHistoryViewModel
import com.celsoazevedo.radiohz.ui.components.LocalAppMenuActions
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.ProvidePlayerActions
import com.celsoazevedo.radiohz.ui.components.RecordedMenuActions
import com.celsoazevedo.radiohz.ui.components.TEST_CLOCK
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The History page comes back as it was after rotation, which keeps its view model, and after
 * Android ends the process in the background, which makes the view model again from the page's
 * saved state (docs/features/history.md): the tab, each list's place, the filter cleared and the
 * chosen session; the selection and the question before deleting it are not kept.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class HistoryRestoreTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()
    private val restoration = StateRestorationTester(compose)
    private var savedState = SavedStateHandle()

    /**
     * Shows the page in a window of [width], opening on [tab] with Tracks filtered to [stationId].
     * With [newModel], each restoration makes its view model again from the saved state, through a
     * parcel, as after the process ended; otherwise the one view model stays, as on rotation.
     */
    private fun show(
        newModel: Boolean,
        tab: HistoryTab = HistoryTab.Listening,
        stationId: String? = null,
        width: WidthClass = WidthClass.Compact,
    ) {
        val kept = HistoryViewModel(graph.history, graph.stations, savedState, stationId)
        restoration.setContent {
            val model =
                if (newModel) {
                    remember {
                        savedState = throughAParcel(savedState)
                        HistoryViewModel(graph.history, graph.stations, savedState, stationId)
                    }
                } else {
                    kept
                }
            Frame(width) {
                HistoryScreen(
                    model,
                    remember {
                        DeleteHistoryViewModel(graph.history, graph.recordings, graph.player)
                    },
                    RecordingNavigator(),
                    tab,
                    recordings = { Box(Modifier.fillMaxSize()) },
                )
            }
        }
    }

    /** What the frame provides around a page. */
    @Composable
    private fun Frame(width: WidthClass, content: @Composable () -> Unit) {
        RadioHzTheme {
            CompositionLocalProvider(
                LocalClock provides TEST_CLOCK,
                LocalAppMenuActions provides RecordedMenuActions().actions,
                LocalSnackbarHostState provides remember { SnackbarHostState() },
                LocalWindowLayout provides WindowLayout(width),
            ) {
                ProvidePlayerActions(graph.player) { content() }
            }
        }
    }

    @Test fun afterRotationTheTabAndTheListsPlaceStay() = tabAndPlaceStay(newModel = false)

    @Test fun afterTheProcessEndedTheTabAndTheListsPlaceStay() = tabAndPlaceStay(newModel = true)

    private fun tabAndPlaceStay(newModel: Boolean) {
        graph.putManySongs()
        show(newModel)
        compose.onNodeWithText("Tracks").performClick()
        compose.onNode(hasVerticalList()).performScrollToNode(hasText("Song 20"))
        val before = topOf("Song 20")

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Tracks").assertIsSelected()
        compose.waitUntil(WAIT) {
            compose.onAllNodes(hasText("Song 20")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(before, topOf("Song 20"))
    }

    @Test
    fun afterTheProcessEndedTheFilterStaysCleared() {
        show(newModel = true, tab = HistoryTab.Tracks, stationId = SampleData.rightToLeft.id)
        compose.onNode(hasText(SampleData.rightToLeft.name) and hasClickAction()).performClick()
        compose.onNodeWithText("Low Tide").assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Low Tide").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "+w800dp-h800dp")
    fun afterTheProcessEndedTheChosenSessionStays() {
        show(newModel = true, width = WidthClass.Expanded)
        compose.onNodeWithText(SampleData.rightToLeft.name).performClick()
        compose.onNodeWithText("Sunrise").assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNode(hasText(SampleData.rightToLeft.name) and isSelected()).assertIsDisplayed()
        compose.onNodeWithText("Sunrise").assertIsDisplayed()
    }

    /**
     * The question before deleting what was selected goes with the selection when the process ends,
     * and is not asked when something is selected again.
     */
    @Test
    fun afterTheProcessEndedTheDeleteQuestionIsNotAskedAgain() {
        show(newModel = true, tab = HistoryTab.Tracks)
        compose.onNode(hasText("Low Tide")).performTouchInput { longClick() }
        compose.onNode(hasContentDescription("Delete") and hasClickAction()).performClick()
        compose.onNode(isDialog()).assertExists()

        restoration.emulateSavedInstanceStateRestore()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNode(hasText("Low Tide")).performTouchInput { longClick() }
        compose.waitForIdle()

        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    private fun topOf(text: String) = compose.onNodeWithText(text).getUnclippedBoundsInRoot().top

    private companion object {
        const val WAIT = 5_000L
    }
}
