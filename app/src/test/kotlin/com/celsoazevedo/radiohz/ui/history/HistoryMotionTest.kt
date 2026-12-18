package com.celsoazevedo.radiohz.ui.history

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.paging.Pager
import androidx.paging.PagingData
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.FakeStationRepository
import com.celsoazevedo.radiohz.data.HistoryRepository
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.testing.AnimationsRemoved
import com.celsoazevedo.radiohz.testing.ListPagingSource
import com.celsoazevedo.radiohz.testing.MotionRule
import com.celsoazevedo.radiohz.testing.PAGING_CONFIG
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertInstant
import com.celsoazevedo.radiohz.testing.assertMotion
import com.celsoazevedo.radiohz.testing.assertScrollsToTheTop
import com.celsoazevedo.radiohz.testing.isScrolledToTheTop
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import com.celsoazevedo.radiohz.ui.navigation.Tab
import java.time.Duration
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Every change of state on History's screens keeps the motion rules (docs/design-system.md, motion;
 * docs/features/history.md, motion), each checked with the motion check ([assertMotion]): the
 * lists' states replacing one another in place, an error and Retry too, and a session's songs
 * failing beside the list and on its page; the session in progress gaining a song and ending, in
 * its row; a session and a song written at the top of a list that shows its top, opening their room
 * as the rows under them move down; on expanded windows, the sessions and the newest's songs
 * arriving, and another session's songs replacing the chosen one's; the station chip opening its
 * room over Tracks, and closing it as every song replaces the station's; the session's page loading
 * and gaining a song, on a short window too; and the tab's list scrolling back to its top as the
 * History tab is tapped again, held frame by frame ([assertScrollsToTheTop]). The screens are the
 * real ones, with their view models, reading their history from the fakes, which answer on the main
 * thread: each write shows on the frames that follow it, whatever the time. The player is paused,
 * so nothing moves by itself.
 */
@RunWith(AndroidJUnit4::class)
open class HistoryMotionTest : HistoryWalks() {
    override val compose = createAndroidComposeRule<ComponentActivity>()

    override fun check(what: String, rule: MotionRule, reads: Int, change: () -> Unit) {
        try {
            compose.assertMotion(rule, change)
        } catch (failure: AssertionError) {
            throw AssertionError("$what: ${failure.message}", failure)
        }
    }

    override fun checkScrollToTop(what: String, limitMillis: Long, change: () -> Unit) {
        try {
            compose.assertScrollsToTheTop(hasVerticalList(), limitMillis, change)
        } catch (failure: AssertionError) {
            throw AssertionError("$what: ${failure.message}", failure)
        }
    }
}

/**
 * The same walks at 420 dpi (a density of 2.625), where sizes in dp round to pixels unlike text.
 */
@Config(qualifiers = "en-rGB-w411dp-h891dp-420dpi")
class HistoryMotionAt420DpiTest : HistoryMotionTest()

/** The same walks with text at 200%. */
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi", fontScale = 2f)
class HistoryMotionAt200PercentTest : HistoryMotionTest()

/**
 * The same changes with Android's Remove animations setting on (docs/quality.md): each is on screen
 * as it settles three frames after it, or after its second read where it takes two, pixels too
 * where the walk compares them ([assertInstant]). Compose reads the setting as a motion duration
 * scale of 0, which the rule gives the composition ([AnimationsRemoved]).
 */
@RunWith(AndroidJUnit4::class)
class HistoryMotionWithoutAnimationsTest : HistoryWalks() {
    override val compose =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(effectContext = AnimationsRemoved),
        )

    override fun check(what: String, rule: MotionRule, reads: Int, change: () -> Unit) {
        try {
            if (reads == 1) {
                compose.assertInstant(rule.replacedArea, change)
            } else {
                // Each read after the first comes a frame later: the check counts its three frames
                // from the last.
                compose.mainClock.autoAdvance = false
                change()
                repeat(reads - 1) {
                    compose.mainClock.advanceTimeByFrame()
                    compose.waitForIdle()
                }
                compose.assertInstant(rule.replacedArea) {}
            }
        } catch (failure: AssertionError) {
            throw AssertionError("$what: ${failure.message}", failure)
        }
    }

    override fun checkScrollToTop(what: String, limitMillis: Long, change: () -> Unit) =
        check(what, MotionRule(0), change = change)
}

/** The walks through History's changes, each checked by [check] under the rule it keeps. */
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
abstract class HistoryWalks {
    abstract val compose: ComposeContentTestRule

    @get:Rule
    val rules: RuleChain by lazy { RuleChain.outerRule(UiDispatcherReset()).around(compose) }

    /**
     * Checks that [change] keeps [rule], naming [what] in a failure. A change shown after [reads]
     * reads of the phone's data, each a frame after the one before, has [rule]'s limit counted from
     * the first.
     */
    abstract fun check(what: String, rule: MotionRule, reads: Int = 1, change: () -> Unit)

    /**
     * Checks that [change] takes the tab's list back to its top by [limitMillis], naming [what] in
     * a failure: frame by frame, as the motion check cannot ([assertScrollsToTheTop]), or as
     * instant.
     */
    abstract fun checkScrollToTop(what: String, limitMillis: Long, change: () -> Unit)

    private val graph = TestAppGraph().withSampleData()

    /** A state replaced in place, its text and the last state's never readable at once. */
    private val fadeThrough = MotionRule(FADE_THROUGH_MILLIS, replacedArea = hasTabPages())

    /** A change made in place, at once: a row's own text changing, with nothing around it. */
    private val inPlace = MotionRule(IN_PLACE_MILLIS)

    /**
     * Rows written at the top of a list that shows its top: they open their room, and the rows
     * under them move down steadily with its edge; what is above them stays.
     */
    private val opens = MotionRule(EXPAND_MILLIS, mayMove = hasVerticalList())

    /**
     * A row written at the top of a list of groups, as [opens], the row after it changing shape.
     */
    private val written = opens.copy(limitMillis = WRITTEN_MILLIS)

    // Listening.

    @Test
    fun listeningsLoadingGivesWayToTheSessions() {
        graph.history.reads.value = Reads.Hang
        compose.showHistory(graph)

        // The indicator goes at once, and the sessions' groups cover where it was: no replaced
        // area to compare, as for any loading indicator.
        check("Loading to the sessions", MotionRule(FADE_THROUGH_MILLIS)) {
            graph.history.reads.value = Reads.Answer
        }
        compose.onNodeWithText("17:50 - now · 2 songs").fetchSemanticsNode()
    }

    /** Retry reads the list again, Loading for a frame, then the sessions. */
    @Test
    fun listeningsErrorGivesWayToTheSessionsOnRetry() {
        graph.history.reads.value = Reads.Fail
        compose.showHistory(graph)
        compose.onNodeWithText("Retry").fetchSemanticsNode()

        check(
            "Error to the sessions",
            fadeThrough.copy(limitMillis = TWO_READS_MILLIS),
            reads = 2,
        ) {
            graph.history.reads.value = Reads.Answer
            compose.onNodeWithText("Retry").performClick()
        }
        compose.onNodeWithText("17:50 - now · 2 songs").fetchSemanticsNode()
    }

    @Test
    fun anEmptyListeningGainsItsFirstSession() {
        val empty = TestAppGraph()
        compose.showHistory(empty)
        compose.onNodeWithText("No listening history yet").fetchSemanticsNode()

        check("Empty to the sessions", fadeThrough) {
            empty.history.put(SampleData.sessionInProgress, inProgressTracks)
        }
        compose.onNodeWithText("17:50 - now · 2 songs").fetchSemanticsNode()
    }

    @Test
    fun theSessionInProgressGainsASongInItsRow() {
        compose.showHistory(graph)

        check("A song heard", inPlace) { heard() }
        compose.onNodeWithText("17:50 - now · 3 songs").fetchSemanticsNode()
    }

    /** Its span ends, and its playing icon and the play button cross-fade. */
    @Test
    fun theSessionInProgressEndsInItsRow() {
        compose.showHistory(graph)

        check("The session ending", MotionRule(CROSSFADE_MILLIS)) { endInProgress() }
        compose.onNodeWithText("17:50 - 18:30 · 2 songs").fetchSemanticsNode()
    }

    /**
     * Another station played after the session ended: its session opens its room under "Today",
     * which stays, as the session it was over moves down.
     */
    @Test
    fun aNewSessionOpensItsRoomAtTheTop() {
        compose.showHistory(graph)
        endInProgress()

        check("Another station played", written) {
            runBlocking { graph.history.startSession(SampleData.meadowTalk.id, SampleData.NOW) }
        }
        compose.onNodeWithText("18:30 - now · No song info").fetchSemanticsNode()
    }

    // Beside the list.

    /** The newest is chosen as the sessions arrive, and its songs come beside them. */
    @Test
    @Config(qualifiers = "+w1000dp-h800dp")
    fun besideTheListTheSessionsAndTheNewestsSongsArriveInPlace() {
        graph.history.reads.value = Reads.Hang
        compose.showHistory(graph, width = WidthClass.Expanded)

        check(
            "Loading to the sessions",
            fadeThrough.copy(limitMillis = TWO_READS_MILLIS),
            reads = 2,
        ) {
            graph.history.reads.value = Reads.Answer
        }
        compose.onNodeWithText("Today, 17:50 - now").fetchSemanticsNode()
    }

    /**
     * The highlight moves to the session tapped, and its songs replace the chosen one's, read a
     * frame after the tap; the rows stay where they are.
     */
    @Test
    @Config(qualifiers = "+w1000dp-h800dp")
    fun besideTheListAnotherSessionsSongsReplaceTheChosenOnes() {
        compose.showHistory(graph, width = WidthClass.Expanded)
        compose.onNodeWithText("Today, 17:50 - now").fetchSemanticsNode()

        val beside = MotionRule(TWO_READS_MILLIS, replacedArea = hasTestTag(SONGS_BESIDE))
        check("Another session chosen", beside, reads = 2) {
            compose.onNode(sessionRow(SampleData.rightToLeft.name)).performClick()
        }
        compose.onNodeWithText("Fri 4 Dec, 18:30 - 19:20").fetchSemanticsNode()
    }

    /**
     * The chosen session's songs failing to load beside the list, under its header, which stays;
     * and Retry reading them again, Loading for a frame, then the songs.
     */
    @Test
    @Config(qualifiers = "+w1000dp-h800dp")
    fun besideTheListTheSongsErrorAndRetryReplaceOneAnotherInPlace() {
        val songs = MutableStateFlow(Reads.Hang)
        compose.showHistory(graph, width = WidthClass.Expanded, history = songsReadBy(songs))
        compose.onNodeWithText("Today, 17:50 - now").fetchSemanticsNode()

        // The loading indicator draws too little for the replaced area to be compared.
        check("Loading to an error", MotionRule(FADE_THROUGH_MILLIS)) {
            songs.value = Reads.Fail
        }
        val beside = MotionRule(TWO_READS_MILLIS, replacedArea = hasTestTag(SONGS_BESIDE))
        check("Error to the songs", beside, reads = 2) {
            songs.value = Reads.Answer
            compose.onNodeWithText("Retry").performClick()
        }
        compose.onNodeWithText("Low Tide").fetchSemanticsNode()
    }

    @Test
    @Config(qualifiers = "+w1000dp-h800dp")
    fun besideTheListASongHeardOpensItsRoomAtTheTop() {
        compose.showHistory(graph, width = WidthClass.Expanded)
        compose.onNodeWithText("Today, 17:50 - now").fetchSemanticsNode()

        check("A song heard", opens) { heard() }
    }

    // The History tab tapped while the page shows.

    /** The tabs tapped while their first page shows, as the frame sends them. */
    private val reselections = MutableSharedFlow<Tab>(extraBufferCapacity = 1)

    /**
     * The History tab tapped again: the tab shown scrolls back to its top, from near it and from
     * far down, where it first jumps to a screen from the top; the header and the tabs stay
     * (docs/features/history.md, motion).
     */
    @Test
    fun theTabTappedAgainScrollsListeningToItsTop() {
        repeat(40) { putSession(id = 100L + it, minutesAgo = 300L + it * 60) }
        compose.showHistory(graph, reselections = reselections)

        scrollsToTheTop()
    }

    @Test
    fun theTabTappedAgainScrollsTracksToItsTop() {
        graph.putManySongs()
        compose.showHistory(graph, tab = HistoryTab.Tracks, reselections = reselections)

        scrollsToTheTop()
    }

    @Test
    fun theTabTappedAgainScrollsAStationsTracksToTheirTop() {
        graph.putManySongs()
        compose.showHistory(
            graph,
            tab = HistoryTab.Tracks,
            stationId = SampleData.sessionWithSongs.station.id,
            reselections = reselections,
        )

        scrollsToTheTop()
    }

    private fun scrollsToTheTop() {
        for ((what, index) in listOf("Near the top" to 4, "Far down" to 30)) {
            compose.onNode(hasVerticalList()).performScrollToIndex(index)
            compose.waitForIdle()
            checkScrollToTop("$what, the tab tapped again", SCROLL_TO_TOP_MILLIS) {
                reselections.tryEmit(Tab.History)
            }
            compose.onNode(hasVerticalList()).assert(isScrolledToTheTop())
        }
    }

    private fun putSession(id: Long, minutesAgo: Long) {
        val station = SampleData.stations[(id % SampleData.stations.size).toInt()]
        graph.history.put(
            Session(
                id = id,
                station =
                    station.copy(id = "0a1b2c3d-0000-4000-8000-%012d".format(Locale.ROOT, id)),
                startedAt = SampleData.NOW.minus(Duration.ofMinutes(minutesAgo)),
                endedAt = SampleData.NOW.minus(Duration.ofMinutes(minutesAgo - 30)),
                songCount = 0,
                sentSongInfo = false,
            ),
        )
    }

    // Tracks.

    @Test
    fun tracksStatesReplaceOneAnotherInPlace() {
        graph.history.reads.value = Reads.Hang
        compose.showHistory(graph, tab = HistoryTab.Tracks)

        // As for the sessions, no replaced area to compare.
        check("Loading to the songs", MotionRule(FADE_THROUGH_MILLIS)) {
            graph.history.reads.value = Reads.Answer
        }
        check("The songs to empty", fadeThrough) { runBlocking { graph.history.clearTracks() } }
        check("Empty to a song", fadeThrough) { heard() }
    }

    /** The songs failing to load, and Retry reading them again: Loading for a frame, the songs. */
    @Test
    fun tracksErrorAndRetryReplaceOneAnotherInPlace() {
        graph.history.reads.value = Reads.Hang
        compose.showHistory(graph, tab = HistoryTab.Tracks)

        // The loading indicator draws too little for the replaced area to be compared.
        check("Loading to an error", MotionRule(FADE_THROUGH_MILLIS)) {
            graph.history.reads.value = Reads.Fail
        }
        check(
            "Error to the songs",
            fadeThrough.copy(limitMillis = TWO_READS_MILLIS),
            reads = 2,
        ) {
            graph.history.reads.value = Reads.Answer
            compose.onNodeWithText("Retry").performClick()
        }
        compose.onNodeWithText("Retry").assertDoesNotExist()
    }

    /** The song opens its room under "Today", which stays, as the songs under it move down. */
    @Test
    fun aSongHeardOpensItsRoomAtTheTopOfTracks() {
        compose.showHistory(graph, tab = HistoryTab.Tracks)

        check("A song heard", written) { heard() }
    }

    /** Read after the songs, the station's chip opens its room, and the songs move down. */
    @Test
    fun theStationChipOpensItsRoomOverTracks() {
        val stations = FakeStationRepository()
        compose.showHistory(
            graph,
            tab = HistoryTab.Tracks,
            stationId = SampleData.harbourJazz.id,
            stations = stations,
        )
        compose.onNodeWithText("Low Tide").fetchSemanticsNode()

        check("The station read", opens) { stations.put(SampleData.harbourJazz) }
        compose.onNode(chip()).fetchSemanticsNode()
    }

    /** The chip closes its room as every song replaces the station's, from the top. */
    @Test
    fun clearingTheFilterClosesTheChipsRoomAndShowsEverySong() {
        compose.showHistory(graph, tab = HistoryTab.Tracks, stationId = SampleData.harbourJazz.id)

        val closes = fadeThrough.copy(limitMillis = COLLAPSE_MILLIS, mayMove = hasVerticalList())
        check("The filter cleared", closes) { compose.onNode(chip()).performClick() }
        compose.onNodeWithText("Sunrise").fetchSemanticsNode()
    }

    // The session's page.

    @Test
    fun theSessionsPageLoadsInPlace() {
        graph.history.reads.value = Reads.Hang
        compose.showSession(graph, SampleData.sessionInProgress.id)

        check("Loading to the session", fadeThrough.copy(replacedArea = isRoot())) {
            graph.history.reads.value = Reads.Answer
        }
        compose.onNodeWithText("Today, 17:50 - now").fetchSemanticsNode()
    }

    /**
     * The session's songs failing to load under its header, which stays; and Retry reading them
     * again, Loading for a frame, then the songs.
     */
    @Test
    fun theSessionsSongsErrorAndRetryReplaceOneAnotherInPlace() {
        val songs = MutableStateFlow(Reads.Hang)
        showSessionOf(songsReadBy(songs))
        compose.onNodeWithText("Today, 17:50 - now").fetchSemanticsNode()

        // The loading indicator draws too little for the replaced area to be compared.
        check("Loading to an error", MotionRule(FADE_THROUGH_MILLIS)) { songs.value = Reads.Fail }
        val page = MotionRule(TWO_READS_MILLIS, replacedArea = isRoot())
        check("Error to the songs", page, reads = 2) {
            songs.value = Reads.Answer
            compose.onNodeWithText("Retry").performClick()
        }
        compose.onNodeWithText("Low Tide").fetchSemanticsNode()
    }

    /** The session itself failing to be read, and Retry reading it again. */
    @Test
    fun theSessionsErrorAndRetryReplaceOneAnotherInPlace() {
        graph.history.reads.value = Reads.Hang
        compose.showSession(graph, SampleData.sessionInProgress.id)

        // The loading indicator draws too little for the replaced area to be compared.
        check("Loading to an error", MotionRule(FADE_THROUGH_MILLIS)) {
            graph.history.reads.value = Reads.Fail
        }
        val page = MotionRule(TWO_READS_MILLIS, replacedArea = isRoot())
        check("Error to the session", page, reads = 2) {
            graph.history.reads.value = Reads.Answer
            compose.onNodeWithText("Retry").performClick()
        }
        compose.onNodeWithText("Today, 17:50 - now").fetchSemanticsNode()
    }

    /**
     * The session in progress, its songs cleared from Tracks: a song heard replaces "No songs" in
     * place.
     */
    @Test
    fun theSessionsSongReplacesItsEmptyStateInPlace() {
        runBlocking { graph.history.clearTracks() }
        compose.showSession(graph, SampleData.sessionInProgress.id)
        compose.onNodeWithText("No songs").fetchSemanticsNode()

        check("Empty to a song", fadeThrough.copy(replacedArea = isRoot())) { heard() }
        compose.onNodeWithText("Morning Swell").fetchSemanticsNode()
    }

    /**
     * A session just started on a station that has sent no song information: its first song
     * replaces "No song info" in place, which leaves as it showed, though the session has now sent
     * some.
     */
    @Test
    fun theFirstSongReplacesNoSongInfoInPlace() {
        endInProgress()
        val started = runBlocking {
            graph.history.startSession(SampleData.meadowTalk.id, SampleData.NOW)
        }
        compose.showSession(graph, started.id)
        compose.onNodeWithText("No song info").fetchSemanticsNode()

        check(
            "Empty to a song",
            fadeThrough.copy(replacedArea = isRoot()),
        ) {
            runBlocking { graph.history.addTrack(started.id, SampleData.NOW, coastline) }
        }
        compose.onNodeWithText("Morning Swell").fetchSemanticsNode()
    }

    @Test
    fun aSongHeardOpensItsRoomAtTheTopOfTheSessionsPage() {
        compose.showSession(graph, SampleData.sessionInProgress.id)
        compose.onNodeWithText("Low Tide").fetchSemanticsNode()

        check("A song heard", opens) { heard() }
    }

    /** The header, in the list on a short window, stays as the song opens its room under it. */
    @Test
    @Config(qualifiers = "+w891dp-h411dp")
    fun onAShortWindowASongHeardOpensItsRoomUnderTheSessionsHeader() {
        compose.showSession(graph, SampleData.sessionInProgress.id, short = true)
        compose.onNodeWithText("Low Tide").fetchSemanticsNode()

        check("A song heard", opens) { heard() }
    }

    /** Writes a song heard now on the session in progress. */
    private fun heard() = runBlocking {
        graph.history.addTrack(SampleData.sessionInProgress.id, SampleData.NOW, coastline)
    }

    /**
     * The graph's history, but for the songs of the session in progress, whose reads answer as
     * [songs] says, so that they can fail while the session itself is read.
     */
    private fun songsReadBy(songs: MutableStateFlow<Reads>): HistoryRepository =
        object : HistoryRepository by graph.history {
            override fun sessionTracks(sessionId: Long): Flow<PagingData<Track>> =
                if (sessionId != SampleData.sessionInProgress.id) {
                    graph.history.sessionTracks(sessionId)
                } else {
                    Pager(PAGING_CONFIG) { ListPagingSource(inProgressTracks, songs) }.flow
                }
        }

    /** The page of the session in progress, as [showSession] shows it, read from [history]. */
    private fun showSessionOf(history: HistoryRepository) {
        val model = SessionViewModel(history, SampleData.sessionInProgress.id)
        compose.showComponents(logos = graph.logoStore, player = graph.player) {
            SessionScreen(model, RecordingNavigator())
        }
    }

    private fun endInProgress() = runBlocking {
        graph.history.endSession(SampleData.sessionInProgress.id, SampleData.NOW)
    }

    /**
     * Each limit is the smallest, on the test clock's 16 ms frames, by which the change has ended
     * at this density; the check adds the frames before an animation starts.
     */
    private companion object {
        /** Material's fade-through, from the frame the read arrives. */
        const val FADE_THROUGH_MILLIS = 300L

        /**
         * The fade-through after a second read, a frame after the first: the list read again on
         * Retry, the newest session chosen once the sessions are read, the session tapped read.
         */
        const val TWO_READS_MILLIS = 318L

        /** A change in place, at once: nothing is left to settle. */
        const val IN_PLACE_MILLIS = 0L

        /** The session's playing icon and play button cross-fading, at the fast effects spring. */
        const val CROSSFADE_MILLIS = 100L

        /** A row or the chip opening its room, at the default spatial spring. */
        const val EXPAND_MILLIS = 200L

        /**
         * A row written at the top opening its room, and the row it comes before taking the corners
         * of its new place in its day's group, both at the default spatial spring.
         */
        const val WRITTEN_MILLIS = 250L

        /** The chip closing its room, at the fast spatial spring. */
        const val COLLAPSE_MILLIS = 318L

        /**
         * The tab's list scrolling back to its top, at the default spatial spring, aimed again at
         * the top once the first row, under its day's heading, shows (at 200% text; 256 ms at xhdpi
         * and 420 dpi).
         */
        const val SCROLL_TO_TOP_MILLIS = 320L
    }
}

/** The station chip over Tracks. */
private fun chip(): SemanticsMatcher = hasText(SampleData.harbourJazz.name) and hasClickAction()

/** The row of the session on [station] in the list. */
private fun sessionRow(station: String): SemanticsMatcher = hasText(station) and hasClickAction()

/** A song heard now. */
private val coastline = Song("Coastline - Morning Swell", "Coastline", "Morning Swell")

/** The songs of the session in progress, as [SampleData] has them. */
private val inProgressTracks = SampleData.tracks.getValue(SampleData.sessionInProgress)
