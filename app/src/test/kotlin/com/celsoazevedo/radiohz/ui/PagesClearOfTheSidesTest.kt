package com.celsoazevedo.radiohz.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.SidewaysBars
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.layOverEveryWindow
import com.celsoazevedo.radiohz.testing.setContentUnder
import com.celsoazevedo.radiohz.testing.underTheSides
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.time.Duration
import java.util.Locale
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A phone held sideways with three-button navigation puts the navigation bar at one side and the
 * camera's cut-out at the other (docs/design-system.md, adaptive layout): nothing the user reads or
 * touches lies under either, on any page, on the rail's side or the far side, turned either way,
 * and right to left. Each page is checked as it opens and with what scrolls sideways at its end,
 * with something playing so that the mini player shows. The filters' sheet, a window of its own, is
 * checked in a window no wider than the sheet, 640 dp, as on a phone held sideways at a larger
 * display size, with the bars laid over its window too.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w915dp-h411dp-xhdpi")
class PagesClearOfTheSidesTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph()

    /**
     * Turned with its top to the left: the navigation bar at the right, the cut-out at the left.
     */
    @Test fun withTheNavigationBarAtTheRight() = everyPage(SidewaysBars(navigationBarLeft = false))

    /** Turned with its top to the right: the navigation bar at the left, beside the rail. */
    @Test fun withTheNavigationBarAtTheLeft() = everyPage(SidewaysBars(navigationBarLeft = true))

    /** Right to left the rail is at the right, beside the navigation bar there. */
    @Test
    @Config(qualifiers = "+ldrtl")
    fun rightToLeftWithTheNavigationBarAtTheRight() =
        everyPage(SidewaysBars(navigationBarLeft = false))

    /** The filters and a page of choices, with the navigation bar at the right. */
    @Test
    @Config(qualifiers = "en-rGB-w640dp-h360dp-xhdpi")
    fun theFiltersWithTheNavigationBarAtTheRight() =
        filters(SidewaysBars(navigationBarLeft = false))

    /** The same with the navigation bar at the left. */
    @Test
    @Config(qualifiers = "en-rGB-w640dp-h360dp-xhdpi")
    fun theFiltersWithTheNavigationBarAtTheLeft() = filters(SidewaysBars(navigationBarLeft = true))

    private fun filters(bars: SidewaysBars) {
        show(bars)
        compose.onNodeWithContentDescription("Filters").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Genre"), WAIT)
        compose.layOverEveryWindow(bars)
        check("the filters", bars)
        open("Genre")
        check("the genres", bars)
        report()
    }

    private fun everyPage(bars: SidewaysBars) {
        show(bars)
        check("the Stations home page", bars)

        compose.onNode(hasSetTextAction()).performTextInput(SEARCH)
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitUntilAtLeastOneExists(hasText("Found 1"), WAIT)
        check("the search results", bars)
        compose.onNode(hasSetTextAction()).performTextReplacement("")
        compose.onNode(hasSetTextAction()).performImeAction()
        // The section's header opens its full list.
        val worldwide = isHeading() and hasText("Popular worldwide")
        compose
            .onNode(
                hasScrollToIndexAction() and
                    hasAnyAncestor(hasTestTag(Destination.Stations.toString())),
            )
            .performScrollToNode(worldwide)
        compose.onNode(worldwide).performClick()
        compose.waitForIdle()
        check("a full list", bars)
        back()

        tab("Favourites")
        compose.waitUntilAtLeastOneExists(hasText("Favourite 1"), WAIT)
        check("Favourites as a list", bars)
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        compose.waitForIdle()
        check("Favourites as a grid", bars)

        tab("History")
        compose.waitUntilAtLeastOneExists(hasText("Session 1"), WAIT)
        check("History, Listening", bars)
        compose.onNode(hasClickAction() and hasText("Session 1")).performScrollTo().performClick()
        compose.waitForIdle()
        check("a session's songs", bars)
        if (compose.onAllNodesWithContentDescription("Back").fetchSemanticsNodes().isNotEmpty()) {
            back()
        }
        compose.onNode(hasClickAction() and hasText("Tracks")).performClick()
        compose.waitForIdle()
        check("History, Tracks", bars)
        compose.onNode(hasClickAction() and hasText("Recordings")).performClick()
        compose.waitForIdle()
        check("History, Recordings", bars)

        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.waitForIdle()
        check("Now playing", bars)
        compose.onNodeWithContentDescription("Close player").performClick()
        compose.waitForIdle()

        menu("Settings")
        check("Settings", bars)
        open("Country")
        check("Country", bars)
        back()
        open("Appearance")
        check("Appearance", bars)
        back()
        back()

        menu("Help")
        check("Help", bars)
        back()

        menu("Settings")
        open("About")
        check("About", bars)
        open("Open-source licences")
        compose.waitUntilAtLeastOneExists(hasText("Apache License 2.0"), WAIT)
        check("the open-source licences", bars)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Apache License 2.0"))
        open("Apache License 2.0")
        compose.waitUntilAtLeastOneExists(hasText("Apache License Version 2.0", true), WAIT)
        check("a licence's text", bars)

        report()
    }

    /** Fills the graph with some of everything, plays a station, and shows the app under [bars]. */
    private fun show(bars: SidewaysBars) {
        val stations = (1..STATIONS).map { station(it, "Station $it") }
        graph.stations.put(*stations.toTypedArray())
        listOf(
                ListKey.PopularInCountry(Country("GB")),
                ListKey.PopularWorldwide,
                ListKey.NewStations,
            )
            .forEach { graph.stations.setList(it, ListState.Showing(stations)) }
        val found = (1..STATIONS).map { station(100 + it, "Found $it") }
        graph.stations.put(*found.toTypedArray())
        graph.stations.setList(ListKey.Search(SEARCH), ListState.Showing(found))
        graph.favourites.put(
            (1..STATIONS).map {
                val station = station(200 + it, "Favourite $it")
                graph.stations.put(station)
                Favourite(station, position = it - 1, addedAt = SampleData.NOW, playedAt = null)
            },
        )
        (1..STATIONS).forEach { n ->
            val startedAt = SampleData.NOW.minus(Duration.ofHours(n.toLong()))
            val session =
                Session(
                    id = n.toLong(),
                    station = station(300 + n, "Session $n").also { graph.stations.put(it) },
                    startedAt = startedAt,
                    endedAt = startedAt.plus(Duration.ofMinutes(50)),
                    songCount = if (n == 1) STATIONS else 0,
                    sentSongInfo = true,
                )
            val tracks =
                if (n != 1) emptyList()
                else
                    (1..STATIONS).map {
                        Track(
                            id = it.toLong(),
                            playedAt = startedAt.plus(Duration.ofMinutes(it.toLong())),
                            song = Song("Artist - Song $it", artist = "Artist", title = "Song $it"),
                            stationName = session.station.name,
                        )
                    }
            graph.history.put(session, tracks)
        }
        SampleData.recordings.forEach { graph.stations.put(it.station) }
        graph.recordingIndex.put(*SampleData.recordings.toTypedArray())
        graph.player.state.value = SampleData.playing

        graph.references.countriesByStations.value =
            ListState.Showing(SampleData.countriesByStations)
        graph.opensOnStations()
        compose.setContentUnder(bars) { RadioHzApp(graph) }
        // The home page read: its first country, which only it shows.
        compose.waitUntilAtLeastOneExists(hasText("United Kingdom"), WAIT)
    }

    private fun station(n: Int, name: String) =
        SampleData.harbourJazz.copy(
            id = "0a1b2c3d-0000-4000-8000-%012d".format(Locale.ROOT, n),
            name = name,
        )

    private fun tab(name: String) {
        compose
            .onNode(
                hasText(name) and hasClickAction() and hasAnyAncestor(hasTestTag(FrameTags.RAIL)),
            )
            .performClick()
        compose.waitForIdle()
    }

    /** Opens the page that the row [text] leads to, scrolled into view first. */
    private fun open(text: String) {
        compose.onNode(hasClickAction() and hasText(text)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun menu(item: String) {
        compose.onAllNodesWithContentDescription("More options").onFirst().performClick()
        compose.onNode(hasText(item) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    private fun back() {
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
    }

    /** What each page put under the sides, so that one test reports every page. */
    private val problems = mutableListOf<String>()

    /** Checks [page] as it shows, then with each part that scrolls sideways at its far end. */
    private fun check(page: String, bars: SidewaysBars) {
        problems += compose.underTheSides(bars).map { "On $page: $it" }
        val sideways =
            SemanticsMatcher("scrolls sideways") {
                it.config.contains(SemanticsProperties.HorizontalScrollAxisRange) &&
                    it.config.contains(SemanticsActions.ScrollBy)
            }
        val scrollers = compose.onAllNodes(sideways, useUnmergedTree = true).fetchSemanticsNodes()
        if (scrollers.isEmpty()) return
        scrollers.forEach { node ->
            val action = node.config[SemanticsActions.ScrollBy].action!!
            compose.runOnIdle<Boolean> { action(1e6f, 0f) }
        }
        problems += compose.underTheSides(bars).map { "On $page, scrolled to its end: $it" }
        compose.onAllNodes(sideways, useUnmergedTree = true).fetchSemanticsNodes().forEach { node ->
            val action = node.config[SemanticsActions.ScrollBy].action!!
            compose.runOnIdle<Boolean> { action(-1e6f, 0f) }
        }
        compose.waitForIdle()
    }

    private fun report() {
        if (problems.isNotEmpty()) throw AssertionError(problems.joinToString("\n"))
    }

    private companion object {
        const val SEARCH = "found"
        const val STATIONS = 12
        const val WAIT = 5_000L
    }
}
