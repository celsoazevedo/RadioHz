package com.celsoazevedo.radiohz.ui.stations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.OwnStationRepository
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.ui.components.asListState
import com.celsoazevedo.radiohz.ui.components.heartIds
import com.celsoazevedo.radiohz.ui.components.playingStationId
import com.celsoazevedo.radiohz.ui.components.stateForPage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest

/** What Stations › Your stations shows. */
data class YourStationsState(
    /** The stations the user added, by name, in their list state. */
    val stations: ListState<List<Station>> = ListState.Loading,
    /** The favourites' IDs for the hearts; null, and the hearts hidden, until read or if unread. */
    val favouriteIds: Set<String>? = null,
    /** The station the playing marker is on, or null. */
    val playingStationId: String? = null,
)

/**
 * Stations › Your stations (docs/features/stations.md): every station the user added, by name, read
 * from the phone alone, so that it asks the network for nothing; the hearts, which add and remove
 * through the favourite actions, and the playing marker. A read that fails is the list's error,
 * whose Retry reads it again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class YourStationsViewModel(
    ownStations: OwnStationRepository,
    favourites: FavouriteRepository,
    player: RadioPlayer,
) : ViewModel() {
    private val retries = MutableStateFlow(0)

    val state: StateFlow<YourStationsState> =
        combine(
                retries.flatMapLatest { ownStations.stations.asListState() },
                favourites.heartIds(),
                player.playingStationId(),
                ::YourStationsState,
            )
            .stateForPage(viewModelScope, YourStationsState())

    /** Reads the stations again after a failed read. */
    fun retry() {
        retries.value++
    }
}
