package com.celsoazevedo.radiohz.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.db.FavouriteEntity
import com.celsoazevedo.radiohz.data.db.RefreshTimeEntity
import com.celsoazevedo.radiohz.data.db.SessionEntity
import com.celsoazevedo.radiohz.data.db.StationConversionEntity
import com.celsoazevedo.radiohz.data.db.StationEditEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.testing.DebugLogLines
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** docs/features/favourites.md and docs/data.md, favourites re-check. */
@RunWith(AndroidJUnit4::class)
class RoomFavouriteRepositoryTest {
    @get:Rule val log = DebugLogLines()

    private val database = inMemoryDatabase()
    private val time = TestTime()
    private val server = ApiTestServer()
    private val repository =
        RoomFavouriteRepository(database, server.api(database, time)) { time.now }

    @After
    fun close() {
        server.close()
        database.close()
    }

    @Test
    fun addingAFavouriteTwiceOrAStationNotStoredDoesNothing() = runTest {
        store(1)
        repository.add(testStationId(1))
        time.advance(Duration.ofMinutes(1))

        repository.add(testStationId(1))
        repository.add(testStationId(2))

        assertEquals(
            listOf(Favourite(stationRow(1).toModel(), 0, time.now - Duration.ofMinutes(1), null)),
            repository.favourites(FavouritesSort.YourOrder).first(),
        )
    }

    /** Ties in any sort keep their order in "Your order"; never played comes last. */
    @Test
    fun tiesKeepTheirOrderInYourOrder() = runTest {
        database
            .stationDao()
            .upsert(listOf(stationRow(1, "Same"), stationRow(2, "Same"), stationRow(3, "Same")))
        val at = Instant.parse("2026-12-01T00:00:00Z")
        listOf(3, 1, 2).forEachIndexed { position, n ->
            database.favouriteDao().insert(FavouriteEntity(testStationId(n), position, at, null))
        }
        database.favouriteDao().setPlayedAt(testStationId(2), at)
        database.favouriteDao().setPlayedAt(testStationId(1), at)

        assertEquals(listOf(3, 1, 2), order(FavouritesSort.Name))
        assertEquals(listOf(3, 1, 2), order(FavouritesSort.RecentlyAdded))
        assertEquals(listOf(1, 2, 3), order(FavouritesSort.RecentlyPlayed))
    }

    @Test
    fun theNameSortFollowsTheLettersNotTheirCase() = runTest {
        database
            .stationDao()
            .upsert(listOf(stationRow(1, "beta"), stationRow(2, "Alpha"), stationRow(3, "Émile")))
        (1..3).forEach { repository.add(testStationId(it)) }

        assertEquals(listOf(2, 1, 3), order(FavouritesSort.Name))
    }

    @Test
    fun removingAndRestoringKeepsYourOrderDense() = runTest {
        addAll(1..4)

        val removed = checkNotNull(repository.remove(testStationId(2)))
        assertEquals(listOf(0, 1, 2), positions())
        repository.restore(removed)

        assertEquals(listOf(1, 2, 3, 4), order(FavouritesSort.YourOrder))
        assertEquals(listOf(0, 1, 2, 3), positions())
    }

    /**
     * docs/data.md, the station copy: removing a favourite deletes its station's row with it when
     * nothing else refers to it, but never the station in use, nor one an edit or a session refers
     * to, nor what the recorder learned of its recordings; Undo writes the row back as it was.
     */
    @Test
    fun removingAFavouriteDeletesItsStationWhenNothingElseNeedsIt() = runTest {
        var inUse: String? = null
        val repository =
            RoomFavouriteRepository(database, server.api(database, time), { inUse }) { time.now }
        store(1, 2, 3, 4)
        (1..4).forEach { repository.add(testStationId(it)) }
        val stations = database.stationDao()
        stations.upsertEdit(StationEditEntity(testStationId(2), "Mine", null, null))
        database
            .historyDao()
            .insertSession(SessionEntity(0, testStationId(3), time.now, time.now, time.now, false))
        inUse = testStationId(4)
        val learned = StationConversionEntity(testStationId(1), time.now, 1, 0)
        database.recordingDao().upsertConversion(learned)
        val row = stations.stationEntity(testStationId(1))

        val removed = (1..4).map { checkNotNull(repository.remove(testStationId(it))) }

        assertNull(stations.stationEntity(testStationId(1)))
        for (kept in 2..4) {
            assertEquals(stationRow(kept), stations.stationEntity(testStationId(kept)))
        }
        assertEquals(listOf(learned), database.recordingDao().conversions())

        repository.restore(removed.first())

        assertEquals(row, stations.stationEntity(testStationId(1)))
        assertEquals(listOf(1), order(FavouritesSort.YourOrder))
    }

    @Test
    fun restoringWhatIsAlreadyAFavouriteDoesNothing() = runTest {
        addAll(1..2)
        val favourite = repository.favourites(FavouritesSort.YourOrder).first()[1]

        repository.restore(favourite)

        assertEquals(listOf(1, 2), order(FavouritesSort.YourOrder))
    }

    @Test
    fun restoringAfterOthersWereRemovedPutsItAtTheEnd() = runTest {
        addAll(1..3)
        val last = checkNotNull(repository.remove(testStationId(3)))
        repository.remove(testStationId(2))

        repository.restore(last)

        assertEquals(listOf(1, 3), order(FavouritesSort.YourOrder))
        assertEquals(listOf(0, 1), positions())
    }

    @Test
    fun movingToAnIndexOutsideTheListMovesToItsEnd() = runTest {
        addAll(1..3)

        repository.move(testStationId(1), 10, FavouritesSort.YourOrder)
        repository.move(testStationId(9), 0, FavouritesSort.YourOrder)

        assertEquals(listOf(2, 3, 1), order(FavouritesSort.YourOrder))
        assertEquals(listOf(0, 1, 2), positions())
    }

    @Test
    fun theIdsAreEveryFavourite() = runTest {
        addAll(1..3)

        assertEquals((1..3).map(::testStationId).toSet(), repository.ids.first())
    }

    // The re-check.

    @Test
    fun theReCheckUpdatesFavouritesInBatchesOfOneHundred() = runTest {
        addAll(1..250)
        server.enqueue(stationsJson(1..100).replace("Station 1\"", "Renamed\""))
        server.enqueue(stationsJson(101..200))
        server.enqueue(stationsJson(201..250))

        repository.recheck()

        val sizes =
            List(3) {
                server.takeRequest().body!!.utf8().substringAfter("uuids=").split("%2C").size
            }
        assertEquals(listOf(100, 100, 50), sizes)
        assertEquals(
            "Renamed",
            repository.favourites(FavouritesSort.YourOrder).first()[0].station.name,
        )
    }

    /** docs/data.md, favourites re-check: a favourite missing from the reply is kept as it is. */
    @Test
    fun aFavouriteThatLeftTheDirectoryIsKeptAsItIs() = runTest {
        addAll(1..2)
        server.enqueue(stationsJson(listOf(2)))

        repository.recheck()

        assertEquals(listOf(1, 2), order(FavouritesSort.YourOrder))
        assertEquals(
            stationRow(1).toModel(),
            repository.favourites(FavouritesSort.YourOrder).first()[0].station,
        )
    }

    /**
     * docs/data.md, sources: the re-check asks only for radio-browser's stations; a saved
     * favourite's ID is never sent, and radio-browser's reply never overwrites a saved station.
     */
    @Test
    fun theReCheckAsksOnlyForRadioBrowsersStations() = runTest {
        addAll(1..3)
        val dao = database.stationDao()
        dao.upsert(
            listOf(
                stationRow(2, "Mine").copy(source = StoredSource.OWN),
                stationRow(3).copy(source = StoredSource.ICECAST),
            ),
        )
        server.enqueue(stationsJson(1..2).replace("Station 2", "Renamed"))

        repository.recheck()

        val body = server.takeRequest().body!!.utf8()
        assertEquals("uuids=${testStationId(1)}", body)
        assertEquals("Mine", dao.stationEntity(testStationId(2))?.name)
        assertEquals(StoredSource.OWN, dao.stationEntity(testStationId(2))?.source)
    }

    /** With only saved favourites, the re-check asks for nothing. */
    @Test
    fun theReCheckOfOnlySavedFavouritesAsksForNothing() = runTest {
        addAll(1..1)
        database.stationDao().upsert(listOf(stationRow(1).copy(source = StoredSource.OWN)))

        repository.recheck()

        server.assertNoMoreRequests()
    }

    @Test
    fun theReCheckRunsAtMostOnceAWeek() = runTest {
        assertEquals(7, RECHECK_INTERVAL.toDays())
        addAll(1..2)
        server.enqueue(stationsJson(1..2))
        repository.recheck()
        server.takeRequest()

        time.advance(RECHECK_INTERVAL - Duration.ofMinutes(1))
        repository.recheck()
        server.assertNoMoreRequests()

        time.advance(Duration.ofMinutes(1))
        server.enqueue(stationsJson(1..2))
        repository.recheck()
        server.takeRequest()
    }

    /** A re-check recorded ahead of the clock, as before the clock was set back, runs again. */
    @Test
    fun aReCheckRecordedAheadOfTheClockRunsAgain() = runTest {
        addAll(1..2)
        database
            .referenceDao()
            .setRefreshTime(RefreshTimeEntity("favourites", time.now + Duration.ofDays(365)))
        server.enqueue(stationsJson(1..2))

        repository.recheck()

        assertEquals(
            "A re-check recorded ahead of the clock held back the next",
            1,
            server.server.requestCount,
        )
    }

    @Test
    fun aReCheckThatFailsIsTriedAgainNextTime() = runTest {
        addAll(1..2)
        // It fails on both server names.
        repeat(2) { server.enqueue("", code = 500) }
        repository.recheck()
        repeat(2) { server.takeRequest() }

        server.enqueue(stationsJson(1..2))
        repository.recheck()
        server.takeRequest()
    }

    /**
     * docs/features/settings-and-menu.md, the debug log: the re-check and how it went, in counts;
     * never which stations the user likes.
     */
    @Test
    fun theReCheckGoesInTheDebugLogInCountsOnly() = runTest {
        log.on()
        addAll(1..2)
        server.enqueue(stationsJson(listOf(2)))
        repository.recheck()
        time.advance(RECHECK_INTERVAL)
        repeat(2) { server.enqueue("", code = 500) }
        repository.recheck()

        assertEquals(
            listOf(
                "radio-browser: favourites re-checked, 1 of 2 found",
                "radio-browser: favourites re-check failed: status 500",
            ),
            log.lines("radio-browser: favourites"),
        )
    }

    @Test
    fun whileTheDebugLogIsOffTheReCheckLogsNothing() = runTest {
        addAll(1..2)
        server.enqueue(stationsJson(1..2))

        repository.recheck()

        assertEquals(emptyList<String>(), log.lines())
    }

    private suspend fun store(vararg numbers: Int) =
        database.stationDao().upsert(numbers.map { stationRow(it) })

    private suspend fun addAll(numbers: IntRange) {
        store(*numbers.toList().toIntArray())
        numbers.forEach { repository.add(testStationId(it)) }
    }

    private suspend fun order(sort: FavouritesSort): List<Int> =
        repository.favourites(sort).first().map { it.station.id.takeLast(12).toInt() }

    private suspend fun positions(): List<Int> =
        repository.favourites(FavouritesSort.YourOrder).first().map { it.position }

    @Test
    fun removingAStationThatIsNotAFavouriteReturnsNull() = runTest {
        assertNull(repository.remove(testStationId(1)))
    }
}
