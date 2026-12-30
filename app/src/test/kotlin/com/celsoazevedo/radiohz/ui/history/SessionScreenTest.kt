package com.celsoazevedo.radiohz.ui.history

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A listening session's songs on their own page (docs/features/history.md, session detail): its
 * header, Listen, the songs, Back, and its states. The clock is at [SampleData.NOW] in UTC.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class SessionScreenTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()
    private val navigator = RecordingNavigator()

    @Test
    fun showsTheStationTheDayAndSpanListenAndTheSongsNewestFirst() {
        compose.showSession(graph, SampleData.sessionWithSongs.id, navigator)

        compose.onNodeWithText("History").assertIsDisplayed()
        compose.onNodeWithText(SampleData.rightToLeft.name).assertIsDisplayed()
        compose.onNodeWithText("Fri 4 Dec, 18:30 - 19:20").assertIsDisplayed()
        compose.onNodeWithText("Listen").assertIsDisplayed()
        compose
            .onNode(hasText("19:10") and hasText("Station identification", substring = true))
            .assertIsDisplayed()
        compose
            .onNode(hasText("18:35") and hasText("Sunrise") and hasText("Lina Saleh"))
            .assertIsDisplayed()
        compose.assertAccessible()
    }

    /**
     * The songs are one group, as a day's in Tracks: each on the group's colour, the first with the
     * large corners at its top and the last at its bottom, where the page shows.
     */
    @Test
    fun theSongsAreOneGroup() {
        compose.showSession(graph, SampleData.sessionWithSongs.id)

        val page = compose.onRoot().captureToImage().toPixelMap()
        val songs =
            compose
                .onAllNodes(hasText("18:", substring = true) or hasText("19:", substring = true))
                .fetchSemanticsNodes()
                .filterNot { SemanticsProperties.Heading in it.config }
                .map { it.boundsInRoot }
        assertEquals(3, songs.size)
        // Inside a small corner, and outside a large one.
        val inset = with(compose.density) { 2.dp.roundToPx() }
        val surface = page[0, songs[0].center.y.toInt()]
        val group = page[songs[0].left.toInt() + inset, songs[0].center.y.toInt()]
        assertNotEquals(surface, group)
        fun corners(y: (Rect) -> Int) = songs.map { page[it.left.toInt() + inset, y(it)] }
        assertEquals(listOf(surface, group, group), corners { it.top.toInt() + inset })
        assertEquals(listOf(group, group, surface), corners { it.bottom.toInt() - inset })
    }

    @Test
    fun theStationAndTheDayAndSpanReadAsOneHeading() {
        compose.showSession(graph, SampleData.sessionWithSongs.id)

        compose
            .onNode(hasText(SampleData.rightToLeft.name) and hasText("Fri 4 Dec, 18:30 - 19:20"))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    @Test
    fun theSessionInProgressReadsNow() {
        compose.showSession(graph, SampleData.sessionInProgress.id)

        compose.onNodeWithText("Today, 17:50 - now").assertIsDisplayed()
        compose.onNodeWithText("Low Tide").assertIsDisplayed()
    }

    @Test
    fun listenPlaysTheStation() {
        compose.showSession(graph, SampleData.sessionWithSongs.id)

        compose.onNodeWithText("Listen").performClick()

        assertEquals(
            listOf(FakeRadioPlayer.Command.PlayStation(SampleData.rightToLeft.id)),
            graph.player.commands,
        )
    }

    @Test
    fun listenWhileRecordingAsksFirst() {
        graph.player.state.value = SampleData.recording
        compose.showSession(graph, SampleData.sessionWithSongs.id)

        compose.onNodeWithText("Listen").performClick()

        compose.onNodeWithText("Stop the recording?").assertIsDisplayed()
        assertEquals(emptyList<FakeRadioPlayer.Command>(), graph.player.commands)
        compose.assertAccessible()
    }

    @Test
    fun theCopyButtonCopiesTheSong() {
        compose.showSession(graph, SampleData.sessionInProgress.id)

        compose.onNodeWithContentDescription("Copy Night Ferry").performClick()

        compose.onNodeWithContentDescription("Copy Night Ferry").assertIsDisplayed()
    }

    @Test
    fun backReturnsToThePreviousPage() {
        compose.showSession(graph, SampleData.sessionWithSongs.id, navigator)

        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf(RecordingNavigator.BACK), navigator.calls)
    }

    @Test
    fun aSessionWhoseStationSentNoSongInformationSaysSo() {
        compose.showSession(graph, SampleData.sessionNoSongInfo.id)

        compose.onNodeWithText("No song info").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun aSessionWhoseSongsWereClearedHasNoSongs() {
        compose.showSession(graph, SampleData.sessionTracksCleared.id)

        compose.onNodeWithText("No songs").assertIsDisplayed()
    }

    /** On a phone held sideways, where the page scrolls whole: the songs go as they fade out. */
    @Test
    fun songsClearedWhileTheyShowSidewaysGiveWayToNoSongs() {
        compose.showSession(graph, SampleData.sessionWithSongs.id, short = true)
        compose.onNodeWithText("Listen").assertIsDisplayed()

        runBlocking { graph.history.clearTracks() }
        compose.waitForIdle()

        compose.onNodeWithText("No songs").assertIsDisplayed()
        compose.onNodeWithText("Listen").assertIsDisplayed()
    }

    @Test
    fun isLoadingWhileTheSessionIsRead() {
        graph.history.reads.value = Reads.Hang
        compose.showSession(graph, SampleData.sessionWithSongs.id)

        compose.onNodeWithContentDescription("Loading").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun aSessionThatCannotBeReadShowsAnErrorAndRetryRecovers() {
        graph.history.reads.value = Reads.Fail
        compose.showSession(graph, SampleData.sessionWithSongs.id)

        compose.onNodeWithText("Could not read your listening history").assertIsDisplayed()
        compose.assertAccessible()
        graph.history.reads.value = Reads.Answer
        compose.onNodeWithText("Retry").performClick()

        compose.onNodeWithText("Listen").assertIsDisplayed()
    }

    @Test
    fun thePageClosesWhenItsSessionNoLongerExists() {
        compose.showSession(graph, SampleData.sessionWithSongs.id, navigator)
        compose.onNodeWithText("Listen").assertIsDisplayed()

        runBlocking { graph.history.clearSessions() }
        compose.waitForIdle()

        assertEquals(listOf(RecordingNavigator.BACK), navigator.calls)
    }
}

/** Every History screen at 200% text: nothing cut off, every target large enough. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi", fontScale = 2f)
class HistoryLargeTextTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    @Test
    fun listening() {
        compose.showHistory(graph)
        compose.assertAccessible()
        compose.onNode(hasVerticalList()).performScrollToNode(hasText("Fri 4 Dec"))
        compose.assertAccessible()
    }

    @Test
    fun tracks() {
        compose.showHistory(graph, tab = HistoryTab.Tracks)
        compose.assertAccessible()
    }

    @Test
    fun tracksFiltered() {
        compose.showHistory(graph, tab = HistoryTab.Tracks, stationId = SampleData.longName.id)
        compose.assertAccessible()
    }

    @Test
    fun session() {
        compose.showSession(graph, SampleData.sessionWithSongs.id)
        compose.assertAccessible()
    }

    /** On a short window the header scrolls, with the message under it. */
    @Test
    @Config(qualifiers = "+w780dp-h360dp")
    fun aSessionWithNoSongsOnAShortWindow() {
        compose.showSession(graph, SampleData.sessionTracksCleared.id, short = true)
        compose.onNodeWithText("No songs").performScrollTo().assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "+w800dp-h800dp")
    fun listeningBesideASessionsSongs() {
        compose.showHistory(graph, width = WidthClass.Expanded)
        compose.onNodeWithText("Listen").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun theStates() {
        graph.history.reads.value = Reads.Fail
        compose.showHistory(graph)
        compose.assertAccessible()
    }
}
