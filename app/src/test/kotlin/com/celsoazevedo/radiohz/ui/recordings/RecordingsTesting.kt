package com.celsoazevedo.radiohz.ui.recordings

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.lifecycle.viewmodel.compose.viewModel
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.LocalTabReselections
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.navigation.Tab
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Shows the Recordings tab's content as History shows it under its tab, from [graph]'s fakes, in
 * [style], with [snackbars] as the app's snackbar host. [player] stands in for the graph's, for a
 * test whose player calls fail. A recording's details open with [navigator]. [reselections] sends
 * the tabs tapped while their first page shows, as the frame does. [layout] is the window's, which
 * says whether the Now playing pane shows beside the tab.
 */
fun ComposeContentTestRule.showRecordings(
    graph: TestAppGraph,
    style: SchemeStyle = SchemeStyle.Light,
    player: RadioPlayer = graph.player,
    snackbars: SnackbarHostState = SnackbarHostState(),
    navigator: Navigator = RecordingNavigator(),
    reselections: Flow<Tab> = emptyFlow(),
    layout: WindowLayout = WindowLayout(),
) {
    showComponents(
        style = style,
        logos = graph.logoStore,
        snackbars = snackbars,
        player = graph.player,
    ) {
        CompositionLocalProvider(
            LocalTabReselections provides reselections,
            LocalWindowLayout provides layout,
        ) {
            RecordingsScreen(viewModel { RecordingsViewModel(graph.recordings, player) }, navigator)
        }
    }
}

/**
 * Shows the details page of the recording with [recordingId], as its entry does, from [graph]'s
 * fakes, in [style], with [snackbars] as the app's snackbar host; its file gives [audio]. [player]
 * stands in for the graph's, for a test whose player calls fail. The file is read on another
 * thread, which the rule does not wait for: [awaitRecordingDetails] does.
 */
fun ComposeContentTestRule.showRecordingDetails(
    graph: TestAppGraph,
    recordingId: Long = SampleData.recordingAac.id,
    navigator: Navigator = RecordingNavigator(),
    style: SchemeStyle = SchemeStyle.Light,
    player: RadioPlayer = graph.player,
    snackbars: SnackbarHostState = SnackbarHostState(),
    audio: AudioDetails? = AudioDetails(sampleRate = 44_100, channels = 2),
) {
    showComponents(
        style = style,
        logos = graph.logoStore,
        snackbars = snackbars,
        player = graph.player,
    ) {
        val model = viewModel {
            RecordingDetailsViewModel(recordingId, graph.recordings, player) { audio }
        }
        RecordingDetailsScreen(Destination.RecordingDetails(recordingId), model, navigator)
    }
}

/**
 * Waits until a recording's details show, with their sample rate and channels when [audio] is read
 * from the file, as the page reads them on another thread, and then for the screen to settle.
 */
fun ComposeContentTestRule.awaitRecordingDetails(audio: Boolean) {
    val last = if (audio) "Channels" else "File name"
    waitUntil(5_000) {
        onAllNodes(hasText(last), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }
    waitForIdle()
}
