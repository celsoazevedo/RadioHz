package com.celsoazevedo.radiohz.testing

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.flow.Flow

/**
 * A paged list of [rows] after [before] rows that never load, as a list read with placeholders
 * shows the rows above where Room read it: each of those is a placeholder (a null item).
 */
fun <T : Any> rowsAfterPlaceholders(rows: List<T>, before: Int): Flow<PagingData<T>> =
    Pager(PagingConfig(pageSize = rows.size, enablePlaceholders = true)) {
            object : PagingSource<Int, T>() {
                override suspend fun load(params: LoadParams<Int>): LoadResult<Int, T> =
                    LoadResult.Page(rows, prevKey = null, nextKey = null, before, 0)

                override fun getRefreshKey(state: PagingState<Int, T>): Int? = null
            }
        }
        .flow
