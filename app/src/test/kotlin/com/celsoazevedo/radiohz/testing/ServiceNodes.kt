package com.celsoazevedo.radiohz.testing

import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import org.junit.Assert.assertTrue

private fun SemanticsNode.provider() =
    checkNotNull((root as ViewRootForTest).view.accessibilityNodeProvider)

/** The node info an accessibility service gets for this node, fresh. */
fun SemanticsNode.serviceInfo(): AccessibilityNodeInfo =
    checkNotNull(provider().createAccessibilityNodeInfo(id))

/** The node info an accessibility service gets for this node, fresh. */
fun SemanticsNodeInteraction.serviceInfo(): AccessibilityNodeInfo =
    fetchSemanticsNode().serviceInfo()

/**
 * The node infos of this node's children, as a service walks them. `getChildId` is hidden; its
 * upper 32 bits are the child's virtual view ID, Compose's semantics ID (`AccessibilityNodeInfo
 * .getVirtualDescendantId`).
 */
fun SemanticsNode.serviceChildren(): List<AccessibilityNodeInfo> {
    val parent = serviceInfo()
    val childId = AccessibilityNodeInfo::class.java.getMethod("getChildId", Int::class.java)
    return (0 until parent.childCount).map { index ->
        val id = ((childId.invoke(parent, index) as Long) shr 32).toInt()
        checkNotNull(provider().createAccessibilityNodeInfo(id))
    }
}

/**
 * The class a service gets for what this merging node is. Compose gives a merging node's role to a
 * last child of its own, so that services read it after the node's text (`SemanticsNode
 * .emitFakeNodes` and `populateAccessibilityNodeInfoProperties` in
 * AndroidComposeViewAccessibilityDelegateCompat, Compose UI 1.13): a radio button's class, or for a
 * switch the role description "Switch".
 */
fun SemanticsNode.serviceRole(): String {
    val role = serviceChildren().last()
    return AccessibilityNodeInfoCompat.wrap(role).roleDescription?.toString()
        ?: role.className.toString()
}

/**
 * Which of Expand and Collapse this node offers services: Expand while what it opens is closed,
 * Collapse while it is open. TalkBack reads a node that can expand as collapsed, and one that can
 * collapse as expanded.
 */
fun SemanticsNodeInteraction.menuActions(): List<Int> =
    serviceInfo()
        .actionList
        .map { it.id }
        .filter { it == ACTION_EXPAND.id || it == ACTION_COLLAPSE.id }

/** Performs the accessibility [action] on [node], as a service does, and checks it was done. */
fun ComposeTestRule.performServiceAction(node: SemanticsNodeInteraction, action: Int) {
    val semantics = node.fetchSemanticsNode()
    var done = false
    runOnUiThread { done = semantics.provider().performAction(semantics.id, action, null) }
    waitForIdle()
    assertTrue("action $action", done)
}

/** The extra in which Compose gives tests the node a screen reader reads after a node. */
private const val TRAVERSAL_BEFORE =
    "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"

/**
 * The nodes of the first window in the order a screen reader goes through them, with
 * [screenReaderOn]: the order Compose gives services as "traversal before" hints, which it also
 * puts in each node's extras for tests (`setTraversalValues` in
 * AndroidComposeViewAccessibilityDelegateCompat, Compose UI 1.13). Only nodes a screen reader stops
 * at are kept.
 */
fun ComposeTestRule.serviceReadingOrder(): List<SemanticsNode> {
    waitForIdle()
    val nodes = descendants(roots(useUnmergedTree = true).first()).drop(1).associateBy { it.id }
    val infos = nodes.mapValues { (_, node) ->
        node.provider().createAccessibilityNodeInfo(node.id)
    }
    val next =
        infos
            .mapNotNull { (id, info) ->
                info?.extras?.getInt(TRAVERSAL_BEFORE, -1)?.takeIf { it != -1 }?.let { id to it }
            }
            .toMap()
    val order = mutableListOf<Int>()
    var at = next.keys.firstOrNull { it !in next.values }
    while (at != null && at !in order) {
        order += at
        at = next[at]
    }
    order += nodes.keys.filter { it !in order }
    return order
        .filter { id ->
            infos[id]?.let { it.isVisibleToUser && it.isScreenReaderFocusable } == true
        }
        .map { nodes.getValue(it) }
}
