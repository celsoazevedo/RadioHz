package com.celsoazevedo.radiohz.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.isStorageFailure
import com.celsoazevedo.radiohz.data.model.RadioBrowserDetails
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.ui.components.stateForPage
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * What a station's details page shows (docs/features/player.md, station details): the [station] as
 * the phone stores it, null until it is read or when it cannot be, and the [details] only
 * radio-browser's record has, null until they arrive or when they cannot be had.
 */
data class StationDetailsState(
    val station: Station? = null,
    val details: RadioBrowserDetails? = null,
)

/**
 * The logic of the details page of the station with [stationId]: the stored station, read as it
 * changes, and, for one of radio-browser's stations, its full record, asked for once as the page
 * opens and kept with the page, never stored. A failure of either leaves the other.
 */
class StationDetailsViewModel(stationId: String, stations: StationRepository) : ViewModel() {
    private val details = MutableStateFlow<RadioBrowserDetails?>(null)

    val state: StateFlow<StationDetailsState> =
        combine(
                stations.station(stationId).catch {
                    if (!isStorageFailure(it)) throw it
                    emit(null)
                },
                details,
                ::StationDetailsState,
            )
            .stateForPage(viewModelScope, StationDetailsState())

    init {
        viewModelScope.launch {
            details.value =
                try {
                    stations.radioBrowserDetails(stationId)
                } catch (e: Exception) {
                    // Whether it is radio-browser's is read from the database, which may fail.
                    if (e is CancellationException || !isStorageFailure(e)) throw e
                    null
                }
        }
    }
}
