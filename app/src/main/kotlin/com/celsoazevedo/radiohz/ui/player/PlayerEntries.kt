package com.celsoazevedo.radiohz.ui.player

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.celsoazevedo.radiohz.AppGraph
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator

/**
 * Registers Now playing as a page, for windows without the pane, and a station's details, which its
 * menu opens (docs/features/player.md).
 */
fun EntryProviderScope<NavKey>.playerEntries(graph: AppGraph, navigator: Navigator) {
    entry<Destination.NowPlaying>(metadata = NowPlayingTransitions) {
        val model = viewModel {
            NowPlayingViewModel(graph.player, graph.favourites, graph.settings)
        }
        NowPlayingScreen(model, navigator)
    }
    entry<Destination.StationDetails> { key ->
        val model = viewModel {
            StationDetailsViewModel(key.stationId, graph.stations, graph.stationEdits)
        }
        StationDetailsScreen(key, model, navigator)
    }
}

/**
 * The Now playing pane that the app frame keeps open on the right of expanded windows that are not
 * short. It is part of the frame, not a destination, so its view model lives in the frame's store,
 * the activity's.
 */
@Composable
fun NowPlayingPane(graph: AppGraph, navigator: Navigator) {
    val model = viewModel { NowPlayingViewModel(graph.player, graph.favourites, graph.settings) }
    NowPlayingPaneContent(model, navigator)
}
