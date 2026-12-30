package com.celsoazevedo.radiohz.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.testing.AnimationsRemoved
import com.celsoazevedo.radiohz.testing.MotionRule
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertInstant
import com.celsoazevedo.radiohz.testing.assertMotion
import com.celsoazevedo.radiohz.ui.components.ListStateContent
import com.celsoazevedo.radiohz.ui.components.PLAYING_ICON_TAG
import com.celsoazevedo.radiohz.ui.components.StationRow
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The frame's and the shared components' changes keep the motion rules (docs/design-system.md,
 * motion), each checked with the motion check ([assertMotion]): the mini player rising with its
 * room on the first play and sinking with it on Stop, while the page above keeps its rows where
 * they are, on a phone and beside the rail; another item loaded replacing what the mini player
 * shows as a whole, one item's name never readable with another's song; the mini player keeping
 * still as the song becomes known and as another replaces it, the two songs never readable at once,
 * as it pauses and plays, the Stations page's playing marker coming and going in place, and as its
 * recording timer comes and goes, also at 420dpi and with text at 200%, where a room kept as a
 * number of dp may not round as its text does, and the song also at 340dpi, where the mini player's
 * lines, centred beside its logo, round the other way, so that a pixel the room lacks shows; a
 * list's states replacing one another in place, another message replacing a list's, and "Could not
 * update" opening its room over the rows; and the heart filling and emptying in place. The player
 * is paused wherever it can be, so that nothing on screen moves by itself.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class MotionWalkTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withHomeSections()

    /**
     * The mini player coming or going with its room: the pages' area shrinks or grows with it, so
     * it and what is in it may move; but a row in it that is in the same place before and after
     * keeps that place on every frame, which the check holds even inside what may move.
     */
    private fun withRoom(limitMillis: Long) =
        MotionRule(limitMillis, mayMove = hasTestTag(FrameTags.PAGES))

    private fun showStations(state: PlayerState = PlayerState()) {
        graph.player.state.value = state
        compose.setContent { RadioHzApp(graph) }
        compose.onNodeWithTag(Destination.Stations.toString()).fetchSemanticsNode()
        // A row the check holds still: the first section's first station.
        compose.onAllNodesWithText(SampleData.stations.first().name).onFirst().assertIsDisplayed()
    }

    /**
     * On the first play the mini player rises with its room, at the default spatial spring, while
     * the Stations page's rows stay where they are.
     */
    private fun assertFirstPlayRises() {
        showStations()

        compose.assertMotion(withRoom(RISE_MILLIS)) { graph.player.state.value = paused }
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).fetchSemanticsNode()
    }

    /**
     * On Stop, nothing is loaded and the mini player sinks with its room, at the fast spatial
     * spring, while the Stations page's rows stay where they are.
     */
    private fun assertStopSinks() {
        showStations(paused)

        compose.assertMotion(withRoom(SINK_MILLIS)) { graph.player.state.value = PlayerState() }
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).assertDoesNotExist()
    }

    @Test fun onAPhoneTheFirstPlayRaisesTheMiniPlayer() = assertFirstPlayRises()

    @Test
    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    fun besideTheRailTheFirstPlayRaisesTheMiniPlayer() = assertFirstPlayRises()

    @Test fun onAPhoneStopSinksTheMiniPlayer() = assertStopSinks()

    @Test
    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    fun besideTheRailStopSinksTheMiniPlayer() = assertStopSinks()

    /**
     * The song becoming known replaces the mini player's empty second line in place, by
     * fade-through, within its room: nothing moves. Then another song replaces it the same way, the
     * two never readable at once in the mini player.
     */
    private fun assertTheSongComesAndChangesInPlace() {
        showStations(paused.copy(song = SongState.NotKnownYet))

        compose.assertMotion(MotionRule(FADE_THROUGH_MILLIS)) {
            graph.player.state.value = paused.copy(song = SongState.Known(nextSong))
        }
        compose.onNodeWithText(nextSong.text).fetchSemanticsNode()
        compose.assertMotion(
            MotionRule(FADE_THROUGH_MILLIS, replacedArea = hasTestTag(FrameTags.MINI_PLAYER)),
        ) {
            graph.player.state.value = paused
        }
        compose.onNodeWithText(nextSong.text).assertDoesNotExist()
    }

    /**
     * Playing and pausing again cross-fade the mini player's icon and move nothing. The playing
     * station's rows on the Stations page take the playing marker and give it up, "Playing now" and
     * the second line fading through in place, the highlight coming and going at once; the playing
     * icon moves by itself while the sound plays.
     */
    private fun assertPlayingAndPausingMoveNothing() {
        showStations(paused)
        val marker = MotionRule(FADE_THROUGH_MILLIS, movesByItself = hasTestTag(PLAYING_ICON_TAG))

        compose.assertMotion(marker) {
            graph.player.state.value = paused.copy(status = PlayerStatus.Playing)
        }
        compose.assertMotion(marker) { graph.player.state.value = paused }
    }

    /**
     * A recording starting opens the mini player's timer's room beside its lines, and stopping
     * closes it: the lines may narrow with it, steadily, where they are too long to fit beside it,
     * as with large text; everything else keeps its place.
     */
    private fun assertRecordingMovesNothing() {
        graph.player.progress.value = SampleData.recordingProgress
        showStations(paused)
        val miniPlayer = hasTestTag(FrameTags.MINI_PLAYER)

        compose.assertMotion(MotionRule(TIMER_MILLIS, mayMove = miniPlayer)) {
            graph.player.state.value = paused.copy(recording = RecordingState.InProgress)
        }
        compose.assertMotion(MotionRule(TIMER_MILLIS, mayMove = miniPlayer)) {
            graph.player.state.value = paused
        }
    }

    /**
     * Another station, a saved recording and a station again loaded each replace what the mini
     * player's lines show as a whole, by fade-through, and its logo fades into the next: one
     * station's name never shows with another's song, nor the two items' text at once, and nothing
     * moves.
     */
    private fun assertAnotherItemReplacesTheWhole() {
        showStations(paused)
        val whole =
            MotionRule(FADE_THROUGH_MILLIS, replacedArea = hasTestTag(FrameTags.MINI_PLAYER))
        listOf(
                "another station" to
                    paused.copy(
                        item = PlayerItem.LiveStation(SampleData.meadowTalk),
                        song = SongState.Known(nextSong),
                    ),
                // Of a station named in Arabic, which Android sets in a taller font than the
                // app's: the mini player keeps its height.
                "a saved recording" to
                    PlayerState(
                        item = PlayerItem.SavedRecording(SampleData.recordingAac),
                        status = PlayerStatus.Paused,
                    ),
                "a station again" to paused,
            )
            .forEach { (what, state) ->
                try {
                    compose.assertMotion(whole) { graph.player.state.value = state }
                } catch (failure: AssertionError) {
                    throw AssertionError("Loading $what: ${failure.message}", failure)
                }
            }
    }

    @Test fun anotherItemReplacesTheWholeMiniPlayer() = assertAnotherItemReplacesTheWhole()

    @Test
    @Config(qualifiers = "w411dp-h891dp-420dpi")
    fun at420dpiAnotherItemReplacesTheWholeMiniPlayer() = assertAnotherItemReplacesTheWhole()

    @Test
    @Config(fontScale = 2f)
    fun withLargeTextAnotherItemReplacesTheWholeMiniPlayer() = assertAnotherItemReplacesTheWhole()

    @Test fun theSongComesAndChangesInPlace() = assertTheSongComesAndChangesInPlace()

    @Test
    @Config(qualifiers = "w411dp-h891dp-420dpi")
    fun at420dpiTheSongComesAndChangesInPlace() = assertTheSongComesAndChangesInPlace()

    @Test
    @Config(qualifiers = "w411dp-h891dp-340dpi")
    fun at340dpiTheSongComesAndChangesInPlace() = assertTheSongComesAndChangesInPlace()

    @Test
    @Config(fontScale = 2f)
    fun withLargeTextTheSongComesAndChangesInPlace() = assertTheSongComesAndChangesInPlace()

    @Test fun playingAndPausingMoveNothing() = assertPlayingAndPausingMoveNothing()

    @Test
    @Config(qualifiers = "w411dp-h891dp-420dpi")
    fun at420dpiPlayingAndPausingMoveNothing() = assertPlayingAndPausingMoveNothing()

    @Test
    @Config(fontScale = 2f)
    fun withLargeTextPlayingAndPausingMoveNothing() = assertPlayingAndPausingMoveNothing()

    @Test fun recordingMovesNothing() = assertRecordingMovesNothing()

    @Test
    @Config(qualifiers = "w411dp-h891dp-420dpi")
    fun at420dpiRecordingMovesNothing() = assertRecordingMovesNothing()

    @Test
    @Config(fontScale = 2f)
    fun withLargeTextRecordingMovesNothing() = assertRecordingMovesNothing()

    /** Right to left, the timer opens its room from the other side, as `expandAcross` mirrors. */
    @Test
    @Config(qualifiers = "+ldrtl")
    fun rightToLeftRecordingMovesNothing() = assertRecordingMovesNothing()

    @Test
    @Config(qualifiers = "+ldrtl", fontScale = 2f)
    fun rightToLeftWithLargeTextRecordingMovesNothing() = assertRecordingMovesNothing()

    /**
     * A list's states, one after another as a list meets them: each replaces the last in place by
     * fade-through, its text and the last state's never readable at once where both are text;
     * "Could not update" opens its room over the rows, which move down steadily, and closes it
     * again.
     */
    @Test
    fun aListsStatesReplaceOneAnotherInPlace() {
        var state by mutableStateOf<ListState<List<Station>>>(ListState.Loading)
        compose.showComponents { StationList(state) }
        val fadeThrough = MotionRule(FADE_THROUGH_MILLIS, replacedArea = hasTestTag(LIST))
        val opens = MotionRule(EXPAND_MILLIS, mayMove = hasTestTag(ROWS))
        val closes = MotionRule(COLLAPSE_MILLIS, mayMove = hasTestTag(ROWS))
        val showing = ListState.Showing(SampleData.stations.take(3))
        listOf(
                Triple("loading to showing", showing, fadeThrough),
                Triple("could not update", showing.copy(refreshFailed = true), opens),
                Triple("updated", showing, closes),
                Triple("showing to empty", ListState.Empty, fadeThrough),
                Triple("empty to error", ListState.Error, fadeThrough),
                Triple("error to showing", showing, fadeThrough),
            )
            .forEach { (what, next, rule) ->
                try {
                    compose.assertMotion(rule) { state = next }
                } catch (failure: AssertionError) {
                    throw AssertionError("Going $what: ${failure.message}", failure)
                }
            }
    }

    /**
     * Another message replaces a list's message by fade-through, not at once: the message it
     * replaces is still there three frames later, within its fade-out, with its own text, and is
     * gone once the fade has ended. The motion check cannot tell the two apart, as a text changed
     * at once changes in place.
     */
    @Test
    fun anotherMessageReplacesAListsMessageByFadeThrough() {
        var emptyText by mutableStateOf("No stations found")
        compose.showComponents {
            ListStateContent(ListState.Empty, emptyText, "Could not load the stations", {}) {}
        }

        compose.mainClock.autoAdvance = false
        emptyText = "No countries found"
        repeat(3) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        compose.onNodeWithText("No stations found").fetchSemanticsNode()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("No stations found").assertDoesNotExist()
        compose.onNodeWithText("No countries found").fetchSemanticsNode()
    }

    /** The heart on a station row fills and empties in place, by a cross-fade: nothing moves. */
    @Test
    fun theHeartFillsAndEmptiesInPlace() {
        var favourite by mutableStateOf(false)
        compose.showComponents { StationRow(SampleData.harbourJazz, favourite, {}, {}) }

        compose.assertMotion(MotionRule(CROSSFADE_MILLIS)) { favourite = true }
        compose.assertMotion(MotionRule(CROSSFADE_MILLIS)) { favourite = false }
    }

    /**
     * Each limit is the smallest, on the test clock's 16 ms frames, by which the change has ended
     * at this density; the check adds the frames before an animation starts. A spring that brings
     * something in has ended once it is within half a pixel of its place; one that takes something
     * away, only when the spring itself finishes, since what leaves is there until then.
     */
    private companion object {
        /** The mini player rising at the default spatial spring. */
        const val RISE_MILLIS = 200L

        /** The mini player sinking at the fast spatial spring. */
        const val SINK_MILLIS = 300L

        /** Material's fade-through. */
        const val FADE_THROUGH_MILLIS = 300L

        /** An icon's cross-fade at the fast effects spring. */
        const val CROSSFADE_MILLIS = 100L

        /**
         * A room opening at the default spatial spring: "Could not update", the recording timer.
         */
        const val EXPAND_MILLIS = 200L

        /** "Could not update" closing at the fast spatial spring. */
        const val COLLAPSE_MILLIS = 300L

        /**
         * The mini player's recording timer opening or closing its room, at the default or the fast
         * spatial spring, which take longer to settle across a line as wide as large text makes it.
         */
        const val TIMER_MILLIS = 400L
    }
}

/**
 * The same changes with Android's Remove animations setting on (docs/quality.md): the mini player
 * comes and goes with its room at once, and a list's states, and "Could not update", replace one
 * another at once. Compose reads the setting as a motion duration scale of 0, which the rule gives
 * the composition ([AnimationsRemoved]); each change is checked with [assertInstant].
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class MotionWalkWithoutAnimationsTest {
    @get:Rule
    val compose =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(effectContext = AnimationsRemoved),
        )

    private val graph = TestAppGraph().withHomeSections()

    /** The first play and Stop: the mini player and its room are there, and gone, at once. */
    @Test
    fun theMiniPlayerComesAndGoesAtOnce() {
        compose.setContent { RadioHzApp(graph) }
        compose.onNodeWithTag(Destination.Stations.toString()).fetchSemanticsNode()

        compose.assertInstant { graph.player.state.value = paused }
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).fetchSemanticsNode()
        compose.assertInstant { graph.player.state.value = PlayerState() }
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).assertDoesNotExist()
    }

    /** Each of a list's states, and "Could not update", replaces the last at once, pixels too. */
    @Test
    fun aListsStatesReplaceOneAnotherAtOnce() {
        var state by mutableStateOf<ListState<List<Station>>>(ListState.Loading)
        compose.showComponents { StationList(state) }
        val showing = ListState.Showing(SampleData.stations.take(3))
        listOf(
                "loading to showing" to showing,
                "could not update" to showing.copy(refreshFailed = true),
                "updated" to showing,
                "showing to empty" to ListState.Empty,
                "empty to error" to ListState.Error,
                "error to showing" to showing,
            )
            .forEach { (what, next) ->
                try {
                    compose.assertInstant(hasTestTag(LIST)) { state = next }
                } catch (failure: AssertionError) {
                    throw AssertionError("Going $what: ${failure.message}", failure)
                }
            }
    }
}

/** What is loaded in the walks, paused, so that nothing moves by itself. */
private val paused = SampleData.playing.copy(status = PlayerStatus.Paused)

/** A song other than [SampleData.playing]'s, of one line. */
private val nextSong = Song("Harbour Lights", "The Pier Trio", null)

/** The tag of the list in [StationList]. */
private const val LIST = "list"

/** The tag of the rows in [StationList]. */
private const val ROWS = "rows"

/** A list of stations in [state], filling the screen, as a page shows one. */
@Composable
private fun StationList(state: ListState<List<Station>>) {
    ListStateContent(
        state = state,
        emptyText = "No stations found",
        errorText = "Could not load the stations",
        onRetry = {},
        modifier = Modifier.fillMaxSize().testTag(LIST),
    ) { stations ->
        Column(Modifier.testTag(ROWS)) {
            stations.forEach {
                StationRow(it, isFavourite = false, onClick = {}, onFavouriteClick = {})
            }
        }
    }
}
