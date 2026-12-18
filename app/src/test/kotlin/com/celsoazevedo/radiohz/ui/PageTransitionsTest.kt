package com.celsoazevedo.radiohz.ui

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.MotionRule
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertMotion
import com.celsoazevedo.radiohz.ui.navigation.Destination
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Moving between pages (docs/design-system.md, motion): Material's fade-through between the tabs,
 * Material's shared X axis forward into a page opened from another and back, two pages' text never
 * readable at once, each over within 300 ms; Now playing rising and sinking over the mini player,
 * also when a tab is chosen on it; and the frame's other parts staying as they are. Each move is
 * checked with the motion check ([assertMotion]); the player is paused, so that nothing on screen
 * moves by itself.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class PageTransitionsTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** History's sessions are a paged list ([UiDispatcherReset]). */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph()

    private fun tab(name: String) =
        compose.onNode(hasText(name) and hasAnyAncestor(hasTestTag(FrameTags.BOTTOM_BAR)))

    private fun page(key: Any) = compose.onNodeWithTag(key.toString())

    private fun openSettings() {
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Settings").performClick()
        page(Destination.Settings).fetchSemanticsNode()
    }

    private fun back() = compose.runOnUiThread {
        compose.activity.onBackPressedDispatcher.onBackPressed()
    }

    private fun capture(node: SemanticsNodeInteraction = compose.onRoot()): PixelMap =
        node.captureToImage().toPixelMap()

    /**
     * A change between two pages: within the rule's 350 ms, the two never readable at once. The
     * navigation's indicator moves by Material's own motion.
     */
    private val pageMove =
        MotionRule(
            limitMillis = PAGE_MILLIS,
            replacedArea = hasTestTag(FrameTags.PAGES),
            mayMove = navigation,
        )

    /**
     * The left of [page] on each frame of a move started by [action], with the clock stopped, while
     * it is there.
     */
    private fun leftsOf(page: Any, action: () -> Unit): List<Float> =
        eachFrame(page, action) { it.positionInRoot.x }

    /**
     * The width of [page] as drawn, scaled, on each frame of a move started by [action], with the
     * clock stopped, while it is there.
     */
    private fun widthsOf(page: Any, action: () -> Unit): List<Float> =
        eachFrame(page, action) { it.boundsInRoot.width }

    /**
     * What [read] gives of [page] on each frame of a move started by [action], with the clock
     * stopped, while it is there.
     */
    private fun <T> eachFrame(page: Any, action: () -> Unit, read: (SemanticsNode) -> T): List<T> {
        compose.mainClock.autoAdvance = false
        action()
        val values =
            (1..MOVE_LIMIT_MILLIS / 16).mapNotNull {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                compose
                    .onAllNodesWithTag(page.toString())
                    .fetchSemanticsNodes()
                    .firstOrNull()
                    ?.let(read)
            }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        return values
    }

    /**
     * Asserts that a page fading through, whose width on each frame is [widths], grows steadily
     * from Material's 92% of its width, which it has at the end ([whole]), as it fades in.
     */
    private fun assertGrewFrom92Percent(widths: List<Float>, whole: Float) {
        assertEquals("From 92%: $widths", whole * 0.92f, widths.first(), 1f)
        assertTrue("Growing: $widths", widths.zipWithNext().all { (a, b) -> b >= a })
        assertTrue("Over several frames: $widths", widths.distinct().size >= 6)
        assertEquals("To its whole width: $widths", whole, widths.last(), 0.5f)
    }

    private fun assertSamePixels(expected: PixelMap, actual: PixelMap) {
        assertEquals(expected.width, actual.width)
        assertEquals(expected.height, actual.height)
        val differing =
            (0 until expected.width).sumOf { x ->
                (0 until expected.height).count { y -> expected[x, y] != actual[x, y] }
            }
        assertEquals("Pixels that changed", 0, differing)
    }

    @Test
    fun goingForwardMovesAlongTheSharedAxis() {
        compose.setContent { RadioHzApp(graph) }
        tab("Favourites").performClick()
        openSettings()

        compose.assertMotion(pageMove) { compose.onNodeWithText("Appearance").performClick() }
        page(Destination.Appearance).fetchSemanticsNode()
    }

    @Test
    fun theOpenedPageComesFromTheEndGoingForwardAndFromTheStartGoingBack() {
        compose.setContent { RadioHzApp(graph) }
        tab("Favourites").performClick()
        openSettings()

        val forward =
            leftsOf(Destination.Appearance) { compose.onNodeWithText("Appearance").performClick() }
        val backward = leftsOf(Destination.Settings) { back() }

        assertTrue("forward from the end: $forward", forward.first() > 0f)
        assertTrue("forward, settling: $forward", forward.zipWithNext().all { (a, b) -> b <= a })
        assertTrue("back from the start: $backward", backward.first() < 0f)
        assertTrue("back, settling: $backward", backward.zipWithNext().all { (a, b) -> b >= a })
        assertEquals(0f, backward.last())
    }

    /**
     * Add a station opens over the page shown as a page opened from it, along the shared axis: from
     * Sources' row here, as the app menu's item, which closes its menu by Material's own motion as
     * it opens the page, comes from the end in the next test.
     */
    @Test
    fun addAStationMovesAlongTheSharedAxis() {
        compose.setContent { RadioHzApp(graph) }
        openSettings()
        compose.onNodeWithText("Sources").performClick()
        page(Destination.Sources).fetchSemanticsNode()

        compose.assertMotion(pageMove) { compose.onNodeWithText("Add a station").performClick() }
        page(Destination.AddStation).fetchSemanticsNode()
    }

    /**
     * Add a station, from the app menu, and its form, from it, each come from the end as a page
     * opened from the one shown; Back from the form returns to Add a station from the start.
     */
    @Test
    fun addAStationAndItsFormComeFromTheEndAndBackReturnsFromTheStart() {
        compose.setContent { RadioHzApp(graph) }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Add a station").assertExists()

        val page =
            leftsOf(Destination.AddStation) {
                compose.onNodeWithText("Add a station").performClick()
            }
        val form =
            leftsOf(Destination.StationForm()) {
                compose.onNodeWithText("Enter its address").performClick()
            }
        val backward = leftsOf(Destination.AddStation) { back() }

        assertTrue("the page from the end: $page", page.first() > 0f)
        assertEquals(0f, page.last())
        assertTrue("the form from the end: $form", form.first() > 0f)
        assertTrue("the form, settling: $form", form.zipWithNext().all { (a, b) -> b <= a })
        assertEquals(0f, form.last())
        assertTrue("back from the start: $backward", backward.first() < 0f)
        assertEquals(0f, backward.last())
    }

    /**
     * A station's form opens from Sources' row as any page opened from another does, never readable
     * with Sources: its fields, which the motion check leaves out as what moves by itself, are not
     * taken for either page's ink as the pages slide.
     */
    @Test
    fun aStationsFormOpensAlongTheSharedAxis() {
        runBlocking { graph.ownStations.add("Harbour Jazz", "https://jazz.example/live", "", "") }
        compose.setContent { RadioHzApp(graph) }
        openSettings()
        compose.onNodeWithText("Sources").performClick()
        page(Destination.Sources).fetchSemanticsNode()
        compose.onNodeWithText("Harbour Jazz").assertExists()

        compose.assertMotion(pageMove) { compose.onNodeWithText("Harbour Jazz").performClick() }
        compose.onNodeWithText("Edit station").assertExists()
    }

    /** Right to left the end is on the left: the page opened comes from there. */
    @Test
    @Config(qualifiers = "+ldrtl")
    fun rightToLeftTheSharedAxisIsMirrored() {
        compose.setContent { RadioHzApp(graph) }
        tab("Favourites").performClick()
        openSettings()

        val forward =
            leftsOf(Destination.Appearance) { compose.onNodeWithText("Appearance").performClick() }
        val backward = leftsOf(Destination.Settings) { back() }

        assertTrue("forward from the left: $forward", forward.first() < 0f)
        assertTrue("back from the right: $backward", backward.first() > 0f)
    }

    @Test
    fun goingBackMovesAlongTheSharedAxis() {
        compose.setContent { RadioHzApp(graph) }
        tab("Favourites").performClick()
        openSettings()

        compose.assertMotion(pageMove) { back() }
        page(Destination.Favourites).fetchSemanticsNode()
    }

    @Test
    fun switchingTabsFadesThrough() {
        compose.setContent { RadioHzApp(graph) }
        tab("History").performClick()

        compose.assertMotion(pageMove) { tab("Favourites").performClick() }
        page(Destination.Favourites).fetchSemanticsNode()
    }

    /** The tab's page grows from 92% as it fades in, as Material's fade-through grows it. */
    @Test
    fun switchingTabsThePageOpenedGrowsFrom92Percent() {
        compose.setContent { RadioHzApp(graph) }
        tab("History").performClick()
        val whole = compose.onNodeWithTag(FrameTags.PAGES).fetchSemanticsNode().size.width

        assertGrewFrom92Percent(
            widthsOf(Destination.Favourites) { tab("Favourites").performClick() },
            whole.toFloat(),
        )
    }

    /**
     * From a page of another tab, as a full list of Stations, a tab's page fades through too,
     * growing from 92%, two pages never readable at once.
     */
    @Test
    fun fromAPageOfAnotherTabThePageOpenedFadesThroughGrowingFrom92Percent() {
        graph.withHomeSections()
        compose.setContent { RadioHzApp(graph) }
        compose.waitUntilAtLeastOneExists(hasText(SampleData.meadowTalk.name), 5_000)
        val whole = compose.onNodeWithTag(FrameTags.PAGES).fetchSemanticsNode().size.width
        val list = Destination.StationList(ListKey.PopularWorldwide)
        val openList: () -> Unit = {
            compose.onNode(hasText("Popular worldwide") and isHeading()).performClick()
            page(list).fetchSemanticsNode()
        }
        openList()

        assertGrewFrom92Percent(
            widthsOf(Destination.Favourites) { tab("Favourites").performClick() },
            whole.toFloat(),
        )
        tab("Stations").performClick()
        compose.waitUntilAtLeastOneExists(hasText(SampleData.meadowTalk.name), 5_000)
        openList()
        compose.assertMotion(pageMove) { tab("Favourites").performClick() }
    }

    @Test
    fun withTheMiniPlayerBelowThePagesMoveAndTheMiniPlayerStaysAsItIs() {
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.setContent { RadioHzApp(graph) }
        tab("Favourites").performClick()
        openSettings()
        val miniPlayer = capture(compose.onNodeWithTag(FrameTags.MINI_PLAYER))

        // The motion check fails if the mini player moves; its pixels stay too.
        compose.assertMotion(pageMove) { compose.onNodeWithText("Appearance").performClick() }
        compose.assertMotion(pageMove) { back() }
        assertSamePixels(miniPlayer, capture(compose.onNodeWithTag(FrameTags.MINI_PLAYER)))
    }

    /**
     * Now playing's place and height on each frame after [action], and whether the mini player is.
     */
    private fun playerFrames(action: () -> Unit): List<Triple<Float, Int, Boolean>> {
        compose.mainClock.autoAdvance = false
        action()
        val frames =
            (1..MOVE_LIMIT_MILLIS / 16).mapNotNull {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                val miniPlayer =
                    compose.onAllNodesWithTag(FrameTags.MINI_PLAYER).fetchSemanticsNodes()
                compose
                    .onAllNodesWithTag(Destination.NowPlaying.toString())
                    .fetchSemanticsNodes()
                    .firstOrNull()
                    ?.let { Triple(it.positionInRoot.y, it.size.height, miniPlayer.isNotEmpty()) }
            }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        return frames
    }

    private fun openPlayer(): Pair<Float, Int> {
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        val open = page(Destination.NowPlaying).fetchSemanticsNode()
        return open.positionInRoot.y to open.size.height
    }

    /**
     * Asserts that Now playing, whose place and height were [open], sank in [frames]: it slides
     * down over several frames, keeping its height, with the mini player there under it once it
     * moves, as it is once it has gone.
     */
    private fun assertSankOverTheMiniPlayer(
        frames: List<Triple<Float, Int, Boolean>>,
        open: Pair<Float, Int>,
    ) {
        val tops = frames.map { it.first }
        assertTrue("It slides down: $tops", tops.count { it > open.first } >= 3)
        // Material's spring may settle a pixel past its end.
        assertTrue("It only goes down: $tops", tops.zipWithNext().all { (a, b) -> b >= a - 2f })
        assertTrue(
            "It keeps its height: ${frames.map { it.second }}",
            frames.all { it.second == open.second },
        )
        // Before it moves it covers the mini player's place whole.
        assertTrue(
            "The mini player is there under it as it goes: $frames",
            frames.filter { it.first > open.first }.all { it.third },
        )
        page(Destination.NowPlaying).assertDoesNotExist()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).fetchSemanticsNode()
    }

    /**
     * Now playing keeps its own move, a slide down; the mini player is there under it at once, and
     * the player keeps its layout as it goes, on a phone held sideways too.
     */
    @Test
    @Config(qualifiers = "w891dp-h411dp-mdpi")
    fun nowPlayingSinksOverTheMiniPlayerWhichIsThereAtOnce() {
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.setContent { RadioHzApp(graph) }
        val open = openPlayer()

        assertSankOverTheMiniPlayer(playerFrames { back() }, open)
    }

    /**
     * Close, and a tab chosen on Now playing, the tab already selected too, move it down as a back
     * gesture let go does: evenly, as far on each frame, within 2 pixels, its whole height in 300
     * ms, so that it never goes most of its way in its first frames.
     */
    @Test
    fun nowPlayingSinksEvenlyAsAfterAGesture() {
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.setContent { RadioHzApp(graph) }
        val closes =
            mapOf<String, () -> Unit>(
                "Close" to { compose.onNodeWithContentDescription("Close player").performClick() },
                "Favourites" to { tab("Favourites").performClick() },
                "the tab selected" to { tab("Favourites").performClick() },
            )
        closes.forEach { (close, action) ->
            val height = openPlayer().second.toFloat()
            val tops = listOf(0f) + playerFrames(action).map { it.first }.dropWhile { it == 0f }
            val moving = tops.takeWhile { it < height }
            val step = height * FRAME_MILLIS / SINK_MILLIS
            assertTrue(
                "$close: its whole height within $SINK_MILLIS ms: $tops",
                moving.size <= SINK_MILLIS / FRAME_MILLIS + 1,
            )
            moving.zipWithNext().forEach { (from, to) ->
                assertTrue(
                    "$close: about $step pixels on each frame: $tops",
                    abs(to - from - step) <= 2f,
                )
            }
        }
    }

    /**
     * A tab chosen on Now playing closes it as Close does: it sinks over the tab's page, which is
     * in place beneath it from the first frame, and the mini player is there as it goes.
     */
    @Test
    fun aTabChosenOnNowPlayingClosesItAsCloseDoesOverTheTabsPage() {
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.setContent { RadioHzApp(graph) }
        val open = openPlayer()

        assertSankOverTheMiniPlayer(playerFrames { tab("Favourites").performClick() }, open)
        page(Destination.Favourites).fetchSemanticsNode()
    }

    /** The tab's page is there, in its place, from the first frames of the player's going. */
    @Test
    fun theTabsPageIsInPlaceUnderNowPlayingAsItGoes() {
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.setContent { RadioHzApp(graph) }
        openPlayer()

        val lefts = leftsOf(Destination.Favourites) { tab("Favourites").performClick() }

        assertTrue("there from the start: $lefts", lefts.size >= MOVE_LIMIT_MILLIS / 16 - 2)
        assertTrue("in its place: $lefts", lefts.all { it == 0f })
    }

    /** Choosing the tab already selected on Now playing closes it the same way. */
    @Test
    fun theTabAlreadySelectedChosenOnNowPlayingClosesItAsCloseDoes() {
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.setContent { RadioHzApp(graph) }
        val open = openPlayer()

        assertSankOverTheMiniPlayer(playerFrames { tab("Stations").performClick() }, open)
        page(Destination.Stations).fetchSemanticsNode()
    }

    /** The tab's page is beneath the sinking player, still, and the bottom bar stays. */
    @Test
    fun aTabChosenOnNowPlayingKeepsTheMotionRules() {
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.setContent { RadioHzApp(graph) }
        openPlayer()

        compose.assertMotion(MotionRule(limitMillis = 500, mayMove = navigation)) {
            tab("History").performClick()
        }
        page(Destination.History()).fetchSemanticsNode()
    }

    /**
     * Now playing rises over the mini player attached to the bottom bar, and Close sinks it over
     * the mini player again, the page and the mini player keeping their places, and no text drawn
     * over another.
     */
    @Test fun onAPhoneNowPlayingRisesAndSinksOverTheMiniPlayer() = assertRisesAndSinks()

    /** As on a phone, with the mini player attached to the window's lower edge beside the rail. */
    @Test
    @Config(qualifiers = "w700dp-h1000dp-mdpi")
    fun besideTheRailNowPlayingRisesAndSinksOverTheMiniPlayer() = assertRisesAndSinks()

    private fun assertRisesAndSinks() {
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.setContent { RadioHzApp(graph) }
        compose.assertMotion(MotionRule(RISE_MILLIS)) {
            compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        }
        page(Destination.NowPlaying).fetchSemanticsNode()
        compose.assertMotion(MotionRule(MOVE_LIMIT_MILLIS)) {
            compose.onNodeWithContentDescription("Close player").performClick()
        }
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).fetchSemanticsNode()
    }

    @Test
    @Config(qualifiers = "en-rGB-w1200dp-h800dp-mdpi")
    fun atLargeWidthsTheNowPlayingPaneStaysAsItIsWhilePagesMove() {
        graph.withHomeSections()
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.setContent { RadioHzApp(graph) }
        val railTab = { name: String ->
            compose.onNode(hasText(name) and hasAnyAncestor(hasTestTag(FrameTags.RAIL)))
        }
        railTab("Favourites").performClick()
        compose
            .onNode(
                hasText(SampleData.harbourJazz.name) and hasAnyAncestor(hasTestTag(FrameTags.PANE)),
                useUnmergedTree = true,
            )
            .assertExists()

        // To Stations, whose lists are there at once, so that the pages' pixels settle within the
        // move; the pane's pixels, a station loaded in it, stay as they were on every frame.
        compose.assertMotion(pageMove.copy(stillArea = hasTestTag(FrameTags.PANE))) {
            railTab("Stations").performClick()
        }
    }

    /**
     * Holds Android's back gesture half way and captures the frame: the page being left shrinks on
     * top of the page returned to. The gesture is then completed.
     */
    private fun captureBackGestureHalfWay(): PixelMap {
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            val dispatcher = compose.activity.onBackPressedDispatcher
            dispatcher.dispatchOnBackStarted(
                BackEventCompat(0f, 400f, 0f, BackEventCompat.EDGE_LEFT),
            )
            dispatcher.dispatchOnBackProgressed(
                BackEventCompat(100f, 400f, 0.5f, BackEventCompat.EDGE_LEFT),
            )
        }
        repeat(6) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        val middle = capture()
        back()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        return middle
    }

    @Test
    fun theBackGesturesPreviewShowsNothingOfThePageBeneathWithinThePageBeingLeft() {
        compose.setContent { RadioHzApp(graph) }
        tab("Favourites").performClick()
        openSettings()
        val settings = capture()
        val overFavourites = captureBackGestureHalfWay()
        page(Destination.Favourites).fetchSemanticsNode()
        tab("History").performClick()
        openSettings()
        val overHistory = captureBackGestureHalfWay()
        page(Destination.History()).fetchSemanticsNode()

        // The middle of the pages' area, well inside the shrinking page at any scale it takes:
        // there the same page being left looks the same whatever page is beneath it.
        val height = compose.onNodeWithTag(FrameTags.BOTTOM_BAR).fetchSemanticsNode()
        val pagesHeight = height.boundsInRoot.top.toInt()
        val xs = settings.width / 4 until settings.width * 3 / 4
        val ys = pagesHeight / 4 until pagesHeight * 3 / 4
        val moved = xs.sumOf { x -> ys.count { y -> overFavourites[x, y] != settings[x, y] } }
        assertTrue("The page being left is shrinking: $moved pixels moved", moved > 400)
        val differing = xs.sumOf { x ->
            ys.count { y -> overFavourites[x, y] != overHistory[x, y] }
        }
        assertEquals("Pixels where the page beneath shows", 0, differing)
    }

    private companion object {
        /** Long enough for any move between pages to have ended. */
        const val MOVE_LIMIT_MILLIS = 500L

        /** The rule's time for a move between two pages (docs/design-system.md, motion). */
        const val PAGE_MILLIS = 350L

        /**
         * The time of Now playing's rise, to the end of the default spatial spring, when the page
         * and the mini player it covers whole go.
         */
        const val RISE_MILLIS = 600L

        /** The time of Now playing's sink (docs/design-system.md, motion). */
        const val SINK_MILLIS = 300L

        /** The time of a frame, as the test clock advances it. */
        const val FRAME_MILLIS = 16L

        /** The bottom bar and the rail, whose indicators Material moves. */
        val navigation = hasTestTag(FrameTags.BOTTOM_BAR) or hasTestTag(FrameTags.RAIL)
    }
}
