package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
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
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The pages of Settings and the menu in the whole app, through their entries: opened from the app
 * menu and from each other, and on an expanded window beside the Now playing pane.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class SettingsInTheAppTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    private fun page(destination: Destination) =
        compose.onNodeWithTag(destination.toString()).assertIsDisplayed()

    private fun item(text: String) = compose.onNode(hasClickAction() and hasText(text))

    /** Opens [text] from the page's app menu; on expanded windows the pane has a menu too. */
    private fun openFromMenu(text: String) {
        compose.onAllNodesWithContentDescription("More options").onFirst().performClick()
        compose.onNodeWithText(text).performClick()
    }

    private fun back() {
        compose.onNodeWithContentDescription("Back").performClick()
    }

    /**
     * An SD card taken out or put in while Recording options shows is as it is there on Settings.
     */
    @Test
    fun backFromRecordingOptionsSettingsSaysWhetherTheCardIsThere() {
        graph.settings.settings.value = Settings(recordingPlace = RecordingPlace.SdCard)
        graph.player.storage = RecordingStorage(place = RecordingPlace.SdCard, sdCard = true)
        compose.setContent { RadioHzApp(graph) }
        openFromMenu("Settings")

        item("Recording options").performScrollTo().performClick()
        graph.player.storage = RecordingStorage(place = RecordingPlace.SdCard, available = false)
        back()
        page(Destination.Settings)
        item("Recording options").assert(hasText("Forever · SD card not available · Automatic"))

        item("Recording options").performClick()
        graph.player.storage = RecordingStorage(place = RecordingPlace.SdCard, sdCard = true)
        back()
        page(Destination.Settings)
        item("Recording options").assert(hasText("Forever · SD card · Automatic"))
    }

    /** Back straight after a tap on a switch: the change is made, however slow the device is. */
    @Test
    fun aSwitchTappedJustBeforeBackIsSwitched() {
        val hold = CompletableDeferred<Unit>()
        graph.settings.hold = hold
        compose.setContent { RadioHzApp(graph) }
        openFromMenu("Settings")
        page(Destination.Settings)

        item("Recording").performScrollTo().performClick()
        back()
        compose.waitForIdle()
        compose.onNodeWithTag(Destination.Settings.toString()).assertDoesNotExist()
        assertTrue(graph.settings.settings.value.recording)

        hold.complete(Unit)
        compose.waitForIdle()

        assertFalse(graph.settings.settings.value.recording)
    }

    @Test
    fun thePagesOpenFromTheMenuAndFromEachOther() {
        graph.opensOnStations()
        compose.setContent { RadioHzApp(graph) }

        openFromMenu("Settings")
        page(Destination.Settings)
        item("Appearance").performClick()
        page(Destination.Appearance)
        back()
        item("Language").performClick()
        page(Destination.Language)
        back()
        item("Country").performClick()
        page(Destination.Country)
        back()
        item("Recording options").performScrollTo().performClick()
        page(Destination.RecordingOptions)
        back()
        item("Cast options").performScrollTo().performClick()
        page(Destination.CastOptions)
        back()
        page(Destination.Settings)
        back()
        page(Destination.Stations)

        openFromMenu("Help")
        page(Destination.Help)
        back()

        openFromMenu("About")
        page(Destination.About)
        item("Open-source licences").performClick()
        page(Destination.Licences)
        // The real list the build bundles, read in the background.
        compose.waitUntilExactlyOneExists(hasText("Activity"), timeoutMillis = 5_000)
        // And the real texts.
        item("Apache License 2.0").performClick()
        page(Destination.LicenceText("Apache-2.0"))
        compose.waitUntilAtLeastOneExists(hasText("Apache License Version 2.0", true), 5_000)
        back()
        back()
        item("Licence").performClick()
        page(Destination.LicenceText("MIT"))
        compose.waitUntilAtLeastOneExists(hasText("Permission is hereby granted", true), 5_000)
    }

    /** docs/features/settings-and-menu.md, window sizes. */
    @Test
    @Config(qualifiers = "en-rGB-w1280dp-h800dp-xhdpi")
    fun onAnExpandedWindowSettingsOpensBesideTheNowPlayingPane() {
        graph.player.state.value = SampleData.playing
        compose.setContent { RadioHzApp(graph) }
        compose.onNode(hasClickAction() and hasText("Favourites")).performClick()

        openFromMenu("Settings")

        page(Destination.Settings)
        compose.onNodeWithTag(FrameTags.PANE).assertIsDisplayed()
        compose.onNode(hasClickAction() and hasText("Favourites")).assertIsSelected()
        item("Appearance").performClick()
        page(Destination.Appearance)
        compose.onNodeWithTag(FrameTags.PANE).assertIsDisplayed()
        compose.assertAccessible()

        back()
        item("Recording options").performScrollTo().performClick()
        page(Destination.RecordingOptions)
        compose.onNodeWithTag(FrameTags.PANE).assertIsDisplayed()
        compose.onNode(hasClickAction() and hasText("Favourites")).assertIsSelected()
        compose.assertAccessible()

        back()
        item("Cast options").performScrollTo().performClick()
        page(Destination.CastOptions)
        compose.onNodeWithTag(FrameTags.PANE).assertIsDisplayed()
        compose.onNode(hasClickAction() and hasText("Favourites")).assertIsSelected()
        compose.assertAccessible()
    }
}
