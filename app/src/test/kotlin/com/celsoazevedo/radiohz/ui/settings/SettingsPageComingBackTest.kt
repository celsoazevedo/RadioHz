package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.paging.testing.asSnapshot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.BackupRepository
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.throughAParcel
import com.celsoazevedo.radiohz.ui.components.DeleteHistoryViewModel
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.components.TEST_CLOCK
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Leaving the Settings page and coming back (docs/features/settings-and-menu.md): after rotation,
 * which keeps the view model, and after Android ends the process, which keeps only the saved state,
 * an open question comes back. The backup pages' own: BackupPagesComingBackTest.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class SettingsPageComingBackTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    private fun newModel(backup: BackupRepository = graph.backup) =
        SettingsViewModel(
            graph.settings,
            graph.favourites,
            graph.cache,
            graph.icecast,
            backup,
            graph.recordings,
            graph.player,
        )

    /**
     * Shows the page through a [StateRestorationTester], with the view model [model] gives. When
     * [keepModel], the page keeps one view model across a restore, as after rotation; otherwise it
     * gets a new one, as after Android ended the process.
     */
    private fun show(
        keepModel: Boolean,
        model: () -> SettingsViewModel = { newModel() },
    ): StateRestorationTester {
        val kept = if (keepModel) model() else null
        // Delete history's state, as its entry keeps it: through a parcel after the process ends.
        var deleteState = SavedStateHandle()
        val keptDelete = deleteHistory(deleteState)
        val snackbars = SnackbarHostState()
        val tester = StateRestorationTester(compose)
        tester.setContent {
            RadioHzTheme(mode = Mode.Light, pureBlack = false) {
                CompositionLocalProvider(
                    LocalClock provides TEST_CLOCK,
                    LocalSnackbarHostState provides snackbars,
                ) {
                    // As the frame does, so the page's transfers say how they went.
                    TransferMessages(graph.backup, snackbars)
                    Surface {
                        Box {
                            Column {
                                SettingsScreen(
                                    kept ?: remember { model() },
                                    if (keepModel) {
                                        keptDelete
                                    } else {
                                        remember {
                                            deleteState = throughAParcel(deleteState)
                                            deleteHistory(deleteState)
                                        }
                                    },
                                    RecordingNavigator(),
                                )
                            }
                            SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter))
                        }
                    }
                }
            }
        }
        return tester
    }

    private fun deleteHistory(savedState: SavedStateHandle) =
        DeleteHistoryViewModel(graph.history, graph.recordings, graph.player, savedState)

    private fun item(text: String) = compose.onNode(hasClickAction() and hasText(text))

    private fun sessions() = runBlocking { graph.history.sessions().asSnapshot().size }

    @Test fun anOpenQuestionComesBackAfterRotation() = anOpenQuestionComesBack(keepModel = true)

    @Test
    fun anOpenQuestionComesBackAfterTheProcessEnds() = anOpenQuestionComesBack(keepModel = false)

    private fun anOpenQuestionComesBack(keepModel: Boolean) {
        val tester = show(keepModel)
        item("Delete history").performClick()
        compose.onNode(hasText("Recordings") and hasAnyAncestor(isDialog())).performClick()

        tester.emulateSavedInstanceStateRestore()

        compose.onNode(hasText("Recordings") and hasAnyAncestor(isDialog())).assertIsOff()
        compose.onNode(hasText("Tracks") and hasAnyAncestor(isDialog())).assertIsOn()
        compose
            .onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()

        tester.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Delete forever?").assertIsDisplayed()
        compose
            .onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()
        compose.onNodeWithText("History deleted").assertIsDisplayed()
        assertEquals(1, sessions())
    }
}
