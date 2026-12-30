package com.celsoazevedo.radiohz.data

import androidx.paging.CombinedLoadStates
import androidx.paging.ExperimentalPagingApi
import androidx.paging.LoadState
import androidx.paging.LoadType
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.RemoteMediator
import androidx.paging.testing.asSnapshot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.api.storedKey
import com.celsoazevedo.radiohz.data.db.FavouriteEntity
import com.celsoazevedo.radiohz.data.db.IcecastEntryEntity
import com.celsoazevedo.radiohz.data.db.ListEntity
import com.celsoazevedo.radiohz.data.db.ListEntryEntity
import com.celsoazevedo.radiohz.data.db.PlayReportEntity
import com.celsoazevedo.radiohz.data.db.RecordingEntity
import com.celsoazevedo.radiohz.data.db.SessionEntity
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.db.TrackEntity
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.SearchSort
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.testing.DamagedTables
import com.celsoazevedo.radiohz.testing.PagedListReader
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/data.md: station lists are read from the database only; radio-browser only updates it, under
 * the freshness, back-off, Retry, paging and pruning rules.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class RoomStationRepositoryTest {
    private val damaged = DamagedTables()
    private val database = inMemoryDatabase(damaged = damaged)
    private val dao = database.stationDao()
    private val time = TestTime()
    private val server = ApiTestServer()
    private val online = MutableStateFlow(true)
    private var inUse: String? = null
    private val scope = backgroundWorkScope()
    private val gate = refreshGate(database, time)
    private val api = server.api(database, time, online = { online.value })
    private val lists = StationLists(database, api, gate, { time.now }) { inUse }
    private val repository =
        RoomStationRepository(
            database,
            api,
            lists,
            gate,
            playReports(database, api, gate, time),
            scope,
            online,
        )

    @After
    fun close() {
        scope.stopAndJoin()
        server.close()
        database.close()
    }

    // Sections.

    @Test
    fun aSectionFetchesAListNotSavedAndShowsItsFirstEightInOrder() = runTest {
        server.enqueueSaved("stations-country-gb-popular-p1.json")

        val shown = showing(GB)

        assertEquals(
            "/json/stations/search?countrycode=GB&hidebroken=true&order=clickcount&reverse=true" +
                "&offset=0&limit=50",
            server.takeRequest().target,
        )
        assertEquals(SECTION_LENGTH, shown.size)
        assertEquals(firstIds("stations-country-gb-popular-p1.json", 8), shown.map { it.id })
    }

    /**
     * docs/data.md, damage to each store: a section the database cannot read, as with damage found
     * (here its tables are damaged), is the Error state, and the flow ends there rather than fail.
     */
    @Test
    fun aSectionTheDatabaseCannotReadIsAnError() = runTest {
        damaged.damage("list_entries", "lists")

        assertEquals(ListState.Error, repository.section(GB).last())
    }

    /**
     * docs/data.md, damage to each store: a full list whose own row the database cannot read or
     * mark opened, as with damage found (here its tables are damaged), is the paged list's error,
     * as the screen shows it, rather than a failure of the flow, which would end the app.
     */
    @Test
    fun aFullListWhoseRowCannotBeReadIsAnError() = runTest {
        damaged.damage("list_entries", "lists")

        PagedListReader.read(repository.stations(GB)) { awaitState(ListState.Error) }
        assertEquals(0, server.server.requestCount)
    }

    /**
     * docs/data.md, damage to each store: Retry on a full list whose own row could not be read
     * reads the list again at once, and shows it once it can be read.
     */
    @Test
    fun retryOnAFullListWhoseRowCouldNotBeReadReadsItAgainAtOnce() = runTest {
        damaged.damage("list_entries", "lists")
        server.enqueueSaved("stations-country-gb-popular-p1.json")

        PagedListReader.read(repository.stations(GB)) {
            awaitState(ListState.Error)
            damaged.repair()

            retry()

            states.first { it is ListState.Showing }
        }
    }

    /** A mistake in the code, as a table missing, is not damage: it is not the list's error. */
    @Test
    fun aFullListFailedByAMistakeIsNotTakenForDamage() = runTest {
        database.openHelper.writableDatabase.execSQL("DROP TABLE list_entries")
        database.openHelper.writableDatabase.execSQL("DROP TABLE lists")

        val failure = runCatching {
            PagedListReader.read(repository.stations(GB)) { awaitState(ListState.Error) }
        }
            .exceptionOrNull()

        assertTrue("$failure", failure is android.database.sqlite.SQLiteException)
    }

    /**
     * docs/data.md, damage to each store: a full list the database cannot read or store is the
     * paged list's error, with Retry. Paging passes on a failure its remote mediator throws
     * (`RemoteMediatorAccessor`, Paging 3.5.3), which would end the app.
     */
    @OptIn(ExperimentalPagingApi::class)
    @Test
    fun aFullListTheDatabaseCannotReadIsAnError() = runTest {
        damaged.damage("list_entries", "lists")
        val mediator = StationListMediator(GB, lists)

        assertEquals(RemoteMediator.InitializeAction.LAUNCH_INITIAL_REFRESH, mediator.initialize())
        val refreshed = mediator.load(LoadType.REFRESH, EMPTY)
        assertTrue("$refreshed", refreshed is RemoteMediator.MediatorResult.Error)
        val appended = mediator.load(LoadType.APPEND, readRows(stations(1..50)))
        assertTrue("$appended", appended is RemoteMediator.MediatorResult.Error)
        assertEquals(0, server.server.requestCount)
    }

    @Test
    fun aSearchIsFetchedWithItsFiltersAndCachedUnderItsKey() = runTest {
        val search =
            ListKey.Search(
                text = "radio",
                country = Country("DE"),
                language = Language("de", "german"),
                tag = "rock",
            )
        server.enqueueSaved("stations-search-name-with-filters.json")

        showing(search)

        assertEquals(
            "/json/stations/search?name=radio&countrycode=DE&language=german&languageExact=true" +
                "&tag=rock&tagExact=true&hidebroken=true&order=clickcount&reverse=true" +
                "&offset=0&limit=50",
            server.takeRequest().target,
        )
        assertNotNull(dao.list(storedKey(search)))
    }

    @Test
    fun aListFetchedWithinTwentyFourHoursIsShownWithoutARequest() = runTest {
        saveList(GB, stations(1..10), fetchedAt = time.now - Duration.ofHours(23))

        assertEquals(stations(1..8).map { it.id }, showing(GB).map { it.id })
        server.assertNoMoreRequests()
    }

    @Test
    fun anOlderListIsShownAtOnceAndRefreshedInTheBackground() = runTest {
        saveList(GB, stations(1..10), fetchedAt = time.now - LIST_FRESHNESS)
        server.enqueue(stationsJson(21..30))

        val states = mutableListOf<ListState<List<Station>>>()
        repository.section(GB).first {
            states += it
            it is ListState.Showing && it.items.first().id == testStationId(21)
        }

        assertEquals(
            stations(1..8).map { it.id },
            (states.first() as ListState.Showing).items.map { it.id },
        )
        assertEquals(time.now, dao.list(storedKey(GB))?.fetchedAt)
    }

    /**
     * A list fetched with a time ahead of the clock, as before the clock was set back, is not
     * fresh: it is refreshed, and a refresh that fails shows "Could not update".
     */
    @Test
    fun aListFetchedAheadOfTheClockIsNotFresh() = runTest {
        saveList(GB, stations(1..10), fetchedAt = time.now + Duration.ofDays(365))
        server.answerEvery(MockResponse.Builder().code(503).build())

        assertFalse("A list fetched ahead of the clock counts as fresh", lists.isFresh(GB))
        repository.section(GB).firstWithin("A list fetched ahead of the clock was not refreshed") {
            it is ListState.Showing && it.refreshFailed
        }

        assertEquals(2, server.server.requestCount)
    }

    @Test
    fun aFailedRefreshKeepsTheSavedListWithCouldNotUpdate() = runTest {
        saveList(GB, stations(1..10), fetchedAt = time.now - LIST_FRESHNESS)
        repeat(2) { server.enqueue("", code = 500, contentType = "text/plain") }

        val state = repository.section(GB).first { it is ListState.Showing && it.refreshFailed }

        assertEquals(stations(1..8).map { it.id }, (state as ListState.Showing).items.map { it.id })
    }

    @Test
    fun aFirstFetchThatFailsIsAnError() = runTest {
        repeat(2) { server.enqueue("", code = 503) }

        repository.section(GB).first { it == ListState.Error }
    }

    @Test
    fun aFetchThatFindsNothingIsEmpty() = runTest {
        server.enqueue("[]")

        repository.section(GB).first { it == ListState.Empty }
    }

    @Test
    fun aFetchThatHasNotFinishedIsLoading() = runTest {
        server.server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build())

        assertEquals(ListState.Loading, repository.section(GB).first())
        server.takeRequest()
        assertEquals(ListState.Loading, repository.section(GB).first())
    }

    /** docs/data.md, numbers: back-off after a failed automatic refresh, 1 minute at first. */
    @Test
    fun afterAFailedRefreshOpeningAgainWaitsForTheBackOff() = runTest {
        repeat(2) { server.enqueue("", code = 503) }
        repository.section(GB).first { it == ListState.Error }
        repeat(2) { server.takeRequest() }

        time.advance(Duration.ofSeconds(59))
        assertEquals(ListState.Error, repository.section(GB).first())
        server.assertNoMoreRequests()

        time.advance(Duration.ofSeconds(1))
        server.enqueue(stationsJson(1..3))
        showing(GB)
        server.takeRequest()
    }

    @Test
    fun offlineNothingIsRequestedAndNoBackOffStarts() = runTest {
        online.value = false
        repository.section(GB).first { it == ListState.Error }
        assertEquals(0, server.server.requestCount)

        online.value = true
        server.enqueue(stationsJson(1..3))

        assertEquals(3, showing(GB).size)
    }

    /**
     * docs/data.md, refreshing: a list kept fresh is fetched when missing or old, and only then.
     */
    @Test
    fun keepingAListFreshFetchesItOnlyWhenMissingOrNoLongerFresh() = runTest {
        server.enqueue(stationsJson(1..3))
        keepFresh(GB)
        server.takeRequest()
        awaitFetched(GB)

        keepFresh(GB)
        server.assertNoMoreRequests()

        time.advance(LIST_FRESHNESS)
        server.enqueue(stationsJson(4..6))
        keepFresh(GB)
        server.takeRequest()
    }

    /** A list whose fetch failed is not asked for again until its back-off has run. */
    @Test
    fun keepingAListFreshWaitsForTheBackOff() = runTest {
        repeat(2) { server.enqueue("", code = 503) }
        keepFresh(GB)
        repeat(2) { server.takeRequest() }
        repository.section(GB).first { it == ListState.Error }

        keepFresh(GB)
        server.assertNoMoreRequests()

        time.advance(FIRST_BACK_OFF)
        server.enqueue(stationsJson(1..3))
        keepFresh(GB)
        server.takeRequest()
    }

    /** Offline, keeping a list fresh asks for nothing. */
    @Test
    fun keepingAListFreshOfflineRequestsNothing() = runTest {
        online.value = false

        keepFresh(GB)

        server.assertNoMoreRequests()
    }

    /** A list kept fresh is checked again each time the phone comes back online, never offline. */
    @Test
    fun aListKeptFreshIsCheckedAgainWhenThePhoneComesBackOnline() = runTest {
        online.value = false
        keepFresh(GB)
        server.assertNoMoreRequests()

        server.enqueue(stationsJson(1..3))
        online.value = true
        runCurrent()
        assertNotNull(
            "Back online, the list kept fresh was not checked",
            server.server.takeRequest(10, TimeUnit.SECONDS),
        )
        awaitFetched(GB)

        online.value = false
        runCurrent()
        online.value = true
        runCurrent()
        server.assertNoMoreRequests()
    }

    /** Keeps [list] fresh until the test ends, as its page does while it is shown. */
    private fun TestScope.keepFresh(list: ListKey) {
        backgroundScope.launch { repository.keepFresh(list) }
        runCurrent()
    }

    /** Waits until [list] has been stored by a fetch. */
    private suspend fun awaitFetched(list: ListKey) =
        dao.listFlow(storedKey(list)).filterNotNull().first()

    @Test
    fun retryIsAlwaysAllowedButAtMostOnceEveryThirtySeconds() = runTest {
        repeat(2) { server.enqueue("", code = 503) }
        repository.section(GB).first { it == ListState.Error }
        repeat(2) { server.takeRequest() }

        // Backing off, yet Retry fetches.
        repeat(2) { server.enqueue("", code = 503) }
        repository.retry(GB)
        repeat(2) { server.takeRequest() }

        time.advance(Duration.ofSeconds(29))
        repository.retry(GB)
        server.assertNoMoreRequests()

        time.advance(Duration.ofSeconds(1))
        server.enqueue(stationsJson(1..3))
        repository.retry(GB)
        assertEquals(3, showing(GB).size)
    }

    @Test
    fun openingAListRecordsWhenItWasOpened() = runTest {
        saveList(GB, stations(1..3), fetchedAt = time.now, openedAt = Instant.EPOCH)

        showing(GB)

        assertEquals(time.now, dao.list(storedKey(GB))?.openedAt)
    }

    /** When a list was opened is written at most once a day, however often it is shown. */
    @Test
    fun showingAListAgainWithinADayWritesWhenItWasOpenedOnce() = runTest {
        saveList(GB, stations(1..3), fetchedAt = time.now, openedAt = time.now - Duration.ofDays(2))
        val writes = database.countWrites("lists", "opened_at")

        repeat(3) { showing(GB) }
        repository.stations(GB).asSnapshot()
        time.advance(OPENED_RESOLUTION)
        showing(GB)

        assertEquals(1, writes())
        time.advance(Duration.ofMillis(1))
        showing(GB)
        assertEquals(2, writes())
        assertEquals(time.now, dao.list(storedKey(GB))?.openedAt)
    }

    /** A time ahead of the clock, as after the clock was set back, is written again. */
    @Test
    fun aListOpenedAheadOfTheClockIsMarkedAgain() = runTest {
        saveList(GB, stations(1..3), fetchedAt = time.now, openedAt = time.now.plusSeconds(60))

        showing(GB)

        assertEquals(time.now, dao.list(storedKey(GB))?.openedAt)
    }

    /** A refresh updates each station's row in place, even one a favourite refers to. */
    @Test
    fun aRefreshUpdatesStationsInPlace() = runTest {
        dao.upsert(listOf(stationRow(1, name = "Old name")))
        database.favouriteDao().insert(FavouriteEntity(testStationId(1), 0, Instant.EPOCH, null))
        server.enqueue(stationsJson(listOf(1)).replace("Station 1", "New name"))

        showing(GB)

        assertEquals("New name", repository.station(testStationId(1)).first()?.name)
        assertEquals(1, database.favouriteDao().count())
    }

    // The full list.

    @Test
    fun theFullListFetchesTheNextPageAsTheUserScrolls() = runTest {
        server.enqueueSaved("stations-country-gb-popular-p1.json")
        server.enqueueSaved("stations-country-gb-popular-p2.json")
        // Scrolling near the end of the second page asks for the third.
        server.enqueue("[]")

        repository.stations(GB).asSnapshot { scrollTo(70) }

        assertTrue(server.takeRequest().target.contains("&offset=0&limit=50"))
        assertTrue(server.takeRequest().target.contains("&offset=50&limit=50"))
        assertEquals(
            firstIds("stations-country-gb-popular-p1.json", 50) +
                firstIds("stations-country-gb-popular-p2.json", 50),
            stored(GB),
        )
        assertTrue(server.takeRequest().target.contains("&offset=100&limit=50"))
        // The empty third page ends the list.
        assertNull(dao.list(storedKey(GB))?.nextOffset)
    }

    /**
     * docs/data.md, rows read from the database: a fresh list of one page opened on a phone, which
     * shows about ten rows and prepares one ahead, asks radio-browser for nothing. Scrolling near
     * the end of the stored rows asks for the next page, once.
     */
    @Test
    fun aFullListAsksForTheNextPageOnlyAsTheUserNearsTheEnd() = runTest {
        saveList(GB, stations(1..50), fetchedAt = time.now, nextOffset = 50)
        server.enqueue(stationsJson(51..100))

        PagedListReader.read(repository.stations(GB)) {
            open()
            showRows(0..PHONE_ROWS)
            settle()
            assertEquals("Nothing asked for on opening", 0, server.server.requestCount)

            showRows(PHONE_ROWS..NEAR_THE_END)
            settle()

            assertEquals(1, server.server.requestCount)
            assertTrue(server.takeRequest().target.contains("&offset=50&limit=50"))
            assertEquals(100, dao.list(storedKey(GB))?.let { dao.lastPosition(it.id) }?.plus(1))
        }
    }

    /** Opening a list that is not stored asks for its first page and no more. */
    @Test fun openingAListNotStoredAsksForTheFirstPageOnly() = runTest { opensWithOneRequest(GB) }

    /** Opening a list that is not fresh asks for its first page again and no more. */
    @Test
    fun openingAListNotFreshAsksForTheFirstPageOnly() = runTest {
        saveList(GB, stations(1..50), fetchedAt = time.now - LIST_FRESHNESS, nextOffset = 50)
        opensWithOneRequest(GB)
    }

    /** Opens [list] on a phone, whose first page radio-browser has, and checks one request. */
    private suspend fun opensWithOneRequest(list: ListKey) {
        server.enqueue(stationsJson(1..50))
        // The next page, should it be asked for.
        server.enqueue(stationsJson(51..100))

        PagedListReader.read(repository.stations(list)) {
            open()
            showRows(0..PHONE_ROWS)
            settle()
        }

        assertEquals(1, server.server.requestCount)
        assertTrue(server.takeRequest().target.contains("&offset=0&limit=50"))
    }

    /** Waits until the list shows its rows and has finished loading, as on opening it. */
    private suspend fun PagedListReader<Station>.open() {
        states.first { it is ListState.Showing }
        settle()
    }

    /**
     * Shows the rows in [rows] one after another, as a screen scrolled over them asks for each, and
     * lets Paging act on each.
     */
    private suspend fun PagedListReader<Station>.showRows(rows: IntRange) {
        for (row in rows) {
            get(row)
            settle()
        }
    }

    /**
     * Waits until the list, its pages from the database and its requests to radio-browser have all
     * finished. Paging, its remote mediator and this reader run on the test's dispatcher, so once
     * that is idle and nothing is loading, nothing else is on its way.
     */
    private suspend fun PagedListReader<Station>.settle() {
        val scheduler = checkNotNull(currentCoroutineContext()[TestCoroutineScheduler])
        do {
            loadStateFlow.filterNotNull().first { !it.isLoading() }
            scheduler.advanceUntilIdle()
        } while (loadStateFlow.value?.isLoading() != false)
    }

    private fun CombinedLoadStates.isLoading() =
        listOfNotNull(source, mediator).any { states ->
            listOf(states.refresh, states.prepend, states.append).any { it is LoadState.Loading }
        }

    /**
     * docs/data.md, clear cache: a full list or search still shown when the cache is cleared, as
     * one left open behind Settings, is fetched again rather than settling with no stations.
     */
    @Test
    fun aFullListShownWhileTheCacheIsClearedIsFetchedAgain() = runTest {
        server.enqueue(stationsJson(1..3))

        PagedListReader.read(repository.stations(GB)) {
            open()
            server.enqueue(stationsJson(4..6))

            lists.deleteAll()

            states.firstWithin("The list deleted while shown was not fetched again") {
                it is ListState.Showing && it.items.map { s -> s.id } == ids(4..6)
            }
            settle()
        }
        assertEquals(2, server.server.requestCount)
    }

    /**
     * After the cache is cleared, a full list whose fetch fails shows the error with Retry, and
     * Retry fetches it.
     */
    @Test
    fun aFullListClearedFromTheCacheThatFailsToComeBackCanBeRetried() = runTest {
        server.enqueue(stationsJson(1..3))

        PagedListReader.read(repository.stations(GB)) {
            open()
            repeat(2) { server.enqueue("", code = 503) }

            lists.deleteAll()

            states.firstWithin("The list deleted while shown was not fetched again") {
                it == ListState.Error
            }
            server.enqueue(stationsJson(4..6))
            retry()
            states.firstWithin("The Retry did not fetch the list") {
                it is ListState.Showing && it.items.map { s -> s.id } == ids(4..6)
            }
        }
        assertEquals(4, server.server.requestCount)
    }

    /**
     * A new pager starts only when a list that was stored goes missing. A list not yet stored when
     * it is opened is no deletion: a second pager there would race the first's refresh, and could
     * send a second request on opening (docs/data.md, paging).
     */
    @Test
    fun aPagerStartsAgainOnlyWhenAStoredListIsDeleted() = runTest {
        val row = ListEntity(1, storedKey(GB), time.now, time.now, null)

        assertEquals(
            "Pagers for a list opened before it was stored, then deleted",
            listOf(0, 1),
            deletions(flowOf(null, row, row, null, null)).toList(),
        )
        assertEquals(
            "Pagers for a stored list deleted, stored again and deleted again",
            listOf(0, 1, 2),
            deletions(flowOf(row, null, row, null)).toList(),
        )
    }

    /** docs/data.md, paging: a station already in the list is skipped when a page is added. */
    @Test
    fun aStationAlreadyInTheListIsSkipped() = runTest {
        server.enqueue(stationsJson(1..50))
        server.enqueue(stationsJson(listOf(3) + (51..99)))
        server.enqueue("[]")

        repository.stations(GB).asSnapshot { scrollTo(120) }

        assertEquals(((1..50) + (51..99)).map(::testStationId), stored(GB))
        // The server's offset counts its rows, including the one skipped.
        assertTrue(server.takeRequest().target.contains("&offset=0&"))
        assertTrue(server.takeRequest().target.contains("&offset=50&"))
        assertTrue(server.takeRequest().target.contains("&offset=100&"))
    }

    @Test
    fun aShortPageEndsTheList() = runTest {
        server.enqueue(stationsJson(1..20))

        val loaded = repository.stations(GB).asSnapshot { scrollTo(40) }

        assertEquals(20, loaded.size)
        server.takeRequest()
        server.assertNoMoreRequests()
        assertNull(dao.list(storedKey(GB))?.nextOffset)
    }

    @Test
    fun aFreshFullListIsReadFromTheDatabaseOnly() = runTest {
        saveList(GB, stations(1..120), fetchedAt = time.now, nextOffset = null)

        val loaded = repository.stations(GB).asSnapshot { scrollTo(119) }

        assertEquals(stations(1..120).map { it.id }, loaded.map { it.id })
        assertEquals(0, server.server.requestCount)
    }

    /** The paged items' retry: always allowed, at most once every 30 seconds per list. */
    @OptIn(ExperimentalPagingApi::class)
    @Test
    fun theFullListsRetryIsLimitedToOnceEveryThirtySeconds() = runTest {
        val mediator = StationListMediator(GB, lists)
        repeat(2) { server.enqueue("", code = 503) }
        assertTrue(mediator.load(LoadType.REFRESH, EMPTY) is RemoteMediator.MediatorResult.Error)

        server.enqueue(stationsJson(1..3))
        assertTrue(mediator.load(LoadType.REFRESH, EMPTY) is RemoteMediator.MediatorResult.Success)
        server.enqueue(stationsJson(1..3))
        assertTrue(mediator.load(LoadType.REFRESH, EMPTY) is RemoteMediator.MediatorResult.Error)

        // The failure on both server names, and the retry that ran.
        assertEquals(3, server.server.requestCount)
    }

    /**
     * docs/data.md, paging: a page fetched again after one failed is the user's Retry, under its
     * 30-second limit. The first fetch after the failure runs; another within 30 seconds does not.
     */
    @OptIn(ExperimentalPagingApi::class)
    @Test
    fun aPageFetchedAgainAfterAFailureIsARetryUnderTheLimit() = runTest {
        saveList(GB, stations(1..50), fetchedAt = time.now, nextOffset = 50)
        val mediator = StationListMediator(GB, lists)
        val read = readRows(stations(1..50))
        repeat(2) { server.enqueue("", code = 503) }
        assertTrue(mediator.load(LoadType.APPEND, read) is RemoteMediator.MediatorResult.Error)

        repeat(2) { server.enqueue("", code = 503) }
        assertTrue(mediator.load(LoadType.APPEND, read) is RemoteMediator.MediatorResult.Error)
        assertTrue(mediator.load(LoadType.APPEND, read) is RemoteMediator.MediatorResult.Error)
        assertEquals(
            "The second Retry within 30 seconds sends nothing",
            4,
            server.server.requestCount,
        )

        time.advance(RETRY_INTERVAL)
        server.enqueue(stationsJson(51..60))
        assertTrue(mediator.load(LoadType.APPEND, read) is RemoteMediator.MediatorResult.Success)
        assertEquals(5, server.server.requestCount)
    }

    /**
     * The next page asked for by a first read that found no rows, as before a refresh stores the
     * first page, is not fetched: the rows the refresh stores ask for it when the user nears their
     * end.
     */
    @OptIn(ExperimentalPagingApi::class)
    @Test
    fun theNextPageIsNotFetchedForAReadThatFoundNoRows() = runTest {
        saveList(GB, stations(1..50), fetchedAt = time.now, nextOffset = 50)

        val result = StationListMediator(GB, lists).load(LoadType.APPEND, EMPTY)

        assertTrue(result is RemoteMediator.MediatorResult.Success)
        assertEquals(
            false,
            (result as RemoteMediator.MediatorResult.Success).endOfPaginationReached,
        )
        assertEquals(0, server.server.requestCount)
    }

    /**
     * The next page is fetched for a read that ends with the list's rows, even short of its last
     * stored row, which a search leaves out when it repeats a saved station. A read that ends with
     * rows from elsewhere, a search's saved stations and Icecast entries read while its first page
     * could not be fetched, fetches nothing: the user has not neared the end of radio-browser's.
     */
    @OptIn(ExperimentalPagingApi::class)
    @Test
    fun theNextPageIsFetchedOnlyForAReadThatEndsWithTheListsRows() = runTest {
        saveList(JAZZ, stations(1..50), fetchedAt = time.now, nextOffset = 50)
        val mediator = StationListMediator(JAZZ, lists)
        val elsewhere = readRows(listOf(stationRow(11).copy(source = OWN), stationRow(100)))

        val result = mediator.load(LoadType.APPEND, elsewhere)

        assertEquals(
            false,
            (result as RemoteMediator.MediatorResult.Success).endOfPaginationReached,
        )
        assertEquals(0, server.server.requestCount)
        server.enqueue(stationsJson(51..60))
        val shortOfTheEnd = mediator.load(LoadType.APPEND, readRows(stations(1..49)))
        assertTrue(shortOfTheEnd is RemoteMediator.MediatorResult.Success)
        assertTrue(server.takeRequest().target.contains("&offset=50&limit=50"))
    }

    @OptIn(ExperimentalPagingApi::class)
    @Test
    fun aStaleFullListBackingOffIsAnErrorWithoutARequest() = runTest {
        saveList(GB, stations(1..3), fetchedAt = time.now - LIST_FRESHNESS)
        repeat(2) { server.enqueue("", code = 503) }
        StationListMediator(GB, lists).load(LoadType.REFRESH, EMPTY)
        repeat(2) { server.takeRequest() }

        val mediator = StationListMediator(GB, lists)
        assertEquals(RemoteMediator.InitializeAction.LAUNCH_INITIAL_REFRESH, mediator.initialize())
        assertTrue(mediator.load(LoadType.REFRESH, EMPTY) is RemoteMediator.MediatorResult.Error)
        server.assertNoMoreRequests()
    }

    // Pruning and the station copy.

    @Test
    fun listsNotOpenedForThirtyDaysAreDeletedWithTheStationsNothingNeeds() = runTest {
        val old = ListKey.Genre("old")
        saveList(
            old,
            stations(1..7),
            fetchedAt = Instant.EPOCH,
            openedAt = time.now - THIRTY_DAYS - Duration.ofMillis(1),
        )
        saveList(
            GB,
            stations(8..9),
            fetchedAt = Instant.EPOCH,
            openedAt = time.now - THIRTY_DAYS + Duration.ofMinutes(1),
        )
        val history = database.historyDao()
        database.favouriteDao().insert(FavouriteEntity(testStationId(1), 0, Instant.EPOCH, null))
        val session =
            history.insertSession(
                SessionEntity(
                    0,
                    testStationId(2),
                    Instant.EPOCH,
                    Instant.EPOCH,
                    Instant.EPOCH,
                    false,
                ),
            )
        history.insertTrack(
            TrackEntity(0, testStationId(3), null, Instant.EPOCH, "Song", null, null),
        )
        database
            .recordingDao()
            .insert(
                RecordingEntity(
                    0,
                    testStationId(4),
                    Instant.EPOCH,
                    0,
                    0,
                    "mp3",
                    "content://media/1",
                    "a.mp3",
                    false,
                    "phone",
                    "external_primary",
                ),
            )
        inUse = testStationId(5)

        lists.pruneOldLists()

        assertNull(dao.list(storedKey(old)))
        assertNotNull(dao.list(storedKey(GB)))
        val kept = (1..9).filter { repository.station(testStationId(it)).first() != null }
        assertEquals(listOf(1, 2, 3, 4, 5, 8, 9), kept)
        assertNotNull(history.sessionEntity(session))
    }

    /**
     * A list opened at a time ahead of the clock, as before the clock was set back, is outside the
     * 30 days it is kept unopened, as every window is (docs/data.md, times): it is deleted.
     */
    @Test
    fun aListOpenedAheadOfTheClockIsDeleted() = runTest {
        saveList(
            GB,
            stations(1..2),
            fetchedAt = Instant.EPOCH,
            openedAt = time.now + Duration.ofDays(365),
        )
        saveList(
            ListKey.PopularWorldwide,
            stations(3..4),
            fetchedAt = Instant.EPOCH,
            openedAt = time.now,
        )

        lists.pruneOldLists()

        assertNull("A list opened ahead of the clock was kept", dao.list(storedKey(GB)))
        assertNotNull(dao.list(storedKey(ListKey.PopularWorldwide)))
    }

    /** docs/data.md, clear cache: lists and their rows go, then the stations nothing needs. */
    @Test
    fun clearingTheCacheDeletesEveryListAndSparesWhatIsStillNeeded() = runTest {
        saveList(GB, stations(1..3), fetchedAt = time.now)
        saveList(ListKey.PopularWorldwide, stations(3..4), fetchedAt = time.now)
        database.favouriteDao().insert(FavouriteEntity(testStationId(1), 0, Instant.EPOCH, null))
        dao.upsert(listOf(stationRow(5)))
        inUse = testStationId(5)

        lists.deleteAll()

        assertNull(dao.list(storedKey(GB)))
        assertNull(dao.list(storedKey(ListKey.PopularWorldwide)))
        val kept = (1..5).filter { repository.station(testStationId(it)).first() != null }
        assertEquals(listOf(1, 5), kept)
    }

    /**
     * docs/data.md, numbers: each search the user makes is a list of its own, its text in its key.
     * One not opened for a day is deleted at start-up with the stations nothing needs; the other
     * lists stay for 30 days.
     */
    @Test
    fun aSearchNotOpenedForADayIsDeletedAndOtherListsStay() = runTest {
        server.enqueue(stationsJson(1..50))
        server.enqueue(stationsJson(51..100))
        server.enqueue(stationsJson(101..150))
        server.enqueue(stationsJson(151..200))
        lists.refresh(GB, Trigger.Automatic)
        for (text in listOf("jaz", "jazz", "jazz fm")) {
            lists.refresh(ListKey.Search(text = text), Trigger.Automatic)
        }
        assertEquals(4, count("lists"))

        time.advance(Duration.ofDays(1))
        lists.pruneOldLists()
        assertEquals(4, count("lists"))

        time.advance(Duration.ofMillis(1))
        lists.pruneOldLists()
        assertEquals(listOf(storedKey(GB)), keys())
        assertEquals(50, count("stations"))
    }

    /**
     * Delete history deletes every list only a search asks for, with the stations nothing needs. A
     * search with one filter, sorted by popularity, asks what that filter's own list asks, and
     * shares that list, which stays.
     */
    @Test
    fun deletingTheSearchesDeletesTheListsOnlyASearchAsksFor() = runTest {
        val portuguese = Language("pt", "portuguese")
        val pt = Country("PT")
        val others =
            listOf(
                GB,
                ListKey.PopularWorldwide,
                ListKey.PopularInLanguage(portuguese),
                ListKey.MostVoted,
                ListKey.NewStations,
                ListKey.Genre("jazz"),
                ListKey.Search(country = Country("FR")),
                ListKey.Search(language = Language("de", "german")),
                ListKey.Search(tag = "rock"),
            )
        val searches =
            listOf(
                JAZZ,
                BBC_SCOTLAND,
                ListKey.Search(text = "fado", country = pt, sort = SearchSort.Name),
                ListKey.Search(country = pt, sort = SearchSort.Name),
                ListKey.Search(country = pt, language = portuguese),
                ListKey.Search(country = pt, tag = "fado"),
                ListKey.Search(language = portuguese, tag = "fado"),
            )
        others.forEachIndexed { n, list -> saveList(list, stations(n..n), fetchedAt = time.now) }
        searches.forEachIndexed { n, list ->
            saveList(list, stations(20 + n..20 + n), fetchedAt = time.now)
        }

        lists.deleteSearches()

        assertEquals(others.map(::storedKey).sorted(), keys().sorted())
        val kept = (0..30).filter { dao.stationEntity(testStationId(it)) != null }
        assertEquals(others.indices.toList(), kept)
    }

    // One station and play reports.

    @Test
    fun aStoredStationIsReadAndAnUnknownOneIsNull() = runTest {
        dao.upsert(listOf(stationRow(1)))

        assertEquals(stationRow(1).toModel(), repository.station(testStationId(1)).first())
        assertNull(repository.station(testStationId(2)).first())
    }

    @Test
    fun refreshingAStationUpdatesItsStoredCopy() = runTest {
        dao.upsert(listOf(stationRow(1, name = "Old")))
        server.enqueue(stationsJson(listOf(1)).replace("Station 1", "New"))

        repository.refreshStation(testStationId(1))

        assertEquals("/json/stations/byuuid?uuids=${testStationId(1)}", server.takeRequest().target)
        assertEquals("New", repository.station(testStationId(1)).first()?.name)
    }

    /** A station that has left the directory keeps its copy, which still plays. */
    @Test
    fun aStationTheDirectoryNoLongerHasKeepsItsCopy() = runTest {
        dao.upsert(listOf(stationRow(1)))
        server.enqueueSaved("stations-byuuid-unknown.json")

        repository.refreshStation(testStationId(1))

        assertEquals(stationRow(1).toModel(), repository.station(testStationId(1)).first())
    }

    @Test
    fun refreshingAStationNeverFailsAndNeverSendsABadId() = runTest {
        dao.upsert(listOf(stationRow(1)))
        repeat(2) { server.enqueue("", code = 500) }
        repository.refreshStation(testStationId(1))
        repeat(2) { server.takeRequest() }

        repository.refreshStation("../vote/1")
        server.assertNoMoreRequests()
    }

    /**
     * A station's details page (docs/data.md, requests): one GET of the station's record, whose
     * fields the app does not store are given, and nothing of it is stored.
     */
    @Test
    fun aStationsDetailsAreFetchedAndNothingIsStored() = runTest {
        val id = "4ad5bdc7-01e5-47c9-a1f9-751671b4707e"
        val stored = stationRow(1).copy(id = id)
        dao.upsert(listOf(stored))
        server.enqueueSaved("stations-byuuid-batch.json")

        val details = repository.radioBrowserDetails(id)

        assertEquals("/json/stations/byuuid?uuids=$id", server.takeRequest().target)
        assertEquals("english", details?.languages)
        assertEquals(512, details?.votes)
        assertEquals(stored, dao.stationEntity(id))
    }

    /** A request for details that fails, or finds the phone offline, gives none and never fails. */
    @Test
    fun detailsThatCannotBeFetchedAreNull() = runTest {
        dao.upsert(listOf(stationRow(1)))
        repeat(2) { server.enqueue("", code = 500) }

        assertNull(repository.radioBrowserDetails(testStationId(1)))
        repeat(2) { server.takeRequest() }

        online.value = false
        assertNull(repository.radioBrowserDetails(testStationId(1)))
        repository.radioBrowserDetails("../vote/1")
        server.assertNoMoreRequests()
    }

    /** Play reports: a play puts its station on the list, once, and sends nothing itself. */
    @Test
    fun aPlayPutsItsStationOnTheListAndSendsNothing() = runTest {
        dao.upsert(listOf(stationRow(1), stationRow(2)))

        for (n in listOf(2, 1, 2)) repository.reportPlay(testStationId(n))
        repository.reportPlay("../vote/960e57c5")
        scope.coroutineContext.job.children.toList().joinAll()

        assertEquals(ids(1..2), database.playReportDao().reports().map { it.stationId })
        server.assertNoMoreRequests()
    }

    // Saved stations (docs/data.md, sources).

    /**
     * Nothing about a saved station is sent to radio-browser: no play report, no refresh, no
     * request for its details page. Nor is anything about a station the phone does not have.
     */
    @Test
    fun noPlayReportRefreshOrDetailsAreSentForASavedStation() = runTest {
        dao.upsert(listOf(stationRow(1).copy(source = OWN), stationRow(2).copy(source = ICECAST)))

        for (id in ids(1..3)) {
            repository.reportPlay(id)
            repository.refreshStation(id)
            assertNull(repository.radioBrowserDetails(id))
        }
        scope.coroutineContext.job.children.toList().joinAll()

        server.assertNoMoreRequests()
        assertEquals(emptyList<PlayReportEntity>(), database.playReportDao().reports())
        assertEquals(OWN, dao.stationEntity(testStationId(1))?.source)
    }

    /** A list from radio-browser never overwrites a saved station that has the same ID. */
    @Test
    fun aListNeverOverwritesASavedStation() = runTest {
        dao.upsert(listOf(stationRow(1, name = "Mine").copy(source = OWN)))
        server.enqueue(stationsJson(1..2))

        showing(GB)

        val mine = checkNotNull(dao.stationEntity(testStationId(1)))
        assertEquals("Mine", mine.name)
        assertEquals(OWN, mine.source)
        assertEquals(RADIO_BROWSER, dao.stationEntity(testStationId(2))?.source)
    }

    /**
     * Pruning and Clear cache delete the Icecast copies nothing refers to, as they delete
     * radio-browser's stations, and never a station the user added.
     */
    @Test
    fun theUnusedStationSweepNeverDeletesAStationTheUserAdded() = runTest {
        dao.upsert(
            listOf(
                stationRow(1),
                stationRow(2).copy(source = OWN),
                stationRow(3).copy(source = ICECAST),
            ),
        )

        lists.deleteAll()

        assertEquals(listOf(testStationId(2)), ids(1..3).filter { dao.stationEntity(it) != null })
        dao.deleteIfUnused(testStationId(2), spare = null)
        assertNotNull(dao.stationEntity(testStationId(2)))
    }

    /**
     * docs/data.md, search: a search by name shows first the saved stations whose names hold the
     * text, ignoring case and accents, sorted by name, then radio-browser's results in order, a
     * station shown once whether it is the same station or plays from the same stream address.
     */
    @Test
    fun aSearchShowsMatchingSavedStationsFirstThenRadioBrowsersWithoutDuplicates() = runTest {
        dao.upsert(
            listOf(
                stationRow(11, "Zebra Jazz").copy(source = OWN),
                stationRow(12, "Ánchor JAZZ").copy(source = ICECAST),
                stationRow(13, "Rock Only").copy(source = OWN),
                // Plays from radio-browser's station 3's stream address.
                stationRow(14, "Jazz Copy")
                    .copy(url = "", urlResolved = "https://stream.example/3")
                    .copy(source = OWN),
            ),
        )
        server.enqueue(stationsJson(1..5))

        val shown = repository.stations(JAZZ).asSnapshot { scrollTo(8) }.map { it.id }

        assertEquals(
            ids(12..12) + ids(14..14) + ids(11..11) + listOf(1, 2, 4, 5).map(::testStationId),
            shown,
        )
        assertEquals(StationSource.Icecast, repository.stations(JAZZ).asSnapshot().first().source)
    }

    /** A saved station with the ID of one of radio-browser's results shows once, first. */
    @Test
    fun aSavedStationInRadioBrowsersResultsShowsOnce() = runTest {
        dao.upsert(listOf(stationRow(2, "My jazz").copy(source = OWN)))
        server.enqueue(stationsJson(1..3))

        val shown = repository.stations(JAZZ).asSnapshot().map { it.id }

        assertEquals(ids(2..2) + ids(1..1) + ids(3..3), shown)
    }

    /**
     * Saved stations are found on the phone: they show when radio-browser cannot be reached, with
     * the list's "Could not update".
     */
    @Test
    fun savedStationsShowWhenRadioBrowserCannotBeReached() = runTest {
        dao.upsert(listOf(stationRow(1, "Jazz at home").copy(source = OWN)))
        online.value = false

        PagedListReader.read(repository.stations(JAZZ)) {
            awaitState(
                ListState.Showing(
                    listOf(stationRow(1, "Jazz at home").copy(source = OWN).toModel()),
                    refreshFailed = true,
                ),
            )
        }
    }

    /**
     * A saved station has no country, language or genre, so a search with a filter shows
     * radio-browser's results alone; and a station added while a search shows joins it.
     */
    @Test
    fun aSearchWithAFilterShowsNoSavedStationAndOneAddedJoinsASearchShown() = runTest {
        dao.upsert(listOf(stationRow(11, "Jazz at home").copy(source = OWN)))
        server.enqueue(stationsJson(1..2))
        server.enqueue(stationsJson(1..2))
        val filtered = ListKey.Search(text = "jazz", country = Country("PT"))

        assertEquals(ids(1..2), repository.stations(filtered).asSnapshot().map { it.id })

        PagedListReader.read(repository.stations(JAZZ)) {
            states.firstWithin("The saved station did not show first") {
                it.shownIds() == ids(11..11) + ids(1..2)
            }
            dao.upsert(listOf(stationRow(12, "Another jazz").copy(source = OWN)))
            states.firstWithin("The station saved while the search showed did not join it") {
                it.shownIds() == ids(12..12) + ids(11..11) + ids(1..2)
            }
        }
    }

    /**
     * docs/data.md, search: a search of two or more words whose first page is empty is asked once
     * more with its text as typed, and shows that answer; its next page is asked the same way.
     */
    @Test
    fun anEmptyFirstPageOfSeveralWordsIsAskedOnceMoreAsTyped() = runTest {
        server.enqueue("[]")
        server.enqueue(stationsJson(1..50))
        server.enqueue(stationsJson(51..52))

        lists.refresh(BBC_SCOTLAND, Trigger.Automatic)
        lists.append(BBC_SCOTLAND)

        assertEquals(
            "/json/stations/search?name=BBC%25Scotland&hidebroken=true&order=clickcount" +
                "&reverse=true&offset=0&limit=50",
            server.takeRequest().target,
        )
        assertEquals(
            "/json/stations/search?name=BBC%20Scotland&hidebroken=true&order=clickcount" +
                "&reverse=true&offset=0&limit=50",
            server.takeRequest().target,
        )
        assertEquals(
            "/json/stations/search?name=BBC%20Scotland&hidebroken=true&order=clickcount" +
                "&reverse=true&offset=50&limit=50",
            server.takeRequest().target,
        )
        assertEquals(ids(1..52), stored(BBC_SCOTLAND))
    }

    /** A first page with rows, or a one-word search, is not asked again; nor are its next pages. */
    @Test
    fun aFirstPageWithRowsOrOfOneWordIsNotAskedAgain() = runTest {
        server.enqueue(stationsJson(1..50))
        server.enqueue("[]")
        server.enqueue("[]")

        lists.refresh(BBC_SCOTLAND, Trigger.Automatic)
        lists.append(BBC_SCOTLAND)
        lists.refresh(JAZZ, Trigger.Automatic)

        assertTrue(server.takeRequest().target.contains("name=BBC%25Scotland&"))
        assertTrue(server.takeRequest().target.contains("name=BBC%25Scotland&"))
        assertTrue(server.takeRequest().target.contains("name=jazz&"))
        server.assertNoMoreRequests()
        assertEquals(ids(1..50), stored(BBC_SCOTLAND))
        assertNotNull(dao.list(storedKey(JAZZ)))
    }

    /**
     * A search found as typed that is refreshed and finds rows with its words joined asks its next
     * page with them joined again.
     */
    @Test
    fun aRefreshThatFindsRowsAsksTheNextPageWithTheWordsJoined() = runTest {
        server.enqueue("[]")
        server.enqueue(stationsJson(1..50))
        server.enqueue(stationsJson(1..50))
        server.enqueue("[]")

        lists.refresh(BBC_SCOTLAND, Trigger.Automatic)
        time.advance(LIST_FRESHNESS)
        lists.refresh(BBC_SCOTLAND, Trigger.Automatic)
        lists.append(BBC_SCOTLAND)

        repeat(3) { server.takeRequest() }
        assertTrue(server.takeRequest().target.contains("name=BBC%25Scotland&"))
    }

    /**
     * Deleting the searches forgets which were found as typed, the keys of searches held in memory:
     * a page stored for the same search afterwards is asked with the words joined.
     */
    @Test
    fun deletingTheSearchesForgetsThoseFoundAsTyped() = runTest {
        server.enqueue("[]")
        server.enqueue(stationsJson(1..50))
        server.enqueue("[]")
        lists.refresh(BBC_SCOTLAND, Trigger.Automatic)

        lists.deleteSearches()
        saveList(BBC_SCOTLAND, stations(1..50), fetchedAt = time.now, nextOffset = 50)
        lists.append(BBC_SCOTLAND)

        repeat(2) { server.takeRequest() }
        assertTrue(server.takeRequest().target.contains("name=BBC%25Scotland&"))
    }

    /**
     * docs/data.md, search: a saved station matches when its name holds every word of the text, in
     * the order typed, anything between, ignoring case and accents; a `%` or `_` typed is not a
     * wildcard.
     */
    @Test
    fun aSavedStationMatchesWhenItsNameHoldsEveryWordInOrder() = runTest {
        dao.upsert(
            listOf(
                stationRow(11, "Bbc Rádio Scotland").copy(source = OWN),
                stationRow(12, "BBCScotland").copy(source = ICECAST),
                stationRow(13, "Scotland BBC").copy(source = OWN),
                stationRow(14, "BBC Radio 1").copy(source = OWN),
                stationRow(15, "BBC Scotland").copy(source = OWN),
            ),
        )
        server.answerEvery("[]")

        val shown = repository.stations(BBC_SCOTLAND).asSnapshot().map { it.id }
        val typed =
            repository.stations(ListKey.Search(text = "bbc%land")).asSnapshot().map { it.id }

        assertEquals((ids(11..12) + ids(15..15)).toSet(), shown.toSet())
        assertEquals(3, shown.size)
        assertEquals(emptyList<String>(), typed)
    }

    // The Icecast directory (docs/data.md, the Icecast directory).

    /**
     * docs/data.md, search: once radio-browser's results are all on the phone, the Icecast entries
     * with a word that starts with each word of the text, ignoring case and accents, follow them in
     * the order of their positions, each as an Icecast station; one that plays from the address of
     * a station shown, saved or radio-browser's, is left out.
     */
    @Test
    fun icecastEntriesFollowRadioBrowsersResultsOnceTheyAreAllStored() = runTest {
        dao.upsert(
            listOf(
                stationRow(11, "Jazz at home")
                    .copy(url = "https://icecast.example/home", source = OWN),
            ),
        )
        database.icecastDao().insertEntries(JAZZ_ENTRIES)
        server.enqueue(stationsJson(1..3))

        val shown = repository.stations(JAZZ).asSnapshot { scrollTo(10) }

        assertEquals(
            ids(11..11) + ids(1..3) + listOf(icecastId(0), icecastId(1)),
            shown.map { it.id },
        )
        assertEquals(
            Station(
                id = icecastId(0),
                name = "Ácid Jazz Lounge",
                url = "https://icecast.example/acid",
                urlResolved = "",
                homepage = "",
                favicon = "",
                tags = "acid jazz",
                countryCode = "",
                state = "",
                codec = "MP3",
                bitrate = 128,
                hls = false,
                source = StationSource.Icecast,
            ),
            shown[4],
        )
    }

    /**
     * While radio-browser may have more results, the Icecast entries wait after them, so that the
     * rows shown never move as its pages are added; with no list stored they wait for its first
     * page, unless that could not be fetched; a search with a filter never shows them.
     */
    @Test
    fun icecastEntriesWaitForRadioBrowsersLastPageAndNeverShowWithAFilter() = runTest {
        database.icecastDao().insertEntries(JAZZ_ENTRIES)
        val key = storedKey(JAZZ)
        val search = { failed: Boolean ->
            dao.searchStations(key, emptyList(), "", textQuery("jazz"), firstPageFailed = failed)
        }

        val notStored = search(false).readAll()
        val notFetched = search(true).readAll()
        saveList(JAZZ, stations(1..3), time.now, nextOffset = 50)
        val waiting = search(true).readAll()
        dao.setNextOffset(checkNotNull(dao.list(key)).id, null)
        val ended = search(false).readAll()
        server.enqueue(stationsJson(1..2))
        val filtered = ListKey.Search(text = "jazz", country = Country("PT"))

        assertEquals(emptyList<String>(), notStored)
        assertEquals(listOf(0, 1, 2, 3).map(::icecastId), notFetched)
        assertEquals(ids(1..3), waiting)
        assertEquals(ids(1..3) + listOf(0, 1, 3).map(::icecastId), ended)
        PagedListReader.read(repository.stations(filtered)) {
            states.firstWithin("The search with a filter did not show radio-browser's alone") {
                it is ListState.Showing && !it.refreshFailed && it.shownIds() == ids(1..2)
            }
        }
    }

    /** The IDs of every row this paging source holds, read in one page. */
    private suspend fun PagingSource<Int, StationEntity>.readAll(): List<String> {
        val page = load(PagingSource.LoadParams.Refresh(null, 1000, false))
        return (page as PagingSource.LoadResult.Page).data.map { it.id }
    }

    /** The text's words are each the start of a word of the name, in any order. */
    @Test
    fun theTextIndexIsAskedForTheStartOfEachWord() = runTest {
        database.icecastDao().insertEntries(JAZZ_ENTRIES)
        // The search of several words, its fallback, and the search with no word.
        repeat(3) { server.enqueue("[]") }

        PagedListReader.read(repository.stations(ListKey.Search(text = "LOUNGE, ác jaz"))) {
            states.firstWithin(
                "The entry with a word starting each word of the text did not show",
            ) {
                it.shownIds() == listOf(icecastId(0))
            }
        }
        // A text with no word asks the index for nothing, and finds nothing there.
        PagedListReader.read(repository.stations(ListKey.Search(text = "?!*"))) {
            states.firstWithin("A text with no word found something") { it == ListState.Empty }
        }
        assertEquals(3, server.server.requestCount)
        assertEquals("\"lounge*\" \"ac*\" \"jaz*\"", textQuery("LOUNGE, ác jaz"))
        assertEquals("\"cafe*\"", textQuery("Café"))
        assertEquals("", textQuery("?!*"))
    }

    /**
     * docs/data.md, search: while radio-browser's first page cannot be fetched, from a server that
     * fails or with the phone offline, the Icecast entries show at once after the saved stations,
     * with "Could not update", leaving out one that plays from a saved station's address.
     */
    @Test
    fun icecastEntriesShowAfterTheSavedStationsWhenTheFirstPageFails() = runTest {
        givenSavedJazzAndEntries()
        repeat(2) { server.enqueue("", code = 503) }

        PagedListReader.read(repository.stations(JAZZ)) {
            states.firstWithin("The Icecast entries did not show when radio-browser failed") {
                it.isCouldNotUpdate() && it.shownIds() == SAVED_THEN_ICECAST
            }
        }
        assertEquals(2, server.server.requestCount)
    }

    @Test
    fun icecastEntriesShowAfterTheSavedStationsWhenOffline() = runTest {
        givenSavedJazzAndEntries()
        online.value = false

        PagedListReader.read(repository.stations(JAZZ)) {
            states.firstWithin("The Icecast entries did not show offline") {
                it.isCouldNotUpdate() && it.shownIds() == SAVED_THEN_ICECAST
            }
        }
        assertEquals(0, server.server.requestCount)
    }

    /**
     * When radio-browser answers a Retry after its first page failed, the results become the saved
     * stations, then its rows, with the Icecast entries waiting for its last page. The rows do not
     * jump: the saved station keeps its place; the Icecast entries stay, during the Retry too,
     * until radio-browser's rows take their places in one change; the list never empties nor shows
     * loading.
     */
    @Test
    fun aRetryThatSucceedsPutsRadioBrowsersRowsInTheIcecastEntriesPlaces() = runTest {
        givenSavedJazzAndEntries()
        repeat(2) { server.enqueue("", code = 503) }

        PagedListReader.read(repository.stations(JAZZ)) {
            states.firstWithin("The Icecast entries did not show when radio-browser failed") {
                it.isCouldNotUpdate() && it.shownIds() == SAVED_THEN_ICECAST
            }
            val seen = mutableListOf<ListState<List<Station>>>()
            backgroundScope.launch { states.collect { seen += it } }
            server.enqueue(stationsJson(1..50))
            retry()
            states.firstWithin("radio-browser's rows did not follow the saved station") {
                it.shownIds().take(4) == ids(11..11) + ids(1..3)
            }

            val shownIds = seen.map { it.shownIds() }
            assertTrue("Not all showing: $seen", seen.all { it is ListState.Showing })
            assertTrue(
                "Rows other than the Icecast entries' or radio-browser's: $shownIds",
                shownIds.all { it == SAVED_THEN_ICECAST || it.take(4) == ids(11..11) + ids(1..3) },
            )
            assertTrue(
                "An Icecast entry with radio-browser's rows: $shownIds",
                shownIds.none { ids ->
                    ids.size > 4 && ids.any { it in SAVED_THEN_ICECAST.drop(1) }
                },
            )
            settle()
        }
        assertEquals(
            "Nothing beyond the first page asked for",
            List(3) { "&offset=0&limit=50" },
            List(server.server.requestCount) {
                server.takeRequest().target.substringAfter("reverse=true")
            },
        )
    }

    /**
     * Once radio-browser has sent pages, a later page that fails leaves the Icecast entries
     * waiting: the user is at the end of the rows when it is asked for, so entries there would come
     * under their eyes and give way to that page when it came.
     */
    @Test
    fun icecastEntriesKeepWaitingWhenALaterPageFails() = runTest {
        database.icecastDao().insertEntries(JAZZ_ENTRIES)
        saveList(JAZZ, stations(1..50), fetchedAt = time.now, nextOffset = 50)
        repeat(2) { server.enqueue("", code = 503) }

        PagedListReader.read(repository.stations(JAZZ)) {
            open()
            showRows(PHONE_ROWS..49)
            settle()

            assertEquals(2, server.server.requestCount)
            assertTrue(loadStateFlow.value?.mediator?.append is LoadState.Error)
            assertEquals(ids(1..50), snapshot().items.map { it.id })
        }
    }

    /**
     * A stored list whose refresh fails shows its rows with "Could not update", and the Icecast
     * entries still wait for radio-browser's last page: radio-browser has sent its first page
     * before.
     */
    @Test
    fun icecastEntriesKeepWaitingWhenAStoredListCannotBeRefreshed() = runTest {
        database.icecastDao().insertEntries(JAZZ_ENTRIES)
        saveList(JAZZ, stations(1..3), fetchedAt = time.now - LIST_FRESHNESS, nextOffset = 50)
        repeat(2) { server.enqueue("", code = 503) }

        PagedListReader.read(repository.stations(JAZZ)) {
            states.firstWithin("The stored rows did not show with Could not update") {
                it.isCouldNotUpdate() && it.shownIds() == ids(1..3)
            }
            settle()
            assertEquals(ids(1..3), snapshot().items.map { it.id })
        }
    }

    /** A saved station that a search for "jazz" finds, and the Icecast entries. */
    private suspend fun givenSavedJazzAndEntries() {
        dao.upsert(
            listOf(
                stationRow(11, "Jazz at home")
                    .copy(url = "https://icecast.example/home", source = OWN),
            ),
        )
        database.icecastDao().insertEntries(JAZZ_ENTRIES)
    }

    private fun ListState<List<Station>>.isCouldNotUpdate() =
        this is ListState.Showing && refreshFailed

    /**
     * Playing or favouriting an Icecast entry copies it into the stations as an Icecast station
     * with its station ID; a station with that ID is left as it is, and any other ID does nothing.
     */
    @Test
    fun anIcecastEntryIsCopiedOnceIntoTheStations() = runTest {
        database.icecastDao().insertEntries(JAZZ_ENTRIES)

        repository.copyIcecastEntry(icecastId(1))
        dao.upsert(listOf(dao.stationEntity(icecastId(1))!!.copy(name = "Renamed")))
        repository.copyIcecastEntry(icecastId(1))
        repository.copyIcecastEntry(testStationId(999))
        repository.copyIcecastEntry("not an id")

        val copy = dao.stationEntity(icecastId(1))
        assertEquals("Renamed", copy?.name)
        assertEquals(ICECAST, copy?.source)
        assertEquals("https://icecast.example/nights", copy?.url)
        assertNull(dao.stationEntity(testStationId(999)))
    }

    /** The IDs of the stations a list shows, or none when it shows no stations. */
    private fun ListState<List<Station>>.shownIds(): List<String> =
        (this as? ListState.Showing)?.items.orEmpty().map { it.id }

    private suspend fun showing(list: ListKey): List<Station> =
        (repository.section(list).first { it is ListState.Showing } as ListState.Showing).items

    private suspend fun saveList(
        list: ListKey,
        stations: List<StationEntity>,
        fetchedAt: Instant,
        openedAt: Instant = fetchedAt,
        nextOffset: Int? = null,
    ) {
        dao.upsert(stations)
        val id = dao.insertList(ListEntity(0, storedKey(list), fetchedAt, openedAt, nextOffset))
        dao.insertEntries(
            stations.mapIndexed { index, station -> ListEntryEntity(id, index, station.id) },
        )
    }

    private fun stations(numbers: IntRange) = numbers.map { stationRow(it) }

    private fun count(table: String): Int =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use {
            it.moveToFirst()
            it.getInt(0)
        }

    /** The keys of the stored lists. */
    private fun keys(): List<String> =
        database.openHelper.readableDatabase.query("SELECT `key` FROM lists").use {
            buildList { while (it.moveToNext()) add(it.getString(0)) }
        }

    private fun ids(numbers: IntRange) = numbers.map(::testStationId)

    /** The IDs of the stored rows of [list], in order. */
    private suspend fun stored(list: ListKey): List<String> =
        dao.firstStations(storedKey(list), Int.MAX_VALUE).first().map { it.id }

    /** What Paging hands the mediator once [rows] have been read from the database. */
    private fun readRows(rows: List<StationEntity>) =
        PagingState(listOf(PagingSource.LoadResult.Page(rows, null, rows.size)), null, PAGING, 0)

    private fun firstIds(saved: String, count: Int): List<String> =
        Regex(""""stationuuid":"([^"]+)"""")
            .findAll(savedResponse(saved))
            .map { it.groupValues[1] }
            .take(count)
            .toList()

    private fun icecastId(position: Int) = testStationId(100 + position)

    private companion object {
        val GB = ListKey.PopularInCountry(Country("GB"))
        val JAZZ = ListKey.Search(text = "jazz")
        val BBC_SCOTLAND = ListKey.Search(text = "BBC Scotland")

        /**
         * A search for "jazz" with nothing from radio-browser: saved station 11, then the Icecast
         * entries it finds other than the one that plays from station 11's address.
         */
        val SAVED_THEN_ICECAST = listOf(11, 100, 101, 102).map(::testStationId)

        /**
         * Icecast entries, by position: two that a search for "jazz" finds, one that plays from
         * radio-browser's station 2's address, one from saved station 11's, one with "jazz" only
         * inside a word, and one without it.
         */
        val JAZZ_ENTRIES =
            listOf(
                    "Ácid Jazz Lounge" to "https://icecast.example/acid",
                    "Jazzy Nights" to "https://icecast.example/nights",
                    "Smooth jazz" to "https://stream.example/2",
                    "Home of jazz" to "https://icecast.example/home",
                    "Acidjazz" to "https://icecast.example/inside",
                    "Rock FM" to "https://icecast.example/rock",
                )
                .mapIndexed { position, (name, url) ->
                    IcecastEntryEntity(
                        position = position,
                        id = testStationId(100 + position),
                        name = name,
                        url = url,
                        tags = "acid jazz",
                        codec = "MP3",
                        bitrate = 128,
                    )
                }
        const val RADIO_BROWSER = StoredSource.RADIO_BROWSER
        const val OWN = StoredSource.OWN
        const val ICECAST = StoredSource.ICECAST
        val PAGING = PagingConfig(50)
        val EMPTY = PagingState<Int, StationEntity>(emptyList(), null, PAGING, 0)

        /** How long a list is kept unopened, as docs/data.md (numbers) says. */
        val THIRTY_DAYS: Duration = Duration.ofDays(30)

        /** The last row a phone shows on opening a list, with the one it prepares ahead. */
        const val PHONE_ROWS = 11

        /** A row near the end of a first page of 50. */
        const val NEAR_THE_END = 30
    }
}
