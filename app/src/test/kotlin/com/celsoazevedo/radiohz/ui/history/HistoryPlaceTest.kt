package com.celsoazevedo.radiohz.ui.history

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ListItemDefaults
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.DataTestRig
import com.celsoazevedo.radiohz.data.db.SessionEntity
import com.celsoazevedo.radiohz.data.db.TrackEntity
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.data.stationRow
import com.celsoazevedo.radiohz.data.testStationId
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.rowsAfterPlaceholders
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * History's paged lists read from the real database keep the user's place when history changes
 * while they are scrolled deep, as it does while a station plays (docs/data.md, history): each
 * change makes Room read the list again around where the user is. At the largest realistic scale
 * too (docs/quality.md, performance): 10,000 sessions and 50,000 tracks, scrolled deep, filtered,
 * cleared and replaced by an import while the page is open.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class HistoryPlaceTest {
    private val compose = createComposeRule()
    private val rig = DataTestRig()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(rig).around(UiDispatcherReset()).around(compose)

    private val database = rig.database
    private val history = rig.history
    private val graph = TestAppGraph()

    @Test
    fun tracksKeepsTheSongShownWhenNewSongsAreHeard() {
        runBlocking {
            database.stationDao().upsert(listOf(stationRow(1)))
            database.withTransaction {
                repeat(ROWS) { track(it, "Song $it") }
            }
        }
        compose.showHistory(graph, tab = HistoryTab.Tracks, history = history)

        keepsItsPlace("Song $DEEP", DEEP) { n -> runBlocking { track(-n, "New song $n") } }
    }

    @Test
    fun listeningKeepsTheSessionShownWhenNewSessionsStart() {
        runBlocking {
            database.stationDao().upsert((0..ROWS).map { stationRow(it, "Station $it") })
            database.withTransaction { repeat(ROWS) { session(it, it) } }
        }
        compose.showHistory(graph, history = history)

        keepsItsPlace("Station $DEEP", DEEP) { n -> runBlocking { session(-n, ROWS) } }
    }

    // At scale.

    @Test
    fun tracksAtScaleKeepTheSongShownWhenNewSongsAreHeard() {
        givenTracks(stations = 1)
        compose.showHistory(graph, tab = HistoryTab.Tracks, history = history)

        val deep = TRACKS - 5_000
        keepsItsPlace("Song $deep", deep) { n -> runBlocking { track(-n, "New song $n") } }
    }

    @Test
    fun listeningAtScaleKeepsTheSessionShownWhenNewSessionsStart() {
        givenSessions()
        compose.showHistory(graph, history = history)

        val deep = SESSIONS - 1_000
        keepsItsPlace("Station $deep", deep) { n -> runBlocking { session(-n, SESSIONS) } }
    }

    @Test
    fun tracksAtScaleFilteredToAStationThenClearedShowEverySongFromTheTop() {
        // Station 2 heard every other song: "Song 1", "Song 3" and so on.
        givenTracks(stations = 2)
        graph.stations.put(SampleData.harbourJazz.copy(id = testStationId(2), name = "Two"))
        compose.showHistory(
            graph,
            tab = HistoryTab.Tracks,
            stationId = testStationId(2),
            history = history,
        )
        compose.waitUntil(TIMEOUT) { rowCount() == TRACKS / 2 }

        scrollTo(20_000)
        compose.waitUntil(TIMEOUT) { shown("Song 40001") }
        compose.onNode(hasText("Two") and hasClickAction()).performClick()

        compose.waitUntil(TIMEOUT) { shown("Song 0") }
        // Screen readers are told the number of every song.
        compose.waitUntil(TIMEOUT) { rowCount() == TRACKS }
        // Every song can be reached, the oldest included.
        scrollTo(TRACKS - 1)
        compose.waitUntil(TIMEOUT) { shown("Song ${TRACKS - 1}") }
    }

    @Test
    fun clearingListeningHistoryWhileScrolledDeepLeavesTheSessionInProgress() {
        givenSessions()
        runBlocking { history.startSession(testStationId(SESSIONS), SampleData.NOW) }
        compose.showHistory(graph, history = history)
        scrollTo(SESSIONS - 1_000)
        compose.waitUntil(TIMEOUT) { shown("Station ${SESSIONS - 1_001}") }

        runBlocking { history.clearSessions() }

        compose.waitUntil(TIMEOUT) { rowCount() == 1 }
        compose.waitUntil(TIMEOUT) { shown("Station $SESSIONS") }
    }

    @Test
    fun clearingTracksWhileScrolledDeepEmptiesTracks() {
        givenTracks(stations = 1)
        compose.showHistory(graph, tab = HistoryTab.Tracks, history = history)
        scrollTo(TRACKS - 5_000)
        compose.waitUntil(TIMEOUT) { shown("Song ${TRACKS - 5_000}") }

        runBlocking { history.clearTracks() }

        compose.waitUntil(TIMEOUT) { shown("No songs heard yet") }
    }

    /** An import deletes all history and writes the backup's, in one transaction. */
    @Test
    fun anImportReplacingEverythingWhileScrolledDeepShowsWhatWasImported() {
        givenSessions()
        compose.showHistory(graph, history = history)
        scrollTo(SESSIONS - 1_000)
        compose.waitUntil(TIMEOUT) { shown("Station ${SESSIONS - 1_000}") }

        runBlocking {
            val imported = (1..3).map { stationRow(SESSIONS + it, "Imported $it") }
            database.stationDao().upsert(imported)
            database.withTransaction {
                database.historyDao().deleteTracks()
                database.historyDao().deleteSessions()
                (1..3).forEach { session(it, SESSIONS + it) }
            }
        }

        compose.waitUntil(TIMEOUT) { rowCount() == 3 }
        compose.waitUntil(TIMEOUT) { (1..3).all { shown("Imported $it") } }
    }

    /** [SESSIONS] ended sessions, an hour each, "Station 0" the newest. */
    private fun givenSessions() = runBlocking {
        database.stationDao().upsert((0..SESSIONS).map { stationRow(it, "Station $it") })
        database.withTransaction { repeat(SESSIONS) { session(it, it) } }
    }

    /** [TRACKS] songs a minute apart, "Song 0" the newest, on [stations] stations in turn. */
    private fun givenTracks(stations: Int) = runBlocking {
        database.stationDao().upsert((1..stations).map { stationRow(it) })
        database.withTransaction { repeat(TRACKS) { track(it, "Song $it", 1 + it % stations) } }
    }

    @Test
    fun deepInTheListTheNewestIsChosenWhenTheChosenSessionGoes() {
        runBlocking {
            database.stationDao().upsert((0..ROWS).map { stationRow(it, "Station $it") })
            database.withTransaction { repeat(ROWS) { session(it, it) } }
        }
        // Expanded windows show the chosen session's songs beside the list; the newest first.
        val model = compose.showHistory(graph, width = WidthClass.Expanded, history = history)
        compose.waitUntil(TIMEOUT) { chosen(model) == NEWEST }

        // Scrolled deep, the list reads again around where the user is, after the chosen session
        // goes, so its first row is not loaded.
        scrollTo(DEEP)
        compose.waitUntil(TIMEOUT) { shown("Station $DEEP") }
        runBlocking { database.historyDao().deleteSession(NEWEST) }

        compose.waitUntil(TIMEOUT) { chosen(model) == NEWEST + 1 }
    }

    /** The session chosen to show beside the list, once the screen is idle. */
    private fun chosen(model: HistoryViewModel) = compose.runOnIdle { model.state.value.chosenId }

    @Test
    fun aRowNotLoadedYetHoldsTheHeightOfARowAndIsNotRead() {
        val song = Song("Artist - Title", "Artist", "Title")
        val rows = rowsAfterPlaceholders(listOf(Track(1, SampleData.NOW, song, "Station 1")), 2)
        compose.showComponents {
            TrackList(rows.collectAsLazyPagingItems(), rememberLazyListState())
        }
        compose.waitUntil(TIMEOUT) { shown("Title") }

        // Each 60 dp, in its day's group's item, with the gap under it.
        val top = list().getUnclippedBoundsInRoot().top
        assertEquals(
            top + (60.dp + ListItemDefaults.SegmentedGap) * 2,
            compose.onNodeWithText("Title").getUnclippedBoundsInRoot().top,
        )
        // The two rows not loaded hold nothing to read: no text, label, state or action. Each is
        // the content of an item of the list's groups.
        val shown = compose.onAllNodes(hasParent(hasParent(hasVerticalList())))
        shown.filter(holdsNothing).assertCountEquals(2)
        shown.assertCountEquals(3)
    }

    private val holdsNothing =
        SemanticsMatcher("holds nothing to read") { !it.config.iterator().hasNext() }

    /**
     * At 200% text a row is taller than at 100%, and a row not loaded yet is as tall as a loaded
     * one with one line of each text, so rows do not shift as they load.
     */
    @Test
    @Config(fontScale = 2f)
    fun atLargeTextARowNotLoadedYetHoldsTheHeightOfARow() {
        val song = Song("Artist - Title", "Artist", "Title")
        val tracks = rowsAfterPlaceholders(listOf(Track(1, SampleData.NOW, song, "FIP")), 2)
        compose.showComponents {
            TrackList(tracks.collectAsLazyPagingItems(), rememberLazyListState())
        }
        compose.waitUntil(TIMEOUT) { shown("Title") }
        assertPlaceholdersAsTallAs("Title")
    }

    @Test
    @Config(fontScale = 2f)
    fun atLargeTextASessionNotLoadedYetHoldsTheHeightOfASession() {
        val session =
            SampleData.sessionTracksCleared.copy(
                station = SampleData.harbourJazz.copy(name = "FIP"),
            )
        val sessions = rowsAfterPlaceholders(listOf(session), 2)
        compose.showComponents {
            SessionList(sessions.collectAsLazyPagingItems(), rememberLazyListState(), null, {})
        }
        compose.waitUntil(TIMEOUT) { shown("FIP") }
        assertPlaceholdersAsTallAs("FIP")
    }

    /**
     * The row with [text], after two rows not loaded, starts two of its own heights down, each with
     * the gap under its group's item.
     */
    private fun assertPlaceholdersAsTallAs(text: String) {
        val top = list().getUnclippedBoundsInRoot().top
        val row = compose.onNodeWithText(text).getUnclippedBoundsInRoot()
        val item = row.bottom - row.top + ListItemDefaults.SegmentedGap
        assertEquals((top + item * 2).value, row.top.value, 0.01f)
    }

    /**
     * Scrolls to the row at [index], with [text], then writes a new row at the top through [change]
     * three times, and checks after each that the row is where it was.
     */
    private fun keepsItsPlace(text: String, index: Int, change: (Int) -> Unit) {
        scrollTo(index)
        compose.waitUntil(TIMEOUT) { shown(text) }
        compose.waitForIdle()
        val before = topOf(text)
        for (n in 1..3) {
            val count = rowCount()
            change(n)
            compose.waitUntil(TIMEOUT) { rowCount() != count }
            // Where the list settles once the rows on screen have loaded: the row, or nothing when
            // the list lost its place.
            compose.waitUntil(TIMEOUT) { rowsOnScreenLoaded() }
            assertEquals("After change $n", before, topOf(text))
        }
    }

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

    /** Whether no row the list has laid out on screen is still a row not loaded yet. */
    private fun rowsOnScreenLoaded() =
        compose
            .onAllNodes(hasVerticalList())
            .fetchSemanticsNodes()
            .firstOrNull()
            ?.children
            .orEmpty()
            .filter { it.layoutInfo.isPlaced }
            .none { holdsNothing.matches(it) }

    /** Whether the row with [text] is laid out on screen. */
    private fun shown(text: String) =
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().any { it.layoutInfo.isPlaced }

    /** Where the row with [text] is on screen, from the top; null when it is not shown. */
    private fun topOf(text: String) =
        if (shown(text)) compose.onNodeWithText(text).getUnclippedBoundsInRoot().top else null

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

    /** A song, [minutesAgo] minutes before now, on the station [station]. */
    private suspend fun track(minutesAgo: Int, text: String, station: Int = 1) {
        database
            .historyDao()
            .insertTrack(
                TrackEntity(0, testStationId(station), null, at(minutesAgo), text, null, text),
            )
    }

    /** An ended session of an hour on the station [station], [hoursAgo] hours before now. */
    private suspend fun session(hoursAgo: Int, station: Int) {
        val start = at(hoursAgo * 60)
        val end = start + Duration.ofHours(1)
        database
            .historyDao()
            .insertSession(SessionEntity(0, testStationId(station), start, end, end, false))
    }

    private fun at(minutesAgo: Int) = SampleData.NOW - Duration.ofMinutes(minutesAgo.toLong())

    private companion object {
        const val ROWS = 1000
        const val DEEP = 600
        const val SESSIONS = 10_000
        const val TRACKS = 50_000

        /** The newest session's ID: the first written. */
        const val NEWEST = 1L

        /**
         * Real time after which a wait fails, a guard only, to end a test that hangs: each wait is
         * for a condition. The reads behind one take real time, tens of milliseconds each for
         * 50,000 tracks on a recent Mac, but a machine busy with other builds has stretched one
         * wait past 10 seconds.
         */
        const val TIMEOUT = 60_000L
    }
}
