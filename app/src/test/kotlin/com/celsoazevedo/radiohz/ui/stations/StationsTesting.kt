package com.celsoazevedo.radiohz.ui.stations

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.ProvideFailedLogos
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle

/**
 * Shows the Stations page as the frame would, with [graph]'s fakes (its favourites replaced by
 * [favourites] when given), in [layout] and [style], remembering the logos that failed on it.
 */
fun ComposeContentTestRule.showStations(
    graph: TestAppGraph,
    navigator: Navigator = RecordingNavigator(),
    layout: WindowLayout = WindowLayout(),
    style: SchemeStyle = SchemeStyle.Light,
    favourites: FavouriteRepository = graph.favourites,
) {
    val model =
        StationsViewModel(
            graph.stations,
            graph.ownStations,
            graph.references,
            favourites,
            graph.settings,
            graph.player,
            SavedStateHandle(),
        )
    showComponents(
        style = style,
        player = graph.player,
        logos = graph.logoStore,
        favourites = favourites,
    ) {
        CompositionLocalProvider(LocalWindowLayout provides layout) {
            ProvideFailedLogos { StationsScreen(model, navigator) }
        }
    }
}

/**
 * Shows [list]'s full list as the frame would, with [graph]'s fakes, in [layout] and [style],
 * remembering the logos that failed on it.
 */
fun ComposeContentTestRule.showStationList(
    graph: TestAppGraph,
    list: ListKey,
    navigator: Navigator = RecordingNavigator(),
    layout: WindowLayout = WindowLayout(),
    style: SchemeStyle = SchemeStyle.Light,
    favourites: FavouriteRepository = graph.favourites,
) {
    val model = StationListViewModel(list, graph.stations, favourites, graph.player)
    showComponents(
        style = style,
        player = graph.player,
        logos = graph.logoStore,
        favourites = favourites,
    ) {
        CompositionLocalProvider(LocalWindowLayout provides layout) {
            ProvideFailedLogos { StationListScreen(model, list, navigator) }
        }
    }
}

/**
 * Shows Stations › Your stations as the frame would, with [graph]'s fakes, in [layout] and [style],
 * remembering the logos that failed on it.
 */
fun ComposeContentTestRule.showYourStations(
    graph: TestAppGraph,
    navigator: Navigator = RecordingNavigator(),
    layout: WindowLayout = WindowLayout(),
    style: SchemeStyle = SchemeStyle.Light,
) {
    val model = YourStationsViewModel(graph.ownStations, graph.favourites, graph.player)
    showComponents(
        style = style,
        player = graph.player,
        logos = graph.logoStore,
        favourites = graph.favourites,
    ) {
        CompositionLocalProvider(LocalWindowLayout provides layout) {
            ProvideFailedLogos { YourStationsScreen(model, navigator) }
        }
    }
}

/** Shows Stations › Genres as the frame would, in [layout] and [style]. */
fun ComposeContentTestRule.showGenres(
    navigator: Navigator = RecordingNavigator(),
    style: SchemeStyle = SchemeStyle.Light,
    layout: WindowLayout = WindowLayout(),
) {
    showComponents(style = style) {
        CompositionLocalProvider(LocalWindowLayout provides layout) { GenresScreen(navigator) }
    }
}

/**
 * Shows Stations › Countries as the frame would, with [graph]'s countries, in [layout] and [style].
 */
fun ComposeContentTestRule.showCountries(
    graph: TestAppGraph,
    navigator: Navigator = RecordingNavigator(),
    style: SchemeStyle = SchemeStyle.Light,
    layout: WindowLayout = WindowLayout(),
) {
    showComponents(style = style) {
        CompositionLocalProvider(LocalWindowLayout provides layout) {
            CountriesScreen(graph.references.countries(), navigator)
        }
    }
}

/**
 * Waits for [text] to show. Paged lists load their first page while the test waits, so their states
 * and rows are awaited rather than asserted at once.
 */
fun ComposeContentTestRule.awaitText(text: String) =
    waitUntilExactlyOneExists(hasText(text), WAIT_MILLIS)

/** Waits for the station row of [name] to show; see [awaitText]. */
fun ComposeContentTestRule.awaitRow(name: String) =
    waitUntilExactlyOneExists(hasClickAction() and hasText(name), WAIT_MILLIS)

private const val WAIT_MILLIS = 5_000L

/** A heading: the page title, a section header, the title of a page of the filters. */
fun ComposeContentTestRule.header(title: String) = onNode(isHeading() and hasText(title))

/** A shortcut on the home page, a button named by its genre or country: "Jazz", "Portugal". */
fun ComposeContentTestRule.shortcut(label: String) = onNode(hasText(label) and hasRole(Role.Button))

/** A station row, or any other row read as one clickable item, holding [text]. */
fun ComposeContentTestRule.row(text: String) = onNode(hasClickAction() and hasText(text))

/** A choice on a page of the filters, or a sort in the sort button's menu. */
fun ComposeContentTestRule.choice(label: String) =
    onNode(hasText(label) and hasRole(Role.RadioButton) and isSelectable())

/** The sort button over the search results, showing [sort]: "Popular" or "Name". */
fun ComposeContentTestRule.sortButton(sort: String) = onNodeWithContentDescription("Sort: $sort")

/** Orders the search results by [sort], from the sort button over them, which shows [current]. */
fun ComposeContentTestRule.sortBy(sort: String, current: String = "Popular") {
    sortButton(current).performClick()
    choice(sort).performClick()
}

fun hasRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

/** Scrolls the home page, a full list or the search results to what [matcher] matches. */
fun ComposeContentTestRule.scrollTo(matcher: SemanticsMatcher) =
    onNode(hasScrollToIndexAction() and !isChoices()).performScrollToNode(matcher)

/** Scrolls the open page of choices in the filters to [label]. */
fun ComposeContentTestRule.scrollChoicesTo(label: String) =
    onNode(hasScrollToIndexAction() and isChoices()).performScrollToNode(hasText(label))

private fun isChoices() = SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)

/** Types [text] in the search bar and submits it from the keyboard. */
fun ComposeContentTestRule.searchFor(text: String) {
    onNode(hasSetTextAction()).performTextInput(text)
    onNode(hasSetTextAction()).performImeAction()
}

/** Opens the filters, then the page of the filter called [filter], if given. */
fun ComposeContentTestRule.openFilters(filter: String? = null) {
    onNodeWithContentDescription("Filters").performClick()
    if (filter != null) row(filter).performClick()
}
