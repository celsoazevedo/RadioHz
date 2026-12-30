package com.celsoazevedo.radiohz.data

import androidx.room.withTransaction
import com.celsoazevedo.radiohz.data.api.BadResponseException
import com.celsoazevedo.radiohz.data.api.RadioBrowserApi
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.RefreshTimeEntity
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListState
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * How long the languages and the countries with stations stay fresh (docs/data.md, numbers): they
 * change little from one week to the next, so they are asked for far less often than a station
 * list.
 */
internal val REFERENCE_FRESHNESS: Duration = Duration.ofDays(7)

/**
 * The reference lists (docs/data.md, reference lists): every country from the phone, and from
 * radio-browser the languages and the countries with stations, stored, with the usual list states.
 * Background fetches run in [scope]. [online] gives whether the phone is online, at once and then
 * each time that changes.
 */
internal class RoomReferenceRepository(
    private val database: RadioHzDatabase,
    private val api: RadioBrowserApi,
    private val gate: RefreshGate,
    private val now: () -> Instant,
    private val scope: CoroutineScope,
    private val online: Flow<Boolean>,
) : ReferenceRepository {
    private val dao = database.referenceDao()

    private val storedLanguages =
        StoredList(
            name = "languages",
            rows = dao.languages().map { rows -> rows.map { Language(it.code, it.name) } },
            fetch = api::languages,
        ) {
            dao.deleteLanguages()
            dao.insertLanguages(it)
        }

    private val storedCountries =
        StoredList(
            name = "countries",
            rows = dao.countries().map { rows -> rows.map { Country(it.code) } },
            fetch = api::countries,
        ) {
            dao.deleteCountries()
            dao.insertCountries(it)
        }

    override fun countries(): List<Country> = Locale.getISOCountries().map(::Country)

    override val languages: Flow<ListState<List<Language>>> = storedLanguages.state

    override suspend fun keepLanguagesFresh() = storedLanguages.keepFresh()

    override suspend fun retryLanguages() = storedLanguages.refresh(Trigger.Retry)

    override val countriesByStations: Flow<ListState<List<Country>>> = storedCountries.state

    override suspend fun keepCountriesFresh() = storedCountries.keepFresh()

    override suspend fun retryCountries() = storedCountries.refresh(Trigger.Retry)

    /**
     * Deletes the languages and the countries with stations with the times they were stored, for
     * Clear cache (docs/data.md, clear cache), so that each is fetched again when next read.
     */
    suspend fun deleteLists() = database.withTransaction {
        storedLanguages.delete()
        storedCountries.delete()
    }

    /**
     * A reference list from radio-browser, stored in its own table, its [rows] read in the order
     * stored, and fresh for [REFERENCE_FRESHNESS] from the time it was stored, its `refresh_times`
     * row [name], which is also its name in the refresh gate. [fetch] fetches it, and [replace]
     * replaces the stored rows, in one transaction with that time. radio-browser always has some,
     * so an empty answer is a failure while rows are stored, and never deletes them (docs/data.md,
     * refreshing).
     */
    private inner class StoredList<T, E>(
        private val name: String,
        private val rows: Flow<List<T>>,
        private val fetch: suspend () -> List<E>,
        private val replace: suspend (List<E>) -> Unit,
    ) {
        /** The list in its state; collecting it checks it, as opening a list does. */
        val state: Flow<ListState<List<T>>> =
            combine(
                    dao.refreshTimeFlow(name).distinctUntilChanged().onEach { fetchedAt ->
                        if (!isFresh(fetchedAt)) check()
                    },
                    rows,
                    gate.status(name),
                ) { fetchedAt, rows, status ->
                    listState(saved = fetchedAt != null, rows, status)
                }
                .distinctUntilChanged()
                .errorWhenUnread()

        /** Deletes the stored rows and the time they were stored, so the list is missing. */
        suspend fun delete() {
            replace(emptyList())
            dao.deleteRefreshTime(name)
        }

        /** Checks the list at once and each time the phone comes back online, until cancelled. */
        suspend fun keepFresh() {
            online.filter { it }.collect { check() }
        }

        /** Fetches the list in the background if missing or no longer fresh, under the back-off. */
        private fun check() = scope.launch { refresh(Trigger.Automatic) }

        private fun isFresh(fetchedAt: Instant?) =
            fetchedAt != null && within(fetchedAt, now(), REFERENCE_FRESHNESS)

        suspend fun refresh(trigger: Trigger) {
            gate.run(name, trigger, isFresh = { isFresh(dao.refreshTime(name)) }) {
                val fetched = fetch()
                if (fetched.isEmpty() && rows.first().isNotEmpty()) {
                    throw BadResponseException("An empty list")
                }
                database.withTransaction {
                    replace(fetched)
                    dao.setRefreshTime(RefreshTimeEntity(name, now()))
                }
            }
        }
    }
}
