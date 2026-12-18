package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.ReadFailure
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeFavouriteRepositoryTest : FavouriteRepositoryContract() {
    private val stations = FakeStationRepository()
    private val fake = FakeFavouriteRepository(stations)

    override val repository: FavouriteRepository = fake

    override suspend fun givenStored(vararg stations: Station) = this.stations.put(*stations)

    override fun givenTime(time: Instant) {
        fake.now = time
    }

    override suspend fun givenPlayed(stationId: String, time: Instant) =
        fake.markPlayed(stationId, time)

    override suspend fun givenRowDeleted(stationId: String) = stations.remove(stationId)

    override suspend fun givenIcecastEntry(station: Station) = stations.putIcecastEntries(station)

    @Test
    fun putKeepsTheGivenOrderAndTimesAndStoresTheStations() = runTest {
        fake.put(SampleData.favourites)

        assertEquals(SampleData.favourites, fake.favourites(FavouritesSort.YourOrder).first())
        assertEquals(SampleData.harbourJazz, stations.station(SampleData.harbourJazz.id).first())
    }

    @Test
    fun hangingReadsEmitNothingUntilTheyAnswer() = runTest {
        fake.put(SampleData.favourites)
        fake.reads.value = Reads.Hang
        var emitted = false
        val reading = launch {
            fake.favourites(FavouritesSort.Name).first().also { emitted = true }
        }
        testScheduler.advanceUntilIdle()
        assertEquals(false, emitted)

        fake.reads.value = Reads.Answer
        reading.join()
        assertTrue(emitted)
    }

    @Test
    fun failingReadsThrow() = runTest {
        fake.reads.value = Reads.Fail

        assertTrue(runCatching { fake.ids.first() }.exceptionOrNull() is ReadFailure)
    }

    @Test
    fun addingAStationThatIsNotStoredFailsTheTest() = runTest {
        val failure = runCatching { fake.add(SampleData.meadowTalk.id) }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
    }
}
