package com.celsoazevedo.radiohz.ui.recordings

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.PHONE_VOLUME
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.screenReaderStops
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * docs/features/recordings.md, recordings on storage that is not there, and the storage card: the
 * place recordings go to, its free space or that it is not there; a recording on storage that is
 * not there is kept, dimmed, says which storage is missing, cannot be played or shared, says what
 * to connect, and can be deleted.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class RecordingsStorageTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val card = SampleData.recordingOnSdCard
    private val snackbars = SnackbarHostState()

    private fun show(storage: RecordingStorage) {
        graph.recordingIndex.put(card)
        graph.player.storage = storage
        graph.player.progress.value = SampleData.recordingProgress
        compose.showRecordings(graph, snackbars = snackbars)
    }

    private fun text(text: String) = compose.onNodeWithText(text)

    @Test
    fun theCardNamesTheSdCardAndItsFreeSpace() {
        show(onSdCard(available = true))

        text("SD card · Music/RadioHz").assertIsDisplayed()
        text("7 GB free").assertIsDisplayed()
        text("Yesterday, 18:30 · 45:00 · 43MB").assertIsDisplayed()
        text("SD card · Music/RadioHz").performClick()
        compose.waitForIdle()

        val view = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, view.action)
        assertEquals(
            Uri.parse(
                "content://com.android.externalstorage.documents/document/" +
                    "1A2B-3C4D%3AMusic%2FRadioHz",
            ),
            view.data,
        )
    }

    @Test
    fun theCardSaysTheStorageIsNotAvailable() {
        show(onSdCard(available = false))

        text("SD card · Music/RadioHz").assertIsDisplayed()
        text("Not available").assertIsDisplayed()
        assertTrue(
            compose
                .screenReaderStops()
                .contains(
                    "SD card · Music/RadioHz, Not available [button] {click: Open the folder}",
                ),
        )
        compose.assertAccessible()
    }

    @Test
    fun aChosenFolderIsNamedOnTheCard() {
        show(
            RecordingStorage(
                place = RecordingPlace.Folder,
                folderName = "Radio",
                freeBytes = 3_000_000_000,
            ),
        )

        text("Radio").assertIsDisplayed()
        text("3 GB free").assertIsDisplayed()
    }

    @Test
    fun aRecordingOnAMissingSdCardSaysSoAndTappingItSaysWhatToConnect() {
        show(onSdCard(available = false))

        text("Yesterday, 18:30 · SD card not available").assertIsDisplayed()
        text("Yesterday, 18:30 · SD card not available").performClick()
        compose.waitForIdle()

        assertEquals(
            "Insert the SD card to play this recording.",
            snackbars.currentSnackbarData?.visuals?.message,
        )
        compose.onNodeWithContentDescription("Position").assertDoesNotExist()
        assertFalse(graph.player.commands.any { it is Command.PlayRecording })
        compose.assertAccessible()
    }

    /** With no file to share or open, its menu holds Details and Delete alone. */
    @Test
    fun aRecordingOnAMissingSdCardHasDetailsAndDeleteAlone() {
        show(onSdCard(available = false))

        compose
            .onNodeWithContentDescription(
                "More options for the recording of ${card.station.name} from Yesterday, 18:30",
            )
            .performClick()
        compose.waitForIdle()

        text("Share").assertDoesNotExist()
        text("Open with another app").assertDoesNotExist()
        text("Details").assertIsDisplayed()
        text("Delete").assertIsDisplayed()
    }

    @Test
    fun eachStorageMissingIsNamed() {
        graph.recordingIndex.put(
            card.copy(id = 5, place = RecordingPlace.UsbDrive),
            card.copy(
                id = 6,
                place = RecordingPlace.Folder,
                startedAt = card.startedAt.minusSeconds(60),
            ),
        )
        show(onSdCard(available = false))

        text("Yesterday, 18:30 · USB drive not available").assertIsDisplayed()
        text("Yesterday, 18:29 · Storage not available").assertIsDisplayed()
        text("Yesterday, 18:29 · Storage not available").performClick()
        compose.waitForIdle()
        assertEquals(
            "Connect the storage this recording is on to play it.",
            snackbars.currentSnackbarData?.visuals?.message,
        )
    }

    @Test
    fun aRecordingOnStorageThatIsThereAgainIsAsAnyOther() {
        show(onSdCard(available = true))

        text("Yesterday, 18:30 · 45:00 · 43MB").performClick()
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Position").assertIsDisplayed()
    }

    private fun onSdCard(available: Boolean) =
        RecordingStorage(
            place = RecordingPlace.SdCard,
            available = available,
            freeBytes = if (available) 7_000_000_000 else null,
            volumes =
                if (available) setOf(PHONE_VOLUME, SampleData.SD_CARD_VOLUME)
                else setOf(PHONE_VOLUME),
            sdCard = available,
            folderDocument = if (available) "1A2B-3C4D:Music/RadioHz" else null,
        )
}
