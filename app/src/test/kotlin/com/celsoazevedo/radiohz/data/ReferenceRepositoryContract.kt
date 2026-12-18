package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the search filters and Settings › Country rely on from a [ReferenceRepository]: the KDoc of
 * the interface and docs/data.md, reference lists. Written once, run against the fake and the real
 * repository (docs/testing.md, contract tests).
 */
abstract class ReferenceRepositoryContract {
    protected abstract val repository: ReferenceRepository

    /** Arranges the languages so that opening them shows [state], as for station lists. */
    protected abstract suspend fun givenLanguages(state: ListState<List<Language>>)

    /** Arranges radio-browser's countries so that opening them shows [state]. */
    protected abstract suspend fun givenCountries(state: ListState<List<Country>>)

    @Test
    fun countriesAreUpperCaseCodesEachOnce() {
        val codes = repository.countries().map { it.code }

        assertTrue(codes.all { it.matches(Regex("[A-Z]{2}")) })
        assertEquals(codes.size, codes.toSet().size)
        assertTrue(codes.containsAll(listOf("GB", "PT", "EG")))
    }

    @Test
    fun languagesShowEachListState() = runTest {
        val languages = listOf(Language("pt", "portuguese"), Language("en", "english"))
        val states =
            listOf(
                ListState.Loading,
                ListState.Empty,
                ListState.Showing(languages),
                ListState.Showing(languages, refreshFailed = true),
                ListState.Error,
            )

        states.forEach { state ->
            givenLanguages(state)
            repository.languages.first { it == state }
        }
    }

    @Test
    fun countriesByStationsShowEachListStateInTheirOrder() = runTest {
        val countries = listOf(Country("US"), Country("DE"), Country("PT"))
        val states =
            listOf(
                ListState.Loading,
                ListState.Empty,
                ListState.Showing(countries),
                ListState.Showing(countries, refreshFailed = true),
                ListState.Error,
            )

        states.forEach { state ->
            givenCountries(state)
            repository.countriesByStations.first { it == state }
        }
    }

    @Test
    fun countriesByStationsShowTheListAfterRetry() = runTest {
        val countries = listOf(Country("PT"))
        givenCountries(ListState.Error)
        repository.countriesByStations.first { it == ListState.Error }

        givenCountries(ListState.Showing(countries))
        repository.retryCountries()

        repository.countriesByStations.first { it == ListState.Showing(countries) }
    }

    @Test
    fun languagesShowTheListAfterRetry() = runTest {
        val languages = listOf(Language("pt", "portuguese"))
        givenLanguages(ListState.Error)
        repository.languages.first { it == ListState.Error }

        givenLanguages(ListState.Showing(languages))
        repository.retryLanguages()

        repository.languages.first { it == ListState.Showing(languages) }
    }
}
