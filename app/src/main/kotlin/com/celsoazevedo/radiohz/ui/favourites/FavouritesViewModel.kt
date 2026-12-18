package com.celsoazevedo.radiohz.ui.favourites

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.ui.components.asListState
import com.celsoazevedo.radiohz.ui.components.keepListed
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.playingStationId
import com.celsoazevedo.radiohz.ui.components.stateForPage
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.update

/** What the Favourites page shows (docs/features/favourites.md). */
data class FavouritesState(
    /** The sort [favourites] are in. */
    val sort: FavouritesSort = FavouritesSort.YourOrder,
    /**
     * Which order [favourites] are in: another number each time another sort is chosen, the same
     * when a move under another sort makes the order shown "Your order", which keeps it as shown.
     */
    val order: Int = 0,
    val view: FavouritesView = FavouritesView.List,
    val favourites: ListState<List<Favourite>> = ListState.Loading,
    /** The station the playing marker is on, or null. */
    val playingStationId: String? = null,
    /** Whether the page is in reorder mode. */
    val reordering: Boolean = false,
    /**
     * The stations selected, while the page is selecting; empty otherwise. Only favourites: a
     * station that stops being one leaves it.
     */
    val selected: Set<String> = emptySet(),
    /** A one-off message, such as a failed write, for the snackbar; null once it has shown. */
    @StringRes val message: Int? = null,
)

/**
 * The logic of the Favourites page: the favourites in the remembered sort and view, the playing
 * marker, reorder mode, and the stations selected. Playing, and removing favourites with their
 * question and Undo, go through the shared player and favourite actions, in the screen. Reorder
 * mode is kept in [savedState], so it is still on when the page comes back after Android ended the
 * process. The selection is kept here, so it outlasts a rotation and another page shown over this
 * one; never with reorder mode.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FavouritesViewModel(
    private val favourites: FavouriteRepository,
    private val settings: SettingsRepository,
    player: RadioPlayer,
    private val savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    /** Changed by Retry, which reads the favourites again. */
    private val retries = MutableStateFlow(0)

    /** A failed write's message, until it has shown. */
    private val message = MutableStateFlow<Int?>(null)

    private val reordering = savedState.getStateFlow(REORDERING, false)

    /** The stations selected, as chosen; [state] keeps only those still favourites. */
    private val chosen = MutableStateFlow<Set<String>>(emptySet())

    private val sort = settings.settings.map { it.favouritesSort }.distinctUntilChanged()

    private val view = settings.settings.map { it.favouritesView }.distinctUntilChanged()

    /**
     * Set by a move under another sort, just before it switches the sort to "Your order", so that
     * the switch keeps [FavouritesState.order]: the favourites stay in the order shown. It holds
     * only until the next change of sort is read, which clears it whatever the sort, or until the
     * switch fails, so it never outlives the switch it was set for.
     */
    private val sortedByMove = AtomicBoolean(false)

    /**
     * The favourites with the sort they are in, and which order that is. A new read after a change
     * of sort keeps the list shown until the new order arrives, so the page neither flashes the
     * loading indicator nor loses a drag in progress; only the first read and a read after Error
     * show Loading.
     */
    private val shown =
        combine(sort, retries) { sort, _ -> sort }
            .flatMapLatest { sort -> favourites.favourites(sort).asListState().map { sort to it } }
            .scan<Pair<FavouritesSort, ListState<List<Favourite>>>, Shown?>(null) {
                before,
                (sort, next) ->
                when {
                    before == null -> Shown(sort, next, order = 0)
                    next == ListState.Loading && before.favourites != ListState.Error -> before
                    else -> {
                        val same =
                            sort == before.sort ||
                                (sortedByMove.getAndSet(false) && sort == FavouritesSort.YourOrder)
                        Shown(sort, next, if (same) before.order else before.order + 1)
                    }
                }
            }

    val state: StateFlow<FavouritesState> =
        combine(
                view,
                shown,
                player.playingStationId(),
                combine(reordering, chosen, ::Pair),
                message,
            ) { view, shown, playing, (reordering, chosen), message ->
                val selected =
                    chosen.keepListed(shown?.favourites) { list -> list.map { it.station.id } }
                if (selected.size != chosen.size) this.chosen.value = selected
                FavouritesState(
                    sort = shown?.sort ?: FavouritesSort.YourOrder,
                    order = shown?.order ?: 0,
                    view = view,
                    favourites = shown?.favourites ?: ListState.Loading,
                    playingStationId = playing,
                    reordering = reordering,
                    selected = selected,
                    message = message,
                )
            }
            .stateForPage(viewModelScope, FavouritesState())

    /** Reads the favourites again, after an error. */
    fun retry() {
        retries.update { it + 1 }
    }

    /** Remembers [sort] as the order of the favourites. */
    fun sortBy(sort: FavouritesSort) = write {
        settings.update { it.copy(favouritesSort = sort) }
    }

    /** Remembers [view] as the way favourites are shown. */
    fun show(view: FavouritesView) = write { settings.update { it.copy(favouritesView = view) } }

    fun startReordering() {
        chosen.value = emptySet()
        savedState[REORDERING] = true
    }

    /** Menu › Select: starts selecting, with [stationId] selected; reorder mode ends. */
    fun select(stationId: String) {
        savedState[REORDERING] = false
        chosen.value = setOf(stationId)
    }

    /** A tap while selecting: selects [stationId], or leaves it out if it is; none left ends. */
    fun toggle(stationId: String) {
        chosen.update { if (stationId in it) it - stationId else it + stationId }
    }

    /** Select all: selects every favourite shown. */
    fun selectAll() {
        val favourites = (state.value.favourites as? ListState.Showing)?.items ?: return
        chosen.value = favourites.mapTo(HashSet()) { it.station.id }
    }

    /** Close, or Back, while selecting: ends it, with nothing selected. */
    fun endSelection() {
        chosen.value = emptySet()
    }

    fun finishReordering() {
        savedState[REORDERING] = false
    }

    /**
     * Moves [stationId] to [toIndex] in the list as shown. Under another sort, "Your order" first
     * becomes the order shown, and the sort switches to "Your order", where the new order is saved.
     */
    fun move(stationId: String, toIndex: Int) {
        val sort = state.value.sort
        write {
            favourites.move(stationId, toIndex, sort)
            if (sort != FavouritesSort.YourOrder) {
                sortedByMove.set(true)
                try {
                    settings.update { it.copy(favouritesSort = FavouritesSort.YourOrder) }
                } catch (e: Exception) {
                    sortedByMove.set(false)
                    throw e
                }
            }
        }
    }

    /** The message has shown. */
    fun messageShown() {
        message.value = null
    }

    /** Runs a write; a failure says so in [FavouritesState.message]. */
    private fun write(block: suspend () -> Unit) = launchWrite({ message.value = it }, block)
}

/** The key of reorder mode in the saved state. */
private const val REORDERING = "reordering"

/** The favourites as last read, with the sort they were read in and [FavouritesState.order]. */
private data class Shown(
    val sort: FavouritesSort,
    val favourites: ListState<List<Favourite>>,
    val order: Int,
)
