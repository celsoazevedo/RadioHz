package com.celsoazevedo.radiohz.testing

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow

/**
 * How a fake answers reads of the phone's own data, so a test can show the Loading and Error states
 * of lists that have no [com.celsoazevedo.radiohz.data.model.ListState]: favourites, history and
 * recordings. A change takes effect at once for flows being collected; a failed flow or page stays
 * failed until it is collected again or retried, as a real one does.
 */
enum class Reads {
    /** Reads give the fake's data: the normal state. */
    Answer,

    /** Reads never finish: the Loading state. */
    Hang,

    /** Reads fail with [ReadFailure]: the Error state. */
    Fail,
}

/** The error a fake's read fails with when its reads are [Reads.Fail]. */
class ReadFailure : IOException("The test made this read fail")

/** [data], unless [this] says the read hangs or fails. */
@OptIn(ExperimentalCoroutinesApi::class)
fun <T> StateFlow<Reads>.gate(data: Flow<T>): Flow<T> = flatMapLatest {
    when (it) {
        Reads.Answer -> data
        Reads.Hang -> emptyFlow()
        Reads.Fail -> flow { throw ReadFailure() }
    }
}

/**
 * [items] as a paged list, loaded a page at a time like the database's lists, with the source's
 * load states following [reads]: a hanging read keeps the refresh or the next page loading, a
 * failing one puts it in error until the paged items' retry. Each new list of [items] starts a new
 * generation, as a change to the database does.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun <T : Any> pagedList(items: Flow<List<T>>, reads: StateFlow<Reads>): Flow<PagingData<T>> =
    items.flatMapLatest { list ->
        Pager(PAGING_CONFIG) { ListPagingSource(list, reads) }.flow
    }

/**
 * The paging configuration of the fakes: pages of 50, the size of a radio-browser page, so that a
 * test with more than 150 items (the first load) sees later pages load as it scrolls.
 */
val PAGING_CONFIG = PagingConfig(pageSize = 50, enablePlaceholders = false)

/** Pages of a fixed list, keyed by offset. */
class ListPagingSource<T : Any>(
    private val items: List<T>,
    private val reads: StateFlow<Reads> = ANSWERING,
) : PagingSource<Int, T>() {
    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, T> {
        if (reads.first { it != Reads.Hang } == Reads.Fail) return LoadResult.Error(ReadFailure())
        val offset = params.key ?: 0
        val end = minOf(offset + params.loadSize, items.size)
        return LoadResult.Page(
            data = items.subList(offset, end),
            prevKey = null,
            nextKey = end.takeIf { it < items.size },
        )
    }

    override fun getRefreshKey(state: PagingState<Int, T>): Int? = null

    private companion object {
        val ANSWERING: StateFlow<Reads> = MutableStateFlow(Reads.Answer)
    }
}
