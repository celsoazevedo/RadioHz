package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.IcecastStatus
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.testing.SampleData
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fake Icecast directory's list keeps to what [IcecastRepository] says, as screens see it. */
@OptIn(ExperimentalCoroutinesApi::class)
class FakeIcecastRepositoryTest {
    private val settings = FakeSettingsRepository()
    private val fake = FakeIcecastRepository(settings)

    @Test
    fun updateNowStoresTheListOnlyWhileTheSwitchIsOn() = runTest {
        assertFalse(fake.updateNow())
        assertEquals(IcecastStatus(), fake.status.first())

        settings.settings.value = Settings(icecastDirectory = true)

        assertTrue(fake.updateNow())
        assertEquals(IcecastStatus(updatedAt = SampleData.NOW), fake.status.first())
        assertEquals(2, fake.updatesNow)
    }

    @Test
    fun anUpdateThatFailsStoresNothing() = runTest {
        settings.settings.value = Settings(icecastDirectory = true)
        fake.updates = false

        assertFalse(fake.updateNow())
        assertEquals(IcecastStatus(), fake.status.first())
    }

    @Test
    fun keepUpdatedRunsUntilCancelled() = runTest {
        val keeping = launch { fake.keepUpdated() }
        runCurrent()

        assertEquals(1, fake.keeps)
        assertTrue(keeping.isActive)
        keeping.cancel()
    }
}
