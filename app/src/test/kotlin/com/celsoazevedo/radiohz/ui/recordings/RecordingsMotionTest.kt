package com.celsoazevedo.radiohz.ui.recordings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.testing.AFTER_MOVE_MILLIS
import com.celsoazevedo.radiohz.testing.AnimationsRemoved
import com.celsoazevedo.radiohz.testing.MotionRule
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertInstant
import com.celsoazevedo.radiohz.testing.assertMotion
import com.celsoazevedo.radiohz.testing.assertScrollsToTheTop
import com.celsoazevedo.radiohz.testing.isScrolledToTheTop
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.navigation.LocalTabReselections
import com.celsoazevedo.radiohz.ui.navigation.Tab
import java.util.Locale
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The Recordings tab's changes keep the motion rules (docs/features/recordings.md, motion), each
 * checked with the motion check ([assertMotion]) on the real screen and its view model, each change
 * emitted by the test through the fakes, so that none waits on real time: the list's states
 * replacing one another; a recording starting and stopping, the card of the recording in progress
 * coming and going while the rows below move steadily and the total card keeps its place; the
 * recording's count and the totals changing in place; a row opening its inline player under it,
 * another row opened while one is open, and the player closed by a tap on its row, the rows that
 * open and close their players staying as they are on every frame, so that nothing flashes behind
 * them; Play and Pause; "Could not play this recording" coming and going; and a recording deleted,
 * or dropped because its file has gone; and the list scrolling back to its top as the tab is tapped
 * again, held frame by frame ([assertScrollsToTheTop]). The players are paused wherever they can
 * be, so that nothing on screen moves by itself.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
open class RecordingsMotionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph()

    /**
     * A change that moves rows of the list: what is in the list may move, steadily; but a node in
     * the same place before and after, as the total card, keeps that place on every frame, which
     * the check holds even inside what may move.
     */
    private fun inTheList(limitMillis: Long) = MotionRule(limitMillis, mayMove = hasScrollAction())

    /** A change between the list's states, which must never show both at once. */
    private val betweenStates = MotionRule(FADE_THROUGH_MILLIS, replacedArea = hasTestTag(TAB))

    private fun walk(what: String, rule: MotionRule, change: () -> Unit) {
        try {
            compose.assertMotion(rule, change)
        } catch (failure: AssertionError) {
            throw AssertionError("$what: ${failure.message}", failure)
        }
    }

    /**
     * The third tab tapped while History shows Recordings: the list scrolls back to its top, from
     * near it and from far down, where it first jumps to a screen from the top; nothing outside it
     * moves. Held frame by frame, as the motion check cannot ([assertScrollsToTheTop]).
     */
    @Test
    fun theTabTappedAgainScrollsTheListToItsTop() {
        graph.recordingIndex.put(*manyRecordings())
        val reselections = MutableSharedFlow<Tab>(extraBufferCapacity = 1)
        compose.showTab(graph, reselections = reselections)

        for ((what, index) in listOf("Near the top" to 4, "Far down" to 30)) {
            compose.onNode(hasScrollAction()).performScrollToIndex(index)
            compose.waitForIdle()
            try {
                compose.assertScrollsToTheTop(hasScrollAction(), SCROLL_TO_TOP_MILLIS) {
                    reselections.tryEmit(Tab.History)
                }
            } catch (failure: AssertionError) {
                throw AssertionError("$what, the tab tapped again: ${failure.message}", failure)
            }
        }
    }

    @Test
    fun theListsStatesReplaceOneAnotherInPlace() {
        graph.recordingIndex.reads.value = Reads.Hang
        compose.showTab(graph)

        walk("Loading to the list", betweenStates) {
            graph.recordingIndex.put(SampleData.recordingAac)
            graph.recordingIndex.reads.value = Reads.Answer
        }
        walk("The list to empty", betweenStates) { remove(SampleData.recordingAac) }
        walk("Empty to the list", betweenStates) {
            graph.recordingIndex.put(SampleData.recordingInProgress)
        }
        walk("The list to an error", betweenStates) {
            graph.recordingIndex.reads.value = Reads.Fail
        }
    }

    /**
     * Retry reads the list again, which shows Loading for as long as the read takes, here the first
     * frame, then the list, which comes while the error is still fading out: the error must be gone
     * before the list shows. The read is held, and answered on the first frame by the screen's own
     * frame clock, so that Loading lasts that one frame on every run, whatever is left waiting on
     * the main thread when the click returns.
     */
    @Test
    fun retryReplacesTheErrorWithTheListInPlace() {
        graph.recordingIndex.put(SampleData.recordingAac)
        graph.recordingIndex.reads.value = Reads.Fail
        lateinit var frames: CoroutineScope
        compose.showTab(graph) { frames = rememberCoroutineScope() }

        walk("An error to the list", MotionRule(RETRY_MILLIS, replacedArea = hasTestTag(TAB))) {
            graph.recordingIndex.reads.value = Reads.Hang
            compose.onNodeWithText("Retry").performClick()
            frames.launch {
                withFrameNanos {}
                graph.recordingIndex.reads.value = Reads.Answer
            }
        }
    }

    @Test
    fun aRecordingStartingAndStoppingMovesTheRowsBelowSteadily() {
        graph.recordingIndex.put(SampleData.recordingAac, SampleData.recordingLongName)
        graph.player.progress.value = SampleData.recordingProgress
        compose.showTab(graph)

        walk("A recording starting", inTheList(AFTER_MOVE_MILLIS)) {
            graph.recordingIndex.put(SampleData.recordingInProgress)
        }
        compose.onNodeWithText("Recording · 12:48").fetchSemanticsNode()
        walk("The recording stopping", inTheList(AFTER_MOVE_MILLIS)) {
            runBlocking { stop(SampleData.recordingInProgress) }
            graph.player.progress.value = PlayerProgress()
        }
        compose.onNodeWithText("Recording · 12:48").assertDoesNotExist()
    }

    @Test
    fun theFirstRecordingStoppingBringsTheSavedHeadingSteadily() {
        graph.recordingIndex.put(SampleData.recordingInProgress)
        graph.player.progress.value = SampleData.recordingProgress
        compose.showTab(graph)

        walk("The recording stopping", inTheList(AFTER_MOVE_MILLIS)) {
            runBlocking { stop(SampleData.recordingInProgress) }
            graph.player.progress.value = PlayerProgress()
        }
        compose.onNodeWithText("Saved").fetchSemanticsNode()
    }

    /** Each second of the recording changes its count and the totals in place: nothing moves. */
    @Test
    fun theCountAndTheTotalsChangeInPlace() {
        graph.recordingIndex.put(*SampleData.recordings.toTypedArray())
        graph.player.progress.value = SampleData.recordingProgress
        compose.showTab(graph)

        walk("A second recorded", MotionRule(INSTANT_MILLIS)) {
            graph.player.progress.value =
                SampleData.recordingProgress.copy(
                    recorded = SampleData.recordingProgress.recorded + 1.seconds,
                    recordedBytes = SampleData.recordingProgress.recordedBytes + 1_000_000,
                )
        }
        compose.onNodeWithText("Recording · 12:49").fetchSemanticsNode()
        compose.onNodeWithText("227 MB").fetchSemanticsNode()
    }

    /**
     * A row opening its player under it, its item taking its height at once while the rows below
     * move to their new places, and the player fading in only then. Then another row opened while
     * one is open, below it and above it: the closing player's room and the opening one's change
     * together, in step, so the rows between and below move as one, one way only, and the item that
     * opens moves with them without its far edge going past where it ends. The rows themselves stay
     * as they are: a node there before and after in the same place keeps that place and its pixels
     * on every frame (rules (a) and (g)), so neither a row nor what is behind it flashes.
     */
    @Test
    fun openingARowAndThenAnotherMovesTheRowsBelowSteadily() {
        graph.recordingIndex.put(*SampleData.recordings.toTypedArray())
        compose.showTab(graph)

        // The item opened changes its height, and the rows below move: no area keeps its size. The
        // player fades in once they have moved.
        walk("Opening a row", inTheList(AFTER_MOVE_MILLIS)) { row(aacLine).performClick() }
        walk("Opening the row below", inTheList(AFTER_MOVE_MILLIS)) {
            row(longLine).performClick()
        }
        walk("Opening the row above", inTheList(AFTER_MOVE_MILLIS)) {
            row(aacLine).performClick()
        }
    }

    /**
     * Another row opened with a row between it and the one open, each way: the row between moves
     * with the two rooms as they change in step, one way only.
     */
    @Test
    fun openingARowFarFromTheOpenOneMovesTheRowsBetweenWithTheRooms() {
        graph.recordingIndex.put(*SampleData.recordings.toTypedArray(), between)
        compose.showTab(graph)
        row(aacLine).performClick()
        compose.waitForIdle()

        walk("Opening the row two below", inTheList(AFTER_MOVE_MILLIS)) {
            row(longLine).performClick()
        }
        walk("Opening the row two above", inTheList(AFTER_MOVE_MILLIS)) {
            row(aacLine).performClick()
        }
    }

    /**
     * The open player closed by a tap on its row: the player is gone at once, its item taking its
     * new height while the rows below move up steadily to their new places, and the row stays as it
     * is; then opened again.
     */
    @Test
    fun closingThePlayerByItsRowMovesTheRowsBelowSteadily() {
        graph.recordingIndex.put(*SampleData.recordings.toTypedArray())
        compose.showTab(graph)
        row(aacLine).performClick()
        compose.waitForIdle()

        walk("Closing the player", inTheList(PLAYER_ROWS_MILLIS)) { row(aacLine).performClick() }
        compose.onNodeWithContentDescription("Position").assertDoesNotExist()
        walk("Opening it again", inTheList(AFTER_MOVE_MILLIS)) { row(aacLine).performClick() }
        compose.onNodeWithContentDescription("Position").fetchSemanticsNode()
    }

    /** Play and Pause cross-fade in place on the inline player: nothing moves. */
    @Test
    fun playAndPauseChangeInPlace() {
        graph.recordingIndex.put(*SampleData.recordings.toTypedArray())
        compose.showTab(graph)
        row(aacLine).performClick()

        walk("Loaded and playing", MotionRule(CROSSFADE_MILLIS)) {
            graph.player.state.value = SampleData.playingRecording
        }
        walk("Paused", MotionRule(CROSSFADE_MILLIS)) {
            graph.player.state.value = loadedAac(PlayerStatus.Paused)
        }
        walk("Playing", MotionRule(CROSSFADE_MILLIS)) {
            graph.player.state.value = SampleData.playingRecording
        }
    }

    /**
     * "Could not play this recording" comes, and goes when it plays again, in place, in the room
     * kept for it: nothing moves.
     */
    @Test
    fun couldNotPlayComesAndGoesInItsRoom() {
        graph.recordingIndex.put(*SampleData.recordings.toTypedArray())
        graph.player.state.value = loadedAac(PlayerStatus.Paused)
        compose.showTab(graph)
        row(aacLine).performClick()

        // The line comes into, and goes from, an empty room: only one side has ink to compare.
        walk("The recording failing", MotionRule(FADE_THROUGH_MILLIS)) {
            graph.player.state.value = loadedAac(PlayerStatus.Error)
        }
        compose.onNodeWithText("Could not play this recording").fetchSemanticsNode()
        walk("Playing again", MotionRule(FADE_THROUGH_MILLIS)) {
            graph.player.state.value = loadedAac(PlayerStatus.Paused)
        }
        compose.onNodeWithText("Could not play this recording").assertDoesNotExist()
    }

    /**
     * A recording deleted: its row leaves, the rows below move up steadily, and the total card's
     * numbers change in place.
     */
    @Test
    fun aRecordingDeletedLeavesAndTheRowsBelowMoveUpSteadily() {
        graph.recordingIndex.put(*SampleData.recordings.toTypedArray())
        compose.showTab(graph)
        row(aacLine).performClick()
        compose
            .onNodeWithContentDescription(
                "More options for the recording of $aacName from $aacWhen",
            )
            .performClick()
        compose.onNodeWithText("Delete").performClick()

        // The free space is read again with the list.
        graph.player.freeSpace = 42_000_000_000
        walk("Deleting", inTheList(PLAYER_ROWS_MILLIS)) {
            compose.onNode(hasText("Delete") and hasClickAction()).performClick()
        }
        compose.onNodeWithText(aacLine).assertDoesNotExist()
        compose.onNodeWithText("2 files · 2\u00A0hrs, 25\u00A0mins").fetchSemanticsNode()
        compose.onNodeWithText("42 GB free").fetchSemanticsNode()
    }

    /**
     * A recording whose file has gone, dropped once the check that History's opening starts has
     * found it, after the list shows: its row leaves, and the rows below move up steadily.
     */
    @Test
    fun aRecordingDroppedLeavesAndTheRowsBelowMoveUpSteadily() {
        graph.recordingIndex.put(*SampleData.recordings.toTypedArray())
        graph.player.missingRecordings += SampleData.recordingAac.id
        val check = CompletableDeferred<Unit>()
        compose.showTab(graph, player = checkingAfter(check, graph))
        compose.onNodeWithText(aacLine).fetchSemanticsNode()

        walk("Dropping", inTheList(ROWS_MILLIS)) { check.complete(Unit) }
        compose.onNodeWithText(aacLine).assertDoesNotExist()
    }

    private fun row(line: String) = compose.onNodeWithText(line)

    private fun remove(recording: Recording) = runBlocking {
        graph.recordingIndex.remove(recording.id)
    }

    private suspend fun stop(recording: Recording) =
        graph.recordingIndex.update(
            recording.id,
            recording.duration,
            recording.sizeBytes,
            recording.uri,
            "recording.mp3",
            inProgress = false,
        )

    /**
     * Each limit is the smallest, on the test clock's 16 ms frames, by which the change has ended
     * at every density and text size walked (xhdpi, 420 dpi, and xhdpi with text at 200%); the
     * check adds the frames before an animation starts. A spring that moves rows ends once they are
     * within half a pixel of their places, so a longer way in pixels, as at 420 dpi, takes longer.
     */
    private companion object {
        /** A number changing in place, at once. */
        const val INSTANT_MILLIS = 0L

        /** Material's fade-through. */
        const val FADE_THROUGH_MILLIS = 300L

        /** Material's fade-through, from the frame after the change: Loading's. */
        const val RETRY_MILLIS = FADE_THROUGH_MILLIS + 16L

        /** An icon's cross-fade at the fast effects spring. */
        const val CROSSFADE_MILLIS = 100L

        /** Rows moving by a card's or a row's height to their new places. */
        const val ROWS_MILLIS = 250L

        /**
         * Rows moving by about an open player's height to their new places, as when the open player
         * closes or is deleted (at 420 dpi; at xhdpi it has ended by 300 ms).
         */
        const val PLAYER_ROWS_MILLIS = 350L

        /** The list scrolling back to its top, at the default spatial spring. */
        const val SCROLL_TO_TOP_MILLIS = 224L
    }
}

/**
 * The same walks at 420 dpi (a density of 2.625), where sizes in dp round to pixels unlike text.
 */
@Config(qualifiers = "en-rGB-w411dp-h891dp-420dpi")
class RecordingsMotionAt420DpiTest : RecordingsMotionTest()

/**
 * The same walks with text at 200%, in a window tall enough that the row under an open player
 * settles whole inside it: the check finds a moving text's ink by its image where it settles, and a
 * text the window's edge cuts there has none to find.
 */
@Config(qualifiers = "en-rGB-w411dp-h1100dp-xhdpi", fontScale = 2f)
class RecordingsMotionAt200PercentTest : RecordingsMotionTest()

/**
 * The same changes with Android's Remove animations setting on (docs/quality.md): each is there at
 * once. Compose reads the setting as a motion duration scale of 0, which the rule gives the
 * composition ([AnimationsRemoved]); each change is checked with [assertInstant].
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class RecordingsMotionWithoutAnimationsTest {
    @get:Rule
    val compose =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(effectContext = AnimationsRemoved),
        )

    private val graph = TestAppGraph()

    private fun instant(what: String, change: () -> Unit) {
        try {
            compose.assertInstant(hasTestTag(TAB), change)
        } catch (failure: AssertionError) {
            throw AssertionError("$what: ${failure.message}", failure)
        }
    }

    @Test
    fun everyChangeIsThereAtOnce() {
        graph.recordingIndex.reads.value = Reads.Hang
        graph.player.progress.value = SampleData.recordingProgress
        compose.showTab(graph)

        instant("Loading to the list") {
            graph.recordingIndex.put(SampleData.recordingAac, SampleData.recordingLongName)
            graph.recordingIndex.reads.value = Reads.Answer
        }
        instant("A recording starting") {
            graph.recordingIndex.put(SampleData.recordingInProgress)
        }
        instant("A second recorded") {
            graph.player.progress.value =
                SampleData.recordingProgress.copy(
                    recorded = SampleData.recordingProgress.recorded + 1.seconds,
                )
        }
        instant("The recording stopping") {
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
            graph.player.progress.value = PlayerProgress()
        }
        instant("Opening a row") { compose.onNodeWithText(aacLine).performClick() }
        instant("Opening another row") { compose.onNodeWithText(longLine).performClick() }
        instant("Opening the first again") { compose.onNodeWithText(aacLine).performClick() }
        instant("Closing it by its row") { compose.onNodeWithText(aacLine).performClick() }
        instant("Opening it once more") { compose.onNodeWithText(aacLine).performClick() }
        instant("Playing") { graph.player.state.value = SampleData.playingRecording }
        instant("Pausing") { graph.player.state.value = loadedAac(PlayerStatus.Paused) }
        instant("The recording failing") {
            graph.player.state.value = loadedAac(PlayerStatus.Error)
        }
        instant("Playing again") { graph.player.state.value = loadedAac(PlayerStatus.Paused) }
        instant("A recording deleted") {
            runBlocking { graph.player.deleteRecording(SampleData.recordingAac.id) }
        }
        instant("The list to empty") {
            runBlocking {
                graph.player.deleteRecording(SampleData.recordingLongName.id)
                graph.player.deleteRecording(SampleData.recordingInProgress.id)
            }
        }
    }

    @Test
    fun theTabTappedAgainTakesTheListToItsTopAtOnce() {
        graph.recordingIndex.put(*manyRecordings())
        val reselections = MutableSharedFlow<Tab>(extraBufferCapacity = 1)
        compose.showTab(graph, reselections = reselections)

        for ((what, index) in listOf("Near the top" to 4, "Far down" to 30)) {
            compose.onNode(hasScrollAction()).performScrollToIndex(index)
            compose.waitForIdle()
            instant("$what, the tab tapped again") { reselections.tryEmit(Tab.History) }
            compose.onNode(hasScrollAction()).assert(isScrolledToTheTop())
        }
    }

    @Test
    fun aRecordingDroppedIsGoneAtOnce() {
        graph.recordingIndex.put(*SampleData.recordings.toTypedArray())
        graph.player.missingRecordings += SampleData.recordingAac.id
        val check = CompletableDeferred<Unit>()
        compose.showTab(graph, player = checkingAfter(check, graph))
        compose.onNodeWithText(aacLine).fetchSemanticsNode()

        instant("Dropping") { check.complete(Unit) }
        compose.onNodeWithText(aacLine).assertDoesNotExist()
    }
}

/** The tag of the area the tab's content fills. */
private const val TAB = "recordings"

private val aacWhen = "Today, 16:30"
private val aacLine = "$aacWhen · 32:10 · 23MB"
private val longLine = "Thu 3 Dec, 18:30 · 2:13:02 · 191MB"

/** A saved recording between the AAC one and the long one, newest first. */
private val between =
    SampleData.recordingAac.copy(
        id = 5,
        station = SampleData.meadowTalk,
        startedAt = SampleData.recordingAac.startedAt.minusSeconds(3600),
        uri = "content://media/external/audio/media/1005",
    )
private val aacName = isolated(SampleData.recordingAac.station.name, Locale.UK)

/** The player with [SampleData.recordingAac] loaded, in [status]. */
private fun loadedAac(status: PlayerStatus) =
    PlayerState(item = PlayerItem.SavedRecording(SampleData.recordingAac), status = status)

/**
 * The Recordings tab's real content and view model, from [graph]'s fakes, the view model's player
 * [player], in an area tagged [TAB] for the check's replaced area, with [beside] composed before
 * it, drawing nothing.
 */
private fun ComposeContentTestRule.showTab(
    graph: TestAppGraph,
    player: RadioPlayer = graph.player,
    reselections: Flow<Tab> = emptyFlow(),
    beside: @Composable () -> Unit = {},
) {
    showComponents(logos = graph.logoStore, player = graph.player) {
        beside()
        Box(Modifier.testTag(TAB)) {
            CompositionLocalProvider(LocalTabReselections provides reselections) {
                RecordingsScreen(
                    viewModel { RecordingsViewModel(graph.recordings, player) },
                    RecordingNavigator(),
                )
            }
        }
    }
    waitForIdle()
}

/** Thirty saved recordings, enough for the list to scroll a long way. */
private fun manyRecordings() =
    Array(30) {
        SampleData.recordingAac.copy(id = 100L + it, uri = "content://media/external/$it")
    }

/**
 * [graph]'s player, whose check for recordings whose file has gone, which the view model starts as
 * it is made, drops them only once [check] completes, as when the files take a while to look at.
 */
private fun checkingAfter(check: CompletableDeferred<Unit>, graph: TestAppGraph): RadioPlayer =
    object : RadioPlayer by graph.player {
        override suspend fun removeMissingRecordings() {
            check.await()
            graph.player.removeMissingRecordings()
        }
    }
