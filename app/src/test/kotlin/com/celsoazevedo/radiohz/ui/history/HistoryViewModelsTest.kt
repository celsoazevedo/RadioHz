package com.celsoazevedo.radiohz.ui.history

import androidx.lifecycle.SavedStateHandle
import androidx.paging.testing.asSnapshot
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.HistoryRepository
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.PagedListReader
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.components.ScreenMessage
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The History page's and a session page's logic, against the app graph's fakes (docs/testing.md,
 * view models): the lists, the station filter, the chosen session, and their states.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelsTest {
    private val graph = TestAppGraph().withSampleData()
    private val songs = SampleData.tracks

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** A History view model, its state collected as the screen does until the test ends. */
    private fun TestScope.history(
        stationId: String? = null,
        savedState: SavedStateHandle = SavedStateHandle(),
    ): HistoryViewModel {
        val model = HistoryViewModel(graph.history, graph.stations, savedState, stationId)
        backgroundScope.launch { model.state.collect {} }
        return model
    }

    /** A session page's view model for [sessionId], its state collected until the test ends. */
    private fun TestScope.session(sessionId: Long): SessionViewModel {
        val model = SessionViewModel(graph.history, sessionId)
        backgroundScope.launch { model.state.collect {} }
        return model
    }

    // Listening.

    @Test
    fun listeningListsTheSessionsNewestFirst() = runTest {
        assertEquals(SampleData.sessions, history().sessions.asSnapshot())
    }

    @Test
    fun listeningIsLoadingThenEmptyWithNothingListenedTo() = runTest {
        val empty = TestAppGraph()
        empty.history.reads.value = Reads.Hang
        val model = HistoryViewModel(empty.history, empty.stations, SavedStateHandle(), null)

        PagedListReader.read(model.sessions) {
            awaitState(ListState.Loading)
            empty.history.reads.value = Reads.Answer
            awaitState(ListState.Empty)
        }
    }

    @Test
    fun listeningThatCannotBeReadIsAnErrorThatRetryRecovers() = runTest {
        graph.history.reads.value = Reads.Fail
        val model = history()

        PagedListReader.read(model.sessions) {
            awaitState(ListState.Error)
            graph.history.reads.value = Reads.Answer
            retry()
            awaitState(ListState.Showing(SampleData.sessions))
        }
    }

    // Tracks and its filter.

    @Test
    fun tracksListsEverySongNewestFirst() = runTest {
        val all = songs.values.flatten().sortedByDescending { it.playedAt }

        assertEquals(all, history().tracks.asSnapshot())
    }

    @Test
    fun tracksFromThePlayerAreFilteredToItsStation() = runTest {
        val model = history(stationId = SampleData.harbourJazz.id)
        runCurrent()

        assertEquals(songs.getValue(SampleData.sessionInProgress), model.stationTracks.asSnapshot())
        assertTrue(model.state.value.filtered)
        assertEquals(SampleData.harbourJazz, model.state.value.filterStation)
    }

    @Test
    fun aFilterToAStationWithNoSongsIsEmpty() = runTest {
        val model = history(stationId = SampleData.quietHours.id)

        PagedListReader.read(model.stationTracks) { awaitState(ListState.Empty) }
        runCurrent()
        assertTrue(model.state.value.filtered)
        assertEquals(SampleData.quietHours, model.state.value.filterStation)
    }

    @Test
    fun clearingTheFilterListsEverySongAndOutlivesTheViewModel() = runTest {
        val savedState = SavedStateHandle()
        val model = history(SampleData.harbourJazz.id, savedState)

        model.clearFilter()
        runCurrent()

        assertFalse(model.state.value.filtered)
        assertNull(model.state.value.filterStation)
        assertEquals(songs.values.flatten().size, model.tracks.asSnapshot().size)
        // A view model made again from the saved state, as after the process ended.
        val again = history(SampleData.harbourJazz.id, savedState)
        runCurrent()
        assertFalse(again.state.value.filtered)
    }

    /** Asked for again, as by the player's song, the page filters to its station again. */
    @Test
    fun theFilterComesBackAsThePageWasOpened() = runTest {
        val savedState = SavedStateHandle()
        val model = history(SampleData.harbourJazz.id, savedState)
        model.clearFilter()
        runCurrent()

        model.filterAsOpened()
        runCurrent()

        assertTrue(model.state.value.filtered)
        assertEquals(SampleData.harbourJazz, model.state.value.filterStation)
        assertEquals(songs.getValue(SampleData.sessionInProgress), model.stationTracks.asSnapshot())
        val again = history(SampleData.harbourJazz.id, savedState)
        runCurrent()
        assertTrue(again.state.value.filtered)
    }

    /** The chip needs the station; without it the chip is left out and the filter still holds. */
    @Test
    fun aFilterWhoseStationCannotBeReadStillFiltersWithoutItsStation() = runTest {
        val stations =
            object : StationRepository by graph.stations {
                override fun station(id: String): Flow<Station?> = flow { throw IOException() }
            }
        val model =
            HistoryViewModel(graph.history, stations, SavedStateHandle(), SampleData.harbourJazz.id)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()

        assertTrue(model.state.value.filtered)
        assertNull(model.state.value.filterStation)
        assertEquals(songs.getValue(SampleData.sessionInProgress), model.stationTracks.asSnapshot())
    }

    /**
     * Before the station and the session are read, the state already says what the saved state
     * does, so the page shows the filtered list, never every song for a moment first.
     */
    @Test
    fun theFilterAndTheChosenSessionAreKnownBeforeAnythingIsRead() = runTest {
        val savedState = SavedStateHandle()
        history(SampleData.harbourJazz.id, savedState).choose(SampleData.sessionWithSongs.id)

        val again = history(SampleData.harbourJazz.id, savedState)

        assertTrue(again.state.value.filtered)
        assertEquals(SampleData.sessionWithSongs.id, again.state.value.chosenId)
    }

    @Test
    fun tracksThatCannotBeReadAreAnErrorThatRetryRecovers() = runTest {
        graph.history.reads.value = Reads.Fail
        val model = history()

        PagedListReader.read(model.tracks) {
            awaitState(ListState.Error)
            graph.history.reads.value = Reads.Answer
            retry()
            states.first { it is ListState.Showing }
        }
    }

    // The chosen session, beside the list on expanded screens.

    @Test
    fun nothingIsChosenAtFirst() = runTest {
        val model = history()
        runCurrent()

        assertNull(model.state.value.chosenId)
        assertNull(model.state.value.chosen)
    }

    @Test
    fun choosingASessionShowsItAndItsSongs() = runTest {
        val model = history()

        model.choose(SampleData.sessionWithSongs.id)
        runCurrent()

        assertEquals(SampleData.sessionWithSongs.id, model.state.value.chosenId)
        assertEquals(
            SessionState.Showing(SampleData.sessionWithSongs),
            model.state.value.chosen,
        )
        assertEquals(songs.getValue(SampleData.sessionWithSongs), model.chosenTracks.asSnapshot())
    }

    @Test
    fun theChosenSessionOutlivesTheViewModel() = runTest {
        val savedState = SavedStateHandle()
        history(savedState = savedState).choose(SampleData.sessionNoSongInfo.id)

        val again = history(savedState = savedState)
        runCurrent()

        assertEquals(SampleData.sessionNoSongInfo.id, again.state.value.chosenId)
    }

    @Test
    fun aChosenSessionThatIsClearedIsGone() = runTest {
        val model = history()
        model.choose(SampleData.sessionNoSongInfo.id)
        runCurrent()

        graph.history.clearSessions()
        runCurrent()

        assertEquals(SessionState.Gone, model.state.value.chosen)
    }

    @Test
    fun aChosenSessionThatCannotBeReadIsAnErrorThatRetryRecovers() = runTest {
        val model = history()
        graph.history.reads.value = Reads.Fail
        model.choose(SampleData.sessionNoSongInfo.id)
        runCurrent()
        assertEquals(SessionState.Error, model.state.value.chosen)

        graph.history.reads.value = Reads.Answer
        model.retryChosen()
        runCurrent()

        assertEquals(SessionState.Showing(SampleData.sessionNoSongInfo), model.state.value.chosen)
    }

    // A session's own page.

    @Test
    fun aSessionPageShowsTheSessionAndItsSongs() = runTest {
        val model = session(SampleData.sessionInProgress.id)
        assertEquals(SessionState.Loading, model.state.value)

        runCurrent()

        assertEquals(SessionState.Showing(SampleData.sessionInProgress), model.state.value)
        assertEquals(songs.getValue(SampleData.sessionInProgress), model.tracks.asSnapshot())
    }

    @Test
    fun aSessionPageFollowsItsSessionAsItsSongsArrive() = runTest {
        val model = session(SampleData.sessionInProgress.id)
        runCurrent()

        graph.history.addTrack(
            SampleData.sessionInProgress.id,
            SampleData.NOW,
            songs.getValue(SampleData.sessionWithSongs).last().song,
        )
        runCurrent()

        val shown = (model.state.value as SessionState.Showing).session
        assertEquals(SampleData.sessionInProgress.songCount + 1, shown.songCount)
    }

    @Test
    fun aSessionPageWhoseSessionIsClearedIsGone() = runTest {
        val model = session(SampleData.sessionTracksCleared.id)
        runCurrent()

        graph.history.clearSessions()
        runCurrent()

        assertEquals(SessionState.Gone, model.state.value)
    }

    @Test
    fun aSessionPageThatCannotBeReadIsAnErrorThatRetryRecovers() = runTest {
        graph.history.reads.value = Reads.Fail
        val model = session(SampleData.sessionWithSongs.id)
        runCurrent()
        assertEquals(SessionState.Error, model.state.value)

        graph.history.reads.value = Reads.Answer
        model.retry()
        runCurrent()

        assertEquals(SessionState.Showing(SampleData.sessionWithSongs), model.state.value)
    }

    // Selecting (docs/features/history.md, selecting).

    /** Every song, newest first, as Tracks lists them. */
    private val allSongs = songs.values.flatten().sortedByDescending { it.playedAt }

    @Test
    fun pressAndHoldSelectsASessionAndTapsAddOrLeaveOut() = runTest {
        val model = history()
        val (first, second) = SampleData.sessions.filter { it.endedAt != null }

        model.selectSession(first.id)
        model.toggleSession(second.id)
        runCurrent()
        assertEquals(setOf(first.id, second.id), model.state.value.selectedSessions)

        model.toggleSession(first.id)
        model.toggleSession(second.id)
        runCurrent()
        assertEquals(emptySet<Long>(), model.state.value.selectedSessions)
    }

    /** Select all is every session but the one with sound, which cannot be deleted. */
    @Test
    fun selectAllSessionsLeavesOutTheOneInProgress() = runTest {
        val model = history()
        model.selectSession(SampleData.sessions.last().id)

        model.selectAllSessions()
        runCurrent()

        assertEquals(
            SampleData.sessions.filter { it.endedAt != null }.map { it.id }.toSet(),
            model.state.value.selectedSessions,
        )
    }

    @Test
    fun deletingTheSessionsSelectedKeepsTheOthersAndTheirSongs() = runTest {
        val model = history()
        val ended = SampleData.sessions.filter { it.endedAt != null }
        model.selectSession(ended[0].id)
        model.toggleSession(ended[1].id)

        model.deleteSelectedSessions()
        runCurrent()

        assertEquals(emptySet<Long>(), model.state.value.selectedSessions)
        assertEquals(
            SampleData.sessions.map { it.id } - setOf(ended[0].id, ended[1].id),
            model.sessions.asSnapshot().map { it.id },
        )
        assertEquals(allSongs.size, model.tracks.asSnapshot().size)
        assertEquals(
            ScreenMessage.Count(R.plurals.history_delete_sessions_message, 2),
            model.state.value.message,
        )
    }

    /**
     * Delete just as a paused session has its sound again, before the list shows it: the session is
     * kept and not counted, and with none deleted nothing is said.
     */
    @Test
    fun deletingASessionWhoseSoundCameBackKeepsItAndDoesNotCountIt() = runTest {
        val model = history()
        val paused = SampleData.sessionInProgress
        val other = SampleData.sessions.last()
        for ((selected, said) in
            listOf(
                listOf(paused.id, other.id) to
                    ScreenMessage.Count(R.plurals.history_delete_sessions_message, 1),
                listOf(paused.id) to null,
            )) {
            graph.history.endSession(paused.id, SampleData.NOW)
            selected.forEach(model::toggleSession)
            graph.history.startSession(paused.station.id, SampleData.NOW)

            model.deleteSelectedSessions()
            runCurrent()

            assertEquals(emptySet<Long>(), model.state.value.selectedSessions)
            assertEquals(said, model.state.value.message)
            val left = model.sessions.asSnapshot().map { it.id }
            assertTrue(paused.id in left)
            assertFalse(other.id in left)
            model.messageShown()
        }
    }

    @Test
    fun selectAllTracksIsEverySongOrTheStationsWhileFiltered() = runTest {
        val all = history()
        all.selectTrack(allSongs[0].id)
        all.selectAllTracks()
        runCurrent()
        assertEquals(allSongs.map { it.id }.toSet(), all.state.value.selectedTracks)

        val station = SampleData.sessionWithSongs.station.id
        val filtered = history(stationId = station)
        filtered.selectTrack(allSongs[0].id)
        filtered.selectAllTracks()
        runCurrent()
        assertEquals(
            graph.history.trackIds(station).toSet(),
            filtered.state.value.selectedTracks,
        )
    }

    @Test
    fun deletingTheSongsSelectedKeepsTheOthers() = runTest {
        val model = history()
        model.selectTrack(allSongs[0].id)
        model.toggleTrack(allSongs[1].id)

        model.deleteSelectedTracks()
        runCurrent()

        assertEquals(emptySet<Long>(), model.state.value.selectedTracks)
        assertEquals(allSongs.drop(2), model.tracks.asSnapshot())
        assertEquals(
            ScreenMessage.Count(R.plurals.history_delete_tracks_message, 2),
            model.state.value.message,
        )
    }

    @Test
    fun clearingTheFilterOrClosingEndsTheSelection() = runTest {
        val model = history(stationId = SampleData.sessionWithSongs.station.id)
        model.selectTrack(allSongs[0].id)
        model.clearFilter()
        runCurrent()
        assertEquals(emptySet<Long>(), model.state.value.selectedTracks)

        model.selectTrack(allSongs[0].id)
        model.selectSession(SampleData.sessions.last().id)
        model.endSelection()
        runCurrent()
        assertEquals(emptySet<Long>(), model.state.value.selectedTracks)
        assertEquals(emptySet<Long>(), model.state.value.selectedSessions)
    }

    /** A failed delete says so, and not that anything was deleted, in Listening and in Tracks. */
    @Test
    fun aFailedDeleteSaysTheChangeCouldNotBeMade() = runTest {
        val failing =
            object : HistoryRepository by graph.history {
                override suspend fun deleteSessions(ids: Collection<Long>) = throw IOException()

                override suspend fun deleteTracks(ids: Collection<Long>) = throw IOException()
            }
        val model = HistoryViewModel(failing, graph.stations, SavedStateHandle(), null)
        backgroundScope.launch { model.state.collect {} }
        val deletes =
            listOf(
                { model.selectTrack(allSongs[0].id) } to model::deleteSelectedTracks,
                {
                    model.selectSession(SampleData.sessions.last().id)
                } to model::deleteSelectedSessions,
            )

        for ((select, delete) in deletes) {
            select()
            delete()
            runCurrent()

            assertEquals(ScreenMessage.Text(R.string.change_failed), model.state.value.message)
            model.messageShown()
            runCurrent()
            assertEquals(null, model.state.value.message)
        }
    }
}
