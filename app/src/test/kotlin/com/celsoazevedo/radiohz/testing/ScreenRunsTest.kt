package com.celsoazevedo.radiohz.testing

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Proves that waitWhileTheScreenRuns() lets the screen run while it waits: work an effect started
 * that comes back from another thread after the test's last look at the screen, onto the rule's
 * clock or onto the main looper as a view model's does, and work that waits on the rule's clock;
 * and that letTheScreenRun() leaves a clock the test moves itself where it is. A wait that only
 * sleeps sees none of this work done.
 */
@RunWith(AndroidJUnit4::class)
class ScreenRunsTest {
    @get:Rule val compose = createComposeRule()

    private val released = CountDownLatch(1)
    private val done = AtomicBoolean()

    /**
     * Shows a screen whose effect waits on another thread until the test has last looked at the
     * screen, then comes back to [comesBackTo] to set [done].
     */
    private fun showWorkFromAnotherThread(comesBackTo: CoroutineContext) {
        compose.setContent {
            LaunchedEffect(Unit) {
                withContext(comesBackTo) {
                    withContext(Dispatchers.IO) { released.await() }
                    done.set(true)
                }
            }
        }
        compose.waitForIdle()
        released.countDown()
    }

    @Test
    fun runsTheEffectsWorkThatComesBackFromAnotherThread() {
        showWorkFromAnotherThread(comesBackTo = EmptyCoroutineContext)

        assertTrue(
            "The effect's work, back on the rule's clock, did not run",
            compose.waitWhileTheScreenRuns(WAIT_MILLIS) { done.get() },
        )
    }

    @Test
    fun runsTheMainLoopersWorkThatComesBackFromAnotherThread() {
        showWorkFromAnotherThread(comesBackTo = Dispatchers.Main)

        assertTrue(
            "The work back on the main looper did not run",
            compose.waitWhileTheScreenRuns(WAIT_MILLIS) { done.get() },
        )
    }

    @Test
    fun movesTheClockAsItWaits() {
        compose.setContent {
            LaunchedEffect(Unit) {
                delay(200)
                done.set(true)
            }
        }
        compose.waitForIdle()

        assertTrue(
            "The effect waiting on the rule's clock did not run",
            compose.waitWhileTheScreenRuns(WAIT_MILLIS) { done.get() },
        )
    }

    @Test
    fun leavesAClockTheTestMovesWhereItIs() {
        compose.setContent {}
        compose.mainClock.autoAdvance = false
        val before = compose.mainClock.currentTime

        compose.letTheScreenRun(100)

        assertEquals("The clock the test holds moved", before, compose.mainClock.currentTime)
    }

    private companion object {
        /** Far longer than the work takes: a thread's wake-up, or 200 ms on the rule's clock. */
        const val WAIT_MILLIS = 10_000L
    }
}
