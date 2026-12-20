package com.celsoazevedo.radiohz.ui.stations

import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The stations the user added on the Stations page (docs/features/stations.md, what it shows, item
 * 5, and the full lists): the home page's last section, "Your stations", only while there is one,
 * its first 8 by name, and the full page its header opens, with every one of them. Both are read
 * from the phone alone, and follow a station added, renamed or deleted at once. In a window tall
 * enough for the whole home page, so that every item of it is laid out.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h2600dp-xhdpi")
class YourStationsTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    /** The home page's lists, New stations holding a station of its own, read last on the page. */
    private val graph =
        TestAppGraph().withHomeSections().apply {
            stations.setList(ListKey.NewStations, ListState.Showing(listOf(newest)))
        }
    private val navigator = RecordingNavigator()

    private val newest: Station
        get() = SampleData.harbourJazz.copy(id = id(0), name = "Newest Jazz")

    /** Ten stations the user added, stored in no order of their names. */
    private val tenOfTheUsers =
        listOf(
                "Juliet",
                "Echo",
                "Alpha",
                "India",
                "Charlie",
                "Golf",
                "Bravo",
                "Hotel",
                "Delta",
                "Foxtrot",
            )
            .mapIndexed { i, name -> own(i + 1, name) }

    private val yourStations = isHeading() and hasText("Your stations")

    private fun showHome() {
        compose.showStations(graph, navigator)
        compose.awaitRow("Newest Jazz")
    }

    private fun top(name: String) = compose.row(name).getBoundsInRoot().top

    private fun assertNoSection() {
        compose.onNode(yourStations).assertDoesNotExist()
        assertTrue(navigator.calls.isEmpty())
    }

    @Test
    fun withNoStationOfTheUsersThereIsNoSection() {
        // An Icecast copy and a station from radio-browser are saved, and neither is the user's.
        graph.stations.put(
            SampleData.nowherePop.copy(
                id = id(20),
                name = "Copied",
                source = StationSource.Icecast,
            ),
        )
        showHome()

        assertNoSection()
        compose.onNodeWithText("Copied").assertDoesNotExist()
    }

    @Test
    fun aStationOfTheUsersShowsTheSectionAfterNewStations() {
        // Different stations in each section, so that no two rows read the same.
        val all = SampleData.stations
        graph.stations.setList(ListKey.PopularWorldwide, ListState.Showing(listOf(all[2])))
        graph.stations.setList(ListKey.MostVoted, ListState.Showing(listOf(all[3])))
        graph.stations.put(own(1, "My Station"))
        showHome()

        compose.onNode(yourStations).assertExists()
        val header = compose.onNode(yourStations).getBoundsInRoot()
        assertTrue("The section is not after New stations", top("Newest Jazz") < header.top)
        assertTrue("The station is not under its header", header.bottom <= top("My Station"))
        compose.assertAccessible()
    }

    @Test
    fun theSectionShowsTheFirstEightByName() {
        graph.stations.put(*tenOfTheUsers.toTypedArray())
        showHome()

        val eight = listOf("Alpha", "Bravo", "Charlie", "Delta", "Echo", "Foxtrot", "Golf", "Hotel")
        assertEquals(eight, eight.sortedBy(::top))
        compose.onNodeWithText("India").assertDoesNotExist()
        compose.onNodeWithText("Juliet").assertDoesNotExist()
    }

    @Test
    fun theHeaderOpensTheFullPage() {
        graph.stations.put(own(1, "My Station"))
        showHome()

        compose.onNode(yourStations).performClick()

        assertEquals(listOf<Any>(Destination.YourStations), navigator.calls)
    }

    @Test
    fun aRowPlaysAndItsMenuEditsTheStationInItsForm() {
        graph.stations.put(own(1, "My Station"))
        showHome()

        compose.row("My Station").performClick()
        compose.row("My Station").performTouchInput { longClick() }
        compose.onNodeWithText("Edit station").performClick()

        assertEquals(listOf(Command.PlayStation(id(1))), graph.player.commands)
        assertEquals(listOf<Any>(Destination.StationForm(id(1))), navigator.calls)
    }

    @Test
    fun theSectionFollowsAStationAddedRenamedAndDeleted() {
        showHome()
        compose.onNode(yourStations).assertDoesNotExist()

        val added = runBlocking { graph.ownStations.add("Added Jazz", STREAM, "", "") }
        compose.awaitRow("Added Jazz")
        compose.onNode(yourStations).assertExists()

        runBlocking { graph.ownStations.update(added, "Renamed Jazz", STREAM, "", "") }
        compose.awaitRow("Renamed Jazz")
        compose.onNodeWithText("Added Jazz").assertDoesNotExist()

        runBlocking { graph.ownStations.delete(added) }
        compose.waitUntilDoesNotExist(yourStations, WAIT_MILLIS)
        compose.onNodeWithText("Renamed Jazz").assertDoesNotExist()
    }

    /** The section is an extra: a read that fails leaves the home page without it. */
    @Test
    fun aReadThatFailsLeavesTheHomePageWithoutTheSection() {
        graph.stations.put(own(1, "My Station"))
        graph.ownStations.unreadable = true
        showHome()

        assertNoSection()
        compose.onNodeWithText("Could not read your stations").assertDoesNotExist()
    }

    /**
     * With every list of radio-browser's failing, as offline with nothing saved, the section shows
     * from the phone, with no "Could not update" and no Retry of its own.
     */
    @Test
    fun withRadioBrowserFailingTheSectionShowsAsItIs() {
        homeSections(Country("GB"), null).forEach { graph.stations.setList(it, ListState.Error) }
        graph.stations.put(own(1, "My Station"))
        compose.showStations(graph, navigator)

        compose.awaitRow("My Station")
        compose.onNode(yourStations).assertExists()
        compose.onNodeWithText("Could not update").assertDoesNotExist()
        compose.onNodeWithContentDescription("Retry Your stations").assertDoesNotExist()
    }

    // The full page.

    private fun showPage() {
        compose.showYourStations(graph, navigator)
        compose.waitForIdle()
    }

    @Test
    fun theFullPageListsEveryStationOfTheUsersByName() {
        graph.stations.put(*tenOfTheUsers.toTypedArray())
        showPage()

        compose.header("Your stations").assertExists()
        val names = tenOfTheUsers.map { it.name }.sorted()
        assertEquals(names, names.sortedBy(::top))
        compose.onNodeWithText("Harbour Jazz").assertDoesNotExist()
        compose.assertAccessible()
    }

    @Test
    fun theFullPagesBackReturns() {
        graph.stations.put(own(1, "My Station"))
        showPage()

        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf<Any>(RecordingNavigator.BACK), navigator.calls)
    }

    @Test
    fun aFullPagesRowPlaysAndItsMenuEditsTheStationInItsForm() {
        graph.stations.put(*tenOfTheUsers.toTypedArray())
        showPage()

        compose.row("Juliet").performClick()
        compose.row("Juliet").performTouchInput { longClick() }
        compose.onNodeWithText("Edit station").performClick()

        assertEquals(listOf(Command.PlayStation(id(1))), graph.player.commands)
        assertEquals(listOf<Any>(Destination.StationForm(id(1))), navigator.calls)
    }

    @Test
    fun theFullPageFollowsAStationAddedRenamedAndDeleted() {
        graph.stations.put(own(1, "My Station"))
        showPage()

        val added = runBlocking { graph.ownStations.add("Added Jazz", STREAM, "", "") }
        compose.awaitRow("Added Jazz")
        assertTrue(top("Added Jazz") < top("My Station"))
        runBlocking { graph.ownStations.update(added, "Renamed Jazz", STREAM, "", "") }
        compose.awaitRow("Renamed Jazz")
        assertTrue(top("My Station") < top("Renamed Jazz"))
        runBlocking { graph.ownStations.delete(added) }
        compose.waitUntilDoesNotExist(hasText("Renamed Jazz"), WAIT_MILLIS)
        compose.row("My Station").assertExists()
    }

    @Test
    fun aFullPageWithNoStationLeftSaysSo() {
        showPage()

        compose.onNodeWithText("No stations found").assertExists()
    }

    @Test
    fun aFullPageThatCannotReadSaysSoAndRetryReadsAgain() {
        graph.stations.put(own(1, "My Station"))
        graph.ownStations.unreadable = true
        showPage()

        compose.onNodeWithText("Could not read your stations").assertExists()
        graph.ownStations.unreadable = false
        compose.onNode(hasText("Retry") and hasClickAction()).performClick()

        compose.awaitRow("My Station")
    }

    private companion object {
        const val STREAM = "https://stream.example.com/jazz"
        const val WAIT_MILLIS = 5_000L

        fun id(n: Int) = "0a1b2c3d-0000-4000-8000-2000000000%02d".format(Locale.ROOT, n)

        /** A station the user added, as one is stored: a name and a stream, nothing more. */
        fun own(n: Int, name: String) =
            SampleData.meadowTalk.copy(
                id = id(n),
                name = name,
                tags = "",
                countryCode = "",
                state = "",
                codec = "",
                bitrate = 0,
                source = StationSource.Own,
            )
    }
}
