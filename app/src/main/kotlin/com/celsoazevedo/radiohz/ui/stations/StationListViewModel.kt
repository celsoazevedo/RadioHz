package com.celsoazevedo.radiohz.ui.stations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.ui.components.heartIds
import com.celsoazevedo.radiohz.ui.components.playingStationId
import com.celsoazevedo.radiohz.ui.components.stateForPage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine

/** What a full list shows besides its paged stations. */
data class StationListState(
    /** The favourites' IDs for the hearts; null, and the hearts hidden, until read or if unread. */
    val favouriteIds: Set<String>? = null,
    /** The station the playing marker is on, or null. */
    val playingStationId: String? = null,
)

/**
 * A section's or chip's full list (docs/features/stations.md): [list]'s stations a page at a time,
 * the hearts, which add and remove through the favourite actions, and the playing marker. Reading
 * the stations opens the list, which refreshes it when it is not fresh; Retry is the paged items'
 * own.
 */
class StationListViewModel(
    list: ListKey,
    stations: StationRepository,
    favourites: FavouriteRepository,
    player: RadioPlayer,
) : ViewModel() {
    val stations: Flow<PagingData<Station>> = stations.stations(list).cachedIn(viewModelScope)

    val state: StateFlow<StationListState> =
        combine(favourites.heartIds(), player.playingStationId(), ::StationListState)
            .stateForPage(viewModelScope, StationListState())
}
