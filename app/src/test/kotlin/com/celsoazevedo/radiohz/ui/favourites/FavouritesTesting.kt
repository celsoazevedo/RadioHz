package com.celsoazevedo.radiohz.ui.favourites

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.lifecycle.viewmodel.compose.viewModel
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.components.AppMenuActions
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.RecordedMenuActions
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.navigation.LocalSelectTab
import com.celsoazevedo.radiohz.ui.navigation.LocalTabReselections
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.navigation.Tab
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import java.time.Duration
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Shows the Favourites page as its entry does, over [graph]'s fakes, framed as the app frame would
 * frame it, in [layout]. [favourites] replaces the graph's favourites, for a test that counts or
 * fails writes; [selectTab] is given each tab the page chooses, as the frame's choice is; and
 * [reselections] sends the tabs tapped while their first page shows, as the frame does. The page
 * opens pages, as Edit station, with [navigator].
 */
fun ComposeContentTestRule.showFavourites(
    graph: TestAppGraph,
    layout: WindowLayout = WindowLayout(),
    style: SchemeStyle = SchemeStyle.Light,
    snackbars: SnackbarHostState = SnackbarHostState(),
    menu: AppMenuActions = RecordedMenuActions().actions,
    favourites: FavouriteRepository = graph.favourites,
    selectTab: (Tab) -> Unit = {},
    reselections: Flow<Tab> = emptyFlow(),
    navigator: Navigator = RecordingNavigator(),
) {
    showComponents(style, graph.logoStore, menu, snackbars, graph.player, favourites) {
        CompositionLocalProvider(
            LocalWindowLayout provides layout,
            LocalSelectTab provides selectTab,
            LocalTabReselections provides reselections,
        ) {
            val model = viewModel { FavouritesViewModel(favourites, graph.settings, graph.player) }
            FavouritesScreen(model, navigator)
        }
    }
}

/**
 * A favourite's row or tile, which reads as one item named after its station: one a tap acts on,
 * or, in reorder mode, where a tap does nothing, one that offers screen readers its moves.
 */
fun favourite(station: Station) =
    hasText(station.name) and
        (hasClickAction() or SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))

/** The labels of the screen-reader actions [station]'s row or tile offers. */
fun ComposeTestRule.customActionsOf(station: Station): List<String> =
    onNode(favourite(station))
        .fetchSemanticsNode()
        .config
        .getOrNull(SemanticsActions.CustomActions)
        ?.map { it.label }
        .orEmpty()

/** Runs the screen-reader action labelled [label] on [station]'s row or tile. */
fun ComposeTestRule.performCustomAction(station: Station, label: String) {
    val actions =
        onNode(favourite(station)).fetchSemanticsNode().config[SemanticsActions.CustomActions]
    runOnUiThread { actions.first { it.label == label }.action() }
    waitForIdle()
}

/** This graph's favourites, each move also noted in [moves]. */
fun TestAppGraph.countingMoves(moves: MutableList<Pair<String, Int>>): FavouriteRepository {
    val favourites = favourites
    return object : FavouriteRepository by favourites {
        override suspend fun move(stationId: String, toIndex: Int, sort: FavouritesSort) {
            moves += stationId to toIndex
            favourites.move(stationId, toIndex, sort)
        }
    }
}

/** [count] favourites named "Station 0001" and so on, in that order, none of them played. */
fun manyFavourites(count: Int): List<Favourite> =
    List(count) { index ->
        val number = index + 1
        val station =
            SampleData.harbourJazz.copy(
                id = "0a1b2c3d-0000-4000-9000-%012d".format(Locale.ROOT, number),
                name = "Station %04d".format(number),
                favicon = "",
            )
        Favourite(station, index, SampleData.NOW.minus(Duration.ofMinutes(number.toLong())), null)
    }
