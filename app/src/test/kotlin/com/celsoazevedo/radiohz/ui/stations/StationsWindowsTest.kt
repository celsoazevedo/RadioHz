package com.celsoazevedo.radiohz.ui.stations

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.lifecycle.SavedStateHandle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.PHONE_SYSTEM_BARS
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.SystemBars
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.assertScrollsClear
import com.celsoazevedo.radiohz.testing.descendants
import com.celsoazevedo.radiohz.testing.isWholeOnOneLine
import com.celsoazevedo.radiohz.testing.laidOutAgain
import com.celsoazevedo.radiohz.testing.rowsAfterPlaceholders
import com.celsoazevedo.radiohz.testing.setContentUnder
import com.celsoazevedo.radiohz.testing.textLayouts
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.components.StationLogo
import com.celsoazevedo.radiohz.ui.components.StationRow
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.format.bitrateLabel
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.format.formatLabel
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.format.languageName
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.Dimens
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The Stations page and the station row in every window and language (docs/features/stations.md,
 * window sizes; docs/design-system.md, text length, rows and tiles, adaptive layout; docs/text.md,
 * translation). The pages are shown in the whole frame, so each has the width the frame gives it
 * and the window layout the frame works out; the row and its parts are shown alone.
 *
 * Each walk collects every problem it finds, so that one failure reports a whole window.
 */
@RunWith(AndroidJUnit4::class)
class StationsWindowsTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val locale
        get() = app.resources.configuration.locales[0]

    private fun s(@StringRes id: Int, vararg args: Any): String = app.getString(id, *args)

    /** A long country name, so its filter row and its chip over the results are long. */
    private val vincent = Country("VC")
    private val portuguese = Language("pt", "portuguese")
    private val filtered = ListKey.Search(country = vincent, language = portuguese, tag = "jazz")

    /** Rows only the full list shows past its section's eight. */
    private val more = (1..20).map { station(it, "Station $it") }

    /** Rows only the search finds. */
    private val found = (1..20).map { station(100 + it, "Found $it") }

    private fun station(n: Int, name: String, from: Station = SampleData.harbourJazz) =
        from.copy(id = "0a1b2c3d-0000-4000-8000-3000000%05d".format(Locale.ROOT, n), name = name)

    // ---------------------------------------------------------------------------------------
    // 1. Every window: the pages and the filters in the whole frame.
    // ---------------------------------------------------------------------------------------

    private val problems = mutableListOf<String>()

    private fun record(where: String, assertion: () -> Unit) {
        try {
            assertion()
        } catch (e: AssertionError) {
            problems += "In $where: ${e.message}"
        }
    }

    /** What the frame's own parts show wrongly, which is not this page's to fix; printed. */
    private val frameProblems = mutableListOf<String>()

    /**
     * Records what [assertion] finds, as [record] does, but leaves out the lines that name nodes of
     * the frame's own parts (the bottom bar, the rail, the mini player, the pane), which it prints.
     */
    private fun recordPageOnly(where: String, assertion: () -> Unit) {
        try {
            assertion()
        } catch (e: AssertionError) {
            val frame =
                listOf(FrameTags.BOTTOM_BAR, FrameTags.RAIL, FrameTags.MINI_PLAYER, FrameTags.PANE)
                    .flatMap { tag ->
                        compose
                            .onAllNodes(hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)
                            .fetchSemanticsNodes()
                            .map { it.id }
                    }
                    .toSet()
            val lines = e.message.orEmpty().lines()
            val (inFrame, onPage) =
                lines.drop(1).partition { line ->
                    NODE.find(line)?.groupValues?.get(1)?.toInt() in frame
                }
            if (inFrame.isNotEmpty()) frameProblems += "In $where (the frame): $inFrame"
            if (onPage.isNotEmpty()) {
                problems += "In $where: ${lines.first()}\n" + onPage.joinToString("\n")
            }
        }
    }

    private fun report() {
        if (frameProblems.isNotEmpty()) {
            println("Frame problems:\n" + frameProblems.joinToString("\n"))
        }
        if (problems.isNotEmpty()) throw AssertionError(problems.joinToString("\n"))
    }

    /** The format and bitrate labels of every station shown, in the locale under test. */
    private val isQualityLabel
        get() =
            (SampleData.stations + more + found)
                .flatMap {
                    listOfNotNull(formatLabel(it.codec), bitrateLabel(app.resources, it.bitrate))
                }
                .toSet()
                .let { labels ->
                    SemanticsMatcher("a format or bitrate label") { node ->
                        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any {
                            it.text in labels
                        }
                    }
                }

    /** Nothing cut off, no word broken, each label whole on one line. */
    private fun checkTexts(where: String) {
        compose.waitForIdle()
        recordPageOnly(where) { compose.assertNoTextCutOff() }
        recordPageOnly(where) { compose.assertNoWordBroken() }
        record(where) {
            compose.onAllNodes(isQualityLabel, useUnmergedTree = true).assertAll(isWholeOnOneLine())
        }
    }

    private fun checkScrolls(where: String, page: SemanticsMatcher, bars: SystemBars) {
        record(where) { compose.assertScrollsClear(page, bars) }
    }

    /**
     * Every control in the window on top (the filters' sheet) is inside the window, or inside
     * something that scrolls it into view.
     */
    private fun checkReachable(where: String) {
        compose.waitForIdle()
        val root = compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().last()
        val bottom = root.boundsInRoot.bottom
        val unreachable =
            descendants(root)
                .filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
                .filter { it.positionInRoot.y + it.size.height > bottom + 1f }
                .filter { node ->
                    generateSequence(node.parent) { it.parent }
                        .none { it.config.getOrNull(SemanticsActions.ScrollBy) != null }
                }
        if (unreachable.isNotEmpty()) {
            problems +=
                "In $where: cannot be reached, below the window's bottom (y = $bottom) with " +
                    "nothing that scrolls: " +
                    unreachable.joinToString { "\"${it.words()}\" at y = ${it.positionInRoot.y}" }
        }
    }

    private fun SemanticsNode.words(): String =
        descendants(this)
            .flatMap {
                it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } +
                    it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            }
            .joinToString(" ")

    private fun onPage(destination: Destination) = hasTestTag(destination.toString())

    /** The whole app under [bars], with the home sections, the lists and the filters' data. */
    private fun showFrame(bars: SystemBars) {
        graph.withHomeSections()
        graph.stations.put(*(more + found).toTypedArray())
        graph.stations.setList(
            ListKey.PopularWorldwide,
            ListState.Showing(SampleData.stations + more),
        )
        graph.stations.setList(filtered, ListState.Showing(found))
        graph.references.countries =
            listOf(Country("PT"), Country("GB"), vincent, Country("BA"), Country("GS"))
        graph.references.languages.value =
            ListState.Showing(listOf(portuguese, Language("de", "german"), Language("ast", "")))
        graph.player.state.value = SampleData.playing
        compose.setContentUnder(bars) { RadioHzApp(graph) }
        compose.waitUntilAtLeastOneExists(
            hasScrollToIndexAction() and hasAnyAncestor(onPage(Destination.Stations)),
            WAIT,
        )
    }

    private fun click(matcher: SemanticsMatcher) =
        compose.onNode(matcher).performSemanticsAction(SemanticsActions.OnClick)

    private fun filterRow(@StringRes name: Int) = hasClickAction() and hasText(s(name))

    private fun choice(label: String) = hasText(label) and hasRole(Role.RadioButton)

    /** Scrolls the open page of choices to [label] and chooses it. */
    private fun choose(label: String) {
        compose.scrollChoicesTo(label)
        click(choice(label))
    }

    private fun openFilters() = click(hasContentDescription(s(R.string.stations_filters)))

    /** Sets the three filters through the sheet, with its own actions, and closes it. */
    private fun setEveryFilter() {
        openFilters()
        click(filterRow(R.string.stations_filter_country))
        choose(countryName(vincent, locale))
        click(filterRow(R.string.stations_filter_language))
        choose(languageName(portuguese, locale))
        click(filterRow(R.string.stations_filter_genre))
        choose(s(R.string.stations_genre_jazz))
        click(hasContentDescription(s(R.string.stations_close)))
    }

    /**
     * The home page, a full list, and the Genres and Countries pages: nothing cut off, no word
     * broken, the labels whole, and each list of stations scrolls clear of the header and of what
     * is below the page.
     */
    private fun checkPages(bars: SystemBars = PHONE_SYSTEM_BARS) {
        showFrame(bars)
        checkTexts("the home page")
        checkScrolls("the home page", onPage(Destination.Stations), bars)

        val worldwide = s(R.string.stations_popular_worldwide)
        compose
            .onNode(hasScrollToIndexAction() and hasAnyAncestor(onPage(Destination.Stations)))
            .performScrollToNode(isHeading() and hasText(worldwide))
        click(isHeading() and hasText(worldwide))
        val list = onPage(Destination.StationList(ListKey.PopularWorldwide))
        val row = hasClickAction() and hasText(SampleData.harbourJazz.name) and hasAnyAncestor(list)
        compose.waitUntilAtLeastOneExists(row, WAIT)
        println("A full list's row: ${compose.onNode(row).getBoundsInRoot()}")
        checkTexts("a full list")
        checkScrolls("a full list", list, bars)

        listOf(R.string.stations_countries, R.string.stations_genres).forEach { page ->
            click(hasContentDescription(s(R.string.back)))
            compose
                .onNode(hasScrollToIndexAction() and hasAnyAncestor(onPage(Destination.Stations)))
                .performScrollToNode(isHeading() and hasText(s(page)))
            click(isHeading() and hasText(s(page)))
            checkTexts("the page ${s(page)}")
        }
        report()
    }

    /**
     * The search results under the three filters' chips: nothing cut off, no word broken, the
     * labels whole, and the results scroll clear, their last row whole above what is below.
     */
    private fun checkSearchResults(bars: SystemBars = PHONE_SYSTEM_BARS) {
        showFrame(bars)
        setEveryFilter()
        // The chips scroll away with the results, and at large text sizes can fill the page.
        val results = hasScrollToIndexAction() and hasAnyDescendant(hasText("Found 1"))
        compose.waitUntilAtLeastOneExists(results, WAIT)
        compose.onNode(hasText(countryName(vincent, locale))).assertExists()
        compose.onNode(results).performScrollToNode(hasClickAction() and hasText("Found 1"))
        checkTexts("the search results with three filters")
        checkScrolls("the search results", onPage(Destination.Stations), bars)
        report()
    }

    /**
     * The filters, each page of choices, and the filters with every filter set: nothing cut off, no
     * word broken, and every control reachable.
     */
    private fun checkFilters(bars: SystemBars = PHONE_SYSTEM_BARS) {
        showFrame(bars)
        openFilters()
        checkTexts("the filters")
        checkReachable("the filters")

        click(filterRow(R.string.stations_filter_country))
        checkTexts("the countries")
        checkReachable("the countries")
        choose(countryName(vincent, locale))

        click(filterRow(R.string.stations_filter_language))
        checkTexts("the languages")
        checkReachable("the languages")
        choose(languageName(portuguese, locale))

        click(filterRow(R.string.stations_filter_genre))
        checkTexts("the genres")
        checkReachable("the genres")
        choose(s(R.string.stations_genre_jazz))

        checkTexts("the filters, each set")
        checkReachable("the filters, each set")
        report()
    }

    private val sideways = SystemBars(statusBar = 24.dp, navigationBar = 24.dp)

    @Test @Config(qualifiers = "en-rGB-w320dp-h640dp") fun pagesAt320Dp() = checkPages()

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp")
    fun searchResultsAt320Dp() = checkSearchResults()

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp", fontScale = 2f)
    fun pagesAt320DpAnd200Percent() = checkPages()

    // docs/design-system.md, pages: the last row scrolls fully into view; the filter chips stay
    // over the results and leave them less than a row.
    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp", fontScale = 2f)
    fun searchResultsAt320DpAnd200Percent() = checkSearchResults()

    @Test @Config(qualifiers = "en-rGB-w360dp-h640dp") fun pagesAt360Dp() = checkPages()

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp")
    fun searchResultsAt360Dp() = checkSearchResults()

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp", fontScale = 2f)
    fun pagesAt360DpAnd200Percent() = checkPages()

    // docs/design-system.md, pages: the last row scrolls fully into view; the filter chips stay
    // over the results and leave them less than a row.
    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp", fontScale = 2f)
    fun searchResultsAt360DpAnd200Percent() = checkSearchResults()

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp")
    fun pagesOnAPhoneSideways() = checkPages(sideways)

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp")
    fun searchResultsOnAPhoneSideways() = checkSearchResults(sideways)

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp", fontScale = 2f)
    fun pagesOnAPhoneSidewaysAt200Percent() = checkPages(sideways)

    // docs/design-system.md, pages: the last row scrolls fully into view; the filter chips stay
    // over the results and leave them less than a row.
    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp", fontScale = 2f)
    fun searchResultsOnAPhoneSidewaysAt200Percent() = checkSearchResults(sideways)

    @Test @Config(qualifiers = "en-rGB-w600dp-h960dp") fun pagesAt600Dp() = checkPages()

    @Test
    @Config(qualifiers = "en-rGB-w600dp-h960dp")
    fun searchResultsAt600Dp() = checkSearchResults()

    // docs/quality.md, text at 200%: no broken words; two columns of 254 dp break names.
    @Test
    @Config(qualifiers = "en-rGB-w600dp-h960dp", fontScale = 2f)
    fun pagesAt600DpAnd200Percent() = checkPages()

    @Test
    @Config(qualifiers = "en-rGB-w600dp-h960dp", fontScale = 2f)
    fun searchResultsAt600DpAnd200Percent() = checkSearchResults()

    @Test @Config(qualifiers = "en-rGB-w840dp-h900dp") fun pagesAt840Dp() = checkPages()

    @Test
    @Config(qualifiers = "en-rGB-w840dp-h900dp")
    fun searchResultsAt840Dp() = checkSearchResults()

    @Test
    @Config(qualifiers = "en-rGB-w840dp-h900dp", fontScale = 2f)
    fun pagesAt840DpAnd200Percent() = checkPages()

    @Test
    @Config(qualifiers = "en-rGB-w840dp-h900dp", fontScale = 2f)
    fun searchResultsAt840DpAnd200Percent() = checkSearchResults()

    @Test @Config(qualifiers = "en-rGB-w1200dp-h800dp") fun pagesAt1200Dp() = checkPages()

    @Test
    @Config(qualifiers = "en-rGB-w1200dp-h800dp")
    fun searchResultsAt1200Dp() = checkSearchResults()

    @Test
    @Config(qualifiers = "en-rGB-w1200dp-h800dp", fontScale = 2f)
    fun pagesAt1200DpAnd200Percent() = checkPages()

    @Test
    @Config(qualifiers = "en-rGB-w1200dp-h800dp", fontScale = 2f)
    fun searchResultsAt1200DpAnd200Percent() = checkSearchResults()

    @Test @Config(qualifiers = "en-rGB-w320dp-h640dp") fun filtersAt320Dp() = checkFilters()

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp", fontScale = 2f)
    fun filtersAt320DpAnd200Percent() = checkFilters()

    @Test @Config(qualifiers = "en-rGB-w360dp-h640dp") fun filtersAt360Dp() = checkFilters()

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp", fontScale = 2f)
    fun filtersAt360DpAnd200Percent() = checkFilters()

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp")
    fun filtersOnAPhoneSideways() = checkFilters(sideways)

    // docs/design-system.md, text length: text is never cut in height, on the filters and on the
    // Country and Language pages, whose search bars leave their choices little room.
    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp", fontScale = 2f)
    fun filtersOnAPhoneSidewaysAt200Percent() = checkFilters(sideways)

    @Test @Config(qualifiers = "en-rGB-w600dp-h960dp") fun filtersAt600Dp() = checkFilters()

    @Test
    @Config(qualifiers = "en-rGB-w600dp-h960dp", fontScale = 2f)
    fun filtersAt600DpAnd200Percent() = checkFilters()

    @Test @Config(qualifiers = "en-rGB-w840dp-h900dp") fun filtersAt840Dp() = checkFilters()

    @Test
    @Config(qualifiers = "en-rGB-w840dp-h900dp", fontScale = 2f)
    fun filtersAt840DpAnd200Percent() = checkFilters()

    @Test @Config(qualifiers = "en-rGB-w1200dp-h800dp") fun filtersAt1200Dp() = checkFilters()

    @Test
    @Config(qualifiers = "en-rGB-w1200dp-h800dp", fontScale = 2f)
    fun filtersAt1200DpAnd200Percent() = checkFilters()

    /** The home page's shortcuts' labels, measured against the shortcut. */
    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp", fontScale = 2f)
    fun theShortcutsHoldTheirWholeLabelsAt320DpAnd200Percent() {
        val needed = mutableMapOf<String, Pair<Int, Int>>()
        val labels = listOf(countryName(Country("GB"), locale), s(R.string.stations_genre_country))
        graph.withHomeSections()
        val model =
            StationsViewModel(
                graph.stations,
                graph.ownStations,
                graph.references,
                graph.favourites,
                graph.settings,
                graph.player,
                SavedStateHandle(),
            )
        compose.showComponents(
            player = graph.player,
            logos = graph.logoStore,
            favourites = graph.favourites,
        ) {
            val measurer = rememberTextMeasurer()
            val style: TextStyle = MaterialTheme.typography.labelLarge
            labels.forEach {
                val size = measurer.measure(it, style).size
                needed[it] = size.width to size.height
            }
            StationsScreen(model, RecordingNavigator())
        }
        compose.waitForIdle()
        labels.forEach { label ->
            val bounds = compose.shortcut(label).fetchSemanticsNode().size
            val (width, height) = needed.getValue(label)
            assertTrue(
                "\"$label\" needs $width x $height px; its shortcut is $bounds",
                bounds.width >= width && bounds.height >= height,
            )
        }
    }

    // ---------------------------------------------------------------------------------------
    // 2. Two columns: across, then down.
    // ---------------------------------------------------------------------------------------

    private val a1 = station(201, "Alpha One")
    private val a2 = station(202, "Bravo Two", SampleData.meadowTalk)
    private val a3 = station(203, "Charlie Three", SampleData.nowherePop)

    private fun rowNode(name: String) = compose.onNode(hasClickAction() and hasText(name))

    /** A section of three stations: two on the first line, one alone on the second. */
    private fun showOddSection(layout: WindowLayout) {
        graph.stations.setList(
            ListKey.PopularInCountry(Country("GB")),
            ListState.Showing(listOf(a1, a2, a3)),
        )
        compose.showStations(graph, layout = layout)
        compose.waitUntilAtLeastOneExists(hasClickAction() and hasText(a3.name), WAIT)
    }

    /** The rows' order in the semantics tree, which screen readers follow. */
    private fun treeOrder(vararg names: String): List<String> =
        compose
            .onAllNodes(
                hasClickAction() and
                    SemanticsMatcher("one of the rows") { node ->
                        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any {
                            it.text in names
                        }
                    },
            )
            .fetchSemanticsNodes()
            .map { node ->
                node.config[SemanticsProperties.Text].first { it.text in names }.text
            }

    private fun assertAcrossThenDown(rtl: Boolean) {
        val first = rowNode(a1.name).getBoundsInRoot()
        val second = rowNode(a2.name).getBoundsInRoot()
        val third = rowNode(a3.name).getBoundsInRoot()
        assertEquals(listOf(a1.name, a2.name, a3.name), treeOrder(a1.name, a2.name, a3.name))
        assertEquals(first.top, second.top)
        if (rtl) assertTrue(second.right < first.left) else assertTrue(second.left > first.right)
        assertTrue(third.top >= first.bottom)
        // The lone row keeps the others' width and stands under the first.
        assertEquals(first.left, third.left)
        assertEquals(first.width, third.width)
    }

    /**
     * No node in the home page's list that reads nothing, such as a filler beside a lone row. Only
     * the nodes placed, which are all that accessibility services get: a room kept for what is to
     * come is laid out and never placed.
     */
    private fun assertNothingSilentInTheList() {
        val list = compose.onNode(hasScrollToIndexAction()).fetchSemanticsNode()
        val silent = list.children.filter { it.layoutInfo.isPlaced && it.words().isBlank() }
        assertTrue(
            "Children that read nothing: ${silent.map { it.boundsInRoot }}",
            silent.isEmpty(),
        )
    }

    @Test
    @Config(qualifiers = "en-rGB-w620dp-h1000dp")
    fun aSectionInTwoColumnsReadsAcrossThenDownAndItsLoneRowKeepsTheWidth() {
        showOddSection(WindowLayout(WidthClass.Medium))
        assertAcrossThenDown(rtl = false)
        assertNothingSilentInTheList()
    }

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w620dp-h1000dp")
    fun aSectionInTwoColumnsRightToLeftStartsOnTheRight() {
        showOddSection(WindowLayout(WidthClass.Medium))
        assertAcrossThenDown(rtl = true)
        assertNothingSilentInTheList()
    }

    @Test
    @Config(qualifiers = "en-rGB-w900dp-h1200dp")
    fun searchResultsInTwoColumnsReadAcrossThenDown() {
        val search = ListKey.Search("jazz")
        graph.stations.setList(search, ListState.Showing(listOf(a1, a2, a3)))
        compose.showStations(graph, layout = WindowLayout(WidthClass.Expanded))
        compose.searchFor("jazz")
        compose.waitUntilAtLeastOneExists(hasClickAction() and hasText(a3.name), WAIT)
        assertAcrossThenDown(rtl = false)
    }

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w620dp-h1000dp")
    fun aFullListInTwoColumnsRightToLeftReadsAcrossThenDown() {
        graph.stations.setList(ListKey.PopularWorldwide, ListState.Showing(listOf(a1, a2, a3)))
        compose.showStationList(
            graph,
            ListKey.PopularWorldwide,
            layout = WindowLayout(WidthClass.Medium),
        )
        compose.waitUntilAtLeastOneExists(hasClickAction() and hasText(a3.name), WAIT)
        assertAcrossThenDown(rtl = true)
    }

    // ---------------------------------------------------------------------------------------
    // 3. The row in every variant.
    // ---------------------------------------------------------------------------------------

    private val formatOnly = station(301, "Format Only", SampleData.meadowTalk).copy(bitrate = 0)
    private val bitrateOnly = station(302, "Bitrate Only", SampleData.meadowTalk).copy(codec = "")
    private val lossless =
        station(303, "Lossless", SampleData.meadowTalk).copy(codec = "FLAC", bitrate = 1411)
    private val playingName = "Playing Station"

    /** Every variant of the row in one column, as the lists show them. */
    private fun showEveryVariant() {
        compose.showComponents(logos = graph.logoStore) {
            StationRow(
                SampleData.harbourJazz,
                isFavourite = true,
                onClick = {},
                onFavouriteClick = {},
            )
            StationRow(
                SampleData.meadowTalk,
                isFavourite = null,
                onClick = {},
                onFavouriteClick = {},
            )
            StationRow(SampleData.riversideClassical, false, {}, {})
            StationRow(SampleData.nowherePop, false, {}, {})
            StationRow(SampleData.longName, false, {}, {})
            StationRow(SampleData.rightToLeft, false, {}, {})
            StationRow(formatOnly, false, {}, {})
            StationRow(bitrateOnly, false, {}, {})
            StationRow(lossless, false, {}, {})
            // As Favourites shows the playing station: no labels, the heart, "Playing now".
            StationRow(
                SampleData.longName.copy(id = "playing", name = playingName),
                isFavourite = true,
                onClick = {},
                onFavouriteClick = {},
                showLabels = false,
                playing = true,
            )
        }
        compose.waitForIdle()
    }

    private fun layoutOf(text: String): TextLayoutResult =
        textLayouts(compose.onNode(hasText(text), useUnmergedTree = true).fetchSemanticsNode())
            .single()

    private fun checkEveryVariant() {
        showEveryVariant()
        compose.assertNoTextCutOff()
        compose.assertNoWordBroken()
        val labels =
            SemanticsMatcher("a label") { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any {
                    it.text in setOf("MP3", "AAC", "AAC+", "FLAC") || it.text.endsWith(" kbps")
                }
            }
        compose.onAllNodes(labels, useUnmergedTree = true).assertAll(isWholeOnOneLine())
        compose
            .onNode(hasText(s(R.string.playing_now)), useUnmergedTree = true)
            .assert(isWholeOnOneLine())
        val long = laidOutAgain(layoutOf(SampleData.longName.name))
        assertEquals(2, long.lineCount)
        assertTrue(long.isLineEllipsized(1))
    }

    @Test @Config(qualifiers = "en-rGB-w320dp-h1200dp") fun everyRowAt320Dp() = checkEveryVariant()

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h2000dp", fontScale = 2f)
    fun everyRowAt320DpAnd200Percent() = checkEveryVariant()

    @Test @Config(qualifiers = "en-rGB-w360dp-h1200dp") fun everyRowAt360Dp() = checkEveryVariant()

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h2000dp", fontScale = 2f)
    fun everyRowAt360DpAnd200Percent() = checkEveryVariant()

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h2000dp", fontScale = 1.3f)
    fun everyRowAt360DpAnd130Percent() = checkEveryVariant()

    @Test
    @Config(qualifiers = "en-rXA-w360dp-h2000dp", fontScale = 2f)
    fun everyRowInLongAccentedTextAt200Percent() {
        showEveryVariant()
        compose.assertNoTextCutOff()
        compose.assertNoWordBroken()
    }

    @Test
    @Config(qualifiers = "en-rXA-w320dp-h1200dp")
    fun playingNowInLongAccentedTextStaysWholeAt320Dp() {
        showEveryVariant()
        compose
            .onNode(hasText(s(R.string.playing_now)), useUnmergedTree = true)
            .assert(isWholeOnOneLine())
    }

    private val arabic =
        station(
            401,
            "إذاعة الوادي الشمالي المجتمعية للمستمعين في ساعات الليل المتأخرة والعاملين ليلا",
            SampleData.rightToLeft,
        )
    private val hebrew =
        station(
            402,
            "רדיו הקהילה של העמקים הצפוניים לשעות הלילה המאוחרות ולעובדי משמרות לילה",
            SampleData.rightToLeft,
        )
    private val chinese =
        station(403, "北方山谷社区广播协会深夜听众与夜班工作者晚间节目频道北方山谷社区广播协会", SampleData.rightToLeft)
    private val devanagari =
        station(
            404,
            "उत्तरी घाटियों का सामुदायिक प्रसारण संघ देर रात के श्रोताओं और रात्रि कर्मचारियों के लिए",
            SampleData.rightToLeft,
        )

    private fun showScripts() {
        compose.showComponents(logos = graph.logoStore) {
            listOf(SampleData.harbourJazz, arabic, hebrew, chinese, devanagari).forEach {
                StationRow(it, false, {}, {})
            }
        }
        compose.waitForIdle()
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h2000dp", fontScale = 2f)
    fun namesInOtherScriptsStopAtTwoLinesAndTakeTheirOwnDirection() {
        showScripts()
        compose.assertNoTextCutOff()
        listOf(arabic, hebrew, chinese, devanagari).forEach {
            val layout = layoutOf(it.name)
            val laidOut = laidOutAgain(layout)
            assertEquals(it.name, 2, laidOut.lineCount)
            assertTrue(it.name, laidOut.isLineEllipsized(1))
        }
        // In an English page, a right-to-left name reads right to left; its place line does not.
        assertEquals(ResolvedTextDirection.Rtl, layoutOf(arabic.name).getParagraphDirection(0))
        assertEquals(ResolvedTextDirection.Rtl, layoutOf(hebrew.name).getParagraphDirection(0))
        assertEquals(ResolvedTextDirection.Ltr, layoutOf(chinese.name).getParagraphDirection(0))
        val egypt = countryName(Country("EG"), locale)
        assertEquals(
            ResolvedTextDirection.Ltr,
            textLayouts(
                    compose
                        .onAllNodes(hasText("$egypt · arabic · music"), useUnmergedTree = true)
                        .fetchSemanticsNodes()
                        .first(),
                )
                .single()
                .getParagraphDirection(0),
        )
    }

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w360dp-h1200dp")
    fun aLatinNameInARightToLeftPageReadsLeftToRightAndTheRowMirrors() {
        showScripts()
        compose.assertNoTextCutOff()
        assertEquals(
            ResolvedTextDirection.Ltr,
            layoutOf(SampleData.harbourJazz.name).getParagraphDirection(0),
        )
        assertEquals(ResolvedTextDirection.Rtl, layoutOf(arabic.name).getParagraphDirection(0))
        // The heart is at the start of the row's end: on the left, right to left.
        val row = rowNode(SampleData.harbourJazz.name).getBoundsInRoot()
        val heart =
            compose
                .onNodeWithContentDescription(
                    s(
                        R.string.add_station_to_favourites,
                        isolated(
                            SampleData.harbourJazz.name,
                            app.resources.configuration.locales[0],
                        ),
                    ),
                )
                .getBoundsInRoot()
        assertTrue(heart.right < row.left + (row.right - row.left) / 2)
    }

    /** The heart's room is kept while it is hidden; shown, the text keeps to its side. */
    @Test
    @Config(qualifiers = "en-rGB-w320dp-h1200dp", fontScale = 2f)
    fun theHeartShownOrHiddenNeverCoversTheText() {
        compose.showComponents(logos = graph.logoStore) {
            StationRow(SampleData.longName, isFavourite = true, onClick = {}, onFavouriteClick = {})
            StationRow(
                SampleData.longName.copy(id = "other", name = SampleData.longName.name + " "),
                isFavourite = null,
                onClick = {},
                onFavouriteClick = {},
            )
        }
        compose.waitForIdle()
        compose.assertNoTextCutOff()
        val heart =
            compose
                .onNodeWithContentDescription(
                    s(R.string.remove_station_from_favourites, SampleData.longName.name),
                )
                .getBoundsInRoot()
        val withHeart =
            compose
                .onNode(hasText(SampleData.longName.name), useUnmergedTree = true)
                .getBoundsInRoot()
        val without =
            compose
                .onNode(hasText(SampleData.longName.name + " "), useUnmergedTree = true)
                .getBoundsInRoot()
        assertTrue(withHeart.right <= heart.left)
        // The hidden heart keeps its room, so that the text does not move when it shows.
        assertEquals(withHeart.right, without.right)
    }

    /**
     * The row's height at each text size, for the placeholder of rows not loaded yet, which should
     * hold "a row's height" (docs/features/stations.md, actions). Measured in a 411 dp window;
     * printed for the report.
     */
    private fun measureRows(): Map<String, Dp> {
        val variants =
            listOf(
                "name, place, labels, heart" to SampleData.harbourJazz,
                "no labels" to SampleData.riversideClassical,
                "long name" to SampleData.longName,
            )
        compose.showComponents(logos = graph.logoStore) {
            variants.forEach { (_, station) -> StationRow(station, false, {}, {}) }
            StationRow(
                SampleData.meadowTalk.copy(id = "playing", name = playingName),
                true,
                {},
                {},
                showLabels = false,
                playing = true,
            )
        }
        compose.waitForIdle()
        val heights =
            (variants.map { (what, station) -> what to station.name } +
                    ("playing, no labels" to playingName))
                .associate { (what, name) -> what to rowNode(name).getBoundsInRoot().height }
        println("Row heights at font scale ${app.resources.configuration.fontScale}: $heights")
        return heights
    }

    /** The space a row not loaded yet holds in a full list: three placeholders, then a row. */
    private fun measurePlaceholder(): Dp {
        compose.showComponents(logos = graph.logoStore) {
            val items = remember {
                rowsAfterPlaceholders(listOf(SampleData.harbourJazz), before = 3)
            }
                .collectAsLazyPagingItems()
            Box(Modifier.testTag("list")) {
                PagedStations(items, emptySet(), null, onEdit = {}, onSetAlarm = {})
            }
        }
        compose.waitUntilAtLeastOneExists(
            hasClickAction() and hasText(SampleData.harbourJazz.name),
            WAIT,
        )
        val list = compose.onNodeWithTag("list").getBoundsInRoot()
        val row = rowNode(SampleData.harbourJazz.name).getBoundsInRoot()
        val placeholder = (row.top - list.top) / 3
        println(
            "Placeholder at font scale ${app.resources.configuration.fontScale}: $placeholder; row ${row.height}",
        )
        return placeholder
    }

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h1200dp")
    fun rowHeightsAt100Percent() {
        val heights = measureRows()
        assertTrue(heights.values.all { it >= 64.dp })
    }

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h1200dp", fontScale = 1.3f)
    fun rowHeightsAt130Percent() {
        val heights = measureRows()
        assertTrue(heights.values.all { it >= 64.dp })
    }

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h1600dp", fontScale = 2f)
    fun rowHeightsAt200Percent() {
        val heights = measureRows()
        assertTrue(heights.values.all { it >= 64.dp })
    }

    private fun assertPlaceholderIsARowsHeight() {
        val placeholder = measurePlaceholder()
        // Each holds its place in its group's item, as the row does, with the gap under it.
        val row =
            rowNode(SampleData.harbourJazz.name).getBoundsInRoot().height +
                ListItemDefaults.SegmentedGap
        assertTrue(
            "A placeholder holds $placeholder; a row is $row",
            abs((placeholder - row).value) < 1f,
        )
    }

    // docs/features/stations.md, actions: a row not loaded holds a row's height; it holds 64 dp.
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h1200dp")
    fun aPlaceholderHoldsARowsHeightAt100Percent() = assertPlaceholderIsARowsHeight()

    // docs/features/stations.md, actions: a row not loaded holds a row's height; it holds 64 dp.
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h1200dp", fontScale = 1.3f)
    fun aPlaceholderHoldsARowsHeightAt130Percent() = assertPlaceholderIsARowsHeight()

    // docs/features/stations.md, actions: a row not loaded holds a row's height; it holds 64 dp.
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h1600dp", fontScale = 2f)
    fun aPlaceholderHoldsARowsHeightAt200Percent() = assertPlaceholderIsARowsHeight()

    // ---------------------------------------------------------------------------------------
    // 4. Languages.
    // ---------------------------------------------------------------------------------------

    /** The search bar's placeholder, measured: is it on one line, as the field's text is? */
    private fun assertPlaceholderOnOneLine() {
        compose.showStations(graph)
        compose.waitForIdle()
        val field = compose.onNode(hasSetTextAction())
        val empty = field.getBoundsInRoot().height

        field.performTextInput("a")

        assertEquals(empty, field.getBoundsInRoot().height)
    }

    // The search bar is one line high (TextFieldLineLimits.SingleLine); its placeholder wraps to
    // two, which takes the list's room (docs/design-system.md, pages).
    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp", fontScale = 2f)
    fun theSearchPlaceholderStaysOnOneLineAt320DpAnd200Percent() = assertPlaceholderOnOneLine()

    // As above, in long accented text.
    @Test
    @Config(qualifiers = "en-rXA-w360dp-h640dp", fontScale = 2f)
    fun theSearchPlaceholderStaysOnOneLineInLongAccentedTextAt200Percent() =
        assertPlaceholderOnOneLine()

    @Test
    @Config(qualifiers = "en-rXA")
    fun longAccentedTextResolves() {
        val search = s(R.string.stations_search)
        assertNotEquals("Search stations", search)
        assertTrue(search, search.any { it.code > 0x7f })
    }

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl")
    fun rightToLeftTextResolves() {
        val search = s(R.string.stations_search)
        assertNotEquals("Search stations", search)
        assertTrue(search, search.contains('\u202E') || search.contains('\u200F'))
    }

    @Test @Config(qualifiers = "en-rXA-w360dp-h640dp") fun pagesInLongAccentedText() = checkPages()

    @Test
    @Config(qualifiers = "en-rXA-w360dp-h640dp")
    fun searchResultsInLongAccentedText() = checkSearchResults()

    // docs/design-system.md, pages: the last row scrolls fully into view; the list is shorter than
    // a row under a two-line search bar.
    @Test
    @Config(qualifiers = "en-rXA-w360dp-h640dp", fontScale = 2f)
    fun pagesInLongAccentedTextAt200Percent() = checkPages()

    // docs/design-system.md, pages: the last row scrolls fully into view; the filter chips stay
    // over the results and leave them less than a row.
    @Test
    @Config(qualifiers = "en-rXA-w360dp-h640dp", fontScale = 2f)
    fun searchResultsInLongAccentedTextAt200Percent() = checkSearchResults()

    @Test @Config(qualifiers = "ar-rXB-ldrtl-w360dp-h640dp") fun pagesRightToLeft() = checkPages()

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w360dp-h640dp")
    fun searchResultsRightToLeft() = checkSearchResults()

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w360dp-h640dp", fontScale = 2f)
    fun pagesRightToLeftAt200Percent() = checkPages()

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w360dp-h640dp", fontScale = 2f)
    fun searchResultsRightToLeftAt200Percent() = checkSearchResults()

    @Test
    @Config(qualifiers = "en-rXA-w360dp-h640dp")
    fun filtersInLongAccentedText() = checkFilters()

    @Test
    @Config(qualifiers = "en-rXA-w360dp-h640dp", fontScale = 2f)
    fun filtersInLongAccentedTextAt200Percent() = checkFilters()

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w360dp-h640dp")
    fun filtersRightToLeft() = checkFilters()

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w360dp-h640dp", fontScale = 2f)
    fun filtersRightToLeftAt200Percent() = checkFilters()

    /**
     * Right to left: the shortcuts run from the right, and a section header's title stands at the
     * right.
     */
    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w360dp-h640dp")
    fun rightToLeftMirrorsTheShortcutsOrderAndTheHeaders() {
        graph.withHomeSections()
        compose.showStations(graph)
        compose.waitForIdle()
        val country = s(R.string.stations_popular_in, countryName(Country("GB"), locale))
        val first = compose.shortcut(s(R.string.stations_genre_pop)).getBoundsInRoot()
        val second = compose.shortcut(s(R.string.stations_genre_rock)).getBoundsInRoot()
        assertTrue(second.right <= first.left)
        // Section headers: the title at the start, on the right, in line with the rows' text.
        val header = compose.onNode(isHeading() and hasText(country)).getBoundsInRoot()
        val title = compose.onNode(hasText(country) and !hasClickAction(), useUnmergedTree = true)
        val inset = Dimens.pageMargin + WindowLayout().groupMargin
        assertTrue(title.getBoundsInRoot().right >= header.right - inset - 4.dp)
    }

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w360dp-h640dp")
    fun rightToLeftPutsAFullListsBackButtonOnTheRight() {
        graph.withHomeSections()
        compose.showStationList(graph, ListKey.PopularWorldwide)
        compose.waitForIdle()
        val back = compose.onNodeWithContentDescription(s(R.string.back)).getBoundsInRoot()
        val title = compose.onNode(isHeading()).getBoundsInRoot()
        assertTrue(back.left >= title.right - 1.dp)
    }

    /**
     * The arrows mirror right to left (they are auto-mirrored), and a logo does not: drawn in both
     * directions, the arrows are each other's reflection and the logos are the same.
     */
    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp-xhdpi")
    fun arrowsMirrorRightToLeftAndLogosDoNot() {
        val icons =
            listOf(
                R.drawable.ic_arrow_back,
                R.drawable.ic_arrow_forward,
                R.drawable.ic_chevron_right,
            )
        compose.showComponents(logos = graph.logoStore) {
            listOf(LayoutDirection.Ltr, LayoutDirection.Rtl).forEach { direction ->
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    icons.forEach { icon ->
                        Box(Modifier.testTag("$icon/$direction")) {
                            Icon(
                                painterResource(icon),
                                contentDescription = null,
                                Modifier.size(24.dp),
                            )
                        }
                    }
                    Box(Modifier.testTag("logo/$direction")) {
                        StationLogo(SampleData.meadowTalk, Modifier.size(44.dp))
                    }
                }
            }
        }
        compose.waitForIdle()
        fun pixels(tag: String) = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
        icons.forEach { icon ->
            val ltr = pixels("$icon/${LayoutDirection.Ltr}")
            val rtl = pixels("$icon/${LayoutDirection.Rtl}")
            var unlikeMirrored = 0
            var unlikeSame = 0
            for (y in 0 until ltr.height) for (x in 0 until ltr.width) {
                val a = ltr[x, y].luminance()
                if (abs(a - rtl[ltr.width - 1 - x, y].luminance()) > 0.2f) unlikeMirrored++
                if (abs(a - rtl[x, y].luminance()) > 0.2f) unlikeSame++
            }
            assertTrue(
                "Icon $icon: $unlikeMirrored pixels unlike its reflection, $unlikeSame unlike itself",
                unlikeMirrored * 10 < unlikeSame,
            )
        }
        val ltr = pixels("logo/${LayoutDirection.Ltr}")
        val rtl = pixels("logo/${LayoutDirection.Rtl}")
        var unlike = 0
        for (y in 0 until ltr.height) for (x in 0 until ltr.width) {
            if (ltr[x, y] != rtl[x, y]) unlike++
        }
        assertEquals("Pixels of the logo unlike right to left", 0, unlike)
    }

    /** The bitrate comes from the formatter and follows the locale's digits and grouping. */
    private fun assertBitrateFollowsTheLocale() {
        compose.showComponents(logos = graph.logoStore) { StationRow(lossless, false, {}, {}) }
        compose.waitForIdle()
        val number = NumberFormat.getIntegerInstance(locale).format(1411)
        val expected = s(R.string.bitrate, number)
        compose.onNode(hasText(expected), useUnmergedTree = true).assertExists()
        println("Bitrate in $locale: $expected")
    }

    @Test
    @Config(qualifiers = "de-rDE")
    fun theBitrateFollowsGerman() {
        assertBitrateFollowsTheLocale()
        compose.onNode(hasText("1.411 kbit/s"), useUnmergedTree = true).assertExists()
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl")
    fun theBitrateFollowsEgyptianArabic() = assertBitrateFollowsTheLocale()

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl")
    fun theBitrateFollowsRightToLeftPseudoLocale() = assertBitrateFollowsTheLocale()

    private companion object {
        const val WAIT = 5_000L

        /** The node a line of an assertion's message names. */
        val NODE = Regex("""^\s*node (\d+) """)
    }
}
