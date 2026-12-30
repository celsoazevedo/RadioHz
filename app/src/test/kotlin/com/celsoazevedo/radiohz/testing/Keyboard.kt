package com.celsoazevedo.radiohz.testing

import android.graphics.Rect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import org.robolectric.util.ReflectionHelpers

/**
 * Puts the [window] (the page's, or a dialog's) in keyboard mode, as a key press on a phone does:
 * Robolectric starts it in touch mode, where Compose's clickable elements take no focus, and a key
 * a test sends does not leave it.
 */
fun ComposeTestRule.useKeyboard(window: SemanticsNodeInteraction = onRoot()) {
    val view = (window.fetchSemanticsNode().root as ViewRootForTest).view
    runOnUiThread { view.requestFocusFromTouch() }
    waitForIdle()
}

/** Puts the [window] back in touch mode, as a touch anywhere on it does. */
fun ComposeTestRule.useTouch(window: SemanticsNodeInteraction = onRoot()) {
    val view = (window.fetchSemanticsNode().root as ViewRootForTest).view
    runOnUiThread {
        ReflectionHelpers.callInstanceMethod<Boolean>(
            view.rootView.parent,
            "ensureTouchModeLocally",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
    }
    waitForIdle()
}

/** What the element that has the focus reads, its text and content description; "" when none. */
fun ComposeTestRule.focusedLabel(): String =
    onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { node ->
        (node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty())
            .joinToString(", ")
    }

/**
 * The phone's keyboard shown or not, as Android 10 tells a window it pans over it: the window's
 * visible frame cut by the keyboard's height, its insets unchanged, then a layout of the window, in
 * which Android's own window code (`ViewRootImpl`) takes the new frame, as on a phone. For tests at
 * `@Config(sdk = [29])`; from Android 11 a test gives the window the keyboard's insets instead.
 */
fun ComposeTestRule.keyboardPansTheWindow(up: Boolean) {
    val view = (onRoot().fetchSemanticsNode().root as ViewRootForTest).view
    runOnUiThread {
        val window = view.rootView.parent
        ReflectionHelpers.getField<Rect>(window, "mPendingVisibleInsets")
            .set(0, 0, 0, if (up) 800 else 0)
        window.requestLayout()
    }
    waitForIdle()
}
