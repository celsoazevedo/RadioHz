package com.celsoazevedo.radiohz.ui.stations

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.ui.components.CountrySearch
import com.celsoazevedo.radiohz.ui.components.GroupItem
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.withoutBottom
import com.celsoazevedo.radiohz.ui.format.flag
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator

/**
 * Stations › Genres (docs/features/stations.md, genres): every genre of the app's list, in its
 * order, in one group, in the columns of a [StationGrid]; each opens its full list.
 */
@Composable
fun GenresScreen(navigator: Navigator) {
    SubPage(Destination.Genres, stringResource(R.string.stations_genres), navigator::back) { padding
        ->
        val genres = Genre.entries
        StationGrid(Modifier.fillMaxSize().padding(padding.withoutBottom())) {
            itemsIndexed(genres, key = { _, genre -> genre.tag }) { index, genre ->
                GroupItem(stationPlace(index, genres.size)) {
                    val beside = stationBeside(index, genres.size)?.let(genres::get)
                    ListRow(
                        headline = stringResource(genre.label),
                        beside = beside?.let { stringResource(it.label) },
                        onClick = { navigator.navigate(Destination.StationList(genre.list)) },
                    )
                }
            }
        }
    }
}

/**
 * Stations › Countries (docs/features/stations.md, countries): the search bar, then every country
 * of [countries], the phone's, each with its flag, named in the phone's language and sorted by that
 * name, in one group, in the columns of a [StationGrid]; each opens its "Popular in" list. Text in
 * the bar shows only the countries whose names hold it, as Settings › Country does.
 */
@Composable
fun CountriesScreen(
    countries: List<Country>,
    navigator: Navigator,
) {
    SubPage(Destination.Countries, stringResource(R.string.stations_countries), navigator::back) {
        padding ->
        CountrySearch(
            countries,
            padding.calculateBottomPadding(),
            Modifier.fillMaxSize().padding(padding.withoutBottom()),
        ) { _, shown ->
            CountryRows(shown) {
                navigator.navigate(Destination.StationList(ListKey.PopularInCountry(it)))
            }
        }
    }
}

/**
 * The [countries], each with its name, as rows of one group, each with its flag; a tap calls
 * [onOpen] with its country.
 */
@Composable
private fun CountryRows(
    countries: List<Pair<Country, String>>,
    onOpen: (Country) -> Unit,
) {
    StationGrid(Modifier.fillMaxSize()) {
        itemsIndexed(countries, key = { _, (country, _) -> country.code }) { index, (country, name)
            ->
            GroupItem(stationPlace(index, countries.size)) {
                ListRow(
                    headline = name,
                    beside = stationBeside(index, countries.size)?.let { countries[it].second },
                    leading = {
                        Text(
                            flag(country),
                            Modifier.clearAndSetSemantics {},
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    onClick = { onOpen(country) },
                )
            }
        }
    }
}
