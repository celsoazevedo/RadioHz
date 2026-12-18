package com.celsoazevedo.radiohz.testing

import androidx.compose.ui.test.junit4.ComposeTestRule

/** How long each turn of [waitWhileTheScreenRuns] sleeps, as Compose's own `waitUntil` does. */
private const val PAUSE_MILLIS = 10L

/**
 * Waits up to [timeoutMillis] of real time for [condition], which asks something other than the
 * screen (the local server's requests, the database, a file) for what the screen's own work must
 * start, letting the screen run meanwhile; returns whether [condition] held.
 *
 * Under the Compose rule the screen's effects, and the work they start, run on the rule's clock,
 * and its view models on the main looper. Neither runs while the test waits elsewhere, so work that
 * comes back from another thread after the test's last look at the screen, such as the settings
 * read off the main thread, would wait for the test's next look, and a wait that does not look
 * would time out. Each turn therefore runs the main looper and the work due on the clock
 * (`waitForIdle()`), then moves the clock on by as long as the turn slept, as a phone's screen runs
 * while time passes. A clock the test moves itself (`autoAdvance` off) is left where it is.
 */
fun ComposeTestRule.waitWhileTheScreenRuns(timeoutMillis: Long, condition: () -> Boolean): Boolean {
    val end = System.nanoTime() + timeoutMillis * 1_000_000
    while (true) {
        waitForIdle()
        if (condition()) return true
        if (System.nanoTime() >= end) return false
        Thread.sleep(PAUSE_MILLIS)
        if (mainClock.autoAdvance) {
            mainClock.advanceTimeBy(PAUSE_MILLIS, ignoreFrameDuration = true)
        }
    }
}

/**
 * Lets the screen run for [millis] of real time, as [waitWhileTheScreenRuns] does, so that what it
 * would do in that time, such as a request it should not make, has happened when the test looks.
 */
fun ComposeTestRule.letTheScreenRun(millis: Long) {
    waitWhileTheScreenRuns(millis) { false }
}
