package com.celsoazevedo.radiohz

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.DataGraph
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.playback.recording.MediaStoreRecorder
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The test seam that ends a graph (docs/testing.md, whole-app emulator tests): once
 * stopBackgroundWork returns, nothing a part of the graph started outlives the test. The data
 * graph's scope, which runs its start-up work, refreshes, play reports, settings store and the logo
 * store's work, has ended; the recorder's disk work has ended; and Media3's playback thread is
 * gone.
 */
@RunWith(AndroidJUnit4::class)
class StopBackgroundWorkTest {
    @Test
    fun nothingRunsInTheDataGraphsScopeOnceStopped() = runBlocking {
        val graph = DataGraph(ApplicationProvider.getApplicationContext())
        graph.settings.update { it }

        withTimeout(10.seconds) { graph.stopBackgroundWork() }

        assertRefusesWork(graph.settings)
    }

    @Test
    @Config(application = RadioHzApplication::class)
    fun stoppingTheAppGraphEndsTheWorkOfEveryPart() = runBlocking {
        val before = playbackThreads()
        val graph = ApplicationProvider.getApplicationContext<RadioHzApplication>().graph
        assertNotNull(graph.player)
        val recovery = (graph.playback.recorder as MediaStoreRecorder).recover()
        val started = playbackThreads() - before
        assertTrue("Building the player starts Media3's playback thread", started.isNotEmpty())

        withTimeout(10.seconds) { graph.stopBackgroundWork() }

        assertRefusesWork(graph.settings)
        assertTrue("The recorder's start-up recovery has ended", recovery.isCompleted)
        withTimeout(5.seconds) { while (started.any { it.isAlive }) delay(10) }
    }

    /** The settings store runs in the data graph's scope: once that has ended it takes no work. */
    private suspend fun assertRefusesWork(settings: SettingsRepository) {
        val failure = runCatching { withTimeout(5.seconds) { settings.update { it } } }
        assertTrue(
            "Expected the ended scope to refuse work, got ${failure.exceptionOrNull()}",
            failure.exceptionOrNull().let {
                it is CancellationException && it !is TimeoutCancellationException
            },
        )
    }

    /** Media3's playback threads that are running. */
    private fun playbackThreads(): Set<Thread> =
        Thread.getAllStackTraces().keys.filter { it.name == "ExoPlayer:Playback" }.toSet()
}
