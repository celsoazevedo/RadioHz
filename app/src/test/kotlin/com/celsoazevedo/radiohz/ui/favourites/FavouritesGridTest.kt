package com.celsoazevedo.radiohz.ui.favourites

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.PHONE_SYSTEM_BARS
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.SystemBars
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.assertScrollsClear
import com.celsoazevedo.radiohz.testing.setContentUnder
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.navigation.Destination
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
 * The Favourites grid in the whole app, in [case]'s window at its text size: what the tests of the
 * grid's tiles across share.
 */
abstract class FavouritesGridInTheApp(protected val case: FavouritesGridTest.Case) {
    protected val compose = createAndroidComposeRule<ComponentActivity>()

    /** Sets the window and the text size before the activity starts. */
    private val window = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                RuntimeEnvironment.setQualifiers("+w${case.width}dp-h${case.height}dp")
                RuntimeEnvironment.setFontScale(case.fontScale)
                base.evaluate()
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(window).around(compose)

    private val graph = TestAppGraph()

    protected val onPage = hasTestTag(Destination.Favourites.toString())

    protected fun dp(px: Float) = px / compose.density.density

    /** The whole app, playing Harbour Jazz, open on Favourites with [favourites] in the grid. */
    protected fun show(favourites: List<Favourite>) {
        graph.favourites.put(favourites)
        graph.player.state.value = SampleData.playing
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        compose.setContentUnder(if (case.layout.short) BARS_SIDEWAYS else PHONE_SYSTEM_BARS) {
            RadioHzApp(graph)
        }
        compose
            .onNode(
                hasText(compose.activity.getString(R.string.tab_favourites)) and
                    hasClickAction() and
                    hasAnyAncestor(hasTestTag(FrameTags.BOTTOM_BAR) or hasTestTag(FrameTags.RAIL)),
            )
            .performClick()
        compose.waitUntilAtLeastOneExists(
            favourite(favourites.first().station) and hasAnyAncestor(onPage),
            5_000L,
        )
    }

    /** The bounds of each of [stations]' tiles on the page, of those composed. */
    protected fun tiles(stations: List<Station>): List<Rect> = stations.mapNotNull { station ->
        compose
            .onAllNodes(favourite(station) and hasAnyAncestor(onPage))
            .fetchSemanticsNodes()
            .firstOrNull()
            ?.boundsInRoot
    }

    protected companion object {
        val NAMES = FavouritesWindowsTest.NAMES

        /** Gesture navigation's bar on a phone held sideways. */
        val BARS_SIDEWAYS = SystemBars(24.dp, 24.dp)
    }
}

/**
 * The Favourites grid's tiles across in the whole app, at each window and text size
 * (docs/features/favourites.md, window sizes): fewer at large text, so that names keep their words
 * whole; more on a phone held sideways, so that a whole row and the start of the next show; and, at
 * the default text size on windows that are not short, the width class's 3, 4 or 5.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class FavouritesGridTest(case: Case) : FavouritesGridInTheApp(case) {
    @Test
    fun theGridShowsTheTilesAcrossOfTheRule() {
        show(NAMES.mapIndexed { i, it -> Favourite(it, i, SampleData.NOW, null) })
        val tiles = tiles(NAMES)
        val firstRow = tiles.filter { abs(it.top - tiles.first().top) < 1f }

        assertEquals("tiles across", case.across, firstRow.size)
        firstRow.forEach { assertEquals("tile width", case.tile, dp(it.width), 0.5f) }
        if (case.fontScale == 1f && !case.layout.short) {
            assertEquals("the width class's tiles across", case.layout.gridColumns, case.across)
        }
        compose.assertNoTextCutOff()
        val names = NAMES.map { it.name } - FavouritesWindowsTest.UNSPACED
        val broken = runCatching {
            compose.assertNoWordBroken()
        }
            .exceptionOrNull()
            ?.message
            .orEmpty()
            .lines()
            .filter { line -> names.any { line.contains("(\"$it\")") } }
        assertEquals("names broken inside a word", emptyList<String>(), broken)
    }

    /**
     * A [width] by [height] dp window at [fontScale], whose grid shows [across] tiles of [tile] dp
     * wide, as measured in the whole frame.
     */
    class Case(
        val width: Int,
        val height: Int,
        val fontScale: Float,
        val across: Int,
        val tile: Float,
    ) {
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

        override fun toString() = "$width x $height at ${(fontScale * 100).toInt()}%"
    }

    companion object {
        val CASES =
            listOf(
                // Phones upright: fewer across from 150% at 320 dp and at 200% at 360 dp.
                Case(320, 640, 1f, 3, 88f),
                Case(320, 640, 1.3f, 3, 88f),
                Case(320, 640, 1.5f, 3, 88f),
                Case(320, 640, 2f, 2, 138f),
                Case(360, 640, 1f, 3, 101.5f),
                Case(360, 640, 1.3f, 3, 101.5f),
                Case(360, 640, 1.5f, 3, 101.5f),
                Case(360, 640, 2f, 2, 158f),
                Case(411, 891, 1f, 3, 118.5f),
                Case(411, 891, 1.3f, 3, 118.5f),
                Case(411, 891, 1.5f, 3, 118.5f),
                Case(411, 891, 2f, 3, 118.5f),
                // Beside the rail.
                Case(600, 900, 1f, 4, 109f),
                Case(600, 900, 1.3f, 4, 109f),
                Case(600, 900, 1.5f, 4, 109f),
                Case(600, 900, 2f, 4, 109f),
                Case(700, 900, 1f, 4, 134f),
                Case(700, 900, 1.3f, 4, 134f),
                Case(700, 900, 1.5f, 4, 134f),
                Case(700, 900, 2f, 4, 134f),
                Case(840, 610, 1f, 5, 133f),
                Case(840, 610, 1.3f, 5, 133f),
                Case(840, 610, 1.5f, 5, 132.5f),
                Case(840, 610, 2f, 5, 133f),
                // Between the rail and the Now playing pane.
                Case(1200, 800, 1f, 5, 124.75f),
                Case(1200, 800, 1.3f, 5, 124.75f),
                Case(1200, 800, 1.5f, 5, 124.75f),
                Case(1200, 800, 2f, 5, 124.75f),
                Case(1280, 800, 1f, 5, 140.75f),
                Case(1280, 800, 1.3f, 5, 140.75f),
                Case(1280, 800, 1.5f, 5, 140.75f),
                Case(1280, 800, 2f, 5, 140.75f),
                // Phones held sideways: more across; at large text as many as names allow,
                // and the grid scrolls.
                Case(891, 411, 1f, 6, 117.5f),
                Case(891, 411, 1.3f, 7, 99f),
                Case(891, 411, 1.5f, 7, 99f),
                Case(891, 411, 2f, 6, 117.5f),
                Case(640, 360, 1f, 7, 63f),
                Case(640, 360, 1.3f, 6, 75.5f),
                Case(640, 360, 1.5f, 5, 92.5f),
                Case(640, 360, 2f, 4, 119f),
                Case(915, 412, 1f, 6, 121.5f),
                Case(915, 412, 1.3f, 7, 102.5f),
                Case(915, 412, 1.5f, 7, 102.5f),
                Case(915, 412, 2f, 6, 121.5f),
            )

        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<Array<Any>> = CASES.map { arrayOf(it) }
    }
}

/**
 * The Favourites grid on a phone held sideways at the default text size, where the tiles are not
 * held wide by names (docs/features/favourites.md, window sizes): a whole row and the start of the
 * next show.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class FavouritesShortGridTest(case: FavouritesGridTest.Case) : FavouritesGridInTheApp(case) {
    @Test
    fun aWholeRowAndTheStartOfTheNextShow() {
        show(NAMES.mapIndexed { i, it -> Favourite(it, i, SampleData.NOW, null) })
        val grid =
            compose
                .onNode(hasScrollToIndexAction() and hasAnyAncestor(onPage))
                .fetchSemanticsNode()
                .boundsInRoot
        val rows =
            NAMES.mapNotNull { station ->
                    compose
                        .onAllNodes(favourite(station) and hasAnyAncestor(onPage))
                        .fetchSemanticsNodes()
                        .firstOrNull()
                }
                .groupBy { it.positionInRoot.y }
                .toSortedMap()
                .values
                .toList()

        // Its bounds as drawn are its whole size: none is cut by the grid's edge.
        assertTrue(
            "the first row whole",
            rows[0].all { it.boundsInRoot.height >= it.size.height - 0.5f },
        )
        val next = rows[1].first().boundsInRoot
        val shown = dp(grid.bottom - next.top)
        assertTrue("8 dp of the next row shows: $shown dp", shown >= 8f)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<Array<Any>> =
            FavouritesGridTest.CASES.filter { it.layout.short && it.fontScale == 1f }
                .map { arrayOf(it) }
    }
}

/**
 * The Favourites grid scrolls clear on a phone held sideways at every text size
 * (docs/features/favourites.md, window sizes), its tiles taller than their room at large text
 * included.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class FavouritesShortGridScrollTest(case: FavouritesGridTest.Case) : FavouritesGridInTheApp(case) {
    @Test
    fun theGridScrollsClear() {
        show(manyFavourites(60))
        compose.assertScrollsClear(onPage, BARS_SIDEWAYS)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<Array<Any>> =
            FavouritesGridTest.CASES.filter { it.layout.short }.map { arrayOf(it) }
    }
}
