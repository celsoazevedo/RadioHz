package com.celsoazevedo.radiohz.ui.favourites

import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.celsoazevedo.radiohz.AppGraph
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator

/** Registers the Favourites feature's destination (docs/features/favourites.md). */
fun EntryProviderScope<NavKey>.favouritesEntries(graph: AppGraph, navigator: Navigator) {
    entry<Destination.Favourites> {
        val model = viewModel {
            FavouritesViewModel(
                graph.favourites,
                graph.settings,
                graph.player,
                createSavedStateHandle(),
            )
        }
        FavouritesScreen(model, navigator)
    }
}
