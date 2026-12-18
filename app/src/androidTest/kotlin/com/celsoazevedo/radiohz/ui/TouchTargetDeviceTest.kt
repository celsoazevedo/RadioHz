package com.celsoazevedo.radiohz.ui

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.celsoazevedo.radiohz.R
import kotlin.math.roundToInt
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What a touch target is, measured where it counts (docs/testing.md, the app's own accessibility
 * assertions). The bounds an accessibility service receives are read through UiAutomation, which is
 * one, and the Accessibility Test Framework checks the screen through Compose's own checks. Compose
 * reports a clickable's touch bounds, which reach the minimum touch target
 * (ViewConfiguration.minimumTouchTargetSize, 48 dp) around a smaller layout, less any part a later
 * sibling's touch bounds take or the window clips. So Material's controls, which keep 48 dp of
 * layout around what they draw, pass when used directly, and small controls crowded together fail.
 */
@RunWith(AndroidJUnit4::class)
class TouchTargetDeviceTest {
    @Before
    fun needsTheChecks() {
        assumeTrue("Compose's accessibility checks need API 34", Build.VERSION.SDK_INT >= 34)
    }

    @Test
    fun materialControlsUsedDirectlyGiveAccessibility48DpAndPassTheChecks() =
        runAndroidComposeUiTest(ComponentActivity::class.java) {
            show {
                Column {
                    IconButton(onClick = {}) {
                        Icon(painterResource(R.drawable.ic_share), contentDescription = ICON_BUTTON)
                    }
                    FilterChip(selected = false, onClick = {}, label = { Text(CHIP) })
                    TextButton(onClick = {}) { Text(TEXT_BUTTON) }
                    Box(Modifier.padding(24.dp)) { SmallClickable(SMALL) }
                }
            }

            listOf(ICON_BUTTON, CHIP, TEXT_BUTTON, SMALL).forEach { label ->
                val (width, height) = sizeSeenByAccessibility(label)
                assertTrue("$label: $width x $height dp", width >= 48 && height >= 48)
            }
            enableAccessibilityChecks()
            onRoot().tryPerformAccessibilityChecks()
        }

    @Test
    fun crowdedSmallClickablesGiveAccessibilityLessAndFailTheChecks() =
        runAndroidComposeUiTest(ComponentActivity::class.java) {
            show {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(48.dp),
                ) {
                    SmallClickable(SMALL)
                    SmallClickable(OTHER_SMALL)
                }
            }

            val (width, _) = sizeSeenByAccessibility(SMALL)
            assertTrue("$SMALL: $width dp wide", width < 48)
            enableAccessibilityChecks()
            assertThrows(Throwable::class.java) { onRoot().tryPerformAccessibilityChecks() }
        }

    private fun AndroidComposeUiTest<ComponentActivity>.show(content: @Composable () -> Unit) {
        setContent { MaterialTheme { Surface { content() } } }
        waitForIdle()
    }

    @Composable
    private fun SmallClickable(label: String) {
        Box(Modifier.size(24.dp).semantics { contentDescription = label }.clickable {})
    }

    /**
     * The size in dp, rounded as the framework's check rounds, of the bounds UiAutomation receives
     * for the clickable node labelled [label].
     */
    private fun AndroidComposeUiTest<ComponentActivity>.sizeSeenByAccessibility(
        label: String,
    ): Pair<Int, Int> {
        val node = clickableInActiveWindow(label)
        val bounds = Rect().also(node::getBoundsInScreen)
        val density = checkNotNull(activity).resources.displayMetrics.density
        return (bounds.width() / density).roundToInt() to (bounds.height() / density).roundToInt()
    }

    /**
     * The clickable node labelled [label] in the active window, as UiAutomation receives it. The
     * activity's window becomes the active one some time after its content is drawn, and until then
     * the active window is another, or none: so this waits, up to [WINDOW_TIMEOUT_MS], until the
     * active window holds the node.
     */
    private fun clickableInActiveWindow(label: String): AccessibilityNodeInfo {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val end = System.currentTimeMillis() + WINDOW_TIMEOUT_MS
        while (true) {
            automation.rootInActiveWindow?.let { root ->
                findClickable(root, label)?.let {
                    return it
                }
            }
            check(System.currentTimeMillis() < end) {
                "No clickable node labelled $label in the active window"
            }
            Thread.sleep(50)
        }
    }

    /**
     * The clickable node labelled [label]. Compose gives a merged node's texts and descriptions to
     * child nodes, so the label may be on the node or on a child that is not clickable itself.
     */
    private fun findClickable(node: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? {
        if (node.isClickable && isLabelled(node, label)) return node
        return children(node).firstNotNullOfOrNull { findClickable(it, label) }
    }

    private fun isLabelled(node: AccessibilityNodeInfo, label: String): Boolean =
        node.text?.toString() == label ||
            node.contentDescription?.toString() == label ||
            children(node).any { !it.isClickable && isLabelled(it, label) }

    private fun children(node: AccessibilityNodeInfo) =
        (0 until node.childCount).mapNotNull { node.getChild(it) }

    private companion object {
        const val WINDOW_TIMEOUT_MS = 10_000L

        // Test-only labels; the hard-coded text rule covers main code only.
        const val ICON_BUTTON = "Share"
        const val CHIP = "Jazz"
        const val TEXT_BUTTON = "Retry"
        const val SMALL = "Small"
        const val OTHER_SMALL = "Other"
    }
}
