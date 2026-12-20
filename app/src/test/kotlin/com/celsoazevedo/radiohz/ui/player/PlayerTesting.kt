package com.celsoazevedo.radiohz.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.celsoazevedo.radiohz.data.FakeStationRepository
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.components.AppMenuActions
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.RecordedMenuActions
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Features
import com.celsoazevedo.radiohz.ui.navigation.LocalFeatures
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle

/**
 * Shows Now playing as the frame would, from [graph]'s fakes: as a page in [layout], or, with
 * [pane], in a container drawn as the frame draws the expanded pane's. [favourites] stands in for
 * the graph's, for a test whose writes fail. [features] are the History and Recording switches the
 * frame would give.
 */
fun ComposeContentTestRule.showNowPlaying(
    graph: TestAppGraph,
    navigator: Navigator = RecordingNavigator(),
    layout: WindowLayout = WindowLayout(),
    pane: Boolean = false,
    style: SchemeStyle = SchemeStyle.Light,
    menu: AppMenuActions = RecordedMenuActions().actions,
    favourites: FavouriteRepository = graph.favourites,
    features: Features = Features(),
) {
    showComponents(
        style = style,
        logos = graph.logoStore,
        menu = menu,
        player = graph.player,
        favourites = favourites,
    ) {
        CompositionLocalProvider(
            LocalWindowLayout provides layout,
            LocalFeatures provides features,
        ) {
            val model = viewModel { NowPlayingViewModel(graph.player, favourites, graph.settings) }
            if (pane) {
                Box(Modifier.padding(8.dp)) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.extraLarge,
                        modifier = Modifier.fillMaxHeight().width(384.dp),
                    ) {
                        NowPlayingPaneContent(model, navigator)
                    }
                }
            } else {
                NowPlayingScreen(model, navigator)
            }
        }
    }
}

/**
 * Shows the details page of the station with [stationId], as its entry does, from [graph]'s fakes:
 * their stored station, with its edit in [TestAppGraph.stationEdits], and, by
 * [FakeStationRepository.details], radio-browser's record.
 */
fun ComposeContentTestRule.showStationDetails(
    graph: TestAppGraph,
    stationId: String = SampleData.harbourJazz.id,
    navigator: Navigator = RecordingNavigator(),
    style: SchemeStyle = SchemeStyle.Light,
) {
    showComponents(style = style, logos = graph.logoStore, player = graph.player) {
        val model = viewModel {
            StationDetailsViewModel(stationId, graph.stations, graph.stationEdits)
        }
        StationDetailsScreen(Destination.StationDetails(stationId), model, navigator)
    }
}
