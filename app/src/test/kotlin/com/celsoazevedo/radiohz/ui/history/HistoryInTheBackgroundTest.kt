package com.celsoazevedo.radiohz.ui.history

import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.paging.LoadState
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.DataTestRig
import com.celsoazevedo.radiohz.data.db.SessionEntity
import com.celsoazevedo.radiohz.data.db.TrackEntity
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.songOf
import com.celsoazevedo.radiohz.data.stationRow
import com.celsoazevedo.radiohz.data.testStationId
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.waitWhileTheScreenRuns
import com.celsoazevedo.radiohz.ui.components.ListStateContent
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.collectAsLazyPagingItemsWhileStarted
import com.celsoazevedo.radiohz.ui.components.listState
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.history.HistoryQueries.SESSIONS
import com.celsoazevedo.radiohz.ui.history.HistoryQueries.SESSION_TRACKS
import com.celsoazevedo.radiohz.ui.history.HistoryQueries.TRACKS
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * docs/quality.md, performance: History's paged lists are read only while the page is started. With
 * the app in the background on History, the player's writes to the history (once a minute and once
 * per song) read nothing; back in the app, each list is read once, around the place the user was
 * at, and the rows shown stay until then. Run on the real database, counting the statements Room's
 * paging sources send to it.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class HistoryInTheBackgroundTest {
    private val rig = DataTestRig(recordStatements = true)
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(rig).around(UiDispatcherReset()).around(compose)

    private val statements = rig.statements
    private val database = rig.database
    private val history = rig.history
    private val graph = TestAppGraph()

    /** The session in progress, which the player writes to. */
    private var live = 0L

    @Before
    fun fill() = runBlocking {
        database.stationDao().upsert((0..ROWS).map { stationRow(it, "Station $it") })
        database.withTransaction {
            repeat(ROWS) { i ->
                val start = at(minutesAgo = 60 * (i + 1))
                val end = start + Duration.ofMinutes(50)
                val id =
                    database
                        .historyDao()
                        .insertSession(SessionEntity(0, testStationId(i), start, end, end, false))
                database
                    .historyDao()
                    .insertTrack(
                        TrackEntity(0, testStationId(i), id, start, "Song $i", null, "Song $i"),
                    )
            }
        }
        live = history.startSession(testStationId(ROWS), at(minutesAgo = 0)).id
    }

    @Test
    fun inTheBackgroundListeningReadsNothingAndBackItIsReadOnceAtItsPlace() {
        compose.showHistory(graph, history = history)
        scrollTo(DEEP)
        compose.waitUntil(TIMEOUT) { shown("Station $DEEP") }
        // The page ahead of the rows shown, which the list asks for as they show, reaches the
        // database later on a busy machine: counting starts once it has, so that what is counted
        // while away is what the list reads while away.
        assertTrue(
            "The list's reads did not end",
            compose.waitWhileTheScreenRuns(TIMEOUT) { rig.databaseIdle() },
        )
        val top = topOf("Station $DEEP")
        val counts = counts(SESSIONS)
        val pages = pages(SESSIONS)

        leave()
        playWhileAway()

        assertEquals("Counts while away", counts, counts(SESSIONS))
        assertEquals("Pages while away", pages, pages(SESSIONS))

        comeBack()
        compose.waitWhileTheScreenRuns(TIMEOUT) { counts(SESSIONS) == counts + 1 }
        compose.waitForIdle()

        assertEquals("One count on coming back", counts + 1, counts(SESSIONS))
        // The page around the user's place, and the pages either side of it.
        assertTrue(
            "Pages on coming back: ${pages(SESSIONS) - pages}",
            pages(SESSIONS) - pages in 1..3,
        )
        assertEquals("The place", top, topOf("Station $DEEP"))
    }

    @Test
    fun inTheBackgroundTracksReadsNothing() {
        compose.showHistory(graph, tab = HistoryTab.Tracks, history = history)
        compose.waitUntil(TIMEOUT) { shown("Song 0") }
        compose.waitForIdle()
        val counts = counts(TRACKS)

        leave()
        playWhileAway()

        assertEquals("Counts while away", counts, counts(TRACKS))
        comeBack()
        compose.waitWhileTheScreenRuns(TIMEOUT) { counts(TRACKS) == counts + 1 }
        compose.waitForIdle()
        // The songs heard while away are above the place the list keeps, at its top.
        assertTrue(shown("Song 0"))
        assertEquals("Counts on coming back", counts + 1, counts(TRACKS))
    }

    @Test
    fun inTheBackgroundTheSongsBesideTheListReadNothing() {
        compose.showHistory(graph, width = WidthClass.Expanded, history = history)
        // The page chooses the session whose songs it shows as it runs.
        assertTrue(
            "The songs beside the list were not read",
            compose.waitWhileTheScreenRuns(TIMEOUT) {
                statements.any { it.isCount(SESSION_TRACKS) }
            },
        )
        compose.waitForIdle()
        val counts = counts(SESSION_TRACKS)

        leave()
        playWhileAway()

        assertEquals("Counts while away", counts, counts(SESSION_TRACKS))
        comeBack()
        compose.waitUntil(TIMEOUT) { shown("Song away 4") }
    }

    @Test
    fun inTheBackgroundASessionsPageReadsNothing() {
        val model = SessionViewModel(history, live)
        compose.showComponents(logos = graph.logoStore, player = graph.player) {
            SessionScreen(model, RecordingNavigator())
        }
        assertTrue(
            "The session's songs were not read",
            compose.waitWhileTheScreenRuns(TIMEOUT) {
                statements.any { it.isCount(SESSION_TRACKS) }
            },
        )
        compose.waitForIdle()
        val counts = counts(SESSION_TRACKS)

        leave()
        playWhileAway()

        assertEquals("Counts while away", counts, counts(SESSION_TRACKS))
        comeBack()
        compose.waitUntil(TIMEOUT) { shown("Song away 4") }
    }

    /**
     * Coming back after writes made while away, the list keeps its rows while the newest list is
     * read, then shows it: it never shows Loading, which would replace the rows for a moment. The
     * rows stay because `LazyPagingItems` keeps them until the new list's first page arrives, and a
     * list with rows is Showing whatever it is reading (`pagedListState`).
     */
    @Test
    fun comingBackAfterWritesNeverShowsLoading() {
        val model = HistoryViewModel(history, graph.stations, SavedStateHandle(), null)
        val shown = CopyOnWriteArrayList<String>()
        // Listening as its tab shows it, keeping each state a frame shows.
        compose.showComponents {
            val items = model.sessions.collectAsLazyPagingItemsWhileStarted()
            val state = items.listState
            val reading = items.loadState.refresh is LoadState.Loading
            SideEffect {
                shown +=
                    when (state) {
                        is ListState.Showing ->
                            "Showing ${state.items.itemCount}" + if (reading) ", reading" else ""
                        else -> state.toString()
                    }
            }
            ListStateContent(state, emptyText = "", errorText = "", onRetry = {}) {
                SessionList(it, rememberLazyListState(), chosenId = null, onOpen = {})
            }
        }
        // The states are read once the screen is idle, so that waiting lets it compose.
        compose.waitUntil(TIMEOUT) { compose.runOnIdle { shown.last() } == "Showing ${ROWS + 1}" }
        val frames = shown.size

        leave()
        playWhileAway()
        comeBack()
        compose.waitUntil(TIMEOUT) { compose.runOnIdle { shown.last() } == "Showing ${ROWS + 2}" }

        // The old rows, while the new list is read or not, then the new ones; never Loading.
        val allowed =
            setOf("Showing ${ROWS + 1}", "Showing ${ROWS + 1}, reading", "Showing ${ROWS + 2}")
        val after = shown.drop(frames)
        assertTrue("States after coming back: $after", allowed.containsAll(after))
    }

    /** Puts the app in the background, as the home button does. */
    private fun leave() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.waitForIdle()
    }

    private fun comeBack() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
    }

    /**
     * What the player writes while a station plays, five times over: the session's last-heard time
     * and a song; then a new session. Returns once Room has told its observers of the last write.
     */
    private fun playWhileAway() = runBlocking {
        repeat(WRITES) { i ->
            history.heard(live, at(minutesAgo = 0) + Duration.ofMinutes(i + 1L))
            history.addTrack(
                live,
                at(minutesAgo = 0) + Duration.ofMinutes(i + 1L),
                songOf("Song away $i", "", "")!!,
            )
        }
        history.startSession(testStationId(ROWS - 1), at(minutesAgo = 0) + Duration.ofHours(1))
        // A Room flow over the same tables sees the last write once Room's observers have.
        history.session(live).first { it?.songCount == WRITES }
        compose.waitForIdle()
    }

    private fun at(minutesAgo: Int) = SampleData.NOW - Duration.ofMinutes(minutesAgo.toLong())

    private fun String.isCount(list: String) = startsWith("SELECT COUNT(*) FROM (") && list in this

    private fun String.isPage(list: String) =
        startsWith("SELECT * FROM (") && list in this && " LIMIT " in this

    private fun counts(list: String) = statements.count { it.isCount(list) }

    private fun pages(list: String) = statements.count { it.isPage(list) }

    private fun list() = compose.onNode(hasVerticalList())

    /** The rows in the list, placeholders included; 0 before the list shows. */
    private fun rowCount() =
        compose
            .onAllNodes(hasVerticalList())
            .fetchSemanticsNodes()
            .firstOrNull()
            ?.config
            ?.get(SemanticsProperties.CollectionInfo)
            ?.rowCount ?: 0

    /** Whether the row with [text] is laid out on screen. */
    private fun shown(text: String) =
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().any { it.layoutInfo.isPlaced }

    private fun topOf(text: String) = compose.onNodeWithText(text).getUnclippedBoundsInRoot().top

    /** Scrolls to the row at [index], waiting for pages to load on the way. */
    private fun scrollTo(index: Int) {
        while (true) {
            compose.waitUntil(TIMEOUT) { rowCount() > 0 }
            val count = rowCount()
            if (count > index) return list().performScrollToIndex(index).let {}
            list().performScrollToIndex(count - 1)
            compose.waitUntil(TIMEOUT) { rowCount() > count }
        }
    }

    private companion object {
        const val ROWS = 300
        const val DEEP = 100
        const val WRITES = 5
        const val TIMEOUT = 10_000L
    }
}
