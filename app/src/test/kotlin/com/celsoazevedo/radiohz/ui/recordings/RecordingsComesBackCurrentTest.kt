package com.celsoazevedo.radiohz.ui.recordings

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.history.hasTab
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The Recordings tab coming back while History shows (docs/features/history.md, changing tab;
 * docs/features/recordings.md, what it shows): once it has shown, its list and the free space read
 * with it are kept current while another of History's tabs shows, so that it comes back showing
 * what changed while it was away from its first frame, never what it showed when it was left, and
 * never loading.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class RecordingsComesBackCurrentTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    /** Lets [millis] pass on the main thread, where view models wait, and on the frame clock. */
    private fun pass(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        compose.mainClock.advanceTimeBy(millis)
        compose.waitForIdle()
    }

    private fun shows(matcher: SemanticsMatcher) =
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun recordingsComesBackShowingTheRecordingStoppedAndTheFreeSpaceWhileTracksShowed() {
        compose.setContent { RadioHzApp(graph) }
        compose.onNode(hasClickAction() and hasText("History")).performClick()
        compose.onNode(hasTab("Recordings")).performClick()
        compose.waitForIdle()
        assertTrue("Recordings shows the free space", shows(OLD_SPACE))
        assertTrue("Recordings shows the recording in progress", shows(IN_PROGRESS))
        compose.onNode(hasTab("Tracks")).performClick()
        compose.waitForIdle()
        assertFalse("Recordings is still composed under Tracks", shows(RECORDINGS))

        pass(AWAY_MILLIS)
        // The recording stops, and the free space is read again with the list that changed.
        graph.player.freeSpace = 40_000_000_000
        runBlocking {
            val recording = SampleData.recordingInProgress
            graph.recordingIndex.update(
                recording.id,
                recording.duration,
                recording.sizeBytes,
                recording.uri,
                "recording.mp3",
                inProgress = false,
            )
        }
        pass(AWAY_MILLIS)

        compose.mainClock.autoAdvance = false
        compose.onNode(hasTab("Recordings")).performClick()
        var drawn = 0
        repeat(MOVE_FRAMES) { index ->
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            if (!shows(RECORDINGS)) return@repeat
            drawn++
            val frame = "on frame ${index + 1}"
            if (shows(LOADING)) fail("Recordings came back loading, $frame")
            if (shows(OLD_SPACE)) {
                fail("Recordings came back showing the free space it left, $frame")
            }
            if (shows(IN_PROGRESS)) {
                fail("Recordings came back showing the recording stopped while away, $frame")
            }
            if (!shows(NEW_SPACE)) {
                fail("Recordings came back without the free space read while away, $frame")
            }
        }
        compose.mainClock.autoAdvance = true
        assertTrue("Recordings was never drawn", drawn > 0)
    }

    private companion object {
        /** Longer than a page's state is read once nothing shows it (5 seconds). */
        const val AWAY_MILLIS = 6_000L

        /** The frames of a change of tab, and some to spare: 800 ms. */
        const val MOVE_FRAMES = 50

        val OLD_SPACE = hasText("41 GB free")
        val NEW_SPACE = hasText("40 GB free")
        val IN_PROGRESS = hasText("Recording · 12:48")
        val LOADING = hasContentDescription("Loading")

        /** What only the Recordings tab draws, in any of the states it can come back in. */
        val RECORDINGS =
            hasText("Saved") or LOADING or hasText(" GB free", substring = true) or IN_PROGRESS
    }
}
