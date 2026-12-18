package com.celsoazevedo.radiohz.ui.navigation

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.ui.components.MoreOptionsButton
import com.celsoazevedo.radiohz.ui.components.showComponents
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Android's back gesture begun over a menu (docs/features/frame-and-navigation.md, actions). With
 * gesture navigation, the finger's first touch at the screen's edge lands outside the menu. The
 * menu stays open until that touch is lifted, and Android cancels it once it takes the gesture
 * over, so that the gesture goes to the menu and closes it alone. A menu may still close while
 * Android goes on sending the gesture's progress to its back callback, as when a touch in another
 * window closes it: the callback must ignore what comes once its menu has gone, as
 * androidx.navigationevent 1.2.0 does: 1.1.1 threw "This input is not added to any dispatcher",
 * which ended the app.
 *
 * The tests send the menu's window the touches, and drive the callback it registered with Android,
 * as Android does, since the JVM has no system to send a gesture. The whole gesture, through the
 * system, is `wholeapp.BackGestureOverMenuTest`.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class BackGestureOverMenuTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun theGesturesProgressAfterTheMenuHasClosedIsIgnored() {
        predictiveBackOn()
        compose.showComponents { Box { MoreOptionsButton() } }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Settings").assertIsDisplayed()
        val menu = compose.runOnUiThread { menuWindow() }
        val callback = compose.runOnUiThread { topBackCallback(menu) }

        compose.runOnUiThread { callback.onBackStarted(BackEvent(1f, 600f, 0f, EDGE_LEFT)) }
        compose.runOnUiThread { menu.dispatchTouchEvent(touchOutside()) }
        compose.waitForIdle()
        compose.onNodeWithText("Settings").assertDoesNotExist()

        compose.runOnUiThread {
            callback.onBackProgressed(BackEvent(40f, 600f, 0.1f, EDGE_LEFT))
            callback.onBackProgressed(BackEvent(1f, 600f, 0f, EDGE_LEFT))
            callback.onBackCancelled()
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("More options").assertIsDisplayed()
    }

    /**
     * The gesture's first touch lands outside the menu, and Android cancels it there once it takes
     * the gesture: the menu stays open, so that it is still the window the gesture goes to, and the
     * gesture closes it, not the page beneath.
     */
    @Test
    fun aTouchOutsideThatAndroidCancelsLeavesTheMenuOpen() {
        compose.showComponents { Box { MoreOptionsButton() } }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Settings").assertIsDisplayed()
        val menu = compose.runOnUiThread { menuWindow() }

        compose.runOnUiThread { menu.dispatchTouchEvent(touchAtTheEdge(MotionEvent.ACTION_DOWN)) }
        compose.waitForIdle()
        compose.onNodeWithText("Settings").assertIsDisplayed()

        compose.runOnUiThread {
            menu.dispatchTouchEvent(touchAtTheEdge(MotionEvent.ACTION_MOVE))
            menu.dispatchTouchEvent(touchAtTheEdge(MotionEvent.ACTION_CANCEL))
        }
        compose.waitForIdle()
        compose.onNodeWithText("Settings").assertIsDisplayed()
    }

    /**
     * A touch outside the menu on one side only, within its height or its width, as a back swipe
     * from the left edge at the height of a menu at the top right lands, is outside: the menu stays
     * open through it and through Android's cancelling it.
     */
    @Test
    fun aTouchLeftOfTheMenuWithinItsHeightIsOutside() = touchOutsideOnOneSide { _, h ->
        -1f to h / 2f
    }

    @Test
    fun aTouchRightOfTheMenuWithinItsHeightIsOutside() = touchOutsideOnOneSide { w, h ->
        w.toFloat() to h / 2f
    }

    @Test
    fun aTouchAboveTheMenuWithinItsWidthIsOutside() = touchOutsideOnOneSide { w, _ ->
        w / 2f to -1f
    }

    @Test
    fun aTouchBelowTheMenuWithinItsWidthIsOutside() = touchOutsideOnOneSide { w, h ->
        w / 2f to h.toFloat()
    }

    /**
     * Sends the menu's window a touch at the point [at] gives from its width and height, and then
     * Android's cancelling it, and checks that the menu stayed open.
     */
    private fun touchOutsideOnOneSide(at: (width: Int, height: Int) -> Pair<Float, Float>) {
        compose.showComponents { Box { MoreOptionsButton() } }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Settings").assertIsDisplayed()
        val menu = compose.runOnUiThread { menuWindow() }
        val (x, y) = at(menu.width, menu.height)
        fun touch(action: Int) = MotionEvent.obtain(0L, 0L, action, x, y, 0)

        compose.runOnUiThread { menu.dispatchTouchEvent(touch(MotionEvent.ACTION_DOWN)) }
        compose.waitForIdle()
        assertTrue(
            "The menu closed as a touch at ($x, $y) landed, outside its ${menu.width} by " +
                "${menu.height} on one side only",
            compose.onAllNodesWithText("Settings").fetchSemanticsNodes().isNotEmpty(),
        )

        compose.runOnUiThread { menu.dispatchTouchEvent(touch(MotionEvent.ACTION_CANCEL)) }
        compose.waitForIdle()
        compose.onNodeWithText("Settings").assertIsDisplayed()
    }

    /** A tap outside the menu closes it, as the finger is lifted. */
    @Test
    fun aTapOutsideClosesTheMenuAsItIsLifted() {
        compose.showComponents { Box { MoreOptionsButton() } }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Settings").assertIsDisplayed()
        val menu = compose.runOnUiThread { menuWindow() }

        compose.runOnUiThread { menu.dispatchTouchEvent(touchAtTheEdge(MotionEvent.ACTION_DOWN)) }
        compose.waitForIdle()
        compose.onNodeWithText("Settings").assertIsDisplayed()

        compose.runOnUiThread { menu.dispatchTouchEvent(touchAtTheEdge(MotionEvent.ACTION_UP)) }
        compose.waitForIdle()
        compose.onNodeWithText("Settings").assertDoesNotExist()
    }

    /**
     * A touch at the screen's left edge, outside the menu, as Android reports it to the menu's
     * window, which takes every touch while it is in front, in the window's own coordinates.
     */
    private fun touchAtTheEdge(action: Int): MotionEvent =
        MotionEvent.obtain(0L, 0L, action, -400f, 600f, 0)

    /**
     * The menu's own window: Compose shows a menu in a popup window of its own. Android's list of
     * windows, `WindowManagerGlobal`, is hidden from apps, so it is read by reflection.
     */
    private fun menuWindow(): View {
        val global = Class.forName("android.view.WindowManagerGlobal")
        val views = global.getDeclaredField("mViews").apply { isAccessible = true }
        val all = views.get(global.getMethod("getInstance").invoke(null)) as List<*>
        return all.filterIsInstance<View>().last { it.javaClass.name.endsWith("PopupLayout") }
    }

    /**
     * The back callback that Android would send a gesture to in [window]: the menu's, which it
     * registers while open. `getTopCallback` is hidden from apps, so it is read by reflection.
     */
    private fun topBackCallback(window: View): OnBackAnimationCallback {
        val dispatcher = window.findOnBackInvokedDispatcher()
        assertNotNull("the menu's window has a back dispatcher", dispatcher)
        val top = dispatcher!!.javaClass.getMethod("getTopCallback").invoke(dispatcher)
        assertNotNull("the menu registered a back callback", top)
        return top as OnBackInvokedCallback as OnBackAnimationCallback
    }

    /**
     * Turns predictive back on for the app, as the manifest's `enableOnBackInvokedCallback` does,
     * and as Android 16 does by itself for an app that targets it. Robolectric reads neither, so
     * without this the menu's window would register no callback of its own. The setter is hidden
     * from apps, so it is called by reflection.
     */
    private fun predictiveBackOn() {
        val info = ApplicationProvider.getApplicationContext<Context>().applicationInfo
        info.javaClass
            .getMethod("setEnableOnBackInvokedCallback", Boolean::class.javaPrimitiveType)
            .invoke(info, true)
    }

    /** A touch outside the menu's window, as Android reports one to a popup window. */
    private fun touchOutside(): MotionEvent =
        MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_OUTSIDE, 1f, 600f, 0)

    private companion object {
        const val EDGE_LEFT = BackEvent.EDGE_LEFT
    }
}
