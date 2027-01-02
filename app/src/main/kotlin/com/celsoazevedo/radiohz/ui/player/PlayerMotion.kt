package com.celsoazevedo.radiohz.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.metadata
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.celsoazevedo.radiohz.ui.navigation.LocalPagePlace
import com.celsoazevedo.radiohz.ui.navigation.PagePlace
import com.celsoazevedo.radiohz.ui.theme.Motion
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * How Now playing opens and closes as a page (docs/features/player.md, opening and closing), as a
 * Material bottom sheet does: it rises from the bottom over the page behind, which stays where it
 * is, and sinks again ([Motion.riseOver], [Motion.sinkAway]). A back gesture, and the swipe that
 * [swipeToClose] reports as one, move it down by the same sink in step with their progress. The
 * frame removes it as a step back when a tab is chosen, so that it closes the same way then.
 */
internal val NowPlayingTransitions: Map<String, Any> = metadata {
    put(NavDisplay.TransitionKey) { Motion.riseOver(this) }
    put(NavDisplay.PopTransitionKey) { Motion.sinkAway() }
    put(NavDisplay.PredictivePopTransitionKey) { _ -> Motion.sinkAway() }
}

/**
 * Material's bottom sheet thresholds (BottomSheetDefaults in Material 3): released at least this
 * far down, while still moving down, the player closes.
 */
private val PositionalThreshold = 56.dp

/** Released moving faster than this, the player goes the way it moves, wherever it is. */
private val VelocityThreshold = 125.dp

/**
 * Lets the player be swiped down to close, as a Material bottom sheet: it moves with the finger;
 * released, it closes or returns as the sheet decides ([closes]), with the sheet's motion. Content
 * that scrolls scrolls to its top first, and only then does the player move; an upward swipe moves
 * a player that has moved down back up before the content scrolls, and never above its place.
 *
 * The swipe is a back gesture to the navigation library: its progress, the distance moved over the
 * player's height, moves the player by Now playing's predictive back transition, which shows the
 * page behind; completed, it closes the player, as Back does. Only while the player is the page on
 * top ([LocalPagePlace]): closed already and still sinking, it is not moved, and no step back is
 * taken from the page under it. Without a navigation event dispatcher, as when the player is shown
 * on its own, it does nothing.
 */
@Composable
internal fun Modifier.swipeToClose(): Modifier {
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val place = LocalPagePlace.current
    val swipe =
        remember(density, scope, place) {
            SwipeToClose(
                scope,
                place,
                with(density) { PositionalThreshold.toPx() },
                with(density) { VelocityThreshold.toPx() },
            )
        }
    // A swipe under way ends as the player closes some other way, before the next frame composes:
    // its progress would otherwise show a step back from the page that is then on top.
    LaunchedEffect(swipe) {
        withContext(Dispatchers.Main.immediate) {
            snapshotFlow { place.onTop }.collect { if (!it) swipe.cancel() }
        }
    }
    if (dispatcher != null) {
        DisposableEffect(dispatcher, swipe) {
            dispatcher.addInput(swipe.input)
            onDispose {
                swipe.cancel()
                dispatcher.removeInput(swipe.input)
            }
        }
    }
    val drag = rememberDraggableState { swipe.moveBy(it) }
    return onSizeChanged { swipe.height = it.height.toFloat() }
        .nestedScroll(swipe.connection)
        .draggable(drag, Orientation.Vertical, onDragStopped = { swipe.release(it) })
}

/**
 * Whether a player released [offset] pixels down, of [height], at [velocity] pixels a second (down
 * is positive), closes. As Material's anchored dragging decides between two places: past
 * [velocityThreshold] it goes the way it moves; moving slower, it goes on to the next place once it
 * is [positionalThreshold] from the last; still, to the nearer.
 */
private fun closes(
    offset: Float,
    height: Float,
    velocity: Float,
    positionalThreshold: Float,
    velocityThreshold: Float,
): Boolean =
    when {
        velocity == 0f -> offset > height / 2
        abs(velocity) >= velocityThreshold -> velocity > 0f
        velocity > 0f -> offset >= positionalThreshold
        else -> height - offset < positionalThreshold
    }

/** The state of a swipe to close: see [swipeToClose]. */
private class SwipeToClose(
    private val scope: CoroutineScope,
    private val place: PagePlace,
    private val positionalThreshold: Float,
    private val velocityThreshold: Float,
) {
    /** What reports the swipe to the navigation library as a back gesture. */
    val input = DirectNavigationEventInput()

    /** The player's height in pixels: how far it moves to close. */
    var height = 0f

    /** How far the player has moved down, in pixels. */
    private var offset = 0f

    /** Whether a swipe is in progress, from its first move until it has closed or returned. */
    private var swiping = false

    /** The move to where the player rests once released, while it runs. */
    private var settling: Job? = null

    /** Hands a scroll the player's content does not use to the player, and takes one back first. */
    val connection =
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (available.y < 0f && source == NestedScrollSource.UserInput) {
                    Offset(0f, moveBy(available.y))
                } else {
                    Offset.Zero
                }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset =
                if (source == NestedScrollSource.UserInput) Offset(0f, moveBy(available.y))
                else Offset.Zero

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!swiping) return Velocity.Zero
                release(available.y)
                return available
            }
        }

    /**
     * Moves the player [delta] pixels, down when positive, between its place and its height below
     * it, and returns how far it moved: nowhere once it is not the page on top.
     */
    fun moveBy(delta: Float): Float {
        if (!place.onTop) return 0f
        val moved = (offset + delta).coerceIn(0f, height) - offset
        if (moved == 0f) return 0f
        settling?.cancel()
        settling = null
        if (!swiping) {
            swiping = true
            input.backStarted(NavigationEvent())
        }
        offset += moved
        input.backProgressed(NavigationEvent(progress = offset / height))
        return moved
    }

    /** Ends the swipe, released at [velocity] pixels a second: closes the player or returns it. */
    fun release(velocity: Float) {
        if (!swiping || settling != null) return
        val close = closes(offset, height, velocity, positionalThreshold, velocityThreshold)
        settling = scope.launch {
            // From the finger's speed, as Material's sheet settles.
            animate(offset, if (close) height else 0f, velocity, Motion.spatial()) { value, _ ->
                // Held within its course: the spring may overshoot either end.
                offset = value.coerceIn(0f, height)
                input.backProgressed(NavigationEvent(progress = offset / height))
            }
            settling = null
            swiping = false
            offset = 0f
            if (close && place.onTop) input.backCompleted() else input.backCancelled()
        }
    }

    /** Abandons a swipe in progress, as when the player leaves before it ends. */
    fun cancel() {
        settling?.cancel()
        settling = null
        if (swiping) input.backCancelled()
        swiping = false
        offset = 0f
    }
}

/**
 * Takes the height of what replaces the content, as [key] changes, steadily from the height it had,
 * at the default spatial spring, the content placed in it by [alignment]; any other change of the
 * content's height at once, since what changes then moves by itself.
 */
@Composable
internal fun Modifier.settlesHeight(key: Any, alignment: Alignment): Modifier {
    val height = remember { SettlingHeight(key) }
    val left = remember(key) { Animatable(1f) }
    LaunchedEffect(key) { left.animateTo(0f, Motion.spatial()) }
    return layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val shown = constraints.constrainHeight(height.of(key, placeable.height, left.value))
        layout(placeable.width, shown) {
            val room = IntSize(placeable.width, shown)
            val size = IntSize(placeable.width, placeable.height)
            placeable.place(alignment.align(size, room, layoutDirection))
        }
    }
}

/** The height [settlesHeight] shows. Not state: written as it is laid out, and read there alone. */
private class SettlingHeight(private var key: Any) {
    /** How much taller the last content was than the one that replaced it, as it did. */
    private var difference = 0
    private var shown = 0

    /** The height for [content], with this share [left] of the way from the last still to go. */
    fun of(key: Any, content: Int, left: Float): Int {
        if (key != this.key) {
            this.key = key
            difference = shown - content
        }
        shown = content + (difference * left).roundToInt()
        return shown
    }
}
