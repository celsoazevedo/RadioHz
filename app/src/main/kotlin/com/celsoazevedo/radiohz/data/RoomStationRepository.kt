package com.celsoazevedo.radiohz.data

import android.database.SQLException
import androidx.paging.ExperimentalPagingApi
import androidx.paging.InvalidatingPagingSourceFactory
import androidx.paging.LoadType
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.RemoteMediator
import androidx.paging.map
import androidx.room.withTransaction
import com.celsoazevedo.radiohz.data.api.PAGE_SIZE
import com.celsoazevedo.radiohz.data.api.Page
import com.celsoazevedo.radiohz.data.api.RadioBrowserApi
import com.celsoazevedo.radiohz.data.api.hasFallback
import com.celsoazevedo.radiohz.data.api.searchWords
import com.celsoazevedo.radiohz.data.api.storedKey
import com.celsoazevedo.radiohz.data.db.ListEntity
import com.celsoazevedo.radiohz.data.db.ListEntryEntity
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.StationDao
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.RadioBrowserDetails
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.validation.plainText
import com.celsoazevedo.radiohz.data.validation.stationIdOrNull
import java.io.IOException
import java.text.Collator
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.launch

/**
 * How long a fetched list stays fresh: a station list, the languages and the countries with
 * stations (docs/data.md, numbers).
 */
internal val LIST_FRESHNESS: Duration = Duration.ofHours(24)

/** Cached lists not opened for this long are deleted at start-up. */
internal val LIST_KEPT_UNOPENED: Duration = Duration.ofDays(30)

/**
 * The lists only a search asks for, not opened for this long, are deleted at start-up: their keys
 * hold the text searched, and after [LIST_FRESHNESS] one opened is fetched again anyway.
 */
internal val SEARCH_KEPT_UNOPENED: Duration = Duration.ofDays(1)

/**
 * How old a list's opened time may be before showing the list writes it again. The time only
 * decides deletion after [LIST_KEPT_UNOPENED], so to the day is enough: a list shown today is never
 * taken as opened more than a day before it was, while returning to Stations, which shows five
 * lists, writes nothing.
 */
internal val OPENED_RESOLUTION: Duration = Duration.ofDays(1)

/** The most stations a home section shows. */
internal const val SECTION_LENGTH = 8

/**
 * Rows of a full list read from the database on opening it: fewer than the page a refresh stores.
 */
internal const val LIST_FIRST_READ = 40

/** Rows of a full list read from the database at a time after the first read. */
internal const val LIST_READ = 20

/** Rows of a full list read ahead of the last row the screen asks for. */
internal const val LIST_READ_AHEAD = 20

/**
 * Paging for a full list (docs/data.md, rows read from the database). Paging asks radio-browser for
 * the next page as soon as it has read the last stored row, and reads ahead until [LIST_READ_AHEAD]
 * rows lie beyond the last row the screen asked for. So the first read leaves the last
 * [PAGE_SIZE] - [LIST_FIRST_READ] stored rows unread, and later reads are short: the next page is
 * asked for only once the screen reaches within [LIST_READ_AHEAD] to
 * [LIST_READ_AHEAD] + [LIST_READ] rows of the end of what is stored. A phone shows about ten rows,
 * so opening a list asks for nothing more. Placeholders keep the user's place as pages are added,
 * as in [onePageAtATime].
 *
 * There is no jump threshold: Paging jumps by refreshing, which with a remote mediator refreshes
 * the list from radio-browser too, replacing its rows with the first page.
 */
internal val FULL_LIST_PAGING =
    PagingConfig(
        pageSize = LIST_READ,
        prefetchDistance = LIST_READ_AHEAD,
        enablePlaceholders = true,
        initialLoadSize = LIST_FIRST_READ,
    )

/** A refresh or a retry that failed, or was not allowed to run yet. */
internal class RefreshFailedException : IOException("The list could not be updated")

/**
 * The cached station lists in the database, and the only code that writes them: the first page on a
 * refresh, the next page as the user scrolls, and deleting old or all lists with the stations
 * nothing needs any more.
 */
internal class StationLists(
    private val database: RadioHzDatabase,
    private val api: RadioBrowserApi,
    private val gate: RefreshGate,
    private val now: () -> Instant,
    private val alarmStation: () -> String? = { null },
    private val stationInUse: () -> String?,
) {
    private val dao = database.stationDao()

    /**
     * The keys of the searches whose stored first page came from their fallback, so that their next
     * pages are asked the same way. Kept in memory: in a new process their next pages are asked
     * with the words joined.
     */
    private val asTyped: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun isFresh(list: ListEntity?): Boolean =
        list != null && within(list.fetchedAt, now(), LIST_FRESHNESS)

    suspend fun isFresh(list: ListKey): Boolean = isFresh(dao.list(storedKey(list)))

    /** Whether the server may have more of [list] after the stored rows. */
    suspend fun hasMore(list: ListKey): Boolean = dao.list(storedKey(list))?.nextOffset != null

    /** Whether [list] has a stored row of the station [id]. */
    suspend fun hasRow(list: ListKey, id: String?): Boolean =
        id != null && dao.inList(storedKey(list), id)

    /**
     * Fetches the first page of [list] and replaces its rows, if [trigger] allows it now
     * ([RefreshGate]). Stations are written in place, never deleted and inserted again.
     */
    suspend fun refresh(list: ListKey, trigger: Trigger): Outcome {
        val key = storedKey(list)
        return gate.run(key, trigger, isFresh = { isFresh(dao.list(key)) }) {
            val page = firstPage(list, key)
            database.withTransaction {
                val nextOffset = if (page.hasMore) PAGE_SIZE else null
                val stored = dao.list(key)
                val id =
                    if (stored == null) {
                        dao.insertList(ListEntity(0, key, now(), now(), nextOffset))
                    } else {
                        dao.setFetched(stored.id, now(), nextOffset)
                        dao.deleteEntries(stored.id)
                        stored.id
                    }
                database.storeFromRadioBrowser(page.stations)
                dao.insertEntries(page.stations.entries(id, firstPosition = 0))
            }
        }
    }

    /**
     * The first page of [list]. A search of two or more words that finds nothing is asked once more
     * with its text as typed ([hasFallback]), and that answer is the page (docs/data.md, search).
     */
    private suspend fun firstPage(list: ListKey, key: String): Page {
        val page = api.listPage(list, offset = 0)
        if (page.rowCount > 0 || !hasFallback(list)) {
            asTyped.remove(key)
            return page
        }
        return api.listPage(list, offset = 0, asTyped = true).also { asTyped.add(key) }
    }

    /**
     * Fetches the next page of [list] and adds its stations after the stored rows, skipping any
     * already in the list. Returns whether the server may have more. Throws [IOException] when the
     * request fails. Runs in turn with refreshes of the same list, so a page is never added to a
     * list that a refresh has just replaced.
     */
    suspend fun append(list: ListKey): Boolean {
        val key = storedKey(list)
        return gate.exclusive(key) {
            val stored = dao.list(key) ?: return@exclusive false
            val offset = stored.nextOffset ?: return@exclusive false
            val page = api.listPage(list, offset, asTyped = key in asTyped)
            database.withTransaction {
                val first = (dao.lastPosition(stored.id) ?: -1) + 1
                database.storeFromRadioBrowser(page.stations)
                dao.insertEntries(page.stations.entries(stored.id, first))
                dao.setNextOffset(stored.id, if (page.hasMore) offset + PAGE_SIZE else null)
            }
            page.hasMore
        }
    }

    /** Whether the user's retry of [list] may run now (at most once every [RETRY_INTERVAL]). */
    fun tryRetry(list: ListKey): Boolean = gate.tryRetry(storedKey(list))

    /**
     * Records that [list] was opened, unless that was recorded within [OPENED_RESOLUTION]. A time
     * ahead of the clock, as after the clock was set back, is written again.
     */
    suspend fun markOpened(list: ListKey) {
        val now = now()
        dao.setOpened(storedKey(list), now, since = now - OPENED_RESOLUTION)
    }

    /**
     * Deletes lists not opened for [LIST_KEPT_UNOPENED], and those only a search asks for not
     * opened for [SEARCH_KEPT_UNOPENED], then the stations nothing needs. A list opened at a time
     * ahead of the clock is outside that window too (docs/data.md, times).
     */
    suspend fun pruneOldLists() = database.withTransaction {
        val now = now()
        dao.deleteListsNotOpened(since = now - LIST_KEPT_UNOPENED, at = now)
        dao.deleteSearchesNotOpened(since = now - SEARCH_KEPT_UNOPENED, at = now)
        dao.deleteUnusedStations(stationInUse(), alarmStation())
    }

    /**
     * Deletes the lists only a search asks for, then the stations nothing needs, and forgets the
     * keys of searches held in memory: Delete history (docs/data.md, history).
     */
    suspend fun deleteSearches() {
        database.withTransaction {
            dao.deleteSearches()
            dao.deleteUnusedStations(stationInUse(), alarmStation())
        }
        asTyped.clear()
    }

    /** Deletes every cached list, then the stations nothing needs. */
    suspend fun deleteAll() = database.withTransaction {
        dao.deleteLists()
        dao.deleteUnusedStations(stationInUse(), alarmStation())
    }

    private fun List<StationEntity>.entries(listId: Long, firstPosition: Int) =
        mapIndexed { index, station ->
            ListEntryEntity(listId, firstPosition + index, station.id)
        }
}

/**
 * Feeds a full list from radio-browser into the database as the user scrolls (docs/data.md,
 * paging). Its first refresh is automatic: skipped when the list is fresh, backed off after
 * failures. Every later refresh, and an append after a failed one, is the user's Retry.
 */
@OptIn(ExperimentalPagingApi::class)
internal class StationListMediator(private val list: ListKey, private val lists: StationLists) :
    RemoteMediator<Int, StationEntity>() {
    private var refreshed = false
    private var appendFailed = false

    /** A list whose freshness the database cannot read is refreshed, whose failure then shows. */
    override suspend fun initialize(): InitializeAction {
        val fresh =
            try {
                lists.isFresh(list)
            } catch (e: SQLException) {
                if (!isStorageFailure(e)) throw e
                false
            }
        return if (fresh) InitializeAction.SKIP_INITIAL_REFRESH
        else InitializeAction.LAUNCH_INITIAL_REFRESH
    }

    /**
     * A read or write the database fails, as with damage found (docs/data.md, damage to each
     * store), is the list's error, with Retry: Paging passes on a failure a mediator throws
     * (`RemoteMediatorAccessor`, Paging 3.5.3), which would end the app.
     */
    override suspend fun load(
        loadType: LoadType,
        state: PagingState<Int, StationEntity>,
    ): MediatorResult =
        try {
            loadOrFail(loadType, state)
        } catch (e: SQLException) {
            if (!isStorageFailure(e)) throw e
            MediatorResult.Error(e)
        }

    private suspend fun loadOrFail(
        loadType: LoadType,
        state: PagingState<Int, StationEntity>,
    ): MediatorResult =
        when (loadType) {
            LoadType.PREPEND -> MediatorResult.Success(endOfPaginationReached = true)
            LoadType.REFRESH -> {
                val trigger = if (refreshed) Trigger.Retry else Trigger.Automatic
                refreshed = true
                when (lists.refresh(list, trigger)) {
                    Outcome.Failed -> MediatorResult.Error(RefreshFailedException())
                    else -> MediatorResult.Success(endOfPaginationReached = !lists.hasMore(list))
                }
            }
            LoadType.APPEND ->
                if (!lists.hasRow(list, state.lastItemOrNull()?.id)) {
                    // Asked for by a read that did not end with the list's stored rows: a first
                    // read that found no rows, as before a refresh stores the first page, or a
                    // search's saved stations and Icecast entries, read while its first page could
                    // not be fetched. The rows a refresh stores are read again, and their end asks
                    // for the next page when the user nears it.
                    MediatorResult.Success(endOfPaginationReached = false)
                } else if (appendFailed && !lists.tryRetry(list)) {
                    MediatorResult.Error(RefreshFailedException())
                } else {
                    try {
                        val more = lists.append(list)
                        appendFailed = false
                        MediatorResult.Success(endOfPaginationReached = !more)
                    } catch (e: IOException) {
                        appendFailed = true
                        MediatorResult.Error(e)
                    }
                }
        }
}

/**
 * The station repository over the database and radio-browser. Screens read the database only; the
 * network only updates it. Background refreshes, play reports and their writes run in [scope], so
 * they finish even when the screen that started them has gone. [online] gives whether the phone is
 * online, at once and then each time that changes.
 */
internal class RoomStationRepository(
    private val database: RadioHzDatabase,
    private val api: RadioBrowserApi,
    private val lists: StationLists,
    private val gate: RefreshGate,
    private val scope: CoroutineScope,
    private val online: Flow<Boolean>,
) : StationRepository {
    private val dao = database.stationDao()

    /**
     * A pager over the stored list, and a new one each time that list is deleted while shown, as by
     * Clear cache: Paging refreshes from radio-browser only when a pager starts, so without a new
     * one the list would settle with no rows and fetch nothing. The new pager's first refresh
     * fetches the list, showing it loading and then its rows, or an error with Retry.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun stations(list: ListKey): Flow<PagingData<Station>> {
        val key = storedKey(list)
        return combine(deletions(dao.listFlow(key)), savedMatches(list), ::Pair)
            .distinctUntilChanged()
            .flatMapLatest { (_, saved) ->
                if (saved == null) pager(list) { dao.listStations(key) }
                else searchPager(list as ListKey.Search, saved)
            }
            .map { page -> page.map(StationEntity::toModel) }
            .onStart { lists.markOpened(list) }
            .loadErrorWhenUnread()
    }

    private fun pager(
        list: ListKey,
        sources: () -> PagingSource<Int, StationEntity>,
    ): Flow<PagingData<StationEntity>> =
        @OptIn(ExperimentalPagingApi::class)
        Pager(
                config = FULL_LIST_PAGING,
                remoteMediator = StationListMediator(list, lists),
                pagingSourceFactory = sources,
            )
            .flow

    /**
     * A pager over the search's rows, with the saved stations [saved] first (docs/data.md, search).
     * With no list stored, the Icecast entries show once the last refresh to finish has failed, and
     * stay through a refresh that runs, so that a Retry does not take them away before
     * radio-browser's rows come; each time that changes, the rows are read again. Once the
     * refresh's transaction stores the list, the entries wait for its last page, in the same read
     * that brings its rows. With a list stored, a refresh that fails changes no row, so the rows
     * are not read again: while a read runs, Paging passes the rows the screen asks for, as after a
     * jump, to the read it replaces, and a new read that finds the same rows asks for none, so
     * those rows would stay unloaded until the user scrolled (PagingDataPresenter, Paging 3.5.3).
     */
    private fun searchPager(
        list: ListKey.Search,
        saved: List<String>,
    ): Flow<PagingData<StationEntity>> = channelFlow {
        val key = storedKey(list)
        val failed = MutableStateFlow(gate.status(key).value == RefreshStatus.Failed)
        val sources = InvalidatingPagingSourceFactory {
            dao.searchStations(
                key,
                saved,
                saved.joinToString(","),
                textQuery(list.text),
                firstPageFailed = failed.value,
            )
        }
        launch {
            gate
                .status(key)
                .filter { it != RefreshStatus.Running }
                .map { it == RefreshStatus.Failed }
                .collect {
                    if (it != failed.value) {
                        failed.value = it
                        if (dao.list(key) == null) sources.invalidate()
                    }
                }
        }
        pager(list, sources).collect { send(it) }
    }

    /**
     * The IDs of the stations on the phone that [list] finds, in the order a search shows them, at
     * once and each time they change; null when [list] looks through neither the stations on the
     * phone nor the Icecast directory's list. A search by name with no filter looks through both
     * (docs/data.md, search). The stations on the phone are the saved ones and those of
     * radio-browser's the user gave a name ([StationDao.SEARCHED_STATIONS]): one matches when its
     * source's name or the user's holds every word of the text, in the order typed, ignoring case
     * and accents, as radio-browser matches names, and they are sorted by the name shown in the
     * process's language. Neither a saved station nor an Icecast entry has a country, language or
     * genre to match a filter.
     */
    private fun savedMatches(list: ListKey): Flow<List<String>?> {
        if (list !is ListKey.Search) return flowOf(null)
        // Only a search with no filter, which has text enough (ListKey.Search), looks through them.
        if (list.country != null || list.language != null || list.tag != null) return flowOf(null)
        val words =
            searchWords(list.text).map(::plainText).ifEmpty {
                return flowOf(null)
            }
        return dao.searchedStations()
            .map { stations ->
                val names = Collator.getInstance()
                stations
                    .filter { station ->
                        listOfNotNull(station.name, station.editedName).any {
                            holdsInOrder(plainText(it), words)
                        }
                    }
                    .sortedWith { a, b ->
                        names.compare(a.editedName ?: a.name, b.editedName ?: b.name)
                    }
                    .map { it.id }
            }
            .distinctUntilChanged()
    }

    override fun section(list: ListKey): Flow<ListState<List<Station>>> {
        val key = storedKey(list)
        val stored =
            dao.listFlow(key).distinctUntilChanged().onEach { row ->
                // A list that is missing or old is fetched in the background; this also covers a
                // list that Clear cache deleted while it was shown.
                if (!lists.isFresh(row)) check(list)
            }
        return combine(stored, dao.firstStations(key, SECTION_LENGTH), gate.status(key)) {
                row,
                stations,
                status ->
                listState(saved = row != null, stations.map(StationEntity::toModel), status)
            }
            .distinctUntilChanged()
            .onStart { lists.markOpened(list) }
            .errorWhenUnread()
    }

    override suspend fun keepFresh(list: ListKey) {
        online.filter { it }.collect { check(list) }
    }

    /** Fetches [list] in the background if it is missing or no longer fresh, under the back-off. */
    private fun check(list: ListKey) = scope.launch { lists.refresh(list, Trigger.Automatic) }

    override suspend fun retry(list: ListKey) {
        lists.refresh(list, Trigger.Retry)
    }

    override fun station(id: String): Flow<Station?> = dao.station(id).map { it?.toModel() }

    override suspend fun copyIcecastEntry(stationId: String) {
        dao.copyIcecastEntry(stationIdOrNull(stationId) ?: return)
    }

    override fun reportPlay(stationId: String) {
        val id = stationIdOrNull(stationId) ?: return
        scope.launch {
            if (!isRadioBrowsers(id)) return@launch
            try {
                api.reportPlay(id)
            } catch (_: IOException) {
                // A play report that fails is not sent again: it must never delay or block playing.
            }
        }
    }

    override suspend fun refreshStation(stationId: String) {
        val id = stationIdOrNull(stationId) ?: return
        if (!isRadioBrowsers(id)) return
        val station =
            try {
                api.station(id)
            } catch (_: IOException) {
                return
            }
        // A station the directory no longer has keeps its stored copy, which still plays.
        if (station != null) database.storeFromRadioBrowser(listOf(station))
    }

    override suspend fun radioBrowserDetails(stationId: String): RadioBrowserDetails? {
        val id = stationIdOrNull(stationId) ?: return null
        if (!isRadioBrowsers(id)) return null
        return try {
            api.stationDetails(id)
        } catch (_: IOException) {
            null
        }
    }

    /**
     * Whether the station [id] is stored as radio-browser's. Nothing about any other station, a
     * saved one or one the phone does not have, is sent to radio-browser (docs/data.md, sources).
     */
    private suspend fun isRadioBrowsers(id: String): Boolean =
        dao.stationEntity(id)?.source == StoredSource.RADIO_BROWSER
}

/**
 * Writes [stations], as radio-browser sent them, in place, except those the phone keeps as saved
 * stations with the same ID, which radio-browser never overwrites (docs/data.md, sources).
 */
internal suspend fun RadioHzDatabase.storeFromRadioBrowser(stations: List<StationEntity>) =
    withTransaction {
        val dao = stationDao()
        val saved = dao.savedAmong(stations.map { it.id }).toSet()
        dao.upsert(stations.filterNot { it.id in saved })
    }

/**
 * How many times the stored list read by [row] has gone from stored to missing: 0 at once, then
 * each. A list not yet stored when it is opened is not a deletion, so opening it starts one pager.
 */
internal fun deletions(row: Flow<ListEntity?>): Flow<Int> =
    row.map { it != null }
        .distinctUntilChanged()
        .runningFold(false to 0) { (wasStored, count), stored ->
            stored to if (wasStored && !stored) count + 1 else count
        }
        .map { (_, count) -> count }
        .distinctUntilChanged()

/**
 * The state of a short list (docs/features, each States table): its rows when there are some, with
 * "Could not update" after a failed refresh; otherwise loading while a fetch runs or is about to,
 * an error after a failed one, and empty once fetched with nothing in it.
 */
internal fun <T> listState(
    saved: Boolean,
    items: List<T>,
    status: RefreshStatus,
): ListState<List<T>> =
    when {
        items.isNotEmpty() ->
            ListState.Showing(items, refreshFailed = status == RefreshStatus.Failed)
        status == RefreshStatus.Running -> ListState.Loading
        status == RefreshStatus.Failed -> ListState.Error
        !saved -> ListState.Loading
        else -> ListState.Empty
    }

/**
 * This short list's state, with a read the database fails, as with damage found (docs/data.md,
 * damage to each store), given as the Error state, as a list read from the phone without a state is
 * (`asListState`), rather than as a failure for the screen; the flow ends there. Cancellation is
 * not caught: catch passes it on.
 */
internal fun <T> Flow<ListState<T>>.errorWhenUnread(): Flow<ListState<T>> = catch {
    if (!isStorageFailure(it)) throw it
    emit(ListState.Error)
}

/**
 * These paged rows, with a read the database fails outside Paging's own reads, as of the list's
 * row, given as no rows whose first load failed, which the screen shows as the Error state, as it
 * shows a page Room's paging source failed to read (docs/data.md, damage to each store). Retry, the
 * paged items' own, reads the rows again at once, from the start. Cancellation is not caught.
 */
internal fun <T : Any> Flow<PagingData<T>>.loadErrorWhenUnread(): Flow<PagingData<T>> =
    channelFlow {
        while (true) {
            val failure =
                try {
                    this@loadErrorWhenUnread.collect { send(it) }
                    return@channelFlow
                } catch (e: Exception) {
                    if (e is CancellationException || !isStorageFailure(e)) throw e
                    e
                }
            val retried = CompletableDeferred<Unit>()
            val shown = launch { failedRows<T>(failure, retried).collect { send(it) } }
            retried.await()
            shown.cancel()
        }
    }

/**
 * No rows, whose first load fails with [failure]; the paged items' Retry, which loads them again,
 * completes [retried] instead.
 */
private fun <T : Any> failedRows(
    failure: Throwable,
    retried: CompletableDeferred<Unit>,
): Flow<PagingData<T>> =
    Pager(PagingConfig(pageSize = 1, enablePlaceholders = false)) {
            object : PagingSource<Int, T>() {
                private var loads = 0

                override fun getRefreshKey(state: PagingState<Int, T>): Int? = null

                override suspend fun load(params: LoadParams<Int>): LoadResult<Int, T> {
                    if (loads++ > 0) retried.complete(Unit)
                    return LoadResult.Error(failure)
                }
            }
        }
        .flow

/** Whether [name] holds each of [words], in their order, each after the end of the one before. */
private fun holdsInOrder(name: String, words: List<String>): Boolean {
    var from = 0
    for (word in words) {
        val at = name.indexOf(word, from)
        if (at < 0) return false
        from = at + word.length
    }
    return true
}

/**
 * The query of the Icecast entries' text index for a search's [text] (docs/data.md, search): each
 * word of the text, without accents and in lower case, as the start of a word of the name, so that
 * "jazz caf" finds "Café Jazz". A word is a run of letters and digits, as the index's tokenizer
 * splits names, so no character of the text can be an operator of the query. Empty when the text
 * has no word, which matches nothing; at most [MAX_QUERY_WORDS] words are asked for.
 */
internal fun textQuery(text: String): String =
    plainText(text)
        .split(NOT_A_WORD)
        .filter { it.isNotEmpty() }
        .take(MAX_QUERY_WORDS)
        .joinToString(" ") { "\"$it*\"" }

/** Anything that is not a letter or a digit, between words. */
private val NOT_A_WORD = Regex("[^\\p{L}\\p{N}]+")

/** The most words of a search's text that the Icecast entries' text index is asked for. */
private const val MAX_QUERY_WORDS = 16
