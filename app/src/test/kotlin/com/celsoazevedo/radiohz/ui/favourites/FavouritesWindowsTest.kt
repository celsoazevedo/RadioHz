package com.celsoazevedo.radiohz.ui.favourites

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.PHONE_SYSTEM_BARS
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.SystemBars
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.assertScrollsClear
import com.celsoazevedo.radiohz.testing.isWholeOnOneLine
import com.celsoazevedo.radiohz.testing.laidOutAgain
import com.celsoazevedo.radiohz.testing.setContentUnder
import com.celsoazevedo.radiohz.testing.textLayouts
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.ProvidePageLayout
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.format.formatCount
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.util.Locale
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The Favourites page at every window size, text size and pseudo-locale
 * (docs/features/favourites.md, window sizes; docs/design-system.md, adaptive layout and text
 * length): the grid's tiles across and their size, names in other scripts and directions, the
 * list's columns, the reorder handles, the sort line, every state, and scrolling clear of the
 * header and what is below the page.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class FavouritesWindowsTest(private val shown: Shown) {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** Sets the window, text size and language before the activity starts. */
    private val window = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                RuntimeEnvironment.setQualifiers(
                    "+${shown.language}-w${shown.width}dp-h${shown.height}dp",
                )
                RuntimeEnvironment.setFontScale(shown.fontScale)
                base.evaluate()
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(window).around(compose)

    private val graph = TestAppGraph()

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private val onPage = hasTestTag(Destination.Favourites.toString())

    private fun dp(px: Float) = px / compose.density.density

    @Test
    fun theGridFitsTheWindow() {
        showApp(NAMES.asFavourites(), FavouritesView.Grid)
        val tiles = tiles(NAMES)

        val firstRow = tiles.filter { abs(it.top - tiles.first().top) < 1f }
        assertEquals("tiles across", shown.across, firstRow.size)
        tiles.forEach { assertEquals("tile width", shown.tile, dp(it.width), 1f) }
        // The first favourite starts the row: at the left, or at the right when right to left.
        val (first, second) = firstRow
        assertTrue(
            "the grid's order follows the direction",
            (first.left > second.left) == shown.rightToLeft,
        )

        // Each name takes its direction from its own first letter, whatever the page's.
        assertEquals(ResolvedTextDirection.Rtl, direction(SampleData.rightToLeft))
        assertEquals(ResolvedTextDirection.Ltr, direction(SampleData.harbourJazz))
        // In the second row, which a small phone at large text shows only once scrolled to.
        val grid = compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(onPage))
        grid.performScrollToKey(SampleData.longName.id)
        val longName = nameText(SampleData.longName)
        val laidOut = laidOutAgain(textLayouts(longName).single())
        assertEquals("the long name's lines", 2, laidOut.lineCount)
        assertTrue("the long name ends in an ellipsis", laidOut.didExceedMaxLines)
        assertEquals(
            listOf(SampleData.longName.name),
            longName.config[SemanticsProperties.Text].map { it.text },
        )
        grid.performScrollToIndex(0)
        compose.assertNoTextCutOff()
        assertNoWordBrokenOutside(names = true)

        startReordering(SampleData.harbourJazz)
        // The first row's, which shows whole in every window.
        NAMES.take(shown.across).forEach { station ->
            val tile = tiles(listOf(station)).single()
            val handle = checkNotNull(handle(station))
            val start =
                if (shown.rightToLeft) tile.right - handle.right else handle.left - tile.left
            assertEquals("the handle's width", 48f, dp(handle.width), 0.5f)
            assertEquals("the handle's height", 48f, dp(handle.height), 0.5f)
            assertEquals("the handle at the tile's start", 0f, dp(start), 0.5f)
            assertEquals("the handle at the tile's top", 0f, dp(handle.top - tile.top), 0.5f)
            // On the logo, which is as tall as the tile is wide, so clear of the name; and clear
            // of the playing badge, 28 dp inside 6 dp of the logo's top end corner (Cards.kt).
            assertTrue("the handle on the logo", handle.bottom <= tile.top + tile.width)
            assertTrue("the handle clear of the badge", dp(tile.width - handle.width) >= 34f)
        }
        val done = compose.onNode(hasText(string(R.string.favourites_done)) and hasClickAction())
        val title = compose.onNode(isHeading() and hasText(string(R.string.tab_favourites)))
        assertTrue(
            "Done in the title row",
            done.fetchSemanticsNode().boundsInRoot.center.y in
                title.fetchSemanticsNode().boundsInRoot.let { it.top..it.bottom },
        )
        compose.assertNoTextCutOff()
    }

    @Test
    fun theListFitsTheWindow() {
        showApp(NAMES.asFavourites(), FavouritesView.List)
        val rows = tiles(NAMES)

        val columns = rows.map { it.left }.distinctBy { (it / 4).toInt() }.size
        assertEquals("columns", shown.listColumns ?: shown.layout.stationColumns, columns)
        assertEquals(ResolvedTextDirection.Rtl, direction(SampleData.rightToLeft))
        assertEquals(ResolvedTextDirection.Ltr, direction(SampleData.harbourJazz))
        compose.assertNoTextCutOff()
        assertNoWordBrokenOutside(names = false)
    }

    /**
     * The page alone, at its width in the window: in the whole frame, windows with the Now playing
     * pane fail on a fault outside the page (eachThreeDotButtonReadsApart).
     */
    @Test
    fun everyStateIsAccessible() {
        graph.favourites.put(SampleData.favourites)
        graph.player.state.value = SampleData.playing
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        showPage()
        checkState("the grid")

        compose.onNode(favourite(SampleData.nowherePop)).performTouchInput { longClick() }
        checkState("the press-and-hold menu")
        compose.onNode(hasText(string(R.string.favourites_reorder))).performClick()
        checkState("reorder mode in the grid")
        compose
            .onNode(hasText(string(R.string.favourites_done)) and hasClickAction())
            .performClick()

        graph.settings.settings.value = Settings(favouritesView = FavouritesView.List)
        compose.waitForIdle()
        checkState("the list")

        val yourOrder = string(R.string.favourites_sort_your_order)
        compose.onNode(hasContentDescription(string(R.string.sort_by, yourOrder))).performClick()
        checkState("the sort menu")
        compose.onNode(hasText(yourOrder) and hasAnyAncestor(isPopup())).performClick()

        val nowhere =
            isolated(
                SampleData.nowherePop.name,
                compose.activity.resources.configuration.locales[0],
            )
        compose
            .onNode(hasContentDescription(string(R.string.remove_station_from_favourites, nowhere)))
            .performClick()
        checkState("the question before a removal")
        compose.onNode(hasText(string(R.string.remove)) and hasClickAction()).performClick()
        val undo = string(R.string.undo)
        compose.waitUntilAtLeastOneExists(hasText(undo), WAIT)
        val message = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
        val messageBounds = message.fetchSemanticsNode().boundsInRoot
        val left = SampleData.favourites.map { it.station } - SampleData.nowherePop
        val under = tiles(left)
        if (under.none { messageBounds.intersect(it) == it }) {
            checkState("the Undo snackbar")
            // Gone, so that it covers no rows below.
            compose.onNode(hasText(undo) and hasClickAction()).performClick()
        } else {
            // The message lies over whole rows, as in en-XA at 200% on a 320 dp phone, where it is
            // several lines tall over a list that cannot scroll, and as it does over the last rows
            // at the end of any list. That is Material's snackbar, kept as Material makes it
            // (docs/design-system.md, motion), and not a fault: the user's own tap brought it, and
            // WCAG 2.2 lets what the user opened cover what has focus (2.4.11, note); it goes by
            // itself after 6 seconds, or as long as Android's Time to take action asks; and screen
            // readers, which cannot reach the rows under it meanwhile, can dismiss it without
            // undoing, by the action Material gives it (SnackbarHost, Material3 1.5).
            checkState("the Undo snackbar", accessible = false)
            message.performSemanticsAction(SemanticsActions.Dismiss)
            compose.waitUntilDoesNotExist(hasText(undo), WAIT)
            assertEquals(emptyList<Rect>(), tiles(listOf(SampleData.nowherePop)))
        }
        compose.waitUntilDoesNotExist(hasText(undo), WAIT)
        // Every row can be reached once the message has gone.
        checkState("the list once the message has gone")

        graph.favourites.put(manyFavourites(5_000))
        compose.waitForIdle()
        val counted = formatCount(compose.activity.resources, R.plurals.favourites_stations, 5_000)
        val count = compose.onNode(hasText(counted), useUnmergedTree = true)
        val switch = compose.onNode(hasContentDescription(string(R.string.favourites_show_grid)))
        val bounds = switch.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "the view switch inside the page",
            bounds.left >= 0f && dp(bounds.right) <= shown.page + 0.5f,
        )
        // The count keeps one line wherever its room, from its start to the switch, holds it. Where
        // it is wider than that, as in en-XA at 200% on a 320 dp phone, it has the line under the
        // sort button to itself and wraps there between words, as text does (checkState).
        val counter = count.fetchSemanticsNode()
        val room =
            if (shown.rightToLeft) counter.boundsInRoot.right - bounds.right
            else bounds.left - counter.boundsInRoot.left
        if (textLayouts(counter).single().multiParagraph.intrinsics.maxIntrinsicWidth <= room) {
            count.assert(isWholeOnOneLine())
        } else {
            val button = compose.onNode(hasContentDescription(string(R.string.sort_by, yourOrder)))
            assertTrue(
                "the count under the sort button",
                counter.boundsInRoot.top >= button.fetchSemanticsNode().boundsInRoot.bottom,
            )
        }
        // Text only: where the longer count makes the sort line taller, the list composes its next
        // row ahead without placing it, which assertAccessible takes for a row covered whole.
        checkState("the sort line with 5,000 favourites", accessible = false)

        graph.favourites.put(emptyList())
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.favourites_empty)), WAIT)
        checkState("the empty page")

        graph.favourites.reads.value = Reads.Fail
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.favourites_error)), WAIT)
        checkState("the error")

        if (problems.isNotEmpty()) throw AssertionError(problems.joinToString("\n"))
    }

    @Test
    fun theListScrollsClear() {
        showApp(manyFavourites(60), FavouritesView.List, shown.bars)
        compose.assertScrollsClear(onPage, shown.bars)
    }

    @Test
    fun theGridScrollsClear() {
        showApp(manyFavourites(60), FavouritesView.Grid, shown.bars)
        compose.assertScrollsClear(onPage, shown.bars)
    }

    @Test
    fun theSortLineLeavesRoomForTheSortButton() {
        graph.favourites.put(manyFavourites(5_000))
        showPage()
        val yourOrder = string(R.string.favourites_sort_your_order)
        val button = compose.onNode(hasContentDescription(string(R.string.sort_by, yourOrder)))
        assertTrue(
            "the sort button's width",
            dp(button.fetchSemanticsNode().boundsInRoot.width) >= 48f,
        )
        compose.assertNoTextCutOff()
        assertEquals(emptyList<BrokenWord>(), brokenWords().filter { it.text == yourOrder })
    }

    @Test
    fun gridNamesKeepTheirWordsWhole() {
        showApp(NAMES.asFavourites(), FavouritesView.Grid)
        val words = brokenWords().filter { it.text in NAMES.map(Station::name) - UNSPACED }
        assertEquals(emptyList<BrokenWord>(), words)
    }

    @Test
    fun theTitleKeepsItsWordsWhole() {
        showApp(SampleData.favourites, FavouritesView.Grid)
        startReordering(SampleData.harbourJazz)
        val words = brokenWords().filter { it.text == string(R.string.tab_favourites) }
        assertEquals(emptyList<BrokenWord>(), words)
    }

    @Test
    fun eachThreeDotButtonReadsApart() {
        showApp(SampleData.favourites, FavouritesView.Grid)
        compose
            .onAllNodes(hasContentDescription(string(R.string.more_options)))
            .assertCountEquals(1)
    }

    @Test
    fun aTileCutByTheGridsEdgeKeepsItsName() {
        graph.favourites.put(manyFavourites(30))
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        showPage()
        val grid = compose.onNode(hasScrollToIndexAction())
        val viewport = grid.fetchSemanticsNode().boundsInRoot
        val tiles =
            compose
                .onAllNodes(
                    hasClickAction() and
                        hasAnyAncestor(onPage) and
                        hasText("Station", substring = true),
                )
                .fetchSemanticsNodes()
                .map { it.boundsInRoot }
        val rows = tiles.map { it.top }.distinct().sorted()
        val stride = rows[1] - rows[0]
        val half = tiles.first().width / 2
        // Scrolls so that the grid's lower edge crosses a row of logos at half their height.
        val by =
            generateSequence(rows[0]) { it + stride }
                .map { it + half - viewport.bottom }
                .first { it > 0f }
        grid.performSemanticsAction(SemanticsActions.ScrollBy) { assertTrue(it(0f, by)) }
        compose.assertAccessible()
    }

    /** What each state lacks, so that one test reports every state. */
    private val problems = mutableListOf<String>()

    /**
     * What shows is [accessible] (or, if not asked, keeps its text whole) and keeps its words
     * whole, but where tests of their own look.
     */
    private fun checkState(state: String, accessible: Boolean = true) {
        try {
            if (accessible) compose.assertAccessible() else compose.assertNoTextCutOff()
            assertNoWordBrokenOutside(names = true)
        } catch (e: AssertionError) {
            problems += "In $state: ${e.message}"
        }
    }

    /** The page alone, at its own width beside the frame's parts, in the window's layout. */
    private fun showPage() {
        compose.showComponents(
            logos = graph.logoStore,
            player = graph.player,
            favourites = graph.favourites,
        ) {
            CompositionLocalProvider(LocalWindowLayout provides shown.layout) {
                // With the page's width and text size, as the frame gives its pages, from which
                // the list takes its columns.
                Box(Modifier.width(shown.page.dp)) {
                    ProvidePageLayout {
                        val model = viewModel {
                            FavouritesViewModel(graph.favourites, graph.settings, graph.player)
                        }
                        FavouritesScreen(model, RecordingNavigator())
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    /**
     * The whole app, playing Harbour Jazz, open on Favourites with [favourites] in [view], under
     * [bars] if given.
     */
    private fun showApp(
        favourites: List<Favourite>,
        view: FavouritesView,
        bars: SystemBars? = null,
    ) {
        graph.favourites.put(favourites)
        graph.player.state.value = SampleData.playing
        graph.settings.settings.value = Settings(favouritesView = view)
        if (bars == null) compose.setContent { RadioHzApp(graph) }
        else compose.setContentUnder(bars) { RadioHzApp(graph) }
        compose
            .onNode(
                hasText(string(R.string.tab_favourites)) and
                    hasClickAction() and
                    hasAnyAncestor(hasTestTag(FrameTags.BOTTOM_BAR) or hasTestTag(FrameTags.RAIL)),
            )
            .performClick()
        compose.waitUntilAtLeastOneExists(
            favourite(favourites.first().station) and hasAnyAncestor(onPage),
            WAIT,
        )
    }

    /** The bounds of each of [stations]' rows or tiles on the page, of those composed. */
    private fun tiles(stations: List<Station>): List<Rect> = stations.mapNotNull { station ->
        compose
            .onAllNodes(favourite(station) and hasAnyAncestor(onPage))
            .fetchSemanticsNodes()
            .firstOrNull()
            ?.boundsInRoot
    }

    private fun nameText(station: Station): SemanticsNode =
        compose
            .onNode(
                hasText(station.name) and hasAnyAncestor(onPage) and hasClickAction().not(),
                useUnmergedTree = true,
            )
            .fetchSemanticsNode()

    private fun direction(station: Station) =
        textLayouts(nameText(station)).single().getParagraphDirection(0)

    private fun handle(station: Station): Rect? =
        compose
            .onAllNodes(hasTestTag(dragHandleTag(station.id)), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .firstOrNull()
            ?.boundsInRoot

    private fun startReordering(station: Station) {
        compose.onNode(favourite(station) and hasAnyAncestor(onPage)).performTouchInput {
            longClick()
        }
        compose.onNode(hasText(string(R.string.favourites_reorder))).performClick()
        compose.waitForIdle()
    }

    /** A text that breaks a line inside [word]. */
    data class BrokenWord(val text: String, val word: String)

    /** The words broken across lines, as [assertNoWordBroken] reports them. */
    private fun brokenWords(): List<BrokenWord> =
        try {
            compose.assertNoWordBroken()
            emptyList()
        } catch (e: AssertionError) {
            e.message
                .orEmpty()
                .lines()
                .drop(1)
                .filter { it.isNotBlank() }
                .map {
                    BrokenWord(
                        it.substringAfter("(\"").substringBefore("\") breaks"),
                        it.substringAfter("breaks \"").removeSuffix("\""),
                    )
                }
        }

    /**
     * No word is broken across lines but in names written without spaces between words, which break
     * anywhere, in the page title and the sort button, which have tests of their own, and in the
     * station names if [names], which have one in the grid.
     */
    private fun assertNoWordBrokenOutside(names: Boolean) {
        val skipped = buildSet {
            addAll(UNSPACED)
            if (names) addAll(NAMES.map { it.name } + SampleData.stations.map { it.name })
            add(string(R.string.tab_favourites))
            add(string(R.string.favourites_sort_your_order))
        }
        assertEquals(emptyList<BrokenWord>(), brokenWords().filter { it.text !in skipped })
    }

    /**
     * A window the Favourites page is shown in: [width] by [height] dp, at [fontScale], in
     * [language] (a locale qualifier, with "-ldrtl" for a right-to-left one). [across] is the
     * number of tiles a grid row holds there and [tile] the width of each tile, its logo square, in
     * dp, as measured in the whole frame.
     */
    class Shown(
        private val name: String,
        val width: Int,
        val height: Int,
        val across: Int,
        val tile: Float,
        val fontScale: Float = 1f,
        val language: String = "en-rGB",
        val listColumns: Int? = null,
    ) {
        /** The window's layout, as the frame works it out from its size. */
        val layout =
            WindowLayout(
                width =
                    when {
                        width >= 840 -> WidthClass.Expanded
                        width >= 600 -> WidthClass.Medium
                        else -> WidthClass.Compact
                    },
                large = width >= 1200,
                short = height < 480,
            )

        /**
         * The page's own width: the window less the rail (96 dp) and the Now playing pane (408 dp).
         */
        val page = width - (if (layout.rail) 96 else 0) - (if (layout.pane) 408 else 0)

        /** The system bars over the window: gesture navigation's bar on a phone held sideways. */
        val bars = if (layout.short) SystemBars(24.dp, 24.dp) else PHONE_SYSTEM_BARS

        val rightToLeft = language.endsWith("ldrtl")

        override fun toString() = name
    }

    companion object {
        /** These stations as favourites, in this order. */
        private fun List<Station>.asFavourites() = mapIndexed { i, it ->
            Favourite(it, i, SampleData.NOW, null)
        }

        private const val WAIT = 5_000L

        private fun station(n: Int, name: String) =
            SampleData.harbourJazz.copy(
                id = "0a1b2c3d-0000-4000-a000-%012d".format(Locale.ROOT, n),
                name = name,
                favicon = "",
            )

        /** Names in scripts that put no spaces between words. */
        private val UNSPACED_STATIONS =
            listOf(
                station(1, "中央人民广播电台音乐之声"),
                station(2, "エフエム東京ミュージック"),
                station(3, "สถานีวิทยุกระจายเสียงแห่งประเทศไทย"),
            )

        val UNSPACED = UNSPACED_STATIONS.map { it.name }.toSet()

        /** Latin with a logo, Arabic, a long name, Devanagari, an emoji, and the unspaced ones. */
        val NAMES =
            listOf(
                SampleData.harbourJazz,
                SampleData.rightToLeft,
                SampleData.nowherePop,
                SampleData.longName,
                station(4, "आकाशवाणी विविध भारती"),
                station(5, "Radio 🎷 Jazz Lounge"),
            ) + UNSPACED_STATIONS

        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<Array<Any>> =
            listOf(
                    Shown("320 dp", 320, 640, across = 3, tile = 88f),
                    Shown("360 dp", 360, 640, across = 3, tile = 101.3f),
                    Shown("411 dp", 411, 891, across = 3, tile = 118.3f),
                    // Beside the rail the page is 504 dp: two columns would be narrower than the
                    // 276 dp
                    // a station row needs, so the list shows one.
                    Shown("600 dp", 600, 900, across = 4, tile = 109f, listColumns = 1),
                    Shown("700 dp", 700, 900, across = 4, tile = 134f),
                    Shown("840 dp", 840, 610, across = 5, tile = 133f),
                    Shown("1,200 dp", 1200, 800, across = 5, tile = 124.75f),
                    Shown("1,280 dp", 1280, 800, across = 5, tile = 140.75f),
                    // Without the system bars, as here, the grid has room for a row of five and
                    // the start of the next; under them, six across (FavouritesGridTest).
                    Shown("sideways", 891, 411, across = 5, tile = 143f),
                    Shown("320 dp at 200%", 320, 640, across = 2, tile = 138f, fontScale = 2f),
                    Shown("360 dp at 200%", 360, 640, across = 2, tile = 158f, fontScale = 2f),
                    Shown("411 dp at 200%", 411, 891, across = 3, tile = 118.3f, fontScale = 2f),
                    Shown(
                        "600 dp at 200%",
                        600,
                        900,
                        across = 4,
                        tile = 109f,
                        fontScale = 2f,
                        listColumns = 1,
                    ),
                    // Beside the rail the page is 604 dp: two columns, each of 302 dp with its
                    // group's margins, would be narrower than the 372 dp a station row needs at
                    // 200%, so the list shows one. Two return from 840 dp, as at 1,280 dp.
                    Shown(
                        "700 dp at 200%",
                        700,
                        900,
                        across = 4,
                        tile = 134f,
                        fontScale = 2f,
                        listColumns = 1,
                    ),
                    Shown(
                        "1,280 dp at 200%",
                        1280,
                        800,
                        across = 5,
                        tile = 140.75f,
                        fontScale = 2f,
                    ),
                    Shown("320 dp, en-XA", 320, 640, 3, 88f, language = "en-rXA"),
                    Shown("320 dp, en-XA at 200%", 320, 640, 2, 138f, 2f, "en-rXA"),
                    Shown("320 dp, ar-XB", 320, 640, 3, 88f, language = "ar-rXB-ldrtl"),
                    Shown("320 dp, ar-XB at 200%", 320, 640, 2, 138f, 2f, "ar-rXB-ldrtl"),
                    Shown("1,280 dp, en-XA", 1280, 800, 5, 140.75f, language = "en-rXA"),
                    Shown("1,280 dp, ar-XB", 1280, 800, 5, 140.75f, language = "ar-rXB-ldrtl"),
                )
                .map { arrayOf(it) }
    }
}
