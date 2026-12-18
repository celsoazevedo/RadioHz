package com.celsoazevedo.radiohz.ui.stations

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.answerRemoveQuestion
import com.celsoazevedo.radiohz.testing.assertRemoveQuestion
import com.celsoazevedo.radiohz.ui.components.ProvideFailedLogos
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.components.showComponents
import java.io.IOException
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * What a section's or chip's full list shows and does (docs/features/stations.md), state by state
 * and action by action, on a phone. StationsAccessibilityTest checks the accessibility of each
 * state.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp")
class StationListScreenTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()
    private val navigator = RecordingNavigator()
    private val jazz = ListKey.Genre("jazz")

    private fun show(list: ListKey = jazz, layout: WindowLayout = WindowLayout()) =
        compose.showStationList(graph, list, navigator, layout)

    @Test
    fun theTitleNamesTheListAndBackReturns() {
        show()

        compose.header("Jazz").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf<Any>(RecordingNavigator.BACK), navigator.calls)
    }

    @Test
    fun eachListIsNamedAsItsSectionOrChip() {
        show(ListKey.PopularInCountry(Country("PT")))

        compose.header("Popular in Portugal").assertExists()
    }

    @Test
    fun popularWorldwideShowsItsStations() {
        show(ListKey.PopularWorldwide)

        compose.header("Popular worldwide").assertExists()
        compose.awaitRow("Harbour Jazz")
        compose.row("Meadow Talk").assertExists()
    }

    /**
     * docs/features/stations.md, station row: outside the search results a saved station, an
     * Icecast copy or the user's own, has no label.
     */
    @Test
    fun aSavedStationHasNoLabelInAFullList() {
        val copy = SampleData.harbourJazz.copy(source = StationSource.Icecast)
        val mine = SampleData.meadowTalk.copy(source = StationSource.Own)
        graph.stations.setList(jazz, ListState.Showing(listOf(copy, mine)))
        show()

        compose.awaitRow("Harbour Jazz")
        compose.row("Harbour Jazz").assert(hasText("Bristol · jazz · swing"))
        compose.row("Meadow Talk").assertExists()
        compose.onNodeWithText("Icecast", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Your station", substring = true).assertDoesNotExist()
    }

    @Test
    fun aGenreNoLongerInTheListIsNamedByItsTag() {
        show(ListKey.Genre("bebop"))

        compose.header("bebop").assertExists()
    }

    @Test
    fun loadingShowsTheLoadingIndicator() {
        show()

        compose.onNodeWithContentDescription("Loading").assertExists()
    }

    @Test
    fun anEmptyListSaysSo() {
        graph.stations.setList(jazz, ListState.Empty)
        show()

        compose.awaitText("No stations found")
    }

    @Test
    fun aListThatFailedWithNothingSavedOffersTheListsOwnRetry() {
        graph.stations.setList(jazz, ListState.Error)
        show()

        compose.awaitText("Could not load stations")
        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()

        assertEquals(listOf<ListKey>(jazz), graph.stations.retried)
    }

    @Test
    fun aListWhoseRefreshFailedKeepsItsStationsUnderCouldNotUpdate() {
        val failed = ListState.Showing(listOf(SampleData.harbourJazz), refreshFailed = true)
        graph.stations.setList(jazz, failed)
        show()

        compose.awaitText("Could not update")
        compose.row("Harbour Jazz").assertExists()
        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()

        assertEquals(listOf<ListKey>(jazz), graph.stations.retried)
    }

    /**
     * docs/data.md, paging: a next page that cannot be fetched ends the list with "Could not load
     * more" and Retry, the paged items' own, which fetches the page again.
     */
    @Test
    fun aListWhoseNextPageFailedEndsWithCouldNotLoadMoreAndItsRetry() {
        val failed = ListState.Showing(SampleData.stations, nextPageFailed = true)
        graph.stations.setList(jazz, failed)
        show()

        compose.awaitText("Could not load more")
        compose.row("Harbour Jazz").assertExists()
        compose.onNodeWithText("Could not update").assertDoesNotExist()
        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()

        assertEquals(listOf<ListKey>(jazz), graph.stations.retried)
        // The page failed again: the row is back, with its Retry.
        compose.awaitText("Could not load more")
    }

    @Test
    fun theListLoadsAPageAtATimeAsTheUserScrolls() {
        val many = (1..120).map { SampleData.harbourJazz.copy(id = id(it), name = "Station $it") }
        graph.stations.setList(jazz, ListState.Showing(many))
        show()
        compose.awaitRow("Station 1")

        compose.scrollTo(hasText("Station 120"))

        compose.row("Station 120").assertExists()
    }

    @Test
    fun tappingARowPlaysTheStationWithoutOpeningNowPlaying() {
        graph.stations.setList(jazz, ListState.Showing(listOf(SampleData.harbourJazz)))
        show()

        compose.awaitRow("Harbour Jazz")
        compose.row("Harbour Jazz").performClick()
        compose.waitForIdle()

        assertEquals(listOf(Command.PlayStation(SampleData.harbourJazz.id)), graph.player.commands)
        assertTrue(navigator.calls.isEmpty())
    }

    @Test
    fun theHeartAddsWithUndoAndAsksBeforeARemovalWhoseUndoPutsItBack() {
        graph.stations.setList(jazz, ListState.Showing(SampleData.stations))
        show()
        compose.awaitRow("Meadow Talk")

        compose.onNodeWithContentDescription("Add Meadow Talk to favourites").performClick()
        compose.onNodeWithText("Meadow Talk added to favourites").assertExists()
        compose.onNodeWithContentDescription("Remove Meadow Talk from favourites").assertExists()

        compose.onNodeWithContentDescription("Remove Harbour Jazz from favourites").performClick()
        compose.assertRemoveQuestion("Harbour Jazz")
        compose.answerRemoveQuestion()
        compose.onNodeWithText("Meadow Talk added to favourites").assertDoesNotExist()
        compose.onNodeWithText("Harbour Jazz removed from favourites").assertExists()
        compose.onNodeWithContentDescription("Add Harbour Jazz to favourites").assertExists()

        compose.onNodeWithText("Undo").performClick()
        compose.onNodeWithContentDescription("Remove Harbour Jazz from favourites").assertExists()
        assertEquals(
            SampleData.favourites.map { it.station.id } + SampleData.meadowTalk.id,
            graph.favourites.current.map { it.station.id },
        )
    }

    @Test
    fun aHeartThatFailsSaysSo() {
        graph.stations.setList(jazz, ListState.Showing(SampleData.stations))
        val failing =
            object : FavouriteRepository by graph.favourites {
                override suspend fun add(stationId: String) = throw IOException()
            }
        compose.showStationList(graph, jazz, navigator, favourites = failing)
        compose.awaitRow("Meadow Talk")

        compose.onNodeWithContentDescription("Add Meadow Talk to favourites").performClick()

        compose.onNodeWithText("Could not make the change. Please try again.").assertExists()
    }

    @Test
    fun aFullListInTwoColumnsMarksThePlayingStation() {
        graph.stations.setList(jazz, ListState.Showing(SampleData.stations))
        graph.player.state.value = SampleData.connecting
        show(layout = WindowLayout(WidthClass.Medium))
        compose.awaitRow("Meadow Talk")

        compose.row("Meadow Talk").assert(hasText("Playing now"))
        compose.row("Harbour Jazz").assert(hasText("Playing now").not())
        compose.onAllNodes(hasClickAction() and hasText("Playing now")).assertCountEquals(1)

        graph.player.state.value = SampleData.connecting.copy(status = PlayerStatus.Paused)
        compose.onAllNodes(hasClickAction() and hasText("Playing now")).assertCountEquals(0)
    }

    @Test
    fun fromMediumWidthTheRowsAreInTwoColumns() {
        graph.stations.setList(jazz, ListState.Showing(SampleData.stations))
        show(layout = WindowLayout(WidthClass.Medium))
        compose.awaitRow("Harbour Jazz")

        val first = compose.row("Harbour Jazz").getBoundsInRoot()
        val second = compose.row("Meadow Talk").getBoundsInRoot()
        assertEquals(first.top, second.top)
        assertTrue(second.left > first.right)
    }

    @Test
    fun aRowWhoseLogoFailedShowsTheRadioIconWithoutAskingAgainAsItComesBackIntoView() {
        // About one logo in eight fails. Each time such a row came back into view, it would ask
        // for its logo again, wait for the error, and only then replace the empty logo with the
        // radio icon, recomposing the row.
        val many = (1..120).map { SampleData.harbourJazz.copy(id = id(it), name = "Station $it") }
        graph.stations.setList(jazz, ListState.Showing(many))
        graph.logoStore.failing += many.first().id
        show()
        compose.awaitRow("Station 1")

        compose.scrollTo(hasText("Station 120"))
        compose.scrollTo(hasText("Station 1"))
        compose.waitForIdle()

        assertEquals(1, graph.logoStore.requested.count { it.id == many.first().id })
    }

    @Test
    fun aLogoThatFailedIsAskedForAgainWhenTheListIsOpenedAgain() {
        // So a logo stored since, as after the store's 7 days or after Clear cache, shows.
        graph.stations.setList(jazz, ListState.Showing(listOf(SampleData.harbourJazz)))
        graph.logoStore.failing += SampleData.harbourJazz.id
        val pages =
            List(2) { StationListViewModel(jazz, graph.stations, graph.favourites, graph.player) }
        var opened by mutableIntStateOf(0)
        compose.showComponents(
            player = graph.player,
            logos = graph.logoStore,
            favourites = graph.favourites,
        ) {
            // Each value is the list opened anew, as a new page, to which the frame gives a memory
            // of failed logos of its own.
            key(opened) { ProvideFailedLogos { StationListScreen(pages[opened], jazz, navigator) } }
        }
        compose.awaitRow("Harbour Jazz")
        compose.waitForIdle()

        opened++
        compose.awaitRow("Harbour Jazz")
        compose.waitForIdle()

        assertEquals(2, graph.logoStore.requested.count { it == SampleData.harbourJazz })
    }

    /**
     * docs/data.md, fetching: as the list shows and as it scrolls, the logos of the five rows past
     * the last on screen are asked for before those rows show, and none further.
     */
    @Test
    fun theLogosOfTheNextFiveRowsAreAskedForBeforeTheyShow() {
        val many =
            (1..120).map {
                SampleData.harbourJazz.copy(
                    id = id(it),
                    name = "Station $it",
                    favicon = "https://logos.example/$it.png",
                )
            }
        graph.stations.setList(jazz, ListState.Showing(many))
        show()
        compose.awaitRow("Station 1")
        compose.waitForIdle()

        assertAskedForTheFiveRowsPastTheLastShown(many)
        compose.scrollTo(hasText("Station 60"))
        compose.waitForIdle()
        assertAskedForTheFiveRowsPastTheLastShown(many)
    }

    private fun assertAskedForTheFiveRowsPastTheLastShown(stations: List<Station>) {
        val last = stations.indexOfLast {
            val row = hasClickAction() and hasText(it.name)
            compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() &&
                compose.onNode(row).isDisplayed()
        }
        val asked = graph.logoStore.requested.toSet()
        val ahead = stations.subList(last + 1, last + 6)
        assertTrue("Asked for ${ahead.map { it.name }}", ahead.all { it in asked })
        val further = stations.subList(last + 6, stations.size)
        assertTrue("Asked for none past them", further.none { it in asked })
    }

    private fun id(n: Int) = "0a1b2c3d-0000-4000-8000-100000000%03d".format(Locale.ROOT, n)
}
