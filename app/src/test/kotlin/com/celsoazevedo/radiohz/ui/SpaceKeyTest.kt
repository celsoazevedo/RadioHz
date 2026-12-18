package com.celsoazevedo.radiohz.ui

import android.net.ConnectivityManager
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.networkCapabilities
import com.celsoazevedo.radiohz.data.toEntity
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.runMainLooperUntil
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.navigation.Destination
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Space plays and pauses wherever the app's window has the keys, whatever control has the focus,
 * except in a text field, where it types (docs/features/frame-and-navigation.md, actions). Menus
 * and dialogs are windows of their own and keep Android's ways. With a hardware keyboard, Android's
 * keyboard app may take a Space's key-down to type it into a text field and let its key-up through;
 * that key-up alone must not play or pause. The app runs with its real activity and graph, as
 * [AppStartTest] starts it, on a phone without internet, so a station played waits for the network
 * and offers Pause.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = AppStartTest.App::class, qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class SpaceKeyTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<AppStartTest.App>()
    private val player = app.graph.player

    @Before
    fun playAStationWithoutNetwork() {
        val connectivity = app.getSystemService(ConnectivityManager::class.java)
        shadowOf(connectivity)
            .setNetworkCapabilities(connectivity.activeNetwork, networkCapabilities(false))
        val station = SampleData.harbourJazz
        runBlocking {
            app.graph.awaitStartUpWork()
            app.database.stationDao().upsert(listOf(station.toEntity()))
        }
        player.playStation(station.id)
        runMainLooperUntil { player.state.value.status == PlayerStatus.WaitingForNetwork }
    }

    @After
    fun stopTheGraph() {
        runBlocking { app.graph.stopBackgroundWork() }
        app.database.close()
    }

    @Test
    fun aWholePressPausesAndPlays() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.sendSpace(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)
            assertEquals(PlayerStatus.Paused, player.state.value.status)

            // Play reads the station again before it waits for the network, off the main thread.
            scenario.sendSpace(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)
            runMainLooperUntil { player.state.value.status == PlayerStatus.WaitingForNetwork }
        }
    }

    /**
     * Out of touch mode, as after any key, Now playing gives the focus to its close button; Space
     * still pauses, and the page stays.
     */
    @Test
    fun spaceOnNowPlayingPausesWithTheFocusOnTheCloseButton() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            showsPage(Destination.Stations)
            compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
            showsPage(Destination.NowPlaying)
            compose.useKeyboard()
            val close = compose.onNode(hasContentDescription("Close player"))
            close.requestFocus().assertIsFocused()

            scenario.sendSpace(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)

            assertEquals(
                "Space did not pause on Now playing",
                PlayerStatus.Paused,
                player.state.value.status,
            )
            showsPage(Destination.NowPlaying)
            close.assertIsFocused()
        }
    }

    /**
     * The first Space after a touch takes the window out of touch mode, and Android uses its
     * key-down for that alone (ViewRootImpl, checkForLeavingTouchModeAndConsume), so only its
     * key-up reaches the app: that press too pauses. Robolectric sends keys past that step, so the
     * test leaves touch mode as Android does and then sends the key-up alone.
     */
    @Test
    fun theSpaceThatLeavesTouchModePauses() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            showsPage(Destination.Stations)
            compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
            showsPage(Destination.NowPlaying)
            val down = SystemClock.uptimeMillis()
            compose.useKeyboard()

            scenario.sendSpace(KeyEvent.ACTION_UP, downTime = down)

            assertEquals(
                "The Space that left touch mode did not pause",
                PlayerStatus.Paused,
                player.state.value.status,
            )
            showsPage(Destination.NowPlaying)
        }
    }

    /**
     * On Stations, Android gives the search bar the focus as the window leaves touch mode: the
     * Space that did so, whose key-down nothing typed, pauses all the same.
     */
    @Test
    fun theSpaceThatLeavesTouchModeOnStationsPausesThoughTheSearchBarTakesTheFocus() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            showsPage(Destination.Stations)
            val down = SystemClock.uptimeMillis()
            compose.useKeyboard()
            val bar = compose.onNode(hasSetTextAction())
            bar.requestFocus().assertIsFocused()

            scenario.sendSpace(KeyEvent.ACTION_UP, downTime = down)

            assertEquals(
                "The Space that left touch mode did not pause",
                PlayerStatus.Paused,
                player.state.value.status,
            )
            bar.assert(hasText(""))
        }
    }

    /**
     * In a text field the Space that leaves touch mode types, as Android lets the field have its
     * key-down then, and its key-up neither plays nor pauses.
     */
    @Test
    fun theSpaceThatLeavesTouchModeInTheSearchBarDoesNotPause() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            showsPage(Destination.Stations)
            val bar = compose.onNode(hasSetTextAction())
            bar.performClick()
            val down = SystemClock.uptimeMillis()
            compose.useKeyboard()
            bar.assertIsFocused()

            scenario.sendSpace(KeyEvent.ACTION_UP, downTime = down)

            assertEquals(
                "A Space typed in the search bar played or paused",
                PlayerStatus.WaitingForNetwork,
                player.state.value.status,
            )
        }
    }

    /** On Stations with the focus on a tab, Space pauses and does not choose the tab. */
    @Test
    fun spaceOnStationsPausesWithTheFocusOnATab() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            showsPage(Destination.Stations)
            compose.useKeyboard()
            compose.onNode(hasText("Favourites")).requestFocus().assertIsFocused()

            scenario.sendSpace(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)

            assertEquals(
                "Space did not pause on Stations",
                PlayerStatus.Paused,
                player.state.value.status,
            )
            showsPage(Destination.Stations)
            compose.onNodeWithTag(Destination.Favourites.toString()).assertDoesNotExist()
        }
    }

    /** In the search bar, Space types, and neither plays nor pauses. */
    @Test
    fun spaceInTheSearchBarTypes() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            showsPage(Destination.Stations)
            val bar = compose.onNode(hasSetTextAction())
            bar.performClick().performTextInput("smooth")
            bar.assertIsFocused()

            scenario.sendSpace(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)

            bar.assert(hasText("smooth "))
            assertEquals(PlayerStatus.WaitingForNetwork, player.state.value.status)
        }
    }

    /** In an open menu, a window of its own, Space presses the focused item, as Android does. */
    @Test
    fun spaceInAMenuPressesItsFocusedItem() {
        ActivityScenario.launch(MainActivity::class.java).use {
            showsPage(Destination.Stations)
            compose.onNode(hasContentDescription("More options")).performClick()
            val menu = compose.onNode(isPopup())
            compose.useKeyboard(menu)
            compose.onNode(hasText("Settings") and hasAnyAncestor(isPopup())).requestFocus()

            pressSpaceIn(menu)

            showsPage(Destination.Settings)
            assertEquals(PlayerStatus.WaitingForNetwork, player.state.value.status)
        }
    }

    /** In a dialog, a window of its own, Space presses the focused button, as Android does. */
    @Test
    fun spaceInADialogPressesItsFocusedButton() {
        ActivityScenario.launch(MainActivity::class.java).use {
            showsPage(Destination.Stations)
            compose.onNode(hasContentDescription("More options")).performClick()
            compose.onNode(hasText("Settings")).performClick()
            showsPage(Destination.Settings)
            // The page shows its rows once it has read what they show, off the main thread.
            compose.waitUntilExactlyOneExists(hasText("Delete history"), timeoutMillis = 10_000)
            compose.onNode(hasText("Delete history")).performClick()
            val dialog = compose.onNode(isDialog())
            compose.useKeyboard(dialog)
            compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).requestFocus()

            pressSpaceIn(dialog)

            compose.onNode(isDialog()).assertDoesNotExist()
            assertEquals(PlayerStatus.WaitingForNetwork, player.state.value.status)
        }
    }

    /** The key-up a keyboard app lets through after typing the space itself. */
    @Test
    fun aKeyUpWithoutItsKeyDownDoesNothing() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.sendSpace(KeyEvent.ACTION_UP)
            assertEquals(PlayerStatus.WaitingForNetwork, player.state.value.status)
        }
    }

    /** A press Android cancelled, as when the window loses the focus while the key is held. */
    @Test
    fun aCancelledPressDoesNothing() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.sendSpace(
                KeyEvent.ACTION_DOWN,
                KeyEvent.ACTION_UP,
                flags = KeyEvent.FLAG_CANCELED,
            )
            assertEquals(PlayerStatus.WaitingForNetwork, player.state.value.status)
        }
    }

    /** Waits for [page], since the frame draws once the settings are read, and checks it shows. */
    private fun showsPage(page: Destination) {
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithTag(page.toString()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(page.toString()).assertIsDisplayed()
    }

    /**
     * Sends the activity Space key events with [actions] in turn, the last with [flags], as its
     * window sends a key, and runs what they started on the main thread.
     */
    private fun ActivityScenario<MainActivity>.sendSpace(
        vararg actions: Int,
        flags: Int = 0,
        downTime: Long = SystemClock.uptimeMillis(),
    ) {
        val down = downTime
        onActivity { activity ->
            actions.forEachIndexed { index, action ->
                val now = SystemClock.uptimeMillis()
                val last = if (index == actions.lastIndex) flags else 0
                activity.dispatchKeyEvent(
                    KeyEvent(down, now, action, KeyEvent.KEYCODE_SPACE, 0, 0, -1, 0, last),
                )
            }
        }
        compose.waitForIdle()
    }

    /** Presses Space in [window]'s own window, a menu's or a dialog's, as the system sends it. */
    private fun pressSpaceIn(window: SemanticsNodeInteraction) {
        val view: View = (window.fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnUiThread {
            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE))
            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SPACE))
        }
        compose.waitForIdle()
    }
}
