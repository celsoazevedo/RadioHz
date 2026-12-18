package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.SampleData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the settings screen, and every screen after it, rely on from a [CacheRepository]: the KDoc
 * of the interface and docs/data.md, clear cache and the station copy. Written once, run against
 * the fake and the real repository (docs/testing.md, contract tests). That clearing reaches the
 * logo store is here; the logo store's own test has the rest of which logos go.
 */
abstract class CacheRepositoryContract {
    protected abstract val cache: CacheRepository

    /** The stations and favourites of the same data, to see what clearing keeps. */
    protected abstract val stations: StationRepository

    protected abstract val favourites: FavouriteRepository

    /** Arranges [list] to show [state], as in [StationRepositoryContract.givenList]. */
    protected abstract suspend fun givenList(list: ListKey, state: ListState<List<Station>>)

    /** Stores [stations] as rows the app knows, outside any list. */
    protected abstract suspend fun givenStored(vararg stations: Station)

    /** Makes [stationId] the station in use (DataGraph.stationInUse). */
    protected abstract fun givenStationInUse(stationId: String)

    /** Stores a logo of [bytes] at [address]. Favourites are arranged before their logos. */
    protected abstract suspend fun givenLogo(address: String, bytes: Long)

    @Test
    fun theSpaceUsedIsNeverNegative() = runTest {
        assertTrue(cache.usedBytes.first() >= 0)
    }

    @Test
    fun clearingDeletesListedStationsThatNothingNeedsAndSparesTheRest() = runTest {
        val listedOnly = SampleData.meadowTalk
        val favourite = SampleData.harbourJazz
        val loaded = SampleData.quietHours
        givenList(ListKey.PopularWorldwide, ListState.Showing(listOf(listedOnly, favourite)))
        favourites.add(favourite.id)
        givenStored(loaded)
        givenStationInUse(loaded.id)

        cache.clear()

        assertNull(stations.station(listedOnly.id).first())
        assertEquals(favourite, stations.station(favourite.id).first())
        assertEquals(loaded, stations.station(loaded.id).first())
        assertEquals(
            listOf(favourite),
            favourites.favourites(FavouritesSort.YourOrder).first().map { it.station },
        )
    }

    @Test
    fun clearingRemovesEveryLogoButFavouritesLogos() = runTest {
        val favourite = SampleData.harbourJazz
        givenStored(favourite)
        favourites.add(favourite.id)
        givenLogo(favourite.favicon, bytes = 1_000)
        givenLogo("https://logos.example/other.png", bytes = 2_000)
        assertEquals(3_000L, cache.usedBytes.first())

        cache.clear()

        assertEquals("Only the favourite's logo is left", 1_000L, cache.usedBytes.first())
    }
}
