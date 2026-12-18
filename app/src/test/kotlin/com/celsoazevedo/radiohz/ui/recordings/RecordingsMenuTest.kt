package com.celsoazevedo.radiohz.ui.recordings

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A saved recording's menu (docs/features/recordings.md, actions), open: its items, each closing
 * the menu as it acts, those of a recording whose storage is not there and of one in progress,
 * checked in full for accessibility at both text sizes.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class RecordingsMenuTest {
    @get:Rule val compose = createComposeRule()

    private val chosen = mutableListOf<String>()

    private fun showMenu(
        recording: Recording = SampleData.recordingAac,
        reachable: Boolean = true,
    ) {
        compose.showComponents {
            Box {
                RecordingMenu(
                    recording,
                    rememberTimeFormats(),
                    reachable = reachable,
                    onShare = { chosen += "share" },
                    onOpenWith = { chosen += "open with" },
                    onDetails = { chosen += "details" },
                    onDelete = { chosen += "delete" },
                )
            }
        }
        openMenu(recording)
        compose.onNodeWithText("Details").assertIsDisplayed()
    }

    @Test
    fun theMenuIsAccessible() {
        showMenu()
        compose.assertAccessible()
    }

    @Test
    @Config(fontScale = 2f)
    fun theMenuIsAccessibleAtLargeText() {
        showMenu()
        compose.assertAccessible()
    }

    /** Share, Open with another app and Details, then Delete in a section of its own. */
    @Test
    fun theMenuHoldsShareOpenWithDetailsThenDelete() {
        showMenu()

        val tops =
            listOf("Share", "Open with another app", "Details", "Delete").map {
                compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.top
            }
        assertEquals(tops.sorted(), tops)
    }

    @Test
    fun eachItemClosesTheMenuAndActs() {
        showMenu()
        for (item in listOf("Share", "Open with another app", "Details", "Delete")) {
            compose.onNodeWithText(item).performClick()
            compose.onNodeWithText("Details").assertDoesNotExist()
            if (item != "Delete") openMenu(SampleData.recordingAac)
        }

        assertEquals(listOf("share", "open with", "details", "delete"), chosen)
    }

    /** A recording whose storage is not there has no file to share or open. */
    @Test
    fun aRecordingNotThereHasDetailsAndDeleteAlone() {
        showMenu(SampleData.recordingOnSdCard, reachable = false)

        compose.onNodeWithText("Share").assertDoesNotExist()
        compose.onNodeWithText("Open with another app").assertDoesNotExist()
        compose.onNodeWithText("Delete").assertIsDisplayed()
        compose.assertAccessible()
    }

    /** The recording in progress, as one left on storage that went, cannot be deleted. */
    @Test
    fun aRecordingInProgressHasNoDelete() {
        showMenu(SampleData.recordingInProgress.copy(volume = SampleData.SD_CARD_VOLUME), false)

        compose.onNodeWithText("Delete").assertDoesNotExist()
        compose.onNodeWithText("Details").performClick()

        assertEquals(listOf("details"), chosen)
    }

    private fun openMenu(recording: Recording) {
        val name = isolated(recording.station.name, Locale.UK)
        val time = startLabel(recording)
        compose
            .onNodeWithContentDescription("More options for the recording of $name from $time")
            .performClick()
        compose.waitForIdle()
    }

    /** When [recording] started, as the label gives it, with the clock at SampleData.NOW. */
    private fun startLabel(recording: Recording): String =
        when (recording) {
            SampleData.recordingAac -> "Today, 16:30"
            SampleData.recordingOnSdCard -> "Yesterday, 18:30"
            else -> "Today, 18:17"
        }
}
