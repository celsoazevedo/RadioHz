package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.recreate
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Settings › Sources in the whole app (docs/features/settings-and-menu.md, Settings › Sources):
 * Update, once it has stored the list, stays gone while the page is open, through a rotation and a
 * page opened over it, and is back when the page is opened again.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class SourcesInTheAppTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** History's sessions are a paged list ([UiDispatcherReset]). */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph()

    /** The activity's content, one lambda for the first activity and a recreated one. */
    private val content: @Composable () -> Unit = { RadioHzApp(graph) }

    /** The Update button, by its name. */
    private val update = hasContentDescription("Update") and hasClickAction()

    private fun page(destination: Destination) =
        compose.onNodeWithTag(destination.toString()).assertIsDisplayed()

    private fun choose(text: String) {
        compose.onNode(hasClickAction() and hasText(text)).performClick()
        compose.waitForIdle()
    }

    private fun back() {
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
    }

    private fun showLastUpdated() {
        compose.onNodeWithText("Last updated").performScrollTo()
    }

    @Test
    fun updateStaysGoneWhileSourcesIsOpenAndComesBackWhenItOpensAgain() {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        compose.runOnUiThread { compose.activity.setContent(content = content) }
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("More options").onFirst().performClick()
        compose.onNodeWithText("Settings").performClick()
        choose("Sources")
        page(Destination.Sources)

        showLastUpdated()
        compose.onNode(update).performClick()
        compose.waitForIdle()
        compose.onNode(update).assertDoesNotExist()

        compose.recreate(content, "w891dp-h411dp")
        page(Destination.Sources)
        showLastUpdated()
        compose.onNode(update).assertDoesNotExist()

        compose.recreate(content, "w411dp-h891dp")
        choose("Add a station")
        page(Destination.AddStation)
        back()
        page(Destination.Sources)
        showLastUpdated()
        compose.onNode(update).assertDoesNotExist()

        back()
        page(Destination.Settings)
        choose("Sources")
        showLastUpdated()
        compose.onNode(update).assertIsDisplayed()
        assertEquals(1, graph.icecast.updatesNow)
    }
}
