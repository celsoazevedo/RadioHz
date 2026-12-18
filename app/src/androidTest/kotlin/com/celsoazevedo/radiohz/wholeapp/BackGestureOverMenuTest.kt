package com.celsoazevedo.radiohz.wholeapp

import android.content.res.Resources
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.testing.hasPane
import com.celsoazevedo.radiohz.testing.resumedActivity
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.ui.MainActivity
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Android's back gesture begun while a menu is open (docs/features/frame-and-navigation.md,
 * actions): the menu closes, and nothing else happens: the page stays, and the app stays on screen.
 * The gesture's first touch, at the screen's edge, lands outside the menu. Each swipe is injected
 * through Android's input, as gesture navigation sees a finger, from each edge, at 150, 300 and
 * 1,000 ms, the speeds of a quick, an ordinary and a slow swipe.
 *
 * The screen is read and driven as an accessibility service does, not through a Compose test rule:
 * such a rule runs every window's frames on its own clock, which stands still while the test waits
 * for a swipe, so a menu could not close during the gesture as it does on a phone.
 *
 * Each test turns gesture navigation on for itself, and puts back the navigation the phone had.
 */
@RunWith(AndroidJUnit4::class)
class BackGestureOverMenuTest {
    @get:Rule val app = WholeApp()

    private var navigation = GESTURE_NAVIGATION

    @Before
    fun gestureNavigation() {
        navigation = navigationMode()
        if (navigation != GESTURE_NAVIGATION) setNavigation(GESTURE_NAVIGATION)
    }

    @After
    fun navigationAsItWas() {
        if (navigation != GESTURE_NAVIGATION) setNavigation(navigation)
    }

    /** The app menu on Stations, the first page: a Back there would leave the app. */
    @Test
    fun aBackSwipeOverTheAppMenuClosesItAndStationsStays() {
        app.openApp()
        everySwipe(
            open = app.string(R.string.more_options),
            item = app.string(R.string.menu_settings),
            page = app.string(R.string.stations_search),
        )
    }

    /**
     * Now playing's own menu: a Back there would close the player, or, in the pane, which has no
     * close button, leave the app.
     */
    @Test
    fun aBackSwipeOverNowPlayingsMenuClosesItAndThePlayerStays() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        app.play(station)
        val pane = app.hasPane()
        if (!pane) click(station.name)
        everySwipe(
            open = app.string(R.string.player_more_options),
            item = app.string(R.string.menu_settings),
            page = app.string(if (pane) R.string.player_now_playing else R.string.player_close),
        )
    }

    /** The sort menu on Favourites, a page over Stations: a Back there would return to Stations. */
    @Test
    fun aBackSwipeOverFavouritesSortMenuClosesItAndFavouritesStays() {
        val station = app.givenStation(1, "Tone FM")
        runBlocking { app.database.favouriteDao().add(station.id, Instant.now()) }
        // The Automatic start page opens on Favourites, over Stations, as there is one.
        app.openApp()
        val sort = app.string(R.string.sort_by, app.string(R.string.favourites_sort_your_order))
        everySwipe(open = sort, item = app.string(R.string.favourites_sort_name), page = sort)
    }

    /**
     * For each edge and speed, opens the menu with the button labelled [open], checks it shows
     * [item], swipes, and checks that the menu has closed while the page, which shows [page] alone,
     * stays, with the app's activity resumed, for long enough that a Back would have finished its
     * move.
     */
    private fun everySwipe(open: String, item: String, page: String) {
        waitForGestureNavigation()
        Edge.entries.forEach { edge ->
            listOf(150, 300, 1_000).forEach { millis ->
                click(open)
                app.waitFor("the menu, with $item") { shows(item) }

                swipe(edge, millis)

                app.waitFor("the menu to close ($edge, $millis ms)") { !shows(item) }
                app.holdsFor("the page with $page in the resumed app ($edge, $millis ms)", 2) {
                    app.resumedActivity() is MainActivity && shows(page)
                }
            }
        }
    }

    /**
     * A back swipe from [edge] to the middle of the screen, over [millis], below the middle, where
     * no menu reaches the edge.
     */
    private fun swipe(edge: Edge, millis: Int) {
        val screen = Resources.getSystem().displayMetrics
        val y = screen.heightPixels * 3 / 5
        val x = if (edge == Edge.Left) 1 else screen.widthPixels - 2
        app.shell("input swipe $x $y ${screen.widthPixels / 2} $y $millis")
    }

    /** Whether the window in front shows a node whose text or label is [text]. */
    private fun shows(text: String): Boolean = find(text) != null

    /** Clicks the node whose text or label is [text], once the window in front shows it. */
    private fun click(text: String) {
        app.waitFor(text) { find(text)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true }
    }

    /**
     * The node of the window in front, the menu's while it is open, whose text or label is [text];
     * a node whose own text is not it may still take a click for it, as a button takes it for its
     * label, so the nearest clickable node is returned.
     */
    private fun find(text: String): AccessibilityNodeInfo? {
        val root = app.instrumentation.uiAutomation.rootInActiveWindow ?: return null
        val found =
            nodes(root).firstOrNull {
                it.text?.toString() == text || it.contentDescription?.toString() == text
            } ?: return null
        return generateSequence(found) { it.parent }.firstOrNull { it.isClickable } ?: found
    }

    /** [node] and every node under it. */
    private fun nodes(node: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> =
        sequenceOf(node) +
            (0 until node.childCount).asSequence().mapNotNull { node.getChild(it) }.flatMap(::nodes)

    /** `Settings.Secure.NAVIGATION_MODE`, hidden from apps: 0 three buttons, 1 two, 2 gestures. */
    private fun navigationMode(): Int =
        Settings.Secure.getInt(app.application.contentResolver, "navigation_mode", 0)

    /**
     * Chooses the navigation [mode] as Settings does, by the system's overlay for it, and waits
     * until Android has stored it.
     */
    private fun setNavigation(mode: Int) {
        app.shell("cmd overlay enable-exclusive --category ${NAVIGATION_OVERLAYS.getValue(mode)}")
        app.waitFor("navigation mode $mode") { navigationMode() == mode }
    }

    /**
     * Waits until the app's window has the side insets of gesture navigation, which Android gives a
     * window once its back gesture is set up at both edges.
     */
    private fun waitForGestureNavigation() {
        app.waitFor("the back gesture's side insets") {
            val activity = app.resumedActivity() ?: return@waitFor false
            app.onMain {
                val view = activity.window.decorView
                val insets = view.rootWindowInsets ?: return@onMain false
                val gestures =
                    WindowInsetsCompat.toWindowInsetsCompat(insets, view)
                        .getInsets(WindowInsetsCompat.Type.systemGestures())
                gestures.left > 0 && gestures.right > 0
            }
        }
    }

    private enum class Edge {
        Left,
        Right,
    }

    private companion object {
        const val GESTURE_NAVIGATION = 2

        /** The system's overlay for each navigation mode. */
        val NAVIGATION_OVERLAYS =
            mapOf(
                0 to "com.android.internal.systemui.navbar.threebutton",
                1 to "com.android.internal.systemui.navbar.twobutton",
                2 to "com.android.internal.systemui.navbar.gestural",
            )
    }
}
