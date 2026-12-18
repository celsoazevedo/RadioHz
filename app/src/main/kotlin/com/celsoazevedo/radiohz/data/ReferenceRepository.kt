package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListState
import kotlinx.coroutines.flow.Flow

/**
 * The countries and languages for the search filters, Settings › Country and the Stations page's
 * countries (docs/data.md, reference lists). Genres are the app's own list, kept with the Stations
 * page, so they are not here.
 */
interface ReferenceRepository {
    /**
     * Every country the phone knows by ISO 3166-1 code, from the phone itself: no request, nothing
     * stored. Screens name them in the phone's language and sort them by that name.
     */
    fun countries(): List<Country>

    /**
     * Languages with stations and an ISO 639 code, one per code, from radio-browser. Collecting it
     * opens the list: it is fetched when nothing is saved, and refreshed in the background when
     * older than 24 hours. It has the usual list states; a read the database fails is
     * [ListState.Error], and the flow ends there.
     */
    val languages: Flow<ListState<List<Language>>>

    /**
     * Keeps the languages fresh while their page is shown, as [StationRepository.keepFresh] keeps a
     * home section.
     */
    suspend fun keepLanguagesFresh()

    /** Fetches the languages again, for Retry, at most once every 30 seconds. */
    suspend fun retryLanguages()

    /**
     * The countries with stations, from radio-browser, most stations first, for the Stations page's
     * countries. Collecting it opens the list, as [languages] does: it is fetched when nothing is
     * saved, and refreshed in the background when older than 24 hours. It has the usual list
     * states, a failed read included, as [languages]. Screens name them in the phone's language.
     */
    val countriesByStations: Flow<ListState<List<Country>>>

    /** Keeps [countriesByStations] fresh while their page is shown, as [keepLanguagesFresh]. */
    suspend fun keepCountriesFresh()

    /** Fetches [countriesByStations] again, for Retry, at most once every 30 seconds. */
    suspend fun retryCountries()
}
