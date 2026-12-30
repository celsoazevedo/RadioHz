package com.celsoazevedo.radiohz.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.SystemBars
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.setContentUnder
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.DestinationTest
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import com.celsoazevedo.radiohz.ui.player.ARTWORK_TAG
import com.celsoazevedo.radiohz.ui.player.PLAYER_DETAILS_TAG
import java.time.Duration
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The lines the rail, the pages and the player share on every window with a rail
 * (docs/design-system.md, the shared lines), measured in the whole frame on every page the app has,
 * so that a new page that breaks one fails: a new destination joins [DestinationTest.SAMPLES], and
 * is measured here with the rest. In dp, under a status bar of 24 and a navigation bar of 32:
 * 1. the page's title, its header's buttons, the rail's first icon and the pane's header are
 *    centred on one line, 52 down;
 * 2. what is under the header starts at 80, and so does the pane's logo;
 * 3. a page's lists run to the window's lower edge, or to the mini player, and the pane ends at the
 *    navigation bar;
 * 4. 16 stands between the rail and a page's cards, between two columns, between the page and the
 *    pane, between the pane and the window's edge, and inside the pane.
 */
@RunWith(AndroidJUnit4::class)
class SharedLinesTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph()

    /** What is off its line, so that one test reports every page. */
    private val problems = mutableListOf<String>()

    /** A tablet held sideways, with the pane. */
    @Test @Config(qualifiers = "en-rGB-w1280dp-h800dp") fun onATablet() = everyPage()

    /** The narrowest window with the pane. */
    @Test @Config(qualifiers = "en-rGB-w1200dp-h800dp") fun besideTheNarrowestPages() = everyPage()

    /** A tablet held upright, with the mini player under the pages. */
    @Test @Config(qualifiers = "en-rGB-w800dp-h1280dp") fun onATabletUpright() = everyPage()

    /** The same with nothing loaded: nothing but the navigation bar is under the pages. */
    @Test
    @Config(qualifiers = "en-rGB-w800dp-h1280dp")
    fun onATabletUprightWithNothingLoaded() = everyPage(playing = false)

    /** A phone held sideways, with the mini player. */
    @Test @Config(qualifiers = "en-rGB-w891dp-h411dp") fun onAPhoneSideways() = everyPage()

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp")
    fun onAPhoneSidewaysWithNothingLoaded() = everyPage(playing = false)

    /** At large text, and in a script with taller letters, the rail's icon is where it was. */
    @Test
    @Config(qualifiers = "en-rGB-w1280dp-h800dp", fontScale = 2f)
    fun theRailsFirstIconWithLargeText() = theRailsFirstIcon()

    @Test
    @Config(qualifiers = "ar-w1280dp-h800dp")
    fun theRailsFirstIconInArabic() = theRailsFirstIcon()

    private fun theRailsFirstIcon() {
        compose.setContentUnder(SystemBars(STATUS_BAR.dp, NAVIGATION_BAR.dp)) { RadioHzApp(graph) }
        assertEquals(HEADER_LINE, railIconMiddle(), 1f)
    }

    private fun everyPage(playing: Boolean = true) {
        fill()
        if (playing) graph.player.state.value = SampleData.playing
        val asked = Channel<Destination>(Channel.UNLIMITED)
        compose.setContentUnder(SystemBars(STATUS_BAR.dp, NAVIGATION_BAR.dp)) {
            RadioHzApp(graph, asked.receiveAsFlow())
        }
        checkFrame()
        val pages =
            DestinationTest.SAMPLES - Destination.NowPlaying +
                Destination.History(HistoryTab.Tracks) +
                Destination.History(HistoryTab.Recordings)
        for (page in pages) {
            asked.trySend(page)
            val shown = hasTestTag(page.toString())
            compose.waitUntil("$page has loaded", WAIT) {
                compose.onAllNodes(shown).fetchSemanticsNodes().size == 1 &&
                    compose
                        .onAllNodes(hasContentDescription("Loading") and hasAnyAncestor(shown))
                        .fetchSemanticsNodes()
                        .isEmpty() &&
                    under(compose.onNode(shown).fetchSemanticsNode()).isNotEmpty()
            }
            compose.waitForIdle()
            checkPage(page.toString(), compose.onNode(shown).fetchSemanticsNode())
        }
        if (problems.isNotEmpty()) throw AssertionError(problems.joinToString("\n"))
    }

    /** The parts around the pages, which stay as one page replaces another. */
    private fun checkFrame() {
        val window = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val pages = bounds(FrameTags.PAGES) ?: return
        expect("the frame", "the rail's first icon", HEADER_LINE, railIconMiddle())
        expect(
            "the frame",
            "the pages' start, the rail's end",
            bounds(FrameTags.RAIL)?.right,
            pages.left,
        )
        bounds(FrameTags.MINI_PLAYER)?.let {
            val name =
                compose
                    .onNode(
                        hasText(SampleData.harbourJazz.name) and
                            hasAnyAncestor(hasTestTag(FrameTags.MINI_PLAYER)),
                        useUnmergedTree = true,
                    )
                    .fetchSemanticsNode()
                    .boundsInRoot
            // Its logo, 40 wide and 12 before the name, is a picture only, so has no node.
            expect("the mini player", "its logo's start", it.left + GAP, name.left - 12 - 40)
        }
        val pane = bounds(FrameTags.PANE)
        if (pane == null) return expect("the frame", "the pages' end", window.right, pages.right)
        expect("the pane", "its start, the pages' end", pages.right, pane.left)
        expect("the pane", "its end", window.right - GAP, pane.right)
        expect("the pane", "its top", STATUS_BAR, pane.top)
        expect("the pane", "its lower edge", window.bottom - NAVIGATION_BAR, pane.bottom)
        val inPane = hasAnyAncestor(hasTestTag(FrameTags.PANE))
        val header =
            compose.onAllNodes(isHeading() and inPane).fetchSemanticsNodes().first().boundsInRoot
        expect("the pane", "its header's middle", HEADER_LINE, header.center.y)
        expect("the pane", "its header's start", pane.left + GAP, header.left)
        val artwork = bounds(ARTWORK_TAG) ?: return problems.plusAssign("The pane has no logo")
        expect("the pane", "its logo's top", CONTENT_LINE, artwork.top)
        expect("the pane", "its logo's start", pane.left + GAP, artwork.left)
        expect("the pane", "its logo's end", pane.right - GAP, artwork.right)
        expect("the pane", "its text's start", pane.left + GAP, bounds(PLAYER_DETAILS_TAG)?.left)
    }

    /** The middle of the indicator behind the rail's first icon, the selected one, as drawn. */
    private fun railIconMiddle(): Float {
        val rail = compose.onNodeWithTag(FrameTags.RAIL).captureToImage().toPixelMap()
        // Beside the icon, on the indicator, 56 wide in the middle of the rail.
        val x = rail.width / 2 - 24
        val page = rail[0, 0]
        val top = (0 until rail.height).first { rail[x, it] != page }
        val bottom = (top until rail.height).first { rail[x, it] == page }
        return (top + bottom) / 2f
    }

    /** One [page], by its [name]: its header, where what is under it starts and ends, its sides. */
    private fun checkPage(name: String, page: SemanticsNode) {
        val area = page.boundsInRoot
        val header = all(page).filter { it.boundsInRoot.isDrawn() && it.bottom <= CONTENT_LINE }
        if (header.none { it.config.contains(SemanticsProperties.Heading) }) {
            problems += "$name has no title over $CONTENT_LINE"
        }
        header
            .filter {
                it.config.contains(SemanticsProperties.Heading) ||
                    it.config.contains(SemanticsActions.OnClick)
            }
            .forEach { expect(name, it.label(), HEADER_LINE, it.boundsInRoot.center.y) }

        val content = under(page)
        val scrolls = content.filter { it.scrollsDown() }
        val first = content.minOf { it.boundsInRoot.top }
        // A state's message, centred, starts lower; a small button's touch target reaches up.
        if (scrolls.isNotEmpty() && first !in CONTENT_LINE..CONTENT_LINE + 4) {
            problems += "$name: what is under the header starts at $first, not $CONTENT_LINE"
        }
        val end = bounds(FrameTags.MINI_PLAYER)?.top ?: bounds(FrameTags.PAGES)!!.bottom
        scrolls.forEach { expect(name, "the list's lower edge", end, it.bottom) }

        // What stands over the lists, as a search bar, then what is in each.
        val inLists = scrolls.flatMap { listOf(it) + all(it) }.map { it.id }.toSet()
        content
            .filter { node -> node.id !in inLists && scrolls.none { it.isUnder(node) } }
            .filter { it.boundsInRoot.width > area.width / 2 }
            .filterNot { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
            .forEach { checkSides(name, it, area) }
        scrolls.forEach { list ->
            list.children.forEach { checkSides(name, it, list.boundsInRoot) }
        }
    }

    /**
     * [node]'s sides, in a list or a page that takes [area]: a card or a button on the margins, or
     * in one of two columns with the gap between them; a text on the margins, or a margin further
     * in, in line with the text inside the cards; or something centred. A node that takes the whole
     * width, or half of it, holds others, whose sides are checked, or is a heading's touch target.
     */
    private fun checkSides(page: String, node: SemanticsNode, area: Rect) {
        if (!node.boundsInRoot.isDrawn() || node.config.contains(SCROLLS_SIDEWAYS)) return
        val bounds = node.drawnBounds()
        val left = bounds.left - area.left
        val right = area.right - bounds.right
        val half = area.width / 2
        val holds = { start: Float, end: Float -> abs(left - start) <= 1 && abs(right - end) <= 1 }
        val fits = { margin: Float ->
            abs(left - margin) <= 1 && right >= margin - 1 ||
                abs(right - margin) <= 1 && left >= margin - 1
        }
        val holder = holds(0f, 0f) || holds(0f, half) || holds(half, 0f)
        if (holder) return node.children.forEach { checkSides(page, it, area) }
        val card = holds(GAP, GAP) || holds(GAP, half + GAP / 2) || holds(half + GAP / 2, GAP)
        val short = bounds.width < half - 2 * GAP
        val text = node.config.contains(SemanticsProperties.Text) && !node.isClickable()
        val inLine =
            (text || short) && (fits(GAP) || fits(2 * GAP)) ||
                abs(left - right) <= 1 && left > 2 * GAP
        if (!card && !inLine) {
            problems += "$page: ${node.label()} stands $left and $right from the sides of $area"
        }
    }

    private fun expect(where: String, what: String, line: Float?, measured: Float?) {
        if (line == null || measured == null || abs(line - measured) > 1) {
            problems += "$where: $what is at $measured, not $line"
        }
    }

    /** What the page draws under its header: the outermost nodes there. */
    private fun under(page: SemanticsNode): List<SemanticsNode> =
        all(page)
            .filter { it.id != page.id && it.boundsInRoot.isDrawn() }
            .filter { it.boundsInRoot.top >= CONTENT_LINE - 1 }

    private fun bounds(tag: String): Rect? =
        compose
            .onAllNodes(hasTestTag(tag), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .singleOrNull()
            ?.boundsInRoot
            ?.takeIf { it.isDrawn() }

    private fun all(node: SemanticsNode): List<SemanticsNode> =
        node.children.flatMap { listOf(it) + all(it) }

    private fun SemanticsNode.isUnder(other: SemanticsNode) =
        generateSequence(parent) { it.parent }.any { it.id == other.id }

    private fun SemanticsNode.scrollsDown() =
        config.contains(SemanticsProperties.VerticalScrollAxisRange)

    private fun SemanticsNode.isClickable() = config.contains(SemanticsActions.OnClick)

    /** The bounds of what the node draws: of an icon button, its icon, 24 wide in its middle. */
    private fun SemanticsNode.drawnBounds(): Rect {
        val icon =
            isClickable() &&
                boundsInRoot.width <= 48 &&
                !config.contains(SemanticsProperties.Text) &&
                config.contains(SemanticsProperties.ContentDescription)
        return if (icon) Rect(boundsInRoot.center, 12f) else boundsInRoot
    }

    private fun SemanticsNode.role() = config.getOrNull(SemanticsProperties.Role)

    private val SemanticsNode.bottom
        get() = boundsInRoot.bottom

    private fun Rect.isDrawn() = width > 0 && height > 0

    /** The node's text or label, to name it in a report. */
    private fun SemanticsNode.label(): String =
        "\"" +
            (config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
                    ?: config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull())
                .orEmpty()
                .take(40) +
            "\""

    /** Enough of everything for the pages' lists to scroll, and what the samples' pages show. */
    private fun fill() {
        val stations = (1..MANY).map { station(it, "Station $it") }
        graph.stations.put(*stations.toTypedArray())
        listOf(
                ListKey.PopularInCountry(Country("GB")),
                ListKey.PopularInCountry(Country("PT")),
                ListKey.PopularInLanguage(Language("pt", "portuguese")),
                ListKey.PopularWorldwide,
                ListKey.MostVoted,
                ListKey.NewStations,
                ListKey.Genre("jazz"),
            )
            .forEach { graph.stations.setList(it, ListState.Showing(stations)) }
        graph.references.countriesByStations.value =
            ListState.Showing(SampleData.countriesByStations)
        val own = station(1, "Mine").copy(id = SAMPLE_STATION, source = StationSource.Own)
        graph.stations.put(own)
        graph.stations.put(
            *(1..MANY)
                .map { station(100 + it, "Mine $it").copy(source = StationSource.Own) }
                .toTypedArray(),
        )
        graph.favourites.put(
            stations.mapIndexed { at, station ->
                Favourite(station, position = at, addedAt = SampleData.NOW, playedAt = null)
            },
        )
        (1..MANY).forEach { n ->
            val startedAt = SampleData.NOW.minus(Duration.ofHours(n.toLong()))
            // The newest is the one whose songs show beside the list.
            val songs = if (n == 1) MANY else 0
            graph.history.put(
                Session(
                    id = SAMPLE_SESSION - 1 + n,
                    station = stations[n - 1],
                    startedAt = startedAt,
                    endedAt = startedAt.plus(Duration.ofMinutes(50)),
                    songCount = songs,
                    sentSongInfo = true,
                ),
                (1..songs).map {
                    Track(
                        id = it.toLong(),
                        playedAt = startedAt.plus(Duration.ofMinutes(it.toLong())),
                        song = Song("Artist - Song $it", artist = "Artist", title = "Song $it"),
                        stationName = stations[n - 1].name,
                    )
                },
            )
        }
        graph.recordingIndex.put(
            *(0 until MANY)
                .map {
                    SampleData.recordingAac.copy(
                        id = SAMPLE_RECORDING + it,
                        startedAt = SampleData.NOW.minus(Duration.ofHours(it.toLong())),
                    )
                }
                .toTypedArray(),
        )
        runBlocking {
            repeat(MANY) {
                graph.alarms.save(Alarm(stationId = stations[0].id, hour = 7, minute = it))
            }
        }
        graph.opensOnStations()
    }

    private fun station(n: Int, name: String) =
        SampleData.harbourJazz.copy(
            id = "0a1b2c3d-0000-4000-8000-%012d".format(Locale.ROOT, n),
            name = name,
        )

    private companion object {
        const val STATUS_BAR = 24f
        const val NAVIGATION_BAR = 32f

        /** The middle of a header, 56 tall under the status bar, and its lower edge. */
        const val HEADER_LINE = 52f
        const val CONTENT_LINE = 80f

        /** The one gap between what stands side by side. */
        const val GAP = 16f

        /** The station, the session and the recording [DestinationTest.SAMPLES] opens. */
        const val SAMPLE_STATION = "960e57c5-0601-11e8-ae97-52543be04c81"
        const val SAMPLE_SESSION = 42L
        const val SAMPLE_RECORDING = 7L

        const val MANY = 40
        const val WAIT = 5_000L

        val SCROLLS_SIDEWAYS = SemanticsProperties.HorizontalScrollAxisRange
    }
}
