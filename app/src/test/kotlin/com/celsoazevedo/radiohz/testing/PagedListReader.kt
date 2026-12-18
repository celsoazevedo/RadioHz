package com.celsoazevedo.radiohz.testing

import androidx.paging.CombinedLoadStates
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.PagingDataEvent
import androidx.paging.PagingDataPresenter
import com.celsoazevedo.radiohz.data.model.ListState
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

/**
 * Collects a paged list as a screen does, for tests that need its load states and its retry, which
 * `asSnapshot` does not give. [read] runs a block with the reader and stops collecting after it.
 */
class PagedListReader<T : Any> private constructor(context: CoroutineContext) :
    PagingDataPresenter<T>(context) {
    override suspend fun presentPagingDataEvent(event: PagingDataEvent<T>) = Unit

    /** The list's state, by [listStateOf], each time its rows or load states change. */
    val states: Flow<ListState<List<T>>> =
        combine(loadStateFlow.filterNotNull(), onPagesUpdatedFlow.onStart { emit(Unit) }) {
            states,
            _ ->
            listStateOf(snapshot().items, states)
        }

    /** Waits until the list is in [expected]; a test that never gets there times out. */
    suspend fun awaitState(expected: ListState<List<T>>) {
        states.first { it == expected }
    }

    companion object {
        /** Collects [flow] while [block] runs. */
        suspend fun <T : Any> read(
            flow: Flow<PagingData<T>>,
            block: suspend PagedListReader<T>.() -> Unit,
        ) = coroutineScope {
            val reader = PagedListReader<T>(coroutineContext.minusKey(Job))
            val collecting = launch { flow.collectLatest { reader.collectFrom(it) } }
            try {
                reader.block()
            } finally {
                collecting.cancel()
            }
        }
    }
}

/**
 * The state of a paged list with [rows] loaded and [states], by the rule in the KDoc of
 * `StationRepository.stations`: the remote mediator's refresh when there is one, otherwise the
 * source's. Loading with no rows is Loading; an error with no rows is Error; finished with no rows
 * is Empty; rows are Showing, with `refreshFailed` while the refresh is in error, or else
 * `nextPageFailed` while the source's or the mediator's next page is.
 */
fun <T : Any> listStateOf(rows: List<T>, states: CombinedLoadStates): ListState<List<T>> {
    val refresh = states.mediator?.refresh ?: states.source.refresh
    val nextPage =
        states.source.append is LoadState.Error || states.mediator?.append is LoadState.Error
    return when {
        rows.isNotEmpty() ->
            ListState.Showing(
                rows,
                refreshFailed = refresh is LoadState.Error,
                nextPageFailed = refresh !is LoadState.Error && nextPage,
            )
        refresh is LoadState.Loading || states.source.refresh is LoadState.Loading ->
            ListState.Loading
        refresh is LoadState.Error || states.source.refresh is LoadState.Error -> ListState.Error
        else -> ListState.Empty
    }
}
