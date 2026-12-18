package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.image.FakeLogoStore
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.SampleData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FakeCacheRepositoryTest : CacheRepositoryContract() {
    private val fakeStations = FakeStationRepository()
    private val fakeFavourites = FakeFavouriteRepository(fakeStations)
    private val logos = FakeLogoStore()
    private var inUse: String? = null
    private val logoBytes = mutableMapOf<String, Long>()
    private val fake =
        FakeCacheRepository(fakeStations, logos) {
            fakeFavourites.current.map { it.station.id }.toSet() + listOfNotNull(inUse)
        }

    override val cache: CacheRepository = fake

    override val stations: StationRepository = fakeStations

    override val favourites: FavouriteRepository = fakeFavourites

    override suspend fun givenList(list: ListKey, state: ListState<List<Station>>) =
        fakeStations.setList(list, state)

    override suspend fun givenStored(vararg stations: Station) = fakeStations.put(*stations)

    override fun givenStationInUse(stationId: String) {
        inUse = stationId
    }

    /** The fake store holds only totals: all the logos' bytes, and the favourites' it keeps. */
    override suspend fun givenLogo(address: String, bytes: Long) {
        logoBytes[address] = bytes
        val favicons = fakeFavourites.current.map { it.station.favicon }.toSet()
        logos.usedBytes.value = logoBytes.values.sum()
        logos.keptBytes = logoBytes.filterKeys { it in favicons }.values.sum()
    }

    @Test
    fun clearingEmptiesTheListsAndLeavesTheLogosTheTestKeeps() = runTest {
        fakeStations.setList(
            ListKey.PopularWorldwide,
            ListState.Showing(listOf(SampleData.harbourJazz)),
        )
        logos.usedBytes.value = 5_000_000
        logos.keptBytes = 200_000

        fake.clear()

        assertEquals(ListState.Loading, fakeStations.section(ListKey.PopularWorldwide).first())
        assertEquals(200_000L, fake.usedBytes.first())
        assertEquals(1, fake.clears)
    }
}
