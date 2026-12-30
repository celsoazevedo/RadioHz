package com.celsoazevedo.radiohz.data

import androidx.paging.ExperimentalPagingApi
import androidx.paging.LoadType
import androidx.paging.Pager
import androidx.paging.PagingData
import androidx.paging.PagingState
import androidx.paging.RemoteMediator
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.RadioBrowserDetails
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.testing.ListPagingSource
import com.celsoazevedo.radiohz.testing.PAGING_CONFIG
import com.celsoazevedo.radiohz.testing.ReadFailure
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update

/**
 * The station lists and stored stations, in memory. A test puts each list in the state a screen
 * should show with [setList], and reads back what the screen asked for: [opened], [kept],
 * [retried], [reportedPlays], [refreshedStations], [askedDetails]. A list keeps one state until the
 * test changes it: nothing is fetched.
 *
 * Lists are keyed by the whole [ListKey], as the cache is: a search with another filter or sort is
 * another list. The full list is paged like the real one, 50 rows a page, with the remote
 * mediator's load states giving its state as [StationRepository.stations] says; the paged items'
 * retry is recorded in [retried].
 */
class FakeStationRepository : StationRepository {
    private val rows = MutableStateFlow<Map<String, Station>>(emptyMap())
    private val lists = MutableStateFlow<Map<ListKey, ListState<List<Station>>>>(emptyMap())
    private val opens = CopyOnWriteArrayList<ListKey>()
    private val keeps = CopyOnWriteArrayList<ListKey>()
    private val retries = CopyOnWriteArrayList<ListKey>()
    private val plays = CopyOnWriteArrayList<String>()
    private val refreshes = CopyOnWriteArrayList<String>()
    private val detailsAsks = CopyOnWriteArrayList<String>()
    private val icecastEntries = MutableStateFlow<Map<String, Station>>(emptyMap())

    /** Every list a screen opened by collecting [stations] or [section], in order. */
    val opened: List<ListKey>
        get() = opens.toList()

    /** Every list a screen kept fresh with [keepFresh], in order. */
    val kept: List<ListKey>
        get() = keeps.toList()

    /** Every Retry: [retry], and the paged items' retry of a full list, in order. */
    val retried: List<ListKey>
        get() = retries.toList()

    /** Every [reportPlay], in order. */
    val reportedPlays: List<String>
        get() = plays.toList()

    /** Every [refreshStation], in order. */
    val refreshedStations: List<String>
        get() = refreshes.toList()

    /** Every [radioBrowserDetails], in order. */
    val askedDetails: List<String>
        get() = detailsAsks.toList()

    /**
     * What [radioBrowserDetails] gives for each station's ID, while it is stored as
     * radio-browser's: nothing unless set.
     */
    val details: MutableMap<String, RadioBrowserDetails> = ConcurrentHashMap()

    /**
     * Until it completes, [radioBrowserDetails] waits, as a request on its way does; complete
     * unless replaced. Completed with an exception, it fails with it.
     */
    var detailsArrive: CompletableDeferred<Unit> = CompletableDeferred(Unit)

    /**
     * What radio-browser has now for each station's ID, which [refreshStation] stores while the
     * station is stored as radio-browser's: nothing new unless set.
     */
    val fresh: MutableMap<String, Station> = ConcurrentHashMap()

    /** Until it completes, [refreshStation] waits, as [detailsArrive] has the details wait. */
    var freshArrives: CompletableDeferred<Unit> = CompletableDeferred(Unit)

    /** Stores [stations], as a list or a refresh would; a stored station is replaced. */
    fun put(vararg stations: Station) {
        rows.update { stored -> stored + stations.associateBy { it.id } }
    }

    /**
     * Puts [list] in [state], at once for screens that show it. The stations it shows are stored. A
     * list never set is [ListState.Loading], as one opened for the first time is while it is
     * fetched. [ListState.Showing] must hold at least one station: a list with none is
     * [ListState.Empty].
     */
    fun setList(list: ListKey, state: ListState<List<Station>>) {
        if (state is ListState.Showing) {
            require(state.items.isNotEmpty()) { "A list with no stations is ListState.Empty" }
            put(*state.items.toTypedArray())
        }
        lists.update { it + (list to state) }
    }

    /** Deletes the stored station with [id], as Clear cache does when nothing refers to it. */
    fun remove(id: String) {
        rows.update { it - id }
    }

    /** Deletes every list, as Clear cache does; each is [ListState.Loading] again. */
    fun clearLists() {
        lists.value = emptyMap()
    }

    /**
     * Puts Icecast directory entries, each as the station a search shows it as; [copyIcecastEntry]
     * stores one.
     */
    fun putIcecastEntries(vararg stations: Station) {
        icecastEntries.update { entries -> entries + stations.associateBy { it.id } }
    }

    /** The stored station with [id], for the other fakes. */
    fun storedOrNull(id: String): Station? = rows.value[id]

    /** Every stored station, as it changes. */
    val stored: Flow<List<Station>>
        get() = rows.map { it.values.toList() }

    /** The IDs of the stored stations. */
    val storedIds: Set<String>
        get() = rows.value.keys

    @OptIn(ExperimentalCoroutinesApi::class, ExperimentalPagingApi::class)
    override fun stations(list: ListKey): Flow<PagingData<Station>> =
        stateOf(list).flatMapLatest { state ->
            val rows = (state as? ListState.Showing)?.items.orEmpty()
            Pager(PAGING_CONFIG, remoteMediator = Mediator(list, state)) { ListPagingSource(rows) }
                .flow
        }

    override fun section(list: ListKey): Flow<ListState<List<Station>>> =
        stateOf(list).map { state ->
            if (state is ListState.Showing) state.copy(items = state.items.take(SECTION_LENGTH))
            else state
        }

    override suspend fun keepFresh(list: ListKey) {
        keeps += list
    }

    override suspend fun retry(list: ListKey) {
        retries += list
    }

    override fun station(id: String): Flow<Station?> = rows.map { it[id] }.distinctUntilChanged()

    override suspend fun copyIcecastEntry(stationId: String) {
        val entry = icecastEntries.value[stationId] ?: return
        rows.update { stored -> if (stationId in stored) stored else stored + (stationId to entry) }
    }

    override fun reportPlay(stationId: String) {
        plays += stationId
    }

    override suspend fun refreshStation(stationId: String) {
        refreshes += stationId
        freshArrives.await()
        // As the real one, nothing for a station not stored as radio-browser's.
        if (rows.value[stationId]?.source != StationSource.RadioBrowser) return
        fresh[stationId]?.let { put(it) }
    }

    override suspend fun radioBrowserDetails(stationId: String): RadioBrowserDetails? {
        detailsAsks += stationId
        detailsArrive.await()
        // As the real one, nothing for a station not stored as radio-browser's.
        val fromRadioBrowser = rows.value[stationId]?.source == StationSource.RadioBrowser
        return details[stationId]?.takeIf { fromRadioBrowser }
    }

    private fun stateOf(list: ListKey): Flow<ListState<List<Station>>> =
        lists.map { it[list] ?: ListState.Loading }.distinctUntilChanged().onStart { opens += list }

    /**
     * Gives the list's state through the mediator's refresh: still loading, failed, or done. Its
     * first refresh is opening the list; any later one is the paged items' retry. A list whose next
     * page failed has more to fetch, and each fetch of it fails; every one after the first is the
     * paged items' retry.
     */
    @OptIn(ExperimentalPagingApi::class)
    private inner class Mediator(
        private val list: ListKey,
        private val state: ListState<List<Station>>,
    ) : RemoteMediator<Int, Station>() {
        private var refreshes = 0
        private var appends = 0

        override suspend fun load(
            loadType: LoadType,
            state: PagingState<Int, Station>,
        ): MediatorResult {
            val listState = this.state
            val nextPageFails = listState is ListState.Showing && listState.nextPageFailed
            if (loadType == LoadType.APPEND && nextPageFails) {
                if (appends++ > 0) retries += list
                return MediatorResult.Error(ReadFailure())
            }
            if (loadType != LoadType.REFRESH) return MediatorResult.Success(true)
            if (refreshes++ > 0) retries += list
            return when (listState) {
                ListState.Loading -> awaitCancellation()
                ListState.Error -> MediatorResult.Error(ReadFailure())
                is ListState.Showing ->
                    if (listState.refreshFailed) MediatorResult.Error(ReadFailure())
                    else MediatorResult.Success(endOfPaginationReached = !nextPageFails)
                ListState.Empty -> MediatorResult.Success(endOfPaginationReached = true)
            }
        }
    }

    companion object {
        /** The home section length (docs/data.md, numbers). */
        const val SECTION_LENGTH = 8
    }
}
