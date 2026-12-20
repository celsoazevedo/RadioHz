package com.celsoazevedo.radiohz.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.components.showComponents
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The player's menu, open, checked in full for accessibility at both text sizes: for a live
 * station, with Station details and Edit station, and for a saved recording, with Recording
 * details.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class NowPlayingMenusTest {
    @get:Rule val compose = createComposeRule()

    /**
     * Opens the menu with Station details and Edit station, or with [recording], Recording details.
     */
    private fun showPlayerMenu(recording: Boolean = false) {
        compose.showComponents {
            Box {
                PlayerMenu(
                    if (recording) PlayerItem.SavedRecording(SampleData.recordingAac)
                    else PlayerItem.LiveStation(SampleData.harbourJazz),
                    remember { mutableStateOf(false) },
                    RecordingNavigator(),
                )
            }
        }
        compose.onNodeWithContentDescription("More options for Now playing").performClick()
        compose.onNodeWithText("Visit website").assertIsDisplayed()
        compose
            .onNodeWithText(if (recording) "Recording details" else "Station details")
            .assertIsDisplayed()
        if (recording) {
            compose.onNodeWithText("Edit station").assertDoesNotExist()
        } else {
            compose.onNodeWithText("Edit station").assertIsDisplayed()
        }
    }

    @Test
    fun thePlayerMenuIsAccessible() {
        showPlayerMenu()
        compose.assertAccessible()
    }

    @Test
    @Config(fontScale = 2f)
    fun thePlayerMenuIsAccessibleAtLargeText() {
        showPlayerMenu()
        compose.assertAccessible()
    }

    @Test
    fun aSavedRecordingsMenuIsAccessible() {
        showPlayerMenu(recording = true)
        compose.assertAccessible()
    }

    @Test
    @Config(fontScale = 2f)
    fun aSavedRecordingsMenuIsAccessibleAtLargeText() {
        showPlayerMenu(recording = true)
        compose.assertAccessible()
    }
}
