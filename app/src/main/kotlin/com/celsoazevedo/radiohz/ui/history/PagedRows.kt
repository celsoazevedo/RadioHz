package com.celsoazevedo.radiohz.ui.history

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import com.celsoazevedo.radiohz.ui.components.AskForRowsOnScreen
import com.celsoazevedo.radiohz.ui.components.COULD_NOT_LOAD_MORE
import com.celsoazevedo.radiohz.ui.components.CouldNotLoadMore
import com.celsoazevedo.radiohz.ui.components.GroupHeader
import com.celsoazevedo.radiohz.ui.components.GroupItem
import com.celsoazevedo.radiohz.ui.components.GroupPlace
import com.celsoazevedo.radiohz.ui.components.ListStateContent
import com.celsoazevedo.radiohz.ui.components.LocalPageEnd
import com.celsoazevedo.radiohz.ui.components.couldNotLoadMore
import com.celsoazevedo.radiohz.ui.components.loaded
import com.celsoazevedo.radiohz.ui.theme.Motion

/**
 * A list: [header], when given, then [items], loaded a page at a time, each drawn by [row] under
 * its [heading], if it has one, or held by a placeholder while its page loads, and at its end
 * [CouldNotLoadMore] while the next page cannot be read, its Retry the paged items' own, labelled
 * by [retryLabel] where the page shows another Retry ([ListStateContent]). It ends clear of what is
 * under the page ([LocalPageEnd]). Nothing the user sees moves that did not change
 * ([keepingRowsInPlace]): rows written at the top while the list shows its top open their room
 * ([OpeningRoom]), each with its heading, except the heading at the top, which stays where it is
 * over the rows written there when the row it was over loses it.
 *
 * With [groupPlace], each heading's rows are a group, each row an item at the place it gives for
 * its index, the heading over the group in line with its text; a row not loaded yet holds its place
 * as an item in the middle of a group.
 *
 * A row under a heading is of a type of its own. So a row that gains or loses its heading, when the
 * row before it loads, is drawn anew as the list is laid out, rather than later, after the list has
 * already placed it at its old height. A group's item is as tall at every place, so whether a row
 * starts or ends its group changes only its corners, which take no room, and needs no type.
 */
@Composable
internal fun <T : Any> PagedRows(
    items: LazyPagingItems<T>,
    listState: LazyListState,
    key: (T) -> Long,
    modifier: Modifier,
    heading: (index: Int) -> String? = { null },
    row: @Composable (T) -> Unit,
    header: (@Composable () -> Unit)? = null,
    groupPlace: ((index: Int) -> GroupPlace)? = null,
    retryLabel: String? = null,
) {
    val place = remember(listState) { RowPlace() }
    val before = if (header == null) 0 else 1
    val loadMore = items.couldNotLoadMore()
    AskForRowsOnScreen(items, listState, before)
    LazyColumn(
        modifier.keepingRowsInPlace(place, items, listState, key, before),
        state = listState,
        contentPadding = PaddingValues(bottom = LocalPageEnd.current),
    ) {
        if (header != null) item(key = HEADER, contentType = HEADER) { header() }
        items(
            count = items.itemCount,
            key = items.itemKey(key),
            contentType = { index ->
                when {
                    items.peek(index) == null -> PLACEHOLDER
                    heading(index) != null -> ROW_UNDER_HEADING
                    else -> ROW
                }
            },
        ) { index ->
            val item =
                items[index]
                    ?: return@items InGroup(groupPlace?.let { GroupPlace.Middle }) {
                        RowPlaceholder()
                    }
            // Decided once, as the row is first drawn, within the list's measure, while
            // [RowPlace.written] holds the rows written: drawn again later, it is there at once.
            val written = remember { if (key(item) in place.written) place.written.size else 0 }
            Column {
                heading(index)?.let {
                    val stays = index == 0 && written > 0 && heading(written) == null
                    OpeningRoom(written > 0 && !stays) {
                        GroupHeader(it, overGroup = groupPlace != null)
                    }
                }
                OpeningRoom(written > 0) {
                    InGroup(groupPlace?.invoke(index)) { row(item) }
                }
            }
        }
        if (loadMore != null) {
            item(key = COULD_NOT_LOAD_MORE, contentType = COULD_NOT_LOAD_MORE) {
                CouldNotLoadMore(loadMore, items::retry, retryLabel)
            }
        }
    }
}

/** [content], in a group's item at [place] when given. */
@Composable
private fun InGroup(place: GroupPlace?, content: @Composable () -> Unit) {
    if (place == null) content() else GroupItem(place, content = content)
}

/**
 * [content], which, when it [opens], opens its room from nothing as it is first drawn, as a line
 * does in a column (docs/design-system.md, motion), so that what is under it moves down steadily.
 */
@Composable
private fun OpeningRoom(opens: Boolean, content: @Composable () -> Unit) {
    if (!opens) return content()
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(shown, enter = Motion.expand, exit = Motion.collapse) { content() }
}

/**
 * Where the rows the user sees are, kept from one layout of the list to the next by
 * [keepingRowsInPlace], and the rows written at the top, which [PagedRows] reads as it draws them.
 * Not state: the pointer input, the list's measure and the composition of its items, which that
 * measure runs, each read and write it in turn on the main thread.
 */
private class RowPlace {
    /** Whether a finger is on the list. */
    var touched = false

    /** The rows the list was last laid out with. */
    var rows: Any? = null

    /** The row that stays where it is when the rows above it change, when there is one. */
    var kept: KeptRow? = null

    /** The key of the first row while the list showed its top, with no row above the screen. */
    var topKey: Any? = null

    /**
     * The keys of the rows written at the top, only while the list is measured with them: the list
     * composes the items it shows within its own measure, so each row written reads them as it is
     * first drawn.
     */
    var written: Set<Any> = emptySet()
}

/**
 * The row that stays where it is when the rows above it change: the first loaded row on screen
 * whose day heading is known, as the row before it has loaded too, or failing that the first loaded
 * row, by its [key], its [index] among the rows, and its top in pixels from the top of the list,
 * [offset]. Kept only when it is not the first item on screen, as the list keeps that one in place
 * by itself, by its key.
 */
private class KeptRow(val key: Any, val index: Int, val offset: Int)

/**
 * Keeps the rows the user sees in place when rows are written or load above them, in a list whose
 * [before] items, a header, come before the rows. A list keeps its place by the key of the item at
 * its top, and Paging gives a row not loaded yet its index as its key: a row written at the top
 * would push the rows below it down a row, and a row above them that loads, with its day heading,
 * would push them down by the heading. So before the list is laid out with changed rows, it is told
 * to put the row of [place] where it was, found by its key near where it was. Not while the list
 * moves by itself, as in a fling, since that request stops it; the rows move then anyway.
 *
 * While the list shows its top, rows written there are shown instead, as the newest are what the
 * user is looking at: the list stays at its top, and the rows written there open their room, while
 * the rows under them move down steadily ([PagedRows]).
 *
 * Both are done from the list's measure, around the lazy list's own, which they rely on: a scroll
 * requested before it is measured takes effect in that measure, and the items it shows are composed
 * within it, while [RowPlace.written] holds the rows written.
 */
private fun <T : Any> Modifier.keepingRowsInPlace(
    place: RowPlace,
    items: LazyPagingItems<T>,
    state: LazyListState,
    key: (T) -> Long,
    before: Int,
): Modifier =
    pointerInput(place) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    place.touched = event.changes.any { it.pressed }
                }
            }
        }
        .layout { measurable, constraints ->
            Snapshot.withoutReadObservation {
                val rows = items.itemSnapshotList
                val still = !state.isScrollInProgress
                if (rows !== place.rows) {
                    val written =
                        place.topKey
                            .takeIf { still }
                            ?.let { first -> items.indexNear(0) { key(it) == first } } ?: 0
                    val writtenKeys =
                        (0..<written).mapNotNull { index -> items.peek(index)?.let(key) }
                    val kept = place.kept
                    if (written > 0 && writtenKeys.size == written) {
                        place.written = writtenKeys.toSet()
                        // Where it is, rather than where the row that was first went.
                        state.requestScrollToItem(
                            state.firstVisibleItemIndex,
                            state.firstVisibleItemScrollOffset,
                        )
                    } else if (kept != null && (still || place.touched)) {
                        val index = items.indexNear(kept.index) { key(it) == kept.key }
                        if (index != null) state.requestScrollToItem(index + before, -kept.offset)
                    }
                }
                place.rows = rows
            }
            val placeable = measurable.measure(constraints)
            Snapshot.withoutReadObservation {
                place.written = emptySet()
                val shown = state.layoutInfo.visibleItemsInfo
                // The rows only: the item after them, as "Could not load more", is none.
                fun loaded(index: Int) = items.loaded(index) != null
                val rowsShown = shown.filter { it.index >= before }
                val kept =
                    rowsShown.firstOrNull {
                        val index = it.index - before
                        loaded(index) && (index == 0 || loaded(index - 1))
                    } ?: rowsShown.firstOrNull { loaded(it.index - before) }
                place.kept =
                    kept
                        ?.takeIf { it !== shown.first() }
                        ?.let { KeptRow(it.key, it.index - before, it.offset) }
                val atTop =
                    state.firstVisibleItemIndex < before ||
                        (state.firstVisibleItemIndex == before &&
                            state.firstVisibleItemScrollOffset == 0)
                place.topKey = if (atTop && items.itemCount > 0) items.peek(0)?.let(key) else null
            }
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }

/**
 * The index of the loaded item that matches [matches], looked for at [index] and outward from it,
 * as far as rows written or deleted above it can have moved it; null when it is not there.
 */
private fun <T : Any> LazyPagingItems<T>.indexNear(index: Int, matches: (T) -> Boolean): Int? {
    for (distance in 0..NEAR) {
        for (near in intArrayOf(index + distance, index - distance)) {
            if (near in 0..<itemCount && peek(near)?.let(matches) == true) return near
        }
    }
    return null
}

private const val HEADER = "header"
private const val PLACEHOLDER = "placeholder"
private const val ROW = "row"
private const val ROW_UNDER_HEADING = "row under heading"

/**
 * How far a kept row is looked for from where it was: a read of the list finds rows written or
 * deleted above it since the last, a few at most. After a larger change, such as an import, the
 * list keeps its place by itself.
 */
private const val NEAR = 50
