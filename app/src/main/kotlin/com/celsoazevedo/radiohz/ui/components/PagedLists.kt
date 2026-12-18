package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.flowWithLifecycle
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.SharedFlow

/**
 * Collects this paged list into [LazyPagingItems] only while the screen is started, the one way a
 * screen shows a paged list. paging-compose's own `collectAsLazyPagingItems` collects for as long
 * as it is composed, so a page left open with the app in the background would read its list again
 * on every change to the tables it reads, as the player's writes to the history do. Stopped, the
 * list is not given the lists made since, and Room reads none of them; started again, it takes the
 * newest, which Room reads once, around the place the user was at (docs/quality.md, performance).
 * Until then the rows shown stay.
 */
@Composable
fun <T : Any> Flow<PagingData<T>>.collectAsLazyPagingItemsWhileStarted(): LazyPagingItems<T> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return remember(this, lifecycle) { WhileStarted(this, lifecycle) }.collectAsLazyPagingItems()
}

/**
 * [flow], collected only while [lifecycle] is at least started. It is a [SharedFlow] with the
 * replay cache of a list cached in its view model (`cachedIn`), as `LazyPagingItems` starts from
 * that cache only when given a shared flow: without it, a page shown again would show Loading until
 * its first page is read again (LazyPagingItems.kt in paging-compose 3.5.3).
 */
@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
private class WhileStarted<T>(private val flow: Flow<T>, private val lifecycle: Lifecycle) :
    SharedFlow<T> {
    override val replayCache: List<T>
        get() = (flow as? SharedFlow<T>)?.replayCache.orEmpty()

    override suspend fun collect(collector: FlowCollector<T>): Nothing {
        flow.flowWithLifecycle(lifecycle).collect(collector)
        // The lifecycle has ended. A shared flow never completes, so this waits to be cancelled.
        awaitCancellation()
    }
}

/**
 * The item at [index] when it is loaded, otherwise null, past the end too. It only peeks, so it
 * never makes the list load a page.
 */
fun <T : Any> LazyPagingItems<T>.loaded(index: Int): T? =
    if (index in 0 until itemCount) peek(index) else null

/**
 * Asks each new read of [items], once it shows, for the rows on screen of the lazy list at [state]
 * that it has not loaded, in a list whose [before] items, a header, come before the rows. Every
 * list of paged items calls it.
 *
 * Paging passes the rows the screen asks for (`LazyPagingItems.get`) to the read shown, so while a
 * new read runs they go to the read it replaces, and the new read is not told them once it shows
 * (PagingDataPresenter.kt in Paging 3.5.3, lines 122-134 and 434-511). The rows on screen ask again
 * only when the rows change, and a new read that finds the rows already shown changes none, as the
 * items compare their rows by content (`itemSnapshotList`, LazyPagingItems.kt, line 84). So rows
 * the screen asked for during the read, as after a jump far down, would stay unloaded until the
 * user scrolled.
 */
@Composable
fun AskForRowsOnScreen(items: LazyPagingItems<*>, state: LazyListState, before: Int = 0) =
    AskForRowsOnScreen(items) { state.layoutInfo.visibleItemsInfo.map { it.index - before } }

/** As [AskForRowsOnScreen] for a lazy list, for the lazy grid at [state]. */
@Composable
fun AskForRowsOnScreen(items: LazyPagingItems<*>, state: LazyGridState) =
    AskForRowsOnScreen(items) { state.layoutInfo.visibleItemsInfo.map { it.index } }

/**
 * Asks [items] for each row of [shown] not loaded yet, each time a read of them shows: a read's
 * source refresh, Loading from its start (PageFetcherSnapshot.kt, line 302), becomes NotLoading
 * once its rows have replaced those shown, and with them the read that the rows asked for go to
 * (PagingDataPresenter.kt, lines 463-464 and 490-493). A row loaded is not asked for, so a read
 * that brings the rows on screen, the usual case, makes no more.
 */
@Composable
private fun AskForRowsOnScreen(items: LazyPagingItems<*>, shown: () -> List<Int>) {
    val rows by rememberUpdatedState(shown)
    LaunchedEffect(items) {
        snapshotFlow { items.loadState.source.refresh is LoadState.NotLoading }
            .collect { read ->
                if (read) {
                    for (index in rows()) {
                        if (index in 0..<items.itemCount && items.peek(index) == null) items[index]
                    }
                }
            }
    }
}
