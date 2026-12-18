package com.celsoazevedo.radiohz.testing

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A scope for the background work of a part a test builds, like the one its graph would give it: on
 * Dispatchers.IO, where one failure does not end the rest. The test stops it with [stopAndJoin]
 * before it ends, so that nothing the part started outlives the test.
 */
fun backgroundWorkScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * Cancels the work in this scope and returns once it has all ended. Fails, naming the work as
 * [what], if it has not ended within [timeout], as when work is blocked outside a suspension point,
 * so that the test that left it fails rather than hangs. Not for work that needs the calling thread
 * to end, such as work on the main thread when called from it.
 */
fun CoroutineScope.stopAndJoin(
    what: String = "Background work",
    timeout: Duration = STOP_TIMEOUT,
) {
    val job = coroutineContext.job
    job.cancel()
    val ended = runBlocking { withTimeoutOrNull(timeout) { job.join() } != null }
    check(ended) { "$what still runs $timeout after it was cancelled" }
}

private val STOP_TIMEOUT = 10.seconds
