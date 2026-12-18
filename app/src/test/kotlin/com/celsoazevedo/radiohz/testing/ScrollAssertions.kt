package com.celsoazevedo.radiohz.testing

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * The system bars over a window: the status bar's height at the top, the navigation bar's below.
 */
data class SystemBars(val statusBar: Dp, val navigationBar: Dp)

/**
 * A phone's system bars, as on Android 16 with three-button navigation. Robolectric gives a window
 * none of its own.
 */
val PHONE_SYSTEM_BARS = SystemBars(statusBar = 24.dp, navigationBar = 48.dp)

/**
 * Runs [change], which takes the list or grid that [list] matches back to its top, as a tab tapped
 * while its first page shows does, and holds it frame by frame with the clock stopped
 * (docs/design-system.md, the changes): the list's position, as it tells accessibility services,
 * never goes down by more than 1 dp, as the motion check allows a spring's overshoot; it is not at
 * the top on the first frame, but moves there over frames; it is at the top on the first frame at
 * or after [limitMillis], counted, as the motion check counts, from the third frame after the
 * change; and nothing outside the list's bounds differs by a pixel from before, on any frame. The
 * motion check cannot hold such a scroll: a row the list's edge cuts leaves the semantics tree as
 * it passes the edge, and its last frames look like a jump.
 */
fun ComposeContentTestRule.assertScrollsToTheTop(
    list: SemanticsMatcher,
    limitMillis: Long,
    change: () -> Unit,
) {
    waitForIdle()
    val node = { onNode(list).fetchSemanticsNode() }
    val bounds = node().boundsInRoot
    val start = node().range().value()
    if (start <= 0f) throw AssertionError("The list is at its top already: scroll it first.")
    val before = onRoot().captureToImage().toPixelMap()
    val outside = { x: Int, y: Int ->
        x < bounds.left || x >= bounds.right || y < bounds.top || y >= bounds.bottom
    }
    val problems = mutableListOf<String>()
    val atLimit = limitMillis + 3 * 16
    val overshoot = density.density
    var last = start
    var elapsed = 0L
    mainClock.autoAdvance = false
    try {
        change()
        while (elapsed < atLimit) {
            mainClock.advanceTimeByFrame()
            elapsed += 16
            waitForIdle()
            val now = node().range().value()
            if (now > last + overshoot) {
                problems += "At $elapsed ms it went down, from $last to $now"
            }
            if (elapsed == 16L && now == 0f) problems += "At the top on the first frame: no motion"
            last = now
            val pixels = onRoot().captureToImage().toPixelMap()
            val moved =
                (0 until before.height).firstNotNullOfOrNull { y ->
                    (0 until before.width)
                        .firstOrNull { x ->
                            outside(x, y) && pixels[x, y] != before[x, y]
                        }
                        ?.let { x -> x to y }
                }
            if (moved != null) problems += "At $elapsed ms the pixel at $moved outside it changed"
        }
    } finally {
        mainClock.autoAdvance = true
    }
    if (last != 0f) problems += "Not at its top at $elapsed ms, but at $last"
    if (problems.isNotEmpty()) {
        throw AssertionError(
            "The list did not scroll to its top steadily:\n" + problems.joinToString("\n"),
        )
    }
}

/** A list or grid that shows its very top: it tells accessibility services it is scrolled 0. */
fun isScrolledToTheTop(): SemanticsMatcher =
    SemanticsMatcher("scrolled to the top") {
        it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.value?.invoke() == 0f
    }

/**
 * Sets [content] in [this] rule's window and lays [bars] over the window, as Android gives them to
 * an app that draws edge to edge: the app's Compose view receives them as its window insets. The
 * bars hold while the test runs, since nothing asks Robolectric to apply its own (none) again.
 */
fun ComposeContentTestRule.setContentUnder(bars: SystemBars, content: @Composable () -> Unit) {
    setContent(content)
    waitForIdle()
    val view = (onRoot().fetchSemanticsNode().root as ViewRootForTest).view
    val top = with(density) { bars.statusBar.roundToPx() }
    val bottom = with(density) { bars.navigationBar.roundToPx() }
    val insets =
        WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, top, 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, bottom))
            .setVisible(WindowInsetsCompat.Type.systemBars(), true)
            .build()
    runOnUiThread { ViewCompat.dispatchApplyWindowInsets(view, insets) }
    waitForIdle()
}

/**
 * Scrolls each list of the page that [page] matches and checks that its content is drawn only where
 * the page leaves room for it (docs/design-system.md, pages). A list is a node that scrolls
 * vertically, outermost on the page, that has more than it shows; the page must have one. For each:
 * 1. scrolled down by half its height, nothing of its content is drawn in the area of the page's
 *    header or of the status bar: above the lowest of the page's nodes that do not scroll and stand
 *    over the list's first item, as they are drawn once the list has scrolled, so that a header
 *    that scrolls away with the list, as the filters' chips over Stations' search results do, is
 *    not counted once gone; or above [bars]' status bar;
 * 2. scrolled to its end, its last item is whole, not cut by the list's edge; nothing outside the
 *    list, such as the mini player or the bottom bar, lies over it; and it is above [bars]'
 *    navigation bar. A last item taller than its room, the list's height less the space the list
 *    keeps under it at its end, cannot be whole: its end shows, and nothing outside the list lies
 *    over what shows of it.
 *
 * "Drawn" is where a node's bounds show after every clip above it, so it sees what a list clips and
 * what it lets show beyond its edge. It sees the nodes of the semantics tree: a row, a text, a
 * button, an image with a label; not a divider or a background drawn by a node with no semantics.
 */
fun ComposeTestRule.assertScrollsClear(
    page: SemanticsMatcher = isRoot(),
    bars: SystemBars = SystemBars(0.dp, 0.dp),
) {
    waitForIdle()
    val lists = scrollingLists(onNode(page, useUnmergedTree = true).fetchSemanticsNode())
    if (lists.isEmpty()) {
        throw AssertionError("Nothing on the page scrolls: give it enough rows to scroll.")
    }
    val problems = lists.flatMap { checkList(page, it, bars) }
    if (problems.isNotEmpty()) {
        throw AssertionError(
            "Content drawn where it should not be:\n" + problems.joinToString("\n"),
        )
    }
}

/** The page's outermost vertically scrolling nodes that have more than they show, by ID. */
private fun scrollingLists(page: SemanticsNode): List<Int> =
    descendants(page)
        .filter {
            it.isVerticalList() &&
                generateSequence(it.parent) { p -> p.parent }
                    .none { p -> p.isVerticalList() && p.isUnder(page) }
        }
        .filter { it.range().maxValue() > it.range().value() }
        .map { it.id }

private fun SemanticsNode.isVerticalList() =
    config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null &&
        config.getOrNull(SemanticsActions.ScrollBy) != null

private fun SemanticsNode.range(): ScrollAxisRange =
    config[SemanticsProperties.VerticalScrollAxisRange]

private fun SemanticsNode.isUnder(ancestor: SemanticsNode): Boolean =
    generateSequence(this) { it.parent }.any { it.id == ancestor.id }

private fun ComposeTestRule.checkList(
    page: SemanticsMatcher,
    id: Int,
    bars: SystemBars,
): List<String> {
    val problems = mutableListOf<String>()
    val node = { onNode(SemanticsMatcher("node $id") { it.id == id }, useUnmergedTree = true) }
    val scrollBy = { by: Float ->
        val action = node().fetchSemanticsNode().config[SemanticsActions.ScrollBy].action!!
        runOnUiThread { action(0f, by) }
        waitForIdle()
    }
    // From the start, where the first item stands right under what stays above the list.
    repeat(MAX_SCROLLS) { if (node().fetchSemanticsNode().range().value() > 0f) scrollBy(-1e6f) }

    val list = node().fetchSemanticsNode()
    val pageNode = onNode(page, useUnmergedTree = true).fetchSemanticsNode()
    val root = onRoot(useUnmergedTree = true).fetchSemanticsNode()
    val rootBounds = root.boundsInRoot
    val statusBar = with(density) { bars.statusBar.toPx() }
    val navigationBar = with(density) { bars.navigationBar.toPx() }
    val name = "the list ${list.label()} at ${list.boundsInRoot}"

    val firstTop = content(list).minOfOrNull { it.layout().top } ?: list.boundsInRoot.top
    val headerIds =
        descendants(pageNode)
            .filter { !it.isUnder(list) && !list.isUnder(it) && it.boundsInRoot.isDrawn() }
            .filter { it.boundsInRoot.overlapsSideways(list.boundsInRoot) }
            .filter { it.boundsInRoot.bottom <= firstTop + TOLERANCE }
            .map { it.id }
            .toSet()

    // Down by half the list's height, as a finger drags it.
    scrollBy(list.boundsInRoot.height / 2)
    val header =
        descendants(onNode(page, useUnmergedTree = true).fetchSemanticsNode()).filter {
            it.id in headerIds && it.boundsInRoot.isDrawn()
        }
    val headerBottom =
        maxOf(rootBounds.top + statusBar, header.maxOfOrNull { it.boundsInRoot.bottom } ?: 0f)
    content(node().fetchSemanticsNode())
        .filter { it.boundsInRoot.top < headerBottom - TOLERANCE }
        .take(MAX_REPORTED)
        .forEach {
            problems +=
                "  Scrolled down, ${it.label()} is drawn at ${it.boundsInRoot}, in the header or " +
                    "the status bar, which end at y = $headerBottom ($name)"
        }

    // To the end, loading more as a paged list does.
    repeat(MAX_SCROLLS) {
        val range = node().fetchSemanticsNode().range()
        if (range.value() < range.maxValue()) scrollBy(1e6f)
    }
    val end = node().fetchSemanticsNode()
    val last = content(end).maxByOrNull { it.layout().bottom } ?: return problems
    val shown = last.boundsInRoot
    val layout = last.layout()
    // At its end a list holds its last item above the space it keeps under it, its end padding,
    // so the item's room is the list's height less that space. An item taller than its room
    // cannot show whole: at the end, its own end shows, and what shows of it is judged, not its
    // start, which the list clips as scrolling leaves it.
    val endSpace = (end.boundsInRoot.bottom - layout.bottom).coerceAtLeast(0f)
    val taller = layout.height > end.boundsInRoot.height - endSpace + TOLERANCE
    val endCut = shown.bottom < layout.bottom - TOLERANCE
    when {
        taller && endCut ->
            problems +=
                "  At the end, the last item, ${last.label()}, is taller than its room in the " +
                    "list and its end does not show: $layout shows as $shown ($name)"
        !taller && (endCut || shown.top > layout.top + TOLERANCE) ->
            problems +=
                "  At the end, the last item, ${last.label()}, is not whole: $layout shows as " +
                    "$shown ($name)"
    }
    val judged = if (taller) shown else layout
    val covering =
        descendants(root).filter {
            !it.isUnder(end) &&
                !end.isUnder(it) &&
                it.boundsInRoot.overlaps(judged.deflate(TOLERANCE))
        }
    val navigationBarTop = rootBounds.bottom - navigationBar
    if (covering.isNotEmpty() || layout.bottom > navigationBarTop + TOLERANCE) {
        val under = covering.joinToString { it.label() }.ifEmpty { "the navigation bar" }
        problems +=
            "  At the end, the last item, ${last.label()}, at $judged, is under $under ($name)"
    }
    return problems
}

/** The nodes inside [list] that are placed and drawn, whole or in part. */
private fun content(list: SemanticsNode): List<SemanticsNode> =
    descendants(list).filter {
        it.id != list.id && it.layoutInfo.isPlaced && it.boundsInRoot.isDrawn()
    }

/** The node's bounds before any clip, in root coordinates. */
private fun SemanticsNode.layout(): Rect = Rect(positionInRoot, size.toSize())

private fun Rect.isDrawn() = width > 0f && height > 0f

private fun Rect.overlapsSideways(other: Rect) = left < other.right && right > other.left

/** The node's ID and the first of the text and labels in it, to name it in a report. */
private fun SemanticsNode.label(): String {
    val words =
        descendants(this).flatMap {
            it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } +
                it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        }
    return "node $id (\"${words.joinToString(" ").take(40)}\")"
}

/** Half a pixel, for bounds that meet. */
private const val TOLERANCE = 0.5f

/** Enough scrolls to reach either end of the longest list a test shows. */
private const val MAX_SCROLLS = 50

/** The most nodes reported drawn under the header, per list. */
private const val MAX_REPORTED = 3
