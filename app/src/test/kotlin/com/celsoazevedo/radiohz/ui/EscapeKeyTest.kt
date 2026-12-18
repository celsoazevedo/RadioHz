package com.celsoazevedo.radiohz.ui

import android.net.ConnectivityManager
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.networkCapabilities
import com.celsoazevedo.radiohz.data.toEntity
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.runMainLooperUntil
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.ui.navigation.Destination
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Escape does as Back when nothing on screen uses the key (docs/features/frame-and-navigation.md,
 * actions): it closes Now playing and goes back from a page. A keyboard's Escape is no Back to
 * Android: its key character maps give it no fallback to Back, so the app acts on it itself, once
 * for each whole press. The app runs with its real activity and graph, as [AppStartTest] starts it,
 * on a phone without internet, where a station played waits for the network and stays loaded.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = AppStartTest.App::class, qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class EscapeKeyTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<AppStartTest.App>()

    @Before
    fun withoutNetwork() {
        val connectivity = app.getSystemService(ConnectivityManager::class.java)
        shadowOf(connectivity)
            .setNetworkCapabilities(connectivity.activeNetwork, networkCapabilities(false))
    }

    @After
    fun stopTheGraph() {
        runBlocking { app.graph.stopBackgroundWork() }
        app.database.close()
    }

    @Test
    fun escapeClosesNowPlaying() {
        val station = SampleData.harbourJazz
        runBlocking {
            app.graph.awaitStartUpWork()
            app.database.stationDao().upsert(listOf(station.toEntity()))
        }
        app.graph.player.playStation(station.id)
        runMainLooperUntil { app.graph.player.state.value.status == PlayerStatus.WaitingForNetwork }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            showsPage(Destination.Stations)
            compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
            showsPage(Destination.NowPlaying)

            scenario.sendEscape(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)

            compose.onNodeWithTag(Destination.NowPlaying.toString()).assertDoesNotExist()
            showsPage(Destination.Stations)
        }
    }

    @Test
    fun escapeGoesBackFromAPage() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openSettings()

            scenario.sendEscape(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)

            compose.onNodeWithTag(Destination.Settings.toString()).assertDoesNotExist()
            showsPage(Destination.Stations)
        }
    }

    /**
     * On Stations with a search showing, Escape clears it as Back does, also from the search bar
     * with the focus; the next Escape leaves the app.
     */
    @Test
    fun escapeClearsAStationsSearchThenLeaves() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            showsPage(Destination.Stations)
            val bar = compose.onNode(hasSetTextAction())
            bar.performClick().performTextInput("jazz")
            bar.assertIsFocused()

            scenario.sendEscape(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)

            bar.assert(hasText(""))
            showsPage(Destination.Stations)
            scenario.onActivity { assertFalse("Escape left the app", it.isFinishing) }

            scenario.sendEscape(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)

            scenario.onActivity { assertTrue("Escape did not leave the app", it.isFinishing) }
        }
    }

    /** A key-up whose key-down went elsewhere, as one used to leave a text field's focus. */
    @Test
    fun aKeyUpWithoutItsKeyDownDoesNothing() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openSettings()

            scenario.sendEscape(KeyEvent.ACTION_UP)

            compose.onNodeWithTag(Destination.Settings.toString()).assertIsDisplayed()
        }
    }

    /** A press Android cancelled, as when the window loses the focus while the key is held. */
    @Test
    fun aCancelledPressDoesNothing() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openSettings()

            scenario.sendEscape(
                KeyEvent.ACTION_DOWN,
                KeyEvent.ACTION_UP,
                flags = KeyEvent.FLAG_CANCELED,
            )

            compose.onNodeWithTag(Destination.Settings.toString()).assertIsDisplayed()
        }
    }

    /**
     * Escape with Alt or Meta is Android's Home, with Ctrl its Menu, and with Shift nothing, by the
     * key character maps' fallbacks, which Android sends only for a key the app did not use: it is
     * left to them, whichever modifier is held.
     */
    @Test fun escapeWithShiftIsLeftToAndroid() = escapeIsLeftToAndroidWith(KeyEvent.META_SHIFT_ON)

    @Test fun escapeWithAltIsLeftToAndroid() = escapeIsLeftToAndroidWith(KeyEvent.META_ALT_ON)

    @Test fun escapeWithMetaIsLeftToAndroid() = escapeIsLeftToAndroidWith(KeyEvent.META_META_ON)

    @Test fun escapeWithCtrlIsLeftToAndroid() = escapeIsLeftToAndroidWith(KeyEvent.META_CTRL_ON)

    private fun escapeIsLeftToAndroidWith(meta: Int) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openSettings()

            scenario.sendEscape(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP, meta = meta)

            compose.onNodeWithTag(Destination.Settings.toString()).assertIsDisplayed()
        }
    }

    private fun openSettings() {
        showsPage(Destination.Stations)
        compose.onNode(hasContentDescription("More options")).performClick()
        compose.onNode(hasText("Settings")).performClick()
        showsPage(Destination.Settings)
    }

    /** Waits for [page], since the frame draws once the settings are read, and checks it shows. */
    private fun showsPage(page: Destination) {
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithTag(page.toString()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(page.toString()).assertIsDisplayed()
    }

    /**
     * Sends the activity Escape key events with [actions] in turn, as its window sends a key, the
     * last with [flags], and lets the pages move.
     */
    private fun ActivityScenario<MainActivity>.sendEscape(
        vararg actions: Int,
        flags: Int = 0,
        meta: Int = 0,
    ) {
        val down = SystemClock.uptimeMillis()
        onActivity { activity ->
            actions.forEachIndexed { index, action ->
                val now = SystemClock.uptimeMillis()
                val last = if (index == actions.lastIndex) flags else 0
                activity.dispatchKeyEvent(
                    KeyEvent(down, now, action, KeyEvent.KEYCODE_ESCAPE, 0, meta, -1, 0, last),
                )
            }
        }
        compose.waitForIdle()
    }
}
