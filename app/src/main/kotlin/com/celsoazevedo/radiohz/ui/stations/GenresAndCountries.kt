package com.celsoazevedo.radiohz.ui.stations

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.ui.components.CountrySearch
import com.celsoazevedo.radiohz.ui.components.GroupItem
import com.celsoazevedo.radiohz.ui.components.GroupPlace
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.withoutBottom
import com.celsoazevedo.radiohz.ui.format.flag
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator

/**
 * Stations › Genres (docs/features/stations.md, genres): every genre of the app's list, in its
 * order, in one group; each opens its full list.
 */
@Composable
fun GenresScreen(navigator: Navigator) {
    SubPage(Destination.Genres, stringResource(R.string.stations_genres), navigator::back) { padding
        ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding.withoutBottom()),
            contentPadding = PaddingValues(bottom = padding.calculateBottomPadding()),
        ) {
            itemsIndexed(Genre.entries, key = { _, genre -> genre.tag }) { index, genre ->
                GroupItem(GroupPlace.of(index, Genre.entries.size)) {
                    ListRow(
                        headline = stringResource(genre.label),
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
 * name, in one group; each opens its "Popular in" list. Text in the bar shows only the countries
 * whose names hold it, as Settings › Country does.
 */
@Composable
fun CountriesScreen(
    countries: List<Country>,
    navigator: Navigator,
) {
    SubPage(Destination.Countries, stringResource(R.string.stations_countries), navigator::back) {
        padding ->
        val bottom = padding.calculateBottomPadding()
        CountrySearch(
            countries,
            bottom,
            Modifier.fillMaxSize().padding(padding.withoutBottom()),
        ) { _, shown ->
            CountryRows(shown, bottom) {
                navigator.navigate(Destination.StationList(ListKey.PopularInCountry(it)))
            }
        }
    }
}

/**
 * The [countries], each with its name, as rows of one group, each with its flag; a tap calls
 * [onOpen] with its country. The list ends [bottom] clear of the system bars.
 */
@Composable
private fun CountryRows(
    countries: List<Pair<Country, String>>,
    bottom: Dp,
    onOpen: (Country) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom)) {
        itemsIndexed(countries, key = { _, (country, _) -> country.code }) { index, (country, name)
            ->
            GroupItem(GroupPlace.of(index, countries.size)) {
                ListRow(
                    headline = name,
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
