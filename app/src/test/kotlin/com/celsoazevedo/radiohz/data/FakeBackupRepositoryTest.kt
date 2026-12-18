package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.Theme
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FakeBackupRepositoryTest : BackupRepositoryContract() {
    private val stations = FakeStationRepository()
    private val fakeSettings = FakeSettingsRepository()
    private val fakeFavourites = FakeFavouriteRepository(stations)
    private val fake = FakeBackupRepository(fakeSettings, fakeFavourites)

    override val backup: BackupRepository = fake

    override val settings: SettingsRepository = fakeSettings

    override val favourites: FavouriteRepository = fakeFavourites

    override suspend fun givenStored(vararg stations: Station) = this.stations.put(*stations)

    @Test
    fun aForcedFailureChangesNothing() = runTest {
        val file = ByteArrayOutputStream().also { fake.export { it } }.toByteArray()
        fakeSettings.update { it.copy(theme = Theme.Purple) }
        fake.importResult = ImportResult.NewerVersion

        assertEquals(ImportResult.NewerVersion, fake.import { ByteArrayInputStream(file) })
        assertEquals(Settings(theme = Theme.Purple), fakeSettings.settings.value)
        assertEquals(1, fake.exports)
        assertEquals(1, fake.reads)
        assertEquals(0, fake.imports)
    }
}
