package com.celsoazevedo.radiohz.ui.components

import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.ui.format.formatCount
import com.celsoazevedo.radiohz.ui.format.isolated
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update

/**
 * A change to the favourites that the snackbar offers to undo (docs/features/favourites.md):
 * [Added] outside the Favourites page, or [Removed], with what was removed, so that Undo puts it
 * back where it was.
 */
sealed interface FavouriteChange {
    data class Added(val stationId: String, val name: String) : FavouriteChange

    data class Removed(val favourite: Favourite) : FavouriteChange

    /** Several removed together, in the order they were removed. */
    data class RemovedAll(val favourites: List<Favourite>) : FavouriteChange
}

/** The favourite the question "Remove from favourites?" asks about. */
data class RemoveQuestion(val stationId: String, val name: String)

/** The question, the snackbar and the message of [FavouriteActionsViewModel]. */
data class FavouriteActionsState(
    /** The removal waiting for an answer, while its station is a favourite; null otherwise. */
    val question: RemoveQuestion? = null,
    /**
     * The stations a removal of several waits for an answer about, those still favourites; null
     * when none is waiting, or none of its stations is a favourite any more.
     */
    val removingAll: List<String>? = null,
    /** The last change, for the snackbar that offers Undo; null once it has shown. */
    val change: FavouriteChange? = null,
    /** A failed write's message, for the snackbar; null once it has shown. */
    @get:StringRes val message: Int? = null,
)

/**
 * The one way to add and remove a favourite, for every page (docs/design-system.md, player and
 * favourites): adding shows "<Station> added to favourites" with Undo; removing asks first, then
 * shows "<Station> removed from favourites" with Undo, which puts it back in its place. A new
 * change replaces the last one's snackbar, which can then no longer be undone. The frame keeps one
 * for the activity ([ProvideFavouriteActions]), so a write and a waiting question outlast a
 * rotation; the question is kept in [savedState], so it is still asked after Android ended the
 * process, and goes unanswered once its station is no longer a favourite.
 */
class FavouriteActionsViewModel(
    private val favourites: FavouriteRepository,
    private val savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val askingId = savedState.getStateFlow<String?>(ASKING_ID, null)
    private val askingName = savedState.getStateFlow<String?>(ASKING_NAME, null)
    private val askingAll = savedState.getStateFlow<List<String>?>(ASKING_ALL, null)
    private val local = MutableStateFlow(FavouriteActionsState())

    val state: StateFlow<FavouriteActionsState> =
        combine(askingId, askingName, askingAll, favourites.heartIds(), local) {
                id,
                name,
                all,
                ids,
                local ->
                // Asked only once the favourites are read, and dropped, unanswered, once the
                // station is not one of them, removed meanwhile by another page or path; a
                // question about several, once none of its stations is.
                val asking = if (id != null && name != null) RemoveQuestion(id, name) else null
                if (asking != null && ids != null && asking.stationId !in ids) dropQuestion()
                val left = if (all != null && ids != null) all.filter { it in ids } else null
                if (left != null && left.isEmpty()) savedState[ASKING_ALL] = null
                local.copy(
                    question = asking?.takeIf { ids != null && it.stationId in ids },
                    removingAll = left?.takeIf { it.isNotEmpty() },
                )
            }
            .stateForPage(viewModelScope, FavouriteActionsState())

    /** Adds [stationId], named [name], at the end of "Your order", and offers Undo. */
    fun add(stationId: String, name: String) = write {
        favourites.add(stationId)
        local.update { it.copy(change = FavouriteChange.Added(stationId, name)) }
    }

    /** Asks whether to remove [stationId], named [name], from favourites. */
    fun ask(stationId: String, name: String) {
        savedState[ASKING_NAME] = name
        savedState[ASKING_ID] = stationId
    }

    /** Remove, the question's answer: removes its station and offers Undo. */
    fun confirmRemove() {
        val stationId = askingId.value ?: return
        dropQuestion()
        write {
            val removed = favourites.remove(stationId)
            if (removed != null) {
                local.update { it.copy(change = FavouriteChange.Removed(removed)) }
            }
        }
    }

    /** Cancel, or the question dismissed: nothing changes. */
    fun cancelRemove() = dropQuestion()

    /** Asks whether to remove the stations with [stationIds] from favourites, all together. */
    fun askAll(stationIds: List<String>) {
        savedState[ASKING_ALL] = ArrayList(stationIds)
    }

    /**
     * Remove, the answer to the question about several: removes those still favourites, passing
     * over those that are not, and offers Undo for all it removed. A write that fails part way
     * still offers Undo for those removed.
     */
    fun confirmRemoveAll() {
        val stationIds = askingAll.value ?: return
        savedState[ASKING_ALL] = null
        write {
            val removed = mutableListOf<Favourite>()
            try {
                for (id in stationIds) favourites.remove(id)?.let(removed::add)
            } finally {
                if (removed.isNotEmpty()) {
                    local.update { it.copy(change = FavouriteChange.RemovedAll(removed)) }
                }
            }
        }
    }

    /** Cancel, or the question about several dismissed: nothing changes. */
    fun cancelRemoveAll() {
        savedState[ASKING_ALL] = null
    }

    /**
     * Undo [change]: removes a station added, or puts those removed back where they were, the last
     * removed first, so that each goes back to the place it was removed from.
     */
    fun undo(change: FavouriteChange) = write {
        when (change) {
            is FavouriteChange.Added -> favourites.remove(change.stationId)
            is FavouriteChange.Removed -> favourites.restore(change.favourite)
            is FavouriteChange.RemovedAll ->
                change.favourites.asReversed().forEach { favourites.restore(it) }
        }
    }

    /** The snackbar for [change] has gone. */
    fun changeShown(change: FavouriteChange) {
        local.update { if (it.change == change) it.copy(change = null) else it }
    }

    /** The message has shown. */
    fun messageShown() {
        local.update { it.copy(message = null) }
    }

    private fun dropQuestion() {
        savedState[ASKING_ID] = null
        savedState[ASKING_NAME] = null
    }

    /** Runs a write; a failure says so in [FavouriteActionsState.message]. */
    private fun write(block: suspend () -> Unit) =
        launchWrite({ message -> local.update { it.copy(message = message) } }, block)
}

/** The keys of the question's station in the saved state. */
private const val ASKING_ID = "removing_favourite_id"
private const val ASKING_NAME = "removing_favourite_name"

/** The key of the stations the question about several asks about, in the saved state. */
private const val ASKING_ALL = "removing_favourites"

/**
 * What a page calls to add or remove a favourite: the heart's [toggle], and Favourites' menu's
 * [remove]. The frame provides one through [LocalFavouriteActions]; call it from a click.
 */
class FavouriteActions internal constructor(private val model: FavouriteActionsViewModel) {
    /** What the question's Remove runs before it removes, given by the page that asked. */
    internal var onRemove: (() -> Unit)? = null

    /**
     * The heart on [stationId], named [name]: asks to remove it when [isFavourite], adds it
     * otherwise.
     */
    fun toggle(stationId: String, name: String, isFavourite: Boolean) {
        if (isFavourite) remove(stationId, name) else model.add(stationId, name)
    }

    /**
     * Asks whether to remove [stationId], named [name], from favourites. If the answer is Remove,
     * [onRemove] runs first, as Favourites hands the keyboard focus on; it is not kept across a
     * rotation, which a question is.
     */
    fun remove(stationId: String, name: String, onRemove: () -> Unit = {}) {
        this.onRemove = onRemove
        model.ask(stationId, name)
    }

    /**
     * Asks whether to remove [stations], given as IDs with their names, from favourites, all
     * together: "Remove 3 stations from favourites?", then "3 stations removed from favourites"
     * with Undo, which puts every one back in its place. One station alone is asked about by name,
     * as [remove] does.
     */
    fun removeAll(stations: List<Pair<String, String>>) {
        when (stations.size) {
            0 -> Unit
            1 -> remove(stations[0].first, stations[0].second)
            else -> model.askAll(stations.map { it.first })
        }
    }
}

/** The favourite actions the frame provides; see [ProvideFavouriteActions]. */
val LocalFavouriteActions =
    staticCompositionLocalOf<FavouriteActions> {
        error("The app frame provides the favourite actions")
    }

/**
 * Provides [FavouriteActions] over [favourites] to [content] through [LocalFavouriteActions], and
 * shows their question, "Remove from favourites?", and their messages in the snackbar host of
 * [LocalSnackbarHostState]. The frame calls this once around its pages; a test of a screen alone
 * calls it around the screen (`showComponents` does).
 */
@Composable
fun ProvideFavouriteActions(favourites: FavouriteRepository, content: @Composable () -> Unit) {
    val model = viewModel { FavouriteActionsViewModel(favourites, createSavedStateHandle()) }
    val actions = remember(model) { FavouriteActions(model) }
    CompositionLocalProvider(LocalFavouriteActions provides actions, content = content)
    val state by model.state.collectAsStateWithLifecycle()
    state.question?.let { question ->
        ConfirmDialog(
            title = stringResource(R.string.remove_favourite_title),
            text = stringResource(R.string.remove_favourite_text, isolated(question.name)),
            confirmLabel = stringResource(R.string.remove),
            onConfirm = {
                actions.onRemove?.invoke()
                actions.onRemove = null
                model.confirmRemove()
            },
            onDismiss = {
                actions.onRemove = null
                model.cancelRemove()
            },
        )
    }
    state.removingAll?.let { stationIds ->
        val resources = LocalResources.current
        ConfirmDialog(
            title = formatCount(resources, R.plurals.remove_favourites_title, stationIds.size),
            text = formatCount(resources, R.plurals.remove_favourites_text, stationIds.size),
            confirmLabel = stringResource(R.string.remove),
            onConfirm = model::confirmRemoveAll,
            onDismiss = model::cancelRemoveAll,
        )
    }
    state.change?.let { ChangeSnackbar(it, model) }
    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)
}

/**
 * Shows [change] in the snackbar with Undo, for the snackbar's long duration: "Harbour Jazz added
 * to favourites" or "Harbour Jazz removed from favourites". A new change replaces it.
 */
@Composable
private fun ChangeSnackbar(change: FavouriteChange, model: FavouriteActionsViewModel) {
    val snackbars = LocalSnackbarHostState.current
    val message =
        when (change) {
            is FavouriteChange.Added ->
                stringResource(R.string.favourite_added, isolated(change.name))
            is FavouriteChange.Removed ->
                stringResource(R.string.favourite_removed, isolated(change.favourite.station.name))
            is FavouriteChange.RemovedAll ->
                formatCount(
                    LocalResources.current,
                    R.plurals.favourites_removed,
                    change.favourites.size,
                )
        }
    val undo = stringResource(R.string.undo)
    LaunchedEffect(change) {
        val result =
            snackbars.showSnackbar(message, actionLabel = undo, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) model.undo(change)
        model.changeShown(change)
    }
}
