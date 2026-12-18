package com.celsoazevedo.radiohz.ui.components

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * How long a message shows in the app's snackbar host (docs/design-system.md, states, messages and
 * dialogs): a long one 6 seconds, in place of Material's 10, with or without an action; a short one
 * Material's 4; each lengthened as Android's Time to take action setting asks, as Material does.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class MessageDurationTest {
    @get:Rule val compose = createComposeRule()

    private val host = SnackbarHostState()
    private var result: SnackbarResult? = null

    @Test
    fun aLongMessageWithAnActionGoesAfterSixSeconds() {
        show(SnackbarDuration.Long, action = "Undo")

        assertShownUntil(6_000)
    }

    @Test
    fun aLongMessageWithoutAnActionGoesAfterSixSeconds() {
        show(SnackbarDuration.Long, action = null)

        assertShownUntil(6_000)
    }

    @Test
    fun aShortMessageGoesAfterMaterialsFourSeconds() {
        show(SnackbarDuration.Short, action = null)

        assertShownUntil(4_000)
    }

    /**
     * Time to take action at 9 seconds for what has controls and 8 for what has none, both under
     * Material's 10, so that the message's own timing, not Material's, is what ends it.
     */
    @Test
    fun timeToTakeActionLengthensALongMessageWithAnAction() {
        timeToTakeAction(interactive = 9_000, other = 8_000)
        show(SnackbarDuration.Long, action = "Undo")

        assertShownUntil(9_000)
    }

    @Test
    fun timeToTakeActionLengthensALongMessageWithoutAnAction() {
        timeToTakeAction(interactive = 9_000, other = 8_000)
        show(SnackbarDuration.Long, action = null)

        assertShownUntil(8_000)
    }

    /** Android's Time to take action, as its accessibility manager gives it to apps. */
    private fun timeToTakeAction(interactive: Int, other: Int) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = context.getSystemService(AccessibilityManager::class.java)
        shadowOf(manager).setInteractiveUiTimeout(interactive)
        shadowOf(manager).setNonInteractiveUiTimeout(other)
    }

    /** Shows a message, with [action] if given, for [duration], in the frame's host and look. */
    private fun show(duration: SnackbarDuration, action: String?) {
        compose.mainClock.autoAdvance = false
        lateinit var scope: CoroutineScope
        compose.setContent {
            scope = rememberCoroutineScope()
            RadioHzTheme { SnackbarHost(host) { MessageSnackbar(it) } }
        }
        compose.runOnIdle {
            scope.launch {
                result = host.showSnackbar("Harbour Jazz added", action, duration = duration)
            }
        }
        compose.mainClock.advanceTimeByFrame()
        assertNotNull("the message shows", host.currentSnackbarData)
    }

    /** Asserts that the message shows until a frame before [millis] and has gone a frame after. */
    private fun assertShownUntil(millis: Long) {
        compose.mainClock.advanceTimeBy(millis - 2 * FRAME)
        assertNotNull("the message has gone before $millis ms", host.currentSnackbarData)
        assertNull(result)

        compose.mainClock.advanceTimeBy(2 * FRAME)
        compose.waitForIdle()
        assertNull("the message is still there after $millis ms", host.currentSnackbarData)
        assertEquals(SnackbarResult.Dismissed, result)
    }

    private companion object {
        /** One frame of the test's clock, in milliseconds. */
        const val FRAME = 16L
    }
}
