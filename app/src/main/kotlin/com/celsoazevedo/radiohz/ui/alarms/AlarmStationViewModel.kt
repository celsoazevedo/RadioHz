package com.celsoazevedo.radiohz.ui.alarms

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.OwnStationRepository
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.stateForPage
import com.celsoazevedo.radiohz.ui.stations.SearchFilters
import com.celsoazevedo.radiohz.ui.stations.StationsViewModel
import com.celsoazevedo.radiohz.ui.stations.searchFor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** What Choose a station shows, except the search results. */
data class AlarmStationState(
    /** Null until read. */
    val favourites: List<Station>? = null,
    val yourStations: List<Station> = emptyList(),
    /** Whether the search results show: once enough is typed for a search of the directories. */
    val searching: Boolean = false,
    /** A failed write's message, for the snackbar; null once it has shown. */
    val message: Int? = null,
)

/**
 * The logic of Choose a station (docs/features/alarms.md): the favourites in the user's order, the
 * stations the user added, and a search of the directories as Stations searches them, under the
 * same rules (docs/data.md, search). Nothing plays.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AlarmStationViewModel(
    private val stations: StationRepository,
    ownStations: OwnStationRepository,
    favourites: FavouriteRepository,
) : ViewModel() {
    private val typed = MutableStateFlow("")
    private val searched = MutableStateFlow("")
    private val message = MutableStateFlow<Int?>(null)

    private val search = searched.map { searchFor(it, SearchFilters()) }.distinctUntilChanged()

    init {
        viewModelScope.launch {
            typed.collectLatest { text ->
                if (text.isNotEmpty()) delay(StationsViewModel.SEARCH_DELAY)
                searched.value = text.trim()
            }
        }
    }

    /** The search results, a page at a time; an empty list while there is no search. */
    val results: Flow<PagingData<Station>> =
        search
            .flatMapLatest { key ->
                if (key == null) flowOf(PagingData.empty()) else stations.stations(key)
            }
            .cachedIn(viewModelScope)

    // A list the device cannot read is left out, as one with nothing in it: the search is there.
    val state: StateFlow<AlarmStationState> =
        combine(
                favourites
                    .favourites(FavouritesSort.YourOrder)
                    .map { list -> list.map { it.station } }
                    .catch { emit(emptyList()) },
                ownStations.stations.catch { emit(emptyList()) },
                search.map { it != null },
                message,
                ::AlarmStationState,
            )
            .stateForPage(viewModelScope, AlarmStationState())

    /** The text in the search bar changed. */
    fun onTextChange(text: String) {
        typed.value = text
    }

    /**
     * Chooses [station], and calls [onChosen] once the device has it as its own: an entry of the
     * Icecast directory is copied into the stations first, as playing it does.
     */
    fun choose(station: Station, onChosen: (String) -> Unit) =
        launchWrite({ message.value = it }) {
            stations.copyIcecastEntry(station.id)
            onChosen(station.id)
        }

    /** The message has shown. */
    fun messageShown() {
        message.value = null
    }
}
