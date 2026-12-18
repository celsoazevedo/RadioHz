package com.celsoazevedo.radiohz.data

import androidx.paging.testing.asSnapshot
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.SearchSort
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.testing.PagedListReader
import com.celsoazevedo.radiohz.testing.SampleData
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What screens and the player rely on from a [StationRepository]: the KDoc of the interface and
 * docs/data.md. Written once, run against the fake and the real repository (docs/testing.md,
 * contract tests). A subclass gives the repository and the ways to arrange its data; JUnit makes a
 * new instance for each test, so each test starts from an empty repository.
 */
abstract class StationRepositoryContract {
    /** The repository under test, the same one for the whole of a test. */
    protected abstract val repository: StationRepository

    /** Stores [stations] as rows the app knows, outside any list. */
    protected abstract suspend fun givenStored(vararg stations: Station)

    /**
     * Arranges [list] so that opening it shows [state] and nothing else until it is changed again:
     * Loading is a first fetch that does not finish, Empty a fetch that found nothing, Showing
     * saved rows (with `refreshFailed`, rows older than 24 hours whose refresh fails), Error a
     * first fetch that fails. Arranging it again may need a Retry to show, as on a phone.
     */
    protected abstract suspend fun givenList(list: ListKey, state: ListState<List<Station>>)

    /**
     * Deletes every list, as Clear cache does. A list fetched after that does not finish until it
     * is arranged again with [givenList].
     */
    protected abstract suspend fun givenListsDeleted()

    /**
     * Puts an entry of the Icecast directory's list, as a search shows it, [station], which is not
     * stored.
     */
    protected abstract suspend fun givenIcecastEntry(station: Station)

    @Test
    fun aStoredStationIsReadByItsIdAndAnUnknownOneIsNull() = runTest {
        givenStored(SampleData.harbourJazz)

        assertEquals(SampleData.harbourJazz, repository.station(SampleData.harbourJazz.id).first())
        assertNull(repository.station(SampleData.meadowTalk.id).first())
    }

    /**
     * A saved station, and one the phone does not have, have no details from radio-browser
     * (docs/data.md, sources).
     */
    @Test
    fun aSavedOrUnknownStationHasNoDetails() = runTest {
        givenStored(SampleData.harbourJazz.copy(source = StationSource.Own))

        assertNull(repository.radioBrowserDetails(SampleData.harbourJazz.id))
        assertNull(repository.radioBrowserDetails(SampleData.meadowTalk.id))
    }

    /**
     * An Icecast entry is stored once copied, as an Icecast station; a stored station is left as it
     * is, and an ID no entry has stores nothing.
     */
    @Test
    fun anIcecastEntryIsStoredOnceCopied() = runTest {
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
        givenStored(SampleData.harbourJazz)
        assertNull(repository.station(entry.id).first())

        repository.copyIcecastEntry(entry.id)
        repository.copyIcecastEntry(SampleData.harbourJazz.id)
        repository.copyIcecastEntry(SampleData.meadowTalk.id)

        assertEquals(entry, repository.station(entry.id).first())
        assertEquals(SampleData.harbourJazz, repository.station(SampleData.harbourJazz.id).first())
        assertNull(repository.station(SampleData.meadowTalk.id).first())
    }

    @Test
    fun aStationInAListIsStored() = runTest {
        givenList(ListKey.PopularWorldwide, ListState.Showing(listOf(SampleData.nowherePop)))

        assertEquals(SampleData.nowherePop, repository.station(SampleData.nowherePop.id).first())
    }

    @Test
    fun aSectionShowsTheFirstEightStationsInOrder() = runTest {
        val twelve = numberedStations(12)
        givenList(ListKey.PopularWorldwide, ListState.Showing(twelve))

        assertEquals(
            ListState.Showing(twelve.take(8)),
            repository.section(ListKey.PopularWorldwide).first { it is ListState.Showing },
        )
    }

    @Test
    fun aSectionShowsEachListState() = runTest {
        val rows = numberedStations(2)
        val states =
            mapOf(
                ListKey.Genre("loading") to ListState.Loading,
                ListKey.Genre("empty") to ListState.Empty,
                ListKey.Genre("showing") to ListState.Showing(rows),
                ListKey.Genre("stale") to ListState.Showing(rows, refreshFailed = true),
                ListKey.Genre("error") to ListState.Error,
            )
        states.forEach { (list, state) -> givenList(list, state) }

        states.forEach { (list, state) -> repository.section(list).first { it == state } }
    }

    @Test
    fun aSectionShowsTheListAfterRetry() = runTest {
        val list = ListKey.Genre("jazz")
        givenList(list, ListState.Error)
        repository.section(list).first { it == ListState.Error }

        givenList(list, ListState.Showing(numberedStations(3)))
        repository.retry(list)

        repository.section(list).first { it == ListState.Showing(numberedStations(3)) }
    }

    @Test
    fun theFullListGivesEveryStationInOrderAPageAtATime() = runTest {
        val many = numberedStations(220)
        givenList(ListKey.PopularInCountry(Country("PT")), ListState.Showing(many))

        val loaded =
            repository.stations(ListKey.PopularInCountry(Country("PT"))).asSnapshot {
                scrollTo(many.lastIndex)
            }

        assertEquals(many, loaded)
    }

    @Test
    fun theFullListShowsEachListStateThroughItsLoadStates() = runTest {
        val rows = numberedStations(3)
        val states =
            listOf(
                ListState.Loading,
                ListState.Empty,
                ListState.Showing(rows),
                ListState.Showing(rows, refreshFailed = true),
                ListState.Error,
            )

        states.forEachIndexed { index, state ->
            val list = ListKey.Genre("genre$index")
            givenList(list, state)
            PagedListReader.read(repository.stations(list)) { awaitState(state) }
        }
    }

    @Test
    fun theFullListShowsTheListAfterThePagedItemsRetry() = runTest {
        val list = ListKey.Genre("news")
        val rows = numberedStations(3)
        givenList(list, ListState.Error)

        PagedListReader.read(repository.stations(list)) {
            awaitState(ListState.Error)
            givenList(list, ListState.Showing(rows))
            retry()
            awaitState(ListState.Showing(rows))
        }
    }

    /**
     * A full list deleted while it is shown, as by Clear cache, is opened again as new
     * (docs/data.md, refreshing): loading, then the first page fetched.
     */
    @Test
    fun aFullListDeletedWhileShownIsOpenedAgainAsNew() = runTest {
        val list = ListKey.Genre("rock")
        givenList(list, ListState.Showing(numberedStations(3)))

        PagedListReader.read(repository.stations(list)) {
            awaitState(ListState.Showing(numberedStations(3)))
            givenListsDeleted()
            states.firstWithin("The deleted list was not opened again: it did not load") {
                it == ListState.Loading
            }
            givenList(list, ListState.Showing(numberedStations(5)))

            states.firstWithin("The deleted list was not fetched again: it was not opened as new") {
                it == ListState.Showing(numberedStations(5))
            }
        }
    }

    /** docs/data.md, search: results are cached like any list, keyed by the query and filters. */
    @Test
    fun searchesWithAnotherFilterOrSortAreOtherLists() = runTest {
        val byPopularity = ListKey.Search(text = "harbour")
        val byName = byPopularity.copy(sort = SearchSort.Name)
        val inPortugal = byPopularity.copy(country = Country("PT"))
        givenList(byPopularity, ListState.Showing(listOf(SampleData.harbourJazz)))
        givenList(byName, ListState.Showing(listOf(SampleData.meadowTalk)))
        givenList(inPortugal, ListState.Empty)

        assertEquals(
            ListState.Showing(listOf(SampleData.harbourJazz)),
            repository.section(byPopularity).first { it is ListState.Showing },
        )
        assertEquals(
            ListState.Showing(listOf(SampleData.meadowTalk)),
            repository.section(byName).first { it is ListState.Showing },
        )
        repository.section(inPortugal).first { it == ListState.Empty }
    }

    /** Stations named "Station 001" and so on, with valid IDs, so their order is easy to see. */
    protected fun numberedStations(count: Int): List<Station> =
        (1..count).map { n ->
            SampleData.harbourJazz.copy(
                id = "0a1b2c3d-0000-4000-8000-1%011d".format(Locale.ROOT, n),
                name = "Station %03d".format(n),
            )
        }
}
