package com.celsoazevedo.radiohz.testing

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.unit.LayoutDirection

/**
 * What a screen reader such as TalkBack gets at each place it stops, in every window, one line per
 * stop in reading order, so that a test can read a screen as a TalkBack user hears it and pin it
 * down (docs/quality.md, accessibility). It reads the unmerged semantics tree, which Compose gives
 * accessibility services node for node, a merging node's own content description moved to a first
 * child of its own (`SemanticsNode.emitFakeNodes`, Compose UI 1.13), so a screen reader joins it to
 * its children's text rather than reading it instead of them.
 *
 * A stop is a node that merges its descendants, as every clickable does, or a node that speaks and
 * has no merging node around it. Its line holds what it says, each part a node's content
 * description or else its text, in tree order, the order of the children Compose gives
 * accessibility services for a merging node; then in square brackets its role, whether it is a
 * heading, and each state as Compose describes it (`selected`, `on`, a state description such as
 * `Playing now`, `busy` for an indeterminate progress, `live` for a live region); then in braces
 * the actions it offers (`click`, `long click: Open the menu`, custom actions by label), and each
 * link in its text by its words (`link: add them to Radio Browser`). A link is not a stop of its
 * own: Compose gives accessibility services a link in a text as a span of the text, not as a node
 * (`isAccessibilityIgnoredLink`, Compose UI 1.13), and TalkBack offers it from the text. A nested
 * node that merges its own descendants, such as a row's heart, is a stop of its own, after the row.
 * Siblings are read in rows, top to bottom, each row from the start side, as Compose orders them
 * for accessibility services. Nodes hidden from accessibility, and what a node that clears its
 * semantics replaces, are not read.
 */
fun ComposeTestRule.screenReaderStops(): List<String> {
    waitForIdle()
    return roots(useUnmergedTree = true).flatMap { stopsUnder(it) }.map { describe(it) }
}

/** The stops under [node], itself included, in reading order. */
private fun stopsUnder(node: SemanticsNode): List<SemanticsNode> {
    if (node.isHidden()) return emptyList()
    if (node.config.isMergingSemanticsOfDescendants) return listOf(node) + nestedStops(node)
    if (node.readChildren().isEmpty()) return if (node.speaks()) listOf(node) else emptyList()
    return node.readChildren().flatMap { stopsUnder(it) }
}

/** The stops inside the merging [node]: its descendants that merge their own. */
private fun nestedStops(node: SemanticsNode): List<SemanticsNode> =
    node.readChildren().flatMap { child ->
        when {
            child.isHidden() -> emptyList()
            child.config.isMergingSemanticsOfDescendants -> stopsUnder(child)
            else -> nestedStops(child)
        }
    }

/**
 * [node] and the descendants merged into it, in tree order, the order of the children Compose gives
 * accessibility services for a merging node.
 */
private fun mergedParts(node: SemanticsNode): List<SemanticsNode> =
    listOf(node) +
        node.readChildren(inReadingOrder = false).flatMap { child ->
            if (child.isHidden() || child.config.isMergingSemanticsOfDescendants) emptyList()
            else mergedParts(child)
        }

private fun describe(stop: SemanticsNode): String {
    val parts = mergedParts(stop)
    val words = parts.mapNotNull { it.says() }
    val states = listOfNotNull(stop.role()) + parts.flatMap { it.states() }
    val actions = buildList {
        stop.config.getOrNull(SemanticsActions.OnClick)?.let {
            add(it.label?.let { label -> "click: $label" } ?: "click")
        }
        stop.config.getOrNull(SemanticsActions.OnLongClick)?.let {
            add(it.label?.let { label -> "long click: $label" } ?: "long click")
        }
        stop.config.getOrNull(SemanticsActions.CustomActions)?.forEach { add(it.label) }
        parts.forEach { part -> part.linkWords().forEach { add("link: $it") } }
    }
    return buildString {
        append(words.joinToString(", "))
        if (states.isNotEmpty()) append(states.joinToString(", ", prefix = " [", postfix = "]"))
        if (actions.isNotEmpty()) append(actions.joinToString(", ", prefix = " {", postfix = "}"))
    }
}

/** What this node itself says: its content description, which replaces its text, or its text. */
private fun SemanticsNode.says(): String? {
    val description = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    val text = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    return (description.ifEmpty { text }).joinToString(", ").ifEmpty { null }
}

/** The words of each link in this node's text, in order. */
private fun SemanticsNode.linkWords(): List<String> =
    config.getOrNull(SemanticsProperties.Text).orEmpty().flatMap { text ->
        text.getLinkAnnotations(0, text.length).map { text.text.substring(it.start, it.end) }
    }

/**
 * Whether this node is a heading, and the state Compose describes for it: its state description,
 * else "on" or "off" for a switch, else "selected" or "not selected" for anything but a tab, else
 * "checked" or "not checked" for what can be checked, else its progress
 * (`getInfoStateDescriptionOrNull`, Compose UI 1.13); and a live region.
 */
private fun SemanticsNode.states(): List<String> = buildList {
    val role = config.getOrNull(SemanticsProperties.Role)
    val toggle = config.getOrNull(SemanticsProperties.ToggleableState)
    val selected = config.getOrNull(SemanticsProperties.Selected)
    val progress = config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)
    if (config.contains(SemanticsProperties.Heading)) add("heading")
    val state =
        config.getOrNull(SemanticsProperties.StateDescription)
            ?: if (role == Role.Switch && toggle != null) {
                if (toggle == ToggleableState.On) "on" else "off"
            } else if (selected != null) {
                if (selected) "selected" else "not selected"
            } else if (toggle != null) {
                if (toggle == ToggleableState.On) "checked" else "not checked"
            } else if (progress != null) {
                if (progress == ProgressBarRangeInfo.Indeterminate) "busy" else "progress"
            } else {
                null
            }
    state?.let { add(it) }
    config.getOrNull(SemanticsProperties.LiveRegion)?.let {
        add(if (it == LiveRegionMode.Assertive) "live, assertive" else "live")
    }
}

/** The role of this node, in words: "button", "radio button". */
private fun SemanticsNode.role(): String? =
    config
        .getOrNull(SemanticsProperties.Role)
        ?.toString()
        ?.replace(Regex("([a-z])([A-Z])"), "$1 $2")
        ?.lowercase()

/** Whether this node, outside any merging node, gives a screen reader something to say. */
private fun SemanticsNode.speaks(): Boolean =
    says() != null || role() != null || states().isNotEmpty()

/**
 * The children a screen reader reads: none under a node that clears its semantics, and no link in a
 * text, which accessibility services get as a span of the text instead
 * (`isAccessibilityIgnoredLink`, Compose UI 1.13). In tree order, or [inReadingOrder], as Compose
 * orders them for moving from one stop to the next: taken from the top, each joins the first row
 * whose span from top to bottom it overlaps, which then shrinks to the overlap, or starts a row of
 * its own; each row is read from the start side (`sortByGeometryGroupings`, Compose UI 1.13).
 */
private fun SemanticsNode.readChildren(inReadingOrder: Boolean = true): List<SemanticsNode> {
    if (config.isClearingSemantics) return emptyList()
    val published = children.filterNot { it.config.contains(SemanticsProperties.LinkTestMarker) }
    if (!inReadingOrder) return published
    val rows = mutableListOf<Pair<ClosedFloatingPointRange<Float>, MutableList<SemanticsNode>>>()
    published
        .sortedBy { it.boundsInRoot.top }
        .forEach { child ->
            val (top, bottom) = child.boundsInRoot.let { it.top to it.bottom }
            val index = rows.indexOfFirst { (span, _) ->
                top < bottom &&
                    span.start < span.endInclusive &&
                    maxOf(top, span.start) < minOf(bottom, span.endInclusive)
            }
            if (index < 0) {
                rows += (top..bottom) to mutableListOf(child)
            } else {
                val (span, row) = rows[index]
                rows[index] = maxOf(top, span.start)..minOf(bottom, span.endInclusive) to row
                row += child
            }
        }
    return rows.flatMap { (_, row) ->
        if (row.first().layoutInfo.layoutDirection == LayoutDirection.Rtl) {
            row.sortedByDescending { it.boundsInRoot.right }
        } else {
            row.sortedBy { it.boundsInRoot.left }
        }
    }
}

private fun SemanticsNode.isHidden(): Boolean =
    config.contains(SemanticsProperties.HideFromAccessibility)
