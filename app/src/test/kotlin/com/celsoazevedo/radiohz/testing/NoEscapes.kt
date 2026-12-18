package com.celsoazevedo.radiohz.testing

import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.rules.ExternalResource

/**
 * Fails a test in which an exception escaped a thread of its own, as on a phone it would end the
 * app: Media3's playback and loading threads, OkHttp's, or the recorder's writer. An escape on the
 * main thread, where the test runs, fails the test by itself. Use it as a rule.
 */
class NoEscapes : ExternalResource() {
    private val escaped = CopyOnWriteArrayList<Throwable>()
    private var before: Thread.UncaughtExceptionHandler? = null

    override fun before() {
        before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, failure -> escaped += failure }
    }

    override fun after() {
        Thread.setDefaultUncaughtExceptionHandler(before)
        assertEquals("Exceptions that escaped a thread", emptyList<Throwable>(), escaped.toList())
    }
}
