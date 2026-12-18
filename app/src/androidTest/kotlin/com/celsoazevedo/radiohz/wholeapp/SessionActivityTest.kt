package com.celsoazevedo.radiohz.wholeapp

import android.app.Activity
import android.app.ActivityOptions
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.ui.MainActivity
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The ways back into the app while it plays (docs/playback.md, notification and lock screen):
 * tapping the media notification brings the app forward where it was, with one MainActivity,
 * however the app was opened, and so does the launcher's icon. A tap is made by sending the
 * notification's content intent, the media session's activity, as the system's notification shade
 * does. Where the user was is the Favourites tab: a new MainActivity would open on Stations.
 */
@RunWith(AndroidJUnit4::class)
class SessionActivityTest {
    @get:Rule(order = 0) val app = WholeApp()

    @get:Rule(order = 1) val compose = app.composeRule()

    private val component
        get() = "${app.application.packageName}/${MainActivity::class.java.name}"

    /**
     * Opened by the launcher; after two taps on the notification, the launcher's icon brings the
     * same screen back too.
     */
    @Test
    fun openedByTheLauncherTheNotificationBringsTheAppBackWhereItWas() {
        openFromTheLauncher()
        val screen = playAndGoToFavourites()

        tapTheNotificationTwice(screen)
        leave()
        openFromTheLauncher()

        backWhereItWas(screen)
    }

    /**
     * Opened by an intent that names only the activity, as another app or `am start` can. The
     * launcher's icon is not checked here: its intent differs from the one that started this task,
     * which Android 10 takes as a request for another screen.
     */
    @Test
    fun openedByAnotherIntentTheNotificationBringsTheAppBackWhereItWas() {
        open("")
        val screen = playAndGoToFavourites()

        tapTheNotificationTwice(screen)
    }

    /**
     * After the app was swiped away while it plays, the notification opens it in a new task; the
     * launcher's icon then brings that one forward.
     */
    @Test
    fun afterTheAppWasSwipedAwayTheNotificationOpensItOnce() {
        val station = app.givenStation(1)
        openFromTheLauncher()
        showsPage(Destination.Stations)
        app.play(station)
        app.waitFor("the notification") { app.mediaNotification() != null }
        val removed = checkNotNull(resumed())
        app.onMain { removed.finishAndRemoveTask() }
        app.waitFor("no screen") { mainActivities().isEmpty() }

        tapTheNotification()
        showsPage(Destination.Stations)
        goToFavourites()
        val screen = checkNotNull(resumed())
        leave()
        openFromTheLauncher()

        backWhereItWas(screen)
    }

    /** After Exit, the launcher's icon opens the app afresh, on Stations. */
    @Test
    fun afterExitTheLauncherOpensTheAppAfresh() {
        openFromTheLauncher()
        val screen = playAndGoToFavourites()
        app.onMain { app.player.exit() }
        app.waitFor("no screen") { mainActivities().isEmpty() }

        openFromTheLauncher()

        assertNotSame(screen, resumed())
        assertOneMainActivity()
        showsPage(Destination.Stations)
    }

    /** Plays a station, goes to Favourites, and returns the screen. */
    private fun playAndGoToFavourites(): Activity {
        val station = app.givenStation(1)
        showsPage(Destination.Stations)
        app.play(station)
        app.waitFor("the notification") { app.mediaNotification() != null }
        goToFavourites()
        return checkNotNull(resumed())
    }

    /** Leaves the app and taps the notification, twice: each time [screen] comes back as it was. */
    private fun tapTheNotificationTwice(screen: Activity) {
        repeat(2) {
            leave()
            tapTheNotification()
            backWhereItWas(screen)
        }
    }

    /** [screen] is on screen, the only MainActivity, still on Favourites. */
    private fun backWhereItWas(screen: Activity) {
        assertSame(screen, resumed())
        assertOneMainActivity()
        showsPage(Destination.Favourites)
    }

    /**
     * Opens the app as the launcher does: action MAIN, category LAUNCHER, a new task, reset if
     * needed.
     */
    private fun openFromTheLauncher() {
        open("-a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000")
        app.waitFor("the app on screen") { resumed() != null }
    }

    /** Starts MainActivity from the shell with the intent [arguments]. */
    private fun open(arguments: String) {
        app.shell("am start -W $arguments -n $component")
    }

    /**
     * Sends the notification's pending intent as the system does when it is tapped. From Android 14
     * the app may open its screen from the background by a pending intent it sends itself only when
     * it says so; the system, which sends it on a tap, may always.
     */
    private fun tapTheNotification() {
        val options = ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= 36) {
            options.setPendingIntentBackgroundActivityStartMode(
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS,
            )
        } else if (Build.VERSION.SDK_INT >= 34) {
            @Suppress("DEPRECATION") // Its replacement, ALLOW_ALWAYS, came in Android 16.
            options.setPendingIntentBackgroundActivityStartMode(
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
            )
        }
        checkNotNull(app.mediaNotification())
            .contentIntent
            .send(app.application, 0, null, null, null, null, options.toBundle())
        app.waitFor("the app on screen") { resumed() != null }
    }

    private fun goToFavourites() {
        compose.onNodeWithText(app.application.getString(R.string.tab_favourites)).performClick()
        showsPage(Destination.Favourites)
    }

    /** Goes to the home screen, and waits for the app to leave the screen. */
    private fun leave() {
        app.shell("input keyevent KEYCODE_HOME")
        app.waitFor("the app to leave the screen") { resumed() == null }
    }

    /** The app's resumed activity, or null. */
    private fun resumed(): Activity? = app.onMain {
        ActivityLifecycleMonitorRegistry.getInstance()
            .getActivitiesInStage(Stage.RESUMED)
            .singleOrNull()
    }

    /** The MainActivity records Android keeps, as `dumpsys activity activities` lists them. */
    private fun mainActivities(): List<String> =
        app.shell("dumpsys activity activities")
            .lines()
            .filter { "Hist" in it && "/.ui.MainActivity" in it }
            .map { it.trim() }

    private fun assertOneMainActivity() {
        val records = mainActivities()
        assertEquals(records.joinToString("\n"), 1, records.size)
    }

    /** Waits for [page] and checks it is on screen. */
    private fun showsPage(page: Destination) {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag(page.toString())).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(page.toString()).assertIsDisplayed()
    }
}
