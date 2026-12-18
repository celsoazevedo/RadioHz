package com.celsoazevedo.radiohz.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.paging.CombinedLoadStates
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.FadeThroughContent
import com.celsoazevedo.radiohz.ui.theme.KeptRoom
import com.celsoazevedo.radiohz.ui.theme.Motion
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/**
 * The state of a paged list holding [rows], [rowCount] of them loaded, with [loadStates], by the
 * rule in `StationRepository.stations`: the remote mediator's refresh when there is one, otherwise
 * the source's. Rows are Showing, with `refreshFailed` while the refresh is in error, or else
 * `nextPageFailed` while the next page, the source's or the mediator's, is; with no rows, loading
 * is Loading, an error is Error, and finished is Empty. A refresh in error is said alone, since no
 * next page is fetched until it succeeds (docs/data.md, paging).
 */
fun <T> pagedListState(rows: T, rowCount: Int, loadStates: CombinedLoadStates): ListState<T> {
    val refresh = loadStates.mediator?.refresh ?: loadStates.source.refresh
    val source = loadStates.source.refresh
    return when {
        rowCount > 0 ->
            ListState.Showing(
                rows,
                refreshFailed = refresh is LoadState.Error,
                nextPageFailed =
                    refresh !is LoadState.Error &&
                        (loadStates.source.append is LoadState.Error ||
                            loadStates.mediator?.append is LoadState.Error),
            )
        refresh is LoadState.Loading || source is LoadState.Loading -> ListState.Loading
        refresh is LoadState.Error || source is LoadState.Error -> ListState.Error
        else -> ListState.Empty
    }
}

/**
 * Of these items selected, those still in [list], whose items' IDs [ids] gives: an item no longer
 * listed leaves the selection for good, so that it is not selected again if it comes back. While
 * the list loads or cannot be read, the selection stays as it is.
 */
fun <T, K> Set<K>.keepListed(list: ListState<T>?, ids: (T) -> List<K>): Set<K> =
    when {
        isEmpty() -> this
        list is ListState.Showing ->
            ids(list.items).toHashSet().let { listed -> filterTo(HashSet()) { it in listed } }
        list == ListState.Empty -> emptySet()
        else -> this
    }

/**
 * The state of a short list read from the phone, such as the favourites or the recordings, for
 * [ListStateContent]: Loading until the first read, then Showing, or Empty when the list is; Error
 * when the read fails, after which the flow ends. To retry, collect it again: a view model restarts
 * it from a retry signal with `flatMapLatest`.
 */
fun <T> Flow<List<T>>.asListState(): Flow<ListState<List<T>>> =
    map<List<T>, ListState<List<T>>> {
            if (it.isEmpty()) ListState.Empty else ListState.Showing(it)
        }
        .onStart { emit(ListState.Loading) }
        // A failed read. Cancellation is not caught: catch passes it on.
        .catch { emit(ListState.Error) }

/** The state of these paged items, for [ListStateContent]; see [pagedListState]. */
val <T : Any> LazyPagingItems<T>.listState: ListState<LazyPagingItems<T>>
    get() = pagedListState(this, itemCount, loadState)

/**
 * How the last item of these paged items, [CouldNotLoadMore], opens while their next page could not
 * be loaded ([pagedListState]); null while there is no such item. It is kept with the list, outside
 * the item, so that the item opens once as the page fails, and not again each time it scrolls back
 * into view.
 */
@Composable
fun <T : Any> LazyPagingItems<T>.couldNotLoadMore(): MutableTransitionState<Boolean>? {
    val failed = (listState as? ListState.Showing)?.nextPageFailed == true
    return remember(failed) {
        if (failed) MutableTransitionState(false).apply { targetState = true } else null
    }
}

/**
 * A list in any of its states (docs/features, each States table), the one way every list shows
 * them: [LoadingState], [EmptyState] with [emptyText], and [emptyDetail] and [emptyAction] under it
 * when given, [ErrorState] with [errorText] and Retry calling [onRetry], or the [content] for the
 * items, under the quiet [CouldNotUpdate] line when a refresh failed. Where a page shows several
 * lists, as Stations' sections, [retryLabel] is what screen readers read for its Retry, which names
 * the list: [retryNamed] gives it for a list with a name. The states fill what [modifier] gives
 * them, centred. With [loadingRoom], the loading state keeps that room, laid out and never drawn
 * nor read, its indicator at the top: the room of the items to come, so that their arrival moves
 * nothing (docs/design-system.md, motion). With [itemsBelow], the items follow as items of a lazy
 * list that move to their places by themselves, as a home section's stations: the [CouldNotUpdate]
 * line then takes its room at once and fades in once they have moved.
 */
@Composable
fun <T> ListStateContent(
    state: ListState<T>,
    emptyText: String,
    errorText: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    emptyDetail: String? = null,
    emptyAction: (@Composable () -> Unit)? = null,
    retryLabel: String? = null,
    loadingRoom: (@Composable () -> Unit)? = null,
    itemsBelow: Boolean = false,
    content: @Composable (items: T) -> Unit,
) {
    // One state replaces another in place, by kind: new rows, or a refresh failing over them, are
    // not a new state, but another message is, so that a message never changes at once. Each state
    // leaves with the texts it was shown with: a session's "No song info" leaves as it showed when
    // its first song comes, though the session, read again as having sent some, can come a frame
    // before the song, its "No songs" replaced before it shows. "Could not update" opens its room
    // over the rows, which move down smoothly. What leaves stays readable while it fades: the
    // messages are their own live regions, read as they come, and nothing around them is one. The
    // loading indicator goes at once, so that a quick read, as from the phone, never shows it
    // longer than the read takes.
    FadeThroughContent(
        ShownState(state, emptyText, emptyDetail, errorText),
        modifier,
        contentKey = ShownState<T>::key,
        hideLeaving = false,
        goesAtOnce = { it.state == ListState.Loading },
    ) { shownState ->
        when (val shown = shownState.state) {
            ListState.Loading ->
                if (loadingRoom == null) LoadingState()
                else KeptRoom(loadingRoom) { LoadingState() }
            ListState.Empty ->
                EmptyState(
                    shownState.emptyText,
                    detail = shownState.emptyDetail,
                    action = emptyAction,
                )
            ListState.Error -> ErrorState(shownState.errorText, onRetry, retryLabel = retryLabel)
            is ListState.Showing ->
                Column {
                    // Items that move by themselves would follow an opening room's edge a step
                    // behind, drawn over the line: it is there at once, and shows once they moved.
                    AnimatedVisibility(
                        shown.refreshFailed,
                        enter = Motion.lineIn(itemsBelow),
                        exit = Motion.lineOut(itemsBelow),
                    ) {
                        CouldNotUpdate(onRetry, retryLabel = retryLabel)
                    }
                    content(shown.items)
                }
        }
    }
}

/** A list's [state] with the texts [ListStateContent] was given for it, as one state is shown. */
private data class ShownState<T>(
    val state: ListState<T>,
    val emptyText: String,
    val emptyDetail: String?,
    val errorText: String,
) {
    /** What one state shown is told from another by: its kind, and the message it shows. */
    val key: Any
        get() =
            when (state) {
                ListState.Empty -> listOf(state, emptyText, emptyDetail)
                ListState.Error -> listOf(state, errorText)
                else -> state::class
            }
}

/** A loading indicator, centred, read by TalkBack as "Loading". */
@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    val loading = stringResource(R.string.loading)
    Box(modifier.padding(24.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.semantics { contentDescription = loading })
    }
}

/**
 * A message that there is nothing to show, centred, with an optional [detail] and [action] under
 * it: "No favourites yet" with Find stations, or the player pane's "Nothing is playing". Screen
 * readers read the message as it appears.
 */
@Composable
fun EmptyState(
    message: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    StateMessage(message, detail, modifier) { action?.invoke() }
}

/**
 * A message that something could not be read or fetched, with Retry calling [onRetry]. Screen
 * readers read the message as it appears. Where a page can show more than one Retry, [retryLabel]
 * is what screen readers read for this one, naming what it retries: "Retry Popular in Portugal".
 */
@Composable
fun ErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    retryLabel: String? = null,
) {
    StateMessage(message, null, modifier) { RetryButton(onRetry, retryLabel) }
}

/**
 * Retry as a tonal button, calling [onRetry]: [ErrorState]'s, and the player's beside its error.
 * With a [label], screen readers read it in place of the word, as [RetryText] says.
 */
@Composable
fun RetryButton(onRetry: () -> Unit, label: String? = null) {
    FilledTonalButton(
        onClick = onRetry,
        shapes = ButtonDefaults.shapes(),
        contentPadding = ButtonDefaults.ContentPadding,
    ) {
        RetryText(label)
    }
}

/**
 * The last item of a paged list whose next page could not be loaded: "Could not load more", with
 * Retry calling [onRetry], labelled as [ErrorState]'s is by [retryLabel], centred across the list.
 * It opens its room under the rows as [opening] says ([couldNotLoadMore]), and its message is read
 * as it appears, as [ErrorState]'s is.
 */
@Composable
fun CouldNotLoadMore(
    opening: MutableTransitionState<Boolean>,
    onRetry: () -> Unit,
    retryLabel: String? = null,
) {
    AnimatedVisibility(opening, enter = Motion.expand, exit = Motion.collapse) {
        ErrorState(
            stringResource(R.string.could_not_load_more),
            onRetry,
            Modifier.fillMaxWidth(),
            retryLabel = retryLabel,
        )
    }
}

/** The key and content type of [CouldNotLoadMore] in a lazy list. */
const val COULD_NOT_LOAD_MORE = "could_not_load_more"

/**
 * The quiet line over a saved list whose refresh failed: "Could not update", with Retry calling
 * [onRetry], labelled as [ErrorState]'s is by [retryLabel]. The list stays under it.
 */
@Composable
fun CouldNotUpdate(onRetry: () -> Unit, modifier: Modifier = Modifier, retryLabel: String? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().padding(start = Dimens.pageMargin, end = 8.dp),
    ) {
        Text(
            text = stringResource(R.string.could_not_update),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = onRetry,
            shapes = ButtonDefaults.shapes(),
            contentPadding = ButtonDefaults.TextButtonContentPadding,
        ) {
            RetryText(retryLabel)
        }
    }
}

/**
 * The label of a Retry that retries what is called [name], such as a list's title: "Retry Popular
 * in Portugal", the name set apart for text direction. What has no name of its own gets a whole
 * string instead, since a phrase put into this one may need another form in other languages.
 */
@Composable
fun retryNamed(name: String): String = stringResource(R.string.retry_named, isolated(name))

/**
 * The word "Retry" on a Retry button. With a [label], screen readers read it in place of the word:
 * the label is on the text itself, since a label on the button would be read as well as the word.
 */
@Composable
private fun RetryText(label: String?) {
    Text(
        text = stringResource(R.string.retry),
        modifier =
            if (label == null) Modifier else Modifier.semantics { contentDescription = label },
    )
}

/**
 * [message], with [detail] and [action] under it, centred. The message is a polite live region, so
 * that a screen reader reads it once as it appears, without moving there, such as "No stations
 * found" in place of a search's loading indicator. TalkBack reads a content change that comes from
 * a live region, and Compose sends one from a node when it is first laid out, when its text changes
 * and when it is laid out at another size, not when it is composed again or only moved
 * (AndroidComposeViewAccessibilityDelegateCompat, Compose UI 1.13).
 */
@Composable
private fun StateMessage(
    message: String,
    detail: String?,
    modifier: Modifier,
    action: @Composable () -> Unit = {},
) {
    Box(modifier.padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            action()
        }
    }
}
