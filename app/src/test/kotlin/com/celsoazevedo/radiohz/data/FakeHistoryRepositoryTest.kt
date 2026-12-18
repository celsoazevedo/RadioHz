package com.celsoazevedo.radiohz.data

import androidx.paging.testing.asSnapshot
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.PagedListReader
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class FakeHistoryRepositoryTest : HistoryRepositoryContract() {
    private val stations = FakeStationRepository()
    private val fakeFavourites = FakeFavouriteRepository(stations)
    private val fake = FakeHistoryRepository(stations, fakeFavourites)

    override val history: HistoryRepository = fake

    override val favourites: FavouriteRepository = fakeFavourites

    override suspend fun givenStored(vararg stations: Station) = this.stations.put(*stations)

    @Test
    fun putGivesTheSessionsAndSongsAsGiven() = runTest {
        SampleData.sessions.forEach { fake.put(it, SampleData.tracks[it].orEmpty()) }

        assertEquals(SampleData.sessions, fake.sessions().asSnapshot())
        assertEquals(
            SampleData.tracks.getValue(SampleData.sessionWithSongs),
            fake.sessionTracks(SampleData.sessionWithSongs.id).asSnapshot(),
        )
    }

    @Test
    fun putRefusesASongCountThatDoesNotMatchTheSongs() {
        assertThrows(IllegalArgumentException::class.java) {
            fake.put(SampleData.sessionWithSongs, emptyList())
        }
    }

    @Test
    fun readsGiveTheLoadingAndErrorStatesAndRetryRecovers() = runTest {
        fake.put(SampleData.sessionNoSongInfo)
        fake.reads.value = Reads.Hang

        PagedListReader.read(fake.sessions()) {
            awaitState(ListState.Loading)
            fake.reads.value = Reads.Fail
            awaitState(ListState.Error)
            fake.reads.value = Reads.Answer
            retry()
            awaitState(ListState.Showing(listOf(SampleData.sessionNoSongInfo)))
        }
    }
}
