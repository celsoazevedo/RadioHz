package com.celsoazevedo.radiohz

import android.content.Context
import android.net.ConnectivityManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * The process watches the network once: the data layer's watch, which the lists kept fresh and the
 * player share (docs/data.md, being offline; docs/playback.md, live behaviour).
 */
@RunWith(AndroidJUnit4::class)
class OneNetworkWatchTest {
    @Test
    fun theListsAndThePlayerShareOneNetworkWatch() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val graph = RadioHzGraph(context)
        try {
            assertNotNull(graph.stations)
            assertNotNull(graph.references)
            assertNotNull(graph.player)

            assertEquals(
                "The lists and the player each register a watch of the network",
                1,
                shadowOf(connectivity).networkCallbacks.size,
            )
        } finally {
            withTimeout(10.seconds) { graph.stopBackgroundWork() }
        }
    }
}
