package com.celsoazevedo.radiohz.wholeapp

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.testing.assumeWindow
import com.celsoazevedo.radiohz.testing.pressKey
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app frame on a real Android (docs/features/frame-and-navigation.md): the first page, the mini
 * player, Space on a keyboard and Back.
 */
@RunWith(AndroidJUnit4::class)
class FrameTest {
    @get:Rule(order = 0) val app = WholeApp()

    @get:Rule(order = 1) val compose = app.composeRule()

    @Test
    fun theAppOpensOnStations() {
        app.openApp()

        showsPage(Destination.Stations)
    }

    @Test
    fun theMiniPlayerAppearsWhenSomethingPlays() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        showsPage(Destination.Stations)
        compose.onNodeWithText("Tone FM").assertDoesNotExist()

        app.play(station)

        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("Tone FM")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Tone FM").assertIsDisplayed()
    }

    /**
     * The mini player is attached to what lies below it, with Android's own system bars: on a phone
     * it spans the window and sits on the bottom bar; beside the rail it spans the pages and
     * reaches the window's lower edge.
     */
    @Test
    fun theMiniPlayerIsAttachedToWhatLiesBelowIt() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        app.assumeWindow("The mini player shows only on a window without the pane") { !it.pane }
        showsPage(Destination.Stations)

        app.play(station)

        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag(FrameTags.MINI_PLAYER).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        val window = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val mini = compose.onNodeWithTag(FrameTags.MINI_PLAYER).fetchSemanticsNode().boundsInRoot
        val bar = compose.onAllNodesWithTag(FrameTags.BOTTOM_BAR).fetchSemanticsNodes()
        if (bar.isNotEmpty()) {
            assertEquals("Its bottom on the bar", bar.single().boundsInRoot.top, mini.bottom, 1f)
            assertEquals("Its left on the window's edge", window.left, mini.left, 1f)
        } else {
            val rail = compose.onNodeWithTag(FrameTags.RAIL).fetchSemanticsNode().boundsInRoot
            assertEquals("Its bottom on the window's edge", window.bottom, mini.bottom, 1f)
            assertEquals("Its left on the rail's edge", rail.right, mini.left, 1f)
        }
        assertEquals("Its right on the window's edge", window.right, mini.right, 1f)
    }

    /**
     * Space, from a keyboard, plays and pauses whatever has the focus. On Stations the first press
     * takes the window out of touch mode and puts the focus in the search field, where a Space
     * types, so Tab moves the focus on to the next control before the second.
     */
    @Test
    fun spacePlaysAndPausesWithAKeyboard() {
        val station = app.givenStation(1)
        app.openApp()
        showsPage(Destination.Stations)
        app.play(station)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }

        compose.pressKey(app, KeyEvent.KEYCODE_SPACE)
        app.waitFor("paused") { app.status() == PlayerStatus.Paused }

        compose.pressKey(app, KeyEvent.KEYCODE_TAB)
        compose.pressKey(app, KeyEvent.KEYCODE_SPACE)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
    }

    /**
     * A space typed into Stations' search field types it and neither plays nor pauses. A keyboard
     * app may take the key-down to type the space and let the key-up through to the app; that
     * key-up is sent here on its own, as such a keyboard app sends it.
     */
    @Test
    fun aSpaceTypedInTheSearchFieldDoesNotPlayOrPause() {
        val station = app.givenStation(1)
        app.openApp()
        app.play(station)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        compose.onNode(hasSetTextAction()).performTextInput("smooth")

        compose.pressKey(app, KeyEvent.KEYCODE_SPACE)
        val now = SystemClock.uptimeMillis()
        app.instrumentation.sendKeySync(
            KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SPACE, 0),
        )

        app.holdsFor("playing", seconds = 2) { app.status() == PlayerStatus.Playing }
    }

    /**
     * Back from another tab returns to Stations, and Back on Stations leaves the app. Back is sent
     * by the system, as its back gesture and button send it.
     */
    @Test
    fun backReturnsToStationsAndThenLeavesTheApp() {
        val screen = app.openApp()
        val favourites = app.application.getString(R.string.tab_favourites)
        showsPage(Destination.Stations)
        compose.onNodeWithText(favourites).performClick()
        showsPage(Destination.Favourites)

        systemBack()
        showsPage(Destination.Stations)

        systemBack()
        app.waitFor("the app to leave the screen") {
            !screen.state.isAtLeast(Lifecycle.State.RESUMED)
        }
    }

    /**
     * Waits for [page] and checks it is on screen: the frame draws once the settings are read, off
     * the main thread.
     */
    private fun showsPage(page: Destination) {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag(page.toString())).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(page.toString()).assertIsDisplayed()
    }

    private fun systemBack() {
        app.instrumentation.uiAutomation.performGlobalAction(
            AccessibilityService.GLOBAL_ACTION_BACK,
        )
        compose.waitForIdle()
    }
}
