package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Country
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FakeSettingsRepositoryTest : SettingsRepositoryContract() {
    private val fake = FakeSettingsRepository()

    override val repository: SettingsRepository = fake

    override fun givenPhoneCountry(country: Country?) {
        fake.automaticCountry.value = country
    }

    @Test
    fun automaticGivesTheCountryTheTestSets() = runTest {
        fake.automaticCountry.value = Country("IE")
        assertEquals(Country("IE"), fake.stationsCountry.first())

        fake.automaticCountry.value = null
        assertNull(fake.stationsCountry.first())
    }
}
