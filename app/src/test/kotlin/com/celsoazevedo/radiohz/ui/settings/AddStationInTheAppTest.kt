package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.recreate
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Add a station in the whole app (docs/features/settings-and-menu.md, add a station): the app
 * menu's item and Sources' open its page, its two ways, Back from the form to it, the message after
 * a station is saved on the page the flow began on, and the page kept through a rotation.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class AddStationInTheAppTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** History's sessions are a paged list ([UiDispatcherReset]). */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph()

    /** The activity's content, one lambda for the first activity and a recreated one. */
    private val content: @Composable () -> Unit = { RadioHzApp(graph) }

    private fun showApp() {
        compose.runOnUiThread { compose.activity.setContent(content = content) }
        compose.waitForIdle()
    }

    private fun page(destination: Destination) =
        compose.onNodeWithTag(destination.toString()).assertIsDisplayed()

    private fun openFromTheMenu() {
        compose.onAllNodesWithContentDescription("More options").onFirst().performClick()
        compose.onNodeWithText("Add a station").performClick()
        compose.waitForIdle()
    }

    private fun back() {
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
    }

    private fun choose(text: String) {
        compose.onNode(hasClickAction() and hasText(text)).performClick()
        compose.waitForIdle()
    }

    @Test
    fun theAppMenuOpensThePageAndBackReturns() {
        showApp()
        choose("Favourites")

        openFromTheMenu()
        page(Destination.AddStation)
        compose.onNodeWithText("Find it in online radio directories.").assertIsDisplayed()
        compose
            .onNodeWithText("Add it with its stream address, the link that plays the station.")
            .assertIsDisplayed()

        back()
        page(Destination.Favourites)
        compose.onNodeWithTag(Destination.AddStation.toString()).assertDoesNotExist()
    }

    @Test
    fun searchTheDirectoryOpensStationsWithTheSearchBarFocused() {
        showApp()
        choose("Favourites")

        openFromTheMenu()
        choose("Search the directory")

        page(Destination.Stations)
        compose.onNodeWithTag(Destination.AddStation.toString()).assertDoesNotExist()
        compose
            .onNode(hasSetTextAction() and hasContentDescription("Search stations"))
            .assertIsFocused()
    }

    @Test
    fun backFromTheFormReturnsToThePage() {
        showApp()

        openFromTheMenu()
        choose("Enter its address")
        page(Destination.StationForm())

        back()
        page(Destination.AddStation)
    }

    /** Saved, the form and the page close together, and the page the menu was opened on says so. */
    @Test
    fun savingEndsWhereTheFlowBeganAndSaysSoWithRadioBrowsersPage() {
        showApp()
        choose("Favourites")

        openFromTheMenu()
        choose("Enter its address")
        compose.onNode(hasSetTextAction() and hasText("Name")).performTextInput("Harbour Jazz")
        compose
            .onNode(hasSetTextAction() and hasText("Stream address"))
            .performTextInput("https://jazz.example/live")
        compose
            .onNode(hasClickAction() and hasText("Save station"))
            .performScrollTo()
            .performClick()
        compose.waitForIdle()

        page(Destination.Favourites)
        compose.onNodeWithTag(Destination.AddStation.toString()).assertDoesNotExist()
        compose
            .onNodeWithText(
                "Harbour Jazz added to favourites. Help others find this station: add it to " +
                    "Radio Browser.",
                substring = true,
            )
            .assertIsDisplayed()
        compose.onNode(hasClickAction() and hasText("Open Radio Browser")).performClick()
        compose.waitForIdle()

        val opened = shadowOf(compose.activity).nextStartedActivity
        assertEquals("https://www.radio-browser.info/add", opened.dataString)
    }

    @Test
    fun sourcesAddAStationOpensTheSamePageAndBackReturnsToSources() {
        showApp()
        compose.onAllNodesWithContentDescription("More options").onFirst().performClick()
        compose.onNodeWithText("Settings").performClick()
        choose("Sources")
        page(Destination.Sources)

        choose("Add a station")
        page(Destination.AddStation)
        compose.onNodeWithText("Search the directory").assertIsDisplayed()

        back()
        page(Destination.Sources)
    }

    @Test
    fun thePageAndTheFormOverItAreKeptThroughARotation() {
        showApp()
        openFromTheMenu()

        compose.recreate(content, "w891dp-h411dp")
        compose.onNodeWithTag(FrameTags.RAIL).assertIsDisplayed()
        page(Destination.AddStation)

        choose("Enter its address")
        compose.recreate(content, "w411dp-h891dp")
        page(Destination.StationForm())
        back()
        page(Destination.AddStation)
    }
}
