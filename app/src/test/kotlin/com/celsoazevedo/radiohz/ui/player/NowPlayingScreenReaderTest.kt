package com.celsoazevedo.radiohz.ui.player

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.announcedWhile
import com.celsoazevedo.radiohz.testing.menuActions
import com.celsoazevedo.radiohz.testing.screenReaderOn
import com.celsoazevedo.radiohz.testing.screenReaderStops
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * What a screen reader hears from Now playing while the user listens (docs/features/player.md,
 * accessibility). A live region is announced when what it holds changes, not when it first appears,
 * so each part that announces is there before its text changes.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class NowPlayingScreenReaderTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()

    private fun show(
        state: PlayerState = SampleData.playing,
        progress: PlayerProgress = PlayerProgress(),
        pane: Boolean = false,
    ) {
        graph.player.state.value = state
        graph.player.progress.value = progress
        compose.showNowPlaying(graph, pane = pane)
    }

    private fun setState(state: PlayerState) {
        graph.player.state.value = state
        compose.waitForIdle()
    }

    private val politeLiveRegion =
        SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    private fun liveRegions(): List<SemanticsNode> =
        compose.onAllNodes(politeLiveRegion).fetchSemanticsNodes()

    /** The status line's live region: the last, under the song's. */
    private fun statusRegions(): List<SemanticsNode> = liveRegions().takeLast(1)

    /** The song's live region, above the status line's, on the page. */
    private fun songRegion(): SemanticsNode = liveRegions().dropLast(1).single()

    /** The text the node and those under it hold, as a screen reader reads a live region. */
    private fun SemanticsNode.text(): String =
        (config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                children.map { it.text() }.filter { it.isNotEmpty() })
            .joinToString()

    @Test
    fun eachChangeOfStateIsAnnouncedFromTheOneStatusLine() {
        show()
        val line = statusRegions().single()
        assertEquals("the playing line is not read", "", line.text())

        listOf(
                PlayerStatus.Reconnecting to "Reconnecting",
                PlayerStatus.WaitingForNetwork to "Waiting for network",
                PlayerStatus.Connecting to "Connecting",
                // With its Retry, which the region holds too.
                PlayerStatus.Error to "Could not play this station, Retry",
                PlayerStatus.Paused to "",
            )
            .forEach { (status, text) ->
                setState(SampleData.playing.copy(status = status))
                val now = statusRegions().single()
                assertEquals("$status from the same line", line.id, now.id)
                assertEquals("$status", text, now.text())
            }
    }

    /**
     * What a screen reader hears as the status changes: each new status once, also one waiting
     * status after another, which changes only the text in the line.
     */
    @Test
    fun eachNewStatusIsHeardOnce() {
        screenReaderOn()
        show(SampleData.playing.copy(status = PlayerStatus.Connecting))

        fun heardFor(status: PlayerStatus) = compose.announcedWhile {
            setState(SampleData.playing.copy(status = status))
        }

        assertEquals(listOf(listOf("Reconnecting")), heardFor(PlayerStatus.Reconnecting))
        assertEquals(
            listOf(listOf("Waiting for network")),
            heardFor(PlayerStatus.WaitingForNetwork),
        )
        assertEquals(
            listOf(listOf("Could not play this station", "Retry Harbour Jazz")),
            heardFor(PlayerStatus.Error),
        )
    }

    @Test
    fun aSavedRecordingThatCannotBePlayedIsAnnouncedFromALineThatWasThere() {
        show(SampleData.playingRecording)
        val line = statusRegions().single()
        assertEquals("", line.text())

        setState(SampleData.playingRecording.copy(status = PlayerStatus.Error))

        val now = statusRegions().single()
        assertEquals(line.id, now.id)
        assertEquals("Could not play this recording", now.text())
    }

    @Test
    fun eachSongIsAnnouncedOnceOnThePage() {
        show(SampleData.playing.copy(song = SongState.NotKnownYet))
        val line = songRegion()
        assertEquals("", line.text())

        setState(SampleData.playing)
        assertEquals(line.id, songRegion().id)
        assertEquals("Low Tide, Blue Pier Quartet", songRegion().text())

        setState(SampleData.playing.copy(song = SongState.Known(Song("A - B", "Kora Sun", "Dune"))))
        assertEquals(line.id, songRegion().id)
        assertEquals("Dune, Kora Sun", songRegion().text())
        // The song row still says where it leads.
        compose
            .onNode(hasText("Dune"))
            .assert(
                SemanticsMatcher("opens Tracks") {
                    it.config.getOrNull(SemanticsActions.OnClick)?.label ==
                        "Show songs played on Harbour Jazz"
                },
            )
    }

    /** Beside the pane the user is in another page, so song changes are not read out to them. */
    @Test
    @Config(qualifiers = "w400dp-h800dp-xhdpi")
    fun thePaneDoesNotAnnounceSongs() {
        show(pane = true)

        assertEquals(1, liveRegions().size)
        assertEquals("", statusRegions().single().text())
    }

    /** What counts every second is read when reached, never re-read as it changes. */
    @Test
    fun theRecordingTimeAndTheSleepTimerAreNotLiveRegions() {
        show(
            SampleData.recording.copy(sleepTimerSet = true),
            SampleData.recordingProgress.copy(sleepTimerLeft = 29.minutes + 59.seconds),
        )

        compose
            .onNodeWithText("Recording · 12:48 · 12.3 MB")
            .assert(!hasAnyAncestor(politeLiveRegion))
        compose
            .onNodeWithContentDescription("Sleep timer: 29:59 left")
            .assert(!hasAnyAncestor(politeLiveRegion) and !politeLiveRegion)
    }

    /**
     * The button opens a sheet, a window that screen readers announce by its title as it opens, not
     * a menu: it offers neither Expand nor Collapse, off or while set.
     */
    @Test
    fun theSleepTimerButtonOffersNoMenuActions() {
        show()

        listOf("Sleep timer", "Sleep timer: 29:59 left").forEach { label ->
            if (label != "Sleep timer") {
                graph.player.progress.value =
                    PlayerProgress(sleepTimerLeft = 29.minutes + 59.seconds)
                setState(SampleData.playing.copy(sleepTimerSet = true))
            }
            val button = compose.onNodeWithContentDescription(label)
            assertEquals(label, emptyList<Int>(), button.menuActions())
        }
    }

    /**
     * Opening the page is announced by its title, as a sheet's is; the pane, always there, is not.
     */
    @Test
    fun thePageIsAPaneTitledNowPlaying() {
        show()

        compose
            .onNodeWithTag(NOW_PLAYING_TAG)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Now playing"))
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp-xhdpi")
    fun thePaneHasNoPaneTitle() {
        show(pane = true)

        compose
            .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))
            .assertCountEquals(0)
    }

    /**
     * The chip on the artwork is not read: the station's name reads what it says, "Live" or
     * "Recording", as its state, once, on the page and in the pane (docs/features/player.md,
     * accessibility).
     */
    @Test
    fun theStationsNameReadsLiveForALiveStationAndTheChipIsNotRead() {
        show()

        assertTheNameReads(SampleData.harbourJazz.name, "Live")
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp-xhdpi")
    fun inThePaneTheStationsNameReadsLiveAndTheChipIsNotRead() {
        show(pane = true)

        assertTheNameReads(SampleData.harbourJazz.name, "Live")
    }

    @Test
    fun theStationsNameReadsRecordingForASavedRecordingAndTheChipIsNotRead() {
        show(SampleData.playingRecording)

        assertTheNameReads(SampleData.recordingAac.station.name, "Recording")
    }

    /** Asserts that the station's [name] reads [state] as its state, and nothing reads the chip. */
    private fun assertTheNameReads(name: String, state: String) {
        val stops = compose.screenReaderStops()
        assertEquals(
            "$stops",
            listOf("[heading, $state]"),
            stops.filter { it.startsWith(name) }.map { it.substringAfter(name).trim() },
        )
        assertEquals(emptyList<String>(), stops.filter { "LIVE" in it || "REC" in it })
    }

    /**
     * The swipe down is an extra: the page gives screen readers nothing for it, so its actions are
     * those of its parts, and the close button stays the labelled way to close.
     */
    @Test
    fun theSwipeAddsNothingForScreenReaders() {
        show()

        val page = compose.onNodeWithTag(NOW_PLAYING_TAG).fetchSemanticsNode().config
        listOf(
                SemanticsActions.ScrollBy,
                SemanticsActions.CustomActions,
                SemanticsActions.OnClick,
                SemanticsActions.Dismiss,
            )
            .forEach { assertEquals("$it", false, it in page) }
        compose.onNodeWithContentDescription("Close player").assert(hasClickAction())
    }
}
