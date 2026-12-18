package com.celsoazevedo.radiohz.testing

import java.util.concurrent.CountDownLatch
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** [stopAndJoin] ends a test's background work, or fails by the name of what still runs. */
class BackgroundWorkTest {
    @Test
    fun workThatEndsWhenCancelledIsJoined() {
        val scope = backgroundWorkScope()
        val job = scope.launch { awaitCancellation() }

        scope.stopAndJoin("The waiting work")

        assertTrue("the work has ended", job.isCompleted)
    }

    @Test
    fun workBlockedOutsideASuspensionPointFailsByItsName() {
        val scope = backgroundWorkScope()
        val release = CountDownLatch(1)
        val started = CountDownLatch(1)
        scope.launch {
            started.countDown()
            release.await()
        }
        started.await()

        val failure = runCatching { scope.stopAndJoin("The blocked work", 50.milliseconds) }
        release.countDown()

        assertEquals(
            "The blocked work still runs 50ms after it was cancelled",
            failure.exceptionOrNull()?.message,
        )
    }
}
