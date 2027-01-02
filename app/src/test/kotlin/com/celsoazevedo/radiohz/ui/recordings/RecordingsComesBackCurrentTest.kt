package com.celsoazevedo.radiohz.ui.recordings

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.playback.PHONE_VOLUME
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.components.TEST_CLOCK
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.history.hasTab
import com.celsoazevedo.radiohz.ui.settings.leaveTheAppAndComeBack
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
 * never loading. The storage is read again as it comes to the front, from another tab, page or app,
 * as the place chosen or the storage there may have changed with the list as it was.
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

    /**
     * The place chosen in Recording options, opened over the tab, is the folder card's on return.
     */
    @Test
    fun theFolderCardNamesThePlaceChosenInRecordingOptions() {
        graph.player.storage = RecordingStorage(sdCard = true)
        openRecordings()
        compose.onNodeWithText("Music/RadioHz").assertIsDisplayed()

        openSettings()
        item("Recording options").performScrollTo().performClick()
        item("Save recordings to").performClick()
        compose.onNode(hasText("SD card") and hasAnyAncestor(isDialog())).performClick()
        graph.player.storage = CARD_IN
        back()
        back()

        compose.onNodeWithText("SD card · Music/RadioHz").assertIsDisplayed()
        compose.onNodeWithText("7GB free").assertIsDisplayed()
    }

    @Test
    fun aCardTakenOutOrPutInWhileAnotherPageShowsIsAsItIsThere() = aCardSwapped { meanwhile ->
        openSettings()
        meanwhile()
        back()
    }

    @Test
    fun aCardTakenOutOrPutInWhileAnotherTabShowsIsAsItIsThere() = aCardSwapped { meanwhile ->
        compose.onNode(hasTab("Tracks")).performClick()
        compose.waitForIdle()
        meanwhile()
        compose.onNode(hasTab("Recordings")).performClick()
    }

    @Test
    fun aCardTakenOutOrPutInWhileAnotherAppShowsIsAsItIsThere() =
        aCardSwapped(compose::leaveTheAppAndComeBack)

    /**
     * The folder card and the row of a recording on the SD card say whether the card is there,
     * after it is taken out, and then put back, while the tab is [away] from the front.
     */
    private fun aCardSwapped(away: (meanwhile: () -> Unit) -> Unit) {
        graph.recordingIndex.put(SampleData.recordingOnSdCard)
        graph.player.storage = CARD_IN
        openRecordings()
        compose.onNodeWithText("7GB free").assertIsDisplayed()
        compose.onNodeWithText("Yesterday, 18:30 · 45:00 · 43MB").assertExists()

        away { graph.player.storage = CARD_OUT }
        compose.waitForIdle()
        compose.onNodeWithText("Not available").assertIsDisplayed()
        compose.onNodeWithText("Yesterday, 18:30 · SD card not available").assertExists()

        away { graph.player.storage = CARD_IN }
        compose.waitForIdle()
        compose.onNodeWithText("7GB free").assertIsDisplayed()
        compose.onNodeWithText("Yesterday, 18:30 · 45:00 · 43MB").assertExists()
    }

    /**
     * The logo of a recording on the card is as bright as before once the card is back, also in a
     * row that was not placed meanwhile, as the list leaves the one it makes ready below the
     * window. It makes none ready under Robolectric, so here nothing of the app is placed.
     */
    @Test
    fun aRowNotPlacedAsTheCardWasTakenOutAndPutInLooksAsItDid() {
        graph.recordingIndex.put(SampleData.recordingOnSdCard)
        graph.player.storage = CARD_IN
        var placed by mutableStateOf(true)
        openRecordings(
            Modifier.layout { measurable, constraints ->
                val app = measurable.measure(constraints)
                layout(app.width, app.height) { if (placed) app.place(0, 0) }
            },
        )
        val row = compose.onNode(hasText("Yesterday, 18:30 · 45:00 · 43MB") and hasClickAction())
        val before = row.captureToImage().asAndroidBitmap()

        placed = false
        compose.waitForIdle()
        for (storage in listOf(CARD_OUT, CARD_IN)) {
            compose.leaveTheAppAndComeBack { graph.player.storage = storage }
            compose.waitForIdle()
        }
        placed = true

        assertTrue("The row changed", row.captureToImage().asAndroidBitmap().sameAs(before))
    }

    private fun openRecordings(modifier: Modifier = Modifier) {
        compose.setContent {
            CompositionLocalProvider(LocalClock provides TEST_CLOCK) {
                Box(modifier) { RadioHzApp(graph) }
            }
        }
        item("History").performClick()
        compose.onNode(hasTab("Recordings")).performClick()
        compose.waitForIdle()
    }

    private fun openSettings() {
        compose.onAllNodesWithContentDescription("More options").onFirst().performClick()
        item("Settings").performClick()
        compose.waitForIdle()
    }

    private fun back() {
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
    }

    private fun item(text: String) = compose.onNode(hasClickAction() and hasText(text))

    private companion object {
        val CARD_IN =
            RecordingStorage(
                place = RecordingPlace.SdCard,
                freeBytes = 7_000_000_000,
                volumes = setOf(PHONE_VOLUME, SampleData.SD_CARD_VOLUME),
                sdCard = true,
            )
        val CARD_OUT = RecordingStorage(place = RecordingPlace.SdCard, available = false)

        /** Longer than a page's state is read once nothing shows it (5 seconds). */
        const val AWAY_MILLIS = 6_000L

        /** The frames of a change of tab, and some to spare: 800 ms. */
        const val MOVE_FRAMES = 50

        val OLD_SPACE = hasText("41GB free")
        val NEW_SPACE = hasText("40GB free")
        val IN_PROGRESS = hasText("Recording · 12:48")
        val LOADING = hasContentDescription("Loading")

        /** What only the Recordings tab draws, in any of the states it can come back in. */
        val RECORDINGS =
            hasText("Saved") or LOADING or hasText(" GB free", substring = true) or IN_PROGRESS
    }
}
