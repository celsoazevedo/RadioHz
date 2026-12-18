package com.celsoazevedo.radiohz.ui.navigation

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigationevent.NavigationEventTransitionState.InProgress
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.fadedTo

/** The frame's back gesture's preview ([Motion.backPreview]), as [rememberBackPreview] tells it. */
internal class BackPreview(private val held: State<Boolean>) {
    /** Whether the preview stays on screen once the gesture has ended, while its move ends. */
    var after by mutableStateOf(false)

    /** Whether the gesture was completed, while the move it began ends. */
    var completed by mutableStateOf(false)

    /**
     * The pages of a gesture whose move another change to the back stack cut short, until the move
     * that change began has ended.
     */
    var cut by mutableStateOf<CutPages?>(null)

    /** Whether the preview is on screen. */
    val shown: Boolean
        get() = held.value || after
}

/**
 * The pages of a gesture, by content key, when another change to the back stack cuts its move
 * short: the page it [left], and, if the gesture was taken back, the page [beneath]; null if it was
 * completed, when the page beneath is the page that change leaves.
 */
internal data class CutPages(val left: Any, val beneath: Any?)

/**
 * The frame's back gesture's preview ([Motion.backPreview]): shown from the start of a back gesture
 * that leaves a page other than Now playing ([leavingPlayer]) until the page it left, or the page
 * it showed beneath if it was taken back, has gone from [onScreen], so also after the gesture ends,
 * while the navigation library finishes the move or takes it back; and completed once the gesture
 * has taken its page off the [backStack]. Any other change to the back stack after the gesture,
 * such as a page opened while the move still plays, ends the preview at once, so that the pages
 * that move then are drawn as they are, none dimmed or rounded. If that change shows neither of the
 * gesture's two pages, they are then [BackPreview.cut], by their [contentKey]s, until that change's
 * move has ended.
 */
@Composable
internal fun <K : Any> rememberBackPreview(
    onScreen: Set<Any>,
    leavingPlayer: Boolean,
    backStack: List<K>,
    contentKey: (K) -> Any,
): BackPreview {
    val gesture =
        LocalNavigationEventDispatcherOwner.current
            ?.navigationEventDispatcher
            ?.transitionState
            ?.collectAsState()
    val player = rememberUpdatedState(leavingPlayer)
    val stack = rememberUpdatedState(backStack)
    val keyOf = rememberUpdatedState(contentKey)
    val held =
        remember(gesture) { derivedStateOf { gesture?.value is InProgress && !player.value } }
    val preview = remember(held) { BackPreview(held) }
    LaunchedEffect(preview) {
        // The back stack as the gesture began, whether a gesture was held at the last change, and
        // the back stack as the change that cut the preview short left it.
        var atStart = emptyList<K>()
        var wasHeld = false
        var cutTo = emptyList<K>()
        snapshotFlow { Triple(held.value, onScreen.size, stack.value.toList()) }
            .collect { (inGesture, pages, now) ->
                if (inGesture && !wasHeld) atStart = now
                wasHeld = inGesture
                when {
                    inGesture -> {
                        preview.after = true
                        preview.completed = false
                        preview.cut = null
                    }
                    !preview.after -> if (pages <= 1 || now != cutTo) preview.cut = null
                    // Taken back, the back stack is as it began until the move has ended.
                    pages > 1 && now == atStart && !preview.completed -> Unit
                    // The gesture's own step back.
                    pages > 1 && now == atStart.dropLast(1) -> preview.completed = true
                    else -> {
                        // Cut short while the move still plays by a change that shows neither of
                        // the gesture's pages.
                        val gesturePages = atStart.takeLast(2)
                        val cut =
                            pages > 1 && gesturePages.size == 2 && now.lastOrNull() !in gesturePages
                        if (cut) {
                            val beneath =
                                if (preview.completed) null else keyOf.value(gesturePages[0])
                            preview.cut = CutPages(keyOf.value(gesturePages[1]), beneath)
                            cutTo = now
                        }
                        preview.after = false
                        preview.completed = false
                    }
                }
            }
    }
    return preview
}

/**
 * What the back gesture's preview does to the page of the entry it is called in, as the frame's
 * page decorator draws it: while the preview is [BackPreview.shown], the page being left has its
 * corners rounded to [shape]'s as it shrinks, and fades out once the gesture is completed, and the
 * page beneath is dimmed under [scrim], lighter as the gesture goes on. Any other page, and every
 * page outside the preview, is drawn as it is, but for the pages of a gesture that another change
 * of page [BackPreview.cut] short: the page it left, the entry's [contentKey], fades out from the
 * opacity it was last drawn at, with the fade of a page left with no gesture; and, if the gesture
 * was taken back, the page beneath is not drawn. After a gesture completed, the page beneath is the
 * page the change leaves, and plays the change's own move out, as it is.
 *
 * The navigation library moves them otherwise: a change made while it still plays the gesture's
 * move, back or to its end, makes the page the move was going to the page being left, which then
 * plays the change's own move out, while the page the gesture left keeps the preview's move and
 * plays the rest of it, to its whole size and place, before it goes, never fading
 * (SeekableTransitionState.animateTo, Compose Animation 1.13.1; AnimatedContent keeps a page's move
 * out while the page stays out of the target), so that it would show under the page the change
 * opens. Its size and place are still the library's, as it fades. Taken back, the page beneath
 * would come out from under the page left and the scrim only to go again.
 */
@Composable
internal fun BackPreview.pageModifier(
    contentKey: Any,
    shape: CornerBasedShape,
    scrim: Color,
): Modifier {
    val move = LocalNavAnimatedContentScope.current.transition
    val cutLeft = cut?.left == contentKey
    // The share of the opacity it was last drawn at in the preview that the page keeps once cut.
    val cutOpacity = animateFloatAsState(if (cutLeft) 0f else 1f, Motion.fadeOutSpec())
    // Not state: written as the page is drawn in the preview, read as it is drawn cut.
    val drawnAt = remember { DrawnOpacity() }
    val leaving = shown && move.targetState == EnterExitState.PostExit
    val beneath =
        shown &&
            move.currentState == EnterExitState.PreEnter &&
            move.targetState == EnterExitState.Visible
    // How far the page has gone into the preview and how much of its move has played, as it
    // leaves, and how far the scrim over it has lightened, as it shows beneath: each an animation
    // of the page's move, which the navigation library seeks with the rest.
    val progress =
        move.animateFloat(
            transitionSpec = { Motion.backPreviewProgress(leaving) },
        ) {
            if (it == EnterExitState.PostExit) 1f else 0f
        }
    val played =
        move.animateFloat(
            transitionSpec = { Motion.backPreviewPlayed(leaving) },
        ) {
            if (it == EnterExitState.PostExit) 1f else 0f
        }
    val lightened =
        move.animateFloat(
            transitionSpec = { Motion.backPreviewPlayed(beneath) },
        ) {
            if (it == EnterExitState.PreEnter) 0f else 1f
        }
    // How much of the move had played when the gesture was completed, from which the page being
    // left fades out.
    val completedAt = remember { mutableFloatStateOf(-1f) }
    val fading = leaving && completed
    LaunchedEffect(fading) { if (fading) completedAt.floatValue = played.value }
    return when {
        leaving ->
            Modifier.leavingInPreview(
                shape,
                progress = { progress.value },
                opacity = {
                    val at = completedAt.floatValue
                    val opacity =
                        if (fading && at >= 0f) Motion.backPreviewOpacity(played.value, at) else 1f
                    drawnAt.value = opacity
                    opacity
                },
            )
        beneath -> Modifier.dimmed(scrim) { lightened.value }
        cutLeft -> Modifier.fadedTo { drawnAt.value * cutOpacity.value }
        cut?.beneath == contentKey -> Modifier.fadedTo { 0f }
        else -> Modifier
    }
}

/** The opacity the page being left was last drawn at in the back gesture's preview. */
private class DrawnOpacity {
    var value = 1f
}

/**
 * Draws [scrim] over the content, lighter by the share [lightened] gives, read while drawing: the
 * page beneath in the back gesture's preview.
 */
private fun Modifier.dimmed(scrim: Color, lightened: () -> Float): Modifier = drawWithContent {
    drawContent()
    val alpha = scrim.alpha * (1f - lightened())
    if (alpha > 0f) drawRect(scrim.copy(alpha = alpha))
}

/**
 * Draws the page being left in the back gesture's preview: within [shape]'s corners, as large as
 * [Motion.backPreviewCorner] makes them at the preview's [progress], and at [opacity], both read
 * while drawing. Clipped and faded while drawing, not in a graphics layer, which would give
 * accessibility services a node of its own.
 */
private fun Modifier.leavingInPreview(
    shape: CornerBasedShape,
    progress: () -> Float,
    opacity: () -> Float,
): Modifier = drawWithContent {
    val alpha = opacity()
    if (alpha <= 0f) return@drawWithContent
    val radius = Motion.backPreviewCorner(progress(), shape.topStart.toPx(size, this))
    val clipped = {
        if (radius <= 0f) {
            drawContent()
        } else {
            val corners =
                Path().apply { addRoundRect(RoundRect(size.toRect(), CornerRadius(radius))) }
            clipPath(corners) { this@drawWithContent.drawContent() }
        }
    }
    if (alpha >= 1f) {
        clipped()
    } else {
        drawIntoCanvas { canvas ->
            canvas.saveLayer(size.toRect(), Paint().apply { this.alpha = alpha })
            clipped()
            canvas.restore()
        }
    }
}
