package com.celsoazevedo.radiohz.ui.stations

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.collectAsLazyPagingItemsWhileStarted
import com.celsoazevedo.radiohz.ui.components.withoutBottom
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.navigation.editStationPage

/**
 * A section's or chip's full list (docs/features/stations.md): its title with Back, then its
 * stations a page at a time, in two columns from medium width.
 */
@Composable
fun StationListScreen(
    model: StationListViewModel,
    list: ListKey,
    navigator: Navigator,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val items = model.stations.collectAsLazyPagingItemsWhileStarted()
    SubPage(Destination.StationList(list), listTitle(list), navigator::back) { contentPadding ->
        PagedStations(
            items = items,
            favouriteIds = state.favouriteIds,
            playingStationId = state.playingStationId,
            // A full list holds no entry of the Icecast directory, to copy first.
            onEdit = { navigator.navigate(editStationPage(it)) },
            onSetAlarm = { navigator.navigate(Destination.SetAlarm(it.id)) },
            modifier = Modifier.padding(contentPadding.withoutBottom()),
        )
    }
}
