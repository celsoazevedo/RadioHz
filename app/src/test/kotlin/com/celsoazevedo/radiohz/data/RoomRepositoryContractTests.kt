package com.celsoazevedo.radiohz.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.db.RefreshTimeEntity
import com.celsoazevedo.radiohz.data.image.FileLogoStore
import com.celsoazevedo.radiohz.data.image.LogoEntity
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.time.Instant
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// The real repositories against the contracts their fakes also pass (docs/testing.md). Each class
// builds its own DataTestRig, one per test.

@RunWith(AndroidJUnit4::class)
class RoomStationRepositoryContractTest : StationRepositoryContract() {
    @get:Rule val rig = DataTestRig()
    override val repository = rig.stations

    override suspend fun givenStored(vararg stations: Station) = rig.givenStored(*stations)

    override suspend fun givenList(list: ListKey, state: ListState<List<Station>>) =
        rig.givenList(list, state)

    override suspend fun givenListsDeleted() = rig.givenListsDeleted()

    override suspend fun givenIcecastEntry(station: Station) = rig.givenIcecastEntry(station)
}

@RunWith(AndroidJUnit4::class)
class RoomReferenceRepositoryContractTest : ReferenceRepositoryContract() {
    @get:Rule val rig = DataTestRig()
    override val repository = rig.references

    override suspend fun givenLanguages(state: ListState<List<Language>>) =
        rig.givenLanguages(state)

    override suspend fun givenCountries(state: ListState<List<Country>>) = rig.givenCountries(state)
}

@RunWith(AndroidJUnit4::class)
class RoomFavouriteRepositoryContractTest : FavouriteRepositoryContract() {
    @get:Rule val rig = DataTestRig()
    override val repository = rig.favourites

    override suspend fun givenStored(vararg stations: Station) = rig.givenStored(*stations)

    override fun givenTime(time: Instant) {
        rig.time.now = time
    }

    override suspend fun givenPlayed(stationId: String, time: Instant) =
        rig.givenPlayed(stationId, time)

    override suspend fun givenRowDeleted(stationId: String) = rig.givenRowDeleted(stationId)

    override suspend fun givenIcecastEntry(station: Station) = rig.givenIcecastEntry(station)
}

@RunWith(AndroidJUnit4::class)
class RoomStationEditRepositoryContractTest : StationEditRepositoryContract() {
    @get:Rule val rig = DataTestRig()
    override val repository = rig.stationEdits

    override suspend fun givenStored(vararg stations: Station) = rig.givenStored(*stations)
}

@RunWith(AndroidJUnit4::class)
class RoomHistoryRepositoryContractTest : HistoryRepositoryContract() {
    @get:Rule val rig = DataTestRig().apply { stationInUse = SampleData.harbourJazz.id }
    override val history = rig.history
    override val favourites = rig.favourites

    override suspend fun givenStored(vararg stations: Station) = rig.givenStored(*stations)
}

@RunWith(AndroidJUnit4::class)
class RoomRecordingIndexContractTest : RecordingIndexContract() {
    @get:Rule val rig = DataTestRig()
    override val index = rig.recordings

    override suspend fun givenStored(vararg stations: Station) = rig.givenStored(*stations)
}

@RunWith(AndroidJUnit4::class)
class DataStoreSettingsRepositoryContractTest : SettingsRepositoryContract() {
    @get:Rule val rig = DataTestRig()
    override val repository = rig.settings

    override fun givenPhoneCountry(country: Country?) {
        rig.phoneCountry = country
    }
}

@RunWith(AndroidJUnit4::class)
class JsonBackupRepositoryContractTest : BackupRepositoryContract() {
    @get:Rule val rig = DataTestRig()
    override val backup = rig.backup
    override val settings = rig.settings
    override val favourites = rig.favourites

    override suspend fun givenStored(vararg stations: Station) = rig.givenStored(*stations)
}

/** Over the real logo store, which fetches nothing here: the logos are arranged on disk. */
@RunWith(AndroidJUnit4::class)
class RoomCacheRepositoryContractTest : CacheRepositoryContract() {
    @get:Rule val rig = DataTestRig()
    private val folder = createTempDirectory("logos").toFile()
    private val scope = backgroundWorkScope()
    private val logos =
        FileLogoStore(
            ApplicationProvider.getApplicationContext(),
            rig.database.logoDao(),
            testHttpClientFactory().logoClient(),
            folder = { folder },
            isOnline = { true },
            scope = scope,
            now = { rig.time.now },
        )
    override val cache = rig.cache(logos)
    override val stations = rig.stations
    override val favourites = rig.favourites

    override suspend fun givenList(list: ListKey, state: ListState<List<Station>>) =
        rig.givenList(list, state)

    override suspend fun givenStored(vararg stations: Station) = rig.givenStored(*stations)

    override fun givenStationInUse(stationId: String) {
        rig.stationInUse = stationId
    }

    override suspend fun givenLogo(address: String, bytes: Long) {
        logos.fileFor(address).writeBytes(ByteArray(1))
        rig.database.logoDao().upsert(LogoEntity(address, bytes, rig.time.now, failedAt = null))
    }

    private suspend fun givenIcecastList() {
        rig.givenIcecastEntry(SampleData.meadowTalk)
        rig.database
            .referenceDao()
            .setRefreshTime(RefreshTimeEntity(RoomIcecastRepository.REFRESH_NAME, rig.time.now))
    }

    /** The entries, their text index and when the list was stored all go. */
    @Test
    fun clearingDeletesTheWholeIcecastList() = runTest {
        givenIcecastList()

        cache.clear()

        for (table in listOf("icecast_entries", "icecast_search")) {
            assertEquals(table, 0, count("SELECT COUNT(*) FROM $table"))
        }
        assertNull(rig.database.referenceDao().refreshTime(RoomIcecastRepository.REFRESH_NAME))
    }

    /** The server names found go, stored and in memory: the next request looks them up again. */
    @Test
    fun clearingForgetsTheServerNames() = runTest {
        rig.servers.namesToTry()
        assertTrue(rig.database.referenceDao().servers().isNotEmpty())

        cache.clear()

        assertEquals(emptyList<String>(), rig.database.referenceDao().servers())
        assertNull(rig.database.referenceDao().refreshTime("servers"))
        rig.servers.namesToTry()
        assertTrue(rig.database.referenceDao().servers().isNotEmpty())
    }

    /**
     * The languages and the countries with stations go with the times they were stored, so that
     * each is fetched again when next read (docs/data.md, clear cache).
     */
    @Test
    fun clearingDeletesTheLanguagesAndTheCountriesWithStations() = runTest {
        rig.givenLanguages(ListState.Showing(listOf(Language("pt", "portuguese"))))
        rig.givenCountries(ListState.Showing(listOf(Country("PT"))))

        cache.clear()

        for (table in listOf("languages", "countries")) {
            assertEquals(table, 0, count("SELECT COUNT(*) FROM $table"))
            assertNull(table, rig.database.referenceDao().refreshTime(table))
        }
    }

    private fun count(sql: String): Int =
        rig.database.openHelper.readableDatabase.query(sql).use {
            it.moveToFirst()
            it.getInt(0)
        }

    @After
    fun close() {
        scope.stopAndJoin()
        folder.deleteRecursively()
    }
}
