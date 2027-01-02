package com.celsoazevedo.radiohz.ui.player

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Now playing as a page opens and closes as a Material sheet does (docs/features/player.md, opening
 * and closing): it slides up over the page behind, which stays where it is, and down again; it
 * follows a swipe down and Android's back gesture; released, a swipe closes it or it springs back
 * as Material's bottom sheet decides; content that scrolls scrolls first. Other pages keep the
 * frame's transitions. In pixels at xhdpi, two to a dp, Material's thresholds are 112 px from the
 * player's place and 250 px a second.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class NowPlayingSwipeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph()

    private fun show() {
        graph.player.state.value = SampleData.recording
        graph.player.progress.value = SampleData.recordingProgress
        compose.setContent { RadioHzApp(graph) }
    }

    private fun open() {
        show()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.waitForIdle()
        assertOpen()
    }

    private fun player() = compose.onNodeWithTag(NOW_PLAYING_TAG)

    /** The top of [page] in the window, in pixels, or null when it is not there. */
    private fun top(page: Any = NOW_PLAYING_TAG): Float? =
        compose.onAllNodesWithTag(page.toString()).fetchSemanticsNodes().firstOrNull()?.let {
            it.positionInRoot.y
        }

    private fun height(): Float = player().fetchSemanticsNode().size.height.toFloat()

    private fun assertOpen() {
        player().assertIsDisplayed()
        assertEquals("Now playing in its place", 0f, top())
    }

    private fun assertClosed() {
        player().assertDoesNotExist()
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).assertIsDisplayed()
    }

    /**
     * Drags down [distance] pixels from a third of the way down the player at [pixelsPerSecond];
     * then, after [stillFor] milliseconds without moving, lets go.
     */
    private fun drag(distance: Float, pixelsPerSecond: Float = 100f, stillFor: Long = 0) {
        player().performTouchInput {
            down(Offset(centerX, height / 3f))
            slowly(distance, pixelsPerSecond)
            if (stillFor > 0) advanceEventTime(stillFor)
            up()
        }
        compose.waitForIdle()
    }

    /** Moves the finger [distance] pixels down, up when negative, a step each frame. */
    private fun TouchInjectionScope.slowly(distance: Float, pixelsPerSecond: Float) {
        val steps = (abs(distance) / pixelsPerSecond * 1000 / 16).toInt().coerceAtLeast(1)
        repeat(steps) { moveBy(Offset(0f, distance / steps), delayMillis = 16) }
    }

    /** Lets a frame pass with the clock stopped, and what it starts on the main thread run. */
    private fun frame() {
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    /** The tops of [page] in each of [frames] frames after [action], with the clock stopped. */
    private fun topsAfter(
        page: Any = NOW_PLAYING_TAG,
        frames: Int = 30,
        action: () -> Unit,
    ): List<Float?> {
        compose.mainClock.autoAdvance = false
        action()
        val tops =
            (1..frames).map {
                frame()
                top(page)
            }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        return tops
    }

    @Test
    fun itOpensOverThePageBehindWhichStaysWhereItIs() {
        show()
        val behind =
            topsAfter(Destination.Stations, frames = 6) {
                compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
            }
        assertEquals(List(6) { 0f }, behind)
        assertOpen()
    }

    @Test
    fun itRisesFromTheBottomToItsPlace() {
        show()
        val tops = topsAfter {
            compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        }
            .filterNotNull()
        assertTrue("it starts low: $tops", tops.first() > height() / 2)
        val rising = tops.takeWhile { it > 0f }
        assertTrue(
            "it rises: $tops",
            rising.size >= 3 && rising.zipWithNext().all { (a, b) -> b < a },
        )
        // Material's default spatial spring settles with a slight overshoot, 1.5 dp at most here.
        assertTrue("it barely passes its place: $tops", tops.all { it >= -3f })
        assertEquals(0f, tops.last())
    }

    @Test
    fun theCloseButtonSlidesItDown() {
        open()
        val tops =
            topsAfter(frames = 10) {
                compose.onNodeWithContentDescription("Close player").performClick()
            }
        val moving = tops.filterNotNull().filter { it > 0f }
        assertTrue("it slides down over several frames: $tops", moving.size >= 3)
        assertTrue("it only goes down: $tops", moving.zipWithNext().all { (a, b) -> b >= a })
        assertClosed()
    }

    @Test
    fun backSlidesItDown() {
        open()
        val tops =
            topsAfter(frames = 10) {
                compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            }
        assertTrue("it slides down: $tops", tops.filterNotNull().count { it > 0f } >= 3)
        assertClosed()
    }

    /** Other pages keep the frame's transition: a tab opened over the player does not slide. */
    @Test
    fun otherPagesDoNotSlide() {
        open()
        val tops =
            topsAfter(Destination.Favourites, frames = 10) {
                compose
                    .onNode(
                        hasText("Favourites") and hasAnyAncestor(hasTestTag(FrameTags.BOTTOM_BAR)),
                    )
                    .performClick()
            }
        assertTrue("it shows: $tops", tops.count { it != null } >= 5)
        assertTrue("it stays in its place: $tops", tops.all { it == null || it == 0f })
    }

    @Test
    fun theBackGestureMovesItDownWithItsProgress() {
        open()
        val height = height()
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
        repeat(12) { frame() }
        assertEquals(height / 2, top()!!, 2f)
        assertEquals("the page behind, in its place", 0f, top(Destination.Stations))

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertClosed()
    }

    @Test
    fun itFollowsTheFingerWithThePageBehindShowing() {
        open()
        player().performTouchInput {
            down(Offset(centerX, height / 3f))
            slowly(400f, 400f)
        }
        compose.waitForIdle()
        // The finger moved 400 px; the first few, the touch slop, start the drag.
        val top = top()!!
        assertTrue("it moved with the finger: $top", top in 360f..400f)
        assertEquals("the page behind, in its place", 0f, top(Destination.Stations))
        player().performTouchInput { up() }
        compose.waitForIdle()
        assertClosed()
    }

    @Test
    fun releasedPastTheThresholdMovingSlowlyDownItCloses() {
        open()
        drag(200f)
        assertClosed()
    }

    @Test
    fun releasedShortOfTheThresholdItSpringsBack() {
        open()
        drag(90f)
        assertOpen()
    }

    @Test
    fun releasedStillShortOfHalfWayItSpringsBackThoughPastTheThreshold() {
        open()
        drag(height() * 0.4f, pixelsPerSecond = 400f, stillFor = 200)
        assertOpen()
    }

    @Test
    fun releasedStillPastHalfWayItCloses() {
        open()
        drag(height() * 0.6f, pixelsPerSecond = 400f, stillFor = 200)
        assertClosed()
    }

    @Test
    fun aFlingDownClosesIt() {
        open()
        // 60 px in 50 ms: short of the threshold, but well over Material's 250 px a second.
        player().performTouchInput {
            swipe(Offset(centerX, height * 0.3f), Offset(centerX, height * 0.3f + 60f), 50)
        }
        compose.waitForIdle()
        assertClosed()
    }

    @Test
    fun anUpwardDragNeverMovesItAboveItsPlace() {
        open()
        player().performTouchInput {
            down(Offset(centerX, height / 2f))
            slowly(-300f, 400f)
        }
        compose.waitForIdle()
        assertEquals(0f, top())
        player().performTouchInput { up() }
        compose.waitForIdle()
        assertOpen()
    }

    @Test
    fun draggedDownAndBackUpItStaysOpen() {
        open()
        player().performTouchInput {
            down(Offset(centerX, height / 3f))
            slowly(300f, 400f)
            slowly(-400f, 400f)
            up()
        }
        compose.waitForIdle()
        assertOpen()
    }

    /**
     * The frame shows the mini player again as soon as the player closes, leaving the pages less
     * height; the player slides down as it was, its controls where they were in it.
     */
    @Test
    fun itsControlsKeepTheirPlaceInItAsItCloses() {
        open()
        val pause =
            compose.onNode(
                hasContentDescription("Pause") and hasAnyAncestor(hasTestTag(NOW_PLAYING_TAG)),
            )
        fun fromTop() = pause.fetchSemanticsNode().positionInRoot.y - top()!!
        val before = fromTop()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Close player").performClick()
        repeat(4) {
            frame()
            assertEquals(before, fromTop(), 1f)
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertClosed()
    }

    /** A phone held sideways: two columns, the artwork, which does not scroll, beside the rest. */
    @Test
    @Config(qualifiers = "w915dp-h412dp-xhdpi")
    fun inTwoColumnsASwipeOnTheArtworkOrBesideItClosesIt() {
        open()
        player().performTouchInput {
            swipe(
                Offset(width * 0.2f, height * 0.3f),
                Offset(width * 0.2f, height * 0.3f + 60f),
                50,
            )
        }
        compose.waitForIdle()
        assertClosed()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.waitForIdle()
        assertOpen()
        player().performTouchInput {
            swipe(
                Offset(width * 0.7f, height * 0.3f),
                Offset(width * 0.7f, height * 0.3f + 60f),
                50,
            )
        }
        compose.waitForIdle()
        assertClosed()
    }

    @Test
    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    fun inTheCentredColumnASwipeClosesIt() {
        open()
        drag(300f)
        assertClosed()
    }

    /** On a small phone at the largest text the player scrolls. */
    @Test
    @Config(qualifiers = "w360dp-h600dp-xhdpi", fontScale = 2f)
    fun whenItsContentIsScrolledADragDownScrollsItToTheTopFirst() {
        open()
        val scroller =
            compose.onNode(hasScrollAction() and hasAnyAncestor(hasTestTag(NOW_PLAYING_TAG)))
        fun scrolled() =
            scroller
                .fetchSemanticsNode()
                .config[SemanticsProperties.VerticalScrollAxisRange]
                .value()
        player().performTouchInput { swipeUp() }
        compose.waitForIdle()
        val bottom = scrolled()
        assertTrue("the content scrolled: $bottom", bottom > 100f)
        assertOpen()

        drag(bottom / 2)
        val left = scrolled()
        assertTrue("it scrolled back up part of the way: $left of $bottom", left in 1f..<bottom)
        assertOpen()

        drag(bottom / 2 + 400f)
        assertClosed()
    }

    /** Opens Now playing over Settings, itself over Stations. */
    private fun openOverSettings() {
        show()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Settings").performClick()
        compose.waitForIdle()
        reopen()
    }

    private fun reopen() {
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.waitForIdle()
        assertOpen()
    }

    /** A swipe that closes the player, if it is still there. */
    private fun fling() {
        if (top() == null) return
        player().performTouchInput {
            swipe(Offset(centerX, height * 0.3f), Offset(centerX, height * 0.3f + 60f), 50)
        }
    }

    /** Close, if the player is still there. */
    private fun tapClose() {
        if (top() == null) return
        compose
            .onNodeWithContentDescription("Close player")
            .performSemanticsAction(SemanticsActions.OnClick)
    }

    /**
     * Does [first], lets some frames pass, then does [second]: only Now playing closes, to
     * Settings, with the page under that never seen on the way, and it opens again as it should.
     */
    private fun assertClosesOnlyThePlayer(first: () -> Unit, second: () -> Unit) {
        for (between in 0..16 step 2) {
            val stations = mutableListOf<Float?>()
            fun frames(count: Int) =
                repeat(count) {
                    frame()
                    stations += top(Destination.Stations)
                }
            compose.mainClock.autoAdvance = false
            first()
            frames(between)
            second()
            frames(40)
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()

            player().assertDoesNotExist()
            val said = "$between frames between"
            assertEquals(said, 0f, top(Destination.Settings))
            assertTrue("$said, Stations: $stations", stations.all { it == null })
            reopen()
        }
    }

    /** The swipe is on the player as it sinks, which it moves no more. */
    @Test
    fun aSwipeAfterCloseClosesOnlyThePlayer() {
        openOverSettings()
        assertClosesOnlyThePlayer(::tapClose, ::fling)
    }

    @Test
    fun closeAfterASwipeClosesOnlyThePlayer() {
        openOverSettings()
        assertClosesOnlyThePlayer(::fling, ::tapClose)
    }

    /** A swipe let go too soon to close, as the player returns to its place. */
    @Test
    fun closeAfterAHalfSwipeClosesOnlyThePlayer() {
        openOverSettings()
        assertClosesOnlyThePlayer(
            {
                player().performTouchInput {
                    down(Offset(centerX, height / 3f))
                    slowly(90f, 100f)
                    up()
                }
            },
            ::tapClose,
        )
    }

    /** The finger still holds the player as it is closed, and lets go once it has gone on. */
    @Test
    fun closeWhileTheFingerHoldsItClosesOnlyThePlayer() {
        openOverSettings()
        assertClosesOnlyThePlayer(
            {
                compose.onRoot().performTouchInput {
                    down(Offset(centerX, height / 3f))
                    slowly(400f, 400f)
                }
                tapClose()
            },
            {
                compose.onRoot().performTouchInput {
                    slowly(100f, 400f)
                    up()
                }
            },
        )
    }

    private fun tab(name: String) =
        compose.onNode(hasText(name) and hasAnyAncestor(hasTestTag(FrameTags.BOTTOM_BAR)))

    private fun tapFavourites() {
        tab("Favourites").performSemanticsAction(SemanticsActions.OnClick)
    }

    /** From the player over Stations, [first] and [second], one of them the Favourites tab. */
    private fun assertOpensFavourites(first: () -> Unit, second: () -> Unit) {
        open()
        for (between in 0..16 step 2) {
            compose.mainClock.autoAdvance = false
            first()
            repeat(between) { frame() }
            second()
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()

            player().assertDoesNotExist()
            assertEquals("$between frames between", 0f, top(Destination.Favourites))
            tab("Stations").performClick()
            reopen()
        }
    }

    @Test fun aTabAfterASwipeIsTheOneOpened() = assertOpensFavourites(::fling, ::tapFavourites)

    @Test fun aTabBeforeASwipeIsTheOneOpened() = assertOpensFavourites(::tapFavourites, ::fling)
}
