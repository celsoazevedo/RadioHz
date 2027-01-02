package com.celsoazevedo.radiohz.ui.stations

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.rightClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.AppGraph
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.answerRemoveQuestion
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertRemoveQuestion
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The press-and-hold menu of the Stations page's rows (docs/features/stations.md, actions): Play,
 * Edit station, and Add to favourites or Remove from favourites, on every row that shows a station,
 * the home sections', the full lists' and the search results', Icecast entries included, opened by
 * press and hold, right-click and screen readers' "Open menu".
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp")
class StationsRowMenuTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    /**
     * Popular worldwide holds every sample station, shown on the phone without scrolling under a
     * short "Popular in" section and the countries; Harbour Jazz is a favourite.
     */
    private val graph =
        TestAppGraph().withSampleData().apply {
            val local = SampleData.harbourJazz.copy(id = id(97), name = "Local Jazz")
            stations.setList(
                ListKey.PopularInCountry(Country("GB")),
                ListState.Showing(listOf(local)),
            )
            references.countriesByStations.value = ListState.Showing(SampleData.countriesByStations)
        }
    private val navigator = RecordingNavigator()
    private val jazz = ListKey.Genre("jazz")
    private val jazzSearch = ListKey.Search("jazz")

    /** A station the user added, in a full list. */
    private val own =
        SampleData.meadowTalk.copy(id = id(91), name = "My Station", source = StationSource.Own)

    /** An entry of the Icecast directory's list that a search shows, not yet copied. */
    private val entry =
        SampleData.nowherePop.copy(
            id = id(92),
            name = "Jazz Stream",
            source = StationSource.Icecast,
        )

    private fun id(n: Int) = "0a1b2c3d-0000-4000-8000-0000000000$n"

    private fun showHome(navigator: Navigator = this.navigator) {
        compose.showStations(graph, navigator)
        compose.awaitRow("Meadow Talk")
    }

    private fun showList() {
        graph.stations.setList(jazz, ListState.Showing(listOf(SampleData.harbourJazz, own)))
        compose.showStationList(graph, jazz, navigator)
        compose.awaitRow("My Station")
    }

    /** Searches for "jazz", whose results are the Icecast directory's [entry] alone. */
    private fun showSearch(navigator: Navigator = this.navigator) {
        putSearch()
        showHome(navigator)
        compose.searchFor("jazz")
        compose.awaitRow("Jazz Stream")
    }

    private fun putSearch() {
        graph.stations.putIcecastEntries(entry)
        graph.stations.setList(jazzSearch, ListState.Showing(listOf(entry)))
        // Shown by the search, not stored.
        graph.stations.remove(entry.id)
    }

    private fun menuItem(text: String) = compose.onNodeWithText(text)

    /** The menu's items, top to bottom, of those named. */
    private fun shownInOrder(vararg texts: String): List<String> =
        texts
            .filter { compose.onAllNodes(hasText(it)).fetchSemanticsNodes().isNotEmpty() }
            .sortedBy { menuItem(it).getBoundsInRoot().top.value }

    private fun longClickLabelled(label: String) =
        SemanticsMatcher("long click labelled $label") {
            it.config.getOrNull(SemanticsActions.OnLongClick)?.label == label
        }

    private fun SemanticsNodeInteraction.hold() = performTouchInput { longClick() }

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
    fun aHomeSectionsRowOpensPlayEditStationAndAddToFavourites() {
        showHome()

        compose.row("Meadow Talk").hold()

        assertEquals(
            listOf("Play", "Edit station", "Add to favourites"),
            shownInOrder("Play", "Edit station", "Add to favourites", "Remove from favourites"),
        )
        compose.assertAccessible()
        // Opening the menu plays nothing and opens nothing.
        assertEquals(emptyList<Command>(), graph.player.commands)
        assertTrue(navigator.calls.isEmpty())
    }

    @Test
    fun aFavouritesMenuEndsWithRemoveFromFavourites() {
        showHome()

        compose.row("Harbour Jazz").hold()

        assertEquals(
            listOf("Play", "Edit station", "Remove from favourites"),
            shownInOrder("Play", "Edit station", "Add to favourites", "Remove from favourites"),
        )
    }

    @Test
    fun playPlaysTheStationAndClosesTheMenu() {
        showHome()

        compose.row("Meadow Talk").hold()
        menuItem("Play").performClick()

        menuItem("Edit station").assertDoesNotExist()
        assertEquals(listOf(Command.PlayStation(SampleData.meadowTalk.id)), graph.player.commands)
        assertTrue(navigator.calls.isEmpty())
    }

    @Test
    fun addToFavouritesAddsTheStationWithUndo() {
        showHome()

        compose.row("Meadow Talk").hold()
        menuItem("Add to favourites").performClick()

        compose.onNodeWithText("Meadow Talk added to favourites").assertIsDisplayed()
        assertTrue(SampleData.meadowTalk.id in graph.favourites.current.map { it.station.id })
        compose.onNodeWithText("Undo").performClick()
        assertEquals(SampleData.favourites, graph.favourites.current)
    }

    @Test
    fun removeFromFavouritesAsksFirstThenRemovesWithUndo() {
        showHome()

        compose.row("Harbour Jazz").hold()
        menuItem("Remove from favourites").performClick()
        compose.assertRemoveQuestion("Harbour Jazz")
        compose.answerRemoveQuestion()

        compose.onNodeWithText("Harbour Jazz removed from favourites").assertIsDisplayed()
        assertTrue(SampleData.harbourJazz.id !in graph.favourites.current.map { it.station.id })
        compose.onNodeWithText("Undo").performClick()
        assertEquals(SampleData.favourites, graph.favourites.current)
    }

    /**
     * Edit station opens the page that edits the station, as Now playing's menu does: the Edit
     * station page for one from radio-browser, the form for one the user added.
     */
    @Test
    fun aFullListsMenuOpensThePageThatEditsTheStation() {
        showList()

        compose.row("Harbour Jazz").hold()
        menuItem("Edit station").performClick()
        menuItem("Edit station").assertDoesNotExist()
        compose.row("My Station").performMouseInput { rightClick() }
        menuItem("Edit station").performClick()

        assertEquals(
            listOf(
                Destination.EditStation(SampleData.harbourJazz.id),
                Destination.StationForm(own.id),
            ),
            navigator.calls,
        )
        assertTrue(graph.player.commands.isEmpty())
    }

    /**
     * docs/data.md, the Icecast directory, copies: an entry of the Icecast directory a search shows
     * is copied into the stations before its Edit station page opens, as it is before it plays.
     */
    @Test
    fun editStationOnAnIcecastEntryCopiesItBeforeOpeningItsPage() {
        val storedWhenOpened = mutableListOf<Boolean>()
        val copying =
            object : Navigator by navigator {
                override fun navigate(destination: Destination) {
                    storedWhenOpened += graph.stations.storedOrNull(entry.id) != null
                    navigator.navigate(destination)
                }
            }
        showSearch(copying)
        assertNull(graph.stations.storedOrNull(entry.id))

        compose.row("Jazz Stream").hold()
        assertEquals(
            listOf("Play", "Edit station", "Add to favourites"),
            shownInOrder("Play", "Edit station", "Add to favourites", "Remove from favourites"),
        )
        menuItem("Edit station").performClick()
        compose.waitForIdle()

        assertEquals(listOf(true), storedWhenOpened)
        assertEquals(listOf<Any>(Destination.EditStation(entry.id)), navigator.calls)
        assertEquals(entry, graph.stations.storedOrNull(entry.id))
    }

    @Test
    fun editStationOpensNothingOverAPageOpenedWhileTheEntryIsCopied() =
        assertOpensNothingOverFavourites("Edit station", Destination.EditStation(entry.id))

    @Test
    fun setAlarmOpensNothingOverAPageOpenedWhileTheEntryIsCopied() =
        assertOpensNothingOverFavourites("Set alarm", Destination.SetAlarm(entry.id))

    /**
     * In the app, chooses [item] in the menu of the Icecast directory's [entry], then Favourites
     * while the entry is copied: [page] does not open over it once the copy ends.
     */
    private fun assertOpensNothingOverFavourites(item: String, page: Destination) {
        val copy = CompletableDeferred<Unit>()
        val slow =
            object : AppGraph by graph {
                override val stations =
                    object : StationRepository by graph.stations {
                        override suspend fun copyIcecastEntry(stationId: String) {
                            copy.await()
                            graph.stations.copyIcecastEntry(stationId)
                        }
                    }
            }
        putSearch()
        compose.setContent { RadioHzApp(slow) }
        tab("Stations").performClick()
        compose.searchFor("jazz")
        compose.awaitRow("Jazz Stream")
        compose.row("Jazz Stream").hold()
        menuItem(item).performClick()

        tab("Favourites").performClick()
        compose.waitForIdle()
        copy.complete(Unit)
        compose.waitForIdle()

        assertEquals(entry, graph.stations.storedOrNull(entry.id))
        compose.onNodeWithTag(page.toString()).assertDoesNotExist()
        compose.onNodeWithTag(Destination.Favourites.toString()).assertIsDisplayed()
    }

    /** A tab of the bottom bar. */
    private fun tab(name: String) =
        compose.onNode(hasText(name) and hasAnyAncestor(hasTestTag(FrameTags.BOTTOM_BAR)))

    /** Screen readers open the menu by the rows' long click, "Open menu", as in Favourites. */
    @Test
    fun aSearchResultsRowOffersTheMenuToScreenReaders() {
        showSearch()
        compose.row("Jazz Stream").assert(longClickLabelled("Open menu"))
        compose.row("Jazz Stream").performSemanticsAction(SemanticsActions.OnLongClick)
        menuItem("Edit station").assertIsDisplayed()
    }

    @Test
    fun aHomeSectionsRowOffersTheMenuToScreenReaders() {
        showHome()
        compose.row("Meadow Talk").assert(longClickLabelled("Open menu"))
        compose.row("Meadow Talk").performSemanticsAction(SemanticsActions.OnLongClick)
        menuItem("Add to favourites").assertIsDisplayed()
    }

    @Test
    fun aFullListsRowOffersTheMenuToScreenReaders() {
        showList()
        compose.row("Harbour Jazz").assert(longClickLabelled("Open menu"))
        compose.row("Harbour Jazz").performSemanticsAction(SemanticsActions.OnLongClick)
        menuItem("Remove from favourites").assertIsDisplayed()
    }

    /** While the favourites are not known, as the heart is hidden, the menu offers neither. */
    @Test
    fun withTheFavouritesUnreadTheMenuHasNoFavouriteItem() {
        graph.favourites.reads.value = Reads.Fail
        showHome()

        compose.row("Harbour Jazz").hold()

        assertEquals(
            listOf("Play", "Edit station"),
            shownInOrder("Play", "Edit station", "Add to favourites", "Remove from favourites"),
        )
    }

    @Test
    fun aTapStillPlays() {
        showHome()

        compose.row("Meadow Talk").performClick()

        menuItem("Edit station").assertDoesNotExist()
        assertEquals(listOf(Command.PlayStation(SampleData.meadowTalk.id)), graph.player.commands)
    }
}
