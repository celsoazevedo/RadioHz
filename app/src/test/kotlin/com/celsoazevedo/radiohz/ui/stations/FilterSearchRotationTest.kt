package com.celsoazevedo.radiohz.ui.stations

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.recreate
import com.celsoazevedo.radiohz.ui.RadioHzApp
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The text typed in the search bar of the Country and Language pages of Stations' filters comes
 * back after a rotation, with the choices it keeps (docs/features/stations.md, filters). The sheet
 * is a window of its own, whose saved state Android keeps with the activity's views, so the whole
 * app is recreated, as Android does on rotation.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class FilterSearchRotationTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** Stations shows the search results, a paged list ([UiDispatcherReset]). */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().apply { opensOnStations() }

    /** The activity's content, one lambda for the first activity and a recreated one. */
    private val content: @Composable () -> Unit = { RadioHzApp(graph) }

    private fun show() {
        compose.runOnUiThread { compose.activity.setContent(content = content) }
        compose.waitForIdle()
    }

    private fun bar(name: String) =
        compose.onNode(hasSetTextAction() and hasContentDescription(name))

    @Test
    fun theCountriesSearchedComeBackAfterARotation() {
        show()
        compose.openFilters("Country")
        bar("Search countries").performTextInput("uni")
        compose.waitForIdle()

        compose.recreate(content, qualifiers = "+w891dp-h411dp-land")

        bar("Search countries").assert(hasText("uni"))
        compose.choice("United Kingdom").assertExists()
        compose.onNodeWithText("Portugal").assertDoesNotExist()
        compose.onNodeWithText("Suggested").assertDoesNotExist()
    }

    @Test
    fun theLanguagesSearchedComeBackAfterARotation() {
        graph.references.languages.value =
            ListState.Showing(listOf(Language("pt", "portuguese"), Language("de", "german")))
        show()
        compose.openFilters("Language")
        bar("Search languages").performTextInput("germ")
        compose.waitForIdle()

        compose.recreate(content, qualifiers = "+w891dp-h411dp-land")

        bar("Search languages").assert(hasText("germ"))
        compose.choice("German").assertExists()
        compose.onNodeWithText("Portuguese").assertDoesNotExist()
    }
}
