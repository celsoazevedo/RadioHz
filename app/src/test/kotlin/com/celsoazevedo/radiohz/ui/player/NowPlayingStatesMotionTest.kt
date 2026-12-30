package com.celsoazevedo.radiohz.ui.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.playback.StreamCodec
import com.celsoazevedo.radiohz.playback.StreamFormat
import com.celsoazevedo.radiohz.testing.MotionRule
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertMotion
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.components.LOADING_RING_TAG
import com.celsoazevedo.radiohz.ui.components.PLAYING_ICON_TAG
import com.celsoazevedo.radiohz.ui.components.PLAYING_LINE_TAG
import com.celsoazevedo.radiohz.ui.components.RECORDING_POSITION_TAG
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Now playing keeps still while the player changes state (docs/design-system.md, motion): through
 * every state in the order a user meets them, from connecting to a station whose song is not known
 * yet, the stream's format becoming known, which replaces the listing's under the station's name,
 * to playing with a song, pausing, connecting again, playing before the song is known, the song
 * arriving and another replacing it, reconnecting, waiting for the network, an error, connecting
 * again after Retry, recording starting and stopping, and the sleep timer set to its longest
 * choice, counting down and cleared, what stays keeps its place to the pixel and what changes does
 * so in place, one song never readable with another nor one status with another, on every layout:
 * the page on a phone, the centred column, the pane, two columns on a phone held sideways, and the
 * tabletop posture. Then a saved recording loaded, another station, nothing, and a station again,
 * as from the page beside the pane: the whole player fades through, in place, never readable with
 * what it replaces. Each step is checked with the motion check ([assertMotion]).
 *
 * Every layout is walked at xhdpi and at 420dpi, and the phone and the pane also with text at 200%,
 * Android's largest. A room kept as a number of dp holds its content to the pixel only where the
 * two round alike: at xhdpi every dp is a whole number of pixels, while at 420dpi a line of 18 sp
 * is 47.25 px, which a room rounds to 47 and the text's own height up to 48; and at 200% Android
 * scales a large text size less than a small one, so a line's height in sp no longer gives its
 * text's.
 *
 * The walks take minutes, so they are in three classes, which the build's test JVMs run side by
 * side (docs/testing.md, Running the checks): [NowPlayingStatesMotionTest] at xhdpi,
 * [NowPlayingStatesMotionAt420DpiTest] at 420dpi, and [NowPlayingStatesMotionAtLargeTextTest] with
 * text at 200%.
 */
abstract class NowPlayingStatesWalks {
    @get:Rule val compose = createComposeRule()

    protected val graph = TestAppGraph().withSampleData()

    /** A song whose title takes more than one line on every layout. */
    private val longSong =
        Song(
            "Low Tide at the Harbour Wall, Recorded Live from the Old Pier on a Summer Evening",
            "Blue Pier Quartet",
            "Low Tide at the Harbour Wall, Recorded Live from the Old Pier on a Summer Evening",
        )

    /** A song of one line of title and one of artist, as the sample's. */
    private val nextSong = SongState.Known(Song("Harbour Lights", "The Pier Trio", null))

    /** What the walk starts from: Harbour Jazz connecting, its song and format not known yet. */
    private val coldStart =
        SampleData.playing.copy(
            status = PlayerStatus.Connecting,
            song = SongState.NotKnownYet,
            recording = RecordingState.NotKnownYet,
        )

    /**
     * A step of the walk, named for messages: the player going to [state], with the sleep timer
     * showing [sleepTimerLeft] while it is set.
     */
    private class Step(
        val what: String,
        val state: PlayerState,
        val sleepTimerLeft: Duration = SLEEP_TIMER_SET,
    )

    /** The format the player reads from Harbour Jazz's stream, in place of the listed MP3. */
    private val streamFormat = StreamFormat(StreamCodec.Aac, 96_000)

    /**
     * Each state in turn, after [coldStart]. The sleep timer is set to its longest choice, and
     * shows its widest time, 1:30:00, then counts down a second.
     */
    private val steps =
        SampleData.playing.copy(streamFormat = streamFormat).let { playing ->
            listOf(
                Step("the stream's format known", coldStart.copy(streamFormat = streamFormat)),
                Step("playing with the song", playing),
                Step("paused", playing.copy(status = PlayerStatus.Paused)),
                Step(
                    "connecting",
                    playing.copy(status = PlayerStatus.Connecting, song = SongState.NotKnownYet),
                ),
                Step(
                    "playing before the song is known",
                    playing.copy(song = SongState.NotKnownYet),
                ),
                Step("the song arriving", playing.copy(song = nextSong)),
                Step("another song", playing),
                Step("the song again", playing.copy(song = nextSong)),
                Step(
                    "reconnecting",
                    playing.copy(status = PlayerStatus.Reconnecting, song = nextSong),
                ),
                Step(
                    "waiting for the network",
                    playing.copy(status = PlayerStatus.WaitingForNetwork, song = nextSong),
                ),
                Step("an error", playing.copy(status = PlayerStatus.Error, song = nextSong)),
                // Retry is Play, which reads the station anew.
                Step(
                    "connecting after Retry",
                    playing.copy(status = PlayerStatus.Connecting, song = SongState.NotKnownYet),
                ),
                Step("playing again", playing.copy(song = nextSong)),
                Step(
                    "recording",
                    playing.copy(song = nextSong, recording = RecordingState.InProgress),
                ),
                Step("recording stopped", playing.copy(song = nextSong)),
                Step("the sleep timer set", playing.copy(song = nextSong, sleepTimerSet = true)),
                Step(
                    "the sleep timer counting down",
                    playing.copy(song = nextSong, sleepTimerSet = true),
                    sleepTimerLeft = SLEEP_TIMER_SET - 1.seconds,
                ),
                Step("the sleep timer cleared", playing.copy(song = nextSong)),
            )
        }

    /**
     * Each item loaded in turn after [steps], named for messages, each paused, so that what is
     * shown settles: the whole player is replaced.
     */
    private val loads =
        listOf(
            "a saved recording loaded" to
                SampleData.playingRecording.copy(status = PlayerStatus.Paused),
            "another station loaded" to
                SampleData.playingNoSongInfo.copy(status = PlayerStatus.Paused),
            NEXT_STATION to nextStation,
            "nothing loaded any more" to PlayerState(),
            "a station loaded again" to SampleData.playing.copy(status = PlayerStatus.Paused),
        )

    /** A station with a name and a song of as many lines as the last's. */
    private val nextStation
        get() =
            SampleData.playingNoSongInfo.copy(
                item =
                    PlayerItem.LiveStation(
                        SampleData.quietHours.copy(id = "next", name = "Loud Hours Ambient"),
                    ),
                status = PlayerStatus.Paused,
            )

    /** The recording's progress, with the time the sleep timer shows once it is set. */
    private val progress = SampleData.recordingProgress.copy(sleepTimerLeft = SLEEP_TIMER_SET)

    protected fun showInFrame(pane: Boolean = false) {
        graph.player.state.value = coldStart
        graph.player.progress.value = progress
        compose.setContent { RadioHzApp(graph) }
        if (!pane) compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.waitForIdle()
    }

    protected fun showInTheTabletopPosture() {
        graph.player.state.value = coldStart
        graph.player.progress.value = progress
        compose.showNowPlaying(graph, layout = WindowLayout(tabletop = true))
    }

    /** The steps in which one song replaces another. */
    private val songChanges = setOf("another song", "the song again")

    /** The step in which the stream's details replace the listing's under the station's name. */
    private val detailsChange = "the stream's format known"

    /** The steps in which one kind of the status line replaces another, both of them text. */
    private val statusChanges =
        setOf("waiting for the network", "an error", "connecting after Retry")

    /**
     * Goes through [steps], checking each change: nothing moves but what changed, and that in
     * place, within 500 ms, one song never readable with the song that replaces it in its room;
     * then through [loads], one item replacing another also never readable at once with it, the
     * chip on the artwork, "LIVE" or "REC", with it: a node of its own ([ARTWORK_CHIP_TAG]), it
     * stays to the pixel through every step but the loads. One station in place of another keeps
     * the player, its artwork fading into the next in its place: only what is under or beside the
     * artwork is judged as an area then. Where nothing is loaded on one side, the page's colour
     * behind the player leaves the check too few pixels where only one has ink to judge that, and
     * the nodes alone are held.
     *
     * The song is judged as an area that a step replaces where one song replaces another, the line
     * under the station's name where the stream's details replace the listing's, and the status
     * line where one of its texts replaces another, the loading ring in it left out as what moves
     * by itself. The other steps bring text where there was none, or take it away, as the playing
     * line replacing a text, of which only the text is judged, or cross-fade a control's icon, the
     * old and the new shown at once by design.
     */
    protected fun assertEachStepKeepsStill() {
        val rule = RULE
        val song = rule.copy(replacedArea = hasTestTag(PLAYER_SONG_TAG))
        val status = rule.copy(replacedArea = hasTestTag(PLAYER_STATUS_TAG))
        val details = rule.copy(replacedArea = hasTestTag(PLAYER_DETAILS_TAG))
        steps.forEach { step ->
            val stepRule =
                when (step.what) {
                    detailsChange -> details
                    in songChanges -> song
                    in statusChanges -> status
                    else -> rule
                }
            assertStep(step.what, step.state, stepRule, step.sleepTimerLeft)
        }
        loads.forEach { (what, state) ->
            val both = state.item != null && graph.player.state.value.item != null
            val whole = rule.copy(replacedArea = hasTestTag(NOW_PLAYING_TAG))
            val station = rule.copy(replacedArea = hasTestTag(PLAYER_STATION_TAG))
            assertStep(
                what,
                state,
                when {
                    what == NEXT_STATION -> station
                    both -> whole
                    else -> rule
                },
            )
        }
    }

    protected fun assertStep(
        what: String,
        state: PlayerState,
        rule: MotionRule,
        sleepTimerLeft: Duration = SLEEP_TIMER_SET,
    ) {
        try {
            compose.assertMotion(rule) {
                graph.player.state.value = state
                graph.player.progress.value = progress.copy(sleepTimerLeft = sleepTimerLeft)
            }
        } catch (failure: AssertionError) {
            throw AssertionError("Going to $what: ${failure.message}", failure)
        }
    }

    protected fun label(label: String) = compose.onNodeWithContentDescription(label)

    protected fun inDialog(text: String) =
        compose.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(isDialog()))

    /**
     * A saved recording on Now playing, as from Recordings while a station plays: the recording
     * loaded in place of the station, then playing, paused, moved by the slider while paused and by
     * a 10-second button while playing, ended, played again from the start, and, a minute in, a
     * station loaded in its place. Each step after the first changes only the slider, its times and
     * Play or Pause, which keep their places; the recording replacing the station, and the station
     * the recording, fade the whole player through, never readable with what they replace.
     */
    protected fun assertARecordingKeepsStill(pane: Boolean = false) {
        showInFrame(pane)
        assertStep("the station", pausedStation, RULE)
        walkPositions(
            listOf(
                Triple("a saved recording loaded", pausedRecording, Duration.ZERO),
                Triple("the recording playing", SampleData.playingRecording, 4.seconds),
                Triple("the recording paused", pausedRecording, 4.seconds),
                Triple("a seek while paused", pausedRecording, 16.minutes),
                Triple("playing on", SampleData.playingRecording, 16.minutes),
                Triple("forward 10 seconds", SampleData.playingRecording, 16.minutes + 10.seconds),
                Triple("the recording ended", pausedRecording, SampleData.recordingAac.duration),
                Triple("played again from the start", SampleData.playingRecording, Duration.ZERO),
                Triple("a minute in", SampleData.playingRecording, 1.minutes),
                // While it plays, part of the way in: the recording fading out keeps its place.
                Triple("a station loaded in its place", pausedStation, Duration.ZERO),
            ),
        )
        // The station is back, with no slider.
        compose.onNodeWithContentDescription("Position").assertDoesNotExist()
    }

    /** The station a saved recording replaces, and that replaces it, paused so that it settles. */
    private val pausedStation = SampleData.playing.copy(status = PlayerStatus.Paused)

    private val pausedRecording = SampleData.playingRecording.copy(status = PlayerStatus.Paused)

    /**
     * Each step in turn: the player going to its state, with a saved recording's position at its
     * duration. A step that loads another item replaces the whole player, never readable with what
     * it replaces, and is held by the motion check. In the others, a change of state, as Play to
     * Pause, is held by the motion check with the position as it was; then a change of position
     * alone by [assertOnlyThePositionChanges]: the slider's thumb takes its new place at once, as
     * Material's slider does with a value set from outside, which the check would take for a jump.
     */
    private fun walkPositions(steps: List<Triple<String, PlayerState, Duration>>) {
        val whole = RULE.copy(replacedArea = hasTestTag(NOW_PLAYING_TAG))
        steps.forEach { (what, state, position) ->
            try {
                if (state.item != graph.player.state.value.item) {
                    compose.assertMotion(whole) {
                        graph.player.state.value = state
                        graph.player.progress.value = progress.copy(position = position)
                    }
                } else {
                    if (state != graph.player.state.value) {
                        compose.assertMotion(RULE) { graph.player.state.value = state }
                    }
                    if (position != graph.player.progress.value.position) {
                        assertOnlyThePositionChanges(position)
                    }
                }
            } catch (failure: AssertionError) {
                throw AssertionError("Going to $what: ${failure.message}", failure)
            }
        }
    }

    /**
     * Moves the saved recording to [position] and holds Now playing frame by frame: outside the
     * position, the slider and its times, every pixel stays as it was; the position changes, and
     * takes its new look at once, on the first frame that redraws it, not by an animation.
     */
    private fun assertOnlyThePositionChanges(position: Duration) {
        val player = compose.onNodeWithTag(NOW_PLAYING_TAG)
        val origin = player.fetchSemanticsNode().boundsInRoot.topLeft
        val area =
            compose
                .onNodeWithTag(RECORDING_POSITION_TAG)
                .fetchSemanticsNode()
                .boundsInRoot
                .translate(-origin)
                .inflate(1f)
        // The player's pixels, inside the position and outside it, each in reading order.
        fun pixels(): Pair<IntArray, IntArray> {
            val map = player.captureToImage().toPixelMap()
            val inside = ArrayList<Int>()
            val outside = IntArray(map.width * map.height)
            var count = 0
            for (y in 0 until map.height) {
                for (x in 0 until map.width) {
                    val argb = map[x, y].toArgb()
                    if (area.contains(Offset(x + 0.5f, y + 0.5f))) inside += argb
                    else outside[count++] = argb
                }
            }
            return inside.toIntArray() to outside.copyOf(count)
        }
        val (insideBefore, outsideBefore) = pixels()
        val outsideChanged = mutableListOf<Int>()
        compose.mainClock.autoAdvance = false
        // Only the position of each frame is kept; outside it, each frame is compared at once.
        val frames =
            try {
                graph.player.progress.value = progress.copy(position = position)
                (1..POSITION_FRAMES).map { frame ->
                    compose.mainClock.advanceTimeByFrame()
                    compose.waitForIdle()
                    val (inside, outside) = pixels()
                    if (!outside.contentEquals(outsideBefore)) outsideChanged += frame
                    inside
                }
            } finally {
                compose.mainClock.autoAdvance = true
            }
        assertEquals(
            "Frames on which the player outside the position differs from before",
            emptyList<Int>(),
            outsideChanged,
        )
        val settled = frames.last()
        assertTrue("The position does not change", !settled.contentEquals(insideBefore))
        val first = frames.indexOfFirst { !it.contentEquals(insideBefore) }
        assertTrue("The position first changes on frame ${first + 1}", first in 0..2)
        assertEquals(
            "Frames after the position first changes, on frame ${first + 1}, that differ from " +
                "how it settles",
            emptyList<Int>(),
            (first until frames.size).filter { !frames[it].contentEquals(settled) }.map { it + 1 },
        )
    }

    /** A saved recording on Now playing in the tabletop posture: fewer steps than on the others. */
    protected fun assertARecordingKeepsStillInTheTabletopPosture() {
        graph.player.state.value = pausedStation
        graph.player.progress.value = progress
        compose.showNowPlaying(graph, layout = WindowLayout(tabletop = true))
        walkPositions(
            listOf(
                Triple("a saved recording loaded", pausedRecording, Duration.ZERO),
                Triple("the recording playing", SampleData.playingRecording, 4.seconds),
                Triple("a seek", SampleData.playingRecording, 16.minutes),
                Triple("the recording ended", pausedRecording, SampleData.recordingAac.duration),
                Triple("a station loaded in its place", pausedStation, Duration.ZERO),
            ),
        )
    }

    /**
     * The heart comes into the room kept for it once the favourites are read, then fills and
     * empties, each a cross-fade in place: nothing moves.
     */
    protected fun assertTheHeartComesAndFillsInPlace(pane: Boolean = false) {
        graph.favourites.reads.value = Reads.Hang
        // A page chosen opens without asking the favourites, whose reads wait here.
        graph.opensOnStations()
        showInFrame(pane)
        assertStep("the song", SampleData.playing.copy(status = PlayerStatus.Paused), RULE)
        val heart = MotionRule(CROSSFADE_MILLIS)
        try {
            // Harbour Jazz is a favourite in the sample data: the heart comes filled.
            compose.assertMotion(heart) { graph.favourites.reads.value = Reads.Answer }
            compose.onNodeWithContentDescription("Remove from favourites").fetchSemanticsNode()
            compose.assertMotion(heart) {
                runBlocking { graph.favourites.remove(SampleData.harbourJazz.id) }
            }
            compose.onNodeWithContentDescription("Add to favourites").fetchSemanticsNode()
            compose.assertMotion(heart) {
                runBlocking { graph.favourites.add(SampleData.harbourJazz.id) }
            }
        } catch (failure: AssertionError) {
            throw AssertionError("The heart: ${failure.message}", failure)
        }
    }

    /**
     * A song that takes more lines changes the song's room smoothly, what is above it moving with
     * it, steadily, and one that takes fewer gives the room back; the controls under it stay. The
     * room changes size, so the song is held by its nodes, not judged as an area.
     */
    protected fun assertASongOfMoreLinesChangesItsRoomSmoothly(pane: Boolean = false) {
        showInFrame(pane)
        val paused = SampleData.playing.copy(status = PlayerStatus.Paused)
        assertStep("the song", paused, RULE)
        val room = MotionRule(ROOM_MILLIS, mayMove = hasTestTag(NOW_PLAYING_TAG))
        assertStep("a song of more lines", paused.copy(song = SongState.Known(longSong)), room)
        compose.onNodeWithText(longSong.title!!).fetchSemanticsNode()
        assertStep("a song of fewer lines", paused.copy(song = nextSong), room)
    }

    /**
     * A station whose name takes more lines than the last's, and one whose takes fewer: the artwork
     * moves with the text's room, steadily, as for a song of more lines, and nothing jumps.
     */
    protected fun assertAStationOfMoreLinesMovesTheArtworkSmoothly(show: () -> Unit) {
        show()
        val paused = SampleData.playing.copy(status = PlayerStatus.Paused)
        assertStep("the song", paused, RULE)
        val room = MotionRule(ROOM_MILLIS, mayMove = hasTestTag(NOW_PLAYING_TAG))
        val long = paused.copy(item = PlayerItem.LiveStation(SampleData.longName))
        assertStep("a station of more lines", long, room)
        assertStep("a station of fewer lines", paused, room)
    }

    protected companion object {
        /** The load of another station in place of one, in the walk's loads. */
        const val NEXT_STATION = "the next station loaded"

        /**
         * A change of state, as the walk holds each step. The playing line and the loading ring
         * move by themselves while they show, and so does the playing icon of the favourite playing
         * on the page beside the pane while its sound plays or it loads.
         */
        val RULE =
            MotionRule(
                limitMillis = 500,
                movesByItself =
                    hasTestTag(PLAYING_LINE_TAG) or
                        hasTestTag(LOADING_RING_TAG) or
                        hasTestTag(PLAYING_ICON_TAG),
            )

        /** The heart's cross-fade, at the fast effects spring. */
        const val CROSSFADE_MILLIS = 100L

        /** The song's room changing size at the default spatial spring. */
        const val ROOM_MILLIS = 400L

        /** The frames a change of position is held for: longer than any of the player's changes. */
        const val POSITION_FRAMES = 36

        /** The sleep timer's longest choice, whose time, 1:30:00, is the widest it shows. */
        val SLEEP_TIMER_SET = 90.minutes
    }
}

/** The walks at xhdpi, where every dp is a whole number of pixels, and the other checks. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class NowPlayingStatesMotionTest : NowPlayingStatesWalks() {
    @Test
    fun onAPhone() {
        showInFrame()
        assertEachStepKeepsStill()
    }

    @Test
    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    fun inTheCentredColumn() {
        showInFrame()
        assertEachStepKeepsStill()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun inThePane() {
        showInFrame(pane = true)
        assertEachStepKeepsStill()
    }

    @Test
    @Config(qualifiers = "w915dp-h412dp-xhdpi")
    fun inTwoColumns() {
        showInFrame()
        assertEachStepKeepsStill()
    }

    /** Two columns in a window so short that the controls start at the column's start. */
    @Test
    @Config(qualifiers = "w915dp-h340dp-xhdpi")
    fun inTwoColumnsInAShortWindow() {
        showInFrame()
        assertEachStepKeepsStill()
    }

    @Test
    fun inTheTabletopPosture() {
        showInTheTabletopPosture()
        assertEachStepKeepsStill()
    }

    /**
     * Record and Stop each ask first: the question comes over the page, a window of its own, which
     * the check of the page's content leaves out, and nothing on the page changes as it comes or as
     * Cancel closes it. The answer Record or Stop changes the page as a recording starting or
     * stopping does, in place.
     */
    @Test
    fun theQuestionsBeforeARecordingStartsAndStopsMoveNothing() {
        showInFrame()
        assertStep("playing with the song", SampleData.playing, RULE)
        val still = MotionRule(limitMillis = 0, movesByItself = RULE.movesByItself)
        val steps: List<Triple<String, String, PlayerState>> =
            listOf(
                Triple("Record", "Record", SampleData.recording),
                Triple("Stop recording", "Stop", SampleData.playing),
            )
        for ((button, answer, after) in steps) {
            for ((what, pressed) in
                listOf(
                    "$button's question" to label(button),
                    "$button's question cancelled" to inDialog("Cancel"),
                    "$button's question again" to label(button),
                )) {
                try {
                    compose.assertMotion(still) { pressed.performClick() }
                } catch (failure: AssertionError) {
                    throw AssertionError("$what: ${failure.message}", failure)
                }
            }
            try {
                compose.assertMotion(RULE) {
                    inDialog(answer).performClick()
                    graph.player.state.value = after
                }
            } catch (failure: AssertionError) {
                throw AssertionError("$button answered: ${failure.message}", failure)
            }
        }
    }

    @Test fun onAPhoneARecordingKeepsStill() = assertARecordingKeepsStill()

    @Test
    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    fun inTheCentredColumnARecordingKeepsStill() = assertARecordingKeepsStill()

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun inThePaneARecordingKeepsStill() = assertARecordingKeepsStill(pane = true)

    @Test
    @Config(qualifiers = "w915dp-h412dp-xhdpi")
    fun inTwoColumnsARecordingKeepsStill() = assertARecordingKeepsStill()

    @Test
    @Config(qualifiers = "w915dp-h340dp-xhdpi")
    fun inTwoColumnsInAShortWindowARecordingKeepsStill() = assertARecordingKeepsStill()

    @Test
    fun inTheTabletopPostureARecordingKeepsStill() =
        assertARecordingKeepsStillInTheTabletopPosture()

    @Test fun onAPhoneTheHeartComesAndFillsInPlace() = assertTheHeartComesAndFillsInPlace()

    @Test
    @Config(qualifiers = "en-rGB-w1280dp-h800dp-xhdpi")
    fun inThePaneTheHeartComesAndFillsInPlace() = assertTheHeartComesAndFillsInPlace(pane = true)

    @Test
    @Config(qualifiers = "en-rGB-w915dp-h412dp-xhdpi")
    fun inTwoColumnsTheHeartComesAndFillsInPlace() = assertTheHeartComesAndFillsInPlace()

    @Test
    fun onAPhoneASongOfMoreLinesChangesItsRoomSmoothly() =
        assertASongOfMoreLinesChangesItsRoomSmoothly()

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun inThePaneASongOfMoreLinesChangesItsRoomSmoothly() =
        assertASongOfMoreLinesChangesItsRoomSmoothly(pane = true)

    @Test
    @Config(qualifiers = "w915dp-h412dp-xhdpi")
    fun inTwoColumnsASongOfMoreLinesChangesItsRoomSmoothly() =
        assertASongOfMoreLinesChangesItsRoomSmoothly()

    @Test
    fun onAPhoneAStationOfMoreLinesMovesTheArtworkSmoothly() =
        assertAStationOfMoreLinesMovesTheArtworkSmoothly {
            showInFrame()
        }

    @Test
    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    fun inTheCentredColumnAStationOfMoreLinesMovesTheArtworkSmoothly() =
        assertAStationOfMoreLinesMovesTheArtworkSmoothly {
            showInFrame()
        }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun inThePaneAStationOfMoreLinesMovesTheArtworkSmoothly() =
        assertAStationOfMoreLinesMovesTheArtworkSmoothly {
            showInFrame(pane = true)
        }

    @Test
    fun inTheTabletopPostureAStationOfMoreLinesMovesTheArtworkSmoothly() =
        assertAStationOfMoreLinesMovesTheArtworkSmoothly {
            showInTheTabletopPosture()
        }

    /**
     * Play after Pause connects again, and a quick stream plays within 80 ms, so that "Connecting"
     * and the song not known are never seen: the song and the status line come back as they were at
     * once, not after a fade turned back. This compares the pixels of the pane above the controls,
     * on every frame from the one after the player plays again, with those before; in the pane the
     * playing line is still.
     */
    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun aConnectingTooShortToBeSeenLeavesTheSongAndTheStatusAsTheyWere() {
        val paused = SampleData.playing.copy(status = PlayerStatus.Paused)
        graph.player.state.value = paused
        compose.setContent { RadioHzApp(graph) }
        compose.waitForIdle()
        val pane = compose.onNodeWithTag(FrameTags.PANE)
        val above =
            (compose.onNodeWithContentDescription("Play").fetchSemanticsNode().boundsInRoot.top -
                    pane.fetchSemanticsNode().boundsInRoot.top)
                .toInt()
        fun abovePixels(): List<Int> {
            val map = pane.captureToImage().toPixelMap()
            return (0 until above).flatMap { y ->
                (0 until map.width).map { x -> map[x, y].toArgb() }
            }
        }
        val before = abovePixels()

        compose.mainClock.autoAdvance = false
        try {
            graph.player.state.value =
                paused.copy(status = PlayerStatus.Connecting, song = SongState.NotKnownYet)
            repeat(5) {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
            }
            graph.player.state.value = SampleData.playing
            val changed =
                (1..25).map { frame ->
                    compose.mainClock.advanceTimeByFrame()
                    compose.waitForIdle()
                    val now = abovePixels()
                    frame to before.indices.count { now[it] != before[it] }
                }
            assertEquals(
                "Pixels above the controls that differ from before, by frame after playing",
                emptyList<Pair<Int, Int>>(),
                changed.filter { it.second > 0 },
            )
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }
}

/** The walks at 420dpi, a density of 2.625, where sizes in dp round to the pixel unlike text. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class NowPlayingStatesMotionAt420DpiTest : NowPlayingStatesWalks() {
    @Test
    @Config(qualifiers = "w411dp-h891dp-420dpi")
    fun onAPhoneAt420dpi() {
        showInFrame()
        assertEachStepKeepsStill()
    }

    @Test
    @Config(qualifiers = "w700dp-h1000dp-420dpi")
    fun inTheCentredColumnAt420dpi() {
        showInFrame()
        assertEachStepKeepsStill()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-420dpi")
    fun inThePaneAt420dpi() {
        showInFrame(pane = true)
        assertEachStepKeepsStill()
    }

    @Test
    @Config(qualifiers = "w915dp-h412dp-420dpi")
    fun inTwoColumnsAt420dpi() {
        showInFrame()
        assertEachStepKeepsStill()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-420dpi")
    fun inTheTabletopPostureAt420dpi() {
        showInTheTabletopPosture()
        assertEachStepKeepsStill()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-420dpi")
    fun onAPhoneAt420dpiARecordingKeepsStill() = assertARecordingKeepsStill()

    @Test
    @Config(qualifiers = "w411dp-h891dp-420dpi")
    fun inTheTabletopPostureAt420dpiARecordingKeepsStill() =
        assertARecordingKeepsStillInTheTabletopPosture()
}

/** The walks with text at 200%, where every line takes more room. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class NowPlayingStatesMotionAtLargeTextTest : NowPlayingStatesWalks() {
    @Test
    @Config(fontScale = 2f)
    fun onAPhoneWithLargeText() {
        showInFrame()
        assertEachStepKeepsStill()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi", fontScale = 2f)
    fun inThePaneWithLargeText() {
        showInFrame(pane = true)
        assertEachStepKeepsStill()
    }

    @Test
    @Config(fontScale = 2f)
    fun withLargeTextARecordingKeepsStill() = assertARecordingKeepsStill()

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi", fontScale = 2f)
    fun inThePaneWithLargeTextARecordingKeepsStill() = assertARecordingKeepsStill(pane = true)

    // Taller than a phone: at 891 dp the artwork, at its smallest while the long song shows, grows
    // only in the room's last frames, 9 dp in two, which the check takes for a jump; here it moves
    // steadily with the room.
    @Test
    @Config(qualifiers = "+h1000dp", fontScale = 2f)
    fun withLargeTextASongOfMoreLinesChangesItsRoomSmoothly() =
        assertASongOfMoreLinesChangesItsRoomSmoothly()
}
