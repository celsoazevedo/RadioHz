package com.celsoazevedo.radiohz.ui.stations

import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.PagedListReader
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A full list's logic against the app graph's fakes (docs/testing.md, view models). */
@OptIn(ExperimentalCoroutinesApi::class)
class StationListViewModelTest {
    private val graph = TestAppGraph().withSampleData()
    private val jazz = ListKey.Genre("jazz")

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.shown(
        favourites: FavouriteRepository = graph.favourites,
    ): StationListViewModel {
        val model = StationListViewModel(jazz, graph.stations, favourites, graph.player)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        return model
    }

    private suspend fun StationListViewModel.awaitList(expected: ListState<List<Station>>) =
        PagedListReader.read(stations) { awaitState(expected) }

    @Test
    fun showsItsListInEachState() = runTest {
        val model = shown()
        model.awaitList(ListState.Loading)

        graph.stations.setList(jazz, ListState.Empty)
        model.awaitList(ListState.Empty)

        graph.stations.setList(jazz, ListState.Error)
        model.awaitList(ListState.Error)

        val failed = ListState.Showing(listOf(SampleData.harbourJazz), refreshFailed = true)
        graph.stations.setList(jazz, failed)
        model.awaitList(failed)

        graph.stations.setList(jazz, ListState.Showing(SampleData.stations))
        model.awaitList(ListState.Showing(SampleData.stations))
    }

    @Test
    fun opensOnlyItsOwnList() = runTest {
        val model = shown()
        graph.stations.setList(jazz, ListState.Showing(SampleData.stations))

        model.awaitList(ListState.Showing(SampleData.stations))

        assertTrue(graph.stations.opened.all { it == jazz })
    }

    @Test
    fun retryIsThePagedItemsOwn() = runTest {
        graph.stations.setList(jazz, ListState.Error)
        val model = shown()

        PagedListReader.read(model.stations) {
            awaitState(ListState.Error)
            retry()
            runCurrent()
        }

        assertEquals(listOf(jazz), graph.stations.retried)
    }

    @Test
    fun aFailedReadOfTheFavouritesHidesTheHearts() = runTest {
        graph.favourites.reads.value = Reads.Fail
        assertNull(shown().state.value.favouriteIds)
    }

    /**
     * docs/design-system.md, the playing station: the loaded station while sound is expected from
     * it, connecting as well as playing; none while paused, in error, stopped or playing a saved
     * recording.
     */
    @Test
    fun marksThePlayingStationButNotWhenPausedInErrorStoppedOrARecording() = runTest {
        val model = shown()
        assertNull(model.state.value.playingStationId)

        graph.player.state.value = SampleData.playing
        runCurrent()
        assertEquals(SampleData.harbourJazz.id, model.state.value.playingStationId)

        graph.player.state.value = SampleData.connecting
        runCurrent()
        assertEquals(SampleData.meadowTalk.id, model.state.value.playingStationId)

        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        runCurrent()
        assertNull(model.state.value.playingStationId)

        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Error)
        runCurrent()
        assertNull(model.state.value.playingStationId)

        graph.player.state.value = SampleData.playingRecording
        runCurrent()
        assertNull(model.state.value.playingStationId)

        graph.player.state.value = PlayerState()
        runCurrent()
        assertNull(model.state.value.playingStationId)
    }
}
