package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Settings › Appearance comes back at the same place on the page after Android ends the app's
 * process in the background, or after a rotation. On a phone held sideways, the page scrolls.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w891dp-h411dp-xhdpi")
class AppearanceRestorationTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph()

    private val restoration = StateRestorationTester(compose)

    @Test
    fun thePlaceOnThePageComesBack() {
        // A view model made with the composition: a restore, like the end of the process, starts
        // a new one, which has read no settings yet.
        restoration.setContent {
            RadioHzTheme(mode = Mode.Light) {
                CompositionLocalProvider(LocalSnackbarHostState provides SnackbarHostState()) {
                    Surface {
                        AppearanceScreen(
                            remember { AppearanceViewModel(graph.settings) },
                            RecordingNavigator(),
                        )
                    }
                }
            }
        }
        val page = compose.onNode(hasScrollAction())
        page.performScrollToNode(hasContentDescription("Graphite"))
        val place = page.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue(place.value() > 0f)

        restoration.emulateSavedInstanceStateRestore()

        assertEquals(
            place.value(),
            page.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value(),
        )
    }
}
