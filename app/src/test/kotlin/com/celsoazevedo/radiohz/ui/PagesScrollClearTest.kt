package com.celsoazevedo.radiohz.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.playback.PHONE_VOLUME
import com.celsoazevedo.radiohz.testing.PHONE_SYSTEM_BARS
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertScrollsClear
import com.celsoazevedo.radiohz.testing.setContentUnder
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.history.hasVerticalList
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.time.Duration
import java.util.Locale
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Every page that scrolls keeps its content clear of the header, the status bar and what is below
 * it (docs/design-system.md, pages), in the whole frame under a phone's system bars, with something
 * playing so that the mini player shows. Each page has enough rows to scroll, and is scrolled down
 * and to its end ([assertScrollsClear]). On a small phone, 360 by 640 dp, every page in turn, and
 * About at 200% text too; on the wider windows, where the layout differs, the Stations home page
 * and History's Listening, and in two columns Countries too; and Genres at 200% text on a phone
 * held sideways.
 */
@RunWith(AndroidJUnit4::class)
class PagesScrollClearTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph()

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp")
    fun onAPhoneEveryPage() {
        show()
        check("the Stations home page", onPage(Destination.Stations))

        compose.onNode(hasSetTextAction()).performTextInput(SEARCH)
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitUntilAtLeastOneExists(hasText("Found 1"), WAIT)
        check("the search results", onPage(Destination.Stations))

        compose.onNode(hasSetTextAction()).performTextReplacement("")
        compose.onNode(hasSetTextAction()).performImeAction()
        section("Genres")
        check("Genres", onPage(Destination.Genres))
        back()
        section("Countries")
        check("Countries", onPage(Destination.Countries))
        back()
        section("Your stations")
        check("Your stations", onPage(Destination.YourStations))
        back()
        // The section's header opens its full list.
        val worldwide = isHeading() and hasText("Popular worldwide")
        compose
            .onNode(hasScrollToIndexAction() and hasAnyAncestor(onPage(Destination.Stations)))
            .performScrollToNode(worldwide)
        compose.onNode(worldwide).performClick()
        check("a full list", onPage(Destination.StationList(ListKey.PopularWorldwide)))

        tab("Favourites")
        compose.waitUntilAtLeastOneExists(hasText("Favourite 1"), WAIT)
        check("Favourites as a list", onPage(Destination.Favourites))
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        compose.waitForIdle()
        check("Favourites as a grid", onPage(Destination.Favourites))

        tab("History")
        compose.waitUntilAtLeastOneExists(hasText("Session 1"), WAIT)
        check("History, Listening", onPage(Destination.History()))
        compose.onNode(hasClickAction() and hasText("Tracks")).performClick()
        compose.waitUntilAtLeastOneExists(hasText("Song $STATIONS", substring = true), WAIT)
        check("History, Tracks", onPage(Destination.History()))
        compose.onNode(hasClickAction() and hasText("Recordings")).performClick()
        compose.waitUntilAtLeastOneExists(hasText("Recording 1", substring = true), WAIT)
        check("History, Recordings", onPage(Destination.History()))

        compose.onNode(hasClickAction() and hasText("Listening")).performClick()
        compose.onNode(hasVerticalList()).performScrollToNode(hasText("Session 1"))
        compose.onNode(hasClickAction() and hasText("Session 1")).performClick()
        compose.waitUntilAtLeastOneExists(hasText("Song $STATIONS", substring = true), WAIT)
        check("a session's songs", onPage(Destination.Session(1)))
        back()

        menu("Settings")
        check("Settings", onPage(Destination.Settings))
        open("Country")
        check("Country", onPage(Destination.Country))
        back()
        open("Language")
        check("Language", onPage(Destination.Language))
        back()
        open("Appearance")
        check("Appearance", onPage(Destination.Appearance))
        back()
        back()

        menu("Help")
        check("Help", onPage(Destination.Help))
        back()

        menu("About")
        check("About", onPage(Destination.About))
        open("Open-source licences")
        compose.waitUntilExactlyOneExists(hasText("Apache License 2.0"), WAIT)
        check("the open-source licences", onPage(Destination.Licences))
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Apache License 2.0"))
        open("Apache License 2.0")
        compose.waitUntilAtLeastOneExists(hasText("Apache License Version 2.0", true), WAIT)
        check("a licence's text", onPage(Destination.LicenceText("Apache-2.0")))

        report()
    }

    /** About at 200% text, where its header and rows take more lines. */
    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp", fontScale = 2f)
    fun aboutWithLargeText() {
        show()
        menu("About")
        check("About", onPage(Destination.About))
        report()
    }

    /** Genres at 200% text on a phone held sideways, where its rows pass under its title. */
    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp", fontScale = 2f)
    fun genresSidewaysWithLargeText() {
        show()
        section("Genres")
        check("Genres", onPage(Destination.Genres))
        report()
    }

    /** Medium: the rail, with the mini player along the bottom of the content. */
    @Test @Config(qualifiers = "en-rGB-w700dp-h900dp") fun withTheRail() = stationsAndHistory()

    /** Expanded: two columns, Countries' too, and History's list beside a session's songs. */
    @Test
    @Config(qualifiers = "en-rGB-w840dp-h610dp")
    fun inTwoColumns() = stationsAndHistory(countries = true)

    /** Large: the Now playing pane, with nothing below the pages but the navigation bar. */
    @Test @Config(qualifiers = "en-rGB-w1200dp-h800dp") fun besideThePane() = stationsAndHistory()

    /**
     * Short: a phone held sideways, with the rail and the mini player, under the phone's bars: a
     * navigation bar of 48 dp at the bottom leaves the pages less room than gesture navigation's.
     */
    @Test @Config(qualifiers = "en-rGB-w891dp-h411dp") fun onAPhoneSideways() = stationsAndHistory()

    /**
     * The row the keyboard's focus is on is clear of the navigation bar, not hidden behind it, as
     * Down goes on past the last row on screen, on each kind of page beside a rail with nothing
     * else under it.
     */
    @Test
    @Config(qualifiers = "en-rGB-w1200dp-h800dp")
    fun theKeyboardsFocusIsClearOfTheNavigationBar() {
        (1..STATIONS).forEach {
            runBlocking {
                graph.alarms.save(
                    Alarm(stationId = station(it, "").id, hour = it % 24, minute = it),
                )
            }
        }
        show()
        focusGoesDown("the Stations home page", hasText("Station 1"))
        section("Countries")
        focusGoesDown("Countries", hasText("Afghanistan"))
        tab("Favourites")
        focusGoesDown("Favourites", hasText("Favourite 1"))
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        compose.waitForIdle()
        // Back to the top. A tile's ring is outside it.
        tab("Favourites")
        focusGoesDown("Favourites' grid", hasContentDescription("Favourite 1"), ring = 4.dp)
        tab("History")
        focusGoesDown("History", hasText("Session 1"))
        tab("Alarms")
        focusGoesDown("Alarms", hasText("Station 1"))
        report()
    }

    /** Focuses the page's [first] row and presses Down until the focus has been past the fold. */
    private fun focusGoesDown(page: String, first: SemanticsMatcher, ring: Dp = 0.dp) {
        compose.waitUntilAtLeastOneExists(first and hasClickAction(), WAIT)
        compose.useKeyboard()
        compose
            .onAllNodes(first and hasClickAction())
            .onFirst()
            .performSemanticsAction(SemanticsActions.RequestFocus)
        val bar = with(compose.density) { (800.dp - PHONE_SYSTEM_BARS.navigationBar - ring).toPx() }
        var lowest = 0f
        repeat(STATIONS / 2) {
            compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            compose.waitForIdle()
            val focused = compose.onNode(isFocused()).fetchSemanticsNode()
            // Where it is, whatever cuts it.
            val end = focused.positionInRoot.y + focused.size.height
            lowest = maxOf(lowest, end)
        }
        if (lowest > bar + 1) problems += "On $page the focus went to $lowest, under $bar"
        if (lowest < bar / 2) problems += "On $page the focus only went to $lowest"
    }

    private fun stationsAndHistory(countries: Boolean = false) {
        show()
        check("the Stations home page", onPage(Destination.Stations))
        if (countries) {
            section("Countries")
            check("Countries", onPage(Destination.Countries))
            back()
        }
        tab("History")
        compose.waitUntilAtLeastOneExists(hasText("Session 1"), WAIT)
        check("History, Listening", onPage(Destination.History()))
        compose.onNode(hasClickAction() and hasText("Recordings")).performClick()
        compose.waitUntilAtLeastOneExists(hasText("Recording 1", substring = true), WAIT)
        check("History, Recordings", onPage(Destination.History()))
        report()
    }

    /**
     * A session with no songs, at 200% text in a window 280 dp tall with nothing loaded: what says
     * so scrolls with the station over it, with only the navigation bar under them.
     */
    @Test
    @Config(qualifiers = "en-rGB-w640dp-h280dp", fontScale = 2f)
    fun aSessionWithNoSongsSidewaysWithLargeText() {
        show(playing = false)
        tab("History")
        compose.waitUntil(WAIT) {
            compose.onAllNodes(hasVerticalList()).fetchSemanticsNodes().size == 1
        }
        compose.onNode(hasVerticalList()).performScrollToNode(hasText("Session 2"))
        compose.onNode(hasClickAction() and hasText("Session 2")).performClick()
        compose.waitUntilAtLeastOneExists(hasText("No songs"), WAIT)
        check("a session with no songs", onPage(Destination.Session(2)))
        report()
    }

    /** Fills the graph with enough of everything to scroll, plays a station, and shows the app. */
    private fun show(playing: Boolean = true) {
        val stations = (1..STATIONS).map { station(it, "Station $it") }
        graph.stations.put(*stations.toTypedArray())
        listOf(
                ListKey.PopularInCountry(Country("GB")),
                ListKey.PopularWorldwide,
                ListKey.NewStations,
            )
            .forEach { graph.stations.setList(it, ListState.Showing(stations)) }
        val mine =
            (1..STATIONS).map { station(500 + it, "Mine $it").copy(source = StationSource.Own) }
        graph.stations.put(*mine.toTypedArray())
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
        graph.recordingIndex.put(
            *(1..STATIONS)
                .map {
                    Recording(
                        id = it.toLong(),
                        station =
                            station(400 + it, "Recording $it").also { graph.stations.put(it) },
                        startedAt = SampleData.NOW.minus(Duration.ofHours(it.toLong())),
                        duration = 30.minutes,
                        sizeBytes = 30_000_000,
                        format = RecordingFormat.Mp3,
                        uri = "content://media/external/audio/media/${2000 + it}",
                        fileName = "recording-$it.mp3",
                        inProgress = false,
                        place = RecordingPlace.Phone,
                        volume = PHONE_VOLUME,
                    )
                }
                .toTypedArray(),
        )
        if (playing) graph.player.state.value = SampleData.playing

        graph.references.countriesByStations.value =
            ListState.Showing(SampleData.countriesByStations)
        graph.opensOnStations()
        compose.setContentUnder(PHONE_SYSTEM_BARS) { RadioHzApp(graph) }
        // The home page read: its first country, which only it shows.
        compose.waitUntilAtLeastOneExists(hasText("United Kingdom"), WAIT)
    }

    private fun station(n: Int, name: String) =
        SampleData.harbourJazz.copy(
            id = "0a1b2c3d-0000-4000-8000-%012d".format(Locale.ROOT, n),
            name = name,
        )

    private fun onPage(destination: Destination) = hasTestTag(destination.toString())

    /** Opens [name]'s tab, from the bottom bar or the rail. */
    private fun tab(name: String) {
        compose
            .onNode(
                hasText(name) and
                    hasClickAction() and
                    hasAnyAncestor(
                        hasTestTag(FrameTags.BOTTOM_BAR) or hasTestTag(FrameTags.RAIL),
                    ),
            )
            .performClick()
        compose.waitForIdle()
    }

    /** Opens the page of the Stations home page's section [title], scrolled into view first. */
    private fun section(title: String) {
        val header = isHeading() and hasText(title)
        compose
            .onNode(hasScrollToIndexAction() and hasAnyAncestor(onPage(Destination.Stations)))
            .performScrollToNode(header)
        compose.onNode(header).performClick()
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

    /** What each page drew where it should not, so that one test reports every page. */
    private val problems = mutableListOf<String>()

    private fun check(page: String, matcher: SemanticsMatcher) {
        try {
            compose.assertScrollsClear(matcher, PHONE_SYSTEM_BARS)
        } catch (e: AssertionError) {
            problems += "On $page: ${e.message}"
        }
    }

    private fun report() {
        if (problems.isNotEmpty()) throw AssertionError(problems.joinToString("\n"))
    }

    private companion object {
        const val SEARCH = "found"
        const val STATIONS = 40
        const val WAIT = 5_000L
    }
}
