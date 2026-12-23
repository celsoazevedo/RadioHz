package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.itemKey
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.ui.components.AskForRowsOnScreen
import com.celsoazevedo.radiohz.ui.components.CouldNotLoadMore
import com.celsoazevedo.radiohz.ui.components.EmptyState
import com.celsoazevedo.radiohz.ui.components.ErrorState
import com.celsoazevedo.radiohz.ui.components.GroupHeader
import com.celsoazevedo.radiohz.ui.components.GroupItem
import com.celsoazevedo.radiohz.ui.components.GroupPlace
import com.celsoazevedo.radiohz.ui.components.LoadingState
import com.celsoazevedo.radiohz.ui.components.NameSearch
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.StationRow
import com.celsoazevedo.radiohz.ui.components.StationRowPlaceholder
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.collectAsLazyPagingItemsWhileStarted
import com.celsoazevedo.radiohz.ui.components.couldNotLoadMore
import com.celsoazevedo.radiohz.ui.components.listState
import com.celsoazevedo.radiohz.ui.components.withoutBottom
import com.celsoazevedo.radiohz.ui.format.namesHolding
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.LocalPagePlace
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * The station chosen on Choose a station, held between it and the page of alarms it was opened
 * from, which takes it as it shows again. A page under another is not on screen, so it cannot be
 * told at once.
 */
class StationChoice {
    var stationId by mutableStateOf<String?>(null)
}

/**
 * Choose a station (docs/features/alarms.md), from an alarm's station, or for a new alarm: a search
 * bar, then the favourites and the stations the user added, those whose names hold what is typed,
 * and, once enough is typed, what the directories find. The station of [destination] is ticked. A
 * tap chooses, goes back and plays nothing.
 */
@Composable
fun AlarmStationScreen(
    model: AlarmStationViewModel,
    destination: Destination.AlarmStation,
    choice: StationChoice,
    navigator: Navigator,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val place = LocalPagePlace.current
    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)
    SubPage(
        destination,
        stringResource(R.string.alarms_choose_station),
        navigator::back,
    ) { padding ->
        NameSearch(
            stringResource(R.string.stations_search),
            Modifier.fillMaxSize().padding(padding.withoutBottom()),
        ) { query ->
            LaunchedEffect(query) { model.onTextChange(query) }
            Stations(state, query, model, destination.stationId, padding) { station ->
                model.choose(station) {
                    // A page still takes taps as it leaves: a second one would close the page under
                    // it.
                    if (place.onTop) {
                        choice.stationId = it
                        navigator.back()
                    }
                }
            }
        }
    }
}

@Composable
private fun Stations(
    state: AlarmStationState,
    query: String,
    model: AlarmStationViewModel,
    chosen: String?,
    padding: PaddingValues,
    onChoose: (Station) -> Unit,
) {
    val allFavourites = state.favourites ?: return
    val favourites = remember(allFavourites, query) { allFavourites.holding(query) }
    val yours = remember(state.yourStations, query) { state.yourStations.holding(query) }
    val favouritesTitle = stringResource(R.string.tab_favourites)
    val yoursTitle = stringResource(R.string.sources_your_stations)
    if (!state.searching && favourites.isEmpty() && yours.isEmpty()) {
        val none = query.isBlank()
        EmptyState(
            stringResource(if (none) R.string.favourites_empty else R.string.stations_empty),
            Modifier.fillMaxSize(),
            detail = if (none) stringResource(R.string.alarms_search_hint) else null,
        )
        return
    }
    val results = model.results.collectAsLazyPagingItemsWhileStarted()
    val listState = rememberLazyListState()
    // The headings and the rows above the results.
    val before = listOf(favourites, yours).sumOf { if (it.isEmpty()) 0 else it.size + 1 } + 1
    if (state.searching) AskForRowsOnScreen(results, listState, before)
    val found = results.listState
    val loadMore = results.couldNotLoadMore()
    LazyColumn(
        state = listState,
        contentPadding =
            PaddingValues(bottom = padding.calculateBottomPadding() + Dimens.groupsEnd),
        modifier = Modifier.fillMaxSize(),
    ) {
        stations(favouritesTitle, favourites, chosen, onChoose)
        stations(yoursTitle, yours, chosen, onChoose)
        if (!state.searching) return@LazyColumn
        item(key = "results") {
            GroupHeader(stringResource(R.string.alarms_results), overGroup = true)
        }
        when (found) {
            ListState.Loading -> item(key = "state") { LoadingState(ResultsState) }
            ListState.Empty ->
                item(key = "state") {
                    EmptyState(stringResource(R.string.stations_empty), ResultsState)
                }
            ListState.Error ->
                item(key = "state") {
                    ErrorState(
                        stringResource(R.string.stations_error),
                        results::retry,
                        ResultsState,
                    )
                }
            is ListState.Showing -> {
                items(
                    count = results.itemCount,
                    key = results.itemKey { "found ${it.id}" },
                ) { index ->
                    GroupItem(GroupPlace.of(index, results.itemCount)) {
                        val station = results[index]
                        if (station == null) StationRowPlaceholder(showSource = true)
                        else ChoosableStation(station, chosen, onChoose)
                    }
                }
                if (loadMore != null) {
                    item(key = "more") { CouldNotLoadMore(loadMore, results::retry) }
                }
            }
        }
    }
}

/** The room of the results' state, under what is listed over it. */
private val ResultsState = Modifier.fillMaxWidth().padding(vertical = 24.dp)

/** Those of the stations whose names hold [query], or all while nothing is typed. */
private fun List<Station>.holding(query: String): List<Station> =
    namesHolding(map { it to it.name }, query).map { it.first }

/** A heading, [title], and [stations] as one group; nothing while there are none. */
private fun LazyListScope.stations(
    title: String,
    stations: List<Station>,
    chosen: String?,
    onChoose: (Station) -> Unit,
) {
    if (stations.isEmpty()) return
    item(key = title) { GroupHeader(title, overGroup = true) }
    items(stations.size, key = { "$title ${stations[it].id}" }) { index ->
        GroupItem(GroupPlace.of(index, stations.size)) {
            ChoosableStation(stations[index], chosen, onChoose)
        }
    }
}

/** A station that a tap chooses, ticked while it is the one [chosen]. */
@Composable
private fun ChoosableStation(station: Station, chosen: String?, onChoose: (Station) -> Unit) {
    StationRow(
        station = station,
        isFavourite = null,
        onClick = { onChoose(station) },
        onFavouriteClick = {},
        onClickLabel = stringResource(R.string.alarms_choose),
        ticked = if (station.id == chosen) true else null,
        showSource = true,
    )
}
