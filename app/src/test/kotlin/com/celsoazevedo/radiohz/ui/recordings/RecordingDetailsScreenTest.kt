package com.celsoazevedo.radiohz.ui.recordings

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.SourceFormat
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.ui.format.isolated
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A recording's details page (docs/features/recordings.md, a recording's details): its groups and
 * rows, the file's sample rate and channels, a recording on storage that is not there or still in
 * progress, the place of a chosen folder, Delete, the page closing, and its states. The clock is at
 * [SampleData.NOW] in UTC.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class RecordingDetailsScreenTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()
    private val navigator = RecordingNavigator()
    private val snackbars = SnackbarHostState()

    /** Shows the details of [recordingId], whose file gives [audio], as the real reader would. */
    private fun show(
        recordingId: Long = SampleData.recordingLongName.id,
        audio: AudioDetails? = AudioDetails(44_100, 2),
        player: RadioPlayer = graph.player,
    ) {
        compose.showRecordingDetails(
            graph,
            recordingId,
            navigator,
            player = player,
            snackbars = snackbars,
            audio = audio,
        )
        if (graph.recordingIndex.reads.value == Reads.Answer) {
            compose.awaitRecordingDetails(audio = false)
        }
    }

    /**
     * The row labelled [label], with its [value], scrolled into view once it shows: sample rate and
     * channels come from the file, read on another thread.
     */
    private fun row(label: String, value: String): SemanticsNodeInteraction {
        val matcher = hasText(label) and hasText(value)
        compose.waitUntil(5_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasScrollAction()).performScrollToNode(matcher)
        return compose.onNode(matcher)
    }

    @Test
    fun theRecordingShowsInGroupsUnderItsTitle() {
        show()
        val recording = SampleData.recordingLongName

        compose.onNodeWithText("Recording details").assertIsDisplayed()
        row("Station", recording.station.name).assertIsDisplayed()
        row("Recorded", "Thu 3 Dec, 18:30").assertIsDisplayed()
        row("Length", "2:13:02").assertIsDisplayed()
        row("Size", "191MB").assertIsDisplayed()
        row("Status", "Finished").assertIsDisplayed()
        row("Format", "MP3").assertIsDisplayed()
        row("Average bitrate", "191 kbps").assertIsDisplayed()
        row("Sample rate", "44.1 kHz").assertIsDisplayed()
        row("Channels", "Stereo").assertIsDisplayed()
        row("File name", "recording-1001.mp3").assertIsDisplayed()
        row("Saved in", "On this device · Music/RadioHz").assertIsDisplayed()
        compose.onNodeWithText("Delete").performScrollTo().assertIsDisplayed()
        compose.assertAccessible()
    }

    /** Each row reads as one item, label then value; Audio and File are headings. */
    @Test
    fun eachRowReadsAsOneItemUnderItsGroupsHeading() {
        show()

        val stops = compose.screenReaderStops()
        val audio = stops.indexOf("Audio [heading]")
        val file = stops.indexOf("File [heading]")
        assertTrue(stops.joinToString("\n"), audio in 0 until file)
        assertTrue(stops.indexOf("Size, 191MB") in 0 until audio)
        assertTrue(stops.indexOf("Format, MP3") in audio until file)
        assertTrue(stops.indexOf("File name, recording-1001.mp3") > file)
    }

    @Test
    fun oneChannelIsMonoAndMoreThanTwoAreCounted() {
        show(audio = AudioDetails(22_050, 1))
        row("Sample rate", "22.05 kHz").assertIsDisplayed()
        row("Channels", "Mono").assertIsDisplayed()
    }

    @Test
    fun sixChannelsAreCounted() {
        show(audio = AudioDetails(48_000, 6))
        row("Sample rate", "48 kHz").assertIsDisplayed()
        row("Channels", "6 channels").assertIsDisplayed()
    }

    /** No audio from the file, as for AAC or a file that cannot be read: the rows are left out. */
    @Test
    fun withNoAudioReadSampleRateAndChannelsAreLeftOut() {
        show(SampleData.recordingAac.id, audio = null)

        row("Format", "AAC").assertIsDisplayed()
        row("Average bitrate", "96 kbps").assertIsDisplayed()
        compose.onNodeWithText("Sample rate").assertDoesNotExist()
        compose.onNodeWithText("Channels").assertDoesNotExist()
    }

    /** Under Saved in, which storage is missing; no audio, as the file is not there to read. */
    @Test
    fun aRecordingOnStorageThatIsNotThereSaysWhichIsMissing() {
        graph.recordingIndex.put(SampleData.recordingOnSdCard)
        show(SampleData.recordingOnSdCard.id)

        row("Saved in", "SD card · Music/RadioHz").assertIsDisplayed()
        compose.onNode(hasText("SD card not available") and hasText("Saved in")).assertIsDisplayed()
        compose.onNodeWithText("Sample rate").assertDoesNotExist()
        compose.assertAccessible()
    }

    /** [SampleData.recordingLongName] as a recording converted to Opus from [source]. */
    private fun showConverted(source: SourceFormat) {
        val converted =
            SampleData.recordingLongName.copy(
                format = RecordingFormat.Opus,
                fileName = "recording-1001.opus",
                convertedFrom = source,
            )
        runBlocking { graph.recordingIndex.remove(converted.id) }
        graph.recordingIndex.put(converted)
        show(converted.id)
    }

    /**
     * Under the format, what a converted recording was converted from, by the name the player gives
     * that format, read with the row.
     */
    @Test
    fun aConvertedRecordingSaysWhatItWasConvertedFrom() {
        showConverted(SourceFormat.AacPlus)

        row("Format", "Opus").assert(hasText("Converted from AAC+")).assertIsDisplayed()
        val stops = compose.screenReaderStops()
        assertTrue(stops.joinToString("\n"), "Format, Opus, Converted from AAC+" in stops)
        compose.assertAccessible()
    }

    @Test
    fun oneConvertedFromAFormatWithNoNameSaysAnother() {
        showConverted(SourceFormat.Other)

        row("Format", "Opus").assert(hasText("Converted from another format")).assertIsDisplayed()
    }

    /** A copy, and one made before the app kept it, say nothing of a conversion. */
    @Test
    fun aCopySaysNothingOfAConversion() {
        show()

        row("Format", "MP3").assertIsDisplayed()
        compose.onNodeWithText("Converted", substring = true).assertDoesNotExist()
    }

    /** One left in progress has no Delete: Stop comes first. */
    @Test
    fun aRecordingInProgressHasNoDelete() {
        show(SampleData.recordingInProgress.id)

        row("Status", "In progress").assertIsDisplayed()
        compose.onNodeWithText("Sample rate").assertDoesNotExist()
        compose.onNodeWithText("Delete").assertDoesNotExist()
    }

    @Test
    fun aChosenFolderShowsItsPathOnItsStorage() {
        val shows =
            SampleData.recordingLongName.copy(
                place = RecordingPlace.Folder,
                uri =
                    "content://com.android.externalstorage.documents/tree/primary%3AMusic" +
                        "/document/primary%3AMusic%2FShows%2F20261206-2114_KEXP.opus",
            )
        runBlocking { graph.recordingIndex.remove(shows.id) }
        graph.recordingIndex.put(shows)
        show()

        row("Saved in", "Music/Shows").assertIsDisplayed()
    }

    @Test
    fun aChosenFolderWhosePathCannotBeToldIsNamedSo() {
        val unknown = SampleData.recordingLongName.copy(place = RecordingPlace.Folder)
        runBlocking { graph.recordingIndex.remove(unknown.id) }
        graph.recordingIndex.put(unknown)
        show()

        row("Saved in", "A folder you chose").assertIsDisplayed()
    }

    // Delete

    @Test
    fun deleteAsksThenDeletesAndReturnsSayingSo() {
        show()
        val name = isolated(SampleData.longName.name, Locale.UK)

        compose.onNodeWithText("Delete").performScrollTo().performClick()
        compose.onNodeWithText("Delete this recording?").assertIsDisplayed()
        compose
            .onNodeWithText(
                "The recording of $name from Thu 3 Dec, 18:30 will be deleted from this " +
                    "device. This cannot be undone.",
            )
            .assertIsDisplayed()
        compose.assertAccessible()
        compose.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
        compose.waitForIdle()

        assertEquals(
            listOf(Command.DeleteRecording(SampleData.recordingLongName.id)),
            graph.player.commands,
        )
        assertEquals(listOf(RecordingNavigator.BACK), navigator.calls)
        compose.onNodeWithText("Recording deleted").assertIsDisplayed()
    }

    @Test
    fun cancelDeletesNothing() {
        show()

        compose.onNodeWithText("Delete").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Delete this recording?").assertDoesNotExist()
        assertEquals(emptyList<Command>(), graph.player.commands)
        assertEquals(emptyList<Any>(), navigator.calls)
    }

    @Test
    fun aDeleteThatFailsSaysSoAndThePageStays() {
        val failing =
            object : RadioPlayer by graph.player {
                override suspend fun deleteRecording(recordingId: Long) = throw IOException()
            }
        show(player = failing)

        compose.onNodeWithText("Delete").performScrollTo().performClick()
        compose.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Could not make the change. Please try again.").assertIsDisplayed()
        assertEquals(emptyList<Any>(), navigator.calls)
    }

    /**
     * A recording gone otherwise, as after Settings' Delete recordings: the page closes silently.
     */
    @Test
    fun aRecordingGoneOtherwiseClosesThePageSayingNothing() {
        show()

        runBlocking { graph.recordingIndex.remove(SampleData.recordingLongName.id) }
        compose.waitForIdle()

        assertEquals(listOf(RecordingNavigator.BACK), navigator.calls)
        compose.onNodeWithText("Recording deleted").assertDoesNotExist()
    }

    // States and Back

    @Test
    fun anIndexThatCannotBeReadSaysSoWithRetry() {
        graph.recordingIndex.reads.value = Reads.Fail
        show()

        compose.onNodeWithText("Could not read your recordings").assertIsDisplayed()
        graph.recordingIndex.reads.value = Reads.Answer
        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()

        row("File name", "recording-1001.mp3").assertIsDisplayed()
    }

    @Test
    fun whileTheIndexIsReadNothingShowsUnderTheTitle() {
        graph.recordingIndex.reads.value = Reads.Hang
        show()

        compose.onNodeWithText("Recording details").assertIsDisplayed()
        compose.onNodeWithText("Station").assertDoesNotExist()
    }

    @Test
    fun backReturnsToRecordings() {
        show()

        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf(RecordingNavigator.BACK), navigator.calls)
    }

    @Test
    @Config(fontScale = 2f)
    fun atLargeTextEveryValueShowsWhole() {
        show()

        row("Saved in", "On this device · Music/RadioHz").assertIsDisplayed()
        compose.assertAccessible()
    }
}
