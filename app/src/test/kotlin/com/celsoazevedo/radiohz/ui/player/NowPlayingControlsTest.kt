package com.celsoazevedo.radiohz.ui.player

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Now playing's controls and recording line keep their place (docs/features/player.md, what it
 * shows) whatever the station's name, the song, the player's state, whether a recording is in
 * progress and whether the sleep timer shows the time left, on each layout: the page on phones, the
 * centred column, the pane and the two columns of a phone held sideways, each in the frame, and the
 * tabletop posture; and that the pane in the frame scrolls to each of them at large text.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class NowPlayingControlsTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()

    /** Shows the frame playing [SampleData.recording] and opens Now playing, unless in the pane. */
    private fun showInFrame(pane: Boolean = false) {
        graph.player.state.value = SampleData.recording
        graph.player.progress.value = SampleData.recordingProgress
        compose.setContent { RadioHzApp(graph) }
        if (!pane) compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.waitForIdle()
    }

    @Test fun onAPhone() = inFrame()

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun onASmallPhone() = inFrame()

    @Test @Config(qualifiers = "w700dp-h1000dp-xhdpi") fun inTheCentredColumn() = inFrame()

    /** A foldable open, expanded but too narrow for the pane. */
    @Test @Config(qualifiers = "w840dp-h900dp-xhdpi") fun inTheWiderCentredColumn() = inFrame()

    /** The narrowest window with the pane. */
    @Test
    @Config(qualifiers = "w1200dp-h800dp-xhdpi")
    fun inTheNarrowestPane() = inFrame(pane = true)

    @Test @Config(qualifiers = "w1280dp-h800dp-xhdpi") fun inThePane() = inFrame(pane = true)

    /** A phone held sideways: two columns, the artwork beside the rest. */
    @Test @Config(qualifiers = "w915dp-h412dp-xhdpi") fun inTwoColumns() = inFrame()

    /**
     * In Burmese, whose digits are not all equally wide, the time left moves neither Play or Pause
     * nor Record or Stop on a small phone; the sleep timer's room is checked for every time in
     * [SleepTimerRoomTest].
     */
    @Test
    @Config(qualifiers = "my-rMM-w360dp-h640dp-xhdpi")
    fun inBurmeseOnASmallPhone() {
        showInFrame()
        val expected = controls(SampleData.recording).subList(1, 3)
        listOf(90.minutes, 89.minutes + 59.seconds).forEach { left ->
            graph.player.progress.value = SampleData.recordingProgress.copy(sleepTimerLeft = left)
            assertEquals(
                "Play or Pause and Record or Stop with the sleep timer at $left",
                expected,
                controls(SampleData.recording.copy(sleepTimerSet = true)).subList(1, 3),
            )
        }
    }

    @Test
    fun inTheTabletopPosture() {
        graph.player.state.value = SampleData.recording
        graph.player.progress.value = SampleData.recordingProgress
        compose.showNowPlaying(graph, layout = WindowLayout(tabletop = true))
        assertControlsStayPut()
    }

    /**
     * At large text the pane scrolls, with nothing cut off and every control in reach. The whole
     * pane's accessibility at large text is checked in [NowPlayingScreenTest].
     */
    @Test
    @Config(qualifiers = "w1200dp-h800dp-xhdpi", fontScale = 2f)
    fun thePaneScrollsToEveryControlAtLargeText() {
        showInFrame(pane = true)

        compose.assertNoTextCutOff()
        listOf(
                hasContentDescription("Sleep timer"),
                hasContentDescription("Pause"),
                hasContentDescription("Stop recording"),
                hasText("Recording · 12:48 · 12.3 MB"),
            )
            .forEach { compose.onNode(it.inPlayer()).performScrollTo().assertIsDisplayed() }
    }

    private fun inFrame(pane: Boolean = false) {
        showInFrame(pane)
        assertControlsStayPut()
    }

    /**
     * Shows each state in turn and checks that the controls, and the recording line while there is
     * one, are where they are for [SampleData.recording].
     */
    private fun assertControlsStayPut() {
        val base = SampleData.recording
        val expected = controls(base)
        assertEquals("the controls and the recording line", 4, expected.size)
        val nameHeight = bounds(hasText(SampleData.harbourJazz.name)).height
        val songHeight = bounds(hasText("Low Tide")).height
        val longName =
            base.copy(item = PlayerItem.LiveStation(SampleData.harbourJazz.copy(name = LONG_NAME)))
        val longSong = base.copy(song = SongState.Known(Song(LONG_SONG, "Blue Pier Quartet", null)))
        val states =
            listOf(
                "a long name" to longName,
                "a long song" to longSong,
                "no song info" to base.copy(song = SongState.None),
                "a song not known yet" to base.copy(song = SongState.NotKnownYet),
                "connecting" to base.copy(status = PlayerStatus.Connecting),
                "reconnecting" to base.copy(status = PlayerStatus.Reconnecting),
                "paused" to base.copy(status = PlayerStatus.Paused),
                "waiting for the network" to base.copy(status = PlayerStatus.WaitingForNetwork),
                "an error" to base.copy(status = PlayerStatus.Error),
            )
        states.forEach { (what, state) -> assertEquals(what, expected, controls(state)) }
        // Not recording: the controls stay, and the recording line's space is kept under them.
        assertEquals("not recording", expected.dropLast(1), controls(SampleData.playing))
        // The sleep timer shows the time left, as wide as it needs and never narrower than its
        // round
        // button, by the edge it is held by; Play or Pause, Record or Stop and the recording line
        // stay.
        listOf(29.minutes + 59.seconds, 89.minutes + 59.seconds).forEach { left ->
            graph.player.progress.value = SampleData.recordingProgress.copy(sleepTimerLeft = left)
            val timerSet = controls(base.copy(sleepTimerSet = true))
            val (round, shown) = expected[0] to timerSet[0]
            assertTrue("the sleep timer at $left", shown.width >= round.width)
            assertTrue(
                "the sleep timer at $left keeps an edge",
                shown.left == round.left || shown.right == round.right,
            )
            assertEquals("the sleep timer at $left", expected.drop(1), timerSet.drop(1))
        }
        graph.player.progress.value = SampleData.recordingProgress

        // The long name and song take more lines than the short ones, as the test means them to.
        show(longName)
        assertTrue(bounds(hasText(LONG_NAME)).height > nameHeight)
        show(longSong)
        assertTrue(bounds(hasText(LONG_SONG)).height > songHeight)
    }

    private fun show(state: PlayerState) {
        graph.player.state.value = state
        compose.waitForIdle()
    }

    /**
     * The bounds of the sleep timer, set or not, Play or Pause and Record or Stop for [state], and
     * of the recording line when it shows, in pixels.
     */
    private fun controls(state: PlayerState): List<Rect> {
        show(state)
        val controls =
            listOf(
                hasContentDescription("Sleep timer", substring = true),
                hasContentDescription("Pause") or hasContentDescription("Play"),
                hasContentDescription("Record") or hasContentDescription("Stop recording"),
            )
        val line = hasText("Recording · 12:48 · 12.3 MB")
        val shown = compose.onAllNodes(line.inPlayer()).fetchSemanticsNodes().isNotEmpty()
        return (controls + if (shown) listOf(line) else emptyList()).map(::bounds)
    }

    private fun bounds(matcher: SemanticsMatcher): Rect =
        compose.onNode(matcher.inPlayer()).fetchSemanticsNode().boundsInRoot

    /** Only in Now playing, not on the page beside the pane. */
    private fun SemanticsMatcher.inPlayer() = this and hasAnyAncestor(hasTestTag(NOW_PLAYING_TAG))

    private companion object {
        const val LONG_NAME = "Harbour Jazz and Blues from the Bristol Waterfront at Night"
        const val LONG_SONG =
            "Low Tide at the Harbour Wall, Recorded Live from the Old Pier on a Summer Evening"
    }
}
