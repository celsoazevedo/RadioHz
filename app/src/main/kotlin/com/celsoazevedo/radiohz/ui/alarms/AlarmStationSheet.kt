package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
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
import com.celsoazevedo.radiohz.ui.components.LoadingState
import com.celsoazevedo.radiohz.ui.components.NameSearch
import com.celsoazevedo.radiohz.ui.components.PrefetchLogos
import com.celsoazevedo.radiohz.ui.components.Sheet
import com.celsoazevedo.radiohz.ui.components.SheetHeader
import com.celsoazevedo.radiohz.ui.components.StationRow
import com.celsoazevedo.radiohz.ui.components.StationRowPlaceholder
import com.celsoazevedo.radiohz.ui.components.collectAsLazyPagingItemsWhileStarted
import com.celsoazevedo.radiohz.ui.components.couldNotLoadMore
import com.celsoazevedo.radiohz.ui.components.listState
import com.celsoazevedo.radiohz.ui.components.loaded
import com.celsoazevedo.radiohz.ui.format.namesHolding
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.stations.SearchFilters
import com.celsoazevedo.radiohz.ui.stations.searchFor
import com.celsoazevedo.radiohz.ui.theme.Dimens
import java.time.LocalTime

/**
 * The sheet that chooses the station of the alarm [asked] about (docs/features/alarms.md), a new
 * one or one there is, named by its time: a search bar, then the favourites and the stations the
 * user added, those whose names hold what is typed, and, once enough is typed, what the directories
 * find, as one group of radio buttons with the alarm's station chosen. A tap chooses and closes the
 * sheet: [onChosen] gets the station's ID once it has slid away, or [onDismiss] is called when it
 * was closed without a choice. Nothing plays. It takes the sheet's whole height, so that nothing
 * moves as the keyboard rises or the stations change.
 */
@Composable
fun AlarmStationSheet(
    model: AlarmStationViewModel,
    asked: AskedFor,
    onChosen: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val time = rememberTimeFormats().time(LocalTime.of(asked.hour, asked.minute))
    val title = stringResource(R.string.alarms_station_for, time)
    var tapped by remember { mutableStateOf<String?>(null) }
    // However it closes, a station tapped before is the choice.
    val close = { tapped?.let(onChosen) ?: onDismiss() }
    Sheet(title, onDismissRequest = close) { hide ->
        SheetHeader(
            title = title,
            icon = R.drawable.ic_close,
            iconLabel = stringResource(R.string.stations_close),
            onIconClick = hide,
        )
        NameSearch(stringResource(R.string.stations_search), Modifier.fillMaxSize()) { query ->
            LaunchedEffect(query) { model.onTextChange(query) }
            Stations(state, query, model, tapped ?: asked.stationId) { station ->
                // The sheet still takes taps as it slides away: the first one counts.
                if (tapped == null) {
                    tapped = station.id
                    hide()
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
    onChoose: (Station) -> Unit,
) {
    val allFavourites = state.favourites ?: return
    val favourites = remember(allFavourites, query) { allFavourites.holding(query) }
    val yours = remember(state.yourStations, query) { state.yourStations.holding(query) }
    val favouritesTitle = stringResource(R.string.tab_favourites)
    val yoursTitle = stringResource(R.string.sources_your_stations)
    // Typing goes on a while before a search starts: nothing is found or missing until then.
    val soon = !state.searching && searchFor(query.trim(), SearchFilters()) != null
    if (!state.searching && !soon && favourites.isEmpty() && yours.isEmpty()) {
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
    // What is above the results: each row's station, and null for each heading.
    val above =
        remember(favourites, yours) {
            listOf(favourites, yours).filter { it.isNotEmpty() }.flatMap { listOf(null) + it } +
                null
        }
    if (state.searching) AskForRowsOnScreen(results, listState, above.size)
    val found = if (soon) ListState.Loading else results.listState
    PrefetchLogos(listState, Dimens.stationRowLogo) { index ->
        above.getOrNull(index) ?: (found as? ListState.Showing)?.items?.loaded(index - above.size)
    }
    val loadMore = results.couldNotLoadMore()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().selectableGroup(),
    ) {
        stations(favouritesTitle, favourites, chosen, onChoose)
        stations(yoursTitle, yours, chosen, onChoose)
        if (!state.searching && !soon) return@LazyColumn
        item(key = "results") {
            GroupHeader(stringResource(R.string.alarms_results))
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
                    val station = results[index]
                    if (station == null) StationRowPlaceholder(showSource = true, choice = true)
                    else ChoosableStation(station, chosen, onChoose)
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

/** A heading, [title], and [stations] under it; nothing while there are none. */
private fun LazyListScope.stations(
    title: String,
    stations: List<Station>,
    chosen: String?,
    onChoose: (Station) -> Unit,
) {
    if (stations.isEmpty()) return
    item(key = title) { GroupHeader(title) }
    items(stations, key = { "$title ${it.id}" }) { ChoosableStation(it, chosen, onChoose) }
}

/** A station that a tap chooses, a radio button, on while it is the one [chosen]. */
@Composable
private fun ChoosableStation(station: Station, chosen: String?, onChoose: (Station) -> Unit) {
    StationRow(
        station = station,
        isFavourite = null,
        onClick = { onChoose(station) },
        onFavouriteClick = {},
        showSource = true,
        chosen = station.id == chosen,
    )
}
