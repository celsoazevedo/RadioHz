package com.celsoazevedo.radiohz.ui.stations

import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.celsoazevedo.radiohz.AppGraph
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator

/**
 * Registers the Stations feature's destinations (docs/features/stations.md): the Stations page, its
 * Genres, Countries and Your stations pages, and a full list. Each page is tagged with its key,
 * which the frame's tests find it by.
 */
fun EntryProviderScope<NavKey>.stationsEntries(graph: AppGraph, navigator: Navigator) {
    entry<Destination.Stations> { key ->
        val model = viewModel {
            StationsViewModel(
                graph.stations,
                graph.ownStations,
                graph.references,
                graph.favourites,
                graph.settings,
                graph.player,
                createSavedStateHandle(),
            )
        }
        StationsScreen(model, navigator, Modifier.testTag(key.toString()))
    }
    entry<Destination.Genres> { GenresScreen(navigator) }
    entry<Destination.Countries> {
        val countries = remember { graph.references.countries() }
        CountriesScreen(countries, navigator)
    }
    entry<Destination.YourStations> {
        val model = viewModel {
            YourStationsViewModel(graph.ownStations, graph.favourites, graph.player)
        }
        YourStationsScreen(model, navigator)
    }
    entry<Destination.StationList> { key ->
        val model = viewModel {
            StationListViewModel(key.list, graph.stations, graph.favourites, graph.player)
        }
        StationListScreen(model, key.list, navigator)
    }
}
