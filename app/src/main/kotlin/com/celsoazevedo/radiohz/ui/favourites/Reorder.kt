package com.celsoazevedo.radiohz.ui.favourites

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.RingShape
import com.celsoazevedo.radiohz.ui.theme.focusFromKeyboard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A drag in reorder mode, over the page's lazy grid (the list is a grid of one or two columns). The
 * page keeps its own copy of the favourites as shown; while an item is dragged, [onDrag] moves it
 * in that copy each time it passes over another, through `moveTo(place)`, and the page saves the
 * move once, when it is dropped. Only the items on screen are measured or looked at, so the cost
 * does not grow with the number of favourites. When the item is held past the top or bottom of the
 * grid, the grid scrolls, by at most [maxScrollStep] pixels a frame.
 */
@Stable
internal class Reordering(
    private val grid: LazyGridState,
    private val scope: CoroutineScope,
    private val maxScrollStep: Float,
) {
    /** The key of the item being dragged, or null. */
    var dragged: Any? by mutableStateOf(null)
        private set

    /** Where the dragged item was when the drag started, in the grid's item coordinates. */
    private var start = Offset.Zero

    /** How far the pointer has moved since then. */
    private var drag by mutableStateOf(Offset.Zero)

    /** The layout in which the last move was made: the next waits for the grid to lay it out. */
    private var movedIn: LazyGridLayoutInfo? = null

    private var scrolling: Job? = null

    /** The key of the item last dropped while it settles into its place, or null. */
    private var settling: Any? by mutableStateOf(null)

    /** How far from its place the item [settling] is drawn, on its way there. */
    private val settle = Animatable(Offset.Zero, Offset.VectorConverter)

    private var settlingJob: Job? = null

    /** Whether the item with [key] is dragged, or settling into its place after its drop. */
    fun isLifted(key: Any): Boolean = key == dragged || key == settling

    /** Starts dragging the item with [key]; false if it is not on screen or another is dragged. */
    fun onDragStart(key: Any): Boolean {
        if (dragged != null) return false
        val item = itemOf(key) ?: return false
        // Picked up again on its way to its place: from where it is drawn.
        val drawn = offsetOf(key)
        if (key == settling) {
            settlingJob?.cancel()
            settling = null
        }
        dragged = key
        start = item.offset.toOffset() + drawn
        drag = Offset.Zero
        return true
    }

    /**
     * Moves the dragged item, [key], by [delta], and in the page's copy to the place it is over.
     */
    fun onDrag(key: Any, delta: Offset, moveTo: (Int) -> Unit) {
        if (dragged != key) return
        drag += delta
        moveUnderPointer(moveTo)
        if (scrolling?.isActive != true && scrollStep() != 0f) {
            scrolling = scope.launch {
                while (true) {
                    val step = scrollStep()
                    if (step == 0f || grid.scrollBy(step) == 0f) break
                    moveUnderPointer(moveTo)
                    withFrameNanos {}
                }
            }
        }
    }

    /**
     * Ends the drag of [key], leaving it where it was last moved, into which it settles steadily
     * from where the pointer left it; false if it was not dragged.
     */
    fun onDragEnd(key: Any): Boolean {
        if (dragged != key) return false
        scrolling?.cancel()
        scrolling = null
        val left = offsetOf(key)
        dragged = null
        movedIn = null
        settlingJob?.cancel()
        settling = key
        // Started at once, so that it is drawn where the pointer left it from the next frame.
        settlingJob =
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    settle.snapTo(left)
                    settle.animateTo(Offset.Zero, Motion.spatial())
                } finally {
                    if (settling == key) settling = null
                }
            }
        return true
    }

    /**
     * How far from its place the item with [key] is drawn: the dragged item stays under the pointer
     * while the grid lays it out in each place it passes, and the item dropped is on its way to its
     * place. Read it while drawing, so that a drag redraws without recomposing.
     */
    fun offsetOf(key: Any): Offset {
        if (key == settling) return settle.value
        if (key != dragged) return Offset.Zero
        val item = itemOf(key) ?: return Offset.Zero
        return start + drag - item.offset.toOffset()
    }

    private fun itemOf(key: Any): LazyGridItemInfo? =
        grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

    private fun moveUnderPointer(moveTo: (Int) -> Unit) {
        val key = dragged ?: return
        val layout = grid.layoutInfo
        if (layout === movedIn) return
        val item = itemOf(key) ?: return
        val centre = start + drag + item.size.center.toOffset()
        val target =
            layout.visibleItemsInfo.firstOrNull { it.key != key && it.contains(centre) } ?: return
        // A lazy grid keeps its first visible item in place when its items change. When that item
        // is one of the two that swap places, the grid would scroll after it; keep it still.
        val first = grid.firstVisibleItemIndex
        if (item.index == first || target.index == first) {
            grid.requestScrollToItem(first, grid.firstVisibleItemScrollOffset)
        }
        movedIn = layout
        moveTo(target.index)
    }

    /** How far to scroll this frame: towards the dragged item, while it is held past an edge. */
    private fun scrollStep(): Float {
        val item = dragged?.let(::itemOf) ?: return 0f
        val layout = grid.layoutInfo
        val top = start.y + drag.y
        val bottom = top + item.size.height
        val step =
            when {
                top < layout.viewportStartOffset -> top - layout.viewportStartOffset
                bottom > layout.viewportEndOffset -> bottom - layout.viewportEndOffset
                else -> 0f
            }
        return step.coerceIn(-maxScrollStep, maxScrollStep)
    }

    private fun LazyGridItemInfo.contains(point: Offset): Boolean =
        point.x >= offset.x &&
            point.x < offset.x + size.width &&
            point.y >= offset.y &&
            point.y < offset.y + size.height
}

/** A [Reordering] over [grid], kept while the page is shown. */
@Composable
internal fun rememberReordering(grid: LazyGridState): Reordering {
    val scope = rememberCoroutineScope()
    val maxStep = with(LocalDensity.current) { MAX_SCROLL_STEP.toPx() }
    return remember(grid, scope, maxStep) { Reordering(grid, scope, maxStep) }
}

/** The fastest the grid scrolls while an item is held past its edge, per frame. */
private val MAX_SCROLL_STEP = 20.dp

/**
 * The drag in reorder mode of the item with [key], among [columns], for the whole item, its handle
 * included: it starts as soon as the pointer moves past the touch slop, with no hold, so that a
 * swipe on the item moves it rather than scrolling the grid. [onPickUp] when the drag starts,
 * [moveTo] with the place of each item it passes over, [onDrop] when it ends.
 */
@Composable
internal fun rememberItemDrag(
    key: Any,
    reordering: Reordering,
    columns: Int,
    onPickUp: () -> Unit,
    moveTo: (Int) -> Unit,
    onDrop: () -> Unit,
): Modifier {
    val currentMove by rememberUpdatedState(moveTo)
    val currentPickUp by rememberUpdatedState(onPickUp)
    val currentDrop by rememberUpdatedState(onDrop)
    return remember(key, reordering, columns) {
        val drop = { if (reordering.onDragEnd(key)) currentDrop() }
        Modifier.pointerInput(key, columns) {
            detectDragGestures(
                onDragStart = { if (reordering.onDragStart(key)) currentPickUp() },
                onDragEnd = drop,
                onDragCancel = drop,
            ) { change, amount ->
                change.consume()
                // A list of one column moves its rows up and down only.
                val delta = if (columns == 1) Offset(0f, amount.y) else amount
                // Reads the latest move each time, also while the grid scrolls on its own.
                reordering.onDrag(key, delta) { currentMove(it) }
            }
        }
    }
}

/**
 * The drag handle of the item with [key] in reorder mode, which shows that the item can be dragged.
 * It has no drag of its own: drawn over the item, inside the box that holds the item's drag
 * ([rememberItemDrag]), a press on it reaches that drag, as a press on the rest of the item does.
 * With a keyboard, the arrow keys move the item while the handle has focus: [onStep] gets the
 * change of place, one place for left and right (mirrored right to left), [columns] for up and
 * down. It is hidden from screen readers, which get Move up and Move down as actions on each
 * favourite instead. [onBackground] draws it on a circle of its own, for a tile, where it sits over
 * the logo. [tint], when given, colours it, for a handle on a highlight.
 */
@Composable
internal fun DragHandle(
    key: Any,
    columns: Int,
    onStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onBackground: Boolean = false,
    tint: Color = Color.Unspecified,
) {
    val interactions = remember { MutableInteractionSource() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // The focus ring is along the inside of the handle's own circle, since the logo round that may
    // be of any colour; without one, as large as an icon button's.
    val ringMargin = if (onBackground) 8.dp else 4.dp
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .size(48.dp)
                .testTag(dragHandleTag(key))
                .semantics { hideFromAccessibility() }
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    val step =
                        when (event.key) {
                            Key.DirectionUp -> -columns
                            Key.DirectionDown -> columns
                            Key.DirectionLeft -> if (rtl) 1 else -1
                            Key.DirectionRight -> if (rtl) -1 else 1
                            else -> return@onKeyEvent false
                        }
                    onStep(step)
                    true
                }
                .focusFromKeyboard()
                .focusable(interactionSource = interactions)
                .hoverable(interactions)
                .indication(
                    interactions,
                    ripple(
                        bounded = false,
                        radius = 20.dp,
                        focusRingShape =
                            RingShape(CircleShape, sides = ringMargin, ends = ringMargin),
                    ),
                ),
    ) {
        val background =
            if (onBackground) {
                Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)
            } else {
                Modifier
            }
        Icon(
            painter = painterResource(R.drawable.ic_drag_indicator),
            contentDescription = null,
            tint = tint.takeOrElse { MaterialTheme.colorScheme.onSurfaceVariant },
            modifier = Modifier.then(background).padding(4.dp),
        )
    }
}

/** The test tag of the drag handle of the item with [key]. */
internal fun dragHandleTag(key: Any) = "drag_handle:$key"
