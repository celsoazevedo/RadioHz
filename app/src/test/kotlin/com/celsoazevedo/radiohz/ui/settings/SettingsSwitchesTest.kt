package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StartPage
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.components.DeleteHistoryViewModel
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Settings' History and Recording switches, Start page, Keep history, Recording options and Delete
 * recordings (docs/features/settings-and-menu.md, settings; docs/settings.md).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class SettingsSwitchesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    private fun show(settings: Settings = Settings()) {
        graph.settings.settings.value = settings
        compose.showSettingsPage(graph)
    }

    private val settings
        get() = graph.settings.settings.value

    private fun item(text: String) =
        compose.onNode(hasClickAction() and hasText(text) and !hasAnyAncestor(isDialog()))

    private fun switch(name: String) = compose.onNode(isToggleable() and hasText(name))

    private fun choice(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    @Test
    fun showsTheSwitchesTheStartPageAndHowLongEachIsKept() {
        show()

        item("Start page").assertIsDisplayed()
        compose.onNodeWithText("Automatic · Favourites").assertIsDisplayed()
        compose.onNode(hasText("History") and isHeading()).assertIsDisplayed()
        switch("History").assertIsOn()
        compose
            .onNodeWithText(
                "Your saved history is kept for the time chosen in \"Keep history\". To delete it, " +
                    "use \"Delete history\".",
            )
            .assertIsDisplayed()
        item("Keep history").assertIsDisplayed()
        compose.onNodeWithText("3 months").assertIsDisplayed()
        compose.onNode(hasText("Recording") and isHeading()).performScrollTo().assertIsDisplayed()
        switch("Recording").performScrollTo().assertIsOn()
        compose
            .onNodeWithText(
                "Your recordings are kept for the time chosen in \"Keep recordings\". To delete " +
                    "them, use \"Delete recordings\".",
            )
            .assertIsDisplayed()
        item("Recording options").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Forever · On this device · Automatic").assertIsDisplayed()
        compose.onAllNodesWithText("Continue after a pause").assertCountEquals(0)
        item("Delete recordings").performScrollTo().assertIsDisplayed()
        compose.assertAccessible()
    }

    /** Each switch reads as one switch with its label, the whole row toggling it. */
    @Test
    fun eachSwitchReadsAsASwitch() {
        show()

        for (name in listOf("History", "Recording", "Alarms", "Alarms tab", "Cast")) {
            switch(name)
                .performScrollTo()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        }
    }

    @Test
    fun historyOffKeepsKeepHistoryAndWhatIsSaved() {
        val ended = runBlocking { graph.history.endedSessionIds() }
        show()

        switch("History").performClick()
        compose.waitForIdle()

        assertFalse(settings.history)
        switch("History").assertIsOff()
        item("Keep history").assertIsDisplayed()
        item("Delete history").assertIsDisplayed()
        assertEquals(ended, runBlocking { graph.history.endedSessionIds() })
    }

    /**
     * Recording off: Recording options stays, since Keep recordings still applies, and so does
     * Delete recordings, since recordings are kept.
     */
    @Test
    fun recordingOffKeepsRecordingOptionsAndTheRecordings() {
        show()

        switch("Recording").performScrollTo().performClick()
        compose.waitForIdle()

        assertFalse(settings.recording)
        item("Recording options").performScrollTo().assertIsDisplayed()
        item("Delete recordings").performScrollTo().assertIsDisplayed()
        assertEquals(SampleData.recordings, graph.recordingIndex.current)
        compose.onNodeWithText("Forever · On this device · Automatic").assertIsDisplayed()
    }

    /** Off until chosen or a first alarm; on, Alarms is a start page too, as every tab is. */
    @Test
    fun theAlarmsTabIsOffUntilSwitchedOn() {
        show()
        switch("Alarms tab").performScrollTo().assertIsOff().performClick()
        compose.waitForIdle()

        assertEquals(true, settings.alarmsTab)
        item("Start page").performScrollTo().performClick()
        choice("Alarms").performClick()
        compose.waitForIdle()

        assertEquals(StartPage.Alarms, settings.startPage)
    }

    /**
     * With Alarms off there is no tab to show and no alarm to add: their rows go, and come back.
     */
    @Test
    fun alarmsOffTakesItsTabAndItsDefaultsAwayAndKeepsTheirChoices() {
        show(Settings(alarmsTab = true))

        switch("Alarms").performScrollTo().assertIsOn().performClick()
        compose.waitForIdle()

        assertFalse(settings.alarms)
        switch("Alarms").assertIsOff()
        switch("Alarms tab").assertDoesNotExist()
        item("Alarm defaults").assertDoesNotExist()

        switch("Alarms").performClick()
        compose.waitForIdle()
        switch("Alarms tab").performScrollTo().assertIsOn()
        item("Alarm defaults").assertExists()
    }

    @Test
    fun startPageOffersAutomaticThenTheTabsByTheirNamesAndAppliesAChoice() {
        show()

        item("Start page").performClick()

        compose.onNode(hasText("Start page") and isHeading()).assertIsDisplayed()
        listOf("Automatic", "Stations", "Favourites", "History").forEach {
            choice(it).assertIsDisplayed()
        }
        choice("\"Favourites\" if you have any, otherwise \"Stations\"").assertIsDisplayed()
        choice("Automatic").assertIsSelected()
        compose.assertAccessible()

        choice("Stations").performClick()
        compose.waitForIdle()

        assertEquals(StartPage.Stations, settings.startPage)
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        compose.onNodeWithText("Stations").assertIsDisplayed()

        item("Start page").performClick()
        choice("Stations").assertIsSelected()
        choice("Automatic").performClick()
        compose.waitForIdle()

        assertEquals(StartPage.Automatic, settings.startPage)
        compose.onNodeWithText("Automatic · Favourites").assertIsDisplayed()
    }

    /** Automatic's row says the page it gives now, which follows the favourites. */
    @Test
    fun automaticReadsThePageItGivesNow() {
        graph.favourites.put(emptyList())
        show(Settings(startPage = StartPage.Automatic))

        compose.onNodeWithText("Automatic · Stations").assertIsDisplayed()

        runBlocking { graph.favourites.add(SampleData.favourites.first().station.id) }
        compose.waitForIdle()

        compose.onNodeWithText("Automatic · Favourites").assertIsDisplayed()
    }

    @Test
    fun withHistoryOffTheThirdStartPageIsCalledRecordings() {
        show(Settings(history = false, startPage = StartPage.History))

        compose.onNodeWithText("Recordings").assertIsDisplayed()
        item("Start page").performClick()

        listOf("Stations", "Favourites", "Recordings").forEach { choice(it).assertIsDisplayed() }
        choice("Recordings").assertIsSelected()
    }

    /** A start page whose tab is hidden reads as Stations, and is not offered. */
    @Test
    fun withBothOffTheStartPageIsStationsOrFavourites() {
        show(Settings(history = false, recording = false, startPage = StartPage.History))

        item("Start page").performClick()

        choice("Stations").assertIsSelected()
        compose.onAllNodes(hasAnyAncestor(isDialog()) and hasText("History")).assertCountEquals(0)
        compose
            .onAllNodes(hasAnyAncestor(isDialog()) and hasText("Recordings"))
            .assertCountEquals(0)
    }

    @Test
    fun keepHistoryOffersEachPeriodAndAppliesAChoice() {
        show()

        item("Keep history").performClick()

        listOf("Forever", "1 year", "6 months", "3 months", "1 month").forEach {
            choice(it).assertIsDisplayed()
        }
        choice("3 months").assertIsSelected()
        choice("1 year").performClick()
        compose.waitForIdle()

        assertEquals(KeepFor.OneYear, settings.keepHistory)
        compose.onNodeWithText("1 year").assertIsDisplayed()
    }

    /** The question is kept through a rotation, and when Android ends the app. */
    @Test
    fun theQuestionIsKeptThroughARotation() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            RadioHzTheme(mode = Mode.Light) {
                CompositionLocalProvider(LocalSnackbarHostState provides SnackbarHostState()) {
                    Surface {
                        SettingsScreen(
                            remember {
                                SettingsViewModel(
                                    graph.settings,
                                    graph.favourites,
                                    graph.cache,
                                    graph.icecast,
                                    graph.backup,
                                    graph.recordings,
                                    graph.player,
                                )
                            },
                            remember {
                                DeleteHistoryViewModel(
                                    graph.history,
                                    graph.recordings,
                                    graph.player,
                                )
                            },
                            RecordingNavigator(),
                        )
                    }
                }
            }
        }
        item("Delete recordings").performScrollTo().performClick()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNode(hasText("Delete all recordings?") and isHeading()).assertIsDisplayed()
    }
}
