package com.celsoazevedo.radiohz.ui.alarms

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
 * Registers the pages of alarms (docs/features/alarms.md): Alarms, the same page for Set alarm, and
 * Choose a station, whose choice the page under it takes as it shows again.
 */
fun EntryProviderScope<NavKey>.alarmsEntries(graph: AppGraph, navigator: Navigator) {
    val choice = StationChoice()
    entry<Destination.Alarms> { key ->
        val model = viewModel {
            AlarmsViewModel(graph.alarms, graph.alarmControls, createSavedStateHandle())
        }
        AlarmsScreen(model, key, choice, navigator)
    }
    entry<Destination.SetAlarm> { key ->
        val model = viewModel {
            AlarmsViewModel(
                graph.alarms,
                graph.alarmControls,
                createSavedStateHandle(),
                key.stationId,
            )
        }
        // Set alarm again for the same station, as from Now playing opened over the page.
        val reopened = remember(key) { navigator.reopened(key) }
        LaunchedEffect(reopened) { reopened.collect { model.add(again = true) } }
        AlarmsScreen(model, key, choice, navigator)
    }
    entry<Destination.AlarmStation> { key ->
        val model = viewModel {
            AlarmStationViewModel(graph.stations, graph.ownStations, graph.favourites)
        }
        AlarmStationScreen(model, key, choice, navigator)
    }
}
