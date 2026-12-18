package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Settings › Country comes back as it was after Android ends the app's process in the background,
 * or after a rotation: the typed search, with the line that goes while searching gone, and the
 * place in the list.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class CountryRestorationTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph()

    private val restoration = StateRestorationTester(compose)

    /**
     * Shows the page with a view model made with the composition, so that a restore, like the end
     * of the process, starts a new one, which has read no settings yet.
     */
    private fun show() = restoration.setContent {
        RadioHzTheme(mode = Mode.Light) {
            CompositionLocalProvider(LocalSnackbarHostState provides SnackbarHostState()) {
                Surface {
                    CountryScreen(
                        remember { CountryViewModel(graph.settings, graph.references) },
                        RecordingNavigator(),
                    )
                }
            }
        }
    }

    private val list
        get() = compose.onNode(hasScrollToIndexAction())

    @Test
    fun theTypedSearchComesBack() {
        show()
        compose.onNode(hasSetTextAction()).performTextInput("portu")

        restoration.emulateSavedInstanceStateRestore()

        compose.onNode(hasSetTextAction()).assert(hasText("portu"))
        compose.onNodeWithText("Portugal").assertIsDisplayed()
        compose.onNodeWithText("Albania").assertDoesNotExist()
        // The line saying what the country is for stays away while the bar has text.
        compose.onNodeWithText("Sets the country", substring = true).assertDoesNotExist()
    }

    @Test
    fun thePlaceInTheListComesBack() {
        show()
        list.performScrollToNode(hasText("Portugal"))
        val place = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        compose.onNodeWithText("Portugal").assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Portugal").assertIsDisplayed()
        assertEquals(
            place.value(),
            list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value(),
        )
    }
}
