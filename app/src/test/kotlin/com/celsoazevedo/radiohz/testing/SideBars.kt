package com.celsoazevedo.radiohz.testing

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * A phone held sideways with three-button navigation: the status bar at the top, the navigation bar
 * at one side, at the left with [navigationBarLeft] and at the right otherwise, as the phone is
 * turned one way or the other, and the camera's display cut-out at the other side.
 */
data class SidewaysBars(
    val navigationBarLeft: Boolean,
    val statusBar: Dp = 24.dp,
    val navigationBar: Dp = 48.dp,
    val cutout: Dp = 32.dp,
) {
    /** The width at the left that the app must keep clear of. */
    val left: Dp
        get() = if (navigationBarLeft) navigationBar else cutout

    /** The width at the right that the app must keep clear of. */
    val right: Dp
        get() = if (navigationBarLeft) cutout else navigationBar
}

/**
 * Sets [content] in [this] rule's window and lays [bars] over the window, as Android gives them to
 * an app that draws edge to edge. The bars hold while the test runs, as with [setContentUnder] for
 * [SystemBars]. A window that opens later, such as a sheet's, gets them from [layOverEveryWindow].
 */
fun ComposeContentTestRule.setContentUnder(bars: SidewaysBars, content: @Composable () -> Unit) {
    setContent(content)
    layOverEveryWindow(bars)
}

/**
 * Lays [bars] over every window [this] rule shows, the page's and any sheet's or dialog's over it,
 * as Android gives them to each window that draws edge to edge. Robolectric gives a window none.
 */
fun ComposeTestRule.layOverEveryWindow(bars: SidewaysBars) {
    waitForIdle()
    val px = { dp: Dp -> with(density) { dp.roundToPx() } }
    val navigation = px(bars.navigationBar)
    val cutout = px(bars.cutout)
    val insets =
        WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(bars.statusBar), 0, 0))
            .setInsets(
                WindowInsetsCompat.Type.navigationBars(),
                if (bars.navigationBarLeft) Insets.of(navigation, 0, 0, 0)
                else Insets.of(0, 0, navigation, 0),
            )
            .setInsets(
                WindowInsetsCompat.Type.displayCutout(),
                if (bars.navigationBarLeft) Insets.of(0, 0, cutout, 0)
                else Insets.of(cutout, 0, 0, 0),
            )
            .setVisible(WindowInsetsCompat.Type.systemBars(), true)
            .build()
    val views = roots().map { (it.root as ViewRootForTest).view }
    runOnUiThread { views.forEach { ViewCompat.dispatchApplyWindowInsets(it, insets) } }
    waitForIdle()
}

/**
 * The parts of each window that [bars] cover at its sides and that something the user reads or
 * touches lies in, in part: each node with a text, a description or an action, as it shows after
 * every clip above it, so that a list's or a pager's content outside its bounds is not counted.
 * Every window is checked against its own bounds, the page's and a sheet's or dialog's over it; a
 * node as large as its window, as a sheet's scrim that closes it when tapped, is meant to lie under
 * the bars. Each is named, with its bounds and the side it runs into. Empty when all keep clear.
 */
fun ComposeTestRule.underTheSides(bars: SidewaysBars): List<String> {
    waitForIdle()
    return roots().flatMap { root ->
        val window = root.boundsInRoot
        val left = window.left + with(density) { bars.left.toPx() }
        val right = window.right - with(density) { bars.right.toPx() }
        generateSequence(listOf(root)) { level -> level.flatMap { it.children }.ifEmpty { null } }
            .flatten()
            .filter { it.readOrTouched() && it.boundsInRoot.shows() && it.boundsInRoot != window }
            .mapNotNull { node ->
                val bounds = node.boundsInRoot
                when {
                    bounds.left < left - TOLERANCE -> "${node.name()} at $bounds, left of x = $left"
                    bounds.right > right + TOLERANCE ->
                        "${node.name()} at $bounds, right of x = $right"
                    else -> null
                }
            }
            .toList()
    }
}

/** The root of each window [this] rule shows. */
private fun ComposeTestRule.roots(): List<SemanticsNode> =
    onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()

private fun SemanticsNode.readOrTouched(): Boolean =
    config.contains(SemanticsProperties.Text) ||
        config.contains(SemanticsProperties.ContentDescription) ||
        config.contains(SemanticsActions.OnClick) ||
        config.contains(SemanticsActions.SetText)

private fun Rect.shows() = width > TOLERANCE && height > TOLERANCE

private fun SemanticsNode.name(): String =
    config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
        ?: config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
        ?: "node $id"

/** Half a pixel: bounds are worked out in floats. */
private const val TOLERANCE = 0.5f
