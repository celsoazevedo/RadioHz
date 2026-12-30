package com.celsoazevedo.radiohz.ui.stations

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.components.ListStateContent
import com.celsoazevedo.radiohz.ui.components.PrefetchLogos
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.withoutBottom
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.navigation.editStationPage
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * Stations › Your stations (docs/features/stations.md): its title with Back, then every station the
 * user added, by name, in one group, in two columns from medium width, as a full list shows its
 * stations. A row's menu's Edit station opens the station's form.
 */
@Composable
fun YourStationsScreen(model: YourStationsViewModel, navigator: Navigator) {
    val state by model.state.collectAsStateWithLifecycle()
    val title = stringResource(R.string.sources_your_stations)
    // Kept with the page, so that it comes back at its place, whatever the list's state was.
    val grid = rememberLazyGridState()
    SubPage(Destination.YourStations, title, navigator::back) { contentPadding ->
        ListStateContent(
            state = state.stations,
            emptyText = stringResource(R.string.stations_empty),
            errorText = stringResource(R.string.sources_error),
            onRetry = model::retry,
            modifier = Modifier.padding(contentPadding.withoutBottom()).fillMaxSize(),
        ) { stations ->
            PrefetchLogos(grid, Dimens.stationRowLogo, stations::getOrNull)
            StationGrid(Modifier.fillMaxSize(), grid) {
                sectionStations(
                    Destination.YourStations,
                    stations,
                    state.favouriteIds,
                    state.playingStationId,
                    onEdit = { navigator.navigate(editStationPage(it)) },
                    onSetAlarm = { navigator.navigate(Destination.SetAlarm(it.id)) },
                )
            }
        }
    }
}
