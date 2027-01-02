package com.celsoazevedo.radiohz.testing

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.isOnline
import com.celsoazevedo.radiohz.playback.PlayerStatus
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The rig's own promises: for the network it changes, for its waits under a Compose rule, and for
 * what it takes as playing on (docs/testing.md, how it is wired).
 */
@RunWith(AndroidJUnit4::class)
class WholeAppTest {
    @get:Rule(order = 0) val app = WholeApp()

    @get:Rule(order = 1) val compose = app.composeRule()

    /**
     * [WholeApp.setNetwork] returns only once the app sees the change, by the app's own meaning of
     * online (docs/data.md, refreshing). The rule turns the network back on with it after a test
     * that turned it off, so the next test, in a process of its own, never opens the app offline.
     */
    @Test
    fun setNetworkReturnsOnceTheAppSeesTheChange() {
        app.setNetwork(on = false)
        assertFalse("Still online when setNetwork(false) returned", isOnline(app.application))

        app.setNetwork(on = true)
        assertTrue("Still offline when setNetwork(true) returned", isOnline(app.application))
    }

    /**
     * [WholeApp.waitFor] and [WholeApp.holdsFor] let the screens run while they wait: work queued
     * on the Compose rule's clock, where the screens' coroutines run, is done by the time each
     * returns, though the test touched no screen.
     */
    @Test
    fun waitsLetTheScreensRun() {
        val screens = CoroutineScope(StandardTestDispatcher(compose.mainClock.scheduler))

        val ranInWaitFor = AtomicBoolean()
        screens.launch { ranInWaitFor.set(true) }
        val start = System.nanoTime()
        app.waitFor("half a second to pass") { System.nanoTime() - start > 500_000_000 }
        assertTrue("waitFor left the screens' work undone", ranInWaitFor.get())

        val ranInHoldsFor = AtomicBoolean()
        screens.launch { ranInHoldsFor.set(true) }
        app.holdsFor("a second", seconds = 1) { true }
        assertTrue("holdsFor left the screens' work undone", ranInHoldsFor.get())
    }

    /**
     * [WholeApp.keepsPlaying] lets the sound break for a moment, and fails when it does not come
     * back and when the station is stopped and started again.
     */
    @Test
    fun keepsPlayingAllowsAShortBreakAndNothingElse() {
        val silent = AtomicBoolean()
        // The stream asks for the title as it goes, so waiting here holds the stream.
        val station =
            app.givenStation(
                1,
                title = {
                    while (silent.get()) Thread.sleep(50)
                    null
                },
            )
        app.openApp()
        app.play(station)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }

        silent.set(true)
        app.keepsPlaying("playing through a break", seconds = 6) {
            if (app.status() == PlayerStatus.Reconnecting) silent.set(false)
            true
        }
        assertFalse("The sound never broke", silent.get())

        silent.set(true)
        assertThrows(IllegalStateException::class.java) {
            app.keepsPlaying("playing with the stream lost", seconds = 20)
        }
        silent.set(false)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }

        app.onMain {
            app.player.pause()
            app.player.play()
        }
        assertThrows(IllegalStateException::class.java) {
            app.keepsPlaying("playing though started again", seconds = 2)
        }
    }
}
