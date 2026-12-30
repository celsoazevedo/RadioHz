package com.celsoazevedo.radiohz.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.db.CountryEntity
import com.celsoazevedo.radiohz.data.db.LanguageEntity
import com.celsoazevedo.radiohz.data.db.RefreshTimeEntity
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.testing.DamagedTables
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import java.time.Duration
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/data.md, reference lists: countries from the phone, languages and the countries with
 * stations from radio-browser.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class RoomReferenceRepositoryTest {
    private val damaged = DamagedTables()
    private val database = inMemoryDatabase(damaged = damaged)
    private val time = TestTime()
    private val server = ApiTestServer()
    private val scope = backgroundWorkScope()
    private val online = MutableStateFlow(true)
    private val repository =
        RoomReferenceRepository(
            database,
            server.api(database, time, online = { online.value }),
            refreshGate(database, time),
            { time.now },
            scope,
            online,
        )

    @After
    fun close() {
        scope.stopAndJoin()
        server.close()
        database.close()
    }

    @Test
    fun countriesAreEveryCountryThePhoneKnowsWithoutARequest() {
        val codes = repository.countries().map { it.code }

        assertEquals(Locale.getISOCountries().toList(), codes)
        assertTrue("PT" in codes && "GB" in codes)
        assertEquals(0, server.server.requestCount)
    }

    @Test
    fun languagesAreFetchedWhenNothingIsSavedAndStored() = runTest {
        server.enqueueSaved("languages-top200.json")

        val shown = showing()

        assertTrue(Language("en", "english") in shown)
        assertTrue(Language("pt", "portuguese") in shown)
        assertEquals(shown.size, database.referenceDao().languages().first().size)
        assertEquals(time.now, database.referenceDao().refreshTime("languages"))
    }

    @Test
    fun languagesFetchedWithin7DaysAreShownWithoutARequest() = runTest {
        assertEquals(7, REFERENCE_FRESHNESS.toDays())
        save(
            listOf(LanguageEntity("pt", "portuguese")),
            age = REFERENCE_FRESHNESS - Duration.ofMinutes(1),
        )

        assertEquals(listOf(Language("pt", "portuguese")), showing())
        server.assertNoMoreRequests()
    }

    @Test
    fun olderLanguagesAreShownAndRefreshedInTheBackground() = runTest {
        save(listOf(LanguageEntity("pt", "portuguese")), age = REFERENCE_FRESHNESS)
        server.enqueue("""[{"name":"german","iso_639":"de","stationcount":5}]""")

        repository.languages.first { it == ListState.Showing(listOf(Language("de", "german"))) }
    }

    /**
     * Languages fetched with a time ahead of the clock, as before it was set back, are not fresh.
     */
    @Test
    fun languagesFetchedAheadOfTheClockAreRefreshed() = runTest {
        save(listOf(LanguageEntity("pt", "portuguese")), age = Duration.ofDays(-365))
        server.enqueue("""[{"name":"german","iso_639":"de","stationcount":5}]""")

        repository.languages.firstWithin(
            "Languages fetched ahead of the clock were not refreshed",
        ) {
            it == ListState.Showing(listOf(Language("de", "german")))
        }
    }

    @Test
    fun aFailedRefreshKeepsTheSavedLanguagesWithCouldNotUpdate() = runTest {
        save(listOf(LanguageEntity("pt", "portuguese")), age = REFERENCE_FRESHNESS)
        repeat(2) { server.enqueue("", code = 500) }

        repository.languages.first {
            it == ListState.Showing(listOf(Language("pt", "portuguese")), refreshFailed = true)
        }
    }

    @Test
    fun aFirstFetchThatFailsIsAnErrorAndRetryFetchesAtMostEveryThirtySeconds() = runTest {
        repeat(2) { server.enqueue("", code = 500) }
        repository.languages.first { it == ListState.Error }
        repeat(2) { server.takeRequest() }

        repeat(2) { server.enqueue("", code = 500) }
        repository.retryLanguages()
        repeat(2) { server.takeRequest() }
        time.advance(Duration.ofSeconds(29))
        repository.retryLanguages()
        server.assertNoMoreRequests()

        time.advance(Duration.ofSeconds(1))
        server.enqueue("""[{"name":"german","iso_639":"de","stationcount":5}]""")
        repository.retryLanguages()
        repository.languages.first { it == ListState.Showing(listOf(Language("de", "german"))) }
    }

    /** docs/data.md, refreshing: the languages kept fresh are fetched when missing or old only. */
    @Test
    fun keepingTheLanguagesFreshFetchesThemOnlyWhenMissingOrNoLongerFresh() = runTest {
        server.enqueue("""[{"name":"german","iso_639":"de","stationcount":5}]""")
        keepLanguagesFresh()
        server.takeRequest()
        repository.languages.first { it is ListState.Showing }

        keepLanguagesFresh()
        server.assertNoMoreRequests()

        time.advance(REFERENCE_FRESHNESS)
        server.enqueue("""[{"name":"german","iso_639":"de","stationcount":5}]""")
        keepLanguagesFresh()
        server.takeRequest()
    }

    /**
     * The languages kept fresh are checked again when the phone comes back online, never offline.
     */
    @Test
    fun theLanguagesKeptFreshAreCheckedAgainWhenThePhoneComesBackOnline() = runTest {
        online.value = false
        keepLanguagesFresh()
        server.assertNoMoreRequests()

        server.enqueue("""[{"name":"german","iso_639":"de","stationcount":5}]""")
        online.value = true
        runCurrent()

        assertNotNull(
            "Back online, the languages kept fresh were not checked",
            server.server.takeRequest(10, TimeUnit.SECONDS),
        )
    }

    /** Keeps the languages fresh until the test ends, as their page does while it is shown. */
    private fun TestScope.keepLanguagesFresh() {
        backgroundScope.launch { repository.keepLanguagesFresh() }
        runCurrent()
    }

    @Test
    fun aListWithNoLanguageWithACodeIsEmpty() = runTest {
        server.enqueue("""[{"name":"american english","iso_639":null,"stationcount":5}]""")

        repository.languages.first { it == ListState.Empty }
    }

    /**
     * An empty answer, or one with nothing usable, never deletes what is saved, for the languages
     * or the countries: it is a failure.
     */
    @Test
    fun anEmptyAnswerKeepsTheSavedListsWithCouldNotUpdate() = runTest {
        save(listOf(LanguageEntity("pt", "portuguese")), age = REFERENCE_FRESHNESS)
        saveCountries(listOf("PT"), age = REFERENCE_FRESHNESS)
        server.enqueue("[]")

        repository.languages.first {
            it == ListState.Showing(listOf(Language("pt", "portuguese")), refreshFailed = true)
        }
        server.enqueue("""[{"name":"Nowhere","iso_3166_1":"XYZ","stationcount":5}]""")
        repository.countriesByStations.first {
            it == ListState.Showing(listOf(Country("PT")), refreshFailed = true)
        }
    }

    @Test
    fun countriesByStationsAreFetchedWhenNothingIsSavedAndStoredInTheirOrder() = runTest {
        server.enqueueSaved("countries.json")

        val shown =
            (repository.countriesByStations.first { it is ListState.Showing } as ListState.Showing)
                .items

        assertEquals(
            "/json/countries?hidebroken=true&order=stationcount&reverse=true&limit=1000",
            server.takeRequest().target,
        )
        assertEquals(listOf("US", "DE", "FR"), shown.take(3).map { it.code })
        assertEquals(234, database.referenceDao().countries().first().size)
        assertEquals(time.now, database.referenceDao().refreshTime("countries"))
    }

    @Test
    fun countriesByStationsFetchedWithin7DaysAreShownWithoutARequest() = runTest {
        saveCountries(listOf("PT", "ES"), age = REFERENCE_FRESHNESS - Duration.ofMinutes(1))

        repository.countriesByStations.first {
            it == ListState.Showing(listOf(Country("PT"), Country("ES")))
        }
        server.assertNoMoreRequests()
    }

    @Test
    fun olderCountriesAreShownAndRefreshedAndAFailedRefreshKeepsThemWithCouldNotUpdate() = runTest {
        saveCountries(listOf("PT"), age = REFERENCE_FRESHNESS)
        repeat(2) { server.enqueue("", code = 500) }

        repository.countriesByStations.first {
            it == ListState.Showing(listOf(Country("PT")), refreshFailed = true)
        }

        time.advance(Duration.ofSeconds(30))
        server.enqueue("""[{"name":"Spain","iso_3166_1":"ES","stationcount":5}]""")
        repository.retryCountries()
        repository.countriesByStations.first {
            it == ListState.Showing(listOf(Country("ES")))
        }
    }

    /**
     * docs/data.md, damage to each store: a list the database cannot read, as with damage found
     * (here its table is damaged), is the Error state, and the flow ends there rather than fail.
     */
    @Test
    fun aListTheDatabaseCannotReadIsAnError() = runTest {
        for (table in listOf("languages", "countries", "refresh_times")) {
            damaged.damage(table)
        }

        assertEquals(ListState.Error, repository.languages.last())
        assertEquals(ListState.Error, repository.countriesByStations.last())
    }

    @Test
    fun keepingTheCountriesFreshFetchesThemOnlyWhenMissingOrNoLongerFresh() = runTest {
        server.enqueue("""[{"name":"Spain","iso_3166_1":"ES","stationcount":5}]""")
        backgroundScope.launch { repository.keepCountriesFresh() }
        runCurrent()
        server.takeRequest()
        repository.countriesByStations.first { it is ListState.Showing }

        backgroundScope.launch { repository.keepCountriesFresh() }
        runCurrent()
        server.assertNoMoreRequests()
    }

    /**
     * docs/data.md, clear cache: the languages and the countries with stations go with the times
     * they were stored, and nothing is fetched ahead of being read.
     */
    @Test
    fun deletingTheListsLeavesBothMissingAndFetchesNothing() = runTest {
        save(listOf(LanguageEntity("pt", "portuguese")), age = Duration.ZERO)
        saveCountries(listOf("PT"), age = Duration.ZERO)

        repository.deleteLists()

        assertEquals(emptyList<LanguageEntity>(), database.referenceDao().languages().first())
        assertEquals(emptyList<CountryEntity>(), database.referenceDao().countries().first())
        assertNull(database.referenceDao().refreshTime("languages"))
        assertNull(database.referenceDao().refreshTime("countries"))
        server.assertNoMoreRequests()
    }

    /** A list read while it is deleted is fetched again at once, and never shows the old one. */
    @Test
    fun aListReadWhileTheListsAreDeletedIsFetchedAgainAtOnce() = runTest {
        save(listOf(LanguageEntity("pt", "portuguese")), age = Duration.ZERO)
        val seen = MutableStateFlow<ListState<List<Language>>?>(null)
        backgroundScope.launch { repository.languages.collect { seen.value = it } }
        seen.firstWithin("The saved languages did not show") {
            it == ListState.Showing(listOf(Language("pt", "portuguese")))
        }
        server.assertNoMoreRequests()

        server.enqueue("""[{"name":"german","iso_639":"de","stationcount":5}]""")
        repository.deleteLists()

        seen.firstWithin("The languages were not fetched again") {
            it == ListState.Showing(listOf(Language("de", "german")))
        }
        assertEquals("/json/languages", server.takeRequest().target.substringBefore('?'))
    }

    private suspend fun saveCountries(codes: List<String>, age: Duration) {
        database.referenceDao().insertCountries(codes.map(::CountryEntity))
        database.referenceDao().setRefreshTime(RefreshTimeEntity("countries", time.now - age))
    }

    private suspend fun showing(): List<Language> =
        (repository.languages.first { it is ListState.Showing } as ListState.Showing).items

    private suspend fun save(languages: List<LanguageEntity>, age: Duration) {
        database.referenceDao().insertLanguages(languages)
        database.referenceDao().setRefreshTime(RefreshTimeEntity("languages", time.now - age))
    }
}
