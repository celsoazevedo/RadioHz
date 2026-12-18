package com.celsoazevedo.radiohz.testing

import androidx.paging.testing.asSnapshot
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.validation.stationIdOrNull
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The graph's fakes work together as the real parts do, and the sample data is consistent. */
class TestAppGraphTest {
    private val graph = TestAppGraph().withSampleData()

    @Test
    fun sampleDataFillsEveryPart() = runTest {
        assertEquals(
            SampleData.favourites,
            graph.favourites.favourites(FavouritesSort.YourOrder).first(),
        )
        assertEquals(SampleData.sessions, graph.history.sessions().asSnapshot())
        assertEquals(SampleData.recordings, graph.recordings.recordings.first())
        assertEquals(
            ListState.Showing(SampleData.stations),
            graph.stations.section(ListKey.PopularWorldwide).first(),
        )
    }

    @Test
    fun sampleStationsHaveValidAndDistinctIds() {
        val ids = SampleData.stations.map { it.id }

        assertEquals(ids, ids.mapNotNull(::stationIdOrNull))
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun startingASessionMarksTheFavouriteAsPlayed() = runTest {
        graph.history.startSession(SampleData.nowherePop.id, SampleData.NOW)

        val favourite = graph.favourites.favourites(FavouritesSort.RecentlyPlayed).first().first()
        assertEquals(SampleData.nowherePop, favourite.station)
        assertEquals(SampleData.NOW, favourite.playedAt)
    }

    @Test
    fun deletingARecordingThroughThePlayerRemovesItsRow() = runTest {
        graph.player.deleteRecording(SampleData.recordingAac.id)

        assertEquals(
            SampleData.recordings - SampleData.recordingAac,
            graph.recordings.recordings.first(),
        )
    }

    @Test
    fun clearCacheSparesWhatTheOtherPartsNeed() = runTest {
        val listedOnly = SampleData.harbourJazz.copy(id = "0a1b2c3d-0000-4000-8000-0000000000ff")
        val loaded = listedOnly.copy(id = "0a1b2c3d-0000-4000-8000-0000000000fe")
        graph.stations.setList(ListKey.Genre("jazz"), ListState.Showing(listOf(listedOnly, loaded)))
        graph.player.state.value = PlayerState(item = PlayerItem.LiveStation(loaded))

        graph.cache.clear()

        assertNull(graph.stations.station(listedOnly.id).first())
        assertNotNull(graph.stations.station(loaded.id).first())
        // Riverside Classical is only in a list; favourites, sessions and recordings refer to the
        // other sample stations.
        assertNull(graph.stations.station(SampleData.riversideClassical.id).first())
        (SampleData.stations - SampleData.riversideClassical).forEach {
            assertNotNull(graph.stations.station(it.id).first())
        }
    }
}
