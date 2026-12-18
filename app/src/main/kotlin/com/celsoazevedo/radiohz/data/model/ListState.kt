package com.celsoazevedo.radiohz.data.model

/**
 * The states every list shows (docs/features: each feature's States table). [T] is what the list
 * shows: a `List` for a short list, or the paged items for a long one.
 */
sealed interface ListState<out T> {
    /** Nothing saved yet, and it is being read or fetched. */
    data object Loading : ListState<Nothing>

    /** Read or fetched, and there is nothing in it. */
    data object Empty : ListState<Nothing>

    /**
     * The saved list. [refreshFailed] is set when the last refresh failed and the saved list is
     * still shown: the quiet "Could not update" state. [nextPageFailed] is set when a paged list's
     * next page could not be loaded: "Could not load more" with Retry at the list's end.
     */
    data class Showing<out T>(
        val items: T,
        val refreshFailed: Boolean = false,
        val nextPageFailed: Boolean = false,
    ) : ListState<T>

    /** Nothing saved, and reading or fetching failed: a message and Retry. */
    data object Error : ListState<Nothing>
}
