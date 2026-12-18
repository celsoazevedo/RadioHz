package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.testing.SampleData
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What screens rely on from a [FavouriteRepository]: the KDoc of the interface and
 * docs/features/favourites.md. Written once, run against the fake and the real repository
 * (docs/testing.md, contract tests). Each test starts from no favourites.
 */
abstract class FavouriteRepositoryContract {
    protected abstract val repository: FavouriteRepository

    /** Stores [stations] as rows the app knows, so they can be added. */
    protected abstract suspend fun givenStored(vararg stations: Station)

    /** Makes the repository's clock read [time], the time [FavouriteRepository.add] records. */
    protected abstract fun givenTime(time: Instant)

    /** Records that [stationId] was played at [time], as History does when sound starts. */
    protected abstract suspend fun givenPlayed(stationId: String, time: Instant)

    /** Deletes the stored row of [stationId], as Clear cache does once nothing refers to it. */
    protected abstract suspend fun givenRowDeleted(stationId: String)

    /**
     * Puts an entry of the Icecast directory's list, as a search shows it, [station], which is not
     * stored.
     */
    protected abstract suspend fun givenIcecastEntry(station: Station)

    // Named so that their order by name is neither their order added nor their IDs' order.
    private val charlie = station(1, "Charlie Radio")
    private val alpha = station(2, "alpha radio")
    private val bravo = station(3, "Bravo Radio")
    private val delta = station(4, "Delta Radio")

    @Test
    fun startsWithNoFavourites() = runTest {
        assertEquals(
            emptyList<Favourite>(),
            repository.favourites(FavouritesSort.YourOrder).first(),
        )
        assertEquals(emptySet<String>(), repository.ids.first())
        assertEquals(false, repository.any())
    }

    /** What the Automatic start page follows: true from the first favourite to the last. */
    @Test
    fun anySaysWhetherThereIsAFavourite() = runTest {
        givenStored(charlie, alpha)
        repository.add(charlie.id)
        assertEquals(true, repository.any())
        repository.add(alpha.id)
        assertEquals(true, repository.any())

        repository.remove(charlie.id)
        assertEquals(true, repository.any())
        repository.remove(alpha.id)
        assertEquals(false, repository.any())
    }

    @Test
    fun addPutsTheStationAtTheEndOfYourOrderWithTheTimeAdded() = runTest {
        givenStored(charlie, alpha)
        givenTime(at(1))
        repository.add(charlie.id)
        givenTime(at(2))
        repository.add(alpha.id)

        assertEquals(
            listOf(Favourite(charlie, 0, at(1), null), Favourite(alpha, 1, at(2), null)),
            repository.favourites(FavouritesSort.YourOrder).first { it.size == 2 },
        )
        assertEquals(setOf(charlie.id, alpha.id), repository.ids.first { it.size == 2 })
    }

    /** An Icecast entry a search shows is copied into the stations, then added. */
    @Test
    fun addingAnIcecastEntryCopiesItFirst() = runTest {
        val entry =
            Station(
                id = "0a1b2c3d-0000-3000-8000-200000000005",
                name = "Echo Stream",
                url = "https://echo.example/live",
                urlResolved = "",
                homepage = "",
                favicon = "",
                tags = "jazz",
                countryCode = "",
                state = "",
                codec = "MP3",
                bitrate = 128,
                hls = false,
                source = StationSource.Icecast,
            )
        givenIcecastEntry(entry)
        givenTime(at(1))

        repository.add(entry.id)

        assertEquals(
            listOf(Favourite(entry, 0, at(1), null)),
            repository.favourites(FavouritesSort.YourOrder).first { it.isNotEmpty() },
        )
    }

    @Test
    fun eachSortHasItsOrder() = runTest {
        addInOrder(charlie, alpha, bravo)
        givenPlayed(charlie.id, at(10))
        givenPlayed(bravo.id, at(11))

        assertEquals(listOf(charlie, alpha, bravo), stationsIn(FavouritesSort.YourOrder))
        assertEquals(listOf(alpha, bravo, charlie), stationsIn(FavouritesSort.Name))
        assertEquals(listOf(bravo, alpha, charlie), stationsIn(FavouritesSort.RecentlyAdded))
        // Played ones newest first, then those never played.
        assertEquals(listOf(bravo, charlie, alpha), stationsIn(FavouritesSort.RecentlyPlayed))
    }

    @Test
    fun removeReturnsTheFavouriteAsItWasAndRemovesIt() = runTest {
        addInOrder(charlie, alpha, bravo)
        val before = repository.favourites(FavouritesSort.YourOrder).first()

        val removed = repository.remove(alpha.id)

        assertEquals(before[1], removed)
        assertEquals(listOf(charlie, bravo), stationsIn(FavouritesSort.YourOrder))
        assertEquals(setOf(charlie.id, bravo.id), repository.ids.first { it.size == 2 })
    }

    @Test
    fun removingAStationThatIsNotAFavouriteReturnsNull() = runTest {
        givenStored(charlie)

        assertNull(repository.remove(charlie.id))
    }

    @Test
    fun restorePutsTheFavouriteBackWhereItWasWithItsTimes() = runTest {
        addInOrder(charlie, alpha, bravo)
        givenPlayed(alpha.id, at(10))
        val before =
            repository.favourites(FavouritesSort.YourOrder).first { it[1].playedAt != null }

        repository.restore(checkNotNull(repository.remove(alpha.id)))

        assertEquals(before, repository.favourites(FavouritesSort.YourOrder).first { it.size == 3 })
    }

    @Test
    fun restoreWorksAfterClearCacheDeletedTheStationsRow() = runTest {
        addInOrder(charlie, alpha)
        val removed = checkNotNull(repository.remove(alpha.id))
        givenRowDeleted(alpha.id)

        repository.restore(removed)

        assertEquals(listOf(charlie, alpha), stationsIn(FavouritesSort.YourOrder))
    }

    @Test
    fun moveUnderYourOrderMovesTheStationAndRenumbers() = runTest {
        addInOrder(charlie, alpha, bravo, delta)

        repository.move(delta.id, 1, FavouritesSort.YourOrder)

        val moved = repository.favourites(FavouritesSort.YourOrder).first { it[1].station == delta }
        assertEquals(listOf(charlie, delta, alpha, bravo), moved.map { it.station })
        assertEquals(listOf(0, 1, 2, 3), moved.map { it.position })
    }

    /** Under another sort, "Your order" first becomes the order shown. */
    @Test
    fun moveUnderAnotherSortSavesTheOrderShownAsYourOrder() = runTest {
        addInOrder(charlie, alpha, bravo)

        // By name: alpha, Bravo, Charlie. Moving alpha to the end gives Bravo, Charlie, alpha.
        repository.move(alpha.id, 2, FavouritesSort.Name)

        assertEquals(
            listOf(bravo, charlie, alpha),
            repository
                .favourites(FavouritesSort.YourOrder)
                .first { it.first().station == bravo }
                .map { it.station },
        )
        assertEquals(listOf(alpha, bravo, charlie), stationsIn(FavouritesSort.Name))
    }

    /** The order shown is each sort's own, so a move under each starts from a different order. */
    @Test
    fun moveUnderRecentlyPlayedOrRecentlyAddedStartsFromThatOrder() = runTest {
        addInOrder(charlie, alpha, bravo, delta)
        givenPlayed(alpha.id, at(10))
        givenPlayed(charlie.id, at(11))

        // Recently played: Charlie, alpha, then Bravo and Delta never played. Delta to the top.
        repository.move(delta.id, 0, FavouritesSort.RecentlyPlayed)

        assertEquals(listOf(delta, charlie, alpha, bravo), stationsIn(FavouritesSort.YourOrder))

        // Recently added: Delta, Bravo, alpha, Charlie. Charlie to the top.
        repository.move(charlie.id, 0, FavouritesSort.RecentlyAdded)

        assertEquals(listOf(charlie, delta, bravo, alpha), stationsIn(FavouritesSort.YourOrder))
    }

    /** Adds [stations] one a minute apart, from [at] 1. */
    private suspend fun addInOrder(vararg stations: Station) {
        givenStored(*stations)
        stations.forEachIndexed { index, station ->
            givenTime(at(index + 1))
            repository.add(station.id)
        }
        repository.favourites(FavouritesSort.YourOrder).first { it.size == stations.size }
    }

    private suspend fun stationsIn(sort: FavouritesSort): List<Station> =
        repository.favourites(sort).first().map { it.station }

    /** [minutes] after [SampleData.NOW]. */
    private fun at(minutes: Int): Instant =
        SampleData.NOW.plus(Duration.ofMinutes(minutes.toLong()))

    private fun station(n: Int, name: String) =
        SampleData.harbourJazz.copy(
            id = "0a1b2c3d-0000-4000-8000-2%011d".format(Locale.ROOT, n),
            name = name,
        )
}
