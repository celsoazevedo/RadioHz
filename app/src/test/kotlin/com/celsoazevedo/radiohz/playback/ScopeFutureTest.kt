package com.celsoazevedo.radiohz.playback

import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit.SECONDS
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The futures the media session is answered with, from work in a coroutine scope. Under
 * Robolectric, for the Android values beside them.
 */
@RunWith(RobolectricTestRunner::class)
class ScopeFutureTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun stop() = scope.cancel()

    @Test
    fun theFutureTakesTheValue() {
        assertEquals("value", scope.future { "value" }.get(LIMIT_S, SECONDS))
    }

    @Test
    fun theFutureTakesTheFailure() {
        val failure = runCatching {
            scope.future<String> { throw IOException("No") }.get(LIMIT_S, SECONDS)
        }

        assertTrue("$failure", failure.exceptionOrNull()?.cause is IOException)
        assertTrue(failure.exceptionOrNull() is ExecutionException)
    }

    @Test
    fun cancellingTheFutureCancelsTheWork() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val future =
            scope.future<String> {
                try {
                    started.complete(Unit)
                    awaitCancellation()
                } finally {
                    cancelled.complete(Unit)
                }
            }
        withTimeout(LIMIT_S * 1000) { started.await() }

        future.cancel(false)

        withTimeout(LIMIT_S * 1000) { cancelled.await() }
    }

    private companion object {
        /** Each future completes in moments; the limit only ends a test that hangs. */
        const val LIMIT_S = 10L
    }
}
