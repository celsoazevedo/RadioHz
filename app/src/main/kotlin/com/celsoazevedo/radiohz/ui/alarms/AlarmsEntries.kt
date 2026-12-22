package com.celsoazevedo.radiohz.ui.alarms

import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.celsoazevedo.radiohz.AppGraph
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator

/**
 * Registers the pages of alarms (docs/features/alarms.md): Alarms, Add alarm and Edit alarm, and
 * Choose a station, whose choice the form under it takes as it shows again.
 */
fun EntryProviderScope<NavKey>.alarmsEntries(graph: AppGraph, navigator: Navigator) {
    val choice = StationChoice()
    entry<Destination.Alarms> {
        val model = viewModel { AlarmsViewModel(graph.alarms, graph.alarmControls) }
        AlarmsScreen(model, navigator)
    }
    entry<Destination.AlarmForm> { key ->
        val model = viewModel {
            AlarmFormViewModel(
                key.alarmId,
                key.stationId,
                graph.alarms,
                graph.stations,
                graph.alarmControls,
                createSavedStateHandle(),
            )
        }
        AlarmFormScreen(model, key, choice, navigator)
    }
    entry<Destination.AlarmStation> { key ->
        val model = viewModel {
            AlarmStationViewModel(graph.stations, graph.ownStations, graph.favourites)
        }
        AlarmStationScreen(model, key, choice, navigator)
    }
}
