package com.celsoazevedo.radiohz.ui.recordings

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.SourceFormat
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.util.Locale
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The Recordings tab's key screens (docs/testing.md, screenshots): each state on a phone in light,
 * a recording's menu among them; the list in dark, at 200% text and right to left; the inline
 * player in pure black and at 200% text; a recording's details in light, dark, at 200% text and
 * right to left, and a converted one's in light. The tab is the same list at every window size, but
 * beside the Now playing pane, which is its player: that is recorded with a recording playing, at
 * the width of the page beside the pane. It is shown alone, as History shows it under its tabs.
 * Times are 24-hour (en-GB).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class RecordingsScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()

    private fun show(style: SchemeStyle = SchemeStyle.Light) {
        graph.player.progress.value = SampleData.recordingProgress
        compose.showRecordings(graph, style)
    }

    private fun capture(name: String) {
        compose.onRoot().captureRoboImage("recordings/$name.png")
        compose.assertNoTextCutOff()
    }

    /**
     * Shows the list in [style] with the Arabic-named AAC recording open and loaded, 16:42 in. Its
     * playing ended the recording in progress, so that row is gone.
     */
    private fun showInlinePlayer(style: SchemeStyle = SchemeStyle.Light) {
        runBlocking { graph.recordingIndex.remove(SampleData.recordingInProgress.id) }
        compose.showRecordings(graph, style)
        graph.player.state.value = SampleData.playingRecording
        graph.player.progress.value = PlayerProgress(position = 16.minutes + 42.seconds)
        compose.onNodeWithText("Today, 16:30 · 32:10 · 23MB").performClick()
        compose.waitForIdle()
    }

    @Test
    fun list() {
        show()
        capture("list")
    }

    @Test
    fun inlinePlayer() {
        showInlinePlayer()
        capture("inline_player")
    }

    /** Beside the pane, the recording playing is marked as playing, with no player of its own. */
    @Test
    @Config(qualifiers = "en-rGB-w800dp-h800dp-mdpi")
    fun playingBesideThePane() {
        runBlocking { graph.recordingIndex.remove(SampleData.recordingInProgress.id) }
        graph.player.state.value = SampleData.playingRecording
        graph.player.progress.value = PlayerProgress(position = 16.minutes + 42.seconds)
        compose.showRecordings(
            graph,
            layout = WindowLayout(width = WidthClass.Expanded, large = true),
        )
        capture("playing_beside_pane")
    }

    @Test
    fun loading() {
        graph.recordingIndex.reads.value = Reads.Hang
        show()
        capture("loading")
    }

    @Test
    fun empty() {
        compose.showRecordings(TestAppGraph())
        capture("empty")
    }

    @Test
    fun error() {
        graph.recordingIndex.reads.value = Reads.Fail
        show()
        capture("error")
    }

    /** Opens the Arabic-named AAC recording's menu. */
    private fun openMenu() {
        val name = isolated(SampleData.rightToLeft.name, Locale.UK)
        compose
            .onNodeWithContentDescription(
                "More options for the recording of $name from Today, 16:30",
            )
            .performClick()
        compose.waitForIdle()
    }

    /** A saved recording's menu, open over the list. */
    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun menu() {
        show()
        openMenu()
        captureScreenRoboImage("recordings/menu.png")
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun deleteQuestion() {
        show()
        openMenu()
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        captureScreenRoboImage("recordings/delete.png")
    }

    /** A recording's details, the MP3 one, whose file gives its sample rate and channels. */
    private fun captureDetails(name: String, style: SchemeStyle = SchemeStyle.Light) {
        compose.showRecordingDetails(graph, SampleData.recordingLongName.id, style = style)
        compose.awaitRecordingDetails(audio = true)
        capture(name)
    }

    @Test fun details() = captureDetails("details")

    @Test fun detailsDark() = captureDetails("details_dark", SchemeStyle.Dark)

    @Test @Config(fontScale = 2f) fun detailsLargeText() = captureDetails("details_200")

    @Test @Config(qualifiers = "+ldrtl") fun detailsRightToLeft() = captureDetails("details_rtl")

    /** The MP3 one's details as a recording converted to Opus from AAC, which says so. */
    @Test
    fun detailsConverted() {
        val converted =
            SampleData.recordingLongName.copy(
                format = RecordingFormat.Opus,
                fileName = "recording-1001.opus",
                convertedFrom = SourceFormat.Aac,
            )
        runBlocking { graph.recordingIndex.remove(converted.id) }
        graph.recordingIndex.put(converted)
        captureDetails("details_converted")
    }

    @Test
    fun listDark() {
        show(SchemeStyle.Dark)
        capture("list_dark")
    }

    @Test
    fun inlinePlayerPureBlack() {
        showInlinePlayer(SchemeStyle.Black)
        capture("inline_player_black")
    }

    @Test
    @Config(fontScale = 2f)
    fun listLargeText() {
        show()
        capture("list_200")
    }

    /** The slider and the buttons keep their size; the times under the slider grow. */
    @Test
    @Config(fontScale = 2f)
    fun inlinePlayerLargeText() {
        showInlinePlayer()
        capture("inline_player_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun listRightToLeft() {
        show()
        capture("list_rtl")
    }

    /**
     * The SD card chosen and taken out: the card says it is not available, and the recording on it
     * is dimmed and says so.
     */
    @Test
    fun storageNotAvailable() {
        graph.recordingIndex.put(SampleData.recordingOnSdCard)
        graph.player.storage =
            RecordingStorage(
                place = RecordingPlace.SdCard,
                available = false,
                folderDocument = null,
            )
        show()
        capture("storage_not_available")
    }
}
