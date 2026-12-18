package com.celsoazevedo.radiohz.ui

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.github.takahirom.roborazzi.captureRoboImage
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Android's back gesture's preview of the page it returns to (docs/design-system.md, motion; docs/
 * features/frame-and-navigation.md, moving between pages), held frame by frame: the page being left
 * shrinks with rounded corners and moves away from the edge the gesture began at, over the page
 * beneath, which is dimmed under the scheme's scrim, lighter as the gesture goes on; nothing of
 * either page is drawn over the other; a gesture taken back ends as it began, and one completed
 * shows the page beneath as it was.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class BackPreviewTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().apply { withHomeSections() }

    private fun tab(name: String) =
        compose.onNode(hasText(name) and hasAnyAncestor(hasTestTag(FrameTags.BOTTOM_BAR)))

    /** Opens Stations, with its sections, and then Settings over it. */
    private fun settingsOverStations() {
        compose.setContent { RadioHzApp(graph) }
        compose.waitUntilAtLeastOneExists(hasText(SampleData.meadowTalk.name), 5_000)
        openSettings()
    }

    private fun openSettings() {
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithTag(Destination.Settings.toString()).fetchSemanticsNode()
    }

    private fun capture(): PixelMap = compose.onRoot().captureToImage().toPixelMap()

    /** The pages' area, above the bottom bar, in the root's pixels. */
    private fun pages(): Rect =
        compose.onNodeWithTag(FrameTags.PAGES).fetchSemanticsNode().boundsInRoot

    /** Where the page being left is drawn, scaled and moved by the preview. */
    private fun settingsBounds(): Rect =
        compose.onNodeWithTag(Destination.Settings.toString()).fetchSemanticsNode().boundsInRoot

    private fun frames(count: Int) =
        repeat(count) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }

    /** Starts a back gesture from [edge] and holds it at [progress], with the clock stopped. */
    private fun hold(progress: Float, edge: Int = BackEventCompat.EDGE_LEFT) {
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            val dispatcher = compose.activity.onBackPressedDispatcher
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 400f, 0f, edge))
        }
        frames(2)
        compose.runOnUiThread {
            compose.activity.onBackPressedDispatcher.dispatchOnBackProgressed(
                BackEventCompat(100f, 400f, progress, edge),
            )
        }
        frames(6)
    }

    /** Moves the gesture held to [progress]. */
    private fun moveTo(progress: Float) {
        compose.runOnUiThread {
            compose.activity.onBackPressedDispatcher.dispatchOnBackProgressed(
                BackEventCompat(100f, 400f, progress, BackEventCompat.EDGE_LEFT),
            )
        }
        frames(6)
    }

    private fun release(complete: Boolean) {
        compose.runOnUiThread {
            val dispatcher = compose.activity.onBackPressedDispatcher
            if (complete) dispatcher.onBackPressed() else dispatcher.dispatchOnBackCancelled()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    /**
     * How much of each colour of the page beneath shows at the pixels of [area] outside the page
     * being left ([page]), as [held] shows them over [beneath]: one share for every pixel, as a
     * black scrim leaves, within 3 levels of each channel, as the scrim's opacity is kept in 8
     * bits. Fails if any pixel there is not the page beneath dimmed by that share, as where a row
     * of either page would be drawn over the other.
     */
    private fun shareShown(held: PixelMap, beneath: PixelMap, area: Rect, page: Rect): Float {
        val outside =
            (area.left.toInt() until area.right.toInt()).flatMap { x ->
                (area.top.toInt() until area.bottom.toInt()).mapNotNull { y ->
                    // A pixel clear of the page being left, by one for its edge's blending.
                    val clear =
                        x < page.left - 1 || x > page.right || y < page.top - 1 || y > page.bottom
                    if (clear) x to y else null
                }
            }
        assertTrue("The page beneath shows around the page being left", outside.size > 1_000)
        // Bright enough that a dimmed level is read from many steps of each channel: the light
        // page, or in dark mode the text in its main colour, such as the page's title.
        val bright = outside.filter { (x, y) -> beneath[x, y].luminanceSum() > 2.6f }
        val share =
            bright
                .map { (x, y) -> held[x, y].red / beneath[x, y].red }
                .sorted()
                .let { it[it.size / 2] }
        outside.forEach { (x, y) -> assertDimmed(held, beneath, x, y, share) }
        return share
    }

    private fun assertDimmed(held: PixelMap, beneath: PixelMap, x: Int, y: Int, share: Float) {
        val expected = beneath[x, y]
        val actual = held[x, y]
        val off =
            listOf(
                    actual.red - expected.red * share,
                    actual.green - expected.green * share,
                    actual.blue - expected.blue * share,
                )
                .maxOf { abs(it) * 255 }
        assertTrue(
            "At ($x, $y) the page beneath should show dimmed by ${1 - share}: " +
                "$expected beneath, $actual drawn",
            off <= 3f,
        )
    }

    private fun Color.luminanceSum() = red + green + blue

    @Test
    fun theHeldPreviewShrinksThePageLeftWithRoundedCornersOverThePageBeneathDimmed() {
        compose.setContent { RadioHzApp(graph) }
        compose.waitUntilAtLeastOneExists(hasText(SampleData.meadowTalk.name), 5_000)
        val stations = capture()
        openSettings()
        val area = pages()
        hold(0.5f)
        val held = capture()
        val page = settingsBounds()

        assertTrue(
            "The page being left shrinks: $page in $area",
            page.width < area.width * 0.95f && page.height < area.height * 0.95f,
        )
        assertTrue(
            "It moves away from the left edge, where the gesture began: $page in $area",
            page.left - area.left > area.right - page.right,
        )
        val share = shareShown(held, stations, area, page)
        assertTrue("The page beneath is dimmed: ${1 - share} of it", share < 0.99f)
        // The corners: just inside each corner of the page's bounds, the page beneath shows,
        // dimmed as around the page.
        val corners =
            listOf(
                page.left + 2 to page.top + 2,
                page.right - 3 to page.top + 2,
                page.left + 2 to page.bottom - 3,
                page.right - 3 to page.bottom - 3,
            )
        corners.forEach { (x, y) ->
            assertDimmed(held, stations, x.roundToInt(), y.roundToInt(), share)
        }
        release(complete = true)
    }

    @Test
    fun theScrimLightensAsTheGestureGoesOn() {
        compose.setContent { RadioHzApp(graph) }
        compose.waitUntilAtLeastOneExists(hasText(SampleData.meadowTalk.name), 5_000)
        val stations = capture()
        openSettings()
        val area = pages()
        hold(0.2f)
        val early = shareShown(capture(), stations, area, settingsBounds())
        moveTo(0.4f)
        val later = shareShown(capture(), stations, area, settingsBounds())
        moveTo(0.6f)
        val latest = shareShown(capture(), stations, area, settingsBounds())
        assertTrue("Lighter as the gesture goes on: $early, $later, $latest", early < later)
        assertTrue("Lighter as the gesture goes on: $early, $later, $latest", later < latest)
        release(complete = true)
    }

    @Test
    fun aGestureFromTheRightEdgeMovesThePageToTheLeft() {
        settingsOverStations()
        val area = pages()
        hold(0.5f, BackEventCompat.EDGE_RIGHT)
        val page = settingsBounds()
        assertTrue(
            "It moves away from the right edge, where the gesture began: $page in $area",
            area.right - page.right > page.left - area.left,
        )
        release(complete = true)
    }

    @Test fun nothingOfThePageBeneathShowsWithinThePageLeft() = assertNothingBeneathWithin(0.5f)

    /**
     * Android's progress stops short of the whole way, at about nine tenths with the finger at the
     * far side (docs/features/player.md): held there, the page being left still covers the page
     * beneath whole.
     */
    @Test
    fun heldAtTheFarSideThePageLeftStillCoversThePageBeneath() = assertNothingBeneathWithin(0.95f)

    private fun assertNothingBeneathWithin(progress: Float) {
        settingsOverStations()
        hold(progress)
        val overStations = capture()
        val page = settingsBounds()
        release(complete = true)
        tab("Favourites").performClick()
        openSettings()
        hold(progress)
        val overFavourites = capture()
        assertEquals("The same preview over either page", page, settingsBounds())
        release(complete = true)

        // Within the page, clear of its edges and of its corners' rounding, it is drawn the same
        // whatever page is beneath.
        val corner = (CORNER_DP * Motion.BACK_PREVIEW_SCALE).roundToInt() + 2
        val xs = page.left.toInt() + 2 until page.right.toInt() - 2
        val ys = page.top.toInt() + 2 until page.bottom.toInt() - 2
        val differing = xs.sumOf { x ->
            ys.count { y ->
                val inCorner =
                    (x < xs.first + corner || x > xs.last - corner) &&
                        (y < ys.first + corner || y > ys.last - corner)
                !inCorner && overStations[x, y] != overFavourites[x, y]
            }
        }
        assertEquals("Pixels within the page being left where the page beneath shows", 0, differing)
    }

    /**
     * Records the preview held half way, Settings over Stations, as [name] beside the frame's other
     * baselines (src/test/screenshots).
     */
    private fun recordHeld(name: String) {
        settingsOverStations()
        hold(0.5f)
        compose.onRoot().captureRoboImage("frame/back_preview_$name.png")
        release(complete = true)
    }

    @Test fun heldLight() = recordHeld("held")

    @Test
    fun heldDark() {
        graph.settings.settings.value = Settings(mode = Mode.Dark)
        recordHeld("held_dark")
    }

    @Test
    @Config(qualifiers = "en-rGB-w700dp-h1000dp")
    fun heldBesideTheRail() = recordHeld("held_rail")

    @Test
    fun aGestureTakenBackEndsAsItBegan() {
        settingsOverStations()
        val before = capture()
        hold(0.5f)
        assertTrue("The preview shows", capture() != before)
        release(complete = false)
        compose.onNodeWithTag(Destination.Settings.toString()).fetchSemanticsNode()
        assertSamePixels(before, capture())
    }

    /**
     * A page opened while a gesture taken back still moves the page back into place ends the
     * preview there: from the first frame the page beneath is not drawn, nor dimmed around the page
     * left, which fades out as a page left with no gesture does; part way into its move, the page
     * opened is drawn as one opened with no gesture before it, pixel for pixel.
     */
    @Test
    fun aPageOpenedAsAGestureTakenBackEndsIsDrawnAsAnyPageOpened() {
        settingsOverStations()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Appearance").performClick()
        frames(OPENING_FRAMES)
        val opened = capture()
        compose.mainClock.autoAdvance = true
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag(Destination.Appearance.toString()).assertDoesNotExist()

        hold(0.5f)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.dispatchOnBackCancelled() }
        frames(2)
        assertTrue(
            "The gesture's move back still plays, Stations still beneath",
            compose
                .onAllNodesWithTag(Destination.Stations.toString())
                .fetchSemanticsNodes()
                .isNotEmpty(),
        )
        compose.onNodeWithText("Appearance").performClick()
        frames(1)
        // The page opened has not begun to fade in yet: around the page left, still where the
        // preview left it, only the frame's background shows.
        val first = capture()
        val area = pages()
        val page = settingsBounds()
        val around =
            (area.left.toInt() until area.right.toInt()).flatMap { x ->
                (area.top.toInt() until area.bottom.toInt()).mapNotNull { y ->
                    val clear =
                        x < page.left - 1 || x > page.right || y < page.top - 1 || y > page.bottom
                    if (clear) first[x, y] else null
                }
            }
        assertTrue("The page left is still shrunk: $page in $area", around.size > 1_000)
        assertEquals(
            "Colours around the page left, where the page beneath would show",
            setOf(around.first()),
            around.toSet(),
        )
        val drawn =
            (page.left.toInt() until page.right.toInt()).sumOf { x ->
                (page.top.toInt() until page.bottom.toInt()).count { y ->
                    first[x, y] != around.first()
                }
            }
        assertTrue(
            "The page left is still drawn, to fade out: $drawn pixels",
            drawn > page.width * page.height * 0.1f,
        )
        frames(OPENING_FRAMES - 1)
        val afterGesture = capture()
        compose.mainClock.autoAdvance = true
        assertSamePixels(opened, afterGesture)
    }

    /**
     * A tab chosen two frames after a gesture is completed, while the page left still fades out
     * over the page beneath, ends the preview there: the page left fades out from the opacity it
     * had, and the page beneath goes as a page left does, so that the tab's page fades in only once
     * the page left has gone. From the frame of the same move with no gesture before it on which
     * neither page shows, the one with the fewest colours, each frame is drawn as there, pixel for
     * pixel.
     */
    @Test
    fun aPageOpenedJustAfterAGestureCompletedIsDrawnAsAnyPageOpened() {
        compose.setContent { RadioHzApp(graph) }
        compose.waitUntilAtLeastOneExists(hasText(SampleData.meadowTalk.name), 5_000)
        val opened = framesOf { tab("Favourites").performClick() }
        tab("Stations").performClick()
        compose.waitUntilAtLeastOneExists(hasText(SampleData.meadowTalk.name), 5_000)
        openSettings()

        hold(0.5f)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        frames(2)
        assertTrue(
            "The gesture's move still plays, Settings still drawn",
            compose
                .onAllNodesWithTag(Destination.Settings.toString())
                .fetchSemanticsNodes()
                .isNotEmpty(),
        )
        val afterGesture = framesOf { tab("Favourites").performClick() }

        val area = pages()
        val xs = area.left.toInt() until area.right.toInt()
        val ys = area.top.toInt() until area.bottom.toInt()
        val between =
            opened.indices.minBy { i ->
                xs.flatMap { x -> ys.map { y -> opened[i][x, y] } }.toSet().size
            }
        assertTrue(
            "Neither page shows part way: frame ${between + 1}",
            between in 3..MOVE_FRAMES / 2,
        )
        for (i in between until MOVE_FRAMES) {
            val differing = xs.sumOf { x ->
                ys.count { y -> opened[i][x, y] != afterGesture[i][x, y] }
            }
            assertEquals("Pixels unlike the move with no gesture on frame ${i + 1}", 0, differing)
        }
    }

    /** Captures each frame of the move [action] starts, with the clock stopped, until it ends. */
    private fun framesOf(action: () -> Unit): List<PixelMap> {
        compose.mainClock.autoAdvance = false
        action()
        val captured =
            (1..MOVE_FRAMES).map {
                frames(1)
                capture()
            }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        return captured
    }

    @Test
    fun aGestureCompletedShowsThePageBeneathAsItWas() {
        compose.setContent { RadioHzApp(graph) }
        compose.waitUntilAtLeastOneExists(hasText(SampleData.meadowTalk.name), 5_000)
        val stations = capture()
        openSettings()
        hold(0.5f)
        release(complete = true)
        compose.onNodeWithTag(Destination.Stations.toString()).fetchSemanticsNode()
        assertSamePixels(stations, capture())
    }

    @Test
    fun inDarkModeThePageBeneathIsDimmedMore() {
        graph.settings.settings.value = Settings(mode = Mode.Dark)
        compose.setContent { RadioHzApp(graph) }
        compose.waitUntilAtLeastOneExists(hasText(SampleData.meadowTalk.name), 5_000)
        val stations = capture()
        openSettings()
        val area = pages()
        hold(0.2f)
        val dark = shareShown(capture(), stations, area, settingsBounds())
        release(complete = true)
        // Android's scrim, 80% at the start, lightens with the gesture: at a fifth of it, more
        // than half of the page beneath is hidden.
        assertTrue("Dimmed more in dark mode: ${1 - dark} of it", dark < 0.5f)
    }

    /**
     * Completed, the page being left fades out over the rest of the move, which ends within the
     * rule's time for a move between pages (docs/design-system.md, motion).
     */
    @Test
    fun aGestureCompletedFadesThePageLeftOutWithinTheMove() {
        settingsOverStations()
        hold(0.5f)
        val held = capture()
        val page = settingsBounds()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        val frames = mutableListOf<PixelMap>()
        var millis = 0L
        while (
            compose
                .onAllNodesWithTag(Destination.Settings.toString())
                .fetchSemanticsNodes()
                .isNotEmpty()
        ) {
            assertTrue("The move has ended within $PAGE_MILLIS ms", millis <= PAGE_MILLIS)
            frames += capture()
            frames(1)
            millis += 16
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        // A point of the page's background, clear of any text: it goes from the page's colour
        // towards the page beneath's, fading on at least one frame between.
        val x = page.center.x.toInt()
        val y = (page.bottom - 20).toInt()
        val final = capture()[x, y]
        assertTrue(
            "The page being left fades out: ${held[x, y]} held, ${frames.map { it[x, y] }}",
            frames.any { it[x, y] != held[x, y] && it[x, y] != final },
        )
    }

    @Test
    fun nowPlayingKeepsItsOwnPreviewOverThePageBeneathAsItIs() {
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.setContent { RadioHzApp(graph) }
        compose.waitUntilAtLeastOneExists(hasText(SampleData.meadowTalk.name), 5_000)
        val stations = capture()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.onNodeWithTag(Destination.NowPlaying.toString()).fetchSemanticsNode()
        hold(0.5f)
        val held = capture()
        val player = compose.onNodeWithTag(Destination.NowPlaying.toString()).fetchSemanticsNode()
        val top = player.boundsInRoot.top.toInt()
        assertTrue("Now playing moves down with the gesture: its top at $top", top > 300)
        assertEquals(
            "Now playing is not scaled",
            pages().width,
            player.boundsInRoot.width,
            1f,
        )
        // Above it the page beneath shows as it was: not dimmed.
        val differing =
            (0 until held.width).sumOf { x ->
                (0 until top - 1).count { y -> held[x, y] != stations[x, y] }
            }
        assertEquals("Pixels of the page beneath that changed", 0, differing)
        release(complete = true)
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

    private companion object {
        /**
         * Material's extra large shape, the corners of the page being left at the whole preview.
         */
        const val CORNER_DP = 28

        /** The rule's time for a move between two pages (docs/design-system.md, motion). */
        const val PAGE_MILLIS = 350L

        /** Frames into a page's opening move, part way through it. */
        const val OPENING_FRAMES = 10

        /** Frames in which any move between pages has ended. */
        const val MOVE_FRAMES = 24
    }
}
