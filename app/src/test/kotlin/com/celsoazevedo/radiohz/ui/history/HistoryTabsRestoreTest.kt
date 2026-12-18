package com.celsoazevedo.radiohz.ui.history

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.ui.components.DeleteHistoryViewModel
import com.celsoazevedo.radiohz.ui.components.LocalAppMenuActions
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.ProvidePlayerActions
import com.celsoazevedo.radiohz.ui.components.RecordedMenuActions
import com.celsoazevedo.radiohz.ui.components.TEST_CLOCK
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import com.celsoazevedo.radiohz.ui.recordings.RecordingsTab
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A tab reached by a swipe comes back as it was after rotation, which keeps the view models, and
 * after Android ends the process in the background, which makes them again from the page's saved
 * state (docs/features/history.md): the tab itself, the recording open in Recordings' inline
 * player, and Tracks' place.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class HistoryTabsRestoreTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()
    private val restoration = StateRestorationTester(compose)
    private val savedState = SavedStateHandle()

    /**
     * Shows the page on Listening, with the real Recordings tab. With [newModel], each restoration
     * makes the view models again, History's from the saved state, as after the process ended;
     * otherwise they stay, as on rotation.
     */
    private fun show(newModel: Boolean) {
        val kept = HistoryViewModel(graph.history, graph.stations, savedState, null)
        restoration.setContent {
            if (newModel) {
                NewViewModels {
                    val model = remember {
                        HistoryViewModel(graph.history, graph.stations, savedState, null)
                    }
                    Page(model)
                }
            } else {
                Page(kept)
            }
        }
    }

    /** The page as the frame shows it. */
    @Composable
    private fun Page(model: HistoryViewModel) {
        RadioHzTheme {
            CompositionLocalProvider(
                LocalClock provides TEST_CLOCK,
                LocalAppMenuActions provides RecordedMenuActions().actions,
                LocalSnackbarHostState provides remember { SnackbarHostState() },
                LocalWindowLayout provides WindowLayout(),
            ) {
                ProvidePlayerActions(graph.player) {
                    HistoryScreen(
                        model,
                        remember {
                            DeleteHistoryViewModel(graph.history, graph.recordings, graph.player)
                        },
                        RecordingNavigator(),
                        HistoryTab.Listening,
                        recordings = { RecordingsTab(graph, RecordingNavigator()) },
                    )
                }
            }
        }
    }

    /** A view model store of its own for [content], as the entry has after the process ended. */
    @Composable
    private fun NewViewModels(content: @Composable () -> Unit) {
        val owner = remember {
            object : ViewModelStoreOwner {
                override val viewModelStore = ViewModelStore()
            }
        }
        DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
        CompositionLocalProvider(LocalViewModelStoreOwner provides owner, content = content)
    }

    private fun swipeToNext() = compose.onNode(hasTabPages()).performTouchInput { swipeLeft() }

    @Test fun afterRotationATabReachedByASwipeStays() = tabStays(newModel = false)

    @Test fun afterTheProcessEndedATabReachedByASwipeStays() = tabStays(newModel = true)

    private fun tabStays(newModel: Boolean) {
        show(newModel)
        swipeToNext()
        compose.onNodeWithText("Tracks").assertIsSelected()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Tracks").assertIsSelected()
        compose.onNodeWithText("Low Tide").assertIsDisplayed()
        assertEquals(1f, compose.tabPagesAt())
    }

    @Test fun afterRotationTheRecordingOpenStaysOpen() = recordingStaysOpen(newModel = false)

    @Test fun afterTheProcessEndedTheRecordingOpenStaysOpen() = recordingStaysOpen(newModel = true)

    private fun recordingStaysOpen(newModel: Boolean) {
        show(newModel)
        swipeToNext()
        swipeToNext()
        compose.onNodeWithText("Today, 16:30 · 32:10 · 23MB").performClick()
        compose.onNodeWithContentDescription("Position").assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Recordings").assertIsSelected()
        compose.onNodeWithContentDescription("Position").assertIsDisplayed()
    }

    @Test fun afterRotationTracksPlaceStays() = tracksPlaceStays(newModel = false)

    @Test fun afterTheProcessEndedTracksPlaceStays() = tracksPlaceStays(newModel = true)

    private fun tracksPlaceStays(newModel: Boolean) {
        graph.putManySongs()
        show(newModel)
        swipeToNext()
        compose.onNode(hasVerticalList()).performScrollToNode(hasText("Song 20"))
        val before = topOf("Song 20")

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Tracks").assertIsSelected()
        compose.waitUntil(WAIT) {
            compose.onAllNodes(hasText("Song 20")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(before, topOf("Song 20"))
    }

    private fun topOf(text: String) = compose.onNodeWithText(text).getUnclippedBoundsInRoot().top

    private companion object {
        const val WAIT = 5_000L
    }
}
