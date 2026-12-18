package com.celsoazevedo.radiohz.ui.history

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.isScrolledToTheTop
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.clipboardText
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Features
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import com.celsoazevedo.radiohz.ui.navigation.Tab
import com.celsoazevedo.radiohz.ui.recordings.RecordingsScreen
import com.celsoazevedo.radiohz.ui.recordings.RecordingsViewModel
import java.time.Duration
import java.util.Locale
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The History page (docs/features/history.md): Listening, Tracks and the Recordings tab, their
 * states and actions, at each window size where the layout differs. The clock is at
 * [SampleData.NOW] in UTC and times are 24-hour.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class HistoryScreenTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()
    private val navigator = RecordingNavigator()

    private val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun list() = compose.onNode(hasVerticalList())

    /** Scrolls the list to the node with [text] and returns it. */
    private fun scrolledTo(text: String) =
        list().performScrollToNode(hasText(text, substring = true)).let {
            compose.onNodeWithText(text, substring = true)
        }

    // The page.

    @Test
    fun thePageHasItsTitleTheAppMenuAndTheThreeTabs() {
        compose.showHistory(graph)

        compose.onNodeWithText("History").assert(heading)
        compose.onNodeWithContentDescription("More options").assertIsDisplayed()
        compose.onNode(hasText("Listening") and isSelected()).assertIsDisplayed()
        compose.onNodeWithText("Tracks").assertIsDisplayed()
        compose.onNodeWithText("Recordings").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun choosingATabShowsItsContentWithoutLeavingThePage() {
        compose.showHistory(graph, navigator)

        compose.onNodeWithText("Tracks").performClick()
        compose.onNodeWithText("Tracks").assertIsSelected()
        compose.onNodeWithText("Low Tide").assertIsDisplayed()

        compose.onNodeWithText("Recordings").performClick()
        compose.onNodeWithTag(RECORDINGS_CONTENT).assertIsDisplayed()
        assertEquals(emptyList<Any>(), navigator.calls)
    }

    @Test
    fun thePageOpensOnTheTabItsKeyNames() {
        compose.showHistory(graph, tab = HistoryTab.Recordings)

        compose.onNodeWithText("Recordings").assertIsSelected()
        compose.onNodeWithTag(RECORDINGS_CONTENT).assertIsDisplayed()
    }

    // The tabs following the History and Recording switches (docs/features/history.md, who builds
    // what): the tab shown stays shown if it is still there; if not, the nearest that is shows.

    private val both = Features()
    private val historyOnly = Features(recording = false)
    private val recordingsOnly = Features(history = false)

    /**
     * Shows the page on [tab] with the switches at [from], changes them to [to], and checks that
     * [shown] is the tab shown, with its content, and selected where there is a row of tabs.
     */
    private fun assertSwitching(from: Features, tab: HistoryTab, to: Features, shown: HistoryTab) {
        var features by mutableStateOf(from)
        compose.showHistory(graph, tab = tab, features = { features })
        compose.waitForIdle()

        features = to
        compose.waitForIdle()

        when (shown) {
            HistoryTab.Listening -> compose.onNodeWithText("Harbour Jazz").assertIsDisplayed()
            HistoryTab.Tracks -> compose.onNodeWithText("Low Tide").assertIsDisplayed()
            HistoryTab.Recordings -> compose.onNodeWithTag(RECORDINGS_CONTENT).assertIsDisplayed()
        }
        val title = listOf("Listening", "Tracks", "Recordings")
        if (to.historyTabs.size > 1) {
            compose.onNode(hasTab(title[shown.ordinal])).assertIsSelected()
        } else {
            compose.onNode(hasTab(title[shown.ordinal])).assertDoesNotExist()
        }
    }

    @Test
    fun recordingSwitchedOffOnRecordingsShowsTracks() =
        assertSwitching(both, HistoryTab.Recordings, historyOnly, HistoryTab.Tracks)

    @Test
    fun recordingSwitchedOffOnTracksLeavesTracks() =
        assertSwitching(both, HistoryTab.Tracks, historyOnly, HistoryTab.Tracks)

    @Test
    fun historySwitchedOffOnListeningShowsTheRecordings() =
        assertSwitching(both, HistoryTab.Listening, recordingsOnly, HistoryTab.Recordings)

    @Test
    fun historySwitchedOffOnTracksShowsTheRecordings() =
        assertSwitching(both, HistoryTab.Tracks, recordingsOnly, HistoryTab.Recordings)

    @Test
    fun historySwitchedOffOnRecordingsLeavesTheRecordings() =
        assertSwitching(both, HistoryTab.Recordings, recordingsOnly, HistoryTab.Recordings)

    @Test
    fun recordingSwitchedOnLeavesTracks() =
        assertSwitching(historyOnly, HistoryTab.Tracks, both, HistoryTab.Tracks)

    @Test
    fun historySwitchedOnLeavesTheRecordings() =
        assertSwitching(recordingsOnly, HistoryTab.Recordings, both, HistoryTab.Recordings)

    /** Both at once, as a backup imported can: Tracks is the nearest to Recordings. */
    @Test
    fun bothSwitchedOverOnTheRecordingsShowTracks() =
        assertSwitching(recordingsOnly, HistoryTab.Recordings, historyOnly, HistoryTab.Tracks)

    @Test
    fun bothSwitchedOverOnTracksShowTheRecordings() =
        assertSwitching(historyOnly, HistoryTab.Tracks, recordingsOnly, HistoryTab.Recordings)

    /**
     * Asked for again after a switch added a tab before the one its key names, the page shows that
     * tab where it is now, not where it was when the page opened.
     */
    @Test
    fun askedForAgainAfterASwitchShowsTheTabOfItsKeyWhereItIsNow() {
        var features by mutableStateOf(recordingsOnly)
        val reopened = Channel<Unit>(Channel.CONFLATED)
        compose.showHistory(
            graph,
            tab = HistoryTab.Recordings,
            features = { features },
            reopened = reopened.receiveAsFlow(),
        )
        compose.waitForIdle()
        features = both
        compose.waitForIdle()
        compose.onNode(hasTab("Listening")).performClick()
        compose.onNodeWithText("Harbour Jazz").assertIsDisplayed()

        reopened.trySend(Unit)
        compose.waitForIdle()

        compose.onNode(hasTab("Recordings")).assertIsSelected()
        compose.onNodeWithTag(RECORDINGS_CONTENT).assertIsDisplayed()
    }

    // Listening.

    @Test
    fun listeningShowsTheSessionsByDayNewestFirst() {
        compose.showHistory(graph)

        compose.onNodeWithText("Today").assert(heading)
        compose.onNodeWithText("Harbour Jazz").assertIsDisplayed()
        compose.onNodeWithText("17:50 - now · 2 songs").assertIsDisplayed()
        compose.onNodeWithText("13:30 - 14:30 · No song info").assertIsDisplayed()
        scrolledTo("Yesterday").assert(heading)
        // Songs cleared: the times alone.
        scrolledTo("18:30 - 19:15").assertIsDisplayed()
        scrolledTo("Fri 4 Dec").assert(heading)
        scrolledTo("18:30 - 19:20 · 3 songs").assertIsDisplayed()
    }

    @Test
    fun aSessionWhoseSongsWereClearedShowsItsSpanWithoutACount() {
        compose.showHistory(graph)

        list().performScrollToNode(hasText("Meadow Talk"))
        compose.onNode(hasText("Meadow Talk") and hasText("18:30 - 19:15")).assertIsDisplayed()
        // Neither "0 songs" nor "No song info": nothing after the span.
        compose
            .onNode(hasText("Meadow Talk") and hasText("·", substring = true))
            .assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-rUS")
    fun timesFollowTheTwelveHourSetting() {
        compose.showHistory(graph)

        compose
            .onNode(hasText("5:50", substring = true) and hasText("PM - now", substring = true))
            .assertIsDisplayed()
    }

    @Test
    fun aSessionReadsAsOneItemWithItsStationSpanAndSongs() {
        compose.showHistory(graph)

        compose
            .onNode(hasText("Quiet Hours Ambient") and hasText("13:30 - 14:30 · No song info"))
            .assertIsDisplayed()
    }

    /**
     * docs/features/stations.md, station row: outside the search results an Icecast copy has no
     * label, so its session shows its name and span alone.
     */
    @Test
    fun aSessionOnAnIcecastCopyHasNoLabel() {
        val copy = SampleData.quietHours.copy(source = StationSource.Icecast)
        val oneSession = TestAppGraph()
        oneSession.history.put(SampleData.sessionNoSongInfo.copy(station = copy))
        compose.showHistory(oneSession)

        compose
            .onNode(hasText("Quiet Hours Ambient") and hasText("13:30 - 14:30 · No song info"))
            .assertIsDisplayed()
        compose.onNodeWithText("Icecast", substring = true).assertDoesNotExist()
    }

    /** A screen reader reads the session, then says a tap shows its songs; then its button. */
    @Test
    fun aSessionSaysATapShowsItsSongs() {
        compose.showHistory(graph)

        val stops = compose.screenReaderStops()
        val row =
            stops.indexOf(
                "Quiet Hours Ambient, 13:30 - 14:30 · No song info {click: Show songs, long click: Select}",
            )
        assertTrue(stops.joinToString("\n"), row >= 0)
        assertEquals("Play Quiet Hours Ambient [button] {click}", stops[row + 1])
    }

    @Test
    fun theSessionInProgressShowsNowAndNoPlayButton() {
        compose.showHistory(graph)

        compose.onNodeWithText("17:50 - now · 2 songs").assertIsDisplayed()
        compose.onNodeWithContentDescription("Play Harbour Jazz").assertDoesNotExist()
        compose.onNodeWithContentDescription("Play Quiet Hours Ambient").assertIsDisplayed()
    }

    @Test
    fun thePlayButtonPlaysTheStation() {
        compose.showHistory(graph)

        compose.onNodeWithContentDescription("Play Quiet Hours Ambient").performClick()

        assertEquals(
            listOf(FakeRadioPlayer.Command.PlayStation(SampleData.quietHours.id)),
            graph.player.commands,
        )
    }

    @Test
    fun playingWhileRecordingAsksFirst() {
        graph.player.state.value = SampleData.recording
        compose.showHistory(graph)

        compose.onNodeWithContentDescription("Play Quiet Hours Ambient").performClick()

        compose.onNodeWithText("Stop the recording?").assertIsDisplayed()
        assertEquals(emptyList<FakeRadioPlayer.Command>(), graph.player.commands)
        compose.assertAccessible()
        compose.onNodeWithText("Play").performClick()
        assertEquals(
            listOf(FakeRadioPlayer.Command.PlayStation(SampleData.quietHours.id)),
            graph.player.commands,
        )
    }

    @Test
    fun tappingASessionOpensItsSongsOnTheirOwnPage() {
        compose.showHistory(graph, navigator)

        compose.onNodeWithText("Quiet Hours Ambient").performClick()

        assertEquals(listOf(Destination.Session(SampleData.sessionNoSongInfo.id)), navigator.calls)
    }

    @Test
    @Config(qualifiers = "+w700dp-h1000dp")
    fun onMediumWindowsASessionStillOpensOnItsOwnPage() {
        compose.showHistory(graph, navigator, width = WidthClass.Medium)

        compose.onNodeWithText("Quiet Hours Ambient").performClick()

        assertEquals(listOf(Destination.Session(SampleData.sessionNoSongInfo.id)), navigator.calls)
        compose.onNodeWithText("Listen").assertDoesNotExist()
    }

    @Test
    fun listeningIsLoadingWhileHistoryIsRead() {
        graph.history.reads.value = Reads.Hang
        compose.showHistory(graph)

        compose.onNodeWithContentDescription("Loading").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun listeningIsEmptyWithNothingListenedTo() {
        compose.showHistory(TestAppGraph())

        compose.onNodeWithText("No listening history yet").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun listeningThatCannotBeReadShowsAnErrorAndRetryRecovers() {
        graph.history.reads.value = Reads.Fail
        compose.showHistory(graph)

        compose.onNodeWithText("Could not read your listening history").assertIsDisplayed()
        compose.assertAccessible()
        graph.history.reads.value = Reads.Answer
        compose.onNodeWithText("Retry").performClick()

        compose.onNodeWithText("Harbour Jazz").assertIsDisplayed()
    }

    /**
     * docs/features/history.md, states: a page of sessions that cannot be read as the user scrolls
     * ends the list with "Could not load more" and the list's Retry, which reads it again.
     */
    @Test
    fun aNextPageThatCannotBeReadEndsTheListWithRetryThatRecovers() {
        repeat(200) { putSession(id = 100L + it, minutesAgo = 300L + it * 60) }
        compose.showHistory(graph)
        compose.onNodeWithText(stationName(100)).assertIsDisplayed()
        graph.history.reads.value = Reads.Fail

        list().performScrollToNode(hasText("Could not load more"))
        compose.onNodeWithText("Could not load more").assertIsDisplayed()
        // Named with its list, as the list's own Retry is.
        compose.onNodeWithContentDescription("Retry Listening").assertIsDisplayed()
        graph.history.reads.value = Reads.Answer
        compose.onNodeWithText("Retry").performClick()

        list().performScrollToNode(hasText(stationName(299)))
        compose.onNodeWithText("Could not load more").assertDoesNotExist()
    }

    @Test
    fun aNewSessionDoesNotMoveTheListFromTheSessionShown() {
        repeat(30) { putSession(id = 100L + it, minutesAgo = 300L + it * 60) }
        compose.showHistory(graph)
        list().performScrollToNode(hasText(stationName(115)))
        val before = topOf(stationName(115))

        runBlocking { graph.history.startSession(SampleData.nowherePop.id, SampleData.NOW) }
        compose.waitForIdle()

        assertEquals(before, topOf(stationName(115)))
        compose.onNodeWithText(SampleData.nowherePop.name).assertDoesNotExist()
    }

    // Listening on expanded windows.

    @Test
    @Config(qualifiers = "+w800dp-h800dp")
    fun onExpandedWindowsTheNewestSessionsSongsShowBesideTheList() {
        compose.showHistory(graph, navigator, width = WidthClass.Expanded)

        compose.onNodeWithText("Today, 17:50 - now").assertIsDisplayed()
        compose.onNodeWithText("Low Tide").assertIsDisplayed()
        compose.onNodeWithText("Listen").assertIsDisplayed()
        compose.onNode(hasText("Harbour Jazz") and isSelected()).assertIsDisplayed()
        compose.assertAccessible()
    }

    /** The list's Retry and the songs' Retry can show at once, so each names what it retries. */
    @Test
    @Config(qualifiers = "+w800dp-h800dp")
    fun onExpandedWindowsTheListsRetryAndTheSongsRetryNameWhatTheyRetry() {
        compose.showHistory(graph, navigator, width = WidthClass.Expanded)
        compose.onNodeWithText("Low Tide").assertIsDisplayed()

        // Reads fail, then a change: the list keeps its rows under "Could not update".
        graph.history.reads.value = Reads.Fail
        putSession(id = 200, minutesAgo = 1_000)
        compose.waitForIdle()

        compose.onNodeWithText("Could not update").assertIsDisplayed()
        compose.onNodeWithText("Could not read your listening history").assertIsDisplayed()
        compose.onNodeWithContentDescription("Retry Listening").assertIsDisplayed()
        compose.onNodeWithContentDescription("Retry the songs beside the list").assertIsDisplayed()
        // A whole string of its own, not a phrase put into "Retry %1$s", which another language
        // may need to change (docs/text.md, Translation).
        val songsRetry = getApplicationContext<Context>().getString(R.string.history_retry_beside)
        compose.onNodeWithContentDescription(songsRetry).assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "+w800dp-h800dp")
    fun onExpandedWindowsTappingASessionShowsItsSongsBesideTheList() {
        compose.showHistory(graph, navigator, width = WidthClass.Expanded)

        compose.onNodeWithText(SampleData.rightToLeft.name).performClick()

        compose.onNodeWithText("Sunrise").assertIsDisplayed()
        compose.onNodeWithText("Low Tide").assertDoesNotExist()
        compose.onNode(hasText(SampleData.rightToLeft.name) and isSelected()).assertIsDisplayed()
        assertEquals(emptyList<Any>(), navigator.calls)
    }

    @Test
    @Config(qualifiers = "+w800dp-h800dp")
    fun onExpandedWindowsListenPlaysTheChosenSessionsStation() {
        val model = compose.showHistory(graph, width = WidthClass.Expanded)
        compose.runOnIdle { model.choose(SampleData.sessionNoSongInfo.id) }

        compose.onNodeWithText("No song info").assertIsDisplayed()
        compose.onNodeWithText("Listen").performClick()

        assertEquals(
            listOf(FakeRadioPlayer.Command.PlayStation(SampleData.quietHours.id)),
            graph.player.commands,
        )
    }

    @Test
    @Config(qualifiers = "+w800dp-h800dp")
    fun onExpandedWindowsAChosenSessionThatIsClearedGivesWayToTheNewest() {
        val model = compose.showHistory(graph, width = WidthClass.Expanded)
        compose.runOnIdle { model.choose(SampleData.sessionWithSongs.id) }
        compose.onNodeWithText("Sunrise").assertIsDisplayed()

        runBlocking { graph.history.clearSessions() }

        compose.onNodeWithText("Low Tide").assertIsDisplayed()
        assertEquals(SampleData.sessionInProgress.id, model.state.value.chosenId)
    }

    // Tracks.

    @Test
    fun tracksShowsEverySongByDayWithItsTimeArtistAndStation() {
        compose.showHistory(graph, tab = HistoryTab.Tracks)

        compose.onNodeWithText("Today").assert(heading)
        compose.onNodeWithText("18:25").assertIsDisplayed()
        compose.onNodeWithText("Low Tide").assertIsDisplayed()
        // Latin names on an English page need no isolates (HistoryLanguageTest has the rest).
        compose.onNodeWithText("Blue Pier Quartet · Harbour Jazz").assertIsDisplayed()
        scrolledTo("Fri 4 Dec").assert(heading)
        // Not split into artist and title: the station's text, then the station.
        scrolledTo("Station identification and evening news headlines").assertIsDisplayed()
        compose
            .onNode(
                hasText("Station identification and evening news headlines") and
                    hasText(SampleData.rightToLeft.name),
            )
            .assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun theCopyButtonCopiesTheTitleThenTheArtist() {
        compose.showHistory(graph, tab = HistoryTab.Tracks)

        compose.onNodeWithContentDescription("Copy Low Tide").performClick()

        assertEquals("Low Tide - Blue Pier Quartet", clipboardText())
        compose.onNodeWithText("Copied").assertDoesNotExist()
    }

    @Test
    fun aSongNotSplitIsCopiedAsTheStationSentIt() {
        compose.showHistory(graph, tab = HistoryTab.Tracks)
        val text = "Station identification and evening news headlines"
        list().performScrollToNode(hasText(text))

        compose.onNodeWithContentDescription("Copy $text").performClick()

        assertEquals(text, clipboardText())
    }

    @Test
    @Config(sdk = [29])
    fun onAndroid10To12TheAppConfirmsACopy() {
        compose.showHistory(graph, tab = HistoryTab.Tracks)

        compose.onNodeWithContentDescription("Copy Low Tide").performClick()

        compose.onNodeWithText("Copied").assertIsDisplayed()
    }

    @Test
    fun tracksFromThePlayerShowOnlyItsStationUnderAChipThatClearsTheFilter() {
        compose.showHistory(graph, tab = HistoryTab.Tracks, stationId = SampleData.rightToLeft.id)

        compose
            .onNode(hasText(SampleData.rightToLeft.name) and hasClickLabel("Clear filter"))
            .assertIsDisplayed()
        compose.onNodeWithText("Sunrise").assertIsDisplayed()
        compose.onNodeWithText("Low Tide").assertDoesNotExist()
        compose.assertAccessible()

        compose
            .onNode(hasText(SampleData.rightToLeft.name) and hasClickLabel("Clear filter"))
            .performClick()

        compose.onNodeWithText("Low Tide").assertIsDisplayed()
        compose
            .onNode(hasText(SampleData.rightToLeft.name) and hasClickLabel("Clear filter"))
            .assertDoesNotExist()
    }

    /**
     * The station's songs are among every song, below the newest two: clearing the filter shows
     * every song from the top, not from the station's first song.
     */
    @Test
    fun clearingTheFilterShowsEverySongFromTheTop() {
        graph.putManySongs()
        compose.showHistory(graph, tab = HistoryTab.Tracks, stationId = SampleData.rightToLeft.id)
        compose.onNodeWithText("Song 40").assertIsDisplayed()

        compose
            .onNode(hasText(SampleData.rightToLeft.name) and hasClickLabel("Clear filter"))
            .performClick()

        compose.onNodeWithText("Today").assertIsDisplayed()
        compose.onNodeWithText("Low Tide").assertIsDisplayed()
    }

    /**
     * The chip reads the station and offers "Clear filter", and nothing else: not a checkbox, which
     * TalkBack would read as "Checked" or "Selected" for a filter that can only be cleared.
     */
    @Test
    fun theStationChipReadsAsTheStationWithClearFilterAndNotAsACheckbox() {
        compose.showHistory(graph, tab = HistoryTab.Tracks, stationId = SampleData.rightToLeft.id)

        compose
            .onNode(hasText(SampleData.rightToLeft.name) and hasClickLabel("Clear filter"))
            .assert(!SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
    }

    @Test
    fun tracksFilteredToAStationWithNoSongsSaysSo() {
        compose.showHistory(graph, tab = HistoryTab.Tracks, stationId = SampleData.quietHours.id)

        compose.onNodeWithText(SampleData.quietHours.name).assertIsDisplayed()
        compose.onNodeWithText("No songs heard on this station yet").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun tracksIsLoadingWhileHistoryIsRead() {
        graph.history.reads.value = Reads.Hang
        compose.showHistory(graph, tab = HistoryTab.Tracks)

        compose.onNodeWithContentDescription("Loading").assertIsDisplayed()
    }

    @Test
    fun tracksIsEmptyWithNoSongsHeard() {
        compose.showHistory(TestAppGraph(), tab = HistoryTab.Tracks)

        compose.onNodeWithText("No songs heard yet").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun tracksThatCannotBeReadShowAnErrorAndRetryRecovers() {
        graph.history.reads.value = Reads.Fail
        compose.showHistory(graph, tab = HistoryTab.Tracks)

        compose.onNodeWithText("Could not read the songs you heard").assertIsDisplayed()
        compose.assertAccessible()
        graph.history.reads.value = Reads.Answer
        compose.onNodeWithText("Retry").performClick()

        compose.onNodeWithText("Low Tide").assertIsDisplayed()
    }

    @Test
    fun aNewSongDoesNotMoveTheListFromTheSongShown() {
        graph.putManySongs()
        compose.showHistory(graph, tab = HistoryTab.Tracks)
        list().performScrollToNode(hasText("Song 20"))
        val before = topOf("Song 20")

        runBlocking {
            graph.history.addTrack(
                SampleData.sessionInProgress.id,
                SampleData.NOW,
                Song("New Artist - New Song", "New Artist", "New Song"),
            )
        }
        compose.waitForIdle()

        assertEquals(before, topOf("Song 20"))
        compose.onNodeWithText("New Song").assertDoesNotExist()
    }

    /** Where the text [text] is on screen, from the top. */
    private fun topOf(text: String) = compose.onNodeWithText(text).getUnclippedBoundsInRoot().top

    @Test
    fun eachListKeepsItsPlaceWhileAnotherTabIsShown() {
        graph.putManySongs()
        compose.showHistory(graph, tab = HistoryTab.Tracks)
        list().performScrollToNode(hasText("Song 20"))
        val before = topOf("Song 20")

        compose.onNodeWithText("Listening").performClick()
        compose.onNodeWithText("Harbour Jazz").assertIsDisplayed()
        compose.onNodeWithText("Tracks").performClick()

        assertEquals(before, topOf("Song 20"))
    }

    // The History tab tapped again (docs/features/history.md, changing tab).

    private val reselections = MutableSharedFlow<Tab>(extraBufferCapacity = 1)

    /**
     * Scrolls the tab's list down, taps the History tab again, and checks that the list is back at
     * its top with [tab] still the tab shown.
     */
    private fun assertTheTabTappedAgainScrollsToTheTop(tab: String) {
        list().performScrollToIndex(25)
        list().assert(!isScrolledToTheTop())

        reselections.tryEmit(Tab.History)
        compose.waitForIdle()

        list().assert(isScrolledToTheTop())
        compose.onNode(hasTab(tab)).assertIsSelected()
    }

    @Test
    fun theTabTappedAgainScrollsListeningToItsTop() {
        repeat(30) { putSession(id = 100L + it, minutesAgo = 300L + it * 60) }
        compose.showHistory(graph, reselections = reselections)

        assertTheTabTappedAgainScrollsToTheTop("Listening")
    }

    @Test
    fun theTabTappedAgainScrollsTracksToItsTop() {
        graph.putManySongs()
        compose.showHistory(graph, tab = HistoryTab.Tracks, reselections = reselections)

        assertTheTabTappedAgainScrollsToTheTop("Tracks")
    }

    /** Filtered to a station, Tracks scrolls the station's songs, and the filter stays. */
    @Test
    fun theTabTappedAgainScrollsAStationsTracksToTheirTop() {
        graph.putManySongs()
        val station = SampleData.sessionWithSongs.station
        compose.showHistory(
            graph,
            tab = HistoryTab.Tracks,
            stationId = station.id,
            reselections = reselections,
        )

        assertTheTabTappedAgainScrollsToTheTop("Tracks")
        compose.onNode(hasText(station.name) and hasClickLabel("Clear filter")).assertIsDisplayed()
    }

    /** Recordings, under History's tabs, scrolls its own list. */
    @Test
    fun theTabTappedAgainScrollsRecordingsToTheirTop() {
        putManyRecordings()
        compose.showHistory(
            graph,
            tab = HistoryTab.Recordings,
            recordings = { RecordingsScreen(viewModel { recordingsModel() }, navigator) },
            reselections = reselections,
        )

        assertTheTabTappedAgainScrollsToTheTop("Recordings")
    }

    /** With History off and Recording on, the third tab is Recordings alone, which scrolls too. */
    @Test
    fun theTabTappedAgainScrollsRecordingsAloneToTheirTop() {
        putManyRecordings()
        compose.showHistory(
            graph,
            tab = HistoryTab.Recordings,
            recordings = { RecordingsScreen(viewModel { recordingsModel() }, navigator) },
            features = { Features(history = false) },
            reselections = reselections,
        )
        compose.onNode(hasTab("Listening")).assertDoesNotExist()

        list().performScrollToIndex(25)
        reselections.tryEmit(Tab.History)
        compose.waitForIdle()

        list().assert(isScrolledToTheTop())
    }

    private fun recordingsModel() = RecordingsViewModel(graph.recordings, graph.player)

    private fun putManyRecordings() {
        graph.recordingIndex.put(
            *Array(30) {
                SampleData.recordingAac.copy(id = 100L + it, uri = "content://media/$it")
            },
        )
    }

    private fun putSession(id: Long, minutesAgo: Long) {
        val station = SampleData.stations[(id % SampleData.stations.size).toInt()]
        graph.history.put(
            Session(
                id = id,
                station = station.copy(id = stationId(id), name = stationName(id)),
                startedAt = SampleData.NOW.minus(Duration.ofMinutes(minutesAgo)),
                endedAt = SampleData.NOW.minus(Duration.ofMinutes(minutesAgo - 30)),
                songCount = 0,
                sentSongInfo = false,
            ),
        )
    }

    private fun stationId(id: Long) = "0a1b2c3d-0000-4000-8000-%012d".format(Locale.ROOT, id)

    private fun stationName(id: Long) = "Station number $id"

    private fun hasClickLabel(label: String) =
        SemanticsMatcher("has the click label $label") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == label
        }
}
