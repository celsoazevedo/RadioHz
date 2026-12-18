package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FakeReferenceRepositoryTest : ReferenceRepositoryContract() {
    private val fake = FakeReferenceRepository()

    override val repository: ReferenceRepository = fake

    override suspend fun givenLanguages(state: ListState<List<Language>>) {
        fake.languages.value = state
    }

    override suspend fun givenCountries(state: ListState<List<Country>>) {
        fake.countriesByStations.value = state
    }

    @Test
    fun countsTheTimesTheLanguagesAreKeptFresh() = runTest {
        fake.keepLanguagesFresh()

        assertEquals(1, fake.keeps)
    }

    @Test
    fun countsRetries() = runTest {
        fake.retryLanguages()

        assertEquals(1, fake.retries)
    }

    @Test
    fun countsTheTimesTheCountriesAreKeptFreshAndRetried() = runTest {
        fake.keepCountriesFresh()
        fake.retryCountries()

        assertEquals(1, fake.countryKeeps)
        assertEquals(1, fake.countryRetries)
    }
}
