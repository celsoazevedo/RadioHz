package com.celsoazevedo.radiohz.testing

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityRecord
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows.shadowOf

/** More than the 100 ms Compose waits between batches of accessibility events. */
private const val EVENT_INTERVAL = 500L

private fun accessibility(): AccessibilityManager =
    ApplicationProvider.getApplicationContext<Context>()
        .getSystemService(AccessibilityManager::class.java)

/**
 * Turns on a screen reader, as TalkBack does: accessibility with touch exploration and a service,
 * so that Compose sends its events. Call it before showing anything.
 */
fun screenReaderOn() {
    val manager = shadowOf(accessibility())
    manager.setEnabled(true)
    manager.setTouchExplorationEnabled(true)
    manager.setEnabledAccessibilityServiceList(listOf(AccessibilityServiceInfo()))
}

/**
 * What a screen reader announces while [change] is made, with [screenReaderOn]: for each content
 * change sent from a live region, the texts that node and those under it hold, each by its content
 * description or else its text. TalkBack announces a content change only when the node the event
 * comes from is a live region, and reads what that node holds (TalkBack's
 * `EventTypeWindowContentChangedFeedbackRule`). Compose sends its events at most every 100 ms.
 */
fun ComposeTestRule.announcedWhile(change: () -> Unit): List<List<String>> {
    settle()
    val before = shadowOf(accessibility()).sentAccessibilityEvents.size
    change()
    settle()
    // One for each window, as a sheet has its own; a node's ID is of one window alone.
    val providers =
        onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().map {
            checkNotNull((it.root as ViewRootForTest).view.accessibilityNodeProvider)
        }
    // The source's virtual view ID is the upper 32 bits of its node ID, which is hidden.
    val sourceId = AccessibilityRecord::class.java.getMethod("getSourceNodeId")
    return shadowOf(accessibility())
        .sentAccessibilityEvents
        .drop(before)
        .filter { it.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED }
        .map { ((sourceId.invoke(it) as Long) shr 32).toInt() }
        .distinct()
        .filter { id ->
            providers.any { (it.createAccessibilityNodeInfo(id)?.liveRegion ?: 0) != 0 }
        }
        .map { id -> texts(semanticsNode(id)) }
}

private fun ComposeTestRule.settle() {
    waitForIdle()
    mainClock.advanceTimeBy(EVENT_INTERVAL)
    waitForIdle()
}

/**
 * The texts of [node] and its placed descendants, each by its description or else its text. A node
 * laid out and not placed, as a room kept for content, is never given to accessibility services
 * (Compose's SemanticsOwner leaves it out), so it is not read.
 */
private fun texts(node: SemanticsNode): List<String> =
    listOfNotNull(
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(", ")
            ?: node.config.getOrNull(SemanticsProperties.Text)?.joinToString(", "),
    ) + node.children.filter { it.layoutInfo.isPlaced }.flatMap { texts(it) }

private fun ComposeTestRule.semanticsNode(id: Int): SemanticsNode =
    onAllNodes(SemanticsMatcher("id $id") { it.id == id }, useUnmergedTree = true)
        .fetchSemanticsNodes()
        .single()
