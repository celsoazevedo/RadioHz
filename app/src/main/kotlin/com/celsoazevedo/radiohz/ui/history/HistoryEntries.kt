package com.celsoazevedo.radiohz.ui.history

import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.celsoazevedo.radiohz.AppGraph
import com.celsoazevedo.radiohz.ui.components.DeleteHistoryViewModel
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.recordings.RecordingsTab
import com.celsoazevedo.radiohz.ui.recordings.recordingEntries

/**
 * Registers the History feature's destinations (docs/features/history.md). The History screen draws
 * the frame with its three tabs; under the Recordings tab it shows RecordingsTab from the
 * Recordings feature, whose recording details it registers too.
 */
fun EntryProviderScope<NavKey>.historyEntries(graph: AppGraph, navigator: Navigator) {
    entry<Destination.History> { key ->
        val model = viewModel {
            HistoryViewModel(graph.history, graph.stations, createSavedStateHandle(), key.stationId)
        }
        val deleteHistory = viewModel {
            DeleteHistoryViewModel(
                graph.history,
                graph.recordings,
                graph.player,
                createSavedStateHandle(),
            )
        }
        HistoryScreen(
            model = model,
            deleteHistory = deleteHistory,
            navigator = navigator,
            initialTab = key.tab,
            recordings = { RecordingsTab(graph, navigator) },
            // Tags the page with its key, which the frame's tests find it by.
            modifier = Modifier.testTag(key.toString()),
            reopened = remember(key) { navigator.reopened(key) },
        )
    }
    entry<Destination.Session> { key ->
        val model = viewModel { SessionViewModel(graph.history, key.sessionId) }
        SessionScreen(model, navigator)
    }
    recordingEntries(graph, navigator)
}
