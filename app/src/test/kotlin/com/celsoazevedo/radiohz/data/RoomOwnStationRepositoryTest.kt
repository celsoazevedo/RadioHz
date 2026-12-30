package com.celsoazevedo.radiohz.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.db.RecordingEntity
import com.celsoazevedo.radiohz.data.db.SessionEntity
import com.celsoazevedo.radiohz.data.db.StationConversionEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.db.TrackEntity
import com.celsoazevedo.radiohz.data.image.OwnLogos
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.data.validation.isOwnStationId
import com.celsoazevedo.radiohz.data.validation.stationIdOrNull
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * docs/data.md, sources, and docs/features/settings-and-menu.md, add a station and Settings ›
 * Sources: the stations the user adds, in the database.
 */
@RunWith(AndroidJUnit4::class)
class RoomOwnStationRepositoryTest {
    @get:Rule val folder = TemporaryFolder()

    private val database = inMemoryDatabase()
    private val time = TestTime()
    private var inUse: String? = null
    private val repository by lazy {
        RoomOwnStationRepository(
            database,
            OwnLogos({ folder.root.resolve("own_logos") }),
            { time.now },
            stationInUse = { inUse },
        )
    }
    private val server = ApiTestServer()
    private val favourites by lazy {
        RoomFavouriteRepository(database, server.api(database, time)) { time.now }
    }

    @After
    fun close() {
        server.close()
        database.close()
    }

    @Test
    fun aStationAddedIsTheUsersOwnWithARandomIdAndGoesIntoTheFavourites() = runTest {
        database.stationDao().upsert(listOf(stationRow(1)))
        favourites.add(testStationId(1))

        val id =
            repository.add(
                "  Harbour   Jazz ",
                "HTTP://Stream.Example/live.pls",
                "https://logos.example/jazz.png",
                "https://jazz.example",
            )

        assertNotNull(stationIdOrNull(id))
        // Of the form a backup's station the user added must have (docs/data.md, import).
        assertTrue(id, isOwnStationId(id))
        val stored = checkNotNull(database.stationDao().stationEntity(id))
        assertEquals("Harbour Jazz", stored.name)
        assertEquals("http://stream.example/live.pls", stored.url)
        assertEquals("", stored.urlResolved)
        assertEquals("https://logos.example/jazz.png", stored.favicon)
        assertEquals("https://jazz.example/", stored.homepage)
        assertEquals(StoredSource.OWN, stored.source)
        assertEquals(
            listOf(testStationId(1), id),
            favourites.favourites(FavouritesSort.YourOrder).first().map { it.station.id },
        )
    }

    @Test
    fun twoStationsAddedGetTwoIds() = runTest {
        val first = repository.add("A", "https://a.example/live", "", "")
        val second = repository.add("A", "https://a.example/live", "", "")

        assertTrue(first != second)
    }

    @Test
    fun addressesThatAreNotWebAddressesAreStoredEmpty() = runTest {
        val id = repository.add("A", "https://a.example/live", "ftp://logo", "javascript:x")

        val stored = checkNotNull(database.stationDao().stationEntity(id))
        assertEquals("", stored.favicon)
        assertEquals("", stored.homepage)
    }

    @Test
    fun aLogoFromThePhoneIsKeptAsItsName() = runTest {
        val logo = "own-logo:" + "a".repeat(64)

        val id = repository.add("A", "https://a.example/live", logo, "")

        assertEquals(logo, database.stationDao().stationEntity(id)?.favicon)
    }

    @Test
    fun theStationsAreTheUsersOwnByName() = runTest {
        database.stationDao().upsert(listOf(stationRow(1, "Directory")))
        repository.add("beta", "https://b.example/live", "", "")
        repository.add("Alpha", "https://a.example/live", "", "")

        assertEquals(listOf("Alpha", "beta"), repository.stations.first().map { it.name })
        assertTrue(repository.stations.first().all { it.source == StationSource.Own })
    }

    @Test
    fun anUpdateChangesEveryFieldOfAStationTheUserAddedOnly() = runTest {
        val id = repository.add("A", "https://a.example/live", "", "")
        database.stationDao().upsert(listOf(stationRow(1)))

        repository.update(id, "B", "https://b.example/live", "", "https://b.example")
        repository.update(testStationId(1), "Changed", "https://c.example/live", "", "")

        val stored = checkNotNull(database.stationDao().stationEntity(id))
        assertEquals("B", stored.name)
        assertEquals("https://b.example/live", stored.url)
        assertEquals("https://b.example/", stored.homepage)
        assertEquals(StoredSource.OWN, stored.source)
        assertEquals("Station 1", database.stationDao().stationEntity(testStationId(1))?.name)
    }

    @Test
    fun theSameAddressIsFoundAmongTheUsersStationsAndTheFavourites() = runTest {
        val own = repository.add("Own", "https://a.example/live", "", "")
        database
            .stationDao()
            .upsert(
                listOf(
                    stationRow(1, "Favourite")
                        .copy(url = "", urlResolved = "https://a.example/live"),
                    stationRow(2, "Not a favourite").copy(url = "https://a.example/live"),
                ),
            )
        favourites.add(testStationId(1))

        assertEquals(
            listOf("Favourite", "Own"),
            repository.sameAddress("HTTPS://A.EXAMPLE/live").map { it.name },
        )
        assertEquals(
            listOf("Favourite"),
            repository.sameAddress("https://a.example/live", except = own).map { it.name },
        )
        assertEquals(emptyList<Any>(), repository.sameAddress("not an address"))
    }

    /**
     * A deleted station of the user's takes its record of converted recordings with it, as its ID
     * never comes back; a directory station's record is kept, as that station may come back.
     */
    @Test
    fun deletingAStationRemovesItsRecordOfConvertedRecordings() = runTest {
        database.stationDao().upsert(listOf(stationRow(1)))
        val id = repository.add("Own", "https://a.example/live", "", "")
        val recordings = database.recordingDao()
        recordings.upsertConversion(StationConversionEntity(id, Instant.EPOCH, 1, 0))
        recordings.upsertConversion(StationConversionEntity(testStationId(1), Instant.EPOCH, 2, 0))

        assertTrue(repository.delete(id))

        assertEquals(listOf(testStationId(1)), recordings.conversions().map { it.stationId })
    }

    @Test
    fun deletingAStationRemovesItsFavouriteHistoryAndRecordingRows() = runTest {
        val at = Instant.parse("2026-12-01T10:00:00Z")
        database.stationDao().upsert(listOf(stationRow(1), stationRow(2)))
        favourites.add(testStationId(1))
        val id = repository.add("Own", "https://a.example/live", "", "")
        favourites.add(testStationId(2))
        val history = database.historyDao()
        val session = history.insertSession(SessionEntity(0, id, at, at, at, true))
        history.insertTrack(TrackEntity(0, id, session, at, "A - B", "A", "B"))
        val kept = history.insertSession(SessionEntity(0, testStationId(1), at, at, at, false))
        database
            .recordingDao()
            .insert(
                RecordingEntity(
                    0,
                    id,
                    at,
                    1000,
                    10,
                    "mp3",
                    "content://media/1",
                    "a.mp3",
                    false,
                    "phone",
                    "external_primary",
                ),
            )

        assertTrue(repository.delete(id))

        assertNull(database.stationDao().stationEntity(id))
        assertEquals(
            listOf(testStationId(1) to 0, testStationId(2) to 1),
            favourites.favourites(FavouritesSort.YourOrder).first().map {
                it.station.id to it.position
            },
        )
        assertNull(history.lastSession(id))
        assertNull(history.lastTrack(id))
        assertNotNull(history.sessionEntity(kept))
        assertEquals(emptyList<Any>(), database.recordingDao().recordings().first())
    }

    @Test
    fun theStationInUseIsNotDeleted() = runTest {
        val id = repository.add("Own", "https://a.example/live", "", "")
        inUse = id

        assertFalse(repository.delete(id))

        assertNotNull(database.stationDao().stationEntity(id))
        assertEquals(1, database.favouriteDao().count())
    }

    @Test
    fun aStationFromTheDirectoryIsNotDeletedHere() = runTest {
        database.stationDao().upsert(listOf(stationRow(1)))

        repository.delete(testStationId(1))

        assertNotNull(database.stationDao().stationEntity(testStationId(1)))
    }
}
