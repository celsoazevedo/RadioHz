package com.celsoazevedo.radiohz.testing

import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.ui.components.GroupItem
import com.celsoazevedo.radiohz.ui.components.GroupPlace
import com.celsoazevedo.radiohz.ui.theme.FadeThroughContent
import com.celsoazevedo.radiohz.ui.theme.Motion
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Proves that assertMotion() finds a node that did not change but moves away and back, a node moved
 * by a sibling growing without animation, a node that snaps to its end, one that goes past its end
 * and back, one that moves back and forth, two pages readable at once, also where something moves
 * by itself, a change longer than its limit, one that ends a frame after it, or a millisecond after
 * a limit that falls on a frame, a still area in which a text fades or changes colour, which leaves
 * every node in its place, a text that moves across one fading in, which every rule looks for in
 * the whole content unless it names another area, a text showing through a surface that is not
 * opaque, a text that stays but dips, a little or to nothing, is gone for two frames or has what is
 * behind it flash, a little grey or with a hover layer too, also beside a row chosen and inside a
 * button pressed by touch, a text that dips a little at the window's edge or in a column that holds
 * a text that changes, a text wiped sideways, also by 2 px, and a fade that outlasts its limit on
 * screen; and that it accepts a sheet rising in with Motion.riseWithRoom, a fade-through with
 * Motion.fadeThrough(), the same beside a still area that stays and in a room of fixed width, a
 * change of size at Motion.spatial() whose displaced neighbour may move, a text whose words change
 * in place, a text that fades in only once the one crossing it has moved, a text hidden under an
 * opaque surface of another colour, a fade within its limit, a change that ends at its limit, also
 * one that falls on a frame, an indicator that moves by itself, also in a replaced area, what a row
 * chosen holds changing with it, a text cut by a page as it shrinks, a button pressed by touch,
 * whose ripple and pressed state are not drawn, a text that dips a little between a text that
 * changes and a bar that comes or moves, a text replaced in place cut by 1 px, and nothing moving
 * at all; that what stays is held to the pixel but near the edge of what moves; and that a pixel's
 * alpha is held as its colour is. Each failure is checked by its message, so that the proof cannot
 * pass by failing for another reason.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
class MotionCheckTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var changed by mutableStateOf(false)

    /**
     * The default text area is the activity's root, found by what it holds, whatever the order of
     * the roots: with a dialog and a menu open, three roots, and it is the one with the page.
     */
    @Test
    fun theContentIsTheActivitysRootWithADialogAndAMenuOpen() {
        compose.setContent {
            Text(STILL)
            Dialog(onDismissRequest = {}) { Text(MOVER) }
            Popup { Text(NEIGHBOUR) }
        }

        val roots = compose.onAllNodes(isRoot(), useUnmergedTree = true)
        roots.assertCountEquals(3)
        val found = compose.onAllNodes(content, useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(1, found.size)
        compose
            .onNode(
                hasText(STILL) and hasAnyAncestor(content),
                useUnmergedTree = true,
            )
            .assertExists()
    }

    /** A text that stays, while another changes beside it, but dips to nothing and comes back. */
    @Test
    fun findsATextThatStaysButDipsToNothing() {
        compose.setContent { Stays(changed, dips = true) }

        assertFails("\"$STILL\"", "stays but does not keep showing", "neither as before") {
            compose.assertMotion(KEEPS_SHOWING) { changed = true }
        }
    }

    /** Its twin: the text that stays keeps showing. */
    @Test
    fun acceptsATextThatStaysAndKeepsShowing() {
        compose.setContent { Stays(changed) }

        compose.assertMotion(KEEPS_SHOWING) { changed = true }
    }

    /** A text that stays but is gone for two frames. */
    @Test
    fun findsATextThatStaysButIsGoneForTwoFrames() {
        compose.setContent { Stays(changed, goneFrames = 2) }

        assertFails("\"$STILL\"", "stays but does not keep showing") {
            compose.assertMotion(KEEPS_SHOWING) { changed = true }
        }
    }

    /** What is behind a text that stays flashes red for a few frames. */
    @Test
    fun findsABackgroundThatFlashes() {
        compose.setContent { Stays(changed, flashes = true) }

        assertFails("stays but does not keep showing") {
            compose.assertMotion(KEEPS_SHOWING) { changed = true }
        }
    }

    /** What is behind a text that stays, 300 dp wide, flashes to #DFDFDF, 32 of 255 off white. */
    @Test
    fun findsABackgroundThatFlashesALittleGrey() {
        compose.setContent {
            Stays(changed, flashes = true, flashColour = Color(0xFFDFDFDF))
        }

        assertFails("\"$STILL\"", "stays but does not keep showing") {
            compose.assertMotion(KEEPS_SHOWING) { changed = true }
        }
    }

    /** What is behind a text that stays shows a hover layer, 20 of 255 off white, for 12 frames. */
    @Test
    fun findsAHoverLayerThatFlashesBehindATextThatStays() {
        compose.setContent {
            Stays(changed, flashes = true, flashColour = Color(0xFFEBEBEB), flashFrames = 12)
        }

        assertFails("\"$STILL\"", "stays but does not keep showing") {
            compose.assertMotion(KEEPS_SHOWING) { changed = true }
        }
    }

    /**
     * A text that stays, in Material's onSurfaceVariant, is drawn at 85% for 6 frames: its ink
     * differs by at most 27 of 255.
     */
    @Test
    fun findsATextThatStaysButDimsALittle() {
        compose.setContent {
            Stays(changed, dimTo = 0.85f, dimFrames = 6, colour = Color(0xFF49454F))
        }

        assertFails("\"$STILL\"", "stays but does not keep showing") {
            compose.assertMotion(KEEPS_SHOWING) { changed = true }
        }
    }

    /**
     * What stays is held to the pixel, but within 8 dp of the edge of what moves or changes, on
     * either side, where a pixel within 32 of 255 of before or after, each channel, is taken for
     * it: there an edge that cuts what stays smooths it (a page whose room shrinks cuts a text,
     * [acceptsATextThatThePageItIsInCutsAsItShrinks]). Each number is held on both sides, at xhdpi,
     * 2 pixels to the dp.
     */
    @Test
    fun whatStaysIsHeldToThePixelButNearTheEdgeOfWhatMoves() {
        val white = 0xFFFFFFFF.toInt()
        val area = Rect(0f, 0f, 60f, 20f)
        // What moves has its left edge at x = 30.
        val edge = listOf(Rect(30f, -100f, 100f, 100f))
        fun strayingWith(x: Int, colour: Int): Int {
            val now = IntArray(1200) { white }
            now[5 * 60 + x] = colour
            val was = Pixels(60, 20, IntArray(1200) { white })
            return neither(Pixels(60, 20, now), was, was, area, emptyList(), edge, EDGE_DP * 2f)
        }
        fun grey(off: Int) = (0xFF shl 24) or ((255 - off) * 0x010101)

        assertEquals(32, KEPT_TOLERANCE)
        assertEquals(8f, EDGE_DP)
        for (x in listOf(14, 29, 30, 45)) {
            assertEquals("32 off at x $x, near the edge", 0, strayingWith(x, grey(32)))
            assertEquals("33 off at x $x, near the edge", 1, strayingWith(x, grey(33)))
        }
        for (x in listOf(0, 13, 46, 59)) {
            assertEquals("1 off at x $x, away from the edge", 1, strayingWith(x, grey(1)))
        }
        assertEquals("1 off with no edge", 1, neitherWithoutEdges(grey(1)))
    }

    /**
     * A text narrower than [EDGE_DP] that stays at the window's left edge and is drawn at 88% for 6
     * frames, 31 of 255 off at most, while a text far from it changes: the window holds what
     * changes, but its edge, which does not move, smooths nothing.
     */
    @Test
    fun findsATextThatDipsALittleAtTheWindowsEdge() {
        compose.setContent { DipsBesideTheWindowsEdge(changed, at = 0.dp) }
        val width = compose.onNodeWithText(NARROW).fetchSemanticsNode().size.width
        assertTrue("$NARROW is $width px wide", width <= EDGE_DP * compose.density.density)

        assertFails("\"$NARROW\"", "stays but does not keep showing") {
            compose.assertMotion(KEEPS_SHOWING) { changed = true }
        }
    }

    /** Its twin: the same 40 dp from the window's edge. */
    @Test
    fun findsATextThatDipsALittleAwayFromTheWindowsEdge() {
        compose.setContent { DipsBesideTheWindowsEdge(changed, at = 40.dp) }

        assertFails("\"$NARROW\"", "stays but does not keep showing") {
            compose.assertMotion(KEEPS_SHOWING) { changed = true }
        }
    }

    /**
     * A text drawn at 88% for 6 frames below a text that changes, in a column with a test tag, a
     * node that changes only by what it holds: its edges, which do not move, smooth nothing.
     */
    @Test
    fun findsATextThatDipsALittleInATaggedColumnThatHoldsATextThatChanges() {
        compose.setContent { DipsInAColumn(changed, tagged = true) }

        assertFails("\"$STILL\"", "stays but does not keep showing") {
            compose.assertMotion(KEEPS_SHOWING) { changed = true }
        }
    }

    /** Its twin: the same in a column without a tag, which is no node. */
    @Test
    fun findsATextThatDipsALittleInAColumnThatHoldsATextThatChanges() {
        compose.setContent { DipsInAColumn(changed, tagged = false) }

        assertFails("\"$STILL\"", "stays but does not keep showing") {
            compose.assertMotion(KEEPS_SHOWING) { changed = true }
        }
    }

    /**
     * Within [EDGE_DP] of the edges of a text whose words change, above, and of a bar that comes,
     * below, a text drawn at 88% for 6 frames is within the tolerance: there an edge may smooth it.
     */
    @Test
    fun acceptsATextThatDipsALittleBetweenATextThatChangesAndABarThatComes() {
        compose.setContent { DipsBetween(changed, barMoves = false) }

        compose.assertMotion(KEEPS_SHOWING) { changed = true }
    }

    /**
     * The same within [EDGE_DP] of the edges of a bar that moves, above, and a text that changes.
     */
    @Test
    fun acceptsATextThatDipsALittleBetweenABarThatMovesAndATextThatChanges() {
        compose.setContent { DipsBetween(changed, barMoves = true) }

        compose.assertMotion(KEEPS_SHOWING.copy(mayMove = hasTestTag(MOVER))) { changed = true }
    }

    /**
     * A text whose words change in place, drawn cut 2 px narrower than it settles until 4 frames
     * after the change: more than a pixel.
     */
    @Test
    fun findsATextReplacedInPlaceCutTwoPixelsNarrower() {
        compose.setContent { CutWhileReplaced(changed, cutPixels = 2) }

        assertFails("is wiped sideways: at ", "drawn cut to 398 px of its 400 px") {
            compose.assertMotion(MotionRule(limitMillis = 300)) { changed = true }
        }
    }

    /** Its twin: cut 1 px narrower, no more than a pixel, as rounding may. */
    @Test
    fun acceptsATextReplacedInPlaceCutOnePixelNarrower() {
        compose.setContent { CutWhileReplaced(changed, cutPixels = 1) }

        compose.assertMotion(MotionRule(limitMillis = 300)) { changed = true }
    }

    /**
     * A text that comes cut from its end by the room of the narrower one it replaces, as the room's
     * width follows it.
     */
    @Test
    fun findsATextWipedSideways() {
        compose.setContent { Replaced(changed, fixedWidth = false) }

        assertFails("\"$LONGER\"", "is wiped sideways: at ", "drawn cut to") {
            compose.assertMotion(MotionRule(limitMillis = 500)) { changed = true }
        }
    }

    /** Its twin: in a room of fixed width, only the height follows, and nothing is cut. */
    @Test
    fun acceptsATextFadingThroughInARoomOfFixedWidth() {
        compose.setContent { Replaced(changed, fixedWidth = true) }

        compose.assertMotion(MotionRule(limitMillis = 500)) { changed = true }
    }

    /** A text whose room opens across where no text was, as Motion.expandAcross opens it. */
    @Test
    fun acceptsATextWhoseRoomOpensAcross() {
        compose.setContent {
            Row(Modifier.height(48.dp).background(Color.White)) {
                Text(STILL)
                AnimatedVisibility(changed, enter = Motion.expandAcross) {
                    Text(LONGER, fontSize = 24.sp)
                }
            }
        }

        compose.assertMotion(MotionRule(limitMillis = 500)) { changed = true }
    }

    /**
     * A pixel whose alpha alone differs from before and after by more than the tolerance is
     * neither, with a tolerance and without: what shows through it differs. One within the
     * tolerance in every channel, alpha too, is taken for them. The content's window, captured
     * whole, is opaque, so no walk can show this.
     */
    @Test
    fun aPixelsAlphaIsHeldAsItsColourIs() {
        val white = 0xFFFFFFFF.toInt()
        val halfWhite = 0x80FFFFFF.toInt()
        val nearWhite = 0xE0E0E0E0.toInt()

        assertTrue("half alpha, exactly", strays(halfWhite, white, white, tolerance = 0))
        assertTrue("half alpha, within 32", strays(halfWhite, white, white, tolerance = 32))
        assertFalse(
            "31 off in every channel, alpha too",
            strays(nearWhite, white, white, tolerance = 32),
        )
    }

    /** A text that comes fades in over three seconds, though its node is there at once. */
    @Test
    fun findsAFadeThatOutlastsItsLimitOnScreen() {
        compose.setContent { FadesIn(changed, millis = 3000) }

        assertFails("Still changing at", "pixels of the content are not yet as they settle") {
            compose.assertMotion(SETTLES_ON_SCREEN) { changed = true }
        }
    }

    /** Its twin: the same fade within the limit. */
    @Test
    fun acceptsAFadeWithinItsLimitOnScreen() {
        compose.setContent { FadesIn(changed, millis = 200) }

        compose.assertMotion(SETTLES_ON_SCREEN) { changed = true }
    }

    /** Every rule holds the content's pixels to its limit. */
    @Test
    fun aFadeThatOutlastsItsLimitOnScreenIsFoundByEveryRule() {
        compose.setContent { FadesIn(changed, millis = 3000) }

        assertFails("pixels of the content are not yet as they settle") {
            compose.assertMotion(MotionRule(limitMillis = 300)) { changed = true }
        }
    }

    /** An indicator that spins by itself beside a text that changes is not taken for a change. */
    @Test
    fun acceptsAnIndicatorThatMovesByItself() {
        compose.setContent {
            Column {
                CircularProgressIndicator()
                Text(if (changed) MOVER else NEIGHBOUR)
            }
        }

        compose.assertMotion(KEEPS_SHOWING) { changed = true }
    }

    /**
     * A button pressed by touch, which changes a text above it: Material's ripple and pressed
     * state, which Android draws on its own clock, are not drawn (RippleNotDrawn), so the button
     * keeps showing. This shows that a press is not taken for a fault, not that it looks right.
     */
    @Test
    fun acceptsAButtonPressedByTouch() {
        compose.setContent { PressedButton(dips = false) }

        compose.assertMotion(KEEPS_SHOWING) {
            compose.onNodeWithText(BUTTON).performClick()
        }
    }

    /** Its twin: in the button pressed by touch, a fault is still found, its label dipping. */
    @Test
    fun findsALabelThatDipsInAButtonPressedByTouch() {
        compose.setContent { PressedButton(dips = true) }

        assertFails("\"$BUTTON\"", "stays but does not keep showing") {
            compose.assertMotion(KEEPS_SHOWING) { compose.onNodeWithText(BUTTON).performClick() }
        }
    }

    /**
     * A row chosen, its own state changing, whose mark fades in as a Material control in it moves:
     * what is in a node that changed changes with it.
     */
    @Test
    fun acceptsWhatARowChosenHoldsChangingWithIt() {
        compose.setContent { Chosen(changed, flashesBeside = false) }

        compose.assertMotion(KEEPS_SHOWING) { changed = true }
    }

    /** Its twin: beside the row chosen, a text that stays and flashes is still found. */
    @Test
    fun findsWhatFlashesBesideARowChosen() {
        compose.setContent { Chosen(changed, flashesBeside = true) }

        assertFails("\"$STILL\"", "stays but does not keep showing") {
            compose.assertMotion(KEEPS_SHOWING) { changed = true }
        }
    }

    /**
     * A group's item whose corners change steadily, as when its place in its group changes: its
     * corners are neither as before nor as after on the frames between, and they change in place.
     */
    @Test
    fun acceptsAnItemsCornersChangingSteadily() {
        compose.setContent { Corners(changed, dips = false) }

        compose.assertMotion(KEEPS_SHOWING) { changed = true }
    }

    /** Its twin: the text in the item, which stays, dips, and is still found. */
    @Test
    fun findsATextThatDipsInAnItemWhoseCornersChange() {
        compose.setContent { Corners(changed, dips = true) }

        assertFails("\"$STILL\"", "stays but does not keep showing") {
            compose.assertMotion(KEEPS_SHOWING) { changed = true }
        }
    }

    /**
     * A page whose room shrinks, as the mini player takes it, cuts a text that stays: each of its
     * pixels is as before or as after, though the text as a whole is neither on the frames between.
     */
    @Test
    fun acceptsATextThatThePageItIsInCutsAsItShrinks() {
        compose.setContent { Cut(changed) }

        compose.assertMotion(KEEPS_SHOWING.copy(mayMove = hasTestTag(PAGES))) { changed = true }
    }

    @Test
    fun findsANodeThatDidNotChangeButMovesAwayAndBack() {
        compose.setContent { Twitch(changed) }

        assertFails("node", "\"$STILL\"", "did not change place but moved: at ", " ms ") {
            compose.assertMotion(MotionRule(limitMillis = 300)) { changed = true }
        }
    }

    @Test
    fun findsANodeMovedByASiblingGrowingWithoutAnimation() {
        compose.setContent { Grows(changed, animated = false) }

        assertFails("\"$NEIGHBOUR\"", "moved from", "without changing") {
            compose.assertMotion(MotionRule(limitMillis = 300)) { changed = true }
        }
    }

    @Test
    fun findsANodeThatSnapsToItsEnd() {
        compose.setContent { Mover(changed, snap()) }

        assertFails("tagged \"$MOVER\"", "its left edge", "jumps 200 of its 200 px at 48 ms") {
            compose.assertMotion(MOVER_RULE) { changed = true }
        }
    }

    /** A spring damped at 0.3 overshoots by over a third of its travel; Material's, by 0.15%. */
    @Test
    fun findsANodeThatGoesPastItsEnd() {
        compose.setContent { Mover(changed, spring(dampingRatio = 0.3f)) }

        assertFails("tagged \"$MOVER\"", "px past its end at", "ms") {
            compose.assertMotion(MOVER_RULE.copy(limitMillis = 2_000)) { changed = true }
        }
    }

    @Test
    fun findsANodeThatMovesBackAndForth() {
        compose.setContent {
            Mover(
                changed,
                keyframes {
                    durationMillis = 300
                    80.dp at 100
                    20.dp at 200
                },
            )
        }

        assertFails("tagged \"$MOVER\"", "goes back", "ms") {
            compose.assertMotion(MOVER_RULE) { changed = true }
        }
    }

    /** Compose's own Crossfade fades both pages at once. */
    @Test
    fun findsTwoPagesReadableAtOnce() {
        compose.setContent { Pages(changed, crossfade = true) }

        assertFails(
            "Both pages readable at once in the replaced area",
            "of the page before shows",
        ) {
            compose.assertMotion(PAGES_RULE) { changed = true }
        }
    }

    /** A page growing as the two cross-fade is found readable with the page before. */
    @Test
    fun findsTwoPagesReadableAtOnceAsAPageGrows() {
        compose.setContent { Pages(changed, crossfade = true, grows = true) }

        assertFails("Both pages readable at once in the replaced area") {
            compose.assertMotion(PAGES_RULE) { changed = true }
        }
    }

    /**
     * A replaced area in which an indicator spins by itself: its pixels are left out of the area,
     * which otherwise would never settle.
     */
    @Test
    fun acceptsAReplacedAreaInWhichSomethingMovesByItself() {
        compose.setContent { Pages(changed, crossfade = false, spinning = true) }

        compose.assertMotion(PAGES_RULE) { changed = true }
    }

    /** Its twin: there, two pages readable at once are still found. */
    @Test
    fun findsTwoPagesReadableAtOnceWhereSomethingMovesByItself() {
        compose.setContent { Pages(changed, crossfade = true, spinning = true) }

        assertFails("Both pages readable at once in the replaced area") {
            compose.assertMotion(PAGES_RULE) { changed = true }
        }
    }

    /**
     * A page with a text field, whose pixels are left out of the area as what moves by itself,
     * sliding in along the shared axis after the page before has faded out: where the pages are on
     * a frame, what is left out is no ink of either page, though it stays where the field settles.
     */
    @Test
    fun acceptsAPageWithATextFieldSlidingIn() {
        compose.setContent { Pages(changed, crossfade = false, field = true) }

        compose.assertMotion(SLIDING_PAGES_RULE) { changed = true }
    }

    /** Its twin: the same pages sliding as they cross-fade are found readable at once. */
    @Test
    fun findsTwoPagesReadableAtOnceWhereATextFieldSlidesIn() {
        compose.setContent { Pages(changed, crossfade = true, field = true) }

        assertFails("Both pages readable at once in the replaced area") {
            compose.assertMotion(SLIDING_PAGES_RULE) { changed = true }
        }
    }

    @Test
    fun findsAChangeLongerThanItsLimit() {
        compose.setContent { Mover(changed, tween(1_000)) }

        assertFails(
            "Still changing at 352 ms, the first frame at or after the limit of 300 ms",
            "tagged \"$MOVER\"",
        ) {
            compose.assertMotion(MOVER_RULE) { changed = true }
        }
    }

    /**
     * A move of 316 ms, a frame past its limit of 300 ms: the first frame at or after the limit,
     * 352 ms after the change (the animation 304 ms in), shows it still moving.
     */
    @Test
    fun findsAChangeThatEndsAFrameAfterItsLimit() {
        compose.setContent { Mover(changed, tween(316, easing = LinearEasing)) }

        assertFails(
            "Still changing at 352 ms, the first frame at or after the limit of 300 ms",
            MOVER,
        ) {
            compose.assertMotion(MOVER_RULE) { changed = true }
        }
    }

    /**
     * Its twin: a move of exactly its limit, 300 ms, which no frame shows ending, since frames come
     * at 288 and 304 ms into it, has ended on the first frame at or after the limit.
     */
    @Test
    fun acceptsAChangeThatEndsAtItsLimit() {
        compose.setContent { Mover(changed, tween(300, easing = LinearEasing)) }

        compose.assertMotion(MOVER_RULE) { changed = true }
    }

    /**
     * Under a limit of 224 ms, whose first frame at or after it, 272 ms after the change, is the
     * limit itself, a move of 225 ms has not ended: no time past the limit is allowed there.
     */
    @Test
    fun findsAChangeThatEndsAMillisecondAfterALimitThatFallsOnAFrame() {
        compose.setContent { Mover(changed, tween(225, easing = LinearEasing)) }

        assertFails(
            "Still changing at 272 ms, the first frame at or after the limit of 224 ms",
            MOVER,
        ) {
            compose.assertMotion(MOVER_RULE.copy(limitMillis = 224)) { changed = true }
        }
    }

    /** Its twin: a move of exactly that limit, 224 ms, has ended on that frame. */
    @Test
    fun acceptsAChangeThatEndsAtALimitThatFallsOnAFrame() {
        compose.setContent { Mover(changed, tween(224, easing = LinearEasing)) }

        compose.assertMotion(MOVER_RULE.copy(limitMillis = 224)) { changed = true }
    }

    @Test
    fun findsAStillAreaInWhichATextFades() {
        compose.setContent {
            PagesBesidePane(changed) {
                val alpha by animateFloatAsState(if (changed) 0.4f else 1f, tween(200))
                Text(STILL, Modifier.alpha(alpha), fontSize = 24.sp)
            }
        }

        assertFails(STILL_AREA_CHANGED, " ms (", " pixels)") {
            compose.assertMotion(PANE_RULE) { changed = true }
        }
    }

    /** The node check alone accepts this: see acceptsNothingMoving(). */
    @Test
    fun findsAStillAreaInWhichATextChangesColour() {
        compose.setContent {
            PagesBesidePane(changed) {
                Text(STILL, color = if (changed) Color.Red else Color.Black, fontSize = 24.sp)
            }
        }

        assertFails(STILL_AREA_CHANGED, " ms (", " pixels)") {
            compose.assertMotion(PANE_RULE) { changed = true }
        }
    }

    /** The fault the rows of a list showed when what was below them moved down across them. */
    @Test
    fun findsATextThatMovesAcrossOneFadingIn() {
        compose.setContent { Crossing(changed, fadeDelayMillis = 0) }

        assertFails("\"$ARRIVING\"", "\"$NEIGHBOUR\"", "are drawn over each other at ", " ms (") {
            compose.assertMotion(CROSSING_RULE) { changed = true }
        }
    }

    /**
     * A card slides over a text and past it, grey while it moves, its own text crossing the text it
     * covers: what an opaque surface covers does not show, whatever its colour, as a row dragged
     * over another with its pressed state's layer.
     */
    @Test
    fun acceptsATextHiddenUnderASurfaceOfAnotherColour() {
        compose.setContent { CardOver(changed, opacity = 1f) }

        compose.assertMotion(CARD_RULE) { changed = true }
    }

    /** Its twin: through a card at half its opacity, the text it passes over shows. */
    @Test
    fun findsATextShowingThroughASurfaceThatIsNotOpaque() {
        compose.setContent { CardOver(changed, opacity = 0.5f) }

        assertFails("\"$NEIGHBOUR\"", "\"$CARD\"", "are drawn over each other at ") {
            compose.assertMotion(CARD_RULE) { changed = true }
        }
    }

    @Test
    fun acceptsASheetRisingIn() {
        compose.setContent { Sheet(changed) }

        compose.assertMotion(MotionRule(limitMillis = 500)) { changed = true }
    }

    /**
     * Material's fade-through, the page after growing from 92% as it fades in: its ink is looked
     * for where it is drawn, at the size it is drawn, so the page before, gone, is not taken to
     * show, nor the two texts to cross.
     */
    @Test
    fun acceptsAFadeThrough() {
        compose.setContent { Pages(changed, crossfade = false) }

        compose.assertMotion(PAGES_RULE) { changed = true }
    }

    @Test
    fun acceptsAFadeThroughBesideAStillAreaThatStays() {
        compose.setContent { PagesBesidePane(changed) { Text(STILL, fontSize = 24.sp) } }

        compose.assertMotion(PANE_RULE) { changed = true }
    }

    @Test
    fun acceptsAChangeOfSizeWhoseDisplacedNeighbourMayMove() {
        compose.setContent { Grows(changed, animated = true) }

        compose.assertMotion(MotionRule(limitMillis = 500, mayMove = hasText(NEIGHBOUR))) {
            changed = true
        }
    }

    /** It changes in place: its new bounds, wider at once, overlap its old ones. */
    @Test
    fun acceptsATextChangingItsWordsInPlace() {
        compose.setContent { Text(if (changed) "A longer text" else "Short") }

        compose.assertMotion(MotionRule(limitMillis = 0)) { changed = true }
    }

    @Test
    fun acceptsATextThatFadesInOnceTheOneCrossingItHasMoved() {
        compose.setContent { Crossing(changed, fadeDelayMillis = 400) }

        // The text fades in until 600 ms.
        compose.assertMotion(CROSSING_RULE.copy(limitMillis = 600)) { changed = true }
    }

    /**
     * Two hidden texts meet while a third, shown, passes where they meet: that third is judged with
     * each of them, and its ink is not taken for theirs.
     */
    @Test
    fun acceptsATextPassingWhereTwoHiddenTextsMeet() {
        compose.setContent { HiddenMeeting(changed) }

        compose.assertMotion(
            MotionRule(limitMillis = 700, mayMove = hasText(NEIGHBOUR) or hasText(PASSING)),
        ) {
            changed = true
        }
    }

    /**
     * A text moves over the place of one in a room still closed, which cuts all of it away: only a
     * picture of its words shows there, and the text itself does not.
     */
    @Test
    fun acceptsATextPassingWhereARoomStillCutsAnotherAway() {
        compose.setContent { PassesARoom(changed, opensAtOnce = false) }

        compose.assertMotion(CROSSING_RULE.copy(limitMillis = 600)) { changed = true }
    }

    /** Its twin: in the room already open, the text shows as the other passes. */
    @Test
    fun findsATextPassingOverOneInAnOpenRoom() {
        compose.setContent { PassesARoom(changed, opensAtOnce = true) }

        assertFails("\"$ARRIVING\"", "\"$NEIGHBOUR\"", "are drawn over each other at ", " ms (") {
            compose.assertMotion(CROSSING_RULE.copy(limitMillis = 600)) { changed = true }
        }
    }

    /**
     * A third text, transparent and cut to a strip, hides nothing of two that meet beyond the strip
     * though laid out there too.
     */
    @Test
    fun findsATextPassingOverOneBesideATextCutAway() {
        compose.setContent {
            PassesARoom(changed, opensAtOnce = true)
            Box(Modifier.offset(y = 100.dp).size(20.dp, 60.dp).clipToBounds()) {
                Text(
                    LONGER,
                    Modifier.wrapContentWidth(Alignment.Start, unbounded = true),
                    color = Color.Transparent,
                    fontSize = 24.sp,
                )
            }
        }

        assertFails("\"$ARRIVING\"", "\"$NEIGHBOUR\"", "are drawn over each other at ", " ms (") {
            compose.assertMotion(CROSSING_RULE.copy(limitMillis = 600)) { changed = true }
        }
    }

    @Test
    fun acceptsNothingMoving() {
        compose.setContent { Text(STILL, color = if (changed) Color.Red else Color.Black) }

        compose.assertMotion(MotionRule(limitMillis = 0)) { changed = true }
    }

    private companion object {
        val MOVER_RULE = MotionRule(limitMillis = 300, mayMove = hasTestTag(MOVER))
        val PAGES_RULE = MotionRule(limitMillis = 300, replacedArea = hasTestTag(PAGES))
        val PANE_RULE = PAGES_RULE.copy(stillArea = hasTestTag(PANE))
        /** [PAGES_RULE] for pages that slide. */
        val SLIDING_PAGES_RULE = PAGES_RULE.copy(mayMove = hasTestTag(FIRST) or hasTestTag(SECOND))
        /** With the text area every rule has unless it names another: the whole content. */
        val CROSSING_RULE = MotionRule(limitMillis = 300, mayMove = hasText(NEIGHBOUR))

        /** A card sliding 200 dp over a text, with its text: it may move. */
        val CARD_RULE = MotionRule(limitMillis = 400, mayMove = hasTestTag(CARD))

        /** A change of 300 ms in which what stays must keep showing. */
        val KEEPS_SHOWING = MotionRule(limitMillis = 300)

        /** A change of 300 ms whose pixels must have settled by its limit. */
        val SETTLES_ON_SCREEN = MotionRule(limitMillis = 300)
        const val STILL_AREA_CHANGED =
            "The still area (TestTag = 'pane') is not as it was before the change at"
    }
}

/**
 * Proves that assertInstant(), with animations removed, finds an animation that ignores the
 * duration scale, a move by its nodes and a fade by its pixels, and a change that settles on the
 * fourth frame, and accepts the sheet, the fade-through and the change of size above, which are
 * then instant.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
class MotionCheckWithoutAnimationsTest {
    @get:Rule
    val compose =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(effectContext = AnimationsRemoved),
        )

    private var changed by mutableStateOf(false)

    /** Moved a little each frame by its own loop, which no duration scale reaches. */
    @Test
    fun findsAnAnimationThatIgnoresTheDurationScale() {
        compose.setContent {
            var progress by remember { mutableFloatStateOf(0f) }
            LaunchedEffect(changed) {
                if (!changed) return@LaunchedEffect
                val start = withFrameNanos { it }
                while (progress < 1f) {
                    progress = min(1f, (withFrameNanos { it } - start) / 300_000_000f)
                }
            }
            Box(
                Modifier.offset { IntOffset((progress * 200).roundToInt(), 0) }
                    .testTag(MOVER)
                    .size(48.dp),
            )
        }

        assertFails("Not instant: 3 frames after the change", "tagged \"$MOVER\"", "not yet at") {
            compose.assertInstant { changed = true }
        }
    }

    /**
     * A text that fades in by its own loop, which no duration scale reaches, its node there at
     * once: only its pixels show it is not instant.
     */
    @Test
    fun findsAFadeThatIgnoresTheDurationScale() {
        compose.setContent {
            var alpha by remember { mutableFloatStateOf(0f) }
            LaunchedEffect(changed) {
                if (!changed) return@LaunchedEffect
                val start = withFrameNanos { it }
                while (alpha < 1f) {
                    alpha = min(1f, (withFrameNanos { it } - start) / 300_000_000f)
                }
            }
            Column {
                Text(STILL)
                if (changed) Text(MOVER, Modifier.alpha(alpha))
            }
        }

        assertFails("Not instant: 3 frames after the change", "pixels of the content") {
            compose.assertInstant { changed = true }
        }
    }

    /**
     * Moved on the fourth frame after the change by a loop of its own: not as it settles on the
     * third, the one judged.
     */
    @Test
    fun findsAChangeThatSettlesOnTheFourthFrame() {
        compose.setContent {
            var moved by remember { mutableStateOf(false) }
            LaunchedEffect(changed) {
                if (!changed) return@LaunchedEffect
                repeat(FRAMES_BEFORE_THE_FOURTH) { withFrameNanos {} }
                moved = true
            }
            Box(Modifier.offset(x = if (moved) 100.dp else 0.dp).testTag(MOVER).size(48.dp))
        }

        assertFails("Not instant: 3 frames after the change", "tagged \"$MOVER\"", "not yet at") {
            compose.assertInstant { changed = true }
        }
    }

    @Test
    fun acceptsASheetRisingInAtOnce() {
        compose.setContent { Sheet(changed) }

        compose.assertInstant { changed = true }
    }

    @Test
    fun acceptsAFadeThroughAtOnce() {
        compose.setContent { Pages(changed, crossfade = false) }

        compose.assertInstant(hasTestTag(PAGES)) { changed = true }
    }

    @Test
    fun acceptsAChangeOfSizeAtOnce() {
        compose.setContent { Grows(changed, animated = true) }

        compose.assertInstant { changed = true }
    }
}

/** How many of 20 by 20 white pixels, with one [colour] in the middle, stray, with no edge near. */
private fun neitherWithoutEdges(colour: Int): Int {
    val white = 0xFFFFFFFF.toInt()
    val now = IntArray(400) { white }
    now[10 * 20 + 10] = colour
    val was = Pixels(20, 20, IntArray(400) { white })
    return neither(Pixels(20, 20, now), was, was, Rect(0f, 0f, 20f, 20f), emptyList())
}

private fun assertFails(vararg parts: String, check: () -> Unit) {
    val error = assertThrows(AssertionError::class.java) { check() }
    parts.forEach { assertTrue(error.message, error.message!!.contains(it)) }
}

/** A text that did not change, but is moved away for a few frames when [changed] turns true. */
@Composable
private fun Twitch(changed: Boolean) {
    var away by remember { mutableStateOf(false) }
    LaunchedEffect(changed) {
        if (!changed) return@LaunchedEffect
        away = true
        delay(48)
        away = false
    }
    Text(STILL, Modifier.offset(y = if (away) 40.dp else 0.dp))
}

/** A box that grows when [grown], with [animated] at Material's spatial spring, over a text. */
@Composable
private fun Grows(grown: Boolean, animated: Boolean) {
    Column {
        Box(
            Modifier.semantics { contentDescription = if (grown) "Grown" else "Small" }
                .then(if (animated) Modifier.animateContentSize(Motion.spatial()) else Modifier)
                .fillMaxWidth()
                .height(if (grown) 200.dp else 100.dp),
        )
        Text(NEIGHBOUR)
    }
}

/** A box that moves 100 dp, 200 px, to the right when [moved], at [spec]. */
@Composable
private fun Mover(moved: Boolean, spec: AnimationSpec<Dp>) {
    val x by animateDpAsState(if (moved) 100.dp else 0.dp, spec)
    Box(Modifier.offset(x = x).testTag(MOVER).size(48.dp))
}

/**
 * A page, then another, when [second], by Compose's Crossfade or Material's fade-through; with
 * [spinning], each page has an indicator that spins by itself below its text.
 */
@Composable
private fun Pages(
    second: Boolean,
    crossfade: Boolean,
    spinning: Boolean = false,
    field: Boolean = false,
    grows: Boolean = false,
) {
    Box(Modifier.fillMaxSize().background(Color.White).testTag(PAGES)) {
        val page =
            @Composable { isSecond: Boolean ->
                Column(Modifier.fillMaxSize().testTag(if (isSecond) SECOND else FIRST)) {
                    Text(if (isSecond) "Second page" else "First page", fontSize = 48.sp)
                    if (spinning) CircularProgressIndicator()
                    if (field && isSecond) {
                        OutlinedTextField(
                            "An address",
                            {},
                            Modifier.fillMaxWidth(),
                            label = { Text("Address") },
                        )
                    }
                }
            }
        // With a field, along the shared axis, as a form opened from another page.
        val slide = with(LocalDensity.current) { 30.dp.roundToPx() }
        when {
            field && crossfade ->
                AnimatedContent(
                    second,
                    transitionSpec = {
                        (slideInHorizontally(tween(300)) { slide } + fadeIn(tween(300)))
                            .togetherWith(
                                slideOutHorizontally(tween(300)) { -slide } + fadeOut(tween(300)),
                            )
                    },
                ) {
                    page(it)
                }
            field ->
                AnimatedContent(second, transitionSpec = { Motion.sharedAxisX(true, slide) }) {
                    page(it)
                }
            // Growing from 92% as it cross-fades, as a fade-through whose fades overlap.
            grows ->
                AnimatedContent(
                    second,
                    transitionSpec = {
                        (fadeIn(tween(300)) + scaleIn(tween(300), 0.92f)).togetherWith(
                            fadeOut(tween(300)),
                        )
                    },
                ) {
                    page(it)
                }
            crossfade -> Crossfade(second) { page(it) }
            else -> AnimatedContent(second, transitionSpec = { Motion.fadeThrough() }) { page(it) }
        }
    }
}

/** [Pages] fading through when [second], beside a pane that shows [pane]. */
@Composable
private fun PagesBesidePane(second: Boolean, pane: @Composable () -> Unit) {
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) { Pages(second, crossfade = false) }
        Box(Modifier.width(150.dp).fillMaxHeight().background(Color.White).testTag(PANE)) {
            pane()
        }
    }
}

/**
 * When [arrived], a text that comes where another is and fades in after [fadeDelayMillis], while
 * the other moves down 60 dp, past it, at Material's spatial spring.
 */
@Composable
private fun Crossing(arrived: Boolean, fadeDelayMillis: Int) {
    Box(Modifier.fillMaxSize().background(Color.White)) {
        if (arrived) {
            val alpha = remember { Animatable(0f) }
            LaunchedEffect(Unit) { alpha.animateTo(1f, tween(200, delayMillis = fadeDelayMillis)) }
            Text(ARRIVING, Modifier.alpha(alpha.value), fontSize = 24.sp)
        }
        val y by animateDpAsState(if (arrived) 60.dp else 0.dp, Motion.spatial())
        Text(NEIGHBOUR, Modifier.offset(y = y), fontSize = 24.sp)
    }
}

/**
 * When [arrived], a text that comes and one that moves down 60 dp onto it, both hidden until 400 ms
 * after, while a third, shown, moves 300 dp across where they meet.
 */
@Composable
private fun HiddenMeeting(arrived: Boolean) {
    Box(Modifier.fillMaxSize().background(Color.White)) {
        val alpha = remember { Animatable(1f) }
        LaunchedEffect(arrived) {
            if (!arrived) return@LaunchedEffect
            alpha.snapTo(0f)
            alpha.animateTo(1f, tween(200, delayMillis = 400))
        }
        if (arrived) {
            Text(ARRIVING, Modifier.offset(y = 60.dp).alpha(alpha.value), fontSize = 24.sp)
        }
        val y by animateDpAsState(if (arrived) 60.dp else 0.dp, Motion.spatial())
        Text(NEIGHBOUR, Modifier.offset(y = y).alpha(alpha.value), fontSize = 24.sp)
        val x by animateDpAsState(if (arrived) 300.dp else 0.dp, tween(400))
        Text(PASSING, Modifier.offset(x = x - 150.dp, y = 60.dp), fontSize = 24.sp)
    }
}

/**
 * When [passed], a text moves 200 dp down over the place of one that comes in a room, which is
 * closed until the other has moved, or open as the text comes when [opensAtOnce]. A picture of that
 * text's words, no text itself, is there from the start.
 */
@Composable
private fun PassesARoom(passed: Boolean, opensAtOnce: Boolean) {
    Box(Modifier.fillMaxSize().background(Color.White)) {
        val place = Modifier.offset(y = 100.dp)
        Text(ARRIVING, place.clearAndSetSemantics {}, fontSize = 24.sp)
        if (passed) {
            val room = remember { Animatable(if (opensAtOnce) 60f else 0f) }
            LaunchedEffect(Unit) { room.animateTo(60f, tween(200, delayMillis = 350)) }
            Box(place.height(room.value.dp).clipToBounds()) {
                Text(
                    ARRIVING,
                    Modifier.wrapContentHeight(Alignment.Top, unbounded = true),
                    fontSize = 24.sp,
                )
            }
        }
        val y by animateDpAsState(if (passed) 200.dp else 0.dp, tween(300))
        Text(NEIGHBOUR, Modifier.offset(y = y), fontSize = 24.sp)
    }
}

/**
 * When [moved], a card at [opacity] with a text of its own slides 200 dp down over [NEIGHBOUR] and
 * past it, in 300 ms: of the page's colour at rest, and grey while it moves, as a row dragged shows
 * its pressed state's layer.
 */
@Composable
private fun CardOver(moved: Boolean, opacity: Float) {
    Box(Modifier.fillMaxSize().background(Color.White)) {
        Text(NEIGHBOUR, Modifier.offset(x = 16.dp, y = 100.dp), fontSize = 24.sp)
        val y by animateDpAsState(if (moved) 200.dp else 0.dp, tween(300))
        val moving = y != 0.dp && y != 200.dp
        Box(
            Modifier.offset(y = y)
                .testTag(CARD)
                .alpha(opacity)
                .size(300.dp, 60.dp)
                .background(if (moving) Color.LightGray else Color.White),
        ) {
            Text(CARD, Modifier.offset(x = 16.dp, y = 8.dp), fontSize = 24.sp)
        }
    }
}

/** A sheet that rises in from the bottom when [shown], below a text that stays. */
@Composable
private fun Sheet(shown: Boolean) {
    Box(Modifier.fillMaxSize()) {
        Text(STILL)
        AnimatedVisibility(
            shown,
            Modifier.align(Alignment.BottomCenter),
            enter = Motion.riseWithRoom,
        ) {
            Box(Modifier.fillMaxWidth().height(200.dp).testTag(SHEET))
        }
    }
}

/**
 * [STILL], which stays, beside a text that changes with [changed]; on the change, [STILL] dips to
 * nothing and back if [dips], is gone for [goneFrames] frames, is drawn at [dimTo] for [dimFrames]
 * frames, or has what is behind it, 300 dp wide, flash [flashColour] for [flashFrames] frames if
 * [flashes]. [STILL] is drawn in [colour].
 */
@Composable
private fun Stays(
    changed: Boolean,
    dips: Boolean = false,
    goneFrames: Int = 0,
    flashes: Boolean = false,
    flashColour: Color = Color.Red,
    flashFrames: Int = 4,
    dimTo: Float = 1f,
    dimFrames: Int = 0,
    colour: Color = Color.Black,
) {
    var alpha by remember { mutableFloatStateOf(1f) }
    var flash by remember { mutableStateOf(false) }
    LaunchedEffect(changed) {
        if (!changed) return@LaunchedEffect
        if (dips) {
            Animatable(1f).animateTo(
                1f,
                keyframes {
                    durationMillis = 200
                    0f at 100
                },
            ) {
                alpha = value
            }
        }
        repeat(goneFrames) {
            alpha = 0f
            withFrameNanos {}
        }
        if (goneFrames > 0) alpha = 1f
        repeat(dimFrames) {
            alpha = dimTo
            withFrameNanos {}
        }
        if (dimFrames > 0) alpha = 1f
        if (flashes) {
            flash = true
            repeat(flashFrames) { withFrameNanos {} }
            flash = false
        }
    }
    Column {
        Text(if (changed) MOVER else NEIGHBOUR)
        Box(Modifier.width(300.dp).background(if (flash) flashColour else Color.White)) {
            Text(STILL, Modifier.alpha(alpha), color = colour)
        }
    }
}

/**
 * A text over a Material button that, pressed, changes the text; with [dips], the button's label
 * dips to nothing and back as it is pressed.
 */
@Composable
private fun PressedButton(dips: Boolean) {
    var pressed by remember { mutableStateOf(false) }
    var alpha by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(pressed) {
        if (!pressed || !dips) return@LaunchedEffect
        Animatable(1f).animateTo(
            1f,
            keyframes {
                durationMillis = 200
                0f at 100
            },
        ) {
            alpha = value
        }
    }
    Column {
        Text(if (pressed) MOVER else NEIGHBOUR)
        Button(onClick = { pressed = true }) { Text(BUTTON, Modifier.alpha(alpha)) }
    }
}

/**
 * A row that becomes chosen with [chosen], its mark fading in, and [NEIGHBOUR] under it, which
 * flashes red for a few frames if [flashesBeside]. [STILL] stays beside them.
 */
@Composable
private fun Chosen(chosen: Boolean, flashesBeside: Boolean) {
    val mark by animateFloatAsState(if (chosen) 1f else 0f, tween(200))
    var flash by remember { mutableStateOf(false) }
    LaunchedEffect(chosen) {
        if (!chosen || !flashesBeside) return@LaunchedEffect
        flash = true
        repeat(4) { withFrameNanos {} }
        flash = false
    }
    Column {
        Row(Modifier.semantics { selected = chosen }) {
            Box(Modifier.size(24.dp).alpha(mark).background(Color.Black))
            Text(NEIGHBOUR)
        }
        Box(Modifier.background(if (flash) Color.Red else Color.White)) { Text(STILL) }
    }
}

/**
 * A group's item ([GroupItem]) holding [STILL], alone in its group and, when [changed], first, so
 * that its bottom corners go from large to small at the default spatial spring; with [dips], the
 * text dips to nothing and comes back meanwhile.
 */
@Composable
private fun Corners(changed: Boolean, dips: Boolean) {
    var alpha by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(changed) {
        if (!changed || !dips) return@LaunchedEffect
        Animatable(1f).animateTo(
            1f,
            keyframes {
                durationMillis = 200
                0f at 100
            },
        ) {
            alpha = value
        }
    }
    Box(Modifier.fillMaxSize().background(Color.White).padding(top = 16.dp)) {
        GroupItem(if (changed) GroupPlace.First else GroupPlace.Alone) {
            Text(STILL, Modifier.padding(24.dp).alpha(alpha))
        }
    }
}

/**
 * A page whose height goes from 200 dp to 60 dp at Material's spatial spring when [shrunk], cutting
 * [STILL], which stays 40 dp down it.
 */
@Composable
private fun Cut(shrunk: Boolean) {
    val height by animateDpAsState(if (shrunk) 60.dp else 200.dp, Motion.spatial())
    Box(Modifier.fillMaxSize().background(Color.White)) {
        Box(Modifier.testTag(PAGES).fillMaxWidth().height(height).clipToBounds()) {
            Text(STILL, Modifier.offset(y = 40.dp), fontSize = 24.sp)
        }
    }
}

/**
 * [SHORTER], replaced in its place by [LONGER] when [changed], fading through with its room's size
 * following, in a column as wide as what it holds, or of the page's width with [fixedWidth].
 */
@Composable
private fun Replaced(changed: Boolean, fixedWidth: Boolean) {
    Column(Modifier.background(Color.White)) {
        Text(STILL)
        FadeThroughContent(
            changed,
            if (fixedWidth) Modifier.fillMaxWidth() else Modifier,
            resize = true,
        ) {
            Text(if (it) LONGER else SHORTER, fontSize = 24.sp)
        }
    }
}

/**
 * [text] drawn at 88% for 6 frames from the fourth after [changed] turns true, while what the
 * change starts moves: no pixel of it more than 31 of 255 off, within [KEPT_TOLERANCE]. At 12 sp,
 * so that bands of [EDGE_DP] along its top and its bottom meet across it.
 */
@Composable
private fun DipsALittle(changed: Boolean, text: String, modifier: Modifier = Modifier) {
    var alpha by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(changed) {
        if (!changed) return@LaunchedEffect
        repeat(3) { withFrameNanos {} }
        alpha = 0.88f
        repeat(6) { withFrameNanos {} }
        alpha = 1f
    }
    Text(text, modifier.alpha(alpha), fontSize = 12.sp)
}

/**
 * [NARROW], [at] from the window's left edge and 100 dp down, dipping a little ([DipsALittle]) as a
 * text at the window's far corner changes with [changed].
 */
@Composable
private fun DipsBesideTheWindowsEdge(changed: Boolean, at: Dp) {
    Box(Modifier.fillMaxSize().background(Color.White)) {
        DipsALittle(changed, NARROW, Modifier.offset(x = at, y = 100.dp))
        Text(if (changed) MOVER else NEIGHBOUR, Modifier.align(Alignment.BottomEnd))
    }
}

/**
 * [STILL], dipping a little ([DipsALittle]) below a text that changes with [changed], in a column
 * 200 dp wide, 40 dp from the window's left edge and 100 dp down, with a test tag if [tagged].
 */
@Composable
private fun DipsInAColumn(changed: Boolean, tagged: Boolean) {
    Box(Modifier.fillMaxSize().background(Color.White)) {
        Column(
            Modifier.offset(40.dp, 100.dp)
                .width(200.dp)
                .then(if (tagged) Modifier.testTag(COLUMN) else Modifier),
        ) {
            Text(if (changed) "On" else "Off")
            DipsALittle(changed, STILL)
        }
    }
}

/**
 * [STILL], dipping a little ([DipsALittle]) when [changed] turns true, 40 dp from the window's left
 * edge and 100 dp down: below a text that changes and above a bar 4 dp high that comes, or, with
 * [barMoves], below such a bar that moves 20 dp to the right and above a text that changes.
 */
@Composable
private fun DipsBetween(changed: Boolean, barMoves: Boolean) {
    Box(Modifier.fillMaxSize().background(Color.White)) {
        Column(Modifier.offset(40.dp, 100.dp)) {
            if (barMoves) {
                val x by animateDpAsState(if (changed) 20.dp else 0.dp, tween(200))
                Box(
                    Modifier.offset(x = x)
                        .testTag(MOVER)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color.Black),
                )
            } else {
                Text(if (changed) "On" else "Off")
            }
            DipsALittle(changed, STILL)
            if (barMoves) {
                Text(if (changed) "On" else "Off")
            } else if (changed) {
                Box(Modifier.testTag(BAR).fillMaxWidth().height(4.dp).background(Color.Black))
            }
        }
    }
}

/**
 * [SHORTER], 400 px wide, replaced in place by [LONGER] when [changed], in a room that cuts it
 * [cutPixels] narrower until 4 frames after the change, then holds it whole.
 */
@Composable
private fun CutWhileReplaced(changed: Boolean, cutPixels: Int) {
    var whole by remember { mutableStateOf(false) }
    LaunchedEffect(changed) {
        if (!changed) return@LaunchedEffect
        repeat(4) { withFrameNanos {} }
        whole = true
    }
    val room = with(LocalDensity.current) { (if (whole) 400 else 400 - cutPixels).toDp() }
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.width(room).clipToBounds()) {
            Text(
                if (changed) LONGER else SHORTER,
                Modifier.wrapContentWidth(Alignment.Start, unbounded = true).width(200.dp),
            )
        }
    }
}

/** A text that comes with [changed], its node there at once, fading in over [millis]. */
@Composable
private fun FadesIn(changed: Boolean, millis: Int) {
    val alpha by animateFloatAsState(if (changed) 1f else 0f, tween(millis), label = "fade")
    Column {
        Text(STILL)
        if (changed) Text(MOVER, Modifier.alpha(alpha))
    }
}

private const val STILL = "Still"
private const val NEIGHBOUR = "Neighbour"
private const val ARRIVING = "Arriving"
private const val PASSING = "Passing"
private const val MOVER = "mover"
private const val PAGES = "pages"
private const val FIRST = "first"
private const val SECOND = "second"
private const val PANE = "pane"
private const val SHEET = "sheet"
private const val CARD = "Card"
private const val BUTTON = "Press"
private const val LONGER = "A longer line of text"

/** A text narrower than EDGE_DP. */
private const val NARROW = "Il"
private const val COLUMN = "column"
private const val BAR = "bar"

/**
 * The frames a loop started by the change's recomposition, on the first frame, waits for before its
 * move is composed on the fourth.
 */
private const val FRAMES_BEFORE_THE_FOURTH = 1
private const val SHORTER = "Short"
