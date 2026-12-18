package com.celsoazevedo.radiohz.ui.recordings

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.celsoazevedo.radiohz.AppGraph
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator

/**
 * The content of History › Recordings (docs/features/recordings.md). Recordings is a tab inside the
 * History screen, not a destination of its own; the History screen shows this under its tabs, in
 * its content area and within its insets. Created here, inside the History entry, the view model
 * lives in that entry's view model store. A recording's menu opens its details with [navigator].
 */
@Composable
fun RecordingsTab(graph: AppGraph, navigator: Navigator) {
    val model = viewModel { RecordingsViewModel(graph.recordings, graph.player) }
    RecordingsScreen(model, navigator)
}

/** Registers a recording's details page, which History registers with its own. */
fun EntryProviderScope<NavKey>.recordingEntries(graph: AppGraph, navigator: Navigator) {
    entry<Destination.RecordingDetails> { key ->
        val context = LocalContext.current.applicationContext
        val model = viewModel {
            RecordingDetailsViewModel(key.recordingId, graph.recordings, graph.player) {
                readAudio(context, it)
            }
        }
        RecordingDetailsScreen(key, model, navigator)
    }
}
