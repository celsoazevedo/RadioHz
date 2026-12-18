package com.celsoazevedo.radiohz.ui.recordings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.components.TEST_CLOCK
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.format.LocalClock
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The Recordings list makes its time formats once and passes them to its rows, as History's lists
 * do, rather than each row making its own. Making them reads the clock, so the clock counts them.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h2000dp")
class RecordingsTimeFormatsTest {
    @get:Rule val compose = createComposeRule()

    /** The test clock, counting each time it is read. */
    private class CountingClock : Clock() {
        var reads = 0

        override fun getZone(): ZoneId = TEST_CLOCK.zone

        override fun withZone(zone: ZoneId): Clock = this

        override fun instant(): Instant = TEST_CLOCK.instant().also { reads++ }
    }

    private fun saved(count: Int) =
        List(count) { SampleData.recordingAac.copy(id = 100L + it, uri = "content://media/$it") }

    @Test
    fun rowsAddedDoNotEachMakeTimeFormats() {
        val graph = TestAppGraph()
        graph.recordingIndex.put(*saved(1).toTypedArray())
        val clock = CountingClock()
        compose.showComponents(logos = graph.logoStore, player = graph.player) {
            CompositionLocalProvider(LocalClock provides clock) {
                RecordingsScreen(
                    viewModel { RecordingsViewModel(graph.recordings, graph.player) },
                    RecordingNavigator(),
                )
            }
        }
        compose.waitUntil { rows() == 1 }
        val before = clock.reads

        graph.recordingIndex.put(*saved(ADDED + 1).drop(1).toTypedArray())
        compose.waitUntil { rows() == ADDED + 1 }

        val reads = clock.reads - before
        assertTrue("$reads reads of the clock for $ADDED rows added", reads < ADDED)
    }

    /** The saved recordings' rows shown. */
    private fun rows() =
        compose.onAllNodesWithText("Today, 16:30 · 32:10 · 23MB").fetchSemanticsNodes().size

    private companion object {
        const val ADDED = 8
    }
}
