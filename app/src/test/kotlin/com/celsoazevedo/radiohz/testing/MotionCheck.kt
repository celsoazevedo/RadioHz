package com.celsoazevedo.radiohz.testing

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.toSize
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * What a change on screen must keep to by the app's motion rules (docs/design-system.md, motion).
 *
 * @property limitMillis The rule's time: the change must have ended this long after it starts, as
 *   [assertMotion] counts it.
 * @property mayMove Nodes that may move although they did not change, each with everything inside
 *   it: content that an animated change of size displaces, or a page that slides. Every other node
 *   that is there before and after the change and did not change keeps its place.
 * @property replacedArea A node whose bounds are the area that the change replaces, in which the
 *   image before the change and the image after must never both be readable: where the frame's
 *   pages fade through or move along a shared axis, a list's states replace one another, or what
 *   the player shows is replaced. Its pixels must also have settled by the limit. Leave it out
 *   where nothing is replaced, as where only an icon cross-fades, both shown at once by design.
 *   Where something in it moves by itself ([movesByItself]) once the change has settled, its pixels
 *   and the pixel around are left out, so that a status line with its playing line can be the area.
 * @property stillArea A node whose bounds are an area whose pixels must stay exactly as they were
 *   before the change on every frame, as the Now playing pane beside the frame's pages: so that
 *   what fades or changes colour there, which leaves its bounds as they are, is seen too.
 * @property textArea The first node it matches holds the texts of which none may be drawn over
 *   another, as when what moves crosses rows that fade in: on no frame may two texts in it whose
 *   bounds meet, one of them away from where it is drawn before or after the change, both show.
 *   Unlike the replaced area, it may hold what moves, and what moves by itself, such as a loading
 *   indicator. By default the whole content ([content]): the activity's root, without the dialogs,
 *   menus and sheets over it, each drawn on a surface of its own in a window of its own. Null only
 *   where a walk says why the check cannot judge it.
 * @property movesByItself Nodes, each with everything in it, whose pixels change by themselves
 *   while nothing about them changes, as the playing line while the player plays: left out of what
 *   the check holds to the pixel, that what stays keeps showing and that the content's pixels have
 *   settled by the limit. Indeterminate progress and a text field, whose cursor blinks, are left
 *   out without being named.
 */
data class MotionRule(
    val limitMillis: Long,
    val mayMove: SemanticsMatcher? = null,
    val replacedArea: SemanticsMatcher? = null,
    val stillArea: SemanticsMatcher? = null,
    val textArea: SemanticsMatcher? = content,
    val movesByItself: SemanticsMatcher? = null,
)

/**
 * The whole length of `Motion.fadeInAfterMove()`, the same at every density: the limit of a change
 * in which what comes fades in once what it displaces has moved, as a list's item added.
 */
const val AFTER_MOVE_MILLIS = 500L

/**
 * The root of the activity's window: the one root that holds no dialog, bottom sheet or menu, each
 * of which is drawn in a window of its own, with a root of its own, whose content Compose marks as
 * a dialog or a popup. Not the first root, whose order nothing promises.
 */
val content: SemanticsMatcher = isRoot() and !hasAnyDescendant(isDialog() or isPopup())

/**
 * What Compose reads on a phone with Android's Remove animations setting on: a motion duration
 * scale of 0. A test class gives it to its rule's compositions with
 * `createAndroidComposeRule<ComponentActivity>(ComposeUiTestConfig(effectContext =
 * AnimationsRemoved))`, then checks its changes with [assertInstant].
 */
object AnimationsRemoved : MotionDurationScale {
    override val scaleFactor = 0f
}

/**
 * Runs [change] with the clock stopped, steps through what follows a frame at a time, and fails,
 * naming the node, the frame and what happened, if the change breaks [rule]:
 * - **Nothing moves that did not change.** A node there before and after the change, in the same
 *   place, keeps that place on every frame. A node there before and after in another place fails
 *   unless it changed, or [MotionRule.mayMove] matches it or a node it is in.
 * - **What moves, moves steadily to its end.** Every node that moves, whether it is there before
 *   and after or comes or goes, moves each edge one way only, from its first place to its last: it
 *   neither goes back nor goes past either end by more than 1 dp or 0.5% of the edge's travel,
 *   whichever is more (Material's standard springs, damped at 0.9, overshoot by 0.15% of the
 *   travel). And no frame takes an edge more than half its whole travel, when that is more than 2
 *   dp: that is a jump. A node that changed may instead take its new bounds in one frame where they
 *   overlap its old ones: it changes in place, as a text does when its words change.
 * - **Every change ends within its rule's time, on screen too.** At [MotionRule.limitMillis] after
 *   the change, counted from the frame on which Compose starts an animation, the third after the
 *   change ([START_FRAMES]), judged on the first frame at or after that time, every node is where
 *   it settles, no node comes or goes after, and the content's pixels are those it settles with,
 *   but for what moves by itself: so a fade that outlasts its nodes' moves is seen. A frame comes
 *   every 16 ms and an animation moves only on frames, so no frame shows a time between two: a
 *   change that ends at its limit has ended on that frame, and so has one that ends after its limit
 *   but no later than that frame, which shows it as ended too: for a limit of 300 ms up to 304 ms,
 *   for one of 224 ms, whose time falls on a frame, none.
 * - **Two pages' text are never readable at once**, in [MotionRule.replacedArea] if given. On every
 *   frame, of the pixels where only the area's image before the change has ink, and of those where
 *   only its image after has ink, at most one set may show more than 5% of its ink.
 * - **No text is drawn over other text**, in [MotionRule.textArea], the whole content unless the
 *   rule says otherwise. On every frame, where the bounds of two nodes with text in it, cut by what
 *   they are in that clips, meet by more than 1 dp each way, and either is away from its place in
 *   the image it is drawn in (after the change, or before it for what goes), at most one may show
 *   more than 5% of its ink: each judged where only it has ink in its image, its ink looked for
 *   where it is on the frame, by how far its glyphs stand out there from the frame between them, so
 *   that what something opaque covers does not show, whatever its colour. A text in the same place
 *   before and after, unchanged, whose pixels there differ is not judged: something over it
 *   changed.
 * - **What must stay still stays still, to the pixel**, in [MotionRule.stillArea] if given: on
 *   every frame, and once settled, its pixels are those before the change.
 * - **What stays keeps showing.** On every frame, each pixel of the content within the bounds of a
 *   node there before and after the change, in the same place and unchanged, is as before the
 *   change or as after it, as where a page whose room shrinks cuts it: exactly, but within
 *   [EDGE_DP] of an edge of a node that moves, comes or has content of its own other than before,
 *   where it is on that frame or was before, where such an edge that cuts it may smooth it: there
 *   each channel, alpha too, within [KEPT_TOLERANCE]. A node that changed only by what is in it, as
 *   the window or a column that holds a text that changes, gives no such band. So what stays
 *   neither dips nor flickers, beyond such a band even a little, nor does what is behind it flash.
 *   Left out: what is in a node whose own content changed, which changes with it, as a switch's
 *   thumb in the row turned on; pixels under a node that moves, comes, goes or changes on that
 *   frame, other than one the node is in, with the pixel around; the corners of a node whose shape
 *   changed, as a group's item whose place in its group changes, which change steadily in place;
 *   and what moves by itself ([MotionRule.movesByItself]).
 * - **No text replaced in place is wiped sideways.** On no frame is a text that replaces another,
 *   its words changing or it coming where one goes, or that another replaces, where it is drawn
 *   whole, after the change or before it, drawn cut narrower than it is there by more than a pixel,
 *   as by a room whose width follows what replaces it. A text whose room opens or closes across
 *   where no text was or will be, one cut to nothing, which does not show, and one cut from above
 *   or below, as a line opening its room, are not judged.
 *
 * A node changed if its content or that of any node in it differs before and after the change:
 * text, editable text, content description, state description, toggleable state, selected,
 * disabled, role or progress; or if nodes in it came or went. Nodes are known by their semantics
 * node IDs, across the unmerged trees of every window: the content, and any dialog or menu over it,
 * which moves as the page does. A node's bounds are where it is laid out on the screen, before any
 * clip and after any graphics layer's offset; where pages' and texts' ink is looked for, at the
 * size it is drawn at, after any graphics layer's scale.
 *
 * What it cannot see (docs/testing.md lists each): two texts cross-fading in place, both half
 * shown, unless a replaced area holds them, since each changed; a change of opacity or colour
 * inside a node whose own content changed, or under what moves, as behind a text that changes; near
 * the edge of what moves, comes or changes its own content, a pixel that strays from both images by
 * at most [KEPT_TOLERANCE]; what stays but vanishes under the bounds of a node that changed, as a
 * full-size container; a text that leaves the composition and comes back as a new node; a twitch
 * after the limit, where no frame is captured; a text wiped as it goes while hidden from screen
 * readers; a node's scale in a graphics layer, except as its corner moving, its pixels and where
 * its ink is looked for; what is drawn in a dialog, menu or sheet, whose windows are not captured;
 * a control's pressed state, which no JVM test draws ([RippleNotDrawn]); and how anything without a
 * semantics node moves, such as an icon without a label, a divider or what `drawBehind` draws,
 * though its pixels are seen where they are in a node that stays. What moves by itself must be
 * named in [MotionRule.movesByItself], or its pixels never settle.
 */
fun ComposeTestRule.assertMotion(rule: MotionRule, change: () -> Unit) {
    val run = record(rule, judgeWhole = true, change).withoutWhatMovesByItself()
    val atLimit = run.frames.last()
    val onScreen = settledOnScreen(run, atLimit)
    val problems =
        movements(run, density.density) +
            readability(run) +
            stillness(run, rule.stillArea) +
            crossings(run) +
            wipes(run) +
            keptShowing(run) +
            (differences(atLimit, run.after) + onScreen).map {
                "Still changing at ${atLimit.name}, the first frame at or after the limit of " +
                    "${rule.limitMillis} ms: $it"
            }
    report("The change breaks the motion rules", problems)
}

/**
 * Runs [change] with the clock stopped and fails, naming the node and what happened, if the screen
 * is not as it settles [START_FRAMES] frames after: every node in its place, no node still to come
 * or go, and the content's pixels, and those of [area], if given, as they settle, but for what
 * moves by itself (indeterminate progress, a text field). For a rule built with
 * [AnimationsRemoved], where every change is instant: a motion duration scale of 0 ends each
 * animation on its first frame, which is the third after the change ([START_FRAMES]), and that
 * frame's recomposition removes what it leaves, as content that went.
 */
fun ComposeTestRule.assertInstant(area: SemanticsMatcher? = null, change: () -> Unit) {
    val rule = MotionRule(0, replacedArea = area, textArea = null)
    val run = record(rule, judgeWhole = true, change).withoutWhatMovesByItself()
    val atLimit = run.frames.last()
    val problems =
        (differences(atLimit, run.after) + settledOnScreen(run, atLimit)).map {
            "Not instant: $START_FRAMES frames after the change, $it"
        }
    report("The change is not instant with animations removed", problems)
}

/** What a node is and where, on one frame. */
private class NodeShot(
    val bounds: Rect,
    val label: String,
    /** The node's content and that of every node in it, by ID, to tell whether it changed. */
    val content: List<Any?>,
    /** Whether the rule lets it move, or a node it is in. */
    val mayMove: Boolean,
    /** Whether it has text of its own, in the text area. */
    val text: Boolean = false,
    /** The ID of the node it is in, if any. */
    val parent: Int? = null,
    /** Whether its pixels may change by themselves, or those of a node it is in. */
    val byItself: Boolean = false,
    /** Whether it is in the activity's window, whose pixels [Run.whole] are. */
    val inContent: Boolean = false,
    /** The node's own content, without that of the nodes in it. */
    val own: List<Any?> = emptyList(),
    /** Where it is drawn on the screen: its [bounds] cut by what it is in that clips. */
    val clipped: Rect = bounds,
    /** Whether it has text of its own, wherever it is. */
    val words: Boolean = false,
    /** Its shape, as a group's item gives it, if it has one, to tell whether its corners change. */
    val shape: Shape? = null,
    /** The largest corner of its [shape], in pixels, or 0. */
    val corner: Float = 0f,
    /** How much the graphics layers it is in scale it, across and down. */
    val scale: Size = Size(1f, 1f),
)

/** Whether this node is where [was] is, with the same content: it stays. */
private fun NodeShot.stays(was: NodeShot?): Boolean =
    was != null && bounds.near(was.bounds) && content == was.content

/** The pixels of an area at [origin] on the screen, as ARGB, row by row. */
internal class Pixels(
    val width: Int,
    val height: Int,
    val argb: IntArray,
    val origin: Offset = Offset.Zero,
)

/**
 * The screen on one frame, named for messages: "before", "48 ms", "settled". [pixels] are the pages
 * area's, [still] the still area's, [text] the text area's, whole, before and after the change; on
 * a frame, [meetings] holds the text area's pixels only where texts meet, to keep a tall area's
 * frames in memory.
 */
private class Shot(
    val name: String,
    val nodes: Map<Int, NodeShot>,
    val pixels: Pixels?,
    val still: Pixels?,
    val text: Pixels? = null,
    val meetings: List<Meeting> = emptyList(),
)

/** Two texts, by node ID, whose bounds meet at [meet] on a frame, with its [pixels] there. */
private class Meeting(val a: Int, val b: Int, val meet: Rect, val pixels: Pixels)

private class Run(
    val before: Shot,
    val frames: List<Shot>,
    val after: Shot,
    /** The content's pixels at the limit and settled, when a pixel rule is asked for. */
    val whole: Pair<Pixels, Pixels>? = null,
    /** What did not keep the pixels it had before the change, on frames, to judge against after. */
    val kept: List<Kept> = emptyList(),
)

/**
 * Node [id] on frame [frame], whose pixels in its bounds, but for [hidden], differ from those
 * before the change, [was]: [pixels], to compare with those after, but within [KEPT_TOLERANCE]
 * within [band] pixels of the edges of [edges].
 */
private class Kept(
    val frame: String,
    val id: Int,
    val pixels: Pixels,
    val was: Pixels,
    val hidden: List<Rect>,
    val edges: List<Rect>,
    val band: Float,
)

/**
 * Takes a shot before [change], then one each frame with the clock stopped up to the first frame at
 * or after the [rule]'s limit, counted from [START_FRAMES] frames after the change: a frame comes
 * every [FRAME_MILLIS], and no frame shows a time between two. Then it lets the clock run to idle
 * and takes the settled shot. With [judgeWhole], it also captures the content's pixels for the
 * rules that hold them.
 */
private fun ComposeTestRule.record(rule: MotionRule, judgeWhole: Boolean, change: () -> Unit): Run {
    val atLimit = rule.limitMillis + START_FRAMES * FRAME_MILLIS
    waitForIdle()
    val before = shot("before", rule)
    val beforeWhole = if (judgeWhole) contentPixels("before") else null
    var lastWhole: Pixels? = null
    val kept = mutableListOf<Kept>()
    val start = mainClock.currentTime
    val frames = mutableListOf<Shot>()
    mainClock.autoAdvance = false
    try {
        change()
        while (mainClock.currentTime - start < atLimit) {
            mainClock.advanceTimeByFrame()
            waitForIdle()
            val frame = shot("${mainClock.currentTime - start} ms", rule, whole = false)
            frames += frame
            if (beforeWhole != null) {
                val now = contentPixels(frame.name)
                kept += changedSince(before, beforeWhole, frame, now, EDGE_DP * density.density)
                lastWhole = now
            }
        }
    } finally {
        mainClock.autoAdvance = true
    }
    waitForIdle()
    val after = shot("settled", rule)
    val whole = lastWhole?.let { it to contentPixels("settled") }
    return Run(before, frames, after, whole, kept)
}

/**
 * This run with the replaced area's pixels left out where something moves by itself once the change
 * has settled, with the pixel around: the same, a colour no opaque window shows, on every shot, so
 * that the playing line in a status line named as the area is not taken for a change that never
 * settles. What moves by itself only before the change, as a loading indicator that goes at once,
 * is part of the page it leaves with.
 */
private fun Run.withoutWhatMovesByItself(): Run {
    if (before.pixels == null) return this
    val byItself = after.nodes.values.filter { it.byItself }.map { it.bounds.inflate(1f) }
    if (byItself.isEmpty()) return this
    fun Shot.masked() = Shot(name, nodes, pixels!!.masked(byItself), still, text, meetings)
    return Run(before.masked(), frames.map { it.masked() }, after.masked(), whole, kept)
}

/** A copy of these pixels with those whose centres are in [areas], given on the screen, cleared. */
private fun Pixels.masked(areas: List<Rect>): Pixels {
    val masked = argb.copyOf()
    for (area in areas) {
        val fromX = max(0, ceil(area.left - origin.x - 0.5f).toInt())
        val toX = min(width, ceil(area.right - origin.x - 0.5f).toInt())
        for (y in
            max(0, ceil(area.top - origin.y - 0.5f).toInt()) until
                min(height, ceil(area.bottom - origin.y - 0.5f).toInt())) {
            for (x in fromX until toX) masked[y * width + x] = LEFT_OUT
        }
    }
    return Pixels(width, height, masked, origin)
}

/** The pixels of the activity's window, the content, at the frame [name]. */
private fun ComposeTestRule.contentPixels(name: String): Pixels =
    pixels(
        onAllNodes(content, useUnmergedTree = true).fetchSemanticsNodes().single(),
        "content",
        name,
    )

/**
 * Each topmost node on [frame] that is there before the change, in the same place and unchanged,
 * whose pixels in [now], but for those under what moves, comes, goes or changes on the frame and
 * what moves by itself, differ from those [before] in [beforePixels]: to be judged against the
 * pixels after the change once it has settled.
 */
private fun changedSince(
    before: Shot,
    beforePixels: Pixels,
    frame: Shot,
    now: Pixels,
    band: Float,
): List<Kept> {
    val staying =
        frame.nodes.filter { (id, node) ->
            node.inContent &&
                !node.byItself &&
                node.stays(before.nodes[id]) &&
                !inChange(id, before, frame)
        }
    val moving = frame.nodes.filter { (id, node) -> node.inContent && id !in staying }
    // The topmost of those that stay: what is in them is judged with them.
    val topmost = staying.filter { (_, node) -> node.parent == null || node.parent !in staying }
    val edges = smoothingEdges(before, frame)
    val corners = changingCorners(before, frame)
    return topmost.mapNotNull { (id, node) ->
        val ancestors = generateSequence(node.parent) { frame.nodes[it]?.parent }.toSet()
        val hidden =
            (moving
                    .filter { (other, _) -> other !in ancestors }
                    .flatMap { (other, shot) ->
                        listOfNotNull(shot.bounds, before.nodes[other]?.bounds).map {
                            it.inflate(1f)
                        }
                    } + corners)
                .filter { it.overlaps(node.bounds) }
        if (differingIn(now, beforePixels, node.bounds, hidden) > 0) {
            Kept(
                frame.name,
                id,
                now.crop(node.bounds),
                beforePixels.crop(node.bounds),
                hidden,
                edges.filter { it.inflate(band).overlaps(node.bounds) },
                band,
            )
        } else {
            null
        }
    }
}

/**
 * The corners of each node in the content whose shape on [frame] is other than [before], as a
 * group's item whose place in its group changes: each a square as large as the larger of its
 * largest corner then and now, and a pixel around, where its corners change steadily, in place.
 */
private fun changingCorners(before: Shot, frame: Shot): List<Rect> =
    frame.nodes.flatMap { (id, node) ->
        val was = before.nodes[id]
        if (!node.inContent || was == null || node.shape == null || node.shape == was.shape) {
            return@flatMap emptyList()
        }
        val side = max(node.corner, was.corner) + 1f
        val b = node.bounds
        listOf(
            Rect(b.left - 1f, b.top - 1f, b.left + side, b.top + side),
            Rect(b.right - side, b.top - 1f, b.right + 1f, b.top + side),
            Rect(b.left - 1f, b.bottom - side, b.left + side, b.bottom + 1f),
            Rect(b.right - side, b.bottom - side, b.right + 1f, b.bottom + 1f),
        )
    }

/** The largest of this shape's corners, in pixels, at [size]. */
private fun CornerBasedShape.largestCorner(size: Size, density: Density): Float =
    listOf(topStart, topEnd, bottomEnd, bottomStart).maxOf { it.toPx(size, density) }

/**
 * The bounds whose edges may cut or smooth what stays on [frame], where each is on the frame and
 * was [before]: those of each node in the content that came, moved or has content of its own other
 * than before. A node that changed only by what is in it, as the column or the window that holds a
 * text that changes, draws nothing new at its own edges, and one that went draws nothing at all.
 */
private fun smoothingEdges(before: Shot, frame: Shot): List<Rect> =
    frame.nodes.flatMap { (id, node) ->
        val was = before.nodes[id]
        when {
            !node.inContent -> emptyList()
            was == null -> listOf(node.bounds)
            !node.bounds.near(was.bounds) || node.own != was.own -> listOf(node.bounds, was.bounds)
            else -> emptyList()
        }
    }

/**
 * Whether node [id], or a node it is in, has content of its own on [frame] other than [before]: a
 * node whose own state changes changes with everything in it, as a row turned on with its switch or
 * a tab chosen with its icon and indicator, so nothing in it is what stays.
 */
private fun inChange(id: Int, before: Shot, frame: Shot): Boolean =
    generateSequence(id) { frame.nodes[it]?.parent }
        .any { node ->
            before.nodes[node]?.let { it.own != frame.nodes.getValue(node).own } == true
        }

/** How many pixels of [a] and [b] differ within [rect], given on the screen, but in [hidden]. */
private fun differingIn(a: Pixels, b: Pixels, rect: Rect, hidden: List<Rect>): Int =
    neither(a, b, b, rect, hidden)

/**
 * How many pixels of [now] within [rect], given on the screen, but in [hidden], are neither those
 * of [before] nor those of [after], where all three have a pixel: exactly, but within
 * [KEPT_TOLERANCE] ([strays]) where a pixel's centre is within [band] pixels of an edge of one of
 * [edges], on either side, where an edge that cuts what stays smooths it.
 */
internal fun neither(
    now: Pixels,
    before: Pixels,
    after: Pixels,
    rect: Rect,
    hidden: List<Rect>,
    edges: List<Rect> = emptyList(),
    band: Float = 0f,
): Int {
    var count = 0
    val all = listOf(now, before, after)
    val top = max(rect.top.roundToInt(), all.maxOf { it.origin.y.roundToInt() })
    val bottom = min(rect.bottom.roundToInt(), all.minOf { it.origin.y.roundToInt() + it.height })
    val left = max(rect.left.roundToInt(), all.maxOf { it.origin.x.roundToInt() })
    val right = min(rect.right.roundToInt(), all.minOf { it.origin.x.roundToInt() + it.width })
    if (right <= left || bottom <= top) return 0
    fun Pixels.on(x: Int, y: Int) = at(x - origin.x.roundToInt(), y - origin.y.roundToInt())
    // The pixels whose centres are in [hidden], marked once rather than looked for in each.
    val width = right - left
    val masked = BooleanArray(width * (bottom - top))
    // Marks the pixels whose centres are in [area] in [marks].
    fun mark(marks: BooleanArray, area: Rect) {
        val fromX = max(left, ceil(area.left - 0.5f).toInt())
        val toX = min(right, ceil(area.right - 0.5f).toInt())
        for (y in
            max(top, ceil(area.top - 0.5f).toInt()) until
                min(bottom, ceil(area.bottom - 0.5f).toInt())) {
            for (x in fromX until toX) marks[(y - top) * width + x - left] = true
        }
    }
    for (area in hidden) mark(masked, area)
    // The pixels near an edge, in a band along each side, inside and outside it.
    val smoothed = BooleanArray(if (edges.isEmpty()) 0 else masked.size)
    for (edge in edges) {
        val outer = edge.inflate(band)
        mark(smoothed, outer.copy(bottom = edge.top + band))
        mark(smoothed, outer.copy(top = edge.bottom - band))
        mark(smoothed, outer.copy(right = edge.left + band))
        mark(smoothed, outer.copy(left = edge.right - band))
    }
    for (y in top until bottom) {
        for (x in left until right) {
            val index = (y - top) * width + x - left
            if (masked[index]) continue
            val tolerance = if (smoothed.isNotEmpty() && smoothed[index]) KEPT_TOLERANCE else 0
            if (strays(now.on(x, y), before.on(x, y), after.on(x, y), tolerance)) count++
        }
    }
    return count
}

/**
 * Whether the ARGB colour [shown] is neither [was] nor [will], each channel, alpha too, within
 * [tolerance] of 255 ([near]). Alpha is held as the colour is: where a pixel is not opaque, what
 * shows through it differs with it, though the content's window, captured whole, is opaque.
 */
internal fun strays(shown: Int, was: Int, will: Int, tolerance: Int): Boolean =
    // With no tolerance, the same as near(), compared faster.
    if (tolerance == 0) shown != was && shown != will
    else !shown.near(was, tolerance) && !shown.near(will, tolerance)

/**
 * The screen at the frame [name], with the areas of [rule]; on a frame, not [whole], the text
 * area's pixels only where texts meet.
 */
private fun ComposeTestRule.shot(name: String, rule: MotionRule, whole: Boolean = true): Shot {
    val nodes = LinkedHashMap<Int, NodeShot>()
    val contentRoot =
        onAllNodes(content, useUnmergedTree = true).fetchSemanticsNodes().singleOrNull()
    val textArea =
        rule.textArea?.let {
            onAllNodes(it, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()
                ?: throw AssertionError(
                    "The text area (${it.description}) matches no node at $name.",
                )
        }
    // Returns the content of [node] and of every placed node in it, and the first words in it.
    fun walk(
        node: SemanticsNode,
        inMover: Boolean = false,
        inText: Boolean = false,
        inByItself: Boolean = false,
        inContent: Boolean = false,
    ): Pair<List<Any?>, String?> {
        val moves = inMover || rule.mayMove?.matches(node) == true
        val texts = inText || node.id == textArea?.id
        val alone =
            inByItself ||
                rule.movesByItself?.matches(node) == true ||
                node.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) ==
                    ProgressBarRangeInfo.Indeterminate ||
                node.config.contains(SemanticsProperties.EditableText)
        val contained = inContent || node.id == contentRoot?.id
        nodes[node.id] = NodeShot(Rect.Zero, "", emptyList(), moves) // keeps the tree's order
        val own = CONTENT.map { node.config.getOrNull(it) }
        val content = mutableListOf<Any?>(node.id, own)
        val ownWords = node.ownWords()
        var innerWords: String? = null
        node.children
            .filter { it.layoutInfo.isPlaced }
            .forEach {
                val (inner, words) = walk(it, moves, texts, alone, contained)
                content.add(inner)
                innerWords = innerWords ?: words
            }
        val label = node.label(ownWords, innerWords)
        val bounds = Rect(node.positionOnScreen, node.size.toSize())
        val clipped = node.boundsInRoot.translate(node.positionOnScreen - node.positionInRoot)
        val words =
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.isNotBlank() }
        val shape = node.config.getOrNull(SemanticsProperties.Shape)
        nodes[node.id] =
            NodeShot(
                bounds,
                label,
                content,
                moves,
                texts && words,
                node.parent?.id,
                alone,
                contained,
                own,
                clipped,
                words,
                shape,
                (shape as? CornerBasedShape)?.largestCorner(bounds.size, density) ?: 0f,
                node.scale(),
            )
        return content to (ownWords ?: innerWords)
    }
    onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().forEach { walk(it) }
    // On a frame the text area is captured only where texts meet, which they seldom do.
    val meetings = if (whole) emptyList() else meetingTexts(nodes, density.density)
    val textPixels =
        if (whole || meetings.isNotEmpty()) textArea?.let { pixels(it, "text area", name) }
        else null
    return Shot(
        name,
        nodes,
        rule.replacedArea?.let { pixels(it, "replaced area", name) },
        rule.stillArea?.let { pixels(it, "still area", name) },
        textPixels.takeIf { whole },
        meetings.map { (a, b, meet) -> Meeting(a, b, meet, textPixels!!.crop(meet)) },
    )
}

/** These pixels within [rect], given on the screen. */
private fun Pixels.crop(rect: Rect): Pixels {
    val left = (rect.left - origin.x).toInt().coerceIn(0, width)
    val top = (rect.top - origin.y).toInt().coerceIn(0, height)
    val right = (rect.right - origin.x).toInt().plus(1).coerceIn(left, width)
    val bottom = (rect.bottom - origin.y).toInt().plus(1).coerceIn(top, height)
    val cropped = IntArray((right - left) * (bottom - top))
    for (y in top until bottom) {
        System.arraycopy(argb, y * width + left, cropped, (y - top) * (right - left), right - left)
    }
    return Pixels(
        right - left,
        bottom - top,
        cropped,
        origin + Offset(left.toFloat(), top.toFloat()),
    )
}

/** The pixels of the one node [area] matches, the [what] of the rule, at the frame [name]. */
private fun ComposeTestRule.pixels(area: SemanticsMatcher, what: String, name: String): Pixels {
    val matching = onAllNodes(area, useUnmergedTree = true).fetchSemanticsNodes()
    if (matching.size != 1) {
        throw AssertionError(
            "The $what (${area.description}) matches ${matching.size} nodes at $name.",
        )
    }
    return pixels(matching.single(), what, name)
}

/** The pixels of [node], the [what] of the rule, at the frame [name]. */
private fun ComposeTestRule.pixels(node: SemanticsNode, what: String, name: String): Pixels {
    val id = node.id
    val map =
        onNode(SemanticsMatcher("the $what at $name") { it.id == id }, useUnmergedTree = true)
            .captureToImage()
            .toPixelMap()
    return Pixels(map.width, map.height, map.buffer, node.positionOnScreen)
}

/**
 * Names the node in a message: by its ID and test tag, and its [own] words, or else the first words
 * in it, [inner].
 */
private fun SemanticsNode.label(own: String?, inner: String?): String = buildString {
    append("node $id")
    config.getOrNull(SemanticsProperties.TestTag)?.let { append(" tagged \"$it\"") }
    if (own != null) append(" \"$own\"") else if (inner != null) append(" with \"$inner\"")
}

/** The node's own text or content description, shortened, to name it in a message. */
private fun SemanticsNode.ownWords(): String? {
    val words =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    return words.joinToString(" ").take(40).ifEmpty { null }
}

/**
 * The rules of [assertMotion] that nothing moves that did not change, and that what moves moves
 * steadily to its end.
 */
private fun movements(run: Run, dp: Float): List<String> {
    val problems = mutableListOf<String>()
    val ids = LinkedHashSet<Int>()
    ids += run.before.nodes.keys
    run.frames.forEach { ids += it.nodes.keys }
    ids += run.after.nodes.keys
    for (id in ids) {
        val before = run.before.nodes[id]
        val after = run.after.nodes[id]
        val seen = run.frames.mapNotNull { frame -> frame.nodes[id]?.let { frame.name to it } }
        val label = (after ?: before ?: seen.first().second).label
        if (before != null && after != null) {
            if (before.bounds.near(after.bounds)) {
                val moved = seen.firstOrNull { !it.second.bounds.near(before.bounds) }
                if (moved != null) {
                    problems +=
                        "$label did not change place but moved: at ${moved.first} it is at " +
                            "${moved.second.bounds.text()}, before and after at " +
                            before.bounds.text()
                }
                continue
            }
            val changed = before.content != after.content
            if (!changed && !before.mayMove && !after.mayMove) {
                problems +=
                    "$label moved from ${before.bounds.text()} to ${after.bounds.text()} " +
                        "without changing: if a change of size displaces it, or it is part of a " +
                        "page that slides, let the rule's mayMove match it"
                continue
            }
            if (
                changed &&
                    changesInPlace(before.bounds, seen.map { it.second.bounds }, after.bounds)
            ) {
                continue
            }
        }
        val track =
            listOfNotNull(before?.let { "before" to it.bounds }) +
                seen.map { it.first to it.second.bounds } +
                listOfNotNull(after?.let { "settled" to it.bounds })
        // The settled shot may come long after the last frame, so no step is taken to it.
        val frames = if (after != null) track.size - 1 else track.size
        steadiness(track, frames, dp)?.let { problems += "$label $it" }
    }
    return problems
}

/**
 * Whether a node goes from its bounds [before] to its bounds [after] in one step over its [frames],
 * and the two overlap: it changes in place.
 */
private fun changesInPlace(before: Rect, frames: List<Rect>, after: Rect): Boolean {
    val switch = frames.indexOfFirst { !it.near(before) }
    return before.overlaps(after) && (switch < 0 || frames.drop(switch).all { it.near(after) })
}

/**
 * The first way a node's [track] of bounds, named by frame, does not move steadily from its first
 * bounds to its last, or null when it does. Only the first [frames] entries are consecutive frames,
 * between which a jump is judged. [dp] is the pixels in a dp.
 */
private fun steadiness(track: List<Pair<String, Rect>>, frames: Int, dp: Float): String? {
    val found = mutableListOf<Pair<Int, String>>()
    for ((edge, of) in EDGES) {
        val values = track.map { of(it.second) }
        val first = values.first()
        val last = values.last()
        val travel = last - first
        val tolerance = max(dp, abs(travel) * OVERSHOOT_SHARE)
        val way = if (abs(travel) > tolerance) sign(travel) else 0f
        val path = "(its $edge edge travels from ${first.px()} to ${last.px()})"
        var furthest = first
        for (i in values.indices) {
            val value = values[i]
            val at = track[i].first
            val problem =
                if (way == 0f) {
                    val away = max(min(first, last) - value, value - max(first, last))
                    if (away > tolerance) "moves ${away.px()} px out of its way at $at $path"
                    else null
                } else {
                    furthest = if (way > 0) max(furthest, value) else min(furthest, value)
                    val past = (value - last) * way
                    val wrongWay = (first - value) * way
                    val back = (furthest - value) * way
                    when {
                        past > tolerance -> "goes ${past.px()} px past its end at $at $path"
                        wrongWay > tolerance ->
                            "goes ${wrongWay.px()} px the wrong way at $at $path"
                        back > tolerance -> "goes back ${back.px()} px at $at $path"
                        else -> null
                    }
                }
            if (problem != null) {
                found += i to problem
                break
            }
        }
        if (abs(travel) > JUMP_MIN_DP * dp) {
            val jump =
                (1 until frames).firstOrNull { abs(values[it] - values[it - 1]) > abs(travel) / 2 }
            if (jump != null) {
                val step = abs(values[jump] - values[jump - 1]).px()
                val at = track[jump].first
                found += jump to "jumps $step of its ${abs(travel).px()} px at $at $path"
            }
        }
    }
    return found.minByOrNull { it.first }?.second
}

/**
 * The rule of [assertMotion] that two pages' text are never readable at once: on no frame are both
 * the replaced area's image before the change and its image after readable, each judged where only
 * it has ink.
 */
private fun readability(run: Run): List<String> {
    val before = run.before.pixels ?: return emptyList()
    val after = run.after.pixels!!
    val resized =
        (run.frames + run.after).firstOrNull {
            it.pixels!!.width != before.width || it.pixels.height != before.height
        }
    if (resized != null) {
        return listOf(
            "The replaced area is ${before.width} by ${before.height} px before the change and " +
                "${resized.pixels!!.width} by ${resized.pixels.height} px at ${resized.name}: " +
                "its pages cannot be compared",
        )
    }
    val background = background(before, after)
    // Each image's own commonest colour too, as a row highlighted at once, and its next, where near
    // the background: the page's and its groups' items', on which a list's rows are drawn,
    // covering where the other image's text was; not a picture's, which fades with its page.
    val backgrounds =
        listOf(before, after)
            .flatMap { image ->
                image.commonest(2).filterIndexed { i, colour ->
                    i == 0 || colour.near(background, NEAR_BACKGROUND)
                }
            }
            .toSet() + background
    val beforeInk = inkCount(before, after, backgrounds)
    val afterInk = inkCount(after, before, backgrounds)
    if (beforeInk < MIN_INK || afterInk < MIN_INK) {
        return listOf(
            "Too few pixels where only one page has ink to judge whether both are readable " +
                "($beforeInk only before, $afterInk only after, at least $MIN_INK " +
                "each): give the pages text that differs",
        )
    }
    // The pages may slide, as along the shared axis, or grow, as in the fade-through: each page's
    // ink is looked for where its page is on the frame, by the largest node that leaves and the
    // largest that comes.
    val leaving = largest(run.before.nodes.keys - run.after.nodes.keys, run.before)
    val coming = largest(run.after.nodes.keys - run.before.nodes.keys, run.after)
    val both =
        run.frames.mapNotNull { frame ->
            val leftAt = placement(leaving, run.before, frame)
            val openedAt = placement(coming, run.after, frame)
            val left =
                share(before, leftAt, after, openedAt, frame.pixels!!, backgrounds, background)
            val opened =
                share(after, openedAt, before, leftAt, frame.pixels, backgrounds, background)
            if (left > HIDDEN && opened > HIDDEN) {
                "${frame.name} (%.2f of the page before shows and %.2f of the page after)"
                    .format(Locale.ROOT, left, opened)
            } else {
                null
            }
        }
    if (both.isEmpty()) return emptyList()
    return listOf(
        "Both pages readable at once in the replaced area at ${both.firstFrames()}: " +
            "at most ${"%.2f".format(Locale.ROOT, HIDDEN)} of one page's ink may show while " +
            "the other's does",
    )
}

/**
 * The rule of [assertMotion] that what must stay still stays still: on every frame, and settled,
 * the pixels of the still area, matched by [area], are those before the change.
 */
private fun stillness(run: Run, area: SemanticsMatcher?): List<String> {
    val before = run.before.still ?: return emptyList()
    val changed =
        (run.frames + run.after).mapNotNull { shot ->
            val differing = differing(shot.still!!, before)
            if (differing > 0) "${shot.name} ($differing pixels)" else null
        }
    if (changed.isEmpty()) return emptyList()
    return listOf(
        "The still area (${area!!.description}) is not as it was before the change at " +
            changed.firstFrames(),
    )
}

/** The first three of these frames, as named in a message, and how many more. */
private fun List<String>.firstFrames(): String =
    take(3).joinToString() + if (size > 3) " and ${size - 3} more frames" else ""

/**
 * The rule of [assertMotion] that what stays keeps showing: each node that did not keep the pixels
 * it had before the change on a frame, and is there after it, in the same place and unchanged, must
 * have had those it has after.
 */
private fun keptShowing(run: Run): List<String> {
    val (_, settled) = run.whole ?: return emptyList()
    val found = LinkedHashMap<Int, String>()
    for (kept in run.kept) {
        if (kept.id in found) continue
        val before = run.before.nodes.getValue(kept.id)
        if (run.after.nodes[kept.id]?.stays(before) != true) continue
        if (inChange(kept.id, run.before, run.after)) continue
        val differing =
            neither(
                kept.pixels,
                kept.was,
                settled,
                before.bounds,
                kept.hidden,
                kept.edges,
                kept.band,
            )
        if (differing > 0) {
            found[kept.id] =
                "${before.label} stays but does not keep showing: at ${kept.frame}, $differing " +
                    "pixels in its bounds ${before.bounds.text()} are neither as before the " +
                    "change nor as after it"
        }
    }
    return found.values.toList()
}

/**
 * The rule of [assertMotion] that every change ends within its time, on screen: the content's
 * pixels at the limit, [atLimit], are those it settles with, but where something moves by itself.
 */
private fun settledOnScreen(run: Run, atLimit: Shot): List<String> {
    val (limit, settled) = run.whole ?: return emptyList()
    val hidden =
        (atLimit.nodes.values + run.after.nodes.values)
            .filter { it.inContent && it.byItself }
            .map { it.bounds.inflate(1f) }
    val area = Rect(settled.origin, Size(settled.width.toFloat(), settled.height.toFloat()))
    val differing = differingIn(limit, settled, area, hidden)
    return if (differing > 0) {
        listOf("$differing pixels of the content are not yet as they settle")
    } else {
        emptyList()
    }
}

/**
 * The rule of [assertMotion] that no text replaced in place is wiped sideways: on no frame is a
 * text that replaces another, or that another replaces, where it is drawn whole, after the change
 * or before it, drawn cut narrower than it is there, by more than a pixel, as by a room whose width
 * follows the content that replaces it. A text replaces another where its words change, or where it
 * comes in the place of one that goes. A text that comes or goes where none goes or comes, as one
 * whose room opens across (`Motion.expandAcross`), is not judged, nor is one cut to nothing, which
 * does not show.
 */
private fun wipes(run: Run): List<String> {
    // Whether node [id], drawn whole as [whole] in [shot], replaces a text or is replaced by one in
    // [other], the shot on the other side of the change.
    fun replaced(id: Int, whole: NodeShot, shot: Shot, other: Shot): Boolean {
        val there = other.nodes[id]
        if (there != null) return there.words && there.content != whole.content
        return other.nodes.any { (otherId, it) ->
            it.words && otherId !in shot.nodes && it.bounds.overlaps(whole.bounds)
        }
    }
    val found = LinkedHashMap<Int, String>()
    for (frame in run.frames) {
        for ((id, node) in frame.nodes) {
            if (!node.words || id in found || node.clipped.isEmpty) continue
            val (whole, shot, other) =
                run.after.nodes[id]
                    ?.takeIf { it.bounds.near(node.bounds) }
                    ?.let {
                        Triple(it, run.after, run.before)
                    }
                    ?: run.before.nodes[id]
                        ?.takeIf { it.bounds.near(node.bounds) }
                        ?.let {
                            Triple(it, run.before, run.after)
                        }
                    ?: continue
            if (node.clipped.width < whole.clipped.width - 1f && replaced(id, whole, shot, other)) {
                found[id] =
                    "${node.label} is wiped sideways: at ${frame.name} it is drawn cut to " +
                        "${node.clipped.width.px()} px of its ${whole.clipped.width.px()} px, " +
                        "where it replaces another text in place"
            }
        }
    }
    return found.values.toList()
}

/**
 * The rule of [assertMotion] that no text is drawn over other text: on no frame do two texts whose
 * bounds meet in the text area, one of them away from its place in its image, both show.
 */
private fun crossings(run: Run): List<String> {
    val before = run.before.text ?: return emptyList()
    val after = run.after.text!!
    // Where each text is drawn whole: after the change, or before it for what goes. A text in the
    // same place before and after, unchanged, whose pixels there differ, is not what its images
    // show: something over it changed, as the mini player over a row of the page behind it. It is
    // not judged. Null, for that, is kept too, not worked out again at each meeting.
    val images = HashMap<Int, Drawn?>()
    fun image(id: Int): Drawn? {
        if (id in images) return images[id]
        val was = run.before.nodes[id]
        val now = run.after.nodes[id]
        val covered =
            now != null && now.stays(was) && differingIn(before, after, now.bounds, emptyList()) > 0
        val drawn =
            if (covered) null
            else
                (now?.let { after to it.bounds } ?: was?.let { before to it.bounds })?.let {
                    (pixels, bounds) ->
                    Drawn(pixels, bounds, pixels.commonest(bounds), (now ?: was)!!.scale)
                }
        images[id] = drawn
        return drawn
    }
    val found = mutableListOf<String>()
    for (frame in run.frames) {
        for (meeting in frame.meetings) {
            val meet = meeting.meet
            val a = frame.nodes.getValue(meeting.a)
            val b = frame.nodes.getValue(meeting.b)
            val aImage = image(meeting.a) ?: continue
            val bImage = image(meeting.b) ?: continue
            if (a.bounds.near(aImage.bounds) && b.bounds.near(bImage.bounds)) continue
            // A third text where they meet is judged with each of them in a meeting of its own.
            val thirds =
                frame.meetings
                    .flatMap { listOf(it.a, it.b) }
                    .distinct()
                    .mapNotNull { id ->
                        frame.nodes.getValue(id).clipped.takeIf {
                            id != meeting.a && id != meeting.b && it.overlaps(meet)
                        }
                    }
            val aShows = shown(meeting.pixels, meet, a, aImage, b, bImage, thirds)
            val bShows = shown(meeting.pixels, meet, b, bImage, a, aImage, thirds)
            if (aShows > HIDDEN && bShows > HIDDEN) {
                found +=
                    "${a.label} and ${b.label} are drawn over each other at ${frame.name} " +
                        "(%.2f of the one's ink shows and %.2f of the other's, where they meet at %s)"
                            .format(Locale.ROOT, aShows, bShows, meet.text())
            }
        }
    }
    return found
}

/**
 * The IDs of each two of [nodes] with text in the text area that meet by more than [dp] each way as
 * they are drawn, with where they meet: a text shows nowhere that what it is in cuts it away, as in
 * a room still closed.
 */
private fun meetingTexts(nodes: Map<Int, NodeShot>, dp: Float): List<Triple<Int, Int, Rect>> {
    val texts = nodes.filter { it.value.text }.entries.toList()
    val meetings = mutableListOf<Triple<Int, Int, Rect>>()
    for (i in texts.indices) {
        for (j in i + 1 until texts.size) {
            val meet = texts[i].value.clipped.intersect(texts[j].value.clipped)
            if (meet.width > dp && meet.height > dp)
                meetings += Triple(texts[i].key, texts[j].key, meet)
        }
    }
    return meetings
}

/**
 * A text as it is drawn whole in [pixels], at [bounds], on the colour [back], at the [scale] the
 * graphics layers it is in give it.
 */
private class Drawn(val pixels: Pixels, val bounds: Rect, val back: Int, val scale: Size) {
    /**
     * The column of [pixels] shown at [screenX] on a frame where the text is as [at] is, moved and
     * scaled, as in a page growing as it fades in.
     */
    fun x(screenX: Float, at: NodeShot): Int {
        val by = at.scale.width / scale.width
        return if (by == 1f) (screenX - at.bounds.left + bounds.left - pixels.origin.x).roundToInt()
        else (bounds.left - pixels.origin.x + (screenX - at.bounds.left) / by).roundToInt()
    }

    /** The row of [pixels] shown at [screenY] on a frame where the text is as [at] is, as [x]. */
    fun y(screenY: Float, at: NodeShot): Int {
        val by = at.scale.height / scale.height
        return if (by == 1f) (screenY - at.bounds.top + bounds.top - pixels.origin.y).roundToInt()
        else (bounds.top - pixels.origin.y + (screenY - at.bounds.top) / by).roundToInt()
    }

    /** Whether [pixels] have anything but [back] at ([x], [y]) or the pixels around it. */
    fun inkAround(x: Int, y: Int): Boolean =
        (-1..1).any { dy ->
            (-1..1).any { dx ->
                pixels.contains(x + dx, y + dy) && pixels.at(x + dx, y + dy) != back
            }
        }
}

/**
 * How much of a text's ink shows in [frame] where it meets another, from 0 to 1; 0 where it has too
 * little ink there to judge. The text is as [node] is on the frame and drawn whole in [image]; the
 * other is as [other] is and drawn whole in [otherImage]. Ink is what differs in an image from the
 * colour its text is drawn on there. Judged over the pixels of [meet] where the other's image has
 * no ink, nor the pixels around, which a move by part of a pixel may bring, and outside [thirds],
 * the bounds of other texts there: by how far the frame, where the text's image has ink, stands out
 * from the frame around its glyphs, where its image and the pixels around have none, each channel's
 * middle value there, so that a few pixels of another colour around them, as the page's between a
 * group's items, do not shift it; a pixel that is not the text's ink at that opacity over that
 * colour on every channel, as a logo passing where the text will show, is left out. So a text shows
 * at its opacity, and one that something opaque covers does not show, whatever its colour, as a
 * surface or a pressed state's layer: its glyphs stand out no more from the frame there than their
 * gaps do. Where too few pixels around its glyphs are left, the frame is measured from the colour
 * the text is drawn on in its image.
 */
private fun shown(
    frame: Pixels,
    meet: Rect,
    node: NodeShot,
    image: Drawn,
    other: NodeShot,
    otherImage: Drawn,
    thirds: List<Rect>,
): Float {
    val back = image.back
    // Where the text has ink: the frame's pixel, the telling channel and the ink's depth there.
    val inked = mutableListOf<Ink>()
    val around = List(3) { mutableListOf<Float>() }
    // The pixels of the frame there in the colour the text is drawn on in its image.
    var onBack = 0
    for (y in (meet.top - frame.origin.y).toInt() until (meet.bottom - frame.origin.y).toInt()) {
        for (x in
            (meet.left - frame.origin.x).toInt() until (meet.right - frame.origin.x).toInt()) {
            if (x !in 0 until frame.width || y !in 0 until frame.height) continue
            val screenX = frame.origin.x + x
            val screenY = frame.origin.y + y
            if (thirds.any { it.contains(Offset(screenX, screenY)) }) continue
            val ownX = image.x(screenX, node)
            val ownY = image.y(screenY, node)
            if (!image.pixels.contains(ownX, ownY)) continue
            val ink = image.pixels.at(ownX, ownY)
            val otherX = otherImage.x(screenX, other)
            if (otherImage.inkAround(otherX, otherImage.y(screenY, other))) continue
            val shownAt = frame.argb[y * frame.width + x]
            if (shownAt.near(back, BACK_TOLERANCE)) onBack++
            if (!image.inkAround(ownX, ownY)) {
                for (it in 0..2) around[it] += channel(shownAt, it)
                continue
            }
            inkDepth(ink, back) { channel, depth ->
                inked += Ink(y * frame.width + x, channel, depth, ink)
            }
        }
    }
    if (inked.size < MIN_CROSSING_INK) return 0f
    val reference =
        if (around[0].size >= MIN_CROSSING_INK) {
            DoubleArray(3) { around[it].sorted()[around[it].size / 2].toDouble() }
        } else {
            // A text drawn on a colour of its own, as a button's label, shows only where that
            // colour is drawn: where it is not, as before the button's page has come, the frame
            // there is something else's, as the page before it.
            if (onBack < MIN_CROSSING_INK) return 0f
            DoubleArray(3) { channel(back, it).toDouble() }
        }
    // The text's ink at its opacity over the colour around its glyphs, on every channel: a pixel
    // of another colour, as a logo passing under where the text will show, is not its ink.
    val shows = inked.mapNotNull {
        val shown = frame.argb[it.index]
        val opacity = (channel(shown, it.channel) - reference[it.channel]) / it.depth
        val blends =
            (0..2).all { c ->
                val drawn = reference[c] + opacity * (channel(it.colour, c) - channel(back, c))
                abs(channel(shown, c) - drawn) <= BLEND_TOLERANCE
            }
        opacity.takeIf { blends }
    }
    if (shows.size < MIN_CROSSING_INK) return 0f
    return (shows.sum() / shows.size).toFloat()
}

/** The commonest colour of these pixels within [rect], given on the screen. */
private fun Pixels.commonest(rect: Rect): Int {
    val counts = HashMap<Int, Int>()
    crop(rect).argb.forEach { counts.merge(it, 1, Int::plus) }
    return counts.maxByOrNull { it.value }?.key ?: argb.first()
}

/**
 * Whether each channel of this ARGB colour, alpha too, is within [tolerance] of [other]'s, of 255.
 */
private fun Int.near(other: Int, tolerance: Int): Boolean =
    (0..ALPHA).all { abs(byte(this, it) - byte(other, it)) <= tolerance }

/** Whether these pixels have one at ([x], [y]). */
private fun Pixels.contains(x: Int, y: Int): Boolean = x in 0 until width && y in 0 until height

/**
 * The colour at ([x], [y]), which must be in these pixels ([contains]): a plain Int, not boxed in a
 * nullable one, since the rules read it for each pixel they judge.
 */
private fun Pixels.at(x: Int, y: Int): Int = argb[y * width + x]

/** How many pixels differ between [a] and [b]: all of them if their sizes differ. */
private fun differing(a: Pixels, b: Pixels): Int =
    if (a.width != b.width || a.height != b.height) a.argb.size
    else a.argb.indices.count { a.argb[it] != b.argb[it] }

/**
 * The most common colour where the images before and after the change agree, each pixel compared
 * with the one at the same place on the screen, but for what is left out ([LEFT_OUT]).
 */
private fun background(before: Pixels, after: Pixels): Int {
    val dx = (after.origin.x - before.origin.x).roundToInt()
    val dy = (after.origin.y - before.origin.y).roundToInt()
    val counts = HashMap<Int, Int>()
    for (y in max(0, dy) until min(before.height, after.height + dy)) {
        for (x in max(0, dx) until min(before.width, after.width + dx)) {
            val colour = before.argb[y * before.width + x]
            if (colour != LEFT_OUT && colour == after.argb[(y - dy) * after.width + x - dx]) {
                counts.merge(colour, 1, Int::plus)
            }
        }
    }
    return counts.maxByOrNull { it.value }?.key ?: before.argb.first()
}

/**
 * A pixel of a text's ink on a frame: where, its channel and depth from [inkDepth], and its colour.
 */
private class Ink(val index: Int, val channel: Int, val depth: Float, val colour: Int)

/**
 * Gives [use] the ink of [colour] drawn on [back]: the colour channel in which they differ most,
 * and how far [colour] is from [back] in it, from -1 to 1. Only where that is at least [MIN_DEPTH]
 * is [colour] ink; elsewhere [use] is not called.
 */
private inline fun inkDepth(colour: Int, back: Int, use: (channel: Int, depth: Float) -> Unit) {
    val channel = (0..2).maxBy { abs(channel(colour, it) - channel(back, it)) }
    val depth = channel(colour, channel) - channel(back, channel)
    if (abs(depth) >= MIN_DEPTH) use(channel, depth)
}

/**
 * The [n] commonest colours of these pixels, but for what is left out ([LEFT_OUT]): the first, and
 * after it each that covers at least a tenth of them, as a surface does and a text never does.
 */
private fun Pixels.commonest(n: Int): List<Int> {
    val counts = HashMap<Int, Int>()
    for (colour in argb) if (colour != LEFT_OUT) counts.merge(colour, 1, Int::plus)
    val sorted = counts.entries.sortedByDescending { it.value }.take(n)
    return sorted.filterIndexed { i, it -> i == 0 || it.value * 10 >= argb.size }.map { it.key }
}

/**
 * How many pixels of [page] are ink, as [inkDepth] tells it on the colour [other] has there, where
 * that is one of the [backgrounds]: there a page's ink shows at the page's opacity.
 */
private fun inkCount(page: Pixels, other: Pixels, backgrounds: Set<Int>): Int {
    var count = 0
    for (i in page.argb.indices) {
        val back = other.argb[i]
        if (back in backgrounds) inkDepth(page.argb[i], back) { _, _ -> count++ }
    }
    return count
}

/** The ID of the node of [ids] that takes the most room in [shot], or null. */
private fun largest(ids: Set<Int>, shot: Shot): Int? = ids.maxByOrNull {
    shot.nodes.getValue(it).bounds.let { b -> b.width * b.height }
}

/** Where node [id] is drawn on [frame] against where it is in [home]; in place if absent. */
private fun placement(id: Int?, home: Shot, frame: Shot): Placement {
    val at = id?.let { frame.nodes[it] } ?: return Placement(Rect.Zero, Rect.Zero, 1f, 1f)
    val from = home.nodes.getValue(id)
    return Placement(
        from.bounds,
        at.bounds,
        at.scale.width / from.scale.width,
        at.scale.height / from.scale.height,
    )
}

/**
 * How much the graphics layers this node is in scale it, across and down: the size of its layout
 * node as drawn on the root over its size.
 */
private fun SemanticsNode.scale(): Size {
    val coordinates = layoutInfo.coordinates
    val size = coordinates.size
    if (size.width == 0 || size.height == 0) return Size(1f, 1f)
    val corner = coordinates.localToRoot(Offset(size.width.toFloat(), size.height.toFloat()))
    val origin = coordinates.localToRoot(Offset.Zero)
    // Within a thousandth of 1, as rounding in its places on the root may leave it, it is none.
    fun whole(scale: Float) = if (abs(scale - 1f) < 0.001f) 1f else scale
    return Size(
        whole((corner.x - origin.x) / size.width),
        whole((corner.y - origin.y) / size.height),
    )
}

/**
 * Where a page is drawn on a frame against where it is in its own image, by the bounds of a node of
 * it there, [from], and on the frame, [to], and how much more the graphics layers it is in scale it
 * on the frame, [scaleX] and [scaleY]: moved, as along the shared axis, and scaled, as a page
 * growing as it fades in. Pixels are counted from the same origin in the image and on the frame.
 */
private class Placement(
    private val from: Rect,
    private val to: Rect,
    private val scaleX: Float,
    private val scaleY: Float,
) {
    /** The column on the frame of column [x] of the image, whose pixels start at [origin]. */
    fun x(x: Int, origin: Float): Int = map(x, origin, from.left, to.left, scaleX)

    /** The row on the frame of row [y] of the image, whose pixels start at [origin]. */
    fun y(y: Int, origin: Float): Int = map(y, origin, from.top, to.top, scaleY)

    /** The column of the image that is at column [x] of the frame. */
    fun backX(x: Int, origin: Float): Int = map(x, origin, to.left, from.left, 1f / scaleX)

    /** The row of the image that is at row [y] of the frame. */
    fun backY(y: Int, origin: Float): Int = map(y, origin, to.top, from.top, 1f / scaleY)

    /**
     * Pixel [i] of a line of pixels starting at [origin] on the screen, moved from [start] to [end]
     * and scaled by [scale] about it: by whole pixels where it is not scaled.
     */
    private fun map(i: Int, origin: Float, start: Float, end: Float, scale: Float): Int =
        if (scale == 1f) i + (end - start).roundToInt()
        else (end - origin + (i + 0.5f + origin - start) * scale - 0.5f).roundToInt()
}

/**
 * How much of [page]'s ink shows in [frame], from 0 to 1, with [page] placed by [pageAt] and
 * [other] by [otherAt]: over the pixels where [page] has ink and [other], where it is, has only one
 * of the [backgrounds], on which the ink is judged, or nothing, where it is judged on [background].
 * There a page's ink shows at the page's opacity: by how far the frame stands out from the other's
 * colour there, or from the page's own commonest colour, whichever is less, so that a background of
 * one page that comes or goes at once, as a row's highlight, or fades with it, as a group's items,
 * is not taken for the other's ink. A pixel left out ([LEFT_OUT]) of the page or of the frame is
 * not judged: it is left out where what moves by itself settles, on every shot, so where a page
 * that slides is on a frame, it is no ink of either page.
 */
private fun share(
    page: Pixels,
    pageAt: Placement,
    other: Pixels,
    otherAt: Placement,
    frame: Pixels,
    backgrounds: Set<Int>,
    background: Int,
): Float {
    val own = page.commonest(1).firstOrNull() ?: background
    var total = 0.0
    var count = 0
    for (y in 0 until page.height) {
        val frameY = pageAt.y(y, page.origin.y)
        val otherY = otherAt.backY(frameY, page.origin.y)
        if (frameY !in 0 until frame.height) continue
        for (x in 0 until page.width) {
            val frameX = pageAt.x(x, page.origin.x)
            val otherX = otherAt.backX(frameX, page.origin.x)
            if (frameX !in 0 until frame.width) continue
            val inOther = otherX in 0 until other.width && otherY in 0 until other.height
            val back = if (inOther) other.argb[otherY * other.width + otherX] else background
            if (back !in backgrounds) continue
            val ink = page.argb[y * page.width + x]
            val shown = frame.argb[frameY * frame.width + frameX]
            // What is left out stays where it settles while the pages move: neither page's ink.
            if (ink == LEFT_OUT || shown == LEFT_OUT) continue
            inkDepth(ink, back) { channel, depth ->
                var shows = (channel(shown, channel) - channel(back, channel)) / depth.toDouble()
                if (own != back) {
                    inkDepth(ink, own) { ownChannel, ownDepth ->
                        val onOwn =
                            (channel(shown, ownChannel) - channel(own, ownChannel)) / ownDepth
                        shows = min(shows, onOwn.toDouble())
                    }
                }
                total += shows
                count++
            }
        }
    }
    return if (count == 0) 0f else total.toFloat() / count
}

/** Red, green or blue (0, 1, 2) of an ARGB colour, from 0 to 1. */
private fun channel(argb: Int, which: Int): Float = byte(argb, which) / 255f

/** Red, green, blue or alpha (0, 1, 2, [ALPHA]) of an ARGB colour, from 0 to 255. */
private fun byte(argb: Int, which: Int): Int =
    (argb shr (if (which == ALPHA) 24 else 16 - 8 * which)) and 0xFF

/** The channel [byte] gives for alpha. */
private const val ALPHA = 3

/**
 * How the screen [at] a frame differs from how it settles: nodes in another place, nodes still to
 * come or to go, and pixels of the replaced area.
 */
private fun differences(at: Shot, settled: Shot): List<String> = buildList {
    for ((id, node) in settled.nodes) {
        val now = at.nodes[id]
        when {
            now == null ->
                add("${node.label} is not there yet (it settles at ${node.bounds.text()})")
            !now.bounds.near(node.bounds) ->
                add("${node.label} is at ${now.bounds.text()}, not yet at ${node.bounds.text()}")
        }
    }
    for ((id, node) in at.nodes) {
        if (id !in settled.nodes) add("${node.label} is still there, at ${node.bounds.text()}")
    }
    val pixels = at.pixels
    val final = settled.pixels
    if (pixels != null && final != null) {
        val differing = differing(pixels, final)
        if (differing > 0) add("$differing pixels of the replaced area are not yet as they settle")
    }
}

private fun report(title: String, problems: List<String>) {
    if (problems.isEmpty()) return
    val more = problems.size - MAX_REPORTED
    throw AssertionError(
        "$title:\n" +
            problems.take(MAX_REPORTED).joinToString("\n") { "  $it" } +
            if (more > 0) "\n  and $more more" else "",
    )
}

/** Within half a pixel on every side: bounds that are the same, rounded as layout rounds them. */
private fun Rect.near(other: Rect) =
    abs(left - other.left) <= SAME &&
        abs(top - other.top) <= SAME &&
        abs(right - other.right) <= SAME &&
        abs(bottom - other.bottom) <= SAME

private fun Rect.text() = "(${left.px()}, ${top.px()})-(${right.px()}, ${bottom.px()})"

private fun Float.px() = "%.1f".format(Locale.ROOT, this).removeSuffix(".0")

/** The semantics that make up a node's content, by which the check tells whether it changed. */
private val CONTENT =
    listOf(
        SemanticsProperties.Text,
        SemanticsProperties.EditableText,
        SemanticsProperties.ContentDescription,
        SemanticsProperties.StateDescription,
        SemanticsProperties.ToggleableState,
        SemanticsProperties.Selected,
        SemanticsProperties.Disabled,
        SemanticsProperties.Role,
        SemanticsProperties.ProgressBarRangeInfo,
    )

private val EDGES =
    listOf<Pair<String, (Rect) -> Float>>(
        "left" to { it.left },
        "top" to { it.top },
        "right" to { it.right },
        "bottom" to { it.bottom },
    )

/** A frame of the test clock (TestMonotonicFrameClock, Compose UI test 1.13). */
private const val FRAME_MILLIS = 16L

/**
 * The frame after a change on which Compose gives the animations it starts their start time: the
 * first frame recomposes with the change and launches them, and they then wait for frames of their
 * own (MainTestClock, Compose UI test 1.13). Measured: a snap() given to animateDpAsState lands on
 * the third frame, 48 ms after the change, and with animations removed each change in
 * MotionCheckWithoutAnimationsTest has settled on the third frame and not before.
 */
private const val START_FRAMES = 3L

/** The share of an edge's travel by which it may overshoot or come back, if more than 1 dp. */
private const val OVERSHOOT_SHARE = 0.005f

/** An edge that travels more than this, in dp, may cover at most half of it in one frame. */
private const val JUMP_MIN_DP = 2f

/** Half a pixel, for bounds that are the same. */
private const val SAME = 0.5f

/** At most this share of a page's ink shows while it cannot be read. */
private const val HIDDEN = 0.05f

/** How far, from 0 to 1, a colour channel of ink is at least from the colour it is drawn on. */
private const val MIN_DEPTH = 0.4f

/**
 * How far, from 0 to 1, each channel of a frame's pixel is at most from a text's ink at its opacity
 * over the colour around its glyphs, for the pixel to be that ink.
 */
private const val BLEND_TOLERANCE = 0.1

/**
 * How far, of 255, each channel of another background of a replaced area is at most from the
 * commonest colour, as a group's items and a row's highlight are from the page's colour.
 */
private const val NEAR_BACKGROUND = 26

/** The fewest pixels where only one page has ink by which to judge whether it can be read. */
private const val MIN_INK = 100

/**
 * The fewest pixels of a text's own ink where it meets another by which to judge whether it shows.
 */
private const val MIN_CROSSING_INK = 20

/**
 * How far each channel of a frame's pixel, of 255, is at most from the colour a text is drawn on in
 * its image, to be that colour.
 */
private const val BACK_TOLERANCE = 8

/**
 * How far, of 255, each channel of a pixel, alpha too, may be from the one before or after the
 * change and still be taken for it, for what stays to keep showing, within [EDGE_DP] of the edge of
 * what moves, comes or changes its own content ([smoothingEdges]): a shape that such an edge cuts,
 * as a logo at the edge of a page whose room the mini player takes, has its edge smoothed a little
 * otherwise, by up to 24 at xhdpi. Elsewhere a pixel must be exactly as before or after, since a
 * whole area a little off, as a hover layer, would be within it.
 */
internal const val KEPT_TOLERANCE = 32

/**
 * How near the edge of what moves, comes or changes its own content, in dp, its smoothing of what
 * it cuts is allowed for: a rounded shape it cuts, as a station's logo at the bottom of a page
 * whose room the mini player takes, is drawn again with its whole corner smoothed otherwise, up to
 * 6.5 dp from the edge.
 */
internal const val EDGE_DP = 8f

/**
 * The colour of a pixel left out of the replaced area, where something moves by itself:
 * transparent, which no pixel of an opaque window is.
 */
private const val LEFT_OUT = 0

/** The most problems listed in a failure. */
private const val MAX_REPORTED = 12
