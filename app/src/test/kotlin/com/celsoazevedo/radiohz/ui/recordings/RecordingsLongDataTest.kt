package com.celsoazevedo.radiohz.ui.recordings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.ui.components.TEST_CLOCK
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.format.LocalClock
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The Recordings tab with the most a phone may hold: thousands of recordings, recordings of many
 * hours, and numbers in a locale with its own digits. Guarded by counts, not by time.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp")
class RecordingsLongDataTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph()

    /**
     * [count] saved recordings of 13 hours each, an hour apart, newest first from SampleData.NOW.
     */
    private fun saved(count: Int): List<Recording> =
        List(count) {
            SampleData.recordingLongName.copy(
                id = 100L + it,
                startedAt = SampleData.NOW.minusSeconds(3600L * (it + 1)),
                duration = 13.hours,
                sizeBytes = 187_200_000,
                uri = "content://media/external/audio/media/${100 + it}",
            )
        }

    /** The test clock, counting each time it is read. */
    private class CountingClock : Clock() {
        var reads = 0

        override fun getZone(): ZoneId = TEST_CLOCK.zone

        override fun withZone(zone: ZoneId): Clock = this

        override fun instant(): Instant = TEST_CLOCK.instant().also { reads++ }
    }

    private val rows = hasContentDescription("More options for the recording of", substring = true)

    @Test
    fun thousandsOfRecordingsComposeOnlyTheRowsShownAndScrollToTheEnd() {
        graph.recordingIndex.put(SampleData.recordingInProgress, *saved(5_000).toTypedArray())
        graph.player.progress.value = SampleData.recordingProgress
        compose.showRecordings(graph)

        val composed = compose.onAllNodes(rows, useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("${composed.size} rows composed", composed.size in 1..20)

        // The total card, the recording in progress, "Saved", then the 5,000 rows.
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(5_002)
        compose.onNodeWithText("Tue 12 May, 10:30 · 13:00:00 · 187MB").assertIsDisplayed()
        val after = compose.onAllNodes(rows, useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("${after.size} rows composed", after.size in 1..20)
    }

    @Test
    fun theTotalOfThousandsOfLongRecordingsReadsInHoursAndGigabytes() {
        graph.recordingIndex.put(SampleData.recordingInProgress, *saved(5_000).toTypedArray())
        graph.player.progress.value = SampleData.recordingProgress
        compose.showRecordings(graph)

        // 5,000 recordings of 187.2 MB and 13 hours, and the one in progress, 12.3 MB and 12:48.
        compose.onNodeWithText("936,012 GB").assertDoesNotExist()
        compose.onNodeWithText("936 GB").assertIsDisplayed()
        compose.onNodeWithText("5,001 files · 65,000\u00A0hrs, 12\u00A0mins").assertIsDisplayed()
    }

    @Test
    fun aRecordingOfManyHoursReadsItsPositionInHours() {
        val long = saved(1).single()
        graph.recordingIndex.put(long)
        graph.player.state.value =
            PlayerState(item = PlayerItem.SavedRecording(long), status = PlayerStatus.Playing)
        compose.showRecordings(graph)
        graph.player.progress.value = PlayerProgress(position = 12.hours + 34.minutes + 56.seconds)

        compose.onNodeWithText("Today, 17:30 · 13:00:00 · 187MB").performClick()

        compose
            .onNodeWithContentDescription("Position")
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    "12:34:56 of 13:00:00",
                ),
            )
    }

    @Test
    fun theTicksOfARecordingAndOfPlaybackDoNotRedrawTheList() {
        graph.recordingIndex.put(SampleData.recordingInProgress, *saved(50).toTypedArray())
        graph.player.state.value =
            PlayerState(
                item = PlayerItem.SavedRecording(saved(1).single()),
                status = PlayerStatus.Playing,
            )
        val clock = CountingClock()
        compose.showComponents(logos = graph.logoStore, player = graph.player) {
            CompositionLocalProvider(LocalClock provides clock) {
                RecordingsScreen(
                    viewModel { RecordingsViewModel(graph.recordings, graph.player) },
                    RecordingNavigator(),
                )
            }
        }
        compose.onNodeWithText("Today, 17:30 · 13:00:00 · 187MB").performClick()
        compose.waitForIdle()
        val before = clock.reads

        // A minute of ticks: the recording's count once a second, the position four times.
        repeat(60) { second ->
            graph.player.progress.value =
                PlayerProgress(
                    position = second.seconds,
                    recorded = 13.minutes + second.seconds,
                    recordedBytes = 12_300_000L + second * 16_000L,
                )
            compose.waitForIdle()
        }

        compose.onNodeWithText("Recording · 13:59").assertIsDisplayed()
        // The list makes its time formats, reading the clock, each time it is drawn again.
        assertEquals(before, clock.reads)
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h891dp")
    fun numbersAndTimesUseTheLocalesDigits() {
        graph.recordingIndex.put(SampleData.recordingAac)
        graph.player.state.value = SampleData.playingRecording
        compose.showRecordings(graph)
        graph.player.progress.value = PlayerProgress(position = 16.minutes + 42.seconds)

        compose.onNodeWithText("٢٣٫٢", substring = true).assertIsDisplayed()
        val started = string(R.string.day_and_time, string(R.string.day_today), "٤:٣٠ م")
        compose
            .onNodeWithText(
                string(R.string.recordings_when_length, started, "٣٢:١٠"),
                substring = true,
            )
            .performClick()
        compose
            .onNodeWithContentDescription(string(R.string.recording_position))
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    string(R.string.recording_position_of, "١٦:٤٢", "٣٢:١٠"),
                ),
            )
    }
}
