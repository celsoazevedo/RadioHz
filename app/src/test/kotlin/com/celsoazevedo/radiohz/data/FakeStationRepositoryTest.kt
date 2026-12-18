package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.PagedListReader
import com.celsoazevedo.radiohz.testing.SampleData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class FakeStationRepositoryTest : StationRepositoryContract() {
    private val fake = FakeStationRepository()

    override val repository: StationRepository = fake

    override suspend fun givenStored(vararg stations: Station) = fake.put(*stations)

    override suspend fun givenList(list: ListKey, state: ListState<List<Station>>) =
        fake.setList(list, state)

    override suspend fun givenListsDeleted() = fake.clearLists()

    override suspend fun givenIcecastEntry(station: Station) = fake.putIcecastEntries(station)

    @Test
    fun recordsTheListsOpenedAndRetried() = runTest {
        val list = ListKey.Genre("jazz")
        fake.setList(list, ListState.Error)

        fake.section(list).first()
        fake.retry(list)
        PagedListReader.read(fake.stations(list)) {
            awaitState(ListState.Error)
            retry()
            testScheduler.advanceUntilIdle()
        }

        assertEquals(listOf(list, list), fake.opened)
        assertEquals(listOf(list, list), fake.retried)
    }

    @Test
    fun recordsTheListsKeptFresh() = runTest {
        fake.keepFresh(ListKey.PopularWorldwide)
        fake.keepFresh(ListKey.Genre("jazz"))

        assertEquals(listOf(ListKey.PopularWorldwide, ListKey.Genre("jazz")), fake.kept)
    }

    @Test
    fun recordsPlayReportsAndStationRefreshes() = runTest {
        fake.reportPlay(SampleData.harbourJazz.id)
        fake.refreshStation(SampleData.meadowTalk.id)

        assertEquals(listOf(SampleData.harbourJazz.id), fake.reportedPlays)
        assertEquals(listOf(SampleData.meadowTalk.id), fake.refreshedStations)
    }

    @Test
    fun refusesAShowingListWithNoStations() {
        assertThrows(IllegalArgumentException::class.java) {
            fake.setList(ListKey.PopularWorldwide, ListState.Showing(emptyList()))
        }
    }
}
