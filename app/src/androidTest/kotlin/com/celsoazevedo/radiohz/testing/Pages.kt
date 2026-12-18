package com.celsoazevedo.radiohz.testing

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.util.concurrent.CopyOnWriteArrayList

/*
 * Helpers for whole-app tests that use the real screens: they find what the user sees by its
 * semantics (text read from the app's resources, labels, the pages' test tags), never by where it
 * is on the screen.
 */

/** The app's text for [id], formatted with [args], as the screens show it. */
fun WholeApp.string(@StringRes id: Int, vararg args: Any): String = application.getString(id, *args)

/** The app's plural text for [id] and [count], formatted with [args]. */
fun WholeApp.plural(id: Int, count: Int, vararg args: Any): String =
    application.resources.getQuantityString(id, count, *args)

/**
 * Presses and releases [keyCode] on a keyboard, as one sends a press, and lets the screen take it.
 * The key-up carries the key-down's time: the app tells the Space that took the window out of touch
 * mode by that time (`MainActivity`), and `Instrumentation.sendKeyDownUpSync` gives the key-up its
 * own time instead. What the screen does with a key, such as ending a text field's input when the
 * focus leaves it, runs on the Compose rule's clock, so this waits for the screen to be idle after.
 */
fun ComposeTestRule.pressKey(app: WholeApp, keyCode: Int) {
    val down = SystemClock.uptimeMillis()
    app.instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, keyCode, 0))
    val up = SystemClock.uptimeMillis()
    app.instrumentation.sendKeySync(KeyEvent(down, up, KeyEvent.ACTION_UP, keyCode, 0))
    waitForIdle()
}

/** Waits up to [millis] for a node that [matcher] finds, in any window of the app. */
fun ComposeTestRule.waitForNode(matcher: SemanticsMatcher, millis: Long = 10_000) {
    waitUntil(millis) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
}

/** Waits up to [millis] until no node that [matcher] finds is left. */
fun ComposeTestRule.waitForNoNode(matcher: SemanticsMatcher, millis: Long = 10_000) {
    waitUntil(millis) { onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }
}

/** Waits for a node showing [text] exactly. */
fun ComposeTestRule.waitForText(text: String, millis: Long = 10_000) =
    waitForNode(hasText(text), millis)

/**
 * Waits for [page], by the test tag each page carries (its destination), and checks it is on
 * screen. The frame draws once the settings are read, off the main thread.
 */
fun ComposeTestRule.showsPage(page: Destination, millis: Long = 10_000) {
    waitForNode(hasTestTag(page.toString()), millis)
    onNodeWithTag(page.toString()).assertIsDisplayed()
}

/**
 * Taps the tab labelled by [label] (`R.string.tab_stations` and so on), in the bar or the rail,
 * once the frame has drawn it.
 */
fun ComposeTestRule.tapTab(app: WholeApp, @StringRes label: Int) {
    val tab =
        hasText(app.string(label)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
    waitForNode(tab)
    onNode(tab).performClick()
    waitForIdle()
}

/** The tab labels, in order. */
val TAB_LABELS = listOf(R.string.tab_stations, R.string.tab_favourites, R.string.tab_history)

/**
 * Catches the activities the app starts whose intents [filter] matches, such as the share sheet
 * (`Intent.ACTION_CHOOSER`) or the file picker, without starting them; each gets [result] back, or
 * none. The intents are in [StartedActivities.intents]. Call [StartedActivities.stop] when done. An
 * intent with a data type, as the document pickers have (`application/json`, or any type), matches
 * only a filter that names the type.
 */
fun WholeApp.catchActivities(
    filter: IntentFilter,
    result: (Intent) -> Instrumentation.ActivityResult? = { null },
): StartedActivities {
    val caught = StartedActivities(instrumentation)
    val monitor =
        object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (filter.match(application.contentResolver, intent, false, "") < 0) return null
                caught.intents += intent
                return result(intent)
                    ?: Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
    caught.monitor = monitor
    instrumentation.addMonitor(monitor)
    return caught
}

/** The activities [catchActivities] caught. */
class StartedActivities internal constructor(private val instrumentation: Instrumentation) {
    internal lateinit var monitor: Instrumentation.ActivityMonitor

    val intents: MutableList<Intent> = CopyOnWriteArrayList()

    fun stop() = instrumentation.removeMonitor(monitor)
}

/** Matches nodes on [page], by the test tag each page carries. */
fun onPage(page: Destination): SemanticsMatcher = hasAnyAncestor(hasTestTag(page.toString()))
