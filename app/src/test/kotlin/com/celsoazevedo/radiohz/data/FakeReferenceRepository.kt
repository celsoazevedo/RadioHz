package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListState
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The countries and languages, in memory. The countries are the phone's, as the real ones are; a
 * test puts the languages and radio-browser's countries in any list state through [languages] and
 * [countriesByStations], and counts [keeps] and [retries] of the languages, and [countryKeeps] and
 * [countryRetries] of the countries.
 */
class FakeReferenceRepository : ReferenceRepository {
    /** Every country the JVM knows by ISO 3166-1 code, as the phone's own list. */
    var countries: List<Country> = Locale.getISOCountries().map(::Country)

    /** The languages' state; Loading until a test sets it, as on first opening. */
    override val languages = MutableStateFlow<ListState<List<Language>>>(ListState.Loading)

    /** How many times [keepLanguagesFresh] was called. */
    var keeps = 0
        private set

    /** How many times [retryLanguages] was called. */
    var retries = 0
        private set

    override fun countries(): List<Country> = countries

    override suspend fun keepLanguagesFresh() {
        keeps++
    }

    override suspend fun retryLanguages() {
        retries++
    }

    /** Radio-browser's countries' state; Loading until a test sets it, as on first opening. */
    override val countriesByStations = MutableStateFlow<ListState<List<Country>>>(ListState.Loading)

    /** How many times [keepCountriesFresh] was called. */
    var countryKeeps = 0
        private set

    /** How many times [retryCountries] was called. */
    var countryRetries = 0
        private set

    override suspend fun keepCountriesFresh() {
        countryKeeps++
    }

    override suspend fun retryCountries() {
        countryRetries++
    }
}
