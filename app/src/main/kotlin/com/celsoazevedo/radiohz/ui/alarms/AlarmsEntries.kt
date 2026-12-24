package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.celsoazevedo.radiohz.AppGraph
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator

/**
 * Registers the pages of alarms (docs/features/alarms.md): Alarms, and the same page for Set alarm.
 */
fun EntryProviderScope<NavKey>.alarmsEntries(graph: AppGraph, navigator: Navigator) {
    entry<Destination.Alarms> { key ->
        val model = viewModel {
            AlarmsViewModel(
                graph.alarms,
                graph.alarmControls,
                graph.stations,
                graph.settings,
                createSavedStateHandle(),
            )
        }
        AlarmsScreen(model, stationChoices(graph), key, navigator)
    }
    entry<Destination.SetAlarm> { key ->
        val model = viewModel {
            AlarmsViewModel(
                graph.alarms,
                graph.alarmControls,
                graph.stations,
                graph.settings,
                createSavedStateHandle(),
                key.stationId,
            )
        }
        // Set alarm again for the same station, as from Now playing opened over the page.
        val reopened = remember(key) { navigator.reopened(key) }
        LaunchedEffect(reopened) { reopened.collect { model.add(again = true) } }
        AlarmsScreen(model, stationChoices(graph), key, navigator)
    }
}

/** What the page's sheet of stations shows. */
@Composable
private fun stationChoices(graph: AppGraph): AlarmStationViewModel = viewModel {
    AlarmStationViewModel(graph.stations, graph.ownStations, graph.favourites)
}
