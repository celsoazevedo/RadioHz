package com.celsoazevedo.radiohz.ui.theme

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The one home of how anything changes on screen (docs/design-system.md, motion): every animation
 * spec and transition the app uses, built from Material 3's standard motion scheme and its duration
 * and easing tokens. The frame, the shared components and the screens take their motion from here
 * and from nowhere else; `MotionRuleTest` keeps it so.
 *
 * Every spec here is a Compose animation, so Android's Remove animations setting, which Compose
 * reads as a motion duration scale of 0, makes each one instant.
 */
object Motion {
    /**
     * Material's standard motion scheme, which `RadioHzTheme` gives
     * [androidx.compose.material3. MaterialTheme], so that Material's own components move as the
     * app's parts do. The standard scheme, not the expressive one: its springs barely overshoot,
     * which suits a calm app.
     */
    val scheme: MotionScheme = MotionScheme.standard()

    /** Material's default spatial spring: what moves or changes size, as a sheet rising. */
    fun <T> spatial(): FiniteAnimationSpec<T> = scheme.defaultSpatialSpec()

    /** Material's fast spatial spring: what leaves by moving, as a sheet closing. */
    fun <T> fastSpatial(): FiniteAnimationSpec<T> = scheme.fastSpatialSpec()

    /** Material's default effects spring: what fades in or changes colour, without moving. */
    fun <T> effects(): FiniteAnimationSpec<T> = scheme.defaultEffectsSpec()

    /** Material's fast effects spring: what fades out, and an icon cross-fading to another. */
    fun <T> fastEffects(): FiniteAnimationSpec<T> = scheme.fastEffectsSpec()

    /**
     * What comes where others move to make room for it, as a home section's stations: it fades in
     * as the fade-through's content does, but only once they have moved, at the default spatial
     * spring, which takes about the fade-through's whole length (300 ms) at these distances; so
     * what moves never crosses it while it shows. 500 ms in all.
     */
    fun <T> fadeInAfterMove(): FiniteAnimationSpec<T> =
        tween(SHORT_4, delayMillis = MEDIUM_2, easing = EmphasizedDecelerate)

    /**
     * Material's fade-through between pages: what is left fades out quickly, and only then does
     * what replaces it fade in, so the two are never both readable, growing from
     * [FADE_THROUGH_SCALE] of its size to its whole size as it does; 300 ms in all. Between the
     * tabs' pages. Content replaced in its place fades through without the growth
     * ([FadeThroughContent]).
     */
    fun fadeThrough(): ContentTransform =
        ContentTransform(
            fadeIn(fadeInSpec()) + scaleIn(fadeThroughScaleSpec(), FADE_THROUGH_SCALE),
            fadeOut(fadeOutSpec()),
            sizeTransform = null,
        )

    /**
     * Material's shared X axis, for going [forward] into a page opened from another and back: the
     * page left slides [distance] pixels towards the start of the way travelled as it fades out,
     * and the page opened slides in by as much from the other side as it fades in, after it, as in
     * the fade-through. Back is the mirror of forward. Right to left Compose mirrors the slide
     * itself, as it places the pages.
     */
    fun sharedAxisX(forward: Boolean, distance: Int): ContentTransform {
        val sign = if (forward) 1 else -1
        val slide = tween<IntOffset>(MEDIUM_2, easing = Emphasized)
        return ContentTransform(
            slideInHorizontally(slide) { sign * distance } + fadeIn(fadeInSpec()),
            slideOutHorizontally(slide) { -sign * distance } + fadeOut(fadeOutSpec()),
            sizeTransform = null,
        )
    }

    /**
     * Takes [list] back to its top, as a tab tapped while its first page shows does: by the default
     * spatial spring ([scrollToTop]).
     */
    suspend fun scrollToTop(list: LazyListState) {
        val items = list.layoutInfo.visibleItemsInfo
        if (items.isEmpty()) return
        list.scrollToTop(
            first = list.firstVisibleItemIndex,
            offset = list.firstVisibleItemScrollOffset,
            extent =
                items.last().offset + items.last().size - items.first().offset +
                    list.layoutInfo.mainAxisItemSpacing,
            count = items.size,
            jumpTo = { list.scrollToItem(it) },
            fromTop = {
                list.firstVisibleItemScrollOffset.takeIf { list.firstVisibleItemIndex == 0 }
            },
        )
    }

    /** Takes [grid], which scrolls vertically, back to its top, as [scrollToTop] a list. */
    suspend fun scrollToTop(grid: LazyGridState) {
        val items = grid.layoutInfo.visibleItemsInfo
        if (items.isEmpty()) return
        grid.scrollToTop(
            first = grid.firstVisibleItemIndex,
            offset = grid.firstVisibleItemScrollOffset,
            extent =
                items.maxOf { it.offset.y + it.size.height } - items.minOf { it.offset.y } +
                    grid.layoutInfo.mainAxisItemSpacing,
            count = items.size,
            jumpTo = { grid.scrollToItem(it) },
            fromTop = {
                grid.firstVisibleItemScrollOffset.takeIf { grid.firstVisibleItemIndex == 0 }
            },
        )
    }

    /** Takes a page that scrolls as a whole back to its top, as [scrollToTop] a list. */
    suspend fun scrollToTop(page: ScrollState) = page.animateScrollTo(0, spatial())

    /**
     * Scrolls a lazy list or grid whose [first] item shown, [offset] pixels scrolled past, begins
     * the [count] items laid out over [extent] pixels, with the gap after the last, back to its top
     * by the default spatial spring. The items above are not laid out, so their height, with the
     * gap between lines, is taken as the share of those laid out. More than [count] items down, the
     * list first jumps to [count] items from its top, about a screen, so that a long way up is not
     * a blur of rows. Once the first item shows, [fromTop] gives how far it is scrolled past, and
     * the spring is aimed there from where it is, at the speed it has, so that items of other
     * heights above, as a heading, end it neither short nor with a jump. A touch on the list stops
     * it where it is.
     */
    private suspend fun ScrollableState.scrollToTop(
        first: Int,
        offset: Int,
        extent: Int,
        count: Int,
        jumpTo: suspend (Int) -> Unit,
        fromTop: () -> Int?,
    ) {
        val share = extent.toFloat() / count
        val distance =
            if (first > count) {
                jumpTo(count)
                count * share
            } else {
                first * share + offset
            }
        scroll {
            val travel = AnimationState(0f)
            var target = -distance
            var aimed = false
            do {
                var again = false
                var scrolled = travel.value
                travel.animateTo(target, spatial(), sequentialAnimation = true) {
                    val wanted = value - scrolled
                    scrolled += scrollBy(wanted)
                    val exact = if (aimed) null else fromTop()?.let { scrolled - it }
                    when {
                        // At the top already: nothing is left to scroll.
                        abs(scrolled - value) > 0.5f -> cancelAnimation()
                        exact != null -> {
                            aimed = true
                            if (abs(exact - target) > 0.5f) {
                                target = exact
                                again = true
                                cancelAnimation()
                            }
                        }
                    }
                }
            } while (again)
        }
        if (canScrollBackward) jumpTo(0)
    }

    /**
     * Something that opens room for itself in a column, as "Could not update" over a list: the room
     * grows at the default spatial spring as it fades in.
     */
    val expand: EnterTransition = expandVertically(spatial()) + fadeIn(effects())

    /** The reverse of [expand]: it fades out as its room closes, at the fast spatial spring. */
    val collapse: ExitTransition = shrinkVertically(fastSpatial()) + fadeOut(fastEffects())

    /**
     * [expand] for a line under another in a column that may itself move as the line opens, as a
     * row's second line in a row that centres its lines: the line keeps to the top of its room, so
     * that it moves only with what is above it, never against it.
     */
    val expandUnder: EnterTransition =
        expandVertically(spatial(), expandFrom = Alignment.Top) + fadeIn(effects())

    /** The reverse of [expandUnder], at the fast spatial spring. */
    val collapseUnder: ExitTransition =
        shrinkVertically(fastSpatial(), shrinkTowards = Alignment.Top) + fadeOut(fastEffects())

    /**
     * [expand] in a row, as the mini player's recording timer beside its lines: the room grows
     * across, and what it takes the room from narrows with it.
     */
    val expandAcross: EnterTransition = expandHorizontally(spatial()) + fadeIn(effects())

    /** The reverse of [expandAcross]: [collapse] in a row. */
    val collapseAcross: ExitTransition = shrinkHorizontally(fastSpatial()) + fadeOut(fastEffects())

    /**
     * Something that comes in an item of a list whose items move to their places by themselves, as
     * "Could not update" over a home section's stations: it takes its room at once, so that the
     * items below move once, steadily, and it fades in only once they have ([fadeInAfterMove]).
     * Opening its room as [expand] does would send them towards a new place on every frame, and
     * they would follow its edge a step behind, drawn over it. Built when read, since the easing it
     * takes is given below.
     */
    val comeAfterMove: EnterTransition
        get() = fadeIn(fadeInAfterMove())

    /**
     * The reverse of [comeAfterMove]: gone at once with its room, so that what moves into the room
     * crosses nothing.
     */
    val goAtOnce: ExitTransition = ExitTransition.None

    /** A line coming over a list's items: [comeAfterMove] where [itemsMove], [expand] otherwise. */
    fun lineIn(itemsMove: Boolean): EnterTransition = if (itemsMove) comeAfterMove else expand

    /** The reverse of [lineIn]: [goAtOnce] where [itemsMove], [collapse] otherwise. */
    fun lineOut(itemsMove: Boolean): ExitTransition = if (itemsMove) goAtOnce else collapse

    /**
     * [comeAfterMove], or, while [inStep] with another's room closing ([closeInStep]), its room
     * opening on the same default spatial spring, so that the two change together and the sum of
     * their heights stays as it is, a recording's player opened as another closes. Its content
     * keeps to the top of its room and fades in once the room has opened.
     */
    fun openInStep(inStep: Boolean): EnterTransition =
        if (inStep) {
            expandVertically(roomSpring, expandFrom = Alignment.Top) + fadeIn(fadeInAfterMove())
        } else {
            comeAfterMove
        }

    /**
     * The room of what closes as another's opens ([openInStep]), on the same spring; its content
     * keeps to the top and is cut by the room as it closes, so that nothing in it moves.
     */
    val closeInStep: ExitTransition
        get() = shrinkVertically(roomSpring, shrinkTowards = Alignment.Top)

    /**
     * What a line beside those rooms has of its height, from 0 to 1, as it comes or goes with them:
     * changed at once, or, while [inStep], on their spring, as a station under its alarm's time.
     */
    fun lineInStep(inStep: Boolean): FiniteAnimationSpec<Float> = if (inStep) spatial() else snap()

    /**
     * [spatial] for a room, ended once less than a pixel of it is left: by itself the spring goes
     * on to a hundredth of one, and a tall room would be there for frames after it looks closed.
     */
    private val roomSpring =
        spring(dampingRatio = 0.9f, stiffness = 700f, IntSize.VisibilityThreshold)

    /**
     * A page that rises over the one shown, which stays where it is, as Now playing opening from
     * the mini player: it comes up its whole height at the default spatial spring, as Material's
     * bottom sheet is shown. The page beneath is kept, unmoved, until the move has ended, which
     * only the [scope] of the transition can say.
     */
    fun riseOver(scope: AnimatedContentTransitionScope<*>): ContentTransform =
        with(scope) {
            ContentTransform(
                slideInVertically(spatial()) { height -> height },
                ExitTransition.KeepUntilTransitionsFinished,
                sizeTransform = null,
            )
        }

    /**
     * The reverse of [riseOver]: the page goes down its whole height evenly over DurationMedium2,
     * and the page beneath is there at once; the same move however it closes. A back gesture moves
     * it in step with its progress: the navigation library seeks the transition to the gesture's
     * progress, so it is linear, and plays the rest of it, when the gesture completes, in the share
     * of its duration that is left. Close, Back and a tab chosen play it whole, so that the page
     * goes as it does when a gesture lets it go. (A spring goes most of its way in its first
     * frames, and the first, as the page beneath is composed again, can take two frames' time: at
     * the fast spatial spring the page is over half its way down on the first frame drawn, and
     * looks to go at once.)
     */
    fun sinkAway(): ContentTransform =
        ContentTransform(
            EnterTransition.None,
            slideOutVertically(tween(MEDIUM_2, easing = LinearEasing)) { height -> height },
            sizeTransform = null,
        )

    /**
     * Android's back gesture's preview of the page it returns to, as Android previews the activity
     * a back gesture returns to (docs/design-system.md, motion): the page being left shrinks to
     * [BACK_PREVIEW_SCALE] of its size and moves [shiftTowards] the side away from the edge the
     * gesture began at (1 to the right, -1 to the left, 0 for neither), up to 5% of its width less
     * [margin] pixels, so that it keeps [margin] from the window's edge. The page beneath stays in
     * place, as it is. The frame draws the rest, by [backPreviewProgress] and [backPreviewPlayed]:
     * the page being left with rounded corners ([backPreviewCorner]), the page beneath under a
     * scrim ([backPreviewScrim]) that lightens as the gesture goes on and has gone when the move
     * ends, and, once the gesture is completed, the page being left fading out over the rest of the
     * move. Until then it covers the page beneath whole, however far the gesture goes.
     *
     * The navigation library seeks the move to the gesture's progress, and when the gesture ends
     * plays the rest of it, or back to its start, in the share of its duration that is left. So the
     * size and place take Material's easing for a back preview over the gesture's progress.
     */
    fun backPreview(shiftTowards: Int, margin: Int): ContentTransform =
        ContentTransform(
            EnterTransition.None,
            scaleOut(backPreviewSpec(), BACK_PREVIEW_SCALE) +
                slideOutHorizontally(backPreviewSpec()) { width ->
                    shiftTowards * maxOf(0, (width * BACK_PREVIEW_SHIFT).roundToInt() - margin)
                },
            sizeTransform = null,
        )

    /**
     * How far the page being left has gone into [backPreview], from 0 to 1, as an animation of its
     * move: in step with its size and place while [previewing], and at once otherwise, so that it
     * never lengthens another move.
     */
    fun backPreviewProgress(previewing: Boolean): FiniteAnimationSpec<Float> =
        if (previewing) backPreviewSpec() else snap()

    /**
     * How much of [backPreview]'s move has played, from 0 to 1, as an animation of a page's move:
     * in step with the gesture's progress while [previewing], and at once otherwise. The scrim over
     * the page beneath lightens by it, and the page being left fades out by it once the gesture is
     * completed ([backPreviewOpacity]).
     */
    fun backPreviewPlayed(previewing: Boolean): FiniteAnimationSpec<Float> =
        if (previewing) tween(MEDIUM_2, easing = LinearEasing) else snap()

    /**
     * The opacity of the page being left at [played] of [backPreview]'s move, the gesture having
     * been completed at [completedAt]: it fades out evenly over the rest of the move, which the
     * navigation library plays at an even pace, and has gone as the move ends.
     */
    fun backPreviewOpacity(played: Float, completedAt: Float): Float =
        if (completedAt >= 1f) 0f else ((1f - played) / (1f - completedAt)).coerceIn(0f, 1f)

    /**
     * The radius of the corners of the page being left at [progress] of [backPreview], in its own
     * pixels, before it is scaled: drawn at the preview's scale, it is [corner] pixels at the whole
     * preview, and in proportion to [progress] before, so that the corners come and go with no
     * step.
     */
    fun backPreviewCorner(progress: Float, corner: Float): Float =
        corner * progress / (1f - (1f - BACK_PREVIEW_SCALE) * progress)

    /**
     * The scrim over the page beneath at the start of [backPreview]: the scheme's [scrim] colour,
     * as opaque as Android makes its own over the activity a back gesture returns to, more in a
     * [dark] scheme, where less would not set the page being left apart from the page beneath.
     */
    fun backPreviewScrim(scrim: Color, dark: Boolean): Color =
        scrim.copy(alpha = if (dark) BACK_PREVIEW_SCRIM_DARK else BACK_PREVIEW_SCRIM_LIGHT)

    /**
     * Something at the bottom of a column that takes its room from what is above it, as the mini
     * player: its room grows at the default spatial spring, and it rises with the room's upper
     * edge, from behind what is below it, so that the edge of the page above and its own top move
     * together.
     */
    val riseWithRoom: EnterTransition =
        expandVertically(spatial(), expandFrom = Alignment.Top, clip = false)

    /** The reverse of [riseWithRoom], at the fast spatial spring. */
    val sinkWithRoom: ExitTransition =
        shrinkVertically(fastSpatial(), shrinkTowards = Alignment.Top, clip = false)

    /**
     * The playing icon's bars rising and falling while the player has sound: a turn from 0 to 1,
     * evenly over [EQUALISER_MILLIS], again and again, each bar rising and falling a whole number
     * of times in a turn, so that each turn ends where the next begins. Not a Material token:
     * Material has no motion for an icon that moves by itself. At a duration scale of 0 Compose
     * ends it on its first frame, at the end of a turn, where the icon is at rest, and asks for no
     * more frames.
     */
    fun equaliser(): InfiniteRepeatableSpec<Float> =
        infiniteRepeatable(tween(EQUALISER_MILLIS, easing = LinearEasing))

    /**
     * The sun over the page of a ringing alarm, coming up evenly in the [millis] that are left
     * until the alarm's volume has risen. Not a Material token: its length is the alarm's own.
     */
    fun withTheVolume(millis: Int): FiniteAnimationSpec<Float> =
        tween(millis, easing = LinearEasing)

    /**
     * The arrows beside a ringing alarm's Stop, gliding the way it slides: a turn from 0 to 1,
     * evenly over [ARROWS_MILLIS], again and again, each arrow moving on to the next one's place in
     * a turn, so that each turn ends where the next begins. Not a Material token, as [equaliser].
     */
    fun arrows(): InfiniteRepeatableSpec<Float> =
        infiniteRepeatable(tween(ARROWS_MILLIS, easing = LinearEasing))

    /** The length of one turn of [arrows]: seen at once, and calm. */
    private const val ARROWS_MILLIS = 800

    /** The length of one turn of [equaliser]: slow enough to be calm, quick enough to read. */
    private const val EQUALISER_MILLIS = 2_400

    // Material 3's motion tokens (androidx.compose.material3.tokens.MotionTokens, Material3 1.5.0),
    // which are internal there.
    /** DurationShort2. */
    private const val SHORT_2 = 100

    /** DurationShort4. */
    private const val SHORT_4 = 200

    /**
     * How long a page opened stays unseen, while the page left fades out ([sharedAxisX],
     * [fadeThrough]): what the page opened can read before it shows, unseen, rather than show
     * without it and change as it comes.
     */
    const val PAGE_UNSEEN_MILLIS: Long = SHORT_2.toLong()

    /** DurationMedium2: the fade-through's whole length, and the shared axis' slide. */
    private const val MEDIUM_2 = 300

    /** EasingEmphasizedCubicBezier, for what moves the whole way on screen. */
    private val Emphasized = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

    /** EasingEmphasizedAccelerateCubicBezier, for what leaves. */
    private val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

    /** EasingEmphasizedDecelerateCubicBezier, for what arrives. */
    private val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)

    /**
     * The back preview's size and place over the gesture's progress: Material's easing for a back
     * preview of a whole screen (0.1, 0.1, 0, 1, as Android's own back animations), over the time
     * of the shared axis, which the page moves within once the gesture ends.
     */
    private fun <T> backPreviewSpec(): FiniteAnimationSpec<T> =
        tween(MEDIUM_2, easing = PredictiveBack)

    /**
     * The margin the page being left keeps from the window's edge in the back preview: Material's
     * (8 dp).
     */
    val BackPreviewMargin: Dp = 8.dp

    /**
     * The corners of the page being left at the whole back preview: Material's extra large shape
     * (28 dp), the Now playing pane's, as Android rounds an activity's window in its own preview by
     * the screen's corners.
     */
    val backPreviewShape: CornerBasedShape
        @Composable @ReadOnlyComposable get() = MaterialTheme.shapes.extraLarge

    /** Material's easing for a back gesture's preview of a whole screen, and Android's. */
    private val PredictiveBack = CubicBezierEasing(0.1f, 0.1f, 0.0f, 1.0f)

    /**
     * The size of the page being left at the whole back preview: Material's (90%) and Android's
     * (its cross-activity back animation's MAX_SCALE).
     */
    const val BACK_PREVIEW_SCALE = 0.9f

    /**
     * How far the page being left moves in the back preview, as a share of its width, less its
     * margin: Material's (width / 20 - 8 dp), leaving the margin it gives ([BackPreviewMargin]).
     */
    private const val BACK_PREVIEW_SHIFT = 1f / 20f

    /**
     * The opacity of the scrim over the page beneath at the start of the back preview, light and
     * dark: Android's for its cross-activity back animation (MAX_SCRIM_ALPHA_LIGHT and _DARK).
     */
    private const val BACK_PREVIEW_SCRIM_LIGHT = 0.2f
    private const val BACK_PREVIEW_SCRIM_DARK = 0.8f

    internal fun <T> fadeOutSpec(): FiniteAnimationSpec<T> =
        tween(SHORT_2, easing = EmphasizedAccelerate)

    internal fun <T> fadeInSpec(): FiniteAnimationSpec<T> =
        tween(SHORT_4, delayMillis = SHORT_2, easing = EmphasizedDecelerate)

    /**
     * The size a page opened by [fadeThrough] grows from: Material's (Material Components'
     * MaterialFadeThrough, whose incoming start scale is 0.92).
     */
    private const val FADE_THROUGH_SCALE = 0.92f

    /**
     * The growth of a page opened by [fadeThrough], over the time of its fade in, once the page
     * left has gone: emphasized, Material's easing for the fade-through (MaterialFadeThrough's
     * motionEasingEmphasizedInterpolator), which moves no more than a third of the way in a frame.
     * (Emphasized decelerate would take over half of it in the first frame.)
     */
    private fun <T> fadeThroughScaleSpec(): FiniteAnimationSpec<T> =
        tween(SHORT_4, delayMillis = SHORT_2, easing = Emphasized)
}

/**
 * How an item of a list whose items move by themselves comes, goes and moves, in that order, so
 * that no text is drawn over another (docs/design-system.md, the changes): what goes is gone at
 * once, the items it displaces move steadily to their places at the default spatial spring, and
 * only then does what comes fade in where it is ([Motion.fadeInAfterMove]). Unless it [moves], the
 * list does not move the item by itself.
 */
fun LazyItemScope.movesInTheList(moves: Boolean = true): Modifier =
    Modifier.animateItem(
        fadeInSpec = Motion.fadeInAfterMove(),
        placementSpec = if (moves) Motion.spatial() else null,
        fadeOutSpec = null,
    )

/** [movesInTheList] for an item of a lazy grid. */
fun LazyGridItemScope.movesInTheList(moves: Boolean = true): Modifier =
    Modifier.animateItem(
        fadeInSpec = Motion.fadeInAfterMove(),
        placementSpec = if (moves) Motion.spatial() else null,
        fadeOutSpec = null,
    )

/**
 * [content] for [target], replaced in its place when [contentKey] of [target] changes, by
 * Material's fade-through: what is shown fades out quickly, and only then does what replaces it
 * fade in, so the two are never both readable. It does not grow as a page opened by
 * [Motion.fadeThrough] does: Material's own components, replacing their parts in place, only fade
 * them (Material3 1.5.0: the date range picker's modes, the time picker's dial). With [resize], a
 * change of size follows at the default spatial spring. For text, such as a status line or a list's
 * state. With [hideLeaving], what leaves is hidden from screen readers at once, so that only what
 * replaces it is read, and a live region around both announces only that; without it, what leaves
 * stays readable while it fades, which suits content whose own live region, if any, comes with it.
 * The content takes the room given to the whole, placed by [alignment]. Content that [goesAtOnce]
 * is gone as soon as it is replaced, as a loading indicator, which would otherwise show a moment
 * longer than the read. With [room], the whole keeps that room, as [KeptRoom] does.
 */
@Composable
fun <T> FadeThroughContent(
    target: T,
    modifier: Modifier = Modifier,
    contentKey: (T) -> Any? = { it },
    hideLeaving: Boolean = true,
    goesAtOnce: (T) -> Boolean = { false },
    resize: Boolean = false,
    alignment: Alignment = Alignment.TopStart,
    room: (@Composable () -> Unit)? = null,
    content: @Composable (T) -> Unit,
) {
    ReplaceInPlace(
        target = target,
        modifier = modifier,
        contentKey = contentKey,
        hideLeaving = hideLeaving,
        goesAtOnce = goesAtOnce,
        alignment = alignment,
        propagateMinConstraints = true,
        resize = resize,
        fadeIn = Motion.fadeInSpec(),
        fadeOut = Motion.fadeOutSpec(),
        room = room,
        content = content,
    )
}

/**
 * [content] for [target], replaced in its place when [contentKey] of [target] changes, by a
 * cross-fade at the fast effects spring, both at once, so that a control answers its tap without
 * waiting; with [resize], a change of size follows at the default spatial spring. For a control's
 * icon or shape, centred, or placed by [alignment]: a control that changes size keeps the edge its
 * parent holds it by, and what leaves keeps its place against that edge. What leaves is hidden from
 * screen readers at once. With [room], the whole is at least as large as that room, laid out as
 * [KeptRoom] lays it out, though unlike there its content keeps its own size within it.
 */
@Composable
fun <T> CrossfadeContent(
    target: T,
    modifier: Modifier = Modifier,
    contentKey: (T) -> Any? = { it },
    resize: Boolean = false,
    alignment: Alignment = Alignment.Center,
    room: (@Composable () -> Unit)? = null,
    content: @Composable (T) -> Unit,
) {
    ReplaceInPlace(
        target = target,
        modifier = modifier,
        contentKey = contentKey,
        hideLeaving = true,
        goesAtOnce = { false },
        alignment = alignment,
        propagateMinConstraints = false,
        resize = resize,
        fadeIn = Motion.fastEffects(),
        fadeOut = Motion.fastEffects(),
        room = room,
        content = content,
    )
}

/**
 * Shows [content] for [target], and, while it replaces another by [contentKey], that other too,
 * each faded with [fadeIn] or [fadeOut], in one box aligned by [alignment], at least as large as
 * [room], as [KeptRoom] keeps it.
 *
 * A target that comes back before anything that replaced it has begun to show, as a state that
 * lasts less than the fade-out, is shown again at once, at full opacity: nothing it was replaced by
 * was seen, so nothing changed. Otherwise a fade turned back would dip further and return slowly.
 *
 * Each content shown fades by a transition of its own, which a change of another content does not
 * restart: a fade-out once begun keeps its spec, so that what leaves is gone in its time even when
 * what replaces it changes again meanwhile, as a list's Retry goes from the error to loading for a
 * frame and then to the rows. (One transition for all would restart every fade on each change, and
 * Compose gives a fade restarted midway its default spring, which is slower.)
 */
@Composable
private fun <T> ReplaceInPlace(
    target: T,
    modifier: Modifier,
    contentKey: (T) -> Any?,
    hideLeaving: Boolean,
    goesAtOnce: (T) -> Boolean,
    alignment: Alignment,
    propagateMinConstraints: Boolean,
    resize: Boolean,
    fadeIn: FiniteAnimationSpec<Float>,
    fadeOut: FiniteAnimationSpec<Float>,
    room: (@Composable () -> Unit)?,
    content: @Composable (T) -> Unit,
) {
    val key = contentKey(target)
    // Each content drawn, in the order they came: the one for [key], and those still fading out.
    // Not state: written while composing, it changes only with [target] and with the fades, each
    // of which composes this again. The first content shows at once; each later one fades in from
    // hidden.
    val drawn = remember { ArrayList<Drawn<T>>() }
    val again = drawn.find { it.key == key }
    when {
        again == null -> drawn += Drawn(key, target, MutableTransitionState(drawn.isEmpty()))
        // Back before anything that replaced it has begun to show: not the one last shown for,
        // which alone has its fade aimed at showing, and every other at no opacity. Read without
        // observing the opacities, since only a change of [target] asks this.
        !again.fade.targetState &&
            Snapshot.withoutReadObservation {
                drawn.all { it === again || (it.opacity?.value ?: 0f) == 0f }
            } -> {
            drawn.clear()
            drawn += Drawn(key, target, MutableTransitionState(true))
        }
        else -> again.value = target
    }
    drawn.forEach { it.fade.targetState = it.key == key }
    // What has left is taken away once its fade has ended, which composes this again.
    drawn.retainAll { it.key == key || !it.fade.isIdle || it.fade.currentState }
    // A copy, so that the content is composed again with each change of what is drawn.
    val shown = drawn.toList()
    // Aligned as the content is, so that what leaves stays where it was drawn while the size
    // follows: aligned otherwise, it would be drawn where it settles in the new size at once.
    val size = if (resize) Modifier.animateContentSize(Motion.spatial(), alignment) else Modifier
    RoomLayout(room, modifier.then(size), alignment, propagateMinConstraints) {
        shown.forEach { each ->
            key(each.key) {
                val opacity =
                    rememberTransition(each.fade).animateFloat(
                        transitionSpec = { if (targetState) fadeIn else fadeOut },
                    ) {
                        if (it) 1f else 0f
                    }
                each.opacity = opacity
                val leaving = each.key != key
                if (!leaving || !goesAtOnce(each.value)) {
                    val marked = if (leaving) Modifier.layoutId(Leaving) else Modifier
                    val hidden =
                        if (leaving && hideLeaving) Modifier.clearAndSetSemantics {} else Modifier
                    Box(
                        marked.fadedTo { opacity.value }.then(hidden),
                        alignment,
                        propagateMinConstraints,
                    ) {
                        content(each.value)
                    }
                }
            }
        }
    }
}

/**
 * A content [ReplaceInPlace] draws: its [key], the last [value] it was shown for, whether it is
 * shown or hidden, as its [fade]'s state, and the [opacity] its fade draws it at, once composed.
 */
private class Drawn<T>(val key: Any?, var value: T, val fade: MutableTransitionState<Boolean>) {
    var opacity: State<Float>? = null
}

/**
 * [content], in a box at least as large as [room] laid out in it, which is never placed, so neither
 * drawn nor read: the room kept for content that comes, goes or changes, as large as that content's
 * own, at every density and text size (docs/design-system.md, motion). The content is placed in it
 * by [alignment]. For a room kept where nothing is replaced, as a station row's lines and a list's
 * loading indicator; [FadeThroughContent] and [CrossfadeContent] keep theirs the same way.
 */
@Composable
fun KeptRoom(
    room: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.TopStart,
    content: @Composable () -> Unit,
) {
    RoomLayout(room, modifier, alignment, propagateMinConstraints = true, content)
}

/**
 * Each child of [content], placed by [alignment] in a box as large as the largest of them and of
 * [room], which is measured and never placed. A child marked [Leaving] does not size the box, so
 * that its size changes once, from what leaves to what replaces it, while what leaves fades over
 * it. With [propagateMinConstraints], each child is held to the box's least size.
 */
@Composable
private fun RoomLayout(
    room: (@Composable () -> Unit)?,
    modifier: Modifier,
    alignment: Alignment,
    propagateMinConstraints: Boolean,
    content: @Composable () -> Unit,
) {
    Layout(
        modifier = modifier,
        content = {
            content()
            if (room != null) {
                Box(
                    Modifier.layoutId(Room).clearAndSetSemantics {},
                    propagateMinConstraints = propagateMinConstraints,
                ) {
                    room()
                }
            }
        },
    ) { measurables, constraints ->
        val inner = if (propagateMinConstraints) constraints else constraints.copyMaxDimensions()
        var width = 0
        var height = 0
        val placeables = ArrayList<Placeable>(measurables.size)
        measurables.forEach {
            val placeable = it.measure(inner)
            if (it.layoutId != Leaving) {
                width = maxOf(width, placeable.width)
                height = maxOf(height, placeable.height)
            }
            if (it.layoutId != Room) placeables += placeable
        }
        width = constraints.constrainWidth(width)
        height = constraints.constrainHeight(height)
        layout(width, height) {
            placeables.forEach {
                it.place(
                    alignment.align(
                        IntSize(it.width, it.height),
                        IntSize(width, height),
                        layoutDirection,
                    ),
                )
            }
        }
    }
}

/** The layout ID of a [RoomLayout]'s room. */
private object Room

/** The layout ID of content a [RoomLayout] holds that leaves. */
private object Leaving

/**
 * [value], or while it is null, the last value it had that was not: what something that leaves
 * shows as it goes, as a line closing its room shows the text it had. Null only until [value] first
 * is not.
 */
@Composable
fun <T : Any> rememberLastNonNull(value: T?): T? {
    // Not state: written while composing, it changes only with [value], which composes this again.
    val last = remember { LastNonNull<T>() }
    if (value != null) last.value = value
    return last.value
}

/** What [rememberLastNonNull] keeps. */
private class LastNonNull<T : Any> {
    var value: T? = null
}

/**
 * Draws the content at the opacity [alpha] gives, read while drawing. Drawn into a layer of the
 * canvas, not a graphics layer: Compose gives accessibility services a node of its own for each
 * graphics layer, which would sit, empty, in a list or between a live region and what it holds.
 */
internal fun Modifier.fadedTo(alpha: () -> Float): Modifier = drawWithContent {
    val opacity = alpha()
    when {
        opacity >= 1f -> drawContent()
        opacity <= 0f -> Unit
        else ->
            drawIntoCanvas { canvas ->
                canvas.saveLayer(Rect(Offset.Zero, size), Paint().apply { this.alpha = opacity })
                drawContent()
                canvas.restore()
            }
    }
}
